package com.radiko.podcast

import com.radiko.content.Chapter
import com.radiko.content.RadikoContentRepository
import com.radiko.content.nameKey
import com.radiko.people.PeopleRepository
import com.radiko.people.Person
import com.radiko.people.PersonShow
import com.radiko.people.hostPart
import com.radiko.people.includesName
import com.radiko.people.splitNames
import com.radiko.program.ProgramStatus
import com.radiko.program.programParagraphs
import com.radiko.program.programStatus
import com.radiko.search.ProgramSearchRepository
import com.radiko.search.QueryUnderstanding
import com.radiko.search.SearchHit
import com.radiko.station.StationRegistry
import com.radiko.text.nfkc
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

/** 播客对应的节目：最近一次播出（没有就是下一次），和前后一周的每一次。[title] 是登记的节目名。 */
data class LinkedProgram(val ref: SearchHit, val airings: List<SearchHit>, val title: String)

/** 一栏人：认出来的有照片能点；认不出的照写文字。 */
data class Credits(val people: List<Person>, val written: String)

/** 一个播客的主持人和对应的节目。 */
data class ChannelCredits(val hosts: Credits, val program: LinkedProgram?)

/** 一个人的播客：主持的、固定出演的；做客的那几集，新的在前面。 */
data class PersonPodcasts(val hosted: List<Channel>, val guested: List<Episode>)

/**
 * 播客里的人，和播客对应的节目。radiko 的播客接口不给出演者，只给所属节目的编号：
 * 挂着节目的，主持人和节目主页写的一样；没挂的从播客名、介绍里认，名字在人物库里对得上才算；
 * 嘉宾从这一集的标题、章节里来。反过来，一个人主持、做客的播客按名字去搜，只是提到名字的不算。
 * 打开播客主页、播放页、人物主页时才问，问过的记着。和 Web 端 podcast/people.ts 是同一套规则，改一边要一起改。
 */
