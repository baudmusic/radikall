package com.radiko.library

import com.radiko.content.nameKey
import com.radiko.people.Person
import com.radiko.platform.PlatformPreferences
import com.radiko.program.ProgramStatus
import com.radiko.program.parseTokyoCompactTimestamp
import com.radiko.program.tokyoCompactTimestamp
import com.radiko.songs.SongRef
import com.radiko.songs.songKey
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.datetime.Clock
import kotlinx.datetime.Instant
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.minutes

/** 收藏的节目。用台号 + 节目名认同一档；[startAt] 推「每周几、几点」和下一次。时间都是东京时间 yyyyMMddHHmmss。 */
@Serializable
data class FavoriteProgram(
    val stationId: String,
    val title: String,
    val performer: String = "",
    val startAt: String,
    val endAt: String,
    val imageUrl: String? = null,
) {
    val key: String get() = "$stationId|$title"
}

/** 收听记录的一条。直播按台记（「最近听过的台」），回听按台 + 节目开始时刻记，还记着听到哪里（[positionAt]）。 */
@Serializable
data class HistoryEntry(
    val stationId: String,
    val title: String,
    val performer: String = "",
    val imageUrl: String? = null,
    val replay: Boolean,
    val programStartAt: String? = null,
    val programEndAt: String? = null,
    val positionAt: String? = null,
    val listenedAtMillis: Long,
    /** 直播听了多久。 */
    val listenedMillis: Long = 0,
) {
    val key: String get() = if (replay) "R|$stationId|$programStartAt" else "L|$stationId"
}

/**
 * 开播提醒。[weekly] 时提醒过以后自动挪到下一周同一时间（每周开播提醒）。
 * 到点时间 = [startAt] − [leadMinutes]。
 */
@Serializable
data class Reminder(
    val stationId: String,
    val title: String,
    val startAt: String,
    val endAt: String,
    val leadMinutes: Int = 5,
    val weekly: Boolean = false,
    val performer: String = "",
) {
    val id: String get() = "$stationId@$startAt"

    fun fireAt(): Instant? = parseTokyoCompactTimestamp(startAt)?.minus(leadMinutes.minutes)
}

/** 在广播里听到一首歌的那一次：哪个台、哪一期、几点几分。 */
@Serializable
data class HeardAt(
    val stationId: String,
    val programTitle: String,
    val startAt: String,
    val endAt: String,
    val at: String,
)

/** 收藏的歌。用歌名 + 歌手认同一首（写法略有不同也算同一首）。 */
@Serializable
data class SavedSong(
    val title: String,
    val artist: String,
    /** radiko 给的封面；没给的时候为 null，显示时再去找（songs/SongCovers.kt）。 */
    val imageUrl: String? = null,
    val appleId: String? = null,
    /** 新的在前。 */
    val heard: List<HeardAt> = emptyList(),
) {
    val key: String by lazy { songKey(title, artist) }
}

/** 收藏的人。radiko 没有编号的（只在主持人一栏里出现过）[id] 为 null，按名字认。 */
@Serializable
data class SavedPerson(
    val id: String? = null,
    val name: String,
    val imageUrl: String? = null,
    /** 做客别的节目时自动设开播提醒。 */
    val guestAlerts: Boolean = false,
    /** 已经设过提醒的那几次（[Reminder.id]），取消了也不再设第二遍。 */
    val alerted: List<String> = emptyList(),
) {
    val key: String get() = nameKey(name)
}

/** 稍后听里只要一档节目中的一段。 */
@Serializable
data class LaterPart(val title: String, val from: String, val to: String)

/** 稍后听的一档，或者一档里的一段。 */
@Serializable
data class LaterItem(
    val stationId: String,
    val title: String,
    val performer: String = "",
    val imageUrl: String? = null,
    val startAt: String,
    val endAt: String,
    val part: LaterPart? = null,
) {
    val key: String get() = "$stationId@$startAt" + (part?.let { "#${it.from}" } ?: "")
}

