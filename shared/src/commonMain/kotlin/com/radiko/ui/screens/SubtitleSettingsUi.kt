package com.radiko.ui.screens

import com.radiko.translate.translationTarget
import com.radiko.translate.translateStrings
import com.radiko.subtitles.autoTranslates
import com.radiko.subtitles.TranslateKind
import com.radiko.subtitles.SubtitleDisplay
import com.radiko.settings.AppLanguage
import androidx.compose.foundation.layout.size
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.clip
import androidx.compose.material3.Icon
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.clickable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.radiko.platform.openUrl
import com.radiko.subtitles.ASR_MODEL
import com.radiko.subtitles.CustomEndpoint
import com.radiko.subtitles.KeyShape
import com.radiko.subtitles.MT_MODEL
import com.radiko.subtitles.SubtitleSettings
import com.radiko.subtitles.SubtitleStrings
import com.radiko.subtitles.SubtitleUsage
import com.radiko.subtitles.engine.KeyCheck
import com.radiko.subtitles.engine.SelfTestResult
import com.radiko.subtitles.engine.SelfTestStage
import com.radiko.subtitles.fixed
import com.radiko.subtitles.hostOf
import com.radiko.subtitles.normalizeKey
import com.radiko.subtitles.providers
import com.radiko.ui.theme.radikoPalette
import com.radiko.ui.viewmodel.RadikoAppGraph
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.datetime.Instant
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime

private const val KEY_URL = "https://cloud.siliconflow.cn/account/ak"
private const val CONSOLE_URL = "https://cloud.siliconflow.cn/"

/** 输入框、结果这些最宽多少。 */
private val ControlMaxWidth = 420.dp

/** 原生版里已经能翻的几类；别的跟着后面几批功能一起加。 */
private val NATIVE_TRANSLATE_KINDS = listOf(TranslateKind.Timeline, TranslateKind.About, TranslateKind.Episode, TranslateKind.Bio, TranslateKind.Discover)

/** 设置里「字幕与翻译（Beta）」的各行，内容和顺序跟 Web 端一样（spec 第 8 节）。 */
internal fun subtitleSettingsRows(copy: SubtitleStrings, settings: SubtitleSettings, stacked: Boolean, language: AppLanguage): List<@Composable () -> Unit> {
    val repository = RadikoAppGraph.subtitleSettings
    val ready = settings.providers().ready
    return listOfNotNull(
        {
            SettingsRow(title = copy.switchTitle, subtitle = if (ready) copy.switchSubtitle else copy.needKey) {
                SettingsSwitch(
                    checked = settings.enabled,
                    onCheckedChange = { on -> repository.update { it.copy(enabled = on) } },
                    label = copy.switchTitle,
                )
            }
        },
        {
            SettingsRow(title = copy.displayTitle, stacked = stacked) {
                SettingsSegmented(
                    options = SubtitleDisplay.entries.map { copy.display(it) to (settings.display == it) },
                    onSelect = { index -> repository.update { it.copy(display = SubtitleDisplay.entries[index]) } },
                )
            }
        },
        // 界面是日文时不用翻，没有这一行。
        if (language.translationTarget == null) null else ({ AutoTranslateRow(settings) }),
        { KeyRow(copy, settings) },
        { MoreRow(copy, settings) },
    )
}

