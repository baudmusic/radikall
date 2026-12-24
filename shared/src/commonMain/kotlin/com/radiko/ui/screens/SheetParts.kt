package com.radiko.ui.screens

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.radiko.program.TIMEFREE_PAST_DAYS
import com.radiko.program.programLinks
import com.radiko.program.programParagraphs
import com.radiko.subtitles.TranslateKind
import com.radiko.translate.TextFormat
import com.radiko.ui.theme.radikoPalette

/** 折叠起来的一段最多看得到这么多字的日文：先翻这几行，其余的「读全文」时再翻（译文按行记着，不会翻两遍）。 */
internal const val EXCERPT_CHARS = 150

/** 开头几行，够 [chars] 个字为止。 */
internal fun firstLines(lines: List<String>, chars: Int): List<String> {
    var size = 0
    val end = lines.indexOfFirst { line -> size += line.length; size >= chars }
    return if (end < 0) lines else lines.take(end + 1)
}

/** 这几行的译文；没翻齐、不用翻时为 null。 */
internal fun translatedLines(translate: Translate, on: Boolean, lines: List<String>): List<String>? {
    // 全都没翻成，等于没翻。
    if (!on || lines.isEmpty() || lines.all { translate.text(TextFormat.Text, it) == null }) return null
    return lines.map { translate.text(TextFormat.Text, it) ?: if (translate.failed(TextFormat.Text, it)) it else return null }
}

/** 折叠成三行的一段文字，日文或者译文；「读全文」由外面放。译文到了换上去，高度平滑地变。 */
@Composable
internal fun Excerpt(translate: Translate, kind: TranslateKind, context: String, lines: List<String>, modifier: Modifier = Modifier, style: TextStyle = playerTextStyle(14, lineHeight = 1.7f), color: Color = radikoPalette().ink) {
    val on = translate.auto(kind)
    val shown = remember(lines) { firstLines(lines, EXCERPT_CHARS) }
    WantTexts(translate, on, TextFormat.Text, context, shown)
    val translated = translatedLines(translate, on, shown)
    Text(
        text = (translated ?: shown).joinToString("\n"),
        style = style,
        color = color,
        maxLines = 3,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier.fadeInOnChange(translated != null).animateContentSize(tween(durationMillis = 280, easing = RadikoMotion.EaseSlide)),
    )
}

/** 蓝色的文字按钮：「读全文」「全部 12 ›」「收起」。 */
@Composable
internal fun TextLink(text: String, modifier: Modifier = Modifier, icon: ImageVector? = null, trailing: ImageVector? = null, size: Int = 14, height: Dp = 34.dp, color: Color = radikoPalette().info, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val ink = animatedHoverTint(interaction, rest = color)
    Row(
        modifier = modifier
            .height(height)
            .hoverIfSupported(interaction)
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        icon?.let { Icon(it, contentDescription = null, tint = ink, modifier = Modifier.size(15.dp)) }
        Text(text, style = playerTextStyle(size, FontWeight.Medium), color = ink, maxLines = 1)
        trailing?.let { Icon(it, contentDescription = null, tint = ink, modifier = Modifier.size(14.dp)) }
    }
}

/** 一个日期：点了回听（▶）、听直播，或者还没播的设提醒（铃铛，不画框）。 */
@Composable
internal fun DateChip(icon: ImageVector, text: String, label: String, onClick: () -> Unit, plain: Boolean = false, live: Boolean = false, note: String? = null) {
    val palette = radikoPalette()
    val haptic = rememberTouchHaptic()
    val interaction = remember { MutableInteractionSource() }
    val scale = animatedPressScale(interaction, hoverScale = 1.03f, pressScale = 0.94f)
    val ink = if (plain || live) palette.info else palette.ink
    Row(
        modifier = Modifier
            .height(32.dp)
            .scaled(scale)
            .then(if (plain) Modifier else Modifier.border(1.dp, if (live) palette.info else palette.lineStrong, RoundedCornerShape(16.dp)))
            .hoverIfSupported(interaction)
            .clickable(interactionSource = interaction, indication = null, role = Role.Button) {
                haptic()
                onClick()
            }
            .semantics { contentDescription = label }
            .padding(horizontal = if (plain) 0.dp else 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Icon(icon, contentDescription = null, tint = ink, modifier = Modifier.size(if (plain) 14.dp else 11.dp))
        Text(text, style = playerTextStyle(12.5f.sp, FontWeight.Medium), color = ink, maxLines = 1)
        note?.let { Text(it, style = playerTextStyle(12.5f.sp), color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 180.dp)) }
    }
}

/** 圆形的人物照。没有照片时写名字的第一个字，细框、不垫灰底。 */
@Composable
internal fun Face(name: String, imageUrl: String?, size: Dp, modifier: Modifier = Modifier) {
    val palette = radikoPalette()
    var failed by remember(imageUrl) { mutableStateOf(false) }
    Box(modifier = modifier.size(size).clip(CircleShape).border(1.dp, palette.lineStrong, CircleShape), contentAlignment = Alignment.Center) {
        if (imageUrl != null && !failed) {
            AsyncImage(
                model = imageUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                alignment = androidx.compose.ui.BiasAlignment(0f, -0.64f),
                onError = { failed = true },
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Text(name.trim().take(1), style = playerTextStyle((size.value * 0.35f).sp, FontWeight.Medium), color = palette.ink2)
        }
    }
}

/** 一格是一个还能听的播出日，过一天空一格。 */
@Composable
internal fun DayBlocks(days: Int, color: Color = radikoPalette().ink) {
    val edge = radikoPalette().lineStrong
    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        repeat(TIMEFREE_PAST_DAYS + 1) { index ->
            Box(Modifier.size(8.dp).then(if (index < days) Modifier.background(color) else Modifier.border(1.dp, edge)))
        }
    }
}

/** 一次播出的介绍按行：radiko 登记的两段合起来才全。 */
internal fun com.radiko.content.ProgramRecord.lines(): List<String> = programParagraphs(summary, description)

internal fun com.radiko.content.ProgramRecord?.links(website: String?, copy: com.radiko.translate.TranslateStrings) =
    programLinks(website, copy.officialSite, copy.contact, this?.summary, this?.description)
