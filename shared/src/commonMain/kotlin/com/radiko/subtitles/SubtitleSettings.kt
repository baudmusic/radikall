package com.radiko.subtitles

import com.radiko.platform.PlatformPrivateStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** 字幕（Beta）的设置：开关（默认关）、硅基流动国内站的 key、高级里的自定义服务。 */
@Serializable
data class SubtitleSettings(
    val enabled: Boolean = false,
    /** 硅基流动国内站的 key（默认的转写和翻译都用它）。 */
    val apiKey: String = "",
    /** 显示日文原文（关掉只显示中文）。 */
    val showJapanese: Boolean = true,
    /** 填了就不用硅基流动的 Qwen3-ASR。 */
    val customAsr: CustomEndpoint = CustomEndpoint(),
    /** 填了就不用硅基流动的 DeepSeek。 */
    val customMt: CustomEndpoint = CustomEndpoint(),
) {
    /** 免得 key 跟着日志、报错出去。 */
    override fun toString(): String = "SubtitleSettings(enabled=$enabled, showJapanese=$showJapanese)"
}

/** 里面有用户的 key，所以不和别的设置放一起：存在 [PlatformPrivateStore]，不进系统备份，不离开这台设备。 */
class SubtitleSettingsRepository {
    private val _state = MutableStateFlow(load())
    val state: StateFlow<SubtitleSettings> = _state.asStateFlow()

    fun update(transform: (SubtitleSettings) -> SubtitleSettings) {
        val previous = _state.value
        // 转写或翻译没有能用的服务时开不了（删掉 key 就跟着关上）。
        val next = transform(previous).let { if (it.enabled && !it.providers().ready) it.copy(enabled = false) else it }
        if (next == previous) return
        _state.value = next
        PlatformPrivateStore.write(NAME, json.encodeToString(next))
    }

    private fun load(): SubtitleSettings =
        PlatformPrivateStore.read(NAME)?.let { runCatching { json.decodeFromString<SubtitleSettings>(it) }.getOrNull() } ?: SubtitleSettings()

    private companion object {
        const val NAME = "subtitles_v1"
        val json = Json { ignoreUnknownKeys = true }
    }
}
