package com.radiko.genre

import com.radiko.people.showTitle
import com.radiko.platform.PlatformFileStore
import com.radiko.program.AreaDay
import com.radiko.program.AreaDayRepository
import com.radiko.program.TIMEFREE_PAST_DAYS
import com.radiko.program.broadcastDayKey
import com.radiko.program.isReplayableAt
import com.radiko.program.parseTokyoCompactTimestamp
import com.radiko.search.PopularProgram
import com.radiko.search.SearchResults
import com.radiko.station.ProgramEntry
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.datetime.Clock
import kotlinx.datetime.Instant
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** 一次能回听的播出，标好类型。[name]、[series] 是去掉期数、时段以后的节目名，归成一档用，每天到手时算好。 */
@Serializable
data class WeekAiring(
    val stationId: String,
    val title: String,
    val performer: String,
    val startAt: String,
    val endAt: String,
    val imageUrl: String?,
    val type: String,
    val host: String?,
    val name: String,
    val series: String,
) {
    val program get() = PopularProgram(stationId, title, performer, startAt, endAt, imageUrl)
    internal fun isReplayableAt(now: Instant) = ProgramEntry(stationId, title, "", null, startAt, endAt, null, null, null).isReplayableAt(now)
}

/** 名单上的一档。 */
data class GenreShow(
    val key: String,
    val title: String,
    /** 最近一期（拆成几段登记的，是第一段）。 */
    val latest: PopularProgram,
    val type: String,
    val host: String?,
    /** 能回听的有几天的（今天和前 7 天，每周一次的可能正好有两期）。 */
    val days: Int,
) {
    fun idOn(axis: GenreAxis): String? = if (axis == GenreAxis.Type) type else host
}

/** 现在能回听的那几天，从今天往前数。 */
internal fun weekDays(now: Instant): List<String> = (0..TIMEFREE_PAST_DAYS).map { broadcastDayKey(now - it.days) }

/**
 * 一个地区最近 7 天能回听的节目。用的是整天的节目表（[AreaDayRepository]），一天一份、一共八份（今天已经播完的 + 前 7 天）。
 * 前几天的不会再变，精简后存在设备上，第二天再打开只取新的一天。Web 端是 genre/shows.ts。
 */
class WeekRepository(private val areaDays: AreaDayRepository, private val clock: Clock = Clock.System) {
    @Serializable
    private class Saved(val area: String, val days: Map<String, List<WeekAiring>>)

    private val mutex = Mutex()
    private var kept: Saved? = null
    private var today: Triple<AreaDay, String, List<WeekAiring>>? = null

    /** 取不到时抛出。 */
    suspend fun day(areaId: String, dayKey: String): List<WeekAiring> = withContext(Dispatchers.Default) {
        val past = dayKey < broadcastDayKey(clock.now())
        if (past) mutex.withLock { savedFor(areaId).days[dayKey] }?.let { return@withContext it }
        val day = areaDays.get(areaId, dayKey)
        mutex.withLock { today?.takeIf { it.first === day }?.third }?.let { return@withContext it }
        val airings = airingsOf(day)
        mutex.withLock {
            if (past) keep(areaId, dayKey, airings) else today = Triple(day, areaId, airings)
        }
        airings
    }

    /** 只留最近看的那个地区的。 */
    private fun savedFor(areaId: String): Saved {
        kept?.takeIf { it.area == areaId }?.let { return it }
        val stored = runCatching { PlatformFileStore.read(STORE)?.let { json.decodeFromString(Saved.serializer(), it) } }.getOrNull()
        return (stored?.takeIf { it.area == areaId } ?: Saved(areaId, emptyMap())).also { kept = it }
    }

    private fun keep(areaId: String, dayKey: String, airings: List<WeekAiring>) {
        val oldest = weekDays(clock.now()).last()
        val next = Saved(areaId, savedFor(areaId).days.filterKeys { it >= oldest } + (dayKey to airings))
        kept = next
        runCatching { PlatformFileStore.write(STORE, json.encodeToString(Saved.serializer(), next)) }.onFailure { if (it is CancellationException) throw it }
    }

    private companion object {
        const val STORE = "week"
        val json = Json { ignoreUnknownKeys = true }
    }
}

/** 能回听的节目，标好类型。 */
internal fun airingsOf(day: AreaDay): List<WeekAiring> = day.values.flatten().filter { it.entry.timefreeAvailable && !it.offAir }.map { program ->
    val entry = program.entry
    val name = plainTitle(entry.title)
    WeekAiring(
        entry.stationId, entry.title, entry.performer.orEmpty(), entry.startAt, entry.endAt, entry.imageUrl,
        type = Genres.type(program.typeCode), host = Genres.host(program.hostCode), name = name, series = SearchResults.seriesKey(name),
    )
}

/** 节目名后面跟着「11時~11時30分」的，去掉那一段。 */
private val HOURS = Regex("[\\s\\u3000]*\\d+時(?:\\d+分|半)?[\\s\\u3000]*[〜~～-][\\s\\u3000]*(?:\\d+時)?(?:\\d+分|半)?$")
internal fun plainTitle(title: String): String = showTitle(title).replace(HOURS, "").ifEmpty { title }

/** 同一档节目拆成几段登记时，前一段的结束就是后一段的开始。 */
private val JOINED = 1.minutes

/**
 * 同一个台同一个节目合成一档；同一时刻几个台联播的只留一个台。
 * 大家在回听的排最前，其余按最近播出。
 */
internal fun buildShows(days: List<List<WeekAiring>>, popular: List<PopularProgram>, now: Instant): List<GenreShow> {
    val groups = LinkedHashMap<String, MutableList<WeekAiring>>()
    days.forEach { day -> day.forEach { if (it.isReplayableAt(now)) groups.getOrPut("${it.stationId}|${it.series}") { mutableListOf() }.add(it) } }
    val ranks = popular.withIndex().associate { (index, program) -> "${program.stationId}|${SearchResults.seriesKey(plainTitle(program.title))}" to index }
    fun rankOf(key: String) = ranks[key] ?: Int.MAX_VALUE
    val shows = mutableListOf<GenreShow>()
    val sameTime = HashMap<String, Int>()
    groups.forEach { (key, found) ->
        val airings = found.sortedByDescending { it.startAt }
        var first = airings[0]
        for (earlier in airings.drop(1)) {
            val start = parseTokyoCompactTimestamp(first.startAt) ?: break
            val end = parseTokyoCompactTimestamp(earlier.endAt) ?: break
            if ((start - end).absoluteValue > JOINED || broadcastDayKey(earlier.startAt) != broadcastDayKey(first.startAt)) break
            first = earlier
        }
        val show = GenreShow(
            key = key,
            title = first.name,
            latest = first.program,
            // 有的只在某一天标了类型。
            type = if (first.type != Genres.OTHER) first.type else airings.firstOrNull { it.type != Genres.OTHER }?.type ?: first.type,
            host = first.host ?: airings.firstNotNullOfOrNull { it.host },
            days = airings.map { broadcastDayKey(it.startAt) }.toSet().size,
        )
        val twin = "${first.series}@${first.startAt}"
        val at = sameTime[twin]
        if (at == null) {
            sameTime[twin] = shows.size
            shows += show
        } else if (rankOf(key) < rankOf(shows[at].key)) {
            shows[at] = show
        }
    }
    return shows.sortedWith(compareBy<GenreShow> { rankOf(it.key) }.thenByDescending { it.latest.startAt })
}
