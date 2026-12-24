package com.radiko.songs

import com.radiko.platform.PlatformFileStore
import com.radiko.search.QueryUnderstanding
import com.radiko.text.nfkc
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.encodeURLParameter
import io.ktor.http.isSuccess
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.datetime.Clock
import kotlinx.datetime.Instant
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * 这首歌在一家音乐平台的去处。[app] 是装了那个 App 时直接打开这首歌的地址，打不开就用 [url]。
 * 都为 null 时：[finding] 是正在找，否则是没找到。[search] 是只能打开搜好的结果页。
 */
data class SongLink(val name: String, val url: String?, val app: String? = null, val search: Boolean = false, val finding: Boolean = false)

/** 在各家查到的编号、地址；空字符串是查过没有，null 是还没查。 */
@Serializable
internal data class FoundLinks(val apple: String? = null, val netease: String? = null, val qq: String? = null)

/**
 * 歌曲卡「去听完整版」：只在打开一首歌的卡片时查，每首歌查一次，记在本机。
 * App 里可以直接问网易云、QQ 音乐（网页要经 Worker 转），规则和 Web 端 songs/services.ts、worker/src/songLinks.ts 一样：
 * 宁可没有也不配错，歌名和歌手都对得上才用。查的是它们网页自己用的搜索接口，没有公开承诺，哪家查不了就只少哪家。
 */