/** 自动翻译哪几类：一行勾选，和页面上的「译」是同一个开关。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AutoTranslateRow(settings: SubtitleSettings) {
    val copy = translateStrings()
    val palette = radikoPalette()
    val haptic = rememberTouchHaptic()
    val repository = remember { RadikoAppGraph.subtitleSettings }
    val ready = settings.providers().mt != null
    SettingsRow(title = copy.autoTitle, subtitle = if (ready) copy.autoHint else listOf(copy.autoHint, copy.needKey).filter { it.isNotEmpty() }.joinToString(" · "), stacked = true) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            NATIVE_TRANSLATE_KINDS.forEach { kind ->
                val on = settings.autoTranslates(kind)
                val interaction = remember { MutableInteractionSource() }
                val frame = animatedFrame(interaction, restColor = palette.lineStrong, selectedColor = palette.info.takeIf { on }, hoverScale = 1.03f, pressScale = 0.96f)
                val shape = RoundedCornerShape(17.dp)
                Row(
                    modifier = Modifier
                        .height(34.dp)
                        .scaled(frame)
                        .clip(shape)
                        .frameBorder(1.dp, frame, shape)
                        .hoverIfSupported(interaction)
                        .toggleable(value = on, interactionSource = interaction, indication = null, role = Role.Checkbox) { checked ->
                            haptic()
                            repository.update { it.copy(auto = it.auto + (kind to checked)) }
                        }
                        .padding(horizontal = 13.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (on) Icon(PlayerIcons.Check, contentDescription = null, tint = palette.info, modifier = Modifier.size(14.dp))
                    Text(copy.kind(kind), style = playerTextStyle(13, FontWeight.Medium), color = if (on) palette.info else palette.ink)
                }
            }
        }
    }
}

/** key 填好以后只占一行，写这个月花了多少；要换再展开。 */
@Composable
private fun KeyRow(copy: SubtitleStrings, settings: SubtitleSettings) {
    var editing by remember { mutableStateOf(normalizeKey(settings.apiKey).isEmpty()) }
    if (editing) {
        SettingsRow(title = copy.keyTitle, subtitle = copy.keySubtitle, stacked = true) { KeyField(copy, settings) }
    } else {
        val usage by remember { RadikoAppGraph.subtitleUsage }.state.collectAsState()
        SettingsRow(title = copy.keyTitle, subtitle = "${copy.keySaved} · ${copy.spendMonth(yuan(usage.month().yuan))}") {
            SettingsButton(copy.keyChange) { editing = true }
        }
    }
}

/** 「更多」：平时用不到的收在一起。 */
@Composable
private fun MoreRow(copy: SubtitleStrings, settings: SubtitleSettings) {
    val palette = radikoPalette()
    var open by remember { mutableStateOf(false) }
    val custom = listOfNotNull(copy.asrName.takeIf { settings.customAsr.isReady }, copy.mtName.takeIf { settings.customMt.isReady }).joinToString(" / ")
    val interaction = remember { MutableInteractionSource() }
    val turn by animateFloatAsState(if (open) 180f else 0f, RadikoMotion.scale(), label = "subtitle_more")
    Column {
        Box(modifier = Modifier.hoverIfSupported(interaction).clickable(interactionSource = interaction, indication = null, role = Role.Button) { open = !open }) {
            SettingsRow(title = copy.moreTitle, subtitle = if (custom.isEmpty()) copy.moreSubtitle else copy.advancedInUse(custom)) {
                Icon(PlayerIcons.ChevronDown, contentDescription = null, tint = palette.ink2, modifier = Modifier.size(18.dp).rotate(turn))
            }
        }
        AnimatedVisibility(
            visible = open,
            enter = expandVertically(tween(durationMillis = 320, easing = RadikoMotion.Ease)) + fadeIn(tween(durationMillis = 240)),
            exit = shrinkVertically(tween(durationMillis = 320, easing = RadikoMotion.Ease)) + fadeOut(tween(durationMillis = 160)),
        ) {
            Column {
                SettingsRow(title = copy.testTitle, subtitle = copy.testSubtitle, stacked = true) { SelfTest(copy, settings) }
                HorizontalDivider(thickness = 1.dp, color = palette.line)
                SettingsRow(title = copy.spendTitle, subtitle = copy.spendSubtitle, stacked = true) { Spending(copy) }
                HorizontalDivider(thickness = 1.dp, color = palette.line)
                SettingsRow(title = copy.modelsTitle, subtitle = copy.modelsSubtitle, stacked = true) { Models(copy, settings) }
                HorizontalDivider(thickness = 1.dp, color = palette.line)
                SettingsRow(
                    title = copy.advancedTitle,
                    subtitle = if (custom.isEmpty()) copy.advancedSubtitle else copy.advancedInUse(custom),
                    stacked = true,
                ) { Advanced(copy, settings) }
            }
        }
    }
}

/** 一次验证的结果：一句话，下面可能还有几行小字（服务器的原话之类）。 */
private class Outcome(val ok: Boolean, val text: String, val details: List<String> = emptyList())

@Composable
private fun OutcomeText(outcome: Outcome, modifier: Modifier = Modifier) {
    val palette = radikoPalette()
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(outcome.text, style = playerTextStyle(12), color = if (outcome.ok) palette.info else palette.accent)
        outcome.details.forEach { Text(it, style = playerTextStyle(12), color = palette.ink2) }
    }
}

// ───────────── key ─────────────

