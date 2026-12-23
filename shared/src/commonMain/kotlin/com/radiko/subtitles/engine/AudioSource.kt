package com.radiko.subtitles.engine

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.URLBuilder
import io.ktor.http.Url
import io.ktor.http.isSuccess
import io.ktor.http.takeFrom
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.datetime.Instant

/** 引擎从哪里拿音频：回听（[TimefreeSource]）或直播（[LiveSource]）。时间都是真实播出时刻（毫秒）。 */
internal interface AudioSource {
    /** 能处理的范围。直播没有头尾。 */
    val programStart: Long
    val programEnd: Long

    /** 取 [startMs, endMs) 这段时间的 AAC 帧；还没有这段时返回 null。 */
    suspend fun fetchRange(startMs: Double, endMs: Double): RangeAudio?
}

internal class MasterRequest(val url: String, val headers: Map<String, String>)

/** [endMs] 是最后一帧结束的时间。追到直播点附近时会比请求的短。 */
internal class RangeAudio(val config: AacConfig, val frames: List<AacFrame>, val endMs: Double)

internal class HttpStatusException(val status: Int, message: String) : Exception(message)

/** 媒体列表里的一个分片。 */
internal class Segment(val url: String, val startMs: Double, val durationMs: Double) {
    val endMs: Double get() = startMs + durationMs
}

/** 下载并拆好帧的分片。 */
internal class LoadedSegment(val segment: Segment, val bytes: Int, val adts: AdtsPayloads)

internal suspend fun HttpClient.playlist(url: String, headers: Map<String, String> = emptyMap()): String {
    val response = get(url) { headers.forEach { (name, value) -> header(name, value) } }
    if (!response.status.isSuccess()) throw HttpStatusException(response.status.value, "${response.status.value} ${url.substringBefore('?')}")
    return response.bodyAsText()
}

internal suspend fun HttpClient.loadSegment(segment: Segment): LoadedSegment {
    val response = get(segment.url)
    if (!response.status.isSuccess()) throw HttpStatusException(response.status.value, "分片 ${response.status.value}")
    val data: ByteArray = response.body()
    return LoadedSegment(segment, data.size, parseAdts(data))
}

/** 从 master 里取出媒体列表的地址。 */
internal fun mediaListUrl(masterUrl: String, master: String): String {
    val uri = master.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() && !it.startsWith("#") }
        ?: error("master 播放列表里没有媒体列表")
    return resolveUrl(masterUrl, uri)
}

/** 媒体列表里的分片。没写 PROGRAM-DATE-TIME 的接着上一个算，第一个就没写时用 [fallbackStartMs]。 */
internal fun parseMediaPlaylist(media: String, mediaUrl: String, fallbackStartMs: Double): List<Segment> {
    val segments = mutableListOf<Segment>()
    var duration = 5.0
    var dateTime: Double? = null
    media.lineSequence().map { it.trim() }.forEach { line ->
        when {
            line.startsWith("#EXTINF:") -> duration = line.removePrefix("#EXTINF:").substringBefore(',').toDoubleOrNull() ?: 5.0
            line.startsWith(DATE_TIME) -> dateTime = runCatching { Instant.parse(line.removePrefix(DATE_TIME)).toEpochMilliseconds().toDouble() }.getOrNull()
            line.isNotEmpty() && !line.startsWith("#") -> {
                segments += Segment(resolveUrl(mediaUrl, line), dateTime ?: segments.lastOrNull()?.endMs ?: fallbackStartMs, duration * 1000)
                dateTime = null
            }
        }
    }
    return segments
}

/** 按时间顺序拼出 [startMs, endMs) 的 AAC 帧；一帧都没有时返回 null。 */
internal fun collectFrames(loaded: List<LoadedSegment>, startMs: Double, endMs: Double): RangeAudio? {
    val config = loaded.firstNotNullOfOrNull { it.adts.config } ?: error("分片里没有 ADTS 帧")
    val step = config.frameMillis
    val frames = mutableListOf<AacFrame>()
    for (item in loaded) item.adts.payloads.forEachIndexed { i, data ->
        val t = item.segment.startMs + i * step
        // 相邻分片的时间偶尔差几毫秒，按时间顺序去掉重叠的帧。
        if (t >= startMs - step && t < endMs && (frames.isEmpty() || t >= frames.last().t + step * 0.5)) frames += AacFrame(t, data)
    }
    if (frames.isEmpty()) return null
    return RangeAudio(config, frames, frames.last().t + step)
}

private const val DATE_TIME = "#EXT-X-PROGRAM-DATE-TIME:"

private fun resolveUrl(base: String, uri: String): String =
    if (uri.startsWith("http://") || uri.startsWith("https://")) uri else URLBuilder(Url(base)).takeFrom(uri).buildString()

/** 最多同时跑 [limit] 个，结果按原来的顺序；有一个失败就整个失败。 */
internal suspend fun <T, R> mapLimit(items: List<T>, limit: Int, block: suspend (T) -> R): List<R> = coroutineScope {
    val permits = Semaphore(min(limit, max(1, items.size)))
    items.map { item -> async { permits.withPermit { block(item) } } }.awaitAll()
}
