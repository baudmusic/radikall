package com.radiko.ui.screens

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.radiko.content.Chapter
import com.radiko.content.ChapterKind
import com.radiko.program.ProgramStatus
import com.radiko.program.broadcastClock
import com.radiko.program.broadcastDayKey
import com.radiko.program.parseTokyoCompactTimestamp
import com.radiko.program.progressAt
import com.radiko.program.statusAt
import com.radiko.program.tokyoCompactTimestamp
import com.radiko.station.OnAirSong
import com.radiko.station.ProgramEntry
import com.radiko.subtitles.engine.MusicSpan
import com.radiko.text.stripHtml
import kotlin.math.ceil
import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDate

/*
 * 播放页和完整节目表用到的纯逻辑，不依赖 Compose，单元测试在 desktopTest 的 PlayerPageModelTest。
 *
 * 两种时间写法：
 * - 播放页（时段、播出日志）按日历日期，深夜写 00:00、01:00（[calendarClock]）；
 * - 完整节目表按 radiko 播出日，05:00 换日，深夜写 24:00、25:00（program/BroadcastDay.kt 的 broadcastClock）。
 */

/** 东京时间 yyyyMMddHHmmss 的「HH:mm」，按日历写法（深夜是 00:00）。格式不对时原样返回。 */
internal fun calendarClock(compactTimestamp: String): String {
    if (compactTimestamp.length < 12) return compactTimestamp
    return "${compactTimestamp.substring(8, 10)}:${compactTimestamp.substring(10, 12)}"
}

/** yyyyMMdd → LocalDate；格式不对时返回 null。 */
internal fun dayKeyDate(dayKey: String): LocalDate? = runCatching {
    LocalDate(dayKey.substring(0, 4).toInt(), dayKey.substring(4, 6).toInt(), dayKey.substring(6, 8).toInt())
}.getOrNull()

/** 歌曲的开始时刻，东京时间 yyyyMMddHHmmss。radiko 的歌曲接口只给开始时间（displayed_start_time，带 +09:00）。 */
internal val OnAirSong.startCompact: String
    get() = stampDate.filter(Char::isDigit).take(14).padEnd(14, '0')

internal val OnAirSong.startInstant: Instant?
    get() = parseTokyoCompactTimestamp(startCompact)

/** 这首歌是不是在这档节目里开始的。 */
internal fun OnAirSong.startsIn(program: ProgramEntry): Boolean =
    startCompact >= program.startAt && startCompact < program.endAt

/** 这档节目里已经开始播的歌，从早到晚。 */
internal fun songsIn(program: ProgramEntry, songs: List<OnAirSong>, now: Instant? = null): List<OnAirSong> {
    val nowCompact = now?.let(::tokyoCompactTimestamp)
    return songs
        .filter { it.startsIn(program) && (nowCompact == null || it.startCompact <= nowCompact) }
        .distinctBy { it.startCompact + it.title }
        .sortedBy { it.startCompact }
}

/** 进度条上方的歌曲刻度：每首歌开始的位置（0–1）。 */
internal fun songTicks(program: ProgramEntry, songs: List<OnAirSong>): List<Float> {
    val start = parseTokyoCompactTimestamp(program.startAt) ?: return emptyList()
    val end = parseTokyoCompactTimestamp(program.endAt) ?: return emptyList()
    if (end <= start) return emptyList()
    return songs.mapNotNull { song ->
        val at = song.startInstant ?: return@mapNotNull null
        ((at - start) / (end - start)).toFloat().takeIf { it in 0f..1f }
    }
}

/** 回听位置 [at] 正在放的那首：开始时刻不晚于 [at] 的最后一首（[songs] 从早到晚）。 */
internal fun songAt(songs: List<OnAirSong>, at: Instant): OnAirSong? =
    songs.lastOrNull { song -> song.startInstant?.let { it <= at } == true }

/** 「HH:mm:ss」，按日历写法。回听时的位置精确到秒。 */
internal fun calendarClockWithSeconds(at: Instant): String {
    val compact = tokyoCompactTimestamp(at)
    return "${compact.substring(8, 10)}:${compact.substring(10, 12)}:${compact.substring(12, 14)}"
}

/** 从 [now] 到 [compactTimestamp] 还有几分钟（向上取整，不小于 0）。 */
internal fun minutesUntil(compactTimestamp: String, now: Instant): Long? {
    val at = parseTokyoCompactTimestamp(compactTimestamp) ?: return null
    val seconds = (at - now).inWholeSeconds
    return if (seconds <= 0) 0 else (seconds + 59) / 60
}