@Composable
private fun KeyField(copy: SubtitleStrings, settings: SubtitleSettings) {
    val repository = remember { RadikoAppGraph.subtitleSettings }
    val controller = remember { RadikoAppGraph.subtitleController }
    val scope = rememberCoroutineScope()
    // 手机上点「验证」时收起键盘：结果显示在输入框下面，不收会被键盘盖住。
    val focus = LocalFocusManager.current
    var draft by remember { mutableStateOf(settings.apiKey) }
    var checking by remember { mutableStateOf(false) }
    var outcome by remember { mutableStateOf<Outcome?>(null) }
    LaunchedEffect(settings.apiKey) {
        if (normalizeKey(draft) != settings.apiKey) draft = settings.apiKey
    }
    fun save() {
        draft = normalizeKey(draft)
        repository.update { it.copy(apiKey = draft) }
    }
    StoreWhenSettled(draft) { key -> repository.update { it.copy(apiKey = normalizeKey(key)) } }
    Column(modifier = Modifier.widthIn(max = ControlMaxWidth).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SecretField(
                copy = copy,
                label = copy.keyTitle,
                value = draft,
                placeholder = copy.keyPlaceholder,
                onChange = {
                    draft = it
                    outcome = null
                },
                onLeave = ::save,
                modifier = Modifier.weight(1f),
            )
            SettingsButton(if (checking) copy.checking else copy.check) {
                if (checking) return@SettingsButton
                focus.clearFocus()
                save()
                checking = true
                scope.launch {
                    val key = draft
                    outcome = controller.checkKey(key).describe(copy, key)
                    checking = false
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.weight(1f)) { outcome?.let { OutcomeText(it) } }
            SmallLink(copy.keyGet) { openUrl(KEY_URL) }
        }
    }
}

private fun KeyCheck.describe(copy: SubtitleStrings, key: String): Outcome = when (this) {
    is KeyCheck.Ok -> Outcome(ok = true, copy.keyOk(ms))
    is KeyCheck.Failed -> {
        val server = status?.let { copy.keyServer(it, detail.orEmpty()) }
        when (reason) {
            KeyCheck.Reason.Empty -> Outcome(ok = false, copy.keyEmpty)
            KeyCheck.Reason.Masked -> Outcome(ok = false, copy.keyMasked)
            KeyCheck.Reason.StrayCharacters -> Outcome(ok = false, copy.keyChars)
            KeyCheck.Reason.International -> Outcome(ok = false, copy.keyInternational)
            // 看不见密码框里粘进去的是什么，靠 key 的形状对照控制台。
            KeyCheck.Reason.Invalid -> Outcome(ok = false, copy.keyInvalid, listOfNotNull(server, copy.keyShape(KeyShape(key))))
            KeyCheck.Reason.Network -> Outcome(ok = false, copy.keyNetwork, listOfNotNull(detail))
            KeyCheck.Reason.Http -> Outcome(ok = false, server.orEmpty())
        }
    }
}

// ───────────── 测试 ─────────────

private class TestRow(val label: String, val text: String)
private class TestReport(val ok: Boolean, val rows: List<TestRow>, val detail: String? = null)

@Composable
private fun SelfTest(copy: SubtitleStrings, settings: SubtitleSettings) {
    val controller = remember { RadikoAppGraph.subtitleController }
    val palette = radikoPalette()
    val scope = rememberCoroutineScope()
    var running by remember { mutableStateOf(false) }
    var report by remember { mutableStateOf<TestReport?>(null) }
    Column(modifier = Modifier.widthIn(max = ControlMaxWidth).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SettingsButton(if (running) copy.testRunning else copy.testTitle) {
            if (running) return@SettingsButton
            val providers = settings.providers()
            val asr = providers.asr
            val mt = providers.mt
            if (asr == null || mt == null) {
                report = TestReport(ok = false, listOf(TestRow("", copy.needKey)))
                return@SettingsButton
            }
            running = true
            scope.launch {
                report = try {
                    controller.selfTest(asr, mt).describe(copy)
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    TestReport(ok = false, listOf(TestRow(copy.testAsrFailed, error.message.orEmpty())))
                }
                running = false
            }
        }
        report?.let { current ->
            Column(modifier = Modifier.fadeInOnChange(current), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                current.rows.forEach { row ->
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        if (row.label.isNotEmpty()) Text(row.label, style = playerTextStyle(12), color = palette.ink2)
                        Text(row.text, style = playerTextStyle(14, lineHeight = 1.6f), color = if (current.ok) palette.ink else palette.accent)
                    }
                }
                current.detail?.let { Text(it, style = playerTextStyle(12), color = palette.ink2) }
            }
        }
    }
}

