package com.radiko.podcast

import com.radiko.content.RadikoContentRepository
import com.radiko.player.PodcastAudio
import com.radiko.player.PodcastEvent
import com.radiko.player.PodcastSound
import com.radiko.player.PodcastTrack
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockEngineConfig
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.testTimeSource

private fun episode(id: String, published: Long, length: Int = 1_800) = Episode(
    id, "ch", "番組", "TBSラジオ", "第${id}回", EpisodeTitle("第${id}回の話"), null, null, "介绍", "https://example.com/$id.mp3", length, published, "20261220", hasTranscript = false, hasChapters = false,
)

@OptIn(ExperimentalCoroutinesApi::class)
class PodcastPlayerTest {
    private val old = episode("1", 1)
    private val middle = episode("2", 2)
    private val newest = episode("3", 3)

    private class FakeAudio : PodcastAudio {
        override val sound = MutableStateFlow(PodcastSound())
        override val events = MutableSharedFlow<PodcastEvent>(extraBufferCapacity = 4)
        val calls = mutableListOf<String>()
        var next = false
        override fun load(track: PodcastTrack, position: Duration, speed: Float, play: Boolean) {
            calls += "load ${track.url.substringAfterLast('/')} ${position.inWholeSeconds}"
            sound.value = PodcastSound()
        }
        override fun describe(track: PodcastTrack) = Unit
        override fun resume() { calls += "resume" }
        override fun pause() { calls += "pause" }
        override fun seekTo(position: Duration) { calls += "seek ${position.inWholeSeconds}" }
        override fun setSpeed(speed: Float) { calls += "speed $speed" }
        override fun setHasNext(hasNext: Boolean) { next = hasNext }
        override fun close() { calls += "close" }
        fun hear(seconds: Int) { sound.value = PodcastSound(ready = true, position = seconds.seconds, duration = 1_800.seconds, playing = true) }
    }

    private class Rig(scope: TestScope) {
        val audio = FakeAudio()
        val library = PodcastLibrary(load = { "" }, save = {})
        // 请求也走测试的虚拟时钟，不然超时一瞬间就到了。
        private val content = RadikoContentRepository(HttpClient(MockEngine(MockEngineConfig().apply {
            dispatcher = UnconfinedTestDispatcher(scope.testScheduler)
            addHandler { respond("", HttpStatusCode.NotFound) }
        })))
        private val repository = PodcastRepository(content)
        var handed = 0
        val player = PodcastPlayer(audio, library, repository, PodcastArchive(repository), scope.backgroundScope, takeOver = { handed++ }, time = scope.testTimeSource).also { it.start() }
        val now get() = player.state.value
    }

    private fun test(run: suspend TestScope.() -> Unit) = runTest(UnconfinedTestDispatcher()) { run() }

    @Test
    fun remembersWhereItStopped() = test {
        val rig = Rig(this)
        rig.player.play(middle, listOf(old, middle, newest))
        assertEquals(1, rig.handed)
        assertEquals(listOf("load 2.mp3 0"), rig.audio.calls)
        assertTrue(rig.now.loading && rig.audio.next)
        rig.audio.hear(300)
        assertTrue(rig.now.playing && !rig.now.loading)
        rig.player.toggle()
        assertEquals(300, rig.library.state.value.heard.getValue("2").at)
        assertTrue(!rig.now.busy)
        // 换一集再回来：从停下的地方接着。
        rig.player.play(old, listOf(old, middle, newest))
        rig.player.play(middle, listOf(old, middle, newest))
        assertEquals("load 2.mp3 300", rig.audio.calls.last())
        // 刚点开没听几秒的不记。
        assertNull(rig.library.state.value.heard["1"])
    }

