package com.radiko.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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

    data class Song(val song: OnAirSong, val program: ProgramEntry) : LogLine {
        override val start: String get() = song.startCompact
    }

    data class Now(override val start: String) : LogLine
}

/**
 * 播出日志：只显示现在前后几档（见 [broadcastLogPrograms]），按日历日期写时间（深夜是 00:00）。
 * 正在播的这档展开它已经播过的歌；之前那档折叠成「9 首歌 ⌄」，点开再看。
 * 回听时（[replayingStartAt]）从回听的那一档开始：它标着「回听中」、歌全部展开，回听位置正在放的那首（[activeSongStart]）高亮。
 * 每首歌右边的 ▶ 是「从这首开始回听」这首歌所在的那一档，[onPlaySong] 为 null（回听开关关着）时置灰。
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
    wide: Boolean = false,
    replayingStartAt: String? = null,
    activeSongStart: String? = null,
) {
    val strings = appStrings()
    val palette = radikoPalette()
    var expanded by remember { mutableStateOf(emptySet<String>()) }
    val nowCompact = tokyoCompactTimestamp(now)
    val lines = buildList {
        entries.forEach { entry ->
            add(LogLine.Program(entry))
            val replaying = entry.program.startAt == replayingStartAt
            if (entry.status == ProgramStatus.OnAir || replaying || entry.program.startAt in expanded) {
                entry.songs.forEach { add(LogLine.Song(it, entry.program)) }
            }
        }
        if (isNotEmpty()) {
            val index = indexOfFirst { it.start > nowCompact }.takeIf { it >= 0 } ?: size
            add(index, LogLine.Now(nowCompact))
        }
    }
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
        Column(modifier = Modifier.padding(top = 6.dp)) {
            if (lines.isEmpty()) {
                Text(
                    text = if (isLoading) strings.loading else strings.noScheduleAvailable,
                    style = playerTextStyle(13),
                    color = palette.ink2,
                    modifier = Modifier.padding(vertical = 12.dp),
                )
            }
            lines.forEach { line ->
                when (line) {
                    is LogLine.Program -> ProgramLine(
                        entry = line.entry,
                        replaying = line.entry.program.startAt == replayingStartAt,
                        expanded = line.entry.program.startAt in expanded,
                        onToggle = {
                            val key = line.entry.program.startAt
                            expanded = if (key in expanded) expanded - key else expanded + key
                        },
                        timeWidth = timeWidth,
                        railWidth = railWidth,
                        wide = wide,
                    )
                    is LogLine.Song -> SongLine(
                        song = line.song,
                        program = line.program,
                        active = replayingStartAt != null && line.song.startCompact == activeSongStart,
                        onPlaySong = onPlaySong,
                        timeWidth = timeWidth,
                        railWidth = railWidth,
                        wide = wide,
                    )
                    is LogLine.Now -> NowLine(calendarClock(line.start), timeWidth, railWidth)
                }
            }
        }
        HorizontalDivider(thickness = 1.dp, color = palette.line, modifier = Modifier.padding(top = 4.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .clickable(role = Role.Button, onClick = onOpenSchedule),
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

/** 时间轴上的圆点。 */
private class RailDot(val size: Dp, val top: Dp, val fill: Color, val border: Color? = null)

/** 一行日志：左边时间、中间竖线和圆点、右边内容。竖线贯穿整行，未播出的部分画成虚线。 */
@Composable
private fun RailRow(
    timeWidth: Dp,
    railWidth: Dp,
    timeTop: Dp,
    dashed: Boolean,
    dot: RailDot,
    time: @Composable () -> Unit,
    content: @Composable () -> Unit,
) {
    val lineColor = radikoPalette().lineStrong
    Row(modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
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
    timeWidth: Dp,
    railWidth: Dp,
    wide: Boolean,
) {
    val strings = appStrings()
    val palette = radikoPalette()
    val past = entry.status == ProgramStatus.Replayable || entry.status == ProgramStatus.NotReplayable
    val onAir = entry.status == ProgramStatus.OnAir
    val textColor = if (past) palette.ink2 else palette.ink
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
                Row(
                    modifier = Modifier.height(32.dp).clickable(role = Role.Button, onClick = onToggle),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(strings.songCount(entry.songs.size), style = playerTextStyle(13, FontWeight.Medium), color = palette.info)
                    Icon(
                        if (expanded) PlayerIcons.ChevronUp else PlayerIcons.ChevronDown,
                        contentDescription = null,
                        tint = palette.info,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 10.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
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
                        color = palette.onReplay,
                        modifier = Modifier
                            .padding(top = 4.dp)
                            .background(palette.replay, RoundedCornerShape(4.dp))
                            .padding(horizontal = 6.dp, vertical = 1.dp),
                    )
                }
                if (!wide) countButton()
            }
            if (wide) countButton()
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
) {
    val strings = appStrings()
    val palette = radikoPalette()
    val time = calendarClock(song.startCompact)
    RailRow(
        timeWidth = timeWidth,
        railWidth = railWidth,
        timeTop = 15.dp,
        dashed = false,
        dot = RailDot(size = 5.dp, top = 21.dp, fill = if (active) palette.replay else palette.ink2),
        time = { Text(time, style = playerTextStyle(12), color = palette.ink2) },
    ) {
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
            val label = strings.playFromSong(time)
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .border(1.dp, palette.lineStrong, CircleShape)
                    .clickable(enabled = onPlaySong != null, role = Role.Button) { onPlaySong?.invoke(program, song) }
                    .semantics {
                        contentDescription = label
                        if (onPlaySong == null) disabled()
                    }
                    .alpha(if (onPlaySong == null) 0.35f else 1f),
                contentAlignment = Alignment.Center,
            ) {
                Icon(PlayerIcons.Play, contentDescription = null, tint = palette.ink, modifier = Modifier.size(12.dp))
            }
        }
    }
}

/** 「现在」：时间写在韓紅花小牌子上，右边一条红线。 */
@Composable
private fun NowLine(time: String, timeWidth: Dp, railWidth: Dp) {
    val palette = radikoPalette()
    RailRow(
        timeWidth = timeWidth,
        railWidth = railWidth,
        timeTop = 4.dp,
        dashed = true,
        dot = RailDot(size = 7.dp, top = 10.dp, fill = palette.accent),
        time = {
            Text(
                text = time,
                style = playerTextStyle(11, FontWeight.SemiBold),
                color = palette.onAccent,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .background(palette.accent, RoundedCornerShape(4.dp))
                    .padding(horizontal = 5.dp, vertical = 1.dp),
            )
        },
    ) {
        Box(modifier = Modifier.fillMaxWidth().height(26.dp), contentAlignment = Alignment.CenterStart) {
            Box(Modifier.fillMaxWidth().height(1.dp).background(palette.accent))
        }
    }
}
