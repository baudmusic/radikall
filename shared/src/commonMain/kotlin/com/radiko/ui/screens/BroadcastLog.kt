package com.radiko.ui.screens

import androidx.compose.runtime.SideEffect
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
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
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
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
import com.radiko.i18n.appStrings
import com.radiko.tour.TipId
import com.radiko.program.ProgramStatus
import com.radiko.program.tokyoCompactTimestamp
import com.radiko.station.OnAirSong
import com.radiko.station.ProgramEntry
import com.radiko.ui.theme.radikoPalette
import kotlinx.datetime.Instant
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime

private sealed interface LogLine {
    val start: String

    data class Program(val entry: LogProgram) : LogLine {
        override val start: String get() = entry.program.startAt
    }

    /** [playable]：这首所在的那一档能回听（播完且能回听，或正在播且 radiko 允许追着回听），▶ 才能点。 */
    data class Song(val song: OnAirSong, val program: ProgramEntry, val playable: Boolean, val visible: Boolean = true) : LogLine {
        override val start: String get() = song.startCompact
    }

    data class Now(override val start: String) : LogLine
}

/**
 * 播出日志：只显示现在前后几档（见 [broadcastLogPrograms]），按日历日期写时间（深夜是 00:00）。
 * 正在播的这档展开它已经播过的歌；之前那档折叠成「9 首歌 ⌄」，点开再看。
 * 回听时（[replayingStartAt]）从回听的那一档开始：它标着「回听中」、歌全部展开，回听位置正在放的那首（[activeSongStart]）高亮。
 * 每首歌右边的 ▶ 是「从这首开始回听」这首歌所在的那一档，[onPlaySong] 为 null（回听开关关着）或那一档不能回听时置灰。
 * 已经播完、还能回听的节目右边也有 ▶，点节目名也一样，从这一档开头回听（[onPlayProgram]）。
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
    wide: Boolean = false,
    replayingStartAt: String? = null,
    activeSongStart: String? = null,
    /**
     * 桌面宽屏：日志占满父布局给的高度（随窗口变高变矮），条目在里面滚动，「完整节目表」在底部；
     * 条目不够填满时「完整节目表」跟在最后一档下面，不隔着一片空白。往后列几档由调用方按高度决定（[logFollowingCount]）。
     * 打开时直播滚到「现在」那条线，回听停在回听的那一档（最上面）。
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
    var expanded by remember { mutableStateOf(emptySet<String>()) }
    val rowsScroll = rememberScrollState()
    var nowLineY by remember { mutableStateOf<Int?>(null) }
    val nowCompact = tokyoCompactTimestamp(now)
    val lines = buildList {
        entries.forEach { entry ->
            add(LogLine.Program(entry))
            val replaying = entry.program.startAt == replayingStartAt
            // 收起的歌也放在列表里（visible = false），展开 / 收起时才有高度和淡入淡出的过渡。
            val open = entry.status == ProgramStatus.OnAir || replaying || entry.program.startAt in expanded
            val playable = entry.status == ProgramStatus.Replayable ||
                (entry.status == ProgramStatus.OnAir && entry.program.timefreeAvailable)
            entry.songs.forEach { add(LogLine.Song(it, entry.program, playable, visible = open)) }
        }
        if (isNotEmpty()) {
            val index = indexOfFirst { it.start > nowCompact }.takeIf { it >= 0 } ?: size
            add(index, LogLine.Now(nowCompact))
        }
    }
    // 日志已经显示过内容以后，后来才取到的歌（按时段取回来的）展开着淡入，而不是一下子插进来。
    val shown = remember { LogShown() }
    SideEffect { if (lines.isNotEmpty()) shown.hasContent = true }
    val today = now.toLocalDateTime(TimeZone.of("Asia/Tokyo")).date
    val timeWidth = if (wide) 52.dp else 46.dp
    val railWidth = if (wide) 30.dp else 26.dp

    Column(modifier = modifier.fillMaxWidth()) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
            Text(strings.broadcastLogTitle, style = playerTextStyle(17, FontWeight.SemiBold), color = palette.ink, modifier = Modifier.weight(1f))
            Text(
                text = strings.todayWithDate(today.monthNumber, today.dayOfMonth, today.dayOfWeek),
                style = playerTextStyle(13),
                color = palette.ink2,
            )
        }
        Column(
            modifier = if (fillHeight) {
                Modifier.padding(top = 6.dp).weight(1f, fill = false).verticalScroll(rowsScroll)
            } else {
                Modifier.padding(top = 6.dp)
            }.fadeInOnChange(lines.isEmpty()),
        ) {
            if (lines.isEmpty()) {
                Text(
                    text = if (isLoading) strings.loading else strings.noScheduleAvailable,
                    style = playerTextStyle(13),
                    color = palette.ink2,
                    modifier = Modifier.padding(vertical = 12.dp),
                )
            }
            lines.forEach { line ->
                key(line.key()) {
                when (line) {
                    is LogLine.Program -> ProgramLine(
                        entry = line.entry,
                        replaying = line.entry.program.startAt == replayingStartAt,
                        // 整档从头回听：只给已经播完、还能回听的节目（正在回听的那一档不用）。
                        onPlay = onPlayProgram
                            ?.takeIf {
                                line.entry.status == ProgramStatus.Replayable &&
                                    line.entry.program.startAt != replayingStartAt
                            }
                            ?.let { play -> { play(line.entry.program) } },
                        expanded = line.entry.program.startAt in expanded,
                        onToggle = {
                            val key = line.entry.program.startAt
                            expanded = if (key in expanded) expanded - key else expanded + key
                        },
                        timeWidth = timeWidth,
                        railWidth = railWidth,
                        wide = wide,
                        columns = columns,
                    )
                    is LogLine.Song -> AnimatedVisibility(
                        visibleState = remember { MutableTransitionState(line.visible && !shown.hasContent) }
                            .apply { targetState = line.visible },
                        enter = expandVertically(animationSpec = tween(durationMillis = 320, easing = RadikoMotion.Ease)) + fadeIn(tween(durationMillis = 240)),
                        exit = shrinkVertically(animationSpec = tween(durationMillis = 320, easing = RadikoMotion.Ease)) + fadeOut(tween(durationMillis = 160)),
                    ) {
                        SongLine(
                            song = line.song,
                            program = line.program,
                            active = replayingStartAt != null && line.song.startCompact == activeSongStart,
                            onPlaySong = onPlaySong?.takeIf { line.playable },
                            timeWidth = timeWidth,
                            railWidth = railWidth,
                            wide = wide,
                            columns = columns,
                        )
                    }
                    is LogLine.Now -> NowLine(
                        time = calendarClock(line.start),
                        timeWidth = timeWidth,
                        railWidth = railWidth,
                        modifier = Modifier.onPlaced { nowLineY = it.positionInParent().y.toInt() },
                    )
                }
                }
            }
        }
        // 直播：日志比窗口高时，打开就滚到「现在」那条线附近（线放在可见区域靠下的位置，前面的歌也能看到）。
        if (fillHeight && replayingStartAt == null) {
            LaunchedEffect(nowLineY != null, entries.firstOrNull()?.program?.startAt) {
                val y = nowLineY ?: return@LaunchedEffect
                rowsScroll.scrollTo((y - rowsScroll.viewportSize * 2 / 3).coerceAtLeast(0))
            }
        }
        HorizontalDivider(thickness = 1.dp, color = palette.line, modifier = Modifier.padding(top = 4.dp))
        val scheduleInteraction = remember { MutableInteractionSource() }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .alpha(animatedHoverAlpha(scheduleInteraction))
                .hoverIfSupported(scheduleInteraction)
                .clickable(interactionSource = scheduleInteraction, indication = null, role = Role.Button, onClick = onOpenSchedule),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = strings.fullScheduleEntry(todayProgramCount),
                style = playerTextStyle(14, FontWeight.Medium),
                color = palette.info,
                modifier = Modifier.weight(1f),
            )
            Icon(PlayerIcons.ChevronRight, contentDescription = null, tint = palette.info, modifier = Modifier.size(18.dp))
        }
    }
}

/** 每一行在列表里的身份：展开、收起时同一行的动画状态不会串到别的行上。 */
private fun LogLine.key(): String = when (this) {
    is LogLine.Program -> "p:${entry.program.startAt}"
    is LogLine.Song -> "s:${program.startAt}:${song.startCompact}:${song.title}"
    is LogLine.Now -> "now"
}

