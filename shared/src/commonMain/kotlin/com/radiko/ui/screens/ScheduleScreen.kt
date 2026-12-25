package com.radiko.ui.screens

import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.ui.draw.rotate
import androidx.compose.foundation.interaction.MutableInteractionSource
import com.radiko.ui.components.LocalWindowChrome
import com.radiko.ui.components.WindowControls
import com.radiko.ui.components.windowDragArea
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.radiko.i18n.AppStrings
import com.radiko.i18n.appStrings
import com.radiko.platform.openUrl
import com.radiko.program.ProgramStatus
import com.radiko.program.broadcastClock
import com.radiko.program.broadcastDayKey
import com.radiko.program.groupByBroadcastDay
import com.radiko.program.oldestReplayableDay
import com.radiko.program.parseTokyoCompactTimestamp
import com.radiko.program.progressAt
import com.radiko.program.statusAt
import com.radiko.station.ProgramEntry
import com.radiko.station.Station
import com.radiko.ui.theme.radikoPalette
import kotlinx.datetime.Instant

/**
 * 完整节目表：按 radiko 播出日（05:00 换日）分天，深夜写成 24:00、25:00。日期范围就是周节目表里的全部播出日
 * （往前 7 天到之后 6 天）。手机一天一页，分早上 / 白天 / 晚上 / 深夜四组；宽屏（≥980dp）是八列周视图加详情面板。
 *
 * 每档节目按 [statusAt] 分四种状态：可回听（▶，字浅一级）、不可回听（字最浅，点了完全没反应）、
 * 正在播（红点 + 红色进度线，点了回到播放页）、未播出（⌄，点了展开详情）。
 * 点可回听的节目：回听开关打开后进入回听页、停在开头、不自动播放；开关关着时只展开详情。
 */
@Composable
fun ScheduleScreen(
    station: Station?,
    subtitle: String?,
    programs: List<ProgramEntry>,
    scheduleDays: List<String>,
    selectedDayKey: String?,
    isLoading: Boolean,
    onSelectDay: (Int) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    replayActions: ReplayActions? = null,
    /** 点了正在播的那一档：回到直播播放页。默认等于返回。 */
    onOpenOnAir: () -> Unit = onBack,
) {
    val palette = radikoPalette()
    val now = rememberNow(15_000L)
    val actions = replayActions.activeReplayActions()?.takeIf { station?.liveUrl == null }
    val byDay = remember(programs) { programs.groupByBroadcastDay().associate { it.dayKey to it.programs } }
    val title = listOfNotNull(station?.name, subtitle).joinToString(" · ")

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(palette.page)
            // 空白的地方不要漏到底下的播放页去。
            .pointerInput(Unit) {},
    ) {
        if (maxWidth >= WideLayoutBreakpoint) {
            WeekSchedule(
                title = title,
                byDay = byDay,
                scheduleDays = scheduleDays,
                isLoading = isLoading,
                now = now,
                onBack = onBack,
                onOpenReplay = actions?.openProgram,
                onOpenOnAir = onOpenOnAir,
            )
        } else {
            DaySchedule(
                title = title,
                byDay = byDay,
                scheduleDays = scheduleDays,
                selectedDayKey = selectedDayKey,
                isLoading = isLoading,
                now = now,
                onSelectDay = onSelectDay,
                onBack = onBack,
                onOpenReplay = actions?.openProgram,
                onOpenOnAir = onOpenOnAir,
            )
        }
    }
}

// ---------------------------------------------------------------- 共用

/** 点一档节目会怎样：null 表示完全没反应（不可回听、停播）。 */
private fun programClick(
    status: ProgramStatus,
    program: ProgramEntry,
    onOpenReplay: ((ProgramEntry) -> Unit)?,
    onBack: () -> Unit,
    onShowDetail: () -> Unit,
): (() -> Unit)? = when (status) {
    ProgramStatus.NotReplayable -> null
    ProgramStatus.OnAir -> onBack
    ProgramStatus.Replayable -> onOpenReplay?.let { open -> { open(program) } } ?: onShowDetail
    ProgramStatus.Upcoming -> onShowDetail
}

/** 「11/22 周日」；今天写「今天 11/22 周日」。 */
private fun dayDateLabel(dayKey: String, todayKey: String, strings: AppStrings): String {
    val date = dayKeyDate(dayKey) ?: return dayKey
    return if (dayKey == todayKey) {
        strings.todayWithDate(date.monthNumber, date.dayOfMonth, date.dayOfWeek)
    } else {
        strings.monthDayWeekday(date.monthNumber, date.dayOfMonth, date.dayOfWeek)
    }
}

