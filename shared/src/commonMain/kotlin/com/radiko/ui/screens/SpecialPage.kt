package com.radiko.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.radiko.i18n.appStrings
import com.radiko.i18n.posterStrings
import com.radiko.people.Person
import com.radiko.people.showTitle
import com.radiko.podcast.Channel
import com.radiko.posters.Poster
import com.radiko.posters.Special
import com.radiko.posters.SpecialItem
import com.radiko.posters.SpecialSection
import com.radiko.posters.SpecialShow
import com.radiko.program.ProgramStatus
import com.radiko.program.programStatus
import com.radiko.search.PopularProgram
import com.radiko.station.StationRegistry
import com.radiko.subtitles.TranslateKind
import com.radiko.text.nfkc
import com.radiko.translate.TextFormat
import com.radiko.ui.theme.radikoPalette
import com.radiko.ui.viewmodel.RadikoAppGraph
import kotlinx.coroutines.CancellationException
import kotlinx.datetime.Instant

/** 标题、介绍合成一条去翻，和话题的写法一样。 */
private fun pair(title: String, more: String) = "$title｜${more.ifEmpty { "-" }}"

/** 取一样东西的结果：还在取、取到了（可能没有）、出错。 */
private sealed interface Fetched<out T> {
    data object Waiting : Fetched<Nothing>
    data object Failed : Fetched<Nothing>
    class Here<T>(val value: T) : Fetched<T>
}

/** 手上有就直接用；没有时、[wanted] 以后才取。 */
@Composable
private fun <T> rememberLoaded(key: Any, wanted: Boolean, known: () -> T?, attempt: Int = 0, load: suspend () -> T): Fetched<T> {
    var state by remember(key) { mutableStateOf<Fetched<T>>(known()?.let { Fetched.Here(it) } ?: Fetched.Waiting) }
    LaunchedEffect(key, wanted, attempt) {
        if (!wanted || state is Fetched.Here) return@LaunchedEffect
        state = Fetched.Waiting
        state = try {
            Fetched.Here(load())
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            Fetched.Failed
        }
    }
    return state
}

/**
 * 一个特集：顶上是海报，下面按官方分的小节列节目、播客和人。长方形的图是广播，正方形的是播客。
 * 每个节目滑到跟前才去问最近的一期：▶ 直接放，点名字进节目主页。Web 端是 posters/SpecialPage.tsx。
 */
