package com.radiko.program

import com.radiko.text.stripHtml
import io.ktor.http.encodeURLParameter

/*
 * 节目的介绍（radiko 给的是夹着网址、账号、投稿方式的 HTML）整理成段落和几个按钮。
 * 和 Web 端 nowPlaying/programText.ts、programLinks.ts 是同一套规则。
 */

/** 介绍里的一个去处：节目网站、投稿、X 账号、#话题。 */
data class ProgramLink(val label: String, val url: String)

/** 日文的全角空格、不换行空格也算空白（正则里的 \\s 不包括它们）。 */
private const val BLANK = "\\s\\u3000\\u00a0"
private val URL = Regex("https?://[^$BLANK]+", RegexOption.IGNORE_CASE)
private val QUOTES = Regex("[「」<>]")
private val SPACES = Regex("[$BLANK]+")
private val COLON_END = Regex("[$BLANK]*[:：][$BLANK]*$")
private val SITE_WORD = Regex("Webサイト|website|message form|メッセージフォーム|番組Webサイト|ハッシュタグ|account|アカウント|SNS", RegexOption.IGNORE_CASE)

/** 只写着账号、话题、投稿表单、网站的短行：另有按钮，不当正文。 */
private val LINK_LINE = Regex("ハッシュタグ|アカウント|フォーム|メールアドレス|Webサイト|ホームページ|番組HP|番組サイト", RegexOption.IGNORE_CASE)

/** 另起一段的记号。 */
private val NEW_PARAGRAPH = Regex("^[■□◆◇●○◎★☆▼▽▲△♪※・►▶＜<【\\[〈《(（*＊\\-―—⇒→◯〇\\d]")
private val COMMA_END = Regex("[、，,]$")
private val SENTENCE_END = Regex("[。．.！!？?♪♬☆★」』】)）〉》…:：]$")

private fun cleanLine(line: String): String {
    val hadUrl = URL.containsMatchIn(line)
    val cleaned = line.replace(URL, "").replace(QUOTES, "").replace(SPACES, " ").trim().replace(COLON_END, "").trim()
    return if (hadUrl && SITE_WORD.containsMatchIn(cleaned)) "" else cleaned
}

/** 简介按段落：radiko 的文字常在句子中间手动换行，接回一段；只剩账号、投稿的行去掉。 */
fun programParagraphs(vararg html: String?): List<String> {
    val paragraphs = mutableListOf<String>()
    var joinable = false
    val lines = html.filterNotNull().filter { it.isNotBlank() }.flatMap { stripHtml(it).lines() }.map(::cleanLine).filter { it.isNotEmpty() }
    for (line in lines) {
        if (line.length <= 50 && LINK_LINE.containsMatchIn(line)) {
            joinable = false
            continue
        }
        if (joinable && !NEW_PARAGRAPH.containsMatchIn(line)) paragraphs[paragraphs.lastIndex] += line else paragraphs += line
        // 停在逗号、或者没有句末标点的长行：下一行是接着说的。
        joinable = COMMA_END.containsMatchIn(line) || (line.length >= 16 && !SENTENCE_END.containsMatchIn(line))
    }
    return paragraphs
}

private val TAGS = Regex("<[^>]+>")
private val HREF = Regex("href\\s*=\\s*[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE)
private val PLAIN_URL = Regex("https?://[\\w\\-./?%&=~#:+,;@]+")
private val HOST = Regex("^https?://([^/?#:]+)[^/?#]*([^?#]*)", RegexOption.IGNORE_CASE)
private val X_HOST = Regex("^(?:x|twitter)\\.com$")
private val X_ACCOUNT = Regex("^/(?:#!/)?@?(\\w{1,15})/?$")
private val X_PAGE = Regex("^(?:home|search|hashtag|intent|share)$", RegexOption.IGNORE_CASE)
private val FORM = Regex("form|mail|message|contact|request|otayori", RegexOption.IGNORE_CASE)
private val MAIL = Regex("[\\w.+-]+@[\\w-]+(?:\\.[\\w-]+)+")
private val HASHTAG = Regex("[#＃]([\\p{L}\\p{N}_ー]{2,40})")
private const val MAX_LINKS = 6

/** 节目详情里夹着的网址、投稿信箱、话题，收成几个按钮：节目网站、投稿、X 账号、#话题。 */
fun programLinks(website: String?, websiteLabel: String, contactLabel: String, vararg html: String?): List<ProgramLink> {
    val source = html.filterNotNull().joinToString("\n")
    val text = source.replace(TAGS, " ").replace("&amp;", "&")
    val found = mutableListOf<ProgramLink>()
    fun add(label: String, url: String) {
        if (found.none { it.label == label || it.url.removeSuffix("/") == url.removeSuffix("/") }) found += ProgramLink(label, url)
    }
    if (website != null && (website.startsWith("http://") || website.startsWith("https://"))) add(websiteLabel, website)
    val urls = HREF.findAll(source).map { it.groupValues[1].replace("&amp;", "&").trim() } + PLAIN_URL.findAll(text).map { it.value }
    for (url in urls) {
        if (url.startsWith("mailto:", ignoreCase = true)) {
            add(contactLabel, url)
            continue
        }
        val match = HOST.find(url) ?: continue
        val host = match.groupValues[1].lowercase().removePrefix("www.")
        val account = if (X_HOST.matches(host)) X_ACCOUNT.find(match.groupValues[2])?.groupValues?.get(1) else null
        when {
            account != null && !X_PAGE.matches(account) -> add("X @$account", "https://x.com/$account")
            FORM.containsMatchIn(url) -> add(contactLabel, url)
            X_HOST.matches(host) -> Unit
            else -> add(host, url)
        }
    }
    MAIL.find(text)?.let { add(contactLabel, "mailto:${it.value}") }
    HASHTAG.findAll(text).map { it.groupValues[1] }.filterNot { tag -> tag.all(Char::isDigit) }.forEach { add("#$it", "https://x.com/hashtag/${it.encodeURLParameter()}") }
    return found.take(MAX_LINKS)
}
