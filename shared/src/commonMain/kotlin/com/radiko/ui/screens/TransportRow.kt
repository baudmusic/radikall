package com.radiko.ui.screens

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.runtime.remember
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.radiko.i18n.appStrings
import com.radiko.i18n.discoverStrings

/** 连着听时最外边的两个键：上一档、下一档；没有时为 null。 */
internal class TransportSteps(val onPrevious: (() -> Unit)?, val onNext: (() -> Unit)?)

/** 播客的两头：速度、下一集。 */
internal class TransportEnds(val first: @Composable () -> Unit, val last: @Composable () -> Unit)

/**
 * 后退 15 秒 / 播放（64dp）/ 前进 30 秒。对应的回调为 null 时按钮置灰、不能按：
 * 前进 30 秒在直播时置灰（已经在最新的位置）；后退 15 秒在回听开关关着时也置灰。
 * 播放键：直播在播时是「停止」（方块），回听在播时是「暂停」（回听暂停会记住位置），没在播时是三角。
 */
@Composable
internal fun TransportRow(
    replay: Boolean,
    isPlaying: Boolean,
    isLoading: Boolean,
    onTogglePlayback: () -> Unit,
    onRewind: (() -> Unit)?,
    onForward: (() -> Unit)?,
    colors: HeroColors,
    modifier: Modifier = Modifier,
    steps: TransportSteps? = null,
    ends: TransportEnds? = steps?.let {
        TransportEnds(
            first = { RoundControl(discoverStrings().previousProgram, it.onPrevious) { Icon(PlayerIcons.StepPrevious, contentDescription = null, tint = colors.ink, modifier = Modifier.size(24.dp)) } },
            last = { RoundControl(discoverStrings().nextProgram, it.onNext) { Icon(PlayerIcons.StepNext, contentDescription = null, tint = colors.ink, modifier = Modifier.size(24.dp)) } },
        )
    },
) {
    val strings = appStrings()
    Row(
        modifier = modifier.fillMaxWidth().then(if (ends == null) Modifier else Modifier.wrapContentWidth(Alignment.CenterHorizontally).widthIn(max = 380.dp).fillMaxWidth()),
        horizontalArrangement = if (ends == null) Arrangement.spacedBy(32.dp, Alignment.CenterHorizontally) else Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ends?.first?.invoke()
        SkipButton(forward = false, seconds = 15, label = strings.rewind15, onClick = onRewind, colors = colors)

        val playLabel = when {
            isLoading -> strings.loading
            isPlaying && replay -> strings.pause
            isPlaying -> strings.stop
            else -> strings.play
        }
        // 播放键：悬停放大到 106%，按下缩到 94%（canvas「动效」）。
        val playInteraction = remember { MutableInteractionSource() }
        val playScale = animatedPressScale(playInteraction, hoverScale = 1.06f, pressScale = 0.94f, enabled = !isLoading)
        Box(
            modifier = Modifier
                .size(64.dp)
                .scaled(playScale)
                .clip(CircleShape)
                .background(colors.playBackground)
                .hoverIfSupported(playInteraction)
                .clickable(interactionSource = playInteraction, indication = null, enabled = !isLoading, role = Role.Button, onClick = onTogglePlayback)
                .semantics { contentDescription = playLabel },
            contentAlignment = Alignment.Center,
        ) {
            if (isLoading) {
                CircularProgressIndicator(
                    color = colors.playContent,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(22.dp),
                )
            } else {
                // 手机上播放 / 停止 / 暂停图标交叉缩放淡入。
                GlyphSwap(icon = if (isPlaying) (if (replay) PlayerIcons.Pause else PlayerIcons.Stop) else PlayerIcons.Play) { icon ->
                    val iconSize = when (icon) {
                        PlayerIcons.Pause -> 22.dp
                        PlayerIcons.Stop -> 20.dp
                        else -> 24.dp
                    }
                    Icon(icon, contentDescription = null, tint = colors.playContent, modifier = Modifier.size(iconSize))
                }
            }
        }

        SkipButton(forward = true, seconds = 30, label = strings.forward30, onClick = onForward, colors = colors)
        ends?.last?.invoke()
    }
}

@Composable
private fun SkipButton(
    forward: Boolean,
    seconds: Int,
    label: String,
    onClick: (() -> Unit)?,
    colors: HeroColors,
) = RoundControl(label, onClick) { SkipIcon(forward = forward, seconds = seconds, tint = colors.ink) }

@Composable
internal fun RoundControl(label: String, onClick: (() -> Unit)?, size: Dp = 48.dp, icon: @Composable () -> Unit) {
    // 前进后退：悬停放大到 110%，按下缩到 90%（手机上 88%，松手弹回，有轻触感）；置灰时不动。
    val interactionSource = remember { MutableInteractionSource() }
    val haptic = rememberTouchHaptic()
    val scale = animatedPressScale(interactionSource, hoverScale = 1.1f, pressScale = 0.9f, enabled = onClick != null)
    Box(
        modifier = Modifier
            .size(size)
            .scaled(scale)
            .clip(CircleShape)
            .hoverIfSupported(interactionSource)
            .clickable(interactionSource = interactionSource, indication = null, enabled = onClick != null, role = Role.Button) {
                haptic()
                onClick?.invoke()
            }
            .semantics {
                contentDescription = label
                if (onClick == null) disabled()
            }
            .alpha(if (onClick == null) 0.35f else 1f),
        contentAlignment = Alignment.Center,
    ) {
        icon()
    }
}