private fun broadcastRange(program: ProgramEntry): String {
    val dayKey = program.dayKey
    return "${broadcastClock(program.startAt, dayKey)} – ${broadcastClock(program.endAt, dayKey)}"
}

/** 详情里时间下面那一行：未播出写「22 分钟后开始」，正在播写剩余时间，过去的写日期和时段。 */
private fun detailStatusLine(program: ProgramEntry, status: ProgramStatus, now: Instant, todayKey: String, strings: AppStrings): String =
    when (status) {
        ProgramStatus.Upcoming -> minutesUntil(program.startAt, now)?.let(strings::startsIn).orEmpty()
        ProgramStatus.OnAir -> minutesUntil(program.endAt, now)?.let(strings::onAirTimeLeft).orEmpty()
        else -> "${dayDateLabel(program.dayKey, todayKey, strings)} · ${broadcastRange(program)}"
    }

@Composable
private fun ScheduleHeader(
    title: String,
    onBack: () -> Unit,
    onJumpToNow: () -> Unit,
    modifier: Modifier = Modifier,
    middle: @Composable (() -> Unit)? = null,
) {
    val strings = appStrings()
    val palette = radikoPalette()
    // 桌面上这一行就是窗口顶栏：行尾是窗口按钮，整行能拖动窗口。
    val chrome = LocalWindowChrome.current
    Row(
        modifier = modifier.fillMaxWidth().windowDragArea(chrome),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (middle != null) 10.dp else 4.dp),
    ) {
        HeaderIconButton(
            icon = PlayerIcons.ChevronLeft,
            contentDescription = strings.backToPlayer,
            onClick = onBack,
            tint = palette.ink,
            iconSize = 24.dp,
        )
        Column(modifier = if (middle != null) Modifier else Modifier.weight(1f)) {
            Text(strings.scheduleTitle, style = playerTextStyle(17, FontWeight.SemiBold, lineHeight = 1.3f), color = palette.ink)
            if (title.isNotBlank()) {
                Text(title, style = playerTextStyle(12), color = palette.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (middle != null) {
            Box(Modifier.weight(1f))
            middle()
        }
        // 「回到现在」：细边框胶囊，悬停细框和字渐变成瑠璃。
        val jumpInteraction = remember { MutableInteractionSource() }
        val jumpFrame = animatedFrame(jumpInteraction, restColor = palette.lineStrong, hoverScale = 1f, pressScale = 0.96f)
        val jumpInk = animatedHoverTint(jumpInteraction, rest = palette.ink, hover = palette.lineHover)
        Box(
            modifier = Modifier
                .height(36.dp)
                .scaled(jumpFrame)
                .frameBorder(1.dp, jumpFrame, RoundedCornerShape(18.dp))
                .hoverIfSupported(jumpInteraction)
                .clickable(interactionSource = jumpInteraction, indication = null, role = Role.Button, onClick = onJumpToNow)
                .padding(horizontal = 14.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(strings.jumpToNow, style = playerTextStyle(13, FontWeight.Medium), color = jumpInk)
        }
        WindowControls()
    }
}

/** 细框的小提示条（最早一天的过期提醒），没有底色。 */
@Composable
private fun HintBox(text: String, modifier: Modifier = Modifier) {
    val palette = radikoPalette()
    Text(
        text = text,
        style = playerTextStyle(12),
        color = palette.ink2,
        modifier = modifier
            .fillMaxWidth()
            .border(1.dp, palette.lineStrong, RoundedCornerShape(8.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp),
    )
}

/** 节目图、开播倒计时（或日期时段）、简介 4 行、节目网站。手机里就地展开，宽屏放在右边的面板里。 */
@Composable
internal fun ProgramDetailBody(
    program: ProgramEntry,
    status: ProgramStatus,
    now: Instant,
    todayKey: String,
    station: Station?,
    descriptionLines: Int,
    modifier: Modifier = Modifier,
    showHeading: Boolean = false,
) {
    val strings = appStrings()
    val palette = radikoPalette()
    val about = remember(program) { programAboutText(program) }
    val statusLine = detailStatusLine(program, status, now, todayKey, strings)
    // 简介先显示几行，放不下时能展开（和播放页的「关于本节目」一样）。
    var expanded by remember(program.stationId, program.startAt) { mutableStateOf(false) }
    var overflows by remember(about) { mutableStateOf(false) }
    Column(modifier = modifier.fillMaxWidth()) {
        ProgramCover(imageUrl = program.imageUrl, station = station, panelColor = palette.page)
        if (showHeading) {
            Text(
                text = "${dayDateLabel(program.dayKey, todayKey, strings)} · ${broadcastRange(program)}",
                style = playerTextStyle(13),
                color = palette.ink2,
                modifier = Modifier.padding(top = 14.dp),
            )
            Text(
                text = program.title,
                style = playerTextStyle(18, FontWeight.SemiBold, lineHeight = 1.4f),
                color = palette.ink,
                modifier = Modifier.padding(top = 4.dp),
            )
            program.performer?.takeIf { it.isNotBlank() }?.let {
                Text(it, style = playerTextStyle(14), color = palette.ink2, modifier = Modifier.padding(top = 2.dp))
            }
            val chip = when (status) {
                ProgramStatus.Upcoming, ProgramStatus.OnAir -> statusLine
                ProgramStatus.NotReplayable -> strings.replayUnavailable
                ProgramStatus.Replayable -> if (REPLAY_UI_ENABLED) strings.replayAvailable else ""
            }
            if (chip.isNotBlank()) {
                Text(
                    text = chip,
                    style = playerTextStyle(12),
                    color = palette.ink2,
                    modifier = Modifier
                        .padding(top = 10.dp)
                        .border(1.dp, palette.lineStrong, RoundedCornerShape(6.dp))
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                )
            }
        } else if (statusLine.isNotBlank()) {
            Text(statusLine, style = playerTextStyle(13), color = palette.ink2, modifier = Modifier.padding(top = 10.dp))
        }
        if (about.isNotBlank()) {
            Text(
                text = about,
                style = playerTextStyle(14, lineHeight = 1.75f),
                color = if (showHeading) palette.ink2 else palette.ink,
                maxLines = if (expanded) Int.MAX_VALUE else descriptionLines,
                overflow = TextOverflow.Ellipsis,
                onTextLayout = { layout -> if (!expanded) overflows = layout.hasVisualOverflow },
                modifier = Modifier
                    .padding(top = if (showHeading) 12.dp else 6.dp)
                    .animateContentSize(animationSpec = tween(durationMillis = 320, easing = RadikoMotion.Ease)),
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            if (overflows || expanded) {
                TextAction(text = if (expanded) strings.collapse else strings.readMore, height = 40.dp, onClick = { expanded = !expanded })
            }
            program.url?.takeIf { it.isNotBlank() }?.let { url ->
                TextAction(
                    text = strings.programWebsite,
                    icon = PlayerIcons.ExternalLink,
                    height = 40.dp,
                    onClick = { openUrl(url) },
                )
            }
        }
    }
}

// ---------------------------------------------------------------- 手机：一天一页

private sealed interface DayListItem {
    val key: String

    data class Hint(val text: String) : DayListItem {
        override val key: String get() = "hint"
    }

    data class Empty(val text: String) : DayListItem {
        override val key: String get() = "empty"
    }

    data class Header(val part: DayPart) : DayListItem {
        override val key: String get() = "part-${part.name}"
    }

    data class Row(val row: ScheduleRow) : DayListItem {
        override val key: String get() = "row-${row.startAt}"
    }
}

@Composable
private fun DaySchedule(
    title: String,
    byDay: Map<String, List<ProgramEntry>>,
    scheduleDays: List<String>,
    selectedDayKey: String?,
    isLoading: Boolean,
    now: Instant,
    onSelectDay: (Int) -> Unit,
    onBack: () -> Unit,
    onOpenReplay: ((ProgramEntry) -> Unit)?,
    onOpenOnAir: () -> Unit,
) {
    val strings = appStrings()
    val palette = radikoPalette()
    val todayKey = broadcastDayKey(now)
    val dayKey = selectedDayKey ?: todayKey
    val listState = rememberLazyListState()
    var expanded by remember(dayKey) { mutableStateOf(emptySet<String>()) }
    var jumpRequest by remember { mutableIntStateOf(0) }

    val items = remember(dayKey, byDay, isLoading) {
        buildList {
            if (REPLAY_UI_ENABLED && dayKey == oldestReplayableDay(now) && dayKey != todayKey) {
                add(DayListItem.Hint(strings.oldestReplayDayHint))
            }
            val sections = scheduleSections(dayKey, byDay[dayKey].orEmpty())
            if (sections.isEmpty()) {
                add(DayListItem.Empty(if (isLoading) strings.loading else strings.noScheduleAvailable))
            }
            sections.forEach { section ->
                add(DayListItem.Header(section.part))
                section.rows.forEach { add(DayListItem.Row(it)) }
            }
        }
    }

    // 打开时、换到今天、点「回到现在」时滚到正在播的那档。
    LaunchedEffect(dayKey, jumpRequest, items.size) {
        if (dayKey != todayKey) {
            listState.scrollToItem(0)
            return@LaunchedEffect
        }
        val index = items.indexOfFirst { item ->
            item is DayListItem.Row && item.row is ScheduleRow.Program && item.row.program.statusAt(now) == ProgramStatus.OnAir
        }
        if (index >= 0) listState.scrollToItem((index - 1).coerceAtLeast(0))
    }

    Column(modifier = Modifier.fillMaxSize().statusBarsPadding()) {
        ScheduleHeader(
            title = title,
            onBack = onBack,
            onJumpToNow = {
                val todayIndex = scheduleDays.indexOf(todayKey)
                if (todayIndex >= 0 && dayKey != todayKey) onSelectDay(todayIndex)
                jumpRequest++
            },
            modifier = Modifier.padding(start = 8.dp, end = if (LocalWindowChrome.current != null) 8.dp else 16.dp, top = 10.dp, bottom = 6.dp),
        )
        DateStrip(
            days = scheduleDays,
            selectedDayKey = dayKey,
            todayKey = todayKey,
            onSelectDay = onSelectDay,
        )
        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(bottom = 32.dp),
        ) {
            items(items, key = { it.key }) { item ->
                when (item) {
                    is DayListItem.Hint -> HintBox(item.text, Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp))
                    is DayListItem.Empty -> Text(
                        text = item.text,
                        style = playerTextStyle(13),
                        color = palette.ink2,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 24.dp),
                    )
                    is DayListItem.Header -> DayPartHeader(item.part)
                    is DayListItem.Row -> when (val row = item.row) {
                        is ScheduleRow.OffAir -> OffAirRow(row, dayKey)
                        is ScheduleRow.Program -> {
                            val program = row.program
                            val key = program.startAt
                            ScheduleProgramRow(
                                program = program,
                                dayKey = dayKey,
                                todayKey = todayKey,
                                now = now,
                                expanded = key in expanded,
                                onOpenReplay = onOpenReplay,
                                onBack = onOpenOnAir,
                                onToggle = { expanded = if (key in expanded) expanded - key else expanded + key },
                            )
                        }
                    }
                }
            }
        }
        Box(Modifier.navigationBarsPadding())
    }
}

/** 日期条：从往前 7 天到之后 6 天，今天写「今天」，选中的那天下面一条韓紅花。 */
@Composable
private fun DateStrip(
    days: List<String>,
    selectedDayKey: String,
    todayKey: String,
    onSelectDay: (Int) -> Unit,
) {
    val strings = appStrings()
    val palette = radikoPalette()
    val state = rememberLazyListState()
    val selectedIndex = days.indexOf(selectedDayKey)
    LaunchedEffect(selectedIndex, days.size) {
        if (selectedIndex >= 0) state.animateScrollToItem((selectedIndex - 3).coerceAtLeast(0))
    }
    Column(modifier = Modifier.fillMaxWidth()) {
        LazyRow(
            state = state,
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = strings.scheduleDateTabs },
        ) {
            itemsIndexed(days, key = { _, day -> day }) { index, day ->
                val date = dayKeyDate(day)
                val selected = day == selectedDayKey
                // 悬停字 0.24 秒变韓紅花；选中时下面的红线 0.42 秒从中间长出来，换日时旧的那条同时收回去。
                val tabInteraction = remember { MutableInteractionSource() }
                val color = animatedHoverTint(
                    interactionSource = tabInteraction,
                    rest = if (day < todayKey) palette.ink2 else palette.ink,
                    hover = if (selected) (if (day < todayKey) palette.ink2 else palette.ink) else palette.accent,
                )
                val underline by animateFloatAsState(
                    targetValue = if (selected) 1f else 0f,
                    animationSpec = RadikoMotion.slide(),
                    label = "date_tab_underline",
                )
                Column(
                    modifier = Modifier
                        .width(52.dp)
                        .height(56.dp)
                        .hoverIfSupported(tabInteraction)
                        .clickable(interactionSource = tabInteraction, indication = null, role = Role.Tab) { onSelectDay(index) }
                        .semantics { this.selected = selected },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Text(
                            text = if (day == todayKey) strings.todayLabel else date?.let { strings.weekdayShort(it.dayOfWeek) }.orEmpty(),
                            style = playerTextStyle(11),
                            color = color,
                            maxLines = 1,
                        )
                        Text(
                            text = date?.dayOfMonth?.toString() ?: day,
                            style = playerTextStyle(17, if (selected) FontWeight.SemiBold else FontWeight.Normal, lineHeight = 1.3f),
                            color = color,
                        )
                    }
                    Box(
                        Modifier
                            .fillMaxWidth(underline.coerceIn(0f, 1f))
                            .height(2.dp)
                            .background(palette.accent.copy(alpha = underline.coerceIn(0f, 1f))),
                    )
                }
            }
        }
        HorizontalDivider(thickness = 1.dp, color = palette.line)
    }
}

