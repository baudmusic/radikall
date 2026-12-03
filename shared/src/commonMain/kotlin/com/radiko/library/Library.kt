package com.radiko.library

import com.radiko.platform.PlatformPreferences
import com.radiko.program.parseTokyoCompactTimestamp
import com.radiko.program.tokyoCompactTimestamp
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

@Serializable
data class LibraryState(
    val favoriteStations: List<String> = emptyList(),
    val favoritePrograms: List<FavoriteProgram> = emptyList(),
    val history: List<HistoryEntry> = emptyList(),
    val reminders: List<Reminder> = emptyList(),
    val recentSearches: List<String> = emptyList(),
)

/**
 * 「我的」里的东西：收藏的电台和节目、收听记录、开播提醒、最近搜索。都只存在本机（radiko 官网也是这样）。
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
        val before = _state.value
        val next = transform(before)
        if (next == before) return
        _state.value = next
        save(json.encodeToString(LibraryState.serializer(), next))
        if (next.reminders != before.reminders) onRemindersChanged(next.reminders)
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
    }
}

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
