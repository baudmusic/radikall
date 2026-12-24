package com.radiko.subtitles

import com.radiko.program.tokyoCompactTimestamp
import com.radiko.program.tokyoIsoTimestamp
import com.radiko.station.ProgramEntry
import com.radiko.subtitles.engine.EngineOptions
import com.radiko.subtitles.engine.EngineStatus
import com.radiko.subtitles.engine.LiveSource
import com.radiko.subtitles.engine.MasterRequest
import com.radiko.subtitles.engine.SubtitleApi
import com.radiko.subtitles.engine.SubtitleDiagnostics
import com.radiko.subtitles.engine.SubtitleEngine
import com.radiko.subtitles.engine.SubtitleSnapshot
import com.radiko.subtitles.engine.Yamnet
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
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicInteger
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.datetime.Clock
import kotlinx.datetime.Instant
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * 直播字幕：假的 radiko 按真实时间给出 90 秒的列表（最新的分片比现在晚十几秒，每 5.12 秒多一个），
 * 播放器比最新的分片晚 30 秒。
 */
class LiveSubtitleTest {
    private val asr = Provider(custom = false, baseUrl = "https://asr.test/v1", apiKey = "key", model = "asr")
    private val mt = Provider(custom = false, baseUrl = "https://mt.test/v1", apiKey = "key", model = "mt")
    private val began = Clock.System.now()

    /** 第 0 个分片的开头。 */
    private val base = Instant.fromEpochMilliseconds(began.toEpochMilliseconds() - 120_000)
    private val playerStart = began - 45.seconds

    private fun program(title: String, start: Instant, end: Instant) =
        ProgramEntry("TBS", title, "", null, tokyoCompactTimestamp(start), tokyoCompactTimestamp(end), null, null, null)

    private inner class World(
        programs: (Instant) -> ProgramEntry?,
        /** 第几次取媒体列表时地址过期。 */
        private val expiredListCall: Int = -1,
        private val expiredTokens: Set<String> = emptySet(),
        /** 第几次转写卡住不回应。 */
        private val stuckAsr: (Int) -> Boolean = { false },
        /** 切成两半重发以后，先发的那一半也卡住。 */
        private val stuckHalf: Boolean = false,
    ) {
        val masterCalls = AtomicInteger()
        val listCalls = AtomicInteger()
        val segmentCalls = ConcurrentLinkedQueue<Int>()
        val prompts = ConcurrentLinkedQueue<String>()
        private val asrCalls = AtomicInteger()
        private val firstAsrBytes = AtomicInteger()
        private val halves = AtomicInteger()
        private var stored = ""
        private val http = HttpClient(MockEngine { request -> handle(request) })
        val engine: SubtitleEngine

        init {
            val diag = SubtitleDiagnostics(asr, mt, "test")
            var token = 1
            val source = LiveSource(http, { seconds, renew ->
                if (renew) token++
                assertEquals(90, seconds)
                MasterRequest("https://radiko.test/so/playlist.m3u8?l=$seconds&lsid=${masterCalls.incrementAndGet()}", mapOf("X-Radiko-AuthToken" to "token$token"))
            }, diag)
            engine = SubtitleEngine(
                EngineOptions(
                    asr, mt, programs(playerStart) ?: program("台名", began, began), "TBSラジオ",
                    position = { playerStart + (Clock.System.now() - began) },
                    loadModel = { Yamnet(TestAudio.model) },
                    fetchSongs = { emptyList() },
                    liveProgramAt = { programs(Instant.fromEpochMilliseconds(it)) },
                ),
                SubtitleApi(http), source, SubtitleUsageRepository(read = { stored }, write = { stored = it }), diag,
            )
        }

        private suspend fun MockRequestHandleScope.handle(request: HttpRequestData): HttpResponseData {
            val path = request.url.encodedPath
            return when {
                path.endsWith("playlist.m3u8") ->
                    if (request.headers["X-Radiko-AuthToken"] in expiredTokens) respond("", HttpStatusCode.Forbidden)
                    else respond("#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1\nmedia.m3u8?${request.url.encodedQuery}\n")
                path.endsWith("media.m3u8") -> if (listCalls.incrementAndGet() == expiredListCall) respond("", HttpStatusCode.NotFound) else respond(mediaList())
                path.endsWith(".aac") -> {
                    val index = path.substringAfterLast('/').removeSuffix(".aac").toInt()
                    segmentCalls += index
                    respond(TestAudio.adts(List(SEGMENT_FRAMES) { TestAudio.frames[(index * SEGMENT_FRAMES + it) % TestAudio.frames.size] }))
                }
                path.endsWith("/audio/transcriptions") -> {
                    val call = asrCalls.incrementAndGet()
                    val bytes = request.body.toByteArray().size
                    if (call == 1) firstAsrBytes.set(bytes)
                    // 一段段一样长，明显短的就是切开重发的；不按第几次算，机器忙的时候先后会变。
                    val half = stuckHalf && call > 1 && bytes < firstAsrBytes.get() * 0.75 && halves.incrementAndGet() == 1
                    if (stuckAsr(call) || half) delay(60_000)
                    val random = Random(call)
                    fun sentence() = String(CharArray(14) { "あいうえおかきくけこさしすせそたちつてとなにぬねのはひふへほまみむめもやゆよらりるれろわ".random(random) }) + "。"
                    respond("""{"text":"${sentence()}${sentence()}"}""")
                }
                path.endsWith("/chat/completions") -> {
                    val prompt = Json.parseToJsonElement(request.body.toByteArray().decodeToString()).jsonObject["messages"]!!.jsonArray[0].jsonObject["content"]!!.jsonPrimitive.content
                    prompts += prompt
                    val count = Regex("^\\[(\\d+)] ", RegexOption.MULTILINE).findAll(prompt.substringAfter("只输出译文：")).count()
                    val lines = (1..count).joinToString("") { """data: {"choices":[{"delta":{"content":"[$it] 译文$it\n"}}]}""" + "\n\n" }
                    respond(lines + "data: [DONE]\n\n", headers = headersOf(HttpHeaders.ContentType, "text/event-stream"))
                }
                else -> respond("", HttpStatusCode.NotFound)
            }
        }

        private fun mediaList(): String {
            val count = ((Clock.System.now() - 15.seconds - base).inWholeMilliseconds / SEGMENT_MS).toInt()
            return buildString {
                appendLine("#EXTM3U\n#EXT-X-START:TIME-OFFSET=0")
                for (index in count - 18 until count) {
                    val at = base + (index * SEGMENT_MS).milliseconds
                    appendLine("#EXTINF:5.12,")
                    appendLine("#EXT-X-PROGRAM-DATE-TIME:" + tokyoIsoTimestamp(at).replace("+09:00", ".${(at.toEpochMilliseconds() % 1000).toString().padStart(3, '0')}+09:00"))
                    appendLine("https://radiko.test/seg/$index.aac")
                }
            }
        }

        suspend fun until(what: String, condition: (SubtitleSnapshot) -> Boolean): SubtitleSnapshot = try {
            withTimeout(25.seconds) { engine.snapshot.first(condition) }
        } catch (error: Exception) {
            throw AssertionError("$what 没等到：${engine.report()}", error)
        }
    }

