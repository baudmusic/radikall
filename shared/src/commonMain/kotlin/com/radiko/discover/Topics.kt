package com.radiko.discover

import com.radiko.content.CONTENT_BASE
import com.radiko.content.ChapterKind
import com.radiko.content.RadikoContentRepository
import com.radiko.content.RawChapter
import com.radiko.people.showTitle
import com.radiko.platform.PlatformFileStore
import com.radiko.program.broadcastDayKey
import com.radiko.program.decodeXmlText
import com.radiko.program.parseTokyoCompactTimestamp
import com.radiko.program.tokyoCompactTimestamp
import com.radiko.search.gunzipIfNeeded
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.statement.readRawBytes
import io.ktor.http.encodeURLPathPart
import io.ktor.http.isSuccess
import kotlin.math.abs
import kotlin.math.roundToLong
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.datetime.Clock
import kotlinx.datetime.Instant
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/*
 * 今日话题：radiko 每天早上把一个地区前一天的广播归成十来个话题，每个话题列出哪档节目在哪一段聊到它。
 *
 * 全部直接向 radiko 要。一个地区一天一次：话题 1 个请求、当天的节目表 1 个（节目名、出演者、图都在里面）、
 * 章节每档 1 个（约 60 个，用来分清是在聊还是在念新闻，和那一段在说什么）。整理好的结果记在这台设备上，当天不再取。
 * 和 Web 端 discover/topics.ts 是同一套规则，改一边要一起改。
 */

/** 绝对时刻（毫秒）。 */
@Serializable
data class TopicPart(val start: Long, val end: Long) {
    val length: Long get() = end - start
}

/** 一档节目里聊到这个话题的地方。相隔不到一分半的并成一段。 */
@Serializable
data class TopicTalk(
    /** 同一档在同一个话题里只出现一次。 */
    val id: String,
    val stationId: String,
    val title: String,
    val performer: String,
    val imageUrl: String?,
    val startAt: String,
    val endAt: String,
    val timefreeAvailable: Boolean,
    val parts: List<TopicPart>,
    /** 那一段在说什么（日文，章节标题）；大半在聊别的时为 null。 */
    val said: String?,
) {
    val millis: Long get() = parts.sumOf { it.length }
}

@Serializable
data class Topic(
    val id: String,
    /** 日文。 */
    val title: String,
    val description: String,
    /** 真的在聊的，从早到晚。 */
    val talks: List<TopicTalk>,
    /** 只是新闻里念到的。 */
    val news: List<TopicTalk>,
) {
    val millis: Long get() = talks.sumOf { it.millis }
}

@Serializable
data class TopicDay(
    /** 实际是哪个地区的：没有话题的地区用邻近的大地区。 */
    val areaId: String,
    /** 哪一天的广播（yyyyMMdd，早上 5 点到第二天 5 点）。 */
    val dayKey: String,
    val topics: List<Topic>,
)

