package com.radiko.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.radiko.i18n.appStrings
import com.radiko.i18n.podcastStrings
import com.radiko.podcast.Channel
import com.radiko.podcast.Episode
import com.radiko.podcast.segmentTitle
import com.radiko.program.TIMEFREE_PAST_DAYS
import com.radiko.program.programParagraphs
import com.radiko.subtitles.TranslateKind
import com.radiko.translate.TextFormat
import com.radiko.ui.theme.radikoPalette
import com.radiko.ui.viewmodel.RadikoAppGraph
import kotlinx.datetime.Instant

/** 接在「每一期」下面的先列这么多集，其余的去播客主页看。 */
private const val SHOWN = 5

/** 一行大概这么高：列表还没到时先占着地方，下面的东西不跳。 */
private const val ROW_DP = 72

/** 一档广播节目的播客；还没问到是 [Loaded.done] 为 false。 */
@Composable
internal fun rememberSeasonChannels(seasonId: String?): Loaded<List<Channel>> {
    val repository = RadikoAppGraph.podcastRepository
    return rememberLoaded(seasonId, { seasonId?.let(repository::knownSeasonChannels) }, { seasonId?.let { repository.seasonChannels(it) } })
}

/**
 * 接在「每一期」下面（canvas「① 节目主页」）：回听走满一排小方块，再早的就是播客。
 * 同一期两边都有时只列回听（带歌），播客从最早一期回听之前开始。有哪些集滚到这里才去取。
 * Web 端是 podcast/ProgramPodcasts.tsx。
 */
@Composable
internal fun EarlierAsPodcast(names: EpisodeNames, channel: Channel, /** 最早一期能回听的是哪天（yyyyMMdd）；一期都没有时为 null。 */ before: String?, now: Instant) {
    val copy = podcastStrings()
    val palette = radikoPalette()
    val actions = LocalAppActions.current.podcasts
    var seen by remember { mutableStateOf(false) }
    val episodes = rememberEpisodes(channel.id.takeIf { seen })
    val list = episodes.value.orEmpty()
    val older = remember(list, before) { list.filter { before == null || it.day < before }.take(SHOWN) }
    var open by remember { mutableStateOf<String?>(null) }
    val translate = names.translate
    WantTexts(translate, translate.auto(TranslateKind.Episode), TextFormat.Text, channel.title, older.mapNotNull(names::source))
    Column(Modifier.fillMaxWidth().padding(top = 26.dp)) {
        NearEnd(200.dp) { seen = true }
        Column(Modifier.fillMaxWidth().quietClick { actions.openChannel(channel.ref) }.bottomHairline(palette.line).padding(bottom = 14.dp)) {
            // 走满了的一排：回听到头了。
            Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (before != null) DayBlocks(TIMEFREE_PAST_DAYS + 1)
                Box(Modifier.weight(1f).height(1.dp).background(palette.ink))
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PodcastCover(channel.thumbUrl, 52.dp)
                Column(Modifier.weight(1f)) {
                    Text(if (before != null) copy.earlier else copy.asPodcast, style = playerTextStyle(15, FontWeight.SemiBold, 1.4f), color = palette.ink)
                    Text(copy.noExpiry, style = playerTextStyle(12, lineHeight = 1.5f), color = palette.ink2)
                }
                Text(copy.episodes(channel.episodeCount), style = playerTextStyle(13), color = palette.ink2)
                Icon(PlayerIcons.ChevronRight, contentDescription = null, tint = palette.ink2, modifier = Modifier.size(14.dp))
            }
        }
        if (!episodes.done || !seen) {
            Spacer(Modifier.height((minOf(SHOWN, channel.episodeCount) * ROW_DP).dp))
        } else if (older.isNotEmpty()) {
            Column(Modifier.appear()) {
                older.forEach { episode ->
                    key(episode.id) { EarlierEpisode(names, episode, now, open == episode.id, onToggle = { open = if (open == episode.id) null else episode.id }, onPlay = { actions.play(episode, list, it) }) }
                }
                TextLink(copy.all(channel.episodeCount), trailing = PlayerIcons.ChevronRight, size = 13, height = 44.dp, color = palette.ink2) { actions.openChannel(channel.ref) }
            }
        }
    }
}

