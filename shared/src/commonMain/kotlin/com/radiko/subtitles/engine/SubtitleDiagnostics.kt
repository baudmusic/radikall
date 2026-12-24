package com.radiko.subtitles.engine

import com.radiko.platform.PlatformEnvironment
import com.radiko.platform.PlatformRuntimeInfo
import com.radiko.subtitles.ASR_YUAN_PER_SEC
import com.radiko.subtitles.Provider
import com.radiko.subtitles.chatYuan
import com.radiko.subtitles.fixed
import kotlin.math.roundToInt
import kotlin.time.TimeSource
import kotlinx.datetime.Clock

/**
 * 字幕链路的诊断记录：分片、解码、音乐识别、转写、翻译各用了多久，出过什么错，处理到哪里。
 * 播放页的「诊断」里能看摘要，「复制」得到一段纯文本，贴回来分析。里面没有 key，也没有字幕原文。
 */
internal class SubtitleDiagnostics(private val asr: Provider?, private val mt: Provider?, private val program: String) {
    class SegmentBatch(val count: Int, val bytes: Int, val ms: Long)
    class Asr(val ms: Long, val bytes: Int, val audioSec: Double)
    class Translation(val lines: Int, val firstTextMs: Long?, val totalMs: Long, val usage: ChatUsage?)
    private class Event(val at: Long, val kind: String, val text: String)
    private class Jump(val position: Long, val at: Long, var jaMs: Long? = null, var zhMs: Long? = null)

    private val startedAt = Clock.System.now()
    private val t0 = TimeSource.Monotonic.markNow()

    var modelLoadMs: Long? = null
    var modelError: String? = null
    val classify = mutableListOf<Pair<Double, Long>>()
    val decodes = mutableListOf<Pair<Double, Long>>()
    val segments = mutableListOf<SegmentBatch>()
    val playlists = mutableListOf<Long>()
    val asrDone = mutableListOf<Asr>()
    val asrErrors = mutableListOf<String>()
    val translations = mutableListOf<Translation>()
    val translateErrors = mutableListOf<String>()
    val glossaryNotes = mutableListOf<String>()

    var musicSkipped = 0

    /** 没人说话也不是音乐，跳过的段。 */
    var quietSkipped = 0
    var nonJapanese = 0
    var unscreened = 0
    var speech = 0
    var trimmedSec = 0.0

    /** 直接用官方逐字稿、没送转写的段。 */
    var scriptViews = 0
    var scriptSec = 0.0

    /** 现在提前处理多远（毫秒），有没有处理到节目结尾。 */
    var lead: Pair<Long, Boolean>? = null

    /** 直播：播放位置落后最新音频多少、字幕处理到播放位置后多少（毫秒）。 */
    var live: Pair<Long, Long>? = null

    private val jumps = mutableListOf<Jump>()

    /** 翻译事件最多（每批两条），单独存、只留最近的；开头的 start / screen 不会被它们挤掉。 */
    private val events = ArrayDeque<Event>()
    private val translateEvents = ArrayDeque<Event>()

    private fun elapsed() = t0.elapsedNow().inWholeMilliseconds

    fun event(kind: String, text: String) {
        val list = if (kind == TRANSLATE) translateEvents else events
        list += Event(elapsed(), kind, text)
        if (list.size > if (kind == TRANSLATE) 24 else 60) list.removeFirst()
    }

    fun startJump(position: Long) {
        jumps += Jump(position, elapsed())
        if (jumps.size > 30) jumps.removeAt(0)
    }

    /** 每次从新位置开始处理以后，那个位置往后 90 s 内第一句日文 / 中文出来用了多久。 */
    fun noteCue(chinese: Boolean, cueStart: Long) {
        for (jump in jumps) {
            if (cueStart < jump.position - 1_000 || cueStart >= jump.position + 90_000) continue
            if (chinese) {
                if (jump.zhMs == null) jump.zhMs = elapsed() - jump.at
            } else if (jump.jaMs == null) {
                jump.jaMs = elapsed() - jump.at
            }
        }
    }

    /** 播放页上的几行摘要。 */
    fun summary(): List<String> = buildList {
        modelError?.let { add("音乐识别失败：$it") }
        if (classify.isNotEmpty()) add("音乐识别：每分钟音频 ${ms(perMinute(classify))}；解码每分钟音频 ${ms(perMinute(decodes))}")
        live?.let { (behind, ahead) -> add("直播：落后最新音频 ${behind / 1000} s，字幕已到播放位置后 ${ahead / 1000} s") }
        if (scriptViews > 0) add("官方逐字稿 $scriptViews 段（${scriptSec.roundToInt()} s，不花转写的钱）")
        add("转写 ${asrDone.size} 段，中位 ${ms(median(asrDone.map { it.ms }))}；翻译 ${translations.size} 批，首字中位 ${ms(median(translations.mapNotNull { it.firstTextMs }))}")
        val ja = jumps.mapNotNull { it.jaMs }
        if (ja.isNotEmpty()) add("换位置后首句：日文中位 ${ms(median(ja))}，中文中位 ${ms(median(jumps.mapNotNull { it.zhMs }))}（${jumps.size} 次）")
        val extra = if (unscreened > 0) "；未经音乐识别 $unscreened" else ""
        add("跳过的音乐段：YAMNet $musicSkipped，非日语 $nonJapanese；没人说话 $quietSkipped；两头剪掉 ${trimmedSec.roundToInt()} s$extra")
        val errors = asrErrors.size + translateErrors.size
        if (errors > 0) add("错误 $errors 次（详见报告）")
    }

