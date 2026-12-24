package com.radiko.podcast

import com.radiko.search.QueryUnderstanding
import com.radiko.text.nfkc

/* 播客和广播节目对得上对不上。和 Web 端 podcast/match.ts 是同一套规则。 */

/** 比名字时不算的字：播客、台名前缀、括号里的说明、标点。 */
private val EXTRA = Regex("podcast|ポッドキャスト|番外編|【[^】]*】|\\([^)]*\\)", RegexOption.IGNORE_CASE)
private val SPLIT = Regex("[\\s\\u3000\\u00a0]*[-–—−｜|~〜～][\\s\\u3000\\u00a0]*")

private fun plain(title: String): String = QueryUnderstanding.fold(title.nfkc().replace(EXTRA, "")).filter { it.isLetterOrDigit() }

/** 播客和节目是同一档：名字一个包着另一个，或者大半一样（「ナインティナインの…」和「ナインティナイン岡村隆史の…」）。不是的多半是节目里的一个小环节。 */
internal fun isSameShow(channelTitle: String, programTitle: String): Boolean {
    val channel = plain(channelTitle)
    val program = plain(programTitle)
    if (channel.isEmpty() || program.isEmpty()) return false
    if (program in channel || channel in program) return true
    val wanted = program.zipWithNext().toSet()
    val found = channel.zipWithNext().toSet()
    return wanted.size >= 6 && wanted.count { it in found }.toDouble() / wanted.size >= 0.75
}

/** 「大竹紳士交遊録 - 大竹まことゴールデンラジオ！」在这档节目下面只写「大竹紳士交遊録」。 */
internal fun segmentTitle(channelTitle: String, programTitle: String): String {
    val program = plain(programTitle)
    val parts = channelTitle.split(SPLIT).filter { it.isNotEmpty() }
    val own = parts.filter { part ->
        val name = plain(part)
        name.isNotEmpty() && name != program && !(program.length >= 4 && program in name)
    }
    return if (own.isNotEmpty() && own.size < parts.size) own.joinToString(" ") else channelTitle
}
