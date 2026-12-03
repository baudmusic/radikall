package com.radiko.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector2D
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.round
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.radiko.i18n.appStrings
import com.radiko.library.FavoriteProgram
import com.radiko.library.HistoryEntry
import com.radiko.library.LibraryState
import com.radiko.library.Reminder
import com.radiko.library.nextStart
import com.radiko.program.broadcastDayKey
import com.radiko.program.progressAt
import com.radiko.station.ProgramEntry
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.datetime.Instant
import com.radiko.program.parseTokyoCompactTimestamp
import com.radiko.program.tokyoCompactTimestamp
import com.radiko.station.Station
import com.radiko.station.StationRegistry
import com.radiko.ui.theme.radikoPalette
import kotlinx.datetime.Clock

/** 「我的」要做的事（交给 HomeScreen）。 */
internal class MineActions(
    val onResume: (HistoryEntry) -> Unit,
    val onPlayStation: (String) -> Unit,
    /** 收藏的节目旁的铃铛：打开开播提醒卡片（默认每周）。 */
    val onBell: (FavoriteProgram) -> Unit,
    val onRemoveReminder: (String) -> Unit,
    val onAddStation: () -> Unit,
    val onOpenSettings: () -> Unit,
    /** 点收藏的节目、提醒那一行：打开节目详情。 */
    val onOpenDetail: (DetailTarget) -> Unit,
    /** 编辑时点 ✕：移出收藏（调用方负责「撤销」）。 */
    val onRemoveStation: (Station) -> Unit,
    val onRemoveProgram: (FavoriteProgram) -> Unit,
    /** 长按 / 右键电台格子。 */
    val onStationMenu: (Station, Rect, captioned: Boolean) -> Unit,
    val onToggleEdit: () -> Unit,
)

/**
 * 我的（canvas「第五轮 · 我的」）：继续收听（只有回听：从停下的地方接着听）、最近听过的台（直播，每个台一格）、
 * 收藏的电台（台标格子）、收藏的节目（铃铛 = 开播提醒）、即将提醒。手机一列；桌面三栏。
 * 直播和回听分开放：直播点了是「现在」的节目，不是记录里那一档，混在一起会让人以为能接着听那一档。
 */