/** 节目简介：desc 和 info 都是转义过的 HTML，转成纯文本，去掉重复的段落。 */
internal fun programAboutText(program: ProgramEntry?): String =
    listOfNotNull(program?.description, program?.info)
        .map(::stripHtml)
        .filter { it.isNotBlank() }
        .distinct()
        .joinToString("\n\n")

// ---------------------------------------------------------------- 时间轴和字幕

/** 进度条在哪里断开（0–1）：章节的开头，太靠两端的不算。 */
internal fun chapterBreaks(program: ProgramEntry, chapters: List<Chapter>?): List<Float> {
    val start = parseTokyoCompactTimestamp(program.startAt)?.toEpochMilliseconds() ?: return emptyList()
    val end = parseTokyoCompactTimestamp(program.endAt)?.toEpochMilliseconds() ?: return emptyList()
    if (end <= start) return emptyList()
    return chapters.orEmpty().map { (it.start - start).toFloat() / (end - start) }.filter { it > 0.004f && it < 0.996f }
}

/** 章节里歌的时刻和播出日志能差这么多：音乐开始前后这么久以内登记的歌，就当是这一首。 */
private const val SONG_BEFORE_MS = 120_000L
private const val SONG_AFTER_MS = 30_000L

/** 没有章节可以对照时，一首歌登记了这么久以内，才当作「这一刻在放的歌」。 */
internal const val SONG_LENGTH_MS = 5 * 60_000L

/** 谈话章节的开头常常比歌真正放完早一点（量到过 23 秒）：这么久以内，响着的还是前面那首歌。再长就会把栏目的片头音乐也认成它。 */
private const val SONG_TAIL_MS = 30_000L

/**
 * 从歌的中间开始听时，音乐真正的开头不知道在哪：从 [at] 往前找多久以内登记的歌，才算正在响的这首。
 * - 正在音乐章节里，或者它刚过去（点了紧挨着歌的那段谈话，歌还没放完）：找到那个章节的开头为止；
 * - 没有章节、或者谈话刚开头：一首歌的长度；
 * - 谈话已经说了一会儿：多半是垫乐，不往前认，免得把早就放完的歌当成现在的。
 */
private fun reachBack(chapters: List<Chapter>?, at: Long): Long {
    val song = chapters?.lastOrNull { it.kind == ChapterKind.Music && it.start <= at && at < it.end + SONG_TAIL_MS }
    if (song != null) return at - song.start + SONG_BEFORE_MS
    val talk = chapters?.firstOrNull { at >= it.start && at < it.end }
    return if (talk != null && at - talk.start > SONG_TAIL_MS) SONG_BEFORE_MS else SONG_LENGTH_MS
}

/** 正在响的这段音乐是播出日志里的哪首歌；没有登记时为 null。[songs] 从早到晚。 */
internal fun songOfMusic(songs: List<SongAt>, chapters: List<Chapter>?, music: MusicSpan, position: Long): SongAt? {
    val before = if (music.cutStart) reachBack(chapters, music.start) else SONG_BEFORE_MS
    return songs.lastOrNull { it.startAt >= music.start - before && it.startAt <= minOf(music.end, position + SONG_AFTER_MS) }
}

// ---------------------------------------------------------------- 播出日志

/** 播出日志里的一档节目，以及这档里已经播过的歌（从早到晚）。 */
internal data class LogProgram(
    val program: ProgramEntry,
    val status: ProgramStatus,
    val songs: List<OnAirSong>,
)

/**
 * 播出日志只显示现在前后几档：往前 [before] 档、正在播的这档、往后 [after] 档。
 * 现在正好没有节目（节目表有空档）时，以现在之前最近的一档为准。
 *
 * 回听时传 [replayingStartAt]：从正在回听的那一档开始，往后 [after] 档（不再往前看）。
 * 回听的就是正在播的那一档时和直播一样：往回拖一下再回到直播，日志不变。
 */
