package com.radiko.program

import com.radiko.station.OnAirSong
import com.radiko.station.ProgramEntry
import com.radiko.station.SHONAN_BEACH_FM_ID
import com.radiko.text.narrowAlphanumerics
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.isSuccess
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.datetime.Clock
import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * 湘南ビーチFM 的节目表和歌单（只有特供版用，见 SpecialEdition）。都来自电台官网：
 * - 每日节目表 /ttdaily/ 是网页，只写开始时间；前一天的地址写在页面里（rel="prev"），一天一天往前翻。
 * - 歌单 archive 接口一次给一个小时，时间精确到秒，但刚播的歌要过几分钟才有。
 * - now_play.json 是正在播的这一首（官网自己也是半分钟取一次）和当前节目的图，用它补上歌单里还没有的。
 * 官网是小站，过去的节目表和歌单取一次就一直用，同时最多 3 个请求。没有往期音频，所以全部节目都不能回听。
 * 网页版的 webApp/worker/src/shonan.ts 是同一套规则。
 */
class ShonanBeachFmSource(
    private val httpClient: HttpClient,
    private val clock: Clock = Clock.System,
) {
    private val mutex = Mutex()
    private val requests = Semaphore(3)
    private var latestDay: Pair<Instant, ShonanDay>? = null
    private var nowPlaying: ShonanNowPlaying? = null
    private var nowPlayingAt: Instant? = null

    /** 从 now_play.json 看到过的歌，键是开始时间。歌单接口跟上以后按时间去重。 */
    private val heard = LinkedHashMap<String, OnAirSong>()
    private val pastDays = mutableMapOf<String, ShonanDay>()
    private val hours = mutableMapOf<Instant, CachedHour>()

    private class CachedHour(val fetchedAt: Instant, val complete: Boolean, val songs: List<OnAirSong>)

    /** 最近一天和往前 7 天的节目。过去某一天取不到就到那天为止，最近一天取不到才算失败。 */
    suspend fun weeklyPrograms(): List<ProgramEntry> = coroutineScope {
        val latest = latestDay()
        // 页面右边列着最近几天的地址，一起取；再往前的顺着「前一天」翻。
        latest.recentUrls.map { url -> async { orNull { pastDay(url) } } }.awaitAll()
        val days = mutableListOf(latest)
        while (days.size <= PAST_DAYS) {
            val url = days.last().previousUrl ?: break
            days += orNull { pastDay(url) } ?: break
        }
        days.flatMap { it.programs }.distinctBy { it.startAt }.sortedBy { it.startAt }.withCover()
    }

    /** 当前和下一档。凌晨官网可能已经换成新一天的节目表，这时再往前翻一天。 */
    suspend fun nowPrograms(): List<ProgramEntry> {
        val now = tokyoCompactTimestamp(clock.now())
        val latest = latestDay()
        var programs = latest.programs
        if (programs.none { now >= it.startAt && now < it.endAt }) {
            latest.previousUrl?.let { url -> programs = orNull { pastDay(url) }?.programs.orEmpty() + programs }
        }
        return programs.filter { it.endAt > now }.take(2).withCover()
    }

    /** 官网只给正在播的这一档的图。 */
    private suspend fun List<ProgramEntry>.withCover(): List<ProgramEntry> {
        val now = tokyoCompactTimestamp(clock.now())
        val image = nowPlaying()?.imageUrl
        return map { if (it.startAt <= now && now < it.endAt) it.copy(imageUrl = image) else it }
    }

    private suspend fun nowPlaying(): ShonanNowPlaying? {
        val now = clock.now()
        mutex.withLock { if (nowPlayingAt.let { it != null && now - it < NOW_PLAYING_TTL }) return nowPlaying }
        val fresh = orNull { parseShonanNowPlaying(fetch(NOW_PLAY_URL)) }
        return mutex.withLock {
            nowPlayingAt = now
            fresh?.song?.let { song ->
                heard[song.stampDate] = song
                if (heard.size > 60) heard.remove(heard.keys.first())
            }
            // 取不到就先沿用上一次的。
            if (fresh != null) nowPlaying = fresh
            nowPlaying
        }
    }

    /** 最近 6 个小时的歌，从新到旧。 */
    suspend fun latestSongs(size: Int): List<OnAirSong> = clock.now().let { now -> songs(now - 5.hours, now + 1.minutes).take(size) }

    /** [from]（含）到 [to]（不含）之间播过的歌，从新到旧。 */
    suspend fun songs(from: Instant, to: Instant): List<OnAirSong> = coroutineScope {
        val now = clock.now()
        val end = minOf(to, now + 1.minutes)
        if (to > now) nowPlaying()
        val firstHour = Instant.fromEpochSeconds(from.epochSeconds - from.epochSeconds.mod(3600L))
        val start = tokyoIsoTimestamp(from)
        val stop = tokyoIsoTimestamp(to)
        generateSequence(firstHour) { it + 1.hours }.takeWhile { it < end }.take(24).toList()
            .map { hour -> async { songsInHour(hour) } }
            .awaitAll()
            .flatten()
            .plus(mutex.withLock { heard.values.toList() })
            .distinctBy { it.stampDate }
            .filter { it.stampDate >= start && it.stampDate < stop }
            .sortedByDescending { it.stampDate }
    }

    private suspend fun songsInHour(hour: Instant): List<OnAirSong> {
        val now = clock.now()
        val cached = mutex.withLock { hours[hour] }
        val ttl = if (now < hour + 1.hours) CURRENT_HOUR_TTL else LATEST_DAY_TTL
        if (cached != null && (cached.complete || now - cached.fetchedAt < ttl)) return cached.songs
        val time = hour.toLocalDateTime(TOKYO)
        val url = "$SITE/wp-json/beachfm/v1/archive/?ay=${time.year}&am=${time.monthNumber}&ad=${time.dayOfMonth}&ah=${time.hour}&ignore=0"
        // 一时取不到就先用手上的，别让已经列出来的歌消失。
        val songs = orNull { parseShonanSongs(fetch(url)) } ?: return cached?.songs.orEmpty()
        mutex.withLock { hours[hour] = CachedHour(now, complete = now > hour + 90.minutes, songs = songs) }
        return songs
    }

    private suspend fun latestDay(): ShonanDay {
        val now = clock.now()
        mutex.withLock { latestDay }?.let { (at, day) -> if (now - at < LATEST_DAY_TTL) return day }
        val day = parseShonanDay(fetch("$SITE/ttdaily/")) ?: error("Shonan Beach FM timetable unavailable")
        mutex.withLock { latestDay = now to day }
        return day
    }

    private suspend fun pastDay(url: String): ShonanDay {
        mutex.withLock { pastDays[url] }?.let { return it }
        val day = parseShonanDay(fetch(url)) ?: error("Shonan Beach FM timetable unavailable")
        mutex.withLock { pastDays[url] = day }
        return day
    }

    private suspend fun fetch(url: String): String = requests.withPermit {
        withTimeoutOrNull(10.seconds) {
            // 官网按客户端标识放行，okhttp 默认的标识会被拒绝，这里写明是电台应用。
            val response = httpClient.get(url) { header(HttpHeaders.UserAgent, USER_AGENT) }
            check(response.status.isSuccess()) { "Shonan Beach FM: HTTP ${response.status.value}" }
            response.bodyAsText()
        } ?: error("Shonan Beach FM: timeout")
    }

    private suspend fun <T> orNull(block: suspend () -> T): T? = try {
        block()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }

    private companion object {
        const val SITE = "https://www.beachfm.co.jp"
        const val NOW_PLAY_URL = "$SITE/wp-content/uploads/now_play.json"
        const val USER_AGENT = "radio-app/1.0"
        const val PAST_DAYS = 7
        val LATEST_DAY_TTL = 5.minutes
        val CURRENT_HOUR_TTL = 45.seconds
        val NOW_PLAYING_TTL = 30.seconds
    }
}

