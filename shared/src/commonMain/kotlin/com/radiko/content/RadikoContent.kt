package com.radiko.content

import com.radiko.program.parseTokyoCompactTimestamp
import com.radiko.program.tokyoCompactTimestamp
import com.radiko.search.PopularProgram
import com.radiko.text.nfkc
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.encodeURLPathPart
import io.ktor.http.isSuccess
import kotlin.concurrent.Volatile
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.datetime.Clock
import kotlinx.datetime.Instant
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/*
 * radiko 官方的节目内容接口：AI 章节、看点、逐字稿、人物照片。不用登录，直接问 radiko。
 * 12-23 抽查：民放节目播完后几小时内基本都有，NHK 没有。接口没有公开承诺，哪天取不到就当没有章节，别的功能照旧。
 * 和 Web 端 chapters/radikoContent.ts 是同一套规则，改一边要一起改。
 */

internal const val CONTENT_BASE = "https://api-next.annex-cf.radiko.jp/v1"
internal const val PEOPLE_BASE = "https://actor-and-article-next.annex-cf.radiko.jp/v1"

enum class ChapterKind { Talk, Guest, Feature, News, Traffic, Music, Other }

class ChapterSong(val title: String, val artist: String, val imageUrl: String?)

/** 节目里的一段。时刻是绝对的（毫秒）：接口给的是离节目开头多少秒。 */
data class Chapter(
    val id: String,
    val start: Long,
    val end: Long,
    val kind: ChapterKind,
    /** 日文标题；嘉宾章节去掉了前面的「ゲスト : 名字 -」。 */
    val title: String,
    /** 日文摘要，可能是空的。 */
    val summary: String = "",
    /** 嘉宾章节里的名字。 */
    val guest: String? = null,
    val guestImageUrl: String? = null,
    val song: ChapterSong? = null,
    /** radiko 挑出来的看点。 */
    val highlight: Boolean = false,
) {
    /** 新闻、路况：标题每次都一样，用界面自己的说法，也不用翻译。 */
    val isBrief: Boolean get() = kind == ChapterKind.News || kind == ChapterKind.Traffic
}

/** 逐字稿的一小段，时刻也是绝对的（毫秒）。 */
internal data class TranscriptChunk(val start: Double, val end: Double, val text: String)

/** radiko 登记的一次播出。 */
data class ProgramRecord(
    val id: String,
    val hasChapter: Boolean,
    val actorIds: List<String>,
    /** 这一期的介绍（HTML）。有的台都写在 description 里，有的分成两处，合起来才全。 */
    val summary: String,
    val description: String,
    val performer: String,
    val url: String?,
    /** 哪档节目（同一档每一期都一样）。 */
    val seasonId: String?,
    /** 音乐节目：节目主页列最近放过的歌。 */
    val music: Boolean,
)

/** 一档节目（不分哪一期）：radiko 网站上「放送回一覧」那一页的资料。 */
data class Season(val name: String, val website: String?, val xAccount: String?, val summary: String)

/** 名字比较：去掉空白、统一全角半角。 */
internal fun nameKey(value: String): String = value.nfkc().filterNot { it.isWhitespace() }.lowercase()