internal fun broadcastLogPrograms(
    programs: List<ProgramEntry>,
    songs: List<OnAirSong>,
    now: Instant,
    before: Int = 1,
    after: Int = 2,
    replayingStartAt: String? = null,
): List<LogProgram> {
    val sorted = programs.distinctBy { it.stationId + it.startAt }.sortedBy { it.startAt }
    if (sorted.isEmpty()) return emptyList()
    val nowCompact = tokyoCompactTimestamp(now)
    val replayIndex = replayingStartAt?.let { start -> sorted.indexOfFirst { it.startAt == start } } ?: -1
    val anchor = sorted.indexOfLast { it.startAt <= nowCompact }
    val window = if (replayIndex >= 0 && (replayIndex != anchor || nowCompact >= sorted[anchor].endAt)) {
        sorted.subList(replayIndex, (replayIndex + after + 1).coerceAtMost(sorted.size))
    } else if (anchor < 0) {
        sorted.take(after)
    } else {
        // 空档时 anchor 本身就是「往前那一档」。
        val anchorIsOnAir = nowCompact < sorted[anchor].endAt
        val first = anchor - if (anchorIsOnAir) before else (before - 1).coerceAtLeast(0)
        sorted.subList(first.coerceAtLeast(0), (anchor + after + 1).coerceAtMost(sorted.size))
    }
    return window.map { program ->
        val status = program.statusAt(now)
        LogProgram(
            program = program,
            status = status,
            songs = if (status == ProgramStatus.Upcoming) emptyList() else songsIn(program, songs, now),
        )
    }
}

/** 一档节目（标题加主持人）在日志里大约多高，用来估计要列几档。估多了只是多滚一点。 */
private const val LOG_PROGRAM_ROW_DP = 56f

/**
 * 日志往后列几档：手机上（[logHeight] 为 0）照旧两档；
 * 桌面宽屏日志占满中间一栏，栏越高列得越多，把高度填满，多出来的在里面滚动。
 * 上限 20 档：回听时往后几档如果已经播完，每档都要去取歌。
 */
internal fun logFollowingCount(logHeight: Dp): Int =
    ceil(logHeight.value / LOG_PROGRAM_ROW_DP).toInt().coerceIn(2, 20)

// ---------------------------------------------------------------- 桌面宽屏的栏宽

/** 桌面宽屏三栏时舞台卡片、地区（地图）两栏的宽度和栏间距；中间的日志拿剩下的。两栏时 [areas] 不用。 */
internal data class WideColumns(val hero: Dp, val areas: Dp, val gap: Dp)

/** 内容区最宽多少；再宽两边才留白。 */
internal val WideContentMaxWidth = 1800.dp

/**
 * 窗口越宽，舞台卡片（400→520）、地图那一栏（300→560）和栏间距（28→48）一起变大，
 * 大窗口不再是中间一小块、四周大片白边。和 styles.css 里 ≥1200px 的 grid-template-columns 同一套算法。
 */
internal fun wideColumns(windowWidth: Dp, threeColumns: Boolean): WideColumns {
    val width = windowWidth.value
    val gap = (width * 0.025f).coerceIn(28f, 48f).dp
    return if (threeColumns) {
        WideColumns(
            hero = (width * 0.20f + 120f).coerceIn(400f, 520f).dp,
            areas = (width * 0.50f - 300f).coerceIn(300f, 560f).dp,
            gap = gap,
        )
    } else {
        WideColumns(hero = 360.dp, areas = 0.dp, gap = gap)
    }
}

// ---------------------------------------------------------------- 完整节目表

/** 一个播出日的四个时段，按播出日的钟点（05–29）划分。 */
internal enum class DayPart(val startHour: Int, val endHour: Int) {
    Morning(5, 10),
    Daytime(10, 17),
    Evening(17, 24),
    LateNight(24, 29),
}

/** 节目表里的一行：一档节目，或合并起来的一段停播。 */
internal sealed interface ScheduleRow {
    val startAt: String
    val endAt: String

    data class Program(val program: ProgramEntry) : ScheduleRow {
        override val startAt: String get() = program.startAt
        override val endAt: String get() = program.endAt
    }

    /** 连续的停播 / 放送休止合成一行。 */
    data class OffAir(val programs: List<ProgramEntry>) : ScheduleRow {
        override val startAt: String get() = programs.first().startAt
        override val endAt: String get() = programs.last().endAt
    }
}

internal data class ScheduleSection(
    val part: DayPart,
    val rows: List<ScheduleRow>,
)

private val offAirTitle = Regex("""放送休止|休止中|停波|^\s*[（(]?\s*休止\s*[)）]?\s*$""")

/** radiko 用一档「放送休止」「休止中」之类的节目占住停播的时段。 */
internal fun ProgramEntry.isOffAir(): Boolean = offAirTitle.containsMatchIn(title)

/** 节目开始时刻在播出日 [dayKey] 里的钟点：05–23 照常，次日凌晨写成 24–28。 */
internal fun broadcastHour(startAt: String, dayKey: String): Int =
    broadcastClock(startAt, dayKey).substringBefore(':').toIntOrNull() ?: 0

