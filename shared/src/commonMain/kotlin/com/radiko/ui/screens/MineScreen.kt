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
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.radiko.i18n.appStrings
import com.radiko.tour.TipId
import com.radiko.library.FavoriteProgram
import com.radiko.library.HistoryEntry
import com.radiko.library.LibraryState
import com.radiko.library.Reminder
import com.radiko.i18n.savedStrings
import com.radiko.library.SavedPerson
import com.radiko.library.SavedSong
import com.radiko.library.isHalfHeard
import com.radiko.library.nextStart
import com.radiko.podcast.HeardEpisode
import com.radiko.podcast.LaterEntry
import com.radiko.podcast.PodcastState
import com.radiko.podcast.halfHeard
import com.radiko.podcast.laterEntries
import com.radiko.podcast.newEpisodes
import com.radiko.program.ProgramStatus
import com.radiko.search.SearchHit
import com.radiko.ui.viewmodel.RadikoAppGraph
import kotlinx.coroutines.CancellationException
import kotlinx.datetime.Instant
import kotlin.math.floor
import com.radiko.program.broadcastDayKey
import com.radiko.station.ProgramEntry
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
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
    /** 长按 / 右键电台格子（withArt：按住的是带节目图的那种格子）。 */
    val onStationMenu: (Station, Rect, withArt: Boolean) -> Unit,
    val onToggleEdit: () -> Unit,
    /** 编辑时点 ✕：从「继续收听」里拿掉。 */
    val onRemoveHistory: (HistoryEntry) -> Unit,
    val onPlayLater: (LaterEntry) -> Unit,
    val onOpenLater: (LaterEntry) -> Unit,
    val onRemoveLater: (LaterEntry) -> Unit,
    val podcasts: PodcastMineActions,
    val onOpenSong: (SavedSong) -> Unit,
    val onRemoveSong: (SavedSong) -> Unit,
    val onOpenPerson: (SavedPerson) -> Unit,
    val onRemovePerson: (SavedPerson) -> Unit,
    /** 「全部 n ›」：打开整张列表。 */
    val onOpenSongs: () -> Unit,
    val onOpenLaterList: () -> Unit,
)

/** 有没有能「编辑」的东西。 */
private val LibraryState.hasSaved: Boolean
    get() = favoriteStations.isNotEmpty() || favoritePrograms.isNotEmpty() || songs.isNotEmpty() || people.isNotEmpty() || later.isNotEmpty()

/** 各节先露这么多，其余的点「全部」。 */
private class Shown(val later: Int, val songs: Int, val resume: Int, val updates: Int, val podcasts: Int)

private val NarrowShown = Shown(later = 3, songs = 6, resume = 4, updates = 3, podcasts = 4)
private val WideShown = Shown(later = 5, songs = 8, resume = 8, updates = 4, podcasts = 8)

/**
 * 我的（canvas「⑤ 合在一起的「我的」」）：先是马上能听的（继续收听、稍后听），再是收藏的歌和人，
 * 然后是电台（台标格子）、节目（铃铛 = 开播提醒）、即将提醒、最近听过的台（直播，每个台一格）。手机一列；桌面三栏。
 * 歌、人没有内容时不出现；稍后听一直在，空着时写怎么加。
 * 继续收听是没听完的回听和播客，从停下的地方接着听；收藏的播客有新的一集时多一块「播客更新」。
 * 直播和回听分开放：直播点了是「现在」的节目，不是记录里那一档，混在一起会让人以为能接着听那一档。
 */
