package com.radiko.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.DecayAnimationSpec
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.core.tween
import androidx.compose.animation.rememberSplineBasedDecay
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.MutatePriority
import androidx.compose.foundation.MutatorMutex
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextIndent
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import coil3.compose.rememberAsyncImagePainter
import com.radiko.i18n.timetableStrings
import com.radiko.program.AreaDay
import com.radiko.program.DAY_MINUTES
import com.radiko.program.DayProgram
import com.radiko.program.ProgramStatus
import com.radiko.program.broadcastClock
import com.radiko.program.statusAt
import com.radiko.station.Station
import com.radiko.ui.theme.RadikoPalette
import com.radiko.ui.theme.radikoPalette
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.datetime.Instant

/** 表格的尺寸，和 Web 端 TimetableGrid.tsx 的 PHONE_SIZE / WIDE_SIZE 是同一组数。 */
internal class GridSize(
    /** 一分钟多宽（dp）。 */
    val minute: Float,
    /** 左边电台那一列。 */
    val side: Dp,
    /** 正在播的节目够这么宽才带图。 */
    val picture: Dp,
) {
    val row: Dp get() = 72.dp

    companion object {
        val Phone = GridSize(4.4f, 64.dp, 250.dp)
        val Wide = GridSize(4.4f, 176.dp, 230.dp)
    }
}

/** 表头（钟点那一行）的高度。 */
internal val GridRuler = 26.dp

/** 十来分钟的放不下字，只画线；一刻钟的只写节目名。 */
private val NO_TEXT = 40.dp
private val TITLE_ONLY = 62.dp

/** 露出来的只有这么窄时不带图，全留给字；再窄就不写了，免得露出半个字。 */
private val SLIM = 176.dp
private val GONE = 36.dp

/** 右边露出这么多，字就按露出来的宽度折行；再少就照整档的宽度排，让屏幕边挡住。 */
private val FIT_RIGHT = 150.dp

/** 停下来这么久才算停稳。 */
private const val SETTLE_MS = 130L

/** 入场：下一行比上一行晚这么久，从左边扫到右边一共这么久。 */
private const val ROW_STEP_MS = 26f
private const val SWEEP_MS = 200f
private const val ENTER_MS = 1_300

/** 正在放的那一档：直播时 [startAt] 为 null，就是那个台正在播的。[progress] 是回听到哪里了（0–1）。 */
internal data class GridPlaying(val stationId: String, val startAt: String?, val progress: Float)

/** 横竖都能滑的位置（px）。手指拖、甩、鼠标滚轮、点上面那根线都改它；画的时候才读，不重组。 */
@Stable
internal class GridScroll {
    var x by mutableFloatStateOf(0f)
        private set
    var y by mutableFloatStateOf(0f)
        private set
    var width by mutableFloatStateOf(0f)
    var height by mutableFloatStateOf(0f)
    var maxX by mutableFloatStateOf(0f)
    var maxY by mutableFloatStateOf(0f)

    /** 手指按着，或者还在滑。 */
    var moving by mutableStateOf(false)
    private val mutex = MutatorMutex()

    fun moveTo(nextX: Float, nextY: Float) {
        x = nextX.coerceIn(0f, maxX.coerceAtLeast(0f))
        y = nextY.coerceIn(0f, maxY.coerceAtLeast(0f))
    }

    suspend fun stop() = mutex.mutate(MutatePriority.UserInput) {}

    suspend fun animateTo(nextX: Float, nextY: Float) = mutex.mutate {
        moving = true
        try {
            val from = Offset(x, y)
            val to = Offset(nextX.coerceIn(0f, maxX), nextY.coerceIn(0f, maxY))
            Animatable(from, Offset.VectorConverter).animateTo(to, tween(420, easing = RadikoMotion.EaseSlide)) { moveTo(value.x, value.y) }
        } finally {
            moving = false
        }
    }

    suspend fun drag(block: suspend () -> Unit) = mutex.mutate(MutatePriority.UserInput) { block() }