    @Test
    fun goesOnToTheNewerEpisode() = test {
        val rig = Rig(this)
        rig.player.play(middle, listOf(newest, old, middle))
        rig.audio.hear(1_799)
        rig.audio.events.emit(PodcastEvent.Ended)
        assertEquals("load 3.mp3 0", rig.audio.calls.last())
        assertTrue(rig.library.state.value.heard.getValue("2").done)
        // 最新的一集后面没有了：停在结尾，再点从头。
        rig.audio.hear(1_799)
        rig.audio.events.emit(PodcastEvent.Ended)
        assertTrue(!rig.now.busy)
        assertEquals(1_800.0, rig.now.position)
        rig.player.toggle()
        assertEquals(listOf("pause", "seek 0", "resume"), rig.audio.calls.takeLast(3))
    }

    @Test
    fun stopsWhenAskedAndLetsListenLaterDecide() = test {
        val rig = Rig(this)
        rig.library.setAutoNext(false)
        rig.player.play(middle, listOf(old, middle, newest))
        rig.audio.hear(1_790)
        rig.audio.events.emit(PodcastEvent.Ended)
        assertEquals("2", rig.now.episode?.id)
        assertTrue(!rig.now.busy)
        rig.library.setAutoNext(true)
        rig.player.onFinished = { it.id == "2" }
        rig.player.play(middle, listOf(old, middle, newest), at = 1_700.0)
        rig.audio.hear(1_790)
        rig.audio.events.emit(PodcastEvent.Ended)
        assertEquals("2", rig.now.episode?.id)
    }

    @Test
    fun systemControlsAndErrors() = test {
        val rig = Rig(this)
        rig.player.play(middle, listOf(old, middle, newest))
        rig.audio.hear(100)
        rig.audio.events.emit(PodcastEvent.Paused)
        assertTrue(!rig.now.busy)
        rig.audio.events.emit(PodcastEvent.Resumed)
        assertTrue(rig.now.busy)
        rig.player.skip(30)
        assertEquals("seek 130", rig.audio.calls.last())
        rig.audio.events.emit(PodcastEvent.Next)
        assertEquals("3", rig.now.episode?.id)
        // 没有这一集了：说清楚，不一直转圈。
        rig.audio.events.emit(PodcastEvent.Failed)
        assertEquals(PodcastError.Gone, rig.now.error)
        rig.player.close()
        assertNull(rig.now.episode)
        assertEquals("close", rig.audio.calls.last())
    }

    @Test
    fun updatesAndLater() {
        val library = PodcastLibrary(load = { "" }, save = {})
        library.save(ChannelRef("ch", "番組", "TBSラジオ", null))
        val fresh = newest.copy(publishedAt = Long.MAX_VALUE / 2)
        library.noteLatest("ch", fresh, 5)
        assertEquals(listOf("3"), library.state.value.newEpisodes().map { it.episode.id })
        library.setNewSince("ch", fresh.publishedAt)
        assertTrue(library.state.value.newEpisodes().isEmpty())
        val removed = library.unsave("ch")!!
        assertTrue(library.state.value.saved.isEmpty())
        library.restoreSaved(removed.first, removed.second)
        assertEquals(1, library.state.value.saved.size)
        library.addLater(old)
        library.addLater(middle)
        library.addLater(old)
        assertEquals(listOf("1", "2"), library.state.value.later.map { it.id })
        assertNull(library.state.value.later[0].description)
        assertEquals(0, library.removeLater("1"))
        library.restoreLater(old, 0)
        assertEquals("1", library.state.value.later[0].id)
    }

    @Test
    fun titlesLoseDatesAndTheShowName() {
        fun clean(title: String, channel: String, published: String = "20261220") = episodeTitle(title, channel, published)
        assertEquals(EpisodeTitle("ゲスト:吉井和哉", "吉井和哉", "20261215"), clean("2026/12/15 サカナクション山口一郎のオールナイトニッポン(ゲスト:吉井和哉)", "サカナクション山口一郎のオールナイトニッポン【オールナイトニッポンPODCAST】"))
        clean("【26/12/12配信】#092  ～熊本銀行 熊本屋台村 公開収録スペシャル～", "まさやん・田名網のポッドキャスト酒場", "20261212").let {
            assertEquals("熊本銀行 熊本屋台村 公開収録スペシャル～", it.text)
            assertEquals("20261212", it.day)
        }
        assertEquals("2.5次元の話", clean("2.5次元の話", "番組").text)
    }
}
