package com.radiko.people

import com.radiko.content.PEOPLE_BASE
import com.radiko.content.RadikoContentRepository
import com.radiko.content.nameKey
import com.radiko.search.ProgramSearchRepository
import com.radiko.search.QueryUnderstanding
import com.radiko.search.SearchHit
import com.radiko.search.SearchResults
import com.radiko.text.nfkc
import io.ktor.http.encodeURLParameter
import io.ktor.http.encodeURLPathPart
import kotlin.concurrent.Volatile
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.datetime.Clock
import kotlinx.datetime.Instant
import kotlinx.serialization.Serializable

/** 出演的人。[id] 是 radiko 的人物编号，人物库里没有的（只在主持人一栏里出现过）为 null。 */
data class Person(
    val id: String?,
    val name: String,
    /** 平假名读音。 */
    val kana: String = "",
    val imageUrl: String? = null,
    /** 日文简介，没有时为空。 */
    val description: String = "",
)

data class CastMember(val person: Person, val guest: Boolean)

/** 一次出演。[guestName]：主持的节目这一期请了谁。 */
data class Airing(val hit: SearchHit, val guestName: String?)

/** 一个人上的一档节目，前后一周的每一次播出（从早到晚）。 */
data class PersonShow(val key: String, val title: String, val stationId: String, val imageUrl: String?, val guest: Boolean, val airings: List<Airing>)

/**
 * 出演的人：资料来自 radiko 的人物接口，前后一周上了哪些节目来自节目搜索。不用登录，直接问 radiko；结果只留在内存里。
 * 接口没有公开承诺，取不到时出演、人物主页空着，别的功能照旧。和 Web 端 people/people.ts 是同一套规则，改一边要一起改。
 */
class PeopleRepository(
    private val content: RadikoContentRepository,
    private val search: ProgramSearchRepository,
    private val clock: Clock = Clock.System,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** 出错的不记，下次再问；确实没有的记着。 */
    private inner class Memo<T> {
        private val mutex = Mutex()
        private val entries = HashMap<String, Pair<Instant, Deferred<T>>>()

        suspend fun get(key: String, ttl: kotlin.time.Duration = kotlin.time.Duration.INFINITE, load: suspend () -> T): T {
            val request = mutex.withLock {
                entries[key]?.takeIf { clock.now() - it.first < ttl }?.second
                    ?: scope.async { load() }.also { entries[key] = clock.now() to it }
            }
            try {
                return request.await()
            } catch (error: Exception) {
                if (request.isCompleted) mutex.withLock { if (entries[key]?.second === request) entries.remove(key) }
                throw error
            }
        }
    }

    private val people = Memo<Person?>()
    private val byName = Memo<Person?>()
    private val searches = Memo<List<Person>>()
    private val casts = Memo<List<CastMember>>()
    private val found = Memo<List<SearchHit>>()

    /** 按名字找到过的人、取到过的出演者，再打开时不用等。 */
    @Volatile
    private var knownPeople = emptyMap<String, Person>()

    @Volatile
    private var knownCasts = emptyMap<String, List<CastMember>>()

    fun peekPerson(name: String): Person? = knownPeople[nameKey(name)]
    fun peekCast(stationId: String, startAt: String): List<CastMember>? = knownCasts["$stationId@$startAt"]

    private fun note(person: Person?): Person? {
        if (person != null && nameKey(person.name) !in knownPeople) knownPeople = knownPeople + (nameKey(person.name) to person)
        return person
    }

    private suspend fun person(id: String): Person? = people.get(id) {
        note(content.getJson("$PEOPLE_BASE/actors/${id.encodeURLPathPart()}", ActorAnswer.serializer())?.actor?.toPerson(id))
    }

    private suspend fun ask(name: String, limit: Int): List<RawPerson> =
        content.getJson("$PEOPLE_BASE/actors/search?actorName=${name.trim().encodeURLParameter()}&limit=$limit", ActorList.serializer())?.actors.orEmpty()

    /** 按名字找人：名字一字不差才算（空格、全角半角不计较），宁可没有也不认错。 */
    suspend fun findPerson(name: String): Person? = byName.get(nameKey(name)) {
        note(ask(name, 5).firstOrNull { nameKey(it.name) == nameKey(name) }?.toPerson(null))
    }

    /** 名字里带这几个字的人：姓、片假名读音、罗马字都行。一字不差的排最前，其次是有照片的。 */
    suspend fun searchPeople(query: String): List<Person> = searches.get(nameKey(query)) {
        val wanted = nameKey(query)
        // 接口先数够 limit 个再筛，写小了会漏。
        ask(query, 100).mapNotNull { note(it.toPerson(null)) }
            .sortedBy { if (nameKey(it.name) == wanted) 0 else if (it.imageUrl != null) 1 else 2 }
    }

    /** 一档节目出演的人（嘉宾排最后）。没有登记时为空。 */
    suspend fun cast(stationId: String, startAt: String, performer: String): List<CastMember> = casts.get("$stationId@$startAt") {
        val program = content.record(stationId, startAt) ?: return@get emptyList()
        val members = coroutineScope {
            program.actorIds.take(12).map { id ->
                async {
                    try {
                        person(id)
                    } catch (error: CancellationException) {
                        throw error
                    } catch (_: Exception) {
                        null
                    }
                }
            }.awaitAll()
        }
        // 从收藏点进来的，记着的出演者里可能没写嘉宾：再看这一次登记的。
        val guests = guestPart(performer).ifEmpty { guestPart(program.performer) }
        members.filterNotNull()
            .map { CastMember(it, guests.isNotEmpty() && includesName(guests, it.name)) }
            .sortedBy { it.guest }
            .also { knownCasts = knownCasts + ("$stationId@$startAt" to it) }
    }

    /**
     * 这个人前后一周上的节目：radiko 搜索的结果里，主持人一栏确实写着这个名字的（只在介绍里提到的不算）。
     * 一页最多 40 条，三四十个台联播的节目一次播出就占满一页：全国搜前两页，再单独搜东京、大阪（大台都在这两处），拼起来才不漏。
     */
    suspend fun shows(name: String, preferredStations: Set<String> = emptySet()): List<PersonShow> {
        val hits = found.get(nameKey(name), 30.minutes) {
            coroutineScope {
                listOf("JP13" to 0, "JP27" to 0, null to 0, null to 1).map { (area, page) -> async { search.search(name, area, page = page) } }.awaitAll()
            }.flatten().distinctBy { it.key }
        }
        return groupShows(hits, name, preferredStations)
    }
}

