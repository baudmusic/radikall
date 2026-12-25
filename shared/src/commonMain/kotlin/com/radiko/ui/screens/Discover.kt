package com.radiko.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.radiko.discover.ChainNow
import com.radiko.discover.Topic
import com.radiko.discover.TopicDay
import com.radiko.i18n.appStrings
import com.radiko.i18n.discoverStrings
import com.radiko.i18n.podcastStrings
import com.radiko.podcast.podcastsSupported
import com.radiko.i18n.savedStrings
import com.radiko.search.PopularProgram
import com.radiko.subtitles.TranslateKind
import com.radiko.ui.theme.radikoPalette
import kotlinx.datetime.Instant

/** 手机上每块先露几条，桌面上露几条；其余的点「全部」。 */
private const val PHONE_TOPICS = 4
private const val PHONE_CHART = 5
private const val WIDE_CHART = 8

/** 话题第一次要一两秒才整理好：最多等这么久，再晚到的平滑地撑开。 */
private const val WAIT_MS = 1_200L

internal enum class DiscoverPage { Topics, Trend, Popular }

/** 发现页要的资料和动作，发现页本身、搜索结果右边的榜、点「全部」以后的整张共用。 */
internal class DiscoverModel(
    val day: TopicDay?,
    /** 问过了：有就是有，没有就是真的没有。 */
    val settled: Boolean,
    val trend: List<PopularProgram>,
    val popular: List<PopularProgram>,
    /** 话题实际是哪个地区的。 */
    val topicArea: String,
    val popularArea: String,
    val nationwide: String,
    val now: Instant,
    val chain: ChainNow?,
    val chartTab: ChartTab,
    val onChartTab: (ChartTab) -> Unit,
    val canPlayTopic: (Topic) -> Boolean,
    val onOpenTopic: (Topic) -> Unit,
    val onPlayTopic: (Topic) -> Unit,
    val onSeeAll: (DiscoverPage) -> Unit,
    val chart: ChartActions,
    /** 「按类型找节目」看哪个地区、打开着哪一类。 */
    val genreArea: String,
    val genre: GenrePick?,
    val onGenre: (GenrePick?) -> Unit,
)

/** 发现页的两边：广播（今日话题、飙升榜）和播客。 */
internal enum class DiscoverSide { Radio, Podcast }

/** 一行大字切「广播 / 播客」（canvas「Radikall 播客 · 找播客」），下面只有选中的那一边。 */
@Composable
private fun DiscoverSides(side: DiscoverSide, onSide: (DiscoverSide) -> Unit, modifier: Modifier = Modifier) {
    val palette = radikoPalette()
    val copy = podcastStrings()
    val haptic = rememberTouchHaptic()
    Row(modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
        DiscoverSide.entries.forEach { value ->
            val chosen = value == side
            val interaction = remember { MutableInteractionSource() }
            Text(
                if (value == DiscoverSide.Radio) copy.radio else copy.podcast,
                style = playerTextStyle(20, if (chosen) FontWeight.Bold else FontWeight.Medium, 1.4f),
                color = animatedHoverTint(interaction, rest = if (chosen) palette.ink else palette.ink2),
                modifier = Modifier
                    .touchPadding(horizontal = 10.dp, vertical = 0.dp)
                    .height(44.dp)
                    .wrapContentHeight(Alignment.CenterVertically)
                    .hoverIfSupported(interaction)
                    .clickable(interactionSource = interaction, indication = null, role = Role.Tab) {
                        if (!chosen) {
                            haptic()
                            onSide(value)
                        }
                    }
                    .semantics { selected = chosen }
                    .padding(horizontal = 10.dp),
            )
        }
    }
}

/**
 * 发现页还没输入时的内容。播客那边切过来才画、才去取，停在广播时一个播客的请求都没有。
 * 换边和换分区一样：旧的马上淡掉，新的从下面浮上来。
 */
