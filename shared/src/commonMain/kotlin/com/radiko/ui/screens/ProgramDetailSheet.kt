package com.radiko.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.radiko.i18n.AppStrings
import com.radiko.i18n.appStrings
import com.radiko.library.LibraryState
import com.radiko.program.ProgramStatus
import com.radiko.program.broadcastClock
import com.radiko.program.broadcastDayKey
import com.radiko.program.statusAt
import com.radiko.search.SearchResults
import com.radiko.station.ProgramEntry
import com.radiko.station.StationRegistry
import com.radiko.ui.theme.radikoPalette
import com.radiko.ui.viewmodel.RadikoAppGraph
import kotlinx.datetime.Clock
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDate
import kotlin.math.roundToInt

/** 从哪一档打开的详情（搜索结果、排行、收藏的节目、提醒、长按电台的「正在播」）。 */
data class DetailTarget(
    val stationId: String,
    val title: String,
    val performer: String,
    val startAt: String,
    val endAt: String,
    val imageUrl: String?,
)

internal class DetailActions(
    val onDismiss: () -> Unit,
    val onPlayLive: (stationId: String) -> Unit,
    val onReplay: (ProgramEntry) -> Unit,
    val onRemind: (ProgramEntry) -> Unit,
    val onToggleFavorite: (DetailTarget) -> Unit,
)

/** 这一档在这个台一周里的几次播出，和详情里要用的那一次（下一次还没播的 > 正在播 > 最近能回听的 > 最近播完的）。 */
internal class DetailAirings(programs: List<ProgramEntry>, title: String, now: Instant) {
    private val key = SearchResults.seriesKey(title)
    val all: List<ProgramEntry> = programs.filter { SearchResults.seriesKey(it.title) == key }.sortedByDescending { it.startAt }
    private val status = all.associateWith { it.statusAt(now) }
    fun statusOf(program: ProgramEntry): ProgramStatus = status.getValue(program)
    val onAir: ProgramEntry? = all.firstOrNull { statusOf(it) == ProgramStatus.OnAir }
    val replayable: List<ProgramEntry> = all.filter { statusOf(it) == ProgramStatus.Replayable }
    val past: List<ProgramEntry> = all.filter { statusOf(it) == ProgramStatus.Replayable || statusOf(it) == ProgramStatus.NotReplayable }
    val upcoming: List<ProgramEntry> = all.filter { statusOf(it) == ProgramStatus.Upcoming }.sortedBy { it.startAt }
    /** 详情（图、主持人、关于本节目）写的是下一次还没播的那一期；节目表里没有将播出的才退回正在播 / 最近播过的。 */
    val reference: ProgramEntry? = upcoming.firstOrNull() ?: onAir ?: replayable.firstOrNull() ?: past.firstOrNull()

    /** 列表：最近两次将播出（远的在上）、正在播、播完的（新的在上）。 */
    val listed: List<ProgramEntry> = upcoming.take(2).reversed() + listOfNotNull(onAir) + past
}

/** 「周一至周四 22:00–24:00」「每周日 14:00–14:55」：同一时刻开始的几次播出按星期写；没有就是 null。 */
internal fun weeklySlot(strings: AppStrings, airings: List<ProgramEntry>, reference: ProgramEntry): String? {
    val refDay = broadcastDayKey(reference.startAt)
    val start = broadcastClock(reference.startAt, refDay)
    val end = broadcastClock(reference.endAt, refDay)
    val weekdays = airings
        .filter { broadcastClock(it.startAt) == start }
        .mapNotNull { dayOfWeek(broadcastDayKey(it.startAt)) }
        .distinct()
        .sortedBy { it.ordinal }
    if (weekdays.isEmpty()) return null
    val time = "$start–$end"
    if (weekdays.size == 1) return strings.weeklyAt(strings.weekdayShort(weekdays.single()), time)
    val consecutive = weekdays.zipWithNext().all { (a, b) -> b.ordinal == a.ordinal + 1 }
    val label = if (consecutive && weekdays.size >= 3) {
        strings.weekdayRange(strings.weekdayShort(weekdays.first()), strings.weekdayShort(weekdays.last()))
    } else {
        strings.weekdayList(weekdays.map(strings::weekdayShort))
    }
    return "$label $time"
}

private fun dayOfWeek(dayKey: String): DayOfWeek? = runCatching {
    LocalDate(dayKey.substring(0, 4).toInt(), dayKey.substring(4, 6).toInt(), dayKey.substring(6, 8).toInt()).dayOfWeek
}.getOrNull()