    suspend fun fling(velocity: Velocity, decay: DecayAnimationSpec<Float>) = mutex.mutate {
        moving = true
        try {
            kotlinx.coroutines.coroutineScope {
                if (abs(velocity.x) > 50f) launch { AnimationState(x, velocity.x).animateDecay(decay) { moveTo(value, y); if (value < 0f || value > maxX) cancelAnimation() } }
                if (abs(velocity.y) > 50f) launch { AnimationState(y, velocity.y).animateDecay(decay) { moveTo(x, value); if (value < 0f || value > maxY) cancelAnimation() } }
            }
        } finally {
            moving = false
        }
    }
}

private class CellText(val meta: TextLayoutResult?, val title: TextLayoutResult, val width: Float)

/** 一格的字怎么排：多宽、带不带图。 */
private data class TextKey(val key: String, val width: Int, val bold: Boolean, val reminded: Boolean, val pictured: Boolean)

private class GridStyles(val meta: TextStyle, val title: TextStyle, val bold: TextStyle, val small: TextStyle, val plain: TextStyle, val hour: TextStyle, val pill: TextStyle)

/** 量字，量过的记着。 */
private class CellTexts(private val measurer: TextMeasurer, private val styles: GridStyles, private val density: Density, private val dayKey: String) {
    private val known = HashMap<TextKey, CellText>()

    fun of(program: DayProgram, cellWidth: Float, width: Int, bold: Boolean, reminded: Boolean, pictured: Boolean): CellText = known.getOrPut(TextKey(program.key, width, bold, reminded, pictured)) {
        with(density) {
            val titleOnly = cellWidth < TITLE_ONLY.toPx()
            val left = (if (pictured) 88.dp else 6.dp).toPx()
            val right = (if (titleOnly) 2.dp else 8.dp).toPx()
            val room = (width - left - right).toInt().coerceAtLeast(1)
            val style = when {
                program.offAir -> styles.plain
                titleOnly -> styles.small
                bold -> styles.bold
                else -> styles.title
            }
            val meta = if (titleOnly || program.offAir) null else measurer.measure(
                broadcastClock(program.entry.startAt, dayKey) + program.entry.performer?.let { "\u2002$it" }.orEmpty(),
                styles.meta, TextOverflow.Ellipsis, softWrap = false, maxLines = 1, constraints = Constraints(maxWidth = room),
            )
            val title = measurer.measure(
                program.entry.title,
                if (reminded) style.copy(textIndent = TextIndent(firstLine = 16.dp.toSp())) else style,
                TextOverflow.Ellipsis, maxLines = if (titleOnly) 3 else 2, constraints = Constraints(maxWidth = room),
            )
            CellText(meta, title, left + right + maxOf(meta?.size?.width ?: 0, title.size.width))
        }
    }
}

/**
 * 全部电台的节目表：一行一个台，时间往右走（canvas「Radikall 节目表」）。Web 端是 timetable/TimetableGrid.tsx。
 * 每一档下面的线就是颜色规则：红的能回听，蓝的播到现在，细线还没播，虚线不能回听；整块填色的只有正在听的那一档。
 * 整张表画在一张画布上：一天五百来档，滑动时只重画，不重组也不重排。
 * 拖动时字的排法不变：左边露出一截的那一档，字停在左边，这一档快走完时整块被带出去；
 * 停稳了才按露出来的宽度重新折行，换的时候新旧两版交叉淡入。
 */
