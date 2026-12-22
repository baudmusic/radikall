package com.radiko.subtitles.engine

import com.radiko.station.ProgramEntry
import kotlin.math.max

/*
 * 翻译：按约 40 s 字幕一批请求，带节目信息、术语表、前 6 句原文和译文，流式输出、边收边上屏。
 *
 * 术语表：用番組表的出演者（和节目名）初始化，再加上这一档 ON AIR 曲的歌手和歌名（DJ 常提到）；
 * 每批译完，模型在最后列出这批里新出现的名字和它把哪些听写统一成了术语表写法。
 * 新名字要再出现一次才收进术语表，更正只有对出演者、而且像同一个名字的另一种写法时才改日文字幕（见 absorbGlossaryNotes）。
 * 术语表只在这一期节目里累积，换节目就重来。prompt 和规则跟 Web 端 engine/translator.ts 一字不差，改一边要一起改。
 */

internal enum class TermKind(val label: String) {
    Performer("出演者"),
    Program("节目"),
    Artist("歌手"),
    Song("曲名"),
    New("本期新增"),
}

internal data class GlossaryEntry(
    val ja: String,
    val kind: TermKind,
    val reading: String? = null,
    /** 定下来的中文译法（模型列新名字时给的；日本人名就是日文原文）。后面的批照用，前后一致。 */
    val zh: String? = null,
)

/** 本期新增最多收这么多个。术语表每批都带进 prompt，听错的词越积越多只会添乱。 */
internal const val MAX_NEW_TERMS = 24

internal class Glossary {
    class Candidate(val entry: GlossaryEntry, val batch: Int)

    val entries = mutableListOf<GlossaryEntry>()

    /**
     * 「听写 → 术语表写法」，日文字幕显示前替换。只收对出演者（番組表上的写法）的更正，而且原写法要像同一个名字：
     * 本期新增的写法本身就是听写来的，拿它改日文常常越改越错；歌手名、曲名的「更正」常常是 DJ 真的这么说，或者模型硬凑。
     * 这些都只靠 prompt 里的术语表统一中文译法。
     */
    val corrections = linkedMapOf<String, String>()

    /** 模型只提过一次的新名字：后面的批里再出现（再被提出，或者日文里又有）才收进术语表。键是 [termKey]（读音）。 */
    val candidates = linkedMapOf<String, Candidate>()

    /** absorbGlossaryNotes 处理过几批。 */
    var batches = 0

    val newTermCount: Int get() = entries.count { it.kind == TermKind.New }

    fun add(entry: GlossaryEntry): Boolean {
        val ja = entry.ja.trim()
        if (ja.length < 2 || ja.length > 30) return false
        if (entries.any { norm(it.ja) == norm(ja) }) return false
        entries += entry.copy(ja = ja)
        return true
    }

    fun applyCorrections(text: String): String = corrections.entries.fold(text) { out, (from, to) ->
        if (from.length >= 2 && from != to) out.replace(from, to) else out
    }

    fun render(): String = entries.take(80).joinToString("\n") { entry ->
        val reading = entry.reading?.takeIf { it.isNotEmpty() }?.let { "｜$it" }.orEmpty()
        val zh = entry.zh?.takeIf { it.isNotEmpty() && it != entry.ja }?.let { " → $it" }.orEmpty()
        "${entry.ja}$reading（${entry.kind.label}）$zh"
    }

    companion object {
        fun fromProgram(program: ProgramEntry): Glossary = Glossary().apply {
            add(GlossaryEntry(program.title, TermKind.Program))
            splitPerformers(program.performer.orEmpty()).forEach { add(GlossaryEntry(it.name, TermKind.Performer, reading = it.reading)) }
        }
    }
}

internal data class PerformerName(val name: String, val reading: String? = null)

private val ROLE = Regex("^(?:ゲスト|パーソナリティ|アシスタント|ナビゲーター|DJ|MC|司会|進行|ナレーション|ナレーター|声)$", RegexOption.IGNORE_CASE)
private val BRACKETED = Regex("【[^】]*】|\\[[^\\]]*\\]|［[^］]*］")
private val ROLE_PREFIX = Regex("(?:パーソナリティ|ゲスト|アシスタント|出演|ナビゲーター|DJ)[$WS]*[:：]", RegexOption.IGNORE_CASE)
private val PARENTHESES = Regex("[（(]([^（）()]*)[）)]")
private val INNER_SEPARATORS = Regex("[、，,／/＆&]")
private val SEPARATORS = Regex("[、，,／/＆&\\n]|[$WS]{2,}|\\u3000")
private val NAME_WITH_NOTE = Regex("^(.*?)[$WS]*（([^）]*)）[$WS]*(.*)$")
private val READING = Regex("^[ぁ-ゟ゠-ヿ・ー$WS]+$")