private val TOKYO = TimeZone.of("Asia/Tokyo")

/** 一天的节目表页面。 */
internal class ShonanDay(val programs: List<ProgramEntry>, val previousUrl: String?, val recentUrls: List<String>)

private const val STAFF_OPEN = '\u0001'
private const val STAFF_CLOSE = '\u0002'

private val dateRegex = Regex("""class="blc-date">\s*(\d{4})/(\d{1,2})/(\d{1,2})""")
private val dayTableRegex = Regex("""class="blc-table">[\s\S]*?<table\b[^>]*>([\s\S]*?)</table>""")
private val previousRegex = Regex("""href="(https://www\.beachfm\.co\.jp/ttdaily/[^"]+)"\s+rel="prev"""")
private val recentRegex = Regex("""<li><a href="(https://www\.beachfm\.co\.jp/ttdaily/[^"]+)">""")
private val rowRegex = Regex("""<tr\b[^>]*>([\s\S]*?)</tr>""")
private val headRegex = Regex("""<th\b[^>]*>([\s\S]*?)</th>""")
private val cellRegex = Regex("""<td\b[^>]*>([\s\S]*?)</td>""")
private val clockRegex = Regex("""(\d{1,2}):(\d{2})""")
private val staffLinkRegex = Regex("""<a\b[^>]*/stafflist/[^>]*>([\s\S]*?)</a>""")
private val lineBreakRegex = Regex("""<br\b[^>]*>|</(?:p|div|li|h\d)>""")
private val tagRegex = Regex("""<[^>]+>""")
private val spaceRegex = Regex("""[ \t\r\n\u00A0\u3000]+""")
private val staffRegex = Regex("\u0001([^\u0002]*)\u0002")
private val staffInBracketsRegex = Regex("[（(][^（()）]*\u0001[^\u0002]*\u0002[^（()）]*[）)]?")
private val sponsorRegex = Regex("""[（(]([^（()）]*(?:サポート|提供))[）)]""")
private val trailingBracketsRegex = Regex("""[（(]([^（()）]+)[）)]\s*$""")
private val untilRegex = Regex("""^[–—\-~〜～]\s*(\d{2})(?![\d:])\s*""")
private val fromRegex = Regex("""^(\d{2})\s*[–—\-~〜～]\s*(?!\d)""")

private class ShonanSlot(val start: Int, val end: Int?, val title: String, val performer: String?, val notes: List<String>)

/** 页面里没有日期或节目表时返回 null（官网改版、返回了错误页）。 */
internal fun parseShonanDay(html: String): ShonanDay? {
    val (year, month, day) = dateRegex.find(html)?.destructured ?: return null
    val table = dayTableRegex.find(html)?.groupValues?.get(1) ?: return null
    val midnight = LocalDate(year.toInt(), month.toInt(), day.toInt()).atStartOfDayIn(TOKYO)
    val slots = rowRegex.findAll(table).flatMap { row -> parseShonanRow(row.groupValues[1]) }.sortedBy { it.start }.toList()
    if (slots.isEmpty()) return null
    val programs = slots.mapIndexed { index, slot ->
        // 只写了开始时间：到下一档为止；最后一档到第二天 6 点。
        val end = slot.end ?: slots.getOrNull(index + 1)?.start ?: (30 * 60)
        ProgramEntry(
            stationId = SHONAN_BEACH_FM_ID,
            title = slot.title,
            description = slot.notes.joinToString("<br>") { it.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;") },
            performer = slot.performer,
            startAt = tokyoCompactTimestamp(midnight + slot.start.minutes),
            endAt = tokyoCompactTimestamp(midnight + end.minutes),
            info = null,
            imageUrl = null,
            url = "https://www.beachfm.co.jp/",
            timefreeAvailable = false,
        )
    }.filter { it.endAt > it.startAt }
    return ShonanDay(
        programs = programs,
        previousUrl = previousRegex.find(html)?.groupValues?.get(1),
        // 第一个就是当天。
        recentUrls = recentRegex.findAll(html).map { it.groupValues[1] }.distinct().drop(1).toList(),
    )
}

/** 表格的一行：通常是一档节目；写成「–30 A / 30- B」时是前后半小时两档。没有时间的空行跳过。 */
private fun parseShonanRow(row: String): List<ShonanSlot> {
    val head = headRegex.find(row)?.groupValues?.get(1)?.replace(tagRegex, "").orEmpty()
    val (hour, minute) = clockRegex.find(head)?.destructured ?: return emptyList()
    val start = hour.toInt() * 60 + minute.toInt()
    val lines = shonanLines(cellRegex.find(row)?.groupValues?.get(1).orEmpty())
    val first = lines.firstOrNull() ?: return emptyList()
    val until = untilRegex.find(first) ?: return listOf(shonanSlot(start, null, first, lines.drop(1)))
    val hourStart = start - start % 60
    val rest = lines.drop(1)
    val split = rest.indexOfFirst { fromRegex.containsMatchIn(it) }
    val firstHalf = shonanSlot(
        start, hourStart + until.groupValues[1].toInt(), first.removeRange(until.range), if (split < 0) rest else rest.take(split),
    )
    if (split < 0) return listOf(firstHalf)
    val from = fromRegex.find(rest[split])!!
    return listOf(
        firstHalf,
        shonanSlot(hourStart + from.groupValues[1].toInt(), null, rest[split].removeRange(from.range), rest.drop(split + 1)),
    )
}

/** 单元格按换行拆成纯文字。主持人（链接到 stafflist）用控制字符标出来，留给 [shonanSlot] 认。 */
private fun shonanLines(cell: String): List<String> = cell
    .replace(spaceRegex, " ")
    .replace(staffLinkRegex) { "$STAFF_OPEN${it.groupValues[1].replace(tagRegex, "")}$STAFF_CLOSE" }
    .replace(lineBreakRegex, "\n")
    .replace(tagRegex, "")
    .split("\n")
    .map { line -> decodeXmlText(line.replace("&nbsp;", " ")).narrowAlphanumerics().replace(spaceRegex, " ").trim() }
    .filter { line -> line.any { it != STAFF_OPEN && it != STAFF_CLOSE && it != ' ' } }

/** 标题那一行里拆出主持人和赞助，例如「HOT ! Shonan (香川恵子)」「J.J.FRIDAY (たがみえみこ)（… サポート）」。 */
private fun shonanSlot(start: Int, end: Int?, line: String, notes: List<String>): ShonanSlot {
    val staff = staffRegex.findAll(line).map { it.groupValues[1].trim(' ', '(', ')', '（', '）') }.filter { it.isNotEmpty() }.toList()
    var title = line.replace(staffInBracketsRegex, " ")
    val sponsors = sponsorRegex.findAll(title).map { it.groupValues[1].trim() }.toList()
    title = title.replace(sponsorRegex, " ")
    var performer = staff.joinToString("、").ifEmpty { null }
    if (performer == null) {
        trailingBracketsRegex.find(title)?.let { match ->
            performer = match.groupValues[1].trim()
            title = title.removeRange(match.range)
        }
    }
    val plain = { text: String -> text.replace(staffRegex) { it.groupValues[1] }.replace(spaceRegex, " ").trim() }
    return ShonanSlot(start, end, plain(title).ifEmpty { plain(line) }, performer, sponsors + notes.map(plain))
}

private val shonanJson = Json { ignoreUnknownKeys = true; isLenient = true }

/** 歌单接口：[{"datetime":"2026-12-22 21:55:41","program":…,"title":…,"aartist":…}]，从新到旧。 */
internal fun parseShonanSongs(json: String): List<OnAirSong> =
    shonanJson.parseToJsonElement(json).jsonArray.mapNotNull { element ->
        fun field(name: String) = element.jsonObject[name]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        val time = field("datetime")
        val title = field("title")
        if (time.length != 19 || title.isEmpty()) return@mapNotNull null
        val song = decodeXmlText(title).narrowAlphanumerics()
        // 多位艺人之间官网写成 [+]。
        val artist = decodeXmlText(field("aartist")).replace("[+]", "&").narrowAlphanumerics()
        OnAirSong(
            title = song,
            artist = artist,
            // 官网没有封面，等界面要显示这首歌时再去找。
            imageUrl = songCoverRef(song, artist),
            stampDate = "${time.replace(' ', 'T')}+09:00",
        )
    }

internal class ShonanNowPlaying(val song: OnAirSong?, val imageUrl: String?)

/** now_play.json：字段和歌单的一行一样，多一个 imagepath。 */
internal fun parseShonanNowPlaying(json: String): ShonanNowPlaying = ShonanNowPlaying(
    song = parseShonanSongs("[$json]").firstOrNull(),
    imageUrl = shonanJson.parseToJsonElement(json).jsonObject["imagepath"]?.jsonPrimitive?.contentOrNull?.takeIf { it.startsWith("https://") },
)
