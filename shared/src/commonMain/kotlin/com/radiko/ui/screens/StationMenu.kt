package com.radiko.ui.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.radiko.i18n.appStrings
import com.radiko.program.broadcastClock
import com.radiko.program.broadcastDayKey
import com.radiko.station.ProgramEntry
import com.radiko.station.Station
import com.radiko.ui.theme.radikoPalette
import kotlin.math.roundToInt

/** 长按（右键）的是哪一格：台、格子在屏幕上的位置、是不是「我的」里写着在播什么的那种格子。 */
internal data class StationMenuTarget(val station: Station, val bounds: Rect, val captioned: Boolean)

/**
 * 电台格子的点按：点一下 [onClick]；触摸长按或鼠标右键 [onMenu]（长按时轻震一下）。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun Modifier.stationPress(interaction: MutableInteractionSource, onClick: () -> Unit, onMenu: () -> Unit): Modifier {
    val menu by rememberUpdatedState(onMenu)
    val haptic = rememberTouchHaptic()
    return this
        .pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    if (event.type == PointerEventType.Press && event.buttons.isSecondaryPressed) {
                        event.changes.forEach { it.consume() }
                        menu()
                    }
                }
            }
        }
        .combinedClickable(
            interactionSource = interaction,
            indication = null,
            onClick = onClick,
            onLongClick = {
                haptic()
                menu()
            },
        )
}

/**
 * 长按电台格子的菜单（canvas「第六轮 · 长按电台格子」）：按住的格子浮起来（放大到 1.06、带阴影），背后的页面虚化
 * （虚化由调用方给主页面加，这里只铺一层很淡的页面色，不压灰），下面一张菜单：正在播什么（点了看节目详情，不用先开始播）、
 * 开始收听、收藏 / 取消收藏。点空白处收起。Web 的 sections/StationMenu.tsx 是同一套。
 */
