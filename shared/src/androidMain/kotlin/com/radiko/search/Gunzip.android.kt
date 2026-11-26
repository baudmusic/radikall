package com.radiko.search

import java.io.ByteArrayInputStream
import java.util.zip.GZIPInputStream

/** gzip 开头的两个字节是 1f 8b；不是 gzip 就原样返回。 */
internal actual fun gunzipIfNeeded(bytes: ByteArray): ByteArray =
    if (bytes.size > 2 && bytes[0] == 0x1f.toByte() && bytes[1] == 0x8b.toByte()) {
        GZIPInputStream(ByteArrayInputStream(bytes)).use { it.readBytes() }
    } else {
        bytes
    }
