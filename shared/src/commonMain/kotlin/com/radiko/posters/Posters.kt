package com.radiko.posters

import com.radiko.content.CONTENT_BASE
import com.radiko.content.RadikoContentRepository
import com.radiko.content.RawRecord
import com.radiko.content.RawRecordAnswer
import com.radiko.content.RawRecordList
import com.radiko.platform.PlatformFileStore
import com.radiko.podcast.PodcastRepository
import com.radiko.search.PopularProgram
import io.ktor.http.encodeURLPathPart
import kotlin.time.Duration.Companion.hours
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.datetime.Clock
import kotlinx.datetime.Instant
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive

/*
 * radiko 首页的海报和它们背后的特集。海报的名单、顺序、图片都直接向 radiko 要，它换了这里就跟着换。
 * 官方名单里混着推广：只留通向播客和特集的，其余的（别的网站、商城、加好友）去掉。Web 端是 posters/api.ts。
 */

@Serializable
enum class PosterKind { Special, Channel, Episode }

@Serializable
data class Poster(
    val id: String,
    val imageUrl: String,
    val kind: PosterKind,
    /** 特集、播客、单集的编号。 */
    val target: String,
    /** 官方给海报写的一句话。 */
    val name: String,
    /** 侧脊上竖着写的短名字。 */
    val spine: String,
)

private val LINK = Regex("^(?:radiko|https)://radiko\\.jp/(specialties|podcast/channels|podcast/episodes)/([\\w-]+)/?(?:[?#].*)?$")
private val SPACES = Regex("[\\s\\u3000\\u00a0\\uFEFF]+")
private fun tidy(text: String) = text.replace(SPACES, " ").trim()

/** 官方的链接写成 App 用的 radiko://radiko.jp/…；认不出来的都当推广。 */
internal fun posterLink(url: String): Pair<PosterKind, String>? = LINK.find(url)?.let { match ->
    val kind = when (match.groupValues[1]) {
        "specialties" -> PosterKind.Special
        "podcast/channels" -> PosterKind.Channel
        else -> PosterKind.Episode
    }
    kind to match.groupValues[2]
}

private val CLICHES = listOf("^もっと", "[!！。]+$", "を(?:ラジオでも)?(?:もっと)?楽しもう$", "をご紹介$", "(?:(?:関連)?番組)?特集(?:ページ)?$").map(::Regex)

/** 侧脊放不下整句话：去掉「もっと」「をラジオでも楽しもう」「特集」这些套话。 */
internal fun shortName(text: String): String = CLICHES.fold(tidy(text)) { name, part -> name.replace(part, "") }.trim().ifEmpty { tidy(text) }

/** 一个特集。 */
class Special(val id: String, val title: String, val description: String, val sections: List<SpecialSection>)

class SpecialSection(val title: String, val description: String, val items: List<SpecialItem>)

sealed interface SpecialItem {
    val id: String

    /** 一个节目：最近能回听的一期另外问（[PosterRepository.show]）。 */
    data class Show(override val id: String, val note: String) : SpecialItem
    data class Podcast(override val id: String, val note: String) : SpecialItem
    /** 指定的某一次播出。 */
    data class Airing(override val id: String) : SpecialItem
    data class Person(override val id: String, val imageUrl: String?) : SpecialItem
}

/** 特集里的一个节目：最近的一期，和它的名字、图。一期都找不到时 [program] 为 null。 */
class SpecialShow(val title: String, val imageUrl: String?, val program: PopularProgram?, val timefreeAvailable: Boolean)

