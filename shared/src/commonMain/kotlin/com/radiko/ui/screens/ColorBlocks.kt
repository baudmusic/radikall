package com.radiko.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate

/*
 * 没有封面的歌用的彩色色块：按歌名和歌手算出配色、图形和朝向，每首不同，同一首每次都一样。
 * 颜色是日本传统色（和界面同一个色系），按色相排成一圈，隔几格取一个，所以四块颜色总是拉得开。
 * 网页版的 webApp/src/nowPlaying/colorBlocks.ts 是同一套颜色、图形和算法。
 */

private val BlockColors = listOf(
    0xFFD0104C, // 韓紅花
    0xFFF05E1C, // 黄丹
    0xFFFFB11B, // 山吹
    0xFFBEC23F, // 鶸
    0xFF5DAC81, // 若竹
    0xFF00896C, // 青竹
    0xFF33A6B8, // 浅葱
    0xFF005CAF, // 瑠璃
    0xFF113285, // 紺青
    0xFF8A6BBE, // 藤
    0xFFC1328E, // 牡丹
    0xFFF596AA, // 桃
)

/** 另外三块离底色几格：四块颜色两两至少隔两格。 */
private val BlockSteps: List<List<Int>> = buildList {
    for (a in 2..10) for (b in 2..10) for (c in 2..10) {
        if (kotlin.math.abs(a - b) >= 2 && kotlin.math.abs(b - c) >= 2 && kotlin.math.abs(a - c) >= 2) add(listOf(a, b, c))
    }
}

/** 边长为 1 的正方形里的图形；[color] 是第几块颜色，0 是底色。 */
internal sealed interface BlockShape {
    val color: Int

    data class Rect(override val color: Int, val x: Float, val y: Float, val width: Float, val height: Float) : BlockShape
    data class Circle(override val color: Int, val x: Float, val y: Float, val radius: Float) : BlockShape
    data class Triangle(override val color: Int, val a: Offset, val b: Offset, val c: Offset) : BlockShape
}

private val BlockLayouts: List<List<BlockShape>> = listOf(
    listOf(
        BlockShape.Triangle(1, Offset(0f, 1f), Offset(1f, 1f), Offset(1f, 0f)),
        BlockShape.Circle(2, 0.32f, 0.32f, 0.2f),
        BlockShape.Rect(3, 0.72f, 0.72f, 0.28f, 0.28f),
    ),
    listOf(BlockShape.Circle(1, 0f, 1f, 0.86f), BlockShape.Circle(2, 0f, 1f, 0.48f), BlockShape.Rect(3, 0.7f, 0f, 0.3f, 0.3f)),
    listOf(BlockShape.Rect(1, 0.5f, 0f, 0.5f, 0.5f), BlockShape.Rect(2, 0f, 0.5f, 0.5f, 0.5f), BlockShape.Circle(3, 0.5f, 0.5f, 0.26f)),
    listOf(BlockShape.Rect(1, 0.36f, 0f, 0.26f, 1f), BlockShape.Rect(2, 0.62f, 0f, 0.2f, 1f), BlockShape.Rect(3, 0.82f, 0f, 0.18f, 1f)),
    listOf(BlockShape.Circle(1, 0.5f, 1f, 0.56f), BlockShape.Rect(2, 0f, 0f, 1f, 0.24f), BlockShape.Circle(3, 0.76f, 0.24f, 0.17f)),
    listOf(
        BlockShape.Triangle(1, Offset(0f, 0f), Offset(1f, 0f), Offset(0f, 1f)),
        BlockShape.Triangle(2, Offset(0f, 0f), Offset(0.56f, 0f), Offset(0f, 0.56f)),
        BlockShape.Circle(3, 0.74f, 0.74f, 0.18f),
    ),
)

internal class ColorBlocks(
    /** 四块颜色，第一个铺满整块当底。 */
    val colors: List<Color>,
    val shapes: List<BlockShape>,
    /** 整块顺时针转几个 90°。 */
    val turns: Int,
)

internal fun colorBlocks(title: String, artist: String): ColorBlocks {
    var hash = 17
    "$title\n$artist".forEach { hash = hash * 31 + it.code }
    // 把高位搅进来，不然只差最后一个字的歌会很像。
    hash = (hash xor (hash ushr 15)) * 0x2C1B3C6D
    var rest = (hash xor (hash ushr 13)).toUInt().toLong()
    fun take(count: Int): Int = (rest % count).toInt().also { rest /= count }
    val shapes = BlockLayouts[take(BlockLayouts.size)]
    val turns = take(4)
    val base = take(BlockColors.size)
    val steps = BlockSteps[take(BlockSteps.size)]
    return ColorBlocks((listOf(0) + steps).map { Color(BlockColors[(base + it) % BlockColors.size]) }, shapes, turns)
}

@Composable
internal fun ColorBlockArt(title: String, artist: String, modifier: Modifier = Modifier) {
    val art = remember(title, artist) { colorBlocks(title, artist) }
    Canvas(modifier) { drawColorBlocks(art, size.minDimension) }
}

/** 从 (0, 0) 画边长 [side] 的一块；分享图上也用它。 */
internal fun DrawScope.drawColorBlocks(art: ColorBlocks, side: Float) {
    rotate(art.turns * 90f, pivot = Offset(side / 2, side / 2)) {
        drawRect(art.colors[0], size = Size(side, side))
        art.shapes.forEach { shape ->
            val color = art.colors[shape.color]
            when (shape) {
                is BlockShape.Rect -> drawRect(color, Offset(shape.x, shape.y) * side, Size(shape.width * side, shape.height * side))
                is BlockShape.Circle -> drawCircle(color, shape.radius * side, Offset(shape.x, shape.y) * side)
                is BlockShape.Triangle -> drawPath(
                    Path().apply {
                        moveTo(shape.a.x * side, shape.a.y * side)
                        lineTo(shape.b.x * side, shape.b.y * side)
                        lineTo(shape.c.x * side, shape.c.y * side)
                        close()
                    },
                    color,
                )
            }
        }
    }
}
