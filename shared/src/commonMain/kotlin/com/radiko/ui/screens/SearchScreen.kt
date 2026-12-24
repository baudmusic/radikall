package com.radiko.ui.screens

import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.radiko.i18n.appStrings
import com.radiko.program.broadcastClock
import com.radiko.program.broadcastDayKey
import com.radiko.search.PopularProgram
import com.radiko.search.SearchGroup
import com.radiko.search.SearchHit
import com.radiko.search.SearchResults
import com.radiko.station.ProgramEntry
import com.radiko.station.Station
import com.radiko.station.StationRegistry
import com.radiko.ui.theme.radikoPalette
import com.radiko.ui.viewmodel.SearchFilter
import com.radiko.ui.viewmodel.SearchUiState
import kotlinx.datetime.LocalDate
import kotlin.math.roundToInt
import kotlin.time.TimeSource

/** 搜索页要做的事（都交给 HomeScreen 去调 ViewModel）。 */
internal class SearchActions(
    val onQueryChange: (String) -> Unit,
    val onSubmit: (String) -> Unit,
    val onSearchOriginal: () -> Unit,
    val onFilter: (SearchFilter) -> Unit,
    val onRemoveRecent: (String) -> Unit,
    val onClearRecent: () -> Unit,
    val onPlayLive: (stationId: String) -> Unit,
    /** 搜到的电台：点一下开始听直播。 */
    val onPlayStation: (stationId: String) -> Unit,
    val onReplay: (ProgramEntry) -> Unit,
    val onRemind: (SearchHit) -> Unit,
    val onToggleFavorite: (SearchHit) -> Unit,
    /** 点节目名（整行）：打开节目详情。 */
    val onOpenDetail: (DetailTarget) -> Unit,
    /** 长按 / 右键电台格子。 */
    val onStationMenu: (Station, Rect) -> Unit,
)

internal fun SearchHit.toDetailTarget() = DetailTarget(stationId, title, performer, startAt, endAt, imageUrl)

internal fun SearchHit.toProgramEntry() = ProgramEntry(
    stationId = stationId, title = title, description = "", performer = performer.ifBlank { null },
    startAt = startAt, endAt = endAt, info = null, imageUrl = imageUrl, url = null, timefreeAvailable = timefreeAvailable,
)

internal fun PopularProgram.toProgramEntry(): ProgramEntry? = endAt.takeIf { it.length == 14 }?.let {
    ProgramEntry(stationId, title, "", performer.ifBlank { null }, startAt, it, null, imageUrl, null, true)
}

/** 「11/25 周三」和按 radiko 播出日写的时刻「25:00」。 */
@Composable
internal fun dayAndClock(startAt: String): Pair<String, String> {
    val strings = appStrings()
    val dayKey = broadcastDayKey(startAt)
    val date = runCatching { LocalDate(dayKey.substring(0, 4).toInt(), dayKey.substring(4, 6).toInt(), dayKey.substring(6, 8).toInt()) }.getOrNull()
    val day = date?.let { "${it.monthNumber}/${it.dayOfMonth.toString().padStart(2, '0')} ${strings.weekdayShort(it.dayOfWeek)}" }.orEmpty()
    return day to broadcastClock(startAt, dayKey)
}