class TopicsRepository(
    private val http: HttpClient,
    private val content: RadikoContentRepository,
    private val clock: Clock = Clock.System,
    private val read: () -> String? = { PlatformFileStore.read(STORE) },
    private val write: (String) -> Unit = { PlatformFileStore.write(STORE, it) },
    dispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    @Serializable
    private data class Saved(
        val source: String,
        val checkedAt: Long,
        /** radiko 给第一个话题的编号，带着生成时间：没变就是同一批。 */
        val stamp: String,
        val day: TopicDay,
    )

    /** 取到一半时离开了页面也接着取完：结果记着，下次直接用。 */
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val mutex = Mutex()
    private val loading = HashMap<String, Deferred<TopicDay?>>()

    /** 最近看过的几个地区，按问的那个地区记，最近的在最后。 */
    private var saved: List<Saved>? = null

    private val _days = MutableStateFlow(emptyMap<String, TopicDay>())

    /** 手上有的，按地区。界面按它画，不用等。 */
    val days: StateFlow<Map<String, TopicDay>> = _days.asStateFlow()

    private fun store(): List<Saved> = saved ?: runCatching { read()?.let { json.decodeFromString(ListSerializer(Saved.serializer()), it) } }.getOrNull().orEmpty().also(::publish)

    private fun publish(list: List<Saved>) {
        saved = list
        _days.update { list.associate { it.source to it.day } }
    }

    private fun remember(item: Saved) {
        val list = (store().filter { it.source != item.source } + item).takeLast(MAX_AREAS)
        publish(list)
        runCatching { write(json.encodeToString(ListSerializer(Saved.serializer()), list)) }
    }

    /** 从本机读出上次存的。以前打开过发现页时返回 true：可以先在后台取好当天的。 */
    suspend fun restore(): Boolean = scope.async { mutex.withLock { store().isNotEmpty() } }.await()

    /** 一个地区最新的话题。一小时内看过的不再问；还是同一批时只花一个请求。取不到时用手上的，都没有就是 null。 */
    suspend fun load(areaId: String): TopicDay? = scope.async {
        val request = mutex.withLock {
            val known = store().firstOrNull { it.source == areaId }
            if (known != null && clock.now().toEpochMilliseconds() - known.checkedAt < CHECK.inWholeMilliseconds) return@async known.day
            loading.getOrPut(areaId) {
                scope.async {
                    try {
                        refresh(areaId, known)
                    } catch (error: CancellationException) {
                        throw error
                    } catch (_: Exception) {
                        known?.day
                    } finally {
                        mutex.withLock { loading.remove(areaId) }
                    }
                }
            }
        }
        request.await()
    }.await()

    private suspend fun refresh(areaId: String, known: Saved?): TopicDay? {
        var source = areaId
        var raw = fetchTopics(source)
        if (raw.isEmpty() && neighbour(areaId) != areaId) {
            source = neighbour(areaId)
            raw = fetchTopics(source)
        }
        val now = clock.now()
        val stamp = raw.firstOrNull()?.id.orEmpty()
        if (stamp.isEmpty()) return known?.day
        if (known?.stamp == stamp) {
            mutex.withLock { remember(known.copy(checkedAt = now.toEpochMilliseconds())) }
            return known.day
        }
        val dayKey = STAMP_DAY.find(stamp)?.groupValues?.get(1) ?: broadcastDayKey(now - 1.days)
        val ids = raw.flatMap { topic -> topic.clips.map { it.id } }.filter { it.isNotEmpty() }.distinct()
        val (programs, chapters) = coroutineScope {
            val programs = async { fetchPrograms(dayKey, source, ids) }
            val chapters = async { inParallel(ids) { id -> fetchChapters(id) } }
            programs.await() to chapters.await()
        }
        val day = buildDay(source, dayKey, raw, programs, chapters.mapNotNull { (id, list) -> list?.let { id to it } }.toMap()) ?: return known?.day
        // 章节有太多取不到时，这次的结果只用不存，下次再取。
        val missing = chapters.count { it.second == null }
        mutex.withLock {
            if (missing <= ids.size * MAX_MISSING) remember(Saved(areaId, now.toEpochMilliseconds(), stamp, day))
            else _days.update { it + (areaId to day) }
        }
        return day
    }

    private suspend fun fetchTopics(areaId: String): List<RawTopic> =
        content.getJson("$CONTENT_BASE/contents/areas/${areaId.encodeURLPathPart()}/topics", RawTopics.serializer())?.topics.orEmpty()
            .filter { it.title.isNotEmpty() && it.clips.isNotEmpty() }

    /** 取不到（网络）时为 null；没有章节的是空的。 */
    private suspend fun fetchChapters(id: String): List<RawChapter>? = quietly {
        content.getJson("$CONTENT_BASE/programs/${id.encodeURLPathPart()}/chapters", RawTopicChapters.serializer())?.chapters.orEmpty()
    }

    /** 这些编号的节目：先从那一天整个地区的节目表里找，表里没有的才一档档问。 */
    private suspend fun fetchPrograms(dayKey: String, areaId: String, ids: List<String>): Map<String, TopicProgram> {
        val xml = quietly {
            withTimeoutOrNull(SCHEDULE_TIMEOUT) {
                val response = http.get("https://radiko.jp/v3/program/date/$dayKey/$areaId.xml")
                if (response.status.isSuccess()) gunzipIfNeeded(response.readRawBytes()).decodeToString() else ""
            }
        }
        val listed = parseSchedule(xml.orEmpty(), ids)
        val rest = inParallel(ids.filter { it !in listed }) { id ->
            quietly { content.getJson("$CONTENT_BASE/programs/${id.encodeURLPathPart()}", RawTopicProgramAnswer.serializer())?.program?.toProgram() }
        }
        return listed + rest.mapNotNull { (id, program) -> program?.let { id to it } }
    }

    private suspend fun <T> quietly(run: suspend () -> T): T? = try {
        run()
    } catch (error: CancellationException) {
        throw error
    } catch (_: Exception) {
        null
    }

    private suspend fun <T> inParallel(ids: List<String>, run: suspend (String) -> T): List<Pair<String, T>> = coroutineScope {
        val gate = Semaphore(PARALLEL)
        ids.map { id -> async { gate.withPermit { id to run(id) } } }.awaitAll()
    }

    private companion object {
        const val STORE = "topics"
        /** 存最近看过的几个地区。 */
        const val MAX_AREAS = 3
        const val PARALLEL = 6
        const val MAX_MISSING = 0.2
        val CHECK = 1.hours
        val SCHEDULE_TIMEOUT = 15.seconds
        val STAMP_DAY = Regex("^(\\d{8})_")
        val json = Json { ignoreUnknownKeys = true }
    }
}