class PodcastPeople(
    private val content: RadikoContentRepository,
    private val podcasts: PodcastRepository,
    private val people: PeopleRepository,
    private val search: ProgramSearchRepository,
    private val clock: Clock = Clock.System,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** 出错的不记，下次再问；确实没有的记着。 */
    private inner class Memo<T : Any> {
        private val mutex = Mutex()
        private val running = HashMap<String, Deferred<T>>()

        @kotlin.concurrent.Volatile
        private var known = emptyMap<String, T>()

        fun peek(key: String): T? = known[key]

        suspend fun get(key: String, load: suspend () -> T): T {
            peek(key)?.let { return it }
            val request = mutex.withLock {
                running.getOrPut(key) {
                    scope.async {
                        try {
                            load().also { value -> mutex.withLock { known = known + (key to value) } }
                        } finally {
                            mutex.withLock { running.remove(key) }
                        }
                    }
                }
            }
            return request.await()
        }
    }

    private val credits = Memo<ChannelCredits>()
    private val guests = Memo<List<Person>>()
    private val persons = Memo<PersonPodcasts>()

    fun knownCredits(channelId: String): ChannelCredits? = credits.peek(channelId)

    /** 主持人和节目一起问完再给：界面只动一次。 */
    suspend fun credits(channel: Channel): ChannelCredits = credits.get(channel.id) {
        val program = programOf(channel)
        ChannelCredits(hosts(channel, program), program)
    }

    // ───────────── 对应的节目 ─────────────

    /** 这个播客是哪档节目的；没有挂节目、节目已经停播时为 null。按台所在的地区搜，才不会被联播挤掉。 */
    internal suspend fun programOf(channel: Channel): LinkedProgram? {
        val seasonId = channel.seasonIds.firstOrNull() ?: return null
        val season = quietly { content.season(seasonId) }?.takeIf { it.name.isNotEmpty() } ?: return null
        val area = StationRegistry.getStation(channel.stationId)?.areaIds?.firstOrNull()
        for (words in searchWords(season.name)) {
            val hits = quietly { search.search(words, area) }.orEmpty().filter { isSameShow(it.title, season.name) }
            val stationId = if (hits.any { it.stationId == channel.stationId }) channel.stationId else hits.firstOrNull()?.stationId
            val airings = hits.filter { it.stationId == stationId }.distinctBy { it.startAt }.sortedBy { it.startAt }
            val now = clock.now()
            val ref = airings.lastOrNull { programStatus(it.startAt, it.endAt, now, it.timefreeAvailable) != ProgramStatus.Upcoming } ?: airings.firstOrNull() ?: continue
            // 名字相近的可能是另一档：登记的编号对不上就不连。
            val record = quietly { content.record(ref.stationId, ref.startAt) }
            if (record?.seasonId != null && record.seasonId != seasonId && !isSameShow(channel.title, ref.title)) return null
            return LinkedProgram(ref, airings, season.name)
        }
        return null
    }

    // ───────────── 主持 ─────────────

    /** 一个个名字去人物库里找，找到的按原来的顺序。 */
    private suspend fun findAll(wanted: List<String>): List<Person> = coroutineScope {
        wanted.take(MAX_ASKED).map { async { quietly { people.findPerson(it) } } }.awaitAll()
    }.filterNotNull().distinctBy { nameKey(it.name) }

    /** 主持这个播客的人。[program] 是它对应的节目。 */
    internal suspend fun hosts(channel: Channel, program: LinkedProgram?): Credits {
        val text = plainText(channel.description)
        if (program != null) {
            val ref = program.ref
            // 节目里剪出来的一个环节：播客名开头写着的人是这个环节自己的，不一定在节目的出演者里。
            val own = if (isSameShow(channel.title, program.title)) emptyList() else findAll(titleNames(channel.title))
            val cast = quietly { people.cast(ref.stationId, ref.startAt, ref.performer) }.orEmpty().filterNot { it.guest }.map { it.person }
            val written = hostPart(ref.performer)
            val found = (own + cast.ifEmpty { findAll(splitNames(written)) }).distinctBy { nameKey(it.name) }
            val (mentioned, others) = found.partition { includesName(channel.title, it.name) || includesName(text, it.name) }
            if (found.isNotEmpty() || written.isNotEmpty()) return Credits(mentioned + others, written)
        }
        val found = writtenHosts(channel.title, text)
        // 一个都没认出来：「出演：」后面写着的照写。
        return Credits(found, if (found.isNotEmpty()) "" else labelledNames(text).filter { it.length <= 12 }.take(4).joinToString(" / "))
    }

    /** 人物库里的名字和写着的一字不差，或者整个名字就写在播客名、介绍里（「大吉ポッドキャスト」→ 博多大吉）。 */
    private suspend fun writtenHosts(title: String, text: String): List<Person> {
        val whole = "${nameKey(title)}\n${nameKey(text)}"
        val found = coroutineScope {
            writtenNames(title, text).map { name ->
                async {
                    val wanted = nameKey(name)
                    quietly { people.searchPeople(name) }.orEmpty().filter { person ->
                        val key = nameKey(person.name)
                        if (key == wanted) key.length >= 3 || person.imageUrl != null else key.length >= 3 && key in whole
                    }
                }
            }.awaitAll()
        }.flatten().distinctBy { nameKey(it.name) }
        // 「トム・ブラウン」对上了，就不要「トム」。
        return found.filter { person -> found.none { it !== person && nameKey(person.name) in nameKey(it.name) } }.take(4)
    }

    // ───────────── 这一集的嘉宾 ─────────────

    fun knownGuests(names: List<String>): List<Person>? = guests.peek(names.joinToString("|"))

    /** 嘉宾的照片和编号。几个人写在一起的，整个找不到就拆开找；人物库里没有的只有名字。 */
    suspend fun guests(names: List<String>): List<Person> = guests.get(names.joinToString("|")) {
        coroutineScope {
            names.map { name ->
                async {
                    quietly { people.findPerson(name) }?.let { return@async listOf(it) }
                    val parts = name.split(NAMES_TOGETHER).map(::bareName).filter { it.length >= 2 }
                    (if (parts.size > 1) findAll(parts) else emptyList()).ifEmpty { listOf(Person(null, name)) }
                }
            }.awaitAll()
        }.flatten().distinctBy { nameKey(it.name) }.take(6)
    }

    // ───────────── 一个人的播客 ─────────────

    fun knownPersonPodcasts(name: String): PersonPodcasts? = persons.peek(nameKey(name))

    /** 一个人主持的播客、做客的那几集。[shows] 是他前后一周的节目：固定节目的播客也算他的。 */
    suspend fun personPodcasts(name: String, shows: List<PersonShow>): PersonPodcasts = persons.get(nameKey(name)) {
        coroutineScope {
            val searched = async { podcasts.searchNamed(name) }
            val linked = shows.filterNot { it.guest }.take(MAX_SHOWS).map { show ->
                async {
                    val last = show.airings.last().hit
                    quietly { content.record(last.stationId, last.startAt) }?.seasonId?.let { season -> quietly { podcasts.seasonChannels(season) } }.orEmpty()
                }
            }
            val (channels, episodes) = searched.await()
            val guested = episodes.filter { isGuestIn(it, name) }.sortedByDescending { it.publishedAt }
            val corners = episodes.filter { it !in guested }.mapNotNull { cornerOf(it, name) }.groupingBy { it }.eachCount()
            val withCorner = corners.filterValues { it >= REGULAR_EPISODES }.keys.map { it.first }.distinct()
            val known = (channels.filter { hostsChannel(it.title, it.description, name) } + linked.awaitAll().flatten()).distinctBy { it.id }
            val more = withCorner.filter { id -> known.none { it.id == id } }.take(3)
            val regularIn = more.map { id -> async { quietly { podcasts.channel(id) } } }.awaitAll().filterNotNull()
            val hosted = (known + regularIn).sortedByDescending { it.updatedAt ?: Instant.DISTANT_PAST }
            PersonPodcasts(hosted, guested.filter { episode -> hosted.none { it.id == episode.channelId } })
        }
    }

    private suspend fun <T> quietly(load: suspend () -> T): T? = try {
        load()
    } catch (error: CancellationException) {
        throw error
    } catch (_: Exception) {
        null
    }

    private companion object {
        const val MAX_ASKED = MAX_NAMES

        /** 固定节目最多看这么多档挂着哪些播客。 */
        const val MAX_SHOWS = 5

        /** 同一个播客里有这么多集的标题，名字前后的字都一样（「吉田明世のTRAD日誌」）：是他自己的固定栏目。 */
        const val REGULAR_EPISODES = 3
    }
}

