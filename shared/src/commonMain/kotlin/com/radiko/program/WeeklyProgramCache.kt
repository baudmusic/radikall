package com.radiko.program

import com.radiko.station.ProgramEntry
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.datetime.Clock
import kotlinx.datetime.Instant
import kotlin.time.Duration.Companion.minutes

/**
 * 节目详情用的「一个台这一周的节目表」（radiko weekly：过去 7 天 + 之后几天，带完整简介）。
 * 5 分钟内重复打开同一个台不再请求；同一个台的并发请求合并成一次。
 */
class WeeklyProgramCache(
    private val fetch: suspend (stationId: String) -> List<ProgramEntry>,
    private val clock: Clock = Clock.System,
) {
    private val entries = mutableMapOf<String, Pair<Instant, List<ProgramEntry>>>()
    private val locks = mutableMapOf<String, Mutex>()
    private val guard = Mutex()

    /** 缓存里还新鲜的那份（没有时为 null，不发请求）。 */
    fun peek(stationId: String): List<ProgramEntry>? =
        entries[stationId]?.takeIf { clock.now() - it.first < TTL }?.second

    suspend fun get(stationId: String): List<ProgramEntry> {
        peek(stationId)?.let { return it }
        val lock = guard.withLock { locks.getOrPut(stationId) { Mutex() } }
        return lock.withLock {
            peek(stationId) ?: fetch(stationId).also { entries[stationId] = clock.now() to it }
        }
    }

    private companion object {
        val TTL = 5.minutes
    }
}
