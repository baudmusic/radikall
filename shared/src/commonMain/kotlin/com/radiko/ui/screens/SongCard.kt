package com.radiko.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.radiko.i18n.savedStrings
import com.radiko.library.HeardAt
import com.radiko.library.LibraryState
import com.radiko.platform.openAppUrl
import com.radiko.program.broadcastClock
import com.radiko.program.canListenFrom
import com.radiko.songs.SongLink
import com.radiko.songs.SongRef
import com.radiko.station.StationRegistry
import com.radiko.ui.theme.radikoPalette
import com.radiko.ui.viewmodel.RadikoAppGraph
import kotlinx.datetime.Instant

/** 「12/20 周日 14:46」 */
@Composable
internal fun heardWhen(heard: HeardAt): String = "${dayAndClock(heard.at).first} ${broadcastClock(heard.at)}"

internal fun HeardAt.playableAt(now: Instant): Boolean = canListenFrom(startAt, endAt, at, now)

/** 歌曲卡（canvas「② 点一首歌，打开歌曲卡」）：收藏、复制歌名、分享；在哪几期听到过，能回听的从那首歌开始放；去音乐平台听完整版。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SongCard(
    song: SongRef,
    /** 从哪一次播出点进来的；已经收藏的还会列出以前听到的。 */
    heard: HeardAt?,
    wide: Boolean,
    library: LibraryState,
    onShare: (HeardAt) -> Unit,
    onPlay: (HeardAt) -> Unit,
) {
    val copy = savedStrings()
    val palette = radikoPalette()
    val app = LocalAppActions.current
    val haptic = rememberTouchHaptic()
    val clipboard = LocalClipboardManager.current
    val now = rememberNow(30_000L)
    val saved = library.songs.firstOrNull { it.key == song.key }
    val times = (listOfNotNull(heard) + saved?.heard.orEmpty()).distinctBy { it.stationId to it.at }.sortedByDescending { it.at }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        SongArtwork(song, 124.dp, palette.surfaceSunken, corner = 8)
        Column(modifier = Modifier.weight(1f)) {
            Text(song.title, style = playerTextStyle(21, FontWeight.Bold, 1.38f), color = palette.ink)
            if (song.artist.isNotEmpty()) TextLink(song.artist, trailing = PlayerIcons.ChevronRight, height = 32.dp) { app.openPerson(song.artist, null) }
        }
    }
    FlowRow(modifier = Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Pill(if (saved != null) PlayerIcons.HeartFilled else PlayerIcons.Heart, if (saved != null) copy.savedLabel else copy.saveLabel, accent = saved != null, onClick = {
            haptic()
            app.toggleSong(song, heard)
        })
        Pill(PlayerIcons.Copy, copy.copySong, onClick = {
            clipboard.setText(AnnotatedString("${song.title} ${song.artist}".trim()))
            app.say(copy.copied)
        })
        times.firstOrNull { it.playableAt(now) }?.let { time -> Pill(PlayerIcons.Share, copy.share, onClick = { onShare(time) }) }
    }
    if (times.isNotEmpty()) {
        SectionHead(copy.heardTitle, Modifier.padding(top = 26.dp)) { Text(copy.heardHint, style = playerTextStyle(12), color = palette.ink2) }
        times.forEach { time ->
            val playable = time.playableAt(now)
            val at = heardWhen(time)
            Row(
                modifier = Modifier.fillMaxWidth().bottomHairline(palette.line).padding(vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(at, style = playerTextStyle(15, FontWeight.Medium), color = if (playable) palette.ink else palette.ink3)
                    Text(
                        listOf(StationRegistry.getStation(time.stationId)?.name ?: time.stationId, time.programTitle).joinToString(" · "),
                        style = playerTextStyle(12),
                        color = palette.ink2,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 1.dp),
                    )
                }
                if (playable) CircleActionButton(PlayerIcons.Play, copy.playFromSong(at), onClick = { onPlay(time) }, iconSize = 14.dp)
                else Text(copy.replayEnded, style = playerTextStyle(12), color = palette.ink3)
            }
        }
    }
    SectionHead(copy.fullVersion, Modifier.padding(top = 26.dp)) { Text(copy.fullVersionHint, style = playerTextStyle(12), color = palette.ink2) }
    val links = remember { RadikoAppGraph.songLinks }
    LaunchedEffect(song.key) { links.ask(song) }
    val version by links.version.collectAsState()
    remember(song.key, version) { links.linksOf(song, wide) }.forEach { ServiceRow(it) }
}

@Composable
private fun ServiceRow(link: SongLink) {
    val copy = savedStrings()
    val palette = radikoPalette()
    val interaction = remember { MutableInteractionSource() }
    val url = link.url
    val note = when {
        link.finding -> copy.serviceFinding
        url == null -> copy.serviceNone
        link.search -> copy.serviceSearch
        else -> null
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(46.dp)
            .bottomHairline(palette.line)
            .then(
                if (url == null) Modifier
                else Modifier.hoverIfSupported(interaction).clickable(interactionSource = interaction, indication = null, role = Role.Button) { openAppUrl(link.app, url) },
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(link.name, style = playerTextStyle(15), color = if (url == null) palette.ink3 else animatedHoverTint(interaction, rest = palette.ink, hover = palette.info), modifier = Modifier.weight(1f))
        note?.let { Text(it, style = playerTextStyle(13), color = if (url == null) palette.ink3 else palette.ink2) }
        if (url != null) Icon(PlayerIcons.ExternalLink, contentDescription = null, tint = palette.ink3, modifier = Modifier.size(16.dp))
    }
}

/** 一排歌的封面，下面写歌名（和歌手）：点了打开歌曲卡。 */
@Composable
internal fun SongTiles(songs: List<SongRef>, columns: Int, modifier: Modifier = Modifier, showArtist: Boolean = true, badge: (@Composable () -> Unit)? = null, onClick: (Int) -> Unit) {
    val copy = savedStrings()
    val palette = radikoPalette()
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val gap = 10.dp
        val side = (maxWidth - gap * (columns - 1)) / columns
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            songs.withIndex().chunked(columns).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                    row.forEach { (index, song) ->
                        val interaction = remember { MutableInteractionSource() }
                        val scale = animatedPressScale(interaction, hoverScale = 1.02f, pressScale = 0.96f)
                        Column(
                            modifier = Modifier
                                .width(side)
                                .scaled(scale)
                                .hoverIfSupported(interaction)
                                .clickable(interactionSource = interaction, indication = null, role = Role.Button) { onClick(index) }
                                .semantics { contentDescription = copy.openSong(song.title) },
                        ) {
                            Box {
                                SongTileArt(song, corner = 8)
                                badge?.invoke()
                            }
                            Text(song.title, style = playerTextStyle(13, FontWeight.Medium), color = palette.ink, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 7.dp))
                            if (showArtist) Text(song.artist, style = playerTextStyle(12), color = palette.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}