private const val MAX_NAMES = 6

internal fun plainText(html: String): String = programParagraphs(html).joinToString("\n").nfkc()

private val TITLE_BREAK = Regex("[~〜～―–—|｜「『(（【]")

/** 登记的名字整个搜不到（符号写法不一样）时，只用开头那一段再搜一次。 */
private fun searchWords(title: String): List<String> {
    val whole = QueryUnderstanding.clean(title)
    val head = whole.split(TITLE_BREAK).first().trim()
    return if (head != whole && head.length >= 4) listOf(whole, head) else listOf(whole)
}

private val LABELLED = Regex("(?:出演者?|パーソナリティー?|(?<![A-Za-z])(?:MC|DJ)|ナビゲーター|語り手|お相手|聞き手|進行|パートナー)\\s*[>】\\]]?\\s*[:：】>]\\s*([^\\n。]{2,80})", RegexOption.IGNORE_CASE)
private val SPEAKER = Regex("([\\p{sc=Han}\\p{sc=Katakana}ー々・A-Za-z]{3,12})(?:\\([^()]*\\))?\\s*(?:が|による|の(?:2|二|ふた|3|三)人)")

/** 播客名里不是人名的字。 */
private val NOT_NAMES = Regex("ポッドキャスト|podcast|ラジオ|radio|チャンネル|channel|オールナイトニッポン|season\\s*[0-9]*", RegexOption.IGNORE_CASE)
private val BRACKETED = Regex("【[^】]*】|\\[[^\\]]*\\]|\\([^()]*\\)")
private val SPONSOR = Regex("^.*?(?<![A-Za-z0-9_])presents(?![A-Za-z0-9_])", RegexOption.IGNORE_CASE)
private val HEAD_BREAK = Regex("[「『!?☆♪~〜\\s]|の(?=.)")
private val TOGETHER = Regex("[・&×✕/、,と]")
private val NAMES_TOGETHER = Regex("[・&×/、,]")
private val NAME_RUN = Regex("\\p{sc=Han}{2,}|[\\p{sc=Katakana}ー]{3,}")