/**
 * 节目搜索（canvas「第五轮 · 搜索」「多语言搜索」）。
 * 还没输入：最近搜索 + 「大家在回听」（回听人气排行，一列像目录一样的字）。
 * 有结果：「按 … 搜索」一行（换过写法时）、筛选、最佳匹配、正在播 / 将播出 / 可以回听、折起来的「只在介绍里提到」。
 * 桌面：搜索框在顶栏里，人气排行放右边一栏。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SearchScreen(
    state: SearchUiState,
    recentSearches: List<String>,
    /** 人气排行的地区（「东京 · 过去 7 天」）。 */
    areaLabel: String,
    /** 节目搜索的范围（「全国 · 共 12 档」）。 */
    scopeLabel: String,
    /** 搜到的电台（跨区：台名、台号、地区名）。 */
    stationMatches: List<Station>,
    wide: Boolean,
    showField: Boolean,
    reminderIds: Set<String>,
    favoriteProgramKeys: Set<String>,
    favoriteStationIds: Set<String>,
    actions: SearchActions,
    modifier: Modifier = Modifier,
    /** 还没输入时最上面的提示（新版导览「用中文也能搜」）。 */
    hint: (@Composable () -> Unit)? = null,
) {
    val strings = appStrings()
    val palette = radikoPalette()
    val bottom = PaddingValues(bottom = 140.dp)
    Column(modifier = modifier.fillMaxSize()) {
        if (showField) {
            StationSearchField(
                query = state.query,
                onQueryChange = actions.onQueryChange,
                placeholder = strings.searchProgramsPlaceholder,
                height = 42.dp,
                autoFocus = state.query.isEmpty(),
                onSubmit = { actions.onSubmit(state.query) },
                clearLabel = strings.clearAction,
                modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 9.dp),
            )
        }
        LoadingLine(visible = state.loading, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
        val side = if (wide) 32.dp else 16.dp
        // 「大家在回听」：数据到了才整块出现（不先出一个空标题）；标题淡入，下面一行行错开 35ms 浮上来。
        val popularShownAt = remember(state.popular) { if (state.popular.isEmpty()) null else TimeSource.Monotonic.markNow() }
        val popular: LazyListScope.() -> Unit = {
            if (state.popular.isNotEmpty()) {
                item(key = "rank-head") {
                    SectionHead(strings.popularTitle, Modifier.padding(top = 8.dp).staggeredEnter(0, popularShownAt)) {
                        Text(strings.popularSubtitle(areaLabel), style = playerTextStyle(12), color = palette.ink2)
                    }
                }
            }
            state.popular.take(if (wide) 10 else 8).forEachIndexed { index, program ->
                item(key = "rank:${program.stationId}@${program.startAt}") {
                    RankRow(
                        rank = index + 1,
                        program = program,
                        onClick = { actions.onOpenDetail(DetailTarget(program.stationId, program.title, program.performer, program.startAt, program.endAt, program.imageUrl)) },
                        modifier = Modifier.staggeredEnter(index + 1, popularShownAt),
                    )
                }
            }
        }
        if (state.query.isBlank()) {
            LazyColumn(modifier = Modifier.fillMaxSize().padding(horizontal = side).widthLimit(wide), contentPadding = bottom) {
                if (hint != null) {
                    item(key = "tour-hint") {
                        Box(modifier = Modifier.padding(top = 14.dp, bottom = 4.dp)) { hint() }
                    }
                }
                if (recentSearches.isNotEmpty()) {
                    item {
                        SectionHead(strings.recentSearches, Modifier.padding(top = 8.dp)) {
                            Text(strings.clearAction, style = playerTextStyle(13), color = palette.ink2, modifier = Modifier.clickable(onClick = actions.onClearRecent))
                        }
                        FlowRow(modifier = Modifier.padding(top = 12.dp, bottom = 18.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            recentSearches.forEach { query ->
                                Chip(text = query, onClick = { actions.onSubmit(query) }, onRemove = { actions.onRemoveRecent(query) })
                            }
                        }
                    }
                }
                popular()
            }
            return@Column
        }
        Row(modifier = Modifier.fillMaxSize().padding(horizontal = side), horizontalArrangement = Arrangement.spacedBy(64.dp)) {
            LazyColumn(modifier = Modifier.weight(1f).fadeInOnChange(state.outcome?.let { it.past.size + it.upcoming.size * 31 + it.mentions.size * 977 }), contentPadding = bottom) {
                results(state, scopeLabel, stationMatches, wide, reminderIds, favoriteProgramKeys, favoriteStationIds, actions)
            }
            if (wide) {
                LazyColumn(modifier = Modifier.width(380.dp).fillMaxSize(), contentPadding = bottom) { popular() }
            }
        }
    }
}

private fun Modifier.widthLimit(wide: Boolean): Modifier = this

private fun LazyListScope.results(
    state: SearchUiState,
    areaLabel: String,
    stationMatches: List<Station>,
    wide: Boolean,
    reminderIds: Set<String>,
    favoriteProgramKeys: Set<String>,
    favoriteStationIds: Set<String>,
    actions: SearchActions,
) {
    val outcome = state.outcome ?: return
    val filter = state.filter
    item {
        val strings = appStrings()
        val palette = radikoPalette()
        Column {
            val understood = outcome.understood
            if (understood != null && !state.originalOnly) {
                Row(modifier = Modifier.padding(start = 14.dp, top = 2.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        buildAnnotatedString {
                            append(strings.searchedAsPrefix)
                            withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = palette.ink)) { append(understood) }
                            append(strings.searchedAsSuffix)
                        },
                        style = playerTextStyle(12.5f.sp()),
                        color = palette.ink2,
                    )
                    Text(
                        strings.searchOriginalInstead(state.plan?.original.orEmpty()),
                        style = playerTextStyle(12.5f.sp()),
                        color = palette.info,
                        modifier = Modifier.padding(start = 10.dp).clickable(onClick = actions.onSearchOriginal),
                    )
                }
            }
            Row(modifier = Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Segmented(
                    options = listOf(strings.filterAll, strings.filterPast, strings.filterUpcoming),
                    selected = filter.ordinal,
                    onSelect = { actions.onFilter(SearchFilter.entries[it]) },
                )
                // 按节目算（同一个节目的几次播出只算一档）。
                val count = (outcome.now + outcome.upcoming + outcome.past).map { SearchResults.seriesKey(it.hit.title) }.distinct().size
                Text(strings.searchCount(areaLabel, count), style = playerTextStyle(12), color = palette.ink3)
            }
            if (outcome.isEmpty && !state.loading && stationMatches.isEmpty()) {
                Text(strings.noSearchResults(state.query), style = playerTextStyle(14), color = palette.ink2, modifier = Modifier.padding(top = 28.dp))
            }
        }
    }
    // 打一个姓、片假名读音、罗马字，列出名字里带这几个字的人。
    state.plan?.keys?.takeIf { filter == SearchFilter.All }?.let { keys -> item(key = "people") { PeopleResults(keys) } }
    if (stationMatches.isNotEmpty() && filter == SearchFilter.All) {
        item(key = "stations") { StationMatches(stationMatches, wide, favoriteStationIds, actions.onPlayStation, actions.onStationMenu) }
    }
    val best = outcome.best?.takeIf { filter == SearchFilter.All }
    // 「全部」里最佳匹配卡片已经有这档节目的回听、提醒：下面几段不再重复列它。
    val bestSeries = best?.let { SearchResults.seriesKey(it.hit.title) }
    if (best != null) {
        item(key = "best") {
            BestMatchCard(
                group = best,
                alias = state.plan?.original.orEmpty(),
                latestPast = outcome.past.firstOrNull { SearchResults.seriesKey(it.hit.title) == bestSeries && it.hit.timefreeAvailable },
                nextUp = outcome.upcoming.firstOrNull { SearchResults.seriesKey(it.hit.title) == bestSeries },
                reminderIds = reminderIds,
                favorite = "${best.hit.stationId}|${best.hit.title}" in favoriteProgramKeys,
                actions = actions,
            )
        }
    }
    fun section(title: @Composable () -> String, hint: @Composable () -> String?, all: List<SearchGroup>, action: @Composable (SearchGroup) -> Unit) {
        val groups = if (bestSeries == null) all else all.filter { SearchResults.seriesKey(it.hit.title) != bestSeries }
        if (groups.isEmpty()) return
        item(key = "head:${groups.first().hit.key}") {
            val palette = radikoPalette()
            SectionHead(title(), Modifier.padding(top = 22.dp)) { hint()?.let { Text(it, style = playerTextStyle(12), color = palette.ink2) } }
        }
        groups.forEach { group ->
            item(key = group.hit.key) {
                ResultRow(group, favorite = "${group.hit.stationId}|${group.hit.title}" in favoriteProgramKeys, onOpen = { actions.onOpenDetail(it.toDetailTarget()) }, action = action)
            }
        }
    }
    if (filter == SearchFilter.All) {
        section({ appStrings().searchSectionNow }, { null }, outcome.now) { group ->
            CircleActionButton(PlayerIcons.Play, null, onClick = { actions.onPlayLive(group.hit.stationId) }, tint = radikoPalette().accent, borderColor = radikoPalette().accent, iconSize = 14.dp)
        }
    }
    if (filter != SearchFilter.Past) {
        section({ appStrings().searchSectionUpcoming }, { appStrings().searchUpcomingHint }, outcome.upcoming) { group ->
            val on = "${group.hit.stationId}@${group.hit.startAt}" in reminderIds
            CircleActionButton(if (on) PlayerIcons.BellFilled else PlayerIcons.Bell, null, onClick = { actions.onRemind(group.hit) }, tint = radikoPalette().ink2, filled = on, iconSize = 17.dp)
        }
    }
    if (filter != SearchFilter.Upcoming) {
        section({ appStrings().searchSectionPast }, { appStrings().searchPastHint }, outcome.past) { group ->
            if (group.hit.timefreeAvailable) {
                CircleActionButton(PlayerIcons.Play, null, onClick = { actions.onReplay(group.hit.toProgramEntry()) }, iconSize = 14.dp)
            } else {
                Text(appStrings().notReplayable, style = playerTextStyle(12), color = radikoPalette().ink3)
            }
        }
    }
    if (filter == SearchFilter.All && outcome.mentions.isNotEmpty()) {
        item(key = "mentions") {
            MentionsFold(outcome.mentions, key = outcome.understood ?: state.plan?.original.orEmpty(), favoriteProgramKeys = favoriteProgramKeys, actions = actions)
        }
    }
}