@Composable
internal fun TimetableGrid(
    scroll: GridScroll,
    size: GridSize,
    stations: List<Station>,
    day: AreaDay,
    loading: Boolean,
    dayKey: String,
    /** 现在是这一天的第几分钟；不是今天时为 null。 */
    nowMinute: Float?,
    now: Instant,
    nowLabel: String,
    /** 打开时左边停在第几分钟。 */
    startMinute: Int,
    selectedKey: String?,
    playing: GridPlaying?,
    reminderKeys: Set<String>,
    /** 底下被播放条、卡片挡住的高度。 */
    bottom: Dp,
    /** 换了日期：1 是往后，-1 是往前，[slideSeq] 每次加一。 */
    slideDirection: Int,
    slideSeq: Int,
    onPick: (DayProgram) -> Unit,
    onStation: (Station) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = radikoPalette()
    val copy = timetableStrings()
    val density = LocalDensity.current
    val haptic = rememberTouchHaptic()
    val scope = rememberCoroutineScope()
    val measurer = rememberTextMeasurer(0)
    val styles = GridStyles(
        meta = playerTextStyle(11, lineHeight = 16f / 11),
        title = playerTextStyle(13, FontWeight.Medium, 18f / 13),
        bold = playerTextStyle(13, FontWeight.Bold, 18f / 13),
        small = playerTextStyle(12, FontWeight.Medium, 17f / 12),
        plain = playerTextStyle(13, FontWeight.Normal, 18f / 13),
        hour = playerTextStyle(13, FontWeight.SemiBold),
        pill = playerTextStyle(12, FontWeight.SemiBold),
    )
    val texts = remember(measurer, density, dayKey, day, styles.title.fontFamily) { CellTexts(measurer, styles, density, dayKey) }
    val hours = remember(measurer, density, styles.hour.fontFamily) { (0 until 24).map { measurer.measure("${it + 5}", styles.hour) } }
    val pill = remember(measurer, density, nowLabel) { measurer.measure(nowLabel, styles.pill) }
    val bell = rememberVectorPainter(PlayerIcons.BellFilled)

    val minute = with(density) { size.minute.dp.toPx() }
    val side = with(density) { size.side.toPx() }
    val rowHeight = with(density) { size.row.toPx() }
    val ruler = with(density) { GridRuler.toPx() }

    // 正在播、够宽的才带图。
    val pictures = HashMap<String, Painter>()
    if (nowMinute != null) stations.forEach { station ->
        val live = day[station.id]?.firstOrNull { it.from <= nowMinute && nowMinute < it.to } ?: return@forEach
        val url = live.entry.imageUrl
        if (url != null && !live.offAir && (live.to - live.from) * size.minute >= size.picture.value) key(live.key) { pictures[live.key] = rememberAsyncImagePainter(url) }
    }

    // ───── 尺寸、打开时停在哪儿 ─────
    var placed by remember { mutableStateOf(false) }
    fun fitBounds() {
        scroll.maxX = (DAY_MINUTES * minute - (scroll.width - side)).coerceAtLeast(0f)
        scroll.maxY = (stations.size * rowHeight + ruler + with(density) { bottom.toPx() } - scroll.height).coerceAtLeast(0f)
        if (scroll.width > 0f && !placed) {
            placed = true
            scroll.moveTo(startMinute * minute, 0f)
        } else {
            scroll.moveTo(scroll.x, scroll.y)
        }
    }

    // ───── 字按露出来的宽度折行 ─────
    var fits by remember(dayKey) { mutableStateOf(emptyMap<String, Int>()) }
    var before by remember(dayKey) { mutableStateOf(emptyMap<String, Int>()) }
    val swap = remember { Animatable(1f) }
    fun measureFits(): Map<String, Int> {
        val view = scroll.width - side
        if (view <= 0f) return emptyMap()
        val fitRight = with(density) { FIT_RIGHT.toPx() }
        val left = scroll.x
        val found = HashMap<String, Int>()
        stations.forEach { station ->
            day[station.id].orEmpty().forEach { program ->
                val x = program.from * minute
                val end = program.to * minute
                if (end <= left || x >= left + view) return@forEach
                val visible = minOf(end, left + view) - maxOf(x, left)
                val cutLeft = x < left - 1 && end > left + 1
                val cutRight = end > left + view + 1 && x < left + view
                if (cutLeft || (cutRight && visible >= fitRight)) found[program.key] = visible.roundToInt()
            }
        }
        return found
    }
    LaunchedEffect(day, stations, scroll.width, placed, dayKey) { if (!scroll.moving) { fits = measureFits(); before = fits } }
    LaunchedEffect(day, stations, dayKey) {
        snapshotFlow { Triple(scroll.x, scroll.moving, scroll.width) }.collectLatest { (_, moving, _) ->
            if (moving) return@collectLatest
            delay(SETTLE_MS)
            val next = measureFits()
            if (next == fits) return@collectLatest
            before = fits
            fits = next
            swap.snapTo(0f)
            swap.animateTo(1f, tween(320, easing = LinearEasing))
        }
    }

    // ───── 入场：线从左往右画出来，节目跟着滑进来；数据晚到的、换了地区的也这样进来 ─────
    val enter = remember { Animatable(0f) }
    var fresh by remember { mutableStateOf(emptySet<String>()) }
    val filled = remember { mutableStateOf(emptySet<String>()) }
    val listed = stations.filter { it.id in day }.map { it.id }
    val coming = listed.filter { it !in filled.value }
    // 这一帧就要按「还没进来」画，不能先整个露一下。
    val entering = if (coming.isNotEmpty()) coming.toSet() else fresh
    LaunchedEffect(listed) {
        val next = listed.filter { it !in filled.value }.toSet()
        if (next.isNotEmpty()) {
            enter.snapTo(0f)
            fresh = next
            filled.value = listed.toSet()
            enter.animateTo(ENTER_MS.toFloat(), tween(ENTER_MS, easing = LinearEasing))
            fresh = emptySet()
        } else {
            filled.value = listed.toSet()
        }
    }

    // ───── 换日期：整张表从旁边滑进来 ─────
    val slide = remember { Animatable(1f) }
    LaunchedEffect(slideSeq) {
        if (slideSeq == 0) return@LaunchedEffect
        slide.snapTo(0f)
        slide.animateTo(1f, tween(380, easing = RadikoMotion.EaseSlide))
    }

    // ───── 正在听的那一块涨起来、落回去；选中框 ─────
    val playingKey = playing?.let { playing -> day[playing.stationId]?.firstOrNull { if (playing.startAt != null) it.entry.startAt == playing.startAt else nowMinute != null && it.from <= nowMinute && nowMinute < it.to }?.key }
    val tones = rememberKeyed(playingKey, 580, 580)
    val rings = rememberKeyed(selectedKey, 200, 200)
    // 停下来以后颜色还要落回线里：记着刚才是蓝的还是红的。
    val replayTone = remember { HashMap<String, Boolean>() }
    if (playingKey != null) replayTone[playingKey] = playing?.startAt != null

    var pressed by remember { mutableStateOf<String?>(null) }
    val presses = rememberKeyed(pressed, 100, 380)

    // ───── 手势 ─────
    val decay = rememberSplineBasedDecay<Float>()
    val latestPick by rememberUpdatedState(onPick)
    // 用 lambda，不用函数引用：局部函数的引用前后两次算相等，rememberUpdatedState 会一直留着最早那份（空的）数据。
    val hit by rememberUpdatedState<(Offset) -> DayProgram?> { at ->
        val row = floor((at.y - ruler + scroll.y) / rowHeight).toInt()
        val moment = (at.x - side + scroll.x) / minute
        if (at.x < side || at.y < ruler) null
        else stations.getOrNull(row)?.let { day[it.id] }?.firstOrNull { it.from <= moment && moment < it.to }?.takeIf { !it.offAir }
    }

    Box(
        modifier = modifier
            .clipToBounds()
            .onSizeChanged {
                scroll.width = it.width.toFloat()
                scroll.height = it.height.toFloat()
                fitBounds()
            }
            .semantics { contentDescription = copy.gridLabel }
            .pointerInput(Unit) { wheel(scroll, scope) }
            .pointerInput(Unit) { gridGestures(scroll, scope, decay, onPress = { at -> pressed = at?.let { hit(it)?.key } }) { at -> hit(at)?.let { haptic(); latestPick(it) } } },
    ) {
        LaunchedEffect(stations.size, bottom, minute, rowHeight) { fitBounds() }
        Canvas(Modifier.fillMaxSize()) {
            if (!placed) return@Canvas
            val left = scroll.x
            val top = scroll.y
            val view = this.size.width - side
            clipRect(left = side, top = ruler) {
                val shift = (1f - slide.value) * slideDirection * 48.dp.toPx()
                for (hour in 0 until 24) {
                    val x = side + hour * 60 * minute - left
                    if (x in side - 1..this.size.width) drawLine(palette.line, Offset(x, ruler), Offset(x, this.size.height), 1.dp.toPx())
                }
                nowMinute?.let {
                    val x = side + it * minute - left
                    drawLine(palette.info.copy(alpha = 0.6f), Offset(x, ruler), Offset(x, ruler + (this.size.height - ruler) * eased(enter.value, 80f, 620f, listed.isNotEmpty() && filled.value.isEmpty())), 1.5.dp.toPx())
                }
                val firstRow = floor(top / rowHeight).toInt().coerceAtLeast(0)
                val lastRow = minOf(stations.lastIndex, floor((top + this.size.height - ruler) / rowHeight).toInt())
                for (row in firstRow..lastRow) {
                    val station = stations[row]
                    val y = ruler + row * rowHeight - top
                    val programs = day[station.id]
                    if (programs == null) {
                        if (loading) drawLine(palette.lineStrong, Offset(side, y + rowHeight), Offset(this.size.width, y + rowHeight), 1.dp.toPx())
                        continue
                    }
                    val wait = (row - firstRow) * ROW_STEP_MS
                    for (program in programs) {
                        val x = side + program.from * minute - left + shift
                        val width = (program.to - program.from) * minute
                        if (x + width < side || x > this.size.width) continue
                        val delay = wait + ((x - side).coerceAtLeast(0f) / view) * SWEEP_MS
                        val arriving = station.id in entering
                        val clock = if (coming.isNotEmpty() && arriving) 0f else enter.value
                        cell(
                            palette, texts, program, x, y, width, rowHeight, side, view,
                            status = program.entry.statusAt(now),
                            live = nowMinute != null && program.from <= nowMinute && nowMinute < program.to,
                            nowMinute = nowMinute,
                            alpha = slide.value,
                            text = if (arriving) eased(clock, delay + 60f, 420f) else 1f,
                            staff = if (arriving) eased(clock, delay, 480f) else 1f,
                            tone = tones(program.key),
                            replayTone = replayTone[program.key] == true,
                            progress = playing?.progress ?: 0f,
                            ring = rings(program.key),
                            press = presses(program.key),
                            see = fits[program.key],
                            was = before[program.key],
                            swap = swap.value,
                            picture = pictures[program.key],
                            bell = bell.takeIf { program.key in reminderKeys },
                        )
                    }
                }
            }
            // 表头
            drawRect(palette.page, size = Size(this.size.width, ruler))
            drawLine(palette.line, Offset(0f, ruler), Offset(this.size.width, ruler), 1.dp.toPx())
            clipRect(left = side, bottom = ruler) {
                val at = nowMinute?.let { side + it * minute - left }
                for (hour in 0 until 24) {
                    val x = side + hour * 60 * minute - left + 5.dp.toPx()
                    if (x < side - 40 || x > this.size.width) continue
                    // 「现在」的牌子附近不再写整点，免得叠在一起。
                    if (at != null && abs(at - x - 8.dp.toPx()) < 52.dp.toPx()) continue
                    drawText(hours[hour], palette.ink, Offset(x, (ruler - hours[hour].size.height) / 2))
                }
                if (at != null) {
                    val wide = pill.size.width + 14.dp.toPx()
                    drawRoundRect(palette.stage, Offset(at - wide / 2, 3.dp.toPx()), Size(wide, 20.dp.toPx()), CornerRadius(10.dp.toPx()))
                    drawText(pill, palette.onStage, Offset(at - pill.size.width / 2f, 3.dp.toPx() + (20.dp.toPx() - pill.size.height) / 2))
                }
            }
        }
        // 左边的电台：点台标听直播。
        Column(Modifier.fillMaxHeight().width(size.side).clipToBounds().background(palette.page).drawBehind { drawLine(palette.line, Offset(this.size.width, 0f), Offset(this.size.width, this.size.height), 1.dp.toPx()) }) {
            Box(Modifier.height(GridRuler))
            Box(Modifier.weight(1f).clipToBounds()) {
                Column(Modifier.offset { IntOffset(0, -scroll.y.roundToInt()) }.wrapContentHeight(Alignment.Top, unbounded = true)) {
                    stations.forEach { station -> key(station.id) { StationCell(station, size, copy.listenLive) { onStation(station) } } }
                }
            }
        }
    }
}

