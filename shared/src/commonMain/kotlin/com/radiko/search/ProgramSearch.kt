package com.radiko.search

import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsText
import io.ktor.client.statement.readRawBytes
import com.radiko.platform.PlatformPreferences
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.random.Random

/** radiko 节目搜索的一条结果。时间都是东京时间的 yyyyMMddHHmmss。 */
data class SearchHit(
    val stationId: String,
    val title: String,
    val performer: String,
    val startAt: String,
    val endAt: String,
    val status: Status,
    val imageUrl: String?,
    /** radiko 允许回听（ts_in_ng = 0）。 */
    val timefreeAvailable: Boolean,
) {
    enum class Status { Past, Now, Future }

    val key: String get() = "$stationId@$startAt"
}

/** 回听人气排行的一档（/v3/popular_program/timefree）。 */
data class PopularProgram(
    val stationId: String,
    val title: String,
    val performer: String,
    val startAt: String,
    val endAt: String,
    val imageUrl: String?,
)

/**
 * radiko 官方的节目搜索和回听人气排行（2026-11 实测：日本境外也能用）。
 * 搜索：api-next.annex-cf.radiko.jp/v1/programs/legacy/perl/program/search，按地区搜往前 7 天和之后一周的节目。
 */
class ProgramSearchRepository(
    private val httpClient: HttpClient,
    private val uid: String = Random.nextBytes(16).joinToString("") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') },
) {
    /**
     * 一个词的结果：正在浏览的地区取一页，再在全国取前两页（radiko 一页最多 40 条，全国搜索时联播的台把一页占满，
     * 跨区的节目要往后翻才有）。两边重复的在 [SearchResults.combine] 里合并。全国的第一页失败时整个算失败。
     */
    suspend fun searchWide(key: String, browsingAreaId: String?): List<SearchHit> = coroutineScope {
        val local = browsingAreaId?.let { area -> async { runCatching { search(key, area, page = 0) }.getOrDefault(emptyList()) } }
        val second = async { runCatching { search(key, null, page = 1) }.getOrDefault(emptyList()) }
        val first = search(key, null, page = 0)
        local?.await().orEmpty() + first + second.await()
    }

    suspend fun search(key: String, areaId: String?, filter: String = "", page: Int = 0): List<SearchHit> {
        val text = httpClient.get("https://api-next.annex-cf.radiko.jp/v1/programs/legacy/perl/program/search") {
            parameter("key", key)
            parameter("filter", filter)
            parameter("start_day", "")
            parameter("end_day", "")
            parameter("area_id", areaId.orEmpty())
            parameter("region_id", "")
            parameter("cur_area_id", areaId.orEmpty())
            parameter("uid", uid)
            parameter("row_limit", 40)
            parameter("page_idx", page)
            parameter("app_id", "pc")
            parameter("action_id", 0)
            header("Origin", "https://radiko.jp")
            header("Referer", "https://radiko.jp/")
        }.bodyAsText()
        return parseSearchHits(text)
    }

    /**
     * radiko.jp 的这个接口不管请求头都回 gzip；桌面的 CIO 引擎不会自动解压，所以自己判断一下。
     * 取到的前 12 档存在本机（[cachedPopular]），下次打开搜索页时先显示上次的，不用等网络。
     */
    suspend fun popular(areaId: String): List<PopularProgram> {
        val bytes = httpClient.get("https://radiko.jp/v3/popular_program/timefree/$areaId.json").readRawBytes()
        val list = parsePopular(gunzipIfNeeded(bytes).decodeToString())
        if (list.isNotEmpty()) {
            runCatching { PlatformPreferences.putString(POPULAR_CACHE_PREFIX + areaId, encodePopularCache(list.take(12))) }
        }
        return list
    }

    /** 上次取到的「大家在回听」（没有时为空）。 */
    fun cachedPopular(areaId: String): List<PopularProgram> =
        runCatching { decodePopularCache(PlatformPreferences.getString(POPULAR_CACHE_PREFIX + areaId, "")) }.getOrDefault(emptyList())

    private companion object {
        const val POPULAR_CACHE_PREFIX = "search.popular.v1."
    }
}

private fun encodePopularCache(list: List<PopularProgram>): String = buildJsonArray {
    list.forEach { program ->
        add(
            buildJsonObject {
                put("s", program.stationId)
                put("t", program.title)
                put("p", program.performer)
                put("f", program.startAt)
                put("e", program.endAt)
                program.imageUrl?.let { put("i", it) }
            },
        )
    }
}.toString()

private fun decodePopularCache(text: String): List<PopularProgram> {
    if (text.isBlank()) return emptyList()
    return Json.parseToJsonElement(text).jsonArray.mapNotNull { element ->
        val item = element as? JsonObject ?: return@mapNotNull null
        fun str(name: String) = item[name]?.jsonPrimitive?.contentOrNull
        PopularProgram(str("s") ?: return@mapNotNull null, str("t").orEmpty(), str("p").orEmpty(), str("f") ?: return@mapNotNull null, str("e").orEmpty(), str("i"))
    }
}

