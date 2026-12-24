package com.radiko.player

import io.ktor.client.HttpClient
import com.radiko.station.ProgramEntry
import com.radiko.station.Station
import java.time.OffsetDateTime
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.datetime.Clock
import kotlinx.datetime.Instant
import uk.co.caprica.vlcj.factory.MediaPlayerFactory
import uk.co.caprica.vlcj.player.base.MediaPlayer
import uk.co.caprica.vlcj.player.base.MediaPlayerEventAdapter

/**
 * 桌面端播放器：VLC（vlcj）+ 本地 HLS 代理（VLC 没法给请求加 radiko 的认证头）。
 *
 * 位置：VLC 不认 `EXT-X-PROGRAM-DATE-TIME`，所以用「会话起点 + VLC 已播时长」来算。
 * 起点优先取代理看到的第一份 medialist 里第一个分片的 PROGRAM-DATE-TIME（radiko 的窗口从包含 seek 的那个
 * 5 秒分片开头开始，追正在播的节目时还会早得更多），取不到再用请求里的 seek 时刻。
 * 回听时第一个分片由代理剪掉 seek 之前的那一截（[trimPackedAac]），从哪里拖就从哪里响。
 * 窗口用 l=15（3 个分片），VLC 从窗口开头开始放，开头不会被跳过（已用真实流实测）。窗口更长时 VLC 会自己挑靠后的位置
 * （12-23 实测：30 秒的窗口只落后 18–20 秒），所以直播要晚一点播时（直播字幕），只给它看最旧的 3 个分片：
 * 它的表现和平时一样，只是整个晚了一截。
 */