private fun labelledNames(text: String): List<String> = LABELLED.findAll(text).flatMap { splitNames(it.groupValues[1]) }.toList()

/** 播客名切成一截一截：赞助商、括号里的、「ラジオ」这些字不要，到「の」为止。 */
private fun titleHead(title: String): List<String> =
    title.nfkc().replace(BRACKETED, " ").replace(SPONSOR, "").replace(NOT_NAMES, " ").split(HEAD_BREAK).map { it.trim() }.filter { it.length >= 2 }

/**
 * 从播客名和介绍里挑出可能是人名的字，拿去人物库里问。
 * 「出演：」后面的最可靠；再是播客名开头到「の」「と」为止；最后是介绍里「…が」前面的那几个字。
 */
internal fun writtenNames(title: String, text: String): List<String> {
    val opening = titleHead(title).firstOrNull().orEmpty()
    val pieces = opening.split(TOGETHER)
    val runs = NAME_RUN.findAll(opening).map { it.value }
    val speakers = SPEAKER.findAll(text).map { it.groupValues[1] }
    return (labelledNames(text) + opening + pieces + runs + speakers).filter { it.length >= 2 }.distinctBy(::nameKey).take(MAX_NAMES)
}

/** 播客名开头的两截里，可能是人名的。 */
private fun titleNames(title: String): List<String> =
    titleHead(title).take(2).flatMap { part -> listOf(part) + part.split(TOGETHER) }.filter { it.length >= 3 }.distinctBy(::nameKey).take(4)

private val POLITE = Regex("(?<=.{2})(?:さん|氏|様|ちゃん)$")
private val NOTE = Regex("\\([^()]*\\)")
private val GUEST_LINE = Regex("ゲスト\\s*[:：]\\s*([^\\n。]{2,40})")

/** 去掉敬称，比较名字用。 */
private fun bareName(name: String): String = name.trim().replace(POLITE, "")

/** 这一集请了谁：标题里写的、章节标题里写的、介绍里「ゲスト：」后面的。 */
internal fun guestNames(episode: Episode, chapters: List<Chapter>): List<String> {
    val written = (listOf(episode.title.guest) + chapters.map { it.guest }).filterNot { it.isNullOrEmpty() }.map { it!! }
    val all = written.ifEmpty { listOf(GUEST_LINE.find(plainText(episode.description.orEmpty()))?.groupValues?.get(1).orEmpty()) }
        .map { it.nfkc().replace(NOTE, " ").trim() }.filter { it.length >= 2 }.map(::bareName).distinctBy(::nameKey)
    // 「シウマ」和「シウマさん出演」是同一个人：留短的。
    return all.filter { name -> all.none { other -> nameKey(other).length > 2 && nameKey(name) != nameKey(other) && nameKey(name).startsWith(nameKey(other)) } }.take(4)
}

private const val SPECIAL = "\\^$.*+?()[]{}|/"

private val LATIN = Regex("[A-Za-z0-9]+")
private fun Char.isLatin() = this in 'A'..'Z' || this in 'a'..'z' || this in '0'..'9'

/**
 * 名字的字之间可能有空格；后面又跟着汉字的是另一个人（「太田光」和「太田光代」）。
 * 两个字的名字，前面也不能是汉字；英文名字前后不能再有字母。
 */
private fun nameRule(name: String): String {
    val plain = name.nfkc().filterNot { it.isWhitespace() }
    val letters = buildList<String> {
        for (char in plain) if (char.isLowSurrogate() && isNotEmpty()) add(removeAt(lastIndex) + char) else add(if (char in SPECIAL) "\\$char" else char.toString())
    }
    val before = if (plain.firstOrNull()?.isLatin() == true) "(?<![A-Za-z0-9])" else if (letters.size < 3) "(?<!\\p{sc=Han})" else ""
    val after = if (plain.lastOrNull()?.isLatin() == true) "(?![A-Za-z0-9])" else ""
    return before + letters.joinToString("\\s*") + after + "(?!(?!氏|様|第|前編|後編|回|初|生|出演|登場|来店|特集)\\p{sc=Han})"
}