@Composable
private fun StationCell(station: Station, size: GridSize, label: String, onClick: () -> Unit) {
    val palette = radikoPalette()
    val haptic = rememberTouchHaptic()
    val interaction = remember { MutableInteractionSource() }
    val scale = animatedPressScale(interaction, hoverScale = 1.04f, pressScale = 0.86f)
    val wide = size.side > 100.dp
    Row(
        modifier = Modifier
            .size(size.side, size.row)
            .hoverIfSupported(interaction)
            .clickable(interactionSource = interaction, indication = null) {
                haptic()
                onClick()
            }
            .semantics { contentDescription = "${station.name}：$label" },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = if (wide) Arrangement.spacedBy(12.dp) else Arrangement.Center,
    ) {
        Box(
            modifier = Modifier.size(54.dp, 32.dp).scaled(scale).then(if (palette.isDark) Modifier.background(palette.plate, RoundedCornerShape(6.dp)) else Modifier),
            contentAlignment = Alignment.Center,
        ) { CroppedStationLogo(station, LogoSize(48.dp, 26.dp, 860f)) }
        if (wide) Text(station.name, style = playerTextStyle(13, FontWeight.Medium), color = animatedHoverTint(interaction, rest = palette.ink), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(end = 8.dp))
    }
}

/** 从 [start] 毫秒开始、[length] 毫秒走完的一段，0–1。[hold] 时停在开头。 */
private fun eased(clock: Float, start: Float, length: Float, hold: Boolean = false): Float = if (hold) 0f else RadikoMotion.Ease.transform(((clock - start) / length).coerceIn(0f, 1f))

