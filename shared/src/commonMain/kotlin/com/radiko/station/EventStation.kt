package com.radiko.station

import com.radiko.program.broadcastDayKey
import com.radiko.program.parseTokyoCompactTimestamp
import kotlinx.datetime.Instant

/**
 * radiko 的活动直播频道（OC1）：平时整天都是一条「※配信期間外です」，有活动的那天才有真节目。
 * 那天才把它列出来，排在最前面；活动结束就收起来。首页取「现在在播」时顺带有它的「当前 + 下一档」，不用多发请求。
 * 和 Web 端 eventStation.ts 是同一套规则。
 */
internal val eventStation = Station(
    id = "OC1",
    name = "radikoオリジナルチャンネル",
    areaIds = PrefectureData.allPrefectures.map { it.id },
    eventOnly = true,
)

private val NO_EVENT = Regex("配信期間外|放送休止")

/** 今天（播出日）还有没播完的真节目。 */
internal fun hasEventToday(programs: List<ProgramEntry>?, now: Instant): Boolean = programs.orEmpty().any { program ->
    !NO_EVENT.containsMatchIn(program.title) && broadcastDayKey(program.startAt) == broadcastDayKey(now) && parseTokyoCompactTimestamp(program.endAt)?.let { it > now } == true
}

/** 去掉今天没有活动的频道；有活动的排到最前面。 */
internal fun List<Station>.withEvents(isOn: (Station) -> Boolean): List<Station> {
    if (none { it.eventOnly }) return this
    val (events, others) = partition { it.eventOnly }
    return events.filter(isOn) + others
}
