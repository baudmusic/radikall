package com.radiko.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.radiko.content.Chapter
import com.radiko.i18n.appStrings
import com.radiko.i18n.podcastStrings
import com.radiko.i18n.savedStrings
import com.radiko.podcast.Channel
import com.radiko.podcast.ChannelRef
import com.radiko.podcast.Episode
import com.radiko.podcast.HeardEpisode
import com.radiko.subtitles.TranslateKind
import com.radiko.translate.TextFormat
import com.radiko.ui.theme.radikoPalette
import com.radiko.ui.viewmodel.RadikoAppGraph
import kotlinx.coroutines.launch
import kotlinx.datetime.Instant

/** 播客在各个页面里都用得到、由主页来做的事：打开、放、收藏、稍后听、分享。做完底下有一条能撤销的提示。 */
internal class PodcastActions(
    val openChannel: (ChannelRef) -> Unit = {},
    /** 放最新的一集：要先问是哪一集，等的时候按钮上转一圈。 */
    val playLatest: suspend (ChannelRef) -> Unit = {},
    /** 放这一集；[list] 是手上有的前后的集，没有时放起来以后再去取。 */
    val play: (episode: Episode, list: List<Episode>?, at: Double?) -> Unit = { _, _, _ -> },
    /** 接着听记着的一集：要先问一次音频在哪。 */
    val resume: suspend (HeardEpisode) -> Unit = {},
    val toggleSaved: (ChannelRef) -> Unit = {},
    val setAlerts: (ChannelRef, Boolean) -> Unit = { _, _ -> },
    val toggleLater: (Episode) -> Unit = {},
    val shareChannel: (id: String) -> Unit = {},
    val shareEpisode: (id: String, seconds: Double) -> Unit = { _, _ -> },
)

/** 正在放的那一集上是暂停，别的是播放。 */
@Composable
internal fun EpisodePlay(episode: Episode, name: String, onPlay: () -> Unit) {
    val copy = podcastStrings()
    val haptic = rememberTouchHaptic()
    val now = rememberPodcastNow()
    val current = now.episodeId == episode.id
    val busy = current && now.busy
    CircleActionButton(if (busy) PlayerIcons.Pause else PlayerIcons.Play, if (busy) copy.pause else copy.play(name), iconSize = 14.dp, onClick = {
        haptic()
        if (current) RadikoAppGraph.podcastPlayer.toggle() else onPlay()
    })
}

/** 点了要先问一次才能放的：等的时候按钮上转一圈。[current]：正在放（或者停着）的就是它。 */
@Composable
internal fun AskingPlay(current: Boolean, label: String, ask: suspend () -> Unit) {
    val palette = radikoPalette()
    val scope = rememberCoroutineScope()
    val haptic = rememberTouchHaptic()
    var asking by remember { mutableStateOf(false) }
    val busy = current && rememberPodcastNow().busy
    if (asking) {
        Box(Modifier.size(36.dp).border(1.dp, palette.lineStrong, CircleShape), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = palette.ink, trackColor = palette.lineStrong, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
        }
        return
    }
    CircleActionButton(if (busy) PlayerIcons.Pause else PlayerIcons.Play, if (busy) podcastStrings().pause else label, iconSize = 14.dp, onClick = {
        haptic()
        if (current) {
            RadikoAppGraph.podcastPlayer.toggle()
        } else {
            asking = true
            scope.launch {
                try {
                    ask()
                } finally {
                    asking = false
                }
            }
        }
    })
}

/** 长按（电脑上右键）一个播客：最新一集、收藏、提醒、分享。 */
@Composable
internal fun Modifier.channelMenu(channel: ChannelRef, enabled: Boolean = true, lift: @Composable () -> Unit): Modifier {
    val actions = LocalAppActions.current.podcasts
    val copy = podcastStrings()
    val strings = appStrings()
    val scope = rememberCoroutineScope()
    return rowMenu(enabled = enabled, lift = lift, menu = {
        val saved = RadikoAppGraph.podcastLibrary.state.value.savedOf(channel.id)
        listOf(
            RowMenuItem(PlayerIcons.Play, copy.latestEpisode) { scope.launch { actions.playLatest(channel) } },
            RowMenuItem(if (saved != null) PlayerIcons.StarFilled else PlayerIcons.Star, if (saved != null) strings.removeFromFavorites else strings.favoriteAction) { actions.toggleSaved(channel) },
            RowMenuItem(if (saved?.alerts == true) PlayerIcons.BellFilled else PlayerIcons.Bell, copy.alerts, note = copy.on.takeIf { saved?.alerts == true }) { actions.setAlerts(channel, saved?.alerts != true) },
            RowMenuItem(PlayerIcons.Share, copy.share) { actions.shareChannel(channel.id) },
        )
    })
}

