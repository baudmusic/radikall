package com.radiko.subtitles

import com.radiko.subtitles.engine.AacConfig
import com.radiko.subtitles.engine.AacFrame
import com.radiko.subtitles.engine.LEAD_MAX_MS
import com.radiko.subtitles.engine.LEAD_MIN_MS
import com.radiko.subtitles.engine.ListenTracker
import com.radiko.subtitles.engine.PCM_RATE
import com.radiko.subtitles.engine.Pause
import com.radiko.subtitles.engine.Pcm
import com.radiko.subtitles.engine.Yamnet
import com.radiko.subtitles.engine.YamnetWindow
import com.radiko.subtitles.engine.decodeAac
import com.radiko.subtitles.engine.findPauses
import com.radiko.subtitles.engine.frameLoudness
import com.radiko.subtitles.engine.isMusic
import com.radiko.subtitles.engine.isQuiet
import com.radiko.subtitles.engine.musicGaps
import com.radiko.subtitles.engine.leadFor
import com.radiko.subtitles.engine.muxM4a
import com.radiko.subtitles.engine.parseAdts
import com.radiko.subtitles.engine.planPauseChunks
import com.radiko.subtitles.engine.resampleTo16k
import com.radiko.subtitles.engine.trimMusicEdges
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

class SubtitleAudioTest {
    @Test
    fun adtsFramesSurviveIntoTheM4a() {
        val clip = TestAudio.frames
        val adts = byteArrayOf(0x49, 0x44, 0x33, 4, 0, 0, 0, 0, 0, 2, 9, 9) + TestAudio.adts(clip.take(20))
        val parsed = parseAdts(adts)
        assertEquals(TestAudio.config, parsed.config)
        assertEquals(20, parsed.payloads.size)
        assertContentEquals(clip[7], parsed.payloads[7])

        val m4a = muxM4a(TestAudio.config, parsed.payloads.mapIndexed { i, data -> AacFrame(i.toDouble(), data) })
        assertEquals(clip.take(20).map { it.toList() }, TestAudio.readFrames(m4a).map { it.toList() })
    }

    @Test
    fun decodedSpeechHasTheRightLengthAndIsNotSilent() {
        val pcm = decodeAac(TestAudio.config, TestAudio.frames.map { AacFrame(0.0, it) })
        assertEquals(TestAudio.frames.size * 1024, pcm.samples.size)
        val resampled = resampleTo16k(pcm)
        assertEquals(pcm.samples.size.toLong() * PCM_RATE / pcm.rate, resampled.size.toLong())
        assertTrue(sqrt(resampled.sumOf { it.toDouble() * it } / resampled.size) > 0.01)
    }

    @Test
    fun resamplingKeepsAToneAndDropsWhatWouldAlias() {
        fun tone(frequency: Double) = Pcm(FloatArray(24000) { sin(2 * PI * frequency * it / 24000).toFloat() }, 24000)
        fun level(samples: FloatArray) = sqrt(samples.drop(500).dropLast(500).sumOf { it.toDouble() * it } / (samples.size - 1000))
        val kept = resampleTo16k(tone(1000.0))
        assertEquals(16000, kept.size)
        assertEquals(sqrt(0.5), level(kept), 0.01)
        assertTrue(level(resampleTo16k(tone(9500.0))) < 0.01)
    }

    @Test
    fun chunksEndAtPausesOrOverlapWhenForced() {
        val pauses = listOf(Pause(9.8, 10.2, 0.4, 20.0), Pause(12.0, 12.2, 0.2, 14.0))
        val chunks = planPauseChunks(40.0, pauses, firstStart = 0.0, firstForced = false)
        assertEquals(10.0, chunks[0].ownEnd, 1e-9)
        assertEquals(false, chunks[0].forcedEnd)
        // 后面没有停顿：15 s 处硬切，两边各多 1.5 s。
        assertEquals(25.0, chunks[1].ownEnd, 1e-9)
        assertEquals(26.5, chunks[1].end, 1e-9)
        assertEquals(23.5, chunks[2].start, 1e-9)
        assertEquals(chunks.map { it.ownEnd }.dropLast(1), chunks.map { it.ownStart }.drop(1))
    }