@Composable
private fun dayPartLabel(part: DayPart): String {
    val strings = appStrings()
    return when (part) {
        DayPart.Morning -> strings.dayPartMorning
        DayPart.Daytime -> strings.dayPartDaytime
        DayPart.Evening -> strings.dayPartEvening
        DayPart.LateNight -> strings.dayPartLateNight
    }
}

@Composable
private fun DayPartHeader(part: DayPart) {
    val strings = appStrings()
    val palette = radikoPalette()
    val name = dayPartLabel(part)
    val range = buildString {
        append("${part.startHour.toString().padStart(2, '0')}:00 – ${part.endHour}:00")
        if (part == DayPart.LateNight) append(" · ${strings.lateNightNote}")
    }
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 6.dp),
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(name, style = playerTextStyle(13, FontWeight.SemiBold), color = palette.ink)
        Text(range, style = playerTextStyle(12), color = palette.ink2)
    }
}

@Composable
private fun OffAirRow(row: ScheduleRow.OffAir, dayKey: String) {
    val strings = appStrings()
    val palette = radikoPalette()
    val start = broadcastClock(row.startAt, dayKey)
    val end = broadcastClock(row.endAt, dayKey)
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(start, style = playerTextStyle(13), color = palette.ink2, modifier = Modifier.width(44.dp))
            Text("${strings.offAir} · $start – $end", style = playerTextStyle(13), color = palette.ink2)
        }
        HorizontalDivider(thickness = 1.dp, color = palette.line)
    }
}

