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
import androidx.compose.foundation.layout.heightIn
import com.radiko.i18n.appStrings
import com.radiko.program.broadcastClock
import com.radiko.program.broadcastDayKey
import com.radiko.program.programLinks
import com.radiko.program.programParagraphs
import com.radiko.subtitles.TranslateKind
import com.radiko.translate.translateStrings
import com.radiko.platform.openUrl
import com.radiko.station.ProgramEntry
import com.radiko.ui.theme.radikoPalette

/**
 * 关于本节目：折叠成三行，开着「译」时是译文。全文另开一页读，不把下面的时间轴往下推；网站、收藏、每一期在节目主页里。
 */
@Composable
internal fun AboutProgram(
    program: ProgramEntry?,
    modifier: Modifier = Modifier,
    /** 简介还在取（从搜索、「我的」进来的回听，要等节目表）：先留着手上的，不说「暂无节目介绍」。 */
    pending: Boolean = false,
) {
    val strings = appStrings()
    val copy = translateStrings()
    val palette = radikoPalette()
    val app = LocalAppActions.current
    val translate = rememberTranslate()
    // 换了一档、完整的简介还在取：先留着上一次的，取到了一次换掉。
    var held by remember { mutableStateOf<ProgramEntry?>(null) }
    if (!pending) held = program
    val shown = held
    val lines = remember(shown) { programParagraphs(shown?.description, shown?.info) }
    Column(modifier = modifier.fillMaxWidth()) {
        Row(modifier = Modifier.fillMaxWidth().heightIn(min = 32.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(strings.aboutProgramTitle, style = playerTextStyle(17, FontWeight.SemiBold), color = palette.ink, modifier = Modifier.weight(1f))
            if (lines.isNotEmpty()) TranslateButton(translate, TranslateKind.About)
        }
        SlideSwap(lines.takeIf { it.isNotEmpty() || !pending }, Modifier.padding(top = 6.dp)) { text ->
            if (text.isEmpty()) Text(strings.noProgramDetails, style = playerTextStyle(14, lineHeight = 1.8f), color = palette.ink2)
            else Excerpt(translate, TranslateKind.About, shown?.title.orEmpty(), text, Modifier.fillMaxWidth(), style = playerTextStyle(14, lineHeight = 1.8f))
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            if (lines.isNotEmpty() && shown != null) {
                val (day, clock) = dayAndClock(shown.startAt)
                TextLink(copy.readFull, height = 40.dp) {
                    app.openReader(
                        ReaderText(
                            kind = TranslateKind.About,
                            title = shown.title,
                            meta = "$day $clock–${broadcastClock(shown.endAt, broadcastDayKey(shown.startAt))}",
                            lines = lines,
                            links = programLinks(shown.url, copy.officialSite, copy.contact, shown.description, shown.info),
                        ),
                    )
                }
            } else {
                Spacer(Modifier)
            }
            program?.let { TextLink(copy.programHome, trailing = PlayerIcons.ChevronRight, height = 40.dp) { app.openProgram(it.toDetailTarget()) } }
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
