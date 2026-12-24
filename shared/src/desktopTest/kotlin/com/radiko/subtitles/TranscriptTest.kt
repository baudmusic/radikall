package com.radiko.subtitles

import com.radiko.content.TranscriptChunk
import com.radiko.subtitles.engine.ONSET_BANDS
import com.radiko.subtitles.engine.Onset
import com.radiko.subtitles.engine.PCM_RATE
import com.radiko.subtitles.engine.cleanScript
import com.radiko.subtitles.engine.detectOnsets
import com.radiko.subtitles.engine.fitToVoice
import com.radiko.subtitles.engine.guessBoundaries
import com.radiko.subtitles.engine.scriptCoverage
import com.radiko.subtitles.engine.segmentScript
import com.radiko.subtitles.engine.squashRepeats
import com.radiko.subtitles.engine.tightenChunk
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

/** 官方逐字稿的整理、断行，和「五音谱」用的音、排法。 */
class TranscriptTest {
    private fun chunk(start: Int, end: Int, text: String) = TranscriptChunk(start * 1000.0, end * 1000.0, text)

    @Test
    fun stuckRepeatsAreShortenedButRealOnesStay() {
        assertEquals("わわわ、びっくりした", squashRepeats("わ".repeat(300) + "、びっくりした"))
        assertEquals("わわわ", squashRepeats("わ".repeat(20_000)))
        assertEquals("そうそうそうそう", squashRepeats("そうそうそうそう"))
        assertEquals("0120-000-0000000000000000000000", squashRepeats("0120-000-0000000000000000000000"))
    }

    @Test
    fun madeUpThanksAndSparseChunksAreTightened() {
        val tight = tightenChunk(chunk(0, 28, "ご視聴ありがとうございました。こんばんは花澤香菜です"))
        assertEquals("こんばんは花澤香菜です", tight.text)
        assertEquals(25_500.0, tight.start)
        assertEquals(0.0, tightenChunk(chunk(0, 5, "こんばんは")).start)
    }

    @Test
    fun aStuckChunkKeepsItsRealWordsAtBothEnds() {
        val clean = cleanScript(listOf(chunk(0, 60, "いきますよ" + "わ".repeat(400) + "はいというわけで次のコーナーです")))
        assertEquals(listOf("いきますよわわわ", "はいというわけで次のコーナーです"), clean.chunks.map { it.text })
        assertTrue(clean.chunks[0].end < 3_000 && clean.chunks[1].start > 55_000)
        assertEquals(1, clean.stuck.size)
        // 连着好几小段一模一样也是卡住了。
        val loop = cleanScript(List(6) { chunk(it * 2, it * 2 + 2, "ありがとう") } + chunk(12, 15, "さて次のお便りです"))
        assertEquals(listOf("ありがとう", "さて次のお便りです"), loop.chunks.map { it.text })
        assertEquals(listOf(2_000.0 to 12_000.0), loop.stuck)
    }

    @Test
    fun wordsBeforeASongAreSeparatedFromItsLyrics() {
        val clean = cleanScript(listOf(chunk(411, 455, "最後までお付き合いのほど作詞・作曲・編曲 初音ミク風が通り過ぎる道をそっと振り返れば")))
        assertEquals(listOf("最後までお付き合いのほど", "風が通り過ぎる道をそっと振り返れば"), clean.chunks.map { it.text })
        assertTrue(clean.chunks[0].start == 411_000.0 && clean.chunks[0].end < 414_000)
    }

    @Test
    fun wordsCrammedAfterABabbleStartEarlier() {
        val babble = List(6) { chunk(330 + it * 2, 332 + it * 2, "me") }
        val clean = cleanScript(chunk(300, 310, "本当に寒くなりましたね皆さん") .let(::listOf) + babble + chunk(342, 346, "meme音楽と選曲でお届けするマイブルーズライフ本日もお付き合いのほど俺今実は記念コードも終わって"))
        assertEquals(2, clean.chunks.size)
        val crammed = clean.chunks[1]
        assertTrue(crammed.text.startsWith("音楽と選曲で") && crammed.start in 338_000.0..340_500.0 && crammed.end == 346_000.0, "${crammed.start}")
        assertTrue(clean.stuck.all { (_, to) -> to <= crammed.start })
    }

    @Test
    fun linesMoveToWhereTheVoiceIs() {
        // 稿子从歌还没放完的 705 秒就开始写，声音 710 秒才有人说话。
        val chunks = listOf(chunk(705, 712, "2002年のアルバムからでございます"), chunk(712, 715, "リクエストはこちら"))
        val lines = segmentScript(chunks)
        val fitted = fitToVoice(lines, chunks, gaps = listOf(650_000.0 to 709_800.0))
        assertEquals(lines.map { it.text }, fitted.map { it.text })
        assertEquals(709_800.0, fitted.first().start, 5.0)
        assertEquals(lines.last().end, fitted.last().end)
        assertTrue(fitted.zipWithNext().all { (a, b) -> a.end <= b.start + 1 })
        // 说话压在音乐上、剩下的时间说不完时不动。
        assertEquals(lines.first().start, fitToVoice(lines, chunks, listOf(650_000.0 to 711_800.0)).first().start)
    }

