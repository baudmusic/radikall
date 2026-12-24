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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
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
    fun <T> fade(): AnimationSpec<T> = tween(durationMillis = 320, easing = Ease)
    fun <T> slide(): AnimationSpec<T> = tween(durationMillis = 420, easing = EaseSlide)
    fun <T> knob(): AnimationSpec<T> = spring(dampingRatio = 0.7f, stiffness = 620f)

    // 手机端触摸动效（canvas「手机端动效 · 触摸优先」），和 Web 的 --spring-press / --spring-up / --spring-pop 一样。
    /** 手指按下：0.14 秒缩下去。 */
    fun <T> touchPress(): FiniteAnimationSpec<T> = tween(durationMillis = 140, easing = Ease)
    /**
     * 按下缩放的「停稳」门槛。缩放只差 3%，用 animate*AsState 默认的 0.01，回弹的弹簧走 80ms 就算停了，
     * 剩下的一截直接跳过去：回弹看不到，最后还顿一下。animateFloatAsState 会用自己的门槛盖掉弹簧里的，
     * 所以两处都要传。
     */
    const val ScaleThreshold = 0.0005f

    /** 松手回弹（缩放比例）：阻尼 0.55，约 0.52 秒停稳，带一点点回弹。 */
    fun pressRelease(): FiniteAnimationSpec<Float> = spring(dampingRatio = 0.55f, stiffness = 470f, visibilityThreshold = ScaleThreshold)
    /** 迷你播放条弹上来、播放页没拖够时弹回：阻尼 0.75。 */
    fun <T> rise(): FiniteAnimationSpec<T> = spring(dampingRatio = 0.75f, stiffness = 220f)
    /** 选中的台音柱弹出来：阻尼 0.45。 */
    fun <T> pop(): FiniteAnimationSpec<T> = spring(dampingRatio = 0.45f, stiffness = 610f)
    /** 播放页推上来 0.46 秒、收起 0.38 秒，用滑动曲线。 */
    fun <T> sheetOpen(): FiniteAnimationSpec<T> = tween(durationMillis = 460, easing = EaseSlide)
    fun <T> sheetClose(): FiniteAnimationSpec<T> = tween(durationMillis = 380, easing = EaseSlide)
}

/**
 * 主页是不是整个被播放页盖住了。盖住时底下一直循环的小动画（音柱、播放条的滚动字）要停：
 * 看不见也照样每帧重画，手机上开着播放页就一直占大半个核（12-22 小米 14 Ultra 上开着字幕 85%，停掉以后 32%）。
 */
internal val LocalHomeCovered = staticCompositionLocalOf<State<Boolean>> { mutableStateOf(false) }

/** 没有悬停的平台（手机）：用触摸动效，不用悬停动效。 */
internal val touchMotion: Boolean
    get() = !PlatformEnvironment.supportsPointerHover

/**
 * 带细框的东西此刻的样子：细框颜色和缩放比例。两个值都是读的时候才取动画的当前值：
 * 用 [scaled]（在 graphicsLayer 里读）和 [frameBorder]（在绘制时读），按下、松手的动画每一帧只改图层、重画细框，
 * 不让整张卡片跟着重组（以前在组合时读，手机上按一下卡片，动画的每一帧都要把整张卡片重组一遍）。
 */
@Stable
class FrameLook internal constructor(
    private val borderState: State<Color>,
    private val scaleState: State<Float>,
) {
    val border: Color get() = borderState.value
    val scale: Float get() = scaleState.value
}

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
    val border = animateColorAsState(
        targetValue = when {
            selectedColor != null -> selectedColor
            pressed && touch -> palette.ink.copy(alpha = 0.42f)
            hovered -> palette.lineHover
            else -> restColor
        },
        animationSpec = RadikoMotion.color(),
        label = "frame_border",
    )
    val scale = animateFloatAsState(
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
        visibilityThreshold = RadikoMotion.ScaleThreshold,
        label = "frame_scale",
    )
    return remember(border, scale) { FrameLook(border, scale) }
}

