package com.radiko.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.radiko.i18n.appStrings
import com.radiko.i18n.savedStrings
import com.radiko.i18n.timetableStrings
import com.radiko.library.Reminder
import com.radiko.program.AreaDay
import com.radiko.program.DAY_MINUTES
import com.radiko.program.DayProgram
import com.radiko.program.ProgramStatus
import com.radiko.program.broadcastClock
import com.radiko.program.broadcastDayKey
import com.radiko.program.canListenFrom
import com.radiko.program.isReplayableAt
import com.radiko.program.parseTokyoCompactTimestamp
import com.radiko.program.replayExpiresAt
import com.radiko.program.statusAt
import com.radiko.program.tokyoCompactTimestamp
import com.radiko.station.ProgramEntry
import com.radiko.station.Station
import com.radiko.ui.theme.radikoPalette
import com.radiko.ui.viewmodel.RadikoAppGraph
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.days
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.datetime.Instant

/** 能看的日期：能回听的前 7 天、今天、节目表已经排出来的后 6 天。 */
private val DAY_OFFSETS = -7..6

/** 打开时「现在」左边至少露出这么多分钟，再对齐到半点。 */
private const val LEAD_MINUTES = 10

/** 离打开时的位置这么远（几分之一屏），才出「回到现在」。 */
private const val AWAY = 0.5f

/** 底下卡片连同菜单一共挡住多高。 */
private val CARD_COVER = 270.dp

/** 「节目表」这一页记着的东西：选了哪天、滑到哪儿、点开了哪一档。切到别的分区再回来还在。 */
@Stable
internal class TimetableState {
    val scroll = GridScroll()
    /** 选了别的日期；null 是今天，过了早上 5 点跟着换。 */
    var chosen by mutableStateOf<String?>(null)
    var picked by mutableStateOf<DayProgram?>(null)
    var onlyFavorites by mutableStateOf(false)
}

internal class TimetableActions(
    val onLive: (Station) -> Unit,
    val onReplay: (ProgramEntry) -> Unit,
    val onLater: (ProgramEntry) -> Unit,
    val isLater: (ProgramEntry) -> Boolean,
    val onRemind: (ProgramEntry) -> Unit,
    val onDetail: (ProgramEntry) -> Unit,
)

private class DaysAnswer(val day: AreaDay, val loading: Boolean, val failed: Boolean, val retry: () -> Unit)

/** 几个地区同一天的节目表。看过的马上就有；哪个地区先到先画哪个。 */
@Composable
private fun rememberAreaDays(areaIds: List<String>, dayKey: String): DaysAnswer {
    val repository = remember { RadikoAppGraph.areaDays }
    var attempt by remember { mutableIntStateOf(0) }
    var arrived by remember(areaIds, dayKey) { mutableStateOf(areaIds.mapNotNull { id -> repository.peek(id, dayKey)?.let { id to it } }.toMap()) }
    var failed by remember(areaIds, dayKey) { mutableStateOf(false) }
    LaunchedEffect(areaIds, dayKey, attempt) {
        failed = false
        coroutineScope {
            areaIds.map { id ->
                async {
                    try {
                        val day = repository.get(id, dayKey)
                        if (arrived[id] !== day) arrived = arrived + (id to day)
                    } catch (error: CancellationException) {
                        throw error
                    } catch (_: Exception) {
                        failed = true
                    }
                }
            }.awaitAll()
        }
    }
    val day = remember(arrived) { arrived.values.singleOrNull() ?: arrived.values.fold(emptyMap<String, List<DayProgram>>()) { all, one -> all + one } }
    val missing = arrived.size < areaIds.size
    return DaysAnswer(day, loading = missing && !failed, failed = missing && failed) { attempt += 1 }
}

private fun dayStart(dayKey: String): Instant = parseTokyoCompactTimestamp("${dayKey}050000") ?: Instant.DISTANT_PAST

/** 这一天的第几分钟。 */
private fun minuteOf(at: Instant, dayKey: String): Float = (at - dayStart(dayKey)).inWholeSeconds / 60f

/**
 * 「节目表」这一页：上面是地区和日期，一根线是一整天（红的一小段是现在看到的范围，拖它跳时间），下面是全部电台的表。
 * 点一档，手机上从底下出一张卡片（[TimetableCard]，由主页放在播放条上面），桌面在右边；不直接播放。Web 端是 timetable/Timetable.tsx。
 */
