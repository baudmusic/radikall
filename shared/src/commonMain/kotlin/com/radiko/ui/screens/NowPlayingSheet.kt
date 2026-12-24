package com.radiko.ui.screens

import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import com.radiko.subtitles.isReady
import com.radiko.subtitles.subtitlesSupported
import com.radiko.subtitles.supportsLiveSubtitles
import com.radiko.ui.viewmodel.RadikoAppGraph
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.radiko.content.ChapterKind
import com.radiko.i18n.AppStrings
import com.radiko.discover.plays
import com.radiko.podcast.Episode
import com.radiko.i18n.appStrings
import com.radiko.program.ProgramStatus
import com.radiko.program.broadcastDayKey
import com.radiko.program.parseTokyoCompactTimestamp
import com.radiko.program.programAt
import com.radiko.program.progressAt
import com.radiko.program.statusAt
import com.radiko.program.tokyoCompactTimestamp
import com.radiko.station.ALL_AREAS_ID
import com.radiko.station.OnAirSong
import com.radiko.station.ProgramEntry
import com.radiko.station.Station
import com.radiko.station.StationCatalog
import com.radiko.ui.components.LocalWindowChrome
import com.radiko.ui.theme.radikoPalette
import com.radiko.ui.viewmodel.NowPlayingState
import com.radiko.ui.viewmodel.PlaybackMode
import com.radiko.ui.viewmodel.PlayerState
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.datetime.Instant
import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.rememberUpdatedState
import kotlinx.coroutines.delay

/** 宽屏（桌面）布局的分界：≥980dp 时舞台变成左边的卡片，日志和地区放到右边。 */
internal val WideLayoutBreakpoint = 980.dp

/** 宽屏里再宽到这个程度，「可收听地区」单独成一列；不够宽时放到日志下面。 */
internal val ThreeColumnBreakpoint = 1200.dp

/**
 * 宽屏三栏时，正文区（顶栏以下，含上下内边距 20 + 16）至少这么高就改用方案 C：
 * 三栏在矮窗口里三栏差不多高，最合适；窗口高到舞台卡片下面空出一大截，就换成
 * 「左：卡片 + 简介，右：日志 + 地区」。和 Web 的 TALL_LAYOUT_MIN_HEIGHT 一致。
 */
private val TallLayoutMinHeight = (740 + 36).dp

/**
 * 播放页。自上而下：顶栏、封面、文字、进度条、按钮、最近一首歌（舞台上），
 * 然后是关于本节目、播出日志、可收听地区（页面底色上）。
 *
 * 颜色就是模式：直播是蓝色舞台；回听（[PlayerState.mode] 是 [PlaybackMode.Timefree]）是韓紅花舞台，
 * 顶栏右边换成「● 回到直播」，舞台上显示回听的那一档和回听位置。
 *
 * @param followPageColor 「跟随页面底色」：直播时舞台用页面底色。只影响直播，回听始终是韓紅花舞台。目前还没有对应的设置项。
 * @param replayActions 回听入口的操作；[REPLAY_UI_ENABLED] 关着时不管传不传，入口都置灰。
 * @param onRequestProgramSongs 要显示某一档已经播完的节目的歌时调用（回听几天前的节目、日志里往前的那几档）。
 */