/** 宽日志（columns）里主持人 / 歌手那一列的宽度；后面是「N 首歌」[LogCountColumn] 和 ▶。 */
private val LogPersonColumn = 260.dp
private val LogCountColumn = 76.dp
private val LogColumnGap = 16.dp

/** 时间轴上的圆点。 */
private class RailDot(val size: Dp, val top: Dp, val fill: Color, val border: Color? = null)

/** 一行日志：左边时间、中间竖线和圆点、右边内容。竖线贯穿整行，未播出的部分画成虚线。 */
@Composable
private fun RailRow(
    modifier: Modifier = Modifier,
    timeWidth: Dp,
    railWidth: Dp,
    timeTop: Dp,
    dashed: Boolean,
    dot: RailDot,
    time: @Composable () -> Unit,
    content: @Composable () -> Unit,
) {
    val lineColor = radikoPalette().lineStrong
    Row(modifier = modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
        Box(
            modifier = Modifier.width(timeWidth).padding(top = timeTop),
            contentAlignment = Alignment.TopEnd,
        ) { time() }
        Box(
            modifier = Modifier
                .width(railWidth)
                .fillMaxHeight()
                .drawBehind {
                    val x = railWidth.toPx() / 2f - 0.5.dp.toPx()
                    drawLine(
                        color = lineColor,
                        start = Offset(x, 0f),
                        end = Offset(x, size.height),
                        strokeWidth = 1.dp.toPx(),
                        pathEffect = if (dashed) PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx())) else null,
                    )
                    val radius = dot.size.toPx() / 2f
                    val center = Offset(x, dot.top.toPx() + radius)
                    drawCircle(color = dot.fill, radius = radius, center = center)
                    dot.border?.let { border ->
                        val stroke = 2.dp.toPx()
                        drawCircle(color = border, radius = radius - stroke / 2f, center = center, style = Stroke(stroke))
                    }
                },
        )
        Box(modifier = Modifier.weight(1f)) { content() }
    }
}

