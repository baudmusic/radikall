package com.radiko.ui.screens

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.StartOffset
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.radiko.station.ProgramEntry
import com.radiko.station.Station
import com.radiko.ui.theme.radikoPalette
import com.radiko.ui.theme.radikoPrimaryTextColor
import com.radiko.ui.theme.radikoSecondaryTextColor

private fun TextStyle.scaled(factor: Float): TextStyle =
    if (factor == 1f) this else copy(fontSize = fontSize * factor, lineHeight = lineHeight * factor)

/** READY：有当前节目；LOADING：还没拿到数据；UNAVAILABLE：请求过但没有（失败或该台不在数据里）。 */
enum class StationProgramState { READY, LOADING, UNAVAILABLE }

/**
 * 电台卡片：墨色细框圆角卡，卡片底边就是节目进度（瑠璃，正在收听的那张是韓紅花）。
 * 悬停细框渐变成瑠璃、卡片放大到 102%；按下缩回（见 [animatedFrame]）。正在收听：韓紅花双线框。
 * - [wide]（桌面宽屏，canvas「方案 A」）：左边 16:9 节目图（160×90）；中间「台名（地区标签）…… 结束时间」、
 *   节目名两行、主持人；最右边一栏台标，一眼扫过去好找台。
 * - 否则（手机和窄窗口，最早那一版）：左边上面是封面、下面一条白底台标（96×86）；
 *   右边台名、节目名两行、「结束时间 · 主持人」。
 * Web 端 webApp/src/StationCard.tsx 是同一套设计。
 */
