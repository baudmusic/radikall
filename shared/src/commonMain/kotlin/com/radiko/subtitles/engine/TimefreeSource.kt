package com.radiko.subtitles.engine

import com.radiko.program.parseTokyoCompactTimestamp
import com.radiko.program.tokyoCompactTimestamp
import com.radiko.station.ProgramEntry
import io.ktor.client.HttpClient
import kotlin.math.ceil
import kotlin.math.max
import kotlin.time.TimeSource
import kotlinx.datetime.Instant

/** 一次请求 master 要的东西：地址和认证头。[renew] 时丢掉旧令牌重新认证。 */
internal fun interface TimefreeMaster {
    suspend fun request(seek: String, windowSeconds: Int, renew: Boolean): MasterRequest
}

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
) : AudioSource {
    override val programStart: Long = parseTokyoCompactTimestamp(program.startAt)?.toEpochMilliseconds() ?: 0
    override val programEnd: Long = parseTokyoCompactTimestamp(program.endAt)?.toEpochMilliseconds() ?: 0

    private suspend fun segments(seekMs: Long, seconds: Int): List<Segment> {
        val started = TimeSource.Monotonic.markNow()
        val seek = tokyoCompactTimestamp(Instant.fromEpochMilliseconds(seekMs))
        suspend fun load(renew: Boolean): Pair<String, String> {
            val request = master.request(seek, seconds, renew)
            val url = mediaListUrl(request.url, http.playlist(request.url, request.headers))
            return url to http.playlist(url)
        }
        val (mediaUrl, media) = try {
            load(renew = false)
        } catch (error: HttpStatusException) {
            // 令牌过期或上游拒绝：换一个新的再试一次。
            if (error.status !in listOf(401, 403, 410)) throw error
            diag.event("session", "令牌失效（${error.status}），重新认证")
            load(renew = true)
        }
        return parseMediaPlaylist(media, mediaUrl, seekMs.toDouble()).also { diag.playlists += started.elapsedNow().inWholeMilliseconds }
    }

    /** 还没有这段（正在播的节目追到了直播点）时返回 null。 */
    override suspend fun fetchRange(startMs: Double, endMs: Double): RangeAudio? {
        val seekMs = max(programStart, (startMs / 1000).toLong() * 1000 - 1000)
        val seconds = ceil((endMs - seekMs) / 1000).toInt() + 6
        val wanted = segments(seekMs, seconds.coerceIn(15, 300)).filter { it.endMs > startMs && it.startMs < endMs }
        if (wanted.isEmpty()) return null

        val started = TimeSource.Monotonic.markNow()
        val loaded = mapLimit(wanted, 4) { http.loadSegment(it) }
        diag.segments += SubtitleDiagnostics.SegmentBatch(loaded.size, loaded.sumOf { it.bytes }, started.elapsedNow().inWholeMilliseconds)
        return collectFrames(loaded, startMs, endMs)
    }
}
