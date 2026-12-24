package com.radiko.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.radiko.discover.Topic
import com.radiko.i18n.discoverStrings
import com.radiko.program.parseTokyoCompactTimestamp
import com.radiko.subtitles.RowColor
import com.radiko.ui.theme.radikoPalette
import kotlin.math.max
import kotlin.math.roundToInt

private const val DAY_MS = 86_400_000f

/** 超过一分半的画成长块。 */
private const val LONG_MS = 90_000L

// 单位都是 dp：方块不随宽度缩放。
private const val SHORT = 6f
private const val LONG = 14f
private const val GAP = 2f

/** 一层：方块 6 加间隔 2。 */
private const val STEP = 8f

internal class StripBlock(val owner: String, val news: Boolean, val long: Boolean, val x: Float, val level: Int)

/** 一天的谱排成几层，每一块在哪里。[width] 是 dp。 */
internal fun stripBlocks(topic: Topic, dayKey: String, width: Float): List<StripBlock> {
    val dayStart = parseTokyoCompactTimestamp("${dayKey}050000")?.toEpochMilliseconds() ?: return emptyList()
    // 每一层最右边到哪儿了：放得下就放最下面一层，和别的挤在一起就往上叠。
    val ends = mutableListOf<Float>()
    return (topic.talks.map { it to false } + topic.news.map { it to true })
        .flatMap { (talk, news) -> talk.parts.map { Triple(talk.id, news, it) } }
        .sortedBy { it.third.start }
        .map { (owner, news, part) ->
            val long = part.length > LONG_MS
            val size = if (long) LONG else SHORT
            val x = max(0f, minOf((part.start - dayStart) / DAY_MS * width, width - size))
            val level = ends.indexOfFirst { it + GAP <= x }.let { if (it < 0) ends.size else it }
            if (level == ends.size) ends += x + size else ends[level] = x + size
            StripBlock(owner, news, long, x, level)
        }
}

private class StripLayout(private val topic: Topic, private val dayKey: String) {
    private var width = -1f
    var blocks: List<StripBlock> = emptyList()
        private set
    val levels: Int get() = blocks.maxOfOrNull { it.level + 1 } ?: 1

    fun fit(next: Float) {
        if (next == width) return
        width = next
        blocks = stripBlocks(topic, dayKey, next)
    }
}

/**
 * 一天的谱（canvas「发现页」）：横着是早上 5 点到第二天 5 点，一块就是一段，同一时间聊的往上叠。
 * 长块超过一分半，空心的是新闻播报。颜色是用户给回听定的那一组，越往上越浅；正在听的那一档变红、长高。
 * 只用来看，操作都在下面的列表里。Web 端是 discover/DayStrip.tsx。
 */
@Composable
internal fun DayStrip(topic: Topic, dayKey: String, modifier: Modifier = Modifier, active: String? = null) {
    val palette = radikoPalette()
    val shades = remember(palette.isDark) { RowColor.stops(live = false, dark = palette.isDark).map { Color(0xFF000000 or it) } }
    val strip = remember(topic, dayKey) { StripLayout(topic, dayKey) }
    // 换到下一档：旧的那一块缩回去，新的长起来。
    var from by remember { mutableStateOf<String?>(null) }
    var to by remember { mutableStateOf(active) }
    val grown = remember { Animatable(1f) }
    LaunchedEffect(active) {
        if (active == to) return@LaunchedEffect
        from = to
        to = active
        grown.snapTo(0f)
        grown.animateTo(1f, tween(durationMillis = 320, easing = RadikoMotion.Ease))
    }
    Spacer(
        modifier
            .fillMaxWidth()
            .layout { measurable, constraints ->
                strip.fit(constraints.maxWidth.toDp().value)
                val height = (5f + strip.levels * STEP).dp.roundToPx()
                val placeable = measurable.measure(Constraints.fixed(constraints.maxWidth, height))
                layout(placeable.width, placeable.height) { placeable.place(0, 0) }
            }
            .drawBehind {
                val line = 1.dp.toPx()
                drawLine(palette.lineStrong, Offset(0f, size.height - line / 2), Offset(size.width, size.height - line / 2), line)
                strip.blocks.sortedBy { it.owner == to }.forEach { block ->
                    val lit = when (block.owner) {
                        to -> grown.value
                        from -> 1f - grown.value
                        else -> 0f
                    }
                    drawBlock(block, shades[block.level.coerceAtMost(shades.lastIndex)], palette.accent, lit)
                }
            },
    )
}

private fun DrawScope.drawBlock(block: StripBlock, color: Color, accent: Color, lit: Float) {
    val width = (if (block.long) LONG else SHORT).dp.toPx()
    val side = SHORT.dp.toPx()
    val tall = side * (1f + 0.7f * lit)
    val middle = size.height - (3f + block.level * STEP).dp.toPx() - side / 2
    val at = Offset(block.x.dp.toPx(), middle - tall / 2)
    if (!block.news) {
        drawRect(lerp(color, accent, lit), at, Size(width, tall))
        return
    }
    val line = 1.dp.toPx()
    if (lit < 1f) drawRect(color, Offset(at.x + line / 2, at.y + line / 2), Size(width - line, tall - line), style = Stroke(line))
    if (lit > 0f) drawRect(accent, at, Size(width, tall), alpha = lit)
}

private val AXIS = listOf(0f, 7 / 24f, 13 / 24f, 19 / 24f, 1f)

/** 谱下面（列表里在最上面）的几个钟点：头尾靠边，中间的居中对着自己的时刻。 */
@Composable
internal fun DayAxis(modifier: Modifier = Modifier) {
    val color = radikoPalette().ink2
    val labels = discoverStrings().axis
    Layout(
        content = { labels.forEach { Text(it, style = playerTextStyle(11), color = color, maxLines = 1) } },
        modifier = modifier.fillMaxWidth().clearAndSetSemantics {},
    ) { measurables, constraints ->
        val placeables = measurables.map { it.measure(Constraints()) }
        val height = 18.dp.roundToPx()
        layout(constraints.maxWidth, height) {
            placeables.forEachIndexed { index, placeable ->
                val x = AXIS[index] * constraints.maxWidth - when (index) {
                    0 -> 0f
                    AXIS.lastIndex -> placeable.width.toFloat()
                    else -> placeable.width / 2f
                }
                placeable.place(x.roundToInt(), (height - placeable.height) / 2)
            }
        }
    }
}