/** 按 [frame] 此刻的比例缩放。在 graphicsLayer 里读，动画时不重组。 */
fun Modifier.scaled(frame: FrameLook): Modifier = graphicsLayer {
    val value = frame.scale
    scaleX = value
    scaleY = value
}

/** 按 [scale]（[animatedPressScale] 的结果）此刻的比例缩放。在 graphicsLayer 里读，动画时不重组。 */
fun Modifier.scaled(scale: State<Float>): Modifier = graphicsLayer {
    val value = scale.value
    scaleX = value
    scaleY = value
}

/**
 * [frame] 的细框，宽 [width]。和 [androidx.compose.foundation.border] 画得一样（整条线在边界里面、画在内容上面），
 * 只是颜色在绘制时才读：颜色动画每一帧只重画，不重组。
 */
fun Modifier.frameBorder(width: Dp, frame: FrameLook, shape: Shape): Modifier = drawWithCache {
    val strokeWidth = width.toPx()
    val half = strokeWidth / 2f
    val stroke = Stroke(strokeWidth)
    when (val outline = shape.createOutline(size, layoutDirection, this)) {
        is Outline.Rounded -> {
            val box = outline.roundRect
            fun CornerRadius.inset() = CornerRadius((x - half).coerceAtLeast(0f), (y - half).coerceAtLeast(0f))
            val path = Path().apply {
                addRoundRect(
                    RoundRect(
                        left = box.left + half,
                        top = box.top + half,
                        right = box.right - half,
                        bottom = box.bottom - half,
                        topLeftCornerRadius = box.topLeftCornerRadius.inset(),
                        topRightCornerRadius = box.topRightCornerRadius.inset(),
                        bottomRightCornerRadius = box.bottomRightCornerRadius.inset(),
                        bottomLeftCornerRadius = box.bottomLeftCornerRadius.inset(),
                    ),
                )
            }
            onDrawWithContent {
                drawContent()
                drawPath(path, frame.border, style = stroke)
            }
        }
        is Outline.Rectangle -> onDrawWithContent {
            drawContent()
            drawRect(frame.border, topLeft = Offset(half, half), size = Size(size.width - strokeWidth, size.height - strokeWidth), style = stroke)
        }
        is Outline.Generic -> onDrawWithContent {
            drawContent()
            drawOutline(outline, frame.border, style = stroke)
        }
    }
}

/**
 * 不带细框的按钮（播放键、前进后退、翻页箭头）：悬停放大到 [hoverScale]，按下缩到 [pressScale]。
 * 手机上（canvas「手机端动效」第 6 条）：按下缩到 88%，松手用弹簧弹回。
 * 返回动画的 State，交给 [scaled] 在 graphicsLayer 里读（动画时不重组）。
 */
@Composable
fun animatedPressScale(
    interactionSource: MutableInteractionSource,
    hoverScale: Float,
    pressScale: Float,
    enabled: Boolean = true,
): State<Float> {
    val hovered by interactionSource.collectIsHoveredAsState()
    val touch = touchMotion
    val pressed by if (touch) interactionSource.collectIsPressedForMotion() else interactionSource.collectIsPressedAsState()
    return animateFloatAsState(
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
        visibilityThreshold = RadikoMotion.ScaleThreshold,
        label = "press_scale",
    )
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
    val platform = rememberPlatformTouchHaptic()
    return remember(haptic, platform) {
        {
            if (touchMotion) {
                if (platform != null) platform() else haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            }
        }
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
    // 同一个 Modifier 实例：不然每次重组都是新的，卡片永远跳不过重组（点一下卡片，整屏卡片都要重组一遍）。
    val layer = remember(progress) {
        Modifier.graphicsLayer {
            val value = progress.value
            alpha = value
            translationY = (1f - value) * 12.dp.toPx()
        }
    }
    return this.then(layer)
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