    @Test
    fun linesJoinSplitWordsAndBreakWhereSentencesEnd() {
        val lines = segmentScript(
            listOf(
                chunk(0, 3, "今日もたくさんのお便りをいただきまし"),
                chunk(3, 6, "たありがとうございます早速ですね"),
                chunk(6, 9, "最初のお便りをご紹介していきたいと思います"),
                chunk(20, 22, "ではまた来週"),
            ),
        )
        assertEquals("今日もたくさんのお便りをいただきましたありがとうございます早速ですね最初のお便りをご紹介していきたいと思いますではまた来週", lines.joinToString("") { it.text })
        assertTrue(lines.none { it.text.startsWith("た") }, lines.joinToString("|") { it.text })
        assertTrue(lines.all { it.text.length <= 34 && it.end - it.start <= 8_500 })
        assertEquals("ではまた来週", lines.last().text)
        assertEquals(20_000.0, lines.last().start)
        assertTrue(lines.zipWithNext().all { (a, b) -> a.end <= b.start + 1 })
    }

    @Test
    fun spacesBetweenJapaneseGoAndEnglishWordsKeepTheirs() {
        assertEquals(listOf("食生活とMusic Lifeの話"), segmentScript(listOf(chunk(0, 2, "食 生活とMusic"), chunk(2, 4, "Lifeの話"))).map { it.text })
    }

    @Test
    fun boundariesAreGuessedWithoutSplittingWords() {
        val text = "お願いしますそれから東京の話ですけど"
        val found = guessBoundaries(text).map { text.substring(it) }
        assertTrue("東京の話ですけど" in found && "それから東京の話ですけど" in found)
        assertTrue("願いしますそれから東京の話ですけど" !in found && "いしますそれから東京の話ですけど" !in found)
    }

    @Test
    fun coverageCountsOnlyWhatWasWritten() {
        val chunks = listOf(chunk(0, 5, "a"), chunk(10, 20, "b"))
        assertEquals(0.5, scriptCoverage(chunks, 0.0, 20_000.0) - 0.25, 1e-9)
        assertEquals(0.0, scriptCoverage(chunks, 5_000.0, 10_000.0))
    }

    /** 每半秒敲一下、交替两个音高的音：时刻和音区都要找对，没声音的音区不出音。 */
    @Test
    fun onsetsFollowTheNotes() = runBlocking {
        val seconds = 20
        val random = Random(3)
        val pcm = FloatArray(seconds * PCM_RATE) { (random.nextFloat() - 0.5f) * 0.04f }
        val beats = (1 until seconds * 2 - 1).map { it * 0.5 }
        beats.forEachIndexed { i, at ->
            val pitch = if (i % 2 == 0) 220.0 else 3000.0
            val from = (at * PCM_RATE).toInt()
            for (n in 0 until PCM_RATE * 2 / 5) pcm[from + n] += (0.5 * sin(2 * PI * pitch * n / PCM_RATE) * exp(-n / 2500.0)).toFloat()
        }
        val onsets = detectOnsets(pcm, 0.0, seconds.toDouble(), originMs = 1_000_000.0)
        val low = onsets.filter { it.band == 2 }
        val high = onsets.filter { it.band == 8 }
        fun List<Onset>.hits(wanted: List<Double>) = wanted.count { at -> any { abs((it.at - 1_000_000) / 1000 - at) < 0.13 } }
        assertTrue(low.hits(beats.filterIndexed { i, _ -> i % 2 == 0 }) >= 17, "低音 ${low.map { (it.at - 1_000_000) / 1000 }}")
        assertTrue(high.hits(beats.filterIndexed { i, _ -> i % 2 == 1 }) >= 16, "高音 ${high.size}")
        assertTrue(onsets.all { it.band in 0 until ONSET_BANDS && it.strength in 0f..1f })
        assertEquals(onsets.map { it.at }, onsets.map { it.at }.sorted())
    }

    @Test
    fun scoreBlocksStayOnTheGridAndNeverOverlap() {
        val onsets = List(400) { Onset(at = 5_000_000.0 + it * 130.0, band = it * 7 % 10, strength = (it * 37 % 100) / 100f, long = it % 3 == 0) }
        val layout = ScoreLayout(rows = 5, cellMs = 90.0)
        fun draw(from: Double, to: Double) = buildList { layout.visit(onsets, from, to) { row, block -> add(Triple(row, block.column, block.square)) } }
        val all = draw(5_000_000.0, 5_052_000.0)
        for (row in 0 until 5) {
            val blocks = all.filter { it.first == row }.sortedBy { it.second }
            assertTrue(blocks.zipWithNext().all { (a, b) -> a.second + (if (a.third) 3 else 1) <= b.second })
        }
        assertTrue(all.any { it.third } && all.any { !it.third })
        // 画面往前滚以后，已经排好的不变。
        assertTrue(draw(5_010_000.0, 5_030_000.0).all { it in all })
    }
}
