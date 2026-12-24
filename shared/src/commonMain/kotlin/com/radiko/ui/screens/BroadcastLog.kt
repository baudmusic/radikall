package com.radiko.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.runtime.key
import androidx.compose.ui.draw.rotate
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.radiko.content.TimelineItem
import com.radiko.content.buildTimeline
import com.radiko.i18n.appStrings
import com.radiko.i18n.savedStrings
import com.radiko.ui.viewmodel.RadikoAppGraph
import com.radiko.program.parseTokyoCompactTimestamp
import com.radiko.subtitles.TranslateKind
import com.radiko.tour.TipId
import com.radiko.program.ProgramStatus
import com.radiko.program.tokyoCompactTimestamp
import com.radiko.station.OnAirSong
import com.radiko.station.ProgramEntry
import com.radiko.ui.theme.radikoPalette
import kotlin.time.Duration.Companion.hours
import kotlinx.coroutines.delay
import kotlinx.datetime.Instant
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime

/** 日志从上到下的行（歌和谈话在 [Program] 里面）。 */
internal sealed interface LogRow {
    data class Day(val dayKey: String) : LogRow
    data class Program(val entry: LogProgram) : LogRow
    data object Now : LogRow
}

/** 换了一天插一行日期；「现在」画在正在播的那一档后面，或者第一档还没播的前面。回听几天前的节目时不画「现在」。 */
internal fun logRows(entries: List<LogProgram>, nowCompact: String, replaying: Boolean): List<LogRow> = buildList {
    var day = nowCompact.take(8)
    fun day(stamp: String) {
        if (stamp.take(8) == day) return
        day = stamp.take(8)
        add(LogRow.Day(day))
    }
    fun now() {
        if (LogRow.Now in this) return
        day(nowCompact)
        add(LogRow.Now)
    }
    for (entry in entries) {
        if (entry.program.startAt > nowCompact) now()
        day(entry.program.startAt)
        add(LogRow.Program(entry))
        if (entry.status == ProgramStatus.OnAir) now()
    }
    // 直播时正好没有节目（节目表有空档）：线画在最后。
    if (!replaying && entries.isNotEmpty()) now()
}

/** 时间轴只看哪些。 */
internal enum class TimelineFilter { All, Talk, Songs }

/** 节目播完这么久以内还没有章节：多半只是还没生成，提一句。 */
private val CHAPTERS_SOON = 12.hours

/** 展开别的节目时，等谈话章节最多这么久，到时有什么先展开什么。 */
private const val TALK_WAIT_MS = 1_500L

/** 换了一档时，日志先留着原来的样子等歌和章节，最多这么久，齐了一次滑过去，不分几次跳。 */
private const val SWAP_WAIT_MS = 1_000L

/**
 * 播出日志：只显示现在前后几档（见 [broadcastLogPrograms]），按日历日期写时间（深夜是 00:00），跨过午夜时插一行日期。
 * 正在播的这档展开它已经播过的歌；之前那档折叠成「9 首歌 ⌄」，点开再看。
 * 回听时（[replayingStartAt]）从回听的那一档开始（回听的就是正在播的那一档时，和直播一样还留着前面一档）：
 * 它标着「回听中」、歌全部展开，回听位置正在放的那首（[activeSongStart]）高亮。
 * 每首歌右边的 ▶ 是「从这首开始回听」这首歌所在的那一档，[onPlaySong] 为 null（回听开关关着）或那一档不能回听时置灰。
 * 已经播完、还能回听的节目右边也有 ▶，点节目名也一样，从这一档开头回听（[onPlayProgram]）。
 *
 * 回听的这一档有官方章节（[content]）时，日志升级成「节目时间轴」：谈话、嘉宾、栏目和歌按时间排在一起，可以只看谈话或只看歌。
 * 刚播完的节目还没有章节，照旧是播出日志。（NHK 没有章节，也不能回听。）
 */
