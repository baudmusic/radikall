package com.radiko.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.radiko.content.Chapter
import com.radiko.content.ChapterKind
import com.radiko.i18n.appStrings
import com.radiko.i18n.podcastStrings
import com.radiko.i18n.savedStrings
import com.radiko.podcast.LinkedProgram
import com.radiko.podcast.Episode
import com.radiko.podcast.PodcastError
import com.radiko.podcast.PodcastPlayer
import com.radiko.program.programLinks
import com.radiko.subtitles.SubtitleStrings
import com.radiko.subtitles.TranslateKind
import com.radiko.subtitles.subtitleStrings
import com.radiko.translate.TextFormat
import com.radiko.translate.translateStrings
import com.radiko.ui.theme.radikoPalette
import com.radiko.ui.viewmodel.RadikoAppGraph
import kotlin.math.max
import kotlin.math.roundToInt

/** 时间轴平时只列正在听的前后几段。 */
private const val PARTS_BEFORE = 1
private const val PARTS_SHOWN = 5

private val PartMetrics = LogMetrics(time = 46.dp, rail = 26.dp, wide = false, columns = false)

private enum class PodcastSlot { Panel, UpNext }

/**
 * 播客的播放页（canvas「听播客」）：墨色的舞台，方图放左边，省下的高度留给字幕；进度条按章节断开，写的是第几分钟。
 * 中间是后退 15 秒、前进 30 秒，两头是速度和下一集。下面是字幕、这一集的时间轴、听完接着放什么。
 * 桌面：左边舞台，中间大字幕，右边时间轴；窄一点的时候后两样上下叠着。Web 端是 podcast/PodcastPage.tsx。
 */
