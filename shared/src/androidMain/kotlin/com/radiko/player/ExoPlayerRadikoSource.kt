package com.radiko.player

import android.app.ActivityManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.util.Log
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.source.SilenceMediaSource
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.session.MediaSession
import com.radiko.platform.PlatformPreferences
import com.radiko.program.parseTokyoCompactTimestamp
import com.radiko.settings.AudioFocusBehavior
import com.radiko.settings.SettingsKeys
import com.radiko.station.ProgramEntry
import com.radiko.station.Station
import com.radiko.station.logoUrl
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.datetime.Instant

class AndroidExoRadioPlayer(
    private val context: Context,
) : RadioPlayer {
    private val playbackState = MutableStateFlow(false)
    override val isPlaying: StateFlow<Boolean> = playbackState

    private val failureEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    override val playbackFailures: Flow<Unit> = failureEvents.asSharedFlow()
    private var lastLiveWindowRecoveryAt = 0L

    private val endedEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    override val playbackEnded: Flow<Unit> = endedEvents.asSharedFlow()

    private val dateTime = MutableStateFlow<Instant?>(null)
    override val playbackDateTime: StateFlow<Instant?> = dateTime.asStateFlow()

    private val controlEvents = MutableSharedFlow<PlayerControlRequest>(extraBufferCapacity = 4)
    override val controlRequests: Flow<PlayerControlRequest> = controlEvents.asSharedFlow()

    /** 当前会话是不是回听；回听时 [handlePlayerError] 不能跳回直播点。 */
    private var currentTimefree: TimefreePlayback? = null

    /** 连着听一个话题：系统控件照整个话题显示。 */
    private var queue: PlaybackQueue? = null

    /** 用户暂停着：播放器里换成了一段不下载、不出声的空白，只为了留住系统的媒体控件（见 [pause]）。 */
    private var parked = false
    private var positionJob: Job? = null
    private val positionWindow = Timeline.Window()

    // ───────────── 播客 ─────────────

    /** 播放器里装着的播客；放广播时为 null。 */
    private var track: PodcastTrack? = null
    private var podcastHasNext = false
    private val podcastSound = MutableStateFlow(PodcastSound())
    private val podcastEvents = MutableSharedFlow<PodcastEvent>(extraBufferCapacity = 4)

    override val podcast: PodcastAudio = object : PodcastAudio {
        override val sound: StateFlow<PodcastSound> = podcastSound.asStateFlow()
        override val events: Flow<PodcastEvent> = podcastEvents.asSharedFlow()

        override fun load(track: PodcastTrack, position: Duration, speed: Float, play: Boolean) {
            val player = ensurePlayer()
            applyAudioFocusBehavior(player)
            positionJob?.cancel()
            parked = false
            queue = null
            currentTimefree = null
            dateTime.value = null
            playbackState.value = false
            this@AndroidExoRadioPlayer.track = track
            podcastHasNext = false
            podcastSound.value = PodcastSound()
            val source = ProgressiveMediaSource.Factory(DefaultHttpDataSource.Factory().setAllowCrossProtocolRedirects(true))
                .createMediaSource(MediaItem.Builder().setUri(track.url).setMediaMetadata(podcastMetadata(track)).build())
            player.setMediaSource(source, position.inWholeMilliseconds)
            player.setPlaybackSpeed(speed)
            mediaSession?.let(AndroidAudioService::registerSession)
            ensureServiceRunning()
            player.prepare()
            player.playWhenReady = play
            positionJob = positionScope.launch {
                while (isActive && exoPlayer === player && this@AndroidExoRadioPlayer.track != null) {
                    reportPodcast(player)
                    delay(PODCAST_INTERVAL_MS)
                }
            }
        }

        override fun describe(track: PodcastTrack) {
            val player = exoPlayer ?: return
            if (this@AndroidExoRadioPlayer.track == null || track == this@AndroidExoRadioPlayer.track) return
            this@AndroidExoRadioPlayer.track = track
            val item = player.currentMediaItem ?: return
            player.replaceMediaItem(player.currentMediaItemIndex, item.buildUpon().setMediaMetadata(podcastMetadata(track)).build())
        }

        override fun resume() = withPodcast {
            // 出过错的、放完了的要重新准备。
            if (it.playbackState == Player.STATE_IDLE) it.prepare()
            it.playWhenReady = true
        }

        override fun pause() = withPodcast { it.playWhenReady = false }
        override fun seekTo(position: Duration) = withPodcast { it.seekTo(position.inWholeMilliseconds) }
        override fun setSpeed(speed: Float) = withPodcast { it.setPlaybackSpeed(speed) }
        override fun setHasNext(hasNext: Boolean) {
            podcastHasNext = hasNext
        }

        override fun close() {
            // 广播已经把播放器拿过去了。
            if (track == null) return
            val player = exoPlayer
            track = null
            podcastSound.value = PodcastSound()
            positionJob?.cancel()
            // 广播马上会把播放器拿过去；这之前在系统控件上按播放，交给广播那边。
            parked = true
            player?.playWhenReady = false
            player?.setPlaybackSpeed(1f)
        }

        private fun withPodcast(run: (ExoPlayer) -> Unit) {
            if (track != null) exoPlayer?.let(run)
        }
    }

    private fun reportPodcast(player: ExoPlayer) {
        if (track == null) return
        val ready = player.playbackState == Player.STATE_READY || player.playbackState == Player.STATE_BUFFERING
        podcastSound.value = PodcastSound(
            ready = ready,
            position = player.currentPosition.milliseconds,
            duration = player.duration.takeIf { it != C.TIME_UNSET }?.milliseconds,
            playing = player.isPlaying,
        )
    }

    private fun podcastMetadata(track: PodcastTrack): MediaMetadata =
        MediaMetadata.Builder().setTitle(track.title).setDisplayTitle(track.title).setArtist(track.channel).setArtworkUri(track.imageUrl?.let(Uri::parse)).build()

    private val metadataScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val positionScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val logoArtworkCache = mutableMapOf<String, ByteArray?>()

    private var exoPlayer: ExoPlayer? = null
    private var mediaSession: MediaSession? = null

    override suspend fun play(request: StreamPlaybackRequest) {
        withContext(Dispatchers.Main) {
            val player = ensurePlayer()
            applyAudioFocusBehavior(player)
            if (track != null || player.playbackParameters.speed != 1f) {
                track = null
                podcastSound.value = PodcastSound()
                player.setPlaybackSpeed(1f)
            }

            val dataSourceFactory = DefaultHttpDataSource.Factory()
                .setAllowCrossProtocolRedirects(true)
                .setDefaultRequestProperties(request.headers)

            val mediaItem = MediaItem.Builder()
                .setUri(request.streamUrl)
                .setMediaMetadata(
                    buildMetadata(
                        station = request.station,
                        program = null,
                        artworkData = logoArtworkCache[request.station.id],
                    ),
                )
                .build()

            val mediaSource = if (request.station.liveUrl != null) {
                // 一条不断的 MP3 流，不是 HLS。断了由 ViewModel 重连。
                ProgressiveMediaSource.Factory(dataSourceFactory).createMediaSource(mediaItem)
            } else {
                HlsMediaSource.Factory(dataSourceFactory)
                    .setLoadErrorHandlingPolicy(LiveStreamLoadErrorPolicy())
                    .createMediaSource(mediaItem)
            }

            parked = false
            currentTimefree = request.timefree
            dateTime.value = null
            player.setMediaSource(mediaSource)
            mediaSession?.let(AndroidAudioService::registerSession)
            ensureServiceRunning()

            player.prepare()
            player.playWhenReady = true
            startPositionUpdates(player)
        }
    }

    override fun setQueue(queue: PlaybackQueue?) {
        this.queue = queue
    }

    override fun updateMetadata(station: Station, program: ProgramEntry?) {
        metadataScope.launch {
            val artworkData = withContext(Dispatchers.IO) {
                logoArtworkCache.getOrPut(station.id) {
                    loadPaddedLogoArtwork(station.logoUrl)
                }
            }

            val player = exoPlayer ?: return@launch
            // 取台标的时候已经去听播客了。
            if (track != null) return@launch
            val currentItem = player.currentMediaItem ?: return@launch
            val index = player.currentMediaItemIndex
            if (index < 0) {
                return@launch
            }

            val updatedItem = currentItem.buildUpon()
                .setMediaMetadata(buildMetadata(station, program, artworkData))
                .build()
            player.replaceMediaItem(index, updatedItem)
        }
    }

    /**
     * 暂停。以前这里直接放掉播放器，通知栏和锁屏上的媒体控件马上就没了；
     * 只把 ExoPlayer 停下也不行：停下后是 STATE_IDLE，media3 会把通知收掉，不停又会一直去要直播列表。
     * 所以换成一段空白：不联网、不占音频，节目名、封面、播到哪里都还在。
     */
    override fun pause(position: Instant?) {
        if (track != null) return
        val player = exoPlayer ?: return
        val item = player.currentMediaItem
        if (item == null) {
            stop()
            return
        }
        positionJob?.cancel()
        positionJob = null
        if (position != null) dateTime.value = position
        parked = true
        player.playWhenReady = false
        player.setMediaSource(
            SilenceMediaSource.Factory().setDurationUs(PARKED_DURATION_US).createMediaSource()
                .apply { updateMediaItem(mediaItem.buildUpon().setMediaMetadata(item.mediaMetadata).build()) },
        )
        player.prepare()
        playbackState.value = false
    }

    override fun stop() {
        if (track == null) releasePlayer()
    }

    private fun buildMetadata(
        station: Station,
        program: ProgramEntry?,
        artworkData: ByteArray?,
    ): MediaMetadata =
        MediaMetadata.Builder()
            .setTitle(station.name)
            .setDisplayTitle(station.name)
            .setArtist(program?.title ?: station.name)
            .setArtworkUri(Uri.parse(station.logoUrl))
            .apply {
                if (artworkData != null) {
                    setArtworkData(artworkData, MediaMetadata.PICTURE_TYPE_FRONT_COVER)
                }
            }
            .build()

    /**
     * 每秒算一次播到的真实时刻：window 起点（第一个分片的 PROGRAM-DATE-TIME）+ 在 window 里的播放位置。
     * radiko 的直播和回听列表每个分片都带 PROGRAM-DATE-TIME，所以两种模式都有值。
     */
    private fun startPositionUpdates(player: ExoPlayer) {
        positionJob?.cancel()
        positionJob = positionScope.launch {
            while (isActive) {
                if (exoPlayer !== player) break
                currentDateTime(player)?.let { dateTime.value = it }
                delay(POSITION_INTERVAL_MS)
            }
        }
    }

    /** 出错后（STATE_IDLE）时间线和位置还留着，正好用来记下出错时放到哪里。 */
    private fun currentDateTime(player: ExoPlayer): Instant? {
        val timeline = player.currentTimeline
        val index = player.currentMediaItemIndex
        if (timeline.isEmpty || index !in 0 until timeline.windowCount) return null
        timeline.getWindow(index, positionWindow)
        val windowStart = positionWindow.windowStartTimeMs
        if (windowStart == C.TIME_UNSET) return null
        return Instant.fromEpochMilliseconds(windowStart + player.currentPosition)
    }

    private fun releasePlayer() {
        metadataScope.coroutineContext.cancelChildren()
        positionJob?.cancel()
        positionJob = null
        parked = false
        currentTimefree = null
        dateTime.value = null
        val session = mediaSession
        AndroidAudioService.unregisterSession(session)
        exoPlayer?.stop()
        exoPlayer?.release()
        exoPlayer = null
        mediaSession?.release()
        mediaSession = null
        context.stopService(Intent(context, AndroidAudioService::class.java))
        playbackState.value = false
    }

    private fun ensurePlayer(): ExoPlayer {
        exoPlayer?.let { player ->
            mediaSession?.let(AndroidAudioService::registerSession)
            return player
        }

        val player = ExoPlayer.Builder(context)
            // 锁屏挂机时让 CPU 和 Wi-Fi 保持清醒，否则网络流过几分钟就可能被省电断掉。
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
            .also { exoPlayer = it }
        applyAudioFocusBehavior(player)
        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (track != null) reportPodcast(player) else playbackState.value = isPlaying
            }

            override fun onPlayerError(error: PlaybackException) {
                if (track != null) {
                    Log.w(TAG, "podcast error ${error.errorCodeName}", error)
                    podcastEvents.tryEmit(PodcastEvent.Failed)
                } else {
                    handlePlayerError(player, error)
                }
            }

            /** 来电、别的应用把声音占走了：播客记住停在哪里，界面也变成暂停。 */
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                if (track != null && !playWhenReady && reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS) podcastEvents.tryEmit(PodcastEvent.Paused)
            }

            /**
             * 列表里出现 ENDLIST 并且放完：回听的节目播完了。直播正常不会走到这里，真走到了 ViewModel 当断线处理。
             * 先记下最后的位置，ViewModel 靠它判断是不是真的到了节目结尾。
             */
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (track != null) {
                    if (playbackState == Player.STATE_ENDED && player.playWhenReady) podcastEvents.tryEmit(PodcastEvent.Ended) else reportPodcast(player)
                    return
                }
                if (playbackState == Player.STATE_ENDED && player.playWhenReady) {
                    currentDateTime(player)?.let { dateTime.value = it }
                    endedEvents.tryEmit(Unit)
                }
            }
        })

        // 系统媒体控件拿到的是包了一层的播放器：回听时进度条按整档节目算，拖动交给 ViewModel。
        val session = MediaSession.Builder(
            context,
            SystemControlsPlayer(
                player = player,
                parked = { parked },
                timefree = { currentTimefree },
                queue = { queue },
                position = { dateTime.value },
                request = { controlEvents.tryEmit(it) },
                podcast = { track != null },
                podcastHasNext = { podcastHasNext },
                podcastRequest = { podcastEvents.tryEmit(it) },
            ),
        )
            // 点通知栏、锁屏上的封面回到 App。不给的话系统不知道该打开谁，小米上会跳到别的 App。
            .apply { openAppIntent()?.let(::setSessionActivity) }
            .build().also { mediaSession = it }
        AndroidAudioService.registerSession(session)
        return player
    }

    /** 和点桌面图标一样：App 开着就回到原来那一页，没开就打开。 */
    private fun openAppIntent(): PendingIntent? {
        val intent = context.packageManager.getLaunchIntentForPackage(context.packageName) ?: return null
        return PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    /**
     * 直播落后太多（断网恢复后常见）就跳回直播点接着放，这个不用惊动上层。
     * 回听不能这样做：回听的列表也是滑动窗口，跳到「直播点」等于直接跳过一段节目，
     * 所以回听时和其余错误一样上报，由 ViewModel 从最后的位置重建会话。
     * 其余错误：只要用户本来就想听（playWhenReady），交给 ViewModel 换令牌重连。
     */
    private fun handlePlayerError(player: ExoPlayer, error: PlaybackException) {
        Log.w(TAG, "playback error ${error.errorCodeName}", error)
        currentDateTime(player)?.let { dateTime.value = it }
        val now = SystemClock.elapsedRealtime()
        if (error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW &&
            currentTimefree == null &&
            now - lastLiveWindowRecoveryAt > LIVE_WINDOW_RECOVERY_INTERVAL_MS
        ) {
            lastLiveWindowRecoveryAt = now
            player.seekToDefaultPosition()
            player.prepare()
            return
        }
        if (player.playWhenReady) {
            failureEvents.tryEmit(Unit)
        }
    }

    /**
     * App 在前台时用普通 startService 把服务拉起来，等真正开始缓冲时由 media3 自己转前台；
     * 这样就算流一上来就失败，也不会因为「startForegroundService 之后没调 startForeground」被系统杀掉。
     * 在后台（闹钟唤起）才用 startForegroundService；系统不允许时宁可没有通知也不闪退。
     */
    private fun ensureServiceRunning() {
        if (AndroidAudioService.instance != null) {
            return
        }
        val intent = Intent(context, AndroidAudioService::class.java)
        runCatching {
            if (isAppVisible() || Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
                context.startService(intent)
            } else {
                context.startForegroundService(intent)
            }
        }.onFailure { Log.w(TAG, "could not start playback service", it) }
    }

    private fun isAppVisible(): Boolean {
        val info = ActivityManager.RunningAppProcessInfo()
        ActivityManager.getMyMemoryState(info)
        return info.importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_VISIBLE
    }

    private fun applyAudioFocusBehavior(player: ExoPlayer) {
        val behavior = audioFocusBehavior()
        val contentType = if (behavior == AudioFocusBehavior.PAUSE) {
            C.AUDIO_CONTENT_TYPE_SPEECH
        } else {
            C.AUDIO_CONTENT_TYPE_MUSIC
        }
        player.setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(contentType)
                .build(),
            true,
        )
    }

    private fun audioFocusBehavior(): AudioFocusBehavior {
        val rawValue = PlatformPreferences.getString(
            SettingsKeys.AUDIO_FOCUS_BEHAVIOR,
            AudioFocusBehavior.DUCK.name,
        )
        return AudioFocusBehavior.entries.firstOrNull { it.name == rawValue }
            ?: AudioFocusBehavior.DUCK
    }

    private fun loadPaddedLogoArtwork(logoUrl: String): ByteArray? {
        val connection = (URL(logoUrl).openConnection() as? HttpURLConnection) ?: return null
        return runCatching {
            connection.connectTimeout = 5_000
            connection.readTimeout = 5_000
            connection.instanceFollowRedirects = true
            connection.inputStream.use { input ->
                val source = BitmapFactory.decodeStream(input) ?: return null
                val padded = source.toNotificationArtwork()
                ByteArrayOutputStream().use { output ->
                    padded.compress(Bitmap.CompressFormat.PNG, 100, output)
                    output.toByteArray()
                }
            }
        }.getOrNull().also {
            connection.disconnect()
        }
    }

    private fun Bitmap.toNotificationArtwork(): Bitmap {
        val canvasSize = max(width, height).coerceAtLeast(256)
        val target = Bitmap.createBitmap(canvasSize, canvasSize, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(target)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

        val safeSize = canvasSize * 0.76f
        val scale = min(safeSize / width.toFloat(), safeSize / height.toFloat())
        val scaledWidth = (width * scale).roundToInt()
        val scaledHeight = (height * scale).roundToInt()
        val left = ((canvasSize - scaledWidth) / 2f)
        val top = ((canvasSize - scaledHeight) / 2f)
        val destination = android.graphics.RectF(
            left,
            top,
            left + scaledWidth,
            top + scaledHeight,
        )
        canvas.drawBitmap(this, null, destination, paint)
        return target
    }

    private companion object {
        const val TAG = "RadikallPlayer"
        const val LIVE_WINDOW_RECOVERY_INTERVAL_MS = 10_000L
        const val POSITION_INTERVAL_MS = 1_000L
        const val PODCAST_INTERVAL_MS = 500L

        /** 空白有多长。不会真的放，只要不是 0。 */
        const val PARKED_DURATION_US = 60_000_000L
    }
}

