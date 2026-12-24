package com.radiko.ui.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.radiko.i18n.podcastStrings
import com.radiko.podcast.CategoryPage
import com.radiko.podcast.Channel
import com.radiko.podcast.PODCAST_CATEGORIES
import com.radiko.podcast.PodcastHits
import com.radiko.podcast.PodcastRepository
import com.radiko.subtitles.TranslateKind
import com.radiko.translate.TextFormat
import com.radiko.ui.theme.radikoPalette
import com.radiko.ui.viewmodel.RadikoAppGraph
import kotlin.time.TimeSource
import kotlinx.coroutines.launch
import kotlinx.datetime.Instant

internal enum class PodcastChart { Channels, Episodes }

/** 收起时露出这么多。 */
private const val SHOWN = 10

/** 看到哪一类、哪张榜、翻到第几页：去别的分区、点进一个播客再回来时，还停在刚才看的地方。 */
@Stable
internal class PodcastFinderState {
    /** null 是榜单。 */
    var category by mutableStateOf<String?>(null)
    var chart by mutableStateOf(PodcastChart.Channels)
    val all = mutableStateMapOf<PodcastChart, Boolean>()

    /** 每一类翻到的各页从哪里接着；第一页是空的。 */
    val cursors = mutableStateMapOf<String, List<String>>()

    /** 桌面上右边看着的那一个。 */
    var picked by mutableStateOf<Channel?>(null)
    val pills = LazyListState()
}

/**
 * 发现页的播客那一边（canvas「② 播客那一边」）：一排筛选加一张榜，不一块接一块往下堆。
 * 选「榜单」看频道榜、单集榜，选分类就把下面换成那一类。切过来才去取，一次一个请求。
 * 桌面（「② 桌面：左边找，右边看这一个」）：分类竖着放左边，够宽时右边直接看点中的那个播客。
 * Web 端是 podcast/PodcastFinder.tsx。
 */
@Composable
internal fun PodcastFinder(state: PodcastFinderState, wide: Boolean, now: Instant, scroll: ScrollState) {
    val copy = podcastStrings()
    val actions = LocalAppActions.current.podcasts
    val haptic = rememberTouchHaptic()
    val scope = rememberCoroutineScope()
    remember { RadikoAppGraph.podcastRepository.refreshCharts().also { if (it) state.cursors.clear() } }
    val categories = remember { listOf<String?>(null) + PODCAST_CATEGORIES }
    val labels = listOf(copy.charts) + copy.categoryNames
    fun choose(value: String?) {
        if (value != state.category) haptic()
        state.category = value
    }
    if (!wide) {
        Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(bottom = 140.dp)) {
            LazyRow(state = state.pills, contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
                itemsIndexed(categories) { index, value ->
                    ChoicePill(labels[index], chosen = value == state.category) {
                        choose(value)
                        // 选中的那个滑到中间来。
                        scope.launch { state.pills.animateScrollToItem(index, -state.pills.layoutInfo.viewportSize.width / 3) }
                    }
                }
            }
            Box(Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp)) { FinderList(state, now, null) { actions.openChannel(it.ref) } }
        }
        return
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val beside = maxWidth >= 1136.dp
        val line = radikoPalette().lineStrong
        Row(Modifier.fillMaxSize().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(44.dp)) {
            Column(Modifier.width(132.dp).fillMaxHeight().verticalScroll(rememberScrollState()).padding(bottom = 140.dp)) {
                categories.forEachIndexed { index, value -> CategoryItem(labels[index], value == state.category) { choose(value) } }
            }
            Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(scroll).padding(top = 6.dp, bottom = 140.dp)) {
                FinderList(state, now, state.picked?.id.takeIf { beside }) { if (beside) state.picked = it else actions.openChannel(it.ref) }
            }
            if (beside) {
                Box(Modifier.weight(0.92f).fillMaxHeight().drawBehind { drawLine(line, Offset.Zero, Offset(0f, size.height), 1.dp.toPx()) }.padding(start = 40.dp)) {
                    val picked = state.picked
                    // 还没点过时，右边先看榜上第一个。
                    val top = RadikoAppGraph.podcastRepository.knownChannelChart(PodcastRepository.CHART_FIRST)?.firstOrNull()
                    LaunchedEffect(top?.id, state.category) { if (state.picked == null) state.picked = top }
                    if (picked != null) {
                        key(picked.id) {
                            Column(Modifier.fillMaxSize().appear().verticalScroll(rememberScrollState()).padding(top = 6.dp, end = 4.dp, bottom = 140.dp)) { PodcastHome(picked.ref) }
                        }
                    }
                }
            }
        }
    }
}

