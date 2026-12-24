package com.radiko.ui.screens

import com.radiko.ui.viewmodel.RadikoAppGraph
import androidx.compose.runtime.collectAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.expandVertically
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import coil3.SingletonImageLoader
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import kotlin.math.roundToInt
import kotlinx.coroutines.withTimeoutOrNull
import androidx.compose.foundation.interaction.MutableInteractionSource
import com.radiko.ui.components.LocalWindowChrome
import com.radiko.ui.components.WindowControls
import com.radiko.ui.components.windowDragArea
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import coil3.compose.rememberAsyncImagePainter
import com.radiko.i18n.appStrings
import com.radiko.program.isSongCoverRef
import com.radiko.program.songOfCoverRef
import com.radiko.tour.TipId
import com.radiko.station.OnAirSong
import com.radiko.station.Station
import com.radiko.ui.theme.NipponColors
import com.radiko.ui.theme.RadikoPalette
import com.radiko.ui.theme.radikoPalette
import com.radiko.ui.theme.replayStage

/**
 * 播放页上半部分（顶栏、封面、文字、进度条、按钮、最近一首歌）的配色。颜色就是模式：
 * - 直播：蓝色舞台（palette.stage / onStage）；「跟随页面底色」时改用页面底色，播放键是韓紅花。
 * - 回听：韓紅花舞台（深色模式蘇芳），见 [RadikoPalette.replayStage]；「跟随页面底色」不影响回听。
 */
@Immutable
internal data class HeroColors(
    val background: Color,
    val ink: Color,
    val ink2: Color,
    /** 舞台上的面板：封面衬底、最近一首歌那一条。 */
    val panel: Color,
    /** 桌面宽屏里舞台卡片的描边；彩色舞台上不描边。 */
    val border: Color,
    /** 进度条：已播出、可以跳过去的部分（45%）。已播放的部分用 [ink] 实心。 */
    val trackAvailable: Color,
    /** 进度条：还没播出的部分（18%）。 */
    val trackUnavailable: Color,
    val playBackground: Color,
    val playContent: Color,
    /** 「回到直播」胶囊用的回听色。 */
    val replay: Color,
    /** 画在彩色舞台上（而不是页面底色上）。 */
    val onStage: Boolean,
)

/** 直播 ↔ 回听时舞台的颜色 0.32 秒渐变，不一下子从瑠璃跳成韓紅花。 */
@Composable
internal fun HeroColors.animated(): HeroColors {
    val spec = tween<Color>(durationMillis = 320, easing = RadikoMotion.Ease)
    @Composable
    fun fade(color: Color, label: String): Color = animateColorAsState(color, spec, label = label).value
    return copy(
        background = fade(background, "hero_background"),
        ink = fade(ink, "hero_ink"),
        ink2 = fade(ink2, "hero_ink2"),
        panel = fade(panel, "hero_panel"),
        border = fade(border, "hero_border"),
        trackAvailable = fade(trackAvailable, "hero_track_available"),
        trackUnavailable = fade(trackUnavailable, "hero_track_unavailable"),
        playBackground = fade(playBackground, "hero_play_background"),
        playContent = fade(playContent, "hero_play_content"),
    )
}

internal fun RadikoPalette.heroColors(replay: Boolean, followPageColor: Boolean): HeroColors = when {
    replay -> replayStage().let { stagePalette ->
        HeroColors(
            background = stagePalette.stage,
            ink = stagePalette.onStage,
            ink2 = stagePalette.onStage2,
            panel = stagePalette.stagePanel,
            border = Color.Transparent,
            trackAvailable = stagePalette.onStage.copy(alpha = 0.45f),
            trackUnavailable = stagePalette.onStage.copy(alpha = 0.18f),
            playBackground = stagePalette.onStage,
            playContent = stagePalette.stage,
            replay = this.replay,
            onStage = true,
        )
    }

    followPageColor -> HeroColors(
        background = page,
        ink = ink,
        ink2 = ink2,
        panel = surfaceSunken,
        border = line,
        trackAvailable = lineStrong,
        trackUnavailable = line,
        playBackground = accent,
        playContent = onAccent,
        replay = this.replay,
        onStage = false,
    )

    else -> HeroColors(
        background = stage,
        ink = onStage,
        ink2 = onStage2,
        panel = onStage.copy(alpha = if (isDark) 0.10f else 0.13f),
        border = Color.Transparent,
        trackAvailable = onStage.copy(alpha = 0.45f),
        trackUnavailable = onStage.copy(alpha = 0.18f),
        playBackground = onStage,
        playContent = stage,
        replay = this.replay,
        onStage = true,
    )
}

