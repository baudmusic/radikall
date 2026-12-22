package com.radiko.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import com.radiko.i18n.appStrings
import com.radiko.program.ProgramStatus
import com.radiko.program.broadcastClock
import com.radiko.program.oldestReplayableDay
import com.radiko.program.parseTokyoCompactTimestamp
import com.radiko.program.statusAt
import com.radiko.program.tokyoCompactTimestamp
import com.radiko.station.ProgramEntry
import com.radiko.ui.theme.radikoPalette
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.datetime.Instant

internal val TimeAxisWidth = 56.dp

/** 滚动请求：[seq] 每次加一，同一个位置点两次也算两次。 */
internal data class GridJump(val minute: Int, val smooth: Boolean, val seq: Int)

/** 一列至少这么宽才放得下标题；窗口不够宽时少显示几天，用左右箭头翻。 */
internal val MinDayColumnWidth = 104.dp

/** 图例：四种方块，右边是最早那天的过期提醒（回听开关打开后才显示）。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun WeekLegend(oldestDay: String?, todayKey: String, now: Instant) {
    val strings = appStrings()
    val palette = radikoPalette()
    FlowRow(
        modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(18.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        LegendSwatch(strings.replayAvailable) {
            Box(
                Modifier
                    .size(22.dp, 14.dp)
                    .background(palette.page, RoundedCornerShape(3.dp))
                    .border(1.dp, palette.lineStrong, RoundedCornerShape(3.dp)),
            ) {
                Icon(
                    PlayerIcons.Play,
                    contentDescription = null,
                    tint = palette.ink2,
                    modifier = Modifier.align(Alignment.TopEnd).padding(top = 2.dp, end = 2.dp).size(7.dp),
                )
            }
        }
        LegendSwatch(strings.replayUnavailableLegend) {
            Box(Modifier.size(22.dp, 14.dp).dashedBorder(palette.lineStrong, 3.dp))
        }
        LegendSwatch(strings.onAirNow) {
            Box(
                Modifier
                    .size(22.dp, 14.dp)
                    .background(palette.page, RoundedCornerShape(3.dp))
                    .border(2.dp, palette.accent, RoundedCornerShape(3.dp)),
            )
        }
        LegendSwatch(strings.upcomingLegend) {
            Box(
                Modifier
                    .size(22.dp, 14.dp)
                    .border(1.dp, palette.line, RoundedCornerShape(3.dp)),
            )
        }
        if (REPLAY_UI_ENABLED && oldestDay != null && oldestDay != todayKey && oldestDay == oldestReplayableDay(now)) {
            val date = dayKeyDate(oldestDay)
            Text(
                text = strings.oldestReplayDayExpires(date?.let { "${it.monthNumber}/${it.dayOfMonth}" } ?: oldestDay),
                style = playerTextStyle(12),
                color = palette.ink2,
            )
        }
    }
}

@Composable
private fun LegendSwatch(label: String, swatch: @Composable () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        swatch()
        Text(label, style = playerTextStyle(12), color = radikoPalette().ink2)
    }
}

private fun Modifier.dashedBorder(color: Color, corner: Dp, width: Dp = 1.dp): Modifier = drawBehind {
    val stroke = width.toPx()
    drawRoundRect(
        color = color,
        topLeft = Offset(stroke / 2f, stroke / 2f),
        size = Size(size.width - stroke, size.height - stroke),
        cornerRadius = CornerRadius(corner.toPx()),
        style = Stroke(width = stroke, pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()))),
    )
}

/**
 * 八列周视图：左边是 05:00–28:00 的时间轴，每列一个播出日，每个小时的高度看这个小时有多挤（见 [HourScale]）。
 * 打开时滚到现在前一小时；今天那列有一条红色的「现在」线。字没显示全的方块，鼠标悬停出完整的标题、主持人和时段。
 */