@Composable
internal fun PodcastPage(episode: Episode, drag: SheetDragState, onDismiss: () -> Unit) {
    val player = RadikoAppGraph.podcastPlayer
    val subtitles = RadikoAppGraph.podcastSubtitles
    DisposableEffect(subtitles) {
        subtitles.setPageOpen(true)
        onDispose { subtitles.setPageOpen(false) }
    }
    val copy = podcastStrings()
    val strings = appStrings()
    val palette = radikoPalette()
    val colors = palette.podcastColors()
    val app = LocalAppActions.current
    val haptic = rememberTouchHaptic()
    val playback by player.state.collectAsState()
    val memory by RadikoAppGraph.podcastLibrary.state.collectAsState()
    val names = rememberEpisodeNames()
    val translate = names.translate
    val name = names.of(episode, plain = true)
    WantTexts(translate, translate.auto(TranslateKind.Episode), TextFormat.Text, episode.channelTitle, listOfNotNull(names.source(episode)))

    val loadedChapters = rememberEpisodeChapters(episode)
    val chapters = loadedChapters.value.orEmpty()
    // 主持从播客来，嘉宾从这一集来：都知道了再出来，只动一次。
    val podcasts = RadikoAppGraph.podcastRepository
    val credits = rememberChannelCredits(rememberLoaded(episode.channelId, { podcasts.knownChannel(episode.channelId) }, { podcasts.channel(episode.channelId) }).value)
    val guests = rememberEpisodeGuests(episode, loadedChapters)
    val people = if (credits == null || guests == null) emptyList() else creditGroups(credits.hosts, guests)
    val at = (playback.position * 1000).toLong()
    val parts = rememberPartTexts(translate, episode.channelTitle, chapters) { at }
    val current = chapters.firstOrNull { at >= it.start && at < it.end }
    val duration = playback.duration
    val breaks = remember(chapters, duration) { chapters.map { (it.start / 1000.0 / max(1.0, duration)).toFloat() }.filter { it > 0.004f && it < 0.996f } }
    val left = max(0.0, duration - playback.position)
    val next = playback.neighbour(1)

    val scrubber: @Composable (Modifier) -> Unit = { modifier ->
        ProgressScrubber(
            progress = if (duration > 0) (playback.position / duration).toFloat() else 0f,
            onSeek = { player.seek(it * duration) },
            colors = colors,
            available = 1f,
            breaks = breaks,
            startLabel = elapsed(playback.position),
            endLabel = if (left < 1) copy.finished else copy.left(wholeMinutes(left)),
            valueText = elapsed(playback.position),
            describe = { fraction ->
                val seconds = fraction * duration
                val chapter = chapters.firstOrNull { seconds * 1000 >= it.start && seconds * 1000 < it.end }
                ScrubBubble(elapsed(seconds), chapter?.let { chapterTitle(strings, it, parts.text(it)) }, "")
            },
            glideKey = episode.id,
            modifier = modifier,
        )
    }

    // ───────────── 字幕 ─────────────
    val settingsRepository = RadikoAppGraph.subtitleSettings
    val subtitleSettings by settingsRepository.state.collectAsState()
    val none by subtitles.none.collectAsState()
    val source = if (!subtitleSettings.enabled || !episode.hasTranscript || none) null else remember(episode.id) {
        SubtitleSource(
            snapshot = subtitles.snapshot,
            position = subtitles::position,
            live = false,
            songs = SongList.None,
            songFor = { _, _ -> null },
            onSeek = { player.seek(it / 1000.0) },
            onClose = { settingsRepository.update { it.copy(enabled = false) } },
            onRetryTranslation = subtitles::retryTranslation,
            summary = { subtitles.summary() },
            report = { subtitles.report() },
            clockOf = { elapsed(it / 1000.0) },
        )
    }
    val topic = current?.takeIf { it.kind != ChapterKind.Music }?.let { SubtitleTopic(chapterWho(strings, it), chapterTitle(strings, it, parts.text(it))) }
    var subtitlePageOpen by remember { mutableStateOf(false) }

    val laterPlayer = RadikoAppGraph.laterPlayer
    val upNext by laterPlayer.upNext.collectAsState()
    val library by RadikoAppGraph.libraryRepository.state.collectAsState()

    // ───────────── 舞台 ─────────────
    val stage: @Composable (Modifier) -> Unit = { modifier ->
        Column(modifier.fillMaxWidth()) {
            val rise = with(LocalDensity.current) { 10.dp.roundToPx() }
            AnimatedContent(
                targetState = episode,
                contentKey = { it.id },
                transitionSpec = {
                    val move = tween<IntOffset>(durationMillis = 420, easing = RadikoMotion.EaseSlide)
                    (fadeIn(tween(320, delayMillis = 80)) + slideInVertically(move) { rise })
                        .togetherWith(fadeOut(tween(200)) + slideOutVertically(move) { -rise })
                        .using(SizeTransform(clip = false) { _, _ -> tween(420, easing = RadikoMotion.EaseSlide) })
                },
                label = "podcast_stage",
            ) { shown ->
                val title = names.of(shown, plain = true)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    PodcastCover(shown.imageUrl, 128.dp, corner = 12.dp, framed = false)
                    Column(Modifier.weight(1f)) {
                        Text(title.text, style = playerTextStyle(21, FontWeight.SemiBold, 1.38f), color = colors.ink, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.fadeInOnChange(title.japanese))
                        Row(Modifier.padding(top = 5.dp).quietClick { app.podcasts.openChannel(shown.channel) }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(shown.channelTitle, style = playerTextStyle(14, lineHeight = 1.43f), color = colors.ink, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                            Icon(PlayerIcons.ChevronRight, contentDescription = null, tint = colors.ink, modifier = Modifier.size(15.dp))
                        }
                        Text("${strings.dayLabelOf(shown.day)} · ${copy.minutes(wholeMinutes(shown.durationSec))}", style = playerTextStyle(13), color = colors.ink2, modifier = Modifier.padding(top = 5.dp))
                    }
                }
            }
            scrubber(Modifier.padding(top = 14.dp))
            TransportRow(
                replay = true,
                isPlaying = playback.playing,
                isLoading = playback.loading,
                onTogglePlayback = {
                    haptic()
                    player.toggle()
                },
                onRewind = { player.skip(-15) },
                onForward = { player.skip(30) },
                colors = colors,
                modifier = Modifier.padding(top = 10.dp),
                ends = TransportEnds(
                    first = {
                        RoundControl("${copy.speed} ${memory.speed}", player::nextSpeed) { Text("${(memory.speed * 10).roundToInt() / 10f}×", style = playerTextStyle(15, FontWeight.SemiBold), color = colors.ink, maxLines = 1) }
                    },
                    last = {
                        RoundControl(copy.next, if (next == null) null else ({ player.step(1) })) { Icon(PlayerIcons.StepNext, contentDescription = null, tint = colors.ink, modifier = Modifier.size(24.dp)) }
                    },
                ),
            )
            SlideSwap(playback.error) { error ->
                Text(if (error == PodcastError.Gone) copy.goneError else copy.networkError, style = playerTextStyle(13, lineHeight = 1.6f), color = colors.ink, modifier = Modifier.padding(top = 12.dp).align(Alignment.CenterHorizontally))
            }
        }
    }
    val topBar: @Composable (Boolean, Modifier) -> Unit = { wide, modifier ->
        val barColors = if (wide) palette.heroColors(replay = false, followPageColor = true) else colors
        val inLater = memory.isLater(episode.id)
        PlayerTopBar(
            station = null,
            subtitle = null,
            colors = barColors,
            replay = false,
            onDismiss = onDismiss,
            onBackToLive = null,
            modifier = modifier,
            wide = wide,
            onShare = { app.podcasts.shareEpisode(episode.id, player.position()) },
            heading = { slot ->
                Row(slot, verticalAlignment = Alignment.CenterVertically) {
                    Text(copy.podcast, style = playerTextStyle(if (wide) 16 else 15, FontWeight.SemiBold), color = barColors.ink, modifier = Modifier.weight(1f))
                    HeaderIconButton(
                        icon = if (inLater) PlayerIcons.LaterAdded else PlayerIcons.Later,
                        contentDescription = if (inLater) savedStrings().laterRemove else copy.laterEpisode,
                        onClick = { app.podcasts.toggleLater(episode) },
                        tint = barColors.ink,
                        iconSize = 22.dp,
                        hoverTint = if (barColors.onStage) barColors.ink else palette.accent,
                    )
                }
            },
        )
    }

    // ───────────── 下面的几块 ─────────────
    val slot = if (upNext != null) PodcastSlot.UpNext else if (source != null) PodcastSlot.Panel else null
    val upNextCard: @Composable (Modifier) -> Unit = { modifier ->
        var last by remember { mutableStateOf(upNext) }
        if (upNext != null) last = upNext
        last?.let { UpNextCard(it, library, onPlay = { laterPlayer.play(it.entry) }, onStay = laterPlayer::stay, onPutBack = it.putBack, modifier = modifier.padding(bottom = 18.dp)) }
    }
    val panel: @Composable (Modifier, Boolean, (() -> Unit)?) -> Unit = { modifier, wide, onExpand ->
        var last by remember { mutableStateOf(source) }
        if (source != null) last = source
        SlideSwap(slot) { kind ->
            if (kind == PodcastSlot.UpNext) upNextCard(modifier) else last?.let { SubtitlePanel(it, topic, playback.playing, playback.loading, onExpand, modifier, wide) }
        }
    }
    val about: @Composable () -> Unit = { AboutEpisode(episode, name.text, translate, credits?.program) }
    // [full]：有地方，时间轴整集都列。桌面上「关于这一集」在左边舞台下面，和广播一样。
    val side: @Composable (Modifier, Boolean, Boolean) -> Unit = { modifier, full, withAbout ->
        Column(modifier.fillMaxWidth()) {
            SlideSwap(people.takeIf { it.isNotEmpty() }) { Box(Modifier.padding(top = 14.dp).peopleFrame(top = false), contentAlignment = Alignment.CenterStart) { PeopleRow(it) } }
            SlideSwap(Unit.takeIf { chapters.isNotEmpty() }) { Timeline(chapters, parts, translate, at, episode.id, full, player) }
            if (next != null && upNext == null) EpisodeUpNext(next, names, memory.autoNext, memory.heard[next.id]?.fraction ?: 0f, player)
            if (withAbout) about()
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val sheetStyle = touchMotion && maxWidth < WideLayoutBreakpoint
        val dragConnection = rememberSheetDragConnection(drag, onDismiss)
        BoxWithConstraints(
            Modifier
                .fillMaxSize()
                .then(
                    if (sheetStyle) {
                        Modifier
                            .statusBarsPadding()
                            .padding(top = 10.dp)
                            .graphicsLayer { translationY = drag.offset }
                            .clip(RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp))
                            .nestedScroll(dragConnection)
                    } else {
                        Modifier
                    },
                )
                .background(palette.page)
                .pointerInput(Unit) {},
        ) {
            val wide = maxWidth >= WideLayoutBreakpoint
            val three = maxWidth >= ThreeColumnBreakpoint
            if (wide) {
                val cardShape = RoundedCornerShape(20.dp)
                Column(Modifier.fillMaxSize().navigationBarsPadding()) {
                    topBar(true, Modifier.statusBarsPadding().height(72.dp).padding(start = 20.dp, end = if (com.radiko.ui.components.LocalWindowChrome.current != null) 8.dp else 24.dp))
                    Row(
                        Modifier.weight(1f).align(Alignment.CenterHorizontally).widthIn(max = WideContentMaxWidth).fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 24.dp),
                        horizontalArrangement = Arrangement.spacedBy(if (three) 40.dp else 32.dp),
                    ) {
                        Column(Modifier.width(if (three) 400.dp else 380.dp).fillMaxHeight().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
                            stage(Modifier.background(colors.background, cardShape).border(1.dp, colors.border, cardShape).padding(20.dp))
                            about()
                        }
                        if (three && slot != null) {
                            Box(Modifier.weight(1.2f).fillMaxHeight()) {
                                if (upNext != null) upNextCard(Modifier)
                                else source?.let {
                                    SubtitleWide(it, playback.playing, playback.loading, compact = false, head = { Text(subtitleStrings().panelTitle, style = playerTextStyle(17, FontWeight.SemiBold), color = palette.ink) }, foot = {}, modifier = Modifier.fillMaxSize())
                                }
                            }
                            side(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(bottom = 32.dp), true, false)
                        } else {
                            Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()).widthIn(max = 760.dp).padding(bottom = 32.dp)) {
                                if (!three) panel(Modifier, true, null)
                                side(Modifier, three, false)
                            }
                        }
                    }
                }
            } else {
                val scrollState = rememberScrollState()
                NoStretch {
                    Column(
                        Modifier
                            .fillMaxSize()
                            .verticalScroll(scrollState)
                            .edgeSwipeAction(enabled = !sheetStyle, direction = EdgeSwipeDirection.Down, canTrigger = { scrollState.value == 0 }, onTrigger = onDismiss)
                            .navigationBarsPadding()
                            .padding(bottom = 32.dp),
                    ) {
                        Column(Modifier.fillMaxWidth().background(colors.background).statusBarsPadding().padding(bottom = 22.dp)) {
                            if (sheetStyle) {
                                Box(Modifier.align(Alignment.CenterHorizontally).padding(top = 6.dp).size(36.dp, 5.dp).background(colors.ink.copy(alpha = 0.5f), RoundedCornerShape(3.dp)))
                            }
                            topBar(false, Modifier.padding(start = 8.dp, end = 12.dp, top = 10.dp, bottom = 6.dp))
                            stage(Modifier.padding(horizontal = 20.dp))
                        }
                        Box(Modifier.holdBelow(scrollState)) { panel(Modifier.padding(start = 20.dp, end = 20.dp, top = 10.dp), false) { subtitlePageOpen = true } }
                        side(Modifier.graphicsLayer {}.padding(horizontal = 20.dp), false, true)
                    }
                }
            }
        }
        // 放在播放页外面：在这一页里滑动，不要触发播放页的「下拉收起」。
        SubtitlePage(
            visible = subtitlePageOpen && maxWidth < WideLayoutBreakpoint,
            source = source,
            topic = topic,
            stage = SubtitleStage(name.text, episode.channelTitle, episode.thumbUrl, colors, replay = true, onTogglePlayback = player::toggle, scrubber = scrubber),
            isPlaying = playback.playing,
            isLoading = playback.loading,
            onDismiss = { subtitlePageOpen = false },
        )
    }
}

