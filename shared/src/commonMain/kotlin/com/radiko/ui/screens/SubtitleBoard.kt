package com.radiko.ui.screens

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import com.radiko.platform.KeepScreenOn
import com.radiko.station.OnAirSong
import com.radiko.subtitles.SubtitleDisplay
import com.radiko.subtitles.SubtitleStrings
import com.radiko.subtitles.SubtitleTextSize
import com.radiko.subtitles.engine.Cue
import com.radiko.subtitles.engine.EngineStatus
import com.radiko.subtitles.engine.MusicSpan
import com.radiko.subtitles.engine.ProblemKind
import com.radiko.subtitles.engine.SubtitleSnapshot
import com.radiko.subtitles.engine.ZhState
import com.radiko.subtitles.subtitleStrings
import com.radiko.library.HeardAt
import com.radiko.ui.theme.radikoPalette
import com.radiko.ui.viewmodel.RadikoAppGraph
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow

/** 这一档的歌单：还在取、有、没有（谈话节目）。没有时方块占满，有时歌名那一行一直留着，歌名晚到也不会跳。 */
internal enum class SongList { Loading, Some, None }

/** 一首歌，和它登记的开始时刻（毫秒）。 */
internal data class SongAt(val song: OnAirSong, val startAt: Long)

/**
 * 字幕界面要用的东西，几种大小（播放页里、手机整页、桌面大字幕）都一样。
 * 回听和直播的字幕来自 SubtitleController；播客的只有官方逐字稿，也走这里。
 */
@Stable
internal class SubtitleSource(
    val snapshot: StateFlow<SubtitleSnapshot?>,
    val position: () -> Long?,
    val live: Boolean,
    val songs: SongList,
    /** 这段音乐是哪首歌（播出日志里的），不知道时为 null。 */
    val songFor: (MusicSpan, Long) -> SongAt?,
    /** 这首歌是在哪一档听到的：收藏、打开歌曲卡时记着。 */
    val heardAt: (OnAirSong) -> HeardAt? = { null },
    /** 跳到某一刻听；直播时为 null。 */
    val onSeek: ((Long) -> Unit)?,
    val onClose: () -> Unit,
    val onRetryTranslation: () -> Unit,
    val summary: suspend () -> List<String>,
    val report: suspend () -> String?,
    /** 桌面大字幕每句左边的时间。 */
    val clockOf: (Long) -> String = { com.radiko.subtitles.engine.clock(it) },
)

/** Inline：播放页里的一小块；Page：手机整页；Wide：桌面右栏；Column：窗口矮时桌面中间那一栏。 */
internal enum class BoardSize { Inline, Page, Wide, Column }

/** 歌快到时提前这么久换场，空心方块先从右边走来。 */
private const val MUSIC_AHEAD_MS = 1_800L

/** 一句说完这么久还没有下一句，就不再当它是「现在这一句」。 */
private const val STALE_MS = 15_000L

/** 每隔这么久看一次播放位置。 */
private const val TICK_MS = 200L

private enum class BoardMode { Talk, Music, Wait }

/** 播到这一刻该显示什么。只有它变了才重组，不跟着播放位置每 0.2 秒重组一次，把时间留给动画。 */
private data class BoardScene(
    val index: Int = -1,
    /** 还没轮到第一句（刚打开、前面是停顿）时，先把下一句放在位置上、淡着。 */
    val upcoming: Int = -1,
    val covered: Boolean = false,
    val musicStart: Long? = null,
    val song: SongAt? = null,
)

private fun sceneAt(snapshot: SubtitleSnapshot?, position: Long?, songFor: (MusicSpan, Long) -> SongAt?): BoardScene {
    if (snapshot == null || position == null) return BoardScene()
    val last = snapshot.indexAt(position)
    val index = if (last >= 0 && position - snapshot.cues[last].end > STALE_MS) -1 else last
    val lookup = snapshot.lookup(position)
    val span = if (lookup.cue != null) null else snapshot.musicAt(position, MUSIC_AHEAD_MS)
    return BoardScene(
        index = index,
        upcoming = if (index >= 0) index else if (last + 1 < snapshot.cues.size) last else -1,
        covered = lookup.covered,
        musicStart = span?.start,
        song = span?.let { songFor(it, position) },
    )
}