/** 是不是最新的一天（早上十点前，新的可能还没出，前一天的也算）。 */
internal fun TopicDay.isFresh(now: Instant): Boolean {
    if (dayKey >= broadcastDayKey(now - 1.days)) return true
    return tokyoCompactTimestamp(now).substring(8, 10).toInt() < 10 && dayKey >= broadcastDayKey(now - 2.days)
}

/** 没有话题时用哪个地区的：各地方里台最多的那个。 */
internal fun neighbour(areaId: String): String {
    val n = areaId.drop(2).toIntOrNull() ?: 13
    return when {
        n <= 1 -> "JP1"
        n <= 7 -> "JP4"
        n <= 20 -> "JP13"
        n <= 24 -> "JP23"
        n <= 30 -> "JP27"
        n <= 39 -> "JP34"
        else -> "JP40"
    }
}

// ───────────── 接口原样 ─────────────

@Serializable
internal class RawTopics(val topics: List<RawTopic> = emptyList())

@Serializable
internal class RawTopic(val id: String = "", val title: String = "", val description: String = "", val clips: List<RawClip> = emptyList())

@Serializable
internal class RawClip(val id: String = "", val fromSec: Double = 0.0, val toSec: Double = 0.0)

@Serializable
internal class RawTopicChapters(val chapters: List<RawChapter> = emptyList())

@Serializable
private class RawTopicProgramAnswer(val program: RawTopicProgram? = null)

@Serializable
private class RawTopicProgram(
    val stationId: String = "",
    val title: String = "",
    val performer: String = "",
    val imageUrl: String = "",
    val startAt: String = "",
    val endAt: String = "",
) {
    fun toProgram(): TopicProgram? {
        val start = runCatching { Instant.parse(startAt) }.getOrNull()
        val end = runCatching { Instant.parse(endAt) }.getOrNull()
        if (stationId.isEmpty() || title.isEmpty() || start == null || end == null) return null
        return TopicProgram(stationId, title, tidy(performer), imageUrl.ifEmpty { null }, tokyoCompactTimestamp(start), tokyoCompactTimestamp(end), true)
    }
}

internal data class TopicProgram(
    val stationId: String,
    val title: String,
    val performer: String,
    val imageUrl: String?,
    val startAt: String,
    val endAt: String,
    val timefreeAvailable: Boolean,
)

// ───────────── 整理 ─────────────

/** 和 JavaScript 的 \s 一样：全角空格、不换行空格也算。 */
private val SPACES = Regex("[\\s\\u3000\\u00a0]+")
internal fun tidy(text: String): String = text.replace(SPACES, " ").trim()

private val PART_OF = Regex("^(.+)-(\\d+)$")

/**
 * 整个地区一天的节目表有 800 多 KB，只取用得到的几十档，不整份解析。
 * 长节目分成几段播的，几段在表里是同一个编号，话题里写成「编号-第几段」。
 */
