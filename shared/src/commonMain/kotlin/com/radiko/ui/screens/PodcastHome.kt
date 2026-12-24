package com.radiko.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.radiko.content.Chapter
import com.radiko.i18n.appStrings
import com.radiko.i18n.podcastStrings
import com.radiko.podcast.ArchiveProgress
import com.radiko.podcast.ChannelRef
import com.radiko.podcast.Episode
import com.radiko.podcast.PodcastArchive
import com.radiko.program.programLinks
import com.radiko.program.programParagraphs
import com.radiko.subtitles.TranslateKind
import com.radiko.translate.TextFormat
import com.radiko.translate.translateStrings
import com.radiko.ui.theme.radikoPalette
import com.radiko.ui.viewmodel.RadikoAppGraph
import kotlin.time.Duration.Companion.days
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.datetime.Instant

private val NEW_FOR = 7.days

/** 一次画这么多集，滑到底再接着画。 */
private const val ROWS = 30

/** 全部取来以后，集数多、又跨了几年的才给一排年份。 */
private const val YEARS_FROM = 40
private const val SHOWN_PARTS = 3

/** 一个播客手上有的单集；还没问到是 [Loaded.done] 为 false，取不到是空的。更早的取来以后跟着变。 */
@Composable
internal fun rememberEpisodes(channelId: String?, attempt: Int = 0): Loaded<List<Episode>> {
    val repository = RadikoAppGraph.podcastRepository
    val shelves by repository.shelves.collectAsState()
    var asked by remember(channelId, attempt) { mutableStateOf(false) }
    LaunchedEffect(channelId, attempt) {
        if (channelId == null) return@LaunchedEffect
        try {
            repository.episodes(channelId)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            // 写「没能取到」，能重试。
        }
        asked = true
    }
    val list = channelId?.let { shelves[it] }
    return Loaded(list, list != null || asked)
}

