package com.radiko.subtitles

import androidx.compose.ui.graphics.Color
import com.radiko.subtitles.engine.ONSET_BANDS
import com.radiko.subtitles.engine.Onset
import kotlin.math.cbrt
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToLong

/*
 * 「五音谱」的排法和颜色（canvas 第八轮定稿），和 Web 端 subtitles/score 一样，改一边要一起改。
 * 只有正方和细条两种方块，长短和间距都照 Radikall 的五方块标志；全部对齐到同一张格子。一格 = 一根细条加一道缝，正方占三格。
 */

/** 缝是方块高的 0.16，一格是 0.38667：三格减一道缝正好是正方。 */
internal const val SCORE_GAP = 0.16f
internal const val SCORE_CELL = 0.38667f

internal class ScoreBlock(
    /** 第几格（从 1970 年数起，和歌的时间一一对应，拖动、重画都落在同一处）。 */
    val column: Long,
    val square: Boolean,
    /** 真正响的时刻：方块在这时点亮，位置最多差半格。 */
    val at: Double,
    val strength: Float,
    /** 哪一刻才有的（画面的时间，毫秒）：正看着的地方刚分析出来的音淡入，不突然冒出一片。 */
    val born: Double = Double.NEGATIVE_INFINITY,
)

/** 按这么多格一块地排。每一块只看自己那段时间里的音，所以画面怎么滚，已经排好的都不会变。 */
private const val PAGE = 48

internal class ScoreLayout(val rows: Int, val cellMs: Double) {
    private class Page(val onsets: List<Onset>, val rows: List<List<ScoreBlock>>)

    private val pages = mutableMapOf<Long, Page>()

    /** [from, to] 这段时间里要画的方块，第 0 行是最低的音。[time] 是画面的时间，用来记哪些是刚出来的。 */
    fun visit(onsets: List<Onset>, from: Double, to: Double, time: Double = Double.NEGATIVE_INFINITY, draw: (row: Int, block: ScoreBlock) -> Unit) {
        val first = floor(from / cellMs / PAGE).toLong()
        val last = floor(to / cellMs / PAGE).toLong()
        for (index in first..last) {
            val page = pages[index]?.takeIf { it.onsets === onsets } ?: Page(onsets, layOut(onsets, index, pages[index]?.rows, time)).also { pages[index] = it }
            page.rows.forEachIndexed { row, blocks -> blocks.forEach { draw(row, it) } }
        }
        // 听几个小时也只留附近的几块。
        if (pages.size > last - first + 9) pages.keys.removeAll { it < first - 4 || it > last + 4 }
    }

    private fun layOut(onsets: List<Onset>, page: Long, before: List<List<ScoreBlock>>?, time: Double): List<List<ScoreBlock>> {
        val start = page * PAGE
        val perRow = ONSET_BANDS / rows.toDouble()
        // 同一格里有几个音时留最用力的那个。
        val cells = List(rows) { mutableMapOf<Long, Onset>() }
        var i = onsets.binarySearch { if (it.at < (start - 0.5) * cellMs) -1 else 1 }.let { -it - 1 }
        while (i < onsets.size) {
            val onset = onsets[i++]
            val column = (onset.at / cellMs).roundToLong()
            if (column >= start + PAGE) break
            if (column < start) continue
            val row = cells[min(rows - 1, floor(onset.band / perRow).toInt())]
            val taken = row[column]
            if (taken == null || taken.strength < onset.strength) row[column] = onset
        }
        return cells.mapIndexed { number, row ->
            val known = before?.get(number)?.associateBy { it.column }
            val columns = row.keys.sorted()
            val blocks = mutableListOf<ScoreBlock>()
            var end = Long.MIN_VALUE
            columns.forEachIndexed { index, column ->
                // 紧挨在正方后面的音已经被它盖住了。
                if (column < end) return@forEachIndexed
                val onset = row.getValue(column)
                val room = (columns.getOrNull(index + 1) ?: (start + PAGE)) - column
                val square = start + PAGE - column >= 3 &&
                    ((room >= 3 && (onset.strength > 0.5f || onset.long)) || (room == 2L && onset.strength > 0.78f))
                blocks += ScoreBlock(column, square, onset.at, onset.strength, if (known == null) Double.NEGATIVE_INFINITY else known[column]?.born ?: time)
                end = column + if (square) 3 else 1
            }
            blocks
        }
    }
}

