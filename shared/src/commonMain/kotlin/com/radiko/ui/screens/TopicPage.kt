package com.radiko.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import com.radiko.discover.ChainNow
import com.radiko.discover.Topic
import com.radiko.discover.TopicTalk
import com.radiko.discover.toProgram
import com.radiko.i18n.discoverStrings
import com.radiko.i18n.savedStrings
import com.radiko.library.LaterPart
import com.radiko.people.showTitle
import com.radiko.program.isReplayableAt
import com.radiko.program.tokyoCompactTimestamp
import com.radiko.station.StationRegistry
import com.radiko.subtitles.TranslateKind
import com.radiko.ui.theme.radikoPalette
import com.radiko.ui.viewmodel.RadikoAppGraph
import kotlinx.datetime.Instant

private fun stampOf(millis: Long): String = tokyoCompactTimestamp(Instant.fromEpochMilliseconds(millis))
internal fun stationNameOf(stationId: String): String = StationRegistry.getStation(stationId)?.name ?: stationId

private val TopicMetrics = LogMetrics(time = 46.dp, rail = 26.dp, wide = false, columns = false)

/**
 * 一个话题（canvas「一个话题」）：一条跨电台的时间轴，和播放页的「节目时间轴」同一种行，只是每一行换一个台。
 * 点「连着听」在这里就开始放，正在听的那一行和谱上的那一块变红；只是新闻里念到的收在最下面，不算在连着听里。
 * Web 端是 discover/TopicPage.tsx。
 */
@Composable
internal fun TopicPage(
    topic: Topic,
    dayKey: String,
    areaName: String,
    /** 能连着听的那几档。 */
    playable: List<TopicTalk>,
    /** 正在连着听这个话题；没有时为 null。 */
    chain: ChainNow?,
    now: Instant,
    /** 大按钮：开始、暂停、接着放。 */
    onToggle: () -> Unit,
    /** 从这一档开始连着听。 */
    onPlayFrom: (TopicTalk) -> Unit,
    /** 只听新闻里的这一段。 */
    onPlayPart: (TopicTalk) -> Unit,
) {
    val copy = discoverStrings()
    val saved = savedStrings()
    val palette = radikoPalette()
    val app = LocalAppActions.current
    val haptic = rememberTouchHaptic()
    val topics = remember(topic) { listOf(topic) }
    val texts = rememberTopicTexts(topics, topic)
    val text = texts.topic(topic)
    val total = playable.sumOf { it.millis }

    Text(listOf(copy.topicsTitle, areaName, dayLabel(dayKey)).joinToString(" · "), style = playerTextStyle(12, lineHeight = 1.5f), color = palette.ink2, modifier = Modifier.padding(top = 2.dp))
    Column(modifier = Modifier.fillMaxWidth().animateContentSize(tween(280, easing = RadikoMotion.EaseSlide))) {
        Row(modifier = Modifier.padding(top = 4.dp), verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(text.title, style = playerTextStyle(20, FontWeight.Bold, 1.45f), color = palette.ink, modifier = Modifier.weight(1f).fadeInOnChange(text.japanese))
            TranslateButton(texts.translate, TranslateKind.Discover)
        }
        if (text.description.isNotEmpty()) Text(text.description, style = playerTextStyle(14, lineHeight = 1.7f), color = palette.ink, modifier = Modifier.padding(top = 7.dp).fadeInOnChange(text.japanese))
    }
    if (playable.isNotEmpty()) {
        Row(modifier = Modifier.fillMaxWidth().padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val interaction = remember { MutableInteractionSource() }
            val press = animatedPressScale(interaction, hoverScale = 1.06f, pressScale = 0.94f)
            Row(
                modifier = Modifier.weight(1f).hoverIfSupported(interaction).clickable(interactionSource = interaction, indication = null, role = Role.Button) {
                    haptic()
                    onToggle()
                },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(Modifier.size(48.dp).scaled(press).background(palette.replay, CircleShape), contentAlignment = Alignment.Center) {
                    GlyphSwap(if (chain?.playing == true) PlayerIcons.Pause else PlayerIcons.Play) { Icon(it, contentDescription = null, tint = palette.onReplay, modifier = Modifier.size(21.dp)) }
                }
                Column {
                    Text(copy.playAll, style = playerTextStyle(15, FontWeight.SemiBold, 1.4f), color = palette.ink)
                    Text(copy.programsAndLength(playable.size, total), style = playerTextStyle(12, lineHeight = 1.5f), color = palette.ink2)
                }
            }
            Pill(PlayerIcons.Share, saved.share, onClick = {
                // 分享的是正在听的那一档；还没开始听时是第一档。
                val talk = topic.talks.firstOrNull { it.id == chain?.talkId } ?: playable.first()
                val at = Instant.fromEpochMilliseconds(talk.parts[0].start)
                app.share(Moment(talk.toProgram(), at, MomentAbout.Part(text.title, talk.performer.ifEmpty { showTitle(talk.title) }, null, at)))
            })
        }
    }
    DayStrip(topic, dayKey, Modifier.padding(top = 18.dp), active = chain?.talkId)
    DayAxis()
    if (topic.talks.isEmpty()) Text(copy.onlyNews, style = playerTextStyle(14), color = palette.ink2, modifier = Modifier.padding(top = 14.dp))
    Column(
        // 时刻那一列往左多出 8dp（和播放页的时间轴一样），右边照旧贴齐。
        modifier = Modifier.padding(top = 10.dp).layout { measurable, constraints ->
            val extra = 8.dp.roundToPx()
            val placeable = measurable.measure(constraints.offset(horizontal = extra))
            layout(placeable.width - extra, placeable.height) { placeable.place(-extra, 0) }
        },
    ) {
        val nextDay = topic.talks.indexOfFirst { stampOf(it.parts[0].start).take(8) > dayKey }
        topic.talks.forEachIndexed { index, talk ->
            if (index == nextDay) {
                RailRow(TopicMetrics, timeTop = 0.dp, dashed = false, dot = null, time = {}) {
                    Text(copy.afterMidnight(dayLabel(stampOf(talk.parts[0].start).take(8))), style = playerTextStyle(12, lineHeight = 1.5f), color = palette.ink2, modifier = Modifier.padding(top = 8.dp, bottom = 6.dp))
                }
            }
            TalkRow(talk, talk.said?.let(texts::said), active = chain?.talkId == talk.id, onPlay = { onPlayFrom(talk) }.takeIf { talk in playable })
        }
    }
    if (topic.news.isNotEmpty()) NewsFold(topic, now, onPlayPart)
}

