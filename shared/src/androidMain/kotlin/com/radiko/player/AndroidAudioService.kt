package com.radiko.player

import android.R
import android.content.Intent
import android.os.Handler
import android.os.Looper
import androidx.media3.common.Player
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService

/**
 * 只负责前台通知和系统媒体控件。MediaSession 和 ExoPlayer 都归 [AndroidExoRadioPlayer] 所有，
 * 这里只挂上/摘下，**绝不 release**。
 *
 * 暂停或播放出错后服务会退出前台，App 在后台待一会儿系统就会把它回收（onDestroy）。
 * 以前 onDestroy 顺手把会话 release 了，播放器手里却还拿着这个已释放的会话；
 * 回到 App 再按播放时，它被交给新起的服务，addSession 直接抛异常，App 闪退。
 */
class AndroidAudioService : MediaSessionService() {
    private var mediaSession: MediaSession? = null

    /** 暂停以后还留在前台；到时间了退出前台，由系统回收，通知也就没了。 */
    private var holding = false
    private val handler = Handler(Looper.getMainLooper())
    private val letGo = Runnable {
        holding = false
        mediaSession?.let { onUpdateNotification(it, false) }
    }

    override fun onCreate() {
        super.onCreate()
        instance = this
        setMediaNotificationProvider(
            DefaultMediaNotificationProvider(this).apply {
                setSmallIcon(R.drawable.ic_media_play)
            },
        )
        pendingSession?.let(::attachSession)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? =
        mediaSession

    /**
     * media3 一暂停就让服务退出前台，App 在后台时系统约一分钟后就把服务回收，媒体控件跟着消失
     * （实机：12:38:48 暂停，12:39:58 `am_stop_idle_service`）。暂停后先在前台多留 [HOLD_MS]。
     */
    override fun onUpdateNotification(session: MediaSession, startInForegroundRequired: Boolean) {
        val paused = !startInForegroundRequired && isSessionAdded(session) &&
            !session.player.playWhenReady && session.player.playbackState != Player.STATE_IDLE
        if (!paused) {
            holding = false
            handler.removeCallbacks(letGo)
        } else if (!holding && wasForeground) {
            holding = true
            handler.postDelayed(letGo, HOLD_MS)
        }
        wasForeground = startInForegroundRequired
        super.onUpdateNotification(session, startInForegroundRequired || holding)
    }

    /** 上一次更新时是不是在放：只有从「在放」变成「暂停」才开始计时。 */
    private var wasForeground = false

    fun attachSession(session: MediaSession) {
        if (mediaSession === session) {
            pendingSession = null
            return
        }
        mediaSession?.let(::removeSession)
        mediaSession = session
        addSession(session)
        pendingSession = null
    }

    fun detachSession(session: MediaSession?) {
        if (mediaSession === session) {
            session?.let(::removeSession)
            mediaSession = null
        }
        if (pendingSession === session) {
            pendingSession = null
        }
    }

    /** 从最近任务里划掉：停下，媒体控件也收掉。先摘下会话，不然暂停会让服务又留在前台。 */
    override fun onTaskRemoved(rootIntent: Intent?) {
        val session = mediaSession
        session?.let(::detachSession)
        session?.player?.pause()
        stopSelf()
    }

    override fun onDestroy() {
        handler.removeCallbacks(letGo)
        mediaSession?.let(::removeSession)
        mediaSession = null
        if (instance === this) {
            instance = null
        }
        super.onDestroy()
    }

    companion object {
        /** 和 media3 新版本的默认值一样。 */
        private const val HOLD_MS = 10 * 60_000L

        @Volatile
        var instance: AndroidAudioService? = null

        @Volatile
        private var pendingSession: MediaSession? = null

        fun registerSession(session: MediaSession) {
            pendingSession = session
            instance?.attachSession(session)
        }

        fun unregisterSession(session: MediaSession?) {
            instance?.detachSession(session)
            if (pendingSession === session) {
                pendingSession = null
            }
        }
    }
}