@Composable
internal fun BroadcastLog(
    entries: List<LogProgram>,
    now: Instant,
    isLoading: Boolean,
    todayProgramCount: Int,
    onOpenSchedule: () -> Unit,
    onPlaySong: ((ProgramEntry, OnAirSong) -> Unit)?,
    modifier: Modifier = Modifier,
    onPlayProgram: ((ProgramEntry) -> Unit)? = null,
    /** 从某一档的某个时刻开始回听（时间轴里的一段谈话）。 */
    onPlayAt: ((ProgramEntry, Instant) -> Unit)? = null,
    wide: Boolean = false,
    replayingStartAt: String? = null,
    activeSongStart: String? = null,
    /** 正在回听的这一档的章节。 */
    content: ProgramChapters? = null,
    /** 回听的位置（毫秒），时间轴用它标出正在听的那段。 */
    position: Long? = null,
    /** 回听的这一档的歌还在取。 */
    songsLoading: Boolean = false,
    /** 桌面上代替标题的「时间轴 / 字幕」切换。 */
    head: (@Composable () -> Unit)? = null,
    /**
     * 桌面宽屏：日志占满父布局给的高度（随窗口变高变矮），条目在里面滚动，「完整节目表」在底部；
     * 条目不够填满时「完整节目表」跟在最后一档下面，不隔着一片空白。往后列几档由调用方按高度决定（[logFollowingCount]）。
     * 打开时直播滚到「现在」那条线，回听停在回听的那一档（最上面），有时间轴时滚到正在听的那段。
     */
    fillHeight: Boolean = false,
    /**
     * 宽栏（播放页方案 C）：每行排成对齐的几列——节目名 / 歌名、主持人 / 歌手（[LogPersonColumn]）、「N 首歌」、▶，
     * 把横向空间用上；窄栏里还是「名字，下面一行主持人 / 歌手」。
     */
    columns: Boolean = false,
) {
    val strings = appStrings()
    val palette = radikoPalette()
    val rowsScroll = rememberScrollState()
    val nowCompact = tokyoCompactTimestamp(now)
    val today = now.toLocalDateTime(TimeZone.of("Asia/Tokyo")).date
    val metrics = LogMetrics(time = if (wide) 52.dp else 46.dp, rail = if (wide) 30.dp else 26.dp, wide = wide, columns = columns)

    val anchor = entries.firstOrNull { it.program.startAt == replayingStartAt }
    val chapters = content?.chapters?.takeIf { anchor != null }
    val timeline = remember(anchor?.songs, chapters) { chapters?.let { buildTimeline(anchor?.songs.orEmpty(), it) } }
    var filter by remember { mutableStateOf(TimelineFilter.All) }
    val shownFilter = if (timeline == null) TimelineFilter.All else filter
    val sections = entries.map { entry ->
        key(entry.program.startAt) {
            val replaying = entry === anchor
            val playable = entry.status == ProgramStatus.Replayable || (entry.status == ProgramStatus.OnAir && entry.program.timefreeAvailable)
            rememberLogSection(
                entry = entry,
                replaying = replaying,
                playing = content?.takeIf { replaying && timeline != null },
                filter = shownFilter,
                // 正在看的这一档有章节，说明这个台有：别的节目就算没有歌单也能展开看谈话。
                hasTalk = timeline != null,
                position = position.takeIf { replaying && timeline != null },
                activeSongStart = activeSongStart.takeIf { replaying && timeline == null },
                onPlaySong = onPlaySong?.takeIf { playable },
                // 整档从头回听：只给已经播完、还能回听的节目（正在回听的那一档不用）。
                onPlayProgram = onPlayProgram?.takeIf { entry.status == ProgramStatus.Replayable && !replaying },
                onPlayAt = onPlayAt?.takeIf { if (replaying) playable else entry.status == ProgramStatus.Replayable },
            )
        }
    }
    val rows = ArrayList<MotionRow>()
    var next = 0
    for (row in logRows(entries, nowCompact, replaying = replayingStartAt != null)) {
        when (row) {
            is LogRow.Day -> dayKeyDate(row.dayKey)?.let { day ->
                rows += key(row.dayKey) { MotionRow("d:${row.dayKey}") { DayLine(strings.monthDayWeekday(day.monthNumber, day.dayOfMonth, day.dayOfWeek), metrics) } }
            }
            LogRow.Now -> rows += MotionRow(NOW_ROW) { NowLine(time = calendarClock(nowCompact), metrics = metrics) }
            is LogRow.Program -> rows.addSection(sections[next++], shownFilter, metrics)
        }
    }
    // 换了一档：先留着原来的样子，歌和章节齐了一次滑过去。
    val view = rememberHeld(
        key = replayingStartAt,
        ready = !songsLoading && content?.loading != true,
        limitMs = SWAP_WAIT_MS,
        value = LogView(rows.distinctBy { it.key }, timeline != null, replayingStartAt, anchor != null && anchor === entries.first(), sections.firstNotNullOfOrNull { it.activeKey }),
    )
    val motion = remember { MotionColumnState() }

    Column(modifier = modifier.fillMaxWidth()) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = if (view.timeline || head != null) Alignment.CenterVertically else Alignment.Bottom) {
            Box(modifier = Modifier.weight(1f)) {
                if (head != null) head()
                else HeadSwap(view.timeline) { chaptered ->
                    Text(if (chaptered) strings.timelineTitle else strings.broadcastLogTitle, style = playerTextStyle(17, FontWeight.SemiBold), color = palette.ink, maxLines = 1)
                }
            }
            HeadSwap(view.timeline, end = true) { chaptered ->
                if (chaptered) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        content?.let { TranslateButton(it.translate, TranslateKind.Timeline) }
                        SegmentedPills(
                            options = TimelineFilter.entries,
                            selected = filter,
                            onSelect = { filter = it },
                            label = strings.timelineFilter,
                            text = {
                                when (it) {
                                    TimelineFilter.All -> strings.filterAll
                                    TimelineFilter.Talk -> strings.filterTalk
                                    TimelineFilter.Songs -> strings.filterSongs
                                }
                            },
                        )
                    }
                } else {
                    Text(
                        text = strings.todayWithDate(today.monthNumber, today.dayOfMonth, today.dayOfWeek),
                        style = playerTextStyle(13),
                        color = palette.ink2,
                    )
                }
            }
        }
        val anchorEnd = anchor?.let { parseTokyoCompactTimestamp(it.program.endAt) }
        val soon = anchorEnd != null && content != null && !content.loading && chapters == null && now >= anchorEnd && now - anchorEnd < CHAPTERS_SOON
        SlideSwap(Unit.takeIf { soon }) {
            Text(strings.chaptersSoon, style = playerTextStyle(13), color = palette.ink2, modifier = Modifier.padding(top = 6.dp))
        }
        Column(
            modifier = if (fillHeight) {
                Modifier.padding(top = 6.dp).weight(1f, fill = false).verticalScroll(rowsScroll)
            } else {
                Modifier.padding(top = 6.dp)
            }.fadeInOnChange(entries.isEmpty()),
        ) {
            if (entries.isEmpty()) {
                Text(
                    text = if (isLoading) strings.loading else strings.noScheduleAvailable,
                    style = playerTextStyle(13),
                    color = palette.ink2,
                    modifier = Modifier.padding(vertical = 12.dp),
                )
            } else {
                MotionColumn(view.rows, state = motion)
            }
        }
        // 日志比窗口高时，打开就滚到「现在」那条线附近（线放在可见区域靠下的位置，前面的歌也能看到）；
        // 有时间轴时滚到正在听的那段（放在靠上三分之一）。打开时直接在那儿，后来换了一档就滑过去。
        if (fillHeight) {
            val currentView by rememberUpdatedState(view)
            var opened by remember { mutableStateOf(false) }
            LaunchedEffect(view.replaying, entries.firstOrNull()?.program?.startAt, view.timeline) {
                // 往回拖正在播的这一档：日志和直播时一样，停在原处。
                if (view.replaying != null && !view.timeline && !view.replayingFirst) return@LaunchedEffect
                // 时间轴的行一帧加几行，等正在听的那一行出来。
                repeat(90) {
                    val y = when {
                        currentView.timeline -> motion.targetOf(currentView.active)
                        currentView.replaying != null -> 0
                        else -> motion.targetOf(NOW_ROW)
                    }
                    if (y != null) {
                        val lead = if (currentView.timeline) rowsScroll.viewportSize / 3 else rowsScroll.viewportSize * 2 / 3
                        val target = (y - lead).coerceAtLeast(0)
                        if (opened) rowsScroll.animateScrollTo(target, RadikoMotion.slide()) else rowsScroll.scrollTo(target)
                        opened = true
                        return@LaunchedEffect
                    }
                    withFrameNanos { }
                }
            }
        }
        HorizontalDivider(thickness = 1.dp, color = palette.line, modifier = Modifier.padding(top = 4.dp))
        FullScheduleLink(todayProgramCount, onOpenSchedule)
    }
}