/**
 * 番組表的出演者：「絢香、藤田琢己」「【パーソナリティ】伊集院光」之类，按分隔符拆开（不拆「・」，人名里常有）。
 * 括号：全是假名的是前一个名字的读音（「山下達郎（やましたたつろう）」）；否则是团体的成员，团体名和成员各算一个
 * （「モーニング娘。'26（山﨑愛生、櫻井梨央、弓桁朱琴）」）。
 */
internal fun splitPerformers(value: String): List<PerformerName> {
    val parts = value
        // 番組表里偶尔混着看不见的 BOM（「武田砂鉄\uFEFF、」），trim 去不掉。
        .replace("\uFEFF", "")
        .replace(BRACKETED, "、")
        .replace(ROLE_PREFIX, "、")
        // 括号里的分隔符先换成占位，整段括号留在前一个名字后面，下面再拆。
        .replace(PARENTHESES) { match -> "（${INNER_SEPARATORS.replace(match.groupValues[1].replace('　', ' '), "\u0000")}）" }
        .split(SEPARATORS)
    fun keep(name: String) = name.length in 2..30
    return buildList {
        for (raw in parts) {
            val part = raw.trim()
            val match = NAME_WITH_NOTE.find(part)
            if (match == null) {
                if (keep(part)) add(PerformerName(part))
                continue
            }
            val (head, inner, tail) = match.destructured
            // 「佐藤（ゲスト）」：括号里是身份，不是名字也不是读音。
            val members = inner.split('\u0000').map { it.trim() }.filter { it.isNotEmpty() && !ROLE.matches(it) }
            val isReading = members.size == 1 && READING.matches(members[0])
            val name = "$head$tail".trim()
            if (keep(name)) add(PerformerName(name, if (isReading) members[0].filterNot { it.isWhitespace() } else null))
            if (!isReading) members.filter(::keep).forEach { add(PerformerName(it)) }
        }
    }
}

internal class ContextLine(val ja: String, val zh: String)

internal fun buildPrompt(stationName: String, programTitle: String, glossary: Glossary, context: List<ContextLine>, lines: List<String>): String {
    val before = if (context.isEmpty()) "" else "前文（只供理解，不要翻译）：\n${context.joinToString("\n") { "日：${it.ja}\n中：${it.zh}" }}\n\n"
    return "你在给日本电台节目做中文字幕。电台：$stationName，节目：「$programTitle」\n" +
        "术语表（写法｜读音（说明） → 中文译法）：\n${glossary.render()}\n\n" +
        "规则：\n" +
        "1. 日文是机器听写的，人名、艺名、团体名、曲名常被写成读音相同或相近的别的汉字或假名。说明是「出演者」「节目」「歌手」「曲名」的是番組表上的正确写法，读音和它相同或相近的听写一律按它写。\n" +
        "2. 说明是「本期新增」的是前面听写里出现过的名字，写法未必对，只用来让前后译法一致；这批里读音不同的写法不要硬改成它。\n" +
        "3. 日本人的名字、艺名、团体名、曲名保留日文原文，不要意译（「野田クリスタル」不要译成「野田水晶」）；术语表写了中文译法的照用，同一个名字前后一致。\n" +
        "4. 称呼里的「さん」按语境译成「先生」「小姐」或省略，不要原样留在中文里；名字后面的「ちゃん」「くん」可以保留。\n" +
        "5. 一句话常被拆成几行：每行只译这一行的内容，可以调语序让中文通顺，但不要把下一行的意思提前译出来，也不要两行译出同一个意思。\n" +
        "6. 听写可能有错字，结合上下文按最合理的意思翻，不要编造；口头语（あの、えっと、えー、まあ）不用译。\n\n" +
        before +
        "把下面每一行日语翻成自然、口语化的简体中文。逐行对应，保留行首编号，只输出译文：\n" +
        lines.withIndex().joinToString("\n") { (i, line) -> "[${i + 1}] $line" } +
        "\n\n全部译完后另起两行：\n" +
        "更正：这批日文里被你按术语表统一了写法的听写，格式「原写法→术语表写法」，用「；」分隔；没有就写「更正：无」\n" +
        "新名字：这批里出现、术语表里还没有的人名、艺名、团体名、曲名、作品名、节目名（听写得像乱码、拿不准是不是名字的不要列），格式「写法｜读音｜中文译法」（日本人名的中文译法就写日文原文，外国人名、作品名写通行的中文译名），用「；」分隔；没有就写「新名字：无」"
}