@Composable
internal fun DiscoverHome(model: DiscoverModel, podcasts: PodcastFinderState, side: DiscoverSide, onSide: (DiscoverSide) -> Unit, wide: Boolean, scroll: ScrollState, podcastScroll: ScrollState, modifier: Modifier = Modifier, hint: (@Composable () -> Unit)? = null) {
    val margin = if (wide) 32.dp else 16.dp
    Column(modifier.fillMaxSize()) {
        // 手机上打开一类时这一行收起来，面板升到顶上。
        AnimatedVisibility(
            podcastsSupported && (wide || model.genre == null),
            enter = expandVertically(tween(420, easing = RadikoMotion.EaseSlide)) + fadeIn(tween(240, delayMillis = 100)),
            exit = shrinkVertically(tween(420, easing = RadikoMotion.EaseSlide)) + fadeOut(tween(160)),
        ) { DiscoverSides(side, onSide, Modifier.padding(horizontal = margin)) }
        val rise = with(LocalDensity.current) { 8.dp.roundToPx() }
        AnimatedContent(
            targetState = side,
            transitionSpec = {
                (fadeIn(tween(220, easing = RadikoMotion.Ease)) + slideInVertically(tween(260, easing = RadikoMotion.Ease)) { rise }).togetherWith(fadeOut(tween(80))).using(null)
            },
            modifier = Modifier.weight(1f),
            label = "discover_side",
        ) { shown ->
            if (shown == DiscoverSide.Radio) Discover(model, wide, scroll, margin, hint)
            else Box(Modifier.padding(horizontal = if (wide) margin else 0.dp)) { PodcastFinder(podcasts, wide, model.now, podcastScroll) }
        }
    }
}

/**
 * 广播那一边（canvas「发现」）：最上面是按类型找节目的面板（[GenreStage]），点开一类时下面的让开；
 * 下面是今日话题、飙升榜（和「大家在回听」并成一块）。
 * 桌面上左边是全部话题，右边是榜。Web 端是 discover/Discover.tsx。
 */
@Composable
internal fun Discover(model: DiscoverModel, wide: Boolean, scroll: ScrollState, margin: Dp, hint: (@Composable () -> Unit)? = null) {
    val day = model.day
    val ready = rememberReady(day != null || model.settled, WAIT_MS)
    val topics: @Composable () -> Unit = {
        AnimatedVisibility(visible = ready && day != null, enter = expandVertically(tween(420, easing = RadikoMotion.EaseSlide)) + fadeIn(tween(320, delayMillis = 80))) {
            if (day != null) {
                Column(modifier = Modifier.padding(top = 14.dp)) {
                    TopicsHead(discoverStrings().topicsTitle, model.topicArea, day)
                    TopicList(day, if (wide) day.topics else day.topics.take(PHONE_TOPICS), wide, model.chain, model.canPlayTopic, model.onOpenTopic, model.onPlayTopic)
                    if (!wide && day.topics.size > PHONE_TOPICS) SeeAll(day.topics.size) { model.onSeeAll(DiscoverPage.Topics) }
                }
            }
        }
    }
    val chart: @Composable () -> Unit = { if (ready) ChartSection(model, if (wide) WIDE_CHART else PHONE_CHART, Modifier.padding(top = if (wide) 14.dp else 22.dp)) }
    GenreStage(model.genre, model.onGenre, model.genreArea, model.popularArea, model.popular, model.now, wide, margin, scroll, model.chart) {
        hint?.let { Column(Modifier.padding(top = 14.dp, bottom = 4.dp)) { it() } }
        if (wide) {
            Row(horizontalArrangement = Arrangement.spacedBy(64.dp)) {
                Column(Modifier.weight(1f)) { topics() }
                Column(Modifier.width(420.dp)) { chart() }
            }
        } else {
            topics()
            chart()
        }
    }
}

@Composable
private fun SeeAll(count: Int, onClick: () -> Unit) {
    val haptic = rememberTouchHaptic()
    TextLink(savedStrings().all(count), trailing = PlayerIcons.ChevronRight, size = 13, height = 44.dp, color = radikoPalette().ink2, modifier = Modifier.padding(top = 4.dp)) {
        haptic()
        onClick()
    }
}

