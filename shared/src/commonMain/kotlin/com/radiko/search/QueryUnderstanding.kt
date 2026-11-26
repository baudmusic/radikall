package com.radiko.search

/**
 * 用户搜的是什么、实际拿哪些日文写法去 radiko 搜（canvas「多语言搜索」）。
 *
 * radiko 自己只认日文：汉字、假名读音（读音要一字不差）。这里在交给它之前先换写，最多换出 3 种一起搜：
 * 1. 简称 / 通称（サンソン → サンデー・ソングブック），命中时结果里那档节目置顶成「最佳匹配」；
 * 2. 中英韩常用词（爵士 / jazz / 재즈 → ジャズ）；
 * 3. 简体 / 繁体汉字 → 日文字形（达→達，OpenCC 对照表）；
 * 4. 平假名 ↔ 片假名；
 * 5. 英文常用词 ⇄ 片假名（sunday songbook → サンデー ソングブック，マイ・ブルース・ライフ → my blues life）；
 * 6. 罗马字、韩文 → 片假名（按发音，radiko 用读音去对汉字的名字）。
 * 不猜错别字、不做模糊匹配。Web 端 webApp/src/search/understand.ts 是同一套规则。
 */
data class SearchPlan(
    /** 整理过的原文（全角半角、空白统一）。 */
    val original: String,
    /** 依次去搜的词，第一个是原文；最多 [MAX_KEYS] 个。 */
    val keys: List<String>,
    /** 简称 / 通称命中时的日文搜索词。 */
    val aliasKey: String?,
    /** 按发音换写得到的词（罗马字、韩文、假名互换）：radiko 用它们按读音搜到的是汉字名字，要另外认出「实际是谁」。 */
    val readingKeys: Set<String>,
) {
    companion object {
        const val MAX_KEYS = 4
    }
}

object QueryUnderstanding {
    fun plan(raw: String): SearchPlan? {
        val original = clean(raw)
        if (original.isEmpty()) return null
        val folded = fold(original)
        val rewrites = linkedSetOf<String>()
        val reading = linkedSetOf<String>()

        val alias = SearchLexiconData.ALIASES[folded]
        alias?.let(rewrites::add)
        SearchLexiconData.GLOSSARY[folded]?.let(rewrites::add)
        toJapaneseHan(original).takeIf { it != original }?.let(rewrites::add)
        englishToKatakana(original)?.let(rewrites::add)
        katakanaToEnglish(original)?.let(rewrites::add)
        if (isKanaOnly(original)) {
            toKatakana(original).takeIf { it != original }?.let { rewrites += it; reading += it }
            toHiragana(original).takeIf { it != original }?.let { rewrites += it; reading += it }
        }
        romajiReadings(original).forEach { rewrites += it; reading += it }
        hangulToKatakana(original)?.let { rewrites += it; reading += it }

        val keys = (listOf(original) + rewrites.filter { it != original }).take(SearchPlan.MAX_KEYS)
        return SearchPlan(
            original = original,
            keys = keys,
            aliasKey = alias?.takeIf { it in keys },
            readingKeys = reading.filter { it in keys }.toSet(),
        )
    }

    /** 全角英数、全角空格 → 半角，空白合并，去掉首尾空白。 */
    fun clean(text: String): String = buildString {
        for (c in text.trim()) {
            when (c) {
                in '！'..'～' -> append((c.code - 0xFEE0).toChar())
                '　' -> append(' ')
                else -> append(c)
            }
        }
    }.replace(Regex("\\s+"), " ").trim()

    /** 比较用的折叠形式：小写、平假名 → 片假名、去掉空白和「・」（radiko 搜索也不看「・」）。 */
    fun fold(text: String): String = clean(text).lowercase().map { c ->
        if (c in 'ぁ'..'ゖ') (c.code + 0x60).toChar() else c
    }.filterNot { it.isWhitespace() || it in SEPARATORS }.joinToString("")

    /** 搜索词拆成几个词（radiko 把空格当「而且」）：每个词都折叠过。 */
    fun words(text: String): List<String> = clean(text).split(WORD_BREAK).map(::fold).filter { it.isNotEmpty() }

    private const val SEPARATORS = "・･·"
    private val WORD_BREAK = Regex("[\\s・･·]+")

    /**
     * 英文的词逐个换成片假名（认不出的词照留，radiko 会按英文去对），至少换了一个才算；用空格连起来。
     * 认不出的长词试着拆成两个认得的词（songbook → song + book）。
     */
    fun englishToKatakana(text: String): String? {
        if (!text.matches(Regex("[A-Za-z' -]+"))) return null
        val words = text.lowercase().split(Regex("[\\s-]+")).filter { it.isNotBlank() }
        var changed = false
        val out = words.map { word -> loanword(word)?.also { changed = true } ?: word }
        return out.joinToString(" ").takeIf { changed }
    }