internal fun parseSchedule(xml: String, ids: List<String>): Map<String, TopicProgram> {
    class Wanted(val id: String, val nth: Int)
    val wanted = ids.groupBy(
        { PART_OF.matchEntire(it)?.groupValues?.get(1) ?: it },
        { Wanted(it, PART_OF.matchEntire(it)?.groupValues?.get(2)?.toInt() ?: 1) },
    )
    val found = LinkedHashMap<String, TopicProgram>()
    var station = xml.indexOf(STATION)
    while (station >= 0) {
        val stationId = xml.substring(station + STATION.length, xml.indexOf('"', station + STATION.length))
        val stationEnd = xml.indexOf(STATION, station + STATION.length).let { if (it < 0) xml.length else it }
        val seen = HashMap<String, Int>()
        var at = xml.indexOf(PROGRAM, station)
        while (at in 0 until stationEnd) {
            val next = xml.indexOf(PROGRAM, at + PROGRAM.length).let { if (it < 0 || it > stationEnd) stationEnd else it }
            val id = xml.substring(at + PROGRAM.length, xml.indexOf('"', at + PROGRAM.length))
            wanted[id]?.let { targets ->
                val nth = (seen[id] ?: 0) + 1
                seen[id] = nth
                val target = targets.firstOrNull { it.nth == nth } ?: return@let
                if (target.id in found) return@let
                val item = xml.substring(at, next)
                val startAt = FROM.find(item)?.groupValues?.get(1)
                val endAt = TO.find(item)?.groupValues?.get(1)
                val title = tidy(tag(item, "title"))
                if (startAt == null || endAt == null || title.isEmpty()) return@let
                found[target.id] = TopicProgram(
                    stationId, title, tidy(tag(item, "pfm")), tag(item, "img").ifEmpty { null }, startAt, endAt, tag(item, "ts_in_ng").ifEmpty { "0" } == "0",
                )
            }
            at = xml.indexOf(PROGRAM, next)
        }
        station = if (stationEnd == xml.length) -1 else stationEnd
    }
    return found
}

private const val STATION = "<station id=\""
private const val PROGRAM = "<prog id=\""
private val FROM = Regex("\\bft=\"(\\d{14})\"")
private val TO = Regex("\\bto=\"(\\d{14})\"")

private fun tag(xml: String, name: String): String {
    val open = xml.indexOf("<$name>")
    val close = if (open < 0) -1 else xml.indexOf("</$name>", open)
    return if (close < 0) "" else decodeXmlText(xml.substring(open + name.length + 2, close))
}

/** 真正在聊的节目多的排前面，念新闻不算；一样多时聊得久的在前。一个话题都没有时为 null。 */
internal fun buildDay(areaId: String, dayKey: String, raw: List<RawTopic>, programs: Map<String, TopicProgram>, chapters: Map<String, List<RawChapter>>): TopicDay? =
    raw.map { buildTopic(it, programs, chapters) }
        .filter { it.talks.isNotEmpty() || it.news.isNotEmpty() }
        .sortedWith(compareByDescending<Topic> { it.talks.size }.thenByDescending { it.millis })
        .takeIf { it.isNotEmpty() }
        ?.let { TopicDay(areaId, dayKey, it) }

private const val MERGE_MS = 90_000L
private const val SAME_MS = 4_000L

/** 聊到话题的部分占整个章节多少以上，章节标题才算在说它。 */
private const val MOSTLY = 1.0 / 3