@Composable
fun NowPlayingSheet(
    isVisible: Boolean,
    playerState: PlayerState,
    nowPlayingState: NowPlayingState,
    onDismiss: () -> Unit,
    onTogglePlayback: () -> Unit,
    onOpenSchedule: () -> Unit,
    /** 点了「可收听地区」里的某个地区。 */
    onSelectArea: (String) -> Unit,
    followPageColor: Boolean = false,
    replayActions: ReplayActions? = null,
    onRequestProgramSongs: (ProgramEntry) -> Unit = {},
    /** 往下拖的位移，主页用它决定退回来多少；不传就自己记。 */
    dragState: SheetDragState? = null,
    /** 每加 1，播放页回到最顶上（从节目表点了回听的节目：节目表还盖着时就先回去）。 */
    scrollToTopRequest: Int = 0,
    /** 新版导览：播放页第一次打开时（手机）推上来以后整页轻轻下沉 16dp 再弹回去，提示可以下拉收起。 */
    dipPending: Boolean = false,
    onDipShown: () -> Unit = {},
    /** 在听播客：这一页换成播客的（[PodcastPage]）。 */
    podcast: Episode? = null,
) {
    val drag = dragState ?: remember { SheetDragState() }
    LaunchedEffect(isVisible) {
        if (isVisible) drag.offset = 0f
    }
    // 直播字幕只在播放页开着时转写。
    val subtitleController = remember { RadikoAppGraph.subtitleController }
    DisposableEffect(isVisible, podcast == null) {
        subtitleController.setPlayerPageOpen(isVisible && podcast == null)
        onDispose { subtitleController.setPlayerPageOpen(false) }
    }
    // 手机上推上来 0.46 秒、收起 0.38 秒（canvas「手机端动效」第 5 条）；桌面照旧。
    AnimatedVisibility(
        visible = isVisible,
        enter = if (touchMotion) slideInVertically(RadikoMotion.sheetOpen()) { it } else slideInVertically(initialOffsetY = { it }),
        exit = if (touchMotion) slideOutVertically(RadikoMotion.sheetClose()) { it } else slideOutVertically(targetOffsetY = { it }),
    ) {
        if (podcast != null) {
            PodcastPage(podcast, drag, onDismiss)
            return@AnimatedVisibility
        }
        val strings = appStrings()
        val palette = radikoPalette()
        val now = rememberNow(5_000L)
        val station = playerState.currentStation
        val weekly = nowPlayingState.weeklyPrograms.takeIf { nowPlayingState.stationId == station?.id }.orEmpty()
        val songs = nowPlayingState.allSongs.takeIf { nowPlayingState.stationId == station?.id }.orEmpty()
        val sortedWeekly = remember(weekly) { weekly.sortedBy { it.startAt } }
        val timefree = playerState.mode as? PlaybackMode.Timefree
        val replay = timefree != null
        // 连着听一个话题：进度条是一段一档，下面是「留在这一档」和接下来的几档，没有简介、时间轴和歌。
        val chainPlayer = remember { RadikoAppGraph.chainPlayer }
        val activeChain by chainPlayer.chain.collectAsState()
        val chain = activeChain?.takeIf { it.talk.plays(timefree?.program) }
        val chained = chain != null
        val liveProgram = sortedWeekly.programAt(now) ?: playerState.currentProgram.takeIf { !replay }
        // 舞台上的那一档：回听时是回听的节目，否则是正在播的。
        // 从搜索、「我的」进来的回听只带着节目名和时间：节目表里有同一档时用节目表的（有简介、网站）。
        val replayProgram = timefree?.program?.let { thin -> sortedWeekly.firstOrNull { it.startAt == thin.startAt } ?: thin }
        val program = replayProgram ?: liveProgram
        val aboutPending = timefree != null && replayProgram === timefree.program && (nowPlayingState.isLoadingSchedule || weekly.isEmpty())
        val replayOnAir = timefree != null && timefree.program.statusAt(now) == ProgramStatus.OnAir
        // 不经 radiko 的台没有回听：入口照画，点了没反应。
        val actions = replayActions.activeReplayActions()?.takeIf { station?.liveUrl == null }
        val colors = palette.heroColors(replay = replay, followPageColor = followPageColor).animated()
        // 回听已经播完的节目：官方章节（谈话、嘉宾、栏目），日志升级成时间轴，进度条按它分段。
        val position by rememberUpdatedState(timefree?.position?.toEpochMilliseconds())
        val content = rememberProgramChapters(timefree?.program?.takeIf { !replayOnAir && !chained }) { position }
        val breaks = remember(content.chapters, timefree?.program?.startAt) { timefree?.program?.let { chapterBreaks(it, content.chapters) }.orEmpty() }
        val hero = if (chain != null && timefree != null) {
            replayHeroModel(timefree.program, emptyList(), timefree.position, now, strings).copy(meta = chainMeta(chain), recentSong = null)
        } else if (timefree != null) {
            replayHeroModel(timefree.program, songs, timefree.position, now, strings).copy(breaks = breaks)
        } else {
            liveHeroModel(program, songs, now, strings)
        }
        // 桌面宽屏里日志占满中间一栏，量到的高度越高往后列得越多（见 logFollowingCount）；手机上是 0，照旧两档。
        var fillLogHeight by remember { mutableStateOf(0.dp) }
        val logFollowing = logFollowingCount(fillLogHeight)
        val logEntries = remember(sortedWeekly, songs, now, timefree?.program?.startAt, logFollowing) {
            broadcastLogPrograms(sortedWeekly, songs, now, after = logFollowing, replayingStartAt = timefree?.program?.startAt)
        }
        // 几天前的节目不在「最近的歌」里：回听的那一档和日志里已经播完的几档，按时段去取。
        LaunchedEffect(logEntries.map { it.program.startAt }, timefree?.program?.startAt, chained) {
            if (chained) return@LaunchedEffect
            timefree?.program?.let(onRequestProgramSongs)
            logEntries.filter { it.status == ProgramStatus.Replayable || it.status == ProgramStatus.NotReplayable }
                .forEach { onRequestProgramSongs(it.program) }
        }
        val todayKey = broadcastDayKey(now)
        // 每档节目算播出日要换算两次东京时间：节目表或日期变了才重算，不在每次重组时算一遍。
        val todayCount = remember(sortedWeekly, todayKey) { sortedWeekly.count { it.dayKey == todayKey } }
        val subtitle = if (replay) strings.replayLabel else stationSubtitle(station, playerState.currentAreaId, playerState.playbackAreaId)

        val start = program?.startAt?.let(::parseTokyoCompactTimestamp)
        val end = program?.endAt?.let(::parseTokyoCompactTimestamp)
        fun instantAt(fraction: Float): Instant? =
            if (start == null || end == null) null else start + (end - start) * fraction.toDouble()

        val onSeek: ((Float) -> Unit)? = actions?.takeIf { program != null }?.let { replayActions ->
            { fraction ->
                val target = instantAt(fraction)
                // 拖到最右边（直播点）就是回到直播；直播时松在原处什么都不做。
                val atLiveEdge = (!replay || replayOnAir) && fraction >= hero.available - 0.005f
                when {
                    target == null -> Unit
                    atLiveEdge -> if (replay) replayActions.backToLive()
                    else -> replayActions.seekTo(target)
                }
            }
        }
        val describe: ((Float) -> ScrubBubble)? = onSeek?.let {
            { fraction ->
                val at = instantAt(fraction) ?: now
                val chapter = content.chapterAt(at.toEpochMilliseconds())?.takeIf { it.kind != ChapterKind.Music }
                val song = program?.let { songAt(songsIn(it, songs, now), at) }
                val behind = if (!replay || replayOnAir) ((now - at).inWholeMinutes).coerceAtLeast(0) else null
                ScrubBubble(
                    time = calendarClockWithSeconds(at),
                    song = if (chapter != null) chapterTitle(strings, chapter, content.text(chapter)) else song?.let { "${it.title} · ${it.artist}" },
                    note = when {
                        behind == null -> hero.meta.substringBefore(" · ")
                        behind == 0L -> strings.liveLabel
                        else -> strings.behindLive(behind)
                    },
                )
            }
        }
        val onRewind: (() -> Unit)? = actions?.let { { if (chained) chainPlayer.skip((-15).seconds) else it.skipBy((-15).seconds) } }
        // 前进 30 秒只在回听时有意义（直播已经在最新的位置）。
        val onForward: (() -> Unit)? = actions?.takeIf { replay }?.let { { if (chained) chainPlayer.skip(30.seconds) else it.skipBy(30.seconds) } }
        val onPlaySong: ((ProgramEntry, OnAirSong) -> Unit)? = actions?.let { replayActions ->
            { songProgram, song -> song.startInstant?.let { replayActions.playFrom(songProgram, it) } }
        }
        // 日志里已经播完的节目：从这一档开头回听，马上播。
        val onPlayProgram: ((ProgramEntry) -> Unit)? = actions?.let { replayActions ->
            { logProgram -> parseTokyoCompactTimestamp(logProgram.startAt)?.let { replayActions.playFrom(logProgram, it) } }
        }
        val onBackToLive = actions?.backToLive
        val subtitleRepository = remember { RadikoAppGraph.subtitleSettings }
        val subtitleSettings by subtitleRepository.state.collectAsState()
        val liveSubtitles by subtitleController.live.collectAsState()
        // 从某一档的某个时刻开始回听：时间轴里的一段谈话。
        val onPlayAt: ((ProgramEntry, Instant) -> Unit)? = actions?.let { replayActions -> { logProgram, at -> replayActions.playFrom(logProgram, at) } }
        // 回听：打开了字幕就有。直播：先是一行「打开字幕」，点了才变成字幕。
        val canSubtitle = subtitlesSupported && station?.supportsLiveSubtitles == true
        val subtitlesOn = canSubtitle && if (replay) subtitleSettings.enabled else subtitleSettings.isReady && liveSubtitles
        val programSongs = remember(program?.startAt, songs) {
            program?.let { songsIn(it, songs) }.orEmpty().mapNotNull { song -> song.startInstant?.let { SongAt(song, it.toEpochMilliseconds()) } }
        }
        val songsLoading = !chained && if (replay && !replayOnAir) program?.startAt !in nowPlayingState.programSongs || program?.startAt in nowPlayingState.loadingSongs else nowPlayingState.isLoadingSongs
        val latestActions by rememberUpdatedState(actions)
        val subtitleSource = if (!subtitlesOn) null else remember(program?.startAt, replay, programSongs, content.chapters, songsLoading, start, end) {
            SubtitleSource(
                snapshot = subtitleController.snapshot,
                position = subtitleController::position,
                live = !replay,
                songs = if (programSongs.isNotEmpty()) SongList.Some else if (songsLoading) SongList.Loading else SongList.None,
                songFor = { music, at -> songOfMusic(programSongs, content.chapters, music, at) },
                heardAt = { song -> program?.heardAt(song.startCompact) },
                onSeek = if (!replay || start == null || end == null) null else { at ->
                    latestActions?.seekTo?.invoke(Instant.fromEpochMilliseconds(at).coerceIn(start, end - 10.seconds))
                },
                onClose = { if (replay) subtitleRepository.update { it.copy(enabled = false) } else subtitleController.setLive(false) },
                onRetryTranslation = subtitleController::retryTranslation,
                summary = subtitleController::diagnosticsSummary,
                report = subtitleController::diagnosticsReport,
            )
        }
        val topicChapter = timefree?.let { content.chapterAt(it.position.toEpochMilliseconds()) }?.takeIf { it.kind != ChapterKind.Music }
        val chainTexts = rememberTopicTexts(emptyList(), chain?.topic)
        val chainSaid = chain?.talk?.said?.let { chainTexts.said(it).first }
        val topic = if (chained) chainSaid?.let { SubtitleTopic("", it) } else topicChapter?.let { SubtitleTopic(chapterWho(strings, it), chapterTitle(strings, it, content.text(it)), it.guestImageUrl) }
        // 手机上放大的整页字幕；桌面上右边（中间）一栏切到「时间轴」还是「字幕」。
        var subtitlePageOpen by remember { mutableStateOf(false) }
        LaunchedEffect(subtitlesOn) { if (!subtitlesOn) subtitlePageOpen = false }
        var pickedTab by remember { mutableStateOf<Int?>(null) }
        val subtitlePrompt = canSubtitle && !replay && subtitleSettings.isReady && !liveSubtitles
        val laterPlayer = remember { RadikoAppGraph.laterPlayer }
        val upNext by laterPlayer.upNext.collectAsState()
        val libraryRepository = remember { RadikoAppGraph.libraryRepository }
        val library by libraryRepository.state.collectAsState()
        // 又听到了收藏的歌：记下是哪一期（歌曲卡里「在广播里听到过」）。
        val playingSong = hero.recentSong
        LaunchedEffect(playerState.isPlaying, playingSong?.startCompact, playingSong?.title, program?.startAt) {
            if (playerState.isPlaying && playingSong != null && program != null) libraryRepository.noteHeard(playingSong.ref.key, program.heardAt(playingSong.startCompact))
        }
        // 节目主页要的资料，等播放页推上来、安静下来以后先取好，点开就是齐的。
        LaunchedEffect(program?.stationId, program?.startAt, chained) {
            if (program == null || chained) return@LaunchedEffect
            delay(2_500L)
            runCatching {
                RadikoAppGraph.contentRepository.record(program.stationId, program.startAt)?.seasonId?.let { RadikoAppGraph.contentRepository.season(it) }
                RadikoAppGraph.peopleRepository.cast(program.stationId, program.startAt, program.performer.orEmpty())
            }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
        }
        val app = LocalAppActions.current
        // 直播时分享的是此刻，回听时是播到的那一刻；连同那时在放的歌、在聊的那一段。
        val onShare: (() -> Unit)? = program?.takeIf { actions != null }?.let { shared ->
            {
                val at = timefree?.position ?: now
                val chapter = content.chapterAt(at.toEpochMilliseconds())
                val song = hero.recentSong
                val about = when {
                    chain != null -> MomentAbout.Part(chainSaid ?: shared.title, chain.talk.performer.ifEmpty { shared.title }, null, Instant.fromEpochMilliseconds(chain.talk.parts[0].start))
                    chapter != null && chapter.kind != ChapterKind.Music ->
                        MomentAbout.Part(chapterTitle(strings, chapter, content.text(chapter)), chapterWho(strings, chapter), chapter.guestImageUrl, Instant.fromEpochMilliseconds(chapter.start))
                    song != null -> song.startInstant?.takeIf { chapter != null || at - it < SONG_LENGTH_MS.milliseconds }?.let { MomentAbout.Song(song.ref, it) }
                    else -> null
                }
                app.share(Moment(shared, at, about))
            }
        }
        val onOpenProgram: (() -> Unit)? = program?.let { { app.openProgram(it.toDetailTarget()) } }
        val scrollState = rememberScrollState()
        /** 播放页里的那一小块，出现、收起时高度滑过去。第三个参数：字幕放不放在这里；最后一个为 null 时不出现放大。 */
        val subtitles: @Composable (Modifier, Boolean, Boolean, (() -> Unit)?) -> Unit = { subtitlesModifier, wide, panel, onExpand ->
            // 收起的动画放完之前内容还在。
            var last by remember { mutableStateOf(subtitleSource) }
            if (subtitleSource != null) last = subtitleSource
            var lastNext by remember { mutableStateOf(upNext) }
            if (upNext != null) lastNext = upNext
            val slot = when {
                upNext != null -> SubtitleSlot.UpNext
                subtitleSource != null -> SubtitleSlot.Panel.takeIf { panel }
                subtitlePrompt -> SubtitleSlot.Prompt
                else -> null
            }
            SlideSwap(slot, Modifier.holdBelow(scrollState)) { kind ->
                when (kind) {
                    SubtitleSlot.Panel -> last?.let { SubtitlePanel(it, topic, playerState.isPlaying, playerState.isLoading, onExpand, subtitlesModifier, wide) }
                    SubtitleSlot.UpNext -> lastNext?.let { next ->
                        UpNextCard(next, library, onPlay = { laterPlayer.play(next.entry) }, onStay = laterPlayer::stay, onPutBack = next.putBack, modifier = subtitlesModifier.padding(bottom = 18.dp))
                    }
                    SubtitleSlot.Prompt -> LiveSubtitlePrompt(subtitlesModifier) { subtitleController.setLive(true) }
                }
            }
        }
        LaunchedEffect(scrollToTopRequest) {
            if (scrollToTopRequest > 0) scrollState.scrollTo(0)
        }
        // 节目表盖上来时播放页往左退 22%，关掉时跟着推回来（像 iOS 的返回），和节目表的滑动同一条曲线。
        val scheduleShift = animateFloatAsState(
            targetValue = if (nowPlayingState.isScheduleVisible) 1f else 0f,
            animationSpec = tween(durationMillis = 380, easing = RadikoMotion.EaseSlide),
            label = "schedule_parallax",
        )

        // 手机（触摸、窄屏）：播放页像 iOS 的卡片一样推上来，顶上让出状态栏和 10dp，露出退到后面的主页圆角顶边；
        // 页面滚到顶以后往下拉，播放页跟着手指走（rememberSheetDragConnection）。
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val sheetStyle = touchMotion && maxWidth < WideLayoutBreakpoint
            val dragConnection = rememberSheetDragConnection(drag, onDismiss)
            val dip = remember { Animatable(0f) }
            val currentOnDipShown by rememberUpdatedState(onDipShown)
            LaunchedEffect(sheetStyle, dipPending) {
                if (!sheetStyle || !dipPending) return@LaunchedEffect
                delay(520L)
                dip.animateTo(1f, tween(270, easing = RadikoMotion.EaseSlide))
                dip.animateTo(0f, tween(630, easing = RadikoMotion.EaseSlide))
                currentOnDipShown()
            }
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { translationX = -0.22f * size.width * scheduleShift.value }
                    .then(
                        if (sheetStyle) {
                            Modifier
                                .statusBarsPadding()
                                .padding(top = 10.dp)
                                .graphicsLayer { translationY = drag.offset + dip.value * 16.dp.toPx() }
                                .clip(RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp))
                                .nestedScroll(dragConnection)
                        } else {
                            Modifier
                        },
                    )
                    .background(palette.page)
                    // 点在空白的地方不要漏到底下的主页去（会点中那里的电台，直接换台）。
                    .pointerInput(Unit) {},
            ) {
                val wide = maxWidth >= WideLayoutBreakpoint
                val threeColumns = maxWidth >= ThreeColumnBreakpoint
                val columns = wideColumns(maxWidth, threeColumns)
                val heroBody: @Composable (Modifier) -> Unit = { modifier ->
                    HeroBody(
                        model = hero,
                        station = station,
                        colors = colors,
                        isPlaying = playerState.isPlaying,
                        isLoading = playerState.isLoading,
                        onTogglePlayback = onTogglePlayback,
                        onSeek = onSeek,
                        onRewind = onRewind,
                        onForward = onForward,
                        wide = wide,
                        replay = replay,
                        describe = describe,
                        showSong = !subtitlesOn,
                        program = program,
                        onOpenProgram = onOpenProgram,
                        scrubber = chain?.let { current -> { ChainBar(current, timefree?.position?.toEpochMilliseconds() ?: current.span.start, colors, chainPlayer::jump, it) } },
                        steps = chain?.let { current ->
                            TransportSteps(
                                onPrevious = { chainPlayer.jump(current.index - 1) }.takeIf { current.index > 0 },
                                onNext = { chainPlayer.jump(current.index + 1) }.takeIf { current.hasNext },
                            )
                        },
                        modifier = modifier,
                    )
                }
                val heading: ((HeroColors) -> @Composable (Modifier) -> Unit)? = chain?.let { current ->
                    { headingColors -> { ChainHeading(current, headingColors, onOpenTopic = { app.openTopic(current.topic, current.dayKey, current.areaId) }, it) } }
                }
                val about: @Composable (Modifier) -> Unit = { modifier ->
                    SlideSwap(if (chained) "stay" else "about", modifier) { kind ->
                        if (kind == "stay") ChainStay(chainPlayer::stay) else AboutProgram(program = program, pending = aboutPending)
                    }
                }
                // 桌面上开着字幕时，日志那一栏可以切到大字幕。窗口高时左边另有一小块字幕，这里先放时间轴；
                // 窗口矮（笔记本）时没有地方放那一小块，字幕只在这里，所以先放字幕。
                var tall by remember { mutableStateOf(false) }
                val tab = pickedTab ?: if (tall) 0 else 1
                val tabs: (@Composable () -> Unit)? = if (!wide || subtitleSource == null || chained) null else {
                    {
                        LogTabs(
                            labels = listOf(if (content.chapters != null && replay) strings.timelineTab else strings.broadcastLogTitle, strings.subtitlesTab),
                            selected = tab,
                            onSelect = { pickedTab = it },
                        )
                    }
                }
                val showWide = tabs != null && tab == 1
                // fillHeight：占满给它的高度、在里面滚动；columns：宽栏里排成对齐的几列（方案 C）。
                val log: @Composable (Modifier, Boolean, Boolean) -> Unit = { modifier, fillHeight, columns ->
                    if (chain != null) ChainQueue(
                        chain = chain,
                        onJump = chainPlayer::jump,
                        modifier = modifier.fadeInOnChange(chained).then(if (fillHeight) Modifier.verticalScroll(rememberScrollState()) else Modifier),
                    ) else if (showWide && subtitleSource != null && tabs != null) SubtitleWide(
                        source = subtitleSource,
                        isPlaying = playerState.isPlaying,
                        isLoading = playerState.isLoading,
                        compact = !tall,
                        head = tabs,
                        foot = { FullScheduleLink(todayCount, onOpenSchedule) },
                        modifier = modifier,
                    ) else BroadcastLog(
                        entries = logEntries,
                        now = now,
                        isLoading = nowPlayingState.isLoadingSchedule,
                        todayProgramCount = todayCount,
                        onOpenSchedule = onOpenSchedule,
                        onPlaySong = onPlaySong,
                        onPlayProgram = onPlayProgram,
                        onPlayAt = onPlayAt,
                        content = content.takeIf { replay && !replayOnAir },
                        position = timefree?.position?.toEpochMilliseconds(),
                        songsLoading = songsLoading && replay,
                        head = tabs,
                        wide = wide,
                        replayingStartAt = timefree?.program?.startAt,
                        activeSongStart = hero.recentSong?.startCompact?.takeIf { replay },
                        fillHeight = fillHeight,
                        columns = columns,
                        modifier = modifier.fadeInOnChange(chained),
                    )
                }
                // sideBySide：方案 C 里地图和说明、按钮左右排。
                val areas: @Composable (Modifier, Boolean) -> Unit = { modifier, sideBySide ->
                    station?.let {
                        ServiceAreaSection(
                            station = it,
                            browsingAreaId = playerState.currentAreaId,
                            playbackAreaId = playerState.playbackAreaId,
                            onSelectArea = onSelectArea,
                            wide = wide,
                            sideBySide = sideBySide,
                            modifier = modifier,
                        )
                    }
                }

                if (wide) {
                    // 桌面宽屏：整页正好填满窗口，不再整页滚动，各栏在自己里面滚动。
                    // 980–1199dp 两栏；更宽时窗口矮用三栏，窗口高（见 TallLayoutMinHeight）用方案 C。
                    val heroScroll = rememberScrollState()
                    val areasScroll = rememberScrollState()
                    val density = LocalDensity.current
                    // 窗口缩回手机宽度时，日志回到往后两档。
                    DisposableEffect(Unit) { onDispose { fillLogHeight = 0.dp } }
                    val cardShape = RoundedCornerShape(20.dp)
                    val heroCard: @Composable () -> Unit = {
                        heroBody(
                            Modifier
                                .background(colors.background, cardShape)
                                .border(1.dp, colors.border, cardShape)
                                .padding(20.dp),
                        )
                    }
                    val measureLog = Modifier.onSizeChanged { fillLogHeight = with(density) { it.height.toDp() } }
                    Column(modifier = Modifier.fillMaxSize().navigationBarsPadding()) {
                        PlayerTopBar(
                            station = station,
                            subtitle = subtitle,
                            colors = palette.heroColors(replay = false, followPageColor = true),
                            replay = replay,
                            onDismiss = onDismiss,
                            onBackToLive = onBackToLive,
                            onShare = onShare,
                            wide = true,
                            heading = heading?.invoke(palette.heroColors(replay = false, followPageColor = true)),
                            modifier = Modifier
                                .statusBarsPadding()
                                .height(72.dp)
                                .padding(start = 20.dp, end = if (LocalWindowChrome.current != null) 8.dp else 24.dp),
                        )
                        BoxWithConstraints(
                            modifier = Modifier
                                .weight(1f)
                                .align(Alignment.CenterHorizontally)
                                .widthIn(max = WideContentMaxWidth)
                                .fillMaxWidth(),
                        ) {
                            val tallLayout = threeColumns && maxHeight >= TallLayoutMinHeight
                            SideEffect { tall = tallLayout }
                            if (tallLayout) {
                                // 方案 C：左边舞台卡片 + 关于本节目，一起滚动；右边日志占满、排成对齐的几列，地区横排在最底下。
                                Row(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(start = 24.dp, end = 32.dp, top = 20.dp, bottom = 16.dp),
                                    horizontalArrangement = Arrangement.spacedBy(48.dp),
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .width(440.dp)
                                            .fillMaxHeight()
                                            .verticalScroll(heroScroll),
                                    ) {
                                        heroCard()
                                        subtitles(Modifier.padding(top = 14.dp), true, !showWide, if (chained) null else ({ pickedTab = 1 }))
                                        about(Modifier.padding(top = 24.dp, bottom = 8.dp))
                                    }
                                    Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                                        log(Modifier.weight(1f).then(measureLog), true, true)
                                        areas(Modifier.padding(top = 16.dp), true)
                                    }
                                }
                            } else {
                                // 三栏 / 两栏：舞台卡片和地区都按自然高度，不拉伸；放不下时在各自那栏里滚动。
                                Row(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(start = 24.dp, end = 24.dp, top = 24.dp),
                                    horizontalArrangement = Arrangement.spacedBy(columns.gap),
                                    verticalAlignment = Alignment.Top,
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .width(columns.hero)
                                            .fillMaxHeight()
                                            .verticalScroll(heroScroll)
                                            .padding(bottom = 24.dp),
                                    ) {
                                        heroCard()
                                        // 不够宽放三栏时，地区放到舞台卡片下面，中间一栏整个留给日志。
                                        if (!threeColumns) {
                                            areas(Modifier.padding(top = 28.dp), false)
                                        }
                                    }
                                    BoxWithConstraints(modifier = Modifier.weight(1f).fillMaxHeight()) {
                                        Column(modifier = Modifier.fillMaxSize()) {
                                            // 这里没有地方放那一小块：字幕只在下面的标签里。直播时「打开字幕」照旧放这里。
                                            subtitles(Modifier.padding(bottom = 18.dp), true, chained, null)
                                            about(Modifier)
                                            if (!chained) HorizontalDivider(thickness = 1.dp, color = palette.line, modifier = Modifier.padding(top = 16.dp))
                                            log(Modifier.padding(top = 18.dp, bottom = 8.dp).weight(1f).then(measureLog), true, false)
                                        }
                                    }
                                    if (threeColumns) {
                                        Column(
                                            modifier = Modifier
                                                .width(columns.areas)
                                                .fillMaxHeight()
                                                .verticalScroll(areasScroll)
                                                .padding(bottom = 24.dp),
                                        ) {
                                            areas(Modifier, false)
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else {
                    NoStretch {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(scrollState)
                                .edgeSwipeAction(
                                    // 手机上用跟手的下拉（外层的 nestedScroll）；桌面窄窗口用鼠标拖照旧。
                                    enabled = isVisible && !sheetStyle,
                                    direction = EdgeSwipeDirection.Down,
                                    canTrigger = { scrollState.value == 0 },
                                    onTrigger = onDismiss,
                                )
                                .navigationBarsPadding()
                                .padding(bottom = 32.dp),
                        ) {
                            // 三块各有自己的图层：上面的高度在动时，下面只是跟着挪，不用每一帧重画。
                            Column(
                                modifier = Modifier
                                    .holdBelow(scrollState)
                                    .fillMaxWidth()
                                    .background(colors.background)
                                    .statusBarsPadding()
                                    .padding(bottom = 22.dp),
                            ) {
                                if (sheetStyle) {
                                    // 顶上的小横条：提示可以往下拖。
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.CenterHorizontally)
                                            .padding(top = 6.dp)
                                            .size(width = 36.dp, height = 5.dp)
                                            .background(colors.ink.copy(alpha = 0.5f), RoundedCornerShape(3.dp)),
                                    )
                                }
                                PlayerTopBar(
                                    station = station,
                                    subtitle = subtitle,
                                    colors = colors,
                                    replay = replay,
                                    onDismiss = onDismiss,
                                    onBackToLive = onBackToLive,
                                    onShare = onShare,
                                    heading = heading?.invoke(colors),
                                    modifier = Modifier.padding(start = 8.dp, end = 20.dp, top = 10.dp, bottom = 6.dp),
                                )
                                heroBody(Modifier.padding(horizontal = 20.dp))
                            }
                            subtitles(Modifier.padding(start = 20.dp, end = 20.dp, top = 10.dp), false, true) { subtitlePageOpen = true }
                            about(Modifier.holdBelow(scrollState).graphicsLayer {}.padding(start = 20.dp, end = 20.dp, top = 22.dp))
                            if (!chained) HorizontalDivider(
                                thickness = 1.dp,
                                color = palette.line,
                                modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 14.dp),
                            )
                            log(Modifier.graphicsLayer {}.padding(start = 20.dp, end = 20.dp, top = 20.dp), false, false)
                            if (station != null && !chained) {
                                HorizontalDivider(
                                    thickness = 1.dp,
                                    color = palette.line,
                                    modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp),
                                )
                                areas(Modifier.graphicsLayer {}.padding(start = 20.dp, end = 20.dp, top = 22.dp), false)
                            }
                        }
                    }
                }
            }
            // 放在播放页外面：在这一页里滑动，不要触发播放页的「下拉收起」。
            SubtitlePage(
                visible = subtitlePageOpen && maxWidth < WideLayoutBreakpoint,
                source = subtitleSource,
                topic = topic,
                stage = SubtitleStage(
                    title = hero.title,
                    subtitle = listOfNotNull(station?.name, if (replay) hero.meta.substringBefore(" · ") + " " + strings.replayLabel else strings.liveLabel).joinToString(" · "),
                    imageUrl = hero.imageUrl,
                    colors = colors,
                    replay = replay,
                    onTogglePlayback = onTogglePlayback,
                    scrubber = {
                        if (chain != null) ChainBar(chain, timefree?.position?.toEpochMilliseconds() ?: chain.span.start, colors, chainPlayer::jump, it)
                        else HeroScrubber(hero, colors, onSeek, describe, it)
                    },
                ),
                isPlaying = playerState.isPlaying,
                isLoading = playerState.isLoading,
                onDismiss = { subtitlePageOpen = false },
            )
        }
    }
}

