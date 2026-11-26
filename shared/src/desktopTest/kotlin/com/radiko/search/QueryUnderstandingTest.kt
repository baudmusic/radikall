package com.radiko.search

import com.radiko.library.FavoriteProgram
import com.radiko.library.LibraryRepository
import com.radiko.library.Reminder
import com.radiko.library.nextStart
import com.radiko.program.parseTokyoCompactTimestamp
import kotlinx.datetime.Clock
import kotlinx.datetime.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class QueryUnderstandingTest {
    @Test
    fun simplifiedChineseBecomesJapaneseKanji() {
        val plan = QueryUnderstanding.plan("山下达郎")!!
        assertEquals(listOf("山下达郎", "山下達郎"), plan.keys)
        assertNull(plan.aliasKey)
        assertEquals("広", QueryUnderstanding.toJapaneseHan("广"))
        assertEquals("楽", QueryUnderstanding.toJapaneseHan("乐"))
    }

    @Test
    fun nicknameAndGlossary() {
        val sanson = QueryUnderstanding.plan("サンソン")!!
        assertEquals("サンデー・ソングブック", sanson.aliasKey)
        assertTrue("サンデー・ソングブック" in sanson.keys)
        assertTrue("ジャズ" in QueryUnderstanding.plan("爵士")!!.keys)
        assertTrue("ジャズ" in QueryUnderstanding.plan("Jazz")!!.keys)
        assertTrue("ジャズ" in QueryUnderstanding.plan("재즈")!!.keys)
        assertEquals("オールナイトニッポン", QueryUnderstanding.plan("ＡＮＮ")!!.aliasKey)
    }

    @Test
    fun kanaRomajiAndHangulReadings() {
        assertTrue("サカナクション" in QueryUnderstanding.plan("さかなくしょん")!!.keys)
        assertTrue("サカナクション" in QueryUnderstanding.plan("sakanaction")!!.keys)
        val name = QueryUnderstanding.plan("tatsurou yamashita")!!
        assertTrue("ヤマシタタツロウ" in name.keys, name.keys.toString())
        assertTrue("ヤマシタタツロウ" in name.readingKeys)
        assertEquals("ヤマシタタツロ", QueryUnderstanding.hangulToKatakana("야마시타 타츠로"))
        assertNull(QueryUnderstanding.romajiToKatakana("xyz"))
        assertNull(QueryUnderstanding.plan("   "))
    }

    @Test
    fun englishAndKatakanaLoanwords() {
        // radiko 把空格当「而且」、不看「・」：英文名逐词换成片假名，片假名写的英文名换回英文。
        assertEquals("サンデー ソングブック", QueryUnderstanding.englishToKatakana("Sunday Songbook"))
        assertEquals("サンデー ソングブック", QueryUnderstanding.englishToKatakana("sunday song-book")?.replace("ソング ブック", "ソングブック"))
        assertTrue("サンデー ソングブック" in QueryUnderstanding.plan("sunday songbook")!!.keys)
        assertEquals("my blues life", QueryUnderstanding.katakanaToEnglish("マイ・ブルース・ライフ"))
        assertEquals("my blues life", QueryUnderstanding.katakanaToEnglish("マイブルースライフ"))
        assertTrue("my blues life" in QueryUnderstanding.plan("マイ・ブルース・ライフ")!!.keys)
        assertNull(QueryUnderstanding.katakanaToEnglish("サカナクション"))
        assertNull(QueryUnderstanding.englishToKatakana("sakanaction"))
        assertEquals(listOf("サンデー", "ソングブック"), QueryUnderstanding.words("サンデー・ソングブック"))
    }

    @Test
    fun englishTitleFoundThroughKatakanaIsShownDirectly() {
        val plan = QueryUnderstanding.plan("マイ・ブルース・ライフ")!!
        val results = mapOf(
            plan.original to emptyList(),
            "my blues life" to listOf(
                hit("NORTHWAVE", "角松敏生 My BLUES LIFE", "角松敏生", "20261121220000"),
                hit("NORTHWAVE", "角松敏生 My BLUES LIFE", "角松敏生", "20261128220000", SearchHit.Status.Future),
            ),
        )
        val outcome = SearchResults.combine(plan, results)
        assertEquals("my blues life", outcome.understood)
        assertEquals(1, outcome.past.size)
        assertEquals(1, outcome.upcoming.size)
        assertEquals(0, outcome.mentions.size)
    }

    @Test
    fun kanaQueryMatchedByReadingIsShownDirectly() {
        // かどまつ：radiko 按读音找到角松敏生的节目，原文本身就是那个词，结果里没有「かどまつ」字样。
        val plan = QueryUnderstanding.plan("かどまつ")!!
        val results = mapOf(
            plan.original to listOf(
                hit("NORTHWAVE", "角松敏生 My BLUES LIFE", "角松敏生 ", "20261121220000"),
                hit("NORTHWAVE", "角松敏生 My BLUES LIFE", "角松敏生 ", "20261128220000", SearchHit.Status.Future),
            ),
        )
        val outcome = SearchResults.combine(plan, results)
        // 只有一档节目，猜不准「是谁」：不写「按 … 搜索」，但结果直接列出来、不折叠。
        assertNull(outcome.understood)
        assertEquals(2, outcome.past.size + outcome.upcoming.size)
        assertEquals(0, outcome.mentions.size)
    }

    @Test
    fun nationwideNetworkProgramDoesNotOutvoteTheRealName() {
        // 全国搜索时，NHK 各地方台都播的同一档节目不能让它的主持人「守本奈実」压过真正的名字。
        val plan = QueryUnderstanding.plan("やましたたつろう")!!
        val title = "日本のシンガーソングライターたち　＃５　山下達郎"
        val results = mapOf(
            plan.original to listOf(
                hit("JOAK", title, "守本奈実", "20261123080500"),
                hit("JOBK", title, "守本奈実", "20261123080500"),
                hit("JOCK", title, "守本奈実", "20261123080500"),
                hit("FMT", "山下達郎の楽天カード サンデー・ソングブック", "山下達郎", "20261122140000"),
            ),
        )
        val outcome = SearchResults.combine(plan, results)
        assertEquals("山下達郎", outcome.understood)
    }

    @Test
    fun unrecognizedReadingResultsAreNotHidden() {
        // 认不出是谁：宁可全部列出来，也不折进「只在介绍里提到」。
        val plan = QueryUnderstanding.plan("ふしぎなばんぐみ")!!
        val results = mapOf(plan.original to listOf(hit("TBS", "不思議な番組", "", "20261121220000")))
        val outcome = SearchResults.combine(plan, results)
        assertEquals(1, outcome.past.size)
        assertEquals(0, outcome.mentions.size)
        assertNull(outcome.understood)
    }

    @Test
    fun seriesKeyIgnoresEpisodeMarkers() {
        assertEquals(SearchResults.seriesKey("COCOLO Earth Colors -KOREAN-"), SearchResults.seriesKey("COCOLO Earth Colors -CHINESE-"))
        assertEquals(SearchResults.seriesKey("アフター6ジャンクション2 (1)"), SearchResults.seriesKey("アフター6ジャンクション2 (2)"))
        assertEquals(SearchResults.seriesKey("9の音粋 Hour.2"), SearchResults.seriesKey("9の音粋 Hour.1"))
        assertEquals(SearchResults.seriesKey("レコメン！ 22時～23時"), SearchResults.seriesKey("レコメン！ 23時～24時"))
        assertTrue(SearchResults.seriesKey("NACK5時ラジ") != SearchResults.seriesKey("NACK5"))
        assertEquals("(1)", SearchResults.seriesKey("(1)"))
    }

    @Test
    fun sameProgramAtDifferentTimesIsOneRowAndTitlePrefixComesFirst() {
        val plan = QueryUnderstanding.plan("nack")!!
        val results = mapOf(
            "nack" to listOf(
                hit("NACK5", "Kiss and Ride（NACK5）", "", "20261126150000"),
                hit("NACK5", "NACK5時ラジ", "くまきもえ", "20261126050000"),
                hit("NACK5", "NACK5時ラジ", "高森浩二", "20261125050000"),
                hit("NACK5", "COCOLO 帯 ＃1", "NACK", "20261124100000"),
            ),
        )
        val outcome = SearchResults.combine(plan, results)
        // NACK5時ラジ 两天的播出合成一行，节目名打头就是「nack」的排在最前，只有主持人对上的排最后。
        assertEquals(3, outcome.past.size)
        assertEquals("NACK5時ラジ", outcome.past[0].hit.title)
        assertEquals("20261126050000", outcome.past[0].hit.startAt)
        assertEquals(listOf("20261125050000"), outcome.past[0].otherAirings.map { it.hit.startAt })
        assertEquals("Kiss and Ride（NACK5）", outcome.past[1].hit.title)
        assertEquals("COCOLO 帯 ＃1", outcome.past[2].hit.title)
    }

    @Test
    fun foldedAiringShowsOnlyTheDifferingPartOfItsTitle() {
        assertEquals("-CHINESE-", com.radiko.ui.screens.titleDifference("COCOLO Earth Colors -KOREAN-", "COCOLO Earth Colors -CHINESE-"))
        assertEquals("Part4", com.radiko.ui.screens.titleDifference("GOGOMONZ Part1", "GOGOMONZ Part4"))
        assertNull(com.radiko.ui.screens.titleDifference("NACK5時ラジ", "NACK5時ラジ"))
        assertEquals("9の音粋Hour.2", com.radiko.ui.screens.titleDifference("9の音粋Hour.1", "9の音粋Hour.2"))
    }

    @Test
    fun replayRowPrefersAnAiringThatCanBeReplayed() {
        val plan = QueryUnderstanding.plan("番組")!!
        val latest = hit("TBS", "番組", "", "20261126100000").copy(timefreeAvailable = false)
        val older = hit("TBS", "番組", "", "20261125100000")
        val outcome = SearchResults.combine(plan, mapOf("番組" to listOf(latest, older, hit("TBS", "番組", "", "20261124100000"))))
        assertEquals(1, outcome.past.size)
        assertEquals("20261125100000", outcome.past[0].hit.startAt)
        assertEquals(listOf("20261126100000", "20261124100000"), outcome.past[0].otherAirings.map { it.hit.startAt })
    }

    private fun hit(station: String, title: String, performer: String, start: String, status: SearchHit.Status = SearchHit.Status.Past) =
        SearchHit(station, title, performer, start, start.dropLast(4) + "5500", status, null, true)

    @Test
    fun descriptionOnlyHitsAreFoldedAndNetworksGrouped() {
        val plan = QueryUnderstanding.plan("山下達郎")!!
        val results = mapOf(
            "山下達郎" to listOf(
                hit("FMT", "山下達郎の楽天カード サンデー・ソングブック", "山下達郎", "20261122140000"),
                hit("FMT", "山下達郎の楽天カード サンデー・ソングブック", "山下達郎", "20261129140000", SearchHit.Status.Future),
                hit("FMJ", "ADEKA KLEINE WUNDER", "生田絵梨花", "20261122120000"),
            ),
        )
        val outcome = SearchResults.combine(plan, results)
        assertEquals(1, outcome.past.size)
        assertEquals(1, outcome.upcoming.size)
        assertEquals(1, outcome.mentions.size)
        assertNull(outcome.understood)

        val ann = SearchResults.group(
            listOf(
                hit("LFR", "松田好花のオールナイトニッポン0(ZERO)", "松田好花", "20261125030000"),
                hit("IBS", "オールナイトニッポン0（ZERO）", "松田好花", "20261125030000"),
            ),
            preferredStations = setOf("LFR"),
        )
        assertEquals(1, ann.size)
        assertEquals(listOf("IBS"), ann.single().alsoOn)
    }

    @Test
    fun readingSearchRecognizesTheName() {
        val plan = QueryUnderstanding.plan("tatsurou yamashita")!!
        val reading = plan.keys.first { it in plan.readingKeys && it.startsWith("ヤマシタ") }
        val results = mapOf(
            plan.original to emptyList(),
            reading to listOf(
                hit("JOAK", "日本のシンガーソングライターたち　＃５　山下達郎", "守本奈実", "20261123080500"),
                hit("FMT", "山下達郎の楽天カード サンデー・ソングブック", "山下達郎", "20261122140000"),
                hit("FMJ", "RADIO OOPS!", "沙羅ジューストー", "20261118163000"),
            ),
        )
        val outcome = SearchResults.combine(plan, results)
        assertEquals("山下達郎", outcome.understood)
        assertEquals(2, outcome.past.size)
        assertEquals(1, outcome.mentions.size)
    }

    @Test
    fun readingKeyThatAppearsVerbatimIsTheName() {
        // 罗马字换写出来的片假名本身就在节目名里：不能拿两档节目共有的「のオールナイトニッポン」当名字。
        val plan = QueryUnderstanding.plan("sakanaction")!!
        val results = mapOf(
            plan.original to emptyList(),
            "サカナクション" to listOf(
                hit("LFR", "サカナクション山口一郎のオールナイトニッポン", "山口一郎", "20261202010000", SearchHit.Status.Future),
                hit("LFR", "サカナクションのオールナイトニッポン", "江島啓一", "20261125010000"),
                hit("FMJ", "SPARK", "", "20261120230000"),
            ),
        )
        val outcome = SearchResults.combine(plan, results)
        assertEquals("サカナクション", outcome.understood)
        assertEquals(1, outcome.upcoming.size)
        assertEquals(1, outcome.past.size)
        assertEquals(1, outcome.mentions.size)
    }

    @Test
    fun readingRewritesAreOnlyAFallback() {
        // 「ANN」：简称已经对上了，罗马字换写的「アン」不能再带出不相干的节目，也不能写成「按 アン 搜索」。
        val plan = QueryUnderstanding.plan("ANN")!!
        assertTrue("アン" in plan.readingKeys)
        val results = mapOf(
            plan.original to emptyList(),
            "オールナイトニッポン" to listOf(
                hit("LFR", "乃木坂46のオールナイトニッポン", "", "20261126010000", SearchHit.Status.Future),
                hit("LFR", "オールナイトニッポン MUSIC10", "岸谷香", "20261125220000"),
            ),
            "アン" to listOf(hit("FMT", "アンジーのラジオ", "アンジー", "20261124220000")),
        )
        val outcome = SearchResults.combine(plan, results)
        assertEquals(null, outcome.understood)
        assertEquals(1, outcome.upcoming.size)
        assertEquals(1, outcome.past.size)
        assertEquals(0, outcome.mentions.size)
    }

    @Test
    fun aliasProducesBestMatch() {
        val plan = QueryUnderstanding.plan("サンソン")!!
        val results = mapOf(
            "サンソン" to listOf(hit("JOAK-FM", "クラシックの庭　ショパン", "田添菜穂子", "20261118072500")),
            "サンデー・ソングブック" to listOf(
                hit("FMT", "山下達郎の楽天カード サンデー・ソングブック", "山下達郎", "20261122140000"),
                hit("FMT", "山下達郎の楽天カード サンデー・ソングブック", "山下達郎", "20261129140000", SearchHit.Status.Future),
            ),
        )
        val outcome = SearchResults.combine(plan, results)
        assertEquals("20261129140000", outcome.best?.hit?.startAt)
        assertEquals(1, outcome.mentions.size)
    }

    @Test
    fun weeklyReminderMovesToNextWeekAfterFiring() {
        var saved = ""
        val now = parseTokyoCompactTimestamp("20261125220000")!!
        val clock = object : Clock { override fun now(): Instant = now }
        val library = LibraryRepository(load = { "" }, save = { saved = it }, clock = clock)
        library.setReminder(Reminder("FMT", "サンデー・ソングブック", "20261122140000", "20261122145500", leadMinutes = 5, weekly = true))
        library.setReminder(Reminder("LFR", "ANN", "20261125250000".let { "20261126010000" }, "20261126030000", weekly = false))
        library.onReminderFired("FMT@20261122140000")
        val reminders = library.state.value.reminders
        assertEquals(listOf("20261126010000", "20261129140000"), reminders.map { it.startAt })
        assertTrue(saved.contains("20261129140000"))

        val favorite = FavoriteProgram("FMT", "サンデー・ソングブック", startAt = "20261122140000", endAt = "20261122145500")
        assertEquals(parseTokyoCompactTimestamp("20261129140000"), favorite.nextStart(now))
    }
}
