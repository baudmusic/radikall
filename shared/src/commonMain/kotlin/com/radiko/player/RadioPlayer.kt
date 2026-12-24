package com.radiko.player

import com.radiko.station.Station
import com.radiko.station.ProgramEntry
import kotlin.time.Duration
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.datetime.Instant

data class StreamPlaybackRequest(
    val station: Station,
    val streamUrl: String,
    val headers: Map<String, String>,
    /** 回听会话的信息；直播为 null。 */
    val timefree: TimefreePlayback? = null,
)

/**
 * 一次回听会话：从 [seekAt] 开始放 [program]。
 * radiko 的回听流和直播一样是随真实时间往前滑的窗口，播放器会把它当直播处理，
 * 拖动、暂停后继续都是由 ViewModel 用新的 seek 重新建一个会话（见 docs/timefree-feasibility.md 第 2.4 节）。
 */
data class TimefreePlayback(
    val program: ProgramEntry,
    /** 这个会话从哪个真实播出时刻开始。流里读不到时间的平台用它加上已播时长来算位置。 */
    val seekAt: Instant,
)

/**
 * 系统媒体控件（通知栏、锁屏、耳机、车机）发来的操作。
 * 暂停后继续、回听的拖动都要重建会话，所以播放器不自己处理，交给 ViewModel（见 [RadioPlayer.controlRequests]）。
 */
sealed interface PlayerControlRequest {
    /** 拖动系统进度条、后退 / 前进：跳到这一刻。 */
    data class SeekTo(val at: Instant) : PlayerControlRequest

    /** 暂停：回听时记住位置，直播时就是停止。 */
    data object Pause : PlayerControlRequest

    /** 连着听时拖动系统进度条、后退 / 前进：去整个话题的这个位置（见 [PlaybackQueue]）。 */
    data class QueueSeek(val offset: Duration) : PlayerControlRequest

    /** 连着听时系统控件上的上一档（-1）、下一档（1）。 */
    data class QueueStep(val by: Int) : PlayerControlRequest

    /** 暂停以后在系统控件上按播放：回听从记住的位置继续，直播重新连上直播点。 */
    data object Play : PlayerControlRequest
}

/**
 * 连着听一个话题：系统控件上的进度条是整个话题一条线，能跳上一档、下一档，不是正在放的那一档节目自己的长度。
 */
class PlaybackQueue(
    val duration: Duration,
    val hasPrevious: Boolean,
    val hasNext: Boolean,
    /** 播到这个真实时刻，是整个话题的第几秒。 */
    val offsetOf: (Instant) -> Duration,
)

/** 播客的一集：一个普通的 MP3 文件，和系统控件上要写的。 */
data class PodcastTrack(val url: String, val title: String, val channel: String, val imageUrl: String?)

/** 播客此刻的声音。 */
data class PodcastSound(
    /** 装好了，[position] 是真的。 */
    val ready: Boolean = false,
    val position: Duration = Duration.ZERO,
    /** 整个文件多长；还不知道时为 null。 */
    val duration: Duration? = null,
    val playing: Boolean = false,
)

enum class PodcastEvent {
    /** 放完了。 */
    Ended,

    /** 放不下去了：网络断了、地址失效。 */
    Failed,

    /** 系统控件、耳机上按了暂停，或者别的应用占了声音。 */
    Paused,

    /** 系统控件、耳机上按了播放。 */
    Resumed,

    /** 系统控件上按了下一集。 */
    Next,
}

/**
 * 放播客。播客和广播用同一个播放器、同一个系统媒体控件：从广播换过来、换回去时控件不会先消失一下。
 * 装着播客时，[RadioPlayer] 的暂停和停止不起作用；[RadioPlayer.play] 会把播放器拿回去。只在主线程上调用。
 */
interface PodcastAudio {
    val sound: StateFlow<PodcastSound>
    val events: Flow<PodcastEvent>
    fun load(track: PodcastTrack, position: Duration, speed: Float, play: Boolean)

    /** 标题换了（译文到了）。 */
    fun describe(track: PodcastTrack)
    fun resume()
    fun pause()
    fun seekTo(position: Duration)
    fun setSpeed(speed: Float)
    fun setHasNext(hasNext: Boolean)

    /** 不放播客了，马上安静下来；播放器留给广播。 */
    fun close()
}

interface RadioPlayer {
    /** 放播客的那一半；这个平台放不了时为 null。 */
    val podcast: PodcastAudio? get() = null

    val isPlaying: StateFlow<Boolean>

    /**
     * 系统媒体控件发来的操作。
     * 没有系统媒体控件的平台永远不发。
     */
    val controlRequests: Flow<PlayerControlRequest> get() = emptyFlow()

    /**
     * 播放器自己放弃了（不是因为调用了 [stop]）：网络断得太久、令牌过期、回听会话失效之类。
     * 只在本该出声的时候发（用户暂停期间出的错不算），由 ViewModel 换新令牌重连；
     * 回听时从最后的位置重建会话，不会跳回直播。
     * 没实现的平台永远不发。
     */
    val playbackFailures: Flow<Unit> get() = emptyFlow()

    /**
     * 流放到头了（HLS 列表出现 `#EXT-X-ENDLIST` 并且放完）。回听的节目播完时会发；
     * 直播正常不会有，真发了 ViewModel 当成断线处理。
     * 回听会话中途失效有时也表现成「放完」，所以 ViewModel 会再看位置是不是真的到了节目结尾。
     * 没实现的平台永远不发。
     */
    val playbackEnded: Flow<Unit> get() = emptyFlow()

    /**
     * 当前播到的真实播出时刻（来自 HLS 的 `EXT-X-PROGRAM-DATE-TIME`，读不到的平台用会话起点加已播时长）。
     * 大约每秒更新一次；还没开始出声、刚换了会话或者已经停止时为 null。
     * 没实现的平台一直是 null。
     */
    val playbackDateTime: StateFlow<Instant?> get() = NoPlaybackDateTime

    suspend fun play(request: StreamPlaybackRequest)

    /** 连着听时系统控件照 [queue] 显示；null 是照正在放的那一档。没有系统媒体控件的平台不用管。 */
    fun setQueue(queue: PlaybackQueue?) = Unit
    fun updateMetadata(station: Station, program: ProgramEntry?)

    /**
     * 用户按了暂停（直播时是停止）：不出声、不再下载，但系统的媒体控件（通知栏、锁屏）留着，
     * 上面显示停在 [position]，再按播放时发 [PlayerControlRequest.Play]，由 ViewModel 重建会话。
     * 没有系统媒体控件的平台就是 [stop]。
     */
    fun pause(position: Instant? = null) = stop()

    /** 彻底停下，系统的媒体控件也收掉。 */
    fun stop()
}

private val NoPlaybackDateTime: StateFlow<Instant?> = MutableStateFlow<Instant?>(null).asStateFlow()
