package com.radiko.subtitles

import kotlinx.serialization.Serializable

/*
 * 转写和翻译各用哪家（spec 第 2 节）：默认硅基流动国内站、模型固定，用户只填一把 key；
 * 设置页「高级：自定义」填了 Base URL 和模型，就换成那一家的 OpenAI 兼容接口（转写、翻译各自独立）。
 */

const val SF_BASE = "https://api.siliconflow.cn/v1"
const val SF_INTL_BASE = "https://api.siliconflow.com/v1"
const val ASR_MODEL = "Qwen/Qwen3-ASR-1.7B"
const val MT_MODEL = "deepseek-ai/DeepSeek-V4.1-Flash"

/** 「高级：自定义」里的一家 OpenAI 兼容接口。Base URL 和模型都填了才算启用，key 可以空（本机或内网的服务）。 */
@Serializable
data class CustomEndpoint(
    val baseUrl: String = "",
    val apiKey: String = "",
    val model: String = "",
) {
    val isReady: Boolean get() = HTTP_URL.matches(normalizeBaseUrl(baseUrl)) && model.isNotBlank()

    val isEmpty: Boolean get() = baseUrl.isEmpty() && apiKey.isEmpty() && model.isEmpty()

    fun cleaned() = CustomEndpoint(normalizeBaseUrl(baseUrl), normalizeKey(apiKey), model.trim())
}

data class Provider(
    /** 用户自定义的接口（不是硅基流动国内站的默认组合）：请求里不带硅基流动专有的参数，不按硅基流动的价格估算。 */
    val custom: Boolean,
    val baseUrl: String,
    /** 空串表示不带 Authorization（本机或内网的服务）。 */
    val apiKey: String,
    val model: String,
) {
    /** 诊断报告里的一行：用的哪家、哪个模型（不含 key）。 */
    val label: String get() = if (custom) "自定义 ${hostOf(baseUrl)} $model" else "硅基流动国内站 $model"

    /** 免得 key 跟着日志、报错出去。 */
    override fun toString(): String = label
}

private val HTTP_URL = Regex("^https?://\\S+$", RegexOption.IGNORE_CASE)
private val API_PATH = Regex("/+(chat/completions|audio/transcriptions|models)/*$", RegexOption.IGNORE_CASE)
private val END_SLASHES = Regex("/+$")

/** 去掉结尾的斜杠；顺手去掉误粘进来的 /chat/completions、/audio/transcriptions、/models。 */
fun normalizeBaseUrl(raw: String): String = raw.trim().replace(API_PATH, "").replace(END_SLASHES, "")

fun hostOf(baseUrl: String): String = normalizeBaseUrl(baseUrl).substringAfter("://").substringBefore('/')

class SubtitleProviders(val asr: Provider?, val mt: Provider?) {
    /** 转写、翻译都有能用的服务，才能打开字幕。 */
    val ready: Boolean get() = asr != null && mt != null
}

fun SubtitleSettings.providers(): SubtitleProviders {
    val key = normalizeKey(apiKey)
    fun pick(endpoint: CustomEndpoint, model: String): Provider? = when {
        endpoint.isReady -> endpoint.cleaned().let { Provider(custom = true, baseUrl = it.baseUrl, apiKey = it.apiKey, model = it.model) }
        key.isNotEmpty() -> Provider(custom = false, baseUrl = SF_BASE, apiKey = key, model = model)
        else -> null
    }
    return SubtitleProviders(asr = pick(customAsr, ASR_MODEL), mt = pick(customMt, MT_MODEL))
}

// ───────────── key 的清理和形状 ─────────────

private val INVISIBLE = Regex("[\\s\\u00A0\\u00AD\\u200B-\\u200F\\u2028-\\u202F\\u2060\\u3000\\uFEFF]")
private val QUOTES = Regex("^[\"'`“”‘’「」『』]+|[\"'`“”‘’「」『』]+$")
private val BEARER = Regex("^bearer(?=[a-z]{2,3}-)", RegexOption.IGNORE_CASE)

/**
 * 粘贴进来的 key 先清理再用：手机上复制常带空格、换行、零宽字符，中文输入法下标点可能是全角，
 * 也有人连「Bearer」或引号一起复制。
 */
fun normalizeKey(raw: String): String = raw
    .map { if (it in '！'..'～') it - 0xfee0 else it }
    .joinToString("")
    .replace(INVISIBLE, "")
    .replace(QUOTES, "")
    .replace(BEARER, "")

/** key 的形状，验证失败时给用户对照控制台用；只露开头 3 位和末尾 4 位。 */
class KeyShape(key: String) {
    val length: Int = key.length
    val head: String = key.take(3)
    val tail: String = if (key.length > 12) key.takeLast(4) else ""

    /** 打码显示的 key（控制台列表里的 sk-abc****wxyz），手机上长按选中文字常会复制到这个。 */
    val masked: Boolean = key.any { it in "*•●·…" } || "..." in key

    /** 还剩中文或其他非 ASCII 字符：放不进请求头。 */
    val nonAscii: Boolean = key.any { it !in '!'..'~' }
}