class PosterRepository(
    private val content: RadikoContentRepository,
    private val podcasts: PodcastRepository,
    private val clock: Clock = Clock.System,
) {
    @Serializable
    data class Shelf(
        val at: Long = 0,
        val list: List<Poster> = emptyList(),
        /** 抽出来看过的，不再点红点。只记还在架子上的。 */
        val seen: Set<String> = emptySet(),
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val mutex = Mutex()
    private val _shelf = MutableStateFlow(Shelf())
    val shelf: StateFlow<Shelf> = _shelf
    private var restored = false

    /** 上次的名单先摆出来，过了几小时再问 radiko 一次。连不上时架子保持原样；一直没有就不出现。 */
    suspend fun refresh() = withContext(Dispatchers.Default) {
        mutex.withLock {
            if (!restored) {
                restored = true
                runCatching { PlatformFileStore.read(STORE)?.let { json.decodeFromString(Shelf.serializer(), it) } }.getOrNull()?.let { _shelf.value = it }
            }
            val now = clock.now().toEpochMilliseconds()
            if (now - _shelf.value.at in 0 until FRESH.inWholeMilliseconds) return@withLock
            val list = quietly { ask(_shelf.value.list) } ?: return@withLock
            _shelf.update { Shelf(now, list.take(MOST), it.seen.filter { id -> list.any { poster -> poster.id == id } }.toSet()) }
            save()
        }
    }

    /** 不管记着的多新都问一次；取不到时抛出。 */
    internal suspend fun refreshNow() {
        val list = ask(_shelf.value.list)
        _shelf.update { it.copy(at = clock.now().toEpochMilliseconds(), list = list.take(MOST)) }
    }

    fun markSeen(id: String) {
        if (id in _shelf.value.seen) return
        _shelf.update { it.copy(seen = it.seen + id) }
        scope.async { save() }
    }

    private fun save() {
        runCatching { PlatformFileStore.write(STORE, json.encodeToString(Shelf.serializer(), _shelf.value)) }
    }

    /** [known]：上次的名单。同一张海报的名字问过一次就记着。没拿到和「现在一张也没有」是两回事：前一种抛出。 */
    private suspend fun ask(known: List<Poster>): List<Poster> = coroutineScope {
        val banners = content.getJson("$CONTENT_BASE/contents/home_banners", RawBanners.serializer())?.homeBanners ?: error("没拿到首页海报")
        banners.sortedBy { it.displayOrder?.content?.toIntOrNull() ?: 0 }.map { banner ->
            async {
                val (kind, target) = posterLink(banner.url) ?: return@async null
                if (banner.id.isEmpty() || !banner.imageUrl.startsWith("https://")) return@async null
                val name = tidy(banner.name)
                val spine = known.firstOrNull { it.id == banner.id && it.name == name }?.spine ?: quietly { spineOf(kind, target, name) } ?: shortName(name)
                Poster(banner.id, banner.imageUrl, kind, target, name, spine)
            }
        }.awaitAll().filterNotNull()
    }

    private suspend fun spineOf(kind: PosterKind, target: String, name: String): String = when (kind) {
        PosterKind.Channel -> podcasts.channel(target)?.title?.ifEmpty { null } ?: name
        PosterKind.Episode -> podcasts.episode(target)?.channelTitle?.ifEmpty { null } ?: name
        // 海报自己的名字够短就用它（「年間ランキング2026」），不然用特集的标题。
        PosterKind.Special -> shortName(if (name.length <= BRIEF) name else special(target)?.title?.ifEmpty { null } ?: name)
    }

    // ───────────── 特集 ─────────────

    private val specials = Memo { id ->
        content.getJson("$CONTENT_BASE/contents/specialties/${id.encodeURLPathPart()}", RawSpecialAnswer.serializer())?.specialty?.let { raw ->
            Special(raw.id, tidy(raw.title), tidy(raw.description), raw.sections.map { SpecialSection(tidy(it.title), tidy(it.description), it.items()) }.filter { it.items.isNotEmpty() })
        }
    }

    /** 已经撤下了的为 null；网络出错时抛出。 */
    suspend fun special(id: String): Special? = specials.get(id)
    fun knownSpecial(id: String): Special? = specials.peek(id)?.value

    /**
     * 一个节目最近能回听的一期（[areaId] 的台优先）。停播了一阵的、还没播过的没有：再问一次它登记过的播出，
     * 连播出也没有就只剩名字和图。
     */
    private val shows = Memo { key ->
        val (id, areaId) = key.split("|")
        val season = id.encodeURLPathPart()
        parse(content.getJson("$CONTENT_BASE/programs/r_seasons/$season/latest/chapter_highlights?currentPrefecture=$areaId&timefreeDays=7", RawRecordAnswer.serializer())?.program)
            ?: parse(quietly { content.getJson("$CONTENT_BASE/programs/search_with_explicit_keys?rSeasonId=$season", RawRecordList.serializer()) }?.programs?.firstOrNull())
            ?: content.getJson("$CONTENT_BASE/r_seasons/$season", RawSeasonArtAnswer.serializer())?.rSeason?.let { SpecialShow(tidy(it.rSeasonName), it.backgroundImageUrl.ifEmpty { null }, null, false) }
    }

    suspend fun show(id: String, areaId: String): SpecialShow? = shows.get("$id|$areaId")
    fun knownShow(id: String, areaId: String): SpecialShow? = shows.peek("$id|$areaId")?.value

    private val airings = Memo { id -> parse(content.getJson("$CONTENT_BASE/programs/${id.encodeURLPathPart()}", RawRecordAnswer.serializer())?.program) }
    suspend fun airing(id: String): SpecialShow? = airings.get(id)
    fun knownAiring(id: String): SpecialShow? = airings.peek(id)?.value

    private suspend fun parse(raw: RawRecord?): SpecialShow? {
        val program = raw?.let { content.airing(it) } ?: return null
        return SpecialShow(program.title, program.imageUrl, program, (raw.blackout?.tsInNg ?: 0) == 0)
    }

    private class Known<T>(val at: Instant, val value: T)

    /** 取到过的留一小时；正在取的合成一次；出错的不记。同时最多取 6 个：一个特集能有几十个节目。 */
    private inner class Memo<T>(private val load: suspend (String) -> T) {
        private val lock = Mutex()
        private val known = MutableStateFlow(emptyMap<String, Known<T>>())
        private val running = HashMap<String, Deferred<T>>()

        fun peek(key: String): Known<T>? = known.value[key]

        suspend fun get(key: String): T {
            peek(key)?.takeIf { clock.now() - it.at < KEEP }?.let { return it.value }
            val task = lock.withLock {
                running.getOrPut(key) {
                    scope.async {
                        try {
                            gate.withPermit { load(key) }.also { value -> known.update { it + (key to Known(clock.now(), value)) } }
                        } finally {
                            lock.withLock { running.remove(key) }
                        }
                    }
                }
            }
            return task.await()
        }
    }

    private val gate = Semaphore(PARALLEL)

    private suspend fun <T> quietly(run: suspend () -> T): T? = try {
        run()
    } catch (error: CancellationException) {
        throw error
    } catch (_: Exception) {
        null
    }

    private companion object {
        const val STORE = "posters"
        /** 架子放不下太多。 */
        const val MOST = 9
        const val BRIEF = 12
        const val PARALLEL = 6
        /** 一张海报一般挂一两周：几小时问一次就够。 */
        val FRESH = 3.hours
        val KEEP = 1.hours
        val json = Json { ignoreUnknownKeys = true }
    }
}

// ───────────── 接口原样 ─────────────

@Serializable
private class RawBanners(val homeBanners: List<RawBanner>? = null)

@Serializable
private class RawBanner(val id: String = "", val name: String = "", val url: String = "", val imageUrl: String = "", /** 有时是数字，有时是字符串。 */ val displayOrder: JsonPrimitive? = null)

@Serializable
private class RawSpecialAnswer(val specialty: RawSpecial? = null)

@Serializable
private class RawSpecial(val id: String = "", val title: String = "", val description: String = "", val sections: List<RawSection> = emptyList())

@Serializable
private class RawItems(val items: List<RawItem> = emptyList())

@Serializable
private class RawItem(val type: String = "", val id: String = "", val recommendationText: String = "", val eventId: String = "", val actorKey: String = "", val imageUrl: String = "")

@Serializable
private class RawSection(
    val title: String = "",
    val description: String = "",
    val radikontents: RawItems? = null,
    val radikontentsLatest: RawItems? = null,
    val event: RawItems? = null,
    val personality: RawItems? = null,
) {
    fun items(): List<SpecialItem> = event?.items.orEmpty().filter { it.eventId.isNotEmpty() }.map { SpecialItem.Airing(it.eventId) } +
        (radikontents?.items.orEmpty() + radikontentsLatest?.items.orEmpty()).mapNotNull {
            when {
                it.id.isEmpty() -> null
                it.type == "R_SEASON" -> SpecialItem.Show(it.id, tidy(it.recommendationText))
                it.type == "PODCAST_CHANNEL" -> SpecialItem.Podcast(it.id, tidy(it.recommendationText))
                else -> null
            }
        } +
        personality?.items.orEmpty().filter { it.actorKey.isNotEmpty() }.map { SpecialItem.Person(it.actorKey, it.imageUrl.ifEmpty { null }) }
}

@Serializable
private class RawSeasonArtAnswer(val rSeason: RawSeasonArt? = null)

@Serializable
private class RawSeasonArt(val rSeasonName: String = "", val backgroundImageUrl: String = "")