    private fun run(world: World, check: suspend World.() -> Unit) = runBlocking {
        world.engine.start()
        try {
            world.check()
        } finally {
            world.engine.stop()
        }
    }

    private fun SubtitleSnapshot.at(second: Int) = lookup((playerStart + second.seconds).toEpochMilliseconds())
    private val single = program("深夜の番組", began - 60.minutes, began + 60.minutes)

    @Test
    fun followsNewSegmentsAheadOfThePlayer() = run(World({ single })) {
        until("第一段") { it.status == EngineStatus.Live && it.at(1).cue?.zh != null }
        // 又来了几个分片，接着往后处理：播放位置后面 8 秒以上一直有字幕。
        val later = until("后面的") { snapshot -> (1..22).all { snapshot.at(it).cue?.zh != null } }
        val played = (Clock.System.now() - began).inWholeSeconds.toInt()
        assertTrue(later.at(played + 5).covered, engine.report())
        val report = engine.report()
        assertTrue(Regex("播放器接上：落后最新音频 (2[5-9]|3[0-5])\\.").containsMatchIn(report), report)
        assertEquals(1, masterCalls.get(), "列表地址一直用同一个")
        assertEquals(segmentCalls.size, segmentCalls.toSet().size, "分片只下载一次")
    }

    @Test
    fun swapsAnExpiredListWithoutAnError() = run(World({ single }, expiredListCall = 2)) {
        // 要等新的分片才有的那几秒：一定是换过列表以后的。
        until("字幕") { snapshot -> (1..24).all { snapshot.at(it).cue?.zh != null } }
        val report = engine.report()
        assertTrue("媒体列表过期（404），换一个" in report, report)
        assertFalse(" error: " in report, report)
        assertEquals(2, masterCalls.get())
    }

    @Test
    fun renewsAnExpiredToken() = run(World({ single }, expiredTokens = setOf("token1"))) {
        until("字幕") { it.at(1).cue?.zh != null }
        assertEquals(2, masterCalls.get())
    }

    /** 转写服务碰到某些声音会卡住 20–30 秒：切成两半重发，后面的不用跟着等。 */
    @Test
    fun splitsAPieceTheServiceGetsStuckOn() = run(World({ single }, stuckAsr = { it == 1 })) {
        until("切开以后") { snapshot -> (1..18).all { snapshot.at(it).cue?.zh != null } }
        assertTrue((Clock.System.now() - began).inWholeSeconds < 10)
        val report = engine.report()
        assertTrue("两半先回来" in report, report)
    }

    /** 切成两半也有一半卡住：只有那一截没有字幕，8 秒后接着往后走。 */
    @Test
    fun givesUpOnTheHalfThatStaysStuck() = run(World({ single }, stuckAsr = { it == 1 }, stuckHalf = true)) {
        val done = until("放弃一截以后") { snapshot -> snapshot.at(18).cue?.zh != null }
        assertTrue((Clock.System.now() - began).inWholeSeconds < 16)
        assertTrue((1..18).any { done.at(it).failed } && (1..18).count { done.at(it).cue != null } >= 9, engine.report())
        assertTrue((1..18).all { done.at(it).failed || done.at(it).cue != null })
        assertTrue("有一截没等到，不要了" in engine.report())
    }

    /** 换节目：两档的句子不混在一批里翻，后一档用自己的节目名，也不带上一档的前文。 */
    @Test
    fun changesProgramWithTheSchedule() {
        val boundary = Instant.fromEpochSeconds((playerStart + 8.seconds).epochSeconds)
        val first = program("前の番組", began - 60.minutes, boundary)
        val second = program("次の番組", boundary, began + 60.minutes)
        run(World({ if (it < boundary) first else second })) {
            until("换档以后") { snapshot -> (1..20).all { snapshot.at(it).cue?.zh != null } }
            val report = engine.report()
            assertTrue("「次の番組」" in report.substringAfter("[事件]"), report)
            assertTrue(prompts.any { "前の番組" in it } && prompts.any { "次の番組" in it })
            assertTrue(prompts.none { "前の番組" in it && "次の番組" in it })
        }
    }

    private companion object {
        const val SEGMENT_FRAMES = 120
        const val SEGMENT_MS = 5120
    }
}