private fun SelfTestResult.describe(copy: SubtitleStrings): TestReport {
    fun seconds(ms: Long?) = ms?.let { (it / 1000.0).fixed(1) } ?: "—"
    return when (this) {
        is SelfTestResult.Passed -> TestReport(
            ok = true,
            rows = listOf(TestRow(copy.testJa(seconds(asrMs)), ja), TestRow(copy.testZh(seconds(firstTextMs), seconds(totalMs)), zh)),
        )
        is SelfTestResult.Failed -> {
            val reason = if (problem == null) copy.testEmpty else copy.testReason(problem.kind)
            TestReport(
                ok = false,
                rows = listOfNotNull(
                    ja?.let { TestRow(copy.testJa(seconds(asrMs)), it) },
                    TestRow(if (stage == SelfTestStage.Asr) copy.testAsrFailed else copy.testMtFailed, reason ?: problem?.detail.orEmpty()),
                ),
                detail = problem?.detail?.takeIf { reason != null },
            )
        }
    }
}

// ───────────── 花了多少、用到的模型 ─────────────

@Composable
private fun Spending(copy: SubtitleStrings) {
    val repository = remember { RadikoAppGraph.subtitleUsage }
    val usage by repository.state.collectAsState()
    val palette = radikoPalette()
    var confirming by remember { mutableStateOf(false) }
    LaunchedEffect(confirming) {
        if (confirming) {
            delay(4_000)
            confirming = false
        }
    }
    val month = usage.month()
    val used = !usage.total.isEmpty
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (used) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Bottom) {
                Text(copy.spendMonth(yuan(month.yuan)), style = playerTextStyle(17, FontWeight.SemiBold), color = palette.ink)
                Text(copy.spendTotal(yuan(usage.total.yuan), usage.sinceLabel()), style = playerTextStyle(13), color = palette.ink2)
            }
            Text(copy.spendDetail(minutes(month.asrSec), copy.tokens(month.tokens)), style = playerTextStyle(13), color = palette.ink2)
            if (month.customAsrSec > 0 || month.customTokens > 0) {
                Text(copy.spendCustom(minutes(month.customAsrSec), copy.tokens(month.customTokens)), style = playerTextStyle(13), color = palette.ink2)
            }
        } else {
            Text(copy.spendNone, style = playerTextStyle(13), color = palette.ink2)
        }
        Row(modifier = Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            SmallLink(copy.spendBills) { openUrl(CONSOLE_URL) }
            if (used) {
                SmallLink(if (confirming) copy.spendResetConfirm else copy.spendReset) {
                    if (confirming) repository.reset()
                    confirming = !confirming
                }
            }
        }
    }
}

/** 1 元以下多留一位：一次测试约 ¥0.003，一小时约 ¥1。 */
private fun yuan(value: Double): String = when {
    value <= 0 -> "0"
    value < 0.001 -> "<0.001"
    value < 1 -> value.fixed(3)
    else -> value.fixed(2)
}

private fun minutes(seconds: Double): String = (seconds / 60).fixed(if (seconds < 600) 1 else 0)

private fun SubtitleStrings.tokens(count: Long): String = when {
    chinese -> if (count >= 10_000) "${(count / 10_000.0).fixed(1)} 万" else count.toString()
    count >= 1000 -> "${(count / 1000.0).fixed(1)}k"
    else -> count.toString()
}

private fun SubtitleUsage.sinceLabel(): String = since?.let {
    val date = Instant.fromEpochMilliseconds(it).toLocalDateTime(TimeZone.currentSystemDefault())
    "${date.monthNumber}/${date.dayOfMonth}"
}.orEmpty()

@Composable
private fun Models(copy: SubtitleStrings, settings: SubtitleSettings) {
    val palette = radikoPalette()
    fun row(name: String, endpoint: CustomEndpoint, default: String) =
        if (endpoint.isReady) Triple(name, endpoint.model, copy.modelCustom(hostOf(endpoint.baseUrl))) else Triple(name, default, copy.modelSiliconFlow)
    val rows = listOf(
        row(copy.asrName, settings.customAsr, ASR_MODEL),
        row(copy.mtName, settings.customMt, MT_MODEL),
        Triple(copy.musicName, "YAMNet", copy.modelLocal),
    )
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        rows.forEach { (name, model, by) ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(name, style = playerTextStyle(13), color = palette.ink2, modifier = Modifier.width(if (copy.chinese) 72.dp else 104.dp))
                Column {
                    Text(model, style = playerTextStyle(13), color = palette.ink)
                    Text(by, style = playerTextStyle(12), color = palette.ink2)
                }
            }
        }
    }
}