private const val HONORIFIC = "(?:さん|氏|様|アナウンサー|アナ)?(?:\\([^()]*\\))?"
private val TAGGED = Regex("【[^】]*】")

/** 播客名、介绍里写着这个人主持、固定出演。 */
internal fun hostsChannel(channelTitle: String, description: String, name: String): Boolean {
    val title = channelTitle.nfkc()
    val person = nameRule(name)
    // 两个字的名字容易撞上别的字：单独写成一项、或者播客名就是他打头的才算。
    if (nameKey(name).length < 3) return includesName(title, name) || Regex("^$person(?=[のとはが・&×、\\s])").containsMatchIn(title.replace(TAGGED, "").trim())
    // 「LiSA」和「Lisa」不是一个人。
    if ((if (LATIN.matches(nameKey(name))) Regex(person) else Regex(person, RegexOption.IGNORE_CASE)).containsMatchIn(title)) return true
    return Regex(
        "(?:出演者?|パーソナリティー?|(?<![A-Za-z])(?:MC|DJ|NA)(?![A-Za-z])|ナビゲーター|ナレーション|語り手|お相手|聞き手|進行|パートナー)[^\\n。]{0,40}$person" +
            "|$person$HONORIFIC[^\\n。]{0,12}(?:パーソナリティ|ナビゲート|担当|お送り|お届け|務め|送る|贈る|語る|の(?:2|二|ふた|3|三)人)",
        RegexOption.IGNORE_CASE,
    ).containsMatchIn(plainText(description))
}

private val GUEST_WORD = Regex("ゲスト|GUEST", RegexOption.IGNORE_CASE)

/** 这一集是请了这个人来，不只是提到名字、放了他的歌、聊他的新专辑。 */
internal fun isGuestIn(episode: Episode, name: String): Boolean {
    if (episode.title.guest?.let { includesName(it, name) } == true) return true
    val person = nameRule(name)
    val title = episode.rawTitle.nfkc()
    // 「…さんが登場」「…さんを迎えて」；「…の新曲」「…ANN出演」说的是别的事。
    val comes = "$person$HONORIFIC(?:\\s*|\\s*[がをにとも、&・!\\s][^\\n。「」『』の]{0,8})(?:登場|出演|迎え|来[店訪]|対談|に(?:聞|訊|伺)|が語|と語|ゲスト(?!\\s*[:：に]))"
    fun asGuest(gap: Int) = "(?<!来週の|次回の|先週の|前回の)(?:ゲスト|GUEST)[^\\n。!?/」』]{0,$gap}$person"
    val inTitle = "${asGuest(24)}|(?:with|対談|コメンテーター)[^。!?/」』]{0,16}$person|$comes|[×✕]\\s*$person|$person$HONORIFIC\\s*[×✕]" +
        "|^\\s*$person(?:さん|氏|様)(?:$|[_(\\s]|第|前編|後編)|^\\s*$person\\s*(?:$|\\(|第|前編|後編)"
    if (Regex(inTitle, RegexOption.IGNORE_CASE).containsMatchIn(title)) return true
    // 标题写明了嘉宾是别人。
    if (GUEST_WORD.containsMatchIn(title) && !Regex(person, RegexOption.IGNORE_CASE).containsMatchIn(title)) return false
    return Regex("${asGuest(30)}|$comes", RegexOption.IGNORE_CASE).containsMatchIn(plainText(episode.description.orEmpty()))
}

private val QUOTED = Regex("『[^』]*』|【[^】]*】|「[^」]*」")
private val DIGITS = Regex("[0-9]+")

/** 标题里名字和它前后的几个字；写在『』「」【】里的是歌名、节目名、话题，不算。没写名字的为 null。 */
private fun cornerOf(episode: Episode, name: String): Pair<String, String>? =
    Regex(".{0,2}${nameRule(name)}(?!さん).{1,3}", RegexOption.IGNORE_CASE).find(episode.rawTitle.nfkc().replace(QUOTED, " "))?.let { episode.channelId to it.value.replace(DIGITS, "0") }
