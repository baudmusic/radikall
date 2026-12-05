package com.radiko.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import com.radiko.i18n.appStrings
import com.radiko.tour.TipId
import com.radiko.tour.TourController
import com.radiko.ui.theme.NipponColors
import com.radiko.ui.theme.radikoPalette
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.datetime.Clock
import org.jetbrains.compose.resources.painterResource
import radiko_app.shared.generated.resources.Res
import radiko_app.shared.generated.resources.logo1
import kotlin.math.max
import kotlin.math.roundToInt

/*
 * 新版导览（canvas「第七轮 · 新版导览」，和网页版 webApp/src/tour/ 同一套设计）：
 * - WelcomeTour：欢迎页。手机整页；桌面是窗口中间一张卡片，背后的主页虚化（不压灰）。
 * - 小纸条：胡粉卡片 + 墨色细框，标题前一个韓紅花小点，「知道了」用瑠璃；目标上一圈呼吸圈（舞台上胡粉，页面上瑠璃）。
 *   页面上的目标用 Modifier.tourAnchor 报位置，TourHost 画在主页最上面一层。
 * - SearchHint、TourEmptyHint：写在页面里的提示（搜索页第一次打开、「我的」空的地方）。
 */

internal val LocalTour = staticCompositionLocalOf<TourController?> { null }

/** 这一块是不是用户正在看的那一页（播放页打开时主页不算、节目表盖上来时播放页不算）。小纸条只挂在正在看的那一页上。 */
internal val LocalTourScopeActive = compositionLocalOf { true }

@Composable
internal fun TourScope(active: Boolean, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalTourScopeActive provides (active && LocalTourScopeActive.current), content = content)
}

/**
 * 把这个元素当成小纸条 [id] 的目标（同一张可以有好几个，取屏幕上最靠上的那个）。
 * [secondary]：备用目标，屏幕上没有正式目标时才挂在它上面（日志里节目旁的 ▶：还没放过歌时没有歌旁的 ▶）。
 */
internal fun Modifier.tourAnchor(id: TipId, enabled: Boolean = true, secondary: Boolean = false): Modifier = composed {
    val tour = LocalTour.current
    val active = enabled && LocalTourScopeActive.current
    val token = remember { Any() }
    DisposableEffect(tour, id, active) {
        if (!active) tour?.unregister(id, token)
        onDispose { tour?.unregister(id, token) }
    }
    if (tour == null || !active) this else this.onGloballyPositioned { tour.register(id, token, it.boundsInWindow(), secondary) }
}

/**
 * 主页最上面一层：欢迎页，或者正在显示的那张小纸条。每 0.3 秒看一次哪张可以出（停稳 1.2 秒、一次一张）。
 * 本身不接手指，下面的页面照样能点；点别处收起由主页最外层的 [TourController.onPress] 处理。
 */
@Composable
internal fun TourHost(wide: Boolean, touch: Boolean, modifier: Modifier = Modifier) {
    val tour = LocalTour.current ?: return
    val state by tour.state.collectAsState()
    val density = LocalDensity.current
    var host by remember { mutableStateOf(Rect.Zero) }
    Box(modifier = modifier.fillMaxSize().onGloballyPositioned { host = it.boundsInWindow() }) {
        if (!state.welcomeSeen) {
            WelcomeTour(wide = wide, onClose = tour::closeWelcome)
            return@Box
        }
        val topMargin = with(density) { 56.dp.toPx() }
        val replayTopMargin = with(density) { 4.dp.toPx() }
        val bottomMargin = with(density) { 120.dp.toPx() }
        LaunchedEffect(tour) {
            while (true) {
                delay(300L)
                val area = host
                if (area.width <= 0f) continue
                val visible = TipId.entries.filterTo(mutableSetOf()) { id ->
                    tour.targetIn(id, area, if (id == TipId.Replay) replayTopMargin else topMargin, bottomMargin) != null
                }
                tour.tick(Clock.System.now().toEpochMilliseconds(), visible)
            }
        }
        val active = tour.active
        val target = active?.let { tour.targetIn(it, host, 0f, 0f) }
        if (active != null && target != null) {
            TipLayer(
                id = active,
                secondary = target.secondary,
                target = target.rect.translate(-host.left, -host.top),
                hostSize = host.size,
                touch = touch,
                onOk = tour::dismiss,
                onBounds = { tour.tipBounds = it },
            )
        }
    }
}