/** 播放页上半部分要显示的内容，由 NowPlayingSheet 按直播状态算好。 */
@Immutable
internal data class HeroModel(
    /** 哪一档、直播还是回听。 */
    val key: String = "",
    /** 「直播 · 14:00 – 15:00 · 还剩 22 分钟」。 */
    val meta: String,
    val title: String,
    val performer: String?,
    val imageUrl: String?,
    /** 已播放到哪里（0–1）。 */
    val progress: Float,
    /** 已经播出、可以跳过去的范围（0–1）。直播时等于 [progress]。 */
    val available: Float,
    val ticks: List<Float>,
    val startLabel: String,
    val endLabel: String,
    val valueText: String,
    /** 这档节目里最近播出的一首（回听时是回听位置正在放的那首）；这档没有歌时为 null，不显示那一条。 */
    val recentSong: OnAirSong?,
    /** 那一条的第二行；为 null 时写「YOASOBI · 14:34 播出」。回听时是「luv · 14:14 起」。 */
    val recentSongSubtitle: String? = null,
    /** 章节的分界（0–1），进度条在这些地方断开。 */
    val breaks: List<Float> = emptyList(),
)

/**
 * 顶栏：左边收起，中间「台名 · 地区」，右边台标底板；回听时换成「● 回到直播」（开关关着时不出现）。
 * [wide] 是桌面宽屏的页头：画在页面底色上，台名和地区分开写。
 */
@Composable
internal fun PlayerTopBar(
    station: Station?,
    subtitle: String?,
    colors: HeroColors,
    replay: Boolean,
    onDismiss: () -> Unit,
    onBackToLive: (() -> Unit)?,
    modifier: Modifier = Modifier,
    wide: Boolean = false,
) {
    val strings = appStrings()
    val stationName = station?.name ?: strings.unknownStationFallback
    // 桌面上这一行就是窗口顶栏：行尾是窗口按钮，整行能拖动窗口（canvas「顶栏 · 每个页面只有一行」）。
    val chrome = LocalWindowChrome.current
    Row(
        modifier = modifier.fillMaxWidth().windowDragArea(chrome),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (wide) 10.dp else 4.dp),
    ) {
        // 页面底色上悬停变韓紅花；舞台上只用舞台上的字色。
        HeaderIconButton(
            icon = PlayerIcons.ChevronDown,
            contentDescription = strings.collapsePlayer,
            onClick = onDismiss,
            tint = colors.ink,
            iconSize = 24.dp,
            hoverTint = if (colors.onStage) colors.ink else radikoPalette().accent,
        )
        if (wide) {
            Text(stationName, style = playerTextStyle(16, FontWeight.SemiBold), color = colors.ink, maxLines = 1)
            subtitle?.let { Text(it, style = playerTextStyle(13), color = colors.ink2, maxLines = 1) }
            Spacer(Modifier.weight(1f))
        } else {
            Text(
                text = buildAnnotatedString {
                    withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(stationName) }
                    subtitle?.let {
                        withStyle(SpanStyle(color = colors.ink2, fontWeight = FontWeight.Normal)) { append(" · $it") }
                    }
                },
                style = playerTextStyle(15),
                color = colors.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
        station?.let { FavoriteStationStar(it, colors) }
        if (replay && REPLAY_UI_ENABLED) {
            BackToLivePill(colors = colors, onClick = onBackToLive, wide = wide)
        } else if (station != null) {
            StationLogoPlate(station = station, wide = wide)
        }
        WindowControls(tint = if (colors.onStage) colors.ink else radikoPalette().icon)
    }
}

@Composable
private fun StationLogoPlate(station: Station, wide: Boolean) {
    val palette = radikoPalette()
    val shape = RoundedCornerShape(if (wide) 8.dp else 7.dp)
    Box(
        modifier = Modifier
            .height(if (wide) 32.dp else 30.dp)
            .background(palette.plate, shape)
            .border(1.dp, palette.lineStrong, shape)
            .padding(horizontal = if (wide) 10.dp else 9.dp),
        contentAlignment = Alignment.Center,
    ) {
        CroppedStationLogo(station = station, size = LogoSize(maxWidth = 72.dp, maxHeight = 18.dp, area = 640f))
    }
}

/**
 * 「● 回到直播」：舞台上是胡粉白底、回听色字；桌面页头上是韓紅花细框 + 韓紅花字（不再是红色实心胶囊）。
 * 悬停放大到 104%。
 */
