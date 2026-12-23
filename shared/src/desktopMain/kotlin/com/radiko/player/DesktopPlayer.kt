package com.radiko.player

import io.ktor.client.HttpClient
import com.radiko.station.ProgramEntry
import com.radiko.station.Station
import java.time.OffsetDateTime
import kotlin.time.Duration.Companion.milliseconds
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
    )

    init {
        scope.launch { trackPosition() }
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

        /** 收到过 VLC 的 playing 事件，已播时长才有意义。 */
        @Volatile var hasPlayed = false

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
                playbackState.value = true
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
        if (current.anchor == null) current.anchor = firstProgramDateTime(text)
        return if (current.request.timefree == null) oldestSegments(text, WINDOW_SEGMENTS) else text
    }

    /**
     * 每半秒算一次位置；顺便当看门狗：VLC 遇到会话失效、断网有时不报错，只是卡住不动，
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
            if (!current.hasPlayed || timeMs < 0) continue
            val base = current.anchor ?: current.request.timefree?.seekAt ?: continue
            synchronized(lock) {
                if (session === current) {
                    dateTime.value = base + timeMs.milliseconds
                }
            }
        }
    }

    private companion object {
        const val POLL_INTERVAL_MS = 500L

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

private const val PROGRAM_DATE_TIME_TAG = "#EXT-X-PROGRAM-DATE-TIME:"