/**
 * 一个播客的主页（canvas「③ 一个播客的主页」）：方图、名字、介绍；每一集一行，线的长短是这一集的长短。
 * 点一集展开三段看点（这时才去取它的章节）；▶ 从上次听到的地方接着放。
 * 打开时只有最新的 10 集，更早的滑到底、或者点一下再取（PodcastArchive）。Web 端是 podcast/PodcastHome.tsx。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PodcastHome(ref: ChannelRef) {
    val repository = RadikoAppGraph.podcastRepository
    val archives = RadikoAppGraph.podcastArchive
    val copy = podcastStrings()
    val strings = appStrings()
    val tcopy = translateStrings()
    val palette = radikoPalette()
    val app = LocalAppActions.current
    val actions = app.podcasts
    val haptic = rememberTouchHaptic()
    val names = rememberEpisodeNames()
    val translate = names.translate
    val scope = rememberCoroutineScope()
    val now = rememberNow(30_000L)

    val channel = rememberLoaded(ref.id, { repository.knownChannel(ref.id) }, { repository.channel(ref.id) }).value
    val title = channel?.title ?: ref.title
    val stationName = channel?.stationName ?: ref.stationName
    val imageUrl = channel?.imageUrl ?: ref.imageUrl
    val total = channel?.episodeCount ?: 0
    val here = ChannelRef(ref.id, title, stationName, imageUrl)
    val memory by RadikoAppGraph.podcastLibrary.state.collectAsState()
    val saved = memory.savedOf(ref.id)

    // ───────────── 图、名字、介绍、按钮 ─────────────
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        PodcastCover(imageUrl, 112.dp, corner = 12.dp)
        Column(Modifier.weight(1f)) {
            Text(title, style = playerTextStyle(19, FontWeight.Bold, 1.37f), color = palette.ink)
            Text(listOfNotNull(stationName.ifEmpty { null }, copy.episodes(total).takeIf { total > 0 }).joinToString(" · "), style = playerTextStyle(13), color = palette.ink2, modifier = Modifier.padding(top = 3.dp))
        }
    }
    val description = channel?.description.orEmpty()
    val lines = remember(description) { programParagraphs(description) }
    SlideSwap(lines.takeIf { it.isNotEmpty() }) { intro ->
        Column(Modifier.padding(top = 14.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Excerpt(translate, TranslateKind.About, title, intro, Modifier.weight(1f))
                TranslateButton(translate, TranslateKind.About)
            }
            if (intro.sumOf { it.length } > 60) {
                TextLink(tcopy.readFull) { app.openReader(ReaderText(TranslateKind.About, title, stationName, intro, programLinks(null, tcopy.officialSite, tcopy.contact, description))) }
            }
        }
    }
    FlowRow(modifier = Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (title.isNotEmpty()) {
            Pill(if (saved != null) PlayerIcons.StarFilled else PlayerIcons.Star, if (saved != null) strings.favoritedLabel else strings.favoriteAction, accent = saved != null, onClick = {
                haptic()
                actions.toggleSaved(here)
            })
            Pill(if (saved?.alerts == true) PlayerIcons.BellFilled else PlayerIcons.Bell, copy.alerts, filled = saved?.alerts == true, onClick = {
                haptic()
                actions.setAlerts(here, saved?.alerts != true)
            })
        }
        Pill(PlayerIcons.Share, copy.share, onClick = { actions.shareChannel(ref.id) })
    }

    // 主持和节目一起问完再出来，只动一次。
    val credits = rememberChannelCredits(channel)
    val people = creditGroups(credits?.hosts, emptyList())
    SlideSwap(credits?.takeIf { people.isNotEmpty() || it.program != null }) { shown ->
        Column(Modifier.padding(top = 16.dp)) {
            if (people.isNotEmpty()) Box(Modifier.peopleFrame(), contentAlignment = Alignment.CenterStart) { PeopleRow(people) }
            shown.program?.let { ProgramLinkRow(it) }
        }
    }

    // ───────────── 每一集 ─────────────
    var attempt by remember { mutableIntStateOf(0) }
    val episodes = rememberEpisodes(ref.id, attempt)
    val arrived = rememberArrived(episodes.done)
    val list = episodes.value.orEmpty()
    // 开着这一页就占着：往期翻到一半离开了，停在手上这一页。
    DisposableEffect(ref.id) {
        val release = archives.keep(ref.id)
        onDispose(release)
    }
    val progress = archives.progress.collectAsState().value[ref.id] ?: ArchiveProgress()
    fun loadOlder() {
        if (channel != null) scope.launch { archives.load(channel) }
    }

    /** 更早的还没取。 */
    val more = list.isNotEmpty() && total > list.size && progress.state != ArchiveProgress.State.Done
    var oldest by remember { mutableStateOf(false) }
    var year by remember { mutableStateOf<String?>(null) }
    var limit by remember { mutableIntStateOf(ROWS) }
    var open by remember { mutableStateOf<String?>(null) }
    val years = remember(progress.state, list) { if (progress.state == ArchiveProgress.State.Done && list.size > YEARS_FROM) list.map { it.day.take(4) }.distinct() else emptyList() }
    val ordered = remember(list, year, oldest) { list.filter { year == null || it.day.startsWith(year!!) }.let { if (oldest) it.asReversed() else it } }
    // 全都在手上了也一段一段画，标题也只翻画出来的。
    val shown = ordered.take(limit)
    // 从旧到新要全部取来才排得对。
    LaunchedEffect(oldest, more, progress.state) { if (oldest && more && progress.state == ArchiveProgress.State.Idle) loadOlder() }
    val allGuests = list.isNotEmpty() && list.all { it.title.guest != null }
    val sources = shown.mapNotNull(names::source)
    WantTexts(translate, translate.auto(TranslateKind.Episode), TextFormat.Text, title, sources)
    val playing = rememberPodcastNow()

    SectionHead(copy.everyEpisode, Modifier.padding(top = 26.dp)) {
        if (list.size > 1) {
            TextLink(if (oldest) copy.oldestFirst else copy.newestFirst, icon = PlayerIcons.Sort, size = 13, height = 24.dp, color = palette.ink2, modifier = Modifier.padding(end = 10.dp)) {
                haptic()
                limit = ROWS
                oldest = !oldest
            }
        }
        TranslateButton(translate, TranslateKind.Episode)
    }
    if (!arrived) {
        Text(copy.loading, style = playerTextStyle(13), color = palette.ink2, modifier = Modifier.padding(vertical = 14.dp))
        return
    }
    if (list.isEmpty()) {
        RetryLine(copy.loadFailed) { attempt += 1 }
        return
    }
    Column(Modifier.fillMaxWidth().appear()) {
        if (years.size > 1) {
            Row(Modifier.padding(top = 12.dp, bottom = 4.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                (listOf(null) + years).forEach { value ->
                    ChoicePill(value ?: copy.allYears, chosen = value == year) {
                        haptic()
                        limit = ROWS
                        year = value
                    }
                }
            }
        }
        if (!(oldest && more)) {
            key(year, oldest) {
                shown.forEach { episode ->
                    key(episode.id) {
                        EpisodeRow(
                            names = names,
                            episode = episode,
                            plain = allGuests,
                            date = episodeDate(strings, episode.day, now),
                            fresh = episode.id !in memory.heard && episode === list[0] && now - Instant.fromEpochMilliseconds(episode.publishedAt) < NEW_FOR,
                            heard = memory.heard[episode.id]?.fraction ?: 0f,
                            current = episode.id == playing.episodeId,
                            open = open == episode.id,
                            onToggle = { open = if (open == episode.id) null else episode.id },
                            onPlay = { actions.play(episode, list, it) },
                        )
                    }
                }
            }
        }
        when {
            shown.size < ordered.size && !(oldest && more) -> key(year, limit) { NearEnd(600.dp) { limit += ROWS } }
            more -> Older(progress, total, total - list.size, ::loadOlder)
            progress.missing > 0 && year == null -> Text(copy.notFound(total, progress.missing), style = playerTextStyle(13, lineHeight = 1.7f), color = palette.ink2, modifier = Modifier.padding(top = 14.dp))
        }
    }
}

