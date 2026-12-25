package com.radiko.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.radiko.i18n.appStrings
import com.radiko.i18n.discoverStrings
import com.radiko.i18n.savedStrings
import com.radiko.people.showTitle
import com.radiko.program.isReplayableAt
import com.radiko.search.PopularProgram
import com.radiko.station.StationRegistry
import com.radiko.subtitles.TranslateKind
import com.radiko.text.nfkc
import com.radiko.translate.translateStrings
import com.radiko.ui.theme.radikoPalette
import com.radiko.ui.viewmodel.RadikoAppGraph
import kotlin.time.TimeSource
import kotlinx.datetime.Instant

internal enum class ChartTab { Trend, Popular }

internal class ChartActions(
    /** 从头听，或者从那一刻开始。 */
    val onReplay: (PopularProgram, Instant?) -> Unit,
    val onOpenDetail: (DetailTarget) -> Unit,
)

private val PopularProgram.key: String get() = "$stationId@$startAt"
private fun PopularProgram.toDetailTarget() = DetailTarget(stationId, title, performer, startAt, endAt, imageUrl)

/** 主持人；名字已经写在节目名里的，不再写一遍。 */
private fun PopularProgram.host(): String = performer.takeUnless { it.nfkc() in showTitle(title) }.orEmpty()

/** 两个标题就是切换：选中的墨色加粗，下面那一小段韓紅花滑过去。右边放小字和按钮。 */
@Composable
internal fun <T : Any> HeadTabs(tabs: List<Pair<T, String>>, value: T, onChange: (T) -> Unit, modifier: Modifier = Modifier, line: Boolean = true, trailing: @Composable RowScope.() -> Unit) {
    val palette = radikoPalette()
    val haptic = rememberTouchHaptic()
    val places = remember { mutableStateMapOf<T, Float>() }
    val tick by animateFloatAsState(places[value] ?: 0f, tween(320, easing = RadikoMotion.EaseSlide), label = "chart_tick")
    Row(
        modifier = modifier
            .fillMaxWidth()
            .drawBehind {
                val hair = 1.dp.toPx()
                if (line) drawLine(palette.ink, Offset(0f, size.height - hair / 2), Offset(size.width, size.height - hair / 2), hair)
                drawLine(palette.accent, Offset(tick, size.height - hair), Offset(tick + 28.dp.toPx(), size.height - hair), 3.dp.toPx())
            }
            .padding(bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            tabs.forEach { (tab, label) ->
                val chosen = tab == value
                val interaction = remember { MutableInteractionSource() }
                Text(
                    label,
                    style = playerTextStyle(17, if (chosen) FontWeight.SemiBold else FontWeight.Medium),
                    color = animatedHoverTint(interaction, rest = if (chosen) palette.ink else palette.ink2),
                    maxLines = 1,
                    modifier = Modifier
                        .onPlaced { places[tab] = it.positionInParent().x }
                        .touchPadding(horizontal = 8.dp, vertical = 10.dp)
                        .hoverIfSupported(interaction)
                        .clickable(interactionSource = interaction, indication = null, role = Role.Tab) {
                            if (!chosen) haptic()
                            onChange(tab)
                        }
                        .semantics { selected = chosen }
                        .padding(horizontal = 8.dp, vertical = 10.dp),
                )
            }
        }
        trailing()
    }
}

