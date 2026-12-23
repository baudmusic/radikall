package com.radiko.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.radiko.platform.KeepScreenOn
import com.radiko.subtitles.SubtitleStrings
import com.radiko.subtitles.engine.Cue
import com.radiko.subtitles.engine.EngineStatus
import com.radiko.subtitles.engine.SubtitleSnapshot
import com.radiko.subtitles.engine.ZhState
import com.radiko.subtitles.subtitleStrings
import com.radiko.ui.theme.radikoPalette
import com.radiko.ui.viewmodel.RadikoAppGraph
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** 一句结束后、下一句还没到时，最多再留这么久（不闪）。 */
private const val HOLD_MS = 1500L

/** 每隔这么久看一次播放位置。 */
private const val TICK_MS = 200L

/** 字幕区域现在显示什么。只有它变了才重组，不跟着播放位置每 0.2 秒重组一次。 */
private data class SubtitleView(
    val cue: Cue? = null,
    val previous: Cue? = null,
    val note: Note? = null,
) {
    enum class Note { Music, Waiting, Failed }
}

private fun SubtitleSnapshot.viewAt(position: Long): SubtitleView {
    val found = lookup(position)
    var cue = found.cue
    var previous = found.previous
    if (cue == null && previous != null && position - previous.end < HOLD_MS && !found.music) {
        cue = previous
        previous = null
    }
    val note = when {
        cue != null -> null
        found.music -> SubtitleView.Note.Music
        !found.covered && status !is EngineStatus.Failed -> SubtitleView.Note.Waiting
        found.failed -> SubtitleView.Note.Failed
        else -> null
    }
    return SubtitleView(cue, previous, note)
}

/**
 * 播放页上的字幕（回听、打开了字幕时才有；直播时要在播放页上另外打开，见 [LiveSubtitlePrompt]），放在舞台下面、简介上面，和 Web 端一样：
 * 日文小字在上、中文大字在下，前一句淡一点留在上面；跳过的音乐段显示「♪」，还没转写到的地方显示「正在转写」。
 * 没有色块，和简介、日志一样用细线分隔。在屏幕上、又在播放时保持常亮。
 *
 * @param onClose 「关闭字幕」。不传就关掉设置里的开关；直播时只关这一次的直播字幕。
 */
@Composable
internal fun SubtitlePanel(isPlaying: Boolean, modifier: Modifier = Modifier, onClose: (() -> Unit)? = null) {
    val controller = remember { RadikoAppGraph.subtitleController }
    val repository = remember { RadikoAppGraph.subtitleSettings }
    val settings by repository.state.collectAsState()
    val snapshot by controller.snapshot.collectAsState()
    val copy = subtitleStrings()
    val palette = radikoPalette()
    var view by remember { mutableStateOf(SubtitleView()) }
    var diagnosticsOpen by remember { mutableStateOf(false) }

    LaunchedEffect(snapshot) {
        val current = snapshot
        while (current != null) {
            controller.position()?.let { view = current.viewAt(it) }
            delay(TICK_MS)
        }
        view = SubtitleView()
    }
    val visible by controller.visible.collectAsState()
    KeepScreenOn(enabled = isPlaying && visible)

    val status = snapshot?.status
    val failed = status as? EngineStatus.Failed
    // 转写正常、只是翻译出了问题：状态那一行改说这个，字幕先显示日文。
    val translateProblem = snapshot?.translateProblem.takeIf { failed == null }

    Column(modifier = modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PanelTitle(copy.panelTitle)
            Text(
                text = translateProblem?.let { copy.translateProblem(copy.problem(it)) } ?: status.label(copy),
                style = playerTextStyle(12),
                color = if (failed != null || translateProblem != null) palette.accent else palette.ink2,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            PanelLink(copy.diagnostics, highlighted = diagnosticsOpen) { diagnosticsOpen = !diagnosticsOpen }
            PanelLink(copy.close) { if (onClose != null) onClose() else repository.update { it.copy(enabled = false) } }
        }

        // 高度留够两行，换句时下面的内容不跳。
        Column(
            modifier = Modifier.fillMaxWidth().padding(top = 12.dp).heightIn(min = 104.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.Bottom),
        ) {
            view.previous?.let {
                Text(it.zh ?: it.ja, style = playerTextStyle(13, lineHeight = 1.6f), color = palette.ink3, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            val cue = view.cue
            if (cue != null) {
                Column(modifier = Modifier.fadeInOnChange(cue.id), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (settings.showJapanese) Text(cue.ja, style = playerTextStyle(13, lineHeight = 1.6f), color = palette.ink2)
                    // 只看中文、中文又没翻出来时，先用日文顶着。
                    val zh = cue.zh ?: if (!settings.showJapanese) cue.ja else if (cue.zhState == ZhState.Failed) null else "…"
                    zh?.let { Text(it, style = playerTextStyle(19, FontWeight.Medium, lineHeight = 1.5f), color = palette.ink) }
                }
            }
            val note = when (view.note) {
                SubtitleView.Note.Music -> copy.music
                SubtitleView.Note.Waiting -> copy.waiting.takeIf { snapshot != null }
                SubtitleView.Note.Failed -> copy.chunkFailed
                null -> null
            }
            note?.let { Text(it, style = playerTextStyle(14), color = palette.ink2, modifier = Modifier.fadeInOnChange(it)) }
        }

        AnimatedVisibility(
            visible = diagnosticsOpen,
            enter = expandVertically(tween(durationMillis = 320, easing = RadikoMotion.Ease)) + fadeIn(tween(durationMillis = 240)),
            exit = shrinkVertically(tween(durationMillis = 320, easing = RadikoMotion.Ease)) + fadeOut(tween(durationMillis = 160)),
        ) {
            Diagnostics(copy, problemDetail = failed?.problem?.detail ?: translateProblem?.detail)
        }
        HorizontalDivider(thickness = 1.dp, color = palette.line, modifier = Modifier.padding(top = 18.dp))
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
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) { PanelTitle(copy.liveTitle) }
                Text(copy.liveNote, style = playerTextStyle(13, lineHeight = 1.6f), color = palette.ink2)
            }
            SettingsButton(copy.liveOpen, onOpen)
        }
        HorizontalDivider(thickness = 1.dp, color = palette.line, modifier = Modifier.padding(top = 18.dp))
    }
}

