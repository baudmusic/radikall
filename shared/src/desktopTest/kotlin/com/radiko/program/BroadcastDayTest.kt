package com.radiko.program

import com.radiko.station.ProgramEntry
import com.radiko.text.plainTextSummary
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BroadcastDayTest {
    @Test
    fun dayChangesAtFiveInTheMorning() {
        assertEquals("20261122", broadcastDayKey("20261122050000"))
        assertEquals("20261122", broadcastDayKey("20261122235959"))
        assertEquals("20261122", broadcastDayKey("20261123000000"))
        assertEquals("20261122", broadcastDayKey("20261123045959"))
        assertEquals("20261121", broadcastDayKey("20261122045959"))
    }

    @Test
    fun lateNightTimesAreWrittenPastTwentyFour() {
        assertEquals("05:00", broadcastClock("20261122050000"))
        assertEquals("23:00", broadcastClock("20261122230000"))
        assertEquals("24:00", broadcastClock("20261123000000"))
        assertEquals("25:30", broadcastClock("20261123013000"))
        // 03:00–05:00 那档的结束时间按节目所属的播出日来写。
        assertEquals("29:00", broadcastClock("20261123050000", dayKey = "20261122"))
    }

    @Test
    fun replayWindowIsTodayPlusSevenBroadcastDays() {
        // 和 docs/timefree-feasibility.md 第 3 节的实测同一时刻：11/22 22:15。
        val now = parseTokyoCompactTimestamp("20261122221500")!!
        assertEquals("20261115", oldestReplayableDay(now))

        assertTrue(program("20261115050000", "20261115060000").isReplayableAt(now), "11/15 05:00 已比 168 小时早，但还在期限内")
        assertFalse(program("20261115030000", "20261115050000").isReplayableAt(now), "11/15 凌晨属于 11/14 的播出日")
        assertTrue(program("20261122130000", "20261122140000").isReplayableAt(now))
        assertFalse(program("20261122130000", "20261122140000", timefree = false).isReplayableAt(now))

        // 换日前（凌晨 4 点仍属于前一个播出日），期限也跟着前一天算。
        val beforeDawn = parseTokyoCompactTimestamp("20261123040000")!!
        assertEquals("20261115", oldestReplayableDay(beforeDawn))
    }

    @Test
    fun statusCoversAllFourStates() {
        val now = parseTokyoCompactTimestamp("20261122143800")!!
        assertEquals(ProgramStatus.Replayable, program("20261122130000", "20261122140000").statusAt(now))
        assertEquals(ProgramStatus.NotReplayable, program("20261120110000", "20261120112000", timefree = false).statusAt(now))
        assertEquals(ProgramStatus.NotReplayable, program("20261114130000", "20261114140000").statusAt(now))
        assertEquals(ProgramStatus.OnAir, program("20261122140000", "20261122150000").statusAt(now))
        assertEquals(ProgramStatus.Upcoming, program("20261122150000", "20261122160000").statusAt(now))
    }

    @Test
    fun groupsProgramsByBroadcastDay() {
        val days = listOf(
            program("20261123000000", "20261123010000"),
            program("20261122050000", "20261122060000"),
            program("20261123050000", "20261123060000"),
            program("20261122040000", "20261122050000"),
        ).groupByBroadcastDay()

        assertEquals(listOf("20261121", "20261122", "20261123"), days.map { it.dayKey })
        assertEquals(listOf("20261122050000", "20261123000000"), days[1].programs.map { it.startAt })
    }

    @Test
    fun isoTimestampCarriesTokyoOffset() {
        assertEquals("2026-11-20T06:00:00+09:00", tokyoIsoTimestamp(parseTokyoCompactTimestamp("20261120060000")!!))
    }

    @Test
    fun parsesReplayFlagFromSchedule() {
        val xml = """
            <prog ft="20261120110000" to="20261120112000"><title>テレフォン人生相談</title><ts_in_ng>2</ts_in_ng></prog>
            <prog ft="20261120112000" to="20261120113000"><title>ok</title><ts_in_ng>0</ts_in_ng></prog>
            <prog ft="20261120113000" to="20261120120000"><title>no flag</title></prog>
        """.trimIndent()
        assertEquals(listOf(false, true, true), parsePrograms("LFR", xml).map { it.timefreeAvailable })
    }

    @Test
    fun summarizesHtmlDescriptions() {
        assertEquals("一行目 二行目 & 三", plainTextSummary("一行目<br>二行目 &amp; 三"))
        assertEquals("あいう…", plainTextSummary("あいうえお", maxLength = 3))
    }

    private fun program(startAt: String, endAt: String, timefree: Boolean = true) = ProgramEntry(
        stationId = "FMJ",
        title = "test",
        description = "",
        performer = null,
        startAt = startAt,
        endAt = endAt,
        info = null,
        imageUrl = null,
        url = null,
        timefreeAvailable = timefree,
    )
}