/** 「现在」那条线在列表里的 key。 */
private const val NOW_ROW = "now"

/** 日志这一刻的样子：换了一档、资料还没齐时先留着上一档的。 */
private class LogView(
    val rows: List<MotionRow>,
    val timeline: Boolean,
    val replaying: String?,
    /** 回听的那一档排在最上面（正在播的那一档往回拖时不是）。 */
    val replayingFirst: Boolean,
    /** 正在听的那一行。 */
    val active: String?,
)

/** 标题行里「播出日志 / 今天」↔「节目时间轴 / 筛选」：淡过去。 */
@Composable
private fun HeadSwap(timeline: Boolean, end: Boolean = false, content: @Composable (Boolean) -> Unit) {
    AnimatedContent(
        targetState = timeline,
        transitionSpec = {
            (fadeIn(tween(durationMillis = 280, delayMillis = 80)) togetherWith fadeOut(tween(durationMillis = 160)))
                .using(SizeTransform(clip = false) { _, _ -> RadikoMotion.sheetClose() })
        },
        contentAlignment = if (end) Alignment.CenterEnd else Alignment.CenterStart,
        label = "log_head",
    ) { content(it) }
}

/** 「完整节目表 · 今天共 18 个节目 ›」。 */
@Composable
internal fun FullScheduleLink(todayProgramCount: Int, onOpenSchedule: () -> Unit) {
    val palette = radikoPalette()
    val interaction = remember { MutableInteractionSource() }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .alpha(animatedHoverAlpha(interaction))
            .hoverIfSupported(interaction)
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onOpenSchedule),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = appStrings().fullScheduleEntry(todayProgramCount),
            style = playerTextStyle(14, FontWeight.Medium),
            color = palette.info,
            modifier = Modifier.weight(1f),
        )
        Icon(PlayerIcons.ChevronRight, contentDescription = null, tint = palette.info, modifier = Modifier.size(18.dp))
    }
}

