package com.radiko.library

import com.radiko.people.PeopleRepository
import com.radiko.platform.PlatformPreferences
import com.radiko.program.parseTokyoCompactTimestamp
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.datetime.Clock
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/** 「做客时提醒我」：App 开着时每 6 小时看一次这些人下周上了谁的节目，替用户设好提前 5 分钟的提醒。 */
class GuestAlerts(
    private val library: LibraryRepository,
    private val people: PeopleRepository,
    private val clock: Clock = Clock.System,
    private val load: () -> String = { PlatformPreferences.getString(KEY, "") },
    private val save: (String) -> Unit = { PlatformPreferences.putString(KEY, it) },
) {
    suspend fun run() {
        library.state.map { state -> state.people.filter { it.guestAlerts }.map { it.name } }.distinctUntilChanged().collectLatest { names ->
            while (names.isNotEmpty()) {
                check(names)
                delay(LOOK_EVERY)
            }
        }
    }

    internal suspend fun check(names: List<String>) {
        val checked = runCatching { Json.decodeFromString(format, load()) }.getOrDefault(emptyMap()).toMutableMap()
        val now = clock.now()
        // 刚打开提醒的人马上查，其余的隔够时间才查。
        for (name in names.filter { now.toEpochMilliseconds() - (checked[it] ?: 0) >= CHECK_EVERY.inWholeMilliseconds }) {
            try {
                for (hit in people.shows(name).filter { it.guest }.flatMap { it.airings }.map { it.hit }) {
                    if ((parseTokyoCompactTimestamp(hit.startAt) ?: continue) - LEAD.minutes <= now) continue
                    library.alertGuest(name, Reminder(hit.stationId, hit.title, hit.startAt, hit.endAt, LEAD, weekly = false, performer = hit.performer))
                }
                checked[name] = now.toEpochMilliseconds()
                save(Json.encodeToString(format, checked.filterKeys { it in names }))
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                // 这次没查到，下次再查。
            }
        }
    }

    private companion object {
        const val KEY = "guestAlerts.checkedAt"
        const val LEAD = 5
        val CHECK_EVERY = 6.hours
        val LOOK_EVERY = 30.minutes
        val format = MapSerializer(String.serializer(), Long.serializer())
    }
}