/** 这一集的时间轴：和回听的一样，只是没有歌；时间写的是第几分钟。[full]：有地方，整集都列出来。 */
@Composable
private fun Timeline(chapters: List<Chapter>, parts: ProgramChapters, translate: Translate, at: Long, episodeId: String, full: Boolean, player: PodcastPlayer) {
    val copy = podcastStrings()
    val palette = radikoPalette()
    var all by remember(episodeId) { mutableStateOf(false) }
    var opened by remember(episodeId) { mutableStateOf<String?>(null) }
    val short = chapters.size <= PARTS_SHOWN + 1
    val whole = full || all || short
    val now = chapters.indexOfFirst { at >= it.start && at < it.end }
    val from = if (whole) 0 else (now - PARTS_BEFORE).coerceAtMost(chapters.size - PARTS_SHOWN).coerceAtLeast(0)
    val shown = if (whole) chapters else chapters.subList(from, from + PARTS_SHOWN)
    Column(Modifier.fillMaxWidth().padding(top = 22.dp)) {
        SectionHead(copy.timeline) {
            Text(copy.parts(chapters.size), style = playerTextStyle(12), color = palette.ink2, modifier = Modifier.padding(end = 10.dp))
            TranslateButton(translate, TranslateKind.Timeline)
        }
        MotionColumn(shown.map { chapter ->
            key(chapter.id) {
                MotionRow(chapter.id) {
                    val active = at >= chapter.start && at < chapter.end
                    PartRow(
                        chapter = chapter,
                        parts = parts,
                        progress = if (active) (at - chapter.start).toFloat() / (chapter.end - chapter.start) else null,
                        open = opened == chapter.id,
                        onToggle = { opened = if (opened == chapter.id) null else chapter.id },
                        onPlay = {
                            player.seek(chapter.start / 1000.0)
                            if (!player.state.value.busy) player.toggle()
                        },
                    )
                }
            }
        })
        if (!full && !short) TextLink(if (all) copy.fewerParts else copy.allParts(chapters.size), trailing = PlayerIcons.ChevronRight.takeIf { !all }, size = 13, height = 44.dp, color = palette.ink2) { all = !all }
    }
}

