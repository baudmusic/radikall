package com.radiko.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.radiko.content.nameKey
import com.radiko.i18n.appStrings
import com.radiko.i18n.savedStrings
import com.radiko.library.LibraryState
import com.radiko.people.Person
import com.radiko.people.PersonShow
import com.radiko.podcast.podcastsSupported
import com.radiko.program.ProgramStatus
import com.radiko.program.broadcastClock
import com.radiko.program.broadcastDayKey
import com.radiko.program.programStatus
import com.radiko.search.SearchHit
import com.radiko.station.StationRegistry
import com.radiko.subtitles.TranslateKind
import com.radiko.translate.translateStrings
import com.radiko.ui.theme.radikoPalette
import com.radiko.ui.viewmodel.RadikoAppGraph
import kotlinx.coroutines.CancellationException
import kotlinx.datetime.Instant

/** 不知道有没有照片时最多等这么久：名字不先排一次大的、再挪到照片旁边。 */
private const val PERSON_MS = 900L

internal class PersonActions(
    val onToggleSaved: (Person) -> Unit,
    val onGuestAlerts: (Person, Boolean) -> Unit,
    val onReplay: (SearchHit) -> Unit,
    val onPlayLive: (stationId: String) -> Unit,
    val onRemind: (SearchHit) -> Unit,
    val onOpenProgram: (DetailTarget) -> Unit,
)

internal fun SearchHit.statusAt(now: Instant): ProgramStatus = programStatus(startAt, endAt, now, timefreeAvailable)

