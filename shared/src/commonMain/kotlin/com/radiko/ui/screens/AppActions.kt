package com.radiko.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.radiko.ui.theme.radikoPalette
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** 各个页面里都可能用到、但要由主页来做的事。 */
internal class AppActions(
    /** 底下冒出一句话，几秒后自己走。 */
    val say: (String) -> Unit = {},
    /** 去设置里填 key。 */
    val openTranslateSettings: () -> Unit = {},
)

internal val LocalAppActions = staticCompositionLocalOf { AppActions() }

/** 一句话的提示。[id] 变了就重新计时。 */
internal data class Notice(val id: Long, val text: String)

@Composable
internal fun BoxScope.NoticeToast(notice: Notice?, bottom: Dp, onDone: () -> Unit) {
    val palette = radikoPalette()
    var shown by remember { mutableStateOf(notice) }
    if (notice != null) shown = notice
    LaunchedEffect(notice?.id) {
        if (notice != null) {
            delay(2_600)
            onDone()
        }
    }
    AnimatedVisibility(
        visible = notice != null,
        enter = fadeIn(tween(240, easing = RadikoMotion.Ease)) + slideInVertically(tween(320, easing = RadikoMotion.Ease)) { it / 2 },
        exit = fadeOut(tween(200)),
        modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = bottom, start = 20.dp, end = 20.dp),
    ) {
        Text(
            text = shown?.text.orEmpty(),
            style = playerTextStyle(14),
            color = palette.page,
            modifier = Modifier
                .widthIn(max = 420.dp)
                .background(palette.ink, RoundedCornerShape(12.dp))
                .padding(horizontal = 16.dp, vertical = 11.dp),
        )
    }
}

/**
 * 手机的返回键一次退一层：每个打开着的菜单、整页、卡片用 [BackLayer] 登记自己，最后打开的先关。
 * MainActivity 的 BackHandler 先问这里，没有才关播放页、换分区。
 */
object BackLayers {
    private val layers = mutableListOf<() -> Unit>()
    private val _canGoBack = MutableStateFlow(false)
    val canGoBack: StateFlow<Boolean> = _canGoBack

    fun goBack() {
        layers.lastOrNull()?.invoke()
    }

    internal fun push(close: () -> Unit) {
        layers += close
        _canGoBack.value = true
    }

    internal fun remove(close: () -> Unit) {
        layers -= close
        _canGoBack.value = layers.isNotEmpty()
    }
}

@Composable
internal fun BackLayer(open: Boolean, onClose: () -> Unit) {
    val latest by rememberUpdatedState(onClose)
    if (!open) return
    DisposableEffect(Unit) {
        val close = { latest() }
        BackLayers.push(close)
        onDispose { BackLayers.remove(close) }
    }
}
