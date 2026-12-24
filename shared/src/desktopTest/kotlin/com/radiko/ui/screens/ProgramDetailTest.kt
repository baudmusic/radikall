package com.radiko.ui.screens

import com.radiko.i18n.AppLocalizer
import com.radiko.library.FavoriteProgram
import com.radiko.library.LibraryRepository
import com.radiko.program.ProgramStatus
import com.radiko.program.parseTokyoCompactTimestamp
import com.radiko.settings.AppLanguage
import com.radiko.station.ProgramEntry
import kotlinx.datetime.Clock
import kotlinx.datetime.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** 第六轮：节目详情（播出归组、时段写法）和「我的」的移出 / 撤销。 */
class ProgramDetailTest {
    private fun entry(title: String, start: String, end: String, performer: String? = null, timefree: Boolean = true) =
        ProgramEntry("LFR", title, "", performer, start, end, null, null, null, timefree)

    // 2026-12-03（周四）晚上 22:30：MUSIC10 正在播。
    private val now: Instant = parseTokyoCompactTimestamp("20261203223000")!!

    private val week = listOf(
        entry("オールナイトニッポン MUSIC10", "20261130220000", "20261201000000", "森山良子"),
        entry("オールナイトニッポン MUSIC10", "20261201220000", "20261202000000", "鈴木杏樹"),
        entry("オールナイトニッポン MUSIC10", "20261202220000", "20261203000000", "名取裕子", timefree = false),
        entry("オールナイトニッポン MUSIC10", "20261203220000", "20261204000000", "渡辺満里奈"),
        entry("オールナイトニッポン MUSIC10", "20261207220000", "20261208000000"),
        entry("オールナイトニッポン MUSIC10", "20261208220000", "20261209000000"),
        entry("オールナイトニッポン MUSIC10", "20261209220000", "20261210000000"),
        entry("佐久間宣行のオールナイトニッポン0(ZERO)", "20261203270000".let { "20261204030000" }, "20261204043000"),
    )

    @Test
    fun airingsGroupBySeriesAndDescribeTheNextOneNotYetAired() {
        val airings = DetailAirings(week, "オールナイトニッポン MUSIC10", now)
        assertEquals(7, airings.all.size)
        assertEquals("20261203220000", airings.onAir?.startAt)
        // 正在播的不算：详情写下一次还没播的那一期。
        assertEquals("20261207220000", airings.reference?.startAt)
        assertEquals(listOf("20261201220000", "20261130220000"), airings.replayable.map { it.startAt })
        assertEquals(ProgramStatus.NotReplayable, airings.statusOf(airings.all.first { it.startAt == "20261202220000" }))
        // 「每一期」：正在播、播完的（新的在上）；还没播的是上面一排铃铛（近的在前）。
        assertEquals(listOf("20261203220000", "20261202220000", "20261201220000", "20261130220000"), airings.episodes.map { it.startAt })
        assertEquals(listOf("20261207220000", "20261208220000", "20261209220000"), airings.upcoming.map { it.startAt })
    }

    @Test
    fun withoutAnUpcomingAiringTheOneOnAirThenTheLatestReplayableIsTheReference() {
        val pastOnly = week.filter { it.startAt < "20261204000000" }
        assertEquals("20261203220000", DetailAirings(pastOnly, "オールナイトニッポン MUSIC10", now).reference?.startAt)
        val later = parseTokyoCompactTimestamp("20261204120000")!!
        val airings = DetailAirings(pastOnly, "オールナイトニッポン MUSIC10", later)
        assertNull(airings.onAir)
        assertEquals("20261203220000", airings.reference?.startAt)
    }

    @Test
    fun weeklySlotNamesTheWeekdays() {
        val zh = AppLocalizer.strings(AppLanguage.SIMPLIFIED_CHINESE)
        val airings = DetailAirings(week, "オールナイトニッポン MUSIC10", now)
        assertEquals("周一至周四 22:00–24:00", weeklySlot(zh, airings.all, airings.reference!!))
        val ja = AppLocalizer.strings(AppLanguage.JAPANESE)
        assertEquals("月〜木曜 22:00–24:00", weeklySlot(ja, airings.all, airings.reference!!))

        val sunday = listOf(
            entry("サンデー・ソングブック", "20261129140000", "20261129145500"),
            entry("サンデー・ソングブック", "20261206140000", "20261206145500"),
        )
        assertEquals("每周日 14:00–14:55", weeklySlot(zh, sunday, sunday[0]))
        // 深夜的写成 25:00（radiko 播出日）。
        val lateNight = listOf(entry("深夜", "20261203010000", "20261203030000"), entry("深夜", "20261205010000", "20261205030000"))
        assertEquals("周三、周五 25:00–27:00", weeklySlot(zh, lateNight, lateNight[0]))
    }

    @Test
    fun removedFavoritesGoBackToTheirPlaceOnUndo() {
        val clock = object : Clock { override fun now(): Instant = now }
        val library = LibraryRepository(load = { "" }, save = {}, clock = clock)
        listOf("FMT", "FMJ", "LFR").forEach(library::toggleFavoriteStation)
        val index = library.removeFavoriteStation("FMJ")
        assertEquals(1, index)
        assertEquals(listOf("FMT", "LFR"), library.state.value.favoriteStations)
        library.restoreFavoriteStation("FMJ", index)
        assertEquals(listOf("FMT", "FMJ", "LFR"), library.state.value.favoriteStations)
        assertEquals(-1, library.removeFavoriteStation("TBS"))

        val a = FavoriteProgram("FMT", "A", startAt = "20261129140000", endAt = "20261129145500")
        val b = FavoriteProgram("LFR", "B", startAt = "20261203220000", endAt = "20261204000000")
        library.toggleFavoriteProgram(a)
        library.toggleFavoriteProgram(b) // 新收藏的在最前面：[b, a]
        val at = library.removeFavoriteProgram(a)
        assertEquals(1, at)
        library.restoreFavoriteProgram(a, at)
        assertEquals(listOf("B", "A"), library.state.value.favoritePrograms.map { it.title })
    }
}