class RadikoContentRepository(
    private val http: HttpClient,
    private val clock: Clock = Clock.System,
) {
    /** 取到一半时页面关了也接着取完：结果记着，下次直接用。 */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private class Entry<T>(val request: Deferred<T>) {
        /** 过了这一刻就重新取；null 是一直留着（或者还在取）。 */
        @Volatile
        var expires: Instant? = null
    }

    /** 按键记住取过的结果，同一样东西同时只取一次；取失败的不记。[keepFor] 给出记多久，ZERO 是不记。 */
    private inner class Shelf<T>(private val keepFor: (T) -> Duration) {
        private val mutex = Mutex()

        @Volatile
        private var entries = emptyMap<String, Entry<T>>()

        suspend fun get(key: String, load: suspend () -> T): T {
            val entry = mutex.withLock {
                entries[key]?.takeIf { known -> known.expires?.let { clock.now() < it } ?: true }
                    ?: Entry(scope.async { load() }).also { entries = entries + (key to it) }
            }
            val value = try {
                entry.request.await()
            } catch (error: Exception) {
                if (entry.request.isCompleted) forget(key, entry)
                throw error
            }
            val keep = keepFor(value)
            if (keep == Duration.ZERO) forget(key, entry)
            else if (keep.isFinite() && entry.expires == null) entry.expires = clock.now() + keep
            return value
        }

        private suspend fun forget(key: String, entry: Entry<T>) = mutex.withLock { if (entries[key] === entry) entries = entries - key }

        /** 从别的接口顺带拿到的：手上还没有时记下来，省一个请求。 */
        suspend fun seed(key: String, value: T) = mutex.withLock {
            val known = entries[key]
            if (known != null && known.expires?.let { clock.now() < it } != false) return@withLock
            val keep = keepFor(value)
            entries = entries + (key to Entry(CompletableDeferred(value)).also { if (keep.isFinite()) it.expires = clock.now() + keep })
        }

        @OptIn(ExperimentalCoroutinesApi::class)
        fun peek(key: String): T? = entries[key]?.request?.takeIf { it.isCompleted && it.getCompletionExceptionOrNull() == null }?.getCompleted()
    }

    /** 章节还没生成的只留一会儿，过后再问；有章节的一直留着。 */
    private val records = Shelf<ProgramRecord?> { if (it?.hasChapter == true) Duration.INFINITE else PENDING }
    private val chapters = Shelf<List<Chapter>?> { if (it == null) Duration.ZERO else Duration.INFINITE }
    private val highlights = Shelf<List<Chapter>> { if (it.isEmpty()) Duration.ZERO else Duration.INFINITE }
    private val seasons = Shelf<Season?> { Duration.INFINITE }

    /** 某个台、某个时刻开始的那一次播出；没有登记、对不上时为 null，网络出错时抛出。 */
    suspend fun record(stationId: String, startAt: String): ProgramRecord? = records.get("$stationId@$startAt") {
        val program = getJson("$CONTENT_BASE/programs/stations/${stationId.encodeURLPathPart()}/at/$startAt", RawProgram.serializer())?.program
        // 按时刻查，给回来的可能是别的一档（节目表临时改过）：开始时间对不上就不用。
        val id = program?.id
        if (id == null || program.startAt == null || instantOf(program.startAt) != parseTokyoCompactTimestamp(startAt)) null else program.toRecord(id)
    }

    /** 已经取到的登记资料，打开节目主页时不用等。 */
    fun knownRecord(stationId: String, startAt: String): ProgramRecord? = records.peek("$stationId@$startAt")
    fun knownSeason(id: String): Season? = seasons.peek(id)
    fun knownHighlights(stationId: String, startAt: String): List<Chapter>? = highlights.peek("$stationId@$startAt")

    /** 一档节目的章节；还没生成、或者这个台没有时为 null。网络出错时抛出。 */
    suspend fun chapters(stationId: String, startAt: String): List<Chapter>? = chapters.get("$stationId@$startAt") {
        val start = parseTokyoCompactTimestamp(startAt)?.toEpochMilliseconds()
        val program = record(stationId, startAt)
        if (program == null || start == null || !program.hasChapter) return@get null
        val raw = getJson("$CONTENT_BASE/programs/${program.id}/chapters", RawChapters.serializer())?.chapters.orEmpty()
        val faces = if (raw.any { it.kind == ChapterKind.Guest }) faces(program.actorIds) else emptyMap()
        parseChapters(raw, start, faces).takeIf { it.isNotEmpty() }
    }

    /** 已经取到的章节，点开就有、不用等的时候用。 */
    fun knownChapters(stationId: String, startAt: String): List<Chapter>? = chapters.peek("$stationId@$startAt")

    /** 一期的看点：radiko 从章节里挑的三段。没有时为空。 */
    suspend fun highlights(stationId: String, startAt: String): List<Chapter> = highlights.get("$stationId@$startAt") {
        val start = parseTokyoCompactTimestamp(startAt)?.toEpochMilliseconds()
        val program = record(stationId, startAt)
        if (program == null || start == null || !program.hasChapter) return@get emptyList()
        parseChapters(getJson("$CONTENT_BASE/programs/${program.id}/chapters/highlights", RawHighlights.serializer())?.highlights.orEmpty(), start, emptyMap())
    }

    /** 飙升榜：正在升的 15 档，全国一份。每一档的登记资料也一起来了，记下来给看点、节目主页用。 */
    internal suspend fun trend(): List<PopularProgram> = getJson("$CONTENT_BASE/programs/trend/list", RawTrend.serializer())?.programs.orEmpty().mapNotNull { airing(it) }

    /** 接口里的一次播出：登记资料记下来给节目主页用。 */
    internal suspend fun airing(program: RawRecord): PopularProgram? {
        val start = program.startAt?.let(::instantOf)?.let(::tokyoCompactTimestamp)
        val end = instantOf(program.endAt)?.let(::tokyoCompactTimestamp)
        if (program.stationId.isEmpty() || program.title.isEmpty() || start == null || end == null) return null
        program.id?.let { records.seed("${program.stationId}@$start", program.toRecord(it)) }
        return PopularProgram(program.stationId, program.title.replace(BLANKS, " ").trim(), program.performer.replace(BLANKS, " ").trim(), start, end, program.imageUrl.ifEmpty { null })
    }

    suspend fun season(id: String): Season? = seasons.get(id) {
        getJson("$CONTENT_BASE/r_seasons/${id.encodeURLPathPart()}", RawSeason.serializer())?.rSeason?.let { season ->
            Season(
                name = season.rSeasonName.replace(BLANKS, " ").trim(),
                website = season.url.takeIf { it.startsWith("http://") || it.startsWith("https://") },
                xAccount = season.twitterAccountId.trim().removePrefix("@").takeIf { X_ACCOUNT.matches(it) },
                summary = season.summary.trim(),
            )
        }
    }

    /** 一档节目的官方逐字稿；没有时为 null。只放在内存里，用完就丢，不存盘。 */
    internal suspend fun transcript(stationId: String, startAt: String): List<TranscriptChunk>? {
        val start = parseTokyoCompactTimestamp(startAt)?.toEpochMilliseconds() ?: return null
        val program = record(stationId, startAt) ?: return null
        return getJson("$CONTENT_BASE/programs/${program.id}/transcription", RawTranscript.serializer())?.chunks.orEmpty()
            .filter { it.toSeconds > it.fromSeconds && it.text.isNotBlank() }
            .map { TranscriptChunk(start + it.fromSeconds * 1000, start + it.toSeconds * 1000, it.text.trim()) }
            .sortedBy { it.start }
            .takeIf { it.isNotEmpty() }
    }

    /** 出演者的照片，嘉宾章节旁边用。取不到就不显示。 */
    private suspend fun faces(actorIds: List<String>): Map<String, String> = coroutineScope {
        actorIds.take(12).map { id ->
            async {
                val actor = try {
                    getJson("$PEOPLE_BASE/actors/${id.encodeURLPathPart()}", RawActorAnswer.serializer())?.actor
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    null
                }
                val image = actor?.images?.let { images -> images.firstOrNull { it.sizeType == "s" } ?: images.firstOrNull { it.sizeType == "m" } ?: images.firstOrNull() }
                if (actor == null || actor.name.isEmpty() || image == null || image.url.isEmpty()) null else nameKey(actor.name) to image.url
            }
        }.awaitAll().filterNotNull().toMap()
    }

    /** 没有章节 / 逐字稿的节目回 404，不是出错：返回 null。 */
    internal suspend fun <T> getJson(url: String, format: DeserializationStrategy<T>): T? {
        // 超时要当成普通的出错：TimeoutCancellationException 会被等结果的那边当成自己被取消了。
        val answer = withTimeoutOrNull(TIMEOUT) {
            val response = http.get(url)
            response.status.isSuccess() to response.bodyAsText()
        } ?: error("radiko 没有回应：$url")
        return if (answer.first) json.decodeFromString(format, answer.second) else null
    }

    private companion object {
        val TIMEOUT = 10.seconds
        val PENDING = 5.minutes
        val X_ACCOUNT = Regex("^\\w{1,15}$")
        val BLANKS = Regex("[\\s\\u3000\\u00a0]+")
        val json = Json {
            ignoreUnknownKeys = true
            coerceInputValues = true
        }
    }
}

