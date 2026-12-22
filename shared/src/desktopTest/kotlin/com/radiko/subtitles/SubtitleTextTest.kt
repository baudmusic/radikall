package com.radiko.subtitles

import com.radiko.station.ProgramEntry
import com.radiko.subtitles.engine.Glossary
import com.radiko.subtitles.engine.PerformerName
import com.radiko.subtitles.engine.TermKind
import com.radiko.subtitles.engine.absorbGlossaryNotes
import com.radiko.subtitles.engine.buildPrompt
import com.radiko.subtitles.engine.cleanFillers
import com.radiko.subtitles.engine.countTerm
import com.radiko.subtitles.engine.cutNormalized
import com.radiko.subtitles.engine.isNonJapanese
import com.radiko.subtitles.engine.parseTranslations
import com.radiko.subtitles.engine.seamMatchLen
import com.radiko.subtitles.engine.splitPerformers
import com.radiko.subtitles.engine.splitSentences
import com.radiko.subtitles.engine.tidyZh
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** 转写结果的文字处理和术语表。规则和 Web 端一样，移植时用 2475 段真实转写、56 批翻译对照过，这里留下各条规则的例子。 */
class SubtitleTextTest {
    @Test
    fun fillersAreRemovedOnlyWhenCertain() {
        assertEquals("よく来る", cleanFillers("あのよく来る"))
        assertEquals("マッチョ", cleanFillers("まマッチョ"))
        assertEquals("それこそ", cleanFillers("えっとそれこそ"))
        assertEquals("今日は", cleanFillers("あのー、今日は"))
        for (kept in listOf("あの人", "まあまあ", "えー！", "まだ", "また来週", "それこそあの彼")) assertEquals(kept, cleanFillers(kept))
    }

    @Test
    fun lyricsInOtherLanguagesCountAsSinging() {
        assertTrue(isNonJapanese("I love you baby, oh yeah"))
        assertTrue(isNonJapanese("你好世界这是中文歌词"))
        assertFalse(isNonJapanese("今日はTBSラジオに来ました"))
        assertFalse(isNonJapanese("はい"))
    }

    @Test
    fun overlapAtForcedCutsIsRemovedEvenAcrossKanaSpellings() {
        val next = "ホントニヤバイですね。次の話"
        val repeated = seamMatchLen("それはほんとにやばいですね", next)
        assertTrue(repeated > 0)
        assertEquals("次の話", next.substring(cutNormalized(next, repeated)))
        assertEquals(0, seamMatchLen("まったく違う話です", "こんばんは、伊集院です"))
    }

    @Test
    fun sentencesSplitAtStopsAndLongOnesAtCommas() {
        assertEquals(listOf("こんばんは。", "伊集院光です。うん。"), splitSentences("こんばんは。伊集院光です。うん。"))
        val long = "今日はですね本当に朝から晩までずっと忙しくて、ご飯を食べる時間も全然なかったんですけどもなんとか間に合いました。"
        val parts = splitSentences(long)
        assertEquals(2, parts.size)
        assertEquals(long, parts.joinToString(""))
    }

    @Test
    fun performersSplitIntoNamesReadingsAndMembers() {
        assertEquals(listOf(PerformerName("山下達郎", "やましたたつろう")), splitPerformers("山下達郎（やましたたつろう）"))
        assertEquals(
            listOf("モーニング娘。'26", "山﨑愛生", "櫻井梨央", "弓桁朱琴"),
            splitPerformers("モーニング娘。'26（山﨑愛生、櫻井梨央、弓桁朱琴）").map { it.name },
        )
        assertEquals(listOf("佐藤", "田中", "鈴木"), splitPerformers("佐藤（ゲスト）、DJ:田中 / 鈴木\uFEFF").map { it.name })
    }

    @Test
    fun translationsAreReadWhileTheyStream() {
        val partial = "[1] 晚上好。\n[2] 我是伊集院さん。\n[3] 今天"
        assertEquals(mapOf(1 to "晚上好。", 2 to "我是伊集院。"), parseTranslations(partial, 3, complete = false))
        assertEquals(3, parseTranslations(partial, 3, complete = true).size)
        assertEquals("明石家さんま", tidyZh("明石家さんま"))
    }

    @Test
    fun newNamesNeedToAppearTwiceBeforeTheyEnterTheGlossary() {
        val glossary = Glossary.fromProgram(program("テスト", "山﨑愛生"))
        absorbGlossaryNotes("更正：无\n新名字：野田クリスタル｜のだくりすたる｜野田クリスタル", glossary, "野田クリスタルが来た")
        assertEquals(0, glossary.newTermCount)
        val update = absorbGlossaryNotes("更正：无\n新名字：无", glossary, "また野田クリスタルの話")
        assertEquals(listOf("野田クリスタル"), update.added)
        // 片假名名字不能是长词里的一截。
        assertEquals(0, countTerm("オーダーメイド", "メイ"))
    }

    @Test
    fun correctionsOnlyTouchPerformers() {
        val glossary = Glossary.fromProgram(program("テスト", "山﨑愛生"))
        val update = absorbGlossaryNotes("更正：山崎萌→山﨑愛生；ヒゲダン→テスト\n新名字：无", glossary, "山崎萌です。ヒゲダンの曲")
        assertEquals(listOf("山崎萌→山﨑愛生"), update.corrected)
        assertEquals(listOf("ヒゲダン→テスト"), update.ignoredCorrections)
        assertEquals("山﨑愛生です", glossary.applyCorrections("山崎萌です"))
    }

    @Test
    fun promptCarriesGlossaryAndNumberedLines() {
        val glossary = Glossary.fromProgram(program("深夜の番組", "伊集院光"))
        val prompt = buildPrompt("TBSラジオ", "深夜の番組", glossary, emptyList(), listOf("こんばんは", "伊集院です"))
        assertTrue("伊集院光（${TermKind.Performer.label}）" in prompt)
        assertTrue("[1] こんばんは\n[2] 伊集院です" in prompt)
    }

    private fun program(title: String, performer: String) = ProgramEntry("TBS", title, "", performer, "", "", null, null, null)
}
