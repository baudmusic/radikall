package com.radiko.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import coil3.SingletonImageLoader
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import com.radiko.i18n.posterStrings
import com.radiko.platform.ConnectionType
import com.radiko.platform.PlatformConnectionInfo
import com.radiko.posters.Poster
import com.radiko.subtitles.TranslateKind
import com.radiko.translate.TextFormat
import com.radiko.ui.theme.radikoPalette
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** 官方海报的宽高比。 */
internal const val POSTER_RATIO = 656f / 240f

/** 桌面上海报多宽；手机上占满一行。 */
private val WIDE_POSTER = 404.dp
private val WIDE_SPINE = 58.dp

/** 平时底下那根线左端的红色小段，和小节标题一样长。 */
private val TICK = 28.dp
private const val PULL_MS = 620
private const val AHEAD_MS = 1_500L

/**
 * 首页的唱片架（canvas「Radikall 首页海报 构思」甲）：平时只有一排竖着的名字，像唱片的侧脊，不自己动。
 * 点一张，海报从缝里抽出来；桌面上别的还立在两边，手机上别的收进底下那根线，抽出来以后左右滑换一张，红色小段一起走。
 * 再点一下，打开特集或播客。Web 端是 posters/PosterShelf.tsx。
 */
@Composable
internal fun PosterShelf(list: List<Poster>, seen: Set<String>, wide: Boolean, onSeen: (String) -> Unit, onOpen: (Poster) -> Unit, modifier: Modifier = Modifier) {
    // 名单晚到时平滑地撑开，下面的电台慢慢让开。
    AnimatedVisibility(list.isNotEmpty(), modifier, enter = expandVertically(tween(420, easing = RadikoMotion.EaseSlide)) + fadeIn(tween(320, delayMillis = 80)), exit = fadeOut(tween(160)) + shrinkVertically(tween(300))) {
        if (list.isNotEmpty()) BoxWithConstraints(Modifier.fillMaxWidth()) { Shelf(list, seen, wide, maxWidth, onSeen, onOpen) }
    }
}