@Composable
internal fun ColumnScope.SpecialPage(poster: Poster, areaId: String, now: Instant, onReplay: (PopularProgram) -> Unit) {
    val palette = radikoPalette()
    val copy = posterStrings()
    val repository = remember { RadikoAppGraph.posterRepository }
    var attempt by remember { mutableIntStateOf(0) }
    val loaded = rememberLoaded<Special?>(poster.target, true, { repository.knownSpecial(poster.target) }, attempt) { repository.special(poster.target) }
    val special = (loaded as? Fetched.Here)?.value
    val translate = rememberTranslate()
    val auto = translate.auto(TranslateKind.Discover)
    WantTexts(translate, auto, TextFormat.Part, "", remember(special) { special?.let { listOf(pair(it.title, it.description)) + it.sections.map { section -> pair(section.title, section.description) } }.orEmpty() })
    WantTexts(translate, auto, TextFormat.Part, special?.title.orEmpty(), remember(special) {
        special?.sections.orEmpty().flatMap { it.items }.map { (it as? SpecialItem.Show)?.note ?: (it as? SpecialItem.Podcast)?.note.orEmpty() }.filter { it.isNotEmpty() }.distinct().map { pair(it, "") }
    })
    fun words(title: String, more: String): Pair<String, String> {
        val text = if (auto) chapterText(translate.text(TextFormat.Part, pair(title, more))) else null
        return if (text == null) title to more else text.title to (if (more.isEmpty()) "" else text.summary.ifEmpty { more })
    }

    Box(Modifier.fillMaxWidth().aspectRatio(POSTER_RATIO).clip(RoundedCornerShape(10.dp)).border(1.dp, palette.line, RoundedCornerShape(10.dp))) {
        AsyncImage(poster.imageUrl, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
    }
    Row(Modifier.padding(top = 16.dp), verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        val (title, more) = words(special?.title ?: poster.name, special?.description.orEmpty())
        Column(Modifier.weight(1f).fadeInOnChange(title)) {
            Text(title, style = playerTextStyle(20, FontWeight.Bold, 1.45f), color = palette.ink)
            if (more.isNotEmpty()) Text(more, style = playerTextStyle(13, lineHeight = 21f / 13), color = palette.ink2, modifier = Modifier.padding(top = 6.dp))
        }
        TranslateButton(translate, TranslateKind.Discover)
    }
    if (loaded is Fetched.Failed || (loaded is Fetched.Here && special == null)) {
        Column(Modifier.fillMaxWidth().padding(vertical = 40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(if (loaded is Fetched.Failed) copy.failed else copy.missing, style = playerTextStyle(14), color = palette.ink2)
            if (loaded is Fetched.Failed) TextLink(copy.retry, height = 44.dp) { attempt += 1 }
        }
    }
    val arrived = rememberArrived(special != null)
    special?.sections?.takeIf { arrived }?.forEach { section ->
        AnimatedVisibility(remember { androidx.compose.animation.core.MutableTransitionState(false).apply { targetState = true } }, enter = fadeIn(tween(280))) {
            Column(Modifier.padding(top = 28.dp)) {
                val (title, more) = words(section.title, section.description)
                SectionHead(title)
                if (more.isNotEmpty()) Text(more, style = playerTextStyle(13, lineHeight = 21f / 13), color = palette.ink2, modifier = Modifier.padding(top = 10.dp).fadeInOnChange(more))
                Items(section, areaId, now, { words(it, "").first }, onReplay)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Items(section: SpecialSection, areaId: String, now: Instant, note: (String) -> String, onReplay: (PopularProgram) -> Unit) {
    section.items.forEach { item ->
        when (item) {
            is SpecialItem.Show -> ShowItem("show:${item.id}|$areaId", item.note, now, note, onReplay, { RadikoAppGraph.posterRepository.knownShow(item.id, areaId) }) { RadikoAppGraph.posterRepository.show(item.id, areaId) }
            is SpecialItem.Airing -> ShowItem("airing:${item.id}", "", now, note, onReplay, { RadikoAppGraph.posterRepository.knownAiring(item.id) }) { RadikoAppGraph.posterRepository.airing(item.id) }
            is SpecialItem.Podcast -> PodcastItem(item, now, note)
            is SpecialItem.Person -> Unit
        }
    }
    val people = section.items.filterIsInstance<SpecialItem.Person>()
    if (people.isNotEmpty()) FlowRow(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) { people.forEach { PersonItem(it) } }
}

/** 离屏幕底边还有 300dp 以内时算滑到跟前，之后一直算。 */
@Composable
private fun rememberSeen(): Pair<Boolean, Modifier> {
    var seen by remember { mutableStateOf(false) }
    val ahead = with(LocalDensity.current) { 300.dp.toPx() }
    return seen to if (seen) Modifier else Modifier.onGloballyPositioned { if (it.positionInRoot().y < it.findRootCoordinates().size.height + ahead) seen = true }
}

@Composable
private fun Note(note: String, words: (String) -> String) {
    if (note.isEmpty()) return
    val text = words(note)
    Text(text, style = playerTextStyle(13, lineHeight = 21f / 13), color = radikoPalette().ink2, modifier = Modifier.padding(bottom = 12.dp).fadeInOnChange(text))
}

@Composable
private fun ShowItem(key: String, note: String, now: Instant, words: (String) -> String, onReplay: (PopularProgram) -> Unit, known: () -> SpecialShow?, load: suspend () -> SpecialShow?) {
    val palette = radikoPalette()
    val app = LocalAppActions.current
    val (seen, watch) = rememberSeen()
    val loaded = rememberLoaded(key, seen, known, load = load)
    // 找不到了的（停播、编号作废）不占地方。
    if (loaded is Fetched.Failed || (loaded is Fetched.Here && loaded.value == null)) return
    val show = (loaded as? Fetched.Here)?.value
    // 还没问到的先占着差不多的高度，下面的不会跳。
    Column(watch.fillMaxWidth().heightIn(min = 75.dp).bottomHairline(palette.line)) {
        if (show == null) return@Column
        val program = show.program
        val title = showTitle(show.title)
        val status = program?.let { programStatus(it.startAt, it.endAt, now, show.timefreeAvailable) }
        val station = program?.let { StationRegistry.getStation(it.stationId)?.name ?: it.stationId }
        ShowRow(
            title = title,
            performer = program?.performer?.takeUnless { it.nfkc() in title }.orEmpty(),
            meta = if (program == null) posterStrings().resting else "$station · ${dayAndClock(program.startAt).first}${if (status == ProgramStatus.OnAir) " · ${appStrings().onAirNow}" else ""}",
            imageUrl = show.imageUrl,
            program = program,
            replayable = status == ProgramStatus.Replayable,
            onReplay = onReplay,
            onOpen = { app.openProgram(it.detailTarget()) },
            modifier = Modifier.fadeInOnChange(key),
        )
        Note(note, words)
    }
}

@Composable
private fun PodcastItem(item: SpecialItem.Podcast, now: Instant, words: (String) -> String) {
    val palette = radikoPalette()
    val app = LocalAppActions.current
    val repository = remember { RadikoAppGraph.podcastRepository }
    val (seen, watch) = rememberSeen()
    val loaded = rememberLoaded<Channel?>(item.id, seen, { repository.knownChannel(item.id) }) { repository.channel(item.id) }
    if (loaded is Fetched.Failed || (loaded is Fetched.Here && loaded.value == null)) return
    val channel = (loaded as? Fetched.Here)?.value
    Column(watch.fillMaxWidth().heightIn(min = 75.dp).then(if (item.note.isEmpty() && channel != null) Modifier else Modifier.bottomHairline(palette.line))) {
        if (channel == null) return@Column
        ChannelRow(channel, now, onOpen = { app.podcasts.openChannel(it.ref) })
        if (item.note.isNotEmpty()) Box(Modifier.padding(top = 8.dp)) { Note(item.note, words) }
    }
}

@Composable
private fun PersonItem(item: SpecialItem.Person) {
    val palette = radikoPalette()
    val app = LocalAppActions.current
    val (seen, watch) = rememberSeen()
    val loaded = rememberLoaded<Person?>(item.id, seen, { null }) { RadikoAppGraph.peopleRepository.person(item.id) }
    if (loaded is Fetched.Failed || (loaded is Fetched.Here && loaded.value == null)) return
    val person = (loaded as? Fetched.Here)?.value
    val image = item.imageUrl ?: person?.imageUrl
    Column(watch.width(84.dp).quietClick(enabled = person != null) { person?.let { app.openPerson(it.name, image) } }, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (person == null) Box(Modifier.size(56.dp)) else Face(person.name, image, 56.dp)
        Text(person?.name ?: "\u00a0", style = playerTextStyle(12, lineHeight = 1.5f), color = palette.ink, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
    }
}
