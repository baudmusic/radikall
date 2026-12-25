package com.radiko.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.radiko.genre.BAND_STEP
import com.radiko.genre.BandItem
import com.radiko.genre.GenreAxis
import com.radiko.genre.Genres
import com.radiko.genre.Segment
import com.radiko.genre.placeBands
import com.radiko.i18n.currentAppLanguage
import com.radiko.ui.theme.radikoPalette
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** 红针在哪儿（dp）。点了滑过去，拖的时候、名单翻动的时候直接跟着走。 */
@Stable
internal class NeedleState(private val scope: CoroutineScope) {
    private val place = Animatable(0f)
    val x: Float get() = place.value

    fun glide(to: Float) {
        scope.launch { place.animateTo(to, tween(460, easing = RadikoMotion.EaseSlide)) }
    }

    fun jump(to: Float) {
        scope.launch { place.snapTo(to) }
    }
}

@Composable
internal fun rememberNeedle(): NeedleState {
    val scope = rememberCoroutineScope()
    return remember { NeedleState(scope) }
}

/** 手指在面板上的哪儿：哪一段、段里的哪里（0–1）、针该在哪（dp）。 */
internal class PanelHit(val id: String, val at: Float, val x: Float)

/** 面板的尺寸（dp）。 */
private class PanelLook(wide: Boolean) {
    val band = if (wide) 66f else 48f
    val pole = if (wide) 42f else 33f
    val grade = if (wide) 13f else 9f
    val top = if (wide) 16f else 10f
    val font = if (wide) 16 else 15
}

internal fun panelHeight(bands: Int, wide: Boolean): Dp = (PanelLook(wide).band * bands).dp

/** 每一段印在哪，按界面语言、宽度排好。 */
@Composable
internal fun rememberBands(axis: GenreAxis, width: Float, wide: Boolean): List<List<Segment>> {
    val language = currentAppLanguage()
    val measurer = rememberTextMeasurer(0)
    val style = playerTextStyle(PanelLook(wide).font, FontWeight.Bold)
    val density = LocalDensity.current
    return remember(axis, language, width, wide, density) {
        placeBands(Genres.of(axis).map { BandItem(it.id, with(density) { measurer.measure(it.short(language), style).size.width.toDp().value }, it.usual) }, width)
    }
}

/**
 * 收音机面板（canvas「Radikall 按类型找节目 · 合起来」）：几条刻度上下排着，一根红针竖穿过去；针从字的背后过，不压字。
 * 点一个字、或者按住左右滑：[onTap] / [onSlide]、[onRelease]。[folded] 时只留 [lit] 那一条。
 */
