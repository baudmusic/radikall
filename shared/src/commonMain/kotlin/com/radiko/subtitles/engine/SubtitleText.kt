package com.radiko.subtitles.engine

import kotlin.math.abs
import kotlin.math.min

/*
 * 转写结果的文字处理：非日语判断、幻觉句、接缝去重、分句、口头语清理。规则来自 subtitle-lab 两轮样张，
 * 和 Web 端 webApp/src/subtitles/engine/text.ts 一致（SubtitleTextTest 里有对照）。
 */

/** 正则里的空白：Java 的 \s 不含全角空格，这里补上。 */
internal const val WS = "\\s\\u00A0\\u2000-\\u200A\\u2028\\u2029\\u202F\\u3000\\uFEFF"

private val NORM = Regex("[$WS、。,.!！?？・「」『』:：…~〜ー\\-]")

/** 去掉空白和标点，比较文字时用。 */
internal fun norm(text: String): String = NORM.replace(text, "")

/** 片假名换成平假名（一个字换一个字，长度不变）。同一个音 Qwen3-ASR 有时写平假名、有时写片假名（「やばい」「ヤバイ」）。 */
internal fun toHiragana(text: String): String = buildString(text.length) {
    text.forEach { append(if (it in 'ァ'..'ヶ') it - 0x60 else it) }
}

internal fun levenshtein(a: String, b: String): Int {
    if (a == b) return 0
    val prev = IntArray(b.length + 1) { it }
    for (i in 1..a.length) {
        var diag = prev[0]
        prev[0] = i
        for (j in 1..b.length) {
            val tmp = prev[j]
            prev[j] = minOf(prev[j] + 1, prev[j - 1] + 1, diag + if (a[i - 1] == b[j - 1]) 0 else 1)
            diag = tmp
        }
    }
    return prev[b.length]
}

private val NOT_LETTERS = Regex("[$WS\\p{P}\\p{S}\\d０-９]")

/**
 * 要求 language=ja 却输出大段非日文 → 判为唱歌（Qwen3-ASR 在歌词上会改用中文或英文）。
 * 日语句子几乎都有假名。样张：英文歌 16/16，日语歌 1/7，0 误杀。
 */
internal fun isNonJapanese(text: String): Boolean {
    val letters = NOT_LETTERS.replace(text, "")
    if (letters.length < 4) return false
    val kana = letters.count { it in '\u3040'..'\u30FF' }
    val latin = letters.count { it in 'A'..'Z' || it in 'a'..'z' || it in 'Ａ'..'Ｚ' || it in 'ａ'..'ｚ' }
    return kana.toDouble() / letters.length < 0.1 || latin.toDouble() / letters.length > 0.6
}

/**
 * 同一小段连着吐很多遍（「わわわわ…」359 个字）：听写模型遇到尖叫、大笑、笑场时会卡住，官方逐字稿平均每档节目就有一处。
 * 数字不算（电话号码、金额）。
 */
internal val REPEATS = Regex("([^0-9]{1,20}?)\\1{3,}")

/** 重复的部分到这么长才收短；再短的多半真是这么说的（「そうそうそうそう」「あああああ」）。 */
private const val REPEAT_MIN_CHARS = 20

/** 把卡住的重复收成三遍。 */
internal fun squashRepeats(text: String): String = REPEATS.replace(text) { match ->
    if (match.value.length < REPEAT_MIN_CHARS) match.value else match.groupValues[1].repeat(3)
}

/** ASR 在音乐、静音上编出来的句子（Whisper 为主，Qwen3-ASR 很少见，顺手一起过滤）。 */
internal val HALLUCINATIONS = Regex(
    "ご視聴ありがとうございました|ご清聴ありがとうございました|チャンネル登録|高評価|最後までご覧|作詞|作曲|編曲|初音ミク|" +
        "^[(（\\[［]?(テーマ|BGM|背景)?音楽[)）\\]］]?。?$",
)

/** 接缝去重：上一段结尾和这一段开头重复了多少个字（规范化后，容许少量错字，错一个字扣 3 分）。平假名、片假名当成一样。 */
internal fun seamMatchLen(prevText: String, nextText: String): Int {
    val previous = toHiragana(norm(prevText))
    val next = toHiragana(norm(nextText))
    var matched = 0
    var best = 0
    for (k in minOf(previous.length, next.length, 60) downTo 3) {
        val distance = levenshtein(previous.takeLast(k), next.take(k))
        val ok = if (k <= 5) distance == 0 else distance.toDouble() / k <= 0.25
        if (ok && k - 3 * distance > best) {
            best = k - 3 * distance
            matched = k
        }
    }
    return matched
}