@Composable
internal fun MineScreen(
    library: LibraryState,
    podcasts: PodcastState,
    wide: Boolean,
    playingStationId: String?,
    /** 「编辑」：电台格子左上角 ✕、收藏的节目右边 ✕。 */
    editing: Boolean,
    /** 这个台现在在播的节目（收藏的电台格子上面那张节目图）。 */
    nowProgram: (String) -> ProgramEntry?,
    actions: MineActions,
    modifier: Modifier = Modifier,
) {
    val strings = appStrings()
    val copy = savedStrings()
    val palette = radikoPalette()
    val now = rememberNow(30_000L)
    val bottom = PaddingValues(bottom = 140.dp)
    val limits = if (wide) WideShown else NarrowShown
    // 听完了的、过了回听期的不算「继续」。
    val replays = remember(library.history, now) { library.history.filter { it.isHalfHeard(now) } }
    val halfHeard = remember(podcasts.heard, now) { podcasts.halfHeard(now) }
    val updates = remember(podcasts) { podcasts.newEpisodes() }
    val queue = remember(library.later, podcasts.later, now) { laterEntries(library, podcasts, now) }
    // 直播的记录按台算（以前的记录里同一个台可能有好几档，只留最近的那次）。
    val liveStations = remember(library.history) {
        library.history.filter { !it.replay }.map { it.stationId }.distinct().mapNotNull(StationRegistry::getStation)
    }
    val all: @Composable (Int, () -> Unit) -> Unit = { count, open -> TextLink(copy.all(count), trailing = PlayerIcons.ChevronRight, size = 13, height = 24.dp, onClick = open) }
    val history: LazyListScope.() -> Unit = {
        item { SectionHead(strings.continueListening, Modifier.padding(top = 6.dp)) }
        if (replays.isEmpty() && halfHeard.isEmpty()) item { TourEmptyHint(strings.continueListeningEmpty, listOf(PlayerIcons.Clock)) }
        // 没听完的回听和播客排在一起，刚听过的在前。
        val resumable = (replays.map { it.listenedAtMillis to it } + halfHeard.map { it.heardAt to it }).sortedByDescending { it.first }.map { it.second }.take(limits.resume)
        items(resumable, key = { if (it is HistoryEntry) "h:" + it.key else "ph:" + (it as HeardEpisode).id }) { entry ->
            if (entry is HistoryEntry) HistoryRow(entry, editing = editing, onClick = { actions.onResume(entry) }, onRemove = { actions.onRemoveHistory(entry) }, modifier = Modifier.animateItem())
            else if (entry is HeardEpisode) HeardRow(entry, editing, onForget = { actions.podcasts.onForget(entry) }, modifier = Modifier.animateItem())
        }
        if (updates.isNotEmpty()) item(key = "updates") { PodcastUpdates(updates, limits.updates, now, editing, actions.podcasts.onDismiss) }
    }
    val later: LazyListScope.() -> Unit = {
        item(key = "later-head") { SectionHead(copy.laterTitle, Modifier.padding(top = 26.dp)) { if (queue.isNotEmpty()) all(queue.size, actions.onOpenLaterList) } }
        if (queue.isEmpty()) item(key = "later-empty") { TourEmptyHint(copy.noLaterYet, listOf(PlayerIcons.Later), Modifier.animateItem()) }
        items(queue.take(limits.later), key = { "l:" + it.key }) { item ->
            LaterEntryRow(
                entry = item,
                library = library,
                now = now,
                editing = editing,
                onPlay = { actions.onPlayLater(item) },
                onOpen = { actions.onOpenLater(item) },
                onRemove = { actions.onRemoveLater(item) },
                modifier = Modifier.animateItem(),
            )
        }
    }
    val savedPodcasts: LazyListScope.(top: Int) -> Unit = { top ->
        if (podcasts.saved.isNotEmpty()) item(key = "podcasts") { SavedPodcasts(podcasts.saved, limits.podcasts, editing, top, actions.podcasts.onRemoveSaved) }
    }
    val songs: LazyListScope.(top: Int) -> Unit = { top ->
        if (library.songs.isNotEmpty()) item(key = "songs") {
            SectionHead(copy.songsTitle, Modifier.padding(top = top.dp)) { all(library.songs.size, actions.onOpenSongs) }
            val shown = library.songs.take(limits.songs)
            SongTiles(shown.map { it.ref }, columns = if (wide) 4 else 3, modifier = Modifier.padding(top = 14.dp), badge = if (editing) ({ RemoveBadge(Modifier.padding(6.dp)) }) else null) { index ->
                if (editing) actions.onRemoveSong(shown[index]) else actions.onOpenSong(shown[index])
            }
        }
    }
    val people: LazyListScope.(top: Int) -> Unit = { top ->
        if (library.people.isNotEmpty()) item(key = "people") {
            SectionHead(copy.peopleTitle, Modifier.padding(top = top.dp))
            PeopleGrid(library.people, editing, now, actions)
        }
    }
    val recent: LazyListScope.() -> Unit = {
        if (liveStations.isNotEmpty()) {
            item(key = "recent") {
                SectionHead(strings.recentStationsTitle, Modifier.padding(top = 26.dp)) {
                    Text(strings.recentStationsHint, style = playerTextStyle(12), color = palette.ink2)
                }
                RecentStations(liveStations.take(12), wrap = wide, playingStationId = playingStationId, onPlay = actions.onPlayStation, onMenu = actions.onStationMenu)
            }
        }
    }
    val stations: LazyListScope.(top: Int) -> Unit = { top ->
        item {
            SectionHead(strings.favoriteStationsTitle, Modifier.padding(top = top.dp)) {
                val hint = when {
                    editing -> strings.removeHint
                    library.favoriteStations.isEmpty() -> strings.favoriteStationsHint
                    touchMotion -> strings.favoriteStationsHintTouch
                    else -> strings.favoriteStationsHintMouse
                }
                Text(hint, style = playerTextStyle(12), color = palette.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (wide) EditTextButton(editing, small = true, onClick = actions.onToggleEdit)
            }
            StationGrid(library.favoriteStations, playingStationId, editing, nowProgram, actions)
            if (library.favoriteStations.isEmpty()) TourEmptyHint(strings.noFavoriteStationsYet, listOf(PlayerIcons.Star))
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
        if (library.favoritePrograms.isEmpty()) item { TourEmptyHint(strings.noFavoriteProgramsYet, listOf(PlayerIcons.Star, PlayerIcons.Bell)) }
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
        item { SectionHead(strings.upcomingRemindersTitle, Modifier.padding(top = 26.dp)) }
        if (library.reminders.isEmpty()) item { TourEmptyHint(strings.noRemindersYet, listOf(PlayerIcons.Bell)) }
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
            // 播客、歌、人都没有时，中间一栏放电台。
            val middleEmpty = library.songs.isEmpty() && library.people.isEmpty() && podcasts.saved.isEmpty()
            LazyColumn(modifier = Modifier.weight(1.1f).fillMaxHeight(), contentPadding = bottom) {
                history()
                later()
            }
            LazyColumn(modifier = Modifier.weight(1f).fillMaxHeight(), contentPadding = bottom) {
                if (middleEmpty) {
                    stations(6)
                } else {
                    savedPodcasts(6)
                    songs(if (podcasts.saved.isEmpty()) 6 else 26)
                    people(if (library.songs.isEmpty() && podcasts.saved.isEmpty()) 6 else 26)
                }
            }
            LazyColumn(modifier = Modifier.weight(1f).fillMaxHeight(), contentPadding = bottom) {
                if (!middleEmpty) stations(6)
                programs()
                reminders()
                recent()
            }
        }
    } else {
        Column(modifier = modifier.fillMaxSize()) {
            Row(
                modifier = Modifier.fillMaxWidth().statusBarsPadding().height(60.dp).padding(start = 20.dp, end = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(strings.tabMine, style = playerTextStyle(20, FontWeight.Bold), color = palette.ink, modifier = Modifier.weight(1f))
                if (editing || library.hasSaved || replays.isNotEmpty() || halfHeard.isNotEmpty() || podcasts.saved.isNotEmpty() || podcasts.later.isNotEmpty()) {
                    EditTextButton(editing, small = false, onClick = actions.onToggleEdit)
                }
                if (!editing) HeaderIconButton(icon = PlayerIcons.Settings, contentDescription = strings.settingsTitle, onClick = actions.onOpenSettings)
            }
            LazyColumn(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp), contentPadding = bottom) {
                history()
                later()
                savedPodcasts(26)
                songs(26)
                people(26)
                stations(26)
                programs()
                reminders()
                recent()
            }
        }
    }
}

@Composable
private fun HistoryRow(entry: HistoryEntry, editing: Boolean, onClick: () -> Unit, onRemove: () -> Unit, modifier: Modifier = Modifier) {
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
        modifier = modifier.fillMaxWidth().then(if (editing) Modifier else Modifier.quietClick(onClick = onClick)).bottomHairline(palette.line).padding(vertical = 12.dp),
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
        if (editing) CircleActionButton(PlayerIcons.Close, strings.removeAction, onClick = onRemove, tint = palette.ink3, iconSize = 13.dp)
        else CircleActionButton(PlayerIcons.Play, strings.play, onClick = onClick, iconSize = 14.dp)
    }
}

