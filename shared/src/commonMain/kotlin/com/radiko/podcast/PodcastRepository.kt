package com.radiko.podcast

import com.radiko.content.CONTENT_BASE
import com.radiko.content.Chapter
import com.radiko.content.ChapterKind
import com.radiko.content.RadikoContentRepository
import com.radiko.content.RawChapter
import com.radiko.content.TranscriptChunk
import com.radiko.content.parseChapters
import com.radiko.program.tokyoCompactTimestamp
import com.radiko.search.QueryUnderstanding
import com.radiko.text.nfkc
import io.ktor.http.encodeURLParameter
import io.ktor.http.encodeURLPathPart
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.datetime.Clock
import kotlinx.datetime.Instant
import kotlinx.serialization.Serializable

/*
 * radiko 播客的接口（12-24 量过）：不用登录，直接问 radiko。
 * 「一个频道有哪些集」只公开最新的 10 集，更早的用单集搜索翻出来（PodcastArchive）。
 * 取过的放在内存里；逐字稿不存盘。和 Web 端 podcast/api.ts 是同一套规则，改一边要一起改。
 */

private const val BASE = "$CONTENT_BASE/podcasts"

/** 「最新」接口一次最多给这么多。 */
private const val NEWEST = 10

/** 过了这么久再打开，重新看一眼有没有新的。 */
private val NEWEST_FRESH = 10.minutes

/** 榜和分类半小时换一次；打开的时候才看，正看着时不动。 */
private val CHART_FRESH = 30.minutes
private const val CATEGORY_PAGE = 20
private const val FOUND = 8

/** 搬走了、只留一条告示的频道。 */
private const val MOVED = "チャンネル移行"