/** 规范化后的前 [k] 个字对应原文的位置（连带后面的标点）。 */
internal fun cutNormalized(text: String, k: Int): Int {
    var count = 0
    var cut = 0
    while (cut < text.length && count < k) {
        if (norm(text[cut].toString()).isNotEmpty()) count++
        cut++
    }
    while (cut < text.length && norm(text[cut].toString()).isEmpty()) cut++
    return cut
}

private val SPACES = Regex("[$WS]+")
private val SENTENCE = Regex("[^。！？!?]+[。！？!?」』]*|[。！？!?]+")

/** 分句：按 。！？ 切，太短的并进前一句，太长的在 、 处再切一刀（一屏放得下）。 */
internal fun splitSentences(text: String, maxLen: Int = 42): List<String> {
    val out = mutableListOf<String>()
    SENTENCE.findAll(SPACES.replace(text, " ").trim()).map { it.value.trim() }.filter { it.isNotEmpty() }.forEach { piece ->
        if (out.isNotEmpty() && norm(piece).length < 4) {
            out[out.lastIndex] += piece
            return@forEach
        }
        // 长句在靠近中间的 、 处切开。
        var rest = piece
        while (rest.length > maxLen) {
            val commas = rest.indices.filter { rest[it] == '、' && it >= 8 && it <= rest.length - 8 }
            if (commas.isEmpty()) break
            val target = min(maxLen.toDouble(), rest.length / 2.0)
            val cut = commas.minBy { abs(it - target) } + 1
            out += rest.substring(0, cut)
            rest = rest.substring(cut)
        }
        out += rest
    }
    return out
}

/*
 * 显示前清理口头语（原文另外保留，翻译用原文）。Qwen3-ASR 的口头语后面常常不带逗号（「あのよく」「まマッチョ」「えっとそれこそ」），
 * 所以按写法分几种，只删能确定是口头语的，「あの人」「その話」「まあまあ」「えー！」「まだ」「また」都不动：
 * 1. 「えっと」「ええと」「えーと」：没有别的意思，在哪里都删；
 * 2. 带长音的「あのー」「そのー」「えー」「んー」「うーん」「あー」（后面是 ！？ 时是感叹，不删）；
 * 3. 「あの」「その」「まあ」「ま」后面紧跟 、 或 …；
 * 4. 「まあ」「ま」后面紧跟汉字或片假名（「ま何とか」「まマッチョ」）；
 * 5. 「あの」「その」后面紧跟另一个口头语或副词（「あのよく」「そのもう」「あのえっと」）。
 * 除了第 1 种，都只在句首、标点或空格后面才算（「それこそあの彼」里的あの不动）。
 */
private const val START = "(^|[。！？!?、，,$WS」』])"
internal const val HAN_KATA = "\\p{script=Han}\\p{script=Katakana}"
private val FILLER_RULES = listOf(
    "()(?:えーっと|えーと|ええっと|ええと|えっと)[、，,…$WS]*",
    "${START}えと[、，,…$WS]*",
    "$START(?:あのー+|そのー+|えー+|んー+|うーん+|あー+)(?![ー！？!?])[、，,…$WS]*",
    "$START(?:あの|その|まあ|まぁ|ま)[、，,…]+[$WS]*",
    "$START(?:まあ|まぁ|ま)(?=[$HAN_KATA])",
    "$START(?:あの|その)(?=えっと|えー|まあ|ま[、$HAN_KATA]|もう|やっぱ|なんか|よく|ちょっと|すご|本当|ほんと|ね[、。]|さ[、。])",
).map { Regex(it) }

private val LEADING_COMMAS = Regex("^[、，,…$WS]+")
private val DOUBLE_COMMAS = Regex("、{2,}")
private val COMMA_AFTER_STOP = Regex("([。！？!?])[、，,。]+")
private val ONLY_STOPS = Regex("^[。]+$")

internal fun cleanFillers(text: String): String {
    var out = text
    for (round in 0 until 4) {
        val next = FILLER_RULES.fold(out) { value, rule -> rule.replace(value) { it.groupValues[1] } }
        if (next == out) break
        out = next
    }
    return out
        .replace(LEADING_COMMAS, "")
        .replace(DOUBLE_COMMAS, "、")
        .replace(COMMA_AFTER_STOP) { it.groupValues[1] }
        .replace(ONLY_STOPS, "")
        .trim()
}