// ───────────── 接口原样 ─────────────

@Serializable
private class RawProgram(val program: RawRecord? = null)

@Serializable
internal class RawRecord(
    val id: String? = null,
    val startAt: String? = null,
    val hasChapter: Boolean = false,
    val actorIds: List<String> = emptyList(),
    val summary: String = "",
    val description: String = "",
    val performer: String = "",
    val url: String = "",
    val rSeasonId: String = "",
    val genre: RawGenre? = null,
    // 飙升榜里才用得到的几样。
    val stationId: String = "",
    val title: String = "",
    val endAt: String = "",
    val imageUrl: String = "",
    val blackout: RawBlackout? = null,
) {
    fun toRecord(id: String) = ProgramRecord(
        id = id,
        hasChapter = hasChapter,
        actorIds = actorIds,
        summary = summary,
        description = description,
        performer = performer,
        url = url.ifEmpty { null },
        seasonId = rSeasonId.ifEmpty { null },
        music = genre?.program?.name == "音楽",
    )
}

/** tsInNg 不是 0 的不能回听。 */
@Serializable
internal class RawBlackout(val tsInNg: Int = 0)

@Serializable
internal class RawRecordAnswer(val program: RawRecord? = null)

@Serializable
internal class RawRecordList(val programs: List<RawRecord> = emptyList())