/** 日志里的一档节目：节目那一行，和它下面展开着的歌、谈话（[items]，null 是收起来的）。 */
private class LogSection(
    val entry: LogProgram,
    val replaying: Boolean,
    val content: ProgramChapters?,
    val items: List<TimelineItem>?,
    /** 正在听的那一行，和听到了哪里。 */
    val active: TimelineItem?,
    val position: Long?,
    /** 「N 首歌」；没有可以展开的时为 null。 */
    val count: String?,
    val expanded: Boolean,
    val onToggle: () -> Unit,
    /** 手动展开、收起过的段；没动过的，正在听的那段展开。 */
    val toggled: SnapshotStateMap<String, Boolean>,
    val onPlaySong: ((ProgramEntry, OnAirSong) -> Unit)?,
    val onPlayProgram: ((ProgramEntry) -> Unit)?,
    val onPlayAt: ((ProgramEntry, Instant) -> Unit)?,
) {
    val activeKey: String? get() = active?.let { keyOf(entry.program, it) }
}

private fun keyOf(program: ProgramEntry, item: TimelineItem): String = when (item) {
    is TimelineItem.Song -> "s:${program.startAt}:${item.song.startCompact}:${item.song.title}"
    is TimelineItem.Part -> "c:${item.chapter.id}"
}

private fun TimelineItem.shownBy(filter: TimelineFilter): Boolean = filter == TimelineFilter.All || (this is TimelineItem.Song) == (filter == TimelineFilter.Songs)

/**
 * 正在播的、正在回听的歌一直展开；已经播完的收起来，写「N 首歌」，点了展开，
 * 和正在听的那一档一样谈话、歌按时间排在一起，跟着上面的「全部 / 谈话 / 歌曲」走。谈话章节点开了才取，取过的记着。
 */
@Composable
private fun rememberLogSection(
    entry: LogProgram,
    replaying: Boolean,
    /** 正在回听的这一档的章节（有时间轴时）。 */
    playing: ProgramChapters?,
    filter: TimelineFilter,
    hasTalk: Boolean,
    position: Long?,
    activeSongStart: String?,
    onPlaySong: ((ProgramEntry, OnAirSong) -> Unit)?,
    onPlayProgram: ((ProgramEntry) -> Unit)?,
    onPlayAt: ((ProgramEntry, Instant) -> Unit)?,
): LogSection {
    val strings = appStrings()
    val past = entry.status == ProgramStatus.Replayable || entry.status == ProgramStatus.NotReplayable
    val foldable = past && !replaying
    var expanded by remember { mutableStateOf(false) }
    val toggled = remember { mutableStateMapOf<String, Boolean>() }
    val wantsTalk = expanded && foldable && filter != TimelineFilter.Songs
    val asked = rememberProgramChapters(entry.program.takeIf { wantsTalk })
    // 歌和谈话一起展开，不先出来一批、再往中间插一批。
    var waited by remember(wantsTalk) { mutableStateOf(false) }
    LaunchedEffect(wantsTalk) {
        if (!wantsTalk) return@LaunchedEffect
        delay(TALK_WAIT_MS)
        waited = true
    }
    val content = if (foldable) asked else playing
    val timeline = remember(entry.songs, content?.chapters) { buildTimeline(entry.songs, content?.chapters.orEmpty()) }
    val talks = timeline.count { it is TimelineItem.Part }
    val canTalk = past && (hasTalk || entry.songs.isNotEmpty())
    val count = when {
        !foldable -> null
        filter == TimelineFilter.Talk -> if (!canTalk) null else if (talks > 0) strings.talkCount(talks) else strings.filterTalk
        entry.songs.isNotEmpty() -> strings.songCount(entry.songs.size)
        filter == TimelineFilter.All && hasTalk && canTalk -> strings.filterTalk
        else -> null
    }
    val open = !foldable || (expanded && count != null && (!wantsTalk || !asked.loading || waited))
    val active = when {
        position != null -> timeline.lastOrNull { it.start <= position }
        activeSongStart != null -> timeline.lastOrNull { it is TimelineItem.Song && it.song.startCompact == activeSongStart }
        else -> null
    }
    return LogSection(
        entry = entry,
        replaying = replaying,
        content = content,
        items = if (open) timeline.filter { it.shownBy(filter) } else null,
        active = active,
        position = position,
        count = count,
        expanded = expanded,
        onToggle = { expanded = !expanded },
        toggled = toggled,
        onPlaySong = onPlaySong,
        onPlayProgram = onPlayProgram,
        onPlayAt = onPlayAt,
    )
}

