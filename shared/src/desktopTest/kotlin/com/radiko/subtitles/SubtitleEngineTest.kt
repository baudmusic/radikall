package com.radiko.subtitles

import com.radiko.content.TranscriptChunk
import com.radiko.program.parseTokyoCompactTimestamp
import com.radiko.program.tokyoIsoTimestamp
import com.radiko.station.ProgramEntry
import com.radiko.subtitles.engine.ApiError
import com.radiko.subtitles.engine.EngineOptions
import com.radiko.subtitles.engine.EngineStatus
import com.radiko.subtitles.engine.MasterRequest
import com.radiko.subtitles.engine.ProblemKind
import com.radiko.subtitles.engine.SubtitleApi
import com.radiko.subtitles.engine.SubtitleDiagnostics
import com.radiko.subtitles.engine.SubtitleEngine
import com.radiko.subtitles.engine.SubtitleSnapshot
import com.radiko.subtitles.engine.TimefreeSource
import com.radiko.subtitles.engine.Yamnet
import com.radiko.subtitles.engine.ZhState
import com.radiko.subtitles.engine.problemOf
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** 整个引擎跑一遍：假的 radiko（循环播放测试语音）、假的转写和翻译服务，各种失败都能接着走，不留空档。 */
class SubtitleEngineTest {
    private val program = ProgramEntry("TBS", "深夜の番組", "", "伊集院光", "20261222010000", "20261222030000", null, null, null)
    private val start = parseTokyoCompactTimestamp(program.startAt)!!
    private val asr = Provider(custom = false, baseUrl = "https://asr.test/v1", apiKey = "key", model = "asr")
    private val mt = Provider(custom = false, baseUrl = "https://mt.test/v1", apiKey = "key", model = "mt")

    private class Faults(
        val asr: (call: Int) -> HttpStatusCode? = { null },
        val asrOffline: (call: Int) -> Boolean = { false },
        val mt: (call: Int) -> HttpStatusCode? = { null },
        val mtOffline: (call: Int) -> Boolean = { false },
        val expiredTokens: Set<String> = emptySet(),
    )