// ───────────── 高级：自定义 ─────────────

@Composable
private fun Advanced(copy: SubtitleStrings, settings: SubtitleSettings) {
    val palette = radikoPalette()
    var open by remember { mutableStateOf(false) }
    Column(modifier = Modifier.widthIn(max = ControlMaxWidth).fillMaxWidth()) {
        SmallLink(if (open) copy.advancedHide else copy.advancedShow) { open = !open }
        AnimatedVisibility(
            visible = open,
            enter = expandVertically(tween(durationMillis = 320, easing = RadikoMotion.Ease)) + fadeIn(tween(durationMillis = 240)),
            exit = shrinkVertically(tween(durationMillis = 320, easing = RadikoMotion.Ease)) + fadeOut(tween(durationMillis = 160)),
        ) {
            Column {
                Endpoint(copy, copy.asrName, copy.asrHint, "whisper-large-v3-turbo", settings.customAsr) { settings, value -> settings.copy(customAsr = value) }
                Endpoint(copy, copy.mtName, copy.mtHint, "qwen/qwen3.8-27b", settings.customMt) { settings, value -> settings.copy(customMt = value) }
                Text(copy.advancedNote, style = playerTextStyle(12, lineHeight = 1.6f), color = palette.ink2, modifier = Modifier.padding(top = 12.dp))
            }
        }
    }
}

/** 一家 OpenAI 兼容接口的 Base URL、key、模型。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Endpoint(
    copy: SubtitleStrings,
    title: String,
    hint: String,
    modelExample: String,
    saved: CustomEndpoint,
    store: (SubtitleSettings, CustomEndpoint) -> SubtitleSettings,
) {
    val repository = remember { RadikoAppGraph.subtitleSettings }
    val controller = remember { RadikoAppGraph.subtitleController }
    val palette = radikoPalette()
    val scope = rememberCoroutineScope()
    // 手机上点「验证」时收起键盘：结果显示在输入框下面，不收会被键盘盖住。
    val focus = LocalFocusManager.current
    var draft by remember { mutableStateOf(saved) }
    var checking by remember { mutableStateOf(false) }
    var outcome by remember { mutableStateOf<Outcome?>(null) }
    LaunchedEffect(saved) {
        if (draft.cleaned() != saved) draft = saved
    }
    StoreWhenSettled(draft) { value -> repository.update { store(it, value.cleaned()) } }
    fun edit(value: CustomEndpoint) {
        draft = value
        outcome = null
    }
    fun save(value: CustomEndpoint) {
        draft = value.cleaned()
        repository.update { store(it, value.cleaned()) }
    }
    Column(modifier = Modifier.fillMaxWidth().padding(top = 14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        HorizontalDivider(thickness = 1.dp, color = palette.line, modifier = Modifier.padding(bottom = 6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = playerTextStyle(14, FontWeight.Medium), color = palette.ink, modifier = Modifier.weight(1f))
            Text(
                if (saved.isReady) copy.endpointInUse else copy.endpointDefault,
                style = playerTextStyle(12),
                color = if (saved.isReady) palette.info else palette.ink2,
            )
        }
        FieldLabel("Base URL")
        PlainField("$title Base URL", draft.baseUrl, "https://api.groq.com/openai/v1", { edit(draft.copy(baseUrl = it)) }, { save(draft) }, keyboard = KeyboardType.Uri)
        FieldLabel("Key")
        SecretField(copy, "$title key", draft.apiKey, "", { edit(draft.copy(apiKey = it)) }, { save(draft) })
        FieldLabel(copy.model)
        PlainField("$title ${copy.model}", draft.model, modelExample, { edit(draft.copy(model = it)) }, { save(draft) })
        Text(hint, style = playerTextStyle(12, lineHeight = 1.6f), color = palette.ink2)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
            SettingsButton(if (checking) copy.checking else copy.check) {
                if (checking) return@SettingsButton
                focus.clearFocus()
                save(draft)
                if (!draft.isReady) {
                    outcome = Outcome(ok = false, copy.endpointIncomplete)
                    return@SettingsButton
                }
                checking = true
                scope.launch {
                    outcome = when (val result = controller.checkEndpoint(draft)) {
                        is KeyCheck.Ok -> Outcome(ok = true, copy.endpointOk(result.ms))
                        is KeyCheck.Failed -> Outcome(ok = false, result.status?.let { copy.endpointHttp(it, result.detail.orEmpty()) } ?: copy.endpointNetwork)
                    }
                    checking = false
                }
            }
            if (!draft.isEmpty) {
                SmallLink(copy.endpointClear, Modifier.align(Alignment.CenterVertically)) {
                    outcome = null
                    save(CustomEndpoint())
                }
            }
            outcome?.let { OutcomeText(it, Modifier.align(Alignment.CenterVertically)) }
        }
    }
}

// ───────────── 小部件 ─────────────

/**
 * 停下来半秒，或者离开设置页时存下来。不能只等输入框失去焦点：点开关、点别的按钮时焦点还在输入框里，
 * 粘贴完 key 马上去开字幕就会打不开。这时只存、不改框里的字，免得正输入「https://」时把斜杠收拾掉。
 */