class DesktopRadikoPlayer(
    httpClient: HttpClient,
) : RadioPlayer {
    private val playbackState = MutableStateFlow(false)
    override val isPlaying: StateFlow<Boolean> = playbackState

    private val failureEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    override val playbackFailures: Flow<Unit> = failureEvents.asSharedFlow()

    private val endedEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    override val playbackEnded: Flow<Unit> = endedEvents.asSharedFlow()

    private val dateTime = MutableStateFlow<Instant?>(null)
    override val playbackDateTime: StateFlow<Instant?> = dateTime.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val lock = Any()

    private var mediaPlayerFactory: MediaPlayerFactory? = null

    @Volatile
    private var session: Session? = null

    @Volatile
    private var activeHeaders: Map<String, String> = emptyMap()

    private val proxy = LocalHlsProxy(
        httpClient = httpClient,
        getHeaders = { activeHeaders },
        onPlaylist = ::onPlaylist,
        onTrimmed = { url, skipped -> session?.trim?.takeIf { it.url == url }?.let { trim -> session?.anchor = trim.startsAt + skipped } },
    )

    init {
        scope.launch { trackPosition() }
        scope.launch { trackPodcast() }
    }

    // ───────────── 播客 ─────────────

    /** 装着的一集。VLC 的回调里不能再调 VLC 的方法，那里只改这几个字段，由 [trackPodcast] 去做。 */
    private class PodcastSession(val player: MediaPlayer, val track: PodcastTrack, startAt: Duration, @Volatile var speed: Float) {
        /** 用户拖到的地方；VLC 还没装好、放完了的时候先记着。 */
        @Volatile var seekTo: Duration? = startAt.takeIf { it > Duration.ZERO }
        @Volatile var wanted = true
        @Volatile var playing = false
        @Volatile var finished = false
        @Volatile var released = false
        @Volatile var speedSet = false

        /**
         * 正在去的位置（毫秒），真的从那里响起来以后变回 null。
         * 从中间开始放时 VLC 先报一秒多的 0；拖过去以后也会先停在那里缓冲，这时不能当成在放。
         */
        @Volatile var landing: Long? = null
        @Volatile var landingSince: Instant = Clock.System.now()

        fun land(at: Duration?) {
            landing = at?.inWholeMilliseconds
            clock.reset()
            landingSince = Clock.System.now()
        }

        fun landed(timeMs: Long, now: Instant): Boolean {
            val target = landing ?: return true
            return timeMs > 0 && (timeMs - target in 1..LANDING_RANGE_MS || now - landingSince > LANDING_TIMEOUT_MS.milliseconds)
        }
        @Volatile var position: Duration = startAt
        val clock = VlcClock()
        var publishedAt: Instant = Instant.DISTANT_PAST
        @Volatile var lastTimeMs = -1L
        @Volatile var lastProgressAt: Instant = Clock.System.now()
    }

    @Volatile
    private var podcastSession: PodcastSession? = null
    private val podcastSound = MutableStateFlow(PodcastSound())
    private val podcastEvents = MutableSharedFlow<PodcastEvent>(extraBufferCapacity = 4)

    override val podcast: PodcastAudio = object : PodcastAudio {
        override val sound: StateFlow<PodcastSound> = podcastSound.asStateFlow()
        override val events: Flow<PodcastEvent> = podcastEvents.asSharedFlow()

        override fun load(track: PodcastTrack, position: Duration, speed: Float, play: Boolean) {
            releaseSession()
            releasePodcast()
            playbackState.value = false
            val factory = mediaPlayerFactory ?: MediaPlayerFactory().also { mediaPlayerFactory = it }
            val player = factory.mediaPlayers().newMediaPlayer()
            val session = PodcastSession(player, track, position, speed).apply { wanted = play }
            podcastSession = session
            player.events().addMediaPlayerEventListener(object : MediaPlayerEventAdapter() {
                override fun playing(mediaPlayer: MediaPlayer) {
                    session.playing = true
                    session.lastProgressAt = Clock.System.now()
                }

                override fun paused(mediaPlayer: MediaPlayer) {
                    session.playing = false
                }

                override fun stopped(mediaPlayer: MediaPlayer) {
                    session.playing = false
                }

                override fun error(mediaPlayer: MediaPlayer) {
                    session.playing = false
                    if (!session.released) podcastEvents.tryEmit(PodcastEvent.Failed)
                }

                override fun finished(mediaPlayer: MediaPlayer) {
                    session.playing = false
                    session.finished = true
                    if (!session.released) podcastEvents.tryEmit(PodcastEvent.Ended)
                }
            })
            if (play) startPodcast(session)
        }

        /** 从 [PodcastSession.seekTo] 开始放。VLC 放完以后要重新装一次。 */
        private fun startPodcast(session: PodcastSession) {
            session.finished = false
            session.speedSet = false
            session.lastTimeMs = -1L
            session.lastProgressAt = Clock.System.now()
            val from = session.seekTo
            session.seekTo = null
            session.land(from)
            val options = if (from == null) emptyArray() else arrayOf(":start-time=${from.inWholeMilliseconds / 1000.0}")
            session.player.media().play(session.track.url, *options)
        }

        override fun describe(track: PodcastTrack) = Unit

        override fun resume() = withPodcast {
            it.wanted = true
            if (it.finished || it.lastTimeMs < 0) {
                startPodcast(it)
            } else {
                it.lastProgressAt = Clock.System.now()
                it.clock.reset()
                it.player.controls().setPause(false)
            }
        }

        override fun pause() = withPodcast {
            it.wanted = false
            if (!it.finished && it.lastTimeMs < 0) {
                // 还没响就停：下次从要去的地方重新开始。
                it.seekTo = it.position
                it.player.controls().stop()
            } else if (!it.finished) {
                it.player.controls().setPause(true)
            }
        }

        override fun seekTo(position: Duration) = withPodcast {
            it.position = position
            // 拖动前报的位置可能还没送到界面：换成「还没好」，免得进度先闪回原来的地方。
            podcastSound.value = podcastSound.value.copy(ready = false, playing = false, position = position)
            if (it.finished || it.lastTimeMs < 0) {
                it.seekTo = position
                if (it.wanted && !it.finished) startPodcast(it)
            } else {
                it.lastTimeMs = 0
                it.land(position)
                it.lastProgressAt = Clock.System.now()
                it.player.controls().setTime(position.inWholeMilliseconds)
            }
        }

        override fun setSpeed(speed: Float) = withPodcast {
            it.speed = speed
            it.player.controls().setRate(speed)
        }

        override fun setHasNext(hasNext: Boolean) = Unit

        override fun close() {
            releasePodcast()
            podcastSound.value = PodcastSound()
        }

        private fun withPodcast(run: (PodcastSession) -> Unit) {
            podcastSession?.let { synchronized(it) { run(it) } }
        }
    }

    private fun releasePodcast() {
        val old = podcastSession ?: return
        podcastSession = null
        old.released = true
        old.player.controls().stop()
        old.player.release()
    }

    /** 播客放到哪里了；顺便看着有没有卡死（VLC 断了网有时不报错，只是不动）。 */
    private suspend fun trackPodcast() {
        while (scope.isActive) {
            delay(PODCAST_INTERVAL_MS)
            val session = podcastSession ?: continue
            if (session.released) continue
            // 和拖动、暂停错开：不能拿着拖动前读到的时间，在拖动后报出去。
            synchronized(session) {
                val now = Clock.System.now()
                val timeMs = runCatching { session.player.status().time() }.getOrDefault(-1L)
                if (session.playing && !session.finished && timeMs >= 0 && session.landed(timeMs, now)) {
                    session.landing = null
                    if (!session.speedSet) {
                        session.speedSet = true
                        runCatching { session.player.controls().setRate(session.speed) }
                    }
                    if (timeMs != session.lastTimeMs) {
                        session.lastTimeMs = timeMs
                        session.lastProgressAt = now
                    }
                    session.clock.read(timeMs, session.speed)?.let { session.position = it.milliseconds }
                }
                if (session.wanted && !session.finished && now - session.lastProgressAt > STALL_TIMEOUT_MS.milliseconds) {
                    session.lastProgressAt = now
                    podcastEvents.tryEmit(PodcastEvent.Failed)
                }
                val length = runCatching { session.player.status().length() }.getOrDefault(-1L)
                if (session === podcastSession) {
                    val sound = PodcastSound(
                        ready = session.lastTimeMs >= 0 && !session.finished && session.landing == null,
                        position = session.position,
                        duration = length.takeIf { it > 0 }?.milliseconds,
                        playing = session.playing && session.lastTimeMs >= 0 && session.landing == null,
                    )
                    // 位置每半秒报一次就够，状态变了马上报。
                    val known = podcastSound.value
                    if (!sound.playing || !known.playing || sound.ready != known.ready || now - session.publishedAt >= PODCAST_PUBLISH_MS.milliseconds) {
                        session.publishedAt = now
                        podcastSound.value = sound
                    }
                }
            }
        }
    }

    /** 一次 [play] 对应的 VLC 播放器和它的状态。VLC 的回调在它自己的线程上，所以字段都是 volatile。 */
    private class Session(
        val player: MediaPlayer,
        val request: StreamPlaybackRequest,
        val startedAt: Instant,
    ) {
        /** master 里列出的 medialist 地址；只认这些地址的 PROGRAM-DATE-TIME，免得被旧会话的列表串进来。 */
        @Volatile var mediaPlaylistUrls: Set<String> = emptySet()

        /** VLC 已播时长为 0 时对应的真实播出时刻。 */
        @Volatile var anchor: Instant? = null

        /** 回听的第一个分片要剪掉开头的那一截。 */
        @Volatile var trim: SegmentTrim? = null

        /** 收到过 VLC 的 playing 事件，已播时长才有意义。 */
        @Volatile var hasPlayed = false

        /** 声音响起来以后才算在播：VLC 一接上流就报 playing，这时还在缓冲，离出声还有一两秒。 */
        val clock = VlcClock()
        var publishedAt: Instant? = null

        /** 是我们自己停的（换会话、[stop]），之后 VLC 再发什么事件都不算数。 */
        @Volatile var released = false

        /** 已经报过失败或者播完，同一个会话只报一次。 */
        @Volatile var reported = false

        @Volatile var lastTimeMs = -1L
        @Volatile var lastProgressAt: Instant = startedAt
    }

    override suspend fun play(request: StreamPlaybackRequest) {
        activeHeaders = request.headers
        proxy.start()

        releaseSession()
        releasePodcast()
        podcastSound.value = PodcastSound()
        playbackState.value = false

        val factory = mediaPlayerFactory ?: MediaPlayerFactory().also { mediaPlayerFactory = it }
        val player = factory.mediaPlayers().newMediaPlayer()
        val newSession = Session(player = player, request = request, startedAt = Clock.System.now())
        synchronized(lock) {
            session = newSession
            dateTime.value = null
        }

        // 监听 VLC 真实播放状态，而非乐观地立即设为 true。回调里不能再调 VLC 的方法，只改状态、发事件。
        player.events().addMediaPlayerEventListener(object : MediaPlayerEventAdapter() {
            override fun playing(mediaPlayer: MediaPlayer) {
                if (newSession.released) return
                newSession.hasPlayed = true
                if (newSession.clock.started) playbackState.value = true
            }

            override fun paused(mediaPlayer: MediaPlayer) {
                if (newSession.released) return
                playbackState.value = false
            }

            override fun stopped(mediaPlayer: MediaPlayer) {
                if (newSession.released) return
                playbackState.value = false
            }

            override fun error(mediaPlayer: MediaPlayer) {
                if (newSession.released) return
                playbackState.value = false
                report(newSession, ended = false)
            }

            /** 流放到头：回听的节目播完（列表里出现 ENDLIST）；直播没有尽头，到这里就是断了。 */
            override fun finished(mediaPlayer: MediaPlayer) {
                if (newSession.released) return
                playbackState.value = false
                report(newSession, ended = request.timefree != null)
            }
        })

        // 代理是为了给 HLS 请求加认证头、读播放列表；一条不断的 MP3 流让 VLC 直接连。
        player.media().play(if (request.station.liveUrl != null) request.streamUrl else proxy.proxiedUrl(request.streamUrl))
    }

    override fun updateMetadata(station: Station, program: ProgramEntry?) {
        // Desktop playback is driven by VLCJ only; metadata updates are currently UI-local.
    }

    override fun stop() {
        if (podcastSession != null) return
        releaseSession()
        mediaPlayerFactory?.release()
        mediaPlayerFactory = null
        proxy.stop()
        playbackState.value = false
    }

    private fun releaseSession() {
        val old = synchronized(lock) {
            val current = session
            session = null
            dateTime.value = null
            current
        } ?: return
        old.released = true
        old.player.controls().stop()
        old.player.release()
    }

    private fun report(target: Session, ended: Boolean) {
        if (target.reported || target.released) return
        target.reported = true
        if (ended) endedEvents.tryEmit(Unit) else failureEvents.tryEmit(Unit)
    }

    /** 代理转发的每份播放列表：从 master 记下 medialist 地址，从第一份 medialist 读出起点时刻。返回交给 VLC 的那份。 */
    private fun onPlaylist(url: String, text: String): String {
        val current = session ?: return text
        if (url == current.request.streamUrl) {
            current.mediaPlaylistUrls = text.lineSequence()
                .map { it.trim() }
                .filter { it.isNotEmpty() && !it.startsWith("#") }
                .map { java.net.URI(url).resolve(it).toString() }
                .toSet()
            return text
        }
        if (url !in current.mediaPlaylistUrls) return text
        val playback = current.request.timefree
        if (current.anchor == null) {
            val start = firstProgramDateTime(text)
            current.trim = playback?.let { trimFor(url, text, start, it.seekAt) }
            current.anchor = if (current.trim != null) playback?.seekAt else start
            // 窗口从远处开始、又剪不到的：出声之前就让界面挪到实际要放的地方，不等响了再跳。
            if (playback != null && start != null && (playback.seekAt - start).absoluteValue > FAR_START && current.trim == null) dateTime.value = start
        }
        return if (playback == null) oldestSegments(text, WINDOW_SEGMENTS) else current.trim?.let { text.replace(it.line, proxy.trimmedUrl(it.url, it.skip)) } ?: text
    }

    /** [seekAt] 落在第一个分片中间时，前面那一截要剪掉。 */
    private fun trimFor(url: String, playlist: String, start: Instant?, seekAt: Instant): SegmentTrim? {
        val skip = seekAt - (start ?: return null)
        val line = playlist.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() && !it.startsWith("#") } ?: return null
        val length = playlist.lineSequence().firstOrNull { it.startsWith(EXTINF_TAG) }?.removePrefix(EXTINF_TAG)?.substringBefore(',')?.toDoubleOrNull()?.seconds ?: return null
        return if (skip >= MIN_TRIM && skip < length) SegmentTrim(line, java.net.URI(url).resolve(line).toString(), start, skip) else null
    }

    /**
     * 算现在放到哪里（见 [VlcClock]），每秒报一次；顺便当看门狗：VLC 遇到会话失效、断网有时不报错，只是卡住不动，
     * 已播时长 [STALL_TIMEOUT_MS] 没往前走就当失败上报，由 ViewModel 重建会话。
     */
    private suspend fun trackPosition() {
        while (scope.isActive) {
            delay(POLL_INTERVAL_MS)
            val current = session ?: continue
            if (current.released || current.reported) continue
            val timeMs = runCatching { current.player.status().time() }.getOrDefault(-1L)
            val now = Clock.System.now()
            if (timeMs > current.lastTimeMs) {
                current.lastTimeMs = timeMs
                current.lastProgressAt = now
            } else if (now - current.lastProgressAt > STALL_TIMEOUT_MS.milliseconds) {
                playbackState.value = false
                report(current, ended = false)
                continue
            }
            if (!current.hasPlayed) continue
            // VLC 第一次报时间常常已经响了快一秒；它往外送声音的计数从 0 变成有数，才是开始出声的那一刻。
            if (!current.clock.started && timeMs <= 0 && soundsSent(current.player) > 0) current.clock.start()
            val at = current.clock.read(timeMs) ?: continue
            val published = current.publishedAt
            if (published != null && now - published < PUBLISH_INTERVAL_MS.milliseconds) continue
            val base = current.anchor ?: current.request.timefree?.seekAt
            synchronized(lock) {
                if (session === current) {
                    current.publishedAt = now
                    if (base != null) dateTime.value = base + at.milliseconds
                    // 先有位置，再说在播：界面不会先往前走、再退回来。
                    if (published == null) playbackState.value = true
                }
            }
        }
    }

    private fun soundsSent(player: MediaPlayer): Int = runCatching { player.media().info()?.statistics()?.audioBuffersPlayed() }.getOrNull() ?: 0

    private companion object {
        const val POLL_INTERVAL_MS = 100L
        const val PUBLISH_INTERVAL_MS = 1_000L
        val MIN_TRIM = 80.milliseconds
        val FAR_START = 1.seconds
        const val PODCAST_INTERVAL_MS = 125L
        const val PODCAST_PUBLISH_MS = 500L
        const val LANDING_RANGE_MS = 10_000L
        const val LANDING_TIMEOUT_MS = 4_000L

        /** VLC 会从开头放的窗口：3 个分片，也就是 l=15。 */
        const val WINDOW_SEGMENTS = 3

        /** 开播缓冲、偶尔卡一下都在这之内；超过就当会话断了。 */
        const val STALL_TIMEOUT_MS = 20_000L
    }
}