@Composable
private fun ProgramLine(
    entry: LogProgram,
    replaying: Boolean,
    expanded: Boolean,
    onToggle: () -> Unit,
    /** 可以回听时：点节目名或右边的 ▶，从这一档开头回听。 */
    onPlay: (() -> Unit)?,
    timeWidth: Dp,
    railWidth: Dp,
    wide: Boolean,
    columns: Boolean,
) {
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
        timeWidth = timeWidth,
        railWidth = railWidth,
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
            // 回听中的那一档歌已经全部展开，不用再折叠。
            if (past && !replaying && entry.songs.isNotEmpty()) {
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
                    Text(strings.songCount(entry.songs.size), style = playerTextStyle(13, FontWeight.Medium), color = palette.info)
                    Icon(
                        PlayerIcons.ChevronDown,
                        contentDescription = null,
                        tint = palette.info,
                        modifier = Modifier.size(14.dp).rotate(turn),
                    )
                }
            }
        }
        if (columns) {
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
                if (replaying) {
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

@Composable
private fun SongLine(
    song: OnAirSong,
    program: ProgramEntry,
    active: Boolean,
    onPlaySong: ((ProgramEntry, OnAirSong) -> Unit)?,
    timeWidth: Dp,
    railWidth: Dp,
    wide: Boolean,
    columns: Boolean,
) {
    val strings = appStrings()
    val palette = radikoPalette()
    val tour = LocalTour.current
    val time = calendarClock(song.startCompact)
    RailRow(
        timeWidth = timeWidth,
        railWidth = railWidth,
        timeTop = 15.dp,
        dashed = false,
        dot = RailDot(size = 5.dp, top = 21.dp, fill = if (active) palette.replay else palette.ink2),
        time = { Text(time, style = playerTextStyle(12), color = palette.ink2) },
    ) {
        if (columns) {
            // 宽栏：封面 + 歌名 | 歌手 | （空，对齐节目的「N 首歌」）| ▶。
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(LogColumnGap),
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    SongArtwork(imageUrl = song.imageUrl, size = 36.dp, placeholder = palette.surfaceSunken, corner = 5)
                    Text(
                        text = song.title,
                        style = playerTextStyle(14, if (active) FontWeight.SemiBold else FontWeight.Medium),
                        color = if (active) palette.replay else palette.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = song.artist,
                    style = playerTextStyle(13),
                    color = palette.ink2,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.width(LogPersonColumn),
                )
                Spacer(modifier = Modifier.width(LogCountColumn))
                PlayCircle(
                    label = strings.playFromSong(time),
                    onClick = onPlaySong?.let { play -> { tour?.done(TipId.Log); play(program, song) } },
                    modifier = Modifier.tourAnchor(TipId.Log, enabled = onPlaySong != null),
                )
            }
            return@RailRow
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (wide) 12.dp else 10.dp),
        ) {
            SongArtwork(imageUrl = song.imageUrl, size = 36.dp, placeholder = palette.surfaceSunken, corner = 5)
            if (wide) {
                Text(
                    text = buildAnnotatedString {
                        withStyle(
                            SpanStyle(
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                                color = if (active) palette.replay else Color.Unspecified,
                            ),
                        ) { append(song.title) }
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
                    Text(
                        song.title,
                        style = playerTextStyle(14, if (active) FontWeight.SemiBold else FontWeight.Medium),
                        color = if (active) palette.replay else palette.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(song.artist, style = playerTextStyle(12), color = palette.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            PlayCircle(
                label = strings.playFromSong(time),
                onClick = onPlaySong?.let { play -> { tour?.done(TipId.Log); play(program, song) } },
                modifier = Modifier.tourAnchor(TipId.Log, enabled = onPlaySong != null),
            )
        }
    }
}

/**
 * 日志里的 ▶：32dp 细边圆钮。悬停细框和 ▶ 渐变成瑠璃、放大到 108%；按下缩回。
 * [onClick] 为 null 时置灰、不能点。歌和可回听的节目共用。
 */
@Composable
private fun PlayCircle(label: String, onClick: (() -> Unit)?, modifier: Modifier = Modifier) {
    val palette = radikoPalette()
    val interactionSource = remember { MutableInteractionSource() }
    val frame = animatedFrame(interactionSource, restColor = palette.lineStrong, hoverScale = 1.08f, pressScale = 0.94f)
    val glyph = animatedHoverTint(interactionSource, rest = palette.ink, hover = palette.lineHover)
    Box(
        modifier = modifier
            .size(32.dp)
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
private fun NowLine(time: String, timeWidth: Dp, railWidth: Dp, modifier: Modifier = Modifier) {
    val palette = radikoPalette()
    RailRow(
        modifier = modifier,
        timeWidth = timeWidth,
        railWidth = railWidth,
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

/** 日志是不是已经显示过内容（不是 State：只在新的一行第一次出现时读一下）。 */
private class LogShown {
    var hasContent = false
}
