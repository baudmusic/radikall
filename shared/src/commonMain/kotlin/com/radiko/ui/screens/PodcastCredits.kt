package com.radiko.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.radiko.content.Chapter
import com.radiko.i18n.appStrings
import com.radiko.i18n.podcastStrings
import com.radiko.i18n.savedStrings
import com.radiko.people.Person
import com.radiko.people.PersonShow
import com.radiko.people.showTitle
import com.radiko.podcast.Channel
import com.radiko.podcast.ChannelCredits
import com.radiko.podcast.Credits
import com.radiko.podcast.Episode
import com.radiko.podcast.LinkedProgram
import com.radiko.podcast.PersonPodcasts
import com.radiko.podcast.guestNames
import com.radiko.station.StationRegistry
import com.radiko.subtitles.TranslateKind
import com.radiko.translate.TextFormat
import com.radiko.ui.theme.radikoPalette
import com.radiko.ui.viewmodel.RadikoAppGraph
import kotlinx.datetime.Instant

/** 一栏人：「主持」「嘉宾」。[written] 是一个都没认出来时照写的名字。 */
internal data class PeopleGroup(val label: String, val people: List<Person>, val written: String = "") {
    val isEmpty: Boolean get() = people.isEmpty() && written.isEmpty()
}

/** 一排人：有照片的放照片，点了看这个人。几栏接着排，放不下就换行。空的栏不写。Web 端是 people/PeopleRow.tsx。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PeopleRow(groups: List<PeopleGroup>, modifier: Modifier = Modifier) {
    val palette = radikoPalette()
    val app = LocalAppActions.current
    FlowRow(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.Center) {
        groups.filterNot { it.isEmpty }.forEach { group ->
            Text(group.label, style = playerTextStyle(13), color = palette.ink2, modifier = Modifier.align(Alignment.CenterVertically))
            if (group.people.isEmpty()) {
                Text(group.written, style = playerTextStyle(14, FontWeight.SemiBold), color = palette.ink, modifier = Modifier.weight(1f, fill = false).align(Alignment.CenterVertically))
            }
            group.people.forEach { person ->
                key(group.label, person.name) {
                    val interaction = remember { MutableInteractionSource() }
                    Row(
                        modifier = Modifier
                            .heightIn(min = 38.dp)
                            .hoverIfSupported(interaction)
                            .clickable(interactionSource = interaction, indication = null, role = Role.Button) { app.openPerson(person.name, person.imageUrl) },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        person.imageUrl?.let { Face(person.name, it, 32.dp) }
                        Text(person.name, style = playerTextStyle(14, FontWeight.SemiBold), color = animatedHoverTint(interaction, rest = palette.ink))
                    }
                }
            }
        }
    }
}

/** 上下各一条线的一行，放主持、嘉宾。 */
@Composable
internal fun Modifier.peopleFrame(top: Boolean = true, bottom: Boolean = true): Modifier {
    val line = radikoPalette().line
    return this
        .fillMaxWidth()
        .then(if (top) Modifier.drawBehind { drawLine(line, Offset(0f, 0f), Offset(size.width, 0f), 1.dp.toPx()) } else Modifier)
        .then(if (bottom) Modifier.bottomHairline(line) else Modifier)
        .heightIn(min = 52.dp)
        .padding(vertical = 7.dp)
}

/** 播客的主持人和对应的节目；还在问的时候是 null。问过的打开就有。 */
@Composable
internal fun rememberChannelCredits(channel: Channel?): ChannelCredits? {
    val repository = RadikoAppGraph.podcastPeople
    return rememberLoaded(channel?.id, { channel?.let { repository.knownCredits(it.id) } }, { channel?.let { repository.credits(it) } }).value
}

/** 这一集的嘉宾：标题、章节里写着谁，再去要照片。章节还在取（[chapters] 没问完）时是 null。 */
@Composable
internal fun rememberEpisodeGuests(episode: Episode, chapters: Loaded<List<Chapter>>): List<Person>? {
    val repository = RadikoAppGraph.podcastPeople
    val names = remember(episode, chapters.done, chapters.value) { if (chapters.done) guestNames(episode, chapters.value.orEmpty()) else null }
    val found = rememberLoaded(names?.takeIf { it.isNotEmpty() }?.joinToString("|"), { names?.let(repository::knownGuests) }, { names?.let { repository.guests(it) } })
    return if (names?.isEmpty() == true) emptyList() else if (names != null && found.done) found.value.orEmpty() else null
}

