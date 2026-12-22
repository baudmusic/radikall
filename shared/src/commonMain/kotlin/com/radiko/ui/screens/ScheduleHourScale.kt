package com.radiko.ui.screens

import com.radiko.station.ProgramEntry
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/*
 * 周视图的纵轴：每个小时的高度按「这个小时里最挤的那天需要多高」来定，最少 60dp。
 * 以前全局每分钟 2dp：为了 TOKYO FM 那种 5 分钟、25 分钟的节目把比例放大，J-WAVE 一档一小时的台也跟着要滚两倍的距离，
 * 而 TOKYO FM 的 25 分钟节目还是只放得下一行。改成弹性以后（12-22 用真实节目表算过）J-WAVE 约 1830、FM802 约 1490（原来都是 2880），
 * TOKYO FM 仍约 2870，但 25–30 分钟的节目能放两三行。
 *
 * 高度按节目表里的全部日子算，不只看当前窗口：翻页时纵轴不变，格子不会上下跳。
 * Web 端 webApp/src/schedule/hourScale.ts 是同一套规则，改这里要一起改。
 */

private const val MIN_HOUR_DP = 60f
private const val MAX_HOUR_DP = 150f

/** 方块之间留的缝。 */
internal const val BLOCK_GAP_DP = 2f

/** 格子两边的空白、方块的内边距和边框。 */
private const val BLOCK_CHROME_DP = 22f

/** 右上角 ▶ 占的宽度。 */
private const val PLAY_ICON_DP = 10f

/** 播出日的钟点和高度（dp）互相换算。[offsets] 是 05:00 起每个整点的位置，一共 25 个，最后一个是总高度。 */
internal class HourScale(val offsets: FloatArray) {
    val total: Float get() = offsets.last()

    /** 播出日第 [minute] 分钟（05:00 起算）在什么高度。 */
    fun yOf(minute: Float): Float {
        val clamped = minute.coerceIn(0f, BROADCAST_DAY_MINUTES.toFloat())
        val hour = min(23, floor(clamped / 60f).toInt())
        return offsets[hour] + (offsets[hour + 1] - offsets[hour]) * (clamped - hour * 60) / 60f
    }

    fun yOf(minute: Int): Float = yOf(minute.toFloat())

    /** 某个高度是第几分钟（保持滚动位置用）。 */
    fun minuteAt(y: Float): Float {
        val clamped = y.coerceIn(0f, total)
        var hour = 0
        while (hour < 23 && offsets[hour + 1] <= clamped) hour++
        return (hour + (clamped - offsets[hour]) / (offsets[hour + 1] - offsets[hour])) * 60f
    }
}

/** [byDay] 是节目表里的全部播出日；[columnWidth] 是一列大概多宽（dp），用来估标题要几行。 */
internal fun buildHourScale(byDay: Map<String, List<ProgramEntry>>, columnWidth: Float): HourScale {
    val inner = max(40f, columnWidth - BLOCK_CHROME_DP)
    val heights = FloatArray(24) { MIN_HOUR_DP }
    byDay.forEach { (dayKey, programs) ->
        weekBlocks(dayKey, programs).forEach { block ->
            if (block.program.isOffAir()) return@forEach
            val need = neededHeight(block.durationMinutes, block.program.title, inner)
            if (need <= 0f) return@forEach
            val hourHeight = min(MAX_HOUR_DP, need / block.durationMinutes * 60f)
            val end = block.startMinute + block.durationMinutes
            var hour = block.startMinute / 60
            while (hour < 24 && hour * 60 < end) {
                // 只伸进这个小时一小截的节目不把它撑开。
                val overlap = min(end, (hour + 1) * 60) - max(block.startMinute, hour * 60)
                if (overlap >= min(60f, block.durationMinutes * 0.5f)) heights[hour] = max(heights[hour], hourHeight)
                hour++
            }
        }
    }
    val offsets = FloatArray(25)
    heights.forEachIndexed { index, height -> offsets[index + 1] = offsets[index] + ceil(height) }
    return HourScale(offsets)
}

/** 一档节目想把字放下要多高（含缝）。不到 10 分钟的不要求：硬塞一行字，那个小时要撑到两百多，改成窄条加悬停提示。 */
private fun neededHeight(minutes: Int, title: String, inner: Float): Float = when {
    minutes < 10 -> 0f
    minutes < 20 -> 18f + BLOCK_GAP_DP
    minutes < 45 -> 6f + 15f * min(3, compactLines(title, inner)) + BLOCK_GAP_DP
    else -> 23f + 17f * min(2, fullLines(title, inner)) + BLOCK_GAP_DP
}

/** 时间和标题排在一起要几行（11.5 的字，时间和 ▶ 约 46dp）。 */
private fun compactLines(title: String, inner: Float): Int = max(1, ceil((textEm(title) * 11.5f + 46f) / inner).toInt())

/** 时间单独一行时，标题要几行（12 的字）。 */
private fun fullLines(title: String, inner: Float): Int = max(1, ceil(textEm(title) * 12f / (inner - PLAY_ICON_DP)).toInt())

/** 估一段字有多宽（单位是字号）：全角 1，半角按字母宽窄。只用来定行数，差一点没关系。 */
internal fun textEm(text: String): Float {
    var width = 0f
    text.forEach { char ->
        width += when {
            char.isLowSurrogate() -> 0f
            char.code >= 0x1100 -> 1f
            char in 'A'..'Z' || char in "@%&mw" -> 0.68f
            char in "ilI.,'!| " -> 0.3f
            else -> 0.55f
        }
    }
    return width
}

internal sealed interface BlockLayout {
    /** 放不下一行字：只画窄条，悬停看标题。 */
    data object Bare : BlockLayout

    /** 一行：时间 + 标题。 */
    data object Line : BlockLayout

    /** 时间和标题排在一起，占几行。 */
    data class Compact(val lines: Int) : BlockLayout

    /** 时间一行，标题几行，放得下再加主持人。 */
    data class Full(val lines: Int, val performer: Boolean) : BlockLayout
}

/** 方块有这么高（dp，不含缝）时，里面怎么排。 */
internal fun blockLayout(height: Float, title: String, performer: String?, columnWidth: Float): BlockLayout {
    if (height < 16f) return BlockLayout.Bare
    if (height < 34f) return BlockLayout.Line
    val compact = BlockLayout.Compact(((height - 6f) / 15f).toInt())
    if (height < 56f) return compact
    val room = height - 23f
    val wanted = fullLines(title, max(40f, columnWidth - BLOCK_CHROME_DP))
    // 标题长、时间单独占一行就放不下的，也排在一起，能多出一行。
    if (height < 76f && wanted > (room / 17f).toInt()) return compact
    val withPerformer = !performer.isNullOrBlank() && room - 18f >= min(wanted, 5) * 17f
    return BlockLayout.Full(
        lines = ((room - if (withPerformer) 18f else 0f) / 17f).toInt().coerceIn(1, 5),
        performer = withPerformer,
    )
}

/** 这一段从播出日的第几分钟开始（05:00 起算）。 */
internal val DayPart.startMinute: Int get() = (startHour - 5) * 60

/** 滚到这个高度时算在哪一段：看可见区域靠上一点的位置。 */
internal fun dayPartAt(scale: HourScale, scrollTop: Float, viewport: Float): DayPart {
    // 滚到底时后面的段到不了顶端，直接算最后一段。
    if (viewport > 0f && scrollTop + viewport >= scale.total - 2f) return DayPart.LateNight
    val minute = scale.minuteAt(scrollTop + 24f)
    return DayPart.entries.last { minute >= it.startMinute || it == DayPart.Morning }
}