/**
 * 人物主页（canvas「② 人物主页」）：照片、读音、简介；收藏、做客时提醒；固定节目和做客分开，每档下面直接列日期，点了回听或设提醒。
 * 没有照片的不放头像，名字放大。Web 的 people/PersonPage.tsx 是同一套设计。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PersonPage(name: String, imageUrl: String?, library: LibraryState, preferredStations: Set<String>, actions: PersonActions) {
    val copy = savedStrings()
    val palette = radikoPalette()
    val haptic = rememberTouchHaptic()
    val now = rememberNow(30_000L)
    val repository = remember { RadikoAppGraph.peopleRepository }
    var person by remember { mutableStateOf(repository.peekPerson(name)) }
    var shows by remember { mutableStateOf<List<PersonShow>?>(null) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(name) {
        person = runCatching { repository.findPerson(name) }.onFailure { if (it is CancellationException) throw it }.getOrNull() ?: Person(null, name)
    }
    LaunchedEffect(name) {
        runCatching { repository.shows(name, preferredStations) }.onSuccess { shows = it }.onFailure { if (it is CancellationException) throw it else failed = true }
    }
    val saved = library.people.firstOrNull { it.key == nameKey(name) }
    // 从头像点进来的，照片已经知道了；已经显示着的不再换成另一个网址的同一张。
    val shown = person?.let { it.copy(imageUrl = imageUrl ?: it.imageUrl) } ?: Person(null, name, imageUrl = imageUrl)
    val known = rememberArrived(rememberReady(person != null, PERSON_MS))
    val listed = rememberArrived(shows != null)
    if (!known && imageUrl == null) return
    Column(modifier = Modifier.fillMaxWidth().appear()) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            shown.imageUrl?.let { Face(shown.name, it, 92.dp) }
            Column(modifier = Modifier.weight(1f).padding(end = 40.dp)) {
                Text(shown.name, style = playerTextStyle(if (shown.imageUrl == null) 28 else 24, FontWeight.Bold, 1.35f), color = palette.ink)
                // 读音还没到时先占着这一行，名字不往上挪。
                if (!known || shown.kana.isNotEmpty()) Text(if (known) shown.kana else " ", style = playerTextStyle(13), color = palette.ink2)
            }
        }
        SlideSwap(shown.description.takeIf { it.isNotEmpty() }) { Bio(shown.name, it) }
        FlowRow(modifier = Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Pill(if (saved != null) PlayerIcons.StarFilled else PlayerIcons.Star, if (saved != null) copy.savedLabel else copy.saveLabel, accent = saved != null, onClick = {
                haptic()
                actions.onToggleSaved(shown)
            })
            val alerts = saved?.guestAlerts == true
            Pill(if (alerts) PlayerIcons.BellFilled else PlayerIcons.Bell, copy.guestAlerts, filled = alerts, onClick = {
                haptic()
                actions.onGuestAlerts(shown, !alerts)
            })
        }
        val note = if (failed) copy.personFailed else if (listed && shows?.isEmpty() == true) copy.noShows else null
        note?.let { Text(it, style = playerTextStyle(13), color = palette.ink2, modifier = Modifier.padding(top = 22.dp).appear()) }
        val regular = if (listed) shows.orEmpty().filterNot { it.guest } else emptyList()
        val guests = if (listed) shows.orEmpty().filter { it.guest } else emptyList()
        if (regular.isNotEmpty()) {
            Column(modifier = Modifier.appear()) {
                SectionHead(copy.regularShows, Modifier.padding(top = 26.dp)) { Text(copy.showCount(regular.size), style = playerTextStyle(12), color = palette.ink2) }
                ChipLegend()
                regular.forEach { ShowRow(it, library, now, actions) }
            }
        }
        if (guests.isNotEmpty()) {
            Column(modifier = Modifier.appear()) {
                SectionHead(copy.guestShows, Modifier.padding(top = 26.dp)) { Text(copy.twoWeeks, style = playerTextStyle(12), color = palette.ink2) }
                if (regular.isEmpty()) ChipLegend()
                guests.forEach { ShowRow(it, library, now, actions) }
            }
        }
        if (podcastsSupported && (listed || failed)) PersonPodcastSections(name, shows.orEmpty(), now)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChipLegend() {
    val copy = savedStrings()
    val palette = radikoPalette()
    FlowRow(modifier = Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            Icon(PlayerIcons.Play, contentDescription = null, tint = palette.ink2, modifier = Modifier.size(11.dp))
            Text(copy.chipReplay, style = playerTextStyle(12), color = palette.ink2)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            Icon(PlayerIcons.Bell, contentDescription = null, tint = palette.info, modifier = Modifier.size(13.dp))
            Text(copy.chipRemind, style = playerTextStyle(12), color = palette.info)
        }
    }
}

/** 一档节目：图、名字、哪个台什么时候播；下面一排日期。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ShowRow(show: PersonShow, library: LibraryState, now: Instant, actions: PersonActions) {
    val strings = appStrings()
    val copy = savedStrings()
    val palette = radikoPalette()
    val chips = show.airings.filter { it.hit.statusAt(now) != ProgramStatus.NotReplayable }
    val ref = (chips.firstOrNull { it.hit.statusAt(now) == ProgramStatus.Upcoming } ?: show.airings.last()).hit
    // 至少有两次在同一个钟点播，才说「每周几、几点」；每次时间都不一样的，下面的日期自己写着几点。
    val regular = show.airings.any { broadcastClock(it.hit.startAt) == broadcastClock(ref.startAt) && broadcastDayKey(it.hit.startAt) != broadcastDayKey(ref.startAt) }
    val slot = if (regular) weeklySlot(strings, show.airings.map { it.hit.toProgramEntry() }, ref.toProgramEntry()) else null
    val refDay = broadcastDayKey(ref.startAt)
    val meta = listOfNotNull(
        StationRegistry.getStation(show.stationId)?.name ?: show.stationId,
        slot ?: if (show.airings.all { broadcastDayKey(it.hit.startAt) == refDay }) dayAndClock(ref.startAt).first else null,
        if (show.guest) copy.asGuest else null,
        if (show.airings.none { it.hit.timefreeAvailable }) copy.noReplay else null,
    ).joinToString(" · ")
    Column(modifier = Modifier.fillMaxWidth().bottomHairline(palette.line).padding(vertical = 14.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().quietClick { actions.onOpenProgram(ref.toDetailTarget()) },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            show.imageUrl?.let { RowArt(it) }
            Column(modifier = Modifier.weight(1f)) {
                Text(show.title, style = playerTextStyle(15, FontWeight.SemiBold, 1.4f), color = palette.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(meta, style = playerTextStyle(12, lineHeight = 1.5f), color = palette.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (chips.isEmpty()) return@Column
        val today = broadcastDayKey(now)
        FlowRow(modifier = Modifier.padding(top = 9.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            chips.forEach { (hit, guestName) ->
                val status = hit.statusAt(now)
                val day = broadcastDayKey(hit.startAt)
                val date = if (day == today) strings.todayLabel else dayAndClock(hit.startAt).first.substringBefore(' ')
                // 一天播几次的、还没播的，写上几点。
                val withClock = status == ProgramStatus.Upcoming || chips.any { it.hit !== hit && broadcastDayKey(it.hit.startAt) == day }
                val text = if (withClock) "$date ${broadcastClock(hit.startAt, day)}" else date
                val on = library.reminders.any { it.stationId == hit.stationId && it.startAt == hit.startAt }
                DateChip(
                    icon = if (status != ProgramStatus.Upcoming) PlayerIcons.Play else if (on) PlayerIcons.BellFilled else PlayerIcons.Bell,
                    text = if (status == ProgramStatus.OnAir) strings.onAirNowTag else text,
                    label = when (status) {
                        ProgramStatus.Upcoming -> strings.remindOn(text)
                        ProgramStatus.OnAir -> strings.listenLive
                        else -> strings.replayOn(text)
                    },
                    plain = status == ProgramStatus.Upcoming,
                    live = status == ProgramStatus.OnAir,
                    note = guestName,
                    onClick = {
                        when (status) {
                            ProgramStatus.Upcoming -> actions.onRemind(hit)
                            ProgramStatus.OnAir -> actions.onPlayLive(hit.stationId)
                            else -> actions.onReplay(hit)
                        }
                    },
                )
            }
        }
    }
}

/** 列表里一行左边的节目图：80×50，裁满。 */
@Composable
internal fun RowArt(url: String?, modifier: Modifier = Modifier) {
    val palette = radikoPalette()
    AsyncImage(
        model = url,
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = modifier.size(80.dp, 50.dp).clip(RoundedCornerShape(6.dp)).border(1.dp, palette.line, RoundedCornerShape(6.dp)),
    )
}