@Composable
private fun ScheduleProgramRow(
    program: ProgramEntry,
    dayKey: String,
    todayKey: String,
    now: Instant,
    expanded: Boolean,
    onOpenReplay: ((ProgramEntry) -> Unit)?,
    onBack: () -> Unit,
    onToggle: () -> Unit,
) {
    val strings = appStrings()
    val palette = radikoPalette()
    val status = program.statusAt(now)
    val onAir = status == ProgramStatus.OnAir
    val ink = when (status) {
        ProgramStatus.NotReplayable -> palette.ink3
        ProgramStatus.Replayable -> palette.ink2
        else -> palette.ink
    }
    val subColor = if (status == ProgramStatus.NotReplayable) palette.ink3 else palette.ink2
    val onClick = programClick(status, program, onOpenReplay, onBack, onShowDetail = onToggle)
    val canExpand = status == ProgramStatus.Upcoming || (status == ProgramStatus.Replayable && onOpenReplay == null)
    val rowInteraction = remember { MutableInteractionSource() }
    val titleColor = animatedHoverTint(rowInteraction, rest = ink, hover = if (onClick != null) palette.accent else ink)
    val playFrame = animatedFrame(rowInteraction, restColor = palette.lineStrong, hoverScale = 1.08f, pressScale = 0.94f)
    val playTint = animatedHoverTint(rowInteraction, rest = palette.ink2, hover = palette.lineHover)
    val chevronTurn by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = RadikoMotion.scale(),
        label = "schedule_row_chevron",
    )

    Column(modifier = Modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (onClick != null) {
                        Modifier
                            .hoverIfSupported(rowInteraction)
                            .clickable(interactionSource = rowInteraction, indication = null, role = Role.Button, onClick = onClick)
                    } else {
                        Modifier
                    },
                )
                .semantics {
                    if (canExpand) stateDescription = if (expanded) strings.collapse else strings.readMore
                },
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 16.dp, top = 12.dp, bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Column(modifier = Modifier.width(44.dp)) {
                    Text(broadcastClock(program.startAt, dayKey), style = playerTextStyle(15, FontWeight.SemiBold), color = ink)
                    Text(broadcastClock(program.endAt, dayKey), style = playerTextStyle(12), color = subColor)
                }
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        if (onAir) Box(Modifier.size(7.dp).background(palette.accent, CircleShape))
                        Text(
                            text = program.title,
                            style = playerTextStyle(15, if (onAir) FontWeight.SemiBold else FontWeight.Medium),
                            color = titleColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    program.performer?.takeIf { it.isNotBlank() }?.let {
                        Text(
                            text = it,
                            style = playerTextStyle(13),
                            color = subColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 1.dp),
                        )
                    }
                    if (onAir) {
                        minutesUntil(program.endAt, now)?.let {
                            Text(strings.onAirTimeLeft(it), style = playerTextStyle(12), color = palette.ink2, modifier = Modifier.padding(top = 3.dp))
                        }
                    }
                }
                when (status) {
                    ProgramStatus.Replayable -> Box(
                        modifier = Modifier
                            .size(30.dp)
                            .scaled(playFrame)
                            .frameBorder(1.dp, playFrame, CircleShape)
                            .semantics { contentDescription = strings.replayAvailable },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(PlayerIcons.Play, contentDescription = null, tint = playTint, modifier = Modifier.size(12.dp))
                    }
                    ProgramStatus.NotReplayable -> Text(
                        text = strings.replayUnavailable,
                        style = playerTextStyle(11),
                        color = palette.ink3,
                        modifier = Modifier.padding(top = 3.dp),
                    )
                    ProgramStatus.Upcoming -> Icon(
                        PlayerIcons.ChevronDown,
                        contentDescription = null,
                        tint = palette.ink2,
                        modifier = Modifier.padding(top = 2.dp).size(18.dp).rotate(chevronTurn),
                    )
                    ProgramStatus.OnAir -> Unit
                }
            }
            if (onAir) {
                Box(
                    Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth(program.progressAt(now).coerceIn(0.01f, 1f))
                        .height(2.dp)
                        .background(palette.accent),
                )
            }
        }
        AnimatedVisibility(
            visible = expanded && canExpand,
            enter = expandVertically(animationSpec = tween(durationMillis = 320, easing = RadikoMotion.Ease)) + fadeIn(tween(durationMillis = 240)),
            exit = shrinkVertically(animationSpec = tween(durationMillis = 320, easing = RadikoMotion.Ease)) + fadeOut(tween(durationMillis = 160)),
        ) {
            ProgramDetailBody(
                program = program,
                status = status,
                now = now,
                todayKey = todayKey,
                station = null,
                descriptionLines = 4,
                modifier = Modifier.padding(start = 78.dp, end = 20.dp, bottom = 14.dp),
            )
        }
        HorizontalDivider(thickness = 1.dp, color = palette.line)
    }
}