@Composable
private fun BackToLivePill(colors: HeroColors, onClick: (() -> Unit)?, wide: Boolean) {
    val strings = appStrings()
    val tour = LocalTour.current
    val content = colors.replay
    val interactionSource = remember { MutableInteractionSource() }
    val frame = animatedFrame(interactionSource, restColor = content, selectedColor = content, hoverScale = 1.04f, pressScale = 0.96f)
    val shape = RoundedCornerShape(50)
    Row(
        modifier = Modifier
            .height(if (wide) 36.dp else 34.dp)
            .tourAnchor(TipId.Replay)
            .scaled(frame)
            .clip(shape)
            .then(if (wide) Modifier.border(1.dp, content, shape) else Modifier.background(NipponColors.Gofun))
            .hoverIfSupported(interactionSource)
            .clickable(interactionSource = interactionSource, indication = null, enabled = onClick != null, role = Role.Button) {
                tour?.done(TipId.Replay)
                onClick?.invoke()
            }
            .padding(horizontal = if (wide) 14.dp else 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(Modifier.size(7.dp).background(content, CircleShape))
        Text(strings.backToLive, style = playerTextStyle(13, FontWeight.SemiBold), color = content)
    }
}

/** 看过的节目图的宽高比：换节目时先按它占好地方。 */
private val coverRatios = mutableMapOf<String, Float>()
private const val COVER_RATIO = 16f / 7f

/** 换节目时，新封面最多等这么久，还没下载好也先换过去。 */
private const val COVER_WAIT_MS = 1_200L

/**
 * 整宽封面，按原图比例完整显示，不裁切；没有节目图时放台标。
 * 换了一档节目：旧的留着，等新的下载好再淡过去，外框的高度一起滑到新图的比例。
 */
@Composable
internal fun ProgramCover(
    imageUrl: String?,
    station: Station?,
    panelColor: Color,
    modifier: Modifier = Modifier,
) {
    var failedUrl by remember { mutableStateOf<String?>(null) }
    val url = imageUrl?.takeIf { it.isNotBlank() && it != failedUrl }
    var shown by remember { mutableStateOf(url) }
    var swapped by remember { mutableStateOf(false) }
    val context = LocalPlatformContext.current
    LaunchedEffect(url) {
        if (url == shown) return@LaunchedEffect
        if (url != null) {
            withTimeoutOrNull(COVER_WAIT_MS) {
                val image = SingletonImageLoader.get(context).execute(ImageRequest.Builder(context).data(url).build()).image
                if (image != null && image.width > 0 && image.height > 0) coverRatios[url] = image.width.toFloat() / image.height
            }
        }
        swapped = true
        shown = url
    }
    // 第一次打开时图到了就直接是那个比例；后来换图才滑过去。
    var loaded by remember { mutableIntStateOf(0) }
    val ratio = remember { Animatable(shown?.let { coverRatios[it] } ?: COVER_RATIO) }
    LaunchedEffect(shown, loaded) {
        val target = shown?.let { coverRatios[it] } ?: COVER_RATIO
        if (swapped) ratio.animateTo(target, tween(durationMillis = 420, easing = RadikoMotion.EaseSlide)) else ratio.snapTo(target)
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(panelColor)
            .layout { measurable, constraints ->
                val height = (constraints.maxWidth / ratio.value).roundToInt()
                val placeable = measurable.measure(Constraints.fixed(constraints.maxWidth, height))
                layout(placeable.width, placeable.height) { placeable.place(0, 0) }
            },
    ) {
        AnimatedContent(
            targetState = shown,
            transitionSpec = { (fadeIn(tween(durationMillis = 420)) togetherWith fadeOut(tween(durationMillis = 420))).using(null) },
            contentAlignment = Alignment.Center,
            modifier = Modifier.fillMaxSize(),
            label = "program_cover",
        ) { cover ->
            if (cover != null) {
                val painter = rememberAsyncImagePainter(
                    model = cover,
                    onState = { state ->
                        when (state) {
                            is AsyncImagePainter.State.Success -> {
                                val size = state.painter.intrinsicSize
                                if (size.width > 0f && size.height > 0f && cover !in coverRatios) {
                                    coverRatios[cover] = size.width / size.height
                                    loaded++
                                }
                            }
                            is AsyncImagePainter.State.Error -> failedUrl = cover
                            else -> Unit
                        }
                    },
                )
                Image(painter = painter, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
            } else {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    if (station != null) {
                        Box(
                            modifier = Modifier
                                .background(radikoPalette().plate, RoundedCornerShape(10.dp))
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                        ) {
                            CroppedStationLogo(station = station, size = LogoSize.Solo)
                        }
                    }
                }
            }
        }
    }
}

/** meta 行、标题、主持人。 */
@Composable
internal fun ProgramHeading(model: HeroModel, colors: HeroColors, modifier: Modifier = Modifier, wide: Boolean = false) {
    Column(modifier = modifier.fillMaxWidth()) {
        Text(model.meta, style = playerTextStyle(13), color = colors.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            text = model.title,
            style = playerTextStyle(if (wide) 21 else 20, FontWeight.SemiBold, lineHeight = 1.4f),
            color = colors.ink,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 3.dp),
        )
        model.performer?.takeIf { it.isNotBlank() }?.let { performer ->
            Text(
                text = performer,
                style = playerTextStyle(14),
                color = colors.ink2,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

/** 最近播出的一首：「YOASOBI · 14:34 播出」（回听时用 [subtitle]）。只在这档节目有歌时出现。 */
@Composable
internal fun RecentSongStrip(
    song: OnAirSong,
    colors: HeroColors,
    modifier: Modifier = Modifier,
    wide: Boolean = false,
    subtitle: String? = null,
) {
    val strings = appStrings()
    val artworkSize = if (wide) 48.dp else 44.dp
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .border(
                width = 1.dp,
                color = if (colors.onStage) colors.ink.copy(alpha = 0.28f) else radikoPalette().lineStrong,
                shape = RoundedCornerShape(14.dp),
            )
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 换歌时整条 0.24 秒淡入淡出，不是一下子跳成新的。
        AnimatedContent(
            targetState = song,
            transitionSpec = { fadeIn(tween(durationMillis = 240)) togetherWith fadeOut(tween(durationMillis = 240)) },
            contentKey = { "${it.startCompact}:${it.title}" },
            modifier = Modifier.weight(1f),
            label = "recent_song",
        ) { shown ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                SongArtwork(imageUrl = shown.imageUrl, size = artworkSize, placeholder = colors.panel, corner = if (wide) 7 else 6)
                Column(modifier = Modifier.weight(1f)) {
                    Text(shown.title, style = playerTextStyle(15, FontWeight.SemiBold), color = colors.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        text = subtitle ?: "${shown.artist} · ${strings.songAiredAt(calendarClock(shown.startCompact))}",
                        style = playerTextStyle(13),
                        color = colors.ink2,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        Icon(
            PlayerIcons.MusicNote,
            contentDescription = null,
            tint = colors.ink2,
            modifier = Modifier.padding(end = 4.dp).size(16.dp),
        )
    }
}

/** 歌曲封面：有图就整张显示，没有就是一块同尺寸的底色。 */
@Composable
internal fun SongArtwork(imageUrl: String?, size: Dp, placeholder: Color, corner: Int = 6) {
    val shape = RoundedCornerShape(corner.dp)
    if (imageUrl != null && isSongCoverRef(imageUrl)) {
        LookedUpSongCover(ref = imageUrl, size = size, shape = shape)
    } else if (imageUrl.isNullOrBlank()) {
        Box(Modifier.size(size).clip(shape).background(placeholder))
    } else {
        AsyncImage(
            model = imageUrl,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.size(size).clip(shape).background(placeholder),
        )
    }
}

/** 先放这首歌自己的彩色色块，封面找到了再淡入盖住；找不到就一直是色块。 */
@Composable
private fun LookedUpSongCover(ref: String, size: Dp, shape: RoundedCornerShape) {
    val finder = remember { RadikoAppGraph.songCoverFinder }
    var cover by remember(ref) { mutableStateOf(finder.cached(ref)) }
    LaunchedEffect(ref) { if (cover == null) cover = finder.find(ref) }
    Box(Modifier.size(size).clip(shape)) {
        val (title, artist) = remember(ref) { songOfCoverRef(ref) }
        ColorBlockArt(title, artist, Modifier.fillMaxSize())
        cover?.let { url ->
            AsyncImage(model = url, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
    }
}

/** 舞台上的进度条；整页字幕顶上那一条也用它。 */
@Composable
internal fun HeroScrubber(model: HeroModel, colors: HeroColors, onSeek: ((Float) -> Unit)?, describe: ((Float) -> ScrubBubble)?, modifier: Modifier = Modifier) {
    ProgressScrubber(
        progress = model.progress,
        onSeek = onSeek,
        available = model.available,
        ticks = model.ticks,
        breaks = model.breaks,
        startLabel = model.startLabel,
        endLabel = model.endLabel,
        valueText = model.valueText,
        colors = colors,
        describe = describe,
        glideKey = model.key,
        modifier = modifier,
    )
}

/** 封面、文字、进度条、按钮、最近一首歌；手机放在舞台上，桌面宽屏放进左边的舞台卡片。 */
@Composable
internal fun HeroBody(
    model: HeroModel,
    station: Station?,
    colors: HeroColors,
    isPlaying: Boolean,
    isLoading: Boolean,
    onTogglePlayback: () -> Unit,
    onSeek: ((Float) -> Unit)?,
    onRewind: (() -> Unit)?,
    onForward: (() -> Unit)?,
    modifier: Modifier = Modifier,
    wide: Boolean = false,
    replay: Boolean = false,
    /** 拖动进度条时气泡里写什么。 */
    describe: ((Float) -> ScrubBubble)? = null,
    /** 字幕开着时，歌名在下面那一块里，这里不写第二遍。 */
    showSong: Boolean = true,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        ProgramCover(imageUrl = model.imageUrl, station = station, panelColor = colors.panel)
        // 换了一档：旧的往上淡出，新的从下面浮上来，高度滑过去。同一档里改字（还剩几分钟）直接改。
        val rise = with(LocalDensity.current) { 10.dp.roundToPx() }
        AnimatedContent(
            targetState = model,
            contentKey = { it.title to it.performer },
            transitionSpec = {
                val move = tween<IntOffset>(durationMillis = 420, easing = RadikoMotion.EaseSlide)
                (fadeIn(tween(durationMillis = 320, delayMillis = 80)) + slideInVertically(move) { rise })
                    .togetherWith(fadeOut(tween(durationMillis = 200)) + slideOutVertically(move) { -rise })
                    .using(SizeTransform(clip = false) { _, _ -> tween(durationMillis = 420, easing = RadikoMotion.EaseSlide) })
            },
            contentAlignment = Alignment.TopStart,
            modifier = Modifier.padding(top = if (wide) 18.dp else 16.dp),
            label = "program_heading",
        ) { shown -> ProgramHeading(model = shown, colors = colors, wide = wide) }
        HeroScrubber(model, colors, onSeek, describe, Modifier.padding(top = 14.dp))
        TransportRow(
            replay = replay,
            isPlaying = isPlaying,
            isLoading = isLoading,
            onTogglePlayback = onTogglePlayback,
            onRewind = onRewind,
            onForward = onForward,
            colors = colors,
            modifier = Modifier.padding(top = 10.dp),
        )
        // 歌单取到以后这一条展开淡入；收起时用最后那首把动画放完。
        var lastSong by remember { mutableStateOf(model.recentSong) }
        var lastSubtitle by remember { mutableStateOf(model.recentSongSubtitle) }
        if (model.recentSong != null) {
            lastSong = model.recentSong
            lastSubtitle = model.recentSongSubtitle
        }
        AnimatedVisibility(
            visible = model.recentSong != null && showSong,
            enter = expandVertically(tween(durationMillis = 320, easing = RadikoMotion.Ease)) + fadeIn(tween(durationMillis = 320, delayMillis = 60)),
            exit = shrinkVertically(tween(durationMillis = 280, easing = RadikoMotion.Ease)) + fadeOut(tween(durationMillis = 160)),
        ) {
            lastSong?.let { song ->
                RecentSongStrip(
                    song = song,
                    colors = colors,
                    wide = wide,
                    subtitle = lastSubtitle,
                    modifier = Modifier.padding(top = if (wide) 18.dp else 16.dp),
                )
            }
        }
    }
}

/** 播放页顶栏的 ☆：收藏这个台（「我的」→ 收藏的电台）。收藏时变实心，弹一下（阻尼 0.45 的弹簧）。 */
@Composable
private fun FavoriteStationStar(station: Station, colors: HeroColors) {
    val strings = appStrings()
    val library = remember { RadikoAppGraph.libraryRepository }
    val state by library.state.collectAsState()
    val favorite = station.id in state.favoriteStations
    val pop by animateFloatAsState(if (favorite) 1f else 0.85f, RadikoMotion.pop(), label = "station_star")
    val interaction = remember { MutableInteractionSource() }
    val press = animatedPressScale(interaction, hoverScale = 1.08f, pressScale = 0.88f)
    Box(
        modifier = Modifier
            .size(40.dp)
            .scaled(press)
            .hoverIfSupported(interaction)
            .clickable(interactionSource = interaction, indication = null, role = Role.Button) { library.toggleFavoriteStation(station.id) }
            .semantics { contentDescription = if (favorite) strings.unfavoriteStationAction else strings.favoriteStationAction },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            if (favorite) PlayerIcons.StarFilled else PlayerIcons.Star,
            contentDescription = null,
            tint = if (favorite && !colors.onStage) radikoPalette().accent else colors.ink,
            modifier = Modifier.size(20.dp).scaled(if (favorite) pop else 1f),
        )
    }
}
