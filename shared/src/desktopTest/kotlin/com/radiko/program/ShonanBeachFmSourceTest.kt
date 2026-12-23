package com.radiko.program

import com.radiko.SpecialEdition
import com.radiko.station.SHONAN_BEACH_FM_ID
import com.radiko.station.StationRegistry
import com.radiko.station.fitLogo
import com.radiko.station.shonanBeachFm
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.Clock
import kotlinx.datetime.Instant

class ShonanBeachFmSourceTest {
    private val site = "https://www.beachfm.co.jp"

    /** 按官网页面的结构裁剪（2026-12 的几天）。 */
    private fun page(date: String, rows: String, previous: String? = null, recent: List<String> = emptyList()) = """
        <h2 class="blc-date">$date</h2>
        <div class="blc-table">
        <table width="733"><tbody>$rows</tbody></table></div>
        ${previous?.let { """<div class="blc-prev">  <p>一つ古い記事</p><a href="$site/ttdaily/$it/" rel="prev">前</a></div>""" }.orEmpty()}
        <ul>${recent.joinToString("") { """<li><a href="$site/ttdaily/$it/">日</a></li>""" }}</ul>
    """.trimIndent()

    private val sunday = page(
        "2026/12/20 Sun.🎄",
        """
        <tr>
        <th>07:53</th>
        <td><p>夜明けの月あかり (<a href="/stafflist/1/">森川いつみ</a>) (逗子魚勝サポート)<br />堀口すみれ子さん詩集より</p></td>
        </tr>
        <tr><th><h3>19:00</h3></th><td>
        <p>Melting Pod Radio (<a href="$site/stafflist/2/">ビビアン&amp;ジョージ</a>)</p>
        <p>What&#8217;s <strong>up</strong>
        today</p></td></tr>
        <tr></tr>
        <tr><th>23:00</th><td><p>&#8211;30 「BedtimeキュンStory」（<a href="$site/stafflist/556/">香川恵子</a>）<br />30-「a girl by Starlight」（<a href="$site/stafflist/21038/">ゆうな</a>）</p></td></tr>
        <tr><th>24:00</th><td><p><span>MIDNIGHT JAZZ</span></p></td></tr>
        <tr><th>28:00</th><td><p><span>MORNING JAZZ</span></p></td></tr>
        """.trimIndent(),
    )

    @Test
    fun parsesTitlesStaffSponsorsAndHalfHours() {
        val programs = assertNotNull(parseShonanDay(sunday)).programs
        assertEquals(
            listOf("夜明けの月あかり", "Melting Pod Radio", "「BedtimeキュンStory」", "「a girl by Starlight」", "MIDNIGHT JAZZ", "MORNING JAZZ"),
            programs.map { it.title },
        )
        assertEquals(listOf("森川いつみ", "ビビアン&ジョージ", "香川恵子", "ゆうな", null, null), programs.map { it.performer })
        assertEquals("逗子魚勝サポート<br>堀口すみれ子さん詩集より", programs[0].description)
        assertEquals("What’s up today", programs[1].description)
        assertTrue(programs.none { it.timefreeAvailable }, "没有往期音频，都不能回听")
    }

    @Test
    fun fillsEndTimesAndWritesLateHoursOnTheNextDay() {
        val programs = assertNotNull(parseShonanDay(sunday)).programs
        assertEquals("20261220075300" to "20261220190000", programs[0].startAt to programs[0].endAt)
        assertEquals("20261220230000" to "20261220233000", programs[2].startAt to programs[2].endAt)
        assertEquals("20261220233000" to "20261221000000", programs[3].startAt to programs[3].endAt)
        assertEquals("20261221000000" to "20261221040000", programs[4].startAt to programs[4].endAt)
        assertEquals("20261221040000" to "20261221060000", programs[5].startAt to programs[5].endAt)
        assertTrue(programs.all { broadcastDayKey(it.startAt) == "20261220" })
    }