    private fun loanword(word: String): String? {
        SearchLexiconData.LOANWORDS[word]?.let { return it }
        for (i in 2..word.length - 2) {
            val head = SearchLexiconData.LOANWORDS[word.substring(0, i)] ?: continue
            val tail = SearchLexiconData.LOANWORDS[word.substring(i)] ?: continue
            return head + tail
        }
        return null
    }

    /**
     * 片假名写的英文名（マイ・ブルース・ライフ）→ 英文（my blues life）：用「・」或空格分开的词逐个换；
     * 连在一起写的，整段能拆成认得的词（每段至少两个字）才换。有一个词换不了就不换。
     */
    fun katakanaToEnglish(text: String): String? {
        if (!isKanaOnly(text)) return null
        val words = toKatakana(text).split(WORD_BREAK).filter { it.isNotEmpty() }
        if (words.isEmpty()) return null
        val english = words.map { word -> REVERSE_LOANWORDS[word] ?: segment(word) ?: return null }
        return english.joinToString(" ")
    }

    private val REVERSE_LOANWORDS: Map<String, String> by lazy {
        val map = mutableMapOf<String, String>()
        SearchLexiconData.LOANWORDS.forEach { (english, katakana) -> map.putIfAbsent(katakana, english) }
        map
    }

    /** 把连写的片假名拆成认得的词（动态规划，每段至少两个字）。拆不开时为 null。 */
    private fun segment(word: String): String? {
        val best = arrayOfNulls<List<String>>(word.length + 1)
        best[0] = emptyList()
        for (end in 2..word.length) {
            for (start in 0..end - 2) {
                val before = best[start] ?: continue
                val english = REVERSE_LOANWORDS[word.substring(start, end)] ?: continue
                val candidate = before + english
                if (best[end] == null || candidate.size < best[end]!!.size) best[end] = candidate
            }
        }
        return best[word.length]?.takeIf { it.size >= 2 }?.joinToString(" ")
    }

    fun toJapaneseHan(text: String): String {
        val from = SearchLexiconData.HAN_FROM
        val to = SearchLexiconData.HAN_TO
        return text.map { c ->
            val index = from.indexOf(c)
            if (index >= 0) to[index] else c
        }.joinToString("")
    }

    fun toKatakana(text: String): String = text.map { c -> if (c in 'ぁ'..'ゖ') (c.code + 0x60).toChar() else c }.joinToString("")

    fun toHiragana(text: String): String = text.map { c -> if (c in 'ァ'..'ヶ') (c.code - 0x60).toChar() else c }.joinToString("")

    private fun isKanaOnly(text: String): Boolean =
        text.any { it in 'ぁ'..'ヿ' } && text.all { it in 'ぁ'..'ヿ' || it == 'ー' || it == ' ' || it == '・' }

    /**
     * 罗马字 → 片假名。只在整段都是能拼出来的罗马字、至少 3 个字母时才换；两个词时再试一次调换顺序
     * （英文习惯名在前姓在后：tatsuro yamashita → ヤマシタタツロウ）。
     */
    fun romajiReadings(text: String): List<String> {
        val normalized = text.lowercase()
            .replace("ā", "aa").replace("ī", "ii").replace("ū", "uu").replace("ē", "ee").replace("ō", "ou")
            // 英文拼法的外来语：action → アクション
            .replace("ction", "kushon").replace("tion", "shon")
        if (!normalized.matches(Regex("[a-z' -]+")) || normalized.count { it.isLetter() } < 3) return emptyList()
        val words = normalized.split(' ', '-').filter { it.isNotBlank() }
        val orders = if (words.size == 2) listOf(words, words.reversed()) else listOf(words)
        return orders.mapNotNull { order -> romajiToKatakana(order.joinToString("")) }.distinct()
    }

    fun romajiToKatakana(romaji: String): String? {
        val out = StringBuilder()
        var i = 0
        val s = romaji.lowercase()
        while (i < s.length) {
            val c = s[i]
            if (c == '\'') { i++; continue }
            // 促音：同一个辅音连写（kk、tt、tch）
            if (i + 1 < s.length && c == s[i + 1] && c !in "aeioun") { out.append('ッ'); i++; continue }
            if (c == 't' && s.startsWith("tch", i)) { out.append('ッ'); i++; continue }
            // 拨音
            if (c == 'n') {
                val next = s.getOrNull(i + 1)
                if (next == null || next == '\'' || (next !in "aeiouy" && next != 'n')) { out.append('ン'); i++; continue }
                if (next == 'n' && s.getOrNull(i + 2)?.let { it !in "aeiouy" } != false) { out.append('ン'); i += 2; continue }
            }
            val match = (4 downTo 1).firstNotNullOfOrNull { len ->
                if (i + len <= s.length) ROMAJI[s.substring(i, i + len)]?.let { it to len } else null
            } ?: return null
            out.append(match.first)
            i += match.second
        }
        return out.toString().takeIf { it.isNotEmpty() }
    }

