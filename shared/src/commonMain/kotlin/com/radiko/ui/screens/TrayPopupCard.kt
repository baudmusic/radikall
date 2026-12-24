package com.radiko.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.radiko.i18n.appStrings
import com.radiko.i18n.podcastStrings
import com.radiko.podcast.PodcastNow
import com.radiko.program.progressAt
import com.radiko.ui.theme.radikoPalette
import com.radiko.ui.viewmodel.PlaybackMode
import com.radiko.ui.viewmodel.PlayerState
import com.radiko.ui.viewmodel.RadikoAppGraph
import kotlinx.datetime.Clock

/** 托盘弹窗卡片的宽度；桌面端的弹窗窗口按它定大小。 */
val TrayPopupCardWidth = 360.dp

/**
 * 托盘弹窗：版式见 canvas「托盘弹窗」。360 宽的小卡片，和 App 同一套字体和颜色：
 * 台标 + 台名 + 状态（直播中 / 回听中 / 已停止），节目名最多两行，下面一行时段和主持人，再下面是节目进度；
 * 按钮是停止 / 播放（瑠璃蓝）、「打开 Radikall」（细边框）、「退出」（只是文字）。
 * 桌面端放在一个无边框的小窗口里（desktopApp 的 TrayPopupWindow）。
 */
@Composable
fun TrayPopupCard(
    playerState: PlayerState,
    /** 在听播客时写播客的；这时广播停着。 */
    podcast: PodcastNow?,
    onTogglePlayback: () -> Unit,
    onOpenApp: () -> Unit,
    onQuit: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val strings = appStrings()
    val palette = radikoPalette()
    val shape = RoundedCornerShape(14.dp)
    val station = playerState.currentStation
    val timefree = playerState.mode as? PlaybackMode.Timefree
    val program = (timefree?.program ?: playerState.currentProgram).takeIf { podcast == null }
    val playing = podcast?.playing ?: playerState.isPlaying
    val status = when {
        !playing -> strings.trayStopped
        podcast != null -> podcastStrings().podcast
        timefree != null -> strings.replayingBadge
        else -> strings.liveLabel
    }

    Column(
        modifier = modifier
            .width(TrayPopupCardWidth)
            .shadow(16.dp, shape)
            .background(palette.page, shape)
            .border(1.dp, palette.line, shape)
            .padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (podcast != null) {
                PodcastCover(podcast.cover, 32.dp, corner = 6.dp)
            } else if (station != null) {
                Box(
                    modifier = Modifier
                        .background(palette.plate, RoundedCornerShape(6.dp))
                        .border(1.dp, palette.line, RoundedCornerShape(6.dp))
                        .padding(horizontal = 7.dp, vertical = 4.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CroppedStationLogo(station = station, size = LogoSize.Strip)
                }
            }
            Text(
                text = podcast?.channel ?: station?.name ?: "Radikall",
                style = playerTextStyle(15, FontWeight.SemiBold),
                color = palette.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                if (playing) {
                    Box(
                        Modifier
                            .size(6.dp)
                            .background(if (podcast != null) palette.ink else if (timefree != null) palette.replay else palette.accent, CircleShape),
                    )
                }
                Text(
                    text = status,
                    style = playerTextStyle(12, FontWeight.Medium),
                    color = when {
                        !playing -> palette.ink2
                        podcast != null -> palette.ink
                        timefree != null -> palette.replay
                        else -> palette.accent
                    },
                )
            }
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .clickable(role = Role.Button, onClick = onClose)
                    .semantics { contentDescription = strings.close },
                contentAlignment = Alignment.Center,
            ) {
                Icon(PlayerIcons.Close, contentDescription = null, tint = palette.ink2, modifier = Modifier.size(14.dp))
            }
        }

        Text(
            text = podcast?.title ?: program?.title?.takeIf { it.isNotBlank() } ?: strings.noProgramPlaying,
            style = playerTextStyle(14, FontWeight.Medium, lineHeight = 1.5f),
            color = palette.ink,
            maxLines = 2,
            minLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 10.dp),
        )
        if (podcast != null) {
            // 弹窗开着只看一眼，打开那一刻放到哪里就写哪里。
            val player = RadikoAppGraph.podcastPlayer
            val at = remember(podcast) { player.position() }
            val length = player.state.value.duration
            Text(
                text = "${elapsed(at)} · ${podcastStrings().left(wholeMinutes(length - at))}",
                style = playerTextStyle(12),
                color = palette.ink2,
                maxLines = 1,
                modifier = Modifier.padding(top = 2.dp),
            )
            TrayProgress(if (length > 0) (at / length).toFloat() else 0f, palette.ink)
        }
        if (program != null) {
            Text(
                text = listOfNotNull(
                    "${calendarClock(program.startAt)} – ${calendarClock(program.endAt)}",
                    program.performer?.takeIf { it.isNotBlank() },
                ).joinToString(" · "),
                style = playerTextStyle(12),
                color = palette.ink2,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp),
            )
            val progress = remember(program, playerState.isPlaying) { program.progressAt(Clock.System.now()) }
            TrayProgress(progress, palette.stage)
        }

        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            TrayButton(
                text = if (!playing) strings.play else if (podcast != null) strings.pause else strings.stop,
                icon = if (!playing) PlayerIcons.Play else if (podcast != null) PlayerIcons.Pause else PlayerIcons.Stop,
                filled = true,
                onClick = onTogglePlayback,
                modifier = Modifier.weight(1f),
            )
            TrayButton(text = strings.trayOpenApp, onClick = onOpenApp, modifier = Modifier.weight(1f))
            TrayButton(text = strings.trayQuit, onClick = onQuit, plain = true)
        }
    }
}

@Composable
private fun TrayProgress(progress: Float, color: Color) {
    Box(
        modifier = Modifier
            .padding(top = 10.dp)
            .fillMaxWidth()
            .height(3.dp)
            .clip(RoundedCornerShape(2.dp))
            .background(radikoPalette().info.copy(alpha = 0.14f)),
    ) {
        Box(
            Modifier
                .fillMaxWidth(progress.coerceIn(0f, 1f))
                .height(3.dp)
                .background(color),
        )
    }
}

@Composable
private fun TrayButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    filled: Boolean = false,
    plain: Boolean = false,
) {
    val palette = radikoPalette()
    val interactionSource = remember { MutableInteractionSource() }
    val hovered by interactionSource.collectIsHoveredAsState()
    val shape = RoundedCornerShape(8.dp)
    val content = when {
        filled -> palette.onStage
        plain -> if (hovered) palette.ink else palette.ink2
        else -> palette.ink
    }
    Row(
        modifier = modifier
            .height(36.dp)
            .clip(shape)
            .background(if (filled) palette.stage else Color.Transparent, shape)
            .then(
                if (!filled && !plain) {
                    Modifier.border(1.dp, if (hovered) palette.lineHover else palette.lineStrong, shape)
                } else {
                    Modifier
                },
            )
            .hoverable(interactionSource)
            .clickable(interactionSource = interactionSource, indication = null, role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
    ) {
        icon?.let { Icon(it, contentDescription = null, tint = content, modifier = Modifier.size(12.dp)) }
        Text(text = text, style = playerTextStyle(13, if (filled) FontWeight.SemiBold else FontWeight.Medium), color = content, maxLines = 1)
    }
}