/**
 * 默认策略断网 3 次（几秒）就判死刑，播放随之停下、服务退出前台。这里放宽到约 3 分钟，
 * 期间播放器一直处于缓冲状态，通知和前台服务都还在，网络一回来就接着放。
 * 次数要留足余量：失败次数在断网期间一直累加，网络刚恢复时（VPN 重连等）常再断一两下，
 * 实机上断网 40 秒、额度 50 秒时，恢复后的第一下抖动就把播放判死了。
 *
 * 但这份宽容只给「连不上」这类错误。服务器已经回了错误码就不一样了：
 * - 401/403 说明令牌失效，重试没用，立刻报错交给 ViewModel 换令牌；
 * - 其它（典型是 404：断网一分钟后，直播窗口已经往前走，手里那段音频在服务器上被删了）
 *   最多重试 [MAX_HTTP_STATUS_RETRIES] 次，然后交给 ViewModel 重新拉流。
 *   实机上曾经对着同一个 404 重试满 3 分钟，网络恢复后过了 3 分钟才出声。
 */
private class LiveStreamLoadErrorPolicy : DefaultLoadErrorHandlingPolicy(MAX_RETRIES) {
    override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
        val error = loadErrorInfo.exception
        if (error is HttpDataSource.InvalidResponseCodeException) {
            if (error.responseCode == 401 || error.responseCode == 403) {
                return C.TIME_UNSET
            }
            if (loadErrorInfo.errorCount > MAX_HTTP_STATUS_RETRIES) {
                return C.TIME_UNSET
            }
        }
        if (super.getRetryDelayMsFor(loadErrorInfo) == C.TIME_UNSET) {
            return C.TIME_UNSET
        }
        return min(loadErrorInfo.errorCount * 1_000L, 5_000L)
    }

    private companion object {
        const val MAX_RETRIES = 40
        const val MAX_HTTP_STATUS_RETRIES = 3
    }
}

