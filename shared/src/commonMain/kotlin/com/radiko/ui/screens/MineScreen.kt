package com.radiko.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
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
                RecentStations(liveStations.take(12), wrap = wide, playingStationId = playingStationId, onPlay = actions.onPlayStation)
            }
        }
    }
    val stations: LazyListScope.() -> Unit = {
        item {
            SectionHead(strings.favoriteStationsTitle, Modifier.padding(top = 26.dp)) {
                Text(strings.favoriteStationsHint, style = playerTextStyle(12), color = palette.ink2)
            }
            StationGrid(library.favoriteStations, columns = if (wide) 3 else 4, playingStationId, actions)
            if (library.favoriteStations.isEmpty()) EmptyLine(strings.noFavoriteStationsYet)
        }
    }
    val programs: LazyListScope.() -> Unit = {
        item {
            SectionHead(strings.favoriteProgramsTitle, Modifier.padding(top = 26.dp)) {
                Text(strings.favoriteProgramsHint, style = playerTextStyle(12), color = palette.ink2)
            }
        }
        if (library.favoritePrograms.isEmpty()) item { EmptyLine(strings.noFavoriteProgramsYet) }
        items(library.favoritePrograms, key = { "f:" + it.key }) { program ->
            val weekly = library.reminders.any { it.weekly && it.stationId == program.stationId && it.title == program.title }
            FavoriteProgramRow(program, weekly, onBell = { actions.onBell(program) }, modifier = Modifier.animateItem())
        }
    }
    val reminders: LazyListScope.() -> Unit = {
        item { SectionHead(strings.upcomingRemindersTitle, Modifier.padding(top = if (wide) 6.dp else 26.dp)) }
        if (library.reminders.isEmpty()) item { EmptyLine(strings.noRemindersYet) }
        items(library.reminders, key = { "r:" + it.id }) { reminder ->
            ReminderRow(reminder, onRemove = { actions.onRemoveReminder(reminder.id) }, modifier = Modifier.animateItem())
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
                HeaderIconButton(icon = PlayerIcons.Settings, contentDescription = strings.settingsTitle, onClick = actions.onOpenSettings)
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
private fun RecentStations(stations: List<Station>, wrap: Boolean, playingStationId: String?, onPlay: (String) -> Unit) {
    val cell: @Composable (Station) -> Unit = { station ->
        val palette = radikoPalette()
        val interaction = remember { MutableInteractionSource() }
        val playing = station.id == playingStationId
        val frame = animatedFrame(interaction, restColor = palette.lineStrong, selectedColor = if (playing) palette.accent else null)
        Box(
            modifier = Modifier
                .size(76.dp, 44.dp)
                .scaled(frame.scale)
                .clip(RoundedCornerShape(8.dp))
                .background(palette.plate)
                .border(if (playing) 2.dp else 1.dp, frame.border, RoundedCornerShape(8.dp))
                .hoverIfSupported(interaction)
                .clickable(interactionSource = interaction, indication = null) { onPlay(station.id) },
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

@Composable
private fun StationGrid(stationIds: List<String>, columns: Int, playingStationId: String?, actions: MineActions) {
    val palette = radikoPalette()
    val cells = stationIds.mapNotNull(StationRegistry::getStation)
    val rows = (cells.map<com.radiko.station.Station, com.radiko.station.Station?> { it } + listOf(null)).chunked(columns)
    Column(modifier = Modifier.padding(top = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        rows.forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { station ->
                    val interaction = remember { MutableInteractionSource() }
                    val playing = station != null && station.id == playingStationId
                    val frame = animatedFrame(interaction, restColor = palette.lineStrong, selectedColor = if (playing) palette.accent else null)
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(58.dp)
                            .scaled(frame.scale)
                            .clip(RoundedCornerShape(10.dp))
                            .then(
                                if (station != null) {
                                    Modifier.background(palette.plate).border(if (playing) 2.dp else 1.dp, frame.border, RoundedCornerShape(10.dp))
                                } else {
                                    Modifier.drawBehind {
                                        drawRoundRect(
                                            color = palette.lineStrong,
                                            cornerRadius = androidx.compose.ui.geometry.CornerRadius(10.dp.toPx()),
                                            style = Stroke(width = 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f))),
                                        )
                                    }
                                },
                            )
                            .hoverIfSupported(interaction)
                            .clickable(interactionSource = interaction, indication = null) {
                                if (station != null) actions.onPlayStation(station.id) else actions.onAddStation()
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (station != null) {
                            CroppedStationLogo(station, LogoSize(64.dp, 20.dp, 900f))
                        } else {
                            Text("＋ " + appStrings().addAction, style = playerTextStyle(12), color = palette.ink3)
                        }
                    }
                }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun FavoriteProgramRow(program: FavoriteProgram, weekly: Boolean, onBell: () -> Unit, modifier: Modifier = Modifier) {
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
        Column(modifier = Modifier.weight(1f)) {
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
        CircleActionButton(if (weekly) PlayerIcons.BellFilled else PlayerIcons.Bell, null, onClick = onBell, tint = palette.ink2, filled = weekly, iconSize = 17.dp)
    }
}

@Composable
private fun ReminderRow(reminder: Reminder, onRemove: () -> Unit, modifier: Modifier = Modifier) {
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
        Column(modifier = Modifier.width(58.dp)) {
            Text(day, style = playerTextStyle(11), color = palette.ink3, maxLines = 1)
            Text(clock, style = playerTextStyle(16, FontWeight.Medium), color = palette.ink)
        }
        Column(modifier = Modifier.weight(1f)) {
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
