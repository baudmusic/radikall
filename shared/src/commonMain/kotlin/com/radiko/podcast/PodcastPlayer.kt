package com.radiko.podcast

import com.radiko.platform.PlatformEnvironment
import com.radiko.platform.PlatformType
import com.radiko.player.PodcastAudio
import com.radiko.player.PodcastEvent
import com.radiko.player.PodcastSound
import com.radiko.player.PodcastTrack
import kotlin.math.max
import kotlin.math.min
import kotlin.time.Duration.Companion.seconds
import kotlin.time.DurationUnit
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** 有没有播客：安卓和桌面有；没有原生 iOS 版（苹果用户用网页版）。 */
val podcastsSupported: Boolean = PlatformEnvironment.platformType != PlatformType.IOS

enum class PodcastError {
    /** 网络断了，再点播放会重试。 */
    Network,

    /** 这一集已经下架了。 */
    Gone,
}

data class PodcastPlayback(
    val episode: Episode? = null,
    /** 播到第几秒；大约每秒更新两次，要更准的用 [PodcastPlayer.position]。 */
    val position: Double = 0.0,
    val duration: Double = 0.0,
    val playing: Boolean = false,
    /** 在等声音：刚点了播放、拖到没下载的地方。 */
    val loading: Boolean = false,
    val error: PodcastError? = null,
    /** 同一个频道里前后的集，旧的在前面。 */
    val queue: List<Episode> = emptyList(),
) {
    val busy: Boolean get() = playing || loading

    /** 同一个播客里前面（-1）、后面（1）的那一集。 */
    fun neighbour(by: Int): Episode? = queue.indexOfFirst { it.id == episode?.id }.takeIf { it >= 0 }?.let { queue.getOrNull(it + by) }
}

/** App 主界面以外的地方（桌面的托盘、任务栏、窗口标题）写的「正在听哪一集」。 */
data class PodcastNow(val title: String, val channel: String, val cover: String?, val playing: Boolean, val hasPrevious: Boolean, val hasNext: Boolean)

/**
 * 播客的播放：哪一集、放到哪里、接着放什么。声音由平台的播放器出（[PodcastAudio]），和广播共用一个，同时只有一个在响。
 * 只在主线程上用。和 Web 端 podcast/player.ts 是同一套规则。
 */