    /** 韩文写的日文名字、词 → 片假名（按发音；长音会丢，所以只是搜索时多试一种写法）。 */
    fun hangulToKatakana(text: String): String? {
        if (text.none { it in '가'..'힣' }) return null
        if (text.any { !(it in '가'..'힣' || it == ' ') }) return null
        val out = StringBuilder()
        for (c in text) {
            if (c == ' ') continue
            val s = c.code - 0xAC00
            val lead = s / 588
            val vowel = (s % 588) / 28
            val tail = s % 28
            val initial = HANGUL_LEAD[lead]
            val v = HANGUL_VOWEL[vowel]
            val syllable = when {
                vowel == 18 && initial in setOf("s", "ss") -> "su"
                vowel == 18 && initial in setOf("ch", "jj") -> "tsu"
                vowel == 18 && initial == "j" -> "zu"
                vowel == 18 && initial == "p" -> "fu"
                vowel == 18 -> initial + "u"
                else -> initial + v
            }
            out.append(romajiToKatakana(syllable.replace("ss", "s").replace("jj", "ts")) ?: return null)
            out.append(
                when (tail) {
                    4, 21, 16 -> "ン"
                    1, 7, 17, 19, 20 -> "ッ"
                    8 -> "ル"
                    else -> ""
                },
            )
        }
        return out.toString()
    }

    private val HANGUL_LEAD = listOf("k", "k", "n", "t", "t", "r", "m", "b", "p", "s", "ss", "", "j", "jj", "ch", "k", "t", "p", "h")
    private val HANGUL_VOWEL = listOf(
        "a", "e", "ya", "ye", "o", "e", "yo", "ye", "o", "wa", "we", "we", "yo", "u", "wo", "we", "wi", "yu", "u", "i", "i",
    )

    private val ROMAJI: Map<String, String> = buildMap {
        val rows = mapOf(
            "" to listOf("ア", "イ", "ウ", "エ", "オ"),
            "k" to listOf("カ", "キ", "ク", "ケ", "コ"), "g" to listOf("ガ", "ギ", "グ", "ゲ", "ゴ"),
            "s" to listOf("サ", "シ", "ス", "セ", "ソ"), "z" to listOf("ザ", "ジ", "ズ", "ゼ", "ゾ"),
            "t" to listOf("タ", "チ", "ツ", "テ", "ト"), "d" to listOf("ダ", "ヂ", "ヅ", "デ", "ド"),
            "n" to listOf("ナ", "ニ", "ヌ", "ネ", "ノ"), "h" to listOf("ハ", "ヒ", "フ", "ヘ", "ホ"),
            "b" to listOf("バ", "ビ", "ブ", "ベ", "ボ"), "p" to listOf("パ", "ピ", "プ", "ペ", "ポ"),
            "m" to listOf("マ", "ミ", "ム", "メ", "モ"), "r" to listOf("ラ", "リ", "ル", "レ", "ロ"),
            "l" to listOf("ラ", "リ", "ル", "レ", "ロ"),
        )
        for ((consonant, kana) in rows) "aiueo".forEachIndexed { index, v -> put(consonant + v, kana[index]) }
        val yoon = mapOf("ky" to "キ", "gy" to "ギ", "sh" to "シ", "sy" to "シ", "j" to "ジ", "jy" to "ジ", "zy" to "ジ",
            "ch" to "チ", "ty" to "チ", "cy" to "チ", "ny" to "ニ", "hy" to "ヒ", "by" to "ビ", "py" to "ピ", "my" to "ミ",
            "ry" to "リ", "ly" to "リ", "dy" to "ヂ")
        for ((head, base) in yoon) {
            put(head + "a", base + "ャ"); put(head + "u", base + "ュ"); put(head + "o", base + "ョ")
            if (head in setOf("sh", "j", "ch")) put(head + "e", base + "ェ")
        }
        putAll(mapOf("shi" to "シ", "chi" to "チ", "tsu" to "ツ", "ji" to "ジ", "fu" to "フ", "ya" to "ヤ", "yu" to "ユ", "yo" to "ヨ",
            "wa" to "ワ", "wo" to "ヲ", "we" to "ウェ", "wi" to "ウィ", "fa" to "ファ", "fi" to "フィ", "fe" to "フェ", "fo" to "フォ",
            "va" to "ヴァ", "vi" to "ヴィ", "vu" to "ヴ", "ve" to "ヴェ", "vo" to "ヴォ", "ti" to "チ", "tu" to "ツ", "si" to "シ",
            "zi" to "ジ", "hu" to "フ", "di" to "ディ", "du" to "ドゥ", "ye" to "イェ", "-" to "ー", "c" to "ク", "x" to "クス",
            "q" to "ク", "v" to "ヴ"))
    }
}