/** 没取到时写一句，能再试。 */
@Composable
internal fun RetryLine(text: String, onRetry: () -> Unit) {
    Row(Modifier.padding(vertical = 14.dp).appear(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(text, style = playerTextStyle(13), color = radikoPalette().ink2)
        TextLink(podcastStrings().retry, size = 13, onClick = onRetry)
    }
}

/** 几个里选一个的小胶囊（年份、分类）：选中的是韓紅花细框。 */
@Composable
internal fun ChoicePill(text: String, chosen: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val palette = radikoPalette()
    val interaction = remember { MutableInteractionSource() }
    val frame = animatedFrame(interaction, restColor = palette.lineStrong, selectedColor = palette.accent.takeIf { chosen }, hoverScale = 1.03f, pressScale = 0.94f)
    val shape = RoundedCornerShape(17.dp)
    Box(
        modifier = modifier
            .height(34.dp)
            .scaled(frame)
            .border(if (chosen) 2.dp else 1.dp, frame.border, shape)
            .hoverIfSupported(interaction)
            .clickable(interactionSource = interaction, indication = null, role = Role.RadioButton, onClick = onClick)
            .semantics { selected = chosen }
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, style = playerTextStyle(13, if (chosen) FontWeight.SemiBold else FontWeight.Medium), color = palette.ink, maxLines = 1) }
}

/** 更早的单集：不多的滑到底自动取，很多的点一下才取；取的途中写着取到了多少。 */
@Composable
private fun Older(progress: ArchiveProgress, total: Int, left: Int, onLoad: () -> Unit) {
    val copy = podcastStrings()
    val palette = radikoPalette()
    val haptic = rememberTouchHaptic()
    when {
        progress.state == ArchiveProgress.State.Failed -> RetryLine(copy.olderFailed, onLoad)
        progress.state == ArchiveProgress.State.Running -> Column(Modifier.fillMaxWidth().heightIn(min = 60.dp)) {
            LoadingLine(visible = true, modifier = Modifier.padding(top = 8.dp))
            Text(copy.loadingOlder(progress.got, total), style = playerTextStyle(13), color = palette.ink2, modifier = Modifier.padding(top = 12.dp))
        }
        total <= PodcastArchive.AUTO_LIMIT -> NearEnd(160.dp, onLoad)
        else -> TextLink(copy.older(left), trailing = PlayerIcons.ChevronRight, size = 13, height = 44.dp, color = palette.ink2) {
            haptic()
            onLoad()
        }
    }
}

@Composable
private fun EpisodeRow(names: EpisodeNames, episode: Episode, plain: Boolean, date: String, fresh: Boolean, heard: Float, current: Boolean, open: Boolean, onToggle: () -> Unit, onPlay: (Double?) -> Unit) {
    val copy = podcastStrings()
    val palette = radikoPalette()
    val name = names.of(episode, plain)
    // 点开了才取这一集的章节；取过的（正在听的那一集）收着的时候也能按章节断开。
    val chapters = rememberEpisodeChapters(episode.takeIf { open })
    val line: @Composable () -> Unit = {
        Row(modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.weight(1f).quietClick(onClick = onToggle), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PodcastCover(episode.thumbUrl, 64.dp)
                Column(Modifier.weight(1f)) {
                    Text(name.text, style = playerTextStyle(15, FontWeight.SemiBold, 1.4f), color = if (current) palette.accent else palette.ink, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.fadeInOnChange(name.japanese))
                    Text(
                        buildAnnotatedString {
                            if (fresh) withStyle(SpanStyle(color = palette.accent, fontWeight = FontWeight.SemiBold)) { append(copy.fresh + "  ") }
                            append("$date · ${lengthLeft(episode.durationSec, heard)}")
                        },
                        style = playerTextStyle(12, lineHeight = 1.5f), color = palette.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    LengthLine(episode.durationSec, heard, Modifier.padding(top = 8.dp), chapters.value.takeIf { open })
                }
            }
            EpisodePlay(episode, name.text) { onPlay(null) }
        }
    }
    Column(Modifier.fillMaxWidth().bottomHairline(palette.line).wantHeadline(episode)) {
        Box(Modifier.episodeMenu(episode, home = false, lift = line)) { line() }
        AnimatedVisibility(
            visible = open && chapters.done,
            enter = expandVertically(tween(320, easing = RadikoMotion.EaseSlide)) + fadeIn(tween(280, delayMillis = 60)),
            exit = shrinkVertically(tween(300, easing = RadikoMotion.EaseSlide)) + fadeOut(tween(160)),
        ) { EpisodeParts(names.translate, episode, chapters.value.orEmpty(), Modifier.padding(start = 76.dp, bottom = 12.dp)) { onPlay(it) } }
    }
}