/** 收藏的人：一格一张照片，下面写下一次出演的日子（取到了淡入，没有就空着）。 */
@Composable
private fun PeopleGrid(people: List<SavedPerson>, editing: Boolean, now: Instant, actions: MineActions) {
    BoxWithConstraints(modifier = Modifier.fillMaxWidth().padding(top = 16.dp)) {
        val columns = (maxWidth / 84.dp).toInt().coerceAtLeast(3)
        val side = (maxWidth - 8.dp * (columns - 1)) / columns
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            people.chunked(columns).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { person ->
                        key(person.key) {
                            PersonCell(
                                name = person.name,
                                imageUrl = person.imageUrl,
                                modifier = Modifier.width(side),
                                note = nextShowOf(person.name, now),
                                noteHeld = true,
                                badge = if (editing) ({ RemoveBadge(Modifier.offset(x = (-4).dp, y = (-2).dp)) }) else null,
                            ) { if (editing) actions.onRemovePerson(person) else actions.onOpenPerson(person) }
                        }
                    }
                }
            }
        }
    }
}

/** 这个人下一次出演（正在播的也算）：「今天 25:00」「12/29 周二」；还没取到、没有时为 null。 */
@Composable
private fun nextShowOf(name: String, now: Instant): String? {
    val repository = remember { RadikoAppGraph.peopleRepository }
    var airings by remember(name) { mutableStateOf(emptyList<SearchHit>()) }
    LaunchedEffect(name) {
        airings = runCatching { repository.shows(name) }.onFailure { if (it is CancellationException) throw it }.getOrDefault(emptyList())
            .flatMap { it.airings }.map { it.hit }.sortedBy { it.startAt }
    }
    val next = airings.firstOrNull { it.statusAt(now) == ProgramStatus.Upcoming || it.statusAt(now) == ProgramStatus.OnAir } ?: return null
    val (day, clock) = dayAndClock(next.startAt)
    return if (broadcastDayKey(next.startAt) == broadcastDayKey(now)) "${appStrings().todayLabel} $clock" else day
}

