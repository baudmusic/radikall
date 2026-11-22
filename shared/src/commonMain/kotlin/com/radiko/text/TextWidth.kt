package com.radiko.text

/**
 * radiko 的台名、节目名、歌名和艺人名里常有全角英数（「ＨＢＣラジオ」「Ｍｒｓ．ＧＲＥＥＮ　ＡＰＰＬＥ」），显示出来字距很松。这里转成半角：
 *
 * - 全角字母、数字一律转；
 * - 全角符号和全角空格看所处的是不是英文：往两边越过空格和符号，各找最近的一个字，
 *   两边都是英文字母或数字才转（一边到了开头或结尾也算，但不能两边都是）。
 *   「Ｖｏｌ．２」→「Vol.2」「ＥＡＳＹ，　ＮＯ　ＷＡＹ」→「EASY, NO WAY」「Ｈｅｙ！　Ｓａｙ！」→「Hey! Say!」「＝ＬＯＶＥ」→「=LOVE」；
 *   日文语境里的「らじお！」「ニチレイプレゼンツ　オードリー」「Rhythm Station　エフエム山形」保持原样；
 * - 括号成对处理：括号里全是英文、括号前紧挨着的也是英文（或在开头）才一起转，
 *   「ｕｍｂｒｅｌｌａ　（Ａｌｂｕｍ　Ｖｅｒｓｉｏｎ）」→「umbrella (Album Version)」，
 *   「ニッポン（６）」→「ニッポン（6）」，不会出现「（6)」这种不成对的样子；
 * - 「～」一律不动。
 *
 * Web 端 webApp/worker/src/text.ts 是同一套规则。
 */
fun String.narrowAlphanumerics(): String {
    if (none { it in FULLWIDTH_ASCII || it == IDEOGRAPHIC_SPACE }) return this
    val chars = CharArray(length) { index ->
        val char = this[index]
        if (char.isFullwidthAlphanumeric()) char - FULLWIDTH_OFFSET else char
    }
    narrowBracketPairs(chars)
    // 先全部判断完再替换，判断结果不受替换顺序影响。
    val narrowed = chars.copyOf()
    for (index in chars.indices) {
        val char = chars[index]
        val narrow = when {
            char == IDEOGRAPHIC_SPACE -> ' '
            char.isFullwidthSymbol() -> char - FULLWIDTH_OFFSET
            else -> continue
        }
        val before = chars.anchor(index, step = -1)
        val after = chars.anchor(index, step = 1)
        val latin = (before == null || before.isLatinAlphanumeric()) &&
            (after == null || after.isLatinAlphanumeric()) &&
            (before != null || after != null)
        if (latin) narrowed[index] = narrow
    }
    return narrowed.concatToString()
}

/** 括号里全是英文、前面紧挨着的也是英文（或在开头）的全角括号对，两边一起转成半角。 */
private fun narrowBracketPairs(chars: CharArray) {
    for (open in chars.indices) {
        val close = BRACKETS[chars[open]] ?: continue
        val end = chars.findClosing(open, close)
        if (end < 0) continue
        val before = chars.previousNonSpace(open)
        val inner = (open + 1 until end).all { chars[it].isLatinText() }
        if (inner && (before == null || before.code <= 0x7E || before.isLatinAlphanumeric())) {
            chars[open] = chars[open] - FULLWIDTH_OFFSET
            chars[end] = close - FULLWIDTH_OFFSET
        }
    }
}

private fun CharArray.findClosing(open: Int, close: Char): Int {
    var depth = 0
    for (index in open + 1 until size) {
        when (this[index]) {
            this[open] -> depth++
            close -> if (depth == 0) return index else depth--
        }
    }
    return -1
}

private fun CharArray.previousNonSpace(index: Int): Char? =
    (index - 1 downTo 0).map { this[it] }.firstOrNull { it != ' ' && it != IDEOGRAPHIC_SPACE }

/** 从 [index] 往 [step] 方向越过空格和符号，找到的第一个字；到头了返回 null。 */
private fun CharArray.anchor(index: Int, step: Int): Char? {
    var cursor = index + step
    while (cursor in indices) {
        val char = this[cursor]
        if (!char.isFiller()) return char
        cursor += step
    }
    return null
}

private val FULLWIDTH_ASCII = '！'..'～'
private const val IDEOGRAPHIC_SPACE = '　'
private const val FULLWIDTH_OFFSET = 0xFEE0
private const val WAVE_DASH = '～'
private val BRACKETS = mapOf('（' to '）', '［' to '］', '｛' to '｝', '＜' to '＞')
private val CLOSING_BRACKETS = BRACKETS.values.toSet()

private fun Char.isFullwidthAlphanumeric(): Boolean =
    this in '０'..'９' || this in 'Ａ'..'Ｚ' || this in 'ａ'..'ｚ'

/** 按语境决定转不转的全角符号：括号成对另算，「～」不动。 */
private fun Char.isFullwidthSymbol(): Boolean =
    this in FULLWIDTH_ASCII && this != WAVE_DASH && this !in BRACKETS && this !in CLOSING_BRACKETS

/** 找语境时可以越过的字：空格和符号。 */
private fun Char.isFiller(): Boolean =
    this == ' ' || this == IDEOGRAPHIC_SPACE || isFullwidthSymbol() ||
        (code in 0x21..0x7E && !isLatinAlphanumeric())

/** 英文字母或数字，含 é、ñ 这类带符号的拉丁字母。 */
private fun Char.isLatinAlphanumeric(): Boolean =
    this in '0'..'9' || this in 'A'..'Z' || this in 'a'..'z' ||
        (code in 0xC0..0x24F && this != '×' && this != '÷')

/** 括号里允许出现的字：拉丁文字、空格、全角英数和符号。 */
private fun Char.isLatinText(): Boolean =
    code < 0x300 || this == IDEOGRAPHIC_SPACE || this in FULLWIDTH_ASCII
