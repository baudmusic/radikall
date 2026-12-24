package com.radiko.ui.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.radiko.i18n.appStrings
import com.radiko.i18n.savedStrings
import com.radiko.later.UpNext
import com.radiko.library.HeardAt
import com.radiko.library.LaterItem
import com.radiko.library.LibraryState
import com.radiko.library.SavedSong
import com.radiko.podcast.LaterEntry
import com.radiko.podcast.PodcastState
import com.radiko.podcast.laterEntries
import com.radiko.library.laterResumeAt
import com.radiko.library.minutes
import com.radiko.library.minutesToGo
import com.radiko.library.statusAt
import com.radiko.program.ProgramStatus
import com.radiko.program.broadcastClock
import com.radiko.program.broadcastDayKey
import com.radiko.program.replayDaysLeft
import com.radiko.songs.SongRef
import com.radiko.station.StationRegistry
import com.radiko.ui.theme.radikoPalette
import kotlin.math.ceil
import kotlinx.coroutines.delay
import kotlinx.datetime.Clock
import kotlinx.datetime.Instant

internal val SavedSong.ref: SongRef get() = SongRef(title, artist, imageUrl, appleId)

/** 两张整张的列表共用的标题行：名字、「编辑 / 完成」。 */
@Composable
private fun ListTitle(title: String, editing: Boolean, canEdit: Boolean, onEdit: () -> Unit) {
    val strings = appStrings()
    val palette = radikoPalette()
    Row(modifier = Modifier.fillMaxWidth().padding(end = 4.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = playerTextStyle(20, FontWeight.Bold), color = palette.ink, modifier = Modifier.weight(1f))
        if (canEdit || editing) TextLink(if (editing) strings.doneAction else strings.editAction, color = palette.ink, onClick = onEdit)
    }
}

