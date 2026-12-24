package com.radiko.subtitles.engine

import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * 歌里的一个音：什么时候响、在哪个音区、多用力。放歌时的「五音谱」照它画。
 * 引擎本来就要把音频解码出来判断是不是歌，顺手在同一份数据上算，不多下载什么。和 Web 端 engine/onsets.ts 是同一套算法。
 */
internal class Onset(
    /** 绝对时刻（毫秒）。 */
    val at: Double,
    /** 0（最低）到 9（最高）。 */
    val band: Int,
    /** 0–1。 */
    val strength: Float,
    /** 响得长一点的音。 */
    val long: Boolean,
)

/** 从低到高分成几个音区。 */
internal const val ONSET_BANDS = 10

private const val SIZE = 2048
private const val HOP = 800 // 50 ms
private const val FLOOR_DB = 14f
private val EDGES = doubleArrayOf(40.0, 95.0, 170.0, 280.0, 430.0, 650.0, 1000.0, 1550.0, 2500.0, 4200.0, 8000.0)

private val WINDOW = FloatArray(SIZE) { (0.5 - 0.5 * cos(2 * PI * it / SIZE)).toFloat() }
private val COS = FloatArray(SIZE / 2) { cos(-2 * PI * it / SIZE).toFloat() }
private val SIN = FloatArray(SIZE / 2) { sin(-2 * PI * it / SIZE).toFloat() }

/** [pcm] 是 16 kHz 单声道；只看 [fromSec, toSec)，[originMs] 是 pcm 开头的绝对时刻。在后台线程上调用。 */
internal suspend fun detectOnsets(pcm: FloatArray, fromSec: Double, toSec: Double, originMs: Double): List<Onset> {
    val first = max(0, floor(fromSec * PCM_RATE).toInt())
    val last = min(pcm.size, floor(toSec * PCM_RATE).toInt())
    val frames = floor((last - first - SIZE) / HOP.toDouble()).toInt() + 1
    if (frames < 8) return emptyList()
    val levels = Array(ONSET_BANDS) { FloatArray(frames) }
    val re = FloatArray(SIZE)
    val im = FloatArray(SIZE)
    val bins = IntArray(EDGES.size) { min(SIZE / 2, ceil(EDGES[it] * SIZE / PCM_RATE).toInt()) }
    val context = currentCoroutineContext()
    for (f in 0 until frames) {
        if (f % 64 == 0) context.ensureActive()
        val offset = first + f * HOP
        for (i in 0 until SIZE) re[i] = pcm[offset + i] * WINDOW[i]
        im.fill(0f)
        transform(re, im)
        for (b in 0 until ONSET_BANDS) {
            var sum = 0.0
            for (i in bins[b] until bins[b + 1]) sum += re[i] * re[i] + im[i] * im[i]
            levels[b][f] = (10 * log10(sum + 1e-9)).toFloat()
        }
    }
    val onsets = mutableListOf<Onset>()
    levels.forEachIndexed { band, series ->
        val sorted = series.sortedArray()
        val high = sorted[floor(frames * 0.985).toInt()]
        // 几乎没有起伏的音区（广播里被滤掉的高频）不要把底噪放大成一串音。
        val low = min(sorted[floor(frames * 0.1).toInt()], high - FLOOR_DB)
        fun at(i: Int) = ((series[i] - low) / (high - low)).coerceIn(0f, 1f)
        var previous = -9
        for (i in 2 until frames - 1) {
            val level = at(i)
            if (level <= 0.4f || i - previous < 4 || level < at(i + 1) - 0.05f || level - min(at(i - 1), at(i - 2)) <= 0.16f) continue
            var hold = i
            while (hold < frames - 1 && at(hold) > level * 0.55f && hold - i < 12) hold++
            // 一帧的能量集中在窗的中间。
            onsets += Onset(originMs + (first + i * HOP + SIZE / 2) * 1000.0 / PCM_RATE, band, level, long = hold - i > 2)
            previous = i
        }
    }
    return onsets.sortedBy { it.at }
}

/** 2048 点基 2 FFT，原地算。 */
private fun transform(re: FloatArray, im: FloatArray) {
    var j = 0
    for (i in 1 until SIZE) {
        var bit = SIZE shr 1
        while (j and bit != 0) {
            j = j xor bit
            bit = bit shr 1
        }
        j = j or bit
        if (i < j) {
            val r = re[i]; re[i] = re[j]; re[j] = r
            val m = im[i]; im[i] = im[j]; im[j] = m
        }
    }
    var length = 2
    while (length <= SIZE) {
        val half = length / 2
        val step = SIZE / length
        var start = 0
        while (start < SIZE) {
            for (k in 0 until half) {
                val c = COS[k * step]
                val s = SIN[k * step]
                val a = start + k
                val b = a + half
                val r = re[b] * c - im[b] * s
                val m = re[b] * s + im[b] * c
                re[b] = re[a] - r
                im[b] = im[a] - m
                re[a] += r
                im[a] += m
            }
            start += length
        }
        length *= 2
    }
}