private fun DrawScope.cell(
    palette: RadikoPalette, texts: CellTexts, program: DayProgram,
    x: Float, y: Float, width: Float, height: Float, side: Float, view: Float,
    status: ProgramStatus, live: Boolean, nowMinute: Float?,
    alpha: Float, text: Float, staff: Float,
    tone: Float, replayTone: Boolean, progress: Float, ring: Float, press: Float,
    see: Int?, was: Int?, swap: Float,
    picture: Painter?, bell: Painter?,
) {
    val fill = if (replayTone) palette.replay else palette.stage
    val onFill = if (replayTone) palette.onReplay else palette.onStage
    val muted = program.offAir || status == ProgramStatus.NotReplayable
    clipRect(left = maxOf(x, side), top = y, right = x + width, bottom = y + height) {
        // ── 字：左边露出一截的停在左边，快走完时被带出去 ──
        fun block(limit: Int?, strength: Float) {
            if (width < NO_TEXT.toPx() || strength <= 0f || text <= 0f) return
            val visible = limit?.toFloat() ?: Float.MAX_VALUE
            if (visible < GONE.toPx()) return
            val pictured = picture != null && visible >= SLIM.toPx()
            val room = minOf(width, visible, view).toInt()
            val laid = texts.of(program, width, room, live, bell != null, pictured)
            val at = maxOf(x, minOf(side, x + width - laid.width))
            // 正在听的：颜色从底下那根线往上涨满。长节目只填节目名这一块，后面用同色的线接着。
            if (tone > 0f) {
                val body = height - 3.dp.toPx()
                val right = minOf(width - 3.dp.toPx(), visible, maxOf(laid.width, 260.dp.toPx()))
                val radius = CornerRadius(8.dp.toPx())
                clipRect(top = y + body * (1f - tone)) {
                    drawPath(Path().apply { addRoundRect(RoundRect(Rect(at, y + body * (1f - tone), at + right, y + body), topLeft = radius, topRight = radius)) }, fill, alpha * strength)
                }
            }
            val ink = lerp(if (muted) palette.ink2 else palette.ink, onFill, tone)
            val soft = lerp(palette.ink2, onFill.copy(alpha = 0.84f), tone)
            val shade = alpha * text * strength
            translate(left = (1f - text) * 18.dp.toPx()) {
                scale(1f - 0.035f * press, pivot = Offset(at, y + height / 2)) {
                    var line = y + 10.dp.toPx()
                    val start = at + (if (pictured) 88.dp else 6.dp).toPx()
                    if (pictured) picture?.let { painter ->
                        val spot = Rect(Offset(at + 6.dp.toPx(), y + 14.dp.toPx()), Size(74.dp.toPx(), 42.dp.toPx()))
                        clipPath(Path().apply { addRoundRect(RoundRect(spot, CornerRadius(6.dp.toPx()))) }) {
                            // 图还没到时没有尺寸；也要画一下，Coil 知道了画多大才去取。
                            val natural = painter.intrinsicSize.takeIf { it.isSpecified && it.width > 0f && it.height > 0f } ?: spot.size
                            val factor = maxOf(spot.width / natural.width, spot.height / natural.height)
                            val drawn = Size(natural.width * factor, natural.height * factor)
                            translate(spot.center.x - drawn.width / 2, spot.center.y - drawn.height / 2) { with(painter) { draw(drawn, shade) } }
                        }
                    }
                    laid.meta?.let {
                        drawText(it, soft, Offset(start, line), alpha = shade)
                        line += 16.dp.toPx()
                    }
                    if (bell != null) translate(start, line + 2.5.dp.toPx()) { with(bell) { draw(Size(13.dp.toPx(), 13.dp.toPx()), shade, androidx.compose.ui.graphics.ColorFilter.tint(lerp(palette.accent, onFill, tone))) } }
                    drawText(laid.title, ink, Offset(start, line), alpha = shade)
                }
            }
        }
        if (swap >= 1f || see == was) {
            block(see, 1f)
        } else {
            // 换的时候新旧两版交叉淡入：旧的先退，新的再来。
            block(was, (1f - swap * 2f).coerceIn(0f, 1f))
            block(see, ((swap - 0.19f) / 0.81f).coerceIn(0f, 1f))
        }
        if (width < NO_TEXT.toPx() && tone > 0f) drawRect(fill, Offset(x, y), Size(width, height), alpha * tone)

        // ── 下面的线：细线是整档，粗的是已经播了的（能回听的整根是红的） ──
        val bottom = y + height
        val end = (width - 3.dp.toPx()).coerceAtLeast(1f) * staff
        val hair = 1.dp.toPx()
        if (tone < 1f && !program.offAir) {
            if (status == ProgramStatus.NotReplayable) {
                drawLine(palette.ink.copy(alpha = 0.42f), Offset(x, bottom - hair / 2), Offset(x + end, bottom - hair / 2), hair, pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx())), alpha = alpha * (1f - tone))
            } else {
                drawRect(palette.lineStrong, Offset(x, bottom - hair), Size(end, hair), alpha * (1f - tone))
            }
        } else if (program.offAir) {
            drawRect(palette.lineStrong, Offset(x, bottom - hair), Size(end, hair), alpha)
        }
        val thick = 3.dp.toPx()
        if (tone > 0f) drawRect(fill.copy(alpha = 0.34f), Offset(x, bottom - thick), Size(end, thick), alpha * tone)
        val done = when {
            replayTone && tone > 0f -> progress
            live -> ((nowMinute ?: 0f) - program.from) / (program.to - program.from)
            status == ProgramStatus.Replayable -> 1f
            else -> 0f
        }.coerceIn(0f, 1f)
        val base = if (live) palette.info else palette.accent
        if (done > 0f && !program.offAir) {
            val deep = if (live || tone > 0f) thick else 2.dp.toPx()
            drawRect(lerp(base, fill, tone), Offset(x, bottom - deep), Size(end * done, deep), alpha)
        }

        // ── 选中框：淡入淡出，同时从外面收拢一点 ──
        if (ring > 0f) {
            val grow = (1f - ring) * 3.dp.toPx()
            val stroke = 1.5.dp.toPx()
            val box = Rect(x + stroke / 2 - grow, y + 2.dp.toPx() + stroke / 2 - grow, x + width - 3.dp.toPx() - stroke / 2 + grow, bottom - stroke / 2 + grow)
            drawRoundRect(palette.info, box.topLeft, box.size, CornerRadius(8.dp.toPx()), Stroke(stroke), alpha * ring)
        }
    }
}

