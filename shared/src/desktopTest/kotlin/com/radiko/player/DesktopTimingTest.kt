package com.radiko.player

import com.radiko.subtitles.ScoreClock
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.ExperimentalTime
import kotlin.time.TestTimeSource

@OptIn(ExperimentalTime::class)
class DesktopTimingTest {
    /** 2026-12-24 拖到 FMT 06:02:12 以后，VLC 实际报过的时间（毫秒 → 报的值）：大约每秒更新一次，中间会抖 1 毫秒。 */
    private val reports = listOf(1599L to 351L, 1844L to 352L, 2089L to 351L, 2621L to 1375L, 3642L to 2356L, 4665L to 3337L, 4911L to 3338L, 5156L to 3337L, 5689L to 4361L, 6179L to 4362L, 6711L to 5343L, 7733L to 6367L, 8510L to 7348L, 9534L to 8372L, 10024L to 8373L)

    @Test
    fun theClockRunsEvenlyWhileVlcReportsInSteps() {
        val time = TestTimeSource()
        val clock = VlcClock(time)
        var previous: Long? = null
        for (at in 0L..10_400L step 100L) {
            val raw = reports.lastOrNull { it.first <= at }?.second ?: 0L
            val shown = clock.read(raw)
            if (at < 1_599) assertNull(shown)
            // 每 100 毫秒往前走 100 毫秒上下，从不后退、不一下跳几百毫秒。
            previous?.let { assertTrue(shown!! - it in 20L..190L, "$at ms：$it → $shown") }
            previous = shown
            time += 100.milliseconds
        }
        assertEquals(8_900.0, previous!!.toDouble(), 250.0)
    }

    @Test
    fun soundCanStartBeforeVlcSaysSo() {
        val time = TestTimeSource()
        val clock = VlcClock(time)
        clock.start()
        time += 700.milliseconds
        assertEquals(700L, clock.read(0))
        time += 100.milliseconds
        // 第一次报的只是慢慢靠过去。
        assertEquals(841L, clock.read(965))
    }

    private fun segment(stamp: Long, frames: Int): ByteArray {
        val owner = "com.apple.streaming.transportStreamTimestamp".encodeToByteArray() + 0
        val body = owner + ByteArray(8) { (stamp shr (56 - 8 * it)).toByte() }
        fun size(value: Int) = byteArrayOf(0, 0, (value shr 7).toByte(), (value and 0x7F).toByte())
        val tag = "PRIV".encodeToByteArray() + size(body.size) + byteArrayOf(0, 0) + body
        val head = "ID3".encodeToByteArray() + byteArrayOf(4, 0, 0) + size(tag.size) + tag
        // 24 kHz 的 ADTS，每帧 20 字节，最后一个字节是第几帧。
        return (0 until frames).fold(head) { all, index -> all + byteArrayOf(0xFF.toByte(), 0xF9.toByte(), 0x58, 0x80.toByte(), 0x02, 0x80.toByte(), 0x00) + ByteArray(12) + index.toByte() }
    }

    @Test
    fun theFirstSegmentIsCutAtTheFrameWhereTheUserLetGo() {
        val whole = segment(2_568_135_168L, 118)
        val cut = trimPackedAac(whole, 1_907.milliseconds)!!
        // 一帧 42.67 毫秒：剪 44 帧，时间戳跟着加 44 × 3840。
        assertEquals(44, cut.bytes.last() - (cut.bytes.size - (whole.size - 118 * 20)) / 20 + 1)
        assertTrue(abs((cut.skipped - 1_877.milliseconds).inWholeMilliseconds) <= 1)
        assertEquals(segment(2_568_135_168L + 44 * 3_840, 0).toList(), cut.bytes.take(whole.size - 118 * 20))
        // 总要留下一点，不然播放器以为是空的；不认识的格式照原样放。
        assertTrue(trimPackedAac(whole, 5_000.milliseconds)!!.bytes.size > 12 * 20)
        assertEquals(Duration.ZERO, trimPackedAac(whole, 20.milliseconds)!!.skipped)
        assertNull(trimPackedAac(ByteArray(400) { 0x47 }, 1_000.milliseconds))
    }

    @Test
    fun theScoreGlidesOverSmallGapsAndFadesOverBigOnes() {
        val clock = ScoreClock()
        clock.step(100_000.0, 16.0, playing = false)
        // 声音从早 2.7 秒的地方响起：平滑地退回去，每帧不超过 200 毫秒，约 1 秒内到位。
        var at = 97_300.0
        repeat(80) {
            val before = clock.shown
            at += 16
            clock.step(at, 16.0, playing = true)
            assertTrue(abs(clock.shown - before) < 200, "$before → ${clock.shown}")
        }
        assertEquals(at, clock.shown, 30.0)
        // 拖到别的歌：先全淡掉，再换地方。
        at += 60_000
        var seen = clock.shown
        while (clock.shown < at - 1_000) {
            seen = clock.shown
            clock.step(at, 16.0, playing = false)
        }
        assertEquals(1.0, clock.veil)
        assertTrue(seen < at - 50_000)
        repeat(30) { clock.step(at, 16.0, playing = false) }
        assertEquals(0.0, clock.veil)
    }
}
