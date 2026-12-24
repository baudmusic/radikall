package com.radiko.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource
import kotlinx.coroutines.delay

/*
 * 播放页里内容换掉时的动画（直播 ↔ 回听、章节到了、筛选换了）：
 * - MotionColumn：一列行，同一行从原来的位置滑到新的位置。
 * - SlideSwap：一块东西出现、消失、换成另一块，高度平滑地变。
 * - rememberHeld：换了一档时先留着旧的，资料齐了一次换过去。
 * - holdBelow：正在看下面的内容时，上面的东西变高变矮不推着眼前的内容跑。
 */

private const val SHIFT_MS = 420

/** 一列可能有上百行：头几行先出来，剩下的一帧加几行，不把一整帧占满。 */
private const val FIRST_ROWS = 14
private const val ROWS_PER_FRAME = 4

/**
 * 列表里的一行。[key] 相同就是同一行：换了一批内容以后它从原来的位置滑过去，不会重新出现，展开过的也还展开着。
 * 在 @Composable 的循环里造它要包一层 key(…)：不然 Compose 按第几个复用里面那块，要走的那一行会变成下一行的字。
 */
internal class MotionRow(val key: String, val content: @Composable () -> Unit)

/** 从一批行换到另一批行的那 0.42 秒。 */
private class RowShift(val from: Map<String, Int>, val height: Int, val rows: List<MotionRow>) {
    val progress = Animatable(0f)
}

/** 每一行现在画在哪里、最后会在哪里（不是 State：只在排版和要滚过去的时候读）。 */
internal class MotionColumnState {
    internal var rows: List<MotionRow> = emptyList()
    internal var tops: Map<String, Int> = emptyMap()
    internal var height = 0
    internal var targets: Map<String, Int> = emptyMap()

    /** [key] 那一行停下来以后的位置；还没排出来时为 null。 */
    fun targetOf(key: String?): Int? = targets[key]
}

/**
 * 从上到下的一列行。行有增减时：留下来的滑到新的位置，新来的在空出来的地方淡入，走掉的被滑过来的行盖住。
 * 第一次有内容时直接排好，不动。
 */
@Composable
internal fun MotionColumn(rows: List<MotionRow>, modifier: Modifier = Modifier, state: MotionColumnState = remember { MotionColumnState() }) {
    val keys = rows.map { it.key }
    val shift = remember(keys) { if (state.tops.isEmpty()) null else RowShift(state.tops, state.height, state.rows) }
    SideEffect { state.rows = rows }
    LaunchedEffect(shift) { shift?.progress?.animateTo(1f, tween(SHIFT_MS, easing = RadikoMotion.EaseSlide)) }
    val running by remember(shift) { derivedStateOf { shift != null && shift.progress.value < 1f } }

    val known = shift?.from.orEmpty()
    val fresh = keys.count { it !in known }
    var allowed by remember(keys) { mutableIntStateOf(FIRST_ROWS) }
    LaunchedEffect(keys) {
        while (allowed < fresh) {
            withFrameNanos { }
            allowed += ROWS_PER_FRAME
        }
    }
    var count = 0
    val here = rows.filter { it.key in known || count++ < allowed }
    val present = keys.toSet()
    val leaving = if (shift == null || !running) emptyList() else shift.rows.filter { it.key !in present && it.key in shift.from }

    Layout(
        modifier = modifier,
        content = {
            // 留下的和要走的放在同一个循环里：一行从「在」变成「要走」时还是原来那一个，不会重建。
            (here + leaving).forEach { row -> key(row.key) { Box(Modifier.layoutId(row.key)) { row.content() } } }
        },
    ) { measurables, constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0, maxHeight = Constraints.Infinity)
        val placeables = measurables.associate { it.layoutId as String to it.measure(loose) }
        var total = 0
        val targets = LinkedHashMap<String, Int>()
        for (key in keys) {
            val placeable = placeables[key] ?: continue
            targets[key] = total
            total += placeable.height
        }
        val progress = shift?.progress?.value ?: 1f
        val moving = shift != null && progress < 1f
        val height = if (moving) between(shift!!.height, total, progress) else total
        layout(constraints.maxWidth, height) {
            state.targets = targets
            state.height = height
            if (!moving) {
                state.tops = targets
                targets.forEach { (key, top) -> placeables.getValue(key).place(0, top) }
                return@layout
            }
            val from = shift!!.from
            val drawn = HashMap<String, Int>()
            for ((key, top) in targets) from[key]?.let { drawn[key] = between(it, top, progress) }
            // 不在两边都有的行：跟着上面那一行走；下面那一行滑开了多少，它就露出来多少。
            fun fill(order: List<String>, at: Map<String, Int>, fade: Float) {
                var limit = height
                val limits = HashMap<String, Int>()
                for (key in order.asReversed()) {
                    limits[key] = limit
                    if (key in targets && key in from) limit = drawn.getValue(key)
                }
                var offset = 0
                for (key in order) {
                    val base = at[key] ?: continue
                    if (key in targets && key in from) {
                        offset = drawn.getValue(key) - base
                        continue
                    }
                    val placeable = placeables[key] ?: continue
                    val top = base + offset
                    drawn[key] = top
                    val open = (limits.getValue(key) - top).coerceAtLeast(0)
                    placeable.placeWithLayer(0, top) {
                        alpha = fade
                        if (open < placeable.height) {
                            clip = true
                            shape = TopSlice(open.toFloat())
                        }
                    }
                }
            }
            fill(shift.rows.map { it.key }, from, (1f - progress / 0.6f).coerceIn(0f, 1f))
            fill(keys, targets, ((progress - 0.2f) / 0.6f).coerceIn(0f, 1f))
            for (key in targets.keys) if (key in from) placeables.getValue(key).placeWithLayer(0, drawn.getValue(key))
            state.tops = drawn
        }
    }
}