private val LEFTOVER_SAN = Regex("(?<=[$HAN_KATA\\p{script=Hiragana}A-Za-z0-9ー])さん(?![\\p{script=Hiragana}\\p{script=Katakana}ー])")

/**
 * 译文收尾：名字后面原样留下的「さん」去掉（「歌丸さん」→「歌丸」）。prompt 里让模型按语境译成「先生」「小姐」或省略，
 * 但它常常照抄。后面还连着假名的是名字本身（「明石家さんま」），不动；「ちゃん」「くん」保留。
 */
internal fun tidyZh(text: String): String = LEFTOVER_SAN.replace(text, "")

private val NUMBERED = Regex("^[$WS]*[\\[【(（]?(\\d{1,3})[\\]】)）.、:：][$WS]*(.+)$")

/** 从（可能还没收完的）输出里取已经完整的译文行。[complete] 为 true 时最后一行也算完整。 */
internal fun parseTranslations(content: String, count: Int, complete: Boolean): Map<Int, String> {
    val lines = content.split("\r\n", "\n").let { if (complete) it else it.dropLast(1) }
    val map = linkedMapOf<Int, String>()
    for (line in lines) {
        val match = NUMBERED.find(line) ?: continue
        val n = match.groupValues[1].toInt()
        if (n in 1..count && n !in map) map[n] = tidyZh(match.groupValues[2].trim())
    }
    return map
}

/** 同一个名字的键：读音（没有就用写法）规范化成平假名。「小田さん｜おださん」「オダさん｜おださん」是同一个。 */
internal fun termKey(entry: GlossaryEntry): String = toHiragana(norm(entry.reading?.takeIf { it.isNotEmpty() } ?: entry.ja))

private fun Char.isKatakanaRun() = this in '\u30a0'..'\u30ff'

/**
 * [term] 在 [text] 里作为一个词出现了几次：片假名的名字前后不能紧挨着片假名，不然是长词里的一截（「オーダーメイド」里的「メイ」）。
 * 汉字不看：日语里汉字词本来就常连着写（「最近二時三時に」）。
 */
internal fun countTerm(text: String, term: String): Int {
    if (term.isEmpty()) return 0
    var count = 0
    var at = text.indexOf(term)
    while (at >= 0) {
        val before = text.getOrNull(at - 1)?.isKatakanaRun() == true && term.first().isKatakanaRun()
        val after = text.getOrNull(at + term.length)?.isKatakanaRun() == true && term.last().isKatakanaRun()
        if (!before && !after) count++
        at = text.indexOf(term, at + 1)
    }
    return count
}

private val KANA_ONLY = Regex("^[ぁ-ゟ゠-ヿ・ー]+$")
private val HAN_OR_KATAKANA = Regex("[$HAN_KATA]")
private val HIRAGANA_INSIDE = Regex("[^ぁ-ゟ][ぁ-ゟ]+[^ぁ-ゟ]")

/**
 * 听写的 [from] 像不像出演者 [target] 的另一种写法：长度差不多；不是带助词的一截话；
 * 和写法有共同的汉字 / 片假名（「山崎→山﨑」「櫻井りお→櫻井梨央」），或者是读音的假名写法（只差一两个音）。
 */
internal fun plausibleVariant(from: String, target: GlossaryEntry): Boolean {
    val f = norm(from)
    val t = norm(target.ja)
    if (f.isEmpty() || t.isEmpty() || f.length < t.length * 0.5 || f.length > t.length * 2) return false
    // 写法里没有平假名，听写却在两段别的字中间夹着平假名（「マキサーがゼコツ」）：多半是带助词的一截话，不是名字。
    if (t.none { it in 'ぁ'..'ゟ' } && HIRAGANA_INSIDE.containsMatchIn(f)) return false
    if (HAN_OR_KATAKANA.findAll(f).any { it.value in t }) return true
    val reading = target.reading
    if (reading != null && KANA_ONLY.matches(f)) {
        val b = toHiragana(norm(reading))
        return levenshtein(toHiragana(f), b) <= max(1, b.length / 4)
    }
    return false
}

internal class GlossaryUpdate {
    /** 这批收进术语表的新名字（包括之前提过、这批又出现的候选）。 */
    val added = mutableListOf<String>()

    /** 这批采纳的更正（会改日文字幕）。 */
    val corrected = mutableListOf<String>()

