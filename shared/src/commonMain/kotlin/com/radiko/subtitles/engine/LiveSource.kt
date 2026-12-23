package com.radiko.subtitles.engine

import com.radiko.subtitles.LIVE_LIST_SEC
import io.ktor.client.HttpClient
import kotlin.math.max
import kotlin.time.TimeSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.datetime.Clock

/** 直播的 master：地址和认证头。[renew] 时丢掉旧令牌重新认证。 */
internal fun interface LiveMaster {
    suspend fun request(windowSeconds: Int, renew: Boolean): MasterRequest
}

/**
 * 直播的音频（spec 第 5 节），和 Web 端 engine/live.ts 是同一套：播放器比最新的分片晚
 * [com.radiko.subtitles.LIVE_DELAY_SEC] 秒播，这里一有新分片就拿来处理，字幕就能赶在声音前面。
 *
 * 列表的地址不变，隔几秒重新取一次就行，每 5 秒多一个分片。和回听不同，直播的分片不会重新切，下载过的留着用。
 */
internal class LiveSource(
    private val http: HttpClient,
    private val master: LiveMaster,
    private val diag: SubtitleDiagnostics,
) : AudioSource {
    override val programStart: Long = Long.MIN_VALUE
    override val programEnd: Long = Long.MAX_VALUE

    private val clock = TimeSource.Monotonic.markNow()
    private var mediaUrl: String? = null
    private var segments = emptyList<Segment>()
    private val loaded = mutableMapOf<String, LoadedSegment>()
    private var newestUrl: String? = null

    /** 见过「多出一个新分片」了。第一次看到列表时不知道下一个什么时候来，先勤快一点。 */
    private var sawArrival = false
    private var nextPollAt = 0L

    private fun now(): Long = clock.elapsedNow().inWholeMilliseconds

    /** 离下次该看列表还有多久（毫秒）。 */
    val pollInMs: Long get() = max(100, nextPollAt - now())

    /** 现在最新的音频到哪一刻；该看有没有新分片的时候会去取一次列表。 */
    suspend fun newest(): Double? {
        if (now() >= nextPollAt) refresh()
        return segments.lastOrNull()?.endMs
    }

    override suspend fun fetchRange(startMs: Double, endMs: Double): RangeAudio? {
        val wanted = segments.filter { it.endMs > startMs && it.startMs < endMs }
        if (wanted.isEmpty()) return null
        val missing = wanted.filter { it.url !in loaded }
        if (missing.isNotEmpty()) {
            val started = now()
            val fresh = reopenOnFailure { mapLimit(missing, 4) { segment -> timed("分片") { http.loadSegment(segment) } } }
            fresh.forEach { loaded[it.segment.url] = it }
            diag.segments += SubtitleDiagnostics.SegmentBatch(fresh.size, fresh.sumOf { it.bytes }, now() - started)
        }
        return collectFrames(wanted.map { loaded.getValue(it.url) }, startMs, endMs)
    }

    private suspend fun refresh() {
        val started = now()
        reopenOnFailure {
            val reused = mediaUrl != null
            try {
                loadList()
            } catch (error: HttpStatusException) {
                // 一两分钟没来取（锁屏、切到别的 App），radiko 就不认这个地址了（404，12-23 iPhone）：马上从 master 换一个，不算出错。
                if (!reused) throw error
                diag.event("session", "媒体列表过期（${error.status}），换一个")
                mediaUrl = null
                loadList()
            }
        }
        diag.playlists += now() - started
        val latest = segments.lastOrNull()
        val arrived = latest != null && latest.url != newestUrl
        if (arrived && newestUrl != null) sawArrival = true
        newestUrl = latest?.url
        nextPollAt = now() + if (arrived && sawArrival) NEXT_SEGMENT_MS else RETRY_MS
        val oldest = (latest?.startMs ?: 0.0) - KEEP_MS
        loaded.entries.removeAll { it.value.segment.startMs < oldest }
    }

    private suspend fun loadList() {
        val url = mediaUrl ?: openMediaList().also { mediaUrl = it }
        segments = parseMediaPlaylist(timed("列表") { http.playlist(url) }, url, Clock.System.now().toEpochMilliseconds().toDouble())
    }

    private suspend fun openMediaList(): String {
        suspend fun open(renew: Boolean): String {
            val request = master.request(LIVE_LIST_SEC, renew)
            return mediaListUrl(request.url, timed("master") { http.playlist(request.url, request.headers) })
        }
        return try {
            open(renew = false)
        } catch (error: HttpStatusException) {
            if (error.status !in listOf(401, 403, 410)) throw error
            diag.event("session", "令牌失效（${error.status}），重新认证")
            open(renew = true)
        }
    }

    /** 会话过期、换了网络：下次从 master 重新来。 */
    private suspend fun <T> reopenOnFailure(block: suspend () -> T): T = try {
        block()
    } catch (error: CancellationException) {
        throw error
    } catch (error: Exception) {
        mediaUrl = null
        nextPollAt = now() + RETRY_MS
        throw error
    }

    /** 直播等不起，一次请求最多这么久。超时要当成普通的失败抛出去：协程自带的超时异常会把整个引擎停掉。 */
    private suspend fun <T : Any> timed(what: String, block: suspend () -> T): T =
        withTimeoutOrNull(REQUEST_TIMEOUT_MS) { block() } ?: throw LiveTimeoutException("$what ${REQUEST_TIMEOUT_MS / 1000} s 没有回应")

    private class LiveTimeoutException(message: String) : Exception(message)

    private companion object {
        /** 分片约 5 秒一个：看到新的一个以后，过这么久再去看有没有下一个。 */
        const val NEXT_SEGMENT_MS = 4_600L

        /** 还没到就隔这么久再看。 */
        const val RETRY_MS = 900L

        /** 下载过的分片留多久（切段时要往前多看 20 秒，硬切处还要重叠 1.5 秒）。 */
        const val KEEP_MS = 90_000
        const val REQUEST_TIMEOUT_MS = 6_000L
    }
}