/** 回听在系统控件上的样子：多长、播到哪里，拖到某处时要做什么。平时是正在放的那一档，连着听时是整个话题。 */
private class TimefreeWindow(val durationMs: Long, position: Long, val seek: (Long) -> PlayerControlRequest) {
    val positionMs: Long = position.coerceIn(0L, durationMs)
}

/**
 * 交给 MediaSession（通知栏、锁屏、蓝牙、车机）的播放器。
 *
 * 直播时除了暂停、继续都原样转发；暂停、继续交给 ViewModel：再按播放要重新连上直播点，不能从暂停的地方接着放旧的窗口。回听时：
 * - 时长和位置按整档节目报告（radiko 的回听流本身是 15 秒的滑动窗口，原样报的话系统进度条毫无意义）；
 * - 不当成直播、可以拖，后退 15 秒 / 前进 30 秒；
 * - 连着听一个话题时，时长和位置按整个话题算，多出上一档、下一档；
 * - 拖动、后退、前进、暂停、继续都不让 ExoPlayer 在小窗口里自己处理，而是发给 ViewModel 重建会话，
 *   和界面上的进度条、按钮是同一套逻辑。
 *
 * App 自己控制播放时直接操作 ExoPlayer，不经过这一层。
 */
private class SystemControlsPlayer(
    private val player: ExoPlayer,
    /** 用户暂停着，播放器里是一段空白。 */
    private val parked: () -> Boolean,
    private val timefree: () -> TimefreePlayback?,
    private val queue: () -> PlaybackQueue?,
    private val position: () -> Instant?,
    private val request: (PlayerControlRequest) -> Unit,
    /** 正在放播客：进度条、拖动原样转发，暂停和下一集告诉 PodcastPlayer。 */
    private val podcast: () -> Boolean,
    private val podcastHasNext: () -> Boolean,
    private val podcastRequest: (PodcastEvent) -> Unit,
) : ForwardingPlayer(player) {
    private fun window(): TimefreeWindow? {
        val playback = timefree() ?: return null
        val start = parseTokyoCompactTimestamp(playback.program.startAt) ?: return null
        val end = parseTokyoCompactTimestamp(playback.program.endAt) ?: return null
        if (end <= start) return null
        val at = position() ?: playback.seekAt
        queue()?.let { queue ->
            return TimefreeWindow(queue.duration.inWholeMilliseconds, queue.offsetOf(at).inWholeMilliseconds) { PlayerControlRequest.QueueSeek(it.milliseconds) }
        }
        return TimefreeWindow((end - start).inWholeMilliseconds, (at - start).inWholeMilliseconds) { PlayerControlRequest.SeekTo(start + it.milliseconds) }
    }

    /** 连着听时能按的上一档、下一档。 */
    private fun steps(): List<Int> = queue()?.takeIf { window() != null }?.let { queue ->
        buildList {
            if (queue.hasPrevious) addAll(previousCommands)
            if (queue.hasNext) addAll(nextCommands)
        }
    }.orEmpty()

    override fun getDuration(): Long = window()?.durationMs ?: if (parked()) C.TIME_UNSET else super.getDuration()
    override fun getContentDuration(): Long = window()?.durationMs ?: if (parked()) C.TIME_UNSET else super.getContentDuration()
    override fun getCurrentPosition(): Long = window()?.positionMs ?: super.getCurrentPosition()
    override fun getContentPosition(): Long = window()?.positionMs ?: super.getContentPosition()
    override fun getBufferedPosition(): Long = window()?.positionMs ?: super.getBufferedPosition()
    override fun getContentBufferedPosition(): Long = window()?.positionMs ?: super.getContentBufferedPosition()
    // 直播暂停着的时候里面是一段空白，长度没有意义：仍旧当成直播，不画进度条。
    override fun isCurrentMediaItemLive(): Boolean = if (window() != null) false else parked() || super.isCurrentMediaItemLive()
    override fun isCurrentMediaItemDynamic(): Boolean = if (window() != null) false else super.isCurrentMediaItemDynamic()
    override fun isCurrentMediaItemSeekable(): Boolean = window() != null || super.isCurrentMediaItemSeekable()
    override fun getSeekBackIncrement(): Long = if (podcast() || window() != null) 15_000L else super.getSeekBackIncrement()
    override fun getSeekForwardIncrement(): Long = if (podcast() || window() != null) 30_000L else super.getSeekForwardIncrement()

    override fun isCommandAvailable(command: Int): Boolean = getAvailableCommands().contains(command)

    override fun getAvailableCommands(): Player.Commands {
        if (podcast()) {
            // 没有下一集时不列，锁屏上就没有那个键。「上一首」会跳回开头，不要。
            val commands = super.getAvailableCommands().buildUpon().removeAll(*(previousCommands + nextCommands).toIntArray())
            return (if (podcastHasNext()) commands.addAll(*nextCommands.toIntArray()) else commands).build()
        }
        if (window() == null) return super.getAvailableCommands()
        val commands = super.getAvailableCommands().buildUpon()
        // 连着听时只列真的有的那一边；平时照旧。
        if (queue() != null) commands.removeAll(*(previousCommands + nextCommands).toIntArray())
        return commands.addAll(*(timefreeCommands + steps()).toIntArray()).build()
    }

    override fun seekToPrevious() = step(-1) { super.seekToPrevious() }
    override fun seekToPreviousMediaItem() = step(-1) { super.seekToPreviousMediaItem() }
    override fun seekToNext() = step(1) { super.seekToNext() }
    override fun seekToNextMediaItem() = step(1) { super.seekToNextMediaItem() }

    private inline fun step(by: Int, otherwise: () -> Unit) = if (podcast()) {
        if (by > 0) podcastRequest(PodcastEvent.Next) else Unit
    } else if (queue() != null && window() != null) request(PlayerControlRequest.QueueStep(by)) else otherwise()

    override fun seekTo(positionMs: Long) {
        val current = window() ?: return super.seekTo(positionMs)
        request(current.seek(positionMs))
    }

    override fun seekTo(mediaItemIndex: Int, positionMs: Long) {
        val current = window() ?: return super.seekTo(mediaItemIndex, positionMs)
        request(current.seek(positionMs))
    }

    override fun seekBack() {
        if (podcast()) return super.seekTo((super.getCurrentPosition() - 15_000L).coerceAtLeast(0L))
        val current = window() ?: return super.seekBack()
        request(current.seek(current.positionMs - 15_000L))
    }

    override fun seekForward() {
        if (podcast()) return super.seekTo(super.getCurrentPosition() + 30_000L)
        val current = window() ?: return super.seekForward()
        request(current.seek(current.positionMs + 30_000L))
    }

    override fun pause() = if (podcast()) podcastRequest(PodcastEvent.Paused) else request(PlayerControlRequest.Pause)

    override fun play() {
        if (podcast()) podcastRequest(PodcastEvent.Resumed) else if (parked()) request(PlayerControlRequest.Play) else super.play()
    }

    override fun setPlayWhenReady(playWhenReady: Boolean) {
        if (playWhenReady) play() else pause()
    }

    private companion object {
        val timefreeCommands = listOf(
            Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM,
            Player.COMMAND_SEEK_BACK,
            Player.COMMAND_SEEK_FORWARD,
        )
        val previousCommands = listOf(Player.COMMAND_SEEK_TO_PREVIOUS, Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
        val nextCommands = listOf(Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
    }
}
