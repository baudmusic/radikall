package com.radiko.subtitles.engine

import net.sourceforge.jaad.aac.AACException
import net.sourceforge.jaad.aac.Decoder
import net.sourceforge.jaad.aac.SampleBuffer

internal actual fun decodeAac(config: AacConfig, frames: List<AacFrame>): Pcm {
    val decoder = Decoder(config.audioSpecificConfig())
    decoder.config.isSBREnabled = false
    val buffer = SampleBuffer().apply { isBigEndian = false }
    val out = FloatArray(frames.size * FRAME_SAMPLES)
    var rate = config.sampleRate
    var failed = 0
    frames.forEachIndexed { index, frame ->
        // 解不开的帧留成静音：时间轴不能因为它往前挪。
        try {
            decoder.decodeFrame(frame.data, buffer)
        } catch (error: AACException) {
            failed++
            return@forEachIndexed
        } catch (error: RuntimeException) {
            failed++
            return@forEachIndexed
        }
        rate = buffer.sampleRate
        val data = buffer.data
        val channels = buffer.channels
        val samples = minOf(FRAME_SAMPLES, data.size / (2 * channels))
        for (i in 0 until samples) {
            var sum = 0
            for (c in 0 until channels) {
                val at = (i * channels + c) * 2
                sum += (data[at].toInt() and 0xff) or (data[at + 1].toInt() shl 8)
            }
            out[index * FRAME_SAMPLES + i] = sum / (channels * 32768f)
        }
    }
    check(failed < frames.size || frames.isEmpty()) { "AAC 解码失败（${frames.size} 帧）" }
    return Pcm(out, rate)
}

private const val FRAME_SAMPLES = 1024
