package com.radiko.program

import com.radiko.SpecialEdition
import com.radiko.station.OnAirSong
import com.radiko.station.ProgramEntry
import com.radiko.station.SHONAN_BEACH_FM_ID
import com.radiko.station.shonanBeachFm
import com.radiko.text.narrowAlphanumerics
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import kotlinx.datetime.Clock
import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * radiko 的节目、歌曲接口。下载和解析都在后台线程（[Dispatchers.Default]）上做：一周的节目表有 1MB 上下，
 * 放在主线程上解析会卡住界面好几百毫秒（打开播放页马上往下拉，手势和收起动画都会卡）。
 */
class ProgramRepository(
    private val httpClient: HttpClient,
    private val clock: Clock = Clock.System,
    /** 只有特供版有；正式版为 null，下面几处都走 radiko。 */
    private val shonan: ShonanBeachFmSource? = if (SpecialEdition.ENABLED) ShonanBeachFmSource(httpClient, clock) else null,
) {
    private fun shonanFor(stationId: String) = shonan?.takeIf { stationId == SHONAN_BEACH_FM_ID }

    suspend fun fetchWeeklyPrograms(stationId: String): List<ProgramEntry> = withContext(Dispatchers.Default) {
        shonanFor(stationId)?.let { return@withContext it.weeklyPrograms() }
        val xml = httpClient
            .get("https://api.radiko.jp/program/v3/weekly/$stationId.xml")
            .bodyAsText()
        parsePrograms(stationId, xml)
    }

    /**
     * radiko 按地区的 now 接口：一次拿到该地区所有电台的「当前 + 下一档」节目（约 60KB）。
     * 用 api.radiko.jp 而不是 radiko.jp：后者不管请求头都返回 gzip，桌面端的 CIO 引擎不会自动解压。
     */
    suspend fun fetchAreaNowPrograms(areaId: String): AreaNowPrograms = withContext(Dispatchers.Default) {
        val extra = shonan?.takeIf { areaId in shonanBeachFm.areaIds }?.let { async { runCatching { it.nowPrograms() }.getOrNull() } }
        val xml = httpClient
            .get("https://api.radiko.jp/program/v3/now/$areaId.xml")
            .bodyAsText()
        val feed = parseAreaNowPrograms(areaId, xml)
        val programs = extra?.await() ?: return@withContext feed
        feed.copy(programsByStation = feed.programsByStation + (SHONAN_BEACH_FM_ID to programs))
    }

    suspend fun fetchOnAirSongs(stationId: String, size: Int = 20): List<OnAirSong> = withContext(Dispatchers.Default) {
        shonanFor(stationId)?.let { return@withContext it.latestSongs(size) }
        runCatching {
            val json = httpClient
                .get("https://api.radiko.jp/music/api/v1/noas/$stationId/latest") {
                    parameter("size", size)
                    parameter("_", clock.now().toEpochMilliseconds())
                    header(HttpHeaders.CacheControl, "no-cache, no-store, max-age=0")
                    header(HttpHeaders.Pragma, "no-cache")
                }
                .bodyAsText()

            parseOnAirSongs(json)
        }.getOrDefault(emptyList())
    }

    /**
     * 某段时间里播过的歌（回听时用）。同一个 noas 接口按时间段查询，几天前的节目也有；
     * 只给每首歌的开始时间。失败时返回空列表。
     */
    suspend fun fetchSongs(stationId: String, from: Instant, to: Instant): List<OnAirSong> = withContext(Dispatchers.Default) {
        shonanFor(stationId)?.let { return@withContext it.songs(from, to) }
        runCatching {
            val json = httpClient
                .get("https://api.radiko.jp/music/api/v1/noas/$stationId") {
                    parameter("start_time_gte", tokyoIsoTimestamp(from))
                    parameter("end_time_lt", tokyoIsoTimestamp(to))
                }
                .bodyAsText()

            parseOnAirSongs(json)
        }.getOrDefault(emptyList())
    }

    suspend fun fetchTodayPrograms(stationId: String): List<ProgramEntry> {
        val todayDate = formatTokyoDate()
        return fetchWeeklyPrograms(stationId).filter { program ->
            program.startAt.startsWith(todayDate)
        }
    }

    suspend fun currentProgram(stationId: String): ProgramEntry? {
        val currentTime = formatTokyoNow()
        return fetchWeeklyPrograms(stationId)
            .firstOrNull { currentTime >= it.startAt && currentTime < it.endAt }
    }

    private fun formatTokyoNow(): String = tokyoCompactTimestamp(clock.now())

    private fun formatTokyoDate(): String {
        val dateTime = clock.now().toLocalDateTime(TimeZone.of("Asia/Tokyo"))
        return buildString {
            append(dateTime.year.toString().padStart(4, '0'))
            append(dateTime.monthNumber.toString().padStart(2, '0'))
            append(dateTime.dayOfMonth.toString().padStart(2, '0'))
        }
    }
}

