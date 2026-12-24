package com.radiko.ui.screens

import com.radiko.ui.viewmodel.RadikoAppGraph
import com.radiko.library.FavoriteProgram
import androidx.compose.runtime.collectAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.draw.alpha
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.radiko.i18n.appStrings
import com.radiko.platform.openUrl
import com.radiko.station.ProgramEntry
import com.radiko.ui.theme.radikoPalette

/**
 * 关于本节目：简介默认 3 行，超出时可以展开；有节目网站时右边是「节目网站 ↗」。
 *
 * @param scrollable 桌面宽屏里调用方会限制它的最大高度（中间一栏的一部分）：展开全文后简介在自己里面滚动，
 * 标题和「收起」一直看得到，下面的日志也不会被挤没。
 */
@Composable
internal fun AboutProgram(
    program: ProgramEntry?,
    modifier: Modifier = Modifier,
    wide: Boolean = false,
    scrollable: Boolean = false,
    /** 简介还在取（从搜索、「我的」进来的回听，要等节目表）：先空着，不说「暂无节目介绍」。 */
    pending: Boolean = false,
    /** 节目详情里标题用小节标题（SectionHead）、收藏用上面的胶囊：这里都不再画。 */
    showTitle: Boolean = true,
    showFavorite: Boolean = true,
) {
    val strings = appStrings()
    val palette = radikoPalette()
    val about = remember(program) { programAboutText(program) }
    var expanded by remember(program?.stationId, program?.startAt) { mutableStateOf(false) }
    var overflows by remember { mutableStateOf(false) }
    val textScroll = rememberScrollState()
    val url = program?.url?.takeIf { it.isNotBlank() }

    Column(modifier = modifier.fillMaxWidth()) {
        if (showTitle) Text(strings.aboutProgramTitle, style = playerTextStyle(17, FontWeight.SemiBold), color = palette.ink)
        val body = about.ifBlank { if (pending) "" else strings.noProgramDetails }
        // 简介取到（或者换了一档）时淡过去，高度一起滑。
        AnimatedContent(
            targetState = body,
            transitionSpec = {
                (fadeIn(tween(durationMillis = 280, delayMillis = 80)) togetherWith fadeOut(tween(durationMillis = 160)))
                    .using(SizeTransform(clip = true) { _, _ -> tween(durationMillis = 420, easing = RadikoMotion.EaseSlide) })
            },
            contentAlignment = Alignment.TopStart,
            modifier = Modifier
                .padding(top = if (wide) 8.dp else 10.dp)
                .then(if (scrollable) Modifier.weight(1f, fill = false) else Modifier),
            label = "about_program",
        ) { shown ->
            Text(
                text = shown,
                style = playerTextStyle(14, lineHeight = 1.8f),
                color = if (about.isBlank()) palette.ink2 else palette.ink,
                maxLines = if (expanded) Int.MAX_VALUE else 3,
                overflow = TextOverflow.Ellipsis,
                onTextLayout = { layout -> if (!expanded && shown == body) overflows = layout.hasVisualOverflow },
                modifier = Modifier
                    .fillMaxWidth()
                    // 展开 / 收起时高度 0.32 秒过渡，不再一下子跳开。
                    .animateContentSize(animationSpec = tween(durationMillis = 320, easing = RadikoMotion.Ease))
                    .then(if (scrollable) Modifier.verticalScroll(textScroll) else Modifier),
            )
        }
        if (overflows || expanded || url != null || (showFavorite && program != null)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = if (wide) Arrangement.spacedBy(20.dp) else Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (overflows || expanded) {
                    TextAction(
                        text = if (expanded) strings.collapse else strings.readMore,
                        height = if (wide) 40.dp else 44.dp,
                        onClick = { expanded = !expanded },
                    )
                } else {
                    Spacer(Modifier)
                }
                if (showFavorite) program?.let { FavoriteProgramAction(it, height = if (wide) 40.dp else 44.dp) }
                url?.let {
                    TextAction(
                        text = strings.programWebsite,
                        icon = PlayerIcons.ExternalLink,
                        height = if (wide) 40.dp else 44.dp,
                        onClick = { openUrl(it) },
                    )
                }
            }
        }
    }
}

/** 页面里蓝色（info）的文字按钮：「展开全文」「节目网站 ↗」「完整节目表 ›」。 */
@Composable
internal fun TextAction(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    height: Dp = 44.dp,
    textSize: Int = 14,
) {
    val color = radikoPalette().info
    val interactionSource = remember { MutableInteractionSource() }
    val alpha = animatedHoverAlpha(interactionSource)
    Row(
        modifier = modifier
            .height(height)
            .alpha(alpha)
            .hoverIfSupported(interactionSource)
            .clickable(interactionSource = interactionSource, indication = null, role = Role.Button, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(text, style = playerTextStyle(textSize, FontWeight.Medium), color = color)
        icon?.let { Icon(it, contentDescription = null, tint = color, modifier = Modifier.size(16.dp)) }
    }
}

/** 「☆ 收藏这档节目」：收藏后韓紅花实心星（「我的」→ 收藏的节目，可以设每周开播提醒）。 */
@Composable
private fun FavoriteProgramAction(program: ProgramEntry, height: Dp) {
    val strings = appStrings()
    val palette = radikoPalette()
    val library = remember { RadikoAppGraph.libraryRepository }
    val state by library.state.collectAsState()
    val favorite = state.favoritePrograms.any { it.stationId == program.stationId && it.title == program.title }
    val pop by animateFloatAsState(if (favorite) 1f else 0.85f, RadikoMotion.pop(), label = "program_star")
    val interaction = remember { MutableInteractionSource() }
    val alpha = animatedHoverAlpha(interaction)
    Row(
        modifier = Modifier
            .height(height)
            .alpha(alpha)
            .hoverIfSupported(interaction)
            .clickable(interactionSource = interaction, indication = null, role = Role.Button) {
                library.toggleFavoriteProgram(
                    FavoriteProgram(program.stationId, program.title, program.performer.orEmpty(), program.startAt, program.endAt, program.imageUrl),
                )
            },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        val color = if (favorite) palette.accent else palette.info
        Icon(if (favorite) PlayerIcons.StarFilled else PlayerIcons.Star, contentDescription = null, tint = color, modifier = Modifier.size(16.dp).scaled(if (favorite) pop else 1f))
        Text(if (favorite) strings.favoriteProgramDone else strings.favoriteProgramAction, style = playerTextStyle(14, FontWeight.Medium), color = color)
    }
}
