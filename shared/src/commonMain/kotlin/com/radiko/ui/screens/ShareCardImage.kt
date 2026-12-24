package com.radiko.ui.screens

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.radiko.share.qrMatrix
import com.radiko.songs.SongRef
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToInt

/*
 * 分享图（canvas「② 保存下来的图」）：时间是主角，下面一条是这一刻在整档节目里的位置，再下面是在放的歌或在聊的事，右下角二维码。
 * 按 540×720 的稿子画，两倍输出。字幕、逐字稿的内容不放在图上。和 Web 端 share/shareCard.ts 画的是同一张。
 */

internal class ShareCard(
    val link: String,
    val picture: Painter?,
    /** 「14:46」 */
    val time: String,
    /** 「2026/12/20 周日」 */
    val date: String,
    val stationName: String,
    /** 分段的边界和这一刻（占整档的比例）。 */
    val breaks: List<Float>,
    val at: Float,
    val title: String,
    val subtitle: String,
    /** 在放的歌：有封面用封面，没有就用色块。 */
    val song: SongRef?,
    /** 歌的封面，或者嘉宾的照片。 */
    val art: Painter?,
    val logo: Painter?,
    val scanText: String,
    val font: FontFamily?,
)

private const val W = 540f
private const val H = 720f
private const val SCALE = 2f
private const val LEFT = 36f
private const val WIDTH = W - LEFT * 2
private val INK = Color(0xFF1C1C1C)
private val INK_2 = Color(0xFF656765)
private val PAPER = Color(0xFFFFFFFB)
private val RED = Color(0xFFD0104C)

internal fun drawShareCard(card: ShareCard, measurer: TextMeasurer): ImageBitmap {
    val image = ImageBitmap((W * SCALE).roundToInt(), (H * SCALE).roundToInt())
    // 一个稿子单位 = 1dp = 1sp，图是两倍大；不跟系统的字体大小走。
    CanvasDrawScope().draw(Density(SCALE, 1f), LayoutDirection.Ltr, Canvas(image), Size(W * SCALE, H * SCALE)) { paint(card, measurer) }
    return image
}