/** 桌面左边的一个分类：选中的前面一个红点。 */
@Composable
private fun CategoryItem(label: String, chosen: Boolean, onClick: () -> Unit) {
    val palette = radikoPalette()
    val interaction = remember { MutableInteractionSource() }
    val dot by animateFloatAsState(if (chosen) 1f else 0f, tween(320, easing = RadikoMotion.EaseSlide), label = "category_dot")
    Row(
        Modifier.fillMaxWidth().height(36.dp).hoverIfSupported(interaction).clickable(interactionSource = interaction, indication = null, role = Role.Tab, onClick = onClick).semantics { selected = chosen },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(15.dp * dot), contentAlignment = Alignment.CenterStart) { Box(Modifier.size(6.dp).scaled(dot).background(palette.accent, CircleShape)) }
        Text(label, style = playerTextStyle(15, if (chosen) FontWeight.SemiBold else FontWeight.Normal), color = animatedHoverTint(interaction, rest = if (chosen) palette.ink else palette.ink2), maxLines = 1)
    }
}

@Composable
private fun FinderList(state: PodcastFinderState, now: Instant, picked: String?, onOpen: (Channel) -> Unit) {
    val copy = podcastStrings()
    val category = state.category
    if (category != null) {
        key(category) { CategoryList(state, category, now, picked, onOpen) }
        return
    }
    Column(Modifier.fillMaxWidth()) {
        HeadTabs(listOf(PodcastChart.Channels to copy.channelChart, PodcastChart.Episodes to copy.episodeChart), state.chart, { state.chart = it }) {
            Text(copy.chartHint, style = playerTextStyle(12), color = radikoPalette().ink2, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.End, modifier = Modifier.weight(1f))
            if (state.chart == PodcastChart.Episodes) TranslateButton(rememberTranslate(), TranslateKind.Discover)
        }
        SlideSwap(state.chart) { if (it == PodcastChart.Channels) ChannelChart(state, now, picked, onOpen) else EpisodeChart(state, now) }
    }
}

/** 还没到时留着地方、上面一条细线来回走；没取到时写一句，能再试。 */
@Composable
private fun Waiting(failed: Boolean, onRetry: () -> Unit) {
    if (failed) RetryLine(podcastStrings().chartFailed, onRetry) else LoadingLine(visible = true, modifier = Modifier.padding(top = 10.dp, bottom = 420.dp))
}

@Composable
private fun SeeMore(text: String, arrow: Boolean = true, onClick: () -> Unit) {
    val haptic = rememberTouchHaptic()
    TextLink(text, trailing = PlayerIcons.ChevronRight.takeIf { arrow }, size = 13, height = 44.dp, color = radikoPalette().ink2, modifier = Modifier.padding(top = 4.dp)) {
        haptic()
        onClick()
    }
}

@Composable
private fun ChannelChart(state: PodcastFinderState, now: Instant, picked: String?, onOpen: (Channel) -> Unit) {
    val repository = RadikoAppGraph.podcastRepository
    var attempt by remember { mutableIntStateOf(0) }
    val all = state.all[PodcastChart.Channels] == true
    val first = rememberLoaded("first$attempt", { repository.knownChannelChart(PodcastRepository.CHART_FIRST) }, { repository.channelChart(PodcastRepository.CHART_FIRST) })
    val whole = rememberLoaded(if (all) "all$attempt" else null, { repository.knownChannelChart(PodcastRepository.CHART_ALL).takeIf { all } }, { repository.channelChart(PodcastRepository.CHART_ALL) })
    val list = whole.value ?: first.value
    if (list == null) {
        Waiting(first.done) { attempt += 1 }
        return
    }
    val shownAt = remember { TimeSource.Monotonic.markNow() }
    val wanted = if (all) list else list.take(SHOWN)
    val shown = wanted.take(rememberGrowing("channels", wanted.size))
    Column(Modifier.fillMaxWidth()) {
        shown.forEachIndexed { index, channel ->
            key(channel.id) { ChannelRow(channel, now, Modifier.staggeredEnter(index, shownAt), rank = index + 1, selected = channel.id == picked, onOpen = onOpen) }
        }
        if (!all) SeeMore(podcastStrings().all(PodcastRepository.CHART_ALL)) { state.all[PodcastChart.Channels] = true }
        else if (whole.value == null) Waiting(whole.done) { attempt += 1 }
    }
}