@Composable
private fun Shelf(list: List<Poster>, seen: Set<String>, wide: Boolean, width: Dp, onSeen: (String) -> Unit, onOpen: (Poster) -> Unit) {
    val palette = radikoPalette()
    val copy = posterStrings()
    val haptic = rememberTouchHaptic()
    val scope = rememberCoroutineScope()
    var openId by remember { mutableStateOf<String?>(null) }
    val index = list.indexOfFirst { it.id == openId }
    val open = list.getOrNull(index)
    // 收起时说明那一行还要慢慢合上：先留着刚才的字。
    var last by remember { mutableStateOf(open) }
    if (open != null) last = open

    fun pull(poster: Poster) {
        haptic()
        openId = poster.id
        onSeen(poster.id)
    }
    fun enter(poster: Poster) {
        haptic()
        onOpen(poster)
    }

    // 不是按流量算的网络：架子摆好以后，趁空把图都先下好（一共不到 1 MB），一抽就有。
    // 一张下好、放进缝里，再下一张：九张挤在一起解码、一起淡入，正好赶上刚打开时的第一下，会卡。
    var ahead by remember(list) { mutableIntStateOf(0) }
    val context = LocalPlatformContext.current
    LaunchedEffect(list) {
        if (PlatformConnectionInfo.currentConnectionType() == ConnectionType.CELLULAR) return@LaunchedEffect
        delay(AHEAD_MS)
        list.forEach { poster ->
            SingletonImageLoader.get(context).execute(ImageRequest.Builder(context).data(poster.imageUrl).build())
            ahead++
        }
    }

    val posterWidth = if (wide) WIDE_POSTER else width
    val height = posterWidth / POSTER_RATIO

    // ───── 手机上左右滑：抽出来以后，上面盖一层能滑的 ─────
    var sliding by remember { mutableStateOf(false) }
    LaunchedEffect(open != null, wide) {
        sliding = false
        if (wide || open == null) return@LaunchedEffect
        delay(PULL_MS + 20L)
        sliding = true
    }
    // 盖上去时就停在抽出来的那一张：两层一模一样，看不出换了。
    val pager = if (!wide && sliding && open != null) key("slide") { rememberPagerState(initialPage = index) { list.size } } else null
    LaunchedEffect(pager, list) {
        if (pager == null) return@LaunchedEffect
        snapshotFlow { pager.settledPage }.collect { page ->
            val poster = list.getOrNull(page) ?: return@collect
            if (poster.id != openId && openId != null) {
                haptic()
                openId = poster.id
                onSeen(poster.id)
            }
        }
    }

    Column(Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 8.dp).semantics { contentDescription = copy.shelf }) {
        Box(Modifier.fillMaxWidth().height(height)) {
            Row(Modifier.fillMaxSize().clipToBounds()) {
                list.forEachIndexed { at, poster ->
                    val on = at == index
                    val target = if (wide) (if (on) WIDE_POSTER else WIDE_SPINE) else if (open == null) width / list.size else if (on) width else 0.dp
                    Spine(
                        poster = poster,
                        label = if (on) copy.open(poster.spine) else copy.pull(poster.spine),
                        width = target,
                        poster404 = posterWidth,
                        height = height,
                        on = on,
                        hidden = !wide && open != null && !on,
                        first = at == 0,
                        // 抽出来的那张和它两边的先下好，滑过去时就有。
                        wanted = at < ahead || on || (open != null && at in index - 1..index + 1),
                        fresh = poster.id !in seen,
                        still = pager != null,
                        onClick = { if (on) enter(poster) else pull(poster) },
                    )
                }
            }
            if (pager != null) {
                HorizontalPager(pager, Modifier.fillMaxSize().background(palette.page), pageSpacing = 12.dp, beyondViewportPageCount = 1, key = { list[it].id }) { page ->
                    val poster = list[page]
                    Box(
                        Modifier.fillMaxSize().semantics { contentDescription = copy.open(poster.spine) }.clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, role = Role.Button) {
                            if (page == pager.currentPage) enter(poster) else scope.launch { pager.animateScrollToPage(page) }
                        },
                    ) { PosterArt(poster, wanted = true) }
                }
            }
        }
        // 架子的搁板：和小节标题下面那根线是同一种。
        val tickLeft = animateDpAsState(if (open == null) 0.dp else if (wide) WIDE_SPINE * index else width / list.size * index, tween(if (pager != null) 0 else PULL_MS, easing = RadikoMotion.EaseSlide), label = "shelf_tick")
        val tickWidth by animateDpAsState(if (open == null || wide) TICK else width / list.size, tween(PULL_MS, easing = RadikoMotion.EaseSlide), label = "shelf_tick_width")
        Box(
            Modifier.fillMaxWidth().height(1.dp).drawBehind {
                drawRect(palette.ink)
                val left = if (pager != null) (pager.currentPage + pager.currentPageOffsetFraction) * size.width / list.size else tickLeft.value.toPx()
                drawRect(palette.accent, Offset(left, -1.dp.toPx()), Size(tickWidth.toPx(), 3.dp.toPx()))
            },
        )

        // ───── 说明那一行：开着「译」时是译文 ─────
        val shown = last
        val translate = rememberTranslate()
        val auto = translate.auto(TranslateKind.Discover)
        val source = shown?.let { "${it.name}｜-" }
        WantTexts(translate, auto && open != null, TextFormat.Part, "", remember(source) { listOfNotNull(source) })
        val translated = if (auto && source != null) chapterText(translate.text(TextFormat.Part, source))?.title else null
        AnimatedVisibility(
            open != null,
            enter = expandVertically(tween(520, easing = RadikoMotion.EaseSlide)) + fadeIn(tween(360)),
            exit = shrinkVertically(tween(420, easing = RadikoMotion.EaseSlide)) + fadeOut(tween(200)),
        ) {
            Row(
                Modifier.fillMaxWidth().then(if (wide) Modifier.startingAt(tickLeft) else Modifier).height(42.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                val nameClick = remember { MutableInteractionSource() }
                val ink = animatedHoverTint(nameClick, rest = palette.ink)
                Row(
                    Modifier.then(if (wide) Modifier.widthIn(max = 520.dp) else Modifier.weight(1f)).height(42.dp).hoverIfSupported(nameClick)
                        .clickable(interactionSource = nameClick, indication = null, role = Role.Button) { open?.let { enter(it) } },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    AnimatedContent(translated ?: shown?.name.orEmpty(), Modifier.weight(1f, fill = false), transitionSpec = { fadeIn(tween(240)).togetherWith(fadeOut(tween(120))).using(null) }, label = "shelf_name") {
                        Text(it, style = playerTextStyle(13), color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Icon(PlayerIcons.ChevronRight, contentDescription = null, tint = palette.ink2, modifier = Modifier.size(14.dp))
                }
                TextLink(copy.putBack, size = 13, height = 42.dp, color = palette.ink2) {
                    haptic()
                    openId = null
                }
            }
        }
    }
}

/**
 * 一条侧脊。抽出来时它变宽，别的变窄；海报一直按整张的大小摆在中间，像从缝里露出来。
 * 三个动画的值都是排版、画的时候才读：动画时只重新摆，不重组（以前每一帧九条都要重组一遍，刚打开软件时很卡）。
 */
@Composable
private fun Spine(poster: Poster, label: String, width: Dp, poster404: Dp, height: Dp, on: Boolean, hidden: Boolean, first: Boolean, wanted: Boolean, fresh: Boolean, still: Boolean, onClick: () -> Unit) {
    val palette = radikoPalette()
    val interaction = remember { MutableInteractionSource() }
    // 上面盖着能滑的那一层时，底下直接换好，看不见。
    val spec = tween<Dp>(if (still) 0 else PULL_MS, easing = RadikoMotion.EaseSlide)
    val wide = animateDpAsState(width, spec, label = "spine_width")
    val art = animateFloatAsState(if (on) 1f else 0f, tween(380, easing = RadikoMotion.Ease), label = "spine_art")
    val name = animateFloatAsState(if (on || hidden) 0f else 1f, tween(280, easing = RadikoMotion.Ease), label = "spine_name")
    val ink = animatedHoverTint(interaction, rest = palette.ink)
    val lift = animatedPressScale(interaction, hoverScale = 1f, pressScale = 0.96f)
    Box(
        Modifier.wideAs(wide).height(height).clipToBounds()
            .drawBehind {
                val line = 1.dp.toPx()
                val edge = palette.lineStrong.copy(alpha = palette.lineStrong.alpha * name.value)
                drawLine(edge, Offset(size.width - line / 2, 0f), Offset(size.width - line / 2, size.height), line)
                if (first) drawLine(edge, Offset(line / 2, 0f), Offset(line / 2, size.height), line)
            }
            .hoverIfSupported(interaction)
            .semantics { contentDescription = label }
            .clickable(interactionSource = interaction, indication = null, enabled = !hidden, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.requiredWidth(poster404).height(height).graphicsLayer { alpha = art.value }) { PosterArt(poster, wanted) }
        // 淡完了也留着（透明的不画）：动到一半九条一起拆掉，会顿一下。
        Box(Modifier.fillMaxSize().padding(top = NAME_TOP, bottom = NAME_BOTTOM).graphicsLayer { alpha = name.value }.scaled(lift), contentAlignment = Alignment.TopCenter) { VerticalName(poster.spine, ink, height) }
        if (fresh) Box(Modifier.align(Alignment.TopCenter).padding(top = 5.dp).size(5.dp).graphicsLayer { alpha = name.value }.background(palette.accent, CircleShape))
    }
}

/** 宽度按 [width] 此刻的值。排版时才读，动画时不重组。 */
private fun Modifier.wideAs(width: State<Dp>): Modifier = layout { measurable, constraints ->
    val across = width.value.roundToPx().coerceIn(constraints.minWidth, constraints.maxWidth)
    val placeable = measurable.measure(constraints.copy(minWidth = across, maxWidth = across))
    layout(across, placeable.height) { placeable.place(0, 0) }
}

/** 左边让出 [start]，剩下的给内容。同样是排版时才读。 */
private fun Modifier.startingAt(start: State<Dp>): Modifier = layout { measurable, constraints ->
    val left = start.value.roundToPx().coerceAtLeast(0)
    val placeable = measurable.measure(constraints.offset(horizontal = -left))
    layout(placeable.width + left, placeable.height) { placeable.place(left, 0) }
}

/** 一张海报。图还没到（或者下不来）时，纸上先有名字；要过一次的图留着。 */
@Composable
private fun PosterArt(poster: Poster, wanted: Boolean) {
    val palette = radikoPalette()
    val kept = remember(poster.id) { booleanArrayOf(false) }
    if (wanted) kept[0] = true
    Box(Modifier.fillMaxSize().background(palette.page), contentAlignment = Alignment.Center) {
        Text(poster.spine, style = playerTextStyle(20, FontWeight.Bold, 1.4f), color = palette.ink, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 24.dp))
        if (kept[0]) AsyncImage(poster.imageUrl, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
    }
}

// 不用 \w：Android 上它连日文也算进去，整句话就成了一个「英文词」。
private val PIECES = Regex("\\d+|[A-Za-z][A-Za-z0-9_'’&.\\-]*|\\s+|.")

/** 竖着写时要躺倒的符号。 */
private const val LYING = "ー〜～―—–-（）()「」『』【】［］〈〉《》…："

/** 名字上下各留多少。 */
private val NAME_TOP = 14.dp
private val NAME_BOTTOM = 4.dp

/** 排好的一段：[lies] 的顺时针躺倒，[x]、[y] 是它（躺倒以后）的左上角。 */
private class NamePiece(val text: TextLayoutResult, val lies: Boolean, val x: Int, val y: Int)

private class NameLayout(val pieces: List<NamePiece>, val width: Int, val height: Int)

/**
 * 竖着写的名字：汉字、假名一个字一格，两位以内的数字横着放在一格里，英文整段横躺；一列放不下就往左另起一列，最多两列。
 * 整个名字排好一次、画在一起：一个字一个 Text 的话，九条要近百个，摆出来和抽动时都慢。
 */
@Composable
private fun VerticalName(text: String, color: Color, height: Dp) {
    val style = playerTextStyle(12, FontWeight.Medium, 1.2f)
    val measurer = rememberTextMeasurer(cacheSize = 0)
    val density = LocalDensity.current
    val name = remember(text, style, measurer, density, height) { layOutName(text, style, measurer, density, height) }
    Spacer(
        Modifier.layout { measurable, _ ->
            val placeable = measurable.measure(Constraints.fixed(name.width, name.height))
            layout(name.width, name.height) { placeable.place(0, 0) }
        }.drawBehind {
            name.pieces.forEach { piece ->
                val wide = piece.text.size.width.toFloat()
                val tall = piece.text.size.height.toFloat()
                if (piece.lies) {
                    withTransform({
                        translate((piece.x + ((tall - wide) / 2f).roundToInt()).toFloat(), (piece.y + ((wide - tall) / 2f).roundToInt()).toFloat())
                        rotate(90f, Offset(wide / 2f, tall / 2f))
                    }) { drawText(piece.text, color) }
                } else {
                    drawText(piece.text, color, Offset(piece.x.toFloat(), piece.y.toFloat()))
                }
            }
        },
    )
}

private fun layOutName(text: String, style: TextStyle, measurer: TextMeasurer, density: Density, height: Dp): NameLayout = with(density) {
    val cell = 13.5.dp.roundToPx()
    val column = 16.dp.roundToPx()
    val gap = 1.dp.roundToPx()
    val room = height.roundToPx() - NAME_TOP.roundToPx() - NAME_BOTTOM.roundToPx()

    class Cell(val text: TextLayoutResult?, val lies: Boolean, val top: Int, val step: Int)
    val columns = mutableListOf(mutableListOf<Cell>())
    var y = 0
    for (match in PIECES.findAll(text)) {
        val piece = match.value
        val latin = piece[0] in 'A'..'z'
        val lies = piece.length > 2 && piece[0].code < 128 || latin || piece.length == 1 && piece[0] in LYING
        val set = if (piece.isBlank()) null else measurer.measure(piece, style, maxLines = 1, softWrap = false)
        val step = if (set == null) 4.dp.roundToPx() else if (piece.length > 2 || latin) (if (lies) set.size.width else set.size.height) + gap else cell
        if (y + step > room && columns.last().isNotEmpty()) {
            if (columns.size == 2) break
            columns += mutableListOf<Cell>()
            y = 0
        }
        columns.last() += Cell(set, lies, y, step)
        y += step
    }
    val width = column * columns.size
    val pieces = columns.flatMapIndexed { index, cells ->
        val left = width - column * (index + 1)
        cells.mapNotNull { it ->
            val set = it.text ?: return@mapNotNull null
            val across = if (it.lies) set.size.height else set.size.width
            val down = if (it.lies) set.size.width else set.size.height
            NamePiece(set, it.lies, left + (column - across) / 2, it.top + (it.step - down) / 2)
        }
    }
    NameLayout(pieces, width, room)
}
