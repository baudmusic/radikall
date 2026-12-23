package com.radiko.program

import com.radiko.ui.screens.colorBlocks
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.headersOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

class SongCoverFinderTest {
    private fun track(title: String, artist: String, cover: String) =
        """{"title":"$title","artist":{"name":"$artist"},"album":{"cover_medium":"$cover"}}"""

    private fun rows(vararg row: String) = """{"data":[${row.joinToString(",")}]}"""

    private suspend fun find(title: String, artist: String, tracks: String, artists: String = rows(), photo: (String) -> Boolean = { true }) =
        findSongCover(title, artist, { kind, _ -> if (kind.isEmpty()) tracks else artists }, { photo(it) })

    @Test
    fun cleansUpHowTheStationWritesSongs() {
        fun first(title: String, artist: String) = coverCandidates(title, artist).first().let { it.titles.first() to it.artists.first() }
        assertEquals("Satisfaction Guaranteed" to "Horace Silver", first("(神奈川新聞BGM) Horace Silver 「Satisfaction Guaranteed", ""))
        assertEquals("Wildcat" to "Ratatat", first("(BGM1) Ratatat /Wildcat", ""))
        assertEquals("Some Like It Hot" to "The Power Station", first("(BGM) The Power Station /Some Like It Hot [raw ins", "The Power Station"))
        assertEquals("These Days" to "Jackson Browne", first("These Days 青春の日々", "Jackson Browne"))
        assertEquals("No Diggity" to "Blackstreet", first("No Diggity (feat. Dr. Dre) [Radio Version]", "Blackstreet"))
        assertEquals(listOf("Mari Natsuki", "夏木マリ"), coverCandidates("戦争は終わった", "夏木マリ Mari Natsuki").single().artists)
        assertEquals("neighbourhood", comparableName(coverCandidates("Livin' In A Dream", "Neighbourhood,The feat. Nipsey Hussle").single().artists.first()))
        // 垫乐的歌名、歌手有时写反，两种都试。
        assertEquals(2, coverCandidates("(BGM2) Flume", "Warm Thoughts").size)
        assertTrue(coverCandidates("(opening theme) CHIC", "").isEmpty())
    }

    @Test
    fun usesACoverOnlyWhenSongAndArtistBothMatch() = runBlocking<Unit> {
        val found = rows(
            track("Jingle Bells", "Somebody Else", "wrong-artist"),
            track("Jingle Bell Rock", "Diana Krall", "wrong-song"),
            track("Jingle Bells (Live)", "Diana Krall", "right"),
        )
        assertEquals("right", find("Jingle Bells", "Diana Krall", found))
        assertEquals("exact", find("Jackson", "Hillbilly Moon Explosion", rows(track("Jackson", "The Hillbilly Moon Explosion", "exact"))))
        assertEquals("accent", find("Nebulosa", "Tenorio Jr.", rows(track("Nebulosa", "Tenório Jr.", "accent"))))
        assertNull(find("Kids", "EPO", rows(track("Kids", "Depot", "no"))))
    }

    @Test
    fun fallsBackToARealArtistPhoto() = runBlocking<Unit> {
        fun artist(name: String, picture: String, fans: Int) = """{"name":"$name","picture_medium":"$picture","nb_fan":$fans}"""
        val none = rows()
        assertEquals("p", find("Song", "Vic Damone", none, rows(artist("Vic Damone Jr", "jr", 5), artist("Vic Damone", "p", 900))))
        assertEquals("oasis", find("Song", "Oasis", none, rows(artist("Oasis", "oasis", 4_000_000))))
        assertNull(find("Song", "Hiroshima", none, rows(artist("Hiroshima", "someone", 900))), "一个词的名字容易重名")
        assertNull(find("Song", "Vic Damone", none, rows(artist("Vic Damone", "https://x/images/artist//250.jpg", 900))))
        assertNull(find("Song", "Vic Damone", none, rows(artist("Vic Damone", "grey", 900)), photo = { false }))
    }

    @Test
    fun remembersAnswersButRetriesWhenDeezerIsBusy() = runBlocking<Unit> {
        var calls = 0
        val engine = MockEngine { request ->
            calls++
            if (request.method == HttpMethod.Get) assertEquals("en", request.headers[HttpHeaders.AcceptLanguage], "不然歌手名会被翻成片假名")
            when {
                request.method == HttpMethod.Head -> respond("", headers = headersOf(HttpHeaders.ContentLength, "3536"))
                calls == 1 -> respond("""{"error":{"type":"Exception","message":"Quota limit exceeded","code":4}}""")
                "artist" in request.url.encodedPath -> respond(rows("""{"name":"No Photo","picture_medium":"https://x/grey.jpg","nb_fan":3}"""))
                "Known" in request.url.parameters["q"].orEmpty() -> respond(rows(track("Known", "Some Band", "cover")))
                else -> respond(rows())
            }
        }
        HttpClient(engine).use { http ->
            val finder = SongCoverFinder(http)
            val known = songCoverRef("Known", "Some Band")
            assertNull(finder.cached(known))
            assertEquals("cover", finder.find(known), "限流不等于没有封面")
            assertEquals("cover", finder.cached(known))
            assertEquals(2, calls)
            val missing = songCoverRef("Nothing", "No Photo")
            assertNull(finder.find(missing), "灰色人像占位图不算照片")
            val after = calls
            assertNull(finder.find(missing))
            assertEquals("cover", finder.find(known))
            assertEquals(after, calls, "查过的不再查")
        }
    }

    @Test
    fun everySongGetsItsOwnStableColorBlocks() {
        fun key(title: String, artist: String) = colorBlocks(title, artist).let { Triple(it.colors, it.shapes, it.turns) }
        val keys = (1..300).map { key("Jingle Bells $it", "Band") }
        assertTrue(keys.toSet().size >= 298, "300 首里只有 ${keys.toSet().size} 种")
        assertEquals(key("White Christmas", "Bing Crosby"), key("White Christmas", "Bing Crosby"))
        assertTrue(keys.all { (colors, _, _) -> colors.toSet().size == 4 })
        assertNotNull(songOfCoverRef(songCoverRef("A/B 「C」", "")).takeIf { it == ("A/B 「C」" to "") })
    }
}
