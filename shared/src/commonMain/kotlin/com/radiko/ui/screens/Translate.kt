package com.radiko.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.radiko.i18n.currentAppLanguage
import com.radiko.settings.AppLanguage
import com.radiko.subtitles.Provider
import com.radiko.subtitles.SubtitleSettings
import com.radiko.subtitles.TranslateKind
import com.radiko.subtitles.autoTranslates
import com.radiko.subtitles.providers
import com.radiko.translate.TextFormat
import com.radiko.translate.TextKey
import com.radiko.translate.TextTranslator
import com.radiko.translate.TranslatedTexts
import com.radiko.translate.translateStrings
import com.radiko.translate.translationTarget
import com.radiko.ui.theme.radikoPalette
import com.radiko.ui.viewmodel.RadikoAppGraph
import kotlin.time.TimeSource

/** 页面文字的翻译：取译文。译文到了，只有读过它的那几行重组。 */
@Stable
internal class Translate(
    val language: AppLanguage,
    private val translator: TextTranslator,
    private val settings: State<SubtitleSettings>,
    private val texts: State<TranslatedTexts>,
) {
    /** 界面是日文时不用翻，「译」这些都不出现。 */
    val needed: Boolean = language.translationTarget != null

    /** 有可用的翻译服务（填了 key，或者高级里的自定义）。 */
    val provider: Provider? get() = if (needed) settings.value.providers().mt else null

    fun auto(kind: TranslateKind): Boolean = needed && provider != null && settings.value.autoTranslates(kind)
    fun text(format: TextFormat, source: String): String? = texts.value[TextKey(format, language, source)]
    fun failed(format: TextFormat, source: String): Boolean = texts.value.failed(TextKey(format, language, source))

    /** 用户点了「翻译」：只翻这几段。 */
    fun ask(format: TextFormat, context: String, sources: List<String>) {
        provider?.let { translator.want(it, format, language, context, sources, tapped = true) }
    }

    fun want(provider: Provider, format: TextFormat, context: String, sources: List<String>): () -> Unit =
        translator.want(provider, format, language, context, sources, tapped = justPressed())

    companion object {
        private var pressedAt: TimeSource.Monotonic.ValueTimeMark? = null

        /** 刚点了「译」：接下来要的译文算用户点的，翻不成要告诉他。 */
        fun notePressed() {
            pressedAt = TimeSource.Monotonic.markNow()
        }

        private fun justPressed() = pressedAt?.let { it.elapsedNow().inWholeMilliseconds < 1_500 } == true
    }
}

@Composable
internal fun rememberTranslate(): Translate {
    val language = currentAppLanguage()
    val translator = remember { RadikoAppGraph.textTranslator }
    val settings = remember { RadikoAppGraph.subtitleSettings }.state.collectAsState()
    val texts = translator.texts.collectAsState()
    return remember(language, translator, settings, texts) { Translate(language, translator, settings, texts) }
}

/** [on] 时把这几段翻好；离开页面、关掉时，还没开始翻的就不翻了。 */
@Composable
internal fun WantTexts(translate: Translate, on: Boolean, format: TextFormat, context: String, sources: List<String>) {
    val provider = translate.provider
    if (!on || provider == null || sources.isEmpty()) return
    DisposableEffect(translate.language, provider, format, context, sources) {
        val release = translate.want(provider, format, context, sources)
        onDispose { release() }
    }
}

/**
 * 标题旁边的「译」：这一类文字以后都自动翻，再点一下变回日文；和设置页里的是同一个开关。
 * 还没填 key 时先记下要开，带用户去填。界面是日文时不出现。
 */
@Composable
internal fun TranslateButton(translate: Translate, kind: TranslateKind, modifier: Modifier = Modifier) {
    if (!translate.needed) return
    val copy = translateStrings()
    val palette = radikoPalette()
    val actions = LocalAppActions.current
    val haptic = rememberTouchHaptic()
    val repository = remember { RadikoAppGraph.subtitleSettings }
    val on = translate.auto(kind)
    val interaction = remember { MutableInteractionSource() }
    val frame = animatedFrame(interaction, restColor = palette.lineStrong, selectedColor = palette.info.takeIf { on }, hoverScale = 1.06f, pressScale = 0.92f)
    val fill by animateColorAsState(if (on) palette.info else palette.info.copy(alpha = 0f), RadikoMotion.color(), label = "translate_fill")
    val ink by animateColorAsState(if (on) palette.page else palette.ink, RadikoMotion.color(), label = "translate_ink")
    Box(
        modifier = modifier
            .size(32.dp)
            .scaled(frame)
            .clip(CircleShape)
            .background(fill)
            .frameBorder(1.dp, frame, CircleShape)
            .hoverIfSupported(interaction)
            .clickable(interactionSource = interaction, indication = null, role = Role.Switch) {
                haptic()
                fun set(value: Boolean) = repository.update { it.copy(auto = it.auto + (kind to value)) }
                if (translate.provider == null) {
                    set(true)
                    actions.openTranslateSettings()
                } else {
                    Translate.notePressed()
                    set(!on)
                    actions.say(if (on) copy.autoOff(kind) else copy.autoOn(kind))
                }
            }
            .semantics {
                contentDescription = copy.autoLabel(kind)
                toggleableState = ToggleableState(on)
            },
        contentAlignment = Alignment.Center,
    ) {
        Text(copy.badge, style = playerTextStyle(if (copy.badge.length > 1) 12 else 14, FontWeight.SemiBold, lineHeight = 1f), color = ink)
    }
}