/** 一次只有一个是亮的（正在听、选中、按着）：新的亮起来，旧的暗下去。返回每一档现在有多亮（0–1）。 */
@Composable
internal fun rememberKeyed(current: String?, inMs: Int, outMs: Int): (String) -> Float {
    val lights = remember { mutableStateMapOf<String, Animatable<Float, AnimationVector1D>>() }
    val scope = rememberCoroutineScope()
    LaunchedEffect(current) {
        lights.toMap().forEach { (key, light) ->
            if (key != current) scope.launch {
                light.animateTo(0f, tween(outMs, easing = RadikoMotion.EaseSlide))
                if (lights[key] === light && light.value == 0f) lights.remove(key)
            }
        }
        if (current != null) scope.launch { lights.getOrPut(current) { Animatable(0f) }.animateTo(1f, tween(inMs, easing = RadikoMotion.EaseSlide)) }
    }
    return { key -> lights[key]?.value ?: 0f }
}

/** 滚轮：平时上下，按住 Shift 或者触控板横着划是左右。 */
private suspend fun PointerInputScope.wheel(scroll: GridScroll, scope: CoroutineScope) {
    awaitPointerEventScope {
        while (true) {
            val event = awaitPointerEvent()
            if (event.type != PointerEventType.Scroll) continue
            val step = 64.dp.toPx()
            val delta = event.changes.fold(Offset.Zero) { sum, change -> sum + change.scrollDelta }
            val sideways = event.keyboardModifiers.isShiftPressed && delta.x == 0f
            scope.launch { scroll.stop() }
            scroll.moveTo(scroll.x + (if (sideways) delta.y else delta.x) * step, scroll.y + (if (sideways) 0f else delta.y) * step)
            event.changes.forEach { it.consume() }
        }
    }
}