@Composable
private fun TipLayer(id: TipId, secondary: Boolean, target: Rect, hostSize: Size, touch: Boolean, onOk: () -> Unit, onBounds: (Rect) -> Unit) {
    val strings = appStrings()
    val palette = radikoPalette()
    val density = LocalDensity.current
    val onStage = id == TipId.Scrub || id == TipId.Replay
    val (title, body) = when (id) {
        TipId.Scrub -> strings.tourScrubTitle to if (touch) strings.tourScrubBodyTouch else strings.tourScrubBodyMouse
        TipId.Replay -> strings.tourReplayTitle to strings.tourReplayBody
        // 还没放过歌（整档在说话、刚开播）时挂在节目旁的 ▶ 上，说的是「从这一档开头听」。
        TipId.Log -> if (secondary) strings.tourLogProgramTitle to strings.tourLogProgramBody else strings.tourLogTitle to strings.tourLogBody
        TipId.MineHold -> (if (touch) strings.tourHoldTitleTouch else strings.tourHoldTitleMouse) to strings.tourHoldBody
    }
    val ringCorner = when (id) {
        TipId.MineHold -> 16.dp
        else -> 999.dp
    }
    PulseRing(target = target, color = if (onStage) NipponColors.Gofun else palette.info, corner = ringCorner)
    if (touch && (id == TipId.Log || id == TipId.MineHold)) {
        TourFinger(center = target.center, hold = id == TipId.MineHold)
    }

    var size by remember(id) { mutableStateOf(IntSize.Zero) }
    val gap = with(density) { 14.dp.toPx() }
    val edge = with(density) { 12.dp.toPx() }
    val width = min(300.dp, with(density) { (hostSize.width - 2 * edge).toDp() })
    val below = target.bottom + gap + size.height <= hostSize.height - edge || target.top - gap - size.height < edge
    val y = if (below) target.bottom + gap else target.top - gap - size.height
    val x = (target.center.x - size.width / 2f).coerceIn(edge, max(edge, hostSize.width - edge - size.width))
    val arrowInset = with(density) { 20.dp.toPx() }
    val arrow = (target.center.x - x).coerceIn(arrowInset, max(arrowInset, size.width - arrowInset))
    val appear = remember(id) { Animatable(0f) }
    LaunchedEffect(id) { appear.animateTo(1f, tween(420, easing = RadikoMotion.EaseSlide)) }
    val rise = with(density) { 6.dp.toPx() }
    Box(
        modifier = Modifier
            .offset { IntOffset(x.roundToInt(), y.roundToInt()) }
            .width(width)
            .onSizeChanged { size = it }
            .onGloballyPositioned { onBounds(it.boundsInWindow()) }
            .graphicsLayer {
                val shown = if (size == IntSize.Zero) 0f else appear.value
                alpha = shown
                translationY = (1f - shown) * rise * (if (below) 1f else -1f)
                val scale = 0.96f + 0.04f * shown
                scaleX = scale
                scaleY = scale
            },
    ) {
        TipCard(title = title, body = body, arrowX = arrow, below = below, onOk = onOk)
    }
}

@Composable
private fun TipCard(title: String, body: String, arrowX: Float, below: Boolean, onOk: () -> Unit) {
    val strings = appStrings()
    val palette = radikoPalette()
    val frame = palette.ink.copy(alpha = 0.42f)
    val shape = RoundedCornerShape(12.dp)
    val shadow = if (palette.isDark) Color.Black.copy(alpha = 0.6f) else NipponColors.Konjyo.copy(alpha = 0.22f)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .shadow(16.dp, shape, clip = false, ambientColor = shadow, spotColor = shadow)
            .background(palette.page, shape)
            .border(1.dp, frame, shape)
            .drawWithContent {
                drawContent()
                // 指向目标的小尖角：胡粉填满、两条斜边描墨色细线，盖住底下那一段边框。
                val half = 7.dp.toPx()
                val height = 7.dp.toPx()
                val baseY = if (below) 0f else size.height
                val tipY = if (below) -height else size.height + height
                val path = Path().apply {
                    moveTo(arrowX - half, baseY)
                    lineTo(arrowX, tipY)
                    lineTo(arrowX + half, baseY)
                    close()
                }
                drawPath(path, palette.page)
                drawLine(palette.page, Offset(arrowX - half + 1f, baseY), Offset(arrowX + half - 1f, baseY), strokeWidth = 2.dp.toPx())
                val stroke = 1.dp.toPx()
                drawLine(frame, Offset(arrowX - half, baseY), Offset(arrowX, tipY), stroke)
                drawLine(frame, Offset(arrowX, tipY), Offset(arrowX + half, baseY), stroke)
            }
            .padding(start = 14.dp, end = 8.dp, top = 12.dp, bottom = 2.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(6.dp).background(palette.accent, CircleShape))
            Text(title, style = playerTextStyle(15, FontWeight.SemiBold), color = palette.ink)
        }
        Text(
            body,
            style = playerTextStyle(13, lineHeight = 1.7f),
            color = palette.ink2,
            modifier = Modifier.padding(top = 4.dp, end = 6.dp),
        )
        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
            Text(
                strings.tourGotIt,
                style = playerTextStyle(14, FontWeight.SemiBold),
                color = palette.info,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable(role = Role.Button, onClick = onOk)
                    .padding(horizontal = 6.dp, vertical = 9.dp),
            )
        }
    }
}