private fun DrawScope.paint(card: ShareCard, measurer: TextMeasurer) {
    val u = SCALE
    fun text(value: String, size: TextUnit, weight: FontWeight, color: Color, width: Float, lines: Int = 1, lineHeight: Float = 1.2f): TextLayoutResult = measurer.measure(
        text = value,
        style = TextStyle(color = color, fontSize = size, fontWeight = weight, fontFamily = card.font, lineHeight = lineHeight.em),
        overflow = TextOverflow.Ellipsis,
        maxLines = lines,
        constraints = Constraints(maxWidth = (width * u).roundToInt()),
        density = this,
    )
    /** 按第一行的基线放。 */
    fun put(layout: TextLayoutResult, x: Float, baseline: Float) = drawText(layout, topLeft = Offset(x * u, baseline * u - layout.firstBaseline))

    drawRect(PAPER)
    if (card.picture != null) {
        cover(card.picture, Rect(LEFT * u, 32 * u, (LEFT + WIDTH) * u, (32 + 292) * u), 14 * u)
    } else {
        // 没有节目图：同样的地方放大写节目所在的台。
        val name = text(card.stationName, 44.sp, FontWeight.Bold, INK, WIDTH, lines = 2, lineHeight = 1.3f)
        drawText(name, topLeft = Offset(LEFT * u, (178 * u) - name.size.height / 2f))
    }

    put(text(card.time, 78.sp, FontWeight.Bold, INK, 280f), LEFT - 4, 408f)
    val date = text(card.date, 18.sp, FontWeight.SemiBold, INK, 220f)
    put(date, LEFT + WIDTH - date.size.width / u, 378f)
    val station = text(card.stationName, 18.sp, FontWeight.Normal, INK_2, 220f)
    put(station, LEFT + WIDTH - station.size.width / u, 404f)

    // 这一刻在节目里的位置：有分段的亮那一段，没有分段的亮一小格。
    val edges = listOf(0f) + card.breaks + 1f
    edges.zipWithNext().forEachIndexed { i, (from, to) ->
        val on = card.breaks.isNotEmpty() && card.at >= from && card.at < to
        val width = max(1.5f, (to - from) * WIDTH - if (i + 2 < edges.size) 3f else 0f)
        drawRect(if (on) RED else INK.copy(alpha = 0.13f), Offset((LEFT + from * WIDTH) * u, 434 * u), Size(width * u, 12 * u))
    }
    if (card.breaks.isEmpty()) drawRect(RED, Offset((LEFT + minOf(1 - 12 / WIDTH, card.at) * WIDTH) * u, 434 * u), Size(12 * u, 12 * u))

    val artY = 468f
    val artSize = 84f
    val box = Rect(LEFT * u, artY * u, (LEFT + artSize) * u, (artY + artSize) * u)
    val hasArt = card.song != null || card.art != null
    when {
        card.art != null -> cover(card.art, box, if (card.song != null) 8 * u else artSize * u / 2, top = card.song == null)
        card.song != null -> clipPath(rounded(box, 8 * u)) { translate(box.left, box.top) { drawColorBlocks(colorBlocks(card.song.title, card.song.artist), box.width) } }
    }
    val textX = if (hasArt) LEFT + artSize + 18 else LEFT
    val textWidth = LEFT + WIDTH - textX
    val large = text(card.title, 28.sp, FontWeight.Bold, INK, textWidth, lines = 1, lineHeight = 1.36f)
    val title = if (large.hasVisualOverflow) text(card.title, 22.sp, FontWeight.Bold, INK, textWidth, lines = 2, lineHeight = 1.36f) else large
    val subtitle = card.subtitle.takeIf { it.isNotBlank() }?.let { text(it, 18.sp, FontWeight.Normal, INK_2, textWidth, lineHeight = 1.5f) }
    val block = title.size.height + (subtitle?.size?.height ?: 0)
    val y = artY * u + (artSize * u - block) / 2
    drawText(title, topLeft = Offset(textX * u, y))
    subtitle?.let { drawText(it, topLeft = Offset(textX * u, y + title.size.height)) }

    qrMatrix(card.link)?.let { matrix ->
        // 按整数像素画，边缘才清楚。
        val cell = floor(100 * u / matrix.size)
        val side = cell * matrix.size
        val origin = Offset((LEFT + WIDTH) * u - side, (580 + 100) * u - side)
        matrix.forEachIndexed { j, row -> row.forEachIndexed { i, dark -> if (dark) drawRect(INK, Offset(origin.x + i * cell, origin.y + j * cell), Size(cell, cell)) } }
    }
    card.logo?.let { logo ->
        val width = 128 * u
        val height = width * logo.intrinsicSize.height / logo.intrinsicSize.width
        translate((LEFT - 4) * u, 588 * u) { with(logo) { draw(Size(width, height)) } }
    }
    put(text(card.scanText, 16.sp, FontWeight.Normal, INK_2, 330f), LEFT, 674f)
}

private fun rounded(rect: Rect, radius: Float) = Path().apply { addRoundRect(RoundRect(rect, CornerRadius(radius))) }

/** 图片铺满一块圆角的地方，多出来的裁掉；[top] 时从上面留起（人物照的脸在上面）。 */
private fun DrawScope.cover(painter: Painter, rect: Rect, radius: Float, top: Boolean = false) {
    val size = painter.intrinsicSize
    if (size.width <= 0f || size.height <= 0f) return
    val scale = max(rect.width / size.width, rect.height / size.height)
    val drawn = Size(size.width * scale, size.height * scale)
    clipPath(rounded(rect, radius)) {
        translate(rect.left + (rect.width - drawn.width) / 2, if (top) rect.top else rect.top + (rect.height - drawn.height) / 2) { with(painter) { draw(drawn) } }
    }
}