@Composable
private fun PartRow(chapter: Chapter, parts: ProgramChapters, progress: Float?, open: Boolean, onToggle: () -> Unit, onPlay: () -> Unit) {
    val copy = podcastStrings()
    val strings = appStrings()
    val tcopy = translateStrings()
    val palette = radikoPalette()
    val app = LocalAppActions.current
    val haptic = rememberTouchHaptic()
    var original by remember { mutableStateOf(false) }
    val text = parts.text(chapter)
    val translated = text != null && !original
    val title = chapterTitle(strings, chapter, text.takeIf { translated })
    val summary = if (translated) text?.summary.orEmpty() else chapter.summary
    val active = progress != null
    val time = elapsed(chapter.start / 1000.0)
    val heard by animateFloatAsState(progress ?: 0f, tween(durationMillis = 600, easing = LinearEasing), label = "part_progress")
    RailRow(
        metrics = PartMetrics,
        timeTop = 13.dp,
        dashed = false,
        dot = if (active) RailDot(size = 11.dp, top = 17.dp, fill = palette.accent) else RailDot(size = 5.dp, top = 20.dp, fill = palette.ink2),
        progress = if (active) RailProgress(palette.accent, top = 22.dp) { heard } else null,
        time = { Text(time, style = playerTextStyle(12, if (active) FontWeight.SemiBold else FontWeight.Normal), color = if (active) palette.accent else palette.ink2) },
    ) {
        Row(Modifier.fillMaxWidth().padding(vertical = 11.dp), verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f).animateContentSize(tween(300, easing = RadikoMotion.EaseSlide))) {
                Column(Modifier.fillMaxWidth().quietClick(enabled = summary.isNotEmpty(), onClick = onToggle)) {
                    Text(title, style = playerTextStyle(15, FontWeight.SemiBold), color = palette.ink, modifier = Modifier.fadeInOnChange(translated))
                    if (open && summary.isNotEmpty()) Text(summary, style = playerTextStyle(13, lineHeight = 1.65f), color = palette.ink2, modifier = Modifier.padding(top = 3.dp).fadeInOnChange(translated))
                }
                Row(Modifier.fillMaxWidth().padding(top = 3.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    val who = "${chapterWho(strings, chapter)} · ${strings.duration(((chapter.end - chapter.start) / 60_000.0).roundToInt().coerceAtLeast(1))}"
                    Text(who, style = playerTextStyle(12), color = palette.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).then(chapter.guest?.let { guest -> Modifier.quietClick { app.openPerson(guest, null) } } ?: Modifier))
                    when {
                        !open -> Unit
                        text != null -> SwapLink(if (original) tcopy.translated else tcopy.original) { original = !original }
                        parts.waiting(chapter) -> Text(tcopy.translating, style = playerTextStyle(12), color = palette.ink2)
                        parts.translate.provider != null && parts.translate.needed -> SwapLink(tcopy.translate) { parts.ask(chapter) }
                    }
                }
            }
            PlayCircle(copy.playFrom(time), {
                haptic()
                onPlay()
            }, Modifier.offset(y = (-3).dp))
        }
    }
}

