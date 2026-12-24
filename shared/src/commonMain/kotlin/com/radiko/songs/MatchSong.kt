package com.radiko.songs

import com.radiko.text.nfkc

/*
 * 歌名和歌手的比较：拿歌单里的写法去对音乐平台的搜索结果。宁可没有也不配错：歌名和歌手都对得上才算。
 * 和 Web 端 covers/matchSong.ts 是同一套规则，改一边要一起改。
 */

private val BRACKETS = Regex("[（(［\\[【][^（）()［］\\[\\]【】]*[）)］\\]】]")
private val HALF_BRACKET = Regex("[(\\[【].*$")
private val FEATURING = Regex("[\\s,]+(?:feat|ft|featuring)\\b.*$", RegexOption.IGNORE_CASE)
private val TOGETHER = Regex("\\s*(?:&|/|,|、|×|\\s[x×+]\\s|\\swith\\s|\\sand\\s)\\s*", RegexOption.IGNORE_CASE)
private val QUOTES = Regex("['’‘`´]")
private val SPACES = Regex(" +")

/** 翻唱、致敬、卡拉 OK 版不是同一首。 */
private val IMITATION = Regex("tribute|karaoke|カラオケ|made famous|オルゴール|music box", RegexOption.IGNORE_CASE)

private val FOLD: Map<Char, Char> = listOf(
    'a' to "áàâäãåā", 'c' to "çćč", 'e' to "éèêëēě", 'i' to "íìîïī", 'n' to "ñń",
    'o' to "óòôöõøō", 's' to "śš$", 'u' to "úùûüū", 'y' to "ýÿ", 'z' to "žźż",
).flatMap { (plain, accented) -> accented.map { it to plain } }.toMap()

/** 比较用：全角转半角、小写、去掉重音和标点、& 当作 and、去掉头尾的 the。 */
internal fun comparable(text: String): String {
    val plain = text.nfkc().lowercase().replace("&", " and ").replace(QUOTES, "")
    val out = StringBuilder()
    for (char in plain) {
        val folded = FOLD[char] ?: char
        // 代理对里的多半是生僻汉字，留着；表情也留着不碍事。
        out.append(if (folded.isLetterOrDigit() || folded.isSurrogate()) folded else ' ')
    }
    return out.toString().replace(SPACES, " ").trim().removePrefix("the ").removeSuffix(" the")
}

/** 收藏、查链接时认同一首歌：写法略有不同也算同一首。 */
internal fun songKey(title: String, artist: String): String = "${comparable(title)}|${comparable(artist)}"

/** 只差空格的算同一个（「藤井風」和「藤井 風」、「RUN D.M.C.」和「Run-DMC」）。 */
private fun same(left: String, right: String): Boolean {
    val squeezed = left.replace(" ", "")
    return squeezed.isNotEmpty() && squeezed == right.replace(" ", "")
}

internal fun hasJapanese(text: String): Boolean = text.any { it in '\u3040'..'\u30ff' || it in '\u3400'..'\u9fff' }

/** 去掉括号里的说明、没写完的半个括号和 feat.。全去掉就没了的话，原样返回。 */
internal fun bareName(text: String): String =
    text.nfkc().replace(BRACKETS, " ").replace(HALF_BRACKET, "").replace(FEATURING, "").trim().ifEmpty { text.trim() }

/** 几个人合作的只留各自的名字；整串也留着（「AC/DC」「KC & THE SUNSHINE BAND」本来就是一个名字）。 */
internal fun artistNames(raw: String): List<String> {
    val whole = bareName(raw)
    return (listOf(whole) + whole.split(TOGETHER)).map { it.trim() }.filter { comparable(it).isNotEmpty() }.distinct()
}

/** 一样，或者长的那个只是在后面多写了几个字（短的那个至少要有两个词，不然「Stay」会对上「Stay Ready」）。 */
private fun titleMatches(wanted: String, found: String): Boolean {
    val left = comparable(bareName(wanted))
    val right = comparable(bareName(found))
    if (same(left, right)) return true
    val (short, long) = if (left.length < right.length) left to right else right to left
    return ' ' in short && long.startsWith("$short ")
}

private fun artistMatches(names: List<String>, found: String): Boolean {
    val theirs = artistNames(found).map(::comparable)
    return names.map(::comparable).any { name ->
        theirs.any { other ->
            if (same(name, other)) return@any true
            val (short, long) = if (name.length < other.length) name to other else other to name
            // 几个人连着写、没有分隔时（「Snoop Dogg Tori Kelly 藤原聡 Ado」）认其中一个完整的名字；太短的容易撞，不认。
            short.length >= (if (hasJapanese(short)) 3 else 4) && " $short " in " $long "
        }
    }
}

/** 搜索结果里是这首歌的那条：歌名一字不差的优先，再是排在前面的；都对不上返回 null。 */
internal fun <T> pickSong(title: String, artist: String, found: List<T>, titleOf: (T) -> String, artistOf: (T) -> String): T? {
    val names = artistNames(artist)
    val matches = found.filter {
        !IMITATION.containsMatchIn("${titleOf(it)} ${artistOf(it)}") && artistMatches(names, artistOf(it)) && titleMatches(title, titleOf(it))
    }
    return matches.firstOrNull { same(comparable(bareName(title)), comparable(bareName(titleOf(it)))) } ?: matches.firstOrNull()
}
