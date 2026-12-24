package com.radiko.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.radiko.platform.openUrl
import com.radiko.translate.TextFormat
import com.radiko.translate.translateStrings
import com.radiko.ui.theme.radikoPalette

/** 读全文（canvas ⑥ 第 4 块）：译文和原文切换。打开才翻，一行行出来；网址、投稿、话题收成下面几个按钮。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ReaderPage(text: ReaderText) {
    val palette = radikoPalette()
    val translate = rememberTranslate()
    val copy = translateStrings()
    val actions = LocalAppActions.current
    var picked by remember { mutableStateOf<Boolean?>(null) }
    val translated = translate.needed && translate.provider != null && (picked ?: translate.auto(text.kind))
    WantTexts(translate, translated, TextFormat.Text, text.title, text.lines)
    val waiting = translated && text.lines.any { translate.text(TextFormat.Text, it) == null && !translate.failed(TextFormat.Text, it) }
    Row(modifier = Modifier.fillMaxWidth().heightIn(min = 34.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(text.meta, style = playerTextStyle(13), color = palette.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (translate.needed) {
            SegmentedPills(
                options = listOf(true, false),
                selected = translated,
                onSelect = { value -> if (value && translate.provider == null) actions.openTranslateSettings() else picked = value },
                label = copy.textLanguage,
                text = { if (it) copy.translated else copy.original },
            )
        }
    }
    Text(text.title, style = playerTextStyle(20, FontWeight.Bold, 1.4f), color = palette.ink, modifier = Modifier.padding(top = 8.dp))
    Column(modifier = Modifier.padding(top = 6.dp)) {
        text.lines.forEach { line ->
            val found = if (translated) translate.text(TextFormat.Text, line)?.ifEmpty { null } else null
            // 日文先淡着，译文到了原地换上，高度平滑地变，下面的不跳。
            val ink by animateColorAsState(if (waiting && found == null) palette.ink3 else palette.ink, RadikoMotion.color(), label = "reader_line")
            Text(
                found ?: line,
                style = playerTextStyle(15, lineHeight = 1.8f),
                color = ink,
                modifier = Modifier.padding(top = 12.dp).fillMaxWidth().fadeInOnChange(found != null).animateContentSize(tween(durationMillis = 280, easing = RadikoMotion.EaseSlide)),
            )
        }
        SlideSwap(Unit.takeIf { waiting }) { Text(copy.translating, style = playerTextStyle(13), color = palette.ink2, modifier = Modifier.padding(top = 12.dp)) }
    }
    if (text.links.isNotEmpty()) {
        FlowRow(modifier = Modifier.padding(top = 24.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            text.links.forEach { link -> Pill(PlayerIcons.ExternalLink, link.label, onClick = { openUrl(link.url) }) }
        }
    }
}