private fun Float.sp() = androidx.compose.ui.unit.TextUnit(this, androidx.compose.ui.unit.TextUnitType.Sp)

/** 「TOKYO FM」或「TOKYO FM 等 37 台」。 */
@Composable
private fun stationsLabel(group: SearchGroup): String {
    val station = StationRegistry.getStation(group.hit.stationId)?.name ?: group.hit.stationId
    return if (group.alsoOn.isEmpty()) station else "$station ${appStrings().alsoOnStations(group.alsoOn.size + 1)}"
}

/**
 * 同一个节目另一期的名字里和代表那一期不一样的部分（「COCOLO Earth Colors -CHINESE-」→「-CHINESE-」），
 * 从两者共同开头里最后一个空格、「・」之后算起；一样时为 null，找不到分界时用整个名字。Web 的 titleDifference 同一套规则。
 */
internal fun titleDifference(leadTitle: String, title: String): String? {
    if (title == leadTitle) return null
    var common = 0
    while (common < leadTitle.length && common < title.length && leadTitle[common] == title[common]) common++
    val boundary = listOf(' ', '\u3000', '・').maxOf { title.lastIndexOf(it, common - 1) }
    if (boundary <= 0) return title
    return title.substring(boundary + 1).trim().ifEmpty { title }
}

