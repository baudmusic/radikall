package com.radiko.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.radiko.i18n.appStrings
import com.radiko.i18n.discoverStrings
import com.radiko.station.ProgramEntry
import com.radiko.station.Station
import com.radiko.ui.theme.radikoPalette
import com.radiko.ui.viewmodel.PlaybackMode
import com.radiko.ui.viewmodel.PlayerState

/**
 * 底部播放条：悬浮的圆角小卡，不再横贯整屏（canvas「主页 · 横卡」）。
 * 颜色就是模式：直播瑠璃，回听韓紅花（深色下蘇芳）。左边节目图，中间「● 台名 · 直播」和节目名，
 * 右边圆形停止 / 播放键；底边是节目进度。桌面悬停时整张小卡放大到 101%。
 * 手机上（canvas「手机端动效」第 4、6 条）：打开时从屏幕底部弹上来；按住缩到 98%；
 * 换台时节目图和文字向上滑走、新的从下面滑进来；播放 / 停止图标交叉缩放淡入。
 * [wide]：桌面宽屏（最宽 720、72 高）；手机两边各留 12、64 高。
 */
@Composable
fun PlayerBar(
    playerState: PlayerState,
    onTogglePlayback: () -> Unit,
    onClick: () -> Unit,
    onSwipeUp: (() -> Unit)? = null,
    drivingModeEnabled: Boolean = false,
    /** 直播时这一档已播出的比例（回听时按回听位置自己算）。 */
    liveProgress: Float? = null,
    /** 直播时的结束时间，如「〜23:00」（只在宽屏显示）。 */
    untilLabel: String? = null,
    /** 刚按下、还没查到节目时先显示的节目（首页列表里这个台正在播的）。 */
    fallbackProgram: ProgramEntry? = null,
    /** 下面没有分区导航时才让出系统导航栏的位置（有导航时由导航让）。 */
    applyNavigationBarPadding: Boolean = true,
    wide: Boolean = false,
    /** 连着听时第一行写话题名和第几档。 */
    heading: String? = null,
    /** 「2 / 13」：话题名长时截的是名字，这个一直看得见。 */
    headingCount: String? = null,
    /** 连着听时的「下一档」；没有时为 null。 */
    onNext: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val strings = appStrings()
    val palette = radikoPalette()
    val mode = playerState.mode
    val replay = mode is PlaybackMode.Timefree
    val background = if (replay) palette.replay else palette.stage
    val content = if (replay) palette.onReplay else palette.onStage
    val secondary = if (replay) palette.onReplay.copy(alpha = 0.94f) else palette.onStage2
    val station = playerState.currentStation
    val program = (mode as? PlaybackMode.Timefree)?.program ?: playerState.currentProgram ?: fallbackProgram
    val progress = when (mode) {
        is PlaybackMode.Timefree -> {
            val total = (mode.endAt - mode.startAt).inWholeMilliseconds
            if (total > 0) ((mode.position - mode.startAt).inWholeMilliseconds.toFloat() / total) else null
        }
        PlaybackMode.Live -> liveProgress
    }?.coerceIn(0f, 1f)

    val interactionSource = remember { MutableInteractionSource() }
    val hovered by interactionSource.collectIsHoveredAsState()
    val touch = touchMotion
    val pressed by if (touch) interactionSource.collectIsPressedForMotion() else interactionSource.collectIsPressedAsState()
    val scale = animateFloatAsState(
        targetValue = when {
            touch && pressed -> 0.98f
            hovered && wide -> 1.01f
            else -> 1f
        },
        animationSpec = when {
            touch -> if (pressed) tween(durationMillis = 120, easing = RadikoMotion.Ease) else RadikoMotion.pressRelease()
            else -> RadikoMotion.scale()
        },
        visibilityThreshold = RadikoMotion.ScaleThreshold,
        label = "player_bar_scale",
    )
    // 这次启动第一次出现时从屏幕底部弹上来（只在手机上）；从设置页回来等再次出现时不再弹。
    val rise = remember { Animatable(if (touch && !playerBarHasRisen) 1f else 0f) }
    LaunchedEffect(Unit) {
        playerBarHasRisen = true
        if (rise.value > 0f) rise.animateTo(0f, RadikoMotion.rise())
    }
    val shape = RoundedCornerShape(if (wide) 16.dp else 14.dp)
    val barHeight = when {
        drivingModeEnabled -> 80.dp
        wide -> 72.dp
        else -> 64.dp
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .then(if (applyNavigationBarPadding) Modifier.navigationBarsPadding() else Modifier)
            .padding(start = 12.dp, end = 12.dp, bottom = if (wide) 20.dp else if (applyNavigationBarPadding) 16.dp else 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .widthIn(max = 720.dp)
                .fillMaxWidth()
                .height(barHeight)
                .graphicsLayer { translationY = rise.value * (size.height + 40.dp.toPx()) }
                .scaled(scale)
                .shadow(elevation = 18.dp, shape = shape, ambientColor = palette.shadow, spotColor = palette.shadow)
                .clip(shape)
                .background(background)
                .edgeSwipeAction(
                    enabled = onSwipeUp != null && station != null,
                    direction = EdgeSwipeDirection.Up,
                    canTrigger = { true },
                    onTrigger = { onSwipeUp?.invoke() },
                )
                .hoverIfSupported(interactionSource)
                .clickable(interactionSource = interactionSource, indication = null, enabled = station != null) { onClick() },
        ) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = if (wide) 12.dp else 10.dp),
                horizontalArrangement = Arrangement.spacedBy(if (wide) 14.dp else 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val copy = BarCopy(
                    stationId = station?.id,
                    art = program?.imageUrl?.takeIf { station != null && it.isNotBlank() },
                    title = heading?.takeIf { station != null } ?: station?.let { "${it.name} · ${if (replay) strings.replayLabel else strings.liveLabel}" }
                        ?: strings.playerBarIdleTitle,
                    count = headingCount?.takeIf { station != null },
                    subtitle = program?.title?.takeIf { station != null } ?: strings.playerBarIdleSubtitle,
                )
                val copyContent: @Composable RowScope.(BarCopy) -> Unit = { shown ->
                    PlayerBarCopy(
                        copy = shown,
                        wide = wide,
                        drivingModeEnabled = drivingModeEnabled,
                        content = content,
                        secondary = secondary,
                    )
                }
                if (touch) {
                    AnimatedContent(
                        targetState = copy,
                        contentKey = { it.stationId },
                        transitionSpec = {
                            (fadeIn(tween(280, easing = RadikoMotion.Ease)) + slideInVertically(tween(280, easing = RadikoMotion.Ease)) { it / 6 }) togetherWith
                                (fadeOut(tween(140)) + slideOutVertically(tween(140)) { -it / 8 }) using SizeTransform(clip = false)
                        },
                        modifier = Modifier.weight(1f),
                        label = "player_bar_copy",
                    ) { shown ->
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(if (wide) 14.dp else 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            copyContent(shown)
                        }
                    }
                } else {
                    copyContent(copy)
                }
                if (wide && !replay && station != null && untilLabel != null) {
                    Text(text = untilLabel, style = playerTextStyle(12), color = secondary, maxLines = 1)
                }
                if (onNext != null) PlayerBarNext(content, onNext)
                PlayerBarButton(
                    playerState = playerState,
                    replay = replay,
                    background = content,
                    foreground = background,
                    size = if (wide || drivingModeEnabled) 44.dp else 40.dp,
                    onClick = onTogglePlayback,
                )
            }
            if (progress != null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .height(2.dp)
                        .background(content.copy(alpha = 0.18f)),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(progress)
                            .fillMaxHeight()
                            .background(content),
                    )
                }
            }
        }
    }
}