/** 大字显示什么：只看日文时是日文；否则有译文用译文，没有翻译服务、或者翻译出了问题时用日文顶上，不留空白。 */
private fun mainText(cue: Cue, current: Boolean, display: SubtitleDisplay, down: Boolean): LyricText = when {
    display == SubtitleDisplay.Ja -> LyricText(cue.ja, japanese = true)
    cue.zh != null -> LyricText(cue.zh, japanese = false)
    down || cue.zhState == ZhState.Failed || cue.zhState == ZhState.Off -> LyricText(cue.ja, japanese = true)
    else -> LyricText(if (current) "…" else " ", japanese = false)
}

private fun lyricMetrics(size: BoardSize, text: SubtitleTextSize): LyricMetrics {
    val scale = when (text) {
        SubtitleTextSize.Small -> 0.86f
        SubtitleTextSize.Medium -> 1f
        SubtitleTextSize.Large -> 1.18f
    }
    return when (size) {
        BoardSize.Inline -> LyricMetrics(21f * scale, 13f * scale, 18.dp, offset = 0.16f, fadeTop = 0.10f, fadeBottom = 0.88f, clamp = true)
        BoardSize.Page -> LyricMetrics(26f * scale, 14f * scale, 30.dp, offset = 0.28f, fadeTop = 0.12f, fadeBottom = 0.72f)
        BoardSize.Wide -> LyricMetrics(32f * scale, 16f * scale, 32.dp, offset = 0.34f, fadeTop = 0.12f, fadeBottom = 0.72f, times = true)
        BoardSize.Column -> LyricMetrics(22f * scale, 13f * scale, 20.dp, offset = 0.28f, fadeTop = 0.12f, fadeBottom = 0.72f)
    }
}

/** 直播的浅色模式：放歌时铺这个底色；回听和深色模式就用页面本来的底色。 */
internal val LiveMusicPage = Color(0xFFF8F6F8)

/**
 * 字幕本身：说话时像歌词一样往上走，放歌时换成五音谱和歌名，还没好时是标志的五个方块。三种内容叠在同一块地方换场。
 * [onMusic] 告诉外面现在是不是在放歌（整页字幕换底色用）。
 */
