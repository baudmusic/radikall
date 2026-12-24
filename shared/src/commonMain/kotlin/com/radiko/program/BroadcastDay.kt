package com.radiko.program

import com.radiko.station.ProgramEntry
import kotlin.time.Duration.Companion.days
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.seconds
import kotlinx.datetime.Instant

/*
 * radiko 的「播出日」：从东京时间 05:00 到次日 05:00。
 *
 * - 节目表按播出日分天，深夜的节目写成 24:00、25:00……（和 radiko、各电台官网的节目表一致）。
 * - 回听期限也按播出日整天算：今天和往前 7 个播出日都能听，更早的 radiko 返回 403
 *   （实测，见 docs/timefree-feasibility.md 第 3 节）。
 *
 * 时刻都用 radiko 的 yyyyMMddHHmmss（东京时间）。日本没有夏令时，按固定偏移计算即可。
 * Web 端 webApp/src/broadcastDay.ts 是同一套规则。
 */

/** 播出日的换日时刻：东京时间 05:00。 */
const val BROADCAST_DAY_START_HOUR = 5

/** 免费回听能听到往前几个播出日（不含今天）。 */
const val TIMEFREE_PAST_DAYS = 7

/** 某个时刻属于哪个播出日，返回 yyyyMMdd。格式不对时退回日历日期。 */
fun broadcastDayKey(compactTimestamp: String): String {
    val instant = parseTokyoCompactTimestamp(compactTimestamp) ?: return compactTimestamp.take(8)
    return broadcastDayKey(instant)
}

fun broadcastDayKey(instant: Instant): String =
    tokyoCompactTimestamp(instant - BROADCAST_DAY_START_HOUR.hours).take(8)

/**
 * 时刻在某个播出日里的写法：当天 05:00–23:59 照常写；跨到次日的 00:00–05:00 写成 24:00–29:00。
 * [dayKey] 一般传节目开始时刻所属的播出日，这样结束时间也按同一天来写（03:00–05:00 那档写成 27:00–29:00）。
 */
fun broadcastClock(compactTimestamp: String, dayKey: String = broadcastDayKey(compactTimestamp)): String {
    if (compactTimestamp.length < 12) return compactTimestamp
    val hour = compactTimestamp.substring(8, 10).toIntOrNull() ?: return compactTimestamp
    val minute = compactTimestamp.substring(10, 12)
    val shown = if (compactTimestamp.take(8) > dayKey) hour + 24 else hour
    return "${shown.toString().padStart(2, '0')}:$minute"
}

/** 现在还能回听的最早一个播出日（yyyyMMdd）。 */
fun oldestReplayableDay(now: Instant): String =
    broadcastDayKey(now - TIMEFREE_PAST_DAYS.days)

/** 节目相对于「现在」的四种状态，节目表、播出日志、播放页都按它显示。 */
enum class ProgramStatus {
    /** 已经播完，在回听期限内，radiko 也没标记不能回听。 */
    Replayable,

    /** 已经播完，但超出回听期限，或者 radiko 标记不能回听（ts_in_ng ≠ 0）。 */
    NotReplayable,

    /** 正在播。 */
    OnAir,

    /** 还没开始。 */
    Upcoming,
}

fun ProgramEntry.statusAt(now: Instant): ProgramStatus = programStatus(startAt, endAt, now, timefreeAvailable)

/** 只知道起止时刻时（收藏的歌、稍后听、搜索结果）也能算；[timefreeAvailable] 不知道就当可以回听。 */
fun programStatus(startAt: String, endAt: String, now: Instant, timefreeAvailable: Boolean = true): ProgramStatus {
    val start = parseTokyoCompactTimestamp(startAt)
    val end = parseTokyoCompactTimestamp(endAt)
    return when {
        start != null && now < start -> ProgramStatus.Upcoming
        end != null && now < end -> ProgramStatus.OnAir
        end != null && timefreeAvailable && broadcastDayKey(startAt) >= oldestReplayableDay(now) -> ProgramStatus.Replayable
        else -> ProgramStatus.NotReplayable
    }
}

/** 这档节目现在能不能回听：已经播完、所属播出日在回听期限内、radiko 没标记不能回听。 */
fun ProgramEntry.isReplayableAt(now: Instant): Boolean {
    val end = parseTokyoCompactTimestamp(endAt) ?: return false
    if (end > now || !timefreeAvailable) return false
    return broadcastDayKey(startAt) >= oldestReplayableDay(now)
}

/** 离直播点太近（radiko 的音频还没出来）就不能追着听。 */
private val CHASE_MARGIN = 30.seconds

/** 从节目里的 [at] 那一刻开始听，行不行：播完了还在回听期里，或者正在播、那一刻已经过去了。 */
fun canListenFrom(startAt: String, endAt: String, at: String, now: Instant): Boolean = when (programStatus(startAt, endAt, now)) {
    ProgramStatus.Replayable -> true
    ProgramStatus.OnAir -> parseTokyoCompactTimestamp(at)?.let { it < now - CHASE_MARGIN } == true
    else -> false
}

/** 这档节目的回听到什么时候为止：第 8 个播出日的 05:00（和 radiko 给的到期时间一致）。格式不对时为 null。 */
fun replayExpiresAt(startAt: String): Instant? =
    parseTokyoCompactTimestamp(broadcastDayKey(startAt) + "050000")?.plus((TIMEFREE_PAST_DAYS + 1).days)

/** 还能听几个播出日（今天算一天）。 */
fun replayDaysLeft(startAt: String, now: Instant): Int {
    val expires = replayExpiresAt(startAt) ?: return 0
    val today = parseTokyoCompactTimestamp(broadcastDayKey(now) + "050000") ?: return 0
    return ((expires - today).inWholeHours / 24.0).roundToInt().coerceIn(1, TIMEFREE_PAST_DAYS + 1)
}

/** 一个播出日的节目，按开始时间排好。 */
data class BroadcastDayPrograms(
    val dayKey: String,
    val programs: List<ProgramEntry>,
)

/** 按播出日分组，日期从早到晚，每天的节目按开始时间排好。 */
fun List<ProgramEntry>.groupByBroadcastDay(): List<BroadcastDayPrograms> =
    groupBy { broadcastDayKey(it.startAt) }
        .toList()
        .sortedBy { it.first }
        .map { (dayKey, programs) -> BroadcastDayPrograms(dayKey, programs.sortedBy { it.startAt }) }

/** 带 +09:00 的 ISO 时间（2026-11-20T06:00:00+09:00），radiko 歌曲接口按时间段查询时用。 */
fun tokyoIsoTimestamp(instant: Instant): String {
    val t = tokyoCompactTimestamp(instant)
    return "${t.substring(0, 4)}-${t.substring(4, 6)}-${t.substring(6, 8)}" +
        "T${t.substring(8, 10)}:${t.substring(10, 12)}:${t.substring(12, 14)}+09:00"
}
