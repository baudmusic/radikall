package com.radiko.ui.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.radiko.i18n.appStrings
import com.radiko.ui.theme.radikoPalette
import com.radiko.ui.viewmodel.PlaybackMode
import com.radiko.ui.viewmodel.PlayerState

/**
 * 底部播放条：悬浮的圆角小卡，不再横贯整屏（canvas「主页 · 横卡」）。
 * 颜色就是模式：直播瑠璃，回听韓紅花（深色下蘇芳）。左边节目图，中间「● 台名 · 直播」和节目名，
 * 右边圆形停止 / 播放键；底边是节目进度。桌面悬停时整张小卡放大到 101%。
 * [wide]：桌面宽屏（最宽 720、72 高）；手机两边各留 12、64 高。
 */
@Composable
fun PlayerBar(
    playerState: PlayerState,
    onTogglePlayback: () -> Unit,
    onClick: () -> Unit,
    onSwipeUp: (() -> Unit)? = null,
    drivingModeEnabled: Boolean = false,
    /** 直播时这一档已播出的比例（回听时按回听位置自己算）。 */
    liveProgress: Float? = null,
    /** 直播时的结束时间，如「〜23:00」（只在宽屏显示）。 */
    untilLabel: String? = null,
    wide: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val strings = appStrings()
    val palette = radikoPalette()
    val mode = playerState.mode
    val replay = mode is PlaybackMode.Timefree
    val background = if (replay) palette.replay else palette.stage
    val content = if (replay) palette.onReplay else palette.onStage
    val secondary = if (replay) palette.onReplay.copy(alpha = 0.94f) else palette.onStage2
    val station = playerState.currentStation
    val program = (mode as? PlaybackMode.Timefree)?.program ?: playerState.currentProgram
    val progress = when (mode) {
        is PlaybackMode.Timefree -> {
            val total = (mode.endAt - mode.startAt).inWholeMilliseconds
            if (total > 0) ((mode.position - mode.startAt).inWholeMilliseconds.toFloat() / total) else null
        }
        PlaybackMode.Live -> liveProgress
    }?.coerceIn(0f, 1f)

    val interactionSource = remember { MutableInteractionSource() }
    val hovered by interactionSource.collectIsHoveredAsState()
    val scale by animateFloatAsState(
        targetValue = if (hovered && wide) 1.01f else 1f,
        animationSpec = RadikoMotion.scale(),
        label = "player_bar_scale",
    )
    val shape = RoundedCornerShape(if (wide) 16.dp else 14.dp)
    val barHeight = when {
        drivingModeEnabled -> 80.dp
        wide -> 72.dp
        else -> 64.dp
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(start = 12.dp, end = 12.dp, bottom = if (wide) 20.dp else 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .widthIn(max = 720.dp)
                .fillMaxWidth()
                .height(barHeight)
                .scaled(scale)
                .shadow(elevation = 18.dp, shape = shape, ambientColor = palette.shadow, spotColor = palette.shadow)
                .clip(shape)
                .background(background)
                .edgeSwipeAction(
                    enabled = onSwipeUp != null && station != null,
                    direction = EdgeSwipeDirection.Up,
                    canTrigger = { true },
                    onTrigger = { onSwipeUp?.invoke() },
                )
                .hoverIfSupported(interactionSource)
                .clickable(interactionSource = interactionSource, indication = null, enabled = station != null) { onClick() },
        ) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = if (wide) 12.dp else 10.dp),
                horizontalArrangement = Arrangement.spacedBy(if (wide) 14.dp else 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val art = program?.imageUrl?.takeIf { station != null && it.isNotBlank() }
                if (art != null) {
                    AsyncImage(
                        model = art,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(width = if (wide) 85.dp else 76.dp, height = if (wide) 48.dp else 43.dp)
                            .clip(RoundedCornerShape(6.dp)),
                    )
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (station != null) {
                            Box(modifier = Modifier.size(6.dp).background(content, CircleShape))
                        }
                        Text(
                            text = station?.let { "${it.name} · ${if (replay) strings.replayLabel else strings.liveLabel}" }
                                ?: strings.playerBarIdleTitle,
                            style = playerTextStyle(if (drivingModeEnabled) 14 else 12),
                            color = secondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    ScrollingText(
                        text = program?.title?.takeIf { station != null } ?: strings.playerBarIdleSubtitle,
                        style = playerTextStyle(if (drivingModeEnabled) 17 else if (wide) 15 else 14, FontWeight.SemiBold),
                        color = content,
                    )
                }
                if (wide && !replay && station != null && untilLabel != null) {
                    Text(text = untilLabel, style = playerTextStyle(12), color = secondary, maxLines = 1)
                }
                PlayerBarButton(
                    playerState = playerState,
                    replay = replay,
                    background = content,
                    foreground = background,
                    size = if (wide || drivingModeEnabled) 44.dp else 40.dp,
                    onClick = onTogglePlayback,
                )
            }
            if (progress != null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .height(2.dp)
                        .background(content.copy(alpha = 0.18f)),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(progress)
                            .fillMaxHeight()
                            .background(content),
                    )
                }
            }
        }
    }
}

/** 圆形停止 / 暂停 / 播放键：悬停放大到 106%，按下缩到 94%。 */
@Composable
private fun PlayerBarButton(
    playerState: PlayerState,
    replay: Boolean,
    background: androidx.compose.ui.graphics.Color,
    foreground: androidx.compose.ui.graphics.Color,
    size: androidx.compose.ui.unit.Dp,
    onClick: () -> Unit,
) {
    val strings = appStrings()
    val enabled = playerState.currentStation != null && !playerState.isLoading
    val interactionSource = remember { MutableInteractionSource() }
    val hovered by interactionSource.collectIsHoveredAsState()
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = when {
            !enabled -> 1f
            pressed -> 0.94f
            hovered -> 1.06f
            else -> 1f
        },
        animationSpec = if (pressed) RadikoMotion.press() else RadikoMotion.scale(),
        label = "player_bar_button",
    )
    val label = when {
        playerState.isLoading -> strings.loading
        playerState.isPlaying && replay -> strings.pause
        playerState.isPlaying -> strings.stop
        else -> strings.play
    }
    Box(
        modifier = Modifier
            .size(size)
            .scaled(scale)
            .clip(CircleShape)
            .background(background.copy(alpha = if (enabled || playerState.isLoading) 1f else 0.72f))
            .hoverIfSupported(interactionSource)
            .clickable(interactionSource = interactionSource, indication = null, enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        when {
            playerState.isLoading -> CircularProgressIndicator(
                color = foreground,
                strokeWidth = 2.dp,
                modifier = Modifier.size(18.dp),
            )
            else -> Icon(
                imageVector = when {
                    playerState.isPlaying && replay -> PlayerIcons.Pause
                    playerState.isPlaying -> PlayerIcons.Stop
                    else -> PlayerIcons.Play
                },
                contentDescription = label,
                tint = foreground,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}
