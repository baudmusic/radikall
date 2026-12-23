package com.radiko.program

import com.radiko.station.OnAirSong
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.head
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.contentLength
import io.ktor.http.isSuccess
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

private const val COVER_REF = "songcover:"
private const val COVER_REF_SEPARATOR = '\u001F'

/** 歌单没有封面的台，[OnAirSong.imageUrl] 里放这个标记；界面看到它才去找封面（见 SongArtwork）。 */
internal fun songCoverRef(title: String, artist: String): String = "$COVER_REF$title$COVER_REF_SEPARATOR$artist"

internal fun isSongCoverRef(imageUrl: String): Boolean = imageUrl.startsWith(COVER_REF)

/** 标记里的歌名和歌手。 */
internal fun songOfCoverRef(ref: String): Pair<String, String> =
    ref.removePrefix(COVER_REF).split(COVER_REF_SEPARATOR, limit = 2).let { it[0] to it.getOrElse(1) { "" } }

/**
 * 湘南ビーチFM 的歌单没有封面：按「歌名 + 歌手」到 Deezer 的公开搜索接口找专辑封面，找不到再用歌手照片。
 * 宁可没有也不配错：歌名和歌手都对得上才用。网页版的 webApp/worker/src/songCover.ts 是同一套规则，改的时候两边一起改。
 *
 * 官网的歌名写法很杂：歌手中英文并写（夏木マリ Mari Natsuki）、多人用 & 连、「(BGM2)」「(op theme)」之类的前缀、
 * 歌手写在歌名里（Horace Silver 「Satisfaction Guaranteed」、Ratatat /Wildcat）、太长被截断（[raw ins）。
 */
class SongCoverFinder(private val httpClient: HttpClient) {
    // 查到一半界面离开了也查完，下次直接用。
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val mutex = Mutex()
    private val inFlight = mutableMapOf<String, Deferred<String?>>()

    /** 查过的结果；查过但没有封面的存空字符串。 */
    private val known = MutableStateFlow<Map<String, String>>(emptyMap())
    private var nextRequestAt: TimeMark? = null

    /** 已经查到的封面，不发请求。界面第一帧用它，重新进来时不会先闪一下唱片。 */
    fun cached(ref: String): String? = known.value[ref]?.ifEmpty { null }

    /** 没有封面、或者一时查不到时返回 null（一时查不到的下次还会再查）。 */
    suspend fun find(ref: String): String? {
        val task = mutex.withLock {
            known.value[ref]?.let { return it.ifEmpty { null } }
            inFlight.getOrPut(ref) { scope.async { lookUp(ref) } }
        }
        return task.await()
    }

    private suspend fun lookUp(ref: String): String? {
        val (title, artist) = songOfCoverRef(ref)
        var result: Result<String?> = Result.success(null)
        for (wait in listOf(0.seconds, 2.seconds, 6.seconds)) {
            delay(wait)
            result = try {
                Result.success(findSongCover(title, artist, ::search, ::isPhoto))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                Result.failure(failure)
            }
            if (result.isSuccess) break
        }
        mutex.withLock { inFlight.remove(ref) }
        result.onSuccess { cover -> known.update { it + (ref to cover.orEmpty()) } }
        return result.getOrNull()
    }

    private suspend fun search(kind: String, query: String): String = paced {
        val response = httpClient.get("https://api.deezer.com/search$kind") {
            parameter("q", query)
            parameter("limit", "10")
            header(HttpHeaders.UserAgent, USER_AGENT)
            // 不写 en 的话，日本出口会把歌手名翻成片假名，对不上。
            header(HttpHeaders.AcceptLanguage, "en")
        }
        check(response.status.isSuccess()) { "Deezer: HTTP ${response.status.value}" }
        response.bodyAsText()
    }

    private suspend fun isPhoto(url: String): Boolean = paced {
        val response = httpClient.head(url) { header(HttpHeaders.UserAgent, USER_AGENT) }
        response.status.isSuccess() && (response.contentLength() ?: 0L) > PLACEHOLDER_PICTURE_BYTES
    }