@Composable
internal fun TimetableScreen(
    state: TimetableState,
    wide: Boolean,
    now: Instant,
    areaPicker: @Composable () -> Unit,
    /** 桌面顶栏选的是「全国」时，写明表里是哪个地区。 */
    areaName: String?,
    stations: List<Station>,
    areaId: String,
    favorites: List<Station>,
    favoriteAreaIds: List<String>,
    playing: GridPlaying?,
    reminders: List<Reminder>,
    onStation: (Station) -> Unit,
    actions: TimetableActions,
    onNeighbors: (List<DayProgram>) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = radikoPalette()
    val copy = timetableStrings()
    val strings = appStrings()
    val haptic = rememberTouchHaptic()
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val size = if (wide) GridSize.Wide else GridSize.Phone
    val todayKey = broadcastDayKey(now)
    val dayKey = state.chosen ?: todayKey
    val areaIds = remember(state.onlyFavorites, favoriteAreaIds, areaId) { if (state.onlyFavorites) favoriteAreaIds else listOf(areaId) }
    val days = rememberAreaDays(areaIds, dayKey)
    // 这一天的数据里没有的台不列（radiko 以外的台、没有节目表的频道）。
    val listed = if (state.onlyFavorites) favorites else stations
    val rows = remember(listed, days.day, days.loading, days.failed) { if (days.loading || days.failed) listed.filter { it.liveUrl == null } else listed.filter { it.id in days.day } }

    val nowMinute = if (dayKey == todayKey) minuteOf(now, todayKey) else null
    fun home() = (floor((minuteOf(now, todayKey) - LEAD_MINUTES) / 30f) * 30f).coerceAtLeast(0f).roundToInt()
    val startMinute = remember { home() }
    val minutePx = with(density) { size.minute.dp.toPx() }
    val sidePx = with(density) { size.side.toPx() }
    val scroll = state.scroll
    val spanMinutes by remember(minutePx) { derivedStateOf { ((scroll.width - sidePx) / minutePx).coerceAtLeast(1f) } }
    val away by remember(minutePx) { derivedStateOf { abs(scroll.x / minutePx - home().toFloat().coerceAtMost(DAY_MINUTES - spanMinutes)) > spanMinutes * AWAY } }
    var slide by remember { mutableStateOf(0 to 1) }

    fun pick(program: DayProgram?) {
        state.picked = program
    }
    fun selectDay(next: String) {
        if (next == dayKey) return
        haptic()
        pick(null)
        slide = slide.first + 1 to (if (next > dayKey) 1 else -1)
        state.chosen = next.takeIf { it != todayKey }
    }
    fun backToNow() {
        haptic()
        pick(null)
        val at = home() * minutePx
        if (state.chosen != null) {
            slide = slide.first + 1 to (if (todayKey > dayKey) 1 else -1)
            state.chosen = null
            scroll.moveTo(at, scroll.y)
        } else {
            scope.launch { scroll.animateTo(at, scroll.y) }
        }
    }

    // ───── 选中的那一档：让它露出来；它的上一档、下一档 ─────
    val picked = state.picked
    val line = picked?.let { days.day[it.entry.stationId] }
    LaunchedEffect(line, picked?.key) { onNeighbors(line.orEmpty()) }
    LaunchedEffect(picked?.key, wide) {
        val program = picked ?: return@LaunchedEffect
        val row = rows.indexOfFirst { it.id == program.entry.stationId }
        if (row < 0 || scroll.width <= 0f) return@LaunchedEffect
        val rowPx = with(density) { size.row.toPx() }
        val ruler = with(density) { GridRuler.toPx() }
        val view = scroll.width - sidePx
        val x = program.from * minutePx
        val width = (program.to - program.from) * minutePx
        val y = row * rowPx
        val room = scroll.height - ruler - with(density) { (if (wide) 110.dp else CARD_COVER).toPx() }
        // 已经露出一大截的不动：手指刚点过它，表格不该自己跑。
        val visible = minOf(x + width, scroll.x + view) - maxOf(x, scroll.x)
        val half = 30 * minutePx
        val left = if (visible < minOf(width, with(density) { 90.dp.toPx() })) (floor((x - view * 0.2f) / half) * half).coerceAtLeast(0f) else scroll.x
        val top = if (y + rowPx > scroll.y + room) y + rowPx - room else if (y < scroll.y) y else scroll.y
        if (left != scroll.x || top != scroll.y) scroll.animateTo(left, top)
    }

    val reminderKeys = remember(reminders) { reminders.map { "${it.stationId}@${it.startAt}" }.toSet() }
    val marks = remember(reminders, dayKey) { reminders.mapNotNull { parseTokyoCompactTimestamp(it.startAt)?.let { at -> minuteOf(at, dayKey) } }.filter { it >= 0f && it < DAY_MINUTES } }

    val nowButton: @Composable () -> Unit = {
        AnimatedVisibility(away || state.chosen != null, enter = fadeIn(tween(220)), exit = fadeOut(tween(140))) {
            TablePill(strings.jumpToNow, color = palette.info, onClick = { backToNow() })
        }
    }
    val toggleFavorites = {
        haptic()
        pick(null)
        state.onlyFavorites = !state.onlyFavorites
    }

    Column(modifier.fillMaxSize()) {
        Column(Modifier.padding(horizontal = if (wide) 32.dp else 16.dp)) {
            if (wide) {
                Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    areaName?.let { Text(it, style = playerTextStyle(18, FontWeight.SemiBold), color = palette.ink, modifier = Modifier.padding(end = 8.dp)) }
                    Box(Modifier.weight(1f)) { Dates(todayKey, dayKey, 52.dp, 0.dp, { selectDay(it) }) }
                    nowButton()
                    TablePill(copy.onlyFavorites, selected = state.onlyFavorites, onClick = toggleFavorites)
                }
            } else {
                Row(Modifier.fillMaxWidth().statusBarsPadding().padding(top = 6.dp).height(48.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    areaPicker()
                    Spacer(Modifier.weight(1f))
                    nowButton()
                    Star(state.onlyFavorites, copy.onlyFavorites, toggleFavorites)
                }
                Dates(todayKey, dayKey, 46.dp, 16.dp, { selectDay(it) }, Modifier.fillMaxWidth())
            }
            DayLine(scroll, minutePx, { spanMinutes }, nowMinute, marks, copy.dayline)
        }
        Row(Modifier.weight(1f).padding(horizontal = if (wide) 32.dp else 0.dp)) {
            val empty: Pair<String, Pair<String, () -> Unit>>? = when {
                state.onlyFavorites && favorites.isEmpty() -> copy.noFavorites to (copy.showAll to toggleFavorites)
                days.failed && days.day.isEmpty() -> copy.failed to (copy.retry to days.retry)
                else -> null
            }
            if (empty != null) {
                Column(Modifier.weight(1f).padding(horizontal = 32.dp, vertical = 72.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Text(empty.first, style = playerTextStyle(14, lineHeight = 1.57f), color = palette.ink2, textAlign = TextAlign.Center)
                    TablePill(empty.second.first, onClick = empty.second.second)
                }
            } else {
                TimetableGrid(
                    scroll = scroll,
                    size = size,
                    stations = rows,
                    day = days.day,
                    loading = days.loading,
                    dayKey = dayKey,
                    nowMinute = nowMinute,
                    now = now,
                    nowLabel = broadcastClock(tokyoCompactTimestamp(now), todayKey),
                    startMinute = startMinute,
                    selectedKey = picked?.key,
                    playing = playing,
                    reminderKeys = reminderKeys,
                    bottom = if (wide) 116.dp else 96.dp,
                    slideDirection = slide.second,
                    slideSeq = slide.first,
                    onPick = { pick(it) },
                    onStation = {
                        pick(null)
                        onStation(it)
                    },
                    modifier = Modifier.weight(1f).fillMaxSize(),
                )
            }
            if (wide) {
                val shown = rememberLast(picked)
                AnimatedVisibility(
                    visible = picked != null,
                    enter = fadeIn(tween(240)) + slideInHorizontally(tween(320, easing = RadikoMotion.Ease)) { it / 20 },
                    exit = fadeOut(tween(200)) + slideOutHorizontally(tween(200, easing = RadikoMotion.Ease)) { it / 20 },
                ) {
                    shown?.let { program ->
                        val station = (rows + stations).firstOrNull { it.id == program.entry.stationId } ?: return@let
                        Column(
                            Modifier.padding(start = 20.dp, top = 10.dp, bottom = 116.dp).width(320.dp)
                                .border(1.dp, palette.lineStrong, RoundedCornerShape(18.dp)).padding(start = 16.dp, end = 16.dp, top = 14.dp),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(station.name, style = playerTextStyle(12), color = palette.ink2, modifier = Modifier.weight(1f))
                                CircleActionButton(PlayerIcons.Close, copy.close, onClick = { pick(null) }, tint = palette.ink2, borderColor = Color.Transparent, size = 32.dp, iconSize = 16.dp)
                            }
                            ProgramDetailBody(program.entry, program.entry.statusAt(now), now, todayKey, station, descriptionLines = 5, modifier = Modifier.padding(top = 6.dp).weight(1f, fill = false).verticalScroll(rememberScrollState()), showHeading = true)
                            PickedButtons(program, station, now, listening = playing != null && playing.stationId == station.id && playing.startAt == null, reminded = program.key in reminderKeys, line.orEmpty(), actions) { pick(it) }
                        }
                    }
                }
            }
        }
    }
}

