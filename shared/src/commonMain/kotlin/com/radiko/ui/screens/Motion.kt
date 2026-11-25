package com.radiko.ui.screens

import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.State
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import com.radiko.platform.PlatformEnvironment
import com.radiko.ui.theme.radikoPalette
import kotlin.time.TimeSource
import kotlinx.coroutines.delay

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

    // 手机端触摸动效（canvas「手机端动效 · 触摸优先」），和 Web 的 --spring-press / --spring-up / --spring-pop 一样。
    /** 手指按下：0.14 秒缩下去。 */
    fun <T> touchPress(): FiniteAnimationSpec<T> = tween(durationMillis = 140, easing = Ease)
    /** 松手回弹：阻尼 0.55，约 0.52 秒停稳，带一点点回弹。 */
    fun <T> pressRelease(): FiniteAnimationSpec<T> = spring(dampingRatio = 0.55f, stiffness = 470f)
    /** 迷你播放条弹上来、播放页没拖够时弹回：阻尼 0.75。 */
    fun <T> rise(): FiniteAnimationSpec<T> = spring(dampingRatio = 0.75f, stiffness = 220f)
    /** 选中的台音柱弹出来：阻尼 0.45。 */
    fun <T> pop(): FiniteAnimationSpec<T> = spring(dampingRatio = 0.45f, stiffness = 610f)
    /** 播放页推上来 0.46 秒、收起 0.38 秒，用滑动曲线。 */
    fun <T> sheetOpen(): FiniteAnimationSpec<T> = tween(durationMillis = 460, easing = EaseSlide)
    fun <T> sheetClose(): FiniteAnimationSpec<T> = tween(durationMillis = 380, easing = EaseSlide)
}

/** 没有悬停的平台（手机）：用触摸动效，不用悬停动效。 */
internal val touchMotion: Boolean
    get() = !PlatformEnvironment.supportsPointerHover

/** 带细框的东西此刻的样子：细框颜色和缩放比例。 */
@Immutable
data class FrameLook(val border: Color, val scale: Float)

/**
 * 带细框的东西（卡片、地区按钮、▶、主题小图……）共用的交互：
 * 悬停时细框渐变成瑠璃、放大到 [hoverScale]；按下时缩到 [pressScale]。
 * 手机没有悬停（canvas「手机端动效」第 1、2 条）：按住时缩到 97%、墨色细框加深一级（不变蓝），松手用弹簧回弹。
 * 按下延迟、滑动取消由 clickable 自己处理（在可滚动的列表里按下会等一下，开始滚动就取消）。
 * [selectedColor] 不为空时（正在收听、当前地区）细框保持这个颜色。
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
    val touch = !PlatformEnvironment.supportsPointerHover
    val pressed by if (touch) interactionSource.collectIsPressedForMotion() else interactionSource.collectIsPressedAsState()
    val border by animateColorAsState(
        targetValue = when {
            selectedColor != null -> selectedColor
            pressed && touch -> palette.ink.copy(alpha = 0.42f)
            hovered -> palette.lineHover
            else -> restColor
        },
        animationSpec = RadikoMotion.color(),
        label = "frame_border",
    )
    val scale by animateFloatAsState(
        targetValue = when {
            pressed -> if (touch) minOf(pressScale, 0.97f) else pressScale
            hovered -> hoverScale
            else -> 1f
        },
        animationSpec = when {
            touch -> if (pressed) RadikoMotion.touchPress() else RadikoMotion.pressRelease()
            pressed -> RadikoMotion.press()
            else -> RadikoMotion.scale()
        },
        label = "frame_scale",
    )
    return FrameLook(border = border, scale = scale)
}

/**
 * 不带细框的按钮（播放键、前进后退、翻页箭头）：悬停放大到 [hoverScale]，按下缩到 [pressScale]。
 * 手机上（canvas「手机端动效」第 6 条）：按下缩到 88%，松手用弹簧弹回。
 */
@Composable
fun animatedPressScale(
    interactionSource: MutableInteractionSource,
    hoverScale: Float,
    pressScale: Float,
    enabled: Boolean = true,
): Float {
    val hovered by interactionSource.collectIsHoveredAsState()
    val touch = touchMotion
    val pressed by if (touch) interactionSource.collectIsPressedForMotion() else interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = when {
            // 按下以后按钮马上变成「加载中」（不可点）也要把这一下弹跳放完；不可用的按钮本来就按不下去。
            pressed -> if (touch) 0.88f else pressScale
            !enabled -> 1f
            hovered -> hoverScale
            else -> 1f
        },
        animationSpec = when {
            touch -> if (pressed) tween(durationMillis = 100, easing = RadikoMotion.Ease) else RadikoMotion.pressRelease()
            pressed -> RadikoMotion.press()
            else -> RadikoMotion.scale()
        },
        label = "press_scale",
    )
    return scale
}

