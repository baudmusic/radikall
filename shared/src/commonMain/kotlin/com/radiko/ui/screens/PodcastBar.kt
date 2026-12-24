package com.radiko.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.radiko.i18n.podcastStrings
import com.radiko.podcast.Episode
import com.radiko.ui.theme.radikoPalette
import com.radiko.ui.viewmodel.RadikoAppGraph

/** 底部播放条的播客版：墨色、方图、听到第几分钟，右边前进 30 秒和播放。大小、位置和 [PlayerBar] 一样。 */
@Composable
internal fun PodcastBar(episode: Episode, title: String, wide: Boolean, drivingMode: Boolean, applyNavigationBarPadding: Boolean, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val copy = podcastStrings()
    val palette = radikoPalette()
    val colors = palette.podcastColors()
    val player = RadikoAppGraph.podcastPlayer
    val playback by player.state.collectAsState()
    val haptic = rememberTouchHaptic()
    val interaction = remember { MutableInteractionSource() }
    val frame = animatedFrame(interaction, restColor = colors.border, hoverScale = if (wide) 1.01f else 1f, pressScale = 0.98f)
    val shape = RoundedCornerShape(if (wide) 16.dp else 14.dp)
    Box(
        modifier
            .fillMaxWidth()
            .then(if (applyNavigationBarPadding) Modifier.navigationBarsPadding() else Modifier)
            .padding(start = 12.dp, end = 12.dp, bottom = if (wide) 20.dp else if (applyNavigationBarPadding) 16.dp else 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .widthIn(max = 720.dp)
                .fillMaxWidth()
                .height(if (drivingMode) 80.dp else if (wide) 72.dp else 64.dp)
                .scaled(frame)
                .shadow(18.dp, shape, ambientColor = palette.shadow, spotColor = palette.shadow)
                .clip(shape)
                .background(colors.background)
                .border(1.dp, colors.border, shape)
                .edgeSwipeAction(enabled = true, direction = EdgeSwipeDirection.Up, canTrigger = { true }, onTrigger = onOpen)
                .hoverIfSupported(interaction)
                .clickable(interactionSource = interaction, indication = null, onClick = onOpen),
        ) {
            Row(Modifier.fillMaxSize().padding(horizontal = if (wide) 12.dp else 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                AnimatedContent(
                    targetState = episode to title,
                    contentKey = { it.first.id },
                    transitionSpec = {
                        (fadeIn(tween(280, easing = RadikoMotion.Ease)) + slideInVertically(tween(280, easing = RadikoMotion.Ease)) { it / 6 }) togetherWith
                            (fadeOut(tween(140)) + slideOutVertically(tween(140)) { -it / 8 }) using SizeTransform(clip = false)
                    },
                    modifier = Modifier.weight(1f),
                    label = "podcast_bar",
                ) { (shown, name) ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        PodcastCover(shown.thumbUrl, 48.dp, corner = 6.dp, framed = false)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Box(Modifier.size(6.dp).background(colors.ink, CircleShape))
                                Text(shown.channelTitle, style = playerTextStyle(12), color = colors.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                                Text(elapsed(playback.position), style = playerTextStyle(12), color = colors.ink2, maxLines = 1)
                            }
                            ScrollingText(name, style = playerTextStyle(if (wide) 15 else 14, FontWeight.SemiBold), color = colors.ink)
                        }
                    }
                }
                RoundControl(copy.forward30, { player.skip(30) }, size = 40.dp) { SkipIcon(forward = true, seconds = 30, tint = colors.ink) }
                val press = remember { MutableInteractionSource() }
                Box(
                    Modifier
                        .size(if (wide || drivingMode) 44.dp else 40.dp)
                        .scaled(animatedPressScale(press, hoverScale = 1.06f, pressScale = 0.94f))
                        .clip(CircleShape)
                        .background(colors.playBackground)
                        .hoverIfSupported(press)
                        .clickable(interactionSource = press, indication = null) {
                            haptic()
                            player.toggle()
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    if (playback.loading) CircularProgressIndicator(color = colors.playContent, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                    else GlyphSwap(if (playback.playing) PlayerIcons.Pause else PlayerIcons.Play) { Icon(it, contentDescription = if (playback.playing) copy.pause else copy.resume, tint = colors.playContent, modifier = Modifier.size(18.dp)) }
                }
            }
            Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(2.dp).background(colors.ink.copy(alpha = 0.18f))) {
                Box(Modifier.fillMaxWidth((if (playback.duration > 0) (playback.position / playback.duration).toFloat() else 0f).coerceIn(0f, 1f)).fillMaxHeight().background(colors.ink))
            }
        }
    }
}