@Composable
internal fun GenrePanel(
    axis: GenreAxis,
    bands: List<List<Segment>>,
    wide: Boolean,
    /** 亮着的那个字：选中的，或者手指正滑过的。 */
    lit: String?,
    /** 打开着（0–1）：别的字和刻度淡下去。 */
    openness: State<Float>,
    folded: Boolean,
    needle: NeedleState,
    onTap: (String) -> Unit,
    onSlide: (PanelHit) -> Unit,
    onRelease: (PanelHit?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = radikoPalette()
    val language = currentAppLanguage()
    val density = LocalDensity.current
    val look = remember(wide) { PanelLook(wide) }
    val measurer = rememberTextMeasurer(0)
    val plain = playerTextStyle(look.font, FontWeight.Medium)
    val bold = playerTextStyle(look.font, FontWeight.Bold)
    val labels = remember(axis, language, density, wide, plain.fontFamily) { Genres.of(axis).associate { it.id to (measurer.measure(it.short(language), plain) to measurer.measure(it.short(language), bold)) } }
    val litBand = bands.indexOfFirst { band -> band.any { it.id == lit } }
    val lights = rememberKeyed(lit, 240, 240)
    val bandLights = rememberKeyed(litBand.takeIf { it >= 0 }?.toString(), 300, 300)
    val heights = bands.mapIndexed { index, _ -> key(index) { animateFloatAsState(if (folded && index != litBand) 0f else 1f, tween(380, easing = RadikoMotion.EaseSlide), label = "band") } }
    // 换另一套字：一个个浮上来。
    val print = remember { Animatable(1f) }
    var printed by remember { mutableStateOf(axis) }
    LaunchedEffect(axis) {
        if (printed == axis) return@LaunchedEffect
        printed = axis
        print.snapTo(0f)
        print.animateTo(1f, tween(520))
    }

    val latestBands by rememberUpdatedState(bands)
    val latestHeights by rememberUpdatedState(heights)
    val tap by rememberUpdatedState(onTap)
    val slide by rememberUpdatedState(onSlide)
    val release by rememberUpdatedState(onRelease)
    fun Offset.hit(unit: Float): PanelHit? {
        var y = 0f
        var row = -1
        latestHeights.forEachIndexed { index, height ->
            val tall = look.band * height.value
            if (tall > 10f && (row < 0 || this.y / unit >= y)) row = index
            y += tall
        }
        val band = latestBands.getOrNull(row)?.takeIf { it.isNotEmpty() } ?: return null
        val end = band.last()
        val x = (this.x / unit).coerceIn(band.first().x.toFloat(), (end.x + end.width - 2).toFloat())
        val segment = band.last { x >= it.x }
        return PanelHit(segment.id, ((x - segment.x) / segment.width).coerceIn(0f, 0.999f), x)
    }

    Box(
        modifier
            .fillMaxWidth()
            // 高度跟着每条刻度收放：只重新摆，不重组。
            .layout { measurable, constraints ->
                val height = (heights.sumOf { (look.band * it.value).toDouble() }).toFloat().dp.roundToPx()
                val placeable = measurable.measure(constraints.copy(minHeight = height, maxHeight = height))
                layout(placeable.width, height) { placeable.place(0, 0) }
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val unit = 1.dp.toPx()
                    var total = Offset.Zero
                    var sliding = false
                    var last: PanelHit? = null
                    while (true) {
                        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        if (change.isConsumed && !sliding) {
                            // 上下滑：外面的页面在滚。
                            return@awaitEachGesture
                        }
                        if (!change.pressed) {
                            if (sliding) release(last) else down.position.hit(unit)?.let { tap(it.id) }
                            change.consume()
                            return@awaitEachGesture
                        }
                        total = change.position - down.position
                        if (!sliding && abs(total.x) > viewConfiguration.touchSlop * 0.7f && abs(total.x) > abs(total.y)) sliding = true
                        if (sliding) {
                            change.consume()
                            change.position.hit(unit)?.let {
                                last = it
                                slide(it)
                            }
                        }
                    }
                    if (sliding) release(null)
                }
            },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val unit = 1.dp.toPx()
            val open = openness.value
            var top = 0f
            // 先画刻度和立柱，再画针，最后画字：针从字的背后过。
            fun eachBand(draw: (Int, Float, Float) -> Unit) {
                var y = 0f
                bands.indices.forEach { index ->
                    val shown = heights[index].value
                    if (shown > 0.01f) draw(index, y, look.band * unit * shown)
                    y += look.band * unit * shown
                }
                top = y
            }
            fun strength(index: Int) = (1f - open * 0.68f * (1f - bandLights(index.toString()))) * heights[index].value
            eachBand { index, y, tall ->
                val alpha = strength(index)
                val base = y + tall
                clipRect(top = y, bottom = base) {
                    var x = 0f
                    while (x <= size.width) {
                        drawRect(palette.ink, Offset(x, base - (look.grade + 1) * unit), Size(unit, look.grade * unit), alpha)
                        x += BAND_STEP * unit
                    }
                    drawRect(palette.ink, Offset(0f, base - unit), Size(size.width, unit), alpha)
                    bands[index].forEach { drawRect(palette.ink, Offset(it.x * unit, base - look.pole * unit), Size(unit, look.pole * unit), alpha) }
                }
            }
            drawRect(palette.accent, Offset((needle.x - 1) * unit, look.top * unit), Size(2 * unit, top + (7 - look.top) * unit))
            var order = 0
            eachBand { index, y, tall ->
                val base = y + tall
                clipRect(top = y, bottom = base) {
                    bands[index].forEach { segment ->
                        val pair = labels[segment.id] ?: return@forEach
                        val light = lights(segment.id)
                        val rise = ((print.value * 520 - order * 12) / 320f).coerceIn(0f, 1f).let(RadikoMotion.Ease::transform)
                        order += 1
                        val ink = lerp(lerp(palette.ink, palette.ink2, open), palette.ink, light)
                        val label = if (light > 0.5f) pair.second else pair.first
                        val left = (segment.x + 5) * unit
                        val at = base - (look.grade + 4 + 10) * unit - label.size.height / 2f + (1f - rise) * 6 * unit
                        drawRect(palette.page, Offset(left, base - (look.grade + 24) * unit), Size(label.size.width + 4 * unit, 20 * unit), heights[index].value)
                        drawText(label, ink, Offset(left + unit, at), alpha = heights[index].value * rise)
                    }
                }
            }
        }
        // 读屏用的按钮：看不见，也不接手势（手势在整块面板上）。
        bands.forEachIndexed { index, band ->
            band.forEach { segment ->
                val genre = Genres.of(axis, segment.id)
                Box(
                    Modifier.offset(segment.x.dp, (look.band * index).dp).size(segment.width.dp, look.band.dp).semantics {
                        role = Role.Button
                        contentDescription = genre.name(language)
                        selected = segment.id == lit
                        onClick {
                            tap(segment.id)
                            true
                        }
                    },
                )
            }
        }
    }
}