/** 播放条这次启动里是不是已经弹上来过。 */
private var playerBarHasRisen = false

/** 换台时一起换掉的那一块：节目图、「● 台名 · 直播」、节目名。 */
private data class BarCopy(
    val stationId: String?,
    val art: String?,
    val title: String,
    val count: String?,
    val subtitle: String,
)

@Composable
private fun RowScope.PlayerBarCopy(
    copy: BarCopy,
    wide: Boolean,
    drivingModeEnabled: Boolean,
    content: androidx.compose.ui.graphics.Color,
    secondary: androidx.compose.ui.graphics.Color,
) {
    if (copy.art != null) {
        AsyncImage(
            model = copy.art,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(width = if (wide) 85.dp else 76.dp, height = if (wide) 48.dp else 43.dp)
                .clip(RoundedCornerShape(6.dp)),
        )
    }
    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (copy.stationId != null) {
                Box(modifier = Modifier.size(6.dp).background(content, CircleShape))
            }
            Text(
                text = copy.title,
                style = playerTextStyle(if (drivingModeEnabled) 14 else 12),
                color = secondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            copy.count?.let { Text(it, style = playerTextStyle(if (drivingModeEnabled) 14 else 12), color = secondary, maxLines = 1) }
        }
        ScrollingText(
            text = copy.subtitle,
            style = playerTextStyle(if (drivingModeEnabled) 17 else if (wide) 15 else 14, FontWeight.SemiBold),
            color = content,
        )
    }
}