@Composable
private fun EpisodeChart(state: PodcastFinderState, now: Instant) {
    val repository = RadikoAppGraph.podcastRepository
    val copy = podcastStrings()
    val names = rememberEpisodeNames()
    var attempt by remember { mutableIntStateOf(0) }
    val loaded = rememberLoaded(attempt, { repository.knownEpisodeChart() }, { repository.episodeChart() })
    val list = loaded.value
    if (list == null) {
        Waiting(loaded.done) { attempt += 1 }
        return
    }
    val shownAt = remember { TimeSource.Monotonic.markNow() }
    val all = state.all[PodcastChart.Episodes] == true
    // 第一名先开着，一次只开一集；空的是都收起来了。
    var picked by remember { mutableStateOf<String?>(null) }
    val open = picked ?: list.firstOrNull()?.id
    val shown = if (all) list else list.take(SHOWN)
    WantTexts(names.translate, names.translate.auto(TranslateKind.Discover), TextFormat.Text, copy.podcast, shown.mapNotNull(names::source))
    Column(Modifier.fillMaxWidth()) {
        shown.forEachIndexed { index, episode ->
            key(episode.id) {
                EpisodeResultRow(names, episode, now, open = open == episode.id, onToggle = { picked = if (open == episode.id) "" else episode.id }, modifier = Modifier.staggeredEnter(index, shownAt), rank = index + 1)
            }
        }
        if (!all && list.size > SHOWN) SeeMore(copy.all(list.size)) { state.all[PodcastChart.Episodes] = true }
    }
}

/** 一类里的播客，刚更新的在前面，一次 20 个；要看更多时点一下才去取。 */
@Composable
private fun CategoryList(state: PodcastFinderState, category: String, now: Instant, picked: String?, onOpen: (Channel) -> Unit) {
    val repository = RadikoAppGraph.podcastRepository
    val copy = podcastStrings()
    var attempt by remember { mutableIntStateOf(0) }
    val cursors = state.cursors[category] ?: listOf("")
    val last: Loaded<CategoryPage> = rememberLoaded("${cursors.last()}$attempt", { repository.knownCategoryPage(category, cursors.last()) }, { repository.categoryPage(category, cursors.last()) })
    val channels = cursors.dropLast(1).flatMap { repository.knownCategoryPage(category, it)?.channels.orEmpty() } + last.value?.channels.orEmpty()
    val shownAt = remember(last.value == null) { TimeSource.Monotonic.markNow() }
    Column(Modifier.fillMaxWidth()) {
        SectionHead(copy.categoryNames[PODCAST_CATEGORIES.indexOf(category)]) { Text(copy.newestUpdated, style = playerTextStyle(12), color = radikoPalette().ink2) }
        val shown = channels.distinctBy { it.id }.let { it.take(rememberGrowing(category, it.size)) }
        shown.forEachIndexed { index, channel -> key(channel.id) { ChannelRow(channel, now, Modifier.staggeredEnter(index, shownAt), selected = channel.id == picked, onOpen = onOpen) } }
        val next = last.value?.next
        if (last.value == null) Waiting(last.done) { attempt += 1 } else if (next != null) SeeMore(copy.moreShows, arrow = false) { state.cursors[category] = cursors + next }
    }
}

/** 频道、单集各先露这么多。 */
private const val SHOWN_RESULTS = 3

/** 搜索结果里的播客：先是对上的播客，再是标题、介绍里提到的单集。点一集直接放。 */
@Composable
internal fun PodcastResults(hits: PodcastHits, now: Instant, modifier: Modifier = Modifier) {
    val copy = podcastStrings()
    val actions = LocalAppActions.current.podcasts
    val names = rememberEpisodeNames()
    var all by remember(hits) { mutableStateOf(false) }
    val channels = if (all) hits.channels else hits.channels.take(SHOWN_RESULTS)
    val episodes = if (all) hits.episodes else hits.episodes.take(SHOWN_RESULTS)
    val sources = episodes.mapNotNull(names::source)
    WantTexts(names.translate, names.translate.auto(TranslateKind.Discover), TextFormat.Text, copy.podcast, sources)
    Column(modifier.fillMaxWidth().appear()) {
        SectionHead(copy.podcast) {
            if (hits.size > channels.size + episodes.size) TextLink(copy.all(hits.size), size = 13, height = 24.dp, modifier = Modifier.padding(end = 10.dp)) { all = true }
            if (sources.isNotEmpty()) TranslateButton(names.translate, TranslateKind.Discover)
        }
        channels.forEach { channel -> key(channel.id) { ChannelRow(channel, now) { actions.openChannel(it.ref) } } }
        episodes.forEach { episode -> key(episode.id) { EpisodeResultRow(names, episode, now, open = false, onToggle = null) } }
    }
}

/** 搜播客：先用 radiko 认得的那种写法，没有再用原文。一个词两个请求（频道、单集），记着的不再问。还在搜的时候留着上一次的，不闪掉。 */
@Composable
internal fun rememberPodcastHits(keys: List<String>): PodcastHits? {
    val repository = RadikoAppGraph.podcastRepository
    var hits by remember { mutableStateOf<PodcastHits?>(null) }
    LaunchedEffect(keys) {
        hits = keys.firstNotNullOfOrNull { key ->
            (repository.knownSearch(key) ?: runCatching { repository.search(key) }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrNull())?.takeIf { it.size > 0 }
        }
    }
    return hits
}
