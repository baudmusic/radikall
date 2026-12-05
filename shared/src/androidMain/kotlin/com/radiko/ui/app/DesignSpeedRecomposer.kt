package com.radiko.ui.app

import android.content.Context
import android.provider.Settings
import android.view.View
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.platform.createLifecycleAwareWindowRecomposer
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver

/**
 * 给整个界面用的 Recomposer，和 Compose 默认的一样（跟着生命周期暂停、销毁），只是动效不跟系统的
 * 「动画程序时长缩放」（开发者选项）走，按设计的速度播：网页（Chrome 不理这个设置）和桌面都是设计速度，
 * 手机上设成 0.5× 时原生的按下、回弹、播放页全都快一倍，和网页的手感对不上。
 * 系统把动画关掉（0）时照样关掉。
 *
 * 用法：`setContent(parent = window.decorView.createDesignSpeedRecomposer(lifecycle)) { … }`
 */
@OptIn(ExperimentalComposeUiApi::class)
fun View.createDesignSpeedRecomposer(lifecycle: Lifecycle): Recomposer {
    val scale = DesignMotionDurationScale()
    scale.update(context)
    // 从系统设置回来时（ON_START）重新看一眼：动画是不是被关掉了。
    lifecycle.addObserver(
        LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_START) scale.update(context)
        },
    )
    return createLifecycleAwareWindowRecomposer(coroutineContext = scale, lifecycle = lifecycle)
}

private class DesignMotionDurationScale : MotionDurationScale {
    override var scaleFactor by mutableFloatStateOf(1f)
        private set

    fun update(context: Context) {
        val system = Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        scaleFactor = if (system == 0f) 0f else 1f
    }
}
