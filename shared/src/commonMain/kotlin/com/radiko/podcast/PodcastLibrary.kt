package com.radiko.podcast

import com.radiko.library.LaterItem
import com.radiko.library.LibraryState
import com.radiko.library.laterQueue
import com.radiko.library.statusAt
import com.radiko.platform.PlatformPreferences
import com.radiko.program.ProgramStatus
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.days
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.datetime.Clock
import kotlinx.datetime.Instant
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** 听过的一集：存着能单独显示的资料，「我的」里不用再去问 radiko。 */
@Serializable
data class HeardEpisode(
    val id: String,
    val channelId: String,
    val title: String,
    val channelTitle: String,
    val imageUrl: String?,
    /** 听到第几秒。 */
    val at: Int,
    val duration: Int,
    /** 听完过。 */
    val done: Boolean,
    /** 最后一次听的时刻。 */
    val heardAt: Long,
) {
    /** 听到了几分之几。 */
    val fraction: Float get() = if (done && at == 0) 1f else min(1f, at.toFloat() / duration)
}

/** 收藏的播客。 */
@Serializable
data class SavedPodcast(
    val id: String,
    val title: String,
    val stationName: String,
    val imageUrl: String?,
    /** 最新的一集；还没查过为 null。 */
    val latest: Episode? = null,
    /** 上次查更新的时刻。 */
    val checkedAt: Long,
    /** 这个时刻以前发布的不算「更新」：收藏那一刻，或者用户划掉的那一集。 */
    val newSince: Long,
    /** 有新的一集时提醒。 */
    val alerts: Boolean = false,
) {
    val ref: ChannelRef get() = ChannelRef(id, title, stationName, imageUrl)
}

@Serializable
data class PodcastState(
    val heard: Map<String, HeardEpisode> = emptyMap(),
    val speed: Float = 1f,
    /** 放完一集接着放同一个播客更新的那集。 */
    val autoNext: Boolean = true,
    /** 新收藏的在前。 */
    val saved: List<SavedPodcast> = emptyList(),
    /** 稍后听的单集，先加的在前。 */
    val later: List<Episode> = emptyList(),
) {
    fun savedOf(id: String): SavedPodcast? = saved.firstOrNull { it.id == id }
    fun isLater(id: String): Boolean = later.any { it.id == id }
}

/** 最多记这么多集，超过时先忘掉最久没听的。 */
private const val MAX_HEARD = 300

/** 离结尾这么近就算听完了；开头这么短不算听过。 */
private const val DONE_LEFT_SEC = 30
private const val MIN_HEARD_SEC = 15

/** 「继续收听」里的播客不会过期：这么久没碰过的就不列了。 */
private val RESUME = 30.days

/**
 * 播客记在这台设备上的东西：每一集听到哪里、播放速度、听完接不接着放，收藏的播客，稍后听的单集。
 * 和 Web 端 podcast/memory.ts 是同一套规则。
 */
