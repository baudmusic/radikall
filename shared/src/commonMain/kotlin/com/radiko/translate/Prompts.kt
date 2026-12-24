package com.radiko.translate

import com.radiko.settings.AppLanguage
import com.radiko.text.nfkc
import kotlin.math.ceil

/**
 * 翻译页面文字的两种格式，都是忠实、完整地译，不概括、不缩短；版面放不放得下由页面自己折叠。
 * Part：时间轴的一段，「标题｜摘要」；Text：节目介绍、人物简介这些，一行一段。
 * [items]、[chars]：一次请求最多几条、原文最多多少字，长的分几次发，前面的先出来。
 */
enum class TextFormat(internal val tag: String, internal val items: Int, internal val chars: Int) {
    Part("part", 10, 1_500),
    Text("text", 40, 1_200),
}

/** 译成什么；null 是不用翻（界面就是日文）。 */
internal val AppLanguage.translationTarget: String?
    get() = when (this) {
        AppLanguage.SIMPLIFIED_CHINESE -> "简体中文"
        AppLanguage.TRADITIONAL_CHINESE -> "繁體中文（台灣用語）"
        AppLanguage.ENGLISH -> "English"
        AppLanguage.KOREAN -> "한국어"
        AppLanguage.JAPANESE -> null
    }

private val RULES = listOf(
    "忠实、完整地译出原文的意思：不概括，不省略，也不要加原文没有的内容。你知道但原文没写的（作品、经历、奖项）一律不写。",
    "译文要自然流畅，像本来就用这种语言写的，不要逐字硬译。",
    "日本人的名字、艺名、团体名、曲名保留日文原文，汉字也不改写；作品名用《》，没有通行译名的保留原文。",
)

private val WHITESPACE = Regex("\\s+")

/** 提示词跟 Web 端 translate/prompts.ts 一字不差，改一边要一起改。 */
internal fun buildTextPrompt(format: TextFormat, language: AppLanguage, context: String, sources: List<String>): String {
    val target = language.translationTarget ?: return ""
    val about = if (context.isEmpty()) "" else "「$context」"
    val intro: String
    val shape: String
    if (format == TextFormat.Part) {
        intro = "下面是日本电台节目${about}各段内容的标题和摘要，译成$target。"
        shape = "没有摘要的，摘要写「-」。每段输出一行，编号和原文一致，格式：[编号] 标题｜摘要"
    } else {
        intro = "下面是日本电台网站上${about}的介绍，每行一段，译成$target。"
        shape = "逐行翻译，不合并。每行输出一行，编号和原文一致，格式：[编号] 译文"
    }
    return "$intro\n规则：\n" + (RULES + shape).mapIndexed { i, rule -> "${i + 1}. $rule" }.joinToString("\n") + "\n\n" +
        sources.mapIndexed { i, source -> "[${i + 1}] ${WHITESPACE.replace(source, " ")}" }.joinToString("\n")
}

internal fun textMaxTokens(sources: List<String>): Int = 300 + ceil(sources.sumOf { it.length } * 2.0).toInt()

private val LINE = Regex("^\\s*[\\[【]?(\\d{1,3})[\\]】.、:：]\\s*(.+?)\\s*$")

/** 从（可能还没收完的）输出里取已经完整的行。 */
internal fun parseTextLines(content: String, count: Int, complete: Boolean): Map<Int, String> {
    val lines = content.split('\n').map { it.removeSuffix("\r") }.let { if (complete) it else it.dropLast(1) }
    val result = linkedMapOf<Int, String>()
    for (line in lines) {
        val match = LINE.find(line) ?: continue
        val n = match.groupValues[1].toInt()
        if (n in 1..count && n !in result) result[n] = match.groupValues[2]
    }
    return result
}

private val PUNCTUATION = Regex("[\\s・·'’\"“”!！?？.,、。&＆\\-‐–—~〜～:：/／()（）]+")
private fun plain(text: String): String = PUNCTUATION.replace(text.nfkc().lowercase(), "")

private val KANA_WORD = Regex("[ぁ-ゖァ-ヺー]{2,}")
private val LONG_NUMBER = Regex("\\d{3,}")
private val WORK_TITLE = Regex("《([^》]+)》")
private val LATIN_WORD = Regex("[A-Za-z]{2}")
private val LONG_KATAKANA = Regex("[ァ-ヺー]{4}")
private val QUOTED = Regex("[「『《【“][^」』》】”]*[」』》】”]")
private val JAPANESE_GRAMMAR = Regex("を|です|ます|した|する|ました")

/**
 * 译文里有没有原文没有的东西，或者根本没翻；这样的译文不用。
 * 假名、三位以上的数字、作品名里的英文按规则都是照抄原文的，在原文里找不到就是编的（「角松敏生」的简介只有出身地，却译出了一首别人的歌）。
 */
internal fun isInvented(source: String, text: String): Boolean {
    val known = plain(source)
    val given = text.nfkc()
    if (KANA_WORD.findAll(given).any { plain(it.value) !in known }) return true
    // 原文写「75年」，译成「1975 年」不算。
    if (LONG_NUMBER.findAll(given).map { it.value }.any { it !in known && !(it.length == 4 && "${it.substring(2)}年" in known) }) return true
    // 作品名：英文的一定要在原文里；原文是片假名、译成英文的没法比，放过。
    val titles = WORK_TITLE.findAll(given).map { it.groupValues[1] }.filter { LATIN_WORD.containsMatchIn(it) }
    if (titles.any { plain(it) !in known } && !LONG_KATAKANA.containsMatchIn(source.nfkc())) return true
    // 书名号外面还有日文的助词、动词：没翻。
    return JAPANESE_GRAMMAR.containsMatchIn(QUOTED.replace(given, ""))
}