/** 长按一集：从头听、稍后听、分享；[home] 时再加去播客主页。 */
@Composable
internal fun Modifier.episodeMenu(episode: Episode, home: Boolean, enabled: Boolean = true, lift: @Composable () -> Unit): Modifier {
    val actions = LocalAppActions.current.podcasts
    val copy = podcastStrings()
    val saved = savedStrings()
    return rowMenu(enabled = enabled, lift = lift, menu = {
        val added = RadikoAppGraph.podcastLibrary.state.value.isLater(episode.id)
        listOfNotNull(
            RowMenuItem(PlayerIcons.Play, saved.playFromStart) { actions.play(episode, null, 0.0) },
            RowMenuItem(if (added) PlayerIcons.LaterAdded else PlayerIcons.Later, if (added) saved.laterRemove else copy.laterEpisode) { actions.toggleLater(episode) },
            RowMenuItem(PlayerIcons.Share, copy.share) { actions.shareEpisode(episode.id, 0.0) },
            RowMenuItem(PlayerIcons.ChevronRight, copy.podcastHome) { actions.openChannel(episode.channel) }.takeIf { home },
        )
    })
}

/** 展开的一集下面的「稍后听」。 */
@Composable
internal fun LaterToggle(episode: Episode, modifier: Modifier = Modifier) {
    val copy = savedStrings()
    val actions = LocalAppActions.current.podcasts
    val state by RadikoAppGraph.podcastLibrary.state.collectAsState()
    val on = state.isLater(episode.id)
    TextLink(if (on) copy.laterAdded else copy.laterAdd, icon = if (on) PlayerIcons.LaterAdded else PlayerIcons.Later, size = 13, height = 44.dp, modifier = modifier) { actions.toggleLater(episode) }
}