/** 「主持」「嘉宾」两栏；常驻的评论员章节里也写成嘉宾，已经在主持里的不再写一遍。 */
@Composable
internal fun creditGroups(hosts: Credits?, guests: List<Person>): List<PeopleGroup> = listOf(
    PeopleGroup(savedStrings().host, hosts?.people.orEmpty(), hosts?.written.orEmpty()),
    PeopleGroup(podcastStrings().guestLabel, guests.filter { guest -> hosts?.people.orEmpty().none { it.name == guest.name } }),
).filterNot { it.isEmpty }

/** 这个播客是哪档广播节目的：横图是广播，方图是播客。点了去节目主页。 */
@Composable
internal fun ProgramLinkRow(program: LinkedProgram, modifier: Modifier = Modifier) {
    val strings = appStrings()
    val palette = radikoPalette()
    val app = LocalAppActions.current
    val ref = program.ref
    val slot = weeklySlot(strings, program.airings.map { it.toProgramEntry() }, ref.toProgramEntry())?.replace(SLOT_END, "")
    Row(
        modifier.fillMaxWidth().quietClick { app.openProgram(ref.toDetailTarget()) }.bottomHairline(palette.line).padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ref.imageUrl?.let { RowArt(it) }
        Column(Modifier.weight(1f)) {
            Text(showTitle(ref.title), style = playerTextStyle(15, FontWeight.SemiBold, 1.4f), color = palette.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                listOfNotNull(podcastStrings().radioShow, StationRegistry.getStation(ref.stationId)?.name ?: ref.stationId, slot).joinToString(" · "),
                style = playerTextStyle(12, lineHeight = 1.5f), color = palette.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        Icon(PlayerIcons.ChevronRight, contentDescription = null, tint = palette.ink2, modifier = Modifier.size(16.dp))
    }
}

private const val SHOWN_PODCASTS = 5

/** 人物主页最下面：他主持的播客（方图，和上面的广播节目分得开），再是做客的那几集，新的在前面。Web 端是 podcast/PersonPodcasts.tsx。 */
@Composable
internal fun PersonPodcastSections(name: String, shows: List<PersonShow>, now: Instant) {
    val repository = RadikoAppGraph.podcastPeople
    val copy = podcastStrings()
    val palette = radikoPalette()
    val actions = LocalAppActions.current.podcasts
    val names = rememberEpisodeNames()
    val found: PersonPodcasts = rememberLoaded(name, { repository.knownPersonPodcasts(name) }, { repository.personPodcasts(name, shows) }).value ?: return
    var allHosted by remember { mutableStateOf(false) }
    var allGuested by remember { mutableStateOf(false) }
    val hosted = if (allHosted) found.hosted else found.hosted.take(SHOWN_PODCASTS)
    val guested = if (allGuested) found.guested else found.guested.take(SHOWN_PODCASTS)
    val sources = guested.mapNotNull(names::source)
    WantTexts(names.translate, names.translate.auto(TranslateKind.Discover), TextFormat.Text, copy.podcast, sources)
    if (hosted.isNotEmpty()) {
        Column(Modifier.fillMaxWidth().appear()) {
            SectionHead(copy.podcast, Modifier.padding(top = 26.dp)) { Text(copy.shows(found.hosted.size), style = playerTextStyle(12), color = palette.ink2) }
            hosted.forEach { channel -> key(channel.id) { ChannelRow(channel, now) { actions.openChannel(it.ref) } } }
            if (found.hosted.size > hosted.size) TextLink(copy.all(found.hosted.size), trailing = PlayerIcons.ChevronRight, size = 13, height = 44.dp, color = palette.ink2) { allHosted = true }
        }
    }
    if (guested.isNotEmpty()) {
        Column(Modifier.fillMaxWidth().appear()) {
            SectionHead(copy.guestSpots, Modifier.padding(top = 26.dp)) {
                Text(copy.episodes(found.guested.size), style = playerTextStyle(12), color = palette.ink2, modifier = Modifier.padding(end = if (sources.isEmpty()) 0.dp else 10.dp))
                if (sources.isNotEmpty()) TranslateButton(names.translate, TranslateKind.Discover)
            }
            guested.forEach { episode -> key(episode.id) { EpisodeResultRow(names, episode, now, open = false, onToggle = null) } }
            if (found.guested.size > guested.size) TextLink(copy.all(found.guested.size), trailing = PlayerIcons.ChevronRight, size = 13, height = 44.dp, color = palette.ink2) { allGuested = true }
        }
    }
}