/** 一档节目的各行。谈话章节和歌的 key 不管这一档是不是正在听都一样：从它开始回听时，展开着的行原地不动。 */
private fun MutableList<MotionRow>.addSection(section: LogSection, filter: TimelineFilter, metrics: LogMetrics) {
    val program = section.entry.program
    this += MotionRow("p:${program.startAt}") {
        ProgramLine(
            entry = section.entry,
            replaying = section.replaying,
            count = section.count,
            expanded = section.expanded,
            onToggle = section.onToggle,
            onPlay = section.onPlayProgram?.let { play -> { play(program) } },
            metrics = metrics,
        )
    }
    val items = section.items ?: return
    if (items.isEmpty() && section.expanded && section.count != null) {
        this += MotionRow("e:${program.startAt}") {
            RailRow(metrics = metrics, timeTop = 0.dp, dashed = false, dot = null, time = {}) {
                Text(appStrings().noTalk, style = playerTextStyle(13), color = radikoPalette().ink2, modifier = Modifier.padding(top = 6.dp, bottom = 14.dp))
            }
        }
    }
    for (item in items) {
        val isActive = item === section.active
        this += MotionRow(keyOf(program, item)) {
            when (item) {
                is TimelineItem.Song -> SongLine(song = item.song, program = program, active = isActive, onPlaySong = section.onPlaySong, metrics = metrics)
                is TimelineItem.Part -> section.content?.let { content ->
                    val chapter = item.chapter
                    val expanded = section.toggled[chapter.id] ?: isActive
                    LogPart(
                        chapter = chapter,
                        content = content,
                        progress = if (isActive && section.position != null) ((section.position - chapter.start).toFloat() / (chapter.end - chapter.start)).coerceIn(0f, 1f) else null,
                        expanded = expanded,
                        onToggle = { section.toggled[chapter.id] = !expanded },
                        onPlay = section.onPlayAt?.let { play -> { play(program, Instant.fromEpochMilliseconds(chapter.start)) } },
                        metrics = metrics,
                        program = program,
                    )
                }
            }
        }
    }
}

/** 日志一行的尺寸：时间那一列、竖线那一列多宽，宽不宽，要不要排成几列。 */
@Immutable
internal data class LogMetrics(val time: Dp, val rail: Dp, val wide: Boolean, val columns: Boolean)

/** 换了一天：日期单独一行，和节目名对齐。 */
@Composable
private fun DayLine(text: String, metrics: LogMetrics) {
    RailRow(metrics = metrics, timeTop = 0.dp, dashed = false, dot = null, time = {}) {
        Text(text, style = playerTextStyle(12, FontWeight.Medium), color = radikoPalette().ink2, modifier = Modifier.padding(top = 10.dp, bottom = 2.dp))
    }
}

/** 宽日志（columns）里主持人 / 歌手那一列的宽度；后面是「N 首歌」[LogCountColumn] 和 ▶。 */
internal val LogPersonColumn = 260.dp
internal val LogCountColumn = 76.dp
internal val LogColumnGap = 16.dp

/** 时间轴上的圆点。 */
internal class RailDot(val size: Dp, val top: Dp, val fill: Color, val border: Color? = null)

/** 正在听的那段听到了哪里：从圆点往下的红线。[fraction] 在画的时候才读。 */
internal class RailProgress(val color: Color, val top: Dp, val fraction: () -> Float)

