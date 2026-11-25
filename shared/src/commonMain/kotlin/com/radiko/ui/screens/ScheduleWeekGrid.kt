package com.radiko.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.radiko.i18n.appStrings
import com.radiko.program.ProgramStatus
import com.radiko.program.broadcastClock
import com.radiko.program.oldestReplayableDay
import com.radiko.program.parseTokyoCompactTimestamp
import com.radiko.program.statusAt
import com.radiko.program.tokyoCompactTimestamp
import com.radiko.station.ProgramEntry
import com.radiko.ui.theme.radikoPalette
import kotlinx.datetime.Instant

/**
 * 周视图里 1 分钟画多高：一小时 120dp，一个播出日 05:00–29:00 一共 2880dp（在格子里上下滚动）。
 * 草案里的 1dp / 分钟只够画 J-WAVE 那种一档一小时的电台；TOKYO FM 之类 10 分钟、30 分钟的节目很多，
 * 那样画出来只剩一条条看不清的细缝。
 */
private const val MINUTE_DP = 2f
private val MinuteHeight = MINUTE_DP.dp
internal val TimeAxisWidth = 56.dp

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
 * 八列周视图：左边是 05:00–28:00 的时间轴，每列一个播出日，方块的高度就是节目时长。
 * 打开时滚到现在前两小时；今天那列有一条红色的「现在」线。
 */
@Composable
internal fun WeekGrid(
    days: List<String>,
    byDay: Map<String, List<ProgramEntry>>,
    todayKey: String,
    now: Instant,
    selected: ProgramEntry?,
    jumpRequest: Int,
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

    LaunchedEffect(jumpRequest) {
        // 「现在」放在可见区域靠上的地方，前面还能看到一个小时。
        val target = with(density) { (MinuteHeight * (nowMinute - 60).coerceAtLeast(0)).roundToPx() }
        scroll.scrollTo(target)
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
                TimeAxis(nowMinute = nowMinute.takeIf { todayKey in days }, nowClock = calendarClock(tokyoCompactTimestamp(now)))
                days.forEach { day ->
                    DayColumn(
                        dayKey = day,
                        programs = byDay[day].orEmpty(),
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
private fun TimeAxis(nowMinute: Int?, nowClock: String) {
    val palette = radikoPalette()
    Box(modifier = Modifier.width(TimeAxisWidth).height(MinuteHeight * BROADCAST_DAY_MINUTES)) {
        for (hour in 5 until 29) {
            // 「现在」的红牌附近不再写整点，免得叠在一起。
            if (nowMinute != null && kotlin.math.abs((hour - 5) * 60 - nowMinute) < 16) continue
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .offset(y = MinuteHeight * ((hour - 5) * 60) - 7.dp),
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
            Box(modifier = Modifier.fillMaxWidth().offset(y = MinuteHeight * minute - 9.dp)) {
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
    now: Instant,
    nowMinute: Int?,
    selected: ProgramEntry?,
    onClickProgram: (ProgramEntry, ProgramStatus) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = radikoPalette()
    val blocks = weekBlocks(dayKey, programs)
    Box(
        modifier = modifier
            .height(MinuteHeight * BROADCAST_DAY_MINUTES)
            .drawBehind {
                val line = palette.line
                drawLine(line, Offset(0f, 0f), Offset(0f, size.height), strokeWidth = 1.dp.toPx())
                val hour = (MinuteHeight * 60).toPx()
                var y = 0f
                while (y < size.height) {
                    drawLine(line, Offset(0f, y), Offset(size.width, y), strokeWidth = 1.dp.toPx())
                    // 半点画一条淡淡的虚线，短节目多的时候好对时间。
                    drawLine(
                        line.copy(alpha = line.alpha * 0.5f),
                        Offset(0f, y + hour / 2f),
                        Offset(size.width, y + hour / 2f),
                        strokeWidth = 1.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx())),
                    )
                    y += hour
                }
            },
    ) {
        blocks.forEach { block ->
            WeekBlockView(
                block = block,
                dayKey = dayKey,
                status = block.program.statusAt(now),
                selected = selected?.startAt == block.program.startAt && selected.stationId == block.program.stationId,
                onClick = onClickProgram,
            )
        }
        nowMinute?.let { minute ->
            Box(
                Modifier
                    .fillMaxWidth()
                    .offset(y = MinuteHeight * minute - 1.dp)
                    .height(2.dp)
                    .background(palette.accent),
            )
            Box(
                Modifier
                    .offset(x = (-4).dp, y = MinuteHeight * minute - 4.dp)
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
    status: ProgramStatus,
    selected: Boolean,
    onClick: (ProgramEntry, ProgramStatus) -> Unit,
) {
    val strings = appStrings()
    val palette = radikoPalette()
    val program = block.program
    val offAir = program.isOffAir()
    // 方块高度（dp）：节目时长 × 每分钟的高度，上下各留 1dp 缝。
    val height = (block.durationMinutes * MINUTE_DP - 2f).coerceAtLeast(4f)
    // 太矮（不到 8 分钟左右）的方块放不下一行字，只画色块；点它在右边看详情。
    val bare = height < 16f
    val tiny = !bare && height < 40f
    val showPerformer = !bare && !tiny && height >= 96f && !program.performer.isNullOrBlank()
    val lines = ((height - 8f - 15f - if (showPerformer) 16f else 0f) / 17f).toInt().coerceIn(1, 5)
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
    val title = if (offAir) strings.offAir else program.title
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
            .offset(y = MinuteHeight * block.startMinute)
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
            .then(
                if (clickable) {
                    Modifier
                        .hoverIfSupported(interactionSource)
                        .clickable(interactionSource = interactionSource, indication = null, role = Role.Button) { onClick(program, status) }
                } else {
                    Modifier
                },
            )
            .semantics { this.selected = selected }
            .padding(if (tiny || bare) PaddingValues(horizontal = 6.dp) else PaddingValues(horizontal = 7.dp, vertical = 4.dp)),
    ) {
        if (bare) {
            // 只有色块。
        } else if (tiny) {
            Text(
                text = buildAnnotatedString {
                    withStyle(SpanStyle(color = timeColor)) { append(time) }
                    append(" ")
                    append(title)
                },
                style = playerTextStyle(11, lineHeight = 1.2f),
                color = titleColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.align(Alignment.CenterStart),
            )
        } else {
            Column {
                Text(time, style = playerTextStyle(11), color = timeColor)
                Text(
                    text = title,
                    style = playerTextStyle(12, FontWeight.SemiBold, lineHeight = 1.35f),
                    color = titleColor,
                    maxLines = lines,
                    overflow = TextOverflow.Ellipsis,
                )
                if (showPerformer) {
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
            if (status == ProgramStatus.Replayable && !offAir) {
                Icon(
                    PlayerIcons.Play,
                    contentDescription = strings.replayAvailable,
                    tint = palette.ink2,
                    modifier = Modifier.align(Alignment.TopEnd).padding(top = 2.dp).size(10.dp),
                )
            }
        }
    }
}
