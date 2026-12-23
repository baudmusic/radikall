package com.radiko.ui.screens

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.ui.unit.IntOffset
import com.radiko.i18n.appStrings
import com.radiko.tour.TipId
import kotlin.math.roundToInt

/**
 * 节目进度条。轨道 4dp，三种深浅：已播放（实心）、已播出可以跳过去（45%）、还没播出（18%）；
 * 轨道上方是歌曲刻度（2×6dp，每首歌开始的位置）。
 *
 * [onSeek] 为 null 时只显示、不能拖（回听开关关着就是这样），也不画圆点。
 * 不为 null 时：按住以后手指可以在整个屏幕上左右滑，只看横向位置，最远到 [available]；松手时回调拖到的位置（0–1）。
 * 拖动时在手指上方显示气泡（[describe]）：那一刻的时间、当时在放的歌、比直播晚多少。
 */
@Composable
internal fun ProgressScrubber(
    progress: Float,
    onSeek: ((Float) -> Unit)?,
    colors: HeroColors,
    modifier: Modifier = Modifier,
    available: Float = progress,
    ticks: List<Float> = emptyList(),
    startLabel: String = "",
    endLabel: String = "",
    valueText: String = "",
    describe: ((Float) -> ScrubBubble)? = null,
) {
    val strings = appStrings()
    // 新版导览：小纸条讲进度条时演示往回拖；用户真的按下去拖了，这一条就不用再教。
    val tour = LocalTour.current
    val currentTour by rememberUpdatedState(tour)
    var dragFraction by remember { mutableStateOf<Float?>(null) }
    val currentOnSeek by rememberUpdatedState(onSeek)
    val currentAvailable by rememberUpdatedState(available.coerceIn(0f, 1f))
    val shown = (dragFraction ?: progress).coerceIn(0f, 1f)
    val seekable = onSeek != null

    var trackWidth by remember { mutableStateOf(0) }
    // 手机上拖过一首歌的开头时轻轻一震（canvas「手机端动效」第 8 条）。
    val haptic = rememberTouchHaptic()
    val currentTicks by rememberUpdatedState(ticks)
    // 圆点：悬停在进度条上时稍大，按住拖动时再大一点（0.32 秒，主曲线）；手机上按住时从 8 变 12，手指挡不住。
    val trackInteraction = remember { MutableInteractionSource() }
    val trackHovered by trackInteraction.collectIsHoveredAsState()
    val thumbRadius by animateDpAsState(
        targetValue = when {
            dragFraction != null -> if (touchMotion) 12.dp else 10.dp
            trackHovered && seekable -> 9.dp
            else -> 8.dp
        },
        animationSpec = RadikoMotion.scale(),
        label = "scrubber_thumb",
    )

    Column(modifier = modifier.fillMaxWidth()) {
        Box(modifier = Modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(30.dp)
                .onSizeChanged { trackWidth = it.width }
                .hoverIfSupported(trackInteraction)
                .semantics {
                    contentDescription = strings.programProgress
                    if (valueText.isNotBlank()) stateDescription = valueText
                    progressBarRangeInfo = ProgressBarRangeInfo(shown, 0f..1f)
                    if (seekable) {
                        setProgress { target ->
                            currentOnSeek?.invoke(target.coerceIn(0f, currentAvailable))
                            true
                        }
                    }
                }
                .then(
                    if (seekable) {
                        Modifier.pointerInput(Unit) {
                            awaitEachGesture {
                                val down = awaitFirstDown()
                                currentTour?.done(TipId.Scrub)
                                fun fractionAt(x: Float) = (x / size.width).coerceIn(0f, currentAvailable)
                                dragFraction = fractionAt(down.position.x)
                                down.consume()
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                    if (!change.pressed) {
                                        dragFraction?.let { currentOnSeek?.invoke(it) }
                                        break
                                    }
                                    val previous = dragFraction
                                    val next = fractionAt(change.position.x)
                                    if (previous != null && currentTicks.any { (it - previous) * (it - next) < 0f }) {
                                        haptic()
                                    }
                                    dragFraction = next
                                    change.consume()
                                }
                                dragFraction = null
                            }
                        }
                    } else {
                        Modifier
                    },
                )
                .drawBehind {
                    val trackTop = 13.dp.toPx()
                    val trackHeight = 4.dp.toPx()
                    val radius = CornerRadius(trackHeight / 2f)
                    fun track(fraction: Float, color: Color) {
                        if (fraction <= 0f) return
                        drawRoundRect(
                            color = color,
                            topLeft = Offset(0f, trackTop),
                            size = Size(size.width * fraction.coerceIn(0f, 1f), trackHeight),
                            cornerRadius = radius,
                        )
                    }
                    track(1f, colors.trackUnavailable)
                    track(available, colors.trackAvailable)
                    track(shown, colors.ink)

                    val tickWidth = 2.dp.toPx()
                    ticks.forEach { tick ->
                        drawRoundRect(
                            color = colors.ink2,
                            topLeft = Offset(size.width * tick - tickWidth / 2f, 4.dp.toPx()),
                            size = Size(tickWidth, 6.dp.toPx()),
                            cornerRadius = CornerRadius(1.dp.toPx()),
                        )
                    }
                    if (seekable) {
                        drawCircle(
                            color = colors.ink,
                            radius = thumbRadius.toPx(),
                            center = Offset(size.width * shown, trackTop + trackHeight / 2f),
                        )
                    }
                },
        )
            // 小纸条挂在圆点上（只是一个看不见的 16dp 方块，跟着圆点走）。
            if (seekable && trackWidth > 0) {
                Box(
                    modifier = Modifier
                        .offset { IntOffset((trackWidth * shown).roundToInt() - 8.dp.roundToPx(), 7.dp.roundToPx()) }
                        .size(16.dp)
                        .tourAnchor(TipId.Scrub, enabled = seekable),
                )
            }
            val demoTo = (progress - 0.2f).coerceIn(minOf(0.04f, progress), available.coerceIn(0f, 1f))
            if (tour?.active == TipId.Scrub && seekable && dragFraction == null && trackWidth > 0 && progress - demoTo > 0.03f) {
                ScrubDemo(from = progress, to = demoTo, trackWidth = trackWidth, bubble = describe?.invoke(demoTo), colors = colors, touch = touchMotion)
            }
            val fraction = dragFraction
            if (fraction != null && describe != null) {
                ScrubBubbleView(bubble = describe(fraction), fraction = fraction, trackWidth = trackWidth, colors = colors)
            }
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(startLabel, style = playerTextStyle(12), color = colors.ink2, maxLines = 1)
            Text(endLabel, style = playerTextStyle(12), color = colors.ink2, maxLines = 1)
        }
    }
}

