package com.radiko.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.unit.dp
import com.radiko.subtitles.RowColor
import com.radiko.subtitles.SCORE_CELL
import com.radiko.subtitles.SCORE_GAP
import com.radiko.subtitles.ScoreClock
import com.radiko.subtitles.ScoreLayout
import com.radiko.subtitles.engine.Onset
import com.radiko.ui.theme.radikoPalette
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.min
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay

/** 画面往左走的速度（dp / 秒）。 */
private const val SPEED = 88f

/** 「现在」在画面的什么位置：左边是响过的（实色），右边是就要来的（细框）。 */
private const val NOW_AT = 0.56f

/** 刚分析出来的音这么久淡入。 */
private const val BORN_MS = 400.0

/**
 * 放歌时的动画：歌里真的响的每个音是一块，从右边走来时是细框，响的那一刻变成实色，然后走出画面。
 * 位置跟着播放器，暂停时画面也停住；系统关了动画时只画一帧，不动。
 */
@Composable
internal fun MusicScore(
    /** 音乐段里的音，按时间排好。 */
    onsets: () -> List<Onset>,
    position: () -> Long?,
    isPlaying: Boolean,
    live: Boolean,
    /** 5 或 10 行。 */
    rows: Int,
    modifier: Modifier = Modifier,
) {
    val dark = radikoPalette().isDark
    val colors = remember(live, dark, rows) { RowColor.rows(live, dark, rows) }
    val playing by rememberUpdatedState(isPlaying)
    val latestPosition by rememberUpdatedState(position)
    val latestOnsets by rememberUpdatedState(onsets)
    val clock = remember { ScoreClock() }
    /** 画面的时间：每走一帧变一次，画布跟着重画。 */
    val frame = remember { mutableDoubleStateOf(Double.NaN) }
    val holder = remember(rows) { arrayOfNulls<ScoreLayout>(1) }
    LaunchedEffect(Unit) {
        if (currentCoroutineContext()[MotionDurationScale]?.scaleFactor == 0f) {
            while (true) {
                latestPosition()?.let {
                    clock.step(it.toDouble(), 5_000.0, playing = false)
                    frame.doubleValue = it.toDouble()
                }
                delay(5_000)
            }
        }
        var previous = 0L
        while (true) {
            withFrameNanos { time ->
                val elapsed = if (previous == 0L) 0.0 else min(200.0, (time - previous) / 1e6)
                previous = time
                val at = latestPosition()?.toDouble() ?: return@withFrameNanos
                clock.step(at, elapsed, playing)
                frame.doubleValue = time / 1e6
            }
        }
    }
    Canvas(modifier) {
        val time = frame.doubleValue
        val now = clock.shown
        if (time.isNaN() || now.isNaN() || size.height <= 0f) return@Canvas
        val block = size.height / (rows + (rows - 1) * SCORE_GAP)
        val perMs = SPEED.dp.toPx() / 1000f
        val cellMs = (block * SCORE_CELL / perMs).toDouble()
        val layout = holder[0]?.takeIf { it.cellMs == cellMs } ?: ScoreLayout(rows, cellMs).also { holder[0] = it }
        clipRect { drawScore(layout, latestOnsets(), colors, now, time, (1 - clock.veil).toFloat(), block, perMs) }
    }
}

private fun DrawScope.drawScore(layout: ScoreLayout, onsets: List<Onset>, colors: List<RowColor>, now: Double, time: Double, shown: Float, block: Float, perMs: Float) {
    val cell = block * SCORE_CELL
    val gap = block * SCORE_GAP
    val nowX = size.width * NOW_AT
    val line = 1.dp.toPx()
    val outline = Stroke(line)
    layout.visit(onsets, now - nowX / perMs - 500, now + (size.width - nowX) / perMs, time) { row, item ->
        val x = nowX + ((item.column * layout.cellMs - now) * perMs).toFloat()
        val w = if (item.square) block else cell - gap
        if (x + w < 0 || x > size.width) return@visit
        val y = (layout.rows - 1 - row) * (block + gap)
        val since = ((now - item.at) / 1000).toFloat()
        val color = colors[row]
        val alpha = shown * ((time - item.born) / BORN_MS).coerceIn(0.0, 1.0).toFloat()
        if (since < 0) {
            val near = 1 - ((x - nowX) / (size.width - nowX)).coerceIn(0f, 1f)
            drawRect(color.outline(0.75f * near * near + 0.08f), Offset(x + line / 2, y + line / 2), Size(w - line, block - line), alpha = alpha, style = outline)
            return@visit
        }
        val pop = if (since < 0.8f) 1 + 0.14f * exp(-since * 9) * cos(since * 14) else 1f
        drawRect(
            color = color.fill(item.strength, if (since < 0.8f) exp(-since * 9) else 0f),
            topLeft = Offset(x - w * (pop - 1) / 2, y - block * (pop - 1) / 2),
            size = Size(w * pop, block * pop),
            alpha = alpha,
        )
    }
}