/** 主持人一栏里「ゲスト」之后的部分。 */
fun guestPart(performer: String): String = GUEST.find(performer.nfkc())?.groupValues?.get(1)?.trim().orEmpty()

/** 主持人一栏里「ゲスト」之前的部分。 */
fun hostPart(performer: String): String = performer.nfkc().replace(GUEST_TAIL, "").trim()

private val GUEST = Regex("(?:ゲスト|GUEST)\\s*[:：]?\\s*(.+)$", RegexOption.IGNORE_CASE)
private val GUEST_TAIL = Regex("[\\s、,/]*(?:ゲスト|GUEST)\\s*[:：]?\\s*.+$", RegexOption.IGNORE_CASE)
private val NOTE = Regex("\\([^()]*\\)")
private val NAME_BREAK = Regex("[/、,;・&\\n]|\\s{2,}")
private val WIDE_NOTE = Regex("[（(][^）)]*[）)]")

/** 主持人一栏里的一个个名字，括号里的所属、身份去掉。 */
private fun names(part: String): List<String> = splitNames(part).map(::nameKey)

/** 同上，保留原来的大小写和名字中间的空格（拿去人物库里问的时候用）。 */
internal fun splitNames(part: String): List<String> = part.nfkc().replace(NOTE, " ").split(NAME_BREAK).map { it.trim() }.filter { nameKey(it).length >= 2 }

/** 这一栏里有没有这个人：单独一项，或者和别的字写在一起、名字又够长（不容易撞）。 */
internal fun includesName(part: String, name: String): Boolean {
    val wanted = nameKey(name)
    return wanted in names(part) || nameKey(part.replace(WIDE_NOTE, "")) == wanted || (wanted.length >= 3 && wanted in nameKey(part))
}

private val PART_NUMBER = Regex("\\s*\\((?:\\d+|\\d+時台)\\)$")