    /** [keyless]：没填 key；[script]：官方逐字稿；[chinese]：要不要中文。 */
    private inner class World(private val faults: Faults, keyless: Boolean = false, script: List<TranscriptChunk>? = null, chinese: Boolean = true) {
        val asrCalls = AtomicInteger()
        val mtCalls = AtomicInteger()
        val tokens = mutableListOf<String>()
        private var stored = ""
        val usage = SubtitleUsageRepository(read = { stored }, write = { stored = it })
        private val http = HttpClient(MockEngine { request -> handle(request) })
        val engine: SubtitleEngine

        init {
            val diag = SubtitleDiagnostics(asr, mt, "test")
            var token = 1
            val source = TimefreeSource(program, http, { seek, seconds, renew ->
                if (renew) token++
                tokens += "token$token"
                MasterRequest("https://radiko.test/tf/playlist.m3u8?seek=$seek&l=$seconds", mapOf("X-Radiko-AuthToken" to "token$token"))
            }, diag)
            engine = SubtitleEngine(
                EngineOptions(
                    asr = asr.takeUnless { keyless },
                    mt = mt.takeUnless { keyless },
                    program = program,
                    stationName = "TBSラジオ",
                    position = { start },
                    loadModel = { Yamnet(TestAudio.model) },
                    fetchSongs = { emptyList() },
                    fetchTranscript = { script },
                    wantsChinese = chinese,
                ),
                SubtitleApi(http),
                source,
                usage,
                diag,
            )
        }

        private suspend fun MockRequestHandleScope.handle(request: HttpRequestData): HttpResponseData {
            val url = request.url
            return when {
                url.encodedPath.endsWith("playlist.m3u8") -> {
                    if (request.headers["X-Radiko-AuthToken"] in faults.expiredTokens) respond("", HttpStatusCode.Forbidden)
                    else respond("#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1\nmedia.m3u8?${url.encodedQuery}\n")
                }
                url.encodedPath.endsWith("media.m3u8") -> respond(mediaList(url.parameters["seek"]!!, url.parameters["l"]!!.toInt()))
                url.encodedPath.endsWith(".aac") -> respond(segment(url.encodedPath.substringAfterLast('/').removeSuffix(".aac").toInt()))
                url.encodedPath.endsWith("/audio/transcriptions") -> {
                    val call = asrCalls.incrementAndGet()
                    val form = String(request.body.toByteArray(), Charsets.ISO_8859_1)
                    // 名字没有引号时硅基流动回 500。
                    assertTrue("name=\"file\"" in form && "name=\"model\"" in form && "ftypM4A" in form)
                    if (faults.asrOffline(call)) throw IOException("offline")
                    faults.asr(call)?.let { return respond("""{"message":"asr fault"}""", it) }
                    respond("""{"text":"${sentence(call * 2)}${sentence(call * 2 + 1)}"}""")
                }
                url.encodedPath.endsWith("/chat/completions") -> {
                    val call = mtCalls.incrementAndGet()
                    if (faults.mtOffline(call)) throw IOException("offline")
                    faults.mt(call)?.let { return respond("""{"error":{"message":"mt fault"}}""", it) }
                    respond(translation(request.body.toByteArray().decodeToString()), headers = headersOf(HttpHeaders.ContentType, "text/event-stream"))
                }
                else -> respond("", HttpStatusCode.NotFound)
            }
        }

        private fun mediaList(seek: String, seconds: Int): String {
            val from = parseTokyoCompactTimestamp(seek)!!
            val first = ((from - start).inWholeMilliseconds / SEGMENT_MS).toInt()
            return buildString {
                appendLine("#EXTM3U")
                repeat(seconds * 1000 / SEGMENT_MS + 1) { i ->
                    val at = start + ((first + i) * SEGMENT_MS).milliseconds
                    val millis = at.toEpochMilliseconds() % 1000
                    appendLine("#EXTINF:5.12,")
                    appendLine("#EXT-X-PROGRAM-DATE-TIME:" + tokyoIsoTimestamp(at).replace("+09:00", ".${millis.toString().padStart(3, '0')}+09:00"))
                    appendLine("${first + i}.aac")
                }
            }
        }

        private fun segment(index: Int): ByteArray =
            TestAudio.adts(List(SEGMENT_FRAMES) { TestAudio.frames[(index * SEGMENT_FRAMES + it) % TestAudio.frames.size] })

        private fun translation(body: String): String {
            val prompt = Json.parseToJsonElement(body).jsonObject["messages"]!!.jsonArray[0].jsonObject["content"]!!.jsonPrimitive.content
            val count = Regex("^\\[(\\d+)] ", RegexOption.MULTILINE).findAll(prompt.substringAfter("只输出译文：")).count()
            return buildString {
                (1..count).forEach { append("""data: {"choices":[{"delta":{"content":"[$it] 译文$it\n"}}]}""").append("\n\n") }
                append("""data: {"choices":[{"delta":{"content":"更正：无\n新名字：无"}}],"usage":{"prompt_tokens":100,"completion_tokens":20}}""").append("\n\ndata: [DONE]\n\n")
            }
        }

        suspend fun until(what: String, condition: (SubtitleSnapshot) -> Boolean): SubtitleSnapshot = try {
            withTimeout(25.seconds) { engine.snapshot.first(condition) }
        } catch (error: Exception) {
            throw AssertionError("$what 没等到：${engine.report()}", error)
        }
    }

    private fun run(faults: Faults = Faults(), check: suspend World.() -> Unit) = run(World(faults), check)

    private fun run(world: World, check: suspend World.() -> Unit) = runBlocking {
        world.engine.start()
        try {
            world.check()
        } finally {
            world.engine.stop()
        }
    }

    /** 每 4 秒一句的官方逐字稿，写满前 [seconds] 秒。 */
    private fun script(seconds: Int) = (0 until seconds / 4).map { i ->
        val at = start.toEpochMilliseconds() + i * 4_000.0
        TranscriptChunk(at, at + 4_000, "${sentence(i)}")
    }

    @Test
    fun officialTranscriptReplacesTranscriptionAndIsTranslated() = run(World(Faults(), script = script(600))) {
        val snapshot = until("字幕") { it.complete() }
        assertEquals(0, asrCalls.get())
        assertEquals(0.0, usage.state.value.total.asrSec)
        // 时间是逐字稿原来的，不是按字数估的。
        assertTrue(snapshot.cues.all { (it.start - start.toEpochMilliseconds()) % 4_000 == 0L })
    }

    @Test
    fun worksWithoutAKeyWhenThereIsATranscript() = run(World(Faults(), keyless = true, script = script(600))) {
        val snapshot = until("日文") { current -> (1..80).all { current.at(it).cue != null } }
        assertTrue(!snapshot.translating && snapshot.cues.all { it.zhState == ZhState.Off })
        assertEquals(0, asrCalls.get() + mtCalls.get())
    }

    @Test
    fun saysSoWhenThereIsNeitherKeyNorTranscript() = run(World(Faults(), keyless = true)) {
        val status = until("提示") { it.status is EngineStatus.Failed }.status as EngineStatus.Failed
        assertEquals(ProblemKind.NoKey, status.problem.kind)
    }