@Composable
internal fun SubtitleBoard(source: SubtitleSource, size: BoardSize, isPlaying: Boolean, isLoading: Boolean, modifier: Modifier = Modifier, onMusic: (Boolean) -> Unit = {}) {
    val copy = subtitleStrings()
    val palette = radikoPalette()
    val actions = LocalAppActions.current
    val settings by remember { RadikoAppGraph.subtitleSettings }.state.collectAsState()
    val snapshot by source.snapshot.collectAsState()
    val visible by remember { RadikoAppGraph.subtitleController }.visible.collectAsState()
    KeepScreenOn(enabled = isPlaying && visible && snapshot != null)

    val songFor by rememberUpdatedState(source.songFor)
    var scene by remember(source.snapshot) { mutableStateOf(sceneAt(snapshot, source.position(), songFor)) }
    LaunchedEffect(snapshot, source) {
        while (true) {
            scene = sceneAt(snapshot, source.position(), songFor)
            delay(TICK_MS)
        }
    }
    val cues = snapshot?.cues.orEmpty()
    val problem = snapshot?.problem(copy, settings.display)
    // 停着没播：字幕要播起来才准备，不要一直转着说「马上就来」。
    val idle = !isPlaying && !isLoading
    val mode = when {
        scene.musicStart != null -> BoardMode.Music
        // 处理过、但这里没人说话（片头的环境声）：空着，不要一直说「第一句马上就来」。
        scene.index >= 0 || scene.covered -> BoardMode.Talk
        else -> BoardMode.Wait
    }
    val currentOnMusic by rememberUpdatedState(onMusic)
    LaunchedEffect(mode == BoardMode.Music) { currentOnMusic(mode == BoardMode.Music) }

    Box(modifier = modifier) {
        val addKey = snapshot?.translating == false && settings.display != SubtitleDisplay.Ja && problem == null && mode == BoardMode.Talk
        val note = problem?.takeIf { mode != BoardMode.Wait }
        // 放歌：话先淡出，方块再从右边走进来；歌停了，方块淡掉，话再出来。两边不叠在一起。
        val talking = mode == BoardMode.Talk
        val talkAlpha by animateFloatAsState(
            if (talking) 1f else 0f,
            if (talking) tween(500, delayMillis = 550, easing = RadikoMotion.Ease) else tween(260, easing = RadikoMotion.Ease),
            label = "talk_alpha",
        )
        val talkShift by animateFloatAsState(
            if (talking) 0f else 1f,
            if (talking) tween(620, delayMillis = 550, easing = RadikoMotion.EaseSlide) else tween(260, easing = RadikoMotion.EaseSlide),
            label = "talk_shift",
        )
        if (cues.isNotEmpty()) {
            val down = snapshot?.let { !it.translating || it.translateProblem != null } == true
            LyricFlow(
                cues = cues,
                currentIndex = scene.upcoming,
                mainText = { cue, current -> mainText(cue, current, settings.display, down) },
                showJapanese = settings.display == SubtitleDisplay.Both,
                metrics = remember(size, settings.textSize) { lyricMetrics(size, settings.textSize) },
                scrollable = size != BoardSize.Inline && talking,
                clockOf = source.clockOf,
                onSeek = source.onSeek?.let { seek -> { cue -> seek(cue.start) } },
                backLabel = copy.backToNow,
                modifier = Modifier
                    .fillMaxSize()
                    // 下面有一行小字（填 key、翻译出了问题）时，给它让出位置。
                    .padding(bottom = if (note != null || addKey) 30.dp else 0.dp)
                    .graphicsLayer {
                        alpha = talkAlpha
                        translationY = -12.dp.toPx() * talkShift
                    },
            )
        }

        // 歌停了以后动画多留一会儿，等它淡出。
        val musicAlpha by animateFloatAsState(if (mode == BoardMode.Music) 1f else 0f, tween(420, easing = RadikoMotion.Ease), label = "music_alpha")
        var shownSong by remember { mutableStateOf<SongAt?>(null) }
        if (mode == BoardMode.Music) shownSong = scene.song
        if (mode == BoardMode.Music || musicAlpha > 0f) {
            MusicStage(
                copy = copy,
                source = source,
                size = size,
                isPlaying = isPlaying,
                song = shownSong,
                onsets = { snapshot?.onsets.orEmpty() },
                modifier = Modifier.fillMaxSize().graphicsLayer { alpha = musicAlpha },
            )
        }

        if (mode == BoardMode.Wait) {
            Column(
                modifier = Modifier.fillMaxSize().padding(start = if (size == BoardSize.Wide) 104.dp else 0.dp).appear(),
                verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
            ) {
                if (!idle && (problem == null || problem.retrying)) LogoLoader(live = source.live)
                Text(problem?.text ?: if (idle) copy.idle else copy.preparing, style = playerTextStyle(14, lineHeight = 1.6f), color = palette.ink2)
            }
        }
        if (note != null) {
            Row(
                modifier = Modifier.align(Alignment.BottomStart).fillMaxWidth().background(palette.page).padding(top = 6.dp).appear(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(note.text, style = playerTextStyle(13), color = palette.ink2, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                if (snapshot?.translateProblem != null) SwapLink(copy.retry, onClick = source.onRetryTranslation)
            }
        } else if (addKey) {
            SwapLink("${copy.addKey} ›", modifier = Modifier.align(Alignment.BottomStart), onClick = actions.openTranslateSettings)
        }
    }
}

/** 放歌时：上面是五音谱，下面一行是哪首歌。 */
@Composable
private fun MusicStage(
    copy: SubtitleStrings,
    source: SubtitleSource,
    size: BoardSize,
    isPlaying: Boolean,
    song: SongAt?,
    onsets: () -> List<com.radiko.subtitles.engine.Onset>,
    modifier: Modifier,
) {
    val palette = radikoPalette()
    BoxWithConstraints(modifier = modifier) {
        val stage = when (size) {
            BoardSize.Inline -> Modifier.fillMaxSize()
            BoardSize.Page -> Modifier.padding(top = 34.dp).fillMaxWidth().height(minOf(520.dp, maxHeight - 60.dp))
            BoardSize.Column -> Modifier.fillMaxWidth().height(minOf(260.dp, maxHeight))
            BoardSize.Wide -> Modifier.fillMaxSize().padding(top = 14.dp, bottom = 20.dp)
        }
        // 手机上方块铺满整个屏幕宽。
        val bleed = if (size == BoardSize.Page || (size == BoardSize.Inline && maxWidth < 600.dp && touchMotion)) 20.dp else 0.dp
        Column(modifier = stage, verticalArrangement = Arrangement.spacedBy(if (size == BoardSize.Page) 34.dp else if (size == BoardSize.Wide) 28.dp else 16.dp)) {
            MusicScore(
                onsets = onsets,
                position = source.position,
                isPlaying = isPlaying,
                live = source.live,
                rows = if (size == BoardSize.Inline || size == BoardSize.Column) 5 else 10,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .bleed(bleed)
                    .then(if (source.live && !palette.isDark && size != BoardSize.Page) Modifier.background(LiveMusicPage) else Modifier),
            )
            if (song != null) {
                SongRow(copy, song, source.heardAt(song.song), size, onFromStart = source.onSeek?.let { seek -> { seek(song.startAt) } }, modifier = Modifier.fadeInOnChange(song.song.title))
            } else if (source.songs != SongList.None) {
                // 歌名还没到、没有登记：这一行照样留着，歌名到了方块不用突然缩一截。
                Box(modifier = Modifier.heightIn(min = if (size == BoardSize.Page) 72.dp else 48.dp), contentAlignment = Alignment.CenterStart) {
                    if (source.songs == SongList.Some) Text(copy.unknownSong, style = playerTextStyle(13), color = palette.ink2, modifier = Modifier.appear())
                }
            }
        }
    }
}

@Composable
private fun SongRow(copy: SubtitleStrings, song: SongAt, heard: HeardAt?, size: BoardSize, onFromStart: (() -> Unit)?, modifier: Modifier) {
    val palette = radikoPalette()
    val (art, title, artist) = when (size) {
        BoardSize.Page -> Triple(72, 22, 15)
        BoardSize.Wide -> Triple(84, 28, 16)
        else -> Triple(48, 16, 13)
    }
    Row(
        modifier = modifier.fillMaxWidth().padding(start = if (size == BoardSize.Wide) 14.dp else 0.dp, end = if (size == BoardSize.Wide) 24.dp else 0.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val app = LocalAppActions.current
        Row(
            modifier = Modifier.weight(1f).quietClick { app.openSong(song.song.ref, heard) },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
        SongArtwork(song.song.ref, size = art.dp, placeholder = palette.surfaceSunken, corner = 6)
        Column(modifier = Modifier.weight(1f)) {
            Text(song.song.title, style = playerTextStyle(title, FontWeight.SemiBold, lineHeight = 1.3f), color = palette.ink, maxLines = if (size == BoardSize.Page) 2 else 1, overflow = TextOverflow.Ellipsis)
            Text(song.song.artist, style = playerTextStyle(artist), color = palette.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        }
        HeartButton(song.song.ref, heard)
        onFromStart?.let { SubtitlePill(copy.fromStart, onClick = it) }
    }
}

/** 细框小按钮：「从头听」「字号 中」。[strong] 是直播时「打开直播字幕」。 */
@Composable
internal fun SubtitlePill(text: String, modifier: Modifier = Modifier, strong: Boolean = false, onClick: () -> Unit) {
    val palette = radikoPalette()
    val interaction = remember { MutableInteractionSource() }
    val frame = animatedFrame(interaction, restColor = if (strong) palette.info else palette.lineStrong, hoverScale = 1.03f, pressScale = 0.96f)
    val shape = RoundedCornerShape(if (strong) 19.dp else 17.dp)
    Box(
        modifier = modifier
            .height(if (strong) 38.dp else 34.dp)
            .scaled(frame)
            .clip(shape)
            .frameBorder(1.dp, frame, shape)
            .hoverIfSupported(interaction)
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)
            .padding(horizontal = if (strong) 18.dp else 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = playerTextStyle(if (strong) 14 else 13, if (strong) FontWeight.SemiBold else FontWeight.Normal), color = if (strong) palette.info else palette.ink, maxLines = 1)
    }
}

private class BoardProblem(
    val text: String,
    /** 会自己再试。 */
    val retrying: Boolean,
)

/** 要告诉用户的问题；正常时为 null（正常时什么状态都不写）。 */
private fun SubtitleSnapshot.problem(copy: SubtitleStrings, display: SubtitleDisplay): BoardProblem? {
    (status as? EngineStatus.Failed)?.let { failed ->
        val kind = failed.problem.kind
        return BoardProblem(copy.problem(failed.problem), retrying = kind == ProblemKind.Network || kind == ProblemKind.Limit || kind == ProblemKind.Other)
    }
    return translateProblem?.takeIf { display != SubtitleDisplay.Ja }?.let { BoardProblem(copy.translateProblem(copy.problem(it)), retrying = false) }
}

/** 第一次出现时 0.32 秒淡入。 */
@Composable
internal fun Modifier.appear(): Modifier {
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { shown = true }
    val alpha by animateFloatAsState(if (shown) 1f else 0f, tween(320, easing = RadikoMotion.Ease), label = "appear")
    return graphicsLayer { this.alpha = alpha }
}

/** 左右各往外多出 [by]，铺满屏幕宽。 */
internal fun Modifier.bleed(by: Dp): Modifier = if (by == 0.dp) this else layout { measurable, constraints ->
    val extra = by.roundToPx()
    val placeable = measurable.measure(constraints.offset(horizontal = 2 * extra))
    layout(placeable.width - 2 * extra, placeable.height) { placeable.place(-extra, 0) }
}

/** Radikall 的标志：长、短、短、长、长，依次点亮。每一块的细框和自己的填充一个颜色。 */
@Composable
private fun LogoLoader(live: Boolean) {
    val colors = if (live) listOf(0xFF2B5488, 0xFF4072AF, 0xFF4072AF, 0xFF7297C6, 0xFFA3BBDB) else listOf(0xFFEF6F76, 0xFFFE9495, 0xFFFE9495, 0xFFFFAFA2, 0xFFFFC9AE)
    val time by rememberInfiniteTransition(label = "logo").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(LOADER_MS, easing = LinearEasing)),
        label = "logo_time",
    )
    Canvas(Modifier.width(94.dp).height(22.dp)) {
        val edge = 1.dp.toPx()
        var x = 0f
        listOf(22, 6, 6, 22, 22).forEachIndexed { i, wide ->
            val width = wide.dp.toPx()
            drawRect(Color(colors[i]), Offset(x + edge / 2, edge / 2), Size(width - edge, size.height - edge), style = Stroke(edge))
            // 前 14% 从左边长出来，停到 72%，84% 时淡掉。每一块比前一块晚 0.22 秒。
            val phase = (time - i * 220f / LOADER_MS).let { if (it < 0) it + 1 else it }
            val grown = if (phase < 0.14f) RadikoMotion.EaseSlide.transform(phase / 0.14f) else 1f
            val alpha = if (phase <= 0.72f) 1f else (1 - (phase - 0.72f) / 0.12f).coerceIn(0f, 1f)
            drawRect(Color(colors[i]), Offset(x, 0f), Size(width * grown, size.height), alpha = alpha)
            x += width + 4.dp.toPx()
        }
    }
}

private const val LOADER_MS = 3_200
