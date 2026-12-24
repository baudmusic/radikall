package com.radiko.subtitles

import com.radiko.subtitles.engine.ChatUsage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TestTimeSource
import kotlinx.datetime.Instant

class SubtitleSettingsTest {
    private val key = "pk-" + "a".repeat(48)

    @Test
    fun pastedKeysAreCleaned() {
        assertEquals(key, normalizeKey(" $key\u200B\n"))
        assertEquals(key, normalizeKey("「$key」"))
        assertEquals(key, normalizeKey("Bearer $key"))
        assertEquals("pk-ab", normalizeKey("ｐｋ－ａｂ"))
        assertTrue(KeyShape("pk-abc****wxyz").masked)
        assertTrue(KeyShape("pk-密钥").nonAscii)
        assertFalse(KeyShape(key).run { masked || nonAscii })
    }

    @Test
    fun customServicesReplaceSiliconFlowOnlyWhenComplete() {
        assertFalse(SubtitleSettings().providers().ready)
        val plain = SubtitleSettings(apiKey = key).providers()
        assertEquals(listOf(ASR_MODEL, MT_MODEL), listOf(plain.asr?.model, plain.mt?.model))
        val groq = CustomEndpoint("https://api.groq.com/openai/v1/audio/transcriptions/", "k", " whisper-large-v3-turbo ")
        val mixed = SubtitleSettings(apiKey = key, customAsr = groq, customMt = CustomEndpoint(baseUrl = "https://x.test/v1")).providers()
        assertEquals("https://api.groq.com/openai/v1", mixed.asr?.baseUrl)
        assertEquals("whisper-large-v3-turbo", mixed.asr?.model)
        assertEquals(false, mixed.mt?.custom)
        assertEquals("自定义 api.groq.com whisper-large-v3-turbo", mixed.asr?.label)
    }

    @Test
    fun settingsFromOlderAndNewerVersionsKeepTheKey() {
        val old = decodeSubtitleSettings("""{"enabled":true,"apiKey":"$key","showJapanese":false}""")!!
        assertEquals(listOf(true, key, SubtitleDisplay.Zh), listOf(old.enabled, old.apiKey, old.display))
        assertEquals(SubtitleDisplay.Both, decodeSubtitleSettings("""{"apiKey":"$key","showJapanese":true}""")!!.display)
        val newer = decodeSubtitleSettings("""{"apiKey":"$key","display":"Romaji","textSize":"Large","somethingNew":1}""")!!
        assertEquals(listOf(key, SubtitleDisplay.Both, SubtitleTextSize.Large), listOf(newer.apiKey, newer.display, newer.textSize))
    }

    @Test
    fun translationFollowsSubtitlesUntilTheUserDecides() {
        val on = SubtitleSettings(enabled = true)
        assertTrue(on.autoTranslates(TranslateKind.Timeline))
        assertFalse(on.autoTranslates(TranslateKind.Episode))
        assertFalse(SubtitleSettings().autoTranslates(TranslateKind.Timeline))
        assertFalse(on.copy(auto = mapOf(TranslateKind.Timeline to false)).autoTranslates(TranslateKind.Timeline))
    }

    @Test
    fun keysNeverShowUpInText() {
        val settings = SubtitleSettings(apiKey = key, customMt = CustomEndpoint("https://x.test/v1", "secret-key", "m"))
        assertFalse(key in settings.toString())
        assertFalse(settings.providers().run { listOf(asr, mt) }.any { key in it.toString() || "secret-key" in it.toString() })
    }

    @Test
    fun spendingFollowsThePublishedPrices() {
        val noon = Instant.parse("2026-12-22T12:00:00+08:00").toEpochMilliseconds()
        val night = Instant.parse("2026-12-22T03:00:00+08:00").toEpochMilliseconds()
        val usage = ChatUsage(input = 1_000_000, cached = 500_000, output = 100_000)
        assertEquals(1.0 + 0.02 + 0.8, chatYuan(usage, noon), 1e-9)
        assertEquals((1.0 + 0.02 + 0.8) / 2, chatYuan(usage, night), 1e-9)

        var stored = ""
        val repository = SubtitleUsageRepository(read = { stored }, write = { stored = it })
        repository.recordAsr(custom = false, seconds = 3600.0, at = noon)
        repository.recordChat(custom = true, usage = usage, at = noon)
        val reloaded = SubtitleUsageRepository(read = { stored }, write = {}).state.value
        assertEquals(0.792, reloaded.total.yuan, 1e-9)
        assertEquals(1_100_000, reloaded.month(noon).customTokens)
        assertEquals(noon, reloaded.since)
        repository.reset()
        assertTrue(repository.state.value.total.isEmpty)
    }

    @Test
    fun numbersAreFormattedWithoutLocale() {
        assertEquals("0.079", 0.0792.fixed(3))
        assertEquals("12", 12.4.fixed(0))
        assertEquals("3.10", 3.1.fixed(2))
        assertEquals("-7", (-7.2).fixed(0))
    }

    @Test
    fun positionIsExtrapolatedBetweenPlayerReports() {
        val time = TestTimeSource()
        val clock = PlaybackClock(time)
        val at = Instant.parse("2026-12-22T01:30:00+09:00")
        assertNull(clock.now())
        clock.observe(at, playing = true)
        time += 0.6.seconds
        assertEquals(at + 0.6.seconds, clock.now())
        // 位置没变：不重新起算。
        clock.observe(at, playing = true)
        time += 0.3.seconds
        assertEquals(at + 0.9.seconds, clock.now())
        // 播放器卡住：最多往前推 2 秒。暂停：停在报的位置。
        time += 30.seconds
        assertEquals(at + 2.seconds, clock.now())
        clock.observe(at, playing = false)
        time += 5.seconds
        assertEquals(at, clock.now())
        clock.observe(null, playing = true)
        assertNull(clock.now())
    }
}