/** 按住拖（横竖一起，起手明显偏一边时只走那一边）、甩、点。还在滑的时候按一下只是停住。 */
private suspend fun PointerInputScope.gridGestures(
    scroll: GridScroll,
    scope: CoroutineScope,
    decay: DecayAnimationSpec<Float>,
    onPress: (Offset?) -> Unit,
    onTap: (Offset) -> Unit,
) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = true)
        val wasMoving = scroll.moving
        scope.launch { scroll.stop() }
        scroll.moving = true
        if (!wasMoving) onPress(down.position)
        val tracker = VelocityTracker()
        tracker.addPosition(down.uptimeMillis, down.position)
        var total = Offset.Zero
        var dragging = false
        var lockX = false
        var lockY = false
        val slop = if (down.type == PointerType.Mouse) 6.dp.toPx() else viewConfiguration.touchSlop
        var released = false
        while (true) {
            val event = awaitPointerEvent()
            val change = event.changes.firstOrNull { it.id == down.id } ?: break
            if (change.isConsumed && !dragging) break
            if (!change.pressed) {
                released = true
                break
            }
            val move = change.positionChange()
            tracker.addPosition(change.uptimeMillis, change.position)
            total += move
            if (!dragging && total.getDistance() > slop) {
                dragging = true
                onPress(null)
                lockX = abs(total.x) > 2.2f * abs(total.y)
                lockY = abs(total.y) > 2.2f * abs(total.x)
            }
            if (dragging) {
                scroll.moveTo(scroll.x - (if (lockY) 0f else move.x), scroll.y - (if (lockX) 0f else move.y))
                change.consume()
            }
        }
        onPress(null)
        if (dragging) {
            val speed = tracker.calculateVelocity()
            val throwing = Velocity(if (lockY) 0f else -speed.x, if (lockX) 0f else -speed.y)
            scope.launch {
                try {
                    scroll.fling(throwing, decay)
                } catch (_: CancellationException) {
                    // 又按下去了。
                }
            }
        } else {
            scroll.moving = false
            if (released && !wasMoving) onTap(down.position)
        }
    }
}
