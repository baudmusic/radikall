package com.radiko.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.togetherWith
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import coil3.compose.AsyncImage
import com.radiko.i18n.appStrings
import com.radiko.subtitles.SubtitleDisplay
import com.radiko.subtitles.SubtitleStrings
import com.radiko.subtitles.engine.EngineStatus
import com.radiko.subtitles.subtitleStrings
import com.radiko.ui.theme.radikoPalette
import com.radiko.ui.viewmodel.RadikoAppGraph
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/*
 * 播放页上的字幕（canvas 第八轮）：
 * - SubtitlePanel：播放页里的一块。标题行写这一段在聊什么，右边放大和 ⋯。
 * - SubtitlePage：手机上放大以后占满一页，舞台收成一条。
 * - SubtitleWide：桌面右栏切到「字幕」。
 * - LiveSubtitlePrompt：直播时要自己打开。
 * 显示日文、中文还是都看，在 ⋯、整页字幕底下和设置里都能换，是同一个设置。
 */

/** 这一段是谁、在聊什么（来自章节）；没有章节时标题行只写「字幕」。 */
internal data class SubtitleTopic(val who: String, val title: String, val imageUrl: String? = null)

/** @param onExpand 放大：手机上是整页，桌面上切到右栏。为 null 时不出现。 */
@Composable
internal fun SubtitlePanel(
    source: SubtitleSource,
    topic: SubtitleTopic?,
    isPlaying: Boolean,
    isLoading: Boolean,
    onExpand: (() -> Unit)?,
    modifier: Modifier = Modifier,
    wide: Boolean = false,
) {
    val copy = subtitleStrings()
    val palette = radikoPalette()
    Column(modifier = modifier.fillMaxWidth()) {
        Row(modifier = Modifier.heightIn(min = 32.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            AnimatedContent(
                targetState = topic,
                contentKey = { it?.title },
                transitionSpec = { fadeIn(tween(durationMillis = 280, delayMillis = 80)) togetherWith fadeOut(tween(durationMillis = 160)) },
                contentAlignment = Alignment.CenterStart,
                modifier = Modifier.weight(1f),
                label = "subtitle_topic",
            ) { shown ->
                Text(
                    text = buildAnnotatedString {
                        withStyle(SpanStyle(color = palette.ink, fontWeight = FontWeight.SemiBold)) { append(shown?.who ?: copy.panelTitle) }
                        shown?.let { append(if (it.who.isEmpty()) it.title else "  ${it.title}") }
                    },
                    style = playerTextStyle(13),
                    color = palette.ink2,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            onExpand?.let { SubtitleIconButton(PlayerIcons.Expand, copy.expand, onClick = it) }
            SubtitleMenu(source)
        }
        SubtitleBoard(source, BoardSize.Inline, isPlaying, isLoading, Modifier.fillMaxWidth().height(if (wide) 168.dp else 212.dp))
        HorizontalDivider(thickness = 1.dp, color = palette.line, modifier = Modifier.padding(top = 14.dp))
    }
}

/** 整页字幕顶上那一条舞台：收起、节目图、节目名、播放键。 */
internal class SubtitleStage(
    val title: String,
    val subtitle: String,
    val imageUrl: String?,
    val colors: HeroColors,
    val replay: Boolean,
    val onTogglePlayback: () -> Unit,
    val scrubber: @Composable (Modifier) -> Unit,
)

/** 手机上放大的一页：盖满屏幕，从下面浮上来。 */
@Composable
internal fun SubtitlePage(
    visible: Boolean,
    source: SubtitleSource?,
    topic: SubtitleTopic?,
    stage: SubtitleStage,
    isPlaying: Boolean,
    isLoading: Boolean,
    onDismiss: () -> Unit,
) {
    BackLayer(open = visible && source != null, onClose = onDismiss)
    val rise = with(LocalDensity.current) { 40.dp.roundToPx() }
    AnimatedVisibility(
        visible = visible && source != null,
        enter = fadeIn(tween(420, easing = RadikoMotion.EaseSlide)) + slideInVertically(tween(420, easing = RadikoMotion.EaseSlide)) { rise },
        exit = fadeOut(tween(240, easing = RadikoMotion.Ease)) + slideOutVertically(tween(280, easing = RadikoMotion.EaseSlide)) { rise * 3 / 5 },
    ) {
        val copy = subtitleStrings()
        val palette = radikoPalette()
        // 收起的动画放完之前内容还在。
        var last by remember { mutableStateOf(source) }
        if (source != null) last = source
        val shown = last ?: return@AnimatedVisibility
        var music by remember { mutableStateOf(false) }
        val page by animateColorAsState(if (music && shown.live && !palette.isDark) LiveMusicPage else palette.page, tween(700, easing = RadikoMotion.Ease), label = "subtitle_page")
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(page)
                // 这一页盖在播放页上：点空白的地方不要点到下面去。
                .pointerInput(Unit) {},
        ) {
            Column(modifier = Modifier.fillMaxWidth().background(stage.colors.background).statusBarsPadding().padding(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 12.dp)) {
                StageRow(copy, stage, isPlaying, isLoading, onDismiss)
                stage.scrubber(Modifier.padding(top = 6.dp))
            }
            // 摘要出现、消失（放歌时没有）、换成下一段：淡过去，字幕跟着慢慢让开。
            SlideSwap(topic, kind = { it.title }) {
                Row(
                    modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    it.imageUrl?.let { url -> FaceCircle(url, 38.dp) }
                    Column {
                        if (it.who.isNotEmpty()) Text(it.who, style = playerTextStyle(13, FontWeight.SemiBold), color = palette.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(it.title, style = playerTextStyle(13), color = palette.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            SubtitleBoard(shown, BoardSize.Page, isPlaying, isLoading, Modifier.weight(1f).fillMaxWidth().padding(horizontal = 20.dp), onMusic = { music = it })
            Row(
                modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(start = 20.dp, end = 12.dp, top = 12.dp, bottom = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                DisplayPicker(copy)
                TextSizePill(copy)
                Spacer(Modifier.weight(1f))
                SubtitleMenu(shown, up = true, brief = true)
            }
        }
    }
}

@Composable
private fun StageRow(copy: SubtitleStrings, stage: SubtitleStage, isPlaying: Boolean, isLoading: Boolean, onDismiss: () -> Unit) {
    val strings = appStrings()
    val colors = stage.colors
    val haptic = rememberTouchHaptic()
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        HeaderIconButton(
            icon = PlayerIcons.ChevronDown,
            contentDescription = copy.collapse,
            onClick = onDismiss,
            tint = colors.ink,
            iconSize = 24.dp,
            hoverTint = colors.ink,
        )
        stage.imageUrl?.takeIf { it.isNotBlank() }?.let {
            AsyncImage(model = it, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.height(48.dp).widthIn(max = 84.dp).clip(RoundedCornerShape(6.dp)))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(stage.title, style = playerTextStyle(14, FontWeight.SemiBold), color = colors.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(stage.subtitle, style = playerTextStyle(12), color = colors.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        val interaction = remember { MutableInteractionSource() }
        val label = if (isLoading) strings.loading else if (!isPlaying) strings.play else if (stage.replay) strings.pause else strings.stop
        Box(
            modifier = Modifier
                .size(44.dp)
                .scaled(animatedPressScale(interaction, hoverScale = 1.06f, pressScale = 0.94f, enabled = !isLoading))
                .clip(CircleShape)
                .background(colors.playBackground)
                .hoverIfSupported(interaction)
                .clickable(interactionSource = interaction, indication = null, enabled = !isLoading, role = Role.Button) {
                    haptic()
                    stage.onTogglePlayback()
                }
                .semantics { contentDescription = label },
            contentAlignment = Alignment.Center,
        ) {
            if (isLoading) {
                CircularProgressIndicator(color = colors.playContent, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
            } else {
                Icon(if (!isPlaying) PlayerIcons.Play else if (stage.replay) PlayerIcons.Pause else PlayerIcons.Stop, contentDescription = null, tint = colors.playContent, modifier = Modifier.size(18.dp))
            }
        }
    }
}

/** 桌面右栏：放在「时间轴 / 字幕」切换的下面，右上角是选项。[compact]：窗口矮、栏又窄时，字小一点，选项收进 ⋯。 */
@Composable
internal fun SubtitleWide(
    source: SubtitleSource,
    isPlaying: Boolean,
    isLoading: Boolean,
    compact: Boolean,
    head: @Composable () -> Unit,
    foot: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    val copy = subtitleStrings()
    Column(modifier = modifier.fillMaxWidth()) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.weight(1f)) { head() }
            if (!compact) {
                DisplayPicker(copy)
                TextSizePill(copy)
            }
            SubtitleMenu(source, brief = !compact)
        }
        SubtitleBoard(source, if (compact) BoardSize.Column else BoardSize.Wide, isPlaying, isLoading, Modifier.weight(1f).fillMaxWidth().padding(top = 6.dp))
        HorizontalDivider(thickness = 1.dp, color = radikoPalette().line, modifier = Modifier.padding(top = 4.dp))
        foot()
    }
}

/** 桌面右栏的「时间轴 / 字幕」：和顶栏的分区一样，红点标当前。 */
@Composable
internal fun LogTabs(labels: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(30.dp)) {
        labels.forEachIndexed { index, label -> LogTab(label, chosen = index == selected) { onSelect(index) } }
    }
}

@Composable
private fun LogTab(label: String, chosen: Boolean, onClick: () -> Unit) {
    val palette = radikoPalette()
    val interaction = remember { MutableInteractionSource() }
    val dot by androidx.compose.animation.core.animateFloatAsState(if (chosen) 1f else 0f, RadikoMotion.knob(), label = "log_tab_dot")
    Row(
        modifier = Modifier
            .height(32.dp)
            .hoverIfSupported(interaction)
            .clickable(interactionSource = interaction, indication = null, role = Role.Tab, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(Modifier.size(6.dp).scaled(dot).background(palette.accent, CircleShape))
        Text(
            label,
            style = playerTextStyle(17, if (chosen) FontWeight.SemiBold else FontWeight.Normal),
            color = if (chosen) palette.ink else animatedHoverTint(interaction, rest = palette.ink2),
            maxLines = 1,
        )
    }
}

/** 日文 / 中文 / 都看。 */
@Composable
internal fun DisplayPicker(copy: SubtitleStrings, modifier: Modifier = Modifier) {
    val repository = remember { RadikoAppGraph.subtitleSettings }
    val settings by repository.state.collectAsState()
    SegmentedPills(
        options = SubtitleDisplay.entries,
        selected = settings.display,
        onSelect = { value -> repository.update { it.copy(display = value) } },
        label = copy.displayTitle,
        text = copy::display,
        modifier = modifier,
    )
}

@Composable
private fun TextSizePill(copy: SubtitleStrings) {
    val repository = remember { RadikoAppGraph.subtitleSettings }
    val settings by repository.state.collectAsState()
    SubtitlePill("${copy.textSize} ${copy.textSize(settings.textSize)}") { repository.update { it.copy(textSize = it.textSize.next) } }
}

@Composable
private fun SubtitleIconButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    val palette = radikoPalette()
    val interaction = remember { MutableInteractionSource() }
    val scale = animatedPressScale(interaction, hoverScale = 1.08f, pressScale = 0.9f)
    Box(
        modifier = Modifier
            .size(36.dp)
            .scaled(scale)
            .hoverIfSupported(interaction)
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { Icon(icon, contentDescription = null, tint = animatedHoverTint(interaction, rest = palette.ink2, hover = palette.info), modifier = Modifier.size(20.dp)) }
}

/** ⋯：日文 / 中文 / 都看、字号、诊断、关闭字幕。平时用不到的都收在这里；旁边已经有前两个按钮时（[brief]）不再重复。 */
@Composable
internal fun SubtitleMenu(source: SubtitleSource, up: Boolean = false, brief: Boolean = false) {
    val copy = subtitleStrings()
    val palette = radikoPalette()
    val repository = remember { RadikoAppGraph.subtitleSettings }
    val settings by repository.state.collectAsState()
    var open by remember { mutableStateOf(false) }
    var diagnosing by remember { mutableStateOf(false) }
    Box {
        SubtitleIconButton(PlayerIcons.More, copy.options) { open = !open }
        if (open) {
            val gap = with(LocalDensity.current) { 40.dp.roundToPx() }
            Popup(
                alignment = if (up) Alignment.BottomEnd else Alignment.TopEnd,
                offset = IntOffset(0, if (up) -gap else gap),
                onDismissRequest = { open = false },
                properties = PopupProperties(focusable = true),
            ) {
                Column(
                    modifier = Modifier
                        .padding(8.dp)
                        .appear()
                        .shadow(12.dp, RoundedCornerShape(14.dp), ambientColor = palette.shadow, spotColor = palette.shadow)
                        .background(palette.page, RoundedCornerShape(14.dp))
                        .border(1.dp, palette.lineStrong, RoundedCornerShape(14.dp))
                        .clip(RoundedCornerShape(14.dp))
                        .widthIn(min = 190.dp, max = 260.dp),
                ) {
                    if (!brief) {
                        SubtitleDisplay.entries.forEach { value ->
                            MenuItem(copy.display(value), checked = settings.display == value) { repository.update { it.copy(display = value) } }
                        }
                        MenuItem(copy.textSize, note = copy.textSize(settings.textSize)) { repository.update { it.copy(textSize = it.textSize.next) } }
                    }
                    MenuItem(copy.diagnostics) {
                        open = false
                        diagnosing = true
                    }
                    MenuItem(copy.close) {
                        open = false
                        source.onClose()
                    }
                }
            }
        }
    }
    if (diagnosing) SubtitleDiagnosticsCard(copy, source) { diagnosing = false }
}

@Composable
private fun MenuItem(text: String, checked: Boolean = false, note: String? = null, onClick: () -> Unit) {
    val palette = radikoPalette()
    val interaction = remember { MutableInteractionSource() }
    Row(
        modifier = Modifier
            .widthIn(min = 190.dp)
            .height(44.dp)
            .hoverIfSupported(interaction)
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        Text(text, style = playerTextStyle(14), color = animatedHoverTint(interaction, rest = palette.ink), maxLines = 1, modifier = Modifier.weight(1f, fill = false).widthIn(min = 100.dp))
        note?.let { Text(it, style = playerTextStyle(13), color = palette.ink2) }
        if (checked) Icon(PlayerIcons.Check, contentDescription = null, tint = palette.accent, modifier = Modifier.size(18.dp))
    }
}

/** 诊断：出问题时看、复制给开发者。 */
@Composable
private fun SubtitleDiagnosticsCard(copy: SubtitleStrings, source: SubtitleSource, onDismiss: () -> Unit) {
    val palette = radikoPalette()
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val snapshot by source.snapshot.collectAsState()
    var lines by remember { mutableStateOf(emptyList<String>()) }
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(source) {
        while (true) {
            lines = source.summary()
            delay(1_000)
        }
    }
    LaunchedEffect(copied) {
        if (copied) {
            delay(2_400)
            copied = false
        }
    }
    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .widthIn(max = 480.dp)
                .background(palette.page, RoundedCornerShape(16.dp))
                .border(1.dp, palette.lineStrong, RoundedCornerShape(16.dp))
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(copy.diagnostics, style = playerTextStyle(16, FontWeight.SemiBold), color = palette.ink, modifier = Modifier.weight(1f))
                SwapLink(copy.closeDiagnostics, onClick = onDismiss)
            }
            Column(modifier = Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                lines.forEach { Text(it, style = playerTextStyle(12, lineHeight = 1.7f), color = palette.ink2) }
                val detail = (snapshot?.status as? EngineStatus.Failed)?.problem?.detail ?: snapshot?.translateProblem?.detail
                detail?.let { Text(it, style = playerTextStyle(12, lineHeight = 1.7f), color = palette.accent) }
            }
            SettingsButton(if (copied) copy.copied else copy.copyReport) {
                scope.launch {
                    source.report()?.let {
                        clipboard.setText(AnnotatedString(it))
                        copied = true
                    }
                }
            }
        }
    }
}

/**
 * 直播时字幕不自动开：声音要跟着再晚一点，而且直播一开就是几个小时，费用一直在走。在这里点一下才开，只管这次启动。
 */
@Composable
internal fun LiveSubtitlePrompt(modifier: Modifier = Modifier, onOpen: () -> Unit) {
    val copy = subtitleStrings()
    val palette = radikoPalette()
    Column(modifier = modifier.fillMaxWidth()) {
        Text(copy.liveTitle, style = playerTextStyle(17, FontWeight.SemiBold), color = palette.ink)
        Text(copy.liveNote, style = playerTextStyle(13, lineHeight = 1.6f), color = palette.ink2, modifier = Modifier.padding(top = 4.dp, bottom = 14.dp))
        SubtitlePill(copy.liveOpen, strong = true, onClick = onOpen)
        HorizontalDivider(thickness = 1.dp, color = palette.line, modifier = Modifier.padding(top = 18.dp))
    }
}