private val songJson = Json {
    ignoreUnknownKeys = true
    isLenient = true
}

/**
 * radiko 的 noas 接口（最近播出的歌），按播出时间从新到旧排好。
 * 歌名和艺人名同样会带 `&amp;` 和大量全角英数（「TOHJI， SKRILLEX &amp; MECHATOK」「Ｍｒｓ．ＧＲＥＥＮ　ＡＰＰＬＥ」），
 * 和节目标题一样还原、转半角。
 */
internal fun parseOnAirSongs(json: String): List<OnAirSong> {
    val data = songJson
        .parseToJsonElement(json)
        .jsonObject["data"]
        ?.jsonArray
        ?: return emptyList()

    return data.mapNotNull { itemElement ->
        val item = itemElement.jsonObject
        val title = item["title"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
        val artist = item["artist_name"]?.jsonPrimitive?.contentOrNull
            ?: item["artist"]?.jsonObject?.get("name")?.jsonPrimitive?.contentOrNull
            ?: return@mapNotNull null
        val imageUrl = item["music"]
            ?.jsonObject
            ?.get("image")
            ?.jsonObject
            ?.let { image ->
                image["large"]?.jsonPrimitive?.contentOrNull
                    ?: image["medium"]?.jsonPrimitive?.contentOrNull
                    ?: image["small"]?.jsonPrimitive?.contentOrNull
            }
            ?.takeUnless { it.isBlank() || "/jacket_placeholder" in it }
        val stampDate = item["displayed_start_time"]?.jsonPrimitive?.contentOrNull
            ?: return@mapNotNull null

        OnAirSong(
            title = decodeXmlText(title).narrowAlphanumerics(),
            artist = decodeXmlText(artist).narrowAlphanumerics(),
            imageUrl = imageUrl,
            stampDate = stampDate,
            appleId = if (imageUrl == null) appleIdOf(item["music"]?.jsonObject?.get("shops")?.let { it as? JsonObject }?.get("itunes")?.jsonPrimitive?.contentOrNull) else null,
        )
    }.sortedByDescending { it.sortKey() }
}

private val SINGLE_ID = Regex("[?&]i=(\\d+)")
private val ALBUM_ID = Regex("/(\\d+)(?:\\?|$)")

/** 购买链接里的编号：…/album/歌名/专辑号?i=单曲号。 */
private fun appleIdOf(link: String?): String? = link?.let { SINGLE_ID.find(it) ?: ALBUM_ID.find(it) }?.groupValues?.get(1)

private fun OnAirSong.sortKey(): String = stampDate.filter(Char::isDigit).take(14).padEnd(14, '0')

/** 一个地区的 now 数据。 */
data class AreaNowPrograms(
    val areaId: String,
    /** radiko 建议的刷新间隔（<ttl>，秒），通常 300。 */
    val ttlSeconds: Int,
    /** 键是台号；每个电台按开始时间排好的「当前 + 下一档」节目。 */
    val programsByStation: Map<String, List<ProgramEntry>>,
)

private val programRegex = Regex("""<prog\b([^>]*)>([\s\S]*?)</prog>""")
private val stationBlockRegex = Regex("""<station id="([^"]+)">([\s\S]*?)</station>""")
private val attributeRegex = Regex("""(\w+)="([^"]*)"""")
private val xmlEntityRegex = Regex("""&(#x[0-9a-fA-F]+|#\d+|amp|lt|gt|quot|apos);""")

internal fun parseAreaNowPrograms(areaId: String, xml: String): AreaNowPrograms {
    val ttlSeconds = Regex("""<ttl>(\d+)</ttl>""").find(xml)?.groupValues?.get(1)?.toIntOrNull()
    val programsByStation = stationBlockRegex.findAll(xml).associate { match ->
        val stationId = match.groupValues[1]
        stationId to parsePrograms(stationId, match.groupValues[2]).sortedBy { it.startAt }
    }
    return AreaNowPrograms(
        areaId = areaId,
        ttlSeconds = ttlSeconds?.takeIf { it > 0 } ?: 300,
        programsByStation = programsByStation,
    )
}

internal fun parsePrograms(stationId: String, xml: String): List<ProgramEntry> =
    programRegex.findAll(xml).mapNotNull { match ->
        val attributes = attributeRegex.findAll(match.groupValues[1])
            .associate { it.groupValues[1] to it.groupValues[2] }
        val payload = match.groupValues[2]
        val startAt = attributes["ft"] ?: return@mapNotNull null
        val endAt = attributes["to"] ?: return@mapNotNull null

        ProgramEntry(
            stationId = stationId,
            title = decodeXmlText(extractTag(payload, "title").orEmpty()).narrowAlphanumerics(),
            description = extractTag(payload, "desc").orEmpty(),
            performer = extractTag(payload, "pfm")?.let { decodeXmlText(it).narrowAlphanumerics() },
            startAt = startAt,
            endAt = endAt,
            info = extractTag(payload, "info"),
            imageUrl = extractTag(payload, "img"),
            url = extractTag(payload, "url"),
            // 0 = 可以回听；1、2 是 radiko 标记的「不能回听」（例如部分艺人出演的节目、NHK）。缺省按可以。
            timefreeAvailable = extractTag(payload, "ts_in_ng")?.toIntOrNull()?.let { it == 0 } ?: true,
        )
    }.toList()

/** `<tag>…</tag>` 里的文字（第一个）。直接找位置，不为每个标签现编译正则（一周几百档节目，每档 8 个标签）。 */
private fun extractTag(payload: String, tag: String): String? {
    val open = "<$tag>"
    val start = payload.indexOf(open)
    if (start < 0) return null
    val from = start + open.length
    val end = payload.indexOf("</$tag>", from)
    if (end < 0) return null
    return payload.substring(from, end).trim()
}

/**
 * 节目标题、主持人、歌名、艺人名是纯文本，但 radiko 会转义 & 和 '（如 `&amp;`、`&apos;`），这里还原。
 * 简介和 info 本身是转义过的 HTML，交给描述的显示逻辑处理，不在这里动。
 */
internal fun decodeXmlText(value: String): String = xmlEntityRegex.replace(value) { match ->
    val body = match.groupValues[1]
    when {
        body.startsWith("#x", ignoreCase = true) -> body.drop(2).toIntOrNull(16)?.let(::codePointToString)
        body.startsWith("#") -> body.drop(1).toIntOrNull()?.let(::codePointToString)
        else -> when (body) {
            "amp" -> "&"
            "lt" -> "<"
            "gt" -> ">"
            "quot" -> "\""
            "apos" -> "'"
            else -> null
        }
    } ?: match.value
}

private fun codePointToString(codePoint: Int): String? = when {
    codePoint < 0 || codePoint > 0x10FFFF -> null
    codePoint < 0x10000 -> codePoint.toChar().toString()
    else -> {
        val offset = codePoint - 0x10000
        charArrayOf((0xD800 + (offset shr 10)).toChar(), (0xDC00 + (offset and 0x3FF)).toChar()).concatToString()
    }
}

/** 东京时间的 yyyyMMddHHmmss，和 radiko 的 ft / to 同格式。 */
fun tokyoCompactTimestamp(instant: Instant): String {
    val dateTime = instant.toLocalDateTime(TimeZone.of("Asia/Tokyo"))
    return buildString {
        append(dateTime.year.toString().padStart(4, '0'))
        append(dateTime.monthNumber.toString().padStart(2, '0'))
        append(dateTime.dayOfMonth.toString().padStart(2, '0'))
        append(dateTime.hour.toString().padStart(2, '0'))
        append(dateTime.minute.toString().padStart(2, '0'))
        append(dateTime.second.toString().padStart(2, '0'))
    }
}

/** [tokyoCompactTimestamp] 的反向；格式不对时返回 null。 */
fun parseTokyoCompactTimestamp(value: String): Instant? {
    if (value.length != 14 || !value.all(Char::isDigit)) return null
    return runCatching {
        LocalDateTime(
            year = value.substring(0, 4).toInt(),
            monthNumber = value.substring(4, 6).toInt(),
            dayOfMonth = value.substring(6, 8).toInt(),
            hour = value.substring(8, 10).toInt(),
            minute = value.substring(10, 12).toInt(),
            second = value.substring(12, 14).toInt(),
        ).toInstant(TimeZone.of("Asia/Tokyo"))
    }.getOrNull()
}