/** 只画最上面 [height] 像素。 */
private class TopSlice(private val height: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline = Outline.Rectangle(Rect(0f, 0f, size.width, height))
}

private fun between(from: Int, to: Int, progress: Float): Int = (from + (to - from) * progress).roundToInt()

/**
 * [target] 换了一种（[kind] 变了）时：旧的淡出、新的淡入，高度 0.42 秒滑过去，下面的东西慢慢让开。
 * 同一种里内容变了直接更新。[target] 为 null 时什么也不占。
 */
@Composable
internal fun <T : Any> SlideSwap(target: T?, modifier: Modifier = Modifier, kind: (T) -> Any = { it }, content: @Composable (T) -> Unit) {
    AnimatedContent(
        targetState = target,
        contentKey = { it?.let(kind) },
        transitionSpec = {
            (fadeIn(tween(durationMillis = 300, delayMillis = 100)) togetherWith fadeOut(tween(durationMillis = 200)))
                .using(SizeTransform(clip = true) { _, _ -> tween(SHIFT_MS, easing = RadikoMotion.EaseSlide) })
        },
        contentAlignment = Alignment.TopStart,
        modifier = modifier.fillMaxWidth(),
        label = "slide_swap",
    ) { shown ->
        if (shown == null) Spacer(Modifier.fillMaxWidth()) else Box(Modifier.fillMaxWidth()) { content(shown) }
    }
}

private class Held<T>(var key: Any?, var value: T)

/** 换了一档（[key] 变了）时先留着旧的 [value]，等 [ready] 了再一次换过去；最多等 [limitMs]，到时有什么先换成什么。 */
@Composable
internal fun <T> rememberHeld(key: Any?, ready: Boolean, limitMs: Long, value: T): T {
    val held = remember { Held(key, value) }
    var late by remember(key) { mutableStateOf(false) }
    LaunchedEffect(key) {
        delay(limitMs)
        late = true
    }
    if (held.key == key || ready || late) {
        held.key = key
        held.value = value
    }
    return held.value
}

/** 这一块已经滚到屏幕上面去了，它变高变矮时滚动位置跟着补，眼前正在看的内容不动。 */
@Composable
internal fun Modifier.holdBelow(scroll: ScrollState): Modifier {
    val block = remember { HeldBlock() }
    return onPlaced {
        block.top = it.positionInParent().y.roundToInt()
        if (block.owed != 0f) Snapshot.withoutReadObservation { block.pay(scroll, 0f) }
    }.layout { measurable, constraints ->
        val placeable = measurable.measure(constraints)
        val before = block.height
        block.height = placeable.height
        if (before >= 0 && before != placeable.height) {
            Snapshot.withoutReadObservation {
                if (block.top + before <= scroll.value) block.pay(scroll, (placeable.height - before).toFloat())
            }
        }
        layout(placeable.width, placeable.height) { placeable.place(0, 0) }
    }
}

private class HeldBlock {
    var height = -1
    var top = 0

    /** 还没补上的。页面翻到底时，整页排完版才知道能往下滚多少，所以差的留到后面几帧补；隔久了就不补了。 */
    var owed = 0f
    private var since = TimeSource.Monotonic.markNow()

    fun pay(scroll: ScrollState, delta: Float) {
        if (since.elapsedNow() > OWED_FOR) owed = 0f
        if (delta != 0f) since = TimeSource.Monotonic.markNow()
        val due = owed + delta
        owed = if (due == 0f) 0f else due - scroll.dispatchRawDelta(due)
    }
}

private val OWED_FOR = 200.milliseconds
