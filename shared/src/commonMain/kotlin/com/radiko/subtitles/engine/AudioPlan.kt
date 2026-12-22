package com.radiko.subtitles.engine

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/*
 * 降到 16 kHz 单声道、找停顿、在停顿处切段。规则见 spec 第 4 节，和 Web 端 webApp/src/subtitles/engine/audio.ts 一致（样张里调过的参数）。
 */

internal const val PCM_RATE = 16000

/** 解码出来的声音：单声道（左右平均），[rate] 是解码器给的采样率。 */
internal class Pcm(val samples: FloatArray, val rate: Int)

/**
 * 换成 16 kHz：加窗 sinc 低通，按相位预先算好系数。
 * 解码只解 AAC-LC 那一层（24 kHz，高频重建的 SBR 不解）：内容到约 8.5 kHz，找停顿和 YAMNet（只看 7.5 kHz 以下）够用。
 */
internal fun resampleTo16k(pcm: Pcm): FloatArray {
    if (pcm.rate == PCM_RATE) return pcm.samples
    val gcd = gcd(pcm.rate, PCM_RATE)
    val up = PCM_RATE / gcd
    val down = pcm.rate / gcd
    val ratio = down.toDouble() / up
    // 截止频率取两边里低的那个，留 4% 过渡带。
    val cutoff = min(1.0, 1.0 / ratio) * 0.96
    val half = ceil(12 / cutoff).toInt()
    val taps = half * 2
    val table = Array(up) { phase ->
        val frac = (phase.toLong() * down % up).toDouble() / up
        val row = FloatArray(taps) { k ->
            val x = k - half + 1 - frac
            val w = 0.42 + 0.5 * cos(PI * x / half) + 0.08 * cos(2 * PI * x / half)
            if (abs(x) >= half) 0f else (cutoff * sinc(cutoff * x) * w).toFloat()
        }
        val sum = row.sum()
        FloatArray(taps) { row[it] / sum }
    }
    val source = pcm.samples
    val out = FloatArray((source.size.toLong() * up / down).toInt())
    for (i in out.indices) {
        val base = (i.toLong() * down / up).toInt() - half + 1
        val row = table[i % up]
        var sum = 0f
        val from = max(0, -base)
        val to = min(taps, source.size - base)
        for (k in from until to) sum += row[k] * source[base + k]
        out[i] = sum
    }
    return out
}

private fun sinc(x: Double): Double = if (abs(x) < 1e-9) 1.0 else sin(PI * x) / (PI * x)

private tailrec fun gcd(a: Int, b: Int): Int = if (b == 0) a else gcd(b, a % b)

// ───────────── 找停顿 ─────────────

/** 20 ms @ 16 kHz */
private const val FRAME = 320

internal class Pause(val start: Double, val end: Double, val len: Double, val depth: Double) {
    val center: Double get() = (start + end) / 2
}

/** 每 20 ms 一帧的响度（dB）。 */
internal fun frameLoudness(pcm: FloatArray): DoubleArray = DoubleArray(pcm.size / FRAME) { frame ->
    var sum = 0.0
    for (j in frame * FRAME until (frame + 1) * FRAME) sum += pcm[j].toDouble() * pcm[j]
    10 * log10(sum / FRAME + 1e-10)
}

/**
 * 找「相对安静」的停顿：比这一窗的中位响度低 [depthDb] 以上、持续 [minSec] 以上（样张：12 dB、0.18 s）。
 * 广播音频压得很满，说话间隙很少真正静音，所以用相对阈值。返回的时间是相对 pcm 开头的秒数。
 */
internal fun findPauses(db: DoubleArray, depthDb: Double = 12.0, minSec: Double = 0.18): List<Pause> {
    if (db.isEmpty()) return emptyList()
    val frameSec = FRAME.toDouble() / PCM_RATE
    val smooth = DoubleArray(db.size) { i ->
        val from = max(0, i - 2)
        val to = min(db.size - 1, i + 2)
        var sum = 0.0
        for (k in from..to) sum += db[k]
        sum / (to - from + 1)
    }
    val median = smooth.sortedArray()[smooth.size / 2]
    val threshold = median - depthDb
    val pauses = mutableListOf<Pause>()
    var runStart = -1
    for (i in 0..smooth.size) {
        val quiet = i < smooth.size && smooth[i] < threshold
        if (quiet && runStart < 0) runStart = i
        if (!quiet && runStart >= 0) {
            val len = (i - runStart) * frameSec
            if (len >= minSec) {
                var lowest = Double.POSITIVE_INFINITY
                for (k in runStart until i) lowest = min(lowest, smooth[k])
                pauses += Pause(start = runStart * frameSec, end = i * frameSec, len = len, depth = median - lowest)
            }
            runStart = -1
        }
    }
    return pauses
}

// ───────────── 切段 ─────────────

internal data class PlannedChunk(
    /** 送转写的范围（秒，相对 pcm 开头；硬切处前后各多 overlapSec）。 */
    val start: Double,
    val end: Double,
    /** 这一段「自己的」范围（不含重叠），字幕时间按它算。 */
    val ownStart: Double,
    val ownEnd: Double,
    /** 结尾是硬切（和下一段重叠）。 */
    val forcedEnd: Boolean,
    /** 开头是硬切（和上一段重叠，转写结果要和上一段去重）。 */
    val forcedStart: Boolean,
)

/**
 * 在停顿处切 8–15 s；8–15 s 内没有停顿就放宽到 25 s 找；还没有才在 15 s 处硬切，硬切处前后各重叠 1.5 s。
 * 单次请求最长 25 + 2 × 1.5 = 28 s。
 *
 * @param firstStart 第一段从哪里开始（秒）。上一窗结尾是硬切时，前面留出 [overlapSec] 的重叠。
 */
internal fun planPauseChunks(
    duration: Double,
    pauses: List<Pause>,
    firstStart: Double,
    firstForced: Boolean,
    minSec: Double = 8.0,
    maxSec: Double = 15.0,
    hardMaxSec: Double = 25.0,
    overlapSec: Double = 1.5,
): List<PlannedChunk> {
    val bounds = mutableListOf(firstStart to firstForced)
    while (duration - bounds.last().first > maxSec) {
        val start = bounds.last().first
        val candidates = pauses.filter { it.center >= start + minSec && it.center <= start + maxSec }
            .ifEmpty { pauses.filter { it.center > start + maxSec && it.center <= min(start + hardMaxSec, duration - 2) } }
        val best = candidates.maxByOrNull { it.len * it.depth }
        bounds += if (best != null) best.center to false else (start + maxSec) to true
    }
    bounds += duration to false
    return bounds.zipWithNext().mapNotNull { (from, to) ->
        if (to.first - from.first < 0.3) return@mapNotNull null
        PlannedChunk(
            start = max(0.0, from.first - if (from.second) overlapSec else 0.0),
            end = min(duration, to.first + if (to.second) overlapSec else 0.0),
            ownStart = from.first,
            ownEnd = to.first,
            forcedEnd = to.second,
            forcedStart = from.second,
        )
    }
}