    /** Deezer 每 5 秒最多 50 次，这里每秒最多发 8 次。 */
    private suspend fun <T : Any> paced(request: suspend () -> T): T {
        val turn = mutex.withLock {
            val at = nextRequestAt?.takeIf { it.hasNotPassedNow() } ?: TimeSource.Monotonic.markNow()
            nextRequestAt = at + 125.milliseconds
            at
        }
        delay(-turn.elapsedNow())
        return withTimeoutOrNull(8.seconds) { request() } ?: error("Deezer: timeout")
    }

    private companion object {
        const val USER_AGENT = "radio-app/1.0"

        /** 没有照片的歌手，Deezer 给的是一张 3536 字节的灰色人像。 */
        const val PLACEHOLDER_PICTURE_BYTES = 3600L
    }
}

private val coverBracketsRegex = Regex("""[（(［\[【][^（()）［］\[\]【】]*[）)］\]】]""")
private val coverOpenBracketRegex = Regex("""[（(［\[【].*$""")
private val coverFeaturingRegex = Regex("""\s(?:feat|ft|featuring)\b.*$""", RegexOption.IGNORE_CASE)
private val coverLeadingNoteRegex = Regex("""^\s*[（(［\[【]([^（()）［］\[\]【】]*)[）)］\]】]\s*""")
private val coverNoteWordsRegex = Regex("""BGM|theme|\bop\b|\bed\b|\bend\b""", RegexOption.IGNORE_CASE)
private val coverQuotedRegex = Regex("""^(.+?)\s*[「『](.+?)[」』]?$""")
private val coverSlashRegex = Regex("""^(.+?)\s*[/／]\s*(.+)$""")
private val coverArtistSplitRegex =
    Regex("""\s*(?:&|\[\+\]|,(?!\s*The\b)|\sfeat\b|\sfeaturing\b|\swith\b|\spresents\b)\s*""", RegexOption.IGNORE_CASE)
private val coverSpacesRegex = Regex("""\s+""")

private val coverFold: Map<Char, Char> = listOf(
    'a' to "áàâäãåā", 'c' to "çćč", 'e' to "éèêëēě", 'i' to "íìîïī", 'n' to "ñń",
    'o' to "óòôöõøō", 's' to "śš", 'u' to "úùûüū", 'y' to "ýÿ", 'z' to "žźż",
).flatMap { (plain, accented) -> accented.map { it to plain } }.toMap()

internal class CoverCandidate(val titles: List<String>, val artists: List<String>)

/** 比较用：小写、去掉重音和标点、& 当作 and、去掉头尾的 the。 */
internal fun comparableName(text: String): String = buildString {
    text.lowercase().replace("&", " and ").forEach { char ->
        if (char in "'’‘`´") return@forEach
        val plain = coverFold[char] ?: char
        append(if (plain.isLetterOrDigit()) plain else ' ')
    }
}.replace(coverSpacesRegex, " ").trim().removePrefix("the ").removeSuffix(" the")

private fun Char.isJapanese(): Boolean = this in '\u3040'..'\u30FF' || this in '\u3400'..'\u9FFF'

/** 「夏木マリ Mari Natsuki」拆成拉丁字母、日文两种写法。 */
private fun nameForms(text: String): List<String> {
    val (japanese, latin) = text.trim().split(coverSpacesRegex).partition { word -> word.any { it.isJapanese() } }
    return listOf(latin.joinToString(" "), japanese.joinToString(" ")).filter { comparableName(it).isNotEmpty() }
}

/** 去掉括号里的说明、没写完的半个括号和 feat.。全去掉就没了的话，原样返回。 */
private fun bareName(text: String): String =
    text.replace(coverBracketsRegex, " ").replace(coverOpenBracketRegex, "").replace(coverFeaturingRegex, "").trim().ifEmpty { text.trim() }

