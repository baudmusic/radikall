package com.radiko.android

import com.radiko.platform.PlatformReminderScheduler
import androidx.activity.result.contract.ActivityResultContracts
import android.content.Intent
import android.Manifest
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import com.radiko.ui.screens.BackLayers
import com.radiko.ui.screens.HomeBackNavigation
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.radiko.platform.AndroidPlatformContext
import com.radiko.platform.AppForeground
import com.radiko.ui.app.RadikallAppLifecycle
import com.radiko.ui.app.RadikallAppRoot
import com.radiko.ui.app.createDesignSpeedRecomposer
import com.radiko.ui.viewmodel.RadikoAppGraph
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

class MainActivity : ComponentActivity() {
    // 开播提醒的通知权限（Android 13+）：第一次设提醒时请求。
    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AndroidPlatformContext.initialize(applicationContext)
        PlatformReminderScheduler.permissionRequester = {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        playStationFromIntent(intent)

        // 动效按设计的速度走，不跟开发者选项里的「动画程序时长缩放」（见 createDesignSpeedRecomposer）。
        setContent(parent = window.decorView.createDesignSpeedRecomposer(lifecycle)) {
            val nowPlayingViewModel = remember { RadikoAppGraph.nowPlayingViewModel }
            val nowPlayingState by nowPlayingViewModel.state.collectAsState()
            val lifecycleOwner = LocalLifecycleOwner.current
            var isSettingsVisible by remember { mutableStateOf(false) }

            DisposableEffect(lifecycleOwner) {
                val observer = LifecycleEventObserver { _, event ->
                    when (event) {
                        Lifecycle.Event.ON_START -> {
                            AppForeground.set(true)
                            RadikallAppLifecycle.onAppEnteredForeground()
                        }
                        Lifecycle.Event.ON_STOP -> {
                            AppForeground.set(false)
                            RadikallAppLifecycle.onAppEnteredBackground()
                        }
                        else -> Unit
                    }
                }
                lifecycleOwner.lifecycle.addObserver(observer)
                onDispose {
                    lifecycleOwner.lifecycle.removeObserver(observer)
                }
            }

            val homeCanGoBack by HomeBackNavigation.canGoBack.collectAsState()
            val layersCanGoBack by BackLayers.canGoBack.collectAsState()
            BackHandler(enabled = isSettingsVisible || nowPlayingState.isVisible || homeCanGoBack || layersCanGoBack) {
                when {
                    isSettingsVisible -> isSettingsVisible = false
                    // 一次退一层：整页字幕这些开在播放页上面的先关。
                    layersCanGoBack -> BackLayers.goBack()
                    // 完整节目表叠在播放页上：先关节目表，回到播放页。
                    nowPlayingState.isScheduleVisible -> nowPlayingViewModel.hideSchedule()
                    nowPlayingState.isVisible -> nowPlayingViewModel.hide()
                    // 主页：先关开播提醒卡片，再从「搜索」「我的」回到「电台」。
                    else -> HomeBackNavigation.goBack()
                }
            }

            RadikallAppRoot(
                isSettingsVisible = isSettingsVisible,
                onSettingsVisibilityChange = { isSettingsVisible = it },
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        playStationFromIntent(intent)
    }

    /** 点了开播提醒的通知：直接开始听这个台的直播。 */
    private fun playStationFromIntent(intent: Intent?) {
        // 点了「有新的一集」的通知：打开那个播客。
        intent?.getStringExtra(PlatformReminderScheduler.EXTRA_OPEN_PODCAST)?.let { channelId ->
            intent.removeExtra(PlatformReminderScheduler.EXTRA_OPEN_PODCAST)
            RadikoAppGraph.podcastToOpen.value = channelId
        }
        val stationId = intent?.getStringExtra(PlatformReminderScheduler.EXTRA_PLAY_STATION) ?: return
        intent.removeExtra(PlatformReminderScheduler.EXTRA_PLAY_STATION)
        RadikoAppGraph.playerViewModel.playStation(stationId)
    }
}