/** 目标外面一圈呼吸圈：2.4 秒一次，从 85% 放大到 122%、淡出。 */
@Composable
private fun PulseRing(target: Rect, color: Color, corner: Dp) {
    val density = LocalDensity.current
    val t by rememberInfiniteTransition(label = "tour_ring").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(2400, easing = LinearEasing)),
        label = "tour_ring_t",
    )
    val grow = RadikoMotion.Ease.transform(ramp(t, 0f, 0.62f))
    val alpha = ramp(t, 0f, 0.14f) - ramp(t, 0.14f, 0.62f)
    val inset = with(density) { 6.dp.toPx() }
    val box = target.inflate(inset)
    Box(
        modifier = Modifier
            .offset { IntOffset(box.left.roundToInt(), box.top.roundToInt()) }
            .size(with(density) { box.width.toDp() }, with(density) { box.height.toDp() })
            .graphicsLayer {
                val scale = 0.85f + 0.37f * grow
                scaleX = scale
                scaleY = scale
                this.alpha = alpha.coerceIn(0f, 1f)
            }
            .border(2.dp, color, RoundedCornerShape(corner)),
    )
}

/** 演示用的「手指」：半透明圆，点一下（▶）或者按住（台标格子）。 */
@Composable
private fun TourFinger(center: Offset, hold: Boolean) {
    val palette = radikoPalette()
    val density = LocalDensity.current
    val t by rememberInfiniteTransition(label = "tour_finger").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(if (hold) 4000 else 3400, easing = LinearEasing)),
        label = "tour_finger_t",
    )
    val (alpha, scale) = if (hold) {
        (ramp(t, 0.10f, 0.18f) - ramp(t, 0.48f, 0.58f)) to (1.3f - 0.38f * ramp(t, 0.10f, 0.18f))
    } else {
        (ramp(t, 0.10f, 0.22f) - ramp(t, 0.40f, 0.60f)) to (1.35f - 0.35f * ramp(t, 0.10f, 0.22f) - 0.14f * (ramp(t, 0.22f, 0.30f) - ramp(t, 0.30f, 0.40f)))
    }
    val radius = with(density) { 22.dp.toPx() }
    Box(
        modifier = Modifier
            .offset { IntOffset((center.x - radius).roundToInt(), (center.y - radius).roundToInt()) }
            .size(44.dp)
            .graphicsLayer {
                this.alpha = alpha.coerceIn(0f, 1f)
                scaleX = scale
                scaleY = scale
            }
            .background(palette.ink.copy(alpha = 0.06f), CircleShape)
            .border(2.dp, palette.ink, CircleShape),
    )
    if (hold) {
        // 按住时外面一圈慢慢扩开（像长按的进度）。
        val ringAlpha = ramp(t, 0.16f, 0.20f) * 0.9f * (1f - ramp(t, 0.20f, 0.48f))
        val ringScale = 0.8f + 1.1f * RadikoMotion.Ease.transform(ramp(t, 0.16f, 0.48f))
        Box(
            modifier = Modifier
                .offset { IntOffset((center.x - radius).roundToInt(), (center.y - radius).roundToInt()) }
                .size(44.dp)
                .graphicsLayer {
                    this.alpha = ringAlpha
                    scaleX = ringScale
                    scaleY = ringScale
                }
                .border(2.dp, palette.info, CircleShape),
        )
    }
}

/** t 在 [from, to] 里走到哪了（0–1）。 */
private fun ramp(t: Float, from: Float, to: Float): Float = ((t - from) / (to - from)).coerceIn(0f, 1f)

// ───── 欢迎页 ─────

