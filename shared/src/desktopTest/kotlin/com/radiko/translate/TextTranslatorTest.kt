package com.radiko.translate

import com.radiko.settings.AppLanguage
import com.radiko.subtitles.Provider
import com.radiko.subtitles.SubtitleUsageRepository
import com.radiko.subtitles.engine.ApiError
import com.radiko.subtitles.engine.ChatResult
import com.radiko.subtitles.engine.ProblemKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.Clock
import kotlinx.datetime.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class TextTranslatorTest {
    private val provider = Provider(custom = true, baseUrl = "https://mt.test/v1", apiKey = "k", model = "m")

    private inner class World(scope: TestScope, stored: String? = null, var needsTurn: Boolean = false, var subtitles: Boolean = false) {
        val prompts = mutableListOf<String>()
        var saved = stored
        var answer: (List<String>) -> String = { sources -> sources.indices.joinToString("\n") { "[${it + 1}] 译${sources[it].filter(Char::isDigit)}" } }
        var failure: ApiError? = null
        val translator = TextTranslator(
            chat = { _, prompt, _, _, onText ->
                prompts += prompt
                delay(500)
                failure?.let { throw it }
                val sources = prompt.substringAfter("\n\n").lines().map { it.substringAfter("] ") }
                val content = answer(sources)
                onText(content)
                ChatResult(content, 100, 500, null)
            },
            usage = SubtitleUsageRepository(read = { "" }, write = {}),
            subtitlesNeedTurn = { needsTurn },
            subtitlesRunning = { subtitles },
            read = { saved },
            write = { saved = it },
            clock = object : Clock { override fun now() = Instant.fromEpochMilliseconds(1_800_000_000_000 + scope.currentTime) },
            main = StandardTestDispatcher(scope.testScheduler),
            background = StandardTestDispatcher(scope.testScheduler),
        )

        fun want(vararg sources: String, tapped: Boolean = false) =
            translator.want(provider, TextFormat.Part, AppLanguage.SIMPLIFIED_CHINESE, "番組", sources.toList(), tapped)

        fun text(source: String) = translator.texts.value[TextKey(TextFormat.Part, AppLanguage.SIMPLIFIED_CHINESE, source)]
        fun failed(source: String) = translator.texts.value.failed(TextKey(TextFormat.Part, AppLanguage.SIMPLIFIED_CHINESE, source))
    }

    @Test
    fun longListsAreSplitAndRememberedOnTheDevice() = runTest {
        val world = World(this)
        val sources = List(25) { "話題$it｜-" }.toTypedArray()
        world.want(*sources)
        runCurrent()
        assertEquals(2, world.prompts.size)
        advanceUntilIdle()
        assertEquals(3, world.prompts.size)
        assertTrue(sources.all { world.text(it) != null })
        // 重新打开以后不再翻第二遍。
        val again = World(this, stored = world.saved)
        again.want(*sources)
        advanceUntilIdle()
        assertEquals(0, again.prompts.size)
        assertEquals("译7", again.text("話題7｜-"))
    }

    @Test
    fun inventedLinesAreAskedOnceMoreThenShownInJapanese() = runTest {
        val world = World(this)
        world.answer = { sources -> sources.mapIndexed { i, _ -> "[${i + 1}] 他的代表作是《Plastic Love》" }.joinToString("\n") }
        world.want("東京都出身")
        advanceUntilIdle()
        assertEquals(2, world.prompts.size)
        assertNull(world.text("東京都出身"))
        assertTrue(world.failed("東京都出身"))
        // 用户再点一次就重来。
        world.answer = { "[1] 出生于东京都" }
        world.want("東京都出身", tapped = true)
        advanceUntilIdle()
        assertEquals("出生于东京都", world.text("東京都出身"))
    }

    @Test
    fun automaticWorkWaitsForSubtitlesButATapDoesNotWaitLong() = runTest {
        val world = World(this, needsTurn = true, subtitles = true)
        world.want("自動1")
        advanceTimeBy(4_000)
        assertEquals(0, world.prompts.size)
        world.want("手動2", tapped = true)
        advanceTimeBy(7_000)
        assertEquals("译2", world.text("手動2"))
        assertNull(world.text("自動1"))
        world.needsTurn = false
        advanceUntilIdle()
        assertEquals("译1", world.text("自動1"))
    }

    @Test
    fun leavingThePageDropsWhatHasNotStarted() = runTest {
        val world = World(this)
        val sources = List(40) { "話題$it｜-" }.toTypedArray()
        val release = world.want(*sources)
        runCurrent()
        release()
        advanceUntilIdle()
        assertEquals(2, world.prompts.size)
    }

    @Test
    fun aBadKeyStopsAutomaticWorkAndATapSaysWhy() = runTest {
        val world = World(this)
        val said = mutableListOf<ProblemKind>()
        val listener = launch { world.translator.problems.collect { said += it } }
        world.failure = ApiError(401, "no")
        world.want("一1", "二2")
        advanceUntilIdle()
        assertEquals(1, world.prompts.size)
        world.want("三3")
        advanceUntilIdle()
        assertEquals(1, world.prompts.size)
        assertTrue(said.isEmpty())
        world.want("三3", tapped = true)
        advanceUntilIdle()
        assertEquals(listOf(ProblemKind.Key), said)
        listener.cancel()
    }

    @Test
    fun networkTroubleIsRetriedQuietly() = runTest {
        val world = World(this)
        world.failure = ApiError(0, "offline", network = true)
        world.want("一1")
        advanceTimeBy(10_000)
        assertEquals(1, world.prompts.size)
        world.failure = null
        advanceUntilIdle()
        assertEquals("译1", world.text("一1"))
    }

    @Test
    fun onlyFaithfulTranslationsPass() {
        assertFalse(isInvented("1975年にデビュー｜角松敏生の話", "1975 年出道，聊角松敏生"))
        assertFalse(isInvented("75年デビュー", "1975 年出道"))
        assertTrue(isInvented("デビュー", "1975 年出道"))
        assertTrue(isInvented("東京出身", "代表作《Plastic Love》"))
        assertTrue(isInvented("新曲を紹介します", "新曲を紹介します"))
        assertFalse(isInvented("サザンオールスターズの新曲", "介绍サザンオールスターズ的新歌"))
    }

    @Test
    fun answersAreReadLineByLineWhileStreaming() {
        assertEquals(mapOf(1 to "标题｜摘要"), parseTextLines("[1] 标题｜摘要\n[2] 还没收", 2, complete = false))
        assertEquals(mapOf(1 to "a", 2 to "b"), parseTextLines("【1】a\r\n2. b\n[9] c", 2, complete = true))
    }
}
