package com.radiko.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import com.radiko.platform.PlatformEnvironment
import com.radiko.ui.theme.radikoPalette

/**
 * 动效（canvas「动效」）：像 iOS 一样快起慢收，只动大小、位置和颜色，不挪布局。
 * 颜色 0.24 秒、放大和位移 0.32 秒用主曲线；滑块 0.42 秒用滑动曲线；开关圆点用只回弹一点点的弹簧；按下 0.12 秒。
 * Web 端 styles.css 里的 --ease / --ease-slide / --ease-spring 是同样的三条曲线。
 */
object RadikoMotion {
    val Ease = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)
    val EaseSlide = CubicBezierEasing(0.32f, 0.72f, 0f, 1f)

    fun <T> color(): AnimationSpec<T> = tween(durationMillis = 240, easing = Ease)
    fun <T> scale(): AnimationSpec<T> = tween(durationMillis = 320, easing = Ease)
    fun <T> press(): AnimationSpec<T> = tween(durationMillis = 120, easing = Ease)
    fun <T> slide(): AnimationSpec<T> = tween(durationMillis = 420, easing = EaseSlide)
    fun <T> knob(): AnimationSpec<T> = spring(dampingRatio = 0.7f, stiffness = 620f)
}

/** 带细框的东西此刻的样子：细框颜色和缩放比例。 */
@Immutable
data class FrameLook(val border: Color, val scale: Float)

/**
 * 带细框的东西（卡片、地区按钮、▶、主题小图……）共用的交互：
 * 悬停时细框渐变成瑠璃、放大到 [hoverScale]；按下时缩到 [pressScale]。
 * 手机没有悬停，按住时细框也变瑠璃、缩到 98%，松手弹回。[selectedColor] 不为空时（正在收听、当前地区）细框保持这个颜色。
 */
@Composable
fun animatedFrame(
    interactionSource: MutableInteractionSource,
    restColor: Color,
    selectedColor: Color? = null,
    hoverScale: Float = 1.02f,
    pressScale: Float = 0.985f,
): FrameLook {
    val palette = radikoPalette()
    val hovered by interactionSource.collectIsHoveredAsState()
    val pressed by interactionSource.collectIsPressedAsState()
    val touch = !PlatformEnvironment.supportsPointerHover
    val border by animateColorAsState(
        targetValue = when {
            selectedColor != null -> selectedColor
            hovered || (pressed && touch) -> palette.lineHover
            else -> restColor
        },
        animationSpec = RadikoMotion.color(),
        label = "frame_border",
    )
    val scale by animateFloatAsState(
        targetValue = when {
            pressed -> if (touch) minOf(pressScale, 0.98f) else pressScale
            hovered -> hoverScale
            else -> 1f
        },
        animationSpec = if (pressed) RadikoMotion.press() else RadikoMotion.scale(),
        label = "frame_scale",
    )
    return FrameLook(border = border, scale = scale)
}

/** 有鼠标的平台才接悬停事件（手机上 hoverable 没意义）。 */
fun Modifier.hoverIfSupported(interactionSource: MutableInteractionSource): Modifier =
    if (PlatformEnvironment.supportsPointerHover) hoverable(interactionSource) else this

fun Modifier.scaled(scale: Float): Modifier =
    if (scale == 1f) this else graphicsLayer { scaleX = scale; scaleY = scale }

/** 文字和图标：悬停 0.24 秒渐变成韓紅花。 */
@Composable
fun animatedHoverTint(interactionSource: MutableInteractionSource, rest: Color, hover: Color = radikoPalette().accent): Color {
    val hovered by interactionSource.collectIsHoveredAsState()
    val color by animateColorAsState(
        targetValue = if (hovered) hover else rest,
        animationSpec = RadikoMotion.color(),
        label = "hover_tint",
    )
    return color
}