/** 一行：几点、哪档节目、哪个台、谁在说、多久，和那一段在说什么。点节目看它的主页，▶ 从这里连着听；长按能加到稍后听、分享。 */
@Composable
private fun TalkRow(talk: TopicTalk, said: Pair<String, Boolean>?, active: Boolean, onPlay: (() -> Unit)?) {
    val copy = discoverStrings()
    val saved = savedStrings()
    val palette = radikoPalette()
    val app = LocalAppActions.current
    val haptic = rememberTouchHaptic()
    val title = showTitle(talk.title)
    val (start, end) = talk.parts[0]
    val time = calendarClock(stampOf(start))
    val program = talk.toProgram()
    val menu = {
        if (onPlay == null) {
            emptyList()
        } else {
            val item = program.toLater().copy(part = LaterPart(said?.first ?: title, stampOf(start), stampOf(end)))
            val added = RadikoAppGraph.libraryRepository.state.value.later.any { it.key == item.key }
            val at = Instant.fromEpochMilliseconds(start)
            listOf(
                RowMenuItem(PlayerIcons.Play, saved.playFromHere, time, run = onPlay),
                RowMenuItem(if (added) PlayerIcons.LaterAdded else PlayerIcons.Later, if (added) saved.laterRemove else saved.laterPart, copy.length(end - start)) { app.toggleLater(item) },
                RowMenuItem(PlayerIcons.Share, saved.sharePart) { app.share(Moment(program, at, MomentAbout.Part(said?.first ?: title, talk.performer.ifEmpty { title }, null, at))) },
            )
        }
    }
    val line: @Composable (Modifier) -> Unit = { modifier ->
        RailRow(
            modifier = modifier,
            metrics = TopicMetrics,
            timeTop = 13.dp,
            dashed = false,
            dot = if (active) RailDot(size = 11.dp, top = 17.dp, fill = palette.accent) else RailDot(size = 5.dp, top = 20.dp, fill = palette.ink2),
            time = { Text(time, style = playerTextStyle(12, if (active) FontWeight.SemiBold else FontWeight.Normal), color = if (active) palette.accent else palette.ink2) },
        ) {
            Row(modifier = Modifier.fillMaxWidth().padding(vertical = 11.dp), verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(modifier = Modifier.weight(1f).quietClick { app.openProgram(program.toDetailTarget()) }) {
                    Text(title, style = playerTextStyle(15, FontWeight.SemiBold), color = palette.ink)
                    Text(
                        listOf(stationNameOf(talk.stationId), copy.length(talk.millis), talk.performer).filter { it.isNotEmpty() }.joinToString(" · "),
                        style = playerTextStyle(12, lineHeight = 1.5f),
                        color = palette.ink2,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    said?.let { (text, japanese) -> Text(text, style = playerTextStyle(13, lineHeight = 1.65f), color = palette.ink2, modifier = Modifier.padding(top = 3.dp).fadeInOnChange(japanese)) }
                }
                if (active) {
                    CircleActionButton(PlayerIcons.Play, copy.playFrom(title), onClick = {
                        haptic()
                        onPlay?.invoke()
                    }, tint = palette.accent, borderColor = palette.accent, size = 36.dp, iconSize = 12.dp)
                } else {
                    PlayCircle(copy.playFrom(title), onPlay?.let { play -> { haptic(); play() } }, size = 36.dp)
                }
            }
        }
    }
    line(Modifier.rowMenu(enabled = onPlay != null, menu = menu, lift = { line(Modifier) }))
}

/** 「新闻里也播了 N 次」：点开列出来，点哪条听哪条。几乎只有新闻的话题没有别的可看，直接展开。 */
@Composable
private fun NewsFold(topic: Topic, now: Instant, onPlayPart: (TopicTalk) -> Unit) {
    val copy = discoverStrings()
    val palette = radikoPalette()
    var open by remember(topic.id) { mutableStateOf(topic.talks.isEmpty()) }
    val turn by animateFloatAsState(if (open) 180f else 0f, tween(320, easing = RadikoMotion.EaseSlide), label = "news_chevron")
    HorizontalDivider(thickness = 1.dp, color = palette.line, modifier = Modifier.padding(top = 6.dp))
    Row(modifier = Modifier.fillMaxWidth().height(48.dp).quietClick { open = !open }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(copy.newsFold(topic.news.size), style = playerTextStyle(14, FontWeight.Medium), color = palette.ink, modifier = Modifier.weight(1f))
        Text(copy.newsNote, style = playerTextStyle(12), color = palette.ink2)
        Icon(PlayerIcons.ChevronDown, contentDescription = null, tint = palette.ink2, modifier = Modifier.size(16.dp).rotate(turn))
    }
    AnimatedVisibility(
        visible = open,
        enter = expandVertically(tween(320, easing = RadikoMotion.EaseSlide)) + fadeIn(tween(280, delayMillis = 60)),
        exit = shrinkVertically(tween(300, easing = RadikoMotion.EaseSlide)) + fadeOut(tween(160)),
    ) {
        Column {
            topic.news.forEach { talk ->
                Row(
                    modifier = Modifier.fillMaxWidth().height(44.dp).quietClick(enabled = talk.toProgram().isReplayableAt(now)) { onPlayPart(talk) },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(calendarClock(stampOf(talk.parts[0].start)), style = playerTextStyle(13, FontWeight.Medium), color = palette.info, modifier = Modifier.width(40.dp))
                    Text(showTitle(talk.title), style = playerTextStyle(13), color = palette.ink, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    Text("${stationNameOf(talk.stationId)} · ${copy.length(talk.millis)}", style = playerTextStyle(12), color = palette.ink2, maxLines = 1)
                }
            }
        }
    }
}