@Composable
internal fun MineScreen(
    library: LibraryState,
    wide: Boolean,
    playingStationId: String?,
    /** 「编辑」：电台格子左上角 ✕、收藏的节目右边 ✕。 */
    editing: Boolean,
    /** 这个台现在在播的节目（格子下面那行小字、底边进度线）。 */
    nowProgram: (String) -> ProgramEntry?,
    now: Instant,
    actions: MineActions,
    modifier: Modifier = Modifier,
) {
    val strings = appStrings()
    val palette = radikoPalette()
    val bottom = PaddingValues(bottom = 140.dp)
    val replays = remember(library.history) { library.history.filter { it.replay } }
    // 直播的记录按台算（以前的记录里同一个台可能有好几档，只留最近的那次）。
    val liveStations = remember(library.history) {
        library.history.filter { !it.replay }.map { it.stationId }.distinct().mapNotNull(StationRegistry::getStation)
    }
    val history: LazyListScope.() -> Unit = {
        item { SectionHead(strings.continueListening, Modifier.padding(top = 6.dp)) }
        if (replays.isEmpty()) item { EmptyLine(strings.continueListeningEmpty) }
        items(replays.take(if (wide) 8 else 4), key = { "h:" + it.key }) { entry ->
            HistoryRow(entry, onClick = { actions.onResume(entry) }, modifier = Modifier.animateItem())
        }
        if (liveStations.isNotEmpty()) {
            item(key = "recent") {
                SectionHead(strings.recentStationsTitle, Modifier.padding(top = 26.dp)) {
                    Text(strings.recentStationsHint, style = playerTextStyle(12), color = palette.ink2)
                }
                RecentStations(liveStations.take(12), wrap = wide, playingStationId = playingStationId, onPlay = actions.onPlayStation, onMenu = actions.onStationMenu)
            }
        }
    }
    val stations: LazyListScope.() -> Unit = {
        item {
            SectionHead(strings.favoriteStationsTitle, Modifier.padding(top = 26.dp)) {
                val hint = when {
                    editing -> strings.removeHint
                    library.favoriteStations.isEmpty() -> strings.favoriteStationsHint
                    touchMotion -> strings.favoriteStationsHintTouch
                    else -> strings.favoriteStationsHintMouse
                }
                Text(hint, style = playerTextStyle(12), color = palette.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (wide) EditTextButton(editing, small = true, onClick = actions.onToggleEdit)
            }
            StationGrid(library.favoriteStations, playingStationId, editing, nowProgram, now, actions)
            if (library.favoriteStations.isEmpty()) EmptyLine(strings.noFavoriteStationsYet)
        }
    }
    val programs: LazyListScope.() -> Unit = {
        item {
            SectionHead(strings.favoriteProgramsTitle, Modifier.padding(top = 26.dp)) {
                val hint = when {
                    editing -> strings.removeHint
                    library.favoritePrograms.isEmpty() -> strings.favoriteProgramsHint
                    else -> strings.favoriteProgramsTapHint
                }
                Text(hint, style = playerTextStyle(12), color = palette.ink2)
            }
        }
        if (library.favoritePrograms.isEmpty()) item { EmptyLine(strings.noFavoriteProgramsYet) }
        items(library.favoritePrograms, key = { "f:" + it.key }) { program ->
            val weekly = library.reminders.any { it.weekly && it.stationId == program.stationId && it.title == program.title }
            FavoriteProgramRow(
                program,
                weekly,
                editing = editing,
                onOpen = { actions.onOpenDetail(DetailTarget(program.stationId, program.title, program.performer, program.startAt, program.endAt, program.imageUrl)) },
                onBell = { actions.onBell(program) },
                onRemove = { actions.onRemoveProgram(program) },
                modifier = Modifier.animateItem(),
            )
        }
    }
    val reminders: LazyListScope.() -> Unit = {
        item { SectionHead(strings.upcomingRemindersTitle, Modifier.padding(top = if (wide) 6.dp else 26.dp)) }
        if (library.reminders.isEmpty()) item { EmptyLine(strings.noRemindersYet) }
        items(library.reminders, key = { "r:" + it.id }) { reminder ->
            ReminderRow(
                reminder,
                onOpen = { actions.onOpenDetail(DetailTarget(reminder.stationId, reminder.title, reminder.performer, reminder.startAt, reminder.endAt, null)) },
                onRemove = { actions.onRemoveReminder(reminder.id) },
                modifier = Modifier.animateItem(),
            )
        }
    }
    if (wide) {
        Row(modifier = modifier.fillMaxSize().padding(horizontal = 32.dp), horizontalArrangement = Arrangement.spacedBy(56.dp)) {
            LazyColumn(modifier = Modifier.weight(1.1f).fillMaxHeight(), contentPadding = bottom) { history() }
            LazyColumn(modifier = Modifier.weight(1f).fillMaxHeight(), contentPadding = bottom) {
                item { Spacer(Modifier.height(0.dp)) }
                stations()
                programs()
            }
            LazyColumn(modifier = Modifier.weight(1f).fillMaxHeight(), contentPadding = bottom) { reminders() }
        }
    } else {
        Column(modifier = modifier.fillMaxSize()) {
            Row(
                modifier = Modifier.fillMaxWidth().statusBarsPadding().height(60.dp).padding(start = 20.dp, end = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(strings.tabMine, style = playerTextStyle(20, FontWeight.Bold), color = palette.ink, modifier = Modifier.weight(1f))
                if (library.favoriteStations.isNotEmpty() || library.favoritePrograms.isNotEmpty() || editing) {
                    EditTextButton(editing, small = false, onClick = actions.onToggleEdit)
                }
                if (!editing) HeaderIconButton(icon = PlayerIcons.Settings, contentDescription = strings.settingsTitle, onClick = actions.onOpenSettings)
            }
            LazyColumn(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp), contentPadding = bottom) {
                history()
                stations()
                programs()
                reminders()
            }
        }
    }
}

@Composable
private fun EmptyLine(text: String) {
    Text(text, style = playerTextStyle(13), color = radikoPalette().ink3, modifier = Modifier.padding(vertical = 14.dp))
}

@Composable
private fun HistoryRow(entry: HistoryEntry, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val strings = appStrings()
    val palette = radikoPalette()
    val station = StationRegistry.getStation(entry.stationId)
    val start = entry.programStartAt?.let(::parseTokyoCompactTimestamp)
    val end = entry.programEndAt?.let(::parseTokyoCompactTimestamp)
    val position = entry.positionAt?.let(::parseTokyoCompactTimestamp)
    val progress = if (entry.replay && start != null && end != null && position != null && end > start) {
        ((position - start) / (end - start)).toFloat().coerceIn(0f, 1f)
    } else {
        null
    }
    val dayLabel = entry.programStartAt?.let { dayAndClock(it).first }
        ?: dayAndClock(tokyoCompactTimestamp(kotlinx.datetime.Instant.fromEpochMilliseconds(entry.listenedAtMillis))).first
    val detail = if (entry.replay && end != null && position != null) {
        strings.remainingShort(((end - position).inWholeMinutes).coerceAtLeast(0))
    } else {
        strings.listenedFor((entry.listenedMillis / 60_000).coerceAtLeast(1))
    }
    Row(
        modifier = modifier.fillMaxWidth().clickable(onClick = onClick).bottomHairline(palette.line).padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(modifier = Modifier.size(72.dp, 40.dp).clip(RoundedCornerShape(6.dp)).background(palette.plate), contentAlignment = Alignment.Center) {
            if (entry.imageUrl != null) {
                AsyncImage(model = entry.imageUrl, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            } else if (station != null) {
                CroppedStationLogo(station, LogoSize(60.dp, 16.dp, 600f))
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(entry.title, style = playerTextStyle(15, FontWeight.SemiBold), color = palette.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                listOfNotNull(station?.name, dayLabel, detail).joinToString(" · "),
                style = playerTextStyle(12),
                color = palette.ink2,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp),
            )
            if (progress != null) {
                Box(modifier = Modifier.padding(top = 7.dp).fillMaxWidth().height(2.dp).background(palette.track, RoundedCornerShape(1.dp))) {
                    Box(modifier = Modifier.fillMaxWidth(progress).height(2.dp).background(palette.accent, RoundedCornerShape(1.dp)))
                }
            }
        }
        CircleActionButton(PlayerIcons.Play, null, onClick = onClick, iconSize = 14.dp)
    }
}

/** 最近听过的台：一排小台标（手机上横着滑，桌面换行），点了接着听直播；正在放的是韓紅花双线框。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RecentStations(
    stations: List<Station>,
    wrap: Boolean,
    playingStationId: String?,
    onPlay: (String) -> Unit,
    onMenu: (Station, Rect, Boolean) -> Unit,
) {
    val cell: @Composable (Station) -> Unit = { station ->
        val palette = radikoPalette()
        val interaction = remember { MutableInteractionSource() }
        val playing = station.id == playingStationId
        val frame = animatedFrame(interaction, restColor = palette.lineStrong, selectedColor = if (playing) palette.accent else null)
        var bounds by remember { mutableStateOf(Rect.Zero) }
        Box(
            modifier = Modifier
                .size(76.dp, 44.dp)
                .onGloballyPositioned { bounds = it.boundsInRoot() }
                .scaled(frame.scale)
                .clip(RoundedCornerShape(8.dp))
                .background(palette.plate)
                .border(if (playing) 2.dp else 1.dp, frame.border, RoundedCornerShape(8.dp))
                .hoverIfSupported(interaction)
                .stationPress(interaction, onClick = { onPlay(station.id) }, onMenu = { onMenu(station, bounds, false) }),
            contentAlignment = Alignment.Center,
        ) {
            CroppedStationLogo(station, LogoSize(56.dp, 16.dp, 620f))
        }
    }
    if (wrap) {
        FlowRow(modifier = Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            stations.forEach { cell(it) }
        }
    } else {
        LazyRow(modifier = Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(stations, key = { it.id }) { cell(it) }
        }
    }
}

/**
 * 收藏的电台（canvas「第六轮 · 我的」）：三列，台标下面一行小字写现在在播什么，底边一根细进度线。
 * 点一下开始听；长按 / 右键看在播什么。编辑时左上角一个 ✕：点了格子 0.22 秒缩小淡出，后面的格子 0.32 秒滑到新位置。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StationGrid(
    stationIds: List<String>,
    playingStationId: String?,
    editing: Boolean,
    nowProgram: (String) -> ProgramEntry?,
    now: Instant,
    actions: MineActions,
) {
    val palette = radikoPalette()
    val cells = stationIds.mapNotNull(StationRegistry::getStation)
    var leaving by remember { mutableStateOf(emptySet<String>()) }
    val scope = rememberCoroutineScope()
    BoxWithConstraints(modifier = Modifier.padding(top = 14.dp).fillMaxWidth()) {
        val gap = 10.dp
        val cellWidth = (maxWidth - gap * 2) / 3
        FlowRow(horizontalArrangement = Arrangement.spacedBy(gap), verticalArrangement = Arrangement.spacedBy(gap)) {
            cells.forEach { station ->
                key(station.id) {
                    NowCell(
                        station = station,
                        width = cellWidth,
                        playing = station.id == playingStationId,
                        program = nowProgram(station.id),
                        now = now,
                        editing = editing,
                        leaving = station.id in leaving,
                        onPlay = { actions.onPlayStation(station.id) },
                        onRemove = {
                            if (station.id !in leaving) {
                                leaving = leaving + station.id
                                scope.launch {
                                    delay(220)
                                    actions.onRemoveStation(station)
                                    leaving = leaving - station.id
                                }
                            }
                        },
                        onMenu = { bounds -> actions.onStationMenu(station, bounds, true) },
                    )
                }
            }
            if (!editing) {
                key("add") {
                    val interaction = remember { MutableInteractionSource() }
                    val scale = animatedPressScale(interaction, hoverScale = 1.02f, pressScale = 0.96f)
                    Box(
                        modifier = Modifier
                            .animatePlacement()
                            .size(cellWidth, 78.dp)
                            .scaled(scale)
                            .drawBehind {
                                drawRoundRect(
                                    color = palette.lineStrong,
                                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(10.dp.toPx()),
                                    style = Stroke(width = 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f))),
                                )
                            }
                            .hoverIfSupported(interaction)
                            .clickable(interactionSource = interaction, indication = null, onClick = actions.onAddStation),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("＋ " + appStrings().addAction, style = playerTextStyle(12), color = palette.ink3)
                    }
                }
            }
        }
    }
}

@Composable
private fun NowCell(
    station: Station,
    width: Dp,
    playing: Boolean,
    program: ProgramEntry?,
    now: Instant,
    editing: Boolean,
    leaving: Boolean,
    onPlay: () -> Unit,
    onRemove: () -> Unit,
    onMenu: (Rect) -> Unit,
) {
    val palette = radikoPalette()
    val strings = appStrings()
    val interaction = remember { MutableInteractionSource() }
    val frame = animatedFrame(interaction, restColor = palette.lineStrong, selectedColor = if (playing) palette.accent else null)
    var bounds by remember { mutableStateOf(Rect.Zero) }
    val gone by animateFloatAsState(if (leaving) 1f else 0f, tween(220, easing = RadikoMotion.Ease), label = "cell_leave")
    val badge by animateFloatAsState(if (editing) 1f else 0f, RadikoMotion.pop(), label = "cell_badge")
    val captionAlpha by animateFloatAsState(if (program != null) 1f else 0f, tween(320, easing = RadikoMotion.Ease), label = "cell_caption")
    Box(
        modifier = Modifier
            .animatePlacement()
            .size(width, 78.dp)
            .onGloballyPositioned { bounds = it.boundsInRoot() }
            .graphicsLayer {
                val scale = frame.scale * (1f - 0.14f * gone)
                scaleX = scale
                scaleY = scale
                alpha = 1f - gone
            }
            .clip(RoundedCornerShape(10.dp))
            .background(palette.plate)
            .border(if (playing) 2.dp else 1.dp, frame.border, RoundedCornerShape(10.dp))
            .hoverIfSupported(interaction)
            .then(
                if (editing) {
                    Modifier.clickable(interactionSource = interaction, indication = null, onClickLabel = strings.removeFromFavorites, onClick = onRemove)
                } else {
                    Modifier.stationPress(interaction, onClick = onPlay, onMenu = { onMenu(bounds) })
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            CroppedStationLogo(station, LogoSize(64.dp, 20.dp, 900f))
            Text(
                program?.title ?: " ",
                style = playerTextStyle(11),
                color = palette.ink2,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 10.dp).graphicsLayer { alpha = captionAlpha },
            )
        }
        // 底边进度线：正在听的那格是韓紅花。
        Box(modifier = Modifier.align(Alignment.BottomStart).fillMaxWidth().height(2.dp).background(palette.track)) {
            Box(modifier = Modifier.fillMaxWidth(program?.progressAt(now) ?: 0f).height(2.dp).background(if (playing) palette.accent else palette.progress))
        }
        if (badge > 0.01f) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(6.dp)
                    .size(22.dp)
                    .graphicsLayer {
                        alpha = badge.coerceIn(0f, 1f)
                        val scale = 0.5f + 0.5f * badge
                        scaleX = scale
                        scaleY = scale
                    }
                    .background(palette.page, CircleShape)
                    .border(1.dp, palette.ink3, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(PlayerIcons.Close, contentDescription = null, tint = palette.ink, modifier = Modifier.size(11.dp))
            }
        }
    }
}

/** 「编辑」/「完成」文字按钮（手机在「我的」顶栏，桌面在「收藏的电台」小节标题右边）。 */
@Composable
private fun EditTextButton(editing: Boolean, small: Boolean, onClick: () -> Unit) {
    val strings = appStrings()
    val palette = radikoPalette()
    Text(
        if (editing) strings.doneAction else strings.editAction,
        style = playerTextStyle(if (small) 13 else 15, if (editing) FontWeight.Bold else FontWeight.Medium),
        color = palette.ink,
        modifier = Modifier
            .then(if (small) Modifier.padding(start = 12.dp) else Modifier.height(40.dp).wrapContentHeight(Alignment.CenterVertically))
            .quietClick(onClick = onClick)
            .padding(horizontal = if (small) 0.dp else 10.dp),
    )
}

/**
 * 位置变了（前面的格子被移出、进出编辑）：从原来的位置 0.32 秒滑到新位置。
 * 格子必须在同一个父布局里（FlowRow），并用 key 保住身份。
 */
internal fun Modifier.animatePlacement(): Modifier = composed {
    val scope = rememberCoroutineScope()
    var target by remember { mutableStateOf<IntOffset?>(null) }
    var animatable by remember { mutableStateOf<Animatable<IntOffset, AnimationVector2D>?>(null) }
    this
        .onPlaced { target = it.positionInParent().round() }
        .offset {
            val goal = target ?: IntOffset.Zero
            val anim = animatable ?: Animatable(goal, IntOffset.VectorConverter).also { animatable = it }
            if (anim.targetValue != goal) {
                scope.launch { anim.animateTo(goal, tween(320, easing = RadikoMotion.Ease)) }
            }
            anim.value - goal
        }
}

@Composable
private fun FavoriteProgramRow(
    program: FavoriteProgram,
    weekly: Boolean,
    editing: Boolean,
    onOpen: () -> Unit,
    onBell: () -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val strings = appStrings()
    val palette = radikoPalette()
    val station = StationRegistry.getStation(program.stationId)?.name ?: program.stationId
    val (day, clock) = dayAndClock(program.startAt)
    val weekday = day.substringAfter(' ')
    val now = Clock.System.now()
    val next = program.nextStart(now)
    val nextLabel = next?.let {
        val key = broadcastDayKey(tokyoCompactTimestamp(it))
        if (key == broadcastDayKey(now)) strings.tonight else dayAndClock(tokyoCompactTimestamp(it)).first.substringBefore(' ')
    }
    Row(
        modifier = modifier.fillMaxWidth().bottomHairline(palette.line).padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(modifier = Modifier.weight(1f).quietClick(enabled = !editing, onClick = onOpen)) {
            Text(program.title, style = playerTextStyle(15, FontWeight.SemiBold), color = palette.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                buildAnnotatedString {
                    append("$station · ${strings.weeklyAt(weekday, clock)}")
                    if (nextLabel != null) {
                        append(" · ")
                        withStyle(SpanStyle(color = palette.ink)) { append(strings.nextOn(nextLabel)) }
                    }
                },
                style = playerTextStyle(12),
                color = palette.ink2,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        // 平时是铃铛，编辑时换成 ✕（交叉缩放淡入）。
        val edit by animateFloatAsState(if (editing) 1f else 0f, tween(240, easing = RadikoMotion.Ease), label = "fav_swap")
        Box(contentAlignment = Alignment.Center) {
            Box(modifier = Modifier.graphicsLayer { alpha = 1f - edit; scaleX = 1f - 0.4f * edit; scaleY = 1f - 0.4f * edit }) {
                if (edit < 0.99f) CircleActionButton(if (weekly) PlayerIcons.BellFilled else PlayerIcons.Bell, strings.reminderWeekly, onClick = onBell, tint = palette.ink2, filled = weekly, iconSize = 17.dp)
            }
            Box(modifier = Modifier.graphicsLayer { alpha = edit; scaleX = 0.6f + 0.4f * edit; scaleY = 0.6f + 0.4f * edit }) {
                if (edit > 0.01f) CircleActionButton(PlayerIcons.Close, strings.removeFromFavorites, onClick = onRemove, tint = palette.ink3, iconSize = 13.dp)
            }
        }
    }
}

@Composable
private fun ReminderRow(reminder: Reminder, onOpen: () -> Unit, onRemove: () -> Unit, modifier: Modifier = Modifier) {
    val strings = appStrings()
    val palette = radikoPalette()
    val station = StationRegistry.getStation(reminder.stationId)?.name ?: reminder.stationId
    val (day, clock) = dayAndClock(reminder.startAt)
    val lead = if (reminder.leadMinutes == 0) strings.reminderAtStart else strings.reminderMinutesBefore(reminder.leadMinutes)
    Row(
        modifier = modifier.fillMaxWidth().bottomHairline(palette.line).padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Column(modifier = Modifier.width(58.dp).quietClick(onClick = onOpen)) {
            Text(day, style = playerTextStyle(11), color = palette.ink3, maxLines = 1)
            Text(clock, style = playerTextStyle(16, FontWeight.Medium), color = palette.ink)
        }
        Column(modifier = Modifier.weight(1f).quietClick(onClick = onOpen)) {
            Text(reminder.title, style = playerTextStyle(15, FontWeight.SemiBold, 1.4f), color = palette.ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                listOf(station, lead, if (reminder.weekly) strings.reminderWeeklyShort else strings.reminderOnce).joinToString(" · "),
                style = playerTextStyle(12),
                color = palette.ink2,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        CircleActionButton(PlayerIcons.Close, null, onClick = onRemove, tint = palette.ink3, iconSize = 13.dp)
    }
}