    @Test
    fun quietGapsAreFoundRelativeToTheMedian() {
        val pcm = FloatArray(PCM_RATE * 4) { i -> (if (i in PCM_RATE * 2 until PCM_RATE * 2 + 8000) 0.005f else 0.3f) * sin(i * 0.3f) }
        val pause = findPauses(frameLoudness(pcm)).single()
        assertEquals(2.25, pause.center, 0.05)
    }

    /** 期望值是同一段合成信号在浏览器里用 MediaPipe 1.1.1 算出来的（12-22）。 */
    @Test
    fun yamnetMatchesMediaPipe() = runBlocking {
        val window = 15600
        val pcm = FloatArray(window * 5)
        var seed = 1L
        for (i in pcm.indices) {
            val t = i / 16000.0
            fun tone(frequency: Double) = sin(2 * PI * frequency * t)
            seed = (seed * 1103515245 + 12345) and 0x7fffffff
            val noise = seed / 1073741824.0 - 1
            pcm[i] = when (i / window) {
                0 -> 0.25 * tone(220.0) + 0.15 * tone(277.18) + 0.1 * tone(329.63)
                1 -> (0.3 * tone(130.0) + 0.2 * tone(260.0) + 0.15 * tone(390.0) + 0.1 * tone(1040.0)) * (0.5 + 0.5 * tone(4.0))
                2 -> 0.3 * noise
                3 -> 0.0
                else -> 0.2 * tone(440.0) * exp(-((t * 4) % 1) * 5) + 0.05 * noise
            }.toFloat()
        }
        val windows = Yamnet(TestAudio.model).classify(pcm)
        assertEquals(listOf(0.0, 0.975, 1.95, 2.925, 3.9), windows.map { it.t })
        val expected = listOf(0f to 0.08203125f, 0f to 0.94140625f, 0.015625f to 0.109375f, 0.00390625f to 0.00390625f, 0f to 0.5859375f)
        expected.zip(windows).forEach { (want, got) ->
            assertTrue(abs(want.first - got.speech) <= 0.03, "speech ${got.t}: ${got.speech}, MediaPipe ${want.first}")
            assertTrue(abs(want.second - got.music) <= 0.05, "music ${got.t}: ${got.music}, MediaPipe ${want.second}")
        }
    }

    @Test
    fun yamnetHearsSpeechInTheTestClip() = runBlocking {
        val pcm = resampleTo16k(decodeAac(TestAudio.config, TestAudio.frames.map { AacFrame(0.0, it) }))
        val windows = Yamnet(TestAudio.model).classify(pcm)
        assertTrue(windows.take(5).all { it.speech > 0.5f }, windows.joinToString { "${it.speech}" })
        assertEquals(false, isMusic(windows, 0.0, 6.0))
    }

    @Test
    fun songsAreSkippedAndEdgesTrimmed() {
        fun windows(vararg speech: Float) = speech.mapIndexed { i, value -> YamnetWindow(i * 0.975, value, 0.9f) }
        val song = windows(0f, 0f, 0.02f, 0f, 0f, 0f, 0f, 0f, 0f, 0f)
        assertTrue(isMusic(song, 0.0, 9.75))
        // DJ 说完歌就开始：后面 6 个窗口是歌，剪掉，留一个窗口余量。
        val talkThenSong = windows(0.9f, 0.9f, 0.8f, 0.9f, 0f, 0f, 0f, 0f, 0f, 0f)
        assertEquals(false, isMusic(talkThenSong, 0.0, 9.75))
        val (from, to) = assertNotNull(trimMusicEdges(talkThenSong, 0.0, 9.75))
        assertEquals(0.0, from)
        assertEquals(4.875, to, 1e-9)
        assertNull(trimMusicEdges(song, 0.0, 9.75))
    }

    @Test
    fun talkOverLoudMusicIsNotASong() {
        fun windows(vararg speech: Float) = speech.mapIndexed { i, value -> YamnetWindow(i * 0.975, value, 0.85f) }
        // 提供読み（Skyrocket Company 实际的分数）：平均只有 0.04。
        val sponsor = windows(0f, 0f, 0.02f, 0f, 0f, 0f, 0f, 0.06f, 0.02f, 0.01f, 0.15f, 0.11f, 0f)
        assertEquals(false, isMusic(sponsor, 0.0, 12.675))
        assertEquals(0.0 to 12.675, trimMusicEdges(sponsor, 0.0, 12.675))
        assertEquals(false, isQuiet(sponsor, 0.0, 12.675))
        // 前面已经连着放了半分钟歌：零星冒头是副歌。
        val song = windows(*FloatArray(32), 0f, 0.06f, 0f, 0f, 0.1f, 0f, 0f, 0f, 0f, 0f)
        assertTrue(isMusic(song, 31.2, 40.95))
    }

