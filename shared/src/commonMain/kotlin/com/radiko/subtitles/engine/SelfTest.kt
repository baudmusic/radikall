package com.radiko.subtitles.engine

import com.radiko.subtitles.Provider
import com.radiko.subtitles.SubtitleUsageRepository

internal enum class SelfTestStage { Asr, Translate }

internal sealed interface SelfTestResult {
    class Passed(val ja: String, val asrMs: Long, val zh: String, val firstTextMs: Long?, val totalMs: Long) : SelfTestResult

    /** [problem] 为 null 表示转写通了但结果是空的；转写成功、翻译失败时带着日文。 */
    class Failed(val stage: SelfTestStage, val problem: SubtitleProblem?, val ja: String? = null, val asrMs: Long? = null) : SelfTestResult
}

/** 测试音频的长度（秒），记账用。 */
private const val TEST_AUDIO_SECONDS = 6.12

/**
 * 设置页「测试」（spec 第 8 节）：用内置的 6 秒日语（硅基流动 CosyVoice2 合成，不是广播录音）按现在的设置跑一遍转写和翻译，
 * 显示结果和耗时。key、余额、网络、自定义接口填没填对，一次都能看出来。约 ¥0.003。
 */
internal suspend fun runSelfTest(
    api: SubtitleApi,
    usage: SubtitleUsageRepository,
    asr: Provider,
    mt: Provider,
    loadAudio: suspend () -> ByteArray,
): SelfTestResult {
    val transcribed = try {
        api.transcribe(asr, loadAudio())
    } catch (error: ApiError) {
        return SelfTestResult.Failed(SelfTestStage.Asr, problemOf(error))
    }
    usage.recordAsr(asr.custom, TEST_AUDIO_SECONDS)
    if (transcribed.text.isEmpty()) return SelfTestResult.Failed(SelfTestStage.Asr, problem = null, asrMs = transcribed.ms)

    val prompt = buildPrompt("Radikall", "Radikall 字幕测试", Glossary(), emptyList(), listOf(transcribed.text))
    val translated = try {
        api.chat(mt, prompt, maxTokens = 400) {}
    } catch (error: ApiError) {
        return SelfTestResult.Failed(SelfTestStage.Translate, problemOf(error), ja = transcribed.text, asrMs = transcribed.ms)
    }
    usage.recordChat(mt.custom, translated.usage)
    val zh = parseTranslations(translated.content, 1, complete = true)[1] ?: translated.content.lineSequence().first().trim()
    return SelfTestResult.Passed(transcribed.text, transcribed.ms, zh, translated.firstTextMs, translated.totalMs)
}
