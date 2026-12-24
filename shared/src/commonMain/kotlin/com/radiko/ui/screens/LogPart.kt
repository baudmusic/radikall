package com.radiko.ui.screens

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import coil3.compose.AsyncImage
import com.radiko.content.Chapter
import com.radiko.i18n.appStrings
import com.radiko.program.tokyoCompactTimestamp
import com.radiko.translate.translateStrings
import com.radiko.i18n.savedStrings
import com.radiko.library.LaterPart
import com.radiko.station.ProgramEntry
import com.radiko.ui.theme.radikoPalette
import com.radiko.ui.viewmodel.RadikoAppGraph
import kotlin.math.roundToInt
import kotlinx.datetime.Instant

/**
 * 时间轴里的一段谈话（嘉宾、栏目、新闻……）。平时只有标题和谁在说；点一下、或者正在听，才有摘要。
 * 译文占日文的位置，末尾「原文」就地换过去。没开自动翻译时那里是「翻译」，只翻这一段。
 * 圆点往下的红线是这一段听到哪里。右边的 ▶ 从这一段开头听。
 */
@Composable
internal fun LogPart(
    chapter: Chapter,
    content: ProgramChapters,
    /** 正在听的那段听到了哪里（0–1）；不是正在听的为 null。 */
    progress: Float?,
    expanded: Boolean,
    onToggle: () -> Unit,
    onPlay: (() -> Unit)?,
    metrics: LogMetrics,
    /** 哪一档里的：稍后听、分享要用。 */
    program: ProgramEntry,
    modifier: Modifier = Modifier,
) {
    val strings = appStrings()
    val copy = translateStrings()
    val saved = savedStrings()
    val palette = radikoPalette()
    val actions = LocalAppActions.current
    var original by remember { mutableStateOf(false) }
    val text = content.text(chapter)
    val translated = text != null && !original
    val title = chapterTitle(strings, chapter, text.takeIf { translated })
    val summary = if (chapter.isBrief) "" else if (translated) text?.summary.orEmpty() else chapter.summary
    val length = strings.duration(((chapter.end - chapter.start) / 60_000.0).roundToInt().coerceAtLeast(1))
    val openable = !chapter.isBrief && (chapter.summary.isNotEmpty() || text != null)
    val open = expanded && openable
    val active = progress != null
    val time = calendarClock(tokyoCompactTimestamp(Instant.fromEpochMilliseconds(chapter.start)))
    // 位置每几秒报一次：红线匀速往下走，不一格一格地跳。
    val heard by animateFloatAsState(progress ?: 0f, tween(durationMillis = 1_000, easing = LinearEasing), label = "part_progress")

    val swap: @Composable () -> Unit = {
        when {
            !open -> Unit
            text != null -> SwapLink(if (original) copy.translated else copy.original) { original = !original }
            content.waiting(chapter) -> Text(copy.translating, style = playerTextStyle(12), color = palette.ink2)
            content.translate.needed -> SwapLink(copy.translate) {
                // 还没填 key：带用户去填。
                if (content.translate.provider == null) actions.openTranslateSettings() else content.ask(chapter)
            }
        }
    }
    val titleInteraction = remember { MutableInteractionSource() }
    val copyBlock: @Composable (Modifier, @Composable () -> Unit) -> Unit = { blockModifier, foot ->
        // 展开、换成译文以后高度变了：平滑地收过去，下面的东西不跳。
        Column(modifier = blockModifier.animateContentSize(tween(durationMillis = 300, easing = RadikoMotion.EaseSlide))) {
            Column(
                modifier = Modifier.fillMaxWidth().then(
                    if (!openable) Modifier
                    else Modifier.hoverIfSupported(titleInteraction).clickable(interactionSource = titleInteraction, indication = null, role = Role.Button, onClick = onToggle),
                ),
            ) {
                Text(
                    text = title,
                    style = if (chapter.isBrief) playerTextStyle(14) else playerTextStyle(15, FontWeight.SemiBold),
                    color = if (chapter.isBrief) palette.ink2 else animatedHoverTint(titleInteraction, rest = palette.ink),
                    modifier = Modifier.fadeInOnChange(translated),
                )
                if (open && summary.isNotEmpty()) {
                    Text(
                        text = summary,
                        style = playerTextStyle(13, lineHeight = 1.65f),
                        color = palette.ink2,
                        modifier = Modifier.padding(top = 3.dp).fadeInOnChange(translated),
                    )
                }
            }
            foot()
        }
    }
    /** 嘉宾的名字和照片：点了看这个人还上了哪些节目。 */
    val openGuest = chapter.guest?.let { guest -> Modifier.quietClick { actions.openPerson(guest, chapter.guestImageUrl) } } ?: Modifier
    val from = Instant.fromEpochMilliseconds(chapter.start)
    val menu = {
        if (onPlay == null) {
            emptyList()
        } else {
            val item = program.toLater().copy(part = LaterPart(title, tokyoCompactTimestamp(from), tokyoCompactTimestamp(Instant.fromEpochMilliseconds(chapter.end))))
            val added = RadikoAppGraph.libraryRepository.state.value.later.any { it.key == item.key }
            listOf(
                RowMenuItem(PlayerIcons.Play, saved.playFromHere, time, run = onPlay),
                RowMenuItem(if (added) PlayerIcons.LaterAdded else PlayerIcons.Later, if (added) saved.laterRemove else saved.laterPart, length) { actions.toggleLater(item) },
                RowMenuItem(PlayerIcons.Share, saved.sharePart) { actions.share(Moment(program, from, MomentAbout.Part(title, chapterWho(strings, chapter), chapter.guestImageUrl, from))) },
            )
        }
    }
    val play: @Composable (Modifier) -> Unit = { playModifier -> PlayCircle(label = strings.playFromPart(time), onClick = onPlay, modifier = playModifier) }

    val line: @Composable (Modifier) -> Unit = { lineModifier -> RailRow(
        modifier = lineModifier,
        metrics = metrics,
        timeTop = 13.dp,
        dashed = false,
        dot = if (active) RailDot(size = 11.dp, top = 17.dp, fill = palette.accent) else RailDot(size = 5.dp, top = 20.dp, fill = palette.ink2),
        progress = if (active) RailProgress(palette.accent, top = 22.dp) { heard } else null,
        time = {
            Text(time, style = playerTextStyle(12, if (active) FontWeight.SemiBold else FontWeight.Normal), color = if (active) palette.accent else palette.ink2)
        },
    ) {
        if (metrics.columns) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 9.dp),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(LogColumnGap),
            ) {
                copyBlock(Modifier.weight(1f)) { Box(Modifier.padding(top = if (open) 4.dp else 0.dp)) { swap() } }
                Row(modifier = Modifier.width(LogPersonColumn).then(openGuest), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    chapter.guestImageUrl?.let { FaceCircle(it, 22.dp) }
                    Text(
                        text = chapter.guest ?: if (chapter.isBrief) "" else strings.partKind(chapter.kind),
                        style = playerTextStyle(13, lineHeight = 1.7f),
                        color = palette.ink2,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(length, style = playerTextStyle(13, lineHeight = 1.7f), color = palette.ink2, textAlign = TextAlign.End, maxLines = 1, modifier = Modifier.width(LogCountColumn))
                play(Modifier.offset(y = (-4).dp))
            }
        } else {
            Row(modifier = Modifier.fillMaxWidth().padding(vertical = 11.dp), verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                copyBlock(Modifier.weight(1f)) {
                    if (!chapter.isBrief) {
                        // 「谁在说 · 几分钟」和「原文 / 翻译」同一行，不多占地方。
                        Row(modifier = Modifier.fillMaxWidth().padding(top = 3.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(modifier = Modifier.weight(1f).then(openGuest), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                chapter.guestImageUrl?.let { FaceCircle(it, 22.dp) }
                                Text(
                                    text = "${chapterWho(strings, chapter)} · $length",
                                    style = playerTextStyle(12),
                                    color = palette.ink2,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            swap()
                        }
                    }
                }
                play(Modifier.offset(y = (-3).dp))
            }
        }
    } }
    line(modifier.rowMenu(enabled = onPlay != null, menu = menu, lift = { line(Modifier) }))
}

/** 「原文 / 译文」「翻译」这种小号的瑠璃色文字按钮。按的范围比字大一圈，但不多占地方。 */
@Composable
internal fun SwapLink(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    Text(
        text = text,
        style = playerTextStyle(12),
        color = radikoPalette().info,
        maxLines = 1,
        modifier = modifier
            .touchPadding(horizontal = 10.dp, vertical = 10.dp)
            .hoverIfSupported(interaction)
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 10.dp),
    )
}

/** 按的范围往外多出这么多，排版时当它不存在。 */
internal fun Modifier.touchPadding(horizontal: Dp, vertical: Dp): Modifier = layout { measurable, constraints ->
    val x = horizontal.roundToPx()
    val y = vertical.roundToPx()
    val placeable = measurable.measure(constraints.offset(2 * x, 2 * y))
    layout((placeable.width - 2 * x).coerceAtLeast(0), (placeable.height - 2 * y).coerceAtLeast(0)) { placeable.place(-x, -y) }
}

/** 人物照多半是半身或全身，脸在上面三分之一：从那里放大一点，小圆里才看得清是谁。 */
@Composable
internal fun FaceCircle(imageUrl: String, size: Dp, modifier: Modifier = Modifier) {
    Box(modifier = modifier.size(size).clip(CircleShape)) {
        AsyncImage(
            model = imageUrl,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            alignment = Alignment.TopCenter,
            modifier = Modifier.fillMaxSize().graphicsLayer {
                scaleX = 1.9f
                scaleY = 1.9f
                transformOrigin = TransformOrigin(0.5f, 0.24f)
            },
        )
    }
}

/** 细框里几格选一个（全部 / 谈话 / 歌曲、日文 / 中文 / 都看）：选中的一格是韓紅花细框，和设置页的分段一样。 */
@Composable
internal fun <T> SegmentedPills(
    options: List<T>,
    selected: T,
    onSelect: (T) -> Unit,
    label: String,
    text: (T) -> String,
    modifier: Modifier = Modifier,
) {
    val palette = radikoPalette()
    Row(
        modifier = modifier
            .border(1.dp, palette.lineStrong, RoundedCornerShape(17.dp))
            .padding(2.dp)
            .semantics { contentDescription = label },
    ) {
        options.forEach { option ->
            val chosen = option == selected
            val interaction = remember { MutableInteractionSource() }
            val frame = animatedFrame(
                interaction,
                restColor = Color.Transparent,
                selectedColor = palette.accent.takeIf { chosen },
                hoverScale = 1f,
                pressScale = 0.96f,
            )
            Box(
                modifier = Modifier
                    .height(28.dp)
                    .scaled(frame)
                    .clip(RoundedCornerShape(14.dp))
                    .frameBorder(1.dp, frame, RoundedCornerShape(14.dp))
                    .hoverIfSupported(interaction)
                    .clickable(interactionSource = interaction, indication = null, role = Role.RadioButton) { onSelect(option) }
                    .semantics { this.selected = chosen }
                    .padding(horizontal = 11.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = text(option),
                    style = playerTextStyle(13, if (chosen) FontWeight.SemiBold else FontWeight.Normal),
                    color = if (chosen) palette.ink else palette.ink2,
                    maxLines = 1,
                )
            }
        }
    }
}