class PodcastPlayer(
    private val audio: PodcastAudio?,
    private val library: PodcastLibrary,
    private val repository: PodcastRepository,
    private val archive: PodcastArchive,
    private val scope: CoroutineScope,
    /** 开始放之前：问能不能用流量，可以了再放。 */
    private val permit: (title: String, start: () -> Unit) -> Unit = { _, start -> start() },
    /** 把播放器从广播那边接过来。 */
    private val takeOver: () -> Unit = {},
    private val time: TimeSource = TimeSource.Monotonic,
) {
    private val _state = MutableStateFlow(PodcastPlayback())
    val state: StateFlow<PodcastPlayback> = _state.asStateFlow()

    /** 没在听播客时是 null。 */
    val now: Flow<PodcastNow?> = _state.map { state ->
        state.episode?.let { PodcastNow(titleOf(it), it.channelTitle, it.imageUrl, state.busy, state.neighbour(-1) != null, state.neighbour(1) != null) }
    }.distinctUntilChanged()

    /** 记下来的、通知栏上写的标题，按界面语言整理过、翻译过（界面来定）。 */
    var titleOf: (Episode) -> String = { it.title.guest ?: it.title.text.ifEmpty { it.rawTitle } }
        set(value) {
            field = value
            _state.value.episode?.let { audio?.describe(trackOf(it)) }
        }

    /** 一集放完了先问它：回答 true 是接下来放什么它来管（稍后听的下一档），不再自动接同一个播客的下一集。 */
    var onFinished: (Episode) -> Boolean = { false }

    /** 想要在放：缓冲、换集的途中也是 true。 */
    private var wanted = false
    private var retried = false
    private var notedAt: TimeMark? = null

    /** 每次换集加一：等的时候又换了的，旧的那次不算。 */
    private var attempt = 0

    /** 点了「放最新一集」、还在问是哪一集：又点了别的就加一，旧的回来也不放。 */
    private var asked = 0

    /** 最近一次报的位置和那一刻：中间按时间和速度推算。 */
    private var reported: Pair<Double, TimeMark>? = null

    fun start() {
        val audio = audio ?: return
        scope.launch { audio.sound.collect(::follow) }
        scope.launch {
            audio.events.collect { event ->
                if (_state.value.episode == null) return@collect
                when (event) {
                    PodcastEvent.Ended -> finished()
                    PodcastEvent.Failed -> recover()
                    PodcastEvent.Paused -> if (wanted) toggle()
                    PodcastEvent.Resumed -> if (!wanted) toggle()
                    PodcastEvent.Next -> step(1)
                }
            }
        }
    }

    private fun trackOf(episode: Episode) = PodcastTrack(episode.audioUrl, titleOf(episode), episode.channelTitle, episode.imageUrl)

    private fun follow(sound: PodcastSound) {
        val current = _state.value
        // 放完了停在结尾：播放器报的位置不用再跟。
        if (current.episode == null || current.error != null || !wanted && reported == null) return
        if (sound.ready) {
            reported = sound.position.toDouble(DurationUnit.SECONDS) to time.markNow()
            if (sound.playing) retried = false
        }
        _state.update {
            it.copy(
                position = if (sound.ready) sound.position.toDouble(DurationUnit.SECONDS) else it.position,
                duration = sound.duration?.toDouble(DurationUnit.SECONDS)?.takeIf { length -> length > 0 } ?: it.duration,
                playing = wanted && sound.playing,
                loading = wanted && !sound.playing,
            )
        }
        val noted = notedAt
        if (sound.playing && (noted == null || noted.elapsedNow() >= NOTE_EVERY)) remember()
    }

    /** 播到第几秒，两次报告之间按时间推算。 */
    fun position(): Double {
        val (at, mark) = reported ?: return _state.value.position
        if (!_state.value.playing) return _state.value.position
        val passed = mark.elapsedNow().coerceAtMost(MAX_EXTRAPOLATION).toDouble(DurationUnit.SECONDS)
        return at + passed * library.state.value.speed
    }

    private fun remember(ended: Boolean = false) {
        val episode = _state.value.episode ?: return
        notedAt = time.markNow()
        library.note(episode, titleOf(episode), position(), ended)
    }

    /**
     * 放这一集。[at] 不写时从上次听到的地方接着；同一集正放着就只是跳过去。
     * [list] 是手上有的前后的集；没有时先放着，随后去取。
     */
    fun play(episode: Episode, list: List<Episode>? = null, at: Double? = null) {
        asked += 1
        val queue = (list.orEmpty() + episode).associateBy { it.id }.values.sortedBy { it.publishedAt }
        val current = _state.value
        if (current.episode?.id == episode.id && current.error == null) {
            if (list != null) _state.update { it.copy(queue = queue) }
            at?.let(::seek)
            if (!wanted) toggle()
            return
        }
        permit(episode.channelTitle) {
            remember()
            begin(episode, queue, at ?: library.resumeAt(episode.id))
            if (list == null) scope.launch { fillQueue(episode) }
        }
    }

    private suspend fun fillQueue(episode: Episode) {
        val found = quietly { archive.queueFor(episode) } ?: return
        if (_state.value.episode?.id == episode.id && found.any { it.id == episode.id }) {
            _state.update { it.copy(queue = found.sortedBy { item -> item.publishedAt }) }
            tellNext()
        }
    }

    /** 放一个播客最新的一集；没取到时返回 false。等的时候又点了别的，以后点的为准，返回 null。 */
    suspend fun playLatest(channelId: String): Boolean? {
        val mine = ++asked
        val episode = quietly { repository.latestEpisode(channelId) }
        if (mine != asked) return null
        // 最新的一集后面没有别的了，不用再取列表。
        episode?.let { play(it, listOf(it)) }
        return episode != null
    }

    /** 接着听记着的一集：只有编号，要先问音频在哪。返回值：null 是放起来了（或者又点了别的），不然是为什么放不了。 */
    suspend fun resume(id: String): PodcastError? {
        val mine = ++asked
        val episode = try {
            repository.episode(id)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            return if (mine == asked) PodcastError.Network else null
        }
        if (mine != asked) return null
        play(episode ?: return PodcastError.Gone)
        return null
    }

    private fun begin(episode: Episode, queue: List<Episode>, at: Double) {
        val audio = audio ?: return
        attempt += 1
        retried = false
        wanted = true
        reported = null
        notedAt = time.markNow()
        takeOver()
        _state.value = PodcastPlayback(episode, at, episode.durationSec.toDouble(), playing = false, loading = true, queue = queue)
        audio.load(trackOf(episode), at.seconds, library.state.value.speed, play = true)
        tellNext()
    }

    private fun tellNext() {
        audio?.setHasNext(_state.value.neighbour(1) != null)
    }

    fun toggle() {
        val current = _state.value
        val episode = current.episode ?: return
        if (wanted) {
            pause()
            return
        }
        if (current.error != null) {
            begin(episode, current.queue, current.position)
            return
        }
        wanted = true
        // 放完了再点：从头。
        if (current.position >= current.duration - END_MARGIN) seek(0.0)
        _state.update { it.copy(loading = true) }
        audio?.resume()
    }

    /** 停在这里（定时关闭、去了别处）；本来就停着时什么都不做。 */
    fun pause() {
        if (!wanted) return
        val at = position()
        wanted = false
        audio?.pause()
        _state.update { it.copy(playing = false, loading = false, position = at) }
        remember()
    }

    fun seek(seconds: Double) {
        val current = _state.value
        if (current.episode == null) return
        val to = min(max(seconds, 0.0), max(0.0, current.duration - END_MARGIN))
        reported = null
        _state.update { it.copy(position = to) }
        audio?.seekTo(to.seconds)
    }

    fun skip(seconds: Int) = seek(position() + seconds)

    fun step(by: Int) {
        val next = _state.value.neighbour(by) ?: return
        asked += 1
        remember()
        begin(next, _state.value.queue, library.resumeAt(next.id))
    }

    fun nextSpeed() {
        val speeds = PodcastLibrary.SPEEDS
        val speed = speeds[(speeds.indexOf(library.state.value.speed) + 1) % speeds.size]
        library.setSpeed(speed)
        audio?.setSpeed(speed)
    }

    /** 去听广播了：收掉，记住听到哪里。 */
    fun close() {
        asked += 1
        if (_state.value.episode == null) return
        remember()
        attempt += 1
        wanted = false
        reported = null
        _state.value = PodcastPlayback()
        audio?.close()
    }

    private fun finished() {
        val current = _state.value
        val episode = current.episode ?: return
        remember(ended = true)
        val next = current.neighbour(1)
        if (!onFinished(episode) && library.state.value.autoNext && next != null) {
            begin(next, current.queue, 0.0)
            return
        }
        wanted = false
        reported = null
        // 放完了播放器自己还是「想放」的样子：不停一下，之后拖进度条它就自己响起来。
        audio?.pause()
        _state.update { it.copy(playing = false, loading = false, position = it.duration) }
    }

    /** 出错了：地址可能换过（重新传了文件），重新问一次再接着放；还不行才告诉用户。 */
    private suspend fun recover() {
        val current = _state.value
        val episode = current.episode ?: return
        val mine = attempt
        val at = position()
        if (!retried && wanted) {
            retried = true
            reported = null
            _state.update { it.copy(playing = false, loading = true, position = at) }
            val fresh = try {
                repository.episode(episode.id, fresh = true) ?: return fail(mine, PodcastError.Gone, at)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                episode
            }
            delay(RETRY_AFTER)
            if (mine == attempt && wanted) audio?.load(trackOf(fresh), at.seconds, library.state.value.speed, play = true)
            return
        }
        fail(mine, PodcastError.Network, at)
    }

    private fun fail(mine: Int, error: PodcastError, at: Double) {
        if (mine != attempt) return
        wanted = false
        audio?.pause()
        _state.update { it.copy(playing = false, loading = false, error = error, position = at) }
        remember()
    }

    private suspend fun <T> quietly(run: suspend () -> T?): T? = try {
        run()
    } catch (error: CancellationException) {
        throw error
    } catch (_: Exception) {
        null
    }

    private companion object {
        /** 每隔这么久记一次听到哪里。 */
        val NOTE_EVERY = 10.seconds
        val MAX_EXTRAPOLATION = 2.seconds
        val RETRY_AFTER = 0.8.seconds
        const val END_MARGIN = 1.0
    }
}
