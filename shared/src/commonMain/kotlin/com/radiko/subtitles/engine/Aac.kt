package com.radiko.subtitles.engine

/*
 * radiko 的 HLS 分片：开头是 ID3（时间戳），后面是 ADTS 封装的 HE-AAC（头里写的是 AAC-LC 24 kHz 立体声，SBR 隐式）。
 * 这里只拆帧、换容器（ADTS → m4a），不解码：上传给转写服务的是原始 AAC 帧，一小时约 22 MB；转成 WAV 要 115 MB。
 * 和 Web 端 webApp/src/subtitles/engine/aac.ts 是同一套。
 */

internal data class AacConfig(
    /** MPEG-4 audio object type（ADTS 的 profile + 1，radiko 是 2 = AAC-LC）。 */
    val objectType: Int,
    val samplingIndex: Int,
    val sampleRate: Int,
    val channels: Int,
) {
    /** 每帧 1024 个采样，按 ADTS 头里的采样率算（radiko：1024 / 24000 = 42.67 ms）。 */
    val frameMillis: Double get() = 1024.0 / sampleRate * 1000

    /** AudioSpecificConfig：object type（5 位）+ 采样率序号（4 位）+ 声道（4 位）+ GASpecificConfig 三个 0。 */
    fun audioSpecificConfig(): ByteArray = byteArrayOf(
        ((objectType shl 3) or (samplingIndex shr 1)).toByte(),
        (((samplingIndex and 1) shl 7) or (channels shl 3)).toByte(),
    )
}

/** [t] 是这一帧开始的真实时间（毫秒，来自分片的 EXT-X-PROGRAM-DATE-TIME）；[data] 是去掉 ADTS 头的原始 AAC 数据。 */
internal class AacFrame(val t: Double, val data: ByteArray)

internal class AdtsPayloads(val config: AacConfig?, val payloads: List<ByteArray>)

private val SAMPLE_RATES = intArrayOf(96000, 88200, 64000, 48000, 44100, 32000, 24000, 22050, 16000, 12000, 11025, 8000, 7350)

private fun ByteArray.u8(index: Int): Int = this[index].toInt() and 0xff

private fun skipId3(buf: ByteArray): Int {
    var offset = 0
    while (buf.size - offset > 10 && buf.u8(offset) == 0x49 && buf.u8(offset + 1) == 0x44 && buf.u8(offset + 2) == 0x33) {
        val size = ((buf.u8(offset + 6) and 0x7f) shl 21) or ((buf.u8(offset + 7) and 0x7f) shl 14) or
            ((buf.u8(offset + 8) and 0x7f) shl 7) or (buf.u8(offset + 9) and 0x7f)
        val footer = if (buf.u8(offset + 5) and 0x10 != 0) 10 else 0
        offset += 10 + size + footer
    }
    return offset
}

/** 拆出一个分片里的所有 ADTS 帧。 */
internal fun parseAdts(buf: ByteArray): AdtsPayloads {
    var offset = skipId3(buf)
    val payloads = mutableListOf<ByteArray>()
    var config: AacConfig? = null
    while (offset + 7 <= buf.size) {
        // 同步字 0xFFF，layer 必须是 00。对不上就往后找下一个同步字。
        if (buf.u8(offset) != 0xff || (buf.u8(offset + 1) and 0xf6) != 0xf0) {
            offset += 1
            continue
        }
        val protectionAbsent = buf.u8(offset + 1) and 1
        val profile = (buf.u8(offset + 2) shr 6) and 3
        val samplingIndex = (buf.u8(offset + 2) shr 2) and 15
        val channels = ((buf.u8(offset + 2) and 1) shl 2) or (buf.u8(offset + 3) shr 6)
        val length = ((buf.u8(offset + 3) and 3) shl 11) or (buf.u8(offset + 4) shl 3) or (buf.u8(offset + 5) shr 5)
        val header = if (protectionAbsent == 1) 7 else 9
        if (length < header || offset + length > buf.size) break
        if (config == null) config = AacConfig(profile + 1, samplingIndex, SAMPLE_RATES.getOrElse(samplingIndex) { 24000 }, channels)
        payloads += buf.copyOfRange(offset + header, offset + length)
        offset += length
    }
    return AdtsPayloads(config, payloads)
}

// ───────────── m4a（ISO BMFF）─────────────

private class ByteWriter(capacity: Int = 1024) {
    private var buf = ByteArray(capacity)
    var size = 0
        private set

    fun bytes(data: ByteArray) {
        if (size + data.size > buf.size) buf = buf.copyOf(maxOf(buf.size * 2, size + data.size))
        data.copyInto(buf, size)
        size += data.size
    }

    fun u8(value: Int) = bytes(byteArrayOf(value.toByte()))
    fun u16(value: Int) = bytes(byteArrayOf((value ushr 8).toByte(), value.toByte()))
    fun u32(value: Int) = bytes(byteArrayOf((value ushr 24).toByte(), (value ushr 16).toByte(), (value ushr 8).toByte(), value.toByte()))
    fun ascii(value: String) = bytes(ByteArray(value.length) { value[it].code.toByte() })
    fun zeros(count: Int) = bytes(ByteArray(count))
    fun toByteArray(): ByteArray = buf.copyOf(size)
}