/** 连着听：跳到下一档。 */
@Composable
private fun PlayerBarNext(tint: androidx.compose.ui.graphics.Color, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val scale = animatedPressScale(interaction, hoverScale = 1.1f, pressScale = 0.9f)
    Box(
        modifier = Modifier.size(width = 34.dp, height = 44.dp).scaled(scale).hoverIfSupported(interaction).clickable(interactionSource = interaction, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(PlayerIcons.StepNext, contentDescription = discoverStrings().nextProgram, tint = tint, modifier = Modifier.size(22.dp)) }
}

/** 圆形停止 / 暂停 / 播放键：悬停放大到 106%，按下缩到 94%；手机上按下缩到 88%、松手弹回，图标交叉缩放淡入。 */
@Composable
private fun PlayerBarButton(
    playerState: PlayerState,
    replay: Boolean,
    background: androidx.compose.ui.graphics.Color,
    foreground: androidx.compose.ui.graphics.Color,
    size: androidx.compose.ui.unit.Dp,
    onClick: () -> Unit,
) {
    val strings = appStrings()
    val enabled = playerState.currentStation != null && !playerState.isLoading
    val interactionSource = remember { MutableInteractionSource() }
    val scale = animatedPressScale(interactionSource, hoverScale = 1.06f, pressScale = 0.94f, enabled = enabled)
    val label = when {
        playerState.isLoading -> strings.loading
        playerState.isPlaying && replay -> strings.pause
        playerState.isPlaying -> strings.stop
        else -> strings.play
    }
    Box(
        modifier = Modifier
            .size(size)
            .scaled(scale)
            .clip(CircleShape)
            .background(background.copy(alpha = if (enabled || playerState.isLoading) 1f else 0.72f))
            .hoverIfSupported(interactionSource)
            .clickable(interactionSource = interactionSource, indication = null, enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        when {
            playerState.isLoading -> CircularProgressIndicator(
                color = foreground,
                strokeWidth = 2.dp,
                modifier = Modifier.size(18.dp),
            )
            else -> GlyphSwap(
                icon = when {
                    playerState.isPlaying && replay -> PlayerIcons.Pause
                    playerState.isPlaying -> PlayerIcons.Stop
                    else -> PlayerIcons.Play
                },
            ) { icon ->
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = foreground,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

/** 播放键里的图标：手机上换图标时交叉缩放淡入（0.22 秒）；桌面直接换。 */
@Composable
internal fun <T> GlyphSwap(icon: T, content: @Composable (T) -> Unit) {
    if (!touchMotion) {
        content(icon)
        return
    }
    AnimatedContent(
        targetState = icon,
        transitionSpec = {
            (fadeIn(tween(220, easing = RadikoMotion.Ease)) + scaleIn(tween(220, easing = RadikoMotion.Ease), initialScale = 0.4f)) togetherWith
                (fadeOut(tween(220, easing = RadikoMotion.Ease)) + scaleOut(tween(220, easing = RadikoMotion.Ease), targetScale = 0.4f))
        },
        contentAlignment = Alignment.Center,
        label = "glyph_swap",
    ) { shown ->
        content(shown)
    }
}
