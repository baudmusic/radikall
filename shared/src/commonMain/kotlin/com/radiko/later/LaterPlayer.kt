package com.radiko.later

import com.radiko.library.LaterItem
import com.radiko.library.LibraryRepository
import com.radiko.library.laterResumeAt
import com.radiko.platform.AppForeground
import com.radiko.podcast.Episode
import com.radiko.podcast.LaterEntry
import com.radiko.podcast.PodcastLibrary
import com.radiko.podcast.laterEntries
import com.radiko.program.parseTokyoCompactTimestamp
import com.radiko.station.ProgramEntry
import com.radiko.ui.viewmodel.PlaybackMode
import com.radiko.ui.viewmodel.PlayerState
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.datetime.Clock
import kotlinx.datetime.Instant

/** 稍后听里听完了一档，接下来放 [item]。[putBack] 把刚听完的放回去。 */
class UpNext(val entry: LaterEntry, val remaining: Int, val playsAt: Instant, val putBack: () -> Unit) {
    companion object {
        val COUNTDOWN = 8.seconds
    }
}

/** 听完了、后面没有别的了：说一声，能放回去。 */
class LaterFinished(val putBack: () -> Unit)

/**
 * 稍后听的播放：听到一半的从那里接着放，只加了一段的播到那一段的结尾就停；听完的移走，开着「接着播」就倒数 8 秒放下一档。
 * App 不在前台（锁屏）时不倒数，直接播：声音一停，系统很快会把 App 冻住，等不到倒数结束。
 * Web 端在 App.tsx 的 playLater / finishLater，是同一套规则。
 */
class LaterPlayer(
    private val library: LibraryRepository,
    private val podcasts: PodcastLibrary,
    private val playerState: StateFlow<PlayerState>,
    /** 回听播到了节目结尾。 */
    private val ended: Flow<ProgramEntry>,
    private val play: (ProgramEntry, Duration) -> Unit,
    private val stop: () -> Unit,
    private val playEpisode: (Episode) -> Unit,
    private val clock: Clock = Clock.System,
    private val foreground: StateFlow<Boolean> = AppForeground.state,
) {

    /** 正在放稍后听里的哪一段；自己拖到后面去的，当成改听整档，不再管它。 */
    private var part: LaterItem? = null

    private val _upNext = MutableStateFlow<UpNext?>(null)
    val upNext: StateFlow<UpNext?> = _upNext.asStateFlow()

    private val _finished = MutableSharedFlow<LaterFinished>(extraBufferCapacity = 1)
    val finished: SharedFlow<LaterFinished> = _finished.asSharedFlow()

    fun start(scope: CoroutineScope) {
        scope.launch {
            ended.collect { program ->
                val playing = part?.takeIf { it.stationId == program.stationId && it.startAt == program.startAt }
                part = null
                finish(playing?.key ?: "${program.stationId}@${program.startAt}")
            }
        }
        scope.launch { playerState.collect(::watch) }
        scope.launch {
            // 切到后台时还在倒数：不等了，马上播。
            combine(upNext, foreground) { next, front -> next to front }.collectLatest { (next, front) ->
                if (next == null) return@collectLatest
                delay(if (front) next.playsAt - clock.now() else Duration.ZERO)
                if (_upNext.value === next) play(next.entry)
            }
        }
    }

    private fun watch(state: PlayerState) {
        // 自己又放了别的：不再倒数。
        if (state.isPlaying || state.isLoading) _upNext.value = null
        val item = part ?: return
        val end = item.part?.to?.let(::parseTokyoCompactTimestamp) ?: return
        val mode = state.mode as? PlaybackMode.Timefree
        if (mode == null || mode.program.stationId != item.stationId || mode.program.startAt != item.startAt) {
            if (state.isPlaying) part = null
            return
        }
        if (!state.isPlaying || mode.position < end) return
        part = null
        if (mode.position < end + SKIPPED) {
            stop()
            finish(item.key)
        }
    }

    fun play(entry: LaterEntry) = when (entry) {
        is LaterEntry.Radio -> play(entry.item)
        is LaterEntry.Podcast -> {
            release()
            playEpisode(entry.episode)
        }
    }

    /** 一集播客放完了：在稍后听里的移走，接着放稍后听的下一档。返回 false 时照旧接同一个播客的下一集。 */
    fun finishEpisode(episode: Episode): Boolean {
        val index = podcasts.removeLater(episode.id)
        if (index < 0) return false
        val putBack = { podcasts.restoreLater(episode, index) }
        if (queueNext(putBack)) return true
        _finished.tryEmit(LaterFinished(putBack))
        return false
    }

    fun play(item: LaterItem) {
        _upNext.value = null
        val start = parseTokyoCompactTimestamp(item.startAt) ?: return
        val from = item.part?.from ?: library.state.value.laterResumeAt(item, clock.now()) ?: item.startAt
        val program = ProgramEntry(item.stationId, item.title, "", item.performer.ifBlank { null }, item.startAt, item.endAt, null, item.imageUrl, null)
        play(program, (parseTokyoCompactTimestamp(from) ?: start) - start)
        part = item.takeIf { it.part != null }
    }

    /** 开始连着听别的了：正在放的那一段不再归稍后听管。 */
    fun release() {
        part = null
        _upNext.value = null
    }

    /** 先停在这。 */
    fun stay() {
        _upNext.value = null
    }

    /** 稍后听里的一档（一段）听完了：移走，能放回去；开着「接着播」就排上下一档。 */
    internal fun finish(key: String) {
        val item = library.state.value.later.firstOrNull { it.key == key } ?: return
        val index = library.removeLater(key)
        val putBack = { library.restoreLater(item, index) }
        if (!queueNext(putBack)) _finished.tryEmit(LaterFinished(putBack))
    }

    /** 稍后听里听完了一项：开着「接着播」、后面还有能听的，就排上。广播和播客接在一起放。 */
    private fun queueNext(putBack: () -> Unit): Boolean {
        val now = clock.now()
        val queue = laterEntries(library.state.value, podcasts.state.value, now)
        val next = queue.firstOrNull { it.isReady(now) }
        if (!library.state.value.laterAutoNext || next == null) return false
        _upNext.value = UpNext(next, queue.size, now + UpNext.COUNTDOWN, putBack)
        return true
    }

    private companion object {
        /** 过了这一段的结尾这么久以内才算「播完了」，再往后是自己拖过去的。 */
        val SKIPPED = 15.seconds
    }
}