class PodcastLibrary(
    private val load: () -> String = { PlatformPreferences.getString(KEY, "") },
    private val save: (String) -> Unit = { PlatformPreferences.putString(KEY, it) },
    private val clock: Clock = Clock.System,
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val _state = MutableStateFlow(load().takeIf { it.isNotBlank() }?.let { runCatching { json.decodeFromString(PodcastState.serializer(), it) }.getOrNull() } ?: PodcastState())
    val state: StateFlow<PodcastState> = _state.asStateFlow()

    private fun update(transform: (PodcastState) -> PodcastState) {
        while (true) {
            val before = _state.value
            val next = transform(before)
            if (next == before) return
            if (!_state.compareAndSet(before, next)) continue
            save(json.encodeToString(PodcastState.serializer(), _state.value))
            return
        }
    }

    private fun now() = clock.now().toEpochMilliseconds()

    fun setSpeed(speed: Float) = update { it.copy(speed = speed) }
    fun setAutoNext(on: Boolean) = update { it.copy(autoNext = on) }

    /** 记下听到第几秒。刚点开没听几秒的不记，免得「没听完的」里全是点错的。 */
    fun note(episode: Episode, title: String, at: Double, ended: Boolean = false) = update { s ->
        val before = s.heard[episode.id]
        if (before == null && at < MIN_HEARD_SEC && !ended) return@update s
        val done = ended || at >= episode.durationSec - DONE_LEFT_SEC
        val item = HeardEpisode(
            id = episode.id,
            channelId = episode.channelId,
            title = title,
            channelTitle = episode.channelTitle,
            imageUrl = episode.thumbUrl,
            at = if (done) 0 else max(0, at.roundToInt()),
            duration = episode.durationSec,
            done = done || (before?.done == true && at < MIN_HEARD_SEC),
            heardAt = now(),
        )
        val heard = s.heard + (episode.id to item)
        s.copy(heard = if (heard.size <= MAX_HEARD) heard else heard.values.sortedByDescending { it.heardAt }.take(MAX_HEARD).associateBy { it.id })
    }

    /** 接着听的话从第几秒开始：没听过、听完了的从头。 */
    fun resumeAt(id: String): Double = (_state.value.heard[id]?.at ?: 0).toDouble()

    /** 从「继续收听」里拿掉：忘掉听到哪里。返回原来的记录。 */
    fun forget(id: String): HeardEpisode? = _state.value.heard[id]?.also { update { s -> s.copy(heard = s.heard - id) } }
    fun restoreHeard(item: HeardEpisode) = update { it.copy(heard = it.heard + (item.id to item)) }

    // ───────────── 收藏 ─────────────

    /** 收藏（已经收藏过就什么都不做）。以前发布的不算更新，所以不用马上去查。 */
    fun save(channel: ChannelRef) = update { s ->
        if (s.savedOf(channel.id) != null) s
        else s.copy(saved = listOf(SavedPodcast(channel.id, channel.title, channel.stationName, channel.imageUrl, checkedAt = now(), newSince = now())) + s.saved)
    }

    /** 取消收藏，返回它和原来的位置（撤销时放回去）；没收藏时返回 null。 */
    fun unsave(id: String): Pair<SavedPodcast, Int>? {
        val index = _state.value.saved.indexOfFirst { it.id == id }
        if (index < 0) return null
        val item = _state.value.saved[index]
        update { s -> s.copy(saved = s.saved.filterNot { it.id == id }) }
        return item to index
    }

    fun restoreSaved(item: SavedPodcast, index: Int) = update { s -> if (s.savedOf(item.id) != null) s else s.copy(saved = s.saved.inserted(item, index)) }

    private fun change(id: String, change: (SavedPodcast) -> SavedPodcast) = update { s -> s.copy(saved = s.saved.map { if (it.id == id) change(it) else it }) }
    fun setAlerts(id: String, on: Boolean) = change(id) { it.copy(alerts = on) }
    fun setNewSince(id: String, at: Long) = change(id) { it.copy(newSince = at) }

    /** 查过更新了。[latest] 为 null 是没问到、没有。 */
    fun noteLatest(id: String, latest: Episode?, checkedAt: Long) = change(id) { it.copy(latest = latest?.slim() ?: it.latest, checkedAt = checkedAt) }

    // ───────────── 稍后听 ─────────────

    fun addLater(episode: Episode) = update { s -> if (s.isLater(episode.id)) s else s.copy(later = s.later + episode.slim()) }

    /** 返回移走的那一集原来的位置；本来就不在里面时返回 -1。 */
    fun removeLater(id: String): Int = _state.value.later.indexOfFirst { it.id == id }.also { index -> if (index >= 0) update { s -> s.copy(later = s.later.filterNot { it.id == id }) } }
    fun restoreLater(episode: Episode, index: Int) = update { s -> if (s.isLater(episode.id)) s else s.copy(later = s.later.inserted(episode.slim(), index)) }

    /** 介绍很长，存的时候不带；要看时再取。 */
    private fun Episode.slim() = copy(description = null)

    companion object {
        private const val KEY = "podcasts.v1"
        val SPEEDS = listOf(1f, 1.2f, 1.5f, 2f, 0.8f)
    }
}

private fun <T> List<T>.inserted(item: T, index: Int): List<T> = toMutableList().apply { add(index.coerceIn(0, size), item) }

class NewEpisode(val podcast: SavedPodcast, val episode: Episode)

/** 收藏的播客里，有新的一集、还没听过的；刚发布的在前面。 */
fun PodcastState.newEpisodes(): List<NewEpisode> = saved
    .mapNotNull { podcast -> podcast.latest?.takeIf { it.publishedAt > podcast.newSince && it.id !in heard }?.let { NewEpisode(podcast, it) } }
    .sortedByDescending { it.episode.publishedAt }

/** 听到一半的，刚听过的在前面。 */
fun PodcastState.halfHeard(now: Instant): List<HeardEpisode> =
    heard.values.filter { !it.done && it.at > 0 && now.toEpochMilliseconds() - it.heardAt < RESUME.inWholeMilliseconds }.sortedByDescending { it.heardAt }

/** 稍后听里广播和播客排在一起：每一项要么是一档回听（或者其中一段），要么是一集播客。 */
sealed interface LaterEntry {
    val key: String

    data class Radio(val item: LaterItem) : LaterEntry {
        override val key get() = item.key
    }

    data class Podcast(val episode: Episode) : LaterEntry {
        override val key get() = "P|${episode.id}"
    }

    /** 播客随时能听；回听要播完了、还没过期。 */
    fun isReady(now: Instant): Boolean = this !is Radio || item.statusAt(now) == ProgramStatus.Replayable
}

/** 会到期的回听在前（快到期的最前），再是不会过期的播客，还没播的在最后。 */
fun laterEntries(library: LibraryState, podcasts: PodcastState, now: Instant): List<LaterEntry> {
    val (ready, waiting) = library.laterQueue(now).map { LaterEntry.Radio(it) }.partition { it.isReady(now) }
    return ready + podcasts.later.map { LaterEntry.Podcast(it) } + waiting
}