class PodcastRepository(
    private val content: RadikoContentRepository,
    private val clock: Clock = Clock.System,
    dispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    /** 取到一半时页面关了也接着取完：结果记着，下次直接用。 */
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)

    /** 记住取过的，同一样东西同时只取一次；没取到、出错的不记，下次再试。 */
    private inner class Remembered<T : Any>(private val load: suspend (String) -> T?) {
        val known = MutableStateFlow(emptyMap<String, T>())
        private val mutex = Mutex()
        private val running = HashMap<String, Deferred<T?>>()

        suspend fun get(key: String): T? {
            peek(key)?.let { return it }
            val request = mutex.withLock {
                running.getOrPut(key) {
                    scope.async {
                        try {
                            load(key)?.also { put(key, it) }
                        } finally {
                            mutex.withLock { running.remove(key) }
                        }
                    }
                }
            }
            return request.await()
        }

        fun peek(key: String): T? = known.value[key]
        fun put(key: String, value: T) = known.update { it + (key to value) }
        fun putAll(values: Map<String, T>) = known.update { it + values }
        fun forget(keys: Collection<String>) = known.update { it - keys.toSet() }
    }

    // ───────────── 频道、单集 ─────────────

    private val channels = Remembered { id -> json("$BASE/channels/${id.encodeURLPathPart()}", RawChannelAnswer.serializer())?.channel?.let(::parseChannel) }
    private val episodes = Remembered { id -> json("$BASE/episodes/${id.encodeURLPathPart()}", RawEpisodeAnswer.serializer())?.episode?.let(::parseEpisode) }

    suspend fun channel(id: String): Channel? = channels.get(id)
    fun knownChannel(id: String): Channel? = channels.peek(id)

    /** [fresh]：不用记着的，重新问一次（音频的地址换过、要看介绍时）；没有这一集了为 null。 */
    suspend fun episode(id: String, fresh: Boolean = false): Episode? {
        if (!fresh) return episodes.get(id)
        return json("$BASE/episodes/${id.encodeURLPathPart()}", RawEpisodeAnswer.serializer())?.episode?.let(::parseEpisode)?.also { episodes.put(id, it) }
    }

    /** 列表里带来的频道资料就是全的：记下来，点进去不用再问一次。 */
    private fun keepChannels(raw: List<RawChannel>): List<Channel> = raw.mapNotNull(::parseChannel).also { found -> channels.putAll(found.associateBy { it.id }) }
    private fun keepEpisodes(found: List<Episode>) = episodes.known.update { known -> found.associateBy { it.id } + known }

    private val _shelves = MutableStateFlow(emptyMap<String, List<Episode>>())

    /** 每个频道手上有的单集，新的在前面：先是最新的 10 集，取过全部的（PodcastArchive）就是全部。 */
    val shelves: StateFlow<Map<String, List<Episode>>> = _shelves.asStateFlow()
    private val askedAt = MutableStateFlow(emptyMap<String, Instant>())

    /** 并进手上的列表。返回并好的。 */
    internal fun addEpisodes(channelId: String, found: List<Episode>): List<Episode> {
        _shelves.update { shelves ->
            val byId = shelves[channelId].orEmpty().associateBy { it.id }.toMutableMap()
            // 已经有、还带着介绍的，不拿没带介绍的盖掉。
            for (episode in found) if (episode.id !in byId || episode.description != null) byId[episode.id] = episode
            shelves + (channelId to byId.values.sortedByDescending { it.publishedAt })
        }
        keepEpisodes(found)
        return _shelves.value.getValue(channelId)
    }

    private val newest = Remembered { channelId ->
        parseEpisodes(json("$BASE/channels/${channelId.encodeURLPathPart()}/latest_episodes?limit=$NEWEST", RawEpisodes.serializer())).takeIf { it.isNotEmpty() }
    }

    /** 最新的几集（取过全部的给全部）；没有的为 null。 */
    suspend fun episodes(channelId: String): List<Episode>? {
        val known = _shelves.value[channelId]
        val asked = askedAt.value[channelId]
        if (known != null && asked != null && clock.now() - asked < NEWEST_FRESH) return known
        val found = try {
            newest.get(channelId).also { newest.forget(listOf(channelId)) }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            // 只是想看看有没有新的，没看成：先用手上的。
            return known ?: throw error
        } ?: return known
        askedAt.update { it + (channelId to clock.now()) }
        return addEpisodes(channelId, found)
    }

    /** 最新的一集：只问这一集，不用整张列表。 */
    suspend fun latestEpisode(channelId: String): Episode? {
        val found = parseEpisodes(json("$BASE/channels/${channelId.encodeURLPathPart()}/latest_episodes", RawEpisodes.serializer())).sortedByDescending { it.publishedAt }
        keepEpisodes(found)
        return found.firstOrNull()
    }

    internal class EpisodePage(val episodes: List<Episode>, val next: String?)

    /** 单集搜索的一页，夹着别的频道。[cursor] 是上一页给的，第一页是空的；[EpisodePage.next] 为 null 时没有了。介绍很长、多半用不到，不留。 */
    internal suspend fun episodePage(keywords: String, cursor: String, limit: Int): EpisodePage? {
        val body = json("$BASE/episodes/search_with_keywords?keywords=${keywords.query()}&uid=&limit=$limit$cursor", RawEpisodes.serializer()) ?: return null
        val last = body.lastEpisodeId
        return EpisodePage(
            episodes = parseEpisodes(body).map { it.copy(description = null) },
            next = if (body.episodes.size < limit || last == null) null
            else "&lastScore=${scoreOf(body.lastScore?.content)}&lastLetterType=${body.lastLetterType}&lastTitle=${body.lastTitle.query()}&lastEpisodeId=${last.query()}",
        )
    }

    // ───────────── 章节、逐字稿 ─────────────

    private val chapterLists = Remembered { episodeId ->
        parseChapters(json("$BASE/episodes/${episodeId.encodeURLPathPart()}/chapters", RawEpisodeChapters.serializer())?.chapters.orEmpty(), 0, emptyMap()).takeIf { it.isNotEmpty() }
    }

    /** 列表里顺带来的看点（单集榜）：没点开之前先用着，不另外取章节。 */
    private val givenParts = MutableStateFlow(emptyMap<String, List<Chapter>>())

    /** 取到的章节，按单集。没有标题的一集用看点当标题，界面按它重画。时刻是从这一集开头算的毫秒。 */
    val chapters: StateFlow<Map<String, List<Chapter>>> = chapterLists.known.asStateFlow()
    suspend fun chapters(episodeId: String): List<Chapter>? = chapterLists.get(episodeId)
    fun knownParts(episodeId: String): List<Chapter>? = chapterLists.peek(episodeId) ?: givenParts.value[episodeId]

    /** 官方逐字稿；没有时为 null。时刻也是从开头算的毫秒。只放在内存里，用完就丢。 */
    internal suspend fun transcript(episodeId: String): List<TranscriptChunk>? =
        json("$BASE/episodes/${episodeId.encodeURLPathPart()}/transcription", RawScript.serializer())?.chunks.orEmpty()
            .filter { it.toSeconds > it.fromSeconds && it.text.isNotBlank() }
            .map { TranscriptChunk(it.fromSeconds * 1000, it.toSeconds * 1000, it.text.trim()) }
            .sortedBy { it.start }
            .takeIf { it.isNotEmpty() }

    // ───────────── 一档广播节目的播客 ─────────────

    private val seasons = Remembered { seasonId ->
        json("$BASE/channels?rSeasonId=${seasonId.query()}", RawChannels.serializer())?.let { body ->
            keepChannels(body.channels).filterNot { MOVED in it.title }.sortedByDescending { it.updatedAt ?: Instant.DISTANT_PAST }
        }
    }

    /** 一档广播节目（radiko 的节目编号）的播客，刚更新的在前面。没有的是空的，也记着，不重复问。 */
    suspend fun seasonChannels(seasonId: String): List<Channel>? = seasons.get(seasonId)
    fun knownSeasonChannels(seasonId: String): List<Channel>? = seasons.peek(seasonId)

    // ───────────── 榜单、分类、搜索 ─────────────

    private val channelCharts = Remembered { limit -> keepChannels(json("$BASE/channel_ranking?limit=$limit", RawChannels.serializer())?.channels.orEmpty()).takeIf { it.isNotEmpty() } }

    suspend fun channelChart(limit: Int): List<Channel>? = channelCharts.get(limit.toString())
    fun knownChannelChart(limit: Int): List<Channel>? = channelCharts.peek(limit.toString())

    /** 单集榜（20 集）：看点跟着一起来，展开时不用再取。 */
    private val episodeCharts = Remembered { _ ->
        val body = json("$BASE/episode_ranking_with_summary", RawEpisodeChart.serializer())
        val found = body?.episodesAndSummaries.orEmpty().mapNotNull { item -> item.episode?.let(::parseEpisode)?.let { it to item.summary?.chapters.orEmpty() } }
        keepEpisodes(found.map { it.first })
        givenParts.update { known ->
            known + found.associate { (episode, parts) ->
                episode.id to parseChapters(
                    parts.map { part ->
                        RawChapter(
                            id = "${episode.id}-${part.startSec.roundToInt()}",
                            fromSec = part.startSec,
                            toSec = part.endSec,
                            chapterType = if (GUEST_PART.containsMatchIn(part.summary)) "PODCAST_CHAPTER_TYPE_GUEST" else "PODCAST_CHAPTER_TYPE_TALK",
                            titleLong = part.summary,
                            isHighlighted = true,
                        )
                    },
                    0, emptyMap(),
                )
            }
        }
        found.map { it.first }.takeIf { it.isNotEmpty() }
    }

    suspend fun episodeChart(): List<Episode>? = episodeCharts.get(ALL)
    fun knownEpisodeChart(): List<Episode>? = episodeCharts.peek(ALL)

    /** 一类里的一页，刚更新的在前面。键是「分类|上一页最后一个的 id」。 */
    private val categoryPages = Remembered { key ->
        val (category, after) = key.split('|')
        val more = if (after.isEmpty()) "" else "&lastChannelId=${after.query()}"
        json("$BASE/channels?mainCategory=${category.query()}&limit=$CATEGORY_PAGE$more", RawChannels.serializer())?.let { body ->
            val found = keepChannels(body.channels)
            CategoryPage(found.filterNot { MOVED in it.title }, found.takeIf { it.size == CATEGORY_PAGE }?.last()?.id)
        }
    }

    suspend fun categoryPage(category: String, after: String): CategoryPage? = categoryPages.get("$category|$after")
    fun knownCategoryPage(category: String, after: String): CategoryPage? = categoryPages.peek("$category|$after")

    private var chartsAt = Instant.DISTANT_PAST

    /** 换过了为 true：翻到第几页要从头来。 */
    fun refreshCharts(): Boolean {
        if (clock.now() - chartsAt < CHART_FRESH) return false
        chartsAt = clock.now()
        channelCharts.known.value = emptyMap()
        episodeCharts.known.value = emptyMap()
        categoryPages.known.value = emptyMap()
        return true
    }

    /** 搜一个词：频道和单集各一个请求。radiko 会凑数，名字、介绍里都没有这个词的不要；名字里有的排在前面。 */
    private val searches = Remembered { key ->
        val words = key.split(SPACES).map(::folded).filter { it.isNotEmpty() }
        val query = "keywords=${key.query()}&uid=&limit=20"
        val found = scope.async { json("$BASE/channels/search_with_keywords?$query", RawChannels.serializer()) }
        val foundEpisodes = json("$BASE/episodes/search_with_keywords?$query", RawEpisodes.serializer())
        val foundChannels = found.await()
        if (foundChannels == null && foundEpisodes == null) return@Remembered null
        fun has(text: String) = folded(text).let { folded -> words.all { it in folded } }
        fun <T> ranked(items: List<T>, name: (T) -> String, about: (T) -> String): List<T> {
            val (named, others) = items.partition { has(name(it)) }
            return (named + others.filter { has("${name(it)} ${about(it)}") }).take(FOUND)
        }
        PodcastHits(
            channels = ranked(keepChannels(foundChannels?.channels.orEmpty()).filterNot { MOVED in it.title }, { "${it.title} ${it.stationName}" }, { it.description }),
            episodes = ranked(parseEpisodes(foundEpisodes), { it.rawTitle }, { it.description.orEmpty() }),
        )
    }

    suspend fun search(words: String): PodcastHits? = searches.get(words)
    fun knownSearch(words: String): PodcastHits? = searches.peek(words)

    /** 按人名搜，最多的一页（各 50 个），不筛：是主持、做客还是只提到，由 PodcastPeople 看。 */
    suspend fun searchNamed(name: String): Pair<List<Channel>, List<Episode>> {
        val query = "keywords=${name.query()}&uid=&limit=50"
        val found = scope.async { json("$BASE/channels/search_with_keywords?$query", RawChannels.serializer()) }
        val foundEpisodes = json("$BASE/episodes/search_with_keywords?$query", RawEpisodes.serializer())
        return keepChannels(found.await()?.channels.orEmpty()).filterNot { MOVED in it.title } to parseEpisodes(foundEpisodes).filterNot { MOVED in it.channelTitle }
    }

    private suspend fun <T> json(url: String, format: kotlinx.serialization.DeserializationStrategy<T>): T? = content.getJson(url, format)

    companion object {
        /** 频道榜先取这么多，点「全部」再取 100 个。 */
        const val CHART_FIRST = 20
        const val CHART_ALL = 100
        private const val ALL = "all"
        private val SPACES = Regex("[\\s\\u3000\\u00a0]+")
        private val GUEST_PART = Regex("^ゲスト[\\s\\u3000]*[:：]")

        /** 接口给的分数写成「1e+06」，原样放进网址里「+」会变成空格：写成 1000000。 */
        private fun scoreOf(value: String?): String {
            val score = value?.toDoubleOrNull() ?: return "0"
            return if (score == score.toLong().toDouble()) score.toLong().toString() else score.toString().query()
        }

        /** 网址里的一个值，和浏览器的 encodeURIComponent 一样把空格写成 %20。 */
        private fun String.query(): String = encodeURLParameter()

        /** 沢和澤、竜和龍、平假名和片假名都算一样，radiko 也是这么搜的。 */
        private fun folded(value: String): String = QueryUnderstanding.fold(QueryUnderstanding.toJapaneseHan(value.nfkc()))
    }
}

