package com.radiko.content

import com.radiko.station.OnAirSong
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.Clock
import kotlinx.datetime.Instant

class RadikoContentTest {
    private val start = Instant.parse("2026-12-23T01:00:00+09:00").toEpochMilliseconds()

    private class World {
        val asked = mutableListOf<String>()
        var now = Instant.parse("2026-12-24T12:00:00+09:00")
        var record = """{"program":{"id":"p1","startAt":"2026-12-22T16:00:00Z","hasChapter":true,"actorIds":["a1"],"summary":"<p>s</p>","rSeasonId":"r1","genre":{"program":{"name":"音楽"}}}}"""
        var offline = false
        private val answers = mapOf(
            "/v1/programs/p1/chapters" to """{"chapters":[
                {"id":"c2","fromSec":300,"toSec":900,"chapterType":"PROGRAM_CHAPTER_TYPE_GUEST","title":"短い","titleLong":"ゲスト : 竹内 まりや - 今年の仕事と手紙の話","summaryLong":" 摘要 "},
                {"id":"c1","fromSec":0,"toSec":300,"chapterType":"PROGRAM_CHAPTER_TYPE_TALK","titleLong":"オープニング"},
                {"id":"m1","fromSec":900,"toSec":1100,"isMusic":true,"musicTitle":"駅","musicArtist":"竹内まりや"},
                {"id":"n1","fromSec":1100,"toSec":1200,"chapterType":"PROGRAM_CHAPTER_TYPE_NEWS_WEATHER","titleLong":"ニュース"},
                {"id":"x","fromSec":1200,"toSec":1200,"titleLong":"長さなし"},
                {"id":"z","chapterType":"PROGRAM_CHAPTER_TYPE_SOMETHING_NEW","fromSec":1300,"toSec":1400,"titleLong":"新種"}]}""",
            "/v1/actors/a1" to """{"actor":{"name":"竹内まりや","images":[{"url":"m.jpg","sizeType":"m"},{"url":"s.jpg","sizeType":"s"}]}}""",
            "/v1/programs/p1/transcription" to """{"chunks":[{"fromSeconds":2.5,"toSeconds":4,"text":"です"},{"toSeconds":2.5,"text":" こんばんは "},{"fromSeconds":4,"toSeconds":4,"text":"空"}]}""",
            "/v1/programs/p1/chapters/highlights" to """{"highlights":[{"chapterId":"c1","fromSec":0,"toSec":300,"titleLong":"オープニング"}]}""",
            "/v1/r_seasons/r1" to """{"rSeason":{"url":"https://example.jp/","twitterAccountId":"@show","summary":" 毎週 "}}""",
        )
        val content = RadikoContentRepository(
            HttpClient(MockEngine { request ->
                val path = request.url.encodedPath
                synchronized(asked) { asked += path }
                if (offline) throw IOException("offline")
                val body = if ("/programs/stations/" in path) record else answers[path]
                if (body == null) respond("", HttpStatusCode.NotFound) else respond(body)
            }),
            object : Clock { override fun now() = this@World.now },
        )
    }

    @Test
    fun chaptersComeWithAbsoluteTimesGuestsAndFaces() = runBlocking {
        val chapters = World().content.chapters("TBS", "20261223010000")!!
        assertEquals(listOf("c1", "c2", "m1", "n1", "z"), chapters.map { it.id })
        val guest = chapters[1]
        assertEquals(listOf("竹内 まりや", "今年の仕事と手紙の話", "摘要", "s.jpg"), listOf(guest.guest, guest.title, guest.summary, guest.guestImageUrl))
        assertEquals(listOf(start + 300_000, start + 900_000), listOf(guest.start, guest.end))
        assertEquals("駅", chapters[2].song?.title)
        assertEquals(listOf(ChapterKind.Talk, ChapterKind.Guest, ChapterKind.Music, ChapterKind.News, ChapterKind.Other), chapters.map { it.kind })
    }

    @Test
    fun theSameThingIsAskedOnlyOnceAtATime() = runBlocking {
        val world = World()
        List(5) { async { world.content.chapters("TBS", "20261223010000") } }.awaitAll()
        world.content.highlights("TBS", "20261223010000")
        world.content.transcript("TBS", "20261223010000")
        assertEquals(1, world.asked.count { "/stations/" in it })
        assertEquals(1, world.asked.count { it.endsWith("/chapters") })
        assertEquals(5, world.content.knownChapters("TBS", "20261223010000")?.size)
    }

    @Test
    fun chaptersThatAreNotReadyAreAskedAgainLater() = runBlocking {
        val world = World()
        val ready = world.record
        world.record = ready.replace("\"hasChapter\":true", "\"hasChapter\":false")
        assertNull(world.content.chapters("TBS", "20261223010000"))
        world.record = ready
        assertNull(world.content.chapters("TBS", "20261223010000"))
        world.now = Instant.parse("2026-12-24T12:06:00+09:00")
        assertEquals(5, world.content.chapters("TBS", "20261223010000")?.size)
    }

    @Test
    fun anotherBroadcastIsNotUsed() = runBlocking {
        assertNull(World().content.record("TBS", "20261223013000"))
    }

    @Test
    fun failuresAreNotRemembered() = runBlocking {
        val world = World()
        world.offline = true
        assertFailsWith<IOException> { world.content.chapters("TBS", "20261223010000") }
        world.offline = false
        assertEquals(5, world.content.chapters("TBS", "20261223010000")?.size)
    }

    @Test
    fun transcriptStartsAtZeroWhenTheFirstTimeIsMissing() = runBlocking {
        val chunks = World().content.transcript("TBS", "20261223010000")!!
        assertEquals(listOf("こんばんは", "です"), chunks.map { it.text })
        assertEquals(listOf(start.toDouble(), start + 2_500.0), chunks.map { it.start })
    }

    @Test
    fun seasonKeepsOnlyUsableLinks() = runBlocking {
        val world = World()
        assertEquals("r1", world.content.record("TBS", "20261223010000")?.seasonId)
        assertEquals(Season("", "https://example.jp/", "show", "毎週"), world.content.season("r1"))
        assertNull(world.content.season("none"))
    }

    @Test
    fun songsFromTheLogWinOverSongsFromChapters() = runBlocking {
        val chapters = World().content.chapters("TBS", "20261223010000")!!
        val logged = buildTimeline(listOf(OnAirSong("駅", "竹内まりや", null, "2026-12-23T01:15:20+09:00")), chapters)
        assertEquals(listOf("c1", "c2", "song 920", "n1", "z"), logged.map(::label))
        assertEquals("song 900", buildTimeline(emptyList(), chapters).map(::label)[2])
    }

    private fun label(item: TimelineItem) = when (item) {
        is TimelineItem.Song -> "song ${(item.start - start) / 1000}"
        is TimelineItem.Part -> item.chapter.id
    }
}