@Composable
fun StationCard(
    station: Station,
    isActive: Boolean,
    onClick: () -> Unit,
    program: ProgramEntry?,
    /** 当前选中且正在出声：台名前的音柱会跳动。 */
    isPlaying: Boolean = false,
    programState: StationProgramState,
    /** 节目已播出的比例（0–1）。 */
    progress: Float,
    /** 如「〜12:45」，已按语言格式化。 */
    endLabel: String?,
    /** 驾驶模式：放大，隐藏主持人。 */
    emphasized: Boolean = false,
    /** 电台不属于当前浏览地区时，标出它的覆盖范围（如「近畿」「全国」）。 */
    areaLabel: String? = null,
    wide: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(12.dp)
    val interactionSource = remember { MutableInteractionSource() }
    val palette = radikoPalette()
    val frame = animatedFrame(
        interactionSource = interactionSource,
        restColor = palette.lineStrong,
        selectedColor = if (isActive) palette.accent else null,
    )
    val scale = if (emphasized) 1.2f else 1f
    // 桌面卡片右边留 14、底边留 15（进度线 3dp）；手机卡片紧一点。
    val padding = if (wide) {
        PaddingValues(start = 12.dp, top = 12.dp, end = 14.dp, bottom = 15.dp)
    } else {
        PaddingValues(start = 10.dp, top = 10.dp, end = 12.dp, bottom = 12.dp)
    }
    val sideLogoWidth = 88.dp * scale

    val performer = if (emphasized) null else program?.performer?.takeIf { it.isNotBlank() }
    // 没有节目数据时台名本身就是标题，不再重复放眉标；台号和地区标签放到下面一行。
    val unavailable = programState == StationProgramState.UNAVAILABLE
    // 手机：第三行是「结束时间 · 主持人」；桌面：结束时间在第一行右边，第三行只有主持人。
    val meta = when {
        program != null && wide -> performer
        program != null -> listOfNotNull(endLabel, performer).joinToString(" · ").ifEmpty { null }
        unavailable -> station.id
        else -> null
    }
    val metaStyle = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp, lineHeight = 18.sp).scaled(scale)
    val titleStyle = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp, lineHeight = 22.sp).scaled(scale)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .scaled(frame)
            .clip(shape)
            .background(color = palette.page, shape = shape)
            .frameBorder(width = if (isActive) 2.dp else 1.dp, frame = frame, shape = shape)
            .hoverIfSupported(interactionSource)
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick)
            .semantics(mergeDescendants = true) {
                contentDescription = if (program != null) "${station.name}：${program.title}" else station.name
            },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(padding),
            horizontalArrangement = Arrangement.spacedBy(if (wide) 14.dp else 12.dp),
            verticalAlignment = if (wide) Alignment.Top else Alignment.CenterVertically,
        ) {
            if (wide) {
                WideMedia(
                    station = station,
                    coverUrl = program?.imageUrl,
                    width = 160.dp * (if (emphasized) 1.25f else 1f),
                    scale = scale,
                )
            } else {
                CompactMedia(station = station, coverUrl = program?.imageUrl, scale = scale)
            }

            Column(modifier = Modifier.weight(1f)) {
                if (!unavailable) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val eyebrowColor = if (isActive) palette.accent else radikoSecondaryTextColor()
                        // 手机上选中时音柱从底部弹出来，台名跟着让出位置（canvas「手机端动效」第 3 条）。
                        // 没选中、也没在收起动画里的卡片什么都不建，列表滚动时不多花功夫。
                        val eqState = remember { MutableTransitionState(isActive) }
                        eqState.targetState = isActive
                        if (touchMotion && (eqState.currentState || eqState.targetState)) {
                            AnimatedVisibility(
                                visibleState = eqState,
                                enter = expandHorizontally(RadikoMotion.pop(), expandFrom = Alignment.Start) +
                                    scaleIn(RadikoMotion.pop(), initialScale = 0f, transformOrigin = TransformOrigin(0.5f, 1f)),
                                exit = shrinkHorizontally(tween(240, easing = RadikoMotion.Ease)) + fadeOut(tween(240, easing = RadikoMotion.Ease)),
                            ) {
                                EqualizerIcon(playing = isPlaying, color = eyebrowColor)
                            }
                        } else if (!touchMotion && isActive) {
                            EqualizerIcon(playing = isPlaying, color = eyebrowColor)
                        }
                        Text(
                            text = station.name,
                            style = metaStyle,
                            fontWeight = FontWeight.Medium,
                            color = eyebrowColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = if (wide) Modifier.weight(1f) else Modifier.weight(1f, fill = false),
                        )
                        if (areaLabel != null) {
                            AreaTag(text = areaLabel)
                        }
                        if (wide && program != null && endLabel != null) {
                            Text(text = endLabel, style = metaStyle, color = eyebrowColor, maxLines = 1)
                        }
                    }
                }
                // 节目信息加载出来、或者换了一档节目时，这一块淡入（不再「啪」地冒出来）。
                Column(
                    modifier = Modifier
                        .fadeInOnChange(if (programState == StationProgramState.LOADING) null else program?.title ?: station.id)
                        .animateContentSize(animationSpec = tween(durationMillis = 320, easing = RadikoMotion.Ease)),
                ) {
                    if (programState == StationProgramState.LOADING) {
                        LoadingLines()
                    } else {
                        Text(
                            text = program?.title ?: station.name,
                            style = titleStyle,
                            fontWeight = FontWeight.SemiBold,
                            color = radikoPrimaryTextColor(),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = if (wide) 5.dp else 4.dp),
                        )
                    }
                    if (meta != null || (unavailable && areaLabel != null)) {
                        Row(
                            modifier = Modifier.padding(top = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (unavailable && areaLabel != null) {
                                AreaTag(text = areaLabel)
                            }
                            if (meta != null) {
                                Text(
                                    text = meta,
                                    style = metaStyle,
                                    color = radikoSecondaryTextColor(),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
            if (wide) {
                Spacer(modifier = Modifier.width(sideLogoWidth + 2.dp))
            }
        }

        if (wide) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .padding(top = 12.dp, end = 14.dp, bottom = 15.dp),
                contentAlignment = Alignment.CenterEnd,
            ) {
                SideLogo(
                    station = station,
                    scale = scale,
                    modifier = Modifier
                        .width(sideLogoWidth)
                        .fillMaxHeight(),
                )
            }
        }

        if (program != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .height(3.dp)
                    .background(palette.track),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(progress.coerceIn(0f, 1f))
                        .height(3.dp)
                        .background(if (isActive) palette.accent else palette.progress),
                )
            }
        }
    }
}