/** 「台名 · 事实」一行：地方不够时截的是前面的名字，后面的一直看得见。 */
@Composable
internal fun NameAndFacts(name: String, facts: String, modifier: Modifier = Modifier) {
    val ink2 = radikoPalette().ink2
    Row(modifier) {
        if (name.isNotEmpty()) Text(name, style = playerTextStyle(12, lineHeight = 1.5f), color = ink2, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        if (facts.isNotEmpty()) Text(if (name.isEmpty()) facts else " · $facts", style = playerTextStyle(12, lineHeight = 1.5f), color = ink2, maxLines = 1)
    }
}

@Composable
private fun Rank(rank: Int) {
    val palette = radikoPalette()
    Text(rank.toString(), style = playerTextStyle(17, FontWeight.SemiBold), color = if (rank <= 3) palette.accent else palette.ink2, maxLines = 1, modifier = Modifier.width(if (rank > 99) 32.dp else 24.dp))
}

/** 一个播客：方图、名字、哪个台多少集，▶ 放最新的一集。榜单里前面有名次。[selected]：桌面上右边正看着的那一个。 */
@Composable
internal fun ChannelRow(channel: Channel, now: Instant, modifier: Modifier = Modifier, rank: Int? = null, selected: Boolean = false, onOpen: (Channel) -> Unit) {
    val copy = podcastStrings()
    val palette = radikoPalette()
    val actions = LocalAppActions.current.podcasts
    val current = rememberPodcastNow().channelId == channel.id
    val line: @Composable () -> Unit = {
        Row(modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            rank?.let { Rank(it) }
            Row(modifier = Modifier.weight(1f).quietClick { onOpen(channel) }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PodcastCover(channel.thumbUrl, 56.dp)
                Column(Modifier.weight(1f)) {
                    Text(channel.title, style = playerTextStyle(15, FontWeight.SemiBold, 1.4f), color = if (selected) palette.accent else palette.ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    NameAndFacts(channel.stationName, channelFacts(copy, channel, now))
                }
            }
            AskingPlay(current, copy.playLatest(channel.title)) { actions.playLatest(channel.ref) }
        }
    }
    Box(modifier.fillMaxWidth().bottomHairline(palette.line).channelMenu(channel.ref, lift = line)) { line() }
}

/** 单集榜、搜索结果里的一集：点开是三段看点（榜单里跟着来的，不另外取），点哪段从哪段听。[onToggle] 为 null：没有看点可展开，点了直接放。 */
@Composable
internal fun EpisodeResultRow(names: EpisodeNames, episode: Episode, now: Instant, open: Boolean, onToggle: (() -> Unit)?, modifier: Modifier = Modifier, rank: Int? = null) {
    val copy = podcastStrings()
    val strings = appStrings()
    val palette = radikoPalette()
    val actions = LocalAppActions.current.podcasts
    val translate = names.translate
    val auto = translate.auto(TranslateKind.Discover)
    val name = names.of(episode, kind = TranslateKind.Discover)
    val parts = remember(episode.id) { RadikoAppGraph.podcastRepository.knownParts(episode.id).orEmpty().take(3) }
    val sources = remember(parts) { parts.filter { it.needsTranslation }.map { it.source } }
    WantTexts(translate, auto && open, TextFormat.Part, episode.channelTitle, sources)
    val line: @Composable () -> Unit = {
        Row(modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            rank?.let { Rank(it) }
            Row(
                modifier = Modifier.weight(1f).quietClick { if (onToggle != null) onToggle() else actions.play(episode, null, null) },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                PodcastCover(episode.thumbUrl, 56.dp)
                Column(Modifier.weight(1f)) {
                    Text(name.text, style = playerTextStyle(15, FontWeight.SemiBold, 1.4f), color = palette.ink, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.fadeInOnChange(name.japanese))
                    NameAndFacts(episode.channelTitle, "${relativeDay(copy, episode.day, now)} · ${copy.minutes(wholeMinutes(episode.durationSec))}")
                }
            }
            EpisodePlay(episode, name.text) { actions.play(episode, null, null) }
        }
    }
    Column(modifier.fillMaxWidth().bottomHairline(palette.line)) {
        Box(Modifier.episodeMenu(episode, home = true, lift = line)) { line() }
        AnimatedVisibility(
            visible = open && parts.isNotEmpty(),
            enter = expandVertically(tween(320, easing = RadikoMotion.EaseSlide)) + fadeIn(tween(280, delayMillis = 60)),
            exit = shrinkVertically(tween(300, easing = RadikoMotion.EaseSlide)) + fadeOut(tween(160)),
        ) {
            Column(Modifier.padding(start = 34.dp, bottom = 10.dp)) {
                parts.forEach { part ->
                    val text = if (auto && part.needsTranslation) chapterText(translate.text(TextFormat.Part, part.source)) else null
                    val title = chapterTitle(strings, part, text)
                    PartButton(part, part.guest?.let { "${copy.guest(it)} · $title" } ?: title, text != null) { actions.play(episode, null, part.start / 1000.0) }
                }
                LaterToggle(episode)
            }
        }
    }
}

/** 「13:44 音楽に惹かれた原点」：点了从那里听。 */
@Composable
internal fun PartButton(part: Chapter, title: String, translated: Boolean, onClick: () -> Unit) {
    val palette = radikoPalette()
    val haptic = rememberTouchHaptic()
    val time = elapsed(part.start / 1000.0)
    val label = podcastStrings().playFrom(time)
    val interaction = remember { MutableInteractionSource() }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 38.dp)
            .hoverIfSupported(interaction)
            .clickable(interactionSource = interaction, indication = null, role = Role.Button) {
                haptic()
                onClick()
            }
            .semantics { contentDescription = label }
            .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(time, style = playerTextStyle(13, FontWeight.Medium, 1.54f), color = palette.info, modifier = Modifier.widthIn(min = 38.dp))
        Text(title, style = playerTextStyle(13, lineHeight = 1.54f), color = animatedHoverTint(interaction, rest = palette.ink), maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).fadeInOnChange(translated))
    }
}