private inline fun build(block: ByteWriter.() -> Unit): ByteArray = ByteWriter().apply(block).toByteArray()

private inline fun box(type: String, block: ByteWriter.() -> Unit): ByteArray {
    val body = build(block)
    return build { u32(body.size + 8); ascii(type); bytes(body) }
}

private inline fun fullBox(type: String, flags: Int = 0, crossinline block: ByteWriter.() -> Unit): ByteArray =
    box(type) { u32(flags); block() }

/** MPEG-4 描述符，长度按 ffmpeg 的写法用 4 字节扩展形式。 */
private fun descriptor(tag: Int, body: ByteArray): ByteArray = build {
    u8(tag)
    u8(0x80 or ((body.size ushr 21) and 0x7f))
    u8(0x80 or ((body.size ushr 14) and 0x7f))
    u8(0x80 or ((body.size ushr 7) and 0x7f))
    u8(body.size and 0x7f)
    bytes(body)
}

private val MATRIX = intArrayOf(0x00010000, 0, 0, 0, 0x00010000, 0, 0, 0, 0x40000000)

/** 把一串 AAC 帧封装成 m4a（ftyp + moov + mdat，单轨、不分片）。 */
internal fun muxM4a(config: AacConfig, frames: List<AacFrame>): ByteArray {
    val count = frames.size
    val timescale = config.sampleRate
    val duration = count * 1024
    val mediaBytes = frames.sumOf { it.data.size }
    val seconds = maxOf(duration.toDouble() / timescale, 0.001)
    val avgBitrate = (mediaBytes * 8 / seconds).toInt()

    val esds = fullBox("esds") {
        bytes(
            descriptor(0x03, build {
                u16(1); u8(0)
                bytes(descriptor(0x04, build {
                    u8(0x40); u8(0x15); u8(0); u8(0x18); u8(0)
                    u32(avgBitrate * 2); u32(avgBitrate)
                    bytes(descriptor(0x05, config.audioSpecificConfig()))
                }))
                bytes(descriptor(0x06, byteArrayOf(0x02)))
            }),
        )
    }
    val mp4a = box("mp4a") {
        zeros(6); u16(1); u32(0); u32(0)
        u16(config.channels); u16(16); u16(0); u16(0)
        u32(config.sampleRate shl 16)
        bytes(esds)
    }
    val ftyp = box("ftyp") { ascii("M4A "); u32(0x200); ascii("M4A "); ascii("isom"); ascii("iso2"); ascii("mp42") }

    fun moov(chunkOffset: Int): ByteArray = box("moov") {
        bytes(fullBox("mvhd") {
            u32(0); u32(0); u32(timescale); u32(duration); u32(0x00010000); u16(0x0100); u16(0); u32(0); u32(0)
            MATRIX.forEach { u32(it) }
            zeros(24); u32(2)
        })
        bytes(box("trak") {
            bytes(fullBox("tkhd", flags = 3) {
                u32(0); u32(0); u32(1); u32(0); u32(duration); u32(0); u32(0); u16(0); u16(0); u16(0x0100); u16(0)
                MATRIX.forEach { u32(it) }
                u32(0); u32(0)
            })
            bytes(box("mdia") {
                bytes(fullBox("mdhd") { u32(0); u32(0); u32(timescale); u32(duration); u16(0x55c4); u16(0) })
                bytes(fullBox("hdlr") { u32(0); ascii("soun"); u32(0); u32(0); u32(0); ascii("SoundHandler"); u8(0) })
                bytes(box("minf") {
                    bytes(fullBox("smhd") { u16(0); u16(0) })
                    bytes(box("dinf") { bytes(fullBox("dref") { u32(1); bytes(fullBox("url ", flags = 1) {}) }) })
                    bytes(box("stbl") {
                        bytes(fullBox("stsd") { u32(1); bytes(mp4a) })
                        bytes(fullBox("stts") { u32(1); u32(count); u32(1024) })
                        bytes(fullBox("stsc") { u32(1); u32(1); u32(count); u32(1) })
                        bytes(fullBox("stsz") { u32(0); u32(count); frames.forEach { u32(it.data.size) } })
                        bytes(fullBox("stco") { u32(1); u32(chunkOffset) })
                    })
                })
            })
        })
    }
    // moov 的长度和 chunkOffset 的值无关，先算一遍长度再填真实偏移。
    val moovSize = moov(0).size
    val out = ByteWriter(ftyp.size + moovSize + 8 + mediaBytes)
    out.bytes(ftyp)
    out.bytes(moov(ftyp.size + moovSize + 8))
    out.u32(mediaBytes + 8)
    out.ascii("mdat")
    frames.forEach { out.bytes(it.data) }
    return out.toByteArray()
}