    fun report(glossary: Glossary): String = buildString {
        appendLine("Radikall 字幕诊断 · 开始于 $startedAt · 运行 ${elapsed() / 1000} s")
        appendLine("App: ${PlatformRuntimeInfo.versionName} · ${PlatformEnvironment.platformType} · ${subtitleDeviceInfo()}")
        appendLine("节目: $program")
        appendLine("转写: ${asr?.label ?: "没有"}")
        appendLine("翻译: ${mt?.label ?: "没有（只显示日文）"}")
        appendLine()
        appendLine("[音乐识别 YAMNet] ${modelError?.let { "失败：$it" } ?: "加载 ${ms(modelLoadMs)}"}；分类 ${classify.size} 次，每分钟音频 ${ms(perMinute(classify))}")
        appendLine("[解码] ${decodes.size} 次，每分钟音频 ${ms(perMinute(decodes))}")
        appendLine("[分片] 播放列表 ${playlists.size} 次，中位 ${ms(median(playlists))}；分片 ${segments.sumOf { it.count }} 个 ${mb(segments.sumOf { it.bytes })}，每批中位 ${ms(median(segments.map { it.ms }))}")
        val asrSec = asrDone.sumOf { it.audioSec }
        val asrCost = if (asr?.custom == true) "自定义服务，不估算费用" else "约 ¥${(asrSec * ASR_YUAN_PER_SEC).fixed(3)}"
        appendLine("[转写] ${asrDone.size} 段，${asrSec.fixed(0)} s 音频（$asrCost），上传 ${mb(asrDone.sumOf { it.bytes })}，往返中位 ${ms(median(asrDone.map { it.ms }))}")
        appendLine("  官方逐字稿代替转写 $scriptViews 段，${scriptSec.fixed(0)} s")
        appendLine("  音乐段：YAMNet 跳过 $musicSkipped，没人说话跳过 $quietSkipped，两头剪掉 ${trimmedSec.fixed(0)} s，非日语丢弃 $nonJapanese，未经音乐识别就送转写 $unscreened；说话段 $speech")
        lead?.let { (now, done) -> appendLine("  提前处理：现在提前 ${(now / 60_000.0).fixed(1)} 分钟${if (done) "，已处理到节目结尾" else ""}") }
        live?.let { (behind, ahead) -> appendLine("  直播：播放位置落后最新音频 ${(behind / 1000.0).fixed(1)} s，字幕处理到播放位置后 ${(ahead / 1000.0).fixed(1)} s") }
        asrErrors.takeLast(5).forEach { appendLine("  错误：$it") }
        val usages = translations.mapNotNull { it.usage }
        val total = ChatUsage(usages.sumOf { it.input }, usages.sumOf { it.cached }, usages.sumOf { it.output })
        val mtCost = if (mt?.custom == true) "自定义服务，不估算费用" else "约 ¥${chatYuan(total, Clock.System.now().toEpochMilliseconds()).fixed(3)}"
        appendLine("[翻译] ${translations.size} 批 ${translations.sumOf { it.lines }} 行，首字中位 ${ms(median(translations.mapNotNull { it.firstTextMs }))}，完成中位 ${ms(median(translations.map { it.totalMs }))}")
        appendLine("  tokens 输入 ${total.input}（缓存命中 ${total.cached}）/ 输出 ${total.output}（$mtCost）")
        translateErrors.takeLast(5).forEach { appendLine("  错误：$it") }
        glossaryNotes.takeLast(16).forEach { appendLine("  术语表：$it") }
        appendLine("  术语表现在：${glossary.entries.joinToString("、") { "${it.ja}[${it.kind.label}]" }}")
        appendLine("  候选：${glossary.candidates.values.joinToString("、") { it.entry.ja }.ifEmpty { "无" }}")
        if (jumps.isNotEmpty()) {
            appendLine("[每次换位置后的首句]（那个位置往后 90 s 内；「—」多半是那里在放歌）")
            jumps.takeLast(12).forEach { appendLine("  ${clock(it.position)}：日文 ${ms(it.jaMs)}，中文 ${ms(it.zhMs)}") }
        }
        appendLine()
        appendLine("[事件]")
        (events + translateEvents).sortedBy { it.at }.forEach { appendLine("  +${(it.at / 1000.0).fixed(1)}s ${it.kind}: ${it.text}") }
    }

    companion object {
        const val TRANSLATE = "translate"

        private fun median(values: List<Long>): Long? = values.sorted().getOrNull(values.size / 2)
        private fun perMinute(runs: List<Pair<Double, Long>>): Long? =
            if (runs.isEmpty()) null else (runs.sumOf { it.second } / maxOf(1.0 / 60, runs.sumOf { it.first } / 60)).toLong()

        private fun ms(value: Long?): String = when {
            value == null -> "—"
            value >= 10_000 -> "${(value / 1000.0).fixed(1)} s"
            else -> "$value ms"
        }

        private fun mb(bytes: Int) = "${(bytes / 1e6).fixed(1)} MB"
    }
}

/** 报告里的设备信息：系统版本和机型，不含任何能认出是谁的东西。 */
internal expect fun subtitleDeviceInfo(): String