@Composable
internal fun WelcomeTour(wide: Boolean, onClose: () -> Unit) {
    val strings = appStrings()
    val palette = radikoPalette()
    val scope = rememberCoroutineScope()
    val shown = remember { Animatable(0f) }
    LaunchedEffect(Unit) { shown.animateTo(1f, tween(360, easing = RadikoMotion.Ease)) }
    var leaving by remember { mutableStateOf(false) }
    val close: () -> Unit = {
        if (!leaving) {
            leaving = true
            scope.launch {
                shown.animateTo(0f, tween(200))
                onClose()
            }
        }
    }
    val items: List<Triple<@Composable () -> Unit, String, String>> = listOf(
        Triple({ LiveDemo() }, strings.tourLiveTitle, strings.tourLiveBody),
        Triple({ SongDemo() }, strings.tourSongTitle, strings.tourSongBody),
        Triple({ SearchDemo() }, strings.tourSearchTitle, strings.tourSearchBody),
        Triple({ LibraryDemo() }, strings.tourLibraryTitle, strings.tourLibraryBody),
    )
    Box(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = shown.value }
            .background(if (wide) palette.page.copy(alpha = 0.4f) else palette.page)
            // 欢迎页盖着的时候，下面的主页不接手指。
            .pointerInput(Unit) { awaitEachGesture { awaitFirstDown(requireUnconsumed = false) } },
    ) {
        if (wide) {
            val shape = RoundedCornerShape(20.dp)
            val shadow = if (palette.isDark) Color.Black.copy(alpha = 0.6f) else NipponColors.Konjyo.copy(alpha = 0.24f)
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(32.dp)
                    .widthIn(max = 760.dp)
                    .fillMaxWidth()
                    .shadow(18.dp, shape, clip = false, ambientColor = shadow, spotColor = shadow)
                    .background(palette.page, shape)
                    .border(1.dp, palette.lineStrong, shape)
                    .padding(start = 44.dp, end = 44.dp, top = 40.dp, bottom = 32.dp),
            ) {
                WelcomeHeader()
                Column(modifier = Modifier.padding(top = 30.dp), verticalArrangement = Arrangement.spacedBy(26.dp)) {
                    items.chunked(2).forEachIndexed { row, pair ->
                        Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                            pair.forEachIndexed { column, (demo, title, body) ->
                                WelcomeItem(row * 2 + column, demo, title, body, Modifier.weight(1f))
                            }
                        }
                    }
                }
                Row(modifier = Modifier.padding(top = 34.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    WelcomeStart(onClick = close, modifier = Modifier.width(200.dp).height(48.dp))
                    Text(strings.tourAgainNote, style = playerTextStyle(12), color = palette.ink3)
                }
            }
        } else {
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .heightIn(min = maxHeight)
                        .statusBarsPadding()
                        .navigationBarsPadding()
                        .padding(start = 24.dp, end = 24.dp, top = 48.dp, bottom = 28.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column {
                        WelcomeHeader()
                        Column(modifier = Modifier.padding(top = 32.dp), verticalArrangement = Arrangement.spacedBy(22.dp)) {
                            items.forEachIndexed { index, (demo, title, body) -> WelcomeItem(index, demo, title, body) }
                        }
                    }
                    Column(modifier = Modifier.padding(top = 32.dp)) {
                        WelcomeStart(onClick = close, modifier = Modifier.fillMaxWidth().height(50.dp))
                        Text(
                            strings.tourAgainNote,
                            style = playerTextStyle(12),
                            color = palette.ink3,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun WelcomeHeader() {
    val strings = appStrings()
    val palette = radikoPalette()
    Image(painter = painterResource(Res.drawable.logo1), contentDescription = "Radikall", modifier = Modifier.height(30.dp))
    Text(strings.tourWelcomeTitle, style = playerTextStyle(30, FontWeight.Bold, lineHeight = 1.33f), color = palette.ink, modifier = Modifier.padding(top = 22.dp))
    Text(strings.tourWelcomeSubtitle, style = playerTextStyle(14), color = palette.ink2, modifier = Modifier.padding(top = 6.dp))
}

/** 一条：左边小动画，右边标题和说明；依次淡入、从下面浮上来 8dp。 */
@Composable
private fun WelcomeItem(index: Int, demo: @Composable () -> Unit, title: String, body: String, modifier: Modifier = Modifier) {
    val palette = radikoPalette()
    val density = LocalDensity.current
    val enter = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        delay(120L + index * 60L)
        enter.animateTo(1f, tween(560, easing = RadikoMotion.EaseSlide))
    }
    Row(
        modifier = modifier.graphicsLayer {
            alpha = enter.value
            translationY = (1f - enter.value) * with(density) { 8.dp.toPx() }
        },
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        demo()
        Column(modifier = Modifier.weight(1f).padding(top = 1.dp)) {
            Text(title, style = playerTextStyle(16, FontWeight.SemiBold), color = palette.ink)
            Text(body, style = playerTextStyle(13, lineHeight = 1.7f), color = palette.ink2, modifier = Modifier.padding(top = 4.dp))
        }
    }
}

@Composable
private fun WelcomeStart(onClick: () -> Unit, modifier: Modifier) {
    val strings = appStrings()
    val palette = radikoPalette()
    val interaction = remember { MutableInteractionSource() }
    val frame = animatedFrame(interaction, restColor = palette.ink, hoverScale = 1.03f, pressScale = 0.97f)
    Box(
        modifier = modifier
            .scaled(frame.scale)
            .clip(RoundedCornerShape(50))
            .background(palette.ink)
            .hoverIfSupported(interaction)
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(strings.tourStart, style = playerTextStyle(16, FontWeight.SemiBold), color = palette.page)
    }
}

private val DemoWidth = 112.dp
private val DemoHeight = 76.dp

@Composable
private fun demoClock(durationMillis: Int): Float {
    val t by rememberInfiniteTransition(label = "tour_demo").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(durationMillis, easing = LinearEasing)),
        label = "tour_demo_t",
    )
    return t
}

@Composable
private fun FramedDemo(content: @Composable BoxScope.() -> Unit) {
    val palette = radikoPalette()
    val shape = RoundedCornerShape(12.dp)
    Box(
        modifier = Modifier
            .size(DemoWidth, DemoHeight)
            .clip(shape)
            .background(palette.page)
            .border(1.dp, palette.lineStrong, shape),
    ) { content() }
}

/** 蓝色舞台上的小进度条：圆点往回拖，舞台变成韓紅花；拖回来又变蓝。 */
@Composable
private fun LiveDemo() {
    val strings = appStrings()
    val palette = radikoPalette()
    val t = demoClock(6000)
    val red = ramp(t, 0.20f, 0.28f) - ramp(t, 0.70f, 0.78f)
    val back = RadikoMotion.EaseSlide.transform(ramp(t, 0.08f, 0.24f)) - RadikoMotion.EaseSlide.transform(ramp(t, 0.70f, 0.84f))
    val liveAlpha = 1f - ramp(t, 0.20f, 0.26f) + ramp(t, 0.72f, 0.78f)
    val replayAlpha = ramp(t, 0.22f, 0.28f) - ramp(t, 0.70f, 0.76f)
    Box(
        modifier = Modifier
            .size(DemoWidth, DemoHeight)
            .clip(RoundedCornerShape(12.dp))
            .background(lerp(palette.stage, palette.replay, red.coerceIn(0f, 1f))),
    ) {
        DemoLabel(strings.tourDemoLive, Modifier.graphicsLayer { alpha = liveAlpha.coerceIn(0f, 1f) })
        DemoLabel(strings.tourDemoReplay, Modifier.graphicsLayer { alpha = replayAlpha.coerceIn(0f, 1f) })
        val trackColor = NipponColors.Gofun.copy(alpha = 0.28f)
        Box(Modifier.align(Alignment.BottomStart).padding(start = 10.dp, bottom = 17.dp).size(92.dp, 3.dp).background(trackColor, RoundedCornerShape(2.dp)))
        val fill = 78.dp - 46.dp * back
        Box(Modifier.align(Alignment.BottomStart).padding(start = 10.dp, bottom = 17.dp).size(fill, 3.dp).background(NipponColors.Gofun, RoundedCornerShape(2.dp)))
        Box(Modifier.align(Alignment.BottomStart).offset(x = 10.dp + fill - 5.dp, y = (-13.5).dp).size(10.dp).background(NipponColors.Gofun, CircleShape))
    }
}

@Composable
private fun DemoLabel(text: String, modifier: Modifier) {
    Row(
        modifier = modifier.padding(start = 10.dp, top = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(Modifier.size(5.dp).background(NipponColors.Gofun, CircleShape))
        Text(text, style = playerTextStyle(11, FontWeight.SemiBold), color = NipponColors.Gofun, maxLines = 1)
    }
}

/** 日志里的一行：▶ 被点一下。 */
@Composable
private fun SongDemo() {
    val palette = radikoPalette()
    val t = demoClock(3200)
    val on = (ramp(t, 0.30f, 0.36f) - ramp(t, 0.70f, 0.80f)).coerceIn(0f, 1f)
    val tapAlpha = ramp(t, 0.24f, 0.30f) * 0.9f * (1f - ramp(t, 0.30f, 0.52f))
    val tapScale = 0.5f + 0.5f * ramp(t, 0.24f, 0.30f) + 0.7f * ramp(t, 0.30f, 0.52f)
    FramedDemo {
        Column(modifier = Modifier.padding(start = 12.dp, top = 11.dp)) {
            Text("11:21", style = playerTextStyle(11), color = palette.ink2, maxLines = 1)
            Text("晴天", style = playerTextStyle(14, FontWeight.SemiBold), color = palette.ink, maxLines = 1, modifier = Modifier.padding(top = 1.dp))
            Text("JAY CHOU", style = playerTextStyle(10), color = palette.ink2, maxLines = 1)
        }
        val circle = Modifier.align(Alignment.CenterEnd).padding(end = 12.dp).size(30.dp)
        Box(
            modifier = circle.border(if (on > 0.5f) 1.5.dp else 1.dp, lerp(palette.lineStrong, palette.accent, on), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(PlayerIcons.Play, contentDescription = null, tint = lerp(palette.ink, palette.accent, on), modifier = Modifier.size(11.dp))
        }
        Box(
            modifier = circle
                .graphicsLayer {
                    alpha = tapAlpha
                    scaleX = tapScale
                    scaleY = tapScale
                }
                .border(2.dp, palette.info, CircleShape),
        )
    }
}

/** 搜索框里「山下达郎」换成日文写法「山下達郎」，下面出来结果。 */
@Composable
private fun SearchDemo() {
    val palette = radikoPalette()
    val density = LocalDensity.current
    val t = demoClock(5000)
    val first = (1f - ramp(t, 0.34f, 0.42f) + ramp(t, 0.92f, 1f)).coerceIn(0f, 1f)
    val second = (ramp(t, 0.36f, 0.44f) - ramp(t, 0.90f, 0.98f)).coerceIn(0f, 1f)
    val result = (ramp(t, 0.48f, 0.56f) - ramp(t, 0.90f, 0.98f)).coerceIn(0f, 1f)
    val lift = with(density) { 4.dp.toPx() }
    FramedDemo {
        Row(
            modifier = Modifier
                .padding(start = 10.dp, end = 10.dp, top = 12.dp)
                .fillMaxWidth()
                .height(28.dp)
                .border(1.dp, palette.lineStrong, RoundedCornerShape(50))
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(PlayerIcons.Search, contentDescription = null, tint = palette.ink3, modifier = Modifier.size(13.dp))
            Box(modifier = Modifier.padding(start = 6.dp)) {
                Text("山下达郎", style = playerTextStyle(12.5.sp), color = palette.ink, maxLines = 1, modifier = Modifier.graphicsLayer { alpha = first })
                Text(
                    "山下達郎",
                    style = playerTextStyle(12.5.sp),
                    color = palette.info,
                    maxLines = 1,
                    modifier = Modifier.graphicsLayer {
                        alpha = second
                        translationY = (1f - ramp(t, 0.36f, 0.44f)) * lift
                    },
                )
            }
        }
        Column(
            modifier = Modifier
                .padding(start = 12.dp, end = 10.dp, top = 46.dp)
                .graphicsLayer {
                    alpha = result
                    translationY = (1f - ramp(t, 0.48f, 0.56f)) * lift
                },
        ) {
            Text("サンデー・ソングブック", style = playerTextStyle(10.5.sp), color = palette.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("TOKYO FM", style = playerTextStyle(10.5.sp), color = palette.ink2, maxLines = 1)
        }
    }
}

/** ☆ 和铃铛亮起来，底下的分区导航停在「我的」。 */
@Composable
private fun LibraryDemo() {
    val strings = appStrings()
    val palette = radikoPalette()
    val t = demoClock(5000)
    val star = (ramp(t, 0.18f, 0.26f) - ramp(t, 0.88f, 0.96f)).coerceIn(0f, 1f)
    val bell = (ramp(t, 0.40f, 0.48f) - ramp(t, 0.88f, 0.96f)).coerceIn(0f, 1f)
    val me = 0.45f + 0.55f * (ramp(t, 0.60f, 0.68f) - ramp(t, 0.92f, 1f)).coerceIn(0f, 1f)
    FramedDemo {
        Row(
            modifier = Modifier.align(Alignment.TopCenter).padding(top = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            DemoIcon(PlayerIcons.Star, PlayerIcons.StarFilled, star, onColor = palette.accent, filledBackground = false)
            DemoIcon(PlayerIcons.Bell, PlayerIcons.BellFilled, bell, onColor = palette.page, filledBackground = true)
        }
        // 三格平分：英文「Stations / Search / Library」也挤得下（字再小一号），放不下的收成省略号，不叠在一起。
        val labels = listOf(strings.tabRadio, strings.tabSearch, strings.tabMine)
        val labelSize = if (labels.sumOf { it.length } > 12) 8.5.sp else 10.sp
        Row(
            modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(start = 4.dp, end = 4.dp, bottom = 5.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            labels.forEachIndexed { index, label ->
                val mine = index == 2
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f).graphicsLayer { alpha = if (mine) me else 1f }) {
                    Text(
                        label,
                        style = playerTextStyle(labelSize, if (mine) FontWeight.SemiBold else FontWeight.Normal),
                        color = if (mine) palette.ink else palette.ink3,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Box(Modifier.padding(top = 2.dp).size(3.dp).background(if (mine) palette.accent else Color.Transparent, CircleShape))
                }
            }
        }
    }
}

@Composable
private fun DemoIcon(
    rest: androidx.compose.ui.graphics.vector.ImageVector,
    filled: androidx.compose.ui.graphics.vector.ImageVector,
    on: Float,
    onColor: Color,
    filledBackground: Boolean,
) {
    val palette = radikoPalette()
    Box(modifier = Modifier.size(32.dp).border(1.dp, palette.lineStrong, CircleShape), contentAlignment = Alignment.Center) {
        Icon(rest, contentDescription = null, tint = palette.ink2, modifier = Modifier.size(16.dp))
        Box(
            modifier = Modifier
                .size(32.dp)
                .graphicsLayer {
                    alpha = on
                    val scale = 0.7f + 0.3f * on
                    scaleX = scale
                    scaleY = scale
                }
                .then(
                    if (filledBackground) {
                        Modifier.background(palette.info, CircleShape)
                    } else {
                        Modifier.background(palette.page, CircleShape).border(1.5.dp, palette.accent, CircleShape)
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(filled, contentDescription = null, tint = onColor, modifier = Modifier.size(16.dp))
        }
    }
}

// ───── 进度条上的演示 ─────

/**
 * 进度条上的演示：一个半透明的「手指」按住圆点往回拖一段（7 秒一次），幽灵圆点和气泡跟着走。
 * 只是演示，不改变播放；画在进度条那一块里（坐标按进度条的宽度算）。
 */
@Composable
internal fun ScrubDemo(from: Float, to: Float, trackWidth: Int, bubble: ScrubBubble?, colors: HeroColors, touch: Boolean) {
    val density = LocalDensity.current
    val t = demoClock(7000)
    val move = RadikoMotion.EaseSlide.transform(ramp(t, 0.14f, 0.44f))
    val fraction = from + (to - from) * move
    val shown = (ramp(t, 0.08f, 0.14f) - ramp(t, 0.70f, 0.78f)).coerceIn(0f, 1f)
    val bubbleShown = (ramp(t, 0.20f, 0.28f) - ramp(t, 0.70f, 0.78f)).coerceIn(0f, 1f)
    val x = trackWidth * fraction
    val centerY = with(density) { 15.dp.toPx() }
    val thumb = with(density) { 12.dp.toPx() }
    Box(
        modifier = Modifier
            .offset { IntOffset((x - thumb).roundToInt(), (centerY - thumb).roundToInt()) }
            .size(24.dp)
            .graphicsLayer {
                alpha = shown
                val scale = 0.6f + 0.4f * ramp(t, 0.08f, 0.14f)
                scaleX = scale
                scaleY = scale
            }
            .shadow(4.dp, CircleShape, clip = false)
            .background(colors.ink, CircleShape),
    )
    if (touch) {
        val finger = with(density) { 22.dp.toPx() }
        Box(
            modifier = Modifier
                .offset { IntOffset((x - finger).roundToInt(), (centerY - finger).roundToInt()) }
                .size(44.dp)
                .graphicsLayer {
                    alpha = (ramp(t, 0.06f, 0.12f) - ramp(t, 0.70f, 0.78f)).coerceIn(0f, 1f)
                    val scale = 1.3f - 0.3f * ramp(t, 0.06f, 0.12f)
                    scaleX = scale
                    scaleY = scale
                }
                .background(NipponColors.Gofun.copy(alpha = 0.24f), CircleShape)
                .border(2.dp, NipponColors.Gofun, CircleShape),
        )
    }
    if (bubble != null) {
        var bubbleSize by remember { mutableStateOf(IntSize.Zero) }
        val gap = with(density) { (if (touch) 29.dp else 4.dp).toPx() }
        Column(
            modifier = Modifier
                .offset { IntOffset((x - bubbleSize.width * to).roundToInt(), (-bubbleSize.height - gap).roundToInt()) }
                .onSizeChanged { bubbleSize = it }
                .graphicsLayer {
                    alpha = if (bubbleSize == IntSize.Zero) 0f else bubbleShown
                    translationY = (1f - ramp(t, 0.20f, 0.28f)) * with(density) { 4.dp.toPx() }
                }
                .widthIn(max = 260.dp)
                .background(colors.ink, RoundedCornerShape(10.dp))
                .padding(horizontal = 11.dp, vertical = 7.dp),
            verticalArrangement = Arrangement.spacedBy(1.dp),
        ) {
            Text(bubble.time, style = playerTextStyle(15, FontWeight.SemiBold), color = colors.background, maxLines = 1)
            bubble.song?.let { Text(it, style = playerTextStyle(12), color = colors.background, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            Text(bubble.note, style = playerTextStyle(12), color = colors.background, maxLines = 1)
        }
    }
}

// ───── 写在页面里的提示 ─────

/** 搜索页还没输入时最上面的提示：点例子就搜；搜过一次或点 ✕ 以后不再出现。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SearchHint(onTry: (String) -> Unit, onClose: () -> Unit, modifier: Modifier = Modifier) {
    val strings = appStrings()
    val palette = radikoPalette()
    val shape = RoundedCornerShape(12.dp)
    Box(modifier = modifier.fillMaxWidth().border(1.dp, palette.lineStrong, shape)) {
        Column(modifier = Modifier.padding(start = 16.dp, end = 44.dp, top = 14.dp, bottom = 14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.size(6.dp).background(palette.accent, CircleShape))
                Text(strings.tourSearchHintTitle, style = playerTextStyle(15, FontWeight.SemiBold), color = palette.ink)
            }
            Text(strings.tourSearchHintBody, style = playerTextStyle(13, lineHeight = 1.7f), color = palette.ink2, modifier = Modifier.padding(top = 5.dp))
            FlowRow(
                modifier = Modifier.padding(top = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                strings.tourSearchExamples.forEach { example ->
                    val interaction = remember { MutableInteractionSource() }
                    val frame = animatedFrame(interaction, restColor = palette.lineStrong)
                    Box(
                        modifier = Modifier
                            .height(32.dp)
                            .scaled(frame.scale)
                            .clip(RoundedCornerShape(50))
                            .border(1.dp, frame.border, RoundedCornerShape(50))
                            .hoverIfSupported(interaction)
                            .clickable(interactionSource = interaction, indication = null, role = Role.Button) { onTry(example) }
                            .padding(horizontal = 14.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(example, style = playerTextStyle(13, FontWeight.Medium), color = palette.info, maxLines = 1)
                    }
                }
            }
        }
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(6.dp)
                .size(36.dp)
                .clip(CircleShape)
                .clickable(role = Role.Button, onClick = onClose)
                .semantics { contentDescription = strings.tourCloseHint },
            contentAlignment = Alignment.Center,
        ) {
            Icon(PlayerIcons.Close, contentDescription = null, tint = palette.ink3, modifier = Modifier.size(13.dp))
        }
    }
}

/** 「我的」里还没有内容的一节：虚线细框里写怎么用（空的地方直接教，不用小纸条）。 */
@Composable
internal fun TourEmptyHint(text: String, icons: List<androidx.compose.ui.graphics.vector.ImageVector>, modifier: Modifier = Modifier) {
    val palette = radikoPalette()
    val dash = palette.ink.copy(alpha = if (palette.isDark) 0.30f else 0.28f)
    Row(
        modifier = modifier
            .padding(top = 12.dp)
            .fillMaxWidth()
            .drawWithContent {
                drawContent()
                val stroke = 1.dp.toPx()
                drawRoundRect(
                    color = dash,
                    topLeft = Offset(stroke / 2f, stroke / 2f),
                    size = Size(size.width - stroke, size.height - stroke),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(12.dp.toPx()),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(
                        width = stroke,
                        pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx())),
                    ),
                )
            }
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            icons.forEach { icon ->
                Box(modifier = Modifier.size(36.dp).border(1.dp, palette.lineStrong, CircleShape), contentAlignment = Alignment.Center) {
                    Icon(icon, contentDescription = null, tint = palette.ink2, modifier = Modifier.size(17.dp))
                }
            }
        }
        Text(text, style = playerTextStyle(13.5.sp, lineHeight = 1.7f), color = palette.ink2, modifier = Modifier.weight(1f))
    }
}
