package com.radiko.people

import com.radiko.program.canListenFrom
import com.radiko.program.parseTokyoCompactTimestamp
import com.radiko.program.programLinks
import com.radiko.program.programParagraphs
import com.radiko.program.replayDaysLeft
import com.radiko.search.SearchHit
import com.radiko.share.qrMatrix
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PeopleTest {
    private fun hit(station: String, title: String, performer: String, start: String) =
        SearchHit(station, title, performer, start, start.take(8) + "235900", SearchHit.Status.Past, null, true)

    @Test
    fun hostsAndGuestsAreToldApart() {
        assertEquals("竹内まりや", guestPart("山下達郎 ゲスト：竹内まりや"))
        assertEquals("山下達郎", hostPart("山下達郎 ゲスト：竹内まりや"))
        val hits = listOf(
            hit("FMT", "サンデー・ソングブック", "山下達郎 ゲスト：竹内まりや", "20261220140000"),
            hit("FMT", "サンデー・ソングブック", "山下達郎", "20261213140000"),
            hit("TBS", "別の番組", "誰か", "20261214140000"),
        )
        val guest = groupShows(hits, "竹内まりや", emptySet()).single()
        assertTrue(guest.guest)
        assertEquals(1, guest.airings.size)
        val host = groupShows(hits, "山下達郎", emptySet()).single()
        assertFalse(host.guest)
        assertEquals(listOf(null, "竹内まりや"), host.airings.map { it.guestName })
    }

    @Test
    fun episodeTitlesAfterTheProgramNameAreOneShow() {
        assertEquals("爆笑問題の日曜サンデー", showTitle("爆笑問題の日曜サンデー (1)"))
        assertEquals("伊集院光の百年ラヂオ", commonTitle("伊集院光の百年ラヂオ「昭和の落語」", "伊集院光の百年ラヂオ「戦後の歌」"))
        assertNull(commonTitle("ラジオA", "ラジオB"))
    }

    @Test
    fun descriptionsBecomeParagraphsAndLinks() {
        val html = "今日は音楽の話をたっぷりと、お届けする<br>一時間です。<br>■コーナー<br>番組Webサイト：<a href=\"https://www.example.jp/show/\">https://www.example.jp/show/</a><br>メールはこちら abc@example.jp。<br>#番組タグ"
        assertEquals(listOf("今日は音楽の話をたっぷりと、お届けする一時間です。", "■コーナー", "メールはこちら abc@example.jp。", "#番組タグ"), programParagraphs(html))
        assertEquals(listOf("官网", "投稿", "#番組タグ"), programLinks("https://www.example.jp/show", "官网", "投稿", html).map { it.label })
    }

    @Test
    fun replayDaysCountDownByBroadcastDay() {
        val now = parseTokyoCompactTimestamp("20261224200000")!!
        assertEquals(1, replayDaysLeft("20261217173000", now))
        assertEquals(8, replayDaysLeft("20261224133000", now))
        // 正在播的：那一刻过去了才能从那里听。
        assertTrue(canListenFrom("20261224190000", "20261224205000", "20261224193000", now))
        assertFalse(canListenFrom("20261224190000", "20261224205000", "20261224195950", now))
        assertFalse(canListenFrom("20261210190000", "20261210205000", "20261210193000", now))
    }

    @Test
    fun qrCodesGrowWithTheText() {
        assertEquals(21, qrMatrix("A")!!.size)
        // 分享链接：版本 5，37 格。
        assertEquals(37, qrMatrix("https://radikall-web.baudmusic.workers.dev/?s=FMT&t=20261220140000")!!.size)
        assertNull(qrMatrix("x".repeat(400)))
    }
}