/** 听完接着放：同一个播客里更新的一集。右边的字是开关。 */
@Composable
private fun EpisodeUpNext(episode: Episode, names: EpisodeNames, autoNext: Boolean, heard: Float, player: PodcastPlayer) {
    val copy = podcastStrings()
    val strings = appStrings()
    val palette = radikoPalette()
    val haptic = rememberTouchHaptic()
    val name = names.of(episode)
    WantTexts(names.translate, names.translate.auto(TranslateKind.Episode), TextFormat.Text, episode.channelTitle, listOfNotNull(names.source(episode)))
    val shown by animateFloatAsState(if (autoNext) 1f else 0.55f, RadikoMotion.fade(), label = "up_next_idle")
    fun go() {
        haptic()
        player.step(1)
    }
    Column(Modifier.fillMaxWidth().padding(top = 22.dp).wantHeadline(episode)) {
        SectionHead(copy.upNext) {
            TextLink(if (autoNext) copy.autoNext else copy.stopAfter, size = 13, height = 24.dp, color = palette.ink2) {
                haptic()
                RadikoAppGraph.podcastLibrary.setAutoNext(!autoNext)
            }
        }
        Row(Modifier.fillMaxWidth().graphicsLayer { alpha = shown }.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.weight(1f).quietClick(onClick = ::go), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PodcastCover(episode.thumbUrl, 56.dp)
                Column(Modifier.weight(1f)) {
                    Text(name.text, style = playerTextStyle(15, FontWeight.SemiBold, 1.4f), color = palette.ink, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.fadeInOnChange(name.japanese))
                    Text("${strings.dayLabelOf(episode.day)} · ${copy.minutes(wholeMinutes(episode.durationSec))}", style = playerTextStyle(12, lineHeight = 1.5f), color = palette.ink2)
                    LengthLine(episode.durationSec, heard, Modifier.padding(top = 8.dp))
                }
            }
            CircleActionButton(PlayerIcons.Play, copy.play(name.text), iconSize = 14.dp, onClick = ::go)
        }
    }
}