@Composable
private fun TopicsHead(title: String, area: String, day: TopicDay) {
    SectionHead(title) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("$area · ${dayLabel(day.dayKey)}", style = playerTextStyle(12), color = radikoPalette().ink2, maxLines = 1, overflow = TextOverflow.Ellipsis)
            TranslateButton(rememberTranslate(), TranslateKind.Discover)
        }
    }
}

/** 日历日期：「12/22 周二」。 */
@Composable
internal fun dayLabel(dayKey: String): String = dayKeyDate(dayKey)?.let { appStrings().monthDayWeekday(it.monthNumber, it.dayOfMonth, it.dayOfWeek) }.orEmpty()

/** 飙升榜和大家在回听。哪个没取到就只留另一个。[limit] 为 null 是整张。 */
@Composable
internal fun ChartSection(model: DiscoverModel, limit: Int?, modifier: Modifier = Modifier, page: ChartTab = model.chartTab) {
    val lists = mapOf(ChartTab.Trend to model.trend, ChartTab.Popular to model.popular)
    val tabs = ChartTab.entries.filter { lists.getValue(it).isNotEmpty() }
    val tab = page.takeIf { it in tabs } ?: tabs.firstOrNull() ?: return
    val programs = lists.getValue(tab)
    val shown = if (limit == null) programs else programs.take(limit)
    Column(modifier = modifier.fillMaxWidth()) {
        if (limit == null) {
            SectionHead(discoverStrings().programs(programs.size)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) { ChartNote(tab, model.nationwide, model.popularArea) }
            }
        } else {
            ChartHead(tab, tabs, model.nationwide, model.popularArea, model.onChartTab)
        }
        SlideSwap(tab) { shownTab ->
            val list = if (shownTab == tab) shown else lists.getValue(shownTab).let { if (limit == null) it else it.take(limit) }
            if (shownTab == ChartTab.Trend) TrendList(list, model.now, model.chart) else PopularList(list, model.now, model.chart)
        }
        if (limit != null && programs.size > limit) SeeAll(programs.size) { model.onSeeAll(if (tab == ChartTab.Trend) DiscoverPage.Trend else DiscoverPage.Popular) }
    }
}

/** 桌面上搜索结果右边的榜单。 */
@Composable
internal fun DiscoverAside(model: DiscoverModel, modifier: Modifier = Modifier) = ChartSection(model, WIDE_CHART, modifier)

/** 点「全部」以后的整张，在弹层里。 */
@Composable
internal fun DiscoverFull(page: DiscoverPage, model: DiscoverModel) {
    val day = model.day
    when {
        page != DiscoverPage.Topics -> ChartSection(model, null, page = if (page == DiscoverPage.Trend) ChartTab.Trend else ChartTab.Popular)
        day != null -> {
            TopicsHead(discoverStrings().topicCount(day.topics.size), model.topicArea, day)
            TopicList(day, day.topics, wide = false, model.chain, model.canPlayTopic, model.onOpenTopic, model.onPlayTopic)
        }
    }
}

/** 最近搜索：点开搜索框才出现（手机在框下面撑开一行，桌面在框下面浮着），不占发现页的地方。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RecentSearches(items: List<String>, wrap: Boolean, onSearch: (String) -> Unit, onRemove: (String) -> Unit, onClear: () -> Unit, modifier: Modifier = Modifier) {
    val clear: @Composable () -> Unit = {
        TextLink(appStrings().clearAction, size = 13, height = 32.dp, color = radikoPalette().ink2, modifier = Modifier.padding(horizontal = 6.dp), onClick = onClear)
    }
    if (wrap) {
        FlowRow(modifier = modifier, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items.forEach { QueryChip(it, onClick = { onSearch(it) }, onRemove = { onRemove(it) }) }
            clear()
        }
    } else {
        Row(
            modifier = modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items.forEach { QueryChip(it, onClick = { onSearch(it) }, onRemove = { onRemove(it) }) }
            clear()
        }
    }
}