/** 正在收起的时候还要用的上一个值。 */
@Composable
private fun <T : Any> rememberLast(value: T?): T? {
    var last by remember { mutableStateOf(value) }
    if (value != null) last = value
    return value ?: last
}

@Composable
private fun Star(on: Boolean, label: String, onClick: () -> Unit) {
    val palette = radikoPalette()
    val interaction = remember { MutableInteractionSource() }
    val tint by animateColorAsState(if (on) palette.accent else palette.icon, RadikoMotion.color(), label = "table_star")
    Box(
        Modifier.size(44.dp).scaled(animatedPressScale(interaction, hoverScale = 1.06f, pressScale = 0.86f)).hoverIfSupported(interaction)
            .clickable(interactionSource = interaction, indication = null, role = Role.Switch, onClick = onClick).semantics { contentDescription = label; selected = on },
        contentAlignment = Alignment.Center,
    ) { Icon(if (on) PlayerIcons.StarFilled else PlayerIcons.Star, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp)) }
}

/** 细框的小按钮；[selected] 时换成韓紅花的框和字。 */
@Composable
internal fun TablePill(text: String, modifier: Modifier = Modifier, icon: ImageVector? = null, selected: Boolean = false, color: Color = radikoPalette().ink, edge: Color = radikoPalette().lineStrong, height: Dp = 34.dp, onClick: () -> Unit) {
    val palette = radikoPalette()
    val interaction = remember { MutableInteractionSource() }
    val ink = animatedHoverTint(interaction, rest = if (selected) palette.accent else color)
    val border by animateColorAsState(if (selected) palette.accent else edge, RadikoMotion.color(), label = "table_pill")
    Row(
        modifier.height(height).scaled(animatedPressScale(interaction, hoverScale = 1f, pressScale = 0.94f)).border(1.dp, border, RoundedCornerShape(height / 2)).hoverIfSupported(interaction)
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick).padding(horizontal = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        icon?.let { Icon(it, contentDescription = null, tint = ink, modifier = Modifier.size(14.dp)) }
        Text(text, style = playerTextStyle(13, FontWeight.Medium), color = ink, maxLines = 1)
    }
}