    @Test
    fun noiseWithoutAnyoneTalkingIsQuiet() {
        val station = listOf(0.08f, 0.26f, 0.03f, 0.11f, 0.03f, 0.08f, 0f, 0.01f, 0.02f, 0.03f, 0.02f, 0.02f).mapIndexed { i, value -> YamnetWindow(i * 0.975, value, 0.01f) }
        assertTrue(isQuiet(station, 0.0, 11.7) && !isMusic(station, 0.0, 11.7))
        val talk = station.map { YamnetWindow(it.t, it.speech + 0.3f, it.music) }
        assertEquals(false, isQuiet(talk, 0.0, 11.7))
        assertEquals(false, isQuiet(emptyList(), 0.0, 11.7))
    }

    @Test
    fun gapsNeedAFewWindowsOfPureMusic() {
        val speech = listOf(0.5f, 0f, 0f, 0.5f, 0f, 0f, 0f, 0f, 0.6f, 0f)
        val windows = speech.mapIndexed { i, value -> YamnetWindow(i.toDouble(), value, 0.9f) }
        assertEquals(listOf(4.0 to 7.975), musicGaps(windows))
        assertEquals(emptyList(), musicGaps(emptyList()))
    }

    @Test
    fun leadGrowsWhileListeningAndResetsAfterAJump() {
        val tracker = ListenTracker()
        assertEquals(0, tracker.observe(1_000_000, now = 0))
        assertEquals(60_000, tracker.observe(1_060_000, now = 60_000))
        assertEquals(LEAD_MIN_MS + 60_000, leadFor(60_000))
        assertEquals(LEAD_MAX_MS, leadFor(3_600_000))
        // +30 秒按钮不算换位置，拖动 10 分钟算。
        assertEquals(91_000, tracker.observe(1_091_000, now = 61_000))
        assertNull(tracker.reset)
        assertEquals(0, tracker.observe(1_691_000, now = 61_500))
        assertNotNull(tracker.reset)
    }
}

/**
 * 6 秒日语（App 自带的 test-ja.m4a，硅基流动 CosyVoice2 合成，不是广播录音），重新编码成和 radiko 一样的 24 kHz 立体声 ADTS。
 */
internal object TestAudio {
    val model: ByteArray by lazy { java.io.File("src/commonMain/composeResources/files/subtitles/yamnet.tflite").readBytes() }
    private val parsed by lazy { parseAdts(TestAudio::class.java.getResource("/subtitles/speech.aac")!!.readBytes()) }
    val frames: List<ByteArray> get() = parsed.payloads
    val config: AacConfig get() = parsed.config!!

    /** 单轨 m4a：帧在 mdat 里按 stsz 的大小一个挨一个。 */
    fun readFrames(m4a: ByteArray): List<ByteArray> {
        fun find(box: String): Int {
            val name = box.encodeToByteArray()
            return (0..m4a.size - 4).first { at -> name.indices.all { m4a[at + it] == name[it] } } + 4
        }
        fun u32(at: Int) = (0 until 4).fold(0) { value, i -> (value shl 8) or (m4a[at + i].toInt() and 0xff) }
        val sizes = find("stsz")
        var at = find("mdat")
        return List(u32(sizes + 8)) { i ->
            val size = u32(sizes + 12 + i * 4)
            m4a.copyOfRange(at, at + size).also { at += size }
        }
    }

    fun adts(frames: List<ByteArray>): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        for (frame in frames) {
            val length = frame.size + 7
            out.write(0xff)
            out.write(0xf1)
            out.write(((config.objectType - 1) shl 6) or (config.samplingIndex shl 2) or (config.channels shr 2))
            out.write(((config.channels and 3) shl 6) or (length shr 11))
            out.write(length shr 3)
            out.write(((length and 7) shl 5) or 0x1f)
            out.write(0xfc)
            out.write(frame)
        }
        return out.toByteArray()
    }
}
