package com.radiko.subtitles

import com.radiko.platform.PlatformPrivateStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** 字幕显示哪种：只看日文、只看中文、都看。 */
enum class SubtitleDisplay { Ja, Zh, Both }

enum class SubtitleTextSize {
    Small, Medium, Large;

    val next: SubtitleTextSize get() = entries[(ordinal + 1) % entries.size]
}

/** 会自动翻译的几类文字；页面上的「译」和设置页是同一个开关。 */
enum class TranslateKind { Timeline, About, Bio, Episode, Discover }

/** 字幕（Beta）的设置：开关（默认关）、硅基流动国内站的 key、怎么显示、哪些页面文字自动翻译、高级里的自定义服务。 */
@Serializable
data class SubtitleSettings(
    val enabled: Boolean = false,
    /** 硅基流动国内站的 key（默认的转写和翻译都用它）。 */
    val apiKey: String = "",
    val display: SubtitleDisplay = SubtitleDisplay.Both,
    val textSize: SubtitleTextSize = SubtitleTextSize.Medium,
    /** 用户自己开、关过的才记在这里；没动过的见 [autoTranslates]。 */
    val auto: Map<TranslateKind, Boolean> = emptyMap(),
    /** 填了就不用硅基流动的 Qwen3-ASR。 */
    val customAsr: CustomEndpoint = CustomEndpoint(),
    /** 填了就不用硅基流动的 DeepSeek。 */
    val customMt: CustomEndpoint = CustomEndpoint(),
) {
    /** 免得 key 跟着日志、报错出去。 */
    override fun toString(): String = "SubtitleSettings(enabled=$enabled, display=$display)"
}

/** 这一类要不要自动翻译。没动过开关的跟着字幕走（以前开了字幕，时间轴就会翻）；「每一期的介绍」要自己打开。 */
fun SubtitleSettings.autoTranslates(kind: TranslateKind): Boolean = auto[kind] ?: (enabled && kind != TranslateKind.Episode)

/** 里面有用户的 key，所以不和别的设置放一起：存在 [PlatformPrivateStore]，不进系统备份，不离开这台设备。 */
class SubtitleSettingsRepository {
    private val _state = MutableStateFlow(load())
    val state: StateFlow<SubtitleSettings> = _state.asStateFlow()

    fun update(transform: (SubtitleSettings) -> SubtitleSettings) {
        val previous = _state.value
        val next = transform(previous)
        if (next == previous) return
        _state.value = next
        PlatformPrivateStore.write(NAME, json.encodeToString(next))
    }

    private fun load(): SubtitleSettings = PlatformPrivateStore.read(NAME)?.let(::decodeSubtitleSettings) ?: SubtitleSettings()

    private companion object {
        const val NAME = "subtitles_v1"
    }
}

private val json = Json {
    ignoreUnknownKeys = true
    // 以后的版本多了一种显示方式、又装回旧版：认不出的用默认的，不能连 key 一起丢掉。
    coerceInputValues = true
}

internal fun decodeSubtitleSettings(text: String): SubtitleSettings? = runCatching {
    val saved = json.parseToJsonElement(text).jsonObject
    val settings = json.decodeFromJsonElement<SubtitleSettings>(saved)
    // 以前只有「显示日文原文」一个开关。
    if ("display" !in saved && saved["showJapanese"]?.jsonPrimitive?.booleanOrNull == false) settings.copy(display = SubtitleDisplay.Zh) else settings
}.getOrNull()