/** 收藏的歌（canvas「③ 「我的」里的收藏的歌」）：还能回听的 ▶ 从那首歌开始放，过了回听期的换成搜索，去音乐平台找。 */
@Composable
internal fun SongListPage(library: LibraryState, onOpen: (SavedSong) -> Unit, onPlay: (HeardAt) -> Unit, onCopyList: () -> Unit, onRemove: (SavedSong) -> Unit) {
    val strings = appStrings()
    val copy = savedStrings()
    val palette = radikoPalette()
    val now = rememberNow(30_000L)
    var editing by remember { mutableStateOf(false) }
    ListTitle(copy.songsTitle, editing, library.songs.isNotEmpty()) { editing = !editing }
    Row(
        modifier = Modifier.fillMaxWidth().bottomHairline(palette.ink).padding(bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(copy.songCount(library.songs.size), style = playerTextStyle(13), color = palette.ink2)
        if (library.songs.isNotEmpty()) Pill(PlayerIcons.Copy, copy.copyList, onClick = onCopyList)
    }
    MotionColumn(
        library.songs.map { song ->
            key(song.key) { MotionRow(song.key) {
                val playable = song.heard.firstOrNull { it.playableAt(now) }
                val last = playable ?: song.heard.firstOrNull()
                Row(modifier = Modifier.fillMaxWidth().bottomHairline(palette.line).padding(vertical = 9.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(modifier = Modifier.weight(1f).quietClick(enabled = !editing) { onOpen(song) }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        SongArtwork(song.ref, 52.dp, palette.surfaceSunken)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(song.title, style = playerTextStyle(15, FontWeight.Medium, 1.4f), color = palette.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(song.artist, style = playerTextStyle(12, lineHeight = 1.5f), color = palette.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            last?.let {
                                Text(
                                    listOfNotNull(heardWhen(it), StationRegistry.getStation(it.stationId)?.name ?: it.stationId, copy.replayEnded.takeIf { playable == null }).joinToString(" · "),
                                    style = playerTextStyle(12, lineHeight = 1.5f),
                                    color = if (playable == null) palette.ink3 else palette.ink2,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                    when {
                        editing -> CircleActionButton(PlayerIcons.Close, strings.removeFromFavorites, onClick = { onRemove(song) }, tint = palette.ink3, iconSize = 13.dp)
                        playable != null -> CircleActionButton(PlayerIcons.Play, copy.playFromSong(heardWhen(playable)), onClick = { onPlay(playable) }, iconSize = 14.dp)
                        else -> CircleActionButton(PlayerIcons.Search, copy.openSong(song.title), onClick = { onOpen(song) }, iconSize = 16.dp)
                    }
                }
            } }
        },
    )
}

/** 稍后听的一行：图、名字、哪个台哪天多长；下面是还能听几天的小方块（最后一天变红），还没播的写什么时候能听。 */
@Composable
internal fun LaterRow(item: LaterItem, library: LibraryState, now: Instant, editing: Boolean, onPlay: () -> Unit, onOpen: () -> Unit, onRemove: () -> Unit, modifier: Modifier = Modifier, bare: Boolean = false) {
    val strings = appStrings()
    val copy = savedStrings()
    val palette = radikoPalette()
    val ready = item.statusAt(now) == ProgramStatus.Replayable
    val (day) = dayAndClock(item.startAt)
    val date = day.substringBefore(' ')
    // 听到一半的写还剩多久，▶ 从那里接着放。
    val length = if (library.laterResumeAt(item, now) != null) strings.remainingShort(library.minutesToGo(item, now).toLong()) else copy.hoursMinutes(item.minutes)
    val title = item.part?.title ?: item.title
    val days = replayDaysLeft(item.startAt, now)
    val last = ready && days <= 1
    Row(
        modifier = modifier.fillMaxWidth().then(if (bare) Modifier else Modifier.bottomHairline(palette.line)).padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(modifier = Modifier.weight(1f).quietClick(enabled = !editing, onClick = onOpen), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            RowArt(item.imageUrl)
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = playerTextStyle(15, FontWeight.SemiBold, 1.4f), color = palette.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    if (item.part != null) "${copy.partOf(length, item.title)} $date" else listOf(StationRegistry.getStation(item.stationId)?.name ?: item.stationId, date, length).joinToString(" · "),
                    style = playerTextStyle(12, lineHeight = 1.5f),
                    color = palette.ink2,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (ready) {
                    Row(modifier = Modifier.padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        DayBlocks(days, if (last) palette.accent else palette.ink)
                        Text(if (last) expiresText(copy, now) else copy.daysLeft(days), style = playerTextStyle(12, if (last) FontWeight.SemiBold else FontWeight.Normal, 1.5f), color = if (last) palette.accent else palette.ink2)
                    }
                } else {
                    Text(copy.readyWhen("$day ${broadcastClock(item.endAt, broadcastDayKey(item.startAt))}"), style = playerTextStyle(12, lineHeight = 1.5f), color = palette.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        when {
            bare -> Unit
            editing -> CircleActionButton(PlayerIcons.Close, copy.laterRemove, onClick = onRemove, tint = palette.ink3, iconSize = 13.dp)
            ready -> CircleActionButton(PlayerIcons.Play, strings.play, onClick = onPlay, iconSize = 14.dp)
        }
    }
}

/** 还要听多久（分钟）：听到一半的只算剩下的。 */
private fun minutesToGo(entry: LaterEntry, library: LibraryState, podcasts: PodcastState, now: Instant): Int = when (entry) {
    is LaterEntry.Radio -> library.minutesToGo(entry.item, now)
    is LaterEntry.Podcast -> wholeMinutes(entry.episode.durationSec - (podcasts.heard[entry.episode.id]?.at ?: 0))
}

/** 稍后听（canvas「② 稍后听：快到期的排前面」）。 */
@Composable
internal fun LaterListPage(library: LibraryState, podcasts: PodcastState, onPlay: (LaterEntry) -> Unit, onOpen: (LaterEntry) -> Unit, onRemove: (LaterEntry) -> Unit, onAutoNext: (Boolean) -> Unit) {
    val copy = savedStrings()
    val palette = radikoPalette()
    val haptic = rememberTouchHaptic()
    val now = rememberNow(30_000L)
    var editing by remember { mutableStateOf(false) }
    val items = remember(library.later, podcasts.later, now) { laterEntries(library, podcasts, now) }
    ListTitle(copy.laterTitle, editing, items.isNotEmpty()) { editing = !editing }
    Row(
        modifier = Modifier.fillMaxWidth().bottomHairline(palette.ink).heightIn(min = 34.dp).padding(bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(copy.laterSummary(items.size, copy.hoursMinutes(items.sumOf { minutesToGo(it, library, podcasts, now) })), style = playerTextStyle(13), color = palette.ink2)
        Row(
            modifier = Modifier.clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, role = Role.Switch) {
                haptic()
                onAutoNext(!library.laterAutoNext)
            },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(copy.autoNext, style = playerTextStyle(13), color = palette.ink)
            MiniSwitch(checked = library.laterAutoNext)
        }
    }
    if (items.isEmpty()) TourEmptyHint(copy.noLaterYet, listOf(PlayerIcons.Later))
    fun row(entry: LaterEntry) = MotionRow(entry.key) { LaterEntryRow(entry, library, now, editing, onPlay = { onPlay(entry) }, onOpen = { onOpen(entry) }, onRemove = { onRemove(entry) }) }
    val (ready, waiting) = items.partition { it.isReady(now) }
    MotionColumn(
        ready.map(::row) +
            (if (waiting.isEmpty()) emptyList() else listOf(MotionRow("waiting") { Text(copy.notAiredYet, style = playerTextStyle(13, FontWeight.SemiBold), color = palette.ink, modifier = Modifier.padding(top = 24.dp)) })) +
            waiting.map(::row),
    )
    if (items.isNotEmpty()) Text(copy.laterFoot, style = playerTextStyle(12, lineHeight = 1.6f), color = palette.ink2, modifier = Modifier.padding(top = 14.dp))
}

/** 听完一档，接着播稍后听里的下一档（canvas「③ 听完一档，接着播下一档」）：倒数 8 秒，可以现在就播，也可以先停在这。 */
@Composable
internal fun UpNextCard(next: UpNext, library: LibraryState, onPlay: () -> Unit, onStay: () -> Unit, onPutBack: () -> Unit, modifier: Modifier = Modifier) {
    val copy = savedStrings()
    val palette = radikoPalette()
    var left by remember(next) { mutableLongStateOf((next.playsAt - Clock.System.now()).inWholeMilliseconds.coerceAtLeast(0)) }
    var putBack by remember(next) { mutableStateOf(false) }
    LaunchedEffect(next) {
        while (left > 0) {
            delay(200)
            left = (next.playsAt - Clock.System.now()).inWholeMilliseconds.coerceAtLeast(0)
        }
    }
    val done by animateFloatAsState(1f - left.toFloat() / UpNext.COUNTDOWN.inWholeMilliseconds, androidx.compose.animation.core.tween(220, easing = androidx.compose.animation.core.LinearEasing), label = "up_next")
    Column(modifier = modifier.fillMaxWidth()) {
        SectionHead(copy.upNext) { Text(copy.laterRemaining(next.remaining), style = playerTextStyle(12), color = palette.ink2) }
        LaterEntryRow(next.entry, library, Clock.System.now(), editing = false, onPlay = onPlay, onOpen = onPlay, onRemove = onStay, bare = true)
        Box(
            modifier = Modifier.fillMaxWidth().height(3.dp).background(palette.lineStrong).drawBehind {
                drawRect(palette.accent, Offset.Zero, Size(size.width * done.coerceIn(0f, 1f), size.height))
            },
        )
        Row(modifier = Modifier.padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(copy.startsIn(ceil(left / 1000.0).toInt()), style = playerTextStyle(13), color = palette.ink2, modifier = Modifier.weight(1f))
            Pill(null, copy.stayHere, onClick = onStay)
            Pill(PlayerIcons.Play, copy.playNow, onClick = onPlay)
        }
        Row(
            modifier = Modifier.padding(top = 12.dp).fillMaxWidth().drawBehind { drawLine(palette.line, Offset.Zero, Offset(size.width, 0f), 1.dp.toPx()) }.padding(top = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(if (putBack) copy.addedToLater else copy.finished, style = playerTextStyle(13), color = palette.ink2)
            if (!putBack) TextLink(copy.putBack, size = 13) {
                putBack = true
                onPutBack()
            }
        }
    }
}
