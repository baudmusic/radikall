package com.radiko.songs

import com.radiko.platform.PlatformFileStore
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsText
import io.ktor.http.isSuccess
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.datetime.Clock
import kotlinx.datetime.Instant
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/** 一首歌本身（不带是哪次播的）。[imageUrl] 是 radiko 给的封面，没给时为 null；[appleId] 是它给的 iTunes 编号。 */
data class SongRef(val title: String, val artist: String, val imageUrl: String? = null, val appleId: String? = null) {
    val key: String by lazy { songKey(title, artist) }
}

@Serializable
internal data class ItunesRow(
    val trackId: Long? = null,
    val collectionId: Long? = null,
    val trackName: String = "",
    val artistName: String = "",
    val artworkUrl100: String = "",
    val trackViewUrl: String? = null,
    val collectionViewUrl: String? = null,
)

/**
 * radiko 只给了灰封面的歌（约三成），到 iTunes 的公开搜索接口找专辑封面。限速（每分钟约 20 次）按 IP 算，请求省着用：
 * - 歌单里带着 iTunes 编号的攒在一起一次查完，不管有几首；
 * - 没有编号的一首搜一次，在屏幕上停住了才搜（界面离开时用 [leave] 取消）；
 * - 结果记在本机，同一首歌在哪里出现都只查一次。
 * 和 Web 端 covers/songCovers.ts 是同一套规则。
 */
