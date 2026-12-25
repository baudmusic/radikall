package com.radiko.posters

import com.radiko.content.RadikoContentRepository
import com.radiko.podcast.PodcastRepository
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking

class PostersTest {
    private class World {
        val asked = mutableListOf<String>()
        var offline = false
        val answers = mutableMapOf(
            "/contents/home_banners" to """{"homeBanners":[
                {"id":"3","name":"買い物","url":"https://shop.example.jp/","imageUrl":"https://i/3.png","displayOrder":1},
                {"id":"2","name":"もっと！ハロプロをラジオでも楽しもう！","url":"radiko://radiko.jp/specialties/hello","imageUrl":"https://i/2.png","displayOrder":"10"},
                {"id":"1","name":"年間ランキング2026","url":"https://radiko.jp/specialties/rank?x=1","imageUrl":"https://i/1.png","displayOrder":2}]}""",
            "/contents/specialties/hello" to """{"specialty":{"id":"hello","title":"ハロプロ特集","description":" 説明 ","sections":[
                {"title":"番組","radikontents":{"items":[{"type":"R_SEASON","id":"r1","recommendationText":"おすすめ"},{"type":"PODCAST_CHANNEL","id":"c1"},{"type":"SOMETHING_NEW","id":"x"}]}},
                {"title":"人","personality":{"items":[{"actorKey":"a1","imageUrl":""}]}},
                {"title":"空","radikontents":{"items":[]}}]}}""",
        )
        private val content = RadikoContentRepository(HttpClient(MockEngine { request ->
            val path = request.url.encodedPath.substringAfter("/v1")
            synchronized(asked) { asked += path }
            if (offline) throw IOException("offline")
            answers[path]?.let { respond(it) } ?: respond("", HttpStatusCode.NotFound)
        }))
        val posters = PosterRepository(content, PodcastRepository(content))
    }

    @Test
    fun onlyLinksIntoRadikoStay() {
        assertEquals(PosterKind.Special to "a-1", posterLink("radiko://radiko.jp/specialties/a-1"))
        assertEquals(PosterKind.Channel to "c", posterLink("https://radiko.jp/podcast/channels/c/"))
        assertEquals(PosterKind.Episode to "e", posterLink("https://radiko.jp/podcast/episodes/e#t"))
        listOf("https://radiko.jp.example.com/specialties/a", "https://radiko.jp/specialties/a/b", "https://lin.ee/x", "").forEach { assertNull(posterLink(it)) }
    }

    @Test
    fun spinesAreShort() {
        assertEquals("ハロプロ", shortName("もっとハロプロをラジオでも楽しもう！"))
        assertEquals("深夜の芸人ラジオ", shortName("深夜の芸人ラジオ特集"))
        assertEquals("特集", shortName("特集"))
    }

    @Test
    fun theShelfFollowsTheOfficialOrderWithoutTheAdverts() = runBlocking {
        val world = World()
        world.posters.refreshNow()
        assertEquals(listOf("1" to "年間ランキング2026", "2" to "ハロプロ"), world.posters.shelf.value.list.map { it.id to it.spine })
        // 名字问过一次就记着。
        world.asked.clear()
        world.posters.refreshNow()
        assertEquals(listOf("/contents/home_banners"), world.asked)
    }

    @Test
    fun aFailedRefreshKeepsTheShelf() = runBlocking {
        val world = World()
        world.posters.refreshNow()
        world.offline = true
        assertFailsWith<Exception> { world.posters.refreshNow() }
        assertEquals(2, world.posters.shelf.value.list.size)
    }

    @Test
    fun aSpecialIsAskedOnceAndKeepsWhatWeCanShow() = runBlocking {
        val world = World()
        val special = List(4) { async { world.posters.special("hello") } }.awaitAll().first()!!
        assertEquals(1, world.asked.size)
        assertEquals(listOf("番組", "人"), special.sections.map { it.title })
        assertEquals(listOf(SpecialItem.Show("r1", "おすすめ"), SpecialItem.Podcast("c1", "")), special.sections[0].items)
        assertNull(assertIs<SpecialItem.Person>(special.sections[1].items.single()).imageUrl)
        assertNull(world.posters.special("gone"))
    }
}