/** 一排日期，选中的一直在中间露着。 */
@Composable
private fun Dates(todayKey: String, dayKey: String, cell: Dp, bleed: Dp, onSelect: (String) -> Unit, modifier: Modifier = Modifier) {
    val palette = radikoPalette()
    val strings = appStrings()
    val state = rememberScrollState()
    val keys = remember(todayKey) { DAY_OFFSETS.map { broadcastDayKey(dayStart(todayKey) + it.days) } }
    val cellPx = with(LocalDensity.current) { cell.toPx() }
    var settled by remember { mutableStateOf(false) }
    LaunchedEffect(dayKey, state.viewportSize) {
        if (state.viewportSize == 0) return@LaunchedEffect
        val target = ((keys.indexOf(dayKey) + 0.5f) * cellPx - state.viewportSize / 2f).roundToInt()
        if (settled) state.animateScrollTo(target, tween(420, easing = RadikoMotion.EaseSlide)) else state.scrollTo(target)
        settled = true
    }
    Row(modifier.bleed(bleed).horizontalScroll(state).padding(horizontal = if (bleed > 0.dp) 5.dp else 0.dp)) {
        keys.forEachIndexed { index, key ->
            val on = key == dayKey
            val interaction = remember { MutableInteractionSource() }
            val ink = animatedHoverTint(interaction, rest = if (on) palette.ink else palette.ink2)
            val date = dayKeyDate(key)
            Column(
                Modifier.size(cell, 50.dp).hoverIfSupported(interaction).clickable(interactionSource = interaction, indication = null, role = Role.Tab) { onSelect(key) }.semantics { selected = on },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(if (DAY_OFFSETS.first + index == 0) strings.todayLabel else date?.let { strings.weekdayShort(it.dayOfWeek) }.orEmpty(), style = playerTextStyle(11, lineHeight = 16f / 11), color = ink)
                Text(date?.dayOfMonth?.toString().orEmpty(), style = playerTextStyle(18, if (on) FontWeight.Bold else FontWeight.Medium, 26f / 18), color = ink)
            }
        }
    }
}