/** 播放页里字幕那个位置放什么：字幕，直播时的「打开字幕」，或者稍后听的下一档。 */
private enum class SubtitleSlot { Panel, Prompt, UpNext }

/** 顶栏「台名 · 地区」里的地区：正在浏览的地区在这个台的范围里就写它，否则写认证用的地区，再不行写覆盖范围。 */
@Composable
internal fun stationSubtitle(station: Station?, browsingAreaId: String, playbackAreaId: String?): String? {
    station ?: return null
    val strings = appStrings()
    val areaId = browsingAreaId.takeIf { it != ALL_AREAS_ID && it in station.areaIds }
        ?: playbackAreaId?.takeIf { it in station.areaIds }
    return if (areaId != null && !StationCatalog.isNationwide(station)) {
        strings.areaLabel(areaId)
    } else {
        strings.coverageLabel(StationCatalog.coverage(station))
    }
}

/** 直播状态下舞台上要显示的内容：meta 行、进度（已播放 = 已播出）、歌曲刻度、最近一首歌。 */
internal fun liveHeroModel(
    program: ProgramEntry?,
    songs: List<OnAirSong>,
    now: Instant,
    strings: AppStrings,
): HeroModel {
    val programSongs = program?.let { songsIn(it, songs, now) }.orEmpty()
    val progress = program?.progressAt(now) ?: 0f
    val nowClock = calendarClock(tokyoCompactTimestamp(now))
    val meta = buildList {
        add(strings.liveLabel)
        program?.let { add("${calendarClock(it.startAt)} – ${calendarClock(it.endAt)}") }
        program?.let { minutesUntil(it.endAt, now) }?.let { add(strings.timeLeft(it)) }
    }.joinToString(" · ")
    return HeroModel(
        key = "live:${program?.startAt}",
        meta = meta,
        title = program?.title?.takeIf { it.isNotBlank() } ?: strings.programTitleUnavailable,
        performer = program?.performer,
        imageUrl = program?.imageUrl,
        progress = progress,
        available = progress,
        ticks = program?.let { songTicks(it, programSongs) }.orEmpty(),
        startLabel = "$nowClock · ${strings.liveLabel}",
        endLabel = program?.let { calendarClock(it.endAt) }.orEmpty(),
        valueText = "$nowClock, ${strings.liveLabel}",
        recentSong = programSongs.lastOrNull(),
    )
}
