package com.radiko.player

import kotlin.time.Duration
import kotlin.time.Duration.Companion.nanoseconds

/** 剪好的分片，和实际剪掉了多长（整帧，一帧约 43 毫秒）。 */
internal class TrimmedSegment(val bytes: ByteArray, val skipped: Duration)

private const val TIMESTAMP_OWNER = "com.apple.streaming.transportStreamTimestamp"
private val SAMPLE_RATES = intArrayOf(96_000, 88_200, 64_000, 48_000, 44_100, 32_000, 24_000, 22_050, 16_000, 12_000, 11_025, 8_000, 7_350)
private const val SAMPLES_PER_FRAME = 1_024

/** 至少留下这么多帧（约半秒），不然播放器会以为第一个分片是空的。 */
private const val MIN_FRAMES = 12

/**
 * radiko 的分片是「ID3 时间戳 + 一帧帧 ADTS」，每 5 秒一个；拖到一段中间时，把前面多出来的整帧剪掉，声音就从松手的地方响起。
 * 时间戳跟着往后挪，下一个分片才接得上。认不出格式时返回 null，照原样放。
 */
internal fun trimPackedAac(bytes: ByteArray, skip: Duration): TrimmedSegment? {
    fun at(index: Int) = bytes[index].toInt() and 0xFF
    if (bytes.size < 10 || bytes.decodeToString(0, 3) != "ID3") return null
    val audio = 10 + ((at(6) shl 21) or (at(7) shl 14) or (at(8) shl 7) or at(9))
    val owner = TIMESTAMP_OWNER.encodeToByteArray()
    val stamp = (10..audio - owner.size - 9).firstOrNull { start -> owner.indices.all { bytes[start + it] == owner[it] } }?.let { it + owner.size + 1 } ?: return null

    val frames = ArrayList<Int>()
    var position = audio
    var rate = 0
    while (position + 7 <= bytes.size) {
        if (at(position) != 0xFF || (at(position + 1) and 0xF0) != 0xF0) return null
        rate = SAMPLE_RATES.getOrNull((at(position + 2) shr 2) and 0x0F) ?: return null
        val length = ((at(position + 3) and 0x03) shl 11) or (at(position + 4) shl 3) or (at(position + 5) shr 5)
        if (length < 7) return null
        frames += position
        position += length
    }
    if (rate == 0 || frames.size <= MIN_FRAMES) return null
    val frame = (1_000_000_000L * SAMPLES_PER_FRAME / rate).nanoseconds
    val dropped = (skip / frame).toInt().coerceIn(0, frames.size - MIN_FRAMES)
    if (dropped == 0) return TrimmedSegment(bytes, Duration.ZERO)

    var time = 0L
    for (index in 0 until 8) time = (time shl 8) or at(stamp + index).toLong()
    time = (time + dropped.toLong() * SAMPLES_PER_FRAME * 90_000 / rate) and 0x1FFFFFFFFL
    val head = bytes.copyOfRange(0, audio)
    for (index in 0 until 8) head[stamp + index] = (time shr (56 - 8 * index)).toByte()
    return TrimmedSegment(head + bytes.copyOfRange(frames[dropped], bytes.size), frame * dropped)
}
