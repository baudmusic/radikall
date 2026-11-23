package com.radiko.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.radiko.ui.screens.RadikoMotion
import com.radiko.ui.theme.radikoPalette

/**
 * 桌面端的窗口外框（canvas「顶栏 · 每个页面只有一行」）：不再有单独的窗口按钮栏，
 * 每个页面自己的标题行就是窗口顶栏——行尾放 [WindowControls]，整行加上 [dragModifier] 就能拖动窗口。
 * 手机上没有这些，[LocalWindowChrome] 是 null。
 */
@Stable
class WindowChrome(
    val isMaximized: Boolean,
    val onMinimize: () -> Unit,
    val onToggleMaximize: () -> Unit,
    val onClose: () -> Unit,
    /** 按住拖动窗口、双击最大化 / 还原。 */
    val dragModifier: Modifier,
)

val LocalWindowChrome = staticCompositionLocalOf<WindowChrome?> { null }

/** 标题行加上这个就能拖动窗口（手机上什么也不做）。 */
fun Modifier.windowDragArea(chrome: WindowChrome?): Modifier = if (chrome == null) this else then(chrome.dragModifier)

/**
 * 窗口按钮：和 Windows 自带同样粗细的 10dp 细线，墨色；悬停时最小化、最大化变深，关闭变韓紅花。没有色块。
 * [tint] 用来放在舞台（蓝 / 红底）上时换成胡粉白。
 */
@Composable
fun WindowControls(
    modifier: Modifier = Modifier,
    tint: Color = radikoPalette().icon,
) {
    val chrome = LocalWindowChrome.current ?: return
    val palette = radikoPalette()
    Row(modifier = modifier.padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        WindowButton(tint = tint, hoverTint = palette.ink, onClick = chrome.onMinimize) {
            drawLine(it, Offset(0f, size.height * 0.55f), Offset(size.width, size.height * 0.55f), strokeWidth = 1.dp.toPx())
        }
        WindowButton(tint = tint, hoverTint = palette.ink, onClick = chrome.onToggleMaximize) {
            val stroke = Stroke(width = 1.dp.toPx())
            if (chrome.isMaximized) {
                val side = size.width * 0.78f
                val offset = size.width - side
                drawRect(it, topLeft = Offset(offset, 0f), size = Size(side, side), style = stroke)
                drawRect(it, topLeft = Offset(0f, offset), size = Size(side, side), style = stroke)
            } else {
                drawRoundRect(
                    it,
                    size = size,
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(1.2.dp.toPx()),
                    style = stroke,
                )
            }
        }
        WindowButton(tint = tint, hoverTint = palette.accent, onClick = chrome.onClose) {
            drawLine(it, Offset.Zero, Offset(size.width, size.height), strokeWidth = 1.dp.toPx())
            drawLine(it, Offset(size.width, 0f), Offset(0f, size.height), strokeWidth = 1.dp.toPx())
        }
    }
}

@Composable
private fun WindowButton(
    tint: Color,
    hoverTint: Color,
    onClick: () -> Unit,
    drawGlyph: DrawScope.(Color) -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val hovered by interactionSource.collectIsHoveredAsState()
    val color by animateColorAsState(
        targetValue = if (hovered) hoverTint else tint,
        animationSpec = RadikoMotion.color(),
        label = "window_button",
    )
    Box(
        modifier = Modifier
            .size(width = 46.dp, height = 40.dp)
            .hoverable(interactionSource)
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.size(10.dp)) { drawGlyph(color) }
    }
}
