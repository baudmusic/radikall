package com.radiko.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.radiko.genre.Genre
import com.radiko.genre.GenreAxis
import com.radiko.genre.GenreShow
import com.radiko.genre.Genres
import com.radiko.genre.WeekAiring
import com.radiko.genre.buildShows
import com.radiko.genre.weekDays
import com.radiko.i18n.currentAppLanguage
import com.radiko.i18n.genreStrings
import com.radiko.program.broadcastDayKey
import com.radiko.program.isReplayableAt
import com.radiko.search.PopularProgram
import com.radiko.station.StationRegistry
import com.radiko.text.nfkc
import com.radiko.ui.theme.radikoPalette
import com.radiko.ui.viewmodel.RadikoAppGraph
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.datetime.Clock
import kotlinx.datetime.Instant

/** 选中的一类；[from] 是从这一类的哪里听起（0–1，按住滑到一段中间松手时）。不是 data class：再打开一次同一类也算新的，从头看起。 */
internal class GenrePick(val axis: GenreAxis, val id: String, val from: Float = 0f)

/** 八天的一起取，一般一秒左右；网慢的时候等到这么久，先列出已经到的。 */
private const val WAIT_MS = 3_000L

private val COLUMN_GAP = 40.dp

private class Shows(val list: List<GenreShow>?, val loading: Boolean, val failed: Boolean, val retry: () -> Unit)

/** 一个地区这 7 天的节目。[wanted] 之前一个请求都不发：点了某一类、或者开始滑红针才取。 */
@Composable
private fun rememberShows(areaId: String, wanted: Boolean, popular: List<PopularProgram>, now: Instant): Shows {
    val today = broadcastDayKey(now)
    var attempt by remember { mutableIntStateOf(0) }
    var days by remember(areaId, today) { mutableStateOf<List<List<WeekAiring>>?>(null) }
    var done by remember(areaId, today) { mutableStateOf(false) }
    var failed by remember(areaId, today) { mutableStateOf(false) }
    var shows by remember(areaId, today) { mutableStateOf<List<GenreShow>?>(null) }
    LaunchedEffect(areaId, today, wanted, attempt) {
        if (!wanted || done) return@LaunchedEffect
        failed = false
        val keys = weekDays(Clock.System.now())
        val arrived = HashMap<String, List<WeekAiring>>()
        var late = false
        fun show() {
            days = keys.mapNotNull { arrived[it] }.takeIf { it.isNotEmpty() }
        }
        coroutineScope {
            val timer = launch {
                delay(WAIT_MS)
                late = true
                show()
            }
            keys.map { key ->
                async {
                    try {
                        arrived[key] = RadikoAppGraph.weekRepository.day(areaId, key)
                        if (late) show()
                    } catch (error: CancellationException) {
                        throw error
                    } catch (_: Exception) {
                        // 少一天也能看；一天都没有才算没连上。
                    }
                }
            }.awaitAll()
            timer.cancel()
        }
        show()
        failed = arrived.isEmpty()
        done = arrived.isNotEmpty()
    }
    LaunchedEffect(days, popular) { days?.let { found -> shows = withContext(Dispatchers.Default) { buildShows(found, popular, Clock.System.now()) } } }
    return Shows(shows, loading = wanted && !done && !failed, failed) { attempt += 1 }
}

/**
 * 按类型找节目：发现页最上面的面板（[GenrePanel]）。点一个字、或者按住左右滑，红针过去，下面原来的内容（[home]）让开，
 * 换成这一类最近 7 天能回听的节目。打开以后面板停在顶上：名单往下翻，针跟着往右走，另外几条刻度收起来；往回翻一点又放开。
 * Web 端是 genre/GenreStage.tsx。
 */