@Serializable
data class LibraryState(
    val favoriteStations: List<String> = emptyList(),
    val favoritePrograms: List<FavoriteProgram> = emptyList(),
    val songs: List<SavedSong> = emptyList(),
    val people: List<SavedPerson> = emptyList(),
    val later: List<LaterItem> = emptyList(),
    /** 稍后听：听完一档接着播下一档。 */
    val laterAutoNext: Boolean = true,
    val history: List<HistoryEntry> = emptyList(),
    val reminders: List<Reminder> = emptyList(),
    val recentSearches: List<String> = emptyList(),
)

/**
 * 「我的」里的东西：收藏的电台、节目、歌和人，稍后听，收听记录、开播提醒、最近搜索。都只存在本机（radiko 官网也是这样）。
 * Web 端 webApp/src/library.ts 是同一套规则。
 */
class LibraryRepository(
    private val load: () -> String = { PlatformPreferences.getString(KEY, "") },
    private val save: (String) -> Unit = { PlatformPreferences.putString(KEY, it) },
    private val clock: Clock = Clock.System,
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val _state = MutableStateFlow(decode(load()))
    val state: StateFlow<LibraryState> = _state.asStateFlow()

    /** 提醒有变化时调（排系统闹钟、通知）。 */
    var onRemindersChanged: (List<Reminder>) -> Unit = {}

    private fun decode(text: String): LibraryState =
        if (text.isBlank()) LibraryState() else runCatching { json.decodeFromString(LibraryState.serializer(), text) }.getOrDefault(LibraryState())

    private fun update(transform: (LibraryState) -> LibraryState) {
        // 界面、收听记录、做客提醒会从不同的线程同时改：没抢到就按最新的再来一次，谁的都不丢。
        while (true) {
            val before = _state.value
            val next = transform(before)
            if (next == before) return
            if (!_state.compareAndSet(before, next)) continue
            save(json.encodeToString(LibraryState.serializer(), _state.value))
            if (next.reminders != before.reminders) onRemindersChanged(next.reminders)
            return
        }
    }

    fun toggleFavoriteStation(stationId: String) = update { s ->
        s.copy(favoriteStations = if (stationId in s.favoriteStations) s.favoriteStations - stationId else s.favoriteStations + stationId)
    }

    fun isFavoriteProgram(stationId: String, title: String): Boolean =
        _state.value.favoritePrograms.any { it.stationId == stationId && it.title == title }

    fun toggleFavoriteProgram(program: FavoriteProgram) = update { s ->
        if (s.favoritePrograms.any { it.key == program.key }) {
            s.copy(favoritePrograms = s.favoritePrograms.filterNot { it.key == program.key })
        } else {
            s.copy(favoritePrograms = listOf(program) + s.favoritePrograms)
        }
    }

    /** 移出收藏的电台，返回它原来的位置（撤销时放回去）；本来就没收藏时返回 -1。 */
    fun removeFavoriteStation(stationId: String): Int {
        val index = _state.value.favoriteStations.indexOf(stationId)
        if (index >= 0) update { s -> s.copy(favoriteStations = s.favoriteStations - stationId) }
        return index
    }

    /** 撤销：把电台放回原来的位置。 */
    fun restoreFavoriteStation(stationId: String, index: Int) = update { s ->
        if (stationId in s.favoriteStations) {
            s
        } else {
            s.copy(favoriteStations = s.favoriteStations.toMutableList().apply { add(index.coerceIn(0, size), stationId) })
        }
    }

    /** 移出收藏的节目，返回它原来的位置；没收藏时返回 -1。 */
    fun removeFavoriteProgram(program: FavoriteProgram): Int {
        val index = _state.value.favoritePrograms.indexOfFirst { it.key == program.key }
        if (index >= 0) update { s -> s.copy(favoritePrograms = s.favoritePrograms.filterNot { it.key == program.key }) }
        return index
    }

    /** 撤销：把节目放回原来的位置。 */
    fun restoreFavoriteProgram(program: FavoriteProgram, index: Int) = update { s ->
        if (s.favoritePrograms.any { it.key == program.key }) {
            s
        } else {
            s.copy(favoritePrograms = s.favoritePrograms.toMutableList().apply { add(index.coerceIn(0, size), program) })
        }
    }

    /** 记一次收听：同一条移到最前面，最多留 [MAX_HISTORY] 条。 */
    fun recordListen(entry: HistoryEntry) = update { s ->
        val previous = s.history.firstOrNull { it.key == entry.key }
        val merged = entry.copy(
            positionAt = entry.positionAt ?: previous?.positionAt,
            listenedMillis = maxOf(entry.listenedMillis, previous?.listenedMillis ?: 0),
        )
        s.copy(history = (listOf(merged) + s.history.filterNot { it.key == entry.key }).take(MAX_HISTORY))
    }

    /** 从「继续收听」里拿掉一条，返回它原来的位置；没有时返回 -1。 */
    fun removeHistory(entry: HistoryEntry): Int {
        val index = _state.value.history.indexOfFirst { it.key == entry.key }
        if (index >= 0) update { s -> s.copy(history = s.history.filterNot { it.key == entry.key }) }
        return index
    }

    fun restoreHistory(entry: HistoryEntry, index: Int) = update { s ->
        if (s.history.any { it.key == entry.key }) s else s.copy(history = s.history.inserted(entry, index))
    }

    // ───────────── 歌 ─────────────

    fun isSavedSong(key: String): Boolean = _state.value.songs.any { it.key == key }

    /** 收藏 / 取消收藏一首歌；[heard] 是在哪一期听到的。 */
    fun toggleSong(song: SongRef, heard: HeardAt?) = update { s ->
        if (s.songs.any { it.key == song.key }) {
            s.copy(songs = s.songs.filterNot { it.key == song.key })
        } else {
            s.copy(songs = listOf(SavedSong(song.title, song.artist, song.imageUrl, song.appleId, listOfNotNull(heard))) + s.songs)
        }
    }

    /** 又听到了收藏的歌：记下这一次（没收藏的不记）。 */
    fun noteHeard(songKey: String, heard: HeardAt) {
        val saved = _state.value.songs.firstOrNull { it.key == songKey } ?: return
        if (saved.heard.any { it.stationId == heard.stationId && it.at == heard.at }) return
        update { s ->
            s.copy(songs = s.songs.map { if (it.key == songKey) it.copy(heard = (listOf(heard) + it.heard).sortedByDescending { time -> time.at }.take(MAX_HEARD)) else it })
        }
    }

    /** 移出收藏的歌，返回原来的位置；没收藏时返回 -1。 */
    fun removeSong(song: SavedSong): Int {
        val index = _state.value.songs.indexOfFirst { it.key == song.key }
        if (index >= 0) update { s -> s.copy(songs = s.songs.filterNot { it.key == song.key }) }
        return index
    }

    fun restoreSong(song: SavedSong, index: Int) = update { s -> if (s.songs.any { it.key == song.key }) s else s.copy(songs = s.songs.inserted(song, index)) }

    // ───────────── 人 ─────────────

    fun togglePerson(person: Person) = update { s ->
        val key = nameKey(person.name)
        if (s.people.any { it.key == key }) {
            s.copy(people = s.people.filterNot { it.key == key })
        } else {
            s.copy(people = listOf(SavedPerson(person.id, person.name, person.imageUrl)) + s.people)
        }
    }

    /** 「做客时提醒我」。打开时顺便收藏这个人（不收藏就没有地方记）。 */
    fun setGuestAlerts(person: Person, on: Boolean) = update { s ->
        val key = nameKey(person.name)
        when {
            s.people.any { it.key == key } -> s.copy(people = s.people.map { if (it.key == key) it.copy(guestAlerts = on) else it })
            on -> s.copy(people = listOf(SavedPerson(person.id, person.name, person.imageUrl, guestAlerts = true)) + s.people)
            else -> s
        }
    }

    /** 替这个人的一次做客设好提醒（设过一次的不再设）。 */
    fun alertGuest(name: String, reminder: Reminder) = update { s ->
        val saved = s.people.firstOrNull { it.key == nameKey(name) }
        if (saved == null || !saved.guestAlerts || reminder.id in saved.alerted) {
            s
        } else {
            s.copy(
                people = s.people.map { if (it === saved) it.copy(alerted = (listOf(reminder.id) + it.alerted).take(MAX_ALERTED)) else it },
                reminders = if (s.reminders.any { it.id == reminder.id }) s.reminders else (s.reminders + reminder).sortedBy { it.startAt },
            )
        }
    }

    fun removePerson(person: SavedPerson): Int {
        val index = _state.value.people.indexOfFirst { it.key == person.key }
        if (index >= 0) update { s -> s.copy(people = s.people.filterNot { it.key == person.key }) }
        return index
    }

    fun restorePerson(person: SavedPerson, index: Int) = update { s -> if (s.people.any { it.key == person.key }) s else s.copy(people = s.people.inserted(person, index)) }

    // ───────────── 稍后听 ─────────────

    fun addLater(item: LaterItem) = update { s -> if (s.later.any { it.key == item.key }) s else s.copy(later = s.later + item) }

    /** 移出稍后听，返回原来的位置；本来就不在时返回 -1。 */
    fun removeLater(key: String): Int {
        val index = _state.value.later.indexOfFirst { it.key == key }
        if (index >= 0) update { s -> s.copy(later = s.later.filterNot { it.key == key }) }
        return index
    }

    fun restoreLater(item: LaterItem, index: Int) = update { s -> if (s.later.any { it.key == item.key }) s else s.copy(later = s.later.inserted(item, index)) }

    /** 过了回听期的自动消失。 */
    fun pruneLater() {
        val now = clock.now()
        update { s -> s.copy(later = s.later.filterNot { it.statusAt(now) == ProgramStatus.NotReplayable }) }
    }

    fun setLaterAutoNext(on: Boolean) = update { it.copy(laterAutoNext = on) }

    fun clearHistory() = update { it.copy(history = emptyList()) }

    /** 设一个提醒（同一档已有就替换）。 */
    fun setReminder(reminder: Reminder) = update { s ->
        s.copy(reminders = (s.reminders.filterNot { it.id == reminder.id } + reminder).sortedBy { it.startAt })
    }

    fun removeReminder(id: String) = update { s -> s.copy(reminders = s.reminders.filterNot { it.id == id }) }

    fun reminderFor(stationId: String, startAt: String): Reminder? =
        _state.value.reminders.firstOrNull { it.stationId == stationId && it.startAt == startAt }

    /** 提醒到点、通知已经发出：每周的挪到下一周，一次性的删掉；也顺便清掉已经过了开播时间的。 */
    fun onReminderFired(id: String) = update { s ->
        val now = clock.now()
        s.copy(
            reminders = s.reminders.mapNotNull { reminder ->
                val start = parseTokyoCompactTimestamp(reminder.startAt) ?: return@mapNotNull null
                when {
                    reminder.id != id && start > now -> reminder
                    reminder.weekly -> reminder.nextWeek(now)
                    else -> null
                }
            }.sortedBy { it.startAt },
        )
    }

    fun addRecentSearch(query: String) = update { s ->
        val q = query.trim()
        if (q.isEmpty()) s else s.copy(recentSearches = (listOf(q) + s.recentSearches.filterNot { it == q }).take(MAX_RECENT_SEARCHES))
    }

    fun removeRecentSearch(query: String) = update { s -> s.copy(recentSearches = s.recentSearches - query) }

    fun clearRecentSearches() = update { it.copy(recentSearches = emptyList()) }

    companion object {
        const val KEY = "library.v1"
        const val MAX_HISTORY = 40
        const val MAX_RECENT_SEARCHES = 8
        const val MAX_HEARD = 6
        const val MAX_ALERTED = 40
    }
}

private fun <T> List<T>.inserted(item: T, index: Int): List<T> = toMutableList().apply { add(index.coerceIn(0, size), item) }

/** 每周的提醒：挪到 [now] 之后最近的那一周。 */
fun Reminder.nextWeek(now: Instant): Reminder {
    var start = parseTokyoCompactTimestamp(startAt) ?: return this
    var end = parseTokyoCompactTimestamp(endAt) ?: start
    while (start - leadMinutes.minutes <= now) {
        start += 7.days
        end += 7.days
    }
    return copy(startAt = tokyoCompactTimestamp(start), endAt = tokyoCompactTimestamp(end))
}

/** 收藏的节目下一次（或这一次正在）播出的开始时刻：按同一星期、同一时间每周推。 */
fun FavoriteProgram.nextStart(now: Instant): Instant? {
    var start = parseTokyoCompactTimestamp(startAt) ?: return null
    val end = parseTokyoCompactTimestamp(endAt) ?: start
    val length = end - start
    while (start + length <= now) start += 7.days
    return start
}
