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
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onPlaced
import kotlin.math.roundToInt

/** 长按（右键）的是哪一格：台、格子在屏幕上的位置、是不是「我的」里带节目图的那种格子（收藏的电台）。 */
internal data class StationMenuTarget(val station: Station, override val bounds: Rect, val withArt: Boolean) : MenuTarget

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

/** 长按（右键）弹出来的菜单要的东西：按住的那一块在哪里、浮起来时长什么样。 */
internal interface MenuTarget {
    val bounds: Rect
}

/**
 * 长按弹出来的菜单（canvas「长按电台格子」「长按时间轴里的一段」）：按住的那一块浮起来（放大、带阴影），背后的页面虚化
 * （虚化由调用方给主页面加，这里只铺一层很淡的页面色，不压灰），下面一张菜单；下面放不下时放上面。点空白处收起。
 * Web 的 sections/StationMenu.tsx 是同一套。
 */
@Composable
private fun <T : MenuTarget> BoxScope.MenuLayer(
    target: T?,
    onDismiss: () -> Unit,
    /** 浮起来放大多少；一整行的少一点，免得超出屏幕。 */
    liftScale: Float,
    lift: @Composable BoxScope.(T) -> Unit,
    items: @Composable (T, act: (() -> Unit) -> () -> Unit) -> Unit,
) {
    val palette = radikoPalette()
    var shown by remember { mutableStateOf(target) }
    if (target != null) shown = target
    val open = target != null
    val progress by animateFloatAsState(if (open) 1f else 0f, tween(if (open) 220 else 180, easing = RadikoMotion.Ease), label = "menu_fade")
    val rise by animateFloatAsState(if (open) 1f else 0f, RadikoMotion.pop(), label = "menu_lift")
    BackLayer(open, onDismiss)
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
        // 浮起来的那一块。
        Box(
            modifier = Modifier
                .offset { IntOffset(bounds.left.roundToInt(), bounds.top.roundToInt()) }
                .size(with(density) { bounds.width.toDp() }, with(density) { bounds.height.toDp() })
                .graphicsLayer {
                    val scale = 1f + (liftScale - 1f) * rise
                    scaleX = scale
                    scaleY = scale
                    alpha = progress.coerceAtLeast(if (open) 1f else progress)
                }
                .shadow((18 * progress).dp, RoundedCornerShape(10.dp), ambientColor = palette.shadow, spotColor = palette.shadow)
                .clip(RoundedCornerShape(10.dp))
                .background(palette.plate)
                .border(1.dp, palette.lineStrong, RoundedCornerShape(10.dp)),
            contentAlignment = Alignment.Center,
        ) { lift(current) }
        // 菜单：放在那一块下面；下面放不下时放上面。左边对齐，不超出屏幕。
        var menuHeight by remember { mutableIntStateOf(0) }
        val gap = with(density) { 12.dp.toPx() }
        val menuWidth = with(density) { 252.dp.toPx() }
        val below = bounds.bottom + gap
        val up = menuHeight > 0 && below + menuHeight > heightPx - gap && bounds.top - gap - menuHeight > gap
        val x = (bounds.left - with(density) { 4.dp.toPx() }).coerceIn(gap, (widthPx - menuWidth - gap).coerceAtLeast(gap))
        val y = if (up) bounds.top - gap - menuHeight else below.coerceAtMost((heightPx - menuHeight - gap).coerceAtLeast(gap))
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
            items(current) { run ->
                {
                    onDismiss()
                    run()
                }
            }
        }
    }
}

/** 长按电台格子：正在播什么（点了看节目主页，不用先开始播）、开始收听、收藏 / 取消收藏。 */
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
    MenuLayer(
        target = target,
        onDismiss = onDismiss,
        liftScale = 1.06f,
        lift = { current ->
            if (current.withArt) {
                StationArt(current.station, nowProgram?.imageUrl, with(LocalDensity.current) { current.bounds.width.toDp() })
            } else {
                CroppedStationLogo(current.station, LogoSize(56.dp, 16.dp, 620f))
            }
        },
    ) { current, act ->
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

/** 菜单里的一条。[note] 是右边的小字（从几点听、多长）。 */
internal class RowMenuItem(val icon: ImageVector, val label: String, val note: String? = null, val accent: Boolean = false, val run: () -> Unit)

/** 长按（电脑上右键）的是哪一行：[lift] 照原样再画一遍，浮起来时用。 */
internal class RowMenuTarget(override val bounds: Rect, val items: List<RowMenuItem>, val lift: @Composable () -> Unit) : MenuTarget

/** 长按时间轴里的一行：从这里听、稍后听、分享。 */
@Composable
internal fun BoxScope.RowMenu(target: RowMenuTarget?, onDismiss: () -> Unit) {
    val palette = radikoPalette()
    MenuLayer(
        target = target,
        onDismiss = onDismiss,
        liftScale = 1.02f,
        lift = { current -> Box(Modifier.fillMaxSize().background(palette.page)) { current.lift() } },
    ) { current, act ->
        current.items.forEachIndexed { index, item ->
            MenuItem(item.icon, item.label, if (item.accent) palette.accent else palette.ink, act(item.run), divider = index < current.items.lastIndex, note = item.note)
        }
    }
}

/** 一行能长按（右键）出菜单：[menu] 按下去时才列；[lift] 是浮起来的样子。点一下不归这里管。 */
@Composable
internal fun Modifier.rowMenu(enabled: Boolean = true, menu: () -> List<RowMenuItem>, lift: @Composable () -> Unit): Modifier {
    if (!enabled) return this
    val actions = LocalAppActions.current
    val haptic = rememberTouchHaptic()
    val latest by rememberUpdatedState(menu)
    val latestLift by rememberUpdatedState(lift)
    val place = remember { arrayOfNulls<LayoutCoordinates>(1) }
    fun open() {
        val at = place[0]?.takeIf { it.isAttached } ?: return
        val items = latest()
        if (items.isEmpty()) return
        haptic()
        val shape = latestLift
        actions.openMenu(RowMenuTarget(at.boundsInRoot(), items, shape))
    }
    return this
        .onPlaced { place[0] = it }
        .pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    if (event.type == PointerEventType.Press && event.buttons.isSecondaryPressed) {
                        event.changes.forEach { it.consume() }
                        open()
                        continue
                    }
                    if (event.type != PointerEventType.Press || event.changes.size != 1) continue
                    val down = event.changes.first()
                    if (down.type == PointerType.Mouse) continue
                    // 按住 0.42 秒没动：出菜单，这一下抬手不再当成点击。动了就是在滚动。
                    val released = withTimeoutOrNull(ROW_HOLD_MS) {
                        while (true) {
                            val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: return@withTimeoutOrNull true
                            if (!change.pressed || (change.position - down.position).getDistance() > viewConfiguration.touchSlop) return@withTimeoutOrNull true
                        }
                        @Suppress("UNREACHABLE_CODE")
                        true
                    }
                    if (released != null) continue
                    open()
                    while (true) {
                        val changes = awaitPointerEvent(PointerEventPass.Initial).changes
                        changes.forEach { it.consume() }
                        if (changes.none { it.pressed }) break
                    }
                }
            }
        }
}

private const val ROW_HOLD_MS = 420L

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
private fun MenuItem(icon: ImageVector, text: String, color: androidx.compose.ui.graphics.Color, onClick: () -> Unit, divider: Boolean, note: String? = null) {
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
        Text(text, style = playerTextStyle(15), color = color, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        note?.let { Text(it, style = playerTextStyle(13), color = palette.ink2, maxLines = 1) }
    }
}