    @Test
    fun readsStaffWithoutLinksAndStrayBrackets() {
        val rows = """
            <tr><th>18:00</th><td><p>SHONAN JAZZ （<a href="/stafflist/3/">鈴木梨江）</a></p></td></tr>
            <tr><th>23:00</th><td><p>Timeless Sound-Wave （沼澤尚）</p></td></tr>
            <tr><th>24:00</th><td><p>J.J.FRIDAY (<a href="/stafflist/4/">たがみえみこ</a>)（Bistrot à Vin asile サポート）</p></td></tr>
        """.trimIndent()
        val programs = assertNotNull(parseShonanDay(page("2026/12/18 Fri.", rows))).programs
        assertEquals(listOf("SHONAN JAZZ" to "鈴木梨江", "Timeless Sound-Wave" to "沼澤尚", "J.J.FRIDAY" to "たがみえみこ"), programs.map { it.title to it.performer })
        assertEquals("Bistrot à Vin asile サポート", programs[2].description)
    }

    @Test
    fun unexpectedPagesAreNotATimetable() {
        assertNull(parseShonanDay("<html><title>403 Forbidden</title></html>"))
        assertNull(parseShonanDay(page("2026/12/20", "")))
    }

    private class FixedClock(var time: Instant) : Clock {
        override fun now() = time
    }

    private fun simple(date: String, name: String, previous: String?, recent: List<String> = emptyList()) =
        page(date, """<tr><th>06:00</th><td><p>$name</p></td></tr><tr><th>24:00</th><td><p>$name late</p></td></tr>""", previous, recent)

    @Test
    fun walksBackSevenDaysOnceAndFindsTheCurrentProgram() = runBlocking<Unit> {
        val requested = mutableListOf<String>()
        val engine = MockEngine { request ->
            val path = request.url.toString().removePrefix(site)
            synchronized(requested) { requested += path }
            assertFalse(request.headers[HttpHeaders.UserAgent].orEmpty().contains("Mozilla"), "不冒充浏览器")
            assertTrue(request.headers.names().none { it.startsWith("X-Radiko") })
            when {
                path == "/ttdaily/" -> respond(simple("2026/12/22", "d22", "d21", listOf("d22", "d21", "d20")))
                path.startsWith("/ttdaily/d") -> {
                    val day = path.removePrefix("/ttdaily/d").trimEnd('/').toInt()
                    respond(simple("2026/12/$day", "d$day", "d${day - 1}"))
                }
                path.endsWith("now_play.json") -> respond("""{"program":"x","imagepath":"https:\/\/www.beachfm.co.jp\/a.jpg"}""")
                else -> respond("", HttpStatusCode.NotFound)
            }
        }
        HttpClient(engine).use { http ->
            // 东京 12-22 04:30：官网已经换成 22 日的节目表，正在播的是 21 日的 24:00 那档。
            val clock = FixedClock(Instant.parse("2026-12-21T19:30:00Z"))
            val source = ShonanBeachFmSource(http, clock)
            val now = source.nowPrograms()
            assertEquals(listOf("d21 late", "d22"), now.map { it.title })
            assertEquals(listOf("https://www.beachfm.co.jp/a.jpg", null), now.map { it.imageUrl })

            val week = source.weeklyPrograms()
            assertEquals((15..22).flatMap { listOf("d$it", "d$it late") }, week.map { it.title })
            assertEquals(week, source.weeklyPrograms())
            assertEquals(1, requested.count { it == "/ttdaily/" })
            assertEquals(requested.filter { it.startsWith("/ttdaily/") }.distinct().size, requested.count { it.startsWith("/ttdaily/") }, "过去的日子只取一次")
        }
    }

