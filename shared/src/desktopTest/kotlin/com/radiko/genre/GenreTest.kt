package com.radiko.genre

import com.radiko.search.PopularProgram
import com.radiko.search.SearchResults
import com.radiko.settings.AppLanguage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.datetime.Instant

class GenreTest {
    private val now = Instant.parse("2026-12-24T12:00:00+09:00")

    private fun airing(station: String, title: String, start: String, end: String, type: String = "talk", host: String? = null): WeekAiring {
        val name = plainTitle(title)
        return WeekAiring(station, title, "", start, end, null, type, host, name, SearchResults.seriesKey(name))
    }

    @Test
    fun codesFindTheirWord() {
        assertEquals("culture", Genres.type("P012"))
        assertEquals(Genres.OTHER, Genres.type(""))
        assertEquals("musician", Genres.host("C004"))
        assertNull(Genres.host(""))
        // 每个编号只归一类。
        GenreAxis.entries.forEach { axis -> Genres.of(axis).flatMap { it.codes }.let { assertEquals(it.size, it.toSet().size) } }
    }

    @Test
    fun oneWeekOfTheSameShowIsOneRow() {
        val days = listOf(
            listOf(airing("TBS", "深夜の話", "20261224010000", "20261224020000", Genres.OTHER)),
            listOf(airing("TBS", "深夜の話", "20261222010000", "20261222020000", "talk", "talent"), airing("QRR", "朝の話", "20261223070000", "20261223080000")),
        )
        val shows = buildShows(days, emptyList(), now)
        assertEquals(listOf("深夜の話", "朝の話"), shows.map { it.title })
        // 最近一期没标类型，用标了的那天的。
        assertEquals(listOf("talk", "talent", 2, "20261224010000"), shows[0].let { listOf(it.type, it.host, it.days, it.latest.startAt) })
    }

    @Test
    fun partsOfOneAiringStartAtTheFirst() {
        val day = listOf(airing("TBS", "長い番組 11時~11時30分", "20261223110000", "20261223113000"), airing("TBS", "長い番組 11時30分~12時", "20261223113000", "20261223120000"))
        val show = buildShows(listOf(day), emptyList(), now).single()
        assertEquals(listOf("長い番組", "20261223110000", 1), listOf(show.title, show.latest.startAt, show.days))
    }

    @Test
    fun whatPeoplePlayComesFirstAndNetworkedShowsAppearOnce() {
        val day = listOf(
            airing("A", "全国の話", "20261223200000", "20261223210000"),
            airing("B", "全国の話", "20261223200000", "20261223210000"),
            airing("C", "新しい話", "20261224090000", "20261224100000"),
        )
        val popular = listOf(PopularProgram("B", "全国の話", "", "20261222200000", "20261222210000", null))
        assertEquals(listOf("B", "C"), buildShows(listOf(day), popular, now).map { it.latest.stationId })
        assertEquals(listOf("C", "A"), buildShows(listOf(day), emptyList(), now).map { it.latest.stationId })
    }

    @Test
    fun whatCannotBeReplayedIsLeftOut() {
        val day = listOf(airing("A", "まだ放送中", "20261224113000", "20261224123000"), airing("A", "もう古い", "20261210110000", "20261210120000"))
        assertEquals(emptyList(), buildShows(listOf(day), emptyList(), now))
    }

    @Test
    fun everyWordHasItsPlaceOnTheDial() {
        for (axis in GenreAxis.entries) for (language in AppLanguage.entries) for (width in listOf(288f, 328f, 380f, 560f, 1376f)) {
            val items = Genres.of(axis).map { BandItem(it.id, it.short(language).fold(0f) { sum, c -> sum + if (c.code < 0x300) 8 else 15 }, it.usual) }
            val bands = placeBands(items, width)
            assertEquals(items.map { it.id }, bands.flatten().map { it.id })
            bands.forEach { band ->
                assertEquals(BAND_LEAD, band.first().x)
                band.zipWithNext { a, b -> assertEquals(a.x + a.width, b.x) }
                band.forEach { segment ->
                    assertEquals(0, segment.width % BAND_STEP)
                    assertTrue(segment.width >= items.first { it.id == segment.id }.label + 10)
                }
                assertTrue(band.last().let { it.x + it.width } <= width)
            }
        }
    }
}