/** 编辑时格子左上角的 ✕。 */
@Composable
internal fun RemoveBadge(modifier: Modifier = Modifier) {
    val palette = radikoPalette()
    Box(modifier = modifier.size(22.dp).background(palette.page, CircleShape).border(1.dp, palette.ink3, CircleShape), contentAlignment = Alignment.Center) {
        Icon(PlayerIcons.Close, contentDescription = null, tint = palette.ink, modifier = Modifier.size(11.dp))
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
                .scaled(frame)
                .clip(RoundedCornerShape(8.dp))
                .background(palette.plate)
                .frameBorder(if (playing) 2.dp else 1.dp, frame, RoundedCornerShape(8.dp))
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
 * 收藏的电台：三列，每格和主页手机卡片左边那块一样——上面现在在播的节目图，下面台标，不写字（没有节目图时整格放台标）。
 * 点一下开始听；长按 / 右键看在播什么。编辑时左上角一个 ✕：点了格子 0.22 秒缩小淡出，后面的格子 0.32 秒滑到新位置。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StationGrid(
    stationIds: List<String>,
    playingStationId: String?,
    editing: Boolean,
    nowProgram: (String) -> ProgramEntry?,
    actions: MineActions,
) {
    val palette = radikoPalette()
    val cells = stationIds.mapNotNull(StationRegistry::getStation)
    var leaving by remember { mutableStateOf(emptySet<String>()) }
    val scope = rememberCoroutineScope()
    BoxWithConstraints(modifier = Modifier.padding(top = 14.dp).fillMaxWidth()) {
        val gap = 10.dp
        // 每格四舍五入到像素后加起来可能多出 1 像素，第三格就被挤到下一行：先往下取整。
        val cellWidth = with(LocalDensity.current) { floor((maxWidth - gap * 2).toPx() / 3).toDp() }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(gap), verticalArrangement = Arrangement.spacedBy(gap)) {
            cells.forEach { station ->
                key(station.id) {
                    ArtCell(
                        station = station,
                        width = cellWidth,
                        playing = station.id == playingStationId,
                        coverUrl = nowProgram(station.id)?.imageUrl,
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
                            .size(cellWidth, cellWidth * 86f / 96f)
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
private fun ArtCell(
    station: Station,
    width: Dp,
    playing: Boolean,
    coverUrl: String?,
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
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier = Modifier
            .animatePlacement()
            .onGloballyPositioned { bounds = it.boundsInRoot() }
            .tourAnchor(TipId.MineHold, enabled = !editing)
            .graphicsLayer {
                val scale = frame.scale * (1f - 0.14f * gone)
                scaleX = scale
                scaleY = scale
                alpha = 1f - gone
            }
            .clip(shape)
            .background(palette.plate)
            .hoverIfSupported(interaction)
            .then(
                if (editing) {
                    Modifier.clickable(interactionSource = interaction, indication = null, onClickLabel = strings.removeFromFavorites, onClick = onRemove)
                } else {
                    Modifier.stationPress(interaction, onClick = onPlay, onMenu = { onMenu(bounds) })
                },
            ),
    ) {
        StationArt(station = station, coverUrl = coverUrl, width = width)
        // 框画在节目图上面，正在听的那格是韓紅花双线框。
        Box(modifier = Modifier.matchParentSize().frameBorder(if (playing) 2.dp else 1.dp, frame, shape))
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