/** OKLab：两个颜色之间过渡不发灰。 */
private class Lab(val l: Float, val a: Float, val b: Float) {
    fun toColor(alpha: Float = 1f): Color {
        val x = l + 0.3963377774f * a + 0.2158037573f * b
        val y = l - 0.1055613458f * a - 0.0638541728f * b
        val z = l - 0.0894841775f * a - 1.291485548f * b
        val lms = floatArrayOf(x * x * x, y * y * y, z * z * z)
        return Color(
            red = channel(4.0767416621f * lms[0] - 3.3077115913f * lms[1] + 0.2309699292f * lms[2]),
            green = channel(-1.2684380046f * lms[0] + 2.6097574011f * lms[1] - 0.3413193965f * lms[2]),
            blue = channel(-0.0041960863f * lms[0] - 0.7034186147f * lms[1] + 1.707614701f * lms[2]),
            alpha = alpha,
        )
    }

    private fun channel(value: Float): Float {
        val c = value.coerceIn(0f, 1f)
        return (if (c <= 0.0031308f) 12.92f * c else 1.055f * c.pow(1 / 2.4f) - 0.055f).coerceIn(0f, 1f)
    }
}

private fun lab(rgb: Long): Lab {
    fun linear(shift: Int): Double {
        val v = ((rgb shr shift) and 0xff) / 255.0
        return if (v <= 0.04045) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
    }
    val r = linear(16)
    val g = linear(8)
    val b = linear(0)
    val l = cbrt(0.4122214708 * r + 0.5363325363 * g + 0.0514459929 * b)
    val m = cbrt(0.2119034982 * r + 0.6806995451 * g + 0.1073969566 * b)
    val s = cbrt(0.0883024619 * r + 0.2817188376 * g + 0.6299787005 * b)
    return Lab(
        (0.2104542553 * l + 0.793617785 * m - 0.0040720468 * s).toFloat(),
        (1.9779984951 * l - 2.428592205 * m + 0.4505937099 * s).toFloat(),
        (0.0259040371 * l + 0.7827717662 * m - 0.808675766 * s).toFloat(),
    )
}

private fun mix(a: Lab, b: Lab, f: Float) = Lab(a.l + (b.l - a.l) * f, a.a + (b.a - a.a) * f, a.b + (b.b - a.b) * f)

/** 一行的颜色：平时的，和点亮那一瞬间的（浅色模式更浓，深色模式更亮，之后落回平时的）。 */
internal class RowColor private constructor(private val base: Lab, private val flash: Lab) {
    /** [strength]：同一行里用力的音稍亮一点；[lit]：1 是刚点亮，0 是已经落回来。 */
    fun fill(strength: Float, lit: Float): Color {
        val shade = Lab(base.l + (strength - 0.75f) * 0.03f, base.a, base.b)
        return (if (lit > 0.01f) mix(shade, flash, lit) else shade).toColor()
    }

    fun outline(alpha: Float): Color = base.toColor(alpha)

    companion object {
        /** 五档颜色，从最深（最低音）到最浅。一天的谱（发现页）也用回听那一组。 */
        fun stops(live: Boolean, dark: Boolean): LongArray = when {
            live && dark -> longArrayOf(0x35629B, 0x4072AF, 0x7FA3D3, 0xBCD0EA, 0xF8F6F8)
            live -> longArrayOf(0x2B5488, 0x3764A0, 0x4072AF, 0x7297C6, 0xA3BBDB)
            dark -> longArrayOf(0xEF6F76, 0xFE9495, 0xFFB5A9, 0xFFD6C6, 0xFFF4E5)
            else -> longArrayOf(0xEF6F76, 0xF7828A, 0xFE9495, 0xFFAFA2, 0xFFC9AE)
        }

        /**
         * 用户定的两组颜色：直播 #4072AF 和 #F8F6F8，回听 #FE9495 和 #FFF4E5。从低音到高音五档，中间按 OKLab 过渡。
         * 浅色模式主色在正中间，往下深、往上浅；深色模式主色在第二档，一路亮到那个浅色。
         */
        fun rows(live: Boolean, dark: Boolean, rows: Int): List<RowColor> {
            val stops = stops(live, dark).map(::lab)
            fun at(p: Float): Lab {
                val x = p.coerceIn(0f, 1f) * (stops.size - 1)
                val i = min(stops.size - 2, x.toInt())
                return mix(stops[i], stops[i + 1], x - i)
            }
            return List(rows) { row ->
                val p = if (rows > 1) row / (rows - 1f) else 0f
                val base = at(p)
                if (dark) return@List RowColor(base, Lab(min(1f, base.l + 0.2f), base.a * 0.8f, base.b * 0.8f))
                // 往同一组颜色里更深的那档变；最下面几行没有更深的了，再压暗一点。
                val deeper = at(p - 0.45f)
                val more = max(0f, 0.45f - p)
                RowColor(base, Lab(deeper.l - more * 0.2f, deeper.a * (1 + more * 0.5f), deeper.b * (1 + more * 0.5f)))
            }
        }
    }
}