@Composable
internal fun GenreStage(
    pick: GenrePick?,
    onPick: (GenrePick?) -> Unit,
    areaId: String,
    areaLabel: String,
    popular: List<PopularProgram>,
    now: Instant,
    wide: Boolean,
    margin: Dp,
    scroll: ScrollState,
    actions: ChartActions,
    home: @Composable () -> Unit,
) {
    val palette = radikoPalette()
    val copy = genreStrings()
    val language = currentAppLanguage()
    val haptic = rememberTouchHaptic()
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    var axis by remember { mutableStateOf(pick?.axis ?: GenreAxis.Type) }
    /** 里面再按另一套挑：聊天 → 搞笑艺人。 */
    var inner by remember(pick?.axis, pick?.id) { mutableStateOf<String?>(null) }
    /** 手指正滑过的那个字。 */
    var passing by remember { mutableStateOf<String?>(null) }
    var folded by remember { mutableStateOf(false) }
    val needle = rememberNeedle()
    val shows = rememberShows(areaId, pick != null || passing != null, popular, now)

    // ───── 名单 ─────
    val chosen = remember(shows.list, pick?.axis, pick?.id) { if (pick == null) null else shows.list?.filter { it.idOn(pick.axis) == pick.id } }
    val listed = remember(chosen, inner) { inner?.let { id -> chosen?.filter { it.idOn(pick!!.axis.other) == id } } ?: chosen }
    val splits = remember(chosen, pick?.axis) {
        val other = pick?.axis?.other ?: return@remember emptyList()
        val counts = chosen.orEmpty().mapNotNull { it.idOn(other) }.groupingBy { it }.eachCount()
        Genres.of(other).filter { it.id in counts }.map { it to counts.getValue(it.id) }.sortedByDescending { it.second }
    }
    val count = listed?.size ?: 0
    BackLayer(pick != null) { onPick(null) }

    BoxWithConstraints(Modifier.fillMaxSize().clipToBounds()) {
        val width = (maxWidth - margin * 2).value
        val columns = if (wide) ((width + 40) / 420).toInt().coerceAtLeast(1) else 1
        val bands = rememberBands(axis, width, wide)
        fun segment(id: String) = bands.flatten().firstOrNull { it.id == id }

        val open = pick != null
        val openness = animateFloatAsState(if (open) 1f else 0f, tween(if (open) 460 else 380, easing = RadikoMotion.EaseSlide), label = "genre_open")
        // 收起以后，名单还要淡掉一会儿：先留着。
        var kept by remember { mutableStateOf<List<GenreShow>?>(null) }
        var keptSplits by remember { mutableStateOf(splits) }
        var keptPick by remember { mutableStateOf<Pair<GenrePick?, String?>>(null to null) }
        if (open) {
            kept = listed
            keptSplits = splits
            keptPick = pick to inner
        }
        // 每打开一类、换一次里面的分类，都是一份新的位置：从头看起，不用再滚回去。
        val grid = remember(keptPick) { LazyListState() }

        // ───── 名单翻到哪儿：0–1 ─────
        val place by remember(columns, grid) {
            derivedStateOf {
                val info = grid.layoutInfo
                val lines = info.totalItemsCount
                val first = info.visibleItemsInfo.firstOrNull { it.index == grid.firstVisibleItemIndex }
                if (lines == 0 || first == null) 0f
                else {
                    val tall = first.size.coerceAtLeast(1).toFloat()
                    val shown = (info.viewportSize.height - info.beforeContentPadding - info.afterContentPadding) / tall
                    // 一屏就放得下的，针不动。
                    if (lines <= shown) 0f
                    else if (!grid.canScrollForward && grid.canScrollBackward) 1f
                    else ((grid.firstVisibleItemIndex + grid.firstVisibleItemScrollOffset / tall) / (lines - shown).coerceAtLeast(1f)).coerceIn(0f, 1f)
                }
            }
        }
        /** 程序自己滚、针正在滑的这一会儿，不当作用户在翻。 */
        var quietUntil by remember { mutableLongStateOf(0L) }
        fun hush(millis: Long = 520) {
            quietUntil = Clock.System.now().toEpochMilliseconds() + millis
        }
        suspend fun jumpTo(at: Float) {
            val info = grid.layoutInfo
            val lines = info.totalItemsCount
            if (lines == 0) return
            val tall = info.visibleItemsInfo.firstOrNull()?.size?.coerceAtLeast(1) ?: return
            val shown = (info.viewportSize.height - info.beforeContentPadding - info.afterContentPadding).toFloat() / tall
            val line = at * (lines - shown).coerceAtLeast(0f)
            grid.scrollToItem(line.toInt(), ((line - line.toInt()) * tall).roundToInt())
        }

        // 换了一类：回到开头（或者松手的地方），针滑过去。
        LaunchedEffect(pick, bands) {
            if (pick == null) {
                folded = false
                needle.glide(0f)
                return@LaunchedEffect
            }
            hush()
            folded = false
            val target = segment(pick.id) ?: return@LaunchedEffect
            needle.glide(target.x + pick.from * (target.width - 4))
        }
        // 按住滑到一段中间松手的：从那儿看起。
        LaunchedEffect(grid) {
            hush()
            val from = pick?.from ?: 0f
            if (from == 0f || inner != null) return@LaunchedEffect
            snapshotFlow { grid.layoutInfo.totalItemsCount }.first { it > 0 }
            withFrameNanos {}
            hush(160)
            jumpTo(from)
        }
        val latest by rememberUpdatedState(pick to bands)
        val foldAfter = with(density) { 40.dp.toPx() }
        LaunchedEffect(open, columns, grid) {
            if (!open) return@LaunchedEffect
            var before = 0
            var back = 0f
            snapshotFlow { Triple(place, grid.firstVisibleItemIndex, grid.firstVisibleItemScrollOffset) }.collect { (at, index, offset) ->
                val (now_, rows) = latest
                val y = index * 10_000 + offset
                val step = y - before
                before = y
                // 手指正滑着面板：针归手指管，刻度也不收。
                if (now_ == null || passing != null || Clock.System.now().toEpochMilliseconds() < quietUntil) return@collect
                rows.flatten().firstOrNull { it.id == now_.id }?.let { needle.jump(it.x + at * (it.width - 4)) }
                if (wide) return@collect
                // 往下翻过一点才收起另外几条刻度；往回翻一点又放开。
                back = if (step < 0) back + minOf(-step, 400) else 0f
                if (index == 0 && offset < foldAfter / 3 || back > foldAfter) folded = false
                else if (step > 0 && (index > 0 || offset > foldAfter)) folded = true
            }
        }

        // ───── 面板的高度：没打开时多高、打开又没收起时多高 ─────
        var headHeight by remember { mutableIntStateOf(with(density) { 43.dp.roundToPx() }) }
        var infoHeight by remember { mutableIntStateOf(with(density) { 104.dp.roundToPx() }) }
        val closedHeight = headHeight + with(density) { (9.dp + panelHeight(bands.size, wide)).roundToPx() }
        val openHeight = closedHeight + infoHeight

        Box(Modifier.fillMaxSize().graphicsLayer { alpha = 1f - openness.value }) {
            Column(Modifier.fillMaxSize().verticalScroll(scroll, enabled = !open).padding(horizontal = margin).padding(bottom = 140.dp)) {
                Spacer(Modifier.height(with(density) { closedHeight.toDp() } + 10.dp))
                home()
            }
        }
        if (open || openness.value > 0f) {
            Box(Modifier.fillMaxSize().graphicsLayer { alpha = if (open) ((openness.value - 0.25f) / 0.75f).coerceIn(0f, 1f) else openness.value * openness.value }.then(if (touchMotion) Modifier else Modifier.fadeInOnChange(grid))) {
                val rows = kept
                when {
                    rows == null && shows.failed -> Empty(copy.failed, openHeight, copy.retry, shows.retry)
                    rows != null && rows.isEmpty() && !shows.loading -> Empty(copy.none, openHeight)
                    rows != null -> key(grid) {
                        val shownAt = remember { kotlin.time.TimeSource.Monotonic.markNow() }
                        val lines = remember(rows, columns) { rows.chunked(columns) }
                        LazyColumn(
                            Modifier.fillMaxSize().graphicsLayer { alpha = if (passing != null && passing != pick?.id) 0.14f else 1f },
                            state = grid,
                            contentPadding = PaddingValues(start = margin, end = margin, top = with(density) { openHeight.toDp() }, bottom = 140.dp),
                        ) {
                            itemsIndexed(lines, key = { _, line -> line.first().key }) { index, line ->
                                ShowLine(line, columns, now, actions, Modifier.staggeredEnter(index, shownAt))
                            }
                        }
                    }
                }
            }
        }

        // ───── 面板：平时跟着页面一起滚，打开以后停在顶上 ─────
        Column(
            Modifier
                .fillMaxWidth()
                .offset { IntOffset(0, (-scroll.value * (1f - openness.value)).roundToInt()) }
                .background(palette.page)
                .drawBehind { if (folded || (wide && open && place > 0f)) drawLine(palette.lineStrong, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx()) }
                // 按在面板上往上滑，也要能滚页面。
                .then(if (open) Modifier else Modifier.scrollable(scroll, Orientation.Vertical, reverseDirection = true))
                .padding(horizontal = margin),
        ) {
            HeadTabs(
                listOf(GenreAxis.Type to copy.byType, GenreAxis.Host to copy.byHost), axis,
                onChange = { next ->
                    if (next != axis) {
                        axis = next
                        if (pick != null) onPick(GenrePick(next, Genres.of(next).first().id))
                    }
                },
                modifier = Modifier.onSizeChanged { headHeight = it.height }.padding(top = 8.dp),
                line = !wide,
            ) {
                Text("$areaLabel · ${copy.week}", style = playerTextStyle(12), color = palette.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.End, modifier = Modifier.weight(1f))
            }
            GenrePanel(
                axis, bands, wide,
                lit = passing ?: pick?.id,
                openness = openness,
                folded = folded,
                needle = needle,
                onTap = { id ->
                    haptic()
                    if (pick?.id == id) scope.launch { grid.animateScrollToItem(0) } else onPick(GenrePick(axis, id))
                },
                onSlide = { hit ->
                    if (passing != hit.id) {
                        if (passing != null) haptic()
                        passing = hit.id
                    }
                    needle.jump(hit.x)
                    if (hit.id == pick?.id) scope.launch { jumpTo(hit.at) }
                },
                onRelease = { hit ->
                    passing = null
                    hush(160)
                    if (hit == null) pick?.let { now_ -> segment(now_.id)?.let { needle.glide(it.x.toFloat()) } } ?: needle.glide(0f)
                    else if (hit.id != pick?.id) onPick(GenrePick(axis, hit.id, hit.at))
                },
                modifier = Modifier.padding(top = 2.dp),
            )
            AnimatedVisibility(open, enter = expandVertically(tween(460, easing = RadikoMotion.EaseSlide)) + fadeIn(tween(260, delayMillis = 100)), exit = shrinkVertically(tween(380, easing = RadikoMotion.EaseSlide)) + fadeOut(tween(120))) {
                Column(Modifier.onSizeChanged { infoHeight = it.height }) {
                    var name by remember { mutableStateOf("") }
                    (passing ?: pick?.id)?.let { name = Genres.of(axis, it).name(language) }
                    Row(Modifier.padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(name, style = playerTextStyle(26, FontWeight.Bold, 36f / 26), color = palette.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        // 八天的没到齐时不写总数，免得先写个小的、过一会儿又变。
                        val at by remember(count) { derivedStateOf { 1 + (place * (count - 1)).roundToInt() } }
                        Text(if (count == 0 || shows.loading || passing != null && passing != pick?.id) "" else copy.at(at, count), style = playerTextStyle(12), color = palette.ink2, maxLines = 1, modifier = Modifier.padding(top = 8.dp).weight(1f))
                        TextLink(copy.close, icon = PlayerIcons.Close, size = 13, height = 44.dp, color = palette.ink2) {
                            haptic()
                            onPick(null)
                        }
                    }
                    Splits(keptSplits, keptPick.second, margin) {
                        haptic()
                        inner = it
                    }
                    LoadingLine(shows.loading)
                }
            }
            Spacer(Modifier.height(7.dp))
        }
    }
}

/** 一行几档并排；底线按这一行最高的那格对齐。 */
@Composable
private fun ShowLine(line: List<GenreShow>, columns: Int, now: Instant, actions: ChartActions, modifier: Modifier) {
    val copy = genreStrings()
    val hair = radikoPalette().line
    Row(
        modifier.fillMaxWidth().drawBehind {
            val gap = COLUMN_GAP.toPx()
            val width = (size.width - gap * (columns - 1)) / columns
            repeat(line.size) { drawRect(hair, Offset(it * (width + gap), size.height - 1.dp.toPx()), Size(width, 1.dp.toPx())) }
        },
        horizontalArrangement = Arrangement.spacedBy(COLUMN_GAP),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        line.forEach { show ->
            val program = show.latest
            val station = StationRegistry.getStation(program.stationId)?.name ?: program.stationId
            val (day, clock) = dayAndClock(program.startAt)
            ShowRow(
                title = show.title,
                performer = program.performer.takeUnless { it.nfkc() in show.title }.orEmpty(),
                meta = "$station · ${if (show.days > 1) "$day · ${copy.airings(show.days)}" else "$day $clock"}",
                imageUrl = program.imageUrl,
                program = program,
                replayable = program.toProgramEntry()?.isReplayableAt(now) == true,
                onReplay = { actions.onReplay(it, null) },
                onOpen = { actions.onOpenDetail(it.detailTarget()) },
                modifier = Modifier.weight(1f),
                art = 88.dp,
            )
        }
        repeat(columns - line.size) { Spacer(Modifier.weight(1f)) }
    }
}

@Composable
private fun Empty(text: String, top: Int, button: String? = null, onClick: () -> Unit = {}) {
    Column(Modifier.fillMaxWidth().padding(top = with(LocalDensity.current) { top.toDp() } + 24.dp, start = 32.dp, end = 32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(text, style = playerTextStyle(14, lineHeight = 1.57f), color = radikoPalette().ink2, textAlign = TextAlign.Center)
        button?.let { TextLink(it, height = 44.dp, onClick = onClick) }
    }
}

/** 这一类里再按另一套挑；红点是现在选的，选中的滑到中间。 */
@Composable
private fun Splits(splits: List<Pair<Genre, Int>>, value: String?, margin: Dp, onChange: (String?) -> Unit) {
    val copy = genreStrings()
    val language = currentAppLanguage()
    val state = rememberScrollState()
    val places = remember(splits) { HashMap<String?, Pair<Int, Int>>() }
    LaunchedEffect(value) { places[value]?.let { (x, width) -> state.animateScrollTo(x - (state.viewportSize - width) / 2, tween(320, easing = RadikoMotion.EaseSlide)) } }
    Row(Modifier.bleed(margin).height(44.dp).horizontalScroll(state).padding(horizontal = margin - 9.dp)) {
        if (splits.isEmpty()) return@Row
        SplitItem(copy.all, null, value == null, Modifier.onPlaced { places[null] = it.positionInParent().x.toInt() to it.size.width }) { if (value != null) onChange(null) }
        splits.forEach { (genre, count) ->
            SplitItem(genre.name(language), count, value == genre.id, Modifier.onPlaced { places[genre.id] = it.positionInParent().x.toInt() to it.size.width }) { if (value != genre.id) onChange(genre.id) }
        }
    }
}

@Composable
private fun SplitItem(label: String, count: Int?, on: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val palette = radikoPalette()
    val interaction = remember { MutableInteractionSource() }
    val ink = animatedHoverTint(interaction, rest = if (on) palette.ink else palette.ink2)
    val dot by animateFloatAsState(if (on) 1f else 0f, tween(300, easing = RadikoMotion.Ease), label = "split_dot")
    Box(
        modifier.height(44.dp).hoverIfSupported(interaction).clickable(interactionSource = interaction, indication = null, role = Role.Tab, onClick = onClick).semantics { selected = on }.padding(horizontal = 9.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(label, style = playerTextStyle(14, if (on) FontWeight.SemiBold else FontWeight.Normal), color = ink, maxLines = 1)
            count?.let { Text("$it", style = playerTextStyle(11), color = ink) }
        }
        Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 5.dp).size(5.dp).graphicsLayer { scaleX = dot; scaleY = dot }.background(palette.accent, CircleShape))
    }
}