    @Test
    fun partsMissingFromTheTranscriptAreTranscribed() = run(World(Faults(), script = script(28))) {
        until("字幕") { current -> (1..27).all { current.at(it).cue?.zh != null } && (40..80).all { current.at(it).cue?.zh != null } }
        assertTrue(asrCalls.get() > 0)
    }

    @Test
    fun japaneseOnlyDoesNotSpendOnTranslation() = run(World(Faults(), script = script(600), chinese = false)) {
        until("日文") { current -> (1..80).all { current.at(it).cue != null } }
        assertEquals(0, mtCalls.get())
        engine.setWantsChinese(true)
        until("中文") { it.complete() }
    }

    private fun SubtitleSnapshot.at(second: Int) = lookup((start + second.seconds).toEpochMilliseconds())

    /** 前 80 秒每一秒都有字幕、而且翻好了（测试语音里没有音乐）。 */
    private fun SubtitleSnapshot.complete() = (1..80).all { at(it).cue?.zh != null }

    @Test
    fun coversTheLeadWithTranslatedSubtitles() = run {
        val done = until("字幕") { it.complete() && it.status is EngineStatus.Ahead }
        assertTrue((done.status as EngineStatus.Ahead).seconds >= 90)
        assertEquals(false, done.at(150 + 60).covered)
        assertTrue(usage.state.value.total.run { asrSec > 80 && tokens > 0 && yuan > 0 })
        assertTrue("伊集院光[出演者]" in engine.report())
    }

    @Test
    fun retriesFromTheFailedPartAfterTheNetworkDrops() = run(Faults(asrOffline = { it in 2..9 })) {
        until("恢复") { it.complete() }
        assertTrue("网络错误" in engine.report())
    }

    @Test
    fun skipsOnePartTheServiceRefuses() = run(Faults(asr = { if (it == 2) HttpStatusCode.BadRequest else null })) {
        val done = until("继续往后") { snapshot -> snapshot.status is EngineStatus.Ahead && snapshot.at(80).cue?.zh != null }
        assertTrue((1..80).any { done.at(it).failed })
        assertTrue((1..80).all { done.at(it).failed || done.at(it).cue != null })
    }

    @Test
    fun stopsWhenRetryingCannotHelp() {
        for ((status, kind) in listOf(HttpStatusCode.PaymentRequired to ProblemKind.Balance, HttpStatusCode.Unauthorized to ProblemKind.Key, HttpStatusCode.NotFound to ProblemKind.Rejected)) {
            run(Faults(asr = { status })) {
                val failed = until("停下") { it.status is EngineStatus.Failed }.status as EngineStatus.Failed
                assertEquals(kind, failed.problem.kind)
                assertTrue("asr fault" in failed.problem.detail)
            }
        }
    }

    /** 中文输入法把 key 打成了带汉字的：说是 key 的问题，不当成断网一直重试。 */
    @Test
    fun aKeyWithStrayCharactersIsAKeyProblem() = runBlocking {
        val api = SubtitleApi(HttpClient(MockEngine { error("不该发出去") }))
        val bad = Provider(custom = false, baseUrl = "https://asr.test/v1", apiKey = "sk-泼", model = "asr")
        val error = assertFailsWith<ApiError> { api.transcribe(bad, ByteArray(8)) }
        assertEquals(ProblemKind.Key, problemOf(error).kind)
    }

    @Test
    fun showsJapaneseUntilTranslationComesBack() = run(Faults(mtOffline = { it <= 6 })) {
        val behind = until("提示翻译出问题") { it.translateProblem != null }
        assertEquals(ProblemKind.Network, assertNotNull(behind.translateProblem).kind)
        assertNotNull(behind.at(5).cue)
        val done = until("恢复") { it.complete() }
        assertEquals(null, done.translateProblem)
    }

    @Test
    fun renewsAnExpiredToken() = run(Faults(expiredTokens = setOf("token1"))) {
        until("字幕") { it.complete() }
        assertEquals("token1", tokens.first())
        assertTrue(tokens.drop(1).all { it == "token2" })
    }

    private companion object {
        const val SEGMENT_FRAMES = 120
        const val SEGMENT_MS = 5120

        /** 每次转写给一句不一样的：太像的句子会被接缝去重删掉。 */
        fun sentence(index: Int): String {
            val random = Random(index)
            return String(CharArray(14) { "あいうえおかきくけこさしすせそたちつてとなにぬねのはひふへほまみむめもやゆよらりるれろわ".random(random) }) + "。"
        }
    }
}