/** 一个播出日的节目分成早上 / 白天 / 晚上 / 深夜四组，连续的停播合成一行。没有节目的组不出现。 */
internal fun scheduleSections(dayKey: String, programs: List<ProgramEntry>): List<ScheduleSection> {
    val rows = mutableListOf<ScheduleRow>()
    programs.sortedBy { it.startAt }.forEach { program ->
        val last = rows.lastOrNull()
        if (program.isOffAir() && last is ScheduleRow.OffAir && last.endAt >= program.startAt) {
            rows[rows.lastIndex] = ScheduleRow.OffAir(last.programs + program)
        } else if (program.isOffAir()) {
            rows += ScheduleRow.OffAir(listOf(program))
        } else {
            rows += ScheduleRow.Program(program)
        }
    }
    return DayPart.entries.mapNotNull { part ->
        val partRows = rows.filter { broadcastHour(it.startAt, dayKey) in part.startHour until part.endHour }
        partRows.takeIf { it.isNotEmpty() }?.let { ScheduleSection(part, it) }
    }
}

/** 某个播出日在桌面周视图里的方块：离 05:00 多少分钟开始、长多少分钟。 */
internal data class WeekBlock(
    val program: ProgramEntry,
    val startMinute: Int,
    val durationMinutes: Int,
)

/** 播出日从 05:00 到次日 05:00，一共 24 小时。 */
internal const val BROADCAST_DAY_MINUTES = 24 * 60

/** 和手机节目表一样，连续的停播合成一块（时段拉长到最后一档的结束）。 */
internal fun weekBlocks(dayKey: String, programs: List<ProgramEntry>): List<WeekBlock> {
    val dayStart = parseTokyoCompactTimestamp("${dayKey}050000") ?: return emptyList()
    val merged = mutableListOf<ProgramEntry>()
    programs.sortedBy { it.startAt }.forEach { program ->
        val last = merged.lastOrNull()
        if (last != null && last.isOffAir() && program.isOffAir() && last.endAt >= program.startAt) {
            merged[merged.lastIndex] = last.copy(endAt = maxOf(last.endAt, program.endAt))
        } else {
            merged += program
        }
    }
    return merged.mapNotNull { program ->
        val start = parseTokyoCompactTimestamp(program.startAt) ?: return@mapNotNull null
        val end = parseTokyoCompactTimestamp(program.endAt) ?: return@mapNotNull null
        val top = (start - dayStart).inWholeMinutes.toInt().coerceIn(0, BROADCAST_DAY_MINUTES)
        val bottom = (end - dayStart).inWholeMinutes.toInt().coerceIn(0, BROADCAST_DAY_MINUTES)
        if (bottom <= top) null else WeekBlock(program, top, bottom - top)
    }
}

// ---------------------------------------------------------------- 回听

/**
 * 回听状态下舞台上要显示的内容：「11/22 周日 · 13:00 – 14:00 · 回听」、回听位置、
 * 已播出的范围（播完的节目是整档，正在播的那一档到现在为止）、回听位置正在放的那首。
 */
internal fun replayHeroModel(
    program: ProgramEntry,
    songs: List<OnAirSong>,
    position: Instant,
    now: Instant,
    strings: com.radiko.i18n.AppStrings,
): HeroModel {
    val onAir = program.statusAt(now) == ProgramStatus.OnAir
    val programSongs = songsIn(program, songs, if (onAir) now else null)
    val date = dayKeyDate(program.startAt.take(8))
    val meta = listOfNotNull(
        date?.let { strings.monthDayWeekday(it.monthNumber, it.dayOfMonth, it.dayOfWeek) },
        "${calendarClock(program.startAt)} – ${calendarClock(program.endAt)}",
        strings.replayLabel,
    ).joinToString(" · ")
    val positionLabel = calendarClockWithSeconds(position)
    val song = songAt(programSongs, position)
    return HeroModel(
        key = "replay:${program.startAt}",
        meta = meta,
        title = program.title.takeIf { it.isNotBlank() } ?: strings.programTitleUnavailable,
        performer = program.performer,
        imageUrl = program.imageUrl,
        progress = program.progressAt(position),
        available = if (onAir) program.progressAt(now) else 1f,
        ticks = songTicks(program, programSongs),
        startLabel = positionLabel,
        endLabel = calendarClock(program.endAt),
        valueText = "$positionLabel, ${strings.replayLabel}",
        recentSong = song,
        recentSongSubtitle = song?.let { "${it.artist} · ${strings.songFrom(calendarClock(it.startCompact))}" },
    )
}

/** 节目属于哪个播出日（节目表分天、日期条都按它）。 */
internal val ProgramEntry.dayKey: String get() = broadcastDayKey(startAt)