class SongLinks(
    private val http: HttpClient,
    private val covers: SongCovers,
    private val clock: Clock = Clock.System,
    private val load: () -> String? = { PlatformFileStore.read(STORE) },
    private val save: (String) -> Unit = { PlatformFileStore.write(STORE, it) },
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Serializable
    private data class Entry(val key: String, val found: FoundLinks, val at: Long)

    private val entries = MutableStateFlow(restore())
    private val asking = MutableStateFlow(emptySet<String>())
    private val askedAt = HashMap<String, Instant>()

    private val _version = MutableStateFlow(0)

    /** 查到一家变一次：界面按它重新取 [linksOf]。 */
    val version: StateFlow<Int> = _version.asStateFlow()

    private fun restore(): Map<String, Entry> {
        val now = clock.now().toEpochMilliseconds()
        val stored = runCatching { load()?.let { json.decodeFromString(ListSerializer(Entry.serializer()), it) } }.getOrNull().orEmpty()
        return stored.filter { entry ->
            val complete = with(entry.found) { listOf(apple, netease, qq).none { it.isNullOrEmpty() } }
            now - entry.at < (if (complete) FOUND_FOR else MISSING_FOR).inWholeMilliseconds
        }.associateBy { it.key }
    }

    fun ask(song: SongRef) {
        val found = entries.value[song.key]?.found ?: FoundLinks()
        if (found.apple == null) start(song, "apple") { copy(apple = covers.applePage(song).orEmpty()) }
        if (found.netease == null) start(song, "netease") { copy(netease = find(song, ::netease).orEmpty()) }
        if (found.qq == null) start(song, "qq") { copy(qq = find(song, ::qq).orEmpty()) }
    }

    private fun start(song: SongRef, part: String, request: suspend FoundLinks.() -> FoundLinks) {
        val id = "$part|${song.key}"
        val now = clock.now()
        if (id in asking.value || askedAt[id]?.let { now - it < ASK_AGAIN } == true) return
        askedAt[id] = now
        asking.update { it + id }
        scope.launch {
            try {
                val answer = withTimeoutOrNull(TIMEOUT) { FoundLinks().request() } ?: error("超时")
                entries.update { all ->
                    val old = all[song.key]?.found ?: FoundLinks()
                    val merged = FoundLinks(answer.apple ?: old.apple, answer.netease ?: old.netease, answer.qq ?: old.qq)
                    all - song.key + (song.key to Entry(song.key, merged, clock.now().toEpochMilliseconds()))
                }
                runCatching { save(json.encodeToString(ListSerializer(Entry.serializer()), entries.value.values.toList().takeLast(MAX_STORED))) }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                // 没查成：过十分钟再打开才重问。
            } finally {
                asking.update { it - id }
                _version.update { it + 1 }
            }
        }
    }

    fun linksOf(song: SongRef, wide: Boolean): List<SongLink> {
        val found = entries.value[song.key]?.found ?: FoundLinks()
        val names = artistNames(song.artist)
        // 括号里的说明和合作的人去掉，各家都更容易搜到。
        val query = "${bareName(song.title)} ${names.getOrNull(1) ?: names.firstOrNull().orEmpty()}".trim().encodeURLParameter()
        fun link(name: String, part: String, id: String?, app: (String) -> String?, url: (String) -> String): SongLink = when {
            id.isNullOrEmpty() -> SongLink(name, null, finding = id == null && "$part|${song.key}" in asking.value)
            else -> SongLink(name, url(id), app(id))
        }
        return listOf(
            link("Apple Music", "apple", found.apple, { null }, { it }),
            SongLink("Spotify", "https://open.spotify.com/search/results/$query", search = true),
            SongLink("YouTube Music", "https://music.youtube.com/search?q=$query", search = true),
            link("网易云音乐", "netease", found.netease, { "orpheus://song/$it" }, { if (wide) "https://music.163.com/#/song?id=$it" else "https://y.music.163.com/m/song?id=$it" }),
            link("QQ 音乐", "qq", found.qq, { null }, { if (wide) "https://y.qq.com/n/ryqq/songDetail/$it" else "https://i.y.qq.com/v8/playsong.html?songmid=$it" }),
        )
    }

    private class Row(val id: String, val title: String, val artist: String)

    private suspend fun find(song: SongRef, search: suspend (String) -> List<Row>): String? {
        val names = artistNames(song.artist)
        val query = "${bareName(song.title).replace(WITH_SOMEONE, "")} ${names.getOrNull(1) ?: names.firstOrNull().orEmpty()}".trim()
        return pick(song.title, song.artist, search(query))?.id
    }

    /** 「地球儀 with Vaundy」：合作的人写在歌名里、没加括号，各家多半只写「地球儀」，人放在歌手里。那个人确实在歌手里才认。 */
    private fun pick(title: String, artist: String, rows: List<Row>): Row? {
        fun best(name: String, from: List<Row>) = pickSong(foldHan(name), foldHan(artist), from, { foldHan(it.title) }, { foldHan(it.artist) })
        best(title, rows)?.let { return it }
        val together = TOGETHER.find(foldHan(title).trim()) ?: return null
        val partner = comparable(together.groupValues[2]).ifEmpty { return null }
        return best(together.groupValues[1], rows.filter { " $partner " in " ${comparable(foldHan(it.artist))} " })
    }

    /** 日文汉字、繁体、简体当作同一个字：QQ 音乐把「藤井風」写成「藤井风」。 */
    private fun foldHan(text: String): String = QueryUnderstanding.toJapaneseHan(text.nfkc())

    private suspend fun json(url: String, referer: String, vararg params: Pair<String, String>): JsonObject {
        val response = http.get(url) {
            params.forEach { (name, value) -> parameter(name, value) }
            header(HttpHeaders.UserAgent, AGENT)
            header(HttpHeaders.Referrer, referer)
        }
        check(response.status.isSuccess()) { "HTTP ${response.status.value}" }
        return json.parseToJsonElement(response.bodyAsText()).jsonObject
    }

    private suspend fun netease(query: String): List<Row> {
        val body = json("https://music.163.com/api/cloudsearch/pc", "https://music.163.com/", "type" to "1", "limit" to "10", "s" to query)
        check(body["code"]?.jsonPrimitive?.intOrNull == 200) { "code ${body["code"]}" }
        return body["result"]?.jsonObject?.get("songs")?.jsonArray.orEmpty().mapNotNull { item ->
            val song = item.jsonObject
            Row(
                id = song["id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null,
                title = song["name"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                artist = song["ar"]?.jsonArray.orEmpty().joinToString("/") { it.jsonObject["name"]?.jsonPrimitive?.contentOrNull.orEmpty() },
            )
        }
    }

    private suspend fun qq(query: String): List<Row> {
        val body = json("https://c.y.qq.com/splcloud/fcgi-bin/smartbox_new.fcg", "https://y.qq.com/", "format" to "json", "key" to query)
        check(body["code"]?.jsonPrimitive?.intOrNull == 0) { "code ${body["code"]}" }
        return body["data"]?.jsonObject?.get("song")?.jsonObject?.get("itemlist")?.jsonArray.orEmpty().mapNotNull { item ->
            val song = item.jsonObject
            Row(
                id = song["mid"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null,
                title = song["name"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                artist = song["singer"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            )
        }
    }

    private companion object {
        const val STORE = "songlinks"
        const val MAX_STORED = 400
        const val AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/142.0.0.0 Safari/537.36"
        val FOUND_FOR = 60.days

        /** 有哪家没有这首歌时，过几天再问一次：新歌常常晚几天才上架。 */
        val MISSING_FOR = 3.days
        val ASK_AGAIN = 10.minutes
        val TIMEOUT = 15.seconds
        val WITH_SOMEONE = Regex("\\s+with\\s+\\S.*$", RegexOption.IGNORE_CASE)
        val TOGETHER = Regex("^(.+?)\\s+with\\s+(.+)$", RegexOption.IGNORE_CASE)
        val json = Json { ignoreUnknownKeys = true }
    }
}
