package com.radiko.genre

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/*
 * 收音机面板上每个名字印在哪：按名字的宽度排成几条刻度，每段都从刻度线上起头（[BAND_STEP] 的倍数），
 * 同一条里平时节目多的那段长一些。手机上三条，桌面上一条，名字长的语言多一两条。Web 端是 genre/layout.ts。
 */
internal const val BAND_STEP = 5
/** 第一段前面留一小截，没打开时红针停在那儿。 */
internal const val BAND_LEAD = 10
/** 名字左边离立柱、右边离下一根立柱各留多少。 */
private const val PADDING = 15
/** 排成几条时，节目多的那几段先占多少地方。 */
private const val SHARE = 1.2

/** 都是 dp。 */
internal data class Segment(val id: String, val x: Int, val width: Int)

internal class BandItem(val id: String, val label: Float, val usual: Int)

internal fun placeBands(items: List<BandItem>, width: Float): List<List<Segment>> {
    val room = floor((width - BAND_LEAD) / BAND_STEP).toInt()
    val least = items.map { ceil((it.label + PADDING) / BAND_STEP).toInt() }
    val wanted = items.mapIndexed { index, item -> least[index] + SHARE * sqrt(item.usual.toDouble()) / BAND_STEP }
    for (bands in 1..items.size) {
        val cuts = split(least, wanted, bands, room) ?: continue
        return cuts.map { (from, to) -> stretch(items.subList(from, to), least.subList(from, to), room) }
    }
    return items.map { listOf(Segment(it.id, BAND_LEAD, max(least[0], room) * BAND_STEP)) }
}

/** 顺序不变，切成 [bands] 条，让最挤的一条尽量不挤；放不下时为 null。 */
private fun split(least: List<Int>, wanted: List<Double>, bands: Int, room: Int): List<Pair<Int, Int>>? {
    val count = least.size
    val best = Array(bands + 1) { DoubleArray(count + 1) { Double.POSITIVE_INFINITY } }
    val from = Array(bands + 1) { IntArray(count + 1) }
    best[0][0] = 0.0
    for (band in 1..bands) for (to in 1..count) {
        var start = to - 1
        while (start >= 0 && least.subList(start, to).sum() <= room) {
            val cost = max(best[band - 1][start], wanted.subList(start, to).sum())
            if (cost < best[band][to]) {
                best[band][to] = cost
                from[band][to] = start
            }
            start -= 1
        }
    }
    if (best[bands][count] == Double.POSITIVE_INFINITY) return null
    val cuts = ArrayDeque<Pair<Int, Int>>()
    var to = count
    for (band in bands downTo 1) {
        cuts.addFirst(from[band][to] to to)
        to = from[band][to]
    }
    return cuts
}

/** 一条里多出来的地方分给每一段，铺满整条。 */
private fun stretch(items: List<BandItem>, least: List<Int>, room: Int): List<Segment> {
    val spare = room - least.sum()
    val weights = items.map { sqrt(it.usual.toDouble()) }
    val total = weights.sum()
    var x = BAND_LEAD
    var used = 0
    return items.mapIndexed { index, item ->
        val extra = if (index == items.lastIndex) spare - used else min(spare - used, (spare * weights[index] / total).roundToInt())
        used += extra
        val width = (least[index] + extra) * BAND_STEP
        Segment(item.id, x, width).also { x += width }
    }
}
