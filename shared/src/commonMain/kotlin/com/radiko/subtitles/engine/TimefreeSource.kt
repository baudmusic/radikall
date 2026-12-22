package com.radiko.subtitles.engine

import com.radiko.program.parseTokyoCompactTimestamp
import com.radiko.program.tokyoCompactTimestamp
import com.radiko.station.ProgramEntry
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.URLBuilder
import io.ktor.http.Url
import io.ktor.http.isSuccess
import io.ktor.http.takeFrom
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.time.TimeSource
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.datetime.Instant

/** 一次请求 master 要的东西：地址和认证头。[renew] 时丢掉旧令牌重新认证。 */
internal fun interface TimefreeMaster {
    suspend fun request(seek: String, windowSeconds: Int, renew: Boolean): MasterRequest
}

internal class MasterRequest(val url: String, val headers: Map<String, String>)

/** [endMs] 是最后一帧结束的时间。正在播的节目追到直播点附近时会比请求的短。 */
internal class RangeAudio(val config: AacConfig, val frames: List<AacFrame>, val endMs: Double)

private class HttpStatusException(val status: Int, message: String) : Exception(message)

/**
 * 拉回听分片：和播放器用同一个令牌、另开一个会话。master 要带认证头，媒体列表和分片不用。
 * 媒体列表每段约 5 s，带 EXT-X-PROGRAM-DATE-TIME；分片是 ID3 + ADTS。
 * radiko 会按 seek 重新切分片，所以每个窗口单独请求，不跨请求拼分片。
 */
internal class TimefreeSource(
    program: ProgramEntry,
    private val http: HttpClient,
    private val master: TimefreeMaster,
    private val diag: SubtitleDiagnostics,
) {
    private class Segment(val url: String, val startMs: Double, val durationMs: Double)

    val programStart: Long = parseTokyoCompactTimestamp(program.startAt)?.toEpochMilliseconds() ?: 0
    val programEnd: Long = parseTokyoCompactTimestamp(program.endAt)?.toEpochMilliseconds() ?: 0

    private suspend fun text(url: String, headers: Map<String, String> = emptyMap()): String {
        val response = http.get(url) { headers.forEach { (name, value) -> header(name, value) } }
        if (!response.status.isSuccess()) throw HttpStatusException(response.status.value, "${response.status.value} ${url.substringBefore('?')}")
        return response.bodyAsText()
    }

    private suspend fun segments(seekMs: Long, seconds: Int): List<Segment> {
        val started = TimeSource.Monotonic.markNow()
        val seek = tokyoCompactTimestamp(Instant.fromEpochMilliseconds(seekMs))
        suspend fun load(renew: Boolean): Pair<String, String> {
            val request = master.request(seek, seconds, renew)
            val list = text(request.url, request.headers)
            val uri = list.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() && !it.startsWith("#") }
                ?: error("master 播放列表里没有媒体列表")
            val url = resolve(request.url, uri)
            return url to text(url)
        }
        val (mediaUrl, media) = try {
            load(renew = false)
        } catch (error: HttpStatusException) {
            // 令牌过期或上游拒绝：换一个新的再试一次。
            if (error.status !in listOf(401, 403, 410)) throw error
            diag.event("session", "令牌失效（${error.status}），重新认证")
            load(renew = true)
        }
        val segments = mutableListOf<Segment>()
        var duration = 5.0
        var dateTime: Double? = null
        media.lineSequence().map { it.trim() }.forEach { line ->
            when {
                line.startsWith("#EXTINF:") -> duration = line.removePrefix("#EXTINF:").substringBefore(',').toDoubleOrNull() ?: 5.0
                line.startsWith(DATE_TIME) -> dateTime = runCatching { Instant.parse(line.removePrefix(DATE_TIME)).toEpochMilliseconds().toDouble() }.getOrNull()
                line.isNotEmpty() && !line.startsWith("#") -> {
                    val previous = segments.lastOrNull()
                    val start = dateTime ?: previous?.let { it.startMs + it.durationMs } ?: seekMs.toDouble()
                    segments += Segment(resolve(mediaUrl, line), start, duration * 1000)
                    dateTime = null
                }
            }
        }
        diag.playlists += started.elapsedNow().inWholeMilliseconds
        return segments
    }

    /** 取 [startMs, endMs) 这段时间的 AAC 帧。还没有这段（正在播的节目追到了直播点）时返回 null。 */
    suspend fun fetchRange(startMs: Double, endMs: Double): RangeAudio? {
        val seekMs = max(programStart, (startMs / 1000).toLong() * 1000 - 1000)
        val seconds = ceil((endMs - seekMs) / 1000).toInt() + 6
        val wanted = segments(seekMs, seconds.coerceIn(15, 300)).filter { it.startMs + it.durationMs > startMs && it.startMs < endMs }
        if (wanted.isEmpty()) return null

        val started = TimeSource.Monotonic.markNow()
        var bytes = 0
        val parsed = mapLimit(wanted, 4) { segment ->
            val response = http.get(segment.url)
            if (!response.status.isSuccess()) throw HttpStatusException(response.status.value, "分片 ${response.status.value}")
            val data: ByteArray = response.body()
            bytes += data.size
            segment to parseAdts(data)
        }
        diag.segments += SubtitleDiagnostics.SegmentBatch(wanted.size, bytes, started.elapsedNow().inWholeMilliseconds)

        val config = parsed.firstNotNullOfOrNull { it.second.config } ?: error("分片里没有 ADTS 帧")
        val step = config.frameMillis
        val frames = mutableListOf<AacFrame>()
        for ((segment, adts) in parsed) adts.payloads.forEachIndexed { i, data ->
            val t = segment.startMs + i * step
            // 相邻分片的时间偶尔差几毫秒，按时间顺序去掉重叠的帧。
            if (t >= startMs - step && t < endMs && (frames.isEmpty() || t >= frames.last().t + step * 0.5)) frames += AacFrame(t, data)
        }
        if (frames.isEmpty()) return null
        return RangeAudio(config, frames, frames.last().t + step)
    }

    private companion object {
        const val DATE_TIME = "#EXT-X-PROGRAM-DATE-TIME:"

        fun resolve(base: String, uri: String): String =
            if (uri.startsWith("http://") || uri.startsWith("https://")) uri else URLBuilder(Url(base)).takeFrom(uri).buildString()
    }
}

/** 最多同时跑 [limit] 个，结果按原来的顺序；有一个失败就整个失败。 */
internal suspend fun <T, R> mapLimit(items: List<T>, limit: Int, block: suspend (T) -> R): List<R> = coroutineScope {
    val permits = Semaphore(min(limit, max(1, items.size)))
    items.map { item -> async { permits.withPermit { block(item) } } }.awaitAll()
}
