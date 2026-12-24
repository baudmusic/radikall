package com.radiko.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.radiko.i18n.AppStrings
import com.radiko.program.ProgramStatus
import com.radiko.program.broadcastClock
import com.radiko.program.broadcastDayKey
import com.radiko.program.statusAt
import com.radiko.search.SearchResults
import com.radiko.station.ProgramEntry
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDate

/** 从哪一档打开的节目主页（搜索结果、排行、收藏的节目、提醒、长按电台的「正在播」）。 */
data class DetailTarget(
    val stationId: String,
    val title: String,
    val performer: String,
    val startAt: String,
    val endAt: String,
    val imageUrl: String?,
)

/** 这一档在这个台一周里的几次播出。 */
internal class DetailAirings(programs: List<ProgramEntry>, title: String, now: Instant) {
    private val key = SearchResults.seriesKey(title)
    val all: List<ProgramEntry> = programs.filter { SearchResults.seriesKey(it.title) == key }.sortedByDescending { it.startAt }
    private val status = all.associateWith { it.statusAt(now) }
    fun statusOf(program: ProgramEntry): ProgramStatus = status.getValue(program)
    val onAir: ProgramEntry? = all.firstOrNull { statusOf(it) == ProgramStatus.OnAir }
    val replayable: List<ProgramEntry> = all.filter { statusOf(it) == ProgramStatus.Replayable }
    val past: List<ProgramEntry> = all.filter { statusOf(it) == ProgramStatus.Replayable || statusOf(it) == ProgramStatus.NotReplayable }
    val upcoming: List<ProgramEntry> = all.filter { statusOf(it) == ProgramStatus.Upcoming }.sortedBy { it.startAt }

    /** 图、时段、主持写的是哪一次：下一次还没播的 > 正在播 > 最近能回听的 > 最近播完的。 */
    val reference: ProgramEntry? = upcoming.firstOrNull() ?: onAir ?: replayable.firstOrNull() ?: past.firstOrNull()

    /** 「每一期」里列的：正在播的，和播过的（新的在上）。 */
    val episodes: List<ProgramEntry> = listOfNotNull(onAir) + past
}

/** 「周一至周四 22:00–24:00」「每周日 14:00–14:55」：同一时刻开始的几次播出按星期写；没有就是 null。 */
internal fun weeklySlot(strings: AppStrings, airings: List<ProgramEntry>, reference: ProgramEntry): String? {
    val refDay = broadcastDayKey(reference.startAt)
    val start = broadcastClock(reference.startAt, refDay)
    val end = broadcastClock(reference.endAt, refDay)
    val weekdays = airings
        .filter { broadcastClock(it.startAt) == start }
        .mapNotNull { dayOfWeek(broadcastDayKey(it.startAt)) }
        .distinct()
        .sortedBy { it.ordinal }
    if (weekdays.isEmpty()) return null
    val time = "$start–$end"
    if (weekdays.size == 1) return strings.weeklyAt(strings.weekdayShort(weekdays.single()), time)
    val consecutive = weekdays.zipWithNext().all { (a, b) -> b.ordinal == a.ordinal + 1 }
    val label = if (consecutive && weekdays.size >= 3) {
        strings.weekdayRange(strings.weekdayShort(weekdays.first()), strings.weekdayShort(weekdays.last()))
    } else {
        strings.weekdayList(weekdays.map(strings::weekdayShort))
    }
    return "$label $time"
}

private fun dayOfWeek(dayKey: String): DayOfWeek? = runCatching {
    LocalDate(dayKey.substring(0, 4).toInt(), dayKey.substring(4, 6).toInt(), dayKey.substring(6, 8).toInt()).dayOfWeek
}.getOrNull()

/** 直播胶囊前面的小圆点（瑠璃）。 */
@Composable
internal fun LiveDot(color: androidx.compose.ui.graphics.Color) {
    Box(modifier = Modifier.size(6.dp).background(color, CircleShape))
}
