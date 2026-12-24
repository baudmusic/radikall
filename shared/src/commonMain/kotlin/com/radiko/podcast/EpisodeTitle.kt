package com.radiko.podcast

import com.radiko.text.nfkc
import kotlinx.serialization.Serializable

/*
 * 单集标题的整理。各台的写法五花八门：「2026/12/15 サカナクション山口一郎のオールナイトニッポン(ゲスト:吉井和哉)」
 * 「#348 SixTONESのANNサタデースペシャル12月12日放送」。日期另外有一栏，节目名就写在上面，都去掉，只留这一集说了什么、谁来。
 * 和 Web 端 podcast/titles.ts 是同一套规则，改一边要一起改。
 */

@Serializable
data class EpisodeTitle(
    /** 整理后的标题；日期和节目名以外什么都没写的是空的。 */
    val text: String,
    /** 只写了嘉宾是谁。 */
    val guest: String? = null,
    /** 标题里写的播出日 yyyyMMdd（播客常常晚几天才发布）。 */
    val day: String? = null,
)

/** 和 JavaScript 的 \s 一样：全角空格、不换行空格也算。 */
private const val W = "\\s\\u3000\\u00a0"
private const val D = "[0-9０-９]"
private const val WEEKDAY = "(?:[$W]*[（(〈<][月火水木金土日](?:曜日?|[・･]祝)?[）)〉>])?"

/** 日期后面跟着的字；也有「OA」「放送分」写在前面括号里的。 */
private const val AIRED = "(?:[$W]*(?:放送分|放送回|放送より|放送予定|放送|配信|OA|O\\.A\\.?|アフタートーク))?"
private val DATE = Regex(
    "[【\\[［（(]?[$W]*(?:($D{4}|$D{2})[$W]*[年/.\\-／．][$W]*)?($D{1,2})[$W]*[月/.\\-／．][$W]*($D{1,2})[$W]*日?$WEEKDAY[$W]*[】\\]］）)]?$AIRED[$W]*[】\\]］）)]?",
)
private val COMPACT_DATE = Regex("^(20\\d{2})(\\d{2})(\\d{2})(?:_[A-Za-z]{3})?[_$W]+")

/** 开头的集数：#46、ep.304、Vol.86、第112回、◆293。 */
private val NUMBER = Regex("^(?:[#＃◆◇■●][$W]*$D+(?:_$D+)?|(?:ep|vol|episode|page)[.．$W\\-]*$D+|第[$W]*$D+[$W]*(?:回|話|杯目|夜|集))[$W:：.．\\-–]*", RegexOption.IGNORE_CASE)
private const val EDGE_CHARS = "$W:：、,，・･\\-–—~〜_/／|｜＋+"

/** 开头的「～」去掉；末尾的留着，多半是「～…～」的后一半。 */
private val EDGE = Regex("^[${EDGE_CHARS}～]+|[$EDGE_CHARS]+$")
private val EMPTY_PAIR = Regex("[【［\\[（(「『《〈][$W]*[】］\\]）)」』》〉]")
private val BLANKS = Regex("[$W]+")
private val STARTS_WITH_DIGIT = Regex("^$D")
private val BEFORE_DIGIT = Regex("[0-9０-９.#＃]")
private val SAYS_DATE = Regex("月|OA|放送|配信")
private val LEFTOVER_NO = Regex("の[$W]*$")
private val GUEST = Regex("^(?:本日の)?ゲスト[$W]*(?:[:：]|は|[$W])[$W]*(.+)$")

private val BRACKETED = Regex("[【［\\[][^】］\\]]*[】］\\]]")
private val PODCAST_WORD = Regex("(?<![A-Za-z0-9_])(?:the[$W]+)?podcast(?![A-Za-z0-9_])|ポッドキャスト", RegexOption.IGNORE_CASE)
private val ROUND = Regex("[（(][^）)]*[）)]")
private val DASH = Regex("[$W]*[-–—][$W]*(?=[^$W]{4})")
private val PRESENTS = Regex("[$W]+presents[$W]+", RegexOption.IGNORE_CASE)

private fun Char.isWordLike(): Boolean = isLetterOrDigit() || category == CharCategory.LETTER_NUMBER || category == CharCategory.OTHER_NUMBER

/** 比较用：全角半角、大小写、空格、标点都不算。连着每个字原来在哪里。 */
private class Folded(val text: String, val at: List<Int>)

private fun fold(value: String): Folded {
    val text = StringBuilder()
    val at = mutableListOf<Int>()
    var index = 0
    while (index < value.length) {
        val pair = value[index].isHighSurrogate() && index + 1 < value.length && value[index + 1].isLowSurrogate()
        if (pair) {
            // 少见的汉字（𠮷）算字，表情符号不算。
            if (value[index] >= '\uD840') {
                text.append(value, index, index + 2)
                at += index
                at += index
            }
            index += 2
            continue
        }
        for (plain in value[index].toString().nfkc().lowercase()) {
            if (plain.isWordLike()) {
                text.append(plain)
                at += index
            }
        }
        index += 1
    }
    return Folded(text.toString(), at)
}

/** 频道名去掉【オールナイトニッポンPODCAST】、Podcast 这些后缀；再给几个更短的写法，标题里常常只写一半。 */
private fun channelNames(channel: String): List<String> {
    val plain = channel.replace(BRACKETED, " ").replace(PODCAST_WORD, " ").trim()
    val unwrapped = plain.replace(ROUND, " ").trim()
    // 「大竹メインディッシュ - 大竹まことゴールデンラジオ！」「ベルク presents 乃木坂46の…」：一半也算。
    val parts = (plain.split(DASH) + plain.split(PRESENTS).drop(1)).map { it.trim() }.filter { fold(it).text.length >= 6 }
    val names = listOf(channel, plain, unwrapped) + parts
    return (names + names.map { it.replaceFirst("オールナイトニッポン", "ANN") }).map { fold(it).text }.distinct().filter { it.length >= 4 }.sortedByDescending { it.length }
}