// ---------------------------------------------------------------- 宽屏：八列周视图

/** 一屏最多显示几天：默认是过去 7 天加今天。窗口不够宽时少显示几天（见 [weekColumnsFor]）。 */
private const val WEEK_COLUMNS = 8

/** 详情面板的宽度加上和格子之间的间距。 */
private val DetailPaneWidth = 300.dp
private val DetailPaneGap = 24.dp

/**
 * 窗口放得下几列：每列至少 [MinDayColumnWidth]，3 到 8 列。
 * 详情面板的位置一直留着（默认就选中正在播的那档），开关详情时列数不会跟着跳。
 */
internal fun weekColumnsFor(width: androidx.compose.ui.unit.Dp): Int {
    val forGrid = width - 48.dp - DetailPaneWidth - DetailPaneGap - TimeAxisWidth
    return (forGrid / MinDayColumnWidth).toInt().coerceIn(3, WEEK_COLUMNS)
}

@Composable
private fun WeekSchedule(
    title: String,
    byDay: Map<String, List<ProgramEntry>>,
    scheduleDays: List<String>,
    isLoading: Boolean,
    now: Instant,
    onBack: () -> Unit,
    onOpenReplay: ((ProgramEntry) -> Unit)?,
    onOpenOnAir: () -> Unit,
) {
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val columns = weekColumnsFor(maxWidth)
        val strings = appStrings()
        val palette = radikoPalette()
        val todayKey = broadcastDayKey(now)
        val todayIndex = scheduleDays.indexOf(todayKey)
        // 默认最右边一列是今天，往左是过去几天。
        val defaultStart = if (todayIndex >= 0) {
            (todayIndex - (columns - 1)).coerceAtLeast(0)
        } else {
            (scheduleDays.size - columns).coerceAtLeast(0)
        }
        val maxStart = (scheduleDays.size - columns).coerceAtLeast(0)
        val step = if (columns > 3) columns - 1 else columns
        var windowStart by remember(scheduleDays.size, todayIndex, columns) { mutableIntStateOf(defaultStart) }
        val windowDays = scheduleDays.drop(windowStart).take(columns)
        val onAirProgram = byDay[todayKey]?.firstOrNull { it.statusAt(now) == ProgramStatus.OnAir }
        var selected by remember(onAirProgram?.stationId) { mutableStateOf(onAirProgram) }
        // 纵轴按全部日子算，列宽按详情面板开着时算：翻页、关掉详情时格子都不会上下跳。
        val columnWidth = ((maxWidth - 48.dp - DetailPaneWidth - DetailPaneGap - TimeAxisWidth) / columns).value
        val scale = remember(byDay, columnWidth) { buildHourScale(byDay, columnWidth) }
        // 「现在」放在可见区域靠上的地方，前面还能看到一个小时。
        val nowMinute = parseTokyoCompactTimestamp("${todayKey}050000")?.let { (now - it).inWholeMinutes.toInt() } ?: 0
        var jump by remember { mutableStateOf(GridJump((nowMinute - 60).coerceAtLeast(0), smooth = false, seq = 0)) }
        fun scrollTo(minute: Int) {
            jump = GridJump(minute.coerceAtLeast(0), smooth = true, seq = jump.seq + 1)
        }
        var part by remember { mutableStateOf(DayPart.Morning) }

        Column(modifier = Modifier.fillMaxSize().statusBarsPadding()) {
            ScheduleHeader(
                title = title,
                onBack = onBack,
                onJumpToNow = {
                    windowStart = defaultStart
                    selected = onAirProgram
                    scrollTo(nowMinute - 60)
                },
                modifier = Modifier.padding(start = 16.dp, end = if (LocalWindowChrome.current != null) 8.dp else 24.dp, top = 10.dp, bottom = 10.dp),
                middle = {
                    if (windowDays.isNotEmpty()) DayPartTabs(current = part, onSelect = { scrollTo(it.startMinute) })
                    WeekPager(
                        windowDays = windowDays,
                        // 「过去 7 天和今天」只在八列都放得下、停在默认位置时写。
                        isDefault = columns == WEEK_COLUMNS && windowStart == defaultStart && todayIndex >= 0,
                        canGoEarlier = windowStart > 0,
                        canGoLater = windowStart < maxStart,
                        onEarlier = { windowStart = (windowStart - step).coerceAtLeast(0) },
                        onLater = { windowStart = (windowStart + step).coerceAtMost(maxStart) },
                    )
                },
            )
            HorizontalDivider(thickness = 1.dp, color = palette.line)
            Row(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(start = 24.dp, end = 24.dp, top = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(DetailPaneGap),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    // 图例讲的是能不能回听；整张表都不能回听的台不用画。
                    if (byDay.values.any { day -> day.any { it.timefreeAvailable } }) {
                        WeekLegend(oldestDay = scheduleDays.firstOrNull(), todayKey = todayKey, now = now)
                    }
                    if (windowDays.isEmpty()) {
                        Text(
                            text = if (isLoading) strings.loading else strings.noScheduleAvailable,
                            style = playerTextStyle(13),
                            color = palette.ink2,
                            modifier = Modifier.padding(vertical = 24.dp),
                        )
                    } else {
                        WeekGrid(
                            days = windowDays,
                            byDay = byDay,
                            todayKey = todayKey,
                            now = now,
                            selected = selected,
                            scale = scale,
                            columnWidth = columnWidth,
                            jump = jump,
                            onPartChange = { part = it },
                            onClickProgram = { program, status ->
                                programClick(status, program, onOpenReplay, onOpenOnAir, onShowDetail = { selected = program })?.invoke()
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                AnimatedContent(
                    targetState = selected,
                    transitionSpec = { fadeIn(tween(durationMillis = 240)) togetherWith fadeOut(tween(durationMillis = 160)) },
                    contentKey = { it?.let { program -> "${program.stationId}:${program.startAt}" } },
                    label = "schedule_detail_pane",
                ) { shownProgram ->
                    val program = shownProgram ?: return@AnimatedContent
                    val closeInteraction = remember { MutableInteractionSource() }
                    Column(
                        modifier = Modifier
                            .width(DetailPaneWidth)
                            .padding(bottom = 24.dp)
                            .border(1.dp, palette.line, RoundedCornerShape(16.dp))
                            .padding(16.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(strings.programDetailLabel, style = playerTextStyle(12), color = palette.ink2, modifier = Modifier.weight(1f))
                            Box(
                                modifier = Modifier
                                    .size(32.dp)
                                    .hoverIfSupported(closeInteraction)
                                    .clickable(interactionSource = closeInteraction, indication = null, role = Role.Button) { selected = null }
                                    .semantics { contentDescription = strings.closeDetail },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    PlayerIcons.Close,
                                    contentDescription = null,
                                    tint = animatedHoverTint(closeInteraction, rest = palette.ink2),
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                        ProgramDetailBody(
                            program = program,
                            status = program.statusAt(now),
                            now = now,
                            todayKey = todayKey,
                            station = null,
                            descriptionLines = 5,
                            showHeading = true,
                            // 简介展开以后在面板里滚动。
                            modifier = Modifier.padding(top = 6.dp).weight(1f, fill = false).verticalScroll(rememberScrollState()),
                        )
                    }
                }
            }
        }
    }
}

/** 早上 / 白天 / 晚上 / 深夜：点了滚到那一段，现在看到的那一段下面有一条韓紅花。 */
@Composable
private fun DayPartTabs(current: DayPart, onSelect: (DayPart) -> Unit) {
    val palette = radikoPalette()
    Row(modifier = Modifier.padding(end = 6.dp)) {
        DayPart.entries.forEach { part ->
            val selected = part == current
            val interaction = remember { MutableInteractionSource() }
            val ink = animatedHoverTint(interaction, rest = if (selected) palette.ink else palette.ink2, hover = if (selected) palette.ink else palette.accent)
            val underline by animateFloatAsState(if (selected) 1f else 0f, RadikoMotion.slide(), label = "day_part_underline")
            Box(
                modifier = Modifier
                    .height(36.dp)
                    .hoverIfSupported(interaction)
                    .clickable(interactionSource = interaction, indication = null, role = Role.Tab) { onSelect(part) }
                    .semantics { this.selected = selected }
                    .drawBehind {
                        val inset = 10.dp.toPx()
                        val width = (size.width - inset * 2) * underline.coerceIn(0f, 1f)
                        if (width > 0f) {
                            drawRect(
                                color = palette.accent,
                                topLeft = Offset((size.width - width) / 2f, size.height - 6.dp.toPx()),
                                size = Size(width, 2.dp.toPx()),
                            )
                        }
                    }
                    .padding(horizontal = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(dayPartLabel(part), style = playerTextStyle(13, if (selected) FontWeight.SemiBold else FontWeight.Normal), color = ink)
            }
        }
    }
}

@Composable
private fun WeekPager(
    windowDays: List<String>,
    isDefault: Boolean,
    canGoEarlier: Boolean,
    canGoLater: Boolean,
    onEarlier: () -> Unit,
    onLater: () -> Unit,
) {
    val strings = appStrings()
    val palette = radikoPalette()
    fun short(day: String) = dayKeyDate(day)?.let { "${it.monthNumber}/${it.dayOfMonth}" } ?: day
    val range = if (windowDays.isEmpty()) "" else "${short(windowDays.first())} – ${short(windowDays.last())}"
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        PagerButton(PlayerIcons.ChevronLeft, strings.earlierDays, canGoEarlier, onEarlier)
        Text(
            text = if (isDefault) "$range · ${strings.pastWeekAndToday}" else range,
            style = playerTextStyle(14, FontWeight.Medium),
            color = palette.ink,
        )
        PagerButton(PlayerIcons.ChevronRight, strings.laterDays, canGoLater, onLater)
    }
}

@Composable
private fun PagerButton(icon: ImageVector, label: String, enabled: Boolean, onClick: () -> Unit) {
    val palette = radikoPalette()
    val interactionSource = remember { MutableInteractionSource() }
    val tint = animatedHoverTint(interactionSource, rest = palette.ink, hover = if (enabled) palette.accent else palette.ink)
    Box(
        modifier = Modifier
            .size(40.dp)
            .scaled(animatedPressScale(interactionSource, hoverScale = 1f, pressScale = 0.9f, enabled = enabled))
            .hoverIfSupported(interactionSource)
            .clickable(interactionSource = interactionSource, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = tint.copy(alpha = if (enabled) 1f else 0.35f),
            modifier = Modifier.size(18.dp),
        )
    }
}