/** 一档节目拆成几段登记的「(1)」「(11時台)」，合在一起时不写。 */
fun showTitle(title: String): String = QueryUnderstanding.clean(title).replace(PART_NUMBER, "")

private const val OPENERS = " \t\u3000「『(（<[【#▽▼~〜-"
private const val CLOSERS = " \t\u3000」』)）"
private val OPEN_END = Regex("[\\s「『(（<\\[【#▽▼~〜-]+$")

/** 有的节目每期节目名后面带着这一期的题目：同一个台、开头一大段相同的算一档，只留相同的那一段。 */
internal fun commonTitle(a: String, b: String): String? {
    val left = QueryUnderstanding.clean(a)
    val right = QueryUnderstanding.clean(b)
    val length = left.zip(right).takeWhile { (x, y) -> x == y }.size
    fun boundary(text: String) = length == text.length || text[length] in OPENERS || (length > 0 && (text[length - 1] in CLOSERS || text[length - 1] in OPENERS))
    val common = left.take(length).trim()
    return if (common.length >= 6 && boundary(left) && boundary(right)) common.replace(OPEN_END, "") else null
}

internal fun groupShows(hits: List<SearchHit>, name: String, preferredStations: Set<String>): List<PersonShow> {
    class Draft(val key: String, var title: String, val stationId: String, var imageUrl: String?, val guest: Boolean, val airings: MutableList<Airing>)
    val drafts = mutableListOf<Draft>()
    // 同一时刻在几十个台联播的合成一条。
    val airings = SearchResults.group(hits.filter { includesName(it.performer, name) }, preferredStations).map { it.hit }
    for (hit in airings.sortedBy { it.startAt }) {
        val guests = guestPart(hit.performer)
        val guest = guests.isNotEmpty() && includesName(guests, name)
        val series = SearchResults.seriesKey(hit.title)
        val airing = Airing(hit, if (guest || guests.isEmpty()) null else guests)
        val same = drafts.firstOrNull { it.guest == guest && (it.key == series || (it.stationId == hit.stationId && commonTitle(it.title, hit.title) != null)) }
        if (same == null) {
            drafts += Draft(series, showTitle(hit.title), hit.stationId, hit.imageUrl, guest, mutableListOf(airing))
        } else {
            if (same.key != series) same.title = commonTitle(same.title, hit.title) ?: same.title
            // 联播的台登记的写法不一样时合不到一起，这里同一时刻只留一条。
            if (same.airings.none { it.hit.startAt == hit.startAt }) same.airings += airing
            same.imageUrl = same.imageUrl ?: hit.imageUrl
        }
    }
    return drafts.map { draft ->
        // 同一档在好几个台不同时间播（重播、各地自己排时间）：只留一个台的，正在浏览的地区优先，其次播得最多的。
        val counts = draft.airings.groupingBy { it.hit.stationId }.eachCount()
        val station = counts.entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.key in preferredStations }.thenByDescending { it.value }).first().key
        PersonShow(draft.key, draft.title, station, draft.imageUrl, draft.guest, draft.airings.filter { it.hit.stationId == station })
        // 播得多的排前面。
    }.sortedWith(compareBy({ it.guest }, { -it.airings.size }, { QueryUnderstanding.fold(it.title) }))
}

@Serializable
private class ActorAnswer(val actor: RawPerson? = null)

@Serializable
private class ActorList(val actors: List<RawPerson> = emptyList())

@Serializable
private class RawPhoto(val url: String = "", val sizeType: String = "")

private val TAGS = Regex("<[^>]+>")
private val BLANKS = Regex("[ \\t]+")

@Serializable
private class RawPerson(
    val key: String? = null,
    val id: String? = null,
    val name: String = "",
    val nameKana: String = "",
    val description: String = "",
    val images: List<RawPhoto> = emptyList(),
) {
    fun toPerson(known: String?): Person? {
        if (name.isBlank()) return null
        val image = images.firstOrNull { it.sizeType == "s" } ?: images.firstOrNull { it.sizeType == "m" } ?: images.firstOrNull()
        return Person(
            id = key ?: id ?: known,
            name = name.trim(),
            kana = QueryUnderstanding.toHiragana(nameKana),
            imageUrl = image?.url?.ifEmpty { null },
            description = description.replace(TAGS, " ").replace(BLANKS, " ").trim(),
        )
    }
}