/** 简介折叠成三行，开着「译」时是译文。全文另开一页读。 */
@Composable
private fun Bio(name: String, text: String) {
    val translate = rememberTranslate()
    val app = LocalAppActions.current
    val lines = remember(text) { text.split('\n').map { it.trim() }.filter { it.isNotEmpty() } }
    Column(modifier = Modifier.padding(top = 12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Excerpt(translate, TranslateKind.Bio, name, lines, Modifier.weight(1f), style = playerTextStyle(13, lineHeight = 1.7f), color = radikoPalette().ink2)
            TranslateButton(translate, TranslateKind.Bio)
        }
        if (text.length > 60) TextLink(translateStrings().readFull, size = 13, height = 32.dp) { app.openReader(ReaderText(TranslateKind.Bio, name, "", lines)) }
    }
}

/** 竖着排的一个人：照片、名字，下面一行小字（下一次出演）。 */
@Composable
internal fun PersonCell(name: String, imageUrl: String?, modifier: Modifier = Modifier, note: String? = null, noteHeld: Boolean = false, badge: (@Composable () -> Unit)? = null, onClick: () -> Unit) {
    val palette = radikoPalette()
    val interaction = remember { MutableInteractionSource() }
    val scale = animatedPressScale(interaction, hoverScale = 1.02f, pressScale = 0.96f)
    Column(
        modifier = modifier.scaled(scale).hoverIfSupported(interaction).clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        androidx.compose.foundation.layout.Box {
            Face(name, imageUrl, 64.dp)
            badge?.invoke()
        }
        Text(name, style = playerTextStyle(13, FontWeight.SemiBold), color = palette.ink, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 7.dp))
        if (note != null || noteHeld) Text(note ?: " ", style = playerTextStyle(12), color = palette.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.fadeInOnChange(note))
    }
}

/** 收起时露出这么多位，正好多出半个，看得出能往右滑。 */
private const val SHOWN_PEOPLE = 12

/**
 * 搜索结果最上面的「人物」：打一个姓、片假名读音、罗马字，列出名字里带这几个字的人，点了看上了哪些节目。
 * 只有一位时是一行。一个字的只认一字不差的（「嵐」），不然太多。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PeopleResults(keys: List<String>, modifier: Modifier = Modifier) {
    val copy = savedStrings()
    val palette = radikoPalette()
    val app = LocalAppActions.current
    val repository = remember { RadikoAppGraph.peopleRepository }
    var found by remember { mutableStateOf<Pair<List<String>, List<Person>>>(emptyList<String>() to emptyList()) }
    var open by remember(keys) { mutableStateOf(false) }
    LaunchedEffect(keys) {
        var people = emptyList<Person>()
        for (key in keys.filter { it.isNotBlank() }) {
            val matches = runCatching { repository.searchPeople(key) }.onFailure { if (it is CancellationException) throw it }.getOrDefault(emptyList())
            people = if (key.trim().length == 1) matches.filter { nameKey(it.name) == nameKey(key) } else matches
            if (people.isNotEmpty()) break
        }
        found = keys to people
    }
    val people = found.second.takeIf { found.first == keys }.orEmpty()
    SlideSwap(people.takeIf { it.isNotEmpty() }, modifier) { list ->
        if (list.size == 1) {
            val person = list.single()
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 14.dp).quietClick { app.openPerson(person.name, person.imageUrl) }.bottomHairline(palette.line).padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Face(person.name, person.imageUrl, 48.dp)
                Column(modifier = Modifier.weight(1f)) {
                    Text(person.name, style = playerTextStyle(15, FontWeight.SemiBold, 1.4f), color = palette.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(copy.personRow, style = playerTextStyle(12, lineHeight = 1.5f), color = palette.ink2)
                }
                Icon(PlayerIcons.ChevronRight, contentDescription = null, tint = palette.ink3, modifier = Modifier.size(18.dp))
            }
        } else {
            Column(modifier = Modifier.padding(top = 20.dp)) {
                SectionHead(translateStrings().peopleTitle) {
                    if (list.size > SHOWN_PEOPLE) TextLink(if (open) copy.less else copy.all(list.size), size = 13, height = 24.dp) { open = !open }
                }
                if (open) {
                    FlowRow(modifier = Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        list.forEach { PersonCell(it.name, it.imageUrl, Modifier.width(76.dp)) { app.openPerson(it.name, it.imageUrl) } }
                    }
                } else {
                    Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 16.dp, bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        list.take(SHOWN_PEOPLE).forEach { PersonCell(it.name, it.imageUrl, Modifier.width(76.dp)) { app.openPerson(it.name, it.imageUrl) } }
                    }
                }
            }
        }
    }
}