private fun cutName(title: String, names: List<String>): String {
    val folded = fold(title)
    for (name in names) {
        val found = folded.text.indexOf(name)
        if (found < 0) continue
        val from = folded.at[found]
        val last = folded.at[found + name.length - 1]
        var to = last + if (title[last].isHighSurrogate()) 2 else 1
        // 名字后面紧跟着的「！」「。」是名字的一部分。
        while (to < title.length && title[to] in "！!。?？") to += 1
        return "${title.substring(0, from)} ${title.substring(to)}"
    }
    return title
}

private val PAIRS = mapOf('（' to '）', '(' to ')', '【' to '】', '[' to ']', '［' to '］', '「' to '」', '『' to '』', '《' to '》')
private fun half(char: Char): String = char.toString().nfkc()

/** 去掉日期、节目名以后会剩下半边括号：没有配对的去掉。全角半角混着配的也算一对。 */
private fun balance(value: String): String {
    val open = mutableListOf<Pair<Int, String>>()
    val drop = mutableSetOf<Int>()
    value.forEachIndexed { index, char ->
        val close = PAIRS[char]
        if (close != null) {
            open += index to half(close)
        } else if (PAIRS.containsValue(char)) {
            val at = open.indexOfLast { it.second == half(char) }
            if (at < 0) {
                drop += index
            } else {
                while (open.size > at + 1) drop += open.removeAt(open.lastIndex).first
                open.removeAt(at)
            }
        }
    }
    open.forEach { drop += it.first }
    return if (drop.isEmpty()) value else value.filterIndexed { index, _ -> index !in drop }
}

/** 去掉空括号、首尾的标点；整个写在一对圆括号、方括号里的，括号也去掉。 */
private fun tidy(value: String): String {
    val text = balance(value).replace(EMPTY_PAIR, " ").replace(BLANKS, " ").replace(EDGE, "")
    if (text.isEmpty() || text[0] !in "（(【[［") return text
    val open = half(text[0])
    val close = half(PAIRS.getValue(text[0]))
    var depth = 0
    text.forEachIndexed { index, char ->
        if (half(char) == open) depth += 1 else if (half(char) == close) depth -= 1
        if (depth == 0) return if (index == text.lastIndex) text.substring(1, text.length - 1).replace(EDGE, "") else text
    }
    return text
}

/** 1970 年起的第几天；2 月 31 日这种往后顺延。 */
private fun dayNumber(year: Int, month: Int, day: Int): Int = kotlinx.datetime.LocalDate(year, month, 1).toEpochDays() + day - 1

/** [published]：发布的那天 yyyyMMdd，标题里没写年份时用它来定。 */
internal fun episodeTitle(title: String, channel: String, published: String): EpisodeTitle {
    var text = title.trim { it.isWhitespace() }
    var day: String? = null
    val publishedAt = dayNumber(published.substring(0, 4).toInt(), published.substring(4, 6).toInt(), published.substring(6, 8).toInt())
    fun keepDay(year: String, month: String, date: String): Boolean {
        val m = month.nfkc().toInt()
        val d = date.nfkc().toInt()
        if (m !in 1..12 || d !in 1..31) return false
        val md = m.toString().padStart(2, '0') + d.toString().padStart(2, '0')
        val y = year.nfkc()
        // 没写年份：发布以前最近的那一次。
        val full = when (y.length) {
            4 -> y.toInt()
            2 -> "20$y".toInt()
            else -> published.substring(0, 4).toInt() - if (md > published.substring(4)) 1 else 0
        }
        // 差得太远的是在说别的日子（「1月9日横須賀芸術劇場」），留着。
        if (publishedAt - dayNumber(full, m, d) !in -1..60) return false
        if (day == null) day = "$full$md"
        return true
    }
    COMPACT_DATE.find(text)?.let { match ->
        val (year, month, date) = match.destructured
        if (keepDay(year, month, date)) text = text.substring(match.value.length)
    }
    val dated = text
    text = dated.replace(DATE) { match ->
        val whole = match.value
        val (year, month, date) = match.destructured
        // 数字中间的（「259_1」「2.5次元」）、没写年份也没写「月」「放送」的（「1-2」）不是日期。
        val inNumber = STARTS_WITH_DIGIT.containsMatchIn(whole) && dated.getOrNull(match.range.first - 1)?.let { BEFORE_DIGIT.matches(it.toString()) } == true
        if (inNumber || year.isEmpty() && !SAYS_DATE.containsMatchIn(whole)) whole else if (keepDay(year, month, date)) " " else whole
    }
    val cut = cutName(text, channelNames(channel))
    // 「峯村健司と松本秀夫のジェントル！ジェントル？」去掉节目名以后剩一个「の」。
    text = tidy(if (cut == text) text else cut.replace(LEFTOVER_NO, ""))
    val bare = tidy(text.replaceFirst(NUMBER, ""))
    // 除了集数什么都没写的，集数留着。
    if (fold(bare).text.length >= 2) text = bare
    val guest = GUEST.find(text)?.groupValues?.get(1)?.let(::tidy)
    return EpisodeTitle(if (fold(text).text.length >= 2) text else "", guest, day)
}