internal fun coverCandidates(rawTitle: String, rawArtist: String): List<CoverCandidate> {
    var title = rawTitle.trim()
    var noted = false
    while (true) {
        val note = coverLeadingNoteRegex.find(title)?.takeIf { coverNoteWordsRegex.containsMatchIn(it.groupValues[1]) } ?: break
        title = title.substring(note.range.last + 1)
        noted = true
    }
    var artist = rawArtist.trim()
    val inline = (coverQuotedRegex.find(title) ?: coverSlashRegex.find(title))
        ?.takeIf { artist.isEmpty() || comparableName(it.groupValues[1]) == comparableName(artist) }
    if (inline != null) {
        artist = inline.groupValues[1]
        title = inline.groupValues[2]
    }
    return buildList {
        fun addCandidate(song: String, by: String) {
            val first = by.split(coverArtistSplitRegex, limit = 2).first()
            val artists = (nameForms(bareName(first)) + nameForms(bareName(by))).distinct()
            val titles = nameForms(bareName(song))
            if (titles.isNotEmpty() && artists.isNotEmpty()) add(CoverCandidate(titles, artists))
        }
        if (artist.isNotEmpty()) addCandidate(title, artist)
        // 垫乐那几行有时把歌名和歌手写反。
        if (noted && rawArtist.isNotBlank() && inline == null) addCandidate(artist, title)
    }
}

private fun titleMatches(wanted: String, found: String): Boolean {
    val left = comparableName(wanted)
    val right = comparableName(bareName(found))
    if (left == right) return left.isNotEmpty()
    val (short, long) = if (left.length < right.length) left to right else right to left
    return ' ' in short && long.startsWith("$short ")
}

private fun artistMatches(wanted: String, found: String): Boolean {
    val left = comparableName(wanted)
    val right = comparableName(found)
    if (left == right) return left.isNotEmpty()
    val (short, long) = if (left.length < right.length) left to right else right to left
    return short.length >= 4 && " $short " in " $long "
}

private val coverJson = Json { ignoreUnknownKeys = true; isLenient = true }

/** 超过频率时也是 200，正文里带 error：当失败抛出去，不能当成「没有封面」。 */
private fun deezerRows(json: String): List<JsonObject> {
    val body = coverJson.parseToJsonElement(json).jsonObject
    check("error" !in body) { "Deezer: error" }
    return body["data"]?.jsonArray?.map { it.jsonObject }.orEmpty()
}

private fun JsonObject.text(name: String): String? = get(name)?.jsonPrimitive?.contentOrNull

/** [search] 的第一个参数是 "" 或 "/artist"；[isPhoto] 判断歌手照片是不是真的照片。确实没有时返回 null，出错抛异常。 */
internal suspend fun findSongCover(
    title: String,
    artist: String,
    search: suspend (kind: String, query: String) -> String,
    isPhoto: suspend (url: String) -> Boolean,
): String? {
    val candidates = coverCandidates(title, artist)
    for (candidate in candidates) {
        for (by in candidate.artists.take(2)) {
            val matches = deezerRows(search("", "${candidate.titles[0]} $by")).mapNotNull { row ->
                val found = row.text("title") ?: return@mapNotNull null
                val name = (row["artist"] as? JsonObject)?.text("name") ?: return@mapNotNull null
                val cover = (row["album"] as? JsonObject)?.text("cover_medium") ?: return@mapNotNull null
                (found to cover).takeIf { candidate.artists.any { artistMatches(it, name) } && candidate.titles.any { titleMatches(it, found) } }
            }
            val exact = matches.firstOrNull { (found, _) -> candidate.titles.any { comparableName(it) == comparableName(bareName(found)) } }
            (exact ?: matches.firstOrNull())?.let { return it.second }
        }
    }
    val candidate = candidates.firstOrNull() ?: return null
    // 歌手照片要名字完全一样；只有一个词的名字容易重名（Hiroshima、RINA），很有名的才用。
    val pictures = deezerRows(search("/artist", candidate.artists[0])).mapNotNull { row ->
        val name = comparableName(row.text("name").orEmpty())
        val fans = row["nb_fan"]?.jsonPrimitive?.intOrNull ?: 0
        row.text("picture_medium")?.takeIf { url ->
            "/artist//" !in url && candidate.artists.any { comparableName(it) == name } && (' ' in name || fans >= 100_000)
        }
    }
    return pictures.take(2).firstOrNull { isPhoto(it) }
}