/** 桌面：16:9 的节目图；没有节目图时同样大小的框里放台标（台标按白底设计，深色模式下也是胡粉底板）。 */
@Composable
private fun WideMedia(
    station: Station,
    coverUrl: String?,
    width: Dp,
    scale: Float,
) {
    val palette = radikoPalette()
    var failedCoverUrl by remember { mutableStateOf<String?>(null) }
    val shownCover = coverUrl?.takeIf { it.isNotBlank() && it != failedCoverUrl }
    val mediaShape = RoundedCornerShape(7.dp)

    Box(
        modifier = Modifier
            .size(width = width, height = width * 9f / 16f)
            .clip(mediaShape)
            .background(palette.plate, mediaShape)
            .then(if (shownCover == null) Modifier.border(1.dp, palette.line, mediaShape) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        if (shownCover != null) {
            AsyncImage(
                model = shownCover,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                onError = { failedCoverUrl = shownCover },
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            CroppedStationLogo(station = station, size = LogoSize.Solo.scaled(scale))
        }
    }
}

/**
 * 手机：96×86 的媒体块，上面 16:10 封面，下面一条白底台标签条；没有封面时整块放台标。
 * 台标按白底设计，深色模式下也是胡粉底板。
 */
@Composable
private fun CompactMedia(
    station: Station,
    coverUrl: String?,
    scale: Float,
) {
    val palette = radikoPalette()
    val mediaShape = RoundedCornerShape(10.dp)
    StationArt(
        station = station,
        coverUrl = coverUrl,
        width = 96.dp * scale,
        modifier = Modifier
            .clip(mediaShape)
            .background(palette.plate, mediaShape)
            .border(width = 1.dp, color = palette.line, shape = mediaShape),
    )
}

/**
 * 封面 + 台标（96:86）：上面 16:10 节目图，下面一条台标；没有节目图时整块放台标。不带底色和边框，由调用方加
 * （主页手机卡片左边那块、「我的」里收藏的电台格子）。
 */
@Composable
internal fun StationArt(
    station: Station,
    coverUrl: String?,
    width: Dp,
    modifier: Modifier = Modifier,
) {
    var failedCoverUrl by remember { mutableStateOf<String?>(null) }
    val shownCover = coverUrl?.takeIf { it.isNotBlank() && it != failedCoverUrl }
    val scale = width / 96.dp

    Column(modifier = modifier.size(width = width, height = width * 86f / 96f)) {
        if (shownCover != null) {
            AsyncImage(
                model = shownCover,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                onError = { failedCoverUrl = shownCover },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(width * 0.625f),
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center,
            ) {
                CroppedStationLogo(station = station, size = LogoSize.Strip.scaled(scale))
            }
        } else {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CroppedStationLogo(station = station, size = LogoSize.Solo.scaled(scale))
            }
        }
    }
}

/** 桌面卡片最右边的台标栏：左边一根细线和文字隔开；台标放在胡粉小底板上（浅色下和页面同色，深色下是白底）。 */
@Composable
private fun SideLogo(
    station: Station,
    scale: Float,
    modifier: Modifier = Modifier,
) {
    val palette = radikoPalette()
    Box(
        modifier = modifier.drawBehind {
            drawRect(color = palette.line, size = Size(1.dp.toPx(), size.height))
        },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .background(palette.plate, RoundedCornerShape(5.dp))
                .padding(horizontal = 5.dp, vertical = 3.dp),
        ) {
            CroppedStationLogo(station = station, size = LogoSize.Side.scaled(scale))
        }
    }
}

/** 加载中：两条骨架占住标题和信息行的位置，数据回来时卡片不跳动。 */
@Composable
private fun LoadingLines() {
    val pulse by rememberInfiniteTransition(label = "station_card_skeleton").animateFloat(
        initialValue = 1f,
        targetValue = 0.5f,
        animationSpec = infiniteRepeatable(animation = tween(durationMillis = 700), repeatMode = RepeatMode.Reverse),
        label = "station_card_skeleton_alpha",
    )
    val color = radikoPalette().surfaceSunken
    Column(
        modifier = Modifier
            .padding(vertical = 3.dp)
            .alpha(pulse),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(0.82f)
                .height(12.dp)
                .background(color, RoundedCornerShape(6.dp)),
        )
        Box(
            modifier = Modifier
                .fillMaxWidth(0.52f)
                .height(12.dp)
                .background(color, RoundedCornerShape(6.dp)),
        )
    }
}

/** 当前台的小音柱：正在出声时跳动，暂停时、被播放页盖住时静止。 */
@Composable
private fun EqualizerIcon(playing: Boolean, color: Color) {
    // 高度在画的时候才读，跳动只重画，不重组。
    val heights = if (playing && !LocalHomeCovered.current.value) {
        val transition = rememberInfiniteTransition(label = "station_eq")
        listOf(0, 300, 600).map { delayMillis ->
            transition.animateFloat(
                initialValue = 0.3f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = 900),
                    repeatMode = RepeatMode.Reverse,
                    initialStartOffset = StartOffset(delayMillis),
                ),
                label = "station_eq_$delayMillis",
            )
        }
    } else {
        remember { listOf(0.6f, 1f, 0.4f).map { mutableFloatStateOf(it) } }
    }
    Canvas(modifier = Modifier.size(width = 9.dp, height = 10.dp)) {
        val barWidth = 2.dp.toPx()
        val gap = 1.5.dp.toPx()
        heights.forEachIndexed { index, fraction ->
            val barHeight = size.height * fraction.value
            drawRoundRect(
                color = color,
                topLeft = Offset(index * (barWidth + gap), size.height - barHeight),
                size = Size(barWidth, barHeight),
                cornerRadius = CornerRadius(1.dp.toPx()),
            )
        }
    }
}

/** 「其他地区」电台的覆盖范围：细框小标签，没有底色。 */
@Composable
private fun AreaTag(text: String) {
    val palette = radikoPalette()
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = palette.ink2,
        fontWeight = FontWeight.Medium,
        maxLines = 1,
        modifier = Modifier
            .border(1.dp, palette.lineStrong, RoundedCornerShape(4.dp))
            .padding(horizontal = 6.dp, vertical = 1.dp),
    )
}