/** 一整天的那根线：和小节标题下面那根是同一种，红的一小段是现在看到的范围，拖它跳时间；红点是提醒，蓝的是现在。 */
@Composable
private fun DayLine(scroll: GridScroll, minutePx: Float, span: () -> Float, nowMinute: Float?, marks: List<Float>, label: String) {
    val palette = radikoPalette()
    val haptic = rememberTouchHaptic()
    val scope = rememberCoroutineScope()
    var held by remember { mutableStateOf(false) }
    val thick by animateDpAsState(if (held) 5.dp else 3.dp, tween(240, easing = RadikoMotion.Ease), label = "day_tick")
    // 打开时线从左画出来，红的一小段从早上滑到现在。
    val draw = remember { Animatable(0f) }
    LaunchedEffect(Unit) { draw.animateTo(1f, tween(680, delayMillis = 60, easing = RadikoMotion.EaseSlide)) }
    val pixel by rememberUpdatedState(minutePx)
    var width by remember { mutableIntStateOf(0) }
    fun jump(x: Float) {
        if (width == 0) return
        val at = (x / width).coerceIn(0f, 1f) * DAY_MINUTES
        scroll.moveTo((at - span() / 2) * pixel, scroll.y)
    }
    Box(
        Modifier.fillMaxWidth().height(40.dp).onSizeChanged { width = it.width }.semantics { contentDescription = label }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    held = true
                    haptic()
                    scope.launch { scroll.stop() }
                    scroll.moving = true
                    jump(down.position.x)
                    while (true) {
                        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break
                        jump(change.position.x)
                        change.consume()
                    }
                    held = false
                    scroll.moving = false
                }
            }
            .drawBehind {
                val y = 17.5.dp.toPx()
                drawLine(palette.ink, Offset(0f, y), Offset(size.width * draw.value, y), 1.dp.toPx())
                val length = (span() / DAY_MINUTES * size.width).coerceAtLeast(26.dp.toPx())
                val at = (scroll.x / pixel / (DAY_MINUTES - span()).coerceAtLeast(1f)).coerceIn(0f, 1f) * (size.width - length) * draw.value
                drawRect(palette.accent, Offset(at, y - thick.toPx() / 2), Size(length, thick.toPx()), alpha = (draw.value * 4).coerceAtMost(1f))
                nowMinute?.let { drawRect(palette.info, Offset(it / DAY_MINUTES * size.width - 1.dp.toPx(), 14.dp.toPx()), Size(2.dp.toPx(), 7.dp.toPx())) }
                marks.forEach { drawRoundRect(palette.accent, Offset(it / DAY_MINUTES * size.width - 2.dp.toPx(), 9.dp.toPx()), Size(5.dp.toPx(), 5.dp.toPx()), CornerRadius(3.dp.toPx())) }
            },
    ) { DayAxis(Modifier.align(Alignment.BottomStart)) }
}

// ───────────── 点开的那一档 ─────────────

/**
 * 手机上点开的那一档：从底下浮上来的卡片，压在播放条上面（由主页放）。
 * 底边两个按钮是这个台的上一档、下一档，太短放不下字的节目靠它们看到。
 */