    @Test
    fun songsKeepExactTimesAndPastHoursAreFetchedOnce() = runBlocking<Unit> {
        val hours = mutableListOf<String>()
        var failing = false
        val engine = MockEngine { request ->
            if (request.url.encodedPath.endsWith("now_play.json")) {
                return@MockEngine respond("""{"datetime":"2026-12-22 21:49:30","program":"P","title":"On air","aartist":"Now","imagepath":""}""")
            }
            val hour = request.url.parameters["ah"]!!
            synchronized(hours) { hours += hour }
            if (failing) respond("", HttpStatusCode.InternalServerError)
            else respond("""[{"datetime":"2026-12-22 ${hour.padStart(2, '0')}:42:01","program":"P","title":"Song $hour &amp; more","aartist":"Fourplay [+] Eric Benét"}]""")
        }
        HttpClient(engine).use { http ->
            val clock = FixedClock(Instant.parse("2026-12-22T12:50:00Z")) // 东京 21:50
            val source = ShonanBeachFmSource(http, clock)
            val songs = source.songs(Instant.parse("2026-12-22T10:00:00Z"), Instant.parse("2026-12-22T13:00:00Z"))
            // 歌单接口还没有的、正在播的那一首补在最前面。
            assertEquals(
                listOf("2026-12-22T21:49:30+09:00", "2026-12-22T21:42:01+09:00", "2026-12-22T20:42:01+09:00", "2026-12-22T19:42:01+09:00"),
                songs.map { it.stampDate },
            )
            assertEquals("On air", songs[0].title)
            assertEquals("Song 21 & more", songs[1].title)
            assertEquals("Fourplay & Eric Benét", songs[1].artist)
            // 半小时的节目只要自己时段里的歌。
            assertEquals(1, source.songs(Instant.parse("2026-12-22T10:30:00Z"), Instant.parse("2026-12-22T11:00:00Z")).size)
            assertEquals(0, source.songs(Instant.parse("2026-12-22T10:00:00Z"), Instant.parse("2026-12-22T10:30:00Z")).size)
            assertEquals(listOf("19", "20", "21"), hours.sorted())

            // 过了一分钟，只重新取正在进行的这个小时；取不到时保留已经列出来的歌。
            clock.time = Instant.parse("2026-12-22T12:51:00Z")
            failing = true
            assertEquals(4, source.songs(Instant.parse("2026-12-22T10:00:00Z"), Instant.parse("2026-12-22T13:00:00Z")).size)
            assertEquals(listOf("19", "20", "21", "21"), hours.sorted())
        }
    }

    @Test
    fun repositoryRoutesOnlyThisStationToItsOwnSite() = runBlocking<Unit> {
        val hosts = mutableListOf<String>()
        val engine = MockEngine { request ->
            synchronized(hosts) { hosts += request.url.host }
            respond(if (request.url.host == "api.radiko.jp") "<radiko><ttl>300</ttl></radiko>" else sunday)
        }
        HttpClient(engine).use { http ->
            val clock = FixedClock(Instant.parse("2026-12-20T11:00:00Z"))
            val special = ProgramRepository(http, clock, ShonanBeachFmSource(http, clock))
            assertEquals("Melting Pod Radio", special.fetchAreaNowPrograms("JP14").programsByStation.getValue(SHONAN_BEACH_FM_ID).first().title)
            assertTrue(special.fetchWeeklyPrograms(SHONAN_BEACH_FM_ID).isNotEmpty())

            hosts.clear()
            assertTrue(special.fetchAreaNowPrograms("JP13").programsByStation.isEmpty())
            special.fetchWeeklyPrograms("TBS")
            ProgramRepository(http, clock, shonan = null).fetchAreaNowPrograms("JP14")
            assertEquals(setOf("api.radiko.jp"), hosts.toSet())
        }
    }

    @Test
    fun onlyTheSpecialEditionListsTheStation() {
        assertEquals(SpecialEdition.ENABLED, StationRegistry.getStation(SHONAN_BEACH_FM_ID) != null)
        assertNotNull(fitLogo(shonanBeachFm.id, 80f, 18f, 720f))
        assertTrue(StationRegistry.allStations.filter { it.id != SHONAN_BEACH_FM_ID }.all { it.liveUrl == null })
    }
}
