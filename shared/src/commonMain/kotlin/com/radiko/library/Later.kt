package com.radiko.library

import com.radiko.program.ProgramStatus
import com.radiko.program.parseTokyoCompactTimestamp
import com.radiko.program.programStatus
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.minutes
import kotlinx.datetime.Instant

/*
 * 稍后听：怎么排、听到了哪里、还要听多久。和 Web 端 library.ts 后半、later/LaterList.tsx 是同一套规则。
 */

fun LaterItem.statusAt(now: Instant): ProgramStatus = programStatus(startAt, endAt, now)

/** 回听听到一半的那几档（开头、结尾各留一分钟的余地）。 */
fun HistoryEntry.isHalfHeard(now: Instant): Boolean {
    val from = programStartAt ?: return false
    val to = programEndAt ?: return false
    if (!replay || programStatus(from, to, now) != ProgramStatus.Replayable) return false
    val start = parseTokyoCompactTimestamp(from) ?: return false
    val end = parseTokyoCompactTimestamp(to) ?: return false
    val at = positionAt?.let(::parseTokyoCompactTimestamp) ?: return false
    return at - start > 1.minutes && end - at > 1.minutes
}

/**
 * 稍后听的顺序：现在能听的在前，快到期的排最前；还没播的在后。
 * 加了就一定列出来，听到一半的也列（只留在「继续收听」里的话，看着就像没加上）。
 */
fun LibraryState.laterQueue(now: Instant): List<LaterItem> = later
    .filter { it.statusAt(now) != ProgramStatus.NotReplayable }
    .sortedWith(compareBy({ if (it.statusAt(now) == ProgramStatus.Replayable) 0 else 1 }, { it.startAt }))

/** 稍后听的这一档以前听到了哪里（yyyyMMddHHmmss）；没听过、快听完了、只加了其中一段的为 null。 */
fun LibraryState.laterResumeAt(item: LaterItem, now: Instant): String? {
    if (item.part != null) return null
    return history.firstOrNull { it.replay && it.stationId == item.stationId && it.programStartAt == item.startAt }?.takeIf { it.isHalfHeard(now) }?.positionAt
}

private fun minutesBetween(from: String, to: String): Int {
    val start = parseTokyoCompactTimestamp(from) ?: return 0
    val end = parseTokyoCompactTimestamp(to) ?: return 0
    return ((end - start).inWholeSeconds / 60.0).roundToInt().coerceAtLeast(1)
}

/** 多长（分钟）：整档按节目，一段按那一段。 */
val LaterItem.minutes: Int get() = part?.let { minutesBetween(it.from, it.to) } ?: minutesBetween(startAt, endAt)

/** 还要听多久（分钟）：听到一半的只算剩下的。 */
fun LibraryState.minutesToGo(item: LaterItem, now: Instant): Int = laterResumeAt(item, now)?.let { minutesBetween(it, item.endAt) } ?: item.minutes