private fun buildTopic(raw: RawTopic, programs: Map<String, TopicProgram>, chapters: Map<String, List<RawChapter>>): Topic {
    val title = tidy(raw.title)
    val words = keywords(title)
    val talks = mutableListOf<TopicTalk>()
    val news = mutableListOf<TopicTalk>()
    raw.clips.filter { it.id.isNotEmpty() && it.toSec > it.fromSec }.groupBy { it.id }.forEach { (id, clips) ->
        val program = programs[id] ?: return@forEach
        val start = parseTokyoCompactTimestamp(program.startAt)?.toEpochMilliseconds() ?: return@forEach
        fun at(seconds: Double) = start + (seconds * 1000).roundToLong()
        val talkParts = mutableListOf<TopicPart>()
        val newsParts = mutableListOf<TopicPart>()
        var said: String? = null
        var saidFor = 0.0
        clips.sortedBy { it.fromSec }.forEach { clip ->
            val chapter = chapterFor(chapters[id].orEmpty(), clip)
            val brief = chapter?.kind == ChapterKind.News || chapter?.kind == ChapterKind.Traffic
            val parts = if (brief) newsParts else talkParts
            val last = parts.lastOrNull()
            if (last != null && at(clip.fromSec) - last.end < MERGE_MS) parts[parts.lastIndex] = last.copy(end = maxOf(last.end, at(clip.toSec)))
            else parts += TopicPart(at(clip.fromSec), at(clip.toSec))
            val heading = if (brief || chapter == null) "" else headingOf(chapter)
            val length = clip.toSec - clip.fromSec
            if (chapter != null && heading.isNotEmpty() && (said == null || length > saidFor)) {
                val share = length / maxOf(1.0, (chapter.toSec ?: 0.0) - (chapter.fromSec ?: 0.0))
                if (share >= MOSTLY || words.any { it in heading }) {
                    said = heading
                    saidFor = length
                }
            }
        }
        fun talk(parts: List<TopicPart>, said: String?) = TopicTalk(
            id, program.stationId, program.title, program.performer, program.imageUrl, program.startAt, program.endAt, program.timefreeAvailable, parts, said,
        )
        if (talkParts.isNotEmpty()) talks += talk(talkParts, said)
        if (newsParts.isNotEmpty()) news += talk(newsParts, null)
    }
    return Topic(raw.id.ifEmpty { title }, title, tidy(raw.description), withoutSimulcasts(talks), withoutSimulcasts(news))
}

/** 一样长、最多差一个字：有的台会把字写错（佐久間宣行 / 佐久間宜行）。 */
private fun alike(a: String, b: String): Boolean = a.length == b.length && a.indices.count { a[it] != b[it] } <= (if (a.length > 5) 1 else 0)

/** 从早到晚排好，去掉联播：几个台同一时刻放同一档，radiko 每个台各列一次。声音是同一段，只留第一个，不然连着听会放两遍。 */
private fun withoutSimulcasts(talks: List<TopicTalk>): List<TopicTalk> {
    val kept = mutableListOf<TopicTalk>()
    talks.sortedBy { it.parts[0].start }.forEach { talk ->
        val (start, end) = talk.parts[0]
        val title = showTitle(talk.title)
        val same = kept.any { other ->
            other.parts.any { part ->
                // 各台写的节目名可能不一样，但两段的头尾都只差几秒，就是同一段声音。
                (abs(start - part.start) < SAME_MS && abs(end - part.end) < SAME_MS) ||
                    (alike(showTitle(other.title), title) && minOf(end, part.end) - maxOf(start, part.start) > (end - start) / 2)
            }
        }
        if (!same) kept += talk
    }
    return kept
}

/** 和这一段重叠最多的章节。 */
private fun chapterFor(chapters: List<RawChapter>, clip: RawClip): RawChapter? =
    chapters.map { it to minOf(clip.toSec, it.toSec ?: 0.0) - maxOf(clip.fromSec, it.fromSec ?: 0.0) }.filter { it.second > 0 }.maxByOrNull { it.second }?.first

private val GUEST_PREFIX = Regex("^ゲスト[\\s\\u3000]*[:：][\\s\\u3000]*.+?[\\s\\u3000]*[-－–—][\\s\\u3000]*(?=[^\\s\\u3000])")

/** 章节的短标题；嘉宾章节去掉「ゲスト : 名字 -」，歌的章节没有可说的。 */
private fun headingOf(chapter: RawChapter): String =
    if (chapter.kind == ChapterKind.Music) "" else tidy(chapter.title.ifEmpty { chapter.titleLong }).replace(GUEST_PREFIX, "")

private val KEYWORD = Regex("[ァ-ヺー]{3,}|[一-鿿々]{2,}|[A-Za-z]{2,}")

/** 话题标题里能认出它的词：三个以上的片假名、两个以上的汉字、英文。 */
private fun keywords(title: String): List<String> = KEYWORD.findAll(title).map { it.value }.toList()