/** 不带细框的文字链接（「展开全文」「N 首歌」「完整节目表 ›」）：悬停 0.24 秒变浅到 72%。 */
@Composable
fun animatedHoverAlpha(interactionSource: MutableInteractionSource, hover: Float = 0.72f): Float {
    val hovered by interactionSource.collectIsHoveredAsState()
    val alpha by animateFloatAsState(
        targetValue = if (hovered) hover else 1f,
        animationSpec = RadikoMotion.color(),
        label = "hover_alpha",
    )
    return alpha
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

/**
 * 轻触感（按下播放键、选台、开关切换、拖过歌曲刻度）。只在手机上震；桌面上什么都不做。
 * Android 上是系统的轻微「咔哒」。
 */
@Composable
fun rememberTouchHaptic(): () -> Unit {
    val haptic = LocalHapticFeedback.current
    return remember(haptic) {
        { if (touchMotion) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
    }
}

/**
 * 换地区、第一次加载时（canvas「手机端动效」第 7 条）：前 8 张卡片依次淡入并上移 12dp，每张错开 35ms；后面的直接出现。
 * [startedAt] 是这一批卡片开始出现的时刻；已经过了自己那一段的卡片（比如滚出去又滚回来）不再动。只在手机上。
 */
@Composable
fun Modifier.staggeredEnter(index: Int, startedAt: TimeSource.Monotonic.ValueTimeMark?): Modifier {
    if (!touchMotion || startedAt == null || index !in 0 until 8) return this
    val delayMillis = index * 35L
    val progress = remember(startedAt) {
        Animatable(if (startedAt.elapsedNow().inWholeMilliseconds > delayMillis + 380) 1f else 0f)
    }
    LaunchedEffect(startedAt) {
        val wait = delayMillis - startedAt.elapsedNow().inWholeMilliseconds
        if (wait > 0) delay(wait)
        progress.animateTo(1f, tween(durationMillis = 380, easing = RadikoMotion.Ease))
    }
    return graphicsLayer {
        val value = progress.value
        alpha = value
        translationY = (1f - value) * 12.dp.toPx()
    }
}

/** 播放页往下拖的位移（px）：播放页跟着手指走，主页按它退回来。 */
@Stable
class SheetDragState {
    var offset by mutableFloatStateOf(0f)
}

/**
 * 播放页往下拖收起（canvas「手机端动效」第 5 条）：页面滚到最顶上以后再往下拉，多出来的距离给播放页，页面跟着手指走；
 * 往回推时先把播放页推回去再滚动。松手时拖过 150dp 或者往下甩就收起，否则用弹簧弹回。
 */
@Composable
fun rememberSheetDragConnection(state: SheetDragState, onDismiss: () -> Unit): NestedScrollConnection {
    val density = LocalDensity.current
    val dismissPx = with(density) { 150.dp.toPx() }
    val flingPx = with(density) { 500.dp.toPx() }
    val currentDismiss = rememberUpdatedState(onDismiss)
    return remember(state, dismissPx, flingPx) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput || available.y >= 0f || state.offset <= 0f) return Offset.Zero
                val consumed = maxOf(available.y, -state.offset)
                state.offset += consumed
                return Offset(0f, consumed)
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput || available.y <= 0f) return Offset.Zero
                state.offset += available.y
                return Offset(0f, available.y)
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (state.offset <= 0f) return Velocity.Zero
                if (state.offset > dismissPx || available.y > flingPx) {
                    currentDismiss.value()
                } else {
                    animate(state.offset, 0f, animationSpec = RadikoMotion.rise()) { value, _ -> state.offset = value }
                }
                return available
            }
        }
    }
}

/**
 * 按下状态，但每次按下至少保持 [minimumMillis]（canvas「手机端动效」第 1 条：即按即有）。
 * 列表里的卡片要等手指抬起才知道不是在滑动，快速轻点时「按下」「松开」几乎同时到，
 * 不补这一下就看不到缩下去再弹回来。滑动造成的取消（Cancel）马上松开，不补。
 */
@Composable
fun InteractionSource.collectIsPressedForMotion(minimumMillis: Long = 120L): State<Boolean> {
    val pressed = remember(this) { mutableStateOf(false) }
    LaunchedEffect(this) {
        val presses = mutableListOf<PressInteraction.Press>()
        var pressedAt = TimeSource.Monotonic.markNow()
        var releaseJob: Job? = null
        interactions.collect { interaction ->
            when (interaction) {
                is PressInteraction.Press -> {
                    presses += interaction
                    releaseJob?.cancel()
                    if (!pressed.value) pressedAt = TimeSource.Monotonic.markNow()
                    pressed.value = true
                }
                is PressInteraction.Release -> {
                    presses -= interaction.press
                    if (presses.isEmpty()) {
                        val wait = minimumMillis - pressedAt.elapsedNow().inWholeMilliseconds
                        if (wait <= 0) {
                            pressed.value = false
                        } else {
                            releaseJob = launch {
                                delay(wait)
                                if (presses.isEmpty()) pressed.value = false
                            }
                        }
                    }
                }
                is PressInteraction.Cancel -> {
                    presses -= interaction.press
                    if (presses.isEmpty()) {
                        releaseJob?.cancel()
                        pressed.value = false
                    }
                }
            }
        }
    }
    return pressed
}

/**
 * 加载出来的内容换了（[key] 变了）：新内容从透明 0.32 秒淡入，不再「啪」地冒出来。第一次出现时不动。
 * 用在节目名、简介、日志这些等网络回来才有的东西上。
 */
@Composable
fun Modifier.fadeInOnChange(key: Any?): Modifier {
    val alpha = remember { Animatable(1f) }
    val shown = remember { mutableStateOf(key) }
    LaunchedEffect(key) {
        if (shown.value != key) {
            shown.value = key
            alpha.snapTo(0f)
            alpha.animateTo(1f, tween(durationMillis = 320, easing = RadikoMotion.Ease))
        }
    }
    return graphicsLayer { this.alpha = alpha.value }
}