@Composable
internal fun WeekGrid(
    days: List<String>,
    byDay: Map<String, List<ProgramEntry>>,
    todayKey: String,
    now: Instant,
    selected: ProgramEntry?,
    scale: HourScale,
    /** 一列大概多宽（dp），用来估标题要几行。 */
    columnWidth: Float,
    jump: GridJump,
    /** 滚到了早上 / 白天 / 晚上 / 深夜哪一段。 */
    onPartChange: (DayPart) -> Unit,
    onClickProgram: (ProgramEntry, ProgramStatus) -> Unit,
    modifier: Modifier = Modifier,
) {
    val strings = appStrings()
    val palette = radikoPalette()
    val density = LocalDensity.current
    val scroll = rememberScrollState()
    val nowMinute = parseTokyoCompactTimestamp("${todayKey}050000")
        ?.let { (now - it).inWholeMinutes.toInt() }
        ?.coerceIn(0, BROADCAST_DAY_MINUTES)
        ?: 0

    var opened by remember { mutableStateOf(false) }
    LaunchedEffect(jump.seq) {
        val target = with(density) { scale.yOf(jump.minute).dp.roundToPx() }
        // 刚打开时直接就位，不从 05:00 滑下来。
        if (jump.smooth && opened) scroll.animateScrollTo(target, RadikoMotion.slide()) else scroll.scrollTo(target)
        opened = true
    }
    // 纵轴变了（窗口宽度变了、节目表刷新了）：可见区域顶端还停在原来那个时刻。
    var shownScale by remember { mutableStateOf(scale) }
    LaunchedEffect(scale) {
        if (shownScale === scale) return@LaunchedEffect
        val minute = shownScale.minuteAt(with(density) { scroll.value.toDp() }.value)
        shownScale = scale
        scroll.scrollTo(with(density) { scale.yOf(minute).dp.roundToPx() })
    }
    LaunchedEffect(scale, scroll) {
        snapshotFlow { dayPartAt(scale, scroll.value / density.density, scroll.viewportSize / density.density) }
            .distinctUntilChanged()
            .collect { onPartChange(it) }
    }

    Column(modifier = modifier.fillMaxWidth()) {
        Row(modifier = Modifier.fillMaxWidth()) {
            Spacer(Modifier.width(TimeAxisWidth))
            days.forEach { day ->
                val date = dayKeyDate(day)
                val today = day == todayKey
                val color = if (day < todayKey) palette.ink2 else palette.ink
                Column(
                    modifier = Modifier.weight(1f).height(52.dp).semantics { this.selected = today },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Text(
                            text = if (today) strings.todayLabel else date?.let { strings.weekdayShort(it.dayOfWeek) }.orEmpty(),
                            style = playerTextStyle(11),
                            color = color,
                        )
                        Text(
                            text = date?.dayOfMonth?.toString() ?: day,
                            style = playerTextStyle(16, if (today) FontWeight.SemiBold else FontWeight.Normal, lineHeight = 1.3f),
                            color = color,
                        )
                    }
                    Box(Modifier.fillMaxWidth().height(2.dp).background(if (today) palette.accent else Color.Transparent))
                }
            }
        }
        HorizontalDivider(thickness = 1.dp, color = palette.line)
        Box(modifier = Modifier.weight(1f).fillMaxWidth().padding(top = 10.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(scroll)
                    .padding(top = 8.dp, bottom = 24.dp),
            ) {
                TimeAxis(scale = scale, nowMinute = nowMinute.takeIf { todayKey in days }, nowClock = calendarClock(tokyoCompactTimestamp(now)))
                days.forEach { day ->
                    DayColumn(
                        dayKey = day,
                        programs = byDay[day].orEmpty(),
                        scale = scale,
                        columnWidth = columnWidth,
                        scrolling = scroll.isScrollInProgress,
                        now = now,
                        nowMinute = nowMinute.takeIf { day == todayKey },
                        selected = selected,
                        onClickProgram = onClickProgram,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun TimeAxis(scale: HourScale, nowMinute: Int?, nowClock: String) {
    val palette = radikoPalette()
    Box(modifier = Modifier.width(TimeAxisWidth).height(scale.total.dp)) {
        for (hour in 5 until 29) {
            val y = scale.offsets[hour - 5]
            // 「现在」的红牌附近不再写整点，免得叠在一起。
            if (nowMinute != null && kotlin.math.abs(y - scale.yOf(nowMinute)) < 18f) continue
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .offset(y = y.dp - 7.dp),
            ) {
                Text(
                    text = "${hour.toString().padStart(2, '0')}:00",
                    style = playerTextStyle(11),
                    color = palette.ink2,
                    modifier = Modifier.align(Alignment.TopEnd).padding(end = 10.dp),
                )
            }
        }
        nowMinute?.let { minute ->
            Box(modifier = Modifier.fillMaxWidth().offset(y = scale.yOf(minute).dp - 9.dp)) {
                Text(
                    text = nowClock,
                    style = playerTextStyle(11, FontWeight.SemiBold),
                    color = palette.onAccent,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(end = 6.dp)
                        .background(palette.accent, RoundedCornerShape(4.dp))
                        .padding(horizontal = 5.dp, vertical = 1.dp),
                )
            }
        }
    }
}

@Composable
private fun DayColumn(
    dayKey: String,
    programs: List<ProgramEntry>,
    scale: HourScale,
    columnWidth: Float,
    scrolling: Boolean,
    now: Instant,
    nowMinute: Int?,
    selected: ProgramEntry?,
    onClickProgram: (ProgramEntry, ProgramStatus) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = radikoPalette()
    val blocks = remember(dayKey, programs) { weekBlocks(dayKey, programs) }
    Box(
        modifier = modifier
            .height(scale.total.dp)
            .drawBehind {
                val line = palette.line
                drawLine(line, Offset(0f, 0f), Offset(0f, size.height), strokeWidth = 1.dp.toPx())
                val dashes = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx()))
                for (hour in 0 until 24) {
                    val y = scale.offsets[hour].dp.toPx()
                    drawLine(line, Offset(0f, y), Offset(size.width, y), strokeWidth = 1.dp.toPx())
                    // 半点画一条淡淡的虚线，短节目多的时候好对时间。
                    val half = scale.yOf(hour * 60 + 30).dp.toPx()
                    drawLine(
                        line.copy(alpha = line.alpha * 0.5f),
                        Offset(0f, half),
                        Offset(size.width, half),
                        strokeWidth = 1.dp.toPx(),
                        pathEffect = dashes,
                    )
                }
            },
    ) {
        blocks.forEach { block ->
            WeekBlockView(
                block = block,
                dayKey = dayKey,
                scale = scale,
                columnWidth = columnWidth,
                scrolling = scrolling,
                status = block.program.statusAt(now),
                selected = selected?.startAt == block.program.startAt && selected.stationId == block.program.stationId,
                onClick = onClickProgram,
            )
        }
        nowMinute?.let { minute ->
            Box(
                Modifier
                    .fillMaxWidth()
                    .offset(y = scale.yOf(minute).dp - 1.dp)
                    .height(2.dp)
                    .background(palette.accent),
            )
            Box(
                Modifier
                    .offset(x = (-4).dp, y = scale.yOf(minute).dp - 4.dp)
                    .size(8.dp)
                    .background(palette.accent, CircleShape),
            )
        }
    }
}

@Composable
private fun WeekBlockView(
    block: WeekBlock,
    dayKey: String,
    scale: HourScale,
    columnWidth: Float,
    scrolling: Boolean,
    status: ProgramStatus,
    selected: Boolean,
    onClick: (ProgramEntry, ProgramStatus) -> Unit,
) {
    val strings = appStrings()
    val palette = radikoPalette()
    val program = block.program
    val offAir = program.isOffAir()
    val top = scale.yOf(block.startMinute)
    val height = (scale.yOf(block.startMinute + block.durationMinutes) - top - BLOCK_GAP_DP).coerceAtLeast(4f)
    val title = if (offAir) strings.offAir else program.title
    val layout = blockLayout(height, title, program.performer, columnWidth)
    // 标题有没有显示全：没有的话悬停出提示。
    var titleCut by remember(program, layout) { mutableStateOf(false) }
    val blocked = status == ProgramStatus.NotReplayable
    // 字色三档：正在播 / 未播出最深，可回听浅一级，不可回听（和停播）最浅。
    val titleColor = when {
        blocked || offAir -> palette.ink3
        status == ProgramStatus.Replayable -> palette.ink2
        else -> palette.ink
    }
    val timeColor = if (blocked || offAir) palette.ink3 else palette.ink2
    val shape = RoundedCornerShape(6.dp)
    val background = when {
        blocked || offAir -> Color.Transparent
        status == ProgramStatus.OnAir -> palette.page
        else -> palette.page
    }
    val time = broadcastClock(program.startAt, dayKey)
    val clickable = !offAir && status != ProgramStatus.NotReplayable
    val interactionSource = remember { MutableInteractionSource() }
    val hovered by interactionSource.collectIsHoveredAsState()
    val onAir = status == ProgramStatus.OnAir
    // 正在播的那档默认就是选中的，仍然用红框表示「正在播」。
    val restBorder = when {
        onAir -> palette.accent
        selected -> palette.info
        status == ProgramStatus.Replayable -> palette.lineStrong
        else -> palette.line
    }
    val borderColor by animateColorAsState(
        targetValue = if (hovered && clickable && !onAir && !selected) palette.lineHover else restBorder,
        animationSpec = RadikoMotion.color(),
        label = "week_block_border",
    )
    val pressScale = animatedPressScale(interactionSource, hoverScale = 1f, pressScale = 0.97f, enabled = clickable)

    Box(
        modifier = Modifier
            .padding(horizontal = 3.dp)
            .fillMaxWidth()
            .offset(y = top.dp)
            .height(height.dp)
            .scaled(pressScale)
            .clip(shape)
            .background(background)
            .then(
                if (blocked || offAir) {
                    Modifier.dashedBorder(palette.lineStrong, 6.dp)
                } else {
                    Modifier.border(if (onAir || selected) 2.dp else 1.dp, borderColor, shape)
                },
            )
            // 不能点的方块（不可回听）也要能悬停看完整标题。
            .hoverIfSupported(interactionSource)
            .then(
                if (clickable) {
                    Modifier.clickable(interactionSource = interactionSource, indication = null, role = Role.Button) { onClick(program, status) }
                } else {
                    Modifier
                },
            )
            .semantics {
                this.selected = selected
                if (layout == BlockLayout.Bare) contentDescription = "$time $title"
            }
            .padding(
                when (layout) {
                    BlockLayout.Bare, BlockLayout.Line -> PaddingValues(horizontal = 6.dp)
                    is BlockLayout.Compact -> PaddingValues(horizontal = 7.dp, vertical = 3.dp)
                    is BlockLayout.Full -> PaddingValues(horizontal = 7.dp, vertical = 4.dp)
                },
            ),
    ) {
        val inlineTitle = buildAnnotatedString {
            withStyle(SpanStyle(color = timeColor, fontSize = 11.sp, fontWeight = FontWeight.Normal)) { append(time) }
            if (status == ProgramStatus.Replayable && !offAir) appendInlineContent(INLINE_PLAY, "▶")
            append(" ")
            append(title)
        }
        when (layout) {
            BlockLayout.Bare -> Unit
            BlockLayout.Line -> Text(
                text = inlineTitle,
                inlineContent = inlinePlay(palette.ink2),
                style = playerTextStyle(11, lineHeight = 1.2f),
                color = titleColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                onTextLayout = { titleCut = it.hasVisualOverflow },
                modifier = Modifier.align(Alignment.CenterStart),
            )
            is BlockLayout.Compact -> Text(
                text = inlineTitle,
                inlineContent = inlinePlay(palette.ink2),
                style = playerTextStyle(11.5.sp, FontWeight.SemiBold, lineHeight = 15f / 11.5f),
                color = titleColor,
                maxLines = layout.lines,
                overflow = TextOverflow.Ellipsis,
                onTextLayout = { titleCut = it.hasVisualOverflow },
            )
            is BlockLayout.Full -> Column {
                Text(time, style = playerTextStyle(11), color = timeColor)
                Text(
                    text = title,
                    style = playerTextStyle(12, FontWeight.SemiBold, lineHeight = 1.35f),
                    color = titleColor,
                    maxLines = layout.lines,
                    overflow = TextOverflow.Ellipsis,
                    onTextLayout = { titleCut = it.hasVisualOverflow },
                )
                if (layout.performer) {
                    Text(
                        text = program.performer.orEmpty(),
                        style = playerTextStyle(11),
                        color = timeColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
        }
        if (layout is BlockLayout.Full && status == ProgramStatus.Replayable && !offAir) {
            Icon(
                PlayerIcons.Play,
                contentDescription = strings.replayAvailable,
                tint = palette.ink2,
                modifier = Modifier.align(Alignment.TopEnd).padding(top = 2.dp).size(10.dp),
            )
        }
        val performerHidden = !program.performer.isNullOrBlank() && (layout as? BlockLayout.Full)?.performer != true
        if (!offAir && (layout == BlockLayout.Bare || titleCut || performerHidden)) {
            BlockTip(program = program, dayKey = dayKey, status = status, visible = hovered && !scrolling)
        }
    }
}

private const val INLINE_PLAY = "play"

/** 时间后面的小 ▶：可回听。字体里没有合适的字符，用图标。 */
@Composable
private fun inlinePlay(tint: Color): Map<String, InlineTextContent> = mapOf(
    INLINE_PLAY to InlineTextContent(Placeholder(10.sp, 8.sp, PlaceholderVerticalAlign.TextCenter)) {
        Icon(PlayerIcons.Play, contentDescription = null, tint = tint, modifier = Modifier.padding(start = 3.dp).size(7.dp))
    },
)

/**
 * 悬停提示：方块里没显示全的标题、主持人和时段。停 0.26 秒才出，移开就收。
 * 放在方块右边，右边放不下就放左边；不接鼠标，不挡下面的方块。
 */
@Composable
private fun BlockTip(program: ProgramEntry, dayKey: String, status: ProgramStatus, visible: Boolean) {
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(visible) {
        if (visible) delay(260)
        shown = visible
    }
    if (!shown) return
    val strings = appStrings()
    val palette = radikoPalette()
    val gap = with(LocalDensity.current) { 8.dp.roundToPx() }
    val statusLabel = when (status) {
        ProgramStatus.OnAir -> strings.onAirNow
        ProgramStatus.Replayable -> strings.replayAvailable
        ProgramStatus.NotReplayable -> strings.replayUnavailable
        ProgramStatus.Upcoming -> strings.upcomingLegend
    }
    Popup(popupPositionProvider = remember(gap) { BesideBlock(gap) }) {
        Column(
            modifier = Modifier
                .width(260.dp)
                .shadow(8.dp, RoundedCornerShape(10.dp))
                .background(palette.page, RoundedCornerShape(10.dp))
                .border(1.dp, palette.lineStrong, RoundedCornerShape(10.dp))
                .padding(horizontal = 12.dp, vertical = 10.dp),
        ) {
            Text(
                "${broadcastClock(program.startAt, dayKey)} – ${broadcastClock(program.endAt, dayKey)} · $statusLabel",
                style = playerTextStyle(12),
                color = palette.ink2,
            )
            Text(program.title, style = playerTextStyle(13, FontWeight.SemiBold), color = palette.ink, modifier = Modifier.padding(top = 2.dp))
            program.performer?.takeIf { it.isNotBlank() }?.let {
                Text(it, style = playerTextStyle(12), color = palette.ink2, modifier = Modifier.padding(top = 2.dp))
            }
        }
    }
}

private class BesideBlock(private val gap: Int) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val right = anchorBounds.right + gap
        val x = if (right + popupContentSize.width <= windowSize.width - gap) right else (anchorBounds.left - gap - popupContentSize.width).coerceAtLeast(gap)
        val y = anchorBounds.top.coerceAtMost(windowSize.height - popupContentSize.height - gap).coerceAtLeast(gap)
        return IntOffset(x, y)
    }
}