/** 一行日志：左边时间、中间竖线和圆点、右边内容。竖线贯穿整行，未播出的部分画成虚线。 */
@Composable
internal fun RailRow(
    metrics: LogMetrics,
    timeTop: Dp,
    dashed: Boolean,
    dot: RailDot?,
    modifier: Modifier = Modifier,
    progress: RailProgress? = null,
    time: @Composable () -> Unit,
    content: @Composable () -> Unit,
) {
    val lineColor = radikoPalette().lineStrong
    Row(
        modifier = modifier.fillMaxWidth().drawBehind {
            val x = metrics.time.toPx() + metrics.rail.toPx() / 2f - 0.5.dp.toPx()
            drawLine(
                color = lineColor,
                start = Offset(x, 0f),
                end = Offset(x, size.height),
                strokeWidth = 1.dp.toPx(),
                pathEffect = if (dashed) PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx())) else null,
            )
            progress?.let {
                val top = it.top.toPx()
                drawLine(it.color, Offset(x, top), Offset(x, top + (size.height - top) * it.fraction()), strokeWidth = 2.dp.toPx())
            }
            if (dot != null) {
                val radius = dot.size.toPx() / 2f
                val center = Offset(x, dot.top.toPx() + radius)
                drawCircle(color = dot.fill, radius = radius, center = center)
                dot.border?.let { border ->
                    val stroke = 2.dp.toPx()
                    drawCircle(color = border, radius = radius - stroke / 2f, center = center, style = Stroke(stroke))
                }
            }
        },
    ) {
        Box(
            modifier = Modifier.width(metrics.time).padding(top = timeTop),
            contentAlignment = Alignment.TopEnd,
        ) { time() }
        Spacer(Modifier.width(metrics.rail))
        Box(modifier = Modifier.weight(1f)) { content() }
    }
}

@Composable
private fun ProgramLine(
    entry: LogProgram,
    replaying: Boolean,
    /** 「9 首歌」；没有可以展开的时为 null。 */
    count: String?,
    expanded: Boolean,
    onToggle: () -> Unit,
    /** 可以回听时：点节目名或右边的 ▶，从这一档开头回听。 */
    onPlay: (() -> Unit)?,
    metrics: LogMetrics,
) {
    val wide = metrics.wide
    val strings = appStrings()
    val tour = LocalTour.current
    val palette = radikoPalette()
    val past = entry.status == ProgramStatus.Replayable || entry.status == ProgramStatus.NotReplayable
    val onAir = entry.status == ProgramStatus.OnAir
    // 能回听的节目名本身也能点：悬停时节目名 0.24 秒渐变成韓紅花。
    val titleInteraction = remember { MutableInteractionSource() }
    val textColor = animatedHoverTint(
        interactionSource = titleInteraction,
        rest = if (past) palette.ink2 else palette.ink,
        hover = if (onPlay != null) palette.accent else if (past) palette.ink2 else palette.ink,
    )
    val program = entry.program

    RailRow(
        metrics = metrics,
        timeTop = 13.dp,
        dashed = entry.status == ProgramStatus.Upcoming,
        dot = RailDot(
            size = 11.dp,
            top = 17.dp,
            fill = if (onAir) palette.accent else palette.page,
            border = if (onAir) palette.accent else palette.lineStrong,
        ),
        time = {
            Text(calendarClock(program.startAt), style = playerTextStyle(13, FontWeight.SemiBold), color = textColor)
        },
    ) {
        val countButton: @Composable () -> Unit = {
            // 回听中的那一档已经全部展开，不用再折叠。
            if (count != null) {
                // 「N 首歌 ▾」：悬停变浅，展开时箭头 0.32 秒转过去。
                val countInteraction = remember { MutableInteractionSource() }
                val turn by animateFloatAsState(
                    targetValue = if (expanded) 180f else 0f,
                    animationSpec = RadikoMotion.scale(),
                    label = "song_count_chevron",
                )
                Row(
                    modifier = Modifier
                        .height(32.dp)
                        .alpha(animatedHoverAlpha(countInteraction))
                        .hoverIfSupported(countInteraction)
                        .clickable(interactionSource = countInteraction, indication = null, role = Role.Button, onClick = onToggle),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(count, style = playerTextStyle(13, FontWeight.Medium), color = palette.info)
                    Icon(
                        PlayerIcons.ChevronDown,
                        contentDescription = null,
                        tint = palette.info,
                        modifier = Modifier.size(14.dp).rotate(turn),
                    )
                }
            }
        }
        if (metrics.columns) {
            // 宽栏：节目名（回听中的标在后面）| 主持人 | N 首歌 | ▶，各占一列对齐。
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 11.dp, bottom = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(LogColumnGap),
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .then(
                            if (onPlay != null) {
                                Modifier
                                    .hoverIfSupported(titleInteraction)
                                    .clickable(interactionSource = titleInteraction, indication = null, role = Role.Button, onClick = onPlay)
                            } else {
                                Modifier
                            },
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = program.title,
                        style = playerTextStyle(15, if (past) FontWeight.Medium else FontWeight.SemiBold),
                        color = textColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (replaying) {
                        Text(
                            text = strings.replayingBadge,
                            style = playerTextStyle(11, FontWeight.SemiBold),
                            color = palette.replay,
                            modifier = Modifier
                                .border(1.dp, palette.replay, RoundedCornerShape(4.dp))
                                .padding(horizontal = 5.dp),
                        )
                    }
                }
                Text(
                    text = program.performer.orEmpty(),
                    style = playerTextStyle(13),
                    color = palette.ink2,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.width(LogPersonColumn),
                )
                Box(modifier = Modifier.width(LogCountColumn), contentAlignment = Alignment.CenterEnd) { countButton() }
                Box(modifier = Modifier.width(32.dp)) {
                    onPlay?.let { play ->
                        PlayCircle(
                            label = strings.playProgram(program.title),
                            onClick = {
                                tour?.done(TipId.Log)
                                play()
                            },
                            modifier = Modifier.tourAnchor(TipId.Log, secondary = true),
                        )
                    }
                }
            }
            return@RailRow
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 10.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .then(
                            if (onPlay != null) {
                                Modifier
                                    .hoverIfSupported(titleInteraction)
                                    .clickable(interactionSource = titleInteraction, indication = null, role = Role.Button, onClick = onPlay)
                            } else {
                                Modifier
                            },
                        ),
            ) {
                Text(
                    text = program.title,
                    style = playerTextStyle(15, if (past) FontWeight.Medium else FontWeight.SemiBold),
                    color = textColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                program.performer?.takeIf { it.isNotBlank() }?.let {
                    Text(
                        text = it,
                        style = playerTextStyle(13),
                        color = palette.ink2,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 1.dp),
                    )
                }
                // 出现、消失时下面的歌慢慢让开。
                AnimatedVisibility(
                    visible = replaying,
                    enter = expandVertically(RadikoMotion.sheetClose()) + fadeIn(tween(durationMillis = 280, delayMillis = 80)),
                    exit = shrinkVertically(RadikoMotion.sheetClose()) + fadeOut(tween(durationMillis = 160)),
                ) {
                    Text(
                        text = strings.replayingBadge,
                        style = playerTextStyle(11, FontWeight.SemiBold),
                        color = palette.replay,
                        modifier = Modifier
                            .padding(top = 4.dp)
                            .border(1.dp, palette.replay, RoundedCornerShape(4.dp))
                            .padding(horizontal = 5.dp),
                    )
                }
                if (!wide) countButton()
            }
            if (wide) countButton()
            onPlay?.let { play ->
                PlayCircle(
                    label = strings.playProgram(program.title),
                    onClick = {
                        tour?.done(TipId.Log)
                        play()
                    },
                    modifier = Modifier.offset(y = (-6).dp).tourAnchor(TipId.Log, secondary = true),
                )
            }
        }
    }
}