internal fun parseSearchHits(text: String): List<SearchHit> {
    val root = runCatching { Json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return emptyList()
    val data = root["data"] as? JsonArray ?: return emptyList()
    return data.mapNotNull { element ->
        val item = element as? JsonObject ?: return@mapNotNull null
        fun str(name: String) = item[name]?.jsonPrimitive?.contentOrNull
        val start = str("start_time")?.let(::compactFromSpaced) ?: return@mapNotNull null
        val end = str("end_time")?.let(::compactFromSpaced) ?: return@mapNotNull null
        SearchHit(
            stationId = str("station_id") ?: return@mapNotNull null,
            title = str("title").orEmpty().trim(),
            performer = str("performer").orEmpty().trim(),
            startAt = start,
            endAt = end,
            status = when (str("status")) {
                "now" -> SearchHit.Status.Now
                "future" -> SearchHit.Status.Future
                else -> SearchHit.Status.Past
            },
            imageUrl = str("img")?.takeIf { it.isNotBlank() },
            timefreeAvailable = (item["ts_in_ng"]?.jsonPrimitive?.intOrNull ?: 0) == 0,
        )
    }
}

internal fun parsePopular(text: String): List<PopularProgram> {
    val root = runCatching { Json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return emptyList()
    val seen = mutableSetOf<String>()
    return listOf("popular_program_card", "popular_program_list_inside").flatMap { name ->
        (root[name] as? JsonArray)?.mapNotNull { element ->
            val item = element as? JsonObject ?: return@mapNotNull null
            fun str(field: String) = item[field]?.jsonPrimitive?.contentOrNull
            val stationId = str("station_id") ?: return@mapNotNull null
            val ft = str("ft") ?: return@mapNotNull null
            if (!seen.add("$stationId@$ft")) return@mapNotNull null
            PopularProgram(stationId, str("title").orEmpty().trim(), str("pfm").orEmpty().trim(), ft, str("to").orEmpty(), str("img"))
        }.orEmpty()
    }
}

/** 「2026-11-25 03:00:00」→「20261125030000」。 */
private fun compactFromSpaced(value: String): String? {
    val digits = value.filter { it.isDigit() }
    return digits.takeIf { it.length == 14 }
}

internal expect fun gunzipIfNeeded(bytes: ByteArray): ByteArray

/**
 * 搜索结果里的一档节目；几个台同时播的同一档（网络联播）合在一起。
 * 同一个节目在别的日子、时间的播出（同一段里）收在 [otherAirings]：界面上只占一行，「还有 N 次播出」点开。
 */
data class SearchGroup(
    val hit: SearchHit,
    /** 同时在播的其他台。 */
    val alsoOn: List<String> = emptyList(),
    /** 同一个节目的其他几次播出（按这一段的顺序：将播出由近到远，回听由新到旧）。 */
    val otherAirings: List<SearchGroup> = emptyList(),
)

/** 拿 [SearchPlan] 的几个词搜回来的结果，整理成界面上的几段。 */
data class SearchOutcome(
    /** 换过写法时，界面上写「按 [understood] 搜索」；没换时为 null。 */
    val understood: String?,
    /** 简称 / 通称命中的那档节目（最佳匹配）。 */
    val best: SearchGroup?,
    val now: List<SearchGroup>,
    val upcoming: List<SearchGroup>,
    val past: List<SearchGroup>,
    /** 只在节目介绍里提到的（多半是播了这个人的歌）：界面上折成一行。 */
    val mentions: List<SearchGroup>,
) {
    val isEmpty: Boolean get() = best == null && now.isEmpty() && upcoming.isEmpty() && past.isEmpty() && mentions.isEmpty()
}

object SearchResults {
    /** 原文自己在节目名、主持人里命中这么多档时，就不再用换写的结果（免得把结果放宽）。 */
    const val ENOUGH_DIRECT_HITS = 3

    /** 按读音搜到时认名字用的：太常见的词不能当「名字」。 */
    private val GENERIC = setOf("ラジオ", "ニュース", "スペシャル", "ミュージック", "music", "radio", "news")

    fun combine(plan: SearchPlan, resultsByKey: Map<String, List<SearchHit>>, preferredStations: Set<String> = emptySet()): SearchOutcome {
        fun hitsFor(key: String) = resultsByKey[key].orEmpty()
        fun literal(key: String) = hitsFor(key).any { matches(it, key) }
        val originalDirect = hitsFor(plan.original).count { matches(it, plan.original) }
        val useRewrites = originalDirect < ENOUGH_DIRECT_HITS
        // 按字面搜的词（原文、简称、常用词、简繁换写、外来语）自己有命中时，按读音换写的词（罗马字、韩文、假名互换）就不用了：
        // 它们只是什么都没对上时的后备，不然「ANN」会被「アン」带出一堆不相干的节目。
        val textKeys = (if (useRewrites) plan.keys else listOf(plan.original) + listOfNotNull(plan.aliasKey)).filter { it !in plan.readingKeys }
        val textDirect = textKeys.any { key -> hitsFor(key).any { hit -> textKeys.any { matches(hit, it) } } }
        val usedKeys = if (!useRewrites || textDirect) textKeys else plan.keys

        val merged = LinkedHashMap<String, SearchHit>()
        usedKeys.forEach { key -> hitsFor(key).forEach { merged.putIfAbsent(it.key, it) } }

        // 没有一个词按字面对上：radiko 是按读音（或者介绍里的字）搜到的。先认出「实际是谁」：
        // 换写出来的假名本身就在节目名里时就是它（sakanaction → サカナクション）；否则看前几条里反复出现的主持人或名字
        // （かどまつ → 角松敏生、やましたたつろう → 山下達郎）。
        val surface = if (useRewrites && !textDirect) {
            plan.readingKeys.firstOrNull(::literal)
                ?: usedKeys.filter { hitsFor(it).isNotEmpty() && !literal(it) }.firstNotNullOfOrNull { recognizeName(hitsFor(it)) }
        } else {
            null
        }
        // 认不出是谁时宁可全部列出来，也不把结果都折进「只在介绍里提到」。
        val showAll = useRewrites && !textDirect && surface == null
        val directKeys = textKeys + listOfNotNull(surface)
        val (direct, mentions) = merged.values.partition { hit -> showAll || directKeys.any { matches(hit, it) } }

        // 「按 … 搜索」：认出来的名字，或者第一个自己有命中的换写（简称不算，它有「最佳匹配」卡片说明）。
        val understood = when {
            surface != null -> surface
            !useRewrites -> null
            else -> plan.keys.drop(1).firstOrNull { key -> key != plan.aliasKey && key !in plan.readingKeys && literal(key) }
        }?.takeIf { it != plan.original }

        val groups = group(direct, preferredStations)
        val best = plan.aliasKey?.let { alias ->
            groups.filter { group -> QueryUnderstanding.words(alias).all { it in QueryUnderstanding.fold(group.hit.title) } }
                .minByOrNull { if (it.hit.status == SearchHit.Status.Past) 1 else 0 }
        }
        // 排序用的词：认出来的名字、换写、原文。节目名打头就是它的排最前，其次节目名里有它的，最后是只有主持人对上的。
        val rankKeys = listOfNotNull(understood, surface) + textKeys
        fun rank(group: SearchGroup) = titleRank(group.hit.title, rankKeys)
        return SearchOutcome(
            understood = understood,
            best = best,
            now = collapse(groups.filter { it.hit.status == SearchHit.Status.Now }).sortedBy(::rank),
            upcoming = collapse(groups.filter { it.hit.status == SearchHit.Status.Future }.sortedBy { it.hit.startAt }).sortedBy(::rank),
            past = collapse(
                groups.filter { it.hit.status == SearchHit.Status.Past }.sortedByDescending { it.hit.startAt },
                preferReplayable = true,
            ).sortedBy(::rank),
            mentions = collapse(group(mentions, preferredStations).sortedByDescending { it.hit.startAt }),
        )
    }

    /**
     * 同一个节目（[seriesKey] 一样）的几次播出合成一行：第一次出现的那次当代表，其余的收进 [SearchGroup.otherAirings]。
     * [preferReplayable]：回听那一段优先拿还能回听的那次当代表（最新的一次正好不能回听时，不让整行显示「不能回听」）。
     */
    internal fun collapse(groups: List<SearchGroup>, preferReplayable: Boolean = false): List<SearchGroup> {
        val bySeries = LinkedHashMap<String, MutableList<SearchGroup>>()
        groups.forEach { bySeries.getOrPut(seriesKey(it.hit.title)) { mutableListOf() } += it }
        return bySeries.values.map { airings ->
            val lead = (if (preferReplayable) airings.firstOrNull { it.hit.timefreeAvailable } else null) ?: airings.first()
            lead.copy(otherAirings = airings.filter { it !== lead })
        }
    }

    /**
     * 认「同一个节目」用的名字：折叠后去掉结尾的分期标记——括号里的（(1)、【再】）、「-KOREAN-」、Hour.2、#5、第3回、
     * 「22時～23時」「13時台」。去完太短（不到两个字）就用原来的名字。
     */
    fun seriesKey(title: String): String {
        val full = QueryUnderstanding.fold(title)
        var key = full
        while (true) {
            val next = key.replace(TRAILING_PART, "")
            if (next == key) break
            key = next
        }
        return if (key.length >= 2) key else full
    }

    private val TRAILING_PART = Regex(
        "(\\([^()]*\\)|【[^【】]*】|\\[[^\\[\\]]*]|<[^<>]*>|〈[^〈〉]*〉|-[^-]*-|hour\\.?\\d+|part\\.?\\d+|vol\\.?\\d+|ep\\.?\\d+|#\\d+|第\\d+回|\\d+時[〜~-]\\d+時|\\d+時台)$",
    )

    /** 0：节目名打头就是这个词；1：节目名里有；2：只有主持人对上。 */
    internal fun titleRank(title: String, keys: List<String>): Int {
        val folded = QueryUnderstanding.fold(title)
        val wordLists = keys.map(QueryUnderstanding::words).filter { it.isNotEmpty() }
        return when {
            wordLists.any { folded.startsWith(it.joinToString("")) || folded.startsWith(it.first()) } -> 0
            wordLists.any { words -> words.all { it in folded } } -> 1
            else -> 2
        }
    }

    /** 节目名 + 主持人里按字面对得上这个词：几个词（radiko 把空格当「而且」）都要在，不看「・」和大小写。 */
    private fun matches(hit: SearchHit, key: String): Boolean {
        val words = QueryUnderstanding.words(key)
        if (words.isEmpty()) return false
        val text = QueryUnderstanding.fold(hit.title + " " + hit.performer)
        return words.all { it in text }
    }

    /**
     * 按读音搜到的几条结果「实际是谁」。按不同的节目算（同一档在几个台、几天播出只算一次，
     * 不然 NHK 全国各台都播的那一档会让它的主持人看起来像答案）：
     * 1. 前 5 档里的主持人名字，在至少两档的节目名或主持人里出现过的（出现最多的那个）；
     * 2. 否则最靠前的两档共有的最长一段：要么有汉字，要么至少 3 个字，而且不是太常见的词。
     * 只有一档时不猜（结果照样直接列出来）。
     */
    internal fun recognizeName(allHits: List<SearchHit>): String? {
        val hits = allHits.distinctBy { QueryUnderstanding.fold(it.title) }
        val top = hits.take(5)
        val texts = top.map { QueryUnderstanding.fold(it.title + " " + it.performer) }
        top.flatMap { performerNames(it.performer) }.distinct()
            .map { name -> name to texts.count { QueryUnderstanding.fold(name) in it } }
            .filter { it.second >= 2 }
            .maxByOrNull { it.second }
            ?.let { return it.first }
        if (hits.size < 2) return null
        val a = hits[0].title + " " + hits[0].performer
        val b = hits[1].title + " " + hits[1].performer
        var best = ""
        for (i in a.indices) {
            for (j in i + best.length + 1..a.length) {
                val piece = a.substring(i, j)
                if (piece.isBlank() || !b.contains(piece)) break
                if (piece.length > best.length) best = piece
            }
        }
        val name = best.trim().trim('・', '　', '/', '／', '(', ')', '（', '）', '!', '！')
        val hasKanji = name.any { it in '一'..'鿿' }
        return name.takeIf { (hasKanji && it.length >= 2) || it.length >= 3 }?.takeIf { it.lowercase() !in GENERIC }
    }

    /** 主持人一栏拆成一个个名字（「山下達郎 / 竹内まりや」「福永博之、内田まさみ」），去掉括号里的说明。 */
    private fun performerNames(performer: String): List<String> =
        performer.split('/', '／', '、', ',', '，', ';', '；')
            .map { it.replace(Regex("[（(][^）)]*[）)]"), "").trim() }
            .filter { it.length >= 2 && it.lowercase() !in GENERIC }

    /** 同一时间、同一个主持人（或者节目名互相包含）的几条合成一档，优先显示正在浏览的地区里的台。 */
    internal fun group(hits: List<SearchHit>, preferredStations: Set<String>): List<SearchGroup> {
        val groups = mutableListOf<MutableList<SearchHit>>()
        for (hit in hits) {
            val same = groups.firstOrNull { list ->
                val first = list.first()
                first.startAt == hit.startAt && first.endAt == hit.endAt && (
                    (first.performer.isNotBlank() && QueryUnderstanding.fold(first.performer) == QueryUnderstanding.fold(hit.performer)) ||
                        QueryUnderstanding.fold(first.title).let { t -> val h = QueryUnderstanding.fold(hit.title); t.contains(h) || h.contains(t) }
                    )
            }
            if (same != null) same += hit else groups += mutableListOf(hit)
        }
        return groups.map { list ->
            val lead = list.firstOrNull { it.stationId in preferredStations } ?: list.first()
            SearchGroup(lead, list.filter { it !== lead }.map { it.stationId })
        }
    }
}