/** HLS 列表里第一个 `#EXT-X-PROGRAM-DATE-TIME`（radiko 写成 2026-11-20T07:30:00.026+09:00）。 */
internal fun firstProgramDateTime(playlist: String): Instant? {
    val value = playlist.lineSequence()
        .map { it.trim() }
        .firstOrNull { it.startsWith(PROGRAM_DATE_TIME_TAG) }
        ?.removePrefix(PROGRAM_DATE_TIME_TAG)
        ?: return null
    return runCatching {
        Instant.fromEpochMilliseconds(OffsetDateTime.parse(value).toInstant().toEpochMilli())
    }.getOrNull()
}

/** 只留列表里最旧的 [count] 个分片；本来就不多于这么多时原样返回。 */
internal fun oldestSegments(playlist: String, count: Int): String {
    val lines = playlist.lines()
    val segments = lines.indices.filter { lines[it].isNotBlank() && !lines[it].startsWith("#") }
    return if (segments.size <= count) playlist else lines.take(segments[count - 1] + 1).joinToString("\n", postfix = "\n")
}

/** 回听的第一个分片：列表里的那一行、完整地址、从哪一刻开始、要剪掉多长。 */
private class SegmentTrim(val line: String, val url: String, val startsAt: Instant, val skip: Duration)

private const val EXTINF_TAG = "#EXTINF:"
private const val PROGRAM_DATE_TIME_TAG = "#EXT-X-PROGRAM-DATE-TIME:"
