package com.radiko.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.radiko.i18n.AppStrings
import com.radiko.i18n.appStrings
import com.radiko.program.broadcastDayKey
import com.radiko.program.parseTokyoCompactTimestamp
import com.radiko.program.programAt
import com.radiko.program.progressAt
import com.radiko.program.tokyoCompactTimestamp
import com.radiko.station.ALL_AREAS_ID
import com.radiko.station.OnAirSong
import com.radiko.station.ProgramEntry
import com.radiko.station.Station
import com.radiko.station.StationCatalog
import com.radiko.ui.theme.radikoPalette
import com.radiko.ui.viewmodel.NowPlayingState
import com.radiko.ui.viewmodel.PlayerState
import kotlinx.datetime.Instant
import kotlin.time.Duration.Companion.seconds

/** 宽屏（桌面）布局的分界：≥980dp 时舞台变成左边的卡片，日志和地区放到右边。 */
internal val WideLayoutBreakpoint = 980.dp

/** 宽屏里再宽到这个程度，「可收听地区」单独成一列；不够宽时放到日志下面。 */
private val ThreeColumnBreakpoint = 1200.dp

/**
 * 播放页（这一步只做直播状态）。自上而下：顶栏、封面、文字、进度条、按钮、最近一首歌（舞台上），
 * 然后是关于本节目、播出日志、可收听地区（页面底色上）。
 *
 * @param followPageColor 「跟随页面底色」：直播时舞台用页面底色。只影响直播，回听始终是韓紅花舞台。目前还没有对应的设置项。
 * @param replayActions 回听入口的操作，第 4 步接上；[REPLAY_UI_ENABLED] 关着时不管传不传，入口都置灰。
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
) {
    AnimatedVisibility(
        visible = isVisible,
        enter = slideInVertically(initialOffsetY = { it }),
        exit = slideOutVertically(targetOffsetY = { it }),
    ) {
        val strings = appStrings()
        val palette = radikoPalette()
        val now = rememberNow(5_000L)
        val station = playerState.currentStation
        val weekly = nowPlayingState.weeklyPrograms.takeIf { nowPlayingState.stationId == station?.id }.orEmpty()
        val songs = nowPlayingState.onAirSongs.takeIf { nowPlayingState.stationId == station?.id }.orEmpty()
        val sortedWeekly = remember(weekly) { weekly.sortedBy { it.startAt } }
        val program = sortedWeekly.programAt(now) ?: playerState.currentProgram
        // 第 4 步：回听状态（节目、位置）来自 PlayerViewModel；现在只有直播。
        val replay = false
        val actions = replayActions.activeReplayActions()
        val colors = palette.heroColors(replay = replay, followPageColor = followPageColor)
        val hero = liveHeroModel(program, songs, now, strings)
        val logEntries = remember(sortedWeekly, songs, now) { broadcastLogPrograms(sortedWeekly, songs, now) }
        val todayKey = broadcastDayKey(now)
        val todayCount = sortedWeekly.count { it.dayKey == todayKey }
        val subtitle = stationSubtitle(station, playerState.currentAreaId, playerState.playbackAreaId)

        val onSeek: ((Float) -> Unit)? = actions?.let { replayActions ->
            { fraction ->
                val start = program?.startAt?.let(::parseTokyoCompactTimestamp)
                val end = program?.endAt?.let(::parseTokyoCompactTimestamp)
                if (start == null || end == null || fraction >= hero.available - 0.002f) {
                    replayActions.backToLive()
                } else {
                    replayActions.seekTo(start + (end - start) * fraction.toDouble())
                }
            }
        }
        val onRewind: (() -> Unit)? = actions?.let { { it.skipBy((-15).seconds) } }
        // 直播时已经在最新的位置，前进 30 秒一律置灰。
        val onForward: (() -> Unit)? = null
        val onPlaySong: ((OnAirSong) -> Unit)? = actions?.let { replayActions ->
            { song -> song.startInstant?.let(replayActions.seekTo) }
        }
        val onBackToLive = actions?.backToLive
        val scrollState = rememberScrollState()

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(palette.page),
        ) {
            val wide = maxWidth >= WideLayoutBreakpoint
            val threeColumns = maxWidth >= ThreeColumnBreakpoint
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(scrollState)
                    .edgeSwipeAction(
                        enabled = isVisible,
                        direction = EdgeSwipeDirection.Down,
                        canTrigger = { scrollState.value == 0 },
                        onTrigger = onDismiss,
                    )
                    .navigationBarsPadding()
                    .padding(bottom = 32.dp),
            ) {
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
                        modifier = modifier,
                    )
                }
                val log: @Composable (Modifier) -> Unit = { modifier ->
                    BroadcastLog(
                        entries = logEntries,
                        now = now,
                        isLoading = nowPlayingState.isLoadingSchedule,
                        todayProgramCount = todayCount,
                        onOpenSchedule = onOpenSchedule,
                        onPlaySong = onPlaySong,
                        wide = wide,
                        modifier = modifier,
                    )
                }
                val areas: @Composable (Modifier) -> Unit = { modifier ->
                    station?.let {
                        ServiceAreaSection(
                            station = it,
                            browsingAreaId = playerState.currentAreaId,
                            playbackAreaId = playerState.playbackAreaId,
                            onSelectArea = onSelectArea,
                            wide = wide,
                            modifier = modifier,
                        )
                    }
                }

                if (wide) {
                    PlayerTopBar(
                        station = station,
                        subtitle = subtitle,
                        colors = palette.heroColors(replay = false, followPageColor = true),
                        replay = replay,
                        onDismiss = onDismiss,
                        onBackToLive = onBackToLive,
                        wide = true,
                        modifier = Modifier
                            .statusBarsPadding()
                            .padding(start = 16.dp, end = 24.dp, top = 12.dp, bottom = 12.dp),
                    )
                    HorizontalDivider(thickness = 1.dp, color = palette.line)
                    Row(
                        modifier = Modifier
                            .align(Alignment.CenterHorizontally)
                            .widthIn(max = 1240.dp)
                            .fillMaxWidth()
                            .padding(24.dp),
                        horizontalArrangement = Arrangement.spacedBy(28.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        val cardShape = RoundedCornerShape(20.dp)
                        heroBody(
                            Modifier
                                .width(if (threeColumns) 400.dp else 360.dp)
                                .background(colors.background, cardShape)
                                .border(1.dp, colors.border, cardShape)
                                .padding(20.dp),
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            AboutProgram(program = program, wide = true)
                            HorizontalDivider(thickness = 1.dp, color = palette.line, modifier = Modifier.padding(top = 16.dp))
                            log(Modifier.padding(top = 18.dp))
                            if (!threeColumns) {
                                HorizontalDivider(thickness = 1.dp, color = palette.line, modifier = Modifier.padding(top = 20.dp))
                                areas(Modifier.padding(top = 22.dp).widthIn(max = 420.dp))
                            }
                        }
                        if (threeColumns) {
                            areas(Modifier.width(300.dp))
                        }
                    }
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(colors.background)
                            .statusBarsPadding()
                            .padding(bottom = 22.dp),
                    ) {
                        PlayerTopBar(
                            station = station,
                            subtitle = subtitle,
                            colors = colors,
                            replay = replay,
                            onDismiss = onDismiss,
                            onBackToLive = onBackToLive,
                            modifier = Modifier.padding(start = 8.dp, end = 20.dp, top = 10.dp, bottom = 6.dp),
                        )
                        heroBody(Modifier.padding(horizontal = 20.dp))
                    }
                    AboutProgram(program = program, modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 22.dp))
                    HorizontalDivider(
                        thickness = 1.dp,
                        color = palette.line,
                        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 14.dp),
                    )
                    log(Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp))
                    if (station != null) {
                        HorizontalDivider(
                            thickness = 1.dp,
                            color = palette.line,
                            modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp),
                        )
                        areas(Modifier.padding(start = 20.dp, end = 20.dp, top = 22.dp))
                    }
                }
            }
        }
    }
}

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