@Composable
private fun AboutEpisode(episode: Episode, title: String, translate: Translate, program: LinkedProgram?) {
    val copy = podcastStrings()
    val strings = appStrings()
    val tcopy = translateStrings()
    val app = LocalAppActions.current
    val lines = rememberEpisodeLines(episode)
    SlideSwap(lines.takeIf { it.isNotEmpty() || program != null }) { about ->
        Column(Modifier.fillMaxWidth().padding(top = 22.dp)) {
            SectionHead(copy.about) { if (about.isNotEmpty()) TranslateButton(translate, TranslateKind.About) }
            if (about.isNotEmpty()) Excerpt(translate, TranslateKind.About, episode.channelTitle, about, Modifier.padding(top = 14.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                if (about.sumOf { it.length } > 60) {
                    TextLink(tcopy.readFull) {
                        app.openReader(ReaderText(TranslateKind.About, title, "${episode.channelTitle} · ${strings.dayLabelOf(episode.day)}", about, programLinks(null, tcopy.officialSite, tcopy.contact, episode.description)))
                    }
                } else {
                    Box(Modifier)
                }
                program?.let { TextLink(tcopy.programHome, Modifier.appear(), trailing = PlayerIcons.ChevronRight) { app.openProgram(it.ref.toDetailTarget()) } }
            }
        }
    }
}