@Composable
internal fun BoxScope.TimetableCard(state: TimetableState, visible: Boolean, now: Instant, stationOf: (String) -> Station?, listening: (String) -> Boolean, reminders: List<Reminder>, line: List<DayProgram>, actions: TimetableActions) {
    val palette = radikoPalette()
    val copy = timetableStrings()
    val strings = appStrings()
    val shown = rememberLast(state.picked)
    BackLayer(visible) { state.picked = null }
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(200)) + slideInVertically(RadikoMotion.rise()) { it / 4 },
        exit = fadeOut(tween(240)) + slideOutVertically(tween(240, easing = RadikoMotion.EaseSlide)) { it / 3 },
        modifier = Modifier.align(Alignment.BottomCenter).padding(start = 12.dp, end = 12.dp, bottom = 12.dp).widthIn(max = 520.dp),
    ) {
        val program = shown ?: return@AnimatedVisibility
        val entry = program.entry
        val station = stationOf(entry.stationId) ?: return@AnimatedVisibility
        val dayKey = broadcastDayKey(entry.startAt)
        val shape = RoundedCornerShape(18.dp)
        Box(
            Modifier.fillMaxWidth().shadow(18.dp, shape, ambientColor = palette.shadow, spotColor = palette.shadow).background(palette.page, shape).border(1.dp, palette.lineStrong, shape)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
        ) {
            Column(Modifier.padding(start = 14.dp, end = 14.dp, top = 14.dp)) {
                Row(Modifier.padding(end = 28.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    var gone by remember(entry.imageUrl) { mutableStateOf(entry.imageUrl == null) }
                    Box(Modifier.size(128.dp, 80.dp).clip(RoundedCornerShape(8.dp)).background(palette.plate).border(1.dp, palette.line, RoundedCornerShape(8.dp)), contentAlignment = Alignment.Center) {
                        if (gone) CroppedStationLogo(station, LogoSize(76.dp, 40.dp, 2_200f))
                        else AsyncImage(entry.imageUrl, contentDescription = null, contentScale = ContentScale.Crop, onError = { gone = true }, modifier = Modifier.fillMaxSize())
                    }
                    Column {
                        Text("${station.name} · ${dayLabel(dayKey)}", style = playerTextStyle(12, lineHeight = 1.5f), color = palette.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${broadcastClock(entry.startAt, dayKey)} – ${broadcastClock(entry.endAt, dayKey)}", style = playerTextStyle(15, FontWeight.SemiBold, 22f / 15), color = palette.ink, modifier = Modifier.padding(vertical = 1.dp))
                        Text(statusNote(entry, now), style = playerTextStyle(12, lineHeight = 1.5f), color = palette.ink2)
                    }
                }
                Text(entry.title, style = playerTextStyle(16, FontWeight.SemiBold, 23f / 16), color = palette.ink, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 10.dp))
                Text(entry.performer ?: "\u00a0", style = playerTextStyle(13, lineHeight = 19f / 13), color = palette.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
                PickedButtons(program, station, now, listening(station.id), reminders.any { it.stationId == entry.stationId && it.startAt == entry.startAt }, line, actions) { state.picked = it }
            }
            Box(Modifier.align(Alignment.TopEnd).padding(2.dp)) { CircleActionButton(PlayerIcons.Close, copy.close, onClick = { state.picked = null }, tint = palette.ink2, borderColor = Color.Transparent, size = 44.dp, iconSize = 18.dp) }
        }
    }
}

@Composable
private fun statusNote(entry: ProgramEntry, now: Instant): String {
    val strings = appStrings()
    val copy = timetableStrings()
    fun minutes(stamp: String) = parseTokyoCompactTimestamp(stamp)?.let { ((it - now).inWholeSeconds + 59) / 60 }?.coerceAtLeast(0) ?: 0
    return when (entry.statusAt(now)) {
        ProgramStatus.OnAir -> strings.onAirTimeLeft(minutes(entry.endAt))
        ProgramStatus.Upcoming -> strings.startsIn(minutes(entry.startAt))
        ProgramStatus.NotReplayable -> if (!entry.timefreeAvailable) copy.noReplay else copy.expired
        ProgramStatus.Replayable -> replayExpiresAt(entry.startAt)?.let { expires -> dayKeyDate(tokyoCompactTimestamp(expires).take(8))?.let { copy.until("${it.monthNumber}/${it.dayOfMonth}") } } ?: strings.replayAvailable
    }
}

/** 主要的按钮（听直播、回听、提醒）、稍后听、详情，和这个台的上一档、下一档。 */
@Composable
private fun ColumnScope.PickedButtons(program: DayProgram, station: Station, now: Instant, listening: Boolean, reminded: Boolean, line: List<DayProgram>, actions: TimetableActions, onPick: (DayProgram) -> Unit) {
    val palette = radikoPalette()
    val copy = timetableStrings()
    val saved = savedStrings()
    val entry = program.entry
    val status = entry.statusAt(now)
    val later: @Composable () -> Unit = {
        if (entry.timefreeAvailable && (status == ProgramStatus.Upcoming || status == ProgramStatus.OnAir || entry.isReplayableAt(now))) {
            val added = actions.isLater(entry)
            TablePill(if (added) saved.laterAdded else saved.laterAdd, icon = if (added) PlayerIcons.LaterAdded else PlayerIcons.Later, selected = added, height = 36.dp) { actions.onLater(entry) }
        }
    }
    Row(Modifier.padding(top = 12.dp, bottom = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.weight(1f)) {
            when (status) {
                ProgramStatus.OnAir -> MainAction(PlayerIcons.Play, if (listening) copy.listeningLive else copy.listenLive, palette.stage, palette.onStage) { actions.onLive(station) }
                ProgramStatus.Replayable -> MainAction(PlayerIcons.Play, copy.replay, palette.replay, palette.onReplay) { actions.onReplay(entry) }
                ProgramStatus.Upcoming -> MainAction(if (reminded) PlayerIcons.BellFilled else PlayerIcons.Bell, if (reminded) copy.reminded else copy.remind, null, if (reminded) palette.accent else palette.ink) { actions.onRemind(entry) }
                ProgramStatus.NotReplayable -> Unit
            }
        }
        if (status == ProgramStatus.OnAir) {
            if (entry.timefreeAvailable && canListenFrom(entry.startAt, entry.endAt, entry.startAt, now)) TablePill(copy.fromStart, icon = PlayerIcons.Play, edge = palette.replay, height = 36.dp) { actions.onReplay(entry) }
        } else {
            later()
        }
        TablePill(copy.detail, height = 36.dp) { actions.onDetail(entry) }
    }
    val index = line.indexOfFirst { it.key == program.key }
    val previous = if (index > 0) line.subList(0, index).lastOrNull { !it.offAir } else null
    val next = if (index >= 0) line.drop(index + 1).firstOrNull { !it.offAir } else null
    Row(Modifier.fillMaxWidth().drawBehind { drawLine(palette.line, Offset.Zero, Offset(size.width, 0f), 1.dp.toPx()) }, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Neighbor(previous, entry, forward = false, copy.previous, onPick)
        Neighbor(next, entry, forward = true, copy.next, onPick)
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.Neighbor(program: DayProgram?, from: ProgramEntry, forward: Boolean, label: String, onPick: (DayProgram) -> Unit) {
    val palette = radikoPalette()
    val interaction = remember { MutableInteractionSource() }
    val ink = animatedHoverTint(interaction, rest = palette.ink2)
    val haptic = rememberTouchHaptic()
    Row(
        Modifier.weight(1f).height(46.dp).then(
            if (program == null) Modifier else Modifier.hoverIfSupported(interaction).clickable(interactionSource = interaction, indication = null, role = Role.Button) {
                haptic()
                onPick(program)
            }.semantics { contentDescription = label },
        ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp, if (forward) Alignment.End else Alignment.Start),
    ) {
        if (program == null) return@Row
        val text: @Composable () -> Unit = {
            Text("${broadcastClock(program.entry.startAt, broadcastDayKey(from.startAt))} ${program.entry.title}", style = playerTextStyle(12), color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        }
        if (forward) text()
        Icon(if (forward) PlayerIcons.ChevronRight else PlayerIcons.ChevronLeft, contentDescription = null, tint = ink, modifier = Modifier.size(16.dp))
        if (!forward) text()
    }
}

/** 圆的主按钮带文字。[fill] 为 null 时只有细框（提醒）。 */
@Composable
private fun MainAction(icon: ImageVector, label: String, fill: Color?, ink: Color, onClick: () -> Unit) {
    val palette = radikoPalette()
    val haptic = rememberTouchHaptic()
    val interaction = remember { MutableInteractionSource() }
    val scale = animatedPressScale(interaction, hoverScale = 1.06f, pressScale = 0.9f)
    val tint by animateColorAsState(ink, RadikoMotion.color(), label = "main_tint")
    Row(
        Modifier.hoverIfSupported(interaction).clickable(interactionSource = interaction, indication = null, role = Role.Button) {
            haptic()
            onClick()
        },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(Modifier.size(46.dp).scaled(scale).then(if (fill != null) Modifier.background(fill, CircleShape) else Modifier.border(1.dp, tint.copy(alpha = 0.42f), CircleShape)), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
        }
        Text(label, style = playerTextStyle(14, FontWeight.SemiBold), color = palette.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
