package com.radiko.text

/**
 * radiko 的节目简介（desc / info）是转义过的 HTML。这里转成分段的纯文本：
 * 换行、段落、列表保留成换行，其他标签去掉。
 */
fun stripHtml(html: String): String {
    var text = decodeHtmlEntities(html)
    text = text
        .replace(Regex("(?is)<(script|style)[^>]*>.*?</\\1>"), "")
        .replace(Regex("(?i)<\\s*br\\s*/?>"), "\n")
        .replace(Regex("(?i)</\\s*(p|div|tr|table|tbody|section|article|ul|ol|h[1-6])\\s*>"), "\n")
        .replace(Regex("(?i)<\\s*li[^>]*>"), "\n- ")
        .replace(Regex("(?i)<\\s*td[^>]*>"), " ")
        .replace(Regex("(?i)<\\s*th[^>]*>"), " ")
        .replace(Regex("<[^>]+>"), "")

    text = decodeHtmlEntities(text)

    return text
        .lines()
        .map { it.trim() }
        .filter { it.isNotBlank() }
        .joinToString("\n")
        .replace(Regex("\n{3,}"), "\n\n")
        .trim()
}

/** 节目表里每档节目只带一小段简介：纯文本、换行变空格，最多 [maxLength] 个字，超出部分用「…」结尾。 */
fun plainTextSummary(html: String, maxLength: Int = 240): String {
    val text = stripHtml(html).replace(Regex("\\s+"), " ").trim()
    return if (text.length <= maxLength) text else text.take(maxLength).trimEnd() + "…"
}

private fun decodeHtmlEntities(value: String): String {
    return value
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&nbsp;", " ")
}