@Composable
private fun ChartRow(rank: Int, program: PopularProgram, art: Boolean, now: Instant, label: String?, onOpen: () -> Unit, onPlay: () -> Unit) {
    val palette = radikoPalette()
    val title = showTitle(program.title)
    val station = StationRegistry.getStation(program.stationId)?.name ?: program.stationId
    val haptic = rememberTouchHaptic()
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(rank.toString(), style = playerTextStyle(17, FontWeight.SemiBold), color = if (rank <= 3) palette.accent else palette.ink2, modifier = Modifier.width(24.dp))
        if (art) {
            Box(Modifier.size(80.dp, 50.dp).clip(RoundedCornerShape(6.dp)).border(1.dp, palette.line, RoundedCornerShape(6.dp))) {
                program.imageUrl?.let { AsyncImage(it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
            }
        }
        Column(modifier = Modifier.weight(1f).semantics { label?.let { contentDescription = it } }.quietClick(onClick = onOpen)) {
            Text(title, style = playerTextStyle(15, FontWeight.SemiBold, 1.4f), color = palette.ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
            program.host().takeIf { it.isNotEmpty() }?.let { Text(it, style = playerTextStyle(12, lineHeight = 1.5f), color = palette.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            Text("$station · ${dayAndClock(program.startAt).first}", style = playerTextStyle(12, lineHeight = 1.5f), color = palette.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (program.toProgramEntry()?.isReplayableAt(now) == true) {
            CircleActionButton(PlayerIcons.Play, "${savedStrings().playFromStart} $title", onClick = {
                haptic()
                onPlay()
            }, iconSize = 14.dp)
        }
    }
}

/**
 * 飙升榜（canvas「飙升榜」）：点一档展开它的三段看点，点哪段从哪里听，一次只开一档，第一名先开着。
 * radiko 只给名次，不给涨了多少，所以没有涨幅和箭头。
 */
@Composable
internal fun TrendList(programs: List<PopularProgram>, now: Instant, actions: ChartActions, modifier: Modifier = Modifier) {
    val palette = radikoPalette()
    val copy = discoverStrings()
    val saved = savedStrings()
    val tcopy = translateStrings()
    val app = LocalAppActions.current
    val translate = rememberTranslate()
    val shownAt = remember { TimeSource.Monotonic.markNow() }
    // null 是还没点过：第一名开着；空的是都收起来了。
    var picked by remember { mutableStateOf<String?>(null) }
    val open = picked ?: programs.firstOrNull()?.key
    Column(modifier = modifier.fillMaxWidth()) {
        programs.forEachIndexed { index, program ->
            val title = showTitle(program.title)
            val entry = program.toProgramEntry()
            val line: @Composable () -> Unit = {
                ChartRow(index + 1, program, art = true, now, copy.highlightsOf(title), onOpen = { picked = if (open == program.key) "" else program.key }, onPlay = { actions.onReplay(program, null) })
            }
            val menu = {
                val item = entry?.toLater()
                listOfNotNull(
                    RowMenuItem(PlayerIcons.Play, saved.playFromStart) { actions.onReplay(program, null) }.takeIf { entry?.isReplayableAt(now) == true },
                    item?.takeIf { entry.isReplayableAt(now) }?.let {
                        val added = RadikoAppGraph.libraryRepository.state.value.later.any { later -> later.key == it.key }
                        RowMenuItem(if (added) PlayerIcons.LaterAdded else PlayerIcons.Later, if (added) saved.laterRemove else saved.laterProgram) { app.toggleLater(it) }
                    },
                    RowMenuItem(PlayerIcons.ChevronRight, tcopy.programHome) { actions.onOpenDetail(program.toDetailTarget()) },
                )
            }
            Column(modifier = Modifier.staggeredEnter(index, shownAt).fillMaxWidth().bottomHairline(palette.line)) {
                Box(Modifier.rowMenu(menu = menu, lift = line)) { line() }
                AnimatedVisibility(
                    visible = open == program.key,
                    enter = expandVertically(tween(320, easing = RadikoMotion.EaseSlide)) + fadeIn(tween(280, delayMillis = 60)),
                    exit = shrinkVertically(tween(300, easing = RadikoMotion.EaseSlide)) + fadeOut(tween(160)),
                ) {
                    Column(modifier = Modifier.padding(start = 34.dp, bottom = 8.dp)) {
                        if (entry != null) HighlightRows(translate, translate.auto(TranslateKind.Discover), title, entry, top = 0.dp, lines = 3) { actions.onReplay(program, Instant.fromEpochMilliseconds(it)) }
                        TextLink(tcopy.programHome, size = 13, height = 40.dp) { actions.onOpenDetail(program.toDetailTarget()) }
                    }
                }
            }
        }
    }
}

/** 「大家在回听」：一个地区过去 7 天回听最多的，没有图片，像目录一样的一列字；点名字看节目主页，▶ 从头听。 */
@Composable
internal fun PopularList(programs: List<PopularProgram>, now: Instant, actions: ChartActions, modifier: Modifier = Modifier) {
    val palette = radikoPalette()
    val shownAt = remember { TimeSource.Monotonic.markNow() }
    Column(modifier = modifier.fillMaxWidth()) {
        programs.forEachIndexed { index, program ->
            Box(Modifier.staggeredEnter(index, shownAt).bottomHairline(palette.line)) {
                ChartRow(index + 1, program, art = false, now, null, onOpen = { actions.onOpenDetail(program.toDetailTarget()) }, onPlay = { actions.onReplay(program, null) })
            }
        }
    }
}

/** 飙升榜和大家在回听的标题。取到了的才有。 */
@Composable
internal fun ChartHead(tab: ChartTab, tabs: List<ChartTab>, nationwide: String, areaLabel: String, onTab: (ChartTab) -> Unit, modifier: Modifier = Modifier) {
    val strings = appStrings()
    val copy = discoverStrings()
    HeadTabs(tabs.map { it to if (it == ChartTab.Trend) copy.trendTitle else strings.popularTitle }, tab, onTab, modifier) {
        ChartNote(tab, nationwide, areaLabel, Modifier.weight(1f))
    }
}

/** 「全国」或「东京 · 过去 7 天」，飙升榜再带一个「译」。 */
@Composable
internal fun RowScope.ChartNote(tab: ChartTab, nationwide: String, areaLabel: String, modifier: Modifier = Modifier) {
    Text(
        if (tab == ChartTab.Trend) nationwide else appStrings().popularSubtitle(areaLabel),
        style = playerTextStyle(12),
        color = radikoPalette().ink2,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        textAlign = androidx.compose.ui.text.style.TextAlign.End,
        modifier = modifier,
    )
    if (tab == ChartTab.Trend) TranslateButton(rememberTranslate(), TranslateKind.Discover)
}