/** 「32 分」「还剩 12 分」「听完了」。 */
@Composable
internal fun lengthLeft(duration: Int, heard: Float): String {
    val copy = podcastStrings()
    return if (heard >= 1f) copy.finished else if (heard > 0f) copy.left(wholeMinutes(duration * (1.0 - heard))) else copy.minutes(wholeMinutes(duration))
}

/** 打开了、正在听的那一集的章节：一集一个请求。没有登记章节的一集直接算问过了。 */
@Composable
internal fun rememberEpisodeChapters(episode: Episode?): Loaded<List<Chapter>> {
    val repository = RadikoAppGraph.podcastRepository
    val known by repository.chapters.collectAsState()
    if (episode != null && !episode.hasChapters) return Loaded(null, true)
    val loaded = rememberLoaded(episode?.id, { episode?.let { repository.chapters.value[it.id] } }, { episode?.let { repository.chapters(it.id) } })
    return episode?.let { known[it.id] }?.let { Loaded(it, true) } ?: loaded
}

/** 这一集的介绍，按段落。列表里没有带的（太长）重新问一次；[wanted] 为 false 时不问。 */
@Composable
internal fun rememberEpisodeLines(episode: Episode, wanted: Boolean = true): List<String> {
    val repository = RadikoAppGraph.podcastRepository
    val missing = wanted && episode.description == null
    val fetched = rememberLoaded(episode.id.takeIf { missing }, { null }, { repository.episode(episode.id, fresh = true)?.description.orEmpty() }).value
    val description = episode.description ?: fetched.orEmpty()
    return remember(description) { programParagraphs(description) }
}

/** 展开的一集：radiko 挑的三段看点，点了从那里听；「全部 15 段」列出整集。没有章节时写这一集的介绍。 */
@Composable
internal fun EpisodeParts(translate: Translate, episode: Episode, chapters: List<Chapter>, modifier: Modifier = Modifier, onPlay: (Double) -> Unit) {
    val copy = podcastStrings()
    val strings = appStrings()
    var all by remember { mutableStateOf(false) }
    val picked = chapters.filter { it.highlight }.take(SHOWN_PARTS)
    val shown = if (all) chapters else picked.ifEmpty { chapters.take(SHOWN_PARTS) }
    val texts = rememberPartTexts(translate, episode.channelTitle, shown)
    val lines = rememberEpisodeLines(episode, wanted = chapters.isEmpty())
    val guests = creditGroups(null, rememberEpisodeGuests(episode, Loaded(chapters, true)).orEmpty())
    Column(modifier.fillMaxWidth()) {
        SlideSwap(guests.takeIf { it.isNotEmpty() }) { PeopleRow(it, Modifier.padding(vertical = 2.dp)) }
        if (chapters.isEmpty()) {
            if (lines.isNotEmpty()) Excerpt(translate, TranslateKind.Episode, episode.channelTitle, lines)
            LaterToggle(episode)
            return@Column
        }
        shown.forEach { part ->
            val text = texts.text(part)
            key(part.id) { PartButton(part, chapterTitle(strings, part, text), text != null) { onPlay(part.start / 1000.0) } }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            if (chapters.size > shown.size || all) {
                TextLink(if (all) copy.fewerParts else copy.allParts(chapters.size), trailing = PlayerIcons.ChevronRight.takeIf { !all }, size = 13, height = 44.dp, color = radikoPalette().ink2) { all = !all }
            }
            LaterToggle(episode)
        }
    }
}

/** 章节标题和摘要的译文；和回听的时间轴用同一个「译」开关、同一份存着的译文。从 [from]（毫秒）那段开始翻。 */
@Composable
internal fun rememberPartTexts(translate: Translate, context: String, chapters: List<Chapter>, from: () -> Long = { 0 }): ProgramChapters {
    val sources = remember(chapters) {
        val todo = chapters.filter { it.needsTranslation }
        val start = todo.indexOfFirst { it.end > from() }.coerceAtLeast(0)
        (todo.drop(start) + todo.take(start)).map { it.source }
    }
    WantTexts(translate, translate.auto(TranslateKind.Timeline), TextFormat.Part, context, sources)
    val asked = remember(context) { androidx.compose.runtime.mutableStateListOf<String>() }
    return remember(chapters, translate, context) { ProgramChapters(chapters, false, translate, context, asked) }
}
