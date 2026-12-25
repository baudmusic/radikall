package com.radiko.program

import com.radiko.search.gunzipIfNeeded
import com.radiko.station.ProgramEntry
import com.radiko.text.narrowAlphanumerics
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.readRawBytes
import io.ktor.http.HttpHeaders
import io.ktor.http.isSuccess
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.datetime.Clock
import kotlinx.datetime.Instant

/**
 * 一个地区一天的节目表：一次请求拿到所有电台（约 150 KB）。一天从早上 5 点算到第二天 5 点；有前 8 天到后 6 天的。
 * Web 端 radiko/areaDay.ts 是同一套规则。
 */
class DayProgram(
    val entry: ProgramEntry,
    /** 从早上 5 点算起的第几分钟。 */
    val from: Int,
    val to: Int,
    /** 停播时段的占位。 */
    val offAir: Boolean,
    /** radiko 标的类型编号：什么节目（P007……）、谁在说（C009……）。没标的为空。 */
    val typeCode: String,
    val hostCode: String,
) {
    val key: String get() = "${entry.stationId}@${entry.startAt}"
}

/** 电台 → 这一天的节目，按开始时间排好。 */
typealias AreaDay = Map<String, List<DayProgram>>

const val DAY_MINUTES = 24 * 60

class AreaDayRepository(private val http: HttpClient, private val clock: Clock = Clock.System) {
    private class Kept(val at: Instant, val day: AreaDay)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val mutex = Mutex()
    private val kept = LinkedHashMap<String, Kept>()
    private val running = HashMap<String, Deferred<AreaDay>>()

    @kotlin.concurrent.Volatile
    private var seen = emptyMap<String, AreaDay>()

    /** 手上已经有的，不发请求；过了时效的也先给，免得画面空一下。 */
    fun peek(areaId: String, dayKey: String): AreaDay? = seen["$areaId|$dayKey"]

    /** 取不到时抛出。同一份同时只取一次，页面关了也取完、留着。 */
    suspend fun get(areaId: String, dayKey: String): AreaDay {
        val key = "$areaId|$dayKey"
        val task = mutex.withLock {
            kept[key]?.takeIf { clock.now() - it.at < FRESH }?.let { return it.day }
            running.getOrPut(key) { scope.async { load(areaId, dayKey) } }
        }
        try {
            val day = task.await()
            mutex.withLock {
                if (running[key] === task) {
                    running.remove(key)
                    kept.remove(key)
                    kept[key] = Kept(clock.now(), day)
                    while (kept.size > MAX_KEPT) kept.remove(kept.keys.first())
                    seen = kept.mapValues { it.value.day }
                }
            }
            return day
        } catch (error: Exception) {
            if (task.isCompleted) mutex.withLock { if (running[key] === task) running.remove(key) }
            throw error
        }
    }

    private suspend fun load(areaId: String, dayKey: String): AreaDay {
        val bytes = withTimeoutOrNull(TIMEOUT) {
            // 桌面端的 ktor 自己不会要压缩过的：一份 950 KB，压缩后 157 KB。
            val response = http.get("https://radiko.jp/v3/program/date/$dayKey/$areaId.xml") { header(HttpHeaders.AcceptEncoding, "gzip") }
            if (response.status.isSuccess()) response.readRawBytes() else error("节目表 ${response.status}")
        } ?: error("节目表超时")
        return parseAreaDay(gunzipIfNeeded(bytes).decodeToString(), dayKey)
    }

    private companion object {
        val TIMEOUT = 15.seconds
        /** 今天和以后的节目可能临时改动。 */
        val FRESH = 30.minutes
        /** 翻看过的留这么多份（一份约 500 档）。「按类型找节目」一次要八份。 */
        const val MAX_KEPT = 16
    }
}

private val OFF_AIR = Regex("放送休止|休止中|番組休止|停波")
private val SPACES = Regex("[\\s\\u3000\\u00a0\\uFEFF]+")
private val STARTS = Regex("\\bft=\"(\\d{14})\"")
private val ENDS = Regex("\\bto=\"(\\d{14})\"")

/** 整份有 900 多 KB，大半是简介：只挑表格用得到的几项，不整份解析。 */
internal fun parseAreaDay(xml: String, dayKey: String): AreaDay {
    val dayStart = parseTokyoCompactTimestamp("${dayKey}050000") ?: return emptyMap()
    fun minuteOf(stamp: String) = parseTokyoCompactTimestamp(stamp)?.let { ((it - dayStart).inWholeSeconds + 30).floorDiv(60).toInt() } ?: 0
    val day = LinkedHashMap<String, List<DayProgram>>()
    xml.split("<station id=\"").drop(1).forEach { block ->
        val stationId = block.substringBefore('"')
        val programs = block.split("<prog ").drop(1).mapNotNull { item ->
            val head = item.substringBefore('>')
            val startAt = STARTS.find(head)?.groupValues?.get(1) ?: return@mapNotNull null
            val endAt = ENDS.find(head)?.groupValues?.get(1) ?: return@mapNotNull null
            val from = minuteOf(startAt).coerceAtLeast(0)
            val to = minuteOf(endAt).coerceAtMost(DAY_MINUTES)
            if (to <= from) return@mapNotNull null
            val title = tidy(tag(item, "title"))
            DayProgram(
                entry = ProgramEntry(
                    stationId = stationId,
                    title = title,
                    description = "",
                    // 有的台没有主持人时写一个「-」。
                    performer = tidy(tag(item, "pfm")).takeIf { name -> name.any { !it.isWhitespace() && it !in "-－―" } },
                    startAt = startAt,
                    endAt = endAt,
                    info = null,
                    imageUrl = tag(item, "img").ifEmpty { null },
                    url = null,
                    timefreeAvailable = tag(item, "ts_in_ng").ifEmpty { "0" } == "0",
                ),
                from = from,
                to = to,
                offAir = OFF_AIR.containsMatchIn(title),
                typeCode = codeOf(item, "program"),
                hostCode = codeOf(item, "personality"),
            )
        }
        if (programs.isNotEmpty()) day[stationId] = programs.sortedBy { it.from }
    }
    return day
}

/** <genre> 里的 <program id="P007">、<personality id="C009">。 */
private fun codeOf(item: String, name: String): String {
    val mark = "<$name id=\""
    val at = item.indexOf(mark)
    return if (at < 0) "" else item.substring(at + mark.length).substringBefore('"')
}

private fun tag(xml: String, name: String): String {
    val open = xml.indexOf("<$name>")
    val close = if (open < 0) -1 else xml.indexOf("</$name>", open)
    return if (close < 0) "" else xml.substring(open + name.length + 2, close).trim()
}

private fun tidy(text: String): String = decodeXmlText(text).narrowAlphanumerics().replace(SPACES, " ").trim()
