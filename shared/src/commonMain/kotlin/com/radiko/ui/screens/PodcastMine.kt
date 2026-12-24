package com.radiko.ui.screens

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.radiko.i18n.podcastStrings
import com.radiko.i18n.savedStrings
import com.radiko.library.LibraryState
import com.radiko.podcast.Episode
import com.radiko.podcast.HeardEpisode
import com.radiko.podcast.LaterEntry
import com.radiko.podcast.NewEpisode
import com.radiko.podcast.SavedPodcast
import com.radiko.podcast.newEpisodes
import com.radiko.subtitles.TranslateKind
import com.radiko.translate.TextFormat
import com.radiko.ui.theme.radikoPalette
import com.radiko.ui.viewmodel.RadikoAppGraph
import kotlinx.coroutines.launch
import kotlinx.datetime.Instant

/** 「我的」里播客的那几块编辑时要做的事（canvas「① 我的：和广播放在一起」）；能撤销。 */
internal class PodcastMineActions(
    val onForget: (HeardEpisode) -> Unit,
    /** 更新里的一集不想听：划掉，等下一集。 */
    val onDismiss: (SavedPodcast, Episode) -> Unit,
    val onRemoveSaved: (SavedPodcast) -> Unit,
)

/** 听到一半的一集：方图，线的长短是这一集的长短，红的是听过的。 */
@Composable
internal fun HeardRow(item: HeardEpisode, editing: Boolean, onForget: () -> Unit, modifier: Modifier = Modifier) {
    val copy = podcastStrings()
    val palette = radikoPalette()
    val actions = LocalAppActions.current.podcasts
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val current = rememberPodcastNow().episodeId == item.id
    Row(modifier.fillMaxWidth().bottomHairline(palette.line).padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            Modifier.weight(1f).quietClick(enabled = !editing) { if (current) RadikoAppGraph.podcastPlayer.toggle() else scope.launch { actions.resume(item) } },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            PodcastCover(item.imageUrl, 52.dp)
            Column(Modifier.weight(1f)) {
                Text(item.title, style = playerTextStyle(15, FontWeight.SemiBold), color = palette.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                NameAndFacts(item.channelTitle, copy.left(wholeMinutes(item.duration - item.at)), Modifier.padding(top = 2.dp))
                LengthLine(item.duration, item.fraction, Modifier.padding(top = 7.dp))
            }
        }
        if (editing) CircleActionButton(PlayerIcons.Close, "${copy.forget} ${item.title}", onClick = onForget, tint = palette.ink3, iconSize = 13.dp)
        else AskingPlay(current, copy.play(item.title)) { actions.resume(item) }
    }
}

/** 收藏的播客里新的那几集。没有新的时整块不出现。 */
@Composable
internal fun PodcastUpdates(list: List<NewEpisode>, limit: Int, now: Instant, editing: Boolean, onDismiss: (SavedPodcast, Episode) -> Unit) {
    val copy = podcastStrings()
    val palette = radikoPalette()
    val actions = LocalAppActions.current.podcasts
    val names = rememberEpisodeNames()
    var all by remember { mutableStateOf(false) }
    val shown = if (all) list else list.take(limit)
    val sources = shown.mapNotNull { names.source(it.episode) }
    WantTexts(names.translate, names.translate.auto(TranslateKind.Episode), TextFormat.Text, copy.podcast, sources)
    Column(Modifier.fillMaxWidth().padding(top = 26.dp).appear()) {
        SectionHead(copy.updates) {
            Text(copy.unheard(list.size), style = playerTextStyle(12), color = palette.ink2, modifier = Modifier.padding(end = 10.dp))
            if (sources.isNotEmpty()) TranslateButton(names.translate, TranslateKind.Episode)
        }
        MotionColumn(shown.map { new ->
            val episode = new.episode
            key(episode.id) {
                MotionRow(episode.id) {
                    val name = names.of(episode)
                    Row(Modifier.fillMaxWidth().bottomHairline(palette.line).wantHeadline(episode).padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(Modifier.weight(1f).quietClick(enabled = !editing) { actions.openChannel(new.podcast.ref) }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            PodcastCover(episode.thumbUrl, 56.dp)
                            Column(Modifier.weight(1f)) {
                                Text(name.text, style = playerTextStyle(15, FontWeight.SemiBold, 1.4f), color = palette.ink, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.fadeInOnChange(name.japanese))
                                NameAndFacts(new.podcast.title, "${relativeDay(copy, episode.day, now)} · ${copy.minutes(wholeMinutes(episode.durationSec))}")
                                LengthLine(episode.durationSec, 0f, Modifier.padding(top = 7.dp))
                            }
                        }
                        if (editing) CircleActionButton(PlayerIcons.Close, "${copy.dismissNew} ${name.text}", onClick = { onDismiss(new.podcast, episode) }, tint = palette.ink3, iconSize = 13.dp)
                        else EpisodePlay(episode, name.text) { actions.play(episode, null, null) }
                    }
                }
            }
        })
        if (list.size > limit) TextLink(if (all) copy.fewer else copy.all(list.size), trailing = PlayerIcons.ChevronRight.takeIf { !all }, size = 13, height = 44.dp, color = palette.ink2) { all = !all }
    }
}