@Serializable
private class RawTrend(val programs: List<RawRecord> = emptyList())

@Serializable
internal class RawGenre(val program: RawName? = null)

@Serializable
internal class RawName(val name: String = "")

@Serializable
private class RawChapters(val chapters: List<RawChapter> = emptyList())

@Serializable
private class RawHighlights(val highlights: List<RawChapter> = emptyList())

@Serializable
internal class RawChapter(
    val id: String? = null,
    /** 看点接口里叫这个名字。 */
    val chapterId: String? = null,
    val fromSec: Double? = null,
    val toSec: Double? = null,
    val chapterType: String = "",
    val title: String = "",
    val titleLong: String = "",
    val summaryLong: String = "",
    val isMusic: Boolean = false,
    val musicTitle: String = "",
    val musicArtist: String = "",
    val musicImageUrl: String = "",
    val isHighlighted: Boolean = false,
) {
    val kind: ChapterKind
        get() = if (isMusic) ChapterKind.Music else when (chapterType.replace(TYPE_PREFIX, "")) {
            "MUSIC" -> ChapterKind.Music
            "GUEST" -> ChapterKind.Guest
            "FEATURE" -> ChapterKind.Feature
            "NEWS_WEATHER" -> ChapterKind.News
            "TRAFFIC_INFORMATION" -> ChapterKind.Traffic
            "TALK" -> ChapterKind.Talk
            else -> ChapterKind.Other
        }
}

private val TYPE_PREFIX = Regex("^(?:PROGRAM|PODCAST)_CHAPTER_TYPE_")

@Serializable
private class RawTranscript(val chunks: List<RawChunk> = emptyList())

/** 第一段从 0 秒开始时，接口可能不写 fromSeconds。 */
@Serializable
private class RawChunk(val fromSeconds: Double = 0.0, val toSeconds: Double = 0.0, val text: String = "")

@Serializable
private class RawSeason(val rSeason: RawSeasonBody? = null)

@Serializable
private class RawSeasonBody(val rSeasonName: String = "", val url: String = "", val twitterAccountId: String = "", val summary: String = "")

@Serializable
private class RawActorAnswer(val actor: RawActor? = null)

@Serializable
private class RawActor(val name: String = "", val images: List<RawImage> = emptyList())

@Serializable
private class RawImage(val url: String = "", val sizeType: String = "")

private fun instantOf(value: String): Instant? = runCatching { Instant.parse(value) }.getOrNull()

/** 「ゲスト : 竹内まりや - 今年の仕事と手紙の話」 */
private val GUEST_TITLE = Regex("^ゲスト\\s*[:：]\\s*(.+?)\\s*[-－–—]\\s*(.+)$")

internal fun parseChapters(raw: List<RawChapter>, programStart: Long, faces: Map<String, String>): List<Chapter> = raw.mapNotNull { item ->
    val from = item.fromSec ?: return@mapNotNull null
    val to = item.toSec ?: return@mapNotNull null
    if (to <= from) return@mapNotNull null
    val kind = item.kind
    val full = item.titleLong.ifEmpty { item.title }.trim()
    val match = if (kind == ChapterKind.Guest) GUEST_TITLE.find(full) else null
    val guest = match?.groupValues?.get(1)
    val title = match?.groupValues?.get(2) ?: full
    if (title.isEmpty() && kind != ChapterKind.Music) return@mapNotNull null
    Chapter(
        id = item.id ?: item.chapterId ?: "$from",
        start = programStart + (from * 1000).toLong(),
        end = programStart + (to * 1000).toLong(),
        kind = kind,
        title = title,
        summary = item.summaryLong.trim(),
        guest = guest,
        guestImageUrl = guest?.let { faces[nameKey(it)] },
        song = if (kind == ChapterKind.Music && item.musicTitle.isNotEmpty()) ChapterSong(item.musicTitle, item.musicArtist, item.musicImageUrl.ifEmpty { null }) else null,
        highlight = item.isHighlighted,
    )
}.sortedBy { it.start }
