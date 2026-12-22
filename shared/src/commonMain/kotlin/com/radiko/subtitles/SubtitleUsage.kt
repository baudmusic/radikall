package com.radiko.subtitles

import com.radiko.platform.PlatformPreferences
import com.radiko.subtitles.engine.ChatUsage
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToLong
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.datetime.Clock
import kotlinx.datetime.Instant
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/*
 * 字幕花了多少（设置页显示）：每次转写、翻译完按返回的用量记一笔，按硅基流动国内站的公开价格估算（spec 第 2 节）。
 * 只存在这台设备上；硅基流动查余额的接口已经停用，只能自己记，以控制台账单为准。自定义服务的用量单独记，不估算费用。
 */

/** Qwen/Qwen3-ASR-1.7B：每秒音频 ¥0.00022。 */
const val ASR_YUAN_PER_SEC = 0.00022

/** deepseek-ai/DeepSeek-V4.1-Flash：每百万 tokens 输入 ¥2、缓存命中 ¥0.04、输出 ¥8；北京时间 2:00–8:00 半价。 */
private const val INPUT_YUAN = 2.0
private const val CACHED_YUAN = 0.04
private const val OUTPUT_YUAN = 8.0

@Serializable
data class UsageBucket(
    /** 送硅基流动转写的音频秒数。 */
    val asrSec: Double = 0.0,
    /** 硅基流动翻译的 tokens（输入加输出）。 */
    val tokens: Long = 0,
    /** 上面两样按价格估算的金额（元）。 */
    val yuan: Double = 0.0,
    /** 自定义服务（不估算费用）。 */
    val customAsrSec: Double = 0.0,
    val customTokens: Long = 0,
) {
    operator fun plus(other: UsageBucket) = UsageBucket(
        asrSec + other.asrSec,
        tokens + other.tokens,
        yuan + other.yuan,
        customAsrSec + other.customAsrSec,
        customTokens + other.customTokens,
    )

    val isEmpty: Boolean get() = yuan == 0.0 && customAsrSec == 0.0 && customTokens == 0L
}

/** [months] 按本机的年月（"2026-12"）分桶；[since] 是从什么时候开始记的（毫秒）。 */
@Serializable
data class SubtitleUsage(val since: Long? = null, val months: Map<String, UsageBucket> = emptyMap()) {
    val total: UsageBucket get() = months.values.fold(UsageBucket()) { sum, bucket -> sum + bucket }

    fun month(at: Long = Clock.System.now().toEpochMilliseconds()): UsageBucket = months[monthKey(at)] ?: UsageBucket()
}

internal fun monthKey(at: Long): String {
    val date = Instant.fromEpochMilliseconds(at).toLocalDateTime(TimeZone.currentSystemDefault())
    return "${date.year}-${date.monthNumber.toString().padStart(2, '0')}"
}

internal fun chatYuan(usage: ChatUsage, at: Long): Double {
    val cached = min(usage.input, usage.cached)
    val yuan = ((usage.input - cached) * INPUT_YUAN + cached * CACHED_YUAN + usage.output * OUTPUT_YUAN) / 1e6
    val beijingHour = (at / 3_600_000 + 8) % 24
    return if (beijingHour in 2..7) yuan * 0.5 else yuan
}

/** [read]、[write] 默认存在本机的偏好设置里；测试时换掉，不动真实的记录。 */
class SubtitleUsageRepository(
    private val read: () -> String = { PlatformPreferences.getString(KEY, "") },
    private val write: (String) -> Unit = { PlatformPreferences.putString(KEY, it) },
) {
    private val _state = MutableStateFlow(load())
    val state: StateFlow<SubtitleUsage> = _state.asStateFlow()

    internal fun recordAsr(custom: Boolean, seconds: Double, at: Long = Clock.System.now().toEpochMilliseconds()) {
        if (seconds <= 0) return
        add(at, if (custom) UsageBucket(customAsrSec = seconds) else UsageBucket(asrSec = seconds, yuan = seconds * ASR_YUAN_PER_SEC))
    }

    /** 自定义服务常常不返回用量，就只能不记。 */
    internal fun recordChat(custom: Boolean, usage: ChatUsage?, at: Long = Clock.System.now().toEpochMilliseconds()) {
        if (usage == null) return
        val tokens = usage.input.toLong() + usage.output
        add(at, if (custom) UsageBucket(customTokens = tokens) else UsageBucket(tokens = tokens, yuan = chatYuan(usage, at)))
    }

    fun reset() = store(SubtitleUsage())

    private fun add(at: Long, spent: UsageBucket) {
        val current = _state.value
        val key = monthKey(at)
        store(SubtitleUsage(current.since ?: at, current.months + (key to (current.months[key] ?: UsageBucket()) + spent)))
    }

    private fun store(value: SubtitleUsage) {
        _state.value = value
        write(json.encodeToString(value))
    }

    private fun load(): SubtitleUsage =
        runCatching { json.decodeFromString<SubtitleUsage>(read()) }.getOrDefault(SubtitleUsage())

    private companion object {
        const val KEY = "subtitle_usage_v1"
        val json = Json { ignoreUnknownKeys = true }
    }
}

/** 保留几位小数（commonMain 里没有 String.format）。 */
internal fun Double.fixed(digits: Int): String {
    val factor = 10.0.pow(digits).toLong()
    val scaled = (abs(this) * factor).roundToLong()
    val sign = if (this < 0 && scaled > 0) "-" else ""
    return if (digits == 0) "$sign$scaled" else "$sign${scaled / factor}.${(scaled % factor).toString().padStart(digits, '0')}"
}