    /** 没采纳的更正：只靠 prompt 里的术语表统一中文译法，日文不改。 */
    val ignoredCorrections = mutableListOf<String>()

    /** 术语表满了没收的新名字。 */
    val full = mutableListOf<String>()
}

private val NEW_NAMES = Regex("新名字[:：][$WS]*(.+)")
private val CORRECTIONS = Regex("更正[:：][$WS]*(.+)")
private val ITEMS = Regex("[；;]")
private val FIELDS = Regex("[｜|]")
private val ARROW = Regex("→|->|=>")
private val LATIN = Regex("[A-Za-z]")

/**
 * 解析最后的「新名字：」「更正：」两行，更新术语表。返回这批的变化，记诊断用。
 * 新名字要在这批日文里出现过（写法或读音），更正的原写法也要真的出现过：防止模型编名字、把普通词也「更正」掉。
 * 新名字先当候选：同一批里出现两次以上，或者后面的批里又出现（再被提出，或者日文里又有），才收进术语表，最多 [MAX_NEW_TERMS] 个。
 */
internal fun absorbGlossaryNotes(content: String, glossary: Glossary, batchJa: String): GlossaryUpdate {
    val update = GlossaryUpdate()
    val batch = ++glossary.batches
    val batchKana = toHiragana(batchJa)
    fun clean(value: String?) = value.orEmpty().trim().let { if (it.firstOrNull() in listOf('「', '『')) it.drop(1) else it }
        .let { if (it.lastOrNull() in listOf('」', '』')) it.dropLast(1) else it }

    // 读音只在 3 个音以上时拿来找（「こま」这种太短，到处都是）。
    fun seen(entry: GlossaryEntry): Boolean = countTerm(batchJa, entry.ja) > 0 ||
        entry.reading?.let { norm(it).length >= 3 && toHiragana(norm(it)) in batchKana } == true

    fun known(entry: GlossaryEntry) = glossary.entries.any { norm(it.ja) == norm(entry.ja) || termKey(it) == termKey(entry) }

    fun promote(key: String, entry: GlossaryEntry) {
        glossary.candidates.remove(key)
        if (known(entry)) return
        if (glossary.newTermCount >= MAX_NEW_TERMS) update.full += entry.ja else if (glossary.add(entry)) update.added += entry.ja
    }

    // 之前提过一次的候选，这批日文里又出现了。
    glossary.candidates.toList().forEach { (key, candidate) ->
        if (candidate.batch < batch && seen(candidate.entry)) promote(key, candidate.entry)
    }

    NEW_NAMES.find(content)?.groupValues?.get(1)?.takeUnless { it.trim().startsWith("无") }?.split(ITEMS)?.forEach { item ->
        val fields = item.split(FIELDS).map(::clean)
        val ja = fields[0]
        if (ja.length !in 2..30) return@forEach
        val entry = GlossaryEntry(ja, TermKind.New, reading = fields.getOrNull(1)?.ifEmpty { null }, zh = fields.getOrNull(2)?.ifEmpty { null })
        if (!seen(entry) || known(entry)) return@forEach
        val key = termKey(entry)
        val earlier = glossary.candidates[key]
        val repeated = countTerm(batchJa, ja) >= 2
        if ((earlier != null && earlier.batch < batch) || repeated) {
            promote(key, earlier?.entry?.let { it.copy(zh = it.zh ?: entry.zh) } ?: entry)
        } else if (earlier == null) {
            glossary.candidates[key] = Glossary.Candidate(entry, batch)
        }
    }

    CORRECTIONS.find(content)?.groupValues?.get(1)?.takeUnless { it.trim().startsWith("无") }?.split(ITEMS)?.forEach { pair ->
        val sides = pair.split(ARROW).map(::clean)
        val from = sides[0]
        val to = sides.getOrNull(1).orEmpty()
        if (from.length < 2 || to.isEmpty() || from == to || from !in batchJa) return@forEach
        val target = glossary.entries.firstOrNull { norm(it.ja) == norm(to) }
        // 片假名念出来的外国名字（「ミターズ」）是 DJ 的原话，不改成英文拼写（「The Meters」）。
        val latinizes = LATIN.containsMatchIn(to) && !LATIN.containsMatchIn(from)
        if (target?.kind == TermKind.Performer && !latinizes && plausibleVariant(from, target)) {
            glossary.corrections[from] = target.ja
            update.corrected += "$from→${target.ja}"
        } else {
            update.ignoredCorrections += "$from→$to"
        }
    }
    return update
}