class SongCovers(
    private val http: HttpClient,
    private val clock: Clock = Clock.System,
    private val load: () -> String? = { PlatformFileStore.read(STORE) },
    private val save: (String) -> Unit = { PlatformFileStore.write(STORE, it) },
    dispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val mutex = Mutex()

    /** 查过的结果。url 为空字符串表示查过、确实没有。 */
    @Serializable
    private data class Entry(val key: String, val url: String, val at: Long)

    private val _known = MutableStateFlow(emptyMap<String, Entry>())
    private val _covers = MutableStateFlow(emptyMap<String, String>())

    /** 歌的键 → 封面地址；空字符串是查过没有。界面按它重画。 */
    val covers: StateFlow<Map<String, String>> = _covers.asStateFlow()

    /** 正停在屏幕上、等着查的，和各有几处在等。 */
    private val wanted = LinkedHashMap<String, Pair<SongRef, Int>>()
    private val retryAfter = HashMap<String, Instant>()
    private val sentAt = ArrayDeque<Instant>()
    private var pausedUntil = Instant.DISTANT_PAST
    private var pump: Job? = null
    private var saving: Job? = null
    private var loaded = false

    init {
        scope.launch { mutex.withLock { restore() } }
    }

    private fun restore() {
        if (loaded) return
        loaded = true
        val now = clock.now().toEpochMilliseconds()
        val stored = runCatching { load()?.let { json.decodeFromString(ListSerializer(Entry.serializer()), it) } }.getOrNull().orEmpty()
        val fresh = stored.filter { now - it.at < (if (it.url.isEmpty()) MISSING_FOR else FOUND_FOR).inWholeMilliseconds }
        _known.update { known -> fresh.associateBy { it.key } + known }
        publish()
    }

    private fun publish() {
        _covers.value = _known.value.mapValues { it.value.url }
    }

    /** 已经查到的封面，不发请求；没有时为 null。 */
    fun known(song: SongRef): String? = _covers.value[song.key]?.ifEmpty { null }

    /** 这首歌的格子停在屏幕上了：没查过就排队去查。 */
    fun want(song: SongRef) {
        scope.launch {
            mutex.withLock {
                restore()
                val key = song.key
                if (key in _known.value || (retryAfter[key] ?: Instant.DISTANT_PAST) > clock.now()) return@launch
                wanted[key] = song to (wanted[key]?.second ?: 0) + 1
                if (pump?.isActive != true) pump = scope.launch { work() }
            }
        }
    }

    /** 格子走了：还没轮到的就不查了。 */
    fun leave(song: SongRef) {
        scope.launch {
            mutex.withLock {
                val (ref, count) = wanted[song.key] ?: return@withLock
                if (count <= 1) wanted.remove(song.key) else wanted[song.key] = ref to count - 1
            }
        }
    }

    /** 图片地址打不开了：这次先用色块，过一周再查。 */
    fun forget(song: SongRef) {
        scope.launch { mutex.withLock { settle(song.key, "") } }
    }

    private fun settle(key: String, url: String) {
        wanted.remove(key)
        _known.update { it - key + (key to Entry(key, url, clock.now().toEpochMilliseconds())) }
        publish()
        saving?.cancel()
        saving = scope.launch {
            delay(500)
            runCatching { save(json.encodeToString(ListSerializer(Entry.serializer()), _known.value.values.toList().takeLast(MAX_STORED))) }
        }
    }

    private suspend fun work() {
        /** 编号查不成、或者编号已经下架的，改用歌名搜。 */
        val byName = HashSet<String>()
        while (true) {
            // 同时出现的一批（一屏的歌）凑在一起问。
            delay(SETTLE)
            val next = mutex.withLock { wanted.values.map { it.first } }
            if (next.isEmpty()) return
            val batch = next.filter { it.appleId != null && it.key !in byName }.take(MAX_BATCH)
            if (batch.isNotEmpty()) {
                val rows = attempt { ask("lookup", "country" to "jp", "id" to batch.joinToString(",") { it.appleId.orEmpty() }) }
                val found = HashMap<String, String>()
                rows?.forEach { row -> listOf(row.trackId, row.collectionId).forEach { id -> if (id != null && row.artworkUrl100.isNotEmpty()) found.getOrPut("$id") { artwork(row) } } }
                mutex.withLock {
                    batch.forEach { song -> found[song.appleId]?.let { settle(song.key, it) } ?: byName.add(song.key) }
                }
                continue
            }
            coroutineScope {
                next.take(MAX_SEARCHES).forEach { song ->
                    launch {
                        val rows = attempt { listOfNotNull(searchSong(song)) }
                        mutex.withLock {
                            if (rows == null) {
                                wanted.remove(song.key)
                                retryAfter[song.key] = clock.now() + RETRY_LATER
                            } else {
                                settle(song.key, rows.firstOrNull()?.let(::artwork).orEmpty())
                            }
                        }
                    }
                }
            }
        }
    }

    /** 失败了再试一次；还不行返回 null。 */
    private suspend fun attempt(request: suspend () -> List<ItunesRow>): List<ItunesRow>? {
        repeat(2) { turn ->
            try {
                return request()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                if (turn == 0) delay(2.seconds)
            }
        }
        return null
    }

    /** 被限速时整体停一分钟。出错抛异常，不能当成「没有封面」记下来。 */
    private suspend fun ask(path: String, vararg params: Pair<String, String>): List<ItunesRow> {
        waitForTurn()
        // 接口给的是 text/javascript，按文字取再解析。
        val answer = withTimeoutOrNull(TIMEOUT) {
            val response = http.get("$API/$path") { params.forEach { (name, value) -> parameter(name, value) } }
            response.status to response.bodyAsText()
        } ?: error("iTunes 没有回应")
        val (status, text) = answer
        if (status.value == 403 || status.value == 429) pausedUntil = clock.now() + WINDOW
        check(status.isSuccess()) { "iTunes: HTTP ${status.value}" }
        return json.decodeFromString(Answer.serializer(), text).results
    }

    private suspend fun waitForTurn() {
        while (true) {
            val wait = mutex.withLock {
                val now = clock.now()
                while (sentAt.isNotEmpty() && now - sentAt.first() > WINDOW) sentAt.removeFirst()
                val until = maxOf(pausedUntil, if (sentAt.size >= MAX_PER_WINDOW) sentAt.first() + WINDOW else Instant.DISTANT_PAST)
                if (until <= now) {
                    sentAt.addLast(now)
                    Duration.ZERO
                } else {
                    until - now
                }
            }
            if (wait == Duration.ZERO) return
            delay(wait + 50.milliseconds)
        }
    }

    /** 按歌名、歌手搜，歌名和歌手都对得上的那条。 */
    private suspend fun searchSong(song: SongRef): ItunesRow? {
        val names = artistNames(song.artist)
        // 日本区把欧美歌手写成片假名，对不上；拉丁字母的歌手到美国区查。
        val japanese = hasJapanese(song.artist)
        val rows = ask(
            "search",
            "term" to "${bareName(song.title)} ${names.getOrNull(1) ?: names.firstOrNull().orEmpty()}".trim(),
            "entity" to "song",
            "country" to if (japanese) "jp" else "us",
            "lang" to if (japanese) "ja_jp" else "en_us",
            "limit" to "15",
        )
        return pickSong(song.title, song.artist, rows, { it.trackName }, { it.artistName })
    }

    /** Apple Music 上确切的这首歌（歌曲卡「去听完整版」）；没有时为 null，查不成时抛出。和找封面共用每分钟的次数。 */
    suspend fun applePage(song: SongRef): String? {
        if (pausedUntil > clock.now()) error("iTunes: 限速中")
        song.appleId?.let { id ->
            val rows = ask("lookup", "country" to "jp", "id" to id)
            songPage(rows.firstOrNull { "${it.trackId}" == id } ?: rows.firstOrNull())?.let { return it }
        }
        return songPage(searchSong(song))
    }

    @Serializable
    private class Answer(val results: List<ItunesRow> = emptyList())

    private companion object {
        const val STORE = "covers"
        const val API = "https://itunes.apple.com"
        const val MAX_STORED = 800
        const val MAX_PER_WINDOW = 16
        const val MAX_SEARCHES = 2

        /** 一次最多查几个编号（12-23 实测 40 个一批不到一秒，79 个一批会超时）。 */
        const val MAX_BATCH = 40
        val FOUND_FOR = 180.days

        /** 新歌常常过几天才上架，没找到的隔一周再查。 */
        val MISSING_FOR = 7.days
        val TIMEOUT = 12.seconds
        val SETTLE = 350.milliseconds
        val WINDOW = 1.minutes
        val RETRY_LATER = 10.minutes
        val json = Json {
            ignoreUnknownKeys = true
            coerceInputValues = true
        }
    }
}

private val ARTWORK_SIZE = Regex("/\\d+x\\d+bb\\.")
private val TRACKING = Regex("[?&]uo=\\d+")

/** 界面上最大 72dp，三倍屏也够。 */
internal fun artwork(row: ItunesRow): String = row.artworkUrl100.replace(ARTWORK_SIZE, "/300x300bb.")

/** 歌曲页的地址：去掉统计参数；到美国区查的换回日本区（同一首歌各区编号一样）。 */
internal fun songPage(row: ItunesRow?): String? =
    (row?.trackViewUrl ?: row?.collectionViewUrl)?.replace(TRACKING, "")?.replace("music.apple.com/us/", "music.apple.com/jp/")
