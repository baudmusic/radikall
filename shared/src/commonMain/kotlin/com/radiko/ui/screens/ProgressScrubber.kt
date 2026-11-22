package com.radiko.ui.screens

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.radiko.i18n.appStrings

/**
 * 节目进度条。轨道 4dp，三种深浅：已播放（实心）、已播出可以跳过去（45%）、还没播出（18%）；
 * 轨道上方是歌曲刻度（2×6dp，每首歌开始的位置）。
 *
 * [onSeek] 为 null 时只显示、不能拖（直播状态下回听开关关着就是这样），也不画圆点。
 * 不为 null 时：按住以后手指可以在整个屏幕上左右滑，只看横向位置，最远到 [available]；松手时回调拖到的位置（0–1）。
 * 拖动时的气泡、松手后切到回听，是第 4 步的事。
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
) {
    val strings = appStrings()
    var dragFraction by remember { mutableStateOf<Float?>(null) }
    val currentOnSeek by rememberUpdatedState(onSeek)
    val currentAvailable by rememberUpdatedState(available.coerceIn(0f, 1f))
    val shown = (dragFraction ?: progress).coerceIn(0f, 1f)
    val seekable = onSeek != null

    Column(modifier = modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(30.dp)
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
                                    dragFraction = fractionAt(change.position.x)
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
                            radius = 8.dp.toPx(),
                            center = Offset(size.width * shown, trackTop + trackHeight / 2f),
                        )
                    }
                },
        )
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(startLabel, style = playerTextStyle(12), color = colors.ink2, maxLines = 1)
            Text(endLabel, style = playerTextStyle(12), color = colors.ink2, maxLines = 1)
        }
    }
}
