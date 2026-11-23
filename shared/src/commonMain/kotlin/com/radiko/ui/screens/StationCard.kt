package com.radiko.ui.screens

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.StartOffset
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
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
 * 横卡（canvas「主页 · 横卡」）：墨色细框圆角卡，左边 16:9 节目图，右边从上到下是
 * 「台名（地区标签跟在后面）…… 结束时间」、节目名（最多两行）、主持人；卡片底边就是节目进度
 * （瑠璃，正在收听的那张是韓紅花）。图上不再压白牌台标——台名写在右边第一行；没有节目图时框里放台标。
 * 悬停细框渐变成瑠璃、卡片放大到 102%；按下缩回（见 [animatedFrame]）。正在收听：韓紅花双线框。
 * [wide]：桌面宽屏（节目图 160×90），否则手机和窄窗口（112×63）。Web 端 webApp/src/StationCard.tsx 是同一套设计。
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
    val mediaWidth = (if (wide) 160.dp else 112.dp) * (if (emphasized) 1.28f else 1f)
    val padding = if (wide) 12.dp else 10.dp

    val performer = if (emphasized) null else program?.performer?.takeIf { it.isNotBlank() }
    // 没有节目数据时台名本身就是标题，不再重复放眉标；台号和地区标签放到下面一行。
    val unavailable = programState == StationProgramState.UNAVAILABLE
    val meta = when {
        program != null -> performer
        unavailable -> station.id
        else -> null
    }
    val metaStyle = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp, lineHeight = 18.sp).scaled(scale)
    val titleStyle = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp, lineHeight = 22.sp).scaled(scale)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .scaled(frame.scale)
            .clip(shape)
            .background(color = palette.page, shape = shape)
            .border(width = if (isActive) 2.dp else 1.dp, color = frame.border, shape = shape)
            .hoverIfSupported(interactionSource)
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick)
            .semantics(mergeDescendants = true) {
                contentDescription = if (program != null) "${station.name}：${program.title}" else station.name
            },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = padding, top = padding, end = padding + 2.dp, bottom = padding + 3.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.Top,
        ) {
            StationMedia(station = station, coverUrl = program?.imageUrl, width = mediaWidth, scale = scale)

            Column(modifier = Modifier.weight(1f)) {
                if (!unavailable) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val eyebrowColor = if (isActive) palette.accent else radikoSecondaryTextColor()
                        if (isActive) {
                            EqualizerIcon(playing = isPlaying, color = eyebrowColor)
                        }
                        Text(
                            text = station.name,
                            style = metaStyle,
                            fontWeight = FontWeight.Medium,
                            color = eyebrowColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (areaLabel != null) {
                            AreaTag(text = areaLabel)
                        }
                        if (program != null && endLabel != null) {
                            Text(text = endLabel, style = metaStyle, color = eyebrowColor, maxLines = 1)
                        }
                    }
                }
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
                        modifier = Modifier.padding(top = 5.dp),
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

/** 16:9 的节目图；没有节目图时同样大小的框里放台标（台标按白底设计，深色模式下也是胡粉底板）。 */
@Composable
private fun StationMedia(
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

/** 当前台的小音柱：正在出声时跳动，暂停时静止。 */
@Composable
private fun EqualizerIcon(playing: Boolean, color: Color) {
    val heights = if (playing) {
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
            ).value
        }
    } else {
        listOf(0.6f, 1f, 0.4f)
    }
    Canvas(modifier = Modifier.size(width = 9.dp, height = 10.dp)) {
        val barWidth = 2.dp.toPx()
        val gap = 1.5.dp.toPx()
        heights.forEachIndexed { index, fraction ->
            val barHeight = size.height * fraction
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
