package com.radiko.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.unit.dp
import com.radiko.i18n.appStrings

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
) {
    val strings = appStrings()
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(32.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SkipButton(forward = false, seconds = 15, label = strings.rewind15, onClick = onRewind, colors = colors)

        val playLabel = when {
            isLoading -> strings.loading
            isPlaying && replay -> strings.pause
            isPlaying -> strings.stop
            else -> strings.play
        }
        Box(
            modifier = Modifier
                .size(64.dp)
                .clip(CircleShape)
                .background(colors.playBackground)
                .clickable(enabled = !isLoading, role = Role.Button, onClick = onTogglePlayback)
                .semantics { contentDescription = playLabel },
            contentAlignment = Alignment.Center,
        ) {
            when {
                isLoading -> CircularProgressIndicator(
                    color = colors.playContent,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(22.dp),
                )
                isPlaying && replay -> Icon(PlayerIcons.Pause, contentDescription = null, tint = colors.playContent, modifier = Modifier.size(22.dp))
                isPlaying -> Icon(PlayerIcons.Stop, contentDescription = null, tint = colors.playContent, modifier = Modifier.size(20.dp))
                else -> Icon(PlayerIcons.Play, contentDescription = null, tint = colors.playContent, modifier = Modifier.size(24.dp))
            }
        }

        SkipButton(forward = true, seconds = 30, label = strings.forward30, onClick = onForward, colors = colors)
    }
}

@Composable
private fun SkipButton(
    forward: Boolean,
    seconds: Int,
    label: String,
    onClick: (() -> Unit)?,
    colors: HeroColors,
) {
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .clickable(enabled = onClick != null, role = Role.Button) { onClick?.invoke() }
            .semantics {
                contentDescription = label
                if (onClick == null) disabled()
            }
            .alpha(if (onClick == null) 0.35f else 1f),
        contentAlignment = Alignment.Center,
    ) {
        SkipIcon(forward = forward, seconds = seconds, tint = colors.ink)
    }
}