// ───────────── 接口原样 ─────────────

@Serializable
private class RawChannelAnswer(val channel: RawChannel? = null)

@Serializable
private class RawChannels(val channels: List<RawChannel> = emptyList())

@Serializable
private class RawChannel(
    val id: String = "",
    val workspaceId: String = "",
    val rSeasonIds: List<String> = emptyList(),
    val title: String = "",
    val description: String = "",
    val author: String = "",
    val stationName: String = "",
    val imageUrl: String = "",
    val largeThumbnailImageUrl: String = "",
    val thumbnailImageUrl: String = "",
    val episodeCount: String = "",
    val lastStartAt: String = "",
)

@Serializable
private class RawEpisodeAnswer(val episode: RawEpisode? = null)

@Serializable
private class RawEpisodes(
    val episodes: List<RawEpisode> = emptyList(),
    /** 接着往后翻时原样还回去，不当成数算。 */
    val lastScore: kotlinx.serialization.json.JsonPrimitive? = null,
    val lastLetterType: Int = 0,
    val lastTitle: String = "",
    val lastEpisodeId: String? = null,
)

@Serializable
private class RawEpisode(
    val id: String = "",
    val channelId: String = "",
    val title: String = "",
    val description: String? = null,
    val imageUrl: String = "",
    val thumbnailImageUrl: String = "",
    val audio: RawAudio = RawAudio(),
    val startAt: String = "",
    val hasTranscription: Boolean = false,
    val hasChapter: Boolean = false,
    val channelTitle: String = "",
    val channelStationName: String = "",
    val channelImageUrl: String = "",
    val channelLargeThumbnailImageUrl: String = "",
)