/** 和上面回听的一行对齐：日期、标题、▶；多一条线，长短就是这一集的长短，红的是听过的。 */
@Composable
private fun EarlierEpisode(names: EpisodeNames, episode: Episode, now: Instant, open: Boolean, onToggle: () -> Unit, onPlay: (Double?) -> Unit) {
    val palette = radikoPalette()
    val strings = appStrings()
    val memory by RadikoAppGraph.podcastLibrary.state.collectAsState()
    val heard = memory.heard[episode.id]?.fraction ?: 0f
    val current = rememberPodcastNow().episodeId == episode.id
    val name = names.of(episode)
    val chapters = rememberEpisodeChapters(episode.takeIf { open })
    val line: @Composable () -> Unit = {
        Row(Modifier.fillMaxWidth().padding(vertical = 11.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.width(46.dp)) {
                Text("${episode.day.substring(4, 6).toInt()}/${episode.day.substring(6, 8)}", style = playerTextStyle(14, FontWeight.SemiBold, 1.5f), color = palette.ink, maxLines = 1)
                // 隔了大半年的写上年份，占星期的位置。
                Text(if (isLongAgo(episode.day, now)) episode.day.take(4) else dayKeyDate(episode.day)?.let { strings.weekdayShort(it.dayOfWeek) }.orEmpty(), style = playerTextStyle(12, lineHeight = 1.5f), color = palette.ink2, maxLines = 1)
            }
            Column(Modifier.weight(1f).quietClick(onClick = onToggle)) {
                Text(name.text, style = playerTextStyle(14, FontWeight.Medium, 1.5f), color = if (current) palette.accent else palette.ink, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.fadeInOnChange(name.japanese))
                Text(lengthLeft(episode.durationSec, heard), style = playerTextStyle(12, lineHeight = 1.5f), color = palette.ink2)
                LengthLine(episode.durationSec, heard, Modifier.padding(top = 6.dp, bottom = 4.dp), chapters.value.takeIf { open })
            }
            EpisodePlay(episode, name.text) { onPlay(null) }
        }
    }
    Column(Modifier.fillMaxWidth().bottomHairline(palette.line).wantHeadline(episode)) {
        Box(Modifier.episodeMenu(episode, home = false, lift = line)) { line() }
        AnimatedVisibility(
            visible = open && chapters.done,
            enter = expandVertically(tween(320, easing = RadikoMotion.EaseSlide)) + fadeIn(tween(280, delayMillis = 60)),
            exit = shrinkVertically(tween(300, easing = RadikoMotion.EaseSlide)) + fadeOut(tween(160)),
        ) { EpisodeParts(names.translate, episode, chapters.value.orEmpty(), Modifier.padding(start = 58.dp, bottom = 8.dp)) { onPlay(it) } }
    }
}

private const val SHOWN_CHANNELS = 6

/** 名字和节目不一样的播客：节目里剪出来的一个个环节（canvas「② 一档拆成五个播客」）。[title] 是节目名。 */
@Composable
internal fun SegmentPodcasts(translate: Translate, title: String, channels: List<Channel>, now: Instant) {
    val copy = podcastStrings()
    val palette = radikoPalette()
    val actions = LocalAppActions.current.podcasts
    var all by remember { mutableStateOf(false) }
    val shown = if (all) channels else channels.take(SHOWN_CHANNELS)
    val auto = translate.auto(TranslateKind.Episode)
    val abouts = remember(channels) { channels.associate { it.id to firstLines(programParagraphs(it.description), 24).take(2) } }
    WantTexts(translate, auto, TextFormat.Text, title, shown.flatMap { abouts[it.id].orEmpty() })
    Column(Modifier.fillMaxWidth().padding(top = 26.dp)) {
        SectionHead(copy.podcast) { Text(if (channels.size > 1) copy.segments else copy.segment, style = playerTextStyle(12), color = palette.ink2) }
        shown.forEach { channel ->
            key(channel.id) {
                val lines = abouts[channel.id].orEmpty()
                val translated = translatedLines(translate, auto, lines)
                val line: @Composable () -> Unit = {
                    Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        PodcastCover(channel.thumbUrl, 64.dp)
                        Column(Modifier.weight(1f)) {
                            Text(segmentTitle(channel.title, title), style = playerTextStyle(15, FontWeight.SemiBold, 1.4f), color = palette.ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            val about = (translated ?: lines).joinToString(" ")
                            if (about.isNotEmpty()) Text(about, style = playerTextStyle(13, lineHeight = 1.54f), color = palette.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.fadeInOnChange(translated != null))
                            Text(channelFacts(copy, channel, now), style = playerTextStyle(12, lineHeight = 1.5f), color = palette.ink2, maxLines = 1)
                        }
                        Icon(PlayerIcons.ChevronRight, contentDescription = null, tint = palette.ink2, modifier = Modifier.size(16.dp))
                    }
                }
                Box(Modifier.fillMaxWidth().bottomHairline(palette.line).channelMenu(channel.ref, lift = line).quietClick { actions.openChannel(channel.ref) }) { line() }
            }
        }
        if (channels.size > SHOWN_CHANNELS && !all) TextLink(copy.all(channels.size), trailing = PlayerIcons.ChevronRight, size = 13, height = 44.dp, color = palette.ink2) { all = true }
    }
}
