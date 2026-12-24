package com.radiko.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.radiko.i18n.savedStrings
import com.radiko.library.HeardAt
import com.radiko.program.isSongCoverRef
import com.radiko.program.songOfCoverRef
import com.radiko.songs.SongRef
import com.radiko.station.OnAirSong
import com.radiko.ui.theme.radikoPalette
import com.radiko.ui.viewmodel.RadikoAppGraph

internal val OnAirSong.ref: SongRef get() = SongRef(title, artist, imageUrl, appleId)

/** 固定大小的歌曲封面。 */
@Composable
internal fun SongArtwork(song: SongRef, size: Dp, placeholder: Color, corner: Int = 6) =
    SongCover(song, placeholder, Modifier.size(size).clip(RoundedCornerShape(corner.dp)))

/** 占满一格宽的方形封面。 */
@Composable
internal fun SongTileArt(song: SongRef, corner: Int, modifier: Modifier = Modifier) =
    SongCover(song, radikoPalette().surfaceSunken, modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(corner.dp)))

/**
 * radiko 给了封面就整张显示。没给的先放这首歌自己的彩色色块，停在屏幕上时去 iTunes 找，找到了再淡入盖住；找不到就一直是色块。
 */
@Composable
private fun SongCover(song: SongRef, placeholder: Color, modifier: Modifier) {
    val url = song.imageUrl
    when {
        url != null && isSongCoverRef(url) -> {
            val finder = remember { RadikoAppGraph.songCoverFinder }
            var cover by remember(url) { mutableStateOf(finder.cached(url)) }
            LaunchedEffect(url) { if (cover == null) cover = finder.find(url) }
            val (title, artist) = remember(url) { songOfCoverRef(url) }
            BlockCover(title, artist, cover, modifier)
        }
        url.isNullOrBlank() -> {
            val covers = remember { RadikoAppGraph.songCovers }
            val known = covers.covers.collectAsState()
            val found by remember(song.key) { derivedStateOf { known.value[song.key] } }
            var seen by remember(song.key) { mutableStateOf(false) }
            // 停在屏幕上才去查，划走了还没轮到的就不查了。
            if (found == null && seen) DisposableEffect(song.key) {
                covers.want(song)
                onDispose { covers.leave(song) }
            }
            BlockCover(
                title = song.title,
                artist = song.artist,
                cover = found?.ifEmpty { null },
                modifier = if (found != null) modifier else modifier.onGloballyPositioned { seen = !it.boundsInWindow().isEmpty },
                onError = { covers.forget(song) },
            )
        }
        else -> AsyncImage(model = url, contentDescription = null, contentScale = ContentScale.Crop, modifier = modifier.background(placeholder))
    }
}

@Composable
private fun BlockCover(title: String, artist: String, cover: String?, modifier: Modifier, onError: () -> Unit = {}) {
    Box(modifier) {
        ColorBlockArt(title, artist, Modifier.fillMaxSize())
        cover?.let {
            var loaded by remember(it) { mutableStateOf(false) }
            val alpha by animateFloatAsState(if (loaded) 1f else 0f, RadikoMotion.fade(), label = "cover_in")
            AsyncImage(
                model = it,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                alpha = alpha,
                onSuccess = { loaded = true },
                onError = { onError() },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

/** 收藏一首歌的爱心：描边 ↔ 实心，收藏的那一下弹一下。[ink] 不为 null 时画在彩色舞台上，用舞台的字色。 */
@Composable
internal fun HeartButton(song: SongRef, heard: HeardAt?, modifier: Modifier = Modifier, ink: Color? = null, size: Dp = 40.dp) {
    val copy = savedStrings()
    val palette = radikoPalette()
    val actions = LocalAppActions.current
    val haptic = rememberTouchHaptic()
    val library = remember { RadikoAppGraph.libraryRepository }.state.collectAsState()
    val saved by remember(song.key) { derivedStateOf { library.value.songs.any { it.key == song.key } } }
    val pop by animateFloatAsState(if (saved) 1f else 0.86f, RadikoMotion.pop(), label = "heart_pop")
    val interaction = remember { MutableInteractionSource() }
    val press = animatedPressScale(interaction, hoverScale = 1.08f, pressScale = 0.88f)
    val tint by animateColorAsState(ink ?: if (saved) palette.accent else animatedHoverTint(interaction, rest = palette.ink2), RadikoMotion.color(), label = "heart_tint")
    Box(
        modifier = modifier
            .size(size)
            .scaled(press)
            .hoverIfSupported(interaction)
            .clickable(interactionSource = interaction, indication = null, role = Role.Checkbox) {
                haptic()
                actions.toggleSong(song, heard)
            }
            .semantics {
                contentDescription = copy.saveSong(song.title)
                toggleableState = ToggleableState(saved)
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(if (saved) PlayerIcons.HeartFilled else PlayerIcons.Heart, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp).scaled(if (saved) pop else 1f))
    }
}