@Serializable
private class RawAudio(val url: String = "", val durationSec: String = "")

@Serializable
private class RawEpisodeChapters(val chapters: List<RawChapter> = emptyList())

@Serializable
private class RawScript(val chunks: List<RawLine> = emptyList())

/** 第一段从 0 秒开始时，接口可能不写 fromSeconds。 */
@Serializable
private class RawLine(val fromSeconds: Double = 0.0, val toSeconds: Double = 0.0, val text: String = "")

@Serializable
private class RawEpisodeChart(val episodesAndSummaries: List<RawRanked> = emptyList())

@Serializable
private class RawRanked(val episode: RawEpisode? = null, val summary: RawSummary? = null)

@Serializable
private class RawSummary(val chapters: List<RawPart> = emptyList())

@Serializable
private class RawPart(val startSec: Double = 0.0, val endSec: Double? = null, val summary: String = "")

private fun parseEpisodes(body: RawEpisodes?): List<Episode> = body?.episodes.orEmpty().mapNotNull(::parseEpisode)
private fun instantOf(value: String): Instant? = runCatching { Instant.parse(value) }.getOrNull()
private val BLANKS = Regex("[\\s\\u3000\\u00a0]+")

private fun parseEpisode(raw: RawEpisode): Episode? {
    val duration = raw.audio.durationSec.toDoubleOrNull()?.roundToInt() ?: 0
    val published = instantOf(raw.startAt)
    if (raw.id.isEmpty() || raw.channelId.isEmpty() || !raw.audio.url.startsWith("https://") || duration <= 0 || published == null) return null
    val publishedDay = tokyoCompactTimestamp(published).take(8)
    val title = episodeTitle(raw.title, raw.channelTitle, publishedDay)
    val cover = raw.channelLargeThumbnailImageUrl.ifEmpty { raw.channelImageUrl }.ifEmpty { null }
    return Episode(
        id = raw.id,
        channelId = raw.channelId,
        channelTitle = raw.channelTitle,
        stationName = raw.channelStationName,
        rawTitle = raw.title,
        title = title,
        imageUrl = raw.imageUrl.ifEmpty { raw.channelImageUrl }.ifEmpty { null } ?: cover,
        thumbUrl = raw.thumbnailImageUrl.ifEmpty { raw.imageUrl }.ifEmpty { null } ?: cover,
        description = raw.description,
        audioUrl = raw.audio.url,
        durationSec = duration,
        publishedAt = published.toEpochMilliseconds(),
        day = title.day ?: publishedDay,
        hasTranscript = raw.hasTranscription,
        hasChapters = raw.hasChapter,
    )
}

private fun parseChannel(raw: RawChannel): Channel? {
    if (raw.id.isEmpty()) return null
    return Channel(
        id = raw.id,
        title = raw.title.replace(BLANKS, " ").trim(),
        stationName = raw.stationName.ifEmpty { raw.author },
        imageUrl = raw.largeThumbnailImageUrl.ifEmpty { raw.imageUrl }.ifEmpty { null },
        thumbUrl = raw.thumbnailImageUrl.ifEmpty { raw.largeThumbnailImageUrl }.ifEmpty { raw.imageUrl }.ifEmpty { null },
        description = raw.description,
        episodeCount = raw.episodeCount.toIntOrNull() ?: 0,
        updatedAt = instantOf(raw.lastStartAt),
        stationId = raw.workspaceId,
        seasonIds = raw.rSeasonIds,
    )
}