/** 收藏的播客：一排方图，有新的一集时名字前面一个红点。 */
@Composable
internal fun SavedPodcasts(saved: List<SavedPodcast>, limit: Int, editing: Boolean, top: Int, onRemove: (SavedPodcast) -> Unit) {
    val copy = podcastStrings()
    val memory by RadikoAppGraph.podcastLibrary.state.collectAsState()
    val fresh = remember(memory) { memory.newEpisodes().map { it.podcast.id }.toSet() }
    var all by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(top = top.dp)) {
        SectionHead(copy.savedTitle) {
            if (saved.size > limit) TextLink(if (all) copy.fewer else copy.all(saved.size), trailing = PlayerIcons.ChevronRight.takeIf { !all }, size = 13, height = 24.dp) { all = !all }
        }
        Column(Modifier.padding(top = 14.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            (if (all || editing) saved else saved.take(limit)).chunked(COLUMNS).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { podcast -> key(podcast.id) { SavedTile(podcast, podcast.id in fresh, editing, Modifier.weight(1f)) { onRemove(podcast) } } }
                    repeat(COLUMNS - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

private const val COLUMNS = 4

@Composable
private fun SavedTile(podcast: SavedPodcast, fresh: Boolean, editing: Boolean, modifier: Modifier, onRemove: () -> Unit) {
    val palette = radikoPalette()
    val actions = LocalAppActions.current.podcasts
    val shape = RoundedCornerShape(8.dp)
    val tile: @Composable () -> Unit = {
        Column(Modifier.fillMaxWidth()) {
            Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(shape).border(1.dp, palette.line, shape)) {
                podcast.imageUrl?.let { AsyncImage(it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
                if (editing) RemoveBadge(Modifier.padding(6.dp))
            }
            Text(
                buildAnnotatedString {
                    if (fresh) withStyle(SpanStyle(color = palette.accent)) { append("● ") }
                    append(podcast.title)
                },
                style = playerTextStyle(12, FontWeight.Medium, 1.42f), color = palette.ink, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 7.dp),
            )
        }
    }
    Box(modifier.channelMenu(podcast.ref, enabled = !editing, lift = tile).quietClick { if (editing) onRemove() else actions.openChannel(podcast.ref) }) { tile() }
}

/** 稍后听里的一项：回听是长方形的图和到期的方块，播客是方图，写「不会过期」。[bare]：在「接下来」里，没有分隔线和按钮。 */
@Composable
internal fun LaterEntryRow(entry: LaterEntry, library: LibraryState, now: Instant, editing: Boolean, onPlay: () -> Unit, onOpen: () -> Unit, onRemove: () -> Unit, modifier: Modifier = Modifier, bare: Boolean = false) {
    if (entry is LaterEntry.Radio) {
        LaterRow(entry.item, library, now, editing, onPlay, onOpen, onRemove, modifier, bare)
        return
    }
    val episode = (entry as LaterEntry.Podcast).episode
    val copy = podcastStrings()
    val palette = radikoPalette()
    val names = rememberEpisodeNames()
    val memory by RadikoAppGraph.podcastLibrary.state.collectAsState()
    val heard = memory.heard[episode.id]?.fraction ?: 0f
    WantTexts(names.translate, names.translate.auto(TranslateKind.Episode), TextFormat.Text, episode.channelTitle, listOfNotNull(names.source(episode)))
    val name = names.of(episode)
    Row(
        modifier.fillMaxWidth().then(if (bare) Modifier else Modifier.bottomHairline(palette.line)).wantHeadline(episode).padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(Modifier.weight(1f).quietClick(enabled = !editing, onClick = onOpen), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            PodcastCover(episode.thumbUrl, 56.dp)
            Column(Modifier.weight(1f)) {
                Text(name.text, style = playerTextStyle(15, FontWeight.SemiBold, 1.4f), color = palette.ink, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.fadeInOnChange(name.japanese))
                Text(episode.channelTitle, style = playerTextStyle(12, lineHeight = 1.5f), color = palette.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${if (heard >= 1f) copy.minutes(wholeMinutes(episode.durationSec)) else lengthLeft(episode.durationSec, heard)} · ${copy.neverExpires}", style = playerTextStyle(12, lineHeight = 1.5f), color = palette.ink2, maxLines = 1)
            }
        }
        when {
            bare -> Unit
            editing -> CircleActionButton(PlayerIcons.Close, savedStrings().laterRemove, onClick = onRemove, tint = palette.ink3, iconSize = 13.dp)
            else -> EpisodePlay(episode, name.text, onPlay)
        }
    }
}