/** 拖动进度条时气泡里的三行：那一刻（HH:mm:ss）、当时在放的歌、比直播晚多少（或者哪一天）。 */
internal data class ScrubBubble(
    val time: String,
    val song: String?,
    val note: String,
)

/**
 * 气泡跟着手指走，画在进度条上方；越靠右越往左对齐，不超出进度条两端。
 * 自己不占位置（layout 尺寸是 0），不会把进度条往下挤。
 */
@Composable
private fun ScrubBubbleView(bubble: ScrubBubble, fraction: Float, trackWidth: Int, colors: HeroColors) {
    Column(
        modifier = Modifier
            .zIndex(1f)
            .layout { measurable, constraints ->
                val placeable = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
                layout(0, 0) {
                    val x = (trackWidth * fraction - placeable.width * fraction).roundToInt()
                    // 手机上气泡放在手指上方 44dp（手指按在进度条中间，会挡住下面的东西）。
                    val gap = if (touchMotion) 29.dp else 4.dp
                    placeable.place(x, -placeable.height - gap.roundToPx())
                }
            }
            .widthIn(max = 260.dp)
            .background(colors.ink, RoundedCornerShape(10.dp))
            .padding(horizontal = 11.dp, vertical = 7.dp),
        verticalArrangement = Arrangement.spacedBy(1.dp),
    ) {
        Text(bubble.time, style = playerTextStyle(15, FontWeight.SemiBold), color = colors.background, maxLines = 1)
        bubble.song?.let {
            Text(it, style = playerTextStyle(12), color = colors.background, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(bubble.note, style = playerTextStyle(12), color = colors.background, maxLines = 1)
    }
}
