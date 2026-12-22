package com.radiko.ui.screens

import com.radiko.station.ProgramEntry
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** 周视图的纵轴：挤的小时撑高，松的小时不浪费。 */
class ScheduleHourScaleTest {
    private val day = "20261222"

    private fun program(start: String, end: String, title: String = "番組", performer: String? = null, date: String = day) =
        ProgramEntry("FMT", title, "", performer, "$date${start}00", "$date${end}00", null, null, null)

    @Test
    fun hourlyProgramsKeepTheMinimumHeight() {
        val scale = buildHourScale(mapOf(day to (6..20).map { program("%02d00".format(it), "%02d00".format(it + 1)) }), 104f)
        assertEquals(24 * 60f, scale.total)
    }

    @Test
    fun onlyTheCrowdedHourGrows() {
        val long = "リアルアキバボーイズの平成電波倶楽部 supported by RAFFLE"
        val quiet = "20261221"
        val scale = buildHourScale(
            mapOf(
                quiet to listOf(program("1000", "1200", date = quiet)),
                day to listOf(program("1000", "1025", long), program("1025", "1030", long), program("1030", "1055", long)),
            ),
            104f,
        )
        val heights = scale.offsets.toList().zipWithNext { a, b -> b - a }
        assertTrue(heights[5] > 110f, "10 点要放得下三行：${heights[5]}")
        assertTrue(heights.filterIndexed { hour, _ -> hour != 5 }.all { it == 60f })
        // 25 分钟的节目放得下三行，5 分钟的只画窄条。
        val at = scale.yOf(5 * 60)
        assertEquals(BlockLayout.Compact(3), blockLayout(scale.yOf(5 * 60 + 25) - at - BLOCK_GAP_DP, long, null, 104f))
        assertEquals(BlockLayout.Bare, blockLayout(scale.yOf(5 * 60 + 30) - scale.yOf(5 * 60 + 25) - BLOCK_GAP_DP, long, null, 104f))
    }

    @Test
    fun minutesAndPositionsConvertBothWays() {
        val scale = buildHourScale(mapOf(day to listOf(program("0600", "0610"), program("0610", "0620"))), 104f)
        for (minute in listOf(0f, 61f, 75f, 119f, 600f, 1440f)) assertEquals(minute, scale.minuteAt(scale.yOf(minute)), 0.01f)
        assertEquals(scale.total, scale.yOf(1440))
        assertEquals(0f, scale.yOf(-30))
    }

    @Test
    fun hourLongBlocksShowThePerformerWhenTheTitleIsShort() {
        assertEquals(BlockLayout.Full(lines = 1, performer = true), blockLayout(58f, "SPARK", "sumika", 146f))
        assertEquals(BlockLayout.Full(lines = 2, performer = false), blockLayout(58f, "J-WAVE TOKYO MORNING", "別所哲也", 146f))
    }

    @Test
    fun dayPartFollowsTheScrollPosition() {
        val scale = buildHourScale(emptyMap(), 104f)
        assertEquals(DayPart.Morning, dayPartAt(scale, 0f, 600f))
        DayPart.entries.dropLast(1).forEach { assertEquals(it, dayPartAt(scale, scale.yOf(it.startMinute), 600f)) }
        // 深夜滚不到顶端，滚到底就算。
        assertEquals(DayPart.LateNight, dayPartAt(scale, scale.total - 600f, 600f))
    }
}