/**
 * 节目详情（canvas「第六轮 · 节目详情」）：手机从下面推上来一张卡片（没有灰色遮罩，上面露出一截原来的页面），
 * 往下拉能关掉（按住顶上那一条，或者内容已经在最顶上时在任何地方往下拉）；桌面是右边一栏（520dp）。节目图（原比例）、台、节目名、时段；
 * 收听 / 回听、提醒、收藏三个胶囊；关于本节目；最近的播出。播出来自这个台一周的节目表（带完整简介），取到了淡入。
 * Web 的 sections/ProgramDetailSheet.tsx 是同一套设计。
 */
@Composable
internal fun BoxScope.ProgramDetailSheet(
    target: DetailTarget?,
    wide: Boolean,
    library: LibraryState,
    topInset: androidx.compose.ui.unit.Dp,
    actions: DetailActions,
) {
    val palette = radikoPalette()
    var shown by remember { mutableStateOf(target) }
    if (target != null) shown = target
    if (target != null && !wide) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = actions.onDismiss),
        )
    }
    AnimatedVisibility(
        visible = target != null,
        enter = if (wide) slideInHorizontally(RadikoMotion.sheetOpen()) { it } else slideInVertically(RadikoMotion.sheetOpen()) { it },
        exit = if (wide) slideOutHorizontally(RadikoMotion.sheetClose()) { it } else slideOutVertically(RadikoMotion.sheetClose()) { it },
        modifier = Modifier.align(if (wide) Alignment.TopEnd else Alignment.BottomCenter),
    ) {
        val current = shown ?: return@AnimatedVisibility
        val density = LocalDensity.current
        // 往下拉的距离。关掉时保持在拉到的位置，从那里滑出去（不先弹回顶上）。
        var pulled by remember { mutableFloatStateOf(0f) }
        LaunchedEffect(target != null) { if (target != null) pulled = 0f }
        val dismissAt = with(density) { 120.dp.toPx() }
        val settle: suspend (Float) -> Unit = { velocity ->
            if (pulled > dismissAt || velocity > 1400f) {
                actions.onDismiss()
            } else {
                animate(pulled, 0f, animationSpec = RadikoMotion.rise()) { value, _ -> pulled = value }
            }
        }
        // 内容滚到最顶上以后再往下拉：整张卡片跟着手指往下走；往回推先把卡片推回去，再滚内容。
        val pullToClose = remember {
            object : NestedScrollConnection {
                override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                    if (available.y < 0f && pulled > 0f) {
                        val used = maxOf(available.y, -pulled)
                        pulled += used
                        return Offset(0f, used)
                    }
                    return Offset.Zero
                }

                override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                    if (available.y > 0f && source == NestedScrollSource.UserInput) {
                        pulled += available.y
                        return Offset(0f, available.y)
                    }
                    return Offset.Zero
                }

                override suspend fun onPreFling(available: Velocity): Velocity {
                    if (pulled <= 0f) return Velocity.Zero
                    settle(available.y)
                    return available
                }
            }
        }
        val shape = if (wide) RoundedCornerShape(0.dp) else RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp)
        Column(
            modifier = Modifier
                .then(
                    if (wide) {
                        Modifier.padding(top = topInset).width(520.dp).fillMaxHeight()
                    } else {
                        Modifier.statusBarsPadding().padding(top = 56.dp).widthIn(max = 600.dp).fillMaxWidth().fillMaxHeight()
                    },
                )
                .offset { IntOffset(0, pulled.roundToInt()) }
                .shadow(24.dp, shape, ambientColor = palette.shadow, spotColor = palette.shadow)
                .background(palette.page, shape)
                .then(if (wide) Modifier.border(1.dp, palette.line) else Modifier)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                .then(if (wide) Modifier else Modifier.nestedScroll(pullToClose)),
        ) {
            // 顶上一条：把手 + ✕。手机上按住它往下拖：拖过 120dp 或往下甩就关掉，否则弹回去。
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(if (wide) 56.dp else 44.dp)
                    .then(
                        if (wide) {
                            Modifier
                        } else {
                            Modifier.draggable(
                                orientation = Orientation.Vertical,
                                state = rememberDraggableState { delta -> pulled = (pulled + delta).coerceAtLeast(0f) },
                                onDragStopped = { velocity -> settle(velocity) },
                            )
                        },
                    ),
            ) {
                if (!wide) {
                    Box(modifier = Modifier.align(Alignment.TopCenter).padding(top = 8.dp).size(36.dp, 5.dp).background(palette.lineStrong, RoundedCornerShape(3.dp)))
                }
                Box(modifier = Modifier.align(Alignment.TopEnd).padding(top = if (wide) 16.dp else 8.dp, end = if (wide) 20.dp else 12.dp)) {
                    CircleActionButton(PlayerIcons.Close, appStrings().closeAction, onClick = actions.onDismiss, tint = palette.ink2, size = 32.dp, iconSize = 14.dp)
                }
            }
            NoStretch { DetailBody(current, wide, library, actions) }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DetailBody(target: DetailTarget, wide: Boolean, library: LibraryState, actions: DetailActions) {
    val strings = appStrings()
    val palette = radikoPalette()
    val cache = remember { RadikoAppGraph.weeklyProgramCache }
    var programs by remember(target.stationId) { mutableStateOf(cache.peek(target.stationId)) }
    var failed by remember(target.stationId) { mutableStateOf(false) }
    LaunchedEffect(target.stationId) {
        if (programs == null) {
            runCatching { cache.get(target.stationId) }
                .onSuccess { programs = it }
                .onFailure { failed = true }
        }
    }
    val now = Clock.System.now()
    val airings = remember(programs, target.title) { DetailAirings(programs.orEmpty(), target.title, now) }
    val reference = airings.reference
    val settled = programs != null || failed
    val station = StationRegistry.getStation(target.stationId)
    val imageUrl = reference?.imageUrl ?: target.imageUrl
    val performer = reference?.performer?.takeIf { it.isNotBlank() } ?: target.performer
    val base = reference ?: ProgramEntry(target.stationId, target.title, "", target.performer, target.startAt, target.endAt, null, target.imageUrl, null)
    val slot = reference?.let { weeklySlot(strings, airings.all, it) }
        ?: run { val (day, clock) = dayAndClock(base.startAt); "$day $clock–${dayAndClock(base.endAt).second}" }
    val favorite = library.favoritePrograms.any { it.stationId == target.stationId && it.title == target.title }
    val seriesKey = remember(target.title) { SearchResults.seriesKey(target.title) }
    val weeklyOn = library.reminders.any { it.weekly && it.stationId == target.stationId && SearchResults.seriesKey(it.title) == seriesKey }
    val reminderIds = remember(library.reminders) { library.reminders.map { it.id }.toSet() }
    val next = airings.upcoming.firstOrNull()
    val nextOn = next != null && (weeklyOn || "${next.stationId}@${next.startAt}" in reminderIds)
    val todayKey = broadcastDayKey(now)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = if (wide) 32.dp else 16.dp)
            .navigationBarsPadding()
            .padding(bottom = if (wide) 120.dp else 32.dp),
    ) {
        val head: @Composable () -> Unit = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = if (wide) 2.dp else 16.dp)) {
                if (station != null) {
                    Box(
                        modifier = Modifier.clip(RoundedCornerShape(5.dp)).background(palette.plate).border(1.dp, palette.lineStrong, RoundedCornerShape(5.dp)).padding(horizontal = 6.dp, vertical = 3.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CroppedStationLogo(station, LogoSize(52.dp, 15.dp, 520f))
                    }
                }
                Text(station?.name ?: target.stationId, style = playerTextStyle(12.5f.spx()), color = palette.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(
                target.title,
                style = playerTextStyle(if (wide) 20 else 22, FontWeight.Bold, 1.36f),
                color = palette.ink,
                modifier = Modifier.padding(top = 8.dp),
            )
            Text(
                listOf(slot, performer).filter { it.isNotBlank() }.joinToString(" · "),
                style = playerTextStyle(13, lineHeight = 1.46f),
                color = palette.ink2,
                modifier = Modifier.padding(top = 5.dp),
            )
        }
        if (wide) {
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                if (imageUrl != null) DetailArt(imageUrl, Modifier.width(208.dp))
                Column(modifier = Modifier.weight(1f).padding(end = 40.dp)) { head() }
            }
        } else {
            if (imageUrl != null) DetailArt(imageUrl, Modifier.fillMaxWidth())
            head()
        }

        FlowRow(modifier = Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val onAir = airings.onAir
            val latest = airings.replayable.firstOrNull()
            if (onAir != null) {
                Pill(null, strings.listenLive, onClick = { actions.onPlayLive(onAir.stationId) }, live = true)
            } else if (latest != null) {
                Pill(PlayerIcons.Play, strings.replayOn(dayAndClock(latest.startAt).first.substringBefore(' ')), onClick = { actions.onReplay(latest) })
            }
            if (next != null) {
                Pill(
                    if (nextOn) PlayerIcons.BellFilled else PlayerIcons.Bell,
                    if (weeklyOn) strings.weeklyReminderOn else strings.remindOn(dayAndClock(next.startAt).first.substringBefore(' ')),
                    filled = nextOn,
                    onClick = { actions.onRemind(next) },
                )
            }
            Pill(
                if (favorite) PlayerIcons.StarFilled else PlayerIcons.Star,
                if (favorite) strings.favoritedLabel else strings.favoriteAction,
                accent = favorite,
                onClick = { actions.onToggleFavorite(target.copy(performer = performer, imageUrl = imageUrl)) },
            )
        }

        SectionHead(strings.aboutProgramTitle, Modifier.padding(top = 26.dp)) {
            if (reference != null && reference == next) {
                val (day, clock) = dayAndClock(reference.startAt)
                val dayText = if (broadcastDayKey(reference.startAt) == todayKey) strings.todayLabel else day
                Text("${strings.upcomingTag} · $dayText $clock", style = playerTextStyle(12), color = palette.ink2)
            }
        }
        AboutProgram(
            program = reference,
            modifier = Modifier.padding(top = 2.dp),
            pending = !settled,
            showTitle = false,
            showFavorite = false,
        )

        SectionHead(strings.recentAirings, Modifier.padding(top = 22.dp)) {
            Text(strings.recentAiringsHint, style = playerTextStyle(12), color = palette.ink2)
        }
        if (programs != null && airings.listed.isEmpty()) {
            Text(strings.noAiringsFound, style = playerTextStyle(13), color = palette.ink3, modifier = Modifier.padding(vertical = 14.dp))
        }
        Column(modifier = Modifier.fadeInOnChange(airings.listed.size)) {
            airings.listed.forEach { program ->
                val status = airings.statusOf(program)
                val (day, clock) = dayAndClock(program.startAt)
                val dayText = if (broadcastDayKey(program.startAt) == todayKey) strings.todayLabel else day
                Row(
                    modifier = Modifier.fillMaxWidth().bottomHairline(palette.line).padding(vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "$dayText $clock",
                            style = playerTextStyle(15, FontWeight.Medium),
                            color = if (status == ProgramStatus.NotReplayable) palette.ink3 else palette.ink,
                        )
                        Text(
                            buildAnnotatedString {
                                when (status) {
                                    ProgramStatus.OnAir -> {
                                        withStyle(SpanStyle(color = palette.accent, fontWeight = FontWeight.SemiBold)) { append("● " + strings.onAirNowTag) }
                                        program.performer?.takeIf { it.isNotBlank() }?.let { append(" · $it") }
                                    }
                                    ProgramStatus.Upcoming -> append(strings.upcomingTag)
                                    else -> append(program.performer.orEmpty())
                                }
                            },
                            style = playerTextStyle(12),
                            color = palette.ink2,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 1.dp),
                        )
                    }
                    when (status) {
                        ProgramStatus.OnAir -> CircleActionButton(PlayerIcons.Play, strings.listenLive, onClick = { actions.onPlayLive(program.stationId) }, tint = palette.accent, borderColor = palette.accent, iconSize = 14.dp)
                        ProgramStatus.Replayable -> CircleActionButton(PlayerIcons.Play, strings.play, onClick = { actions.onReplay(program) }, iconSize = 14.dp)
                        ProgramStatus.Upcoming -> {
                            val on = weeklyOn || "${program.stationId}@${program.startAt}" in reminderIds
                            CircleActionButton(if (on) PlayerIcons.BellFilled else PlayerIcons.Bell, strings.remindAction, onClick = { actions.onRemind(program) }, tint = palette.ink2, filled = on, iconSize = 17.dp)
                        }
                        ProgramStatus.NotReplayable -> Text(strings.notReplayable, style = playerTextStyle(12), color = palette.ink3)
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}

/** 节目图：原比例、不裁，圆角 12；取到了 0.32 秒淡入。 */
@Composable
private fun DetailArt(url: String, modifier: Modifier) {
    var loaded by remember(url) { mutableStateOf(false) }
    val alpha by animateFloatAsState(if (loaded) 1f else 0f, tween(320, easing = RadikoMotion.Ease), label = "detail_art")
    AsyncImage(
        model = url,
        contentDescription = null,
        contentScale = ContentScale.FillWidth,
        onSuccess = { loaded = true },
        modifier = modifier.clip(RoundedCornerShape(12.dp)).alpha(alpha),
    )
}

private fun Float.spx() = androidx.compose.ui.unit.TextUnit(this, androidx.compose.ui.unit.TextUnitType.Sp)

/** 直播胶囊前面的小圆点（瑠璃）。 */
@Composable
internal fun LiveDot(color: androidx.compose.ui.graphics.Color) {
    Box(modifier = Modifier.size(6.dp).background(color, CircleShape))
}