@Composable
internal fun BoxScope.StationMenu(
    target: StationMenuTarget?,
    nowProgram: ProgramEntry?,
    favorite: Boolean,
    onDismiss: () -> Unit,
    onPlay: (Station) -> Unit,
    onOpenProgram: (Station, ProgramEntry) -> Unit,
    onToggleFavorite: (Station) -> Unit,
) {
    val strings = appStrings()
    val palette = radikoPalette()
    var shown by remember { mutableStateOf(target) }
    if (target != null) shown = target
    val open = target != null
    val progress by animateFloatAsState(if (open) 1f else 0f, tween(if (open) 220 else 180, easing = RadikoMotion.Ease), label = "menu_fade")
    val lift by animateFloatAsState(if (open) 1f else 0f, RadikoMotion.pop(), label = "menu_lift")
    val current = shown ?: return
    if (!open && progress == 0f) return
    val density = LocalDensity.current
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val heightPx = with(density) { maxHeight.toPx() }
        val widthPx = with(density) { maxWidth.toPx() }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = progress }
                .background(palette.page.copy(alpha = 0.32f))
                .then(
                    if (open) {
                        Modifier.clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDismiss)
                    } else {
                        Modifier
                    },
                ),
        )
        val bounds = current.bounds
        // 浮起来的那一格。
        Box(
            modifier = Modifier
                .offset { IntOffset(bounds.left.roundToInt(), bounds.top.roundToInt()) }
                .size(with(density) { bounds.width.toDp() }, with(density) { bounds.height.toDp() })
                .graphicsLayer {
                    val scale = 1f + 0.06f * lift
                    scaleX = scale
                    scaleY = scale
                    alpha = progress.coerceAtLeast(if (open) 1f else progress)
                }
                .shadow((18 * progress).dp, RoundedCornerShape(10.dp), ambientColor = palette.shadow, spotColor = palette.shadow)
                .clip(RoundedCornerShape(10.dp))
                .background(palette.plate)
                .border(1.dp, palette.lineStrong, RoundedCornerShape(10.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                CroppedStationLogo(current.station, LogoSize(64.dp, 20.dp, 900f))
                if (current.captioned) {
                    Text(nowProgram?.title.orEmpty(), style = playerTextStyle(11), color = palette.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 10.dp))
                }
            }
        }
        // 菜单：放在格子下面；下面放不下时放上面。左边和格子对齐，不超出屏幕。
        var menuHeight by remember { mutableIntStateOf(0) }
        val gap = with(density) { 12.dp.toPx() }
        val menuWidth = with(density) { 252.dp.toPx() }
        val below = bounds.bottom + gap
        val up = menuHeight > 0 && below + menuHeight > heightPx - gap && bounds.top - gap - menuHeight > gap
        val x = (bounds.left - with(density) { 4.dp.toPx() }).coerceIn(gap, (widthPx - menuWidth - gap).coerceAtLeast(gap))
        val y = if (up) bounds.top - gap - menuHeight else below
        Column(
            modifier = Modifier
                .offset { IntOffset(x.roundToInt(), y.roundToInt()) }
                .width(252.dp)
                .onSizeChanged { menuHeight = it.height }
                .graphicsLayer {
                    alpha = if (menuHeight == 0) 0f else progress
                    val scale = 0.92f + 0.08f * progress
                    scaleX = scale
                    scaleY = scale
                    transformOrigin = TransformOrigin(0.08f, if (up) 1f else 0f)
                }
                .shadow(22.dp, RoundedCornerShape(14.dp), ambientColor = palette.shadow, spotColor = palette.shadow)
                .clip(RoundedCornerShape(14.dp))
                .background(palette.page)
                .border(1.dp, palette.line, RoundedCornerShape(14.dp)),
        ) {
            val act: (() -> Unit) -> () -> Unit = { run ->
                {
                    onDismiss()
                    run()
                }
            }
            if (nowProgram != null) {
                val day = broadcastDayKey(nowProgram.startAt)
                val range = "${broadcastClock(nowProgram.startAt, day)}–${broadcastClock(nowProgram.endAt, day)}"
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .quietClick(onClick = act { onOpenProgram(current.station, nowProgram) })
                        .bottomHairline(palette.lineStrong)
                        .padding(start = 14.dp, end = 10.dp, top = 12.dp, bottom = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Box(modifier = Modifier.size(6.dp).background(palette.info, CircleShape))
                            Text(strings.nowOnAirRange(range), style = playerTextStyle(11), color = palette.ink2)
                        }
                        Text(nowProgram.title, style = playerTextStyle(15, FontWeight.SemiBold, 1.4f), color = palette.ink, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
                        nowProgram.performer?.takeIf { it.isNotBlank() }?.let {
                            Text(it, style = playerTextStyle(12), color = palette.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    Icon(PlayerIcons.ChevronRight, contentDescription = null, tint = palette.ink3, modifier = Modifier.size(16.dp))
                }
            } else {
                Text(
                    current.station.name,
                    style = playerTextStyle(15, FontWeight.SemiBold),
                    color = palette.ink,
                    modifier = Modifier.fillMaxWidth().bottomHairline(palette.lineStrong).padding(14.dp),
                )
            }
            MenuItem(PlayerIcons.Play, strings.listenAction, palette.ink, act { onPlay(current.station) }, divider = true)
            MenuItem(
                if (favorite) PlayerIcons.StarFilled else PlayerIcons.Star,
                if (favorite) strings.unfavoriteAction else strings.favoriteStationMenu,
                if (favorite) palette.accent else palette.ink,
                act { onToggleFavorite(current.station) },
                divider = false,
            )
        }
    }
}

/** 点了不出灰底（没有水波纹）：按下时整块淡到 55%，松手 0.14 秒回来。 */
@Composable
internal fun Modifier.quietClick(enabled: Boolean = true, onClick: () -> Unit): Modifier {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val alpha by animateFloatAsState(if (pressed) 0.55f else 1f, tween(140, easing = RadikoMotion.Ease), label = "quiet_press")
    return this
        .graphicsLayer { this.alpha = alpha }
        .clickable(interactionSource = interaction, indication = null, enabled = enabled, onClick = onClick)
}

@Composable
private fun MenuItem(icon: ImageVector, text: String, color: androidx.compose.ui.graphics.Color, onClick: () -> Unit, divider: Boolean) {
    val palette = radikoPalette()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(46.dp)
            .quietClick(onClick = onClick)
            .then(if (divider) Modifier.bottomHairline(palette.line) else Modifier)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(icon, contentDescription = null, tint = if (color == palette.ink) palette.ink2 else color, modifier = Modifier.size(18.dp))
        Text(text, style = playerTextStyle(15), color = color)
    }
}