/** 日志里的一首歌。点封面、歌名打开歌曲卡；爱心收藏；▶ 从这首歌开始放；长按（电脑上右键）还能分享。 */
@Composable
private fun SongLine(
    song: OnAirSong,
    program: ProgramEntry,
    active: Boolean,
    onPlaySong: ((ProgramEntry, OnAirSong) -> Unit)?,
    metrics: LogMetrics,
    modifier: Modifier = Modifier,
) {
    val wide = metrics.wide
    val strings = appStrings()
    val copy = savedStrings()
    val palette = radikoPalette()
    val tour = LocalTour.current
    val app = LocalAppActions.current
    val time = calendarClock(song.startCompact)
    val ref = remember(song) { song.ref }
    val heard = remember(program, song) { program.heardAt(song.startCompact) }
    val menu = {
        val saved = RadikoAppGraph.libraryRepository.isSavedSong(ref.key)
        val start = song.startInstant
        buildList {
            if (onPlaySong != null) add(RowMenuItem(PlayerIcons.Play, copy.fromThisSong, time) { onPlaySong(program, song) })
            add(RowMenuItem(if (saved) PlayerIcons.HeartFilled else PlayerIcons.Heart, if (saved) copy.savedLabel else copy.saveLabel, accent = saved) { app.toggleSong(ref, heard) })
            if (onPlaySong != null && start != null) add(RowMenuItem(PlayerIcons.Share, copy.shareSong) { app.share(Moment(program, start, MomentAbout.Song(ref, start))) })
        }
    }
    val ink = if (active) palette.replay else palette.ink
    val weight = if (active) FontWeight.SemiBold else FontWeight.Medium
    val play: @Composable () -> Unit = {
        PlayCircle(
            label = strings.playFromSong(time),
            onClick = onPlaySong?.let { play -> { tour?.done(TipId.Log); play(program, song) } },
            modifier = Modifier.tourAnchor(TipId.Log, enabled = onPlaySong != null),
        )
    }
    val line: @Composable (Modifier) -> Unit = { lineModifier ->
        RailRow(
            modifier = lineModifier,
            metrics = metrics,
            timeTop = 15.dp,
            dashed = false,
            dot = RailDot(size = 5.dp, top = 21.dp, fill = if (active) palette.replay else palette.ink2),
            time = { Text(time, style = playerTextStyle(12), color = palette.ink2) },
        ) {
            val open = Modifier.quietClick { app.openSong(ref, heard) }
            if (metrics.columns) {
                // 宽栏：封面 + 歌名 | 歌手 | 爱心（对齐节目的「N 首歌」）| ▶。
                Row(modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(LogColumnGap)) {
                    Row(modifier = Modifier.weight(1f).then(open), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        SongArtwork(ref, size = 36.dp, placeholder = palette.surfaceSunken, corner = 5)
                        Text(song.title, style = playerTextStyle(14, weight), color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Text(song.artist, style = playerTextStyle(13), color = palette.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(LogPersonColumn))
                    Box(modifier = Modifier.width(LogCountColumn), contentAlignment = Alignment.CenterEnd) { HeartButton(ref, heard) }
                    play()
                }
                return@RailRow
            }
            Row(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(modifier = Modifier.weight(1f).then(open), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (wide) 12.dp else 10.dp)) {
                    SongArtwork(ref, size = 36.dp, placeholder = palette.surfaceSunken, corner = 5)
                    if (wide) {
                        Text(
                            text = buildAnnotatedString {
                                withStyle(SpanStyle(fontWeight = weight, color = if (active) palette.replay else Color.Unspecified)) { append(song.title) }
                                withStyle(SpanStyle(color = palette.ink2)) { append(" — ${song.artist}") }
                            },
                            style = playerTextStyle(14),
                            color = palette.ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    } else {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(song.title, style = playerTextStyle(14, weight), color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(song.artist, style = playerTextStyle(12), color = palette.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                HeartButton(ref, heard)
                Spacer(Modifier.width(4.dp))
                play()
            }
        }
    }
    line(modifier.rowMenu(menu = menu, lift = { line(Modifier) }))
}

/**
 * 日志里的 ▶：32dp 细边圆钮。悬停细框和 ▶ 渐变成瑠璃、放大到 108%；按下缩回。
 * [onClick] 为 null 时置灰、不能点。歌和可回听的节目共用。
 */
@Composable
internal fun PlayCircle(label: String, onClick: (() -> Unit)?, modifier: Modifier = Modifier, size: Dp = 32.dp) {
    val palette = radikoPalette()
    val interactionSource = remember { MutableInteractionSource() }
    val frame = animatedFrame(interactionSource, restColor = palette.lineStrong, hoverScale = 1.08f, pressScale = 0.94f)
    val glyph = animatedHoverTint(interactionSource, rest = palette.ink, hover = palette.lineHover)
    Box(
        modifier = modifier
            .size(size)
            .then(if (onClick == null) Modifier else Modifier.scaled(frame))
            .clip(CircleShape)
            .then(if (onClick == null) Modifier.border(1.dp, palette.lineStrong, CircleShape) else Modifier.frameBorder(1.dp, frame, CircleShape))
            .hoverIfSupported(interactionSource)
            .clickable(interactionSource = interactionSource, indication = null, enabled = onClick != null, role = Role.Button) {
                onClick?.invoke()
            }
            .semantics {
                contentDescription = label
                if (onClick == null) disabled()
            }
            .alpha(if (onClick == null) 0.35f else 1f),
        contentAlignment = Alignment.Center,
    ) {
        Icon(PlayerIcons.Play, contentDescription = null, tint = if (onClick == null) palette.ink else glyph, modifier = Modifier.size(12.dp))
    }
}

/** 「现在」：韓紅花的时间 + 右边一条红线（红只做记号，不再是红底小牌子）。 */
@Composable
private fun NowLine(time: String, metrics: LogMetrics, modifier: Modifier = Modifier) {
    val palette = radikoPalette()
    RailRow(
        modifier = modifier,
        metrics = metrics,
        timeTop = 4.dp,
        dashed = true,
        dot = RailDot(size = 7.dp, top = 10.dp, fill = palette.accent),
        time = {
            Text(
                text = time,
                style = playerTextStyle(12, FontWeight.SemiBold),
                color = palette.accent,
                textAlign = TextAlign.Center,
            )
        },
    ) {
        Box(modifier = Modifier.fillMaxWidth().height(26.dp), contentAlignment = Alignment.CenterStart) {
            Box(Modifier.fillMaxWidth().height(1.dp).background(palette.accent))
        }
    }
}