/** 标题和旁边的「Beta」。放在调用方的 Row 里。 */
@Composable
private fun PanelTitle(text: String) {
    val palette = radikoPalette()
    Text(text, style = playerTextStyle(17, FontWeight.SemiBold), color = palette.ink)
    Text(
        text = "Beta",
        style = playerTextStyle(11, FontWeight.Medium, lineHeight = 1.3f),
        color = palette.accent,
        modifier = Modifier.border(1.dp, palette.accent, RoundedCornerShape(9.dp)).padding(horizontal = 7.dp, vertical = 1.dp),
    )
}

/** 几行摘要、「复制诊断报告」、要不要显示日文。 */
@Composable
private fun Diagnostics(copy: SubtitleStrings, problemDetail: String?) {
    val controller = remember { RadikoAppGraph.subtitleController }
    val repository = remember { RadikoAppGraph.subtitleSettings }
    val settings by repository.state.collectAsState()
    val palette = radikoPalette()
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    var lines by remember { mutableStateOf(emptyList<String>()) }
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        while (true) {
            lines = controller.diagnosticsSummary()
            delay(1_000)
        }
    }
    LaunchedEffect(copied) {
        if (copied) {
            delay(2_400)
            copied = false
        }
    }
    Column(modifier = Modifier.fillMaxWidth().padding(top = 14.dp)) {
        HorizontalDivider(thickness = 1.dp, color = palette.line, modifier = Modifier.padding(bottom = 12.dp))
        lines.forEach { Text(it, style = playerTextStyle(12, lineHeight = 1.7f), color = palette.ink2) }
        problemDetail?.let { Text(it, style = playerTextStyle(12, lineHeight = 1.7f), color = palette.accent) }
        Row(
            modifier = Modifier.padding(top = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            SettingsButton(if (copied) copy.copied else copy.copyReport) {
                scope.launch {
                    controller.diagnosticsReport()?.let {
                        clipboard.setText(AnnotatedString(it))
                        copied = true
                    }
                }
            }
            Text(copy.showJapanese, style = playerTextStyle(12), color = palette.ink2)
            SettingsSwitch(
                checked = settings.showJapanese,
                onCheckedChange = { on -> repository.update { it.copy(showJapanese = on) } },
                label = copy.showJapanese,
            )
        }
    }
}

@Composable
private fun PanelLink(text: String, highlighted: Boolean = false, onClick: () -> Unit) {
    val palette = radikoPalette()
    val interaction = remember { MutableInteractionSource() }
    Text(
        text = text,
        style = playerTextStyle(12),
        color = animatedHoverTint(interaction, rest = if (highlighted) palette.info else palette.ink2, hover = palette.info),
        maxLines = 1,
        modifier = Modifier
            .hoverIfSupported(interaction)
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)
            .padding(vertical = 8.dp),
    )
}

private fun EngineStatus?.label(copy: SubtitleStrings): String = when (this) {
    null, EngineStatus.Starting -> copy.starting
    EngineStatus.Working -> copy.working
    is EngineStatus.Ahead -> copy.ahead("${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}")
    EngineStatus.Live -> copy.live
    EngineStatus.Paused -> copy.paused
    EngineStatus.Done -> copy.done
    is EngineStatus.Failed -> copy.problem(problem)
}