@Composable
private fun <T> StoreWhenSettled(draft: T, store: (T) -> Unit) {
    val latest by rememberUpdatedState(draft to store)
    LaunchedEffect(draft) {
        delay(500)
        latest.second(draft)
    }
    DisposableEffect(Unit) { onDispose { latest.second(latest.first) } }
}

@Composable
private fun FieldLabel(text: String) {
    Text(text, style = playerTextStyle(12), color = radikoPalette().ink2, modifier = Modifier.padding(top = 4.dp))
}

/** 小号的瑠璃色文字按钮。 */
@Composable
private fun SmallLink(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) =
    TextAction(text = text, onClick = onClick, modifier = modifier, height = 28.dp, textSize = 13)

/** key 输入框：平时打码，右边「显示 / 隐藏」。 */
@Composable
private fun SecretField(
    copy: SubtitleStrings,
    label: String,
    value: String,
    placeholder: String,
    onChange: (String) -> Unit,
    onLeave: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var reveal by remember { mutableStateOf(false) }
    Row(modifier = modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        PlainField(
            label = label,
            value = value,
            placeholder = placeholder,
            onChange = onChange,
            onLeave = onLeave,
            modifier = Modifier.weight(1f),
            // 密码键盘：输入法不联想、不记进词库。
            keyboard = KeyboardType.Password,
            transformation = if (reveal) VisualTransformation.None else PasswordVisualTransformation(),
        )
        SmallLink(if (reveal) copy.keyHide else copy.keyReveal) { reveal = !reveal }
    }
}

/** 细边框输入框，没有底色；悬停、输入时细框变瑠璃。离开时调用 [onLeave]（把写法收拾干净、存下来）。 */
@Composable
private fun PlainField(
    label: String,
    value: String,
    placeholder: String,
    onChange: (String) -> Unit,
    onLeave: () -> Unit,
    modifier: Modifier = Modifier,
    keyboard: KeyboardType = KeyboardType.Ascii,
    transformation: VisualTransformation = VisualTransformation.None,
) {
    val palette = radikoPalette()
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val hovered by interaction.collectIsHoveredAsState()
    val edge by animateColorAsState(if (focused || hovered) palette.lineHover else palette.lineStrong, RadikoMotion.color(), label = "field_edge")
    var wasFocused by remember { mutableStateOf(false) }
    LaunchedEffect(focused) {
        if (wasFocused && !focused) onLeave()
        wasFocused = focused
    }
    BasicTextField(
        value = value,
        onValueChange = onChange,
        singleLine = true,
        textStyle = playerTextStyle(14).copy(color = palette.ink),
        cursorBrush = SolidColor(palette.info),
        interactionSource = interaction,
        visualTransformation = transformation,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = keyboard),
        modifier = modifier.fillMaxWidth().hoverIfSupported(interaction).semantics { contentDescription = label },
        decorationBox = { field ->
            Box(
                modifier = Modifier.fillMaxWidth().height(34.dp).border(1.dp, edge, RoundedCornerShape(8.dp)).padding(horizontal = 12.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (value.isEmpty()) Text(placeholder, style = playerTextStyle(14), color = palette.ink3, maxLines = 1)
                field()
            }
        },
    )
}