/**
 * 一档节目：左边日期和开始时刻（播出日写法），中间节目名两行和「台 · 时段 · 主持人」，右边动作。
 * 同一个节目还有别的几次播出时，下面一行「还有 N 次播出」，点开在下面列出每一次（各自带动作）。
 */
@Composable
private fun ResultRow(group: SearchGroup, favorite: Boolean, onOpen: (SearchHit) -> Unit, action: @Composable (SearchGroup) -> Unit) {
    val strings = appStrings()
    val palette = radikoPalette()
    val hit = group.hit
    val (day, clock) = dayAndClock(hit.startAt)
    val (_, endClock) = dayAndClock(hit.endAt)
    val stations = stationsLabel(group)
    var open by remember(group.hit.key) { mutableStateOf(false) }
    val turn by animateFloatAsState(if (open) 90f else 0f, tween(320, easing = RadikoMotion.Ease), label = "airings_chevron")
    Column(modifier = Modifier.fillMaxWidth().bottomHairline(palette.line)) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Column(modifier = Modifier.width(58.dp).quietClick { onOpen(hit) }) {
            Text(if (hit.status == SearchHit.Status.Now) strings.todayLabel else day, style = playerTextStyle(11), color = palette.ink3, maxLines = 1)
            Text(clock, style = playerTextStyle(16, FontWeight.Medium), color = palette.ink)
        }
        Column(modifier = Modifier.weight(1f)) {
            Column(modifier = Modifier.fillMaxWidth().quietClick { onOpen(hit) }) {
            Text(hit.title, style = playerTextStyle(15, FontWeight.SemiBold, 1.4f), color = palette.ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Row(modifier = Modifier.padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                // 已收藏的节目：台名前面一颗韓紅花小星（只是标记）。
                if (favorite) {
                    Icon(PlayerIcons.StarFilled, contentDescription = strings.favoritedLabel, tint = palette.accent, modifier = Modifier.padding(end = 4.dp).size(11.dp))
                }
                Text(
                    buildAnnotatedString {
                        if (hit.status == SearchHit.Status.Now) {
                            withStyle(SpanStyle(color = palette.accent, fontWeight = FontWeight.SemiBold)) { append("● " + strings.onAirNowTag + " · ") }
                        }
                        append(listOf(stations, "$clock–$endClock", hit.performer).filter { it.isNotBlank() }.joinToString(" · "))
                    },
                    style = playerTextStyle(12),
                    color = palette.ink2,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            }
            if (group.otherAirings.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .padding(top = 4.dp)
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { open = !open },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        if (open) strings.hideAirings else strings.moreAirings(group.otherAirings.size),
                        style = playerTextStyle(12),
                        color = palette.info,
                    )
                    Icon(PlayerIcons.ChevronRight, contentDescription = null, tint = palette.info, modifier = Modifier.size(14.dp).rotate(turn))
                }
            }
        }
        action(group)
    }
    if (group.otherAirings.isNotEmpty()) {
        AnimatedVisibility(
            visible = open,
            enter = expandVertically(tween(320, easing = RadikoMotion.Ease)) + fadeIn(tween(280, delayMillis = 60)),
            exit = shrinkVertically(tween(280, easing = RadikoMotion.Ease)) + fadeOut(tween(160)),
        ) {
            Column(modifier = Modifier.padding(start = 72.dp, bottom = 6.dp)) {
                group.otherAirings.forEach { airing ->
                    val (airingDay, airingClock) = dayAndClock(airing.hit.startAt)
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Column(modifier = Modifier.weight(1f).quietClick { onOpen(airing.hit) }) {
                            Text("$airingDay $airingClock", style = playerTextStyle(13, FontWeight.Medium), color = palette.ink)
                            Text(
                                listOfNotNull(stationsLabel(airing), titleDifference(hit.title, airing.hit.title)).joinToString(" · "),
                                style = playerTextStyle(12),
                                color = palette.ink2,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        action(airing)
                    }
                }
            }
        }
    }
    }
}

@Composable
private fun BestMatchCard(
    group: SearchGroup,
    alias: String,
    latestPast: SearchGroup?,
    nextUp: SearchGroup?,
    reminderIds: Set<String>,
    favorite: Boolean,
    actions: SearchActions,
) {
    val strings = appStrings()
    val palette = radikoPalette()
    val hit = group.hit
    val station = StationRegistry.getStation(hit.stationId)
    val (day, clock) = dayAndClock(hit.startAt)
    Column(
        modifier = Modifier
            .padding(top = 14.dp)
            .fillMaxWidth()
            .border(1.dp, palette.lineStrong, RoundedCornerShape(14.dp))
            .padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(modifier = Modifier.size(6.dp).background(palette.accent, CircleShape))
            Text(strings.bestMatch, style = playerTextStyle(11.5f.sp(), FontWeight.SemiBold), color = palette.ink2)
        }
        Row(modifier = Modifier.padding(top = 10.dp).quietClick { actions.onOpenDetail(hit.toDetailTarget()) }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(
                modifier = Modifier.size(64.dp, 40.dp).clip(RoundedCornerShape(8.dp)).background(palette.plate).border(1.dp, palette.lineStrong, RoundedCornerShape(8.dp)),
                contentAlignment = Alignment.Center,
            ) {
                station?.let { CroppedStationLogo(it, LogoSize(54.dp, 18.dp, 700f)) }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(hit.title, style = playerTextStyle(16, FontWeight.Bold, 1.4f), color = palette.ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    listOf(station?.name ?: hit.stationId, "$day $clock", hit.performer).filter { it.isNotBlank() }.joinToString(" · "),
                    style = playerTextStyle(12.5f.sp()),
                    color = palette.ink2,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Text(strings.aliasExplanation(alias), style = playerTextStyle(12), color = palette.ink3, modifier = Modifier.padding(top = 10.dp))
        Row(modifier = Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            latestPast?.let { past ->
                Pill(PlayerIcons.Play, strings.replayOn(dayAndClock(past.hit.startAt).first.substringBefore(' ')), onClick = { actions.onReplay(past.hit.toProgramEntry()) })
            }
            nextUp?.let { next ->
                val on = "${next.hit.stationId}@${next.hit.startAt}" in reminderIds
                Pill(if (on) PlayerIcons.BellFilled else PlayerIcons.Bell, strings.remindOn(dayAndClock(next.hit.startAt).first.substringBefore(' ')), filled = on, onClick = { actions.onRemind(next.hit) })
            }
            Pill(if (favorite) PlayerIcons.StarFilled else PlayerIcons.Star, if (favorite) strings.favoritedLabel else strings.favoriteAction, accent = favorite, onClick = { actions.onToggleFavorite(hit) })
        }
    }
}

@Composable
internal fun Pill(icon: ImageVector?, text: String, onClick: () -> Unit, filled: Boolean = false, accent: Boolean = false, live: Boolean = false) {
    val palette = radikoPalette()
    val interaction = remember { MutableInteractionSource() }
    val scale = animatedPressScale(interaction, hoverScale = 1.03f, pressScale = 0.94f)
    val edge by animateColorAsState(when { filled || live -> palette.info; accent -> palette.accent; else -> palette.lineStrong }, RadikoMotion.color(), label = "pill_edge")
    val fill by animateColorAsState(if (filled) palette.info else Color.Transparent, RadikoMotion.color(), label = "pill_fill")
    val ink by animateColorAsState(when { filled -> palette.page; live -> palette.info; accent -> palette.accent; else -> palette.ink }, RadikoMotion.color(), label = "pill_ink")
    val pop by animateFloatAsState(if (accent) 1f else 0.9f, RadikoMotion.pop(), label = "pill_pop")
    Row(
        modifier = Modifier
            .height(34.dp)
            .scaled(scale)
            .background(fill, RoundedCornerShape(17.dp))
            .border(1.dp, edge, RoundedCornerShape(17.dp))
            .hoverIfSupported(interaction)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (live) LiveDot(ink)
        if (icon != null) Icon(icon, contentDescription = null, tint = ink, modifier = Modifier.size(15.dp).scaled(if (accent) pop else 1f))
        Text(text, style = playerTextStyle(13, FontWeight.Medium), color = ink, maxLines = 1)
    }
}

@Composable
private fun MentionsFold(mentions: List<SearchGroup>, key: String, favoriteProgramKeys: Set<String>, actions: SearchActions) {
    val strings = appStrings()
    val palette = radikoPalette()
    var open by remember { mutableStateOf(false) }
    val turn by animateFloatAsState(if (open) 90f else 0f, tween(320, easing = RadikoMotion.Ease), label = "fold_chevron")
    val stations = mentions.map { StationRegistry.getStation(it.hit.stationId)?.name ?: it.hit.stationId }.distinct().take(3).joinToString("、")
    Column(modifier = Modifier.padding(top = 10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().clickable { open = !open }.bottomHairline(palette.line).padding(vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(strings.mentionsOnly(mentions.size, key), style = playerTextStyle(14, FontWeight.Medium), color = palette.ink)
                Text(stations, style = playerTextStyle(12), color = palette.ink3, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
            }
            Icon(PlayerIcons.ChevronRight, contentDescription = null, tint = palette.ink3, modifier = Modifier.size(16.dp).rotate(turn))
        }
        AnimatedVisibility(
            visible = open,
            enter = expandVertically(tween(320, easing = RadikoMotion.Ease)) + fadeIn(tween(280, delayMillis = 60)),
            exit = shrinkVertically(tween(280, easing = RadikoMotion.Ease)) + fadeOut(tween(160)),
        ) {
            Column {
                mentions.forEach { group ->
                    ResultRow(group, favorite = "${group.hit.stationId}|${group.hit.title}" in favoriteProgramKeys, onOpen = { actions.onOpenDetail(it.toDetailTarget()) }, action = { group ->
                        if (group.hit.status == SearchHit.Status.Past && group.hit.timefreeAvailable) {
                            CircleActionButton(PlayerIcons.Play, null, onClick = { actions.onReplay(group.hit.toProgramEntry()) }, iconSize = 14.dp)
                        }
                    })
                }
            }
        }
    }
}

/**
 * 搜到的电台（和以前首页的电台搜索一样跨区：台名、台号、地区名）。台标格子，点一下就开始听；
 * 多的时候先列两行，「全部 N 个电台」展开。
 */
@Composable
private fun StationMatches(
    stations: List<Station>,
    wide: Boolean,
    favoriteIds: Set<String>,
    onPlay: (String) -> Unit,
    onMenu: (Station, Rect) -> Unit,
) {
    val strings = appStrings()
    val palette = radikoPalette()
    var expanded by remember(stations) { mutableStateOf(false) }
    val columns = if (wide) 6 else 4
    val limit = columns * 2
    val shown = if (expanded) stations else stations.take(limit)
    val shownAt = remember(stations) { TimeSource.Monotonic.markNow() }
    Column(modifier = Modifier.padding(top = 22.dp)) {
        SectionHead(strings.searchSectionStations) {
            if (stations.size > limit) {
                Text(
                    if (expanded) strings.showFewerStations else strings.showAllStations(stations.size),
                    style = playerTextStyle(13),
                    color = palette.ink2,
                    modifier = Modifier.clickable { expanded = !expanded },
                )
            }
        }
        Column(modifier = Modifier.padding(top = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            shown.chunked(columns).forEachIndexed { rowIndex, row ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEachIndexed { columnIndex, station ->
                        val interaction = remember { MutableInteractionSource() }
                        val frame = animatedFrame(interaction, restColor = palette.lineStrong, selectedColor = null)
                        var bounds by remember { mutableStateOf(Rect.Zero) }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(58.dp)
                                .onGloballyPositioned { bounds = it.boundsInRoot() }
                                .staggeredEnter(rowIndex * columns + columnIndex, shownAt)
                                .scaled(frame)
                                .clip(RoundedCornerShape(10.dp))
                                .background(palette.plate)
                                .frameBorder(1.dp, frame, RoundedCornerShape(10.dp))
                                .hoverIfSupported(interaction)
                                .stationPress(interaction, onClick = { onPlay(station.id) }, onMenu = { onMenu(station, bounds) }),
                            contentAlignment = Alignment.Center,
                        ) {
                            CroppedStationLogo(station, LogoSize(64.dp, 20.dp, 900f))
                            // 已收藏的台：右上角一颗韓紅花小星。
                            if (station.id in favoriteIds) {
                                Icon(
                                    PlayerIcons.StarFilled,
                                    contentDescription = strings.favoritedLabel,
                                    tint = palette.accent,
                                    modifier = Modifier.align(Alignment.TopEnd).padding(top = 5.dp, end = 6.dp).size(10.dp),
                                )
                            }
                        }
                    }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun RankRow(rank: Int, program: PopularProgram, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val palette = radikoPalette()
    val (day, clock) = dayAndClock(program.startAt)
    val station = StationRegistry.getStation(program.stationId)?.name ?: program.stationId
    Row(
        modifier = modifier.fillMaxWidth().clickable(onClick = onClick).bottomHairline(palette.line).padding(vertical = 11.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(
            rank.toString(),
            style = playerTextStyle(13, FontWeight.SemiBold),
            color = if (rank <= 3) palette.accent else palette.ink3,
            modifier = Modifier.width(20.dp).padding(top = 2.dp),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(program.title, style = playerTextStyle(15, FontWeight.Medium, 1.4f), color = palette.ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                listOf(station, "$day $clock", program.performer).filter { it.isNotBlank() }.joinToString(" · "),
                style = playerTextStyle(12),
                color = palette.ink2,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

@Composable
private fun Chip(text: String, onClick: () -> Unit, onRemove: () -> Unit) {
    val palette = radikoPalette()
    Row(
        modifier = Modifier
            .height(32.dp)
            .border(1.dp, palette.lineStrong, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(start = 14.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(text, style = playerTextStyle(13), color = palette.ink, maxLines = 1)
        Box(modifier = Modifier.size(22.dp).clickable(onClick = onRemove), contentAlignment = Alignment.Center) {
            Icon(PlayerIcons.Close, contentDescription = null, tint = palette.ink3, modifier = Modifier.size(12.dp))
        }
    }
}

/** 分段选择：墨色滑块 0.32 秒滑到新选项（和设置页的分段一样）。 */
@Composable
internal fun Segmented(options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    val palette = radikoPalette()
    val density = LocalDensity.current
    val bounds = remember(options.size) { mutableStateListOf(*Array(options.size) { 0f to 0f }) }
    val x by animateFloatAsState(bounds.getOrNull(selected)?.first ?: 0f, tween(320, easing = RadikoMotion.EaseSlide), label = "seg_x")
    val w by animateFloatAsState(bounds.getOrNull(selected)?.second ?: 0f, tween(320, easing = RadikoMotion.EaseSlide), label = "seg_w")
    Box(modifier = Modifier.border(1.dp, palette.lineStrong, RoundedCornerShape(19.dp)).padding(3.dp)) {
        if (w > 0f) {
            Box(
                modifier = Modifier
                    .offset { IntOffset(x.roundToInt(), 0) }
                    .width(with(density) { w.toDp() })
                    .height(30.dp)
                    .background(palette.ink, RoundedCornerShape(15.dp)),
            )
        }
        Row {
            options.forEachIndexed { index, label ->
                val color by animateColorAsState(if (index == selected) palette.page else palette.ink2, RadikoMotion.color(), label = "seg_text")
                Box(
                    modifier = Modifier
                        .onGloballyPositioned { coordinates -> bounds[index] = coordinates.positionInParent().x to coordinates.size.width.toFloat() }
                        .height(30.dp)
                        .clip(RoundedCornerShape(15.dp))
                        .clickable { onSelect(index) }
                        .padding(horizontal = 15.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(label, style = playerTextStyle(13, if (index == selected) FontWeight.SemiBold else FontWeight.Medium), color = color)
                }
            }
        }
    }
}

/** 等搜索结果时搜索框下面一条 2dp 瑠璃细线来回走——不出灰色骨架。 */
@Composable
private fun LoadingLine(visible: Boolean, modifier: Modifier = Modifier) {
    val palette = radikoPalette()
    val alpha by animateFloatAsState(if (visible) 1f else 0f, tween(160), label = "loading_alpha")
    val transition = rememberInfiniteTransition(label = "loading_line")
    val position by transition.animateFloat(
        initialValue = -0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Restart),
        label = "loading_pos",
    )
    BoxWithConstraints(modifier = modifier.fillMaxWidth().height(2.dp).clip(RoundedCornerShape(1.dp))) {
        if (alpha > 0f) {
            Box(
                modifier = Modifier
                    .offset(x = maxWidth * position)
                    .width(maxWidth * 0.34f)
                    .height(2.dp)
                    .background(palette.info.copy(alpha = alpha), RoundedCornerShape(1.dp)),
            )
        }
    }
}

/** 行与行之间墨 8% 的细线（画在底边）。 */
internal fun Modifier.bottomHairline(color: Color): Modifier = drawBehind {
    val stroke = 1.dp.toPx()
    drawLine(color, Offset(0f, size.height - stroke / 2), Offset(size.width, size.height - stroke / 2), stroke)
}
