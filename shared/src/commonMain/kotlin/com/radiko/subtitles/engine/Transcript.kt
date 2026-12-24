package com.radiko.subtitles.engine

import com.radiko.content.TranscriptChunk
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/*
 * 用 radiko 官方的逐字稿代替转写：时间本来就准到句，不花钱，也快。
 * 官方稿把歌词也听写进去了，所以哪里是歌仍然靠音频判断（YAMNet），这里只管说话的段。
 * 官方稿在一段说话里缺了一大块时，这一段照旧送转写。规则和 Web 端 engine/transcript.ts 一样，改一边要一起改。
 */

internal class ScriptLine(val start: Double, val end: Double, val text: String)

/** 说话再慢，一秒也有这么多字；比这还稀的一段，多半前面是音乐或没听出来，话在末尾。 */
private const val MIN_CHARS_PER_SEC = 1.5
private const val USUAL_CHARS_PER_SEC = 5.0

/** 一行字幕的长短：最好 20 字左右，最多这么多字、这么长时间；停顿超过 [LINE_GAP_MS] 一定断开。 */
private const val LINE_IDEAL = 20
private const val LINE_MIN = 8
private const val LINE_MAX = 34
private const val LINE_MAX_MS = 8_000.0
private const val LINE_GAP_MS = 1_200.0

/** 听写模型在音乐、静音上常编出来的一句，粘在真话前面，去掉。 */
private val MADE_UP = Regex("ご(?:視聴|清聴)ありがとうございました[。、$WS]*")

/** 歌一开始，听写模型常编出「作詞・作曲・編曲 初音ミク」：它前面是话，后面是歌词，要在这里分开。 */
private val SONG_MARK = Regex("(?:作詞|作曲|編曲)(?:・(?:作詞|作曲|編曲))+[$WS]*(?:初音ミク)?")

/** 听不出来时吐的「mememe」。 */
private val BABBLE = Regex("^(?:me)+(?![a-z])", RegexOption.IGNORE_CASE)

/** 说话再快，一秒也就这么多字；比这还密，说明话早就开始了，稿子把开头记晚了。 */
private const val MAX_CHARS_PER_SEC = 11.0
private const val QUICK_CHARS_PER_SEC = 7.0

/** 去掉编出来的那句；字数和时长对不上的一段（「0–28 秒：一句话」），把开头收到说完这些字大概要的时间。 */
internal fun tightenChunk(chunk: TranscriptChunk): TranscriptChunk {
    val text = MADE_UP.replace(chunk.text, "").trim()
    val sec = (chunk.end - chunk.start) / 1000
    if (sec <= 6 || text.length / sec >= MIN_CHARS_PER_SEC) return chunk.copy(text = text)
    return chunk.copy(text = text, start = chunk.end - max(2_500.0, text.length / USUAL_CHARS_PER_SEC * 1000))
}

/** 重复到这么长，就是听写模型卡住了：那段时间里说的话它没写下来，不是真喊了这么多遍。 */
private const val STUCK_CHARS = 40

/** 连着这么多小段一模一样，也是卡住了。 */
private const val STUCK_CHUNKS = 4

internal class CleanScript(
    val chunks: List<TranscriptChunk>,
    /** 官方稿卡住、没写下来的几段时间（毫秒）。 */
    val stuck: List<Pair<Double, Double>>,
)

/**
 * 官方稿在播放前的整理：去掉编出来的话，把卡住的地方拆开。
 * 卡住的一小段往往有几十秒、上千个字，前后各有几句真话：前面的从这段开头算，后面的贴着这段结尾，中间空出来。
 */
internal fun cleanScript(raw: List<TranscriptChunk>): CleanScript {
    val chunks = raw.flatMap(::splitAtSong)
    val out = mutableListOf<TranscriptChunk>()
    val stuck = mutableListOf<Pair<Double, Double>>()
    fun keep(chunk: TranscriptChunk) {
        val tight = tightenChunk(chunk.copy(text = BABBLE.replace(chunk.text, "").trim()))
        if (tight.text.isNotEmpty()) out += tight
    }
    var i = 0
    while (i < chunks.size) {
        val chunk = chunks[i]
        var last = i
        while (last + 1 < chunks.size && chunks[last + 1].text == chunk.text) last++
        if (last - i + 1 >= STUCK_CHUNKS) {
            keep(chunk.copy(text = squashRepeats(chunk.text)))
            stuck += chunk.end to chunks[last].end
            i = last + 1
            continue
        }
        i++
        val loops = REPEATS.findAll(chunk.text).filter { it.value.length >= STUCK_CHARS }.toList()
        if (loops.isEmpty()) {
            keep(chunk.copy(text = squashRepeats(chunk.text)))
            continue
        }
        val head = squashRepeats(chunk.text.substring(0, loops.first().range.last + 1)).trim()
        val tail = squashRepeats(chunk.text.substring(loops.last().range.last + 1)).trim()
        val length = chunk.end - chunk.start
        val need = (head.length + tail.length) / USUAL_CHARS_PER_SEC * 1000
        val pace = if (need > length) length / need else 1.0
        val headEnd = chunk.start + head.length / USUAL_CHARS_PER_SEC * 1000 * pace
        val tailStart = chunk.end - tail.length / USUAL_CHARS_PER_SEC * 1000 * pace
        keep(chunk.copy(end = headEnd, text = head))
        keep(chunk.copy(start = tailStart, text = tail))
        if (tailStart > headEnd) stuck += headEnd to tailStart
    }
    return startEarlier(out, stuck)
}

/** 「……最後までお付き合いのほど作詞・作曲・編曲 初音ミク風が通り過ぎる道を……」：前一半是话，按说话的速度算；后一半是歌词。 */
private fun splitAtSong(chunk: TranscriptChunk): List<TranscriptChunk> {
    val mark = SONG_MARK.find(chunk.text) ?: return listOf(chunk)
    val head = chunk.text.substring(0, mark.range.first).trim()
    val tail = chunk.text.substring(mark.range.last + 1).trim()
    val middle = min(chunk.end, chunk.start + head.length / USUAL_CHARS_PER_SEC * 1000)
    return listOf(chunk.copy(end = middle, text = head), chunk.copy(start = middle, text = tail)).filter { it.text.isNotEmpty() && it.end > it.start }
}

/** 字太密的一段，前面又空着（多半是听写卡住过）：把开头往前挪，挪到说得过来为止。 */
private fun startEarlier(chunks: List<TranscriptChunk>, stuck: List<Pair<Double, Double>>): CleanScript {
    val out = mutableListOf<TranscriptChunk>()
    var holes = stuck
    for (chunk in chunks) {
        val sec = (chunk.end - chunk.start) / 1000
        val start = max(out.lastOrNull()?.end ?: 0.0, chunk.end - chunk.text.length / QUICK_CHARS_PER_SEC * 1000)
        if (chunk.text.length / sec <= MAX_CHARS_PER_SEC || start >= chunk.start) {
            out += chunk
            continue
        }
        out += chunk.copy(start = start)
        holes = holes.map { (from, to) -> from to if (to in start..chunk.end) max(from, start) else to }.filter { (from, to) -> to > from }
    }
    return CleanScript(out, holes)
}

// ───────────── 和声音对时间 ─────────────

/**
 * 稿子的时刻在说话中间准到半秒，但歌刚放完、话刚开始的地方常常早好几秒：听写模型把前奏、尾奏也算进那一句里。
 * 音频分类知道哪里只有音乐：一小段稿子里有音乐的部分不分给字，把字摊在有人说话的时间里。
 * [gaps] 是只有音乐的几段时间，从早到晚。返回的行和 [lines] 一一对应。
 */
internal fun fitToVoice(lines: List<ScriptLine>, chunks: List<TranscriptChunk>, gaps: List<Pair<Double, Double>>): List<ScriptLine> {
    if (gaps.isEmpty()) return lines
    /** 一小段稿子里有人说话的时间；用不着调的是 null。 */
    val voiced = HashMap<Int, List<Pair<Double, Double>>?>()
    fun voiceOf(index: Int) = voiced.getOrPut(index) {
        val chunk = chunks[index]
        val inside = gaps.filter { (from, to) -> to > chunk.start && from < chunk.end }
        if (inside.isEmpty()) return@getOrPut null
        val parts = mutableListOf<Pair<Double, Double>>()
        var at = chunk.start
        for ((from, to) in inside) {
            if (from > at) parts += at to from
            at = max(at, to)
        }
        if (at < chunk.end) parts += at to chunk.end
        // 剩下的时间说不完这些字：多半是话压在音乐上没听出来，不调。
        val sec = parts.sumOf { (from, to) -> to - from } / 1000
        parts.takeIf { sec > 0.3 && chunk.text.length / sec <= FITTED_CHARS_PER_SEC }
    }
    fun move(time: Double, index: Int, opening: Boolean): Double {
        val parts = voiceOf(index) ?: return time
        val chunk = chunks[index]
        var left = (time - chunk.start) / (chunk.end - chunk.start) * parts.sumOf { (from, to) -> to - from }
        for ((from, to) in parts) {
            val length = to - from
            // 正好落在两段说话的交界：一行的开头算后一段的，结尾算前一段的。
            if (left < length - 1 || (!opening && left <= length + 1)) return from + left.coerceAtLeast(0.0)
            left -= length
        }
        return parts.last().second
    }
    return lines.map { line ->
        val first = chunks.indexAt(line.start + 1)
        val last = chunks.indexAt(line.end - 1)
        if (first < 0 || last < 0) return@map line
        val start = move(line.start, first, opening = true)
        ScriptLine(start, max(start, move(line.end, last, opening = false)), line.text)
    }
}

private const val FITTED_CHARS_PER_SEC = 14.0

/** 开始得不晚于 [time] 的最后一小段。 */
private fun List<TranscriptChunk>.indexAt(time: Double): Int = binarySearch { if (it.start <= time) -1 else 1 }.let { -it - 2 }

/** [from, to) 里有多大一部分是官方稿写到的（0–1）。 */
internal fun scriptCoverage(chunks: List<TranscriptChunk>, from: Double, to: Double): Double {
    if (to <= from) return 0.0
    var covered = 0.0
    for (chunk in chunks) {
        if (chunk.end <= from) continue
        if (chunk.start >= to) break
        covered += max(0.0, min(to, chunk.end) - max(from, chunk.start))
    }
    return min(1.0, covered / (to - from))
}

/** 句子说完了的样子；后面紧跟着 [CONTINUES] 里的字时其实还没完（「です」后面还有「ね」「けど」）。 */
private val SENTENCE_END = Regex("(?:です|ます|でした|ました|ません|でしょう|ください|だよ|よね|だね|ですね|ますね|ですよ|ますよ|ですか|ますか|かな|もんね|[ねよわぞ]|！|？|。)$")
private val CLAUSE_END = Regex("(?:けど|けれど|から|ので|のに|ながら|たら|って|とか|し|て|で|が|、)$")
private val PARTICLE_END = Regex("(?:は|を|に|と|も|へ|や)$")
private val CONTINUES = Regex("^(?:ね|よ|か|けど|けれど|が|から|ので|し|って|と|な|わ|さ|の|もん|もの|た|て|、|。)")
private val SPACES = Regex("[$WS]+")

/** 两个日文字之间偶尔夹着空格（「食 生活」），英文单词之间的留着。 */
private val SPACE_BETWEEN_JAPANESE = Regex("(?<=[^\\x00-\\x7F]) (?=[^\\x00-\\x7F])")

private fun Char.isAsciiWord() = this in 'A'..'Z' || this in 'a'..'z' || this in '0'..'9'

/**
 * 官方稿断在词中间是常事（「いただきまし｜た」），直接拿来当一行，译出来就是半句话。
 * 这里把一口气说下来的几小段先接起来，再在词的边界上重新断：先挑句尾、停顿，再看长短。每个字的时刻按它原来那小段推算。
 */
internal fun segmentScript(chunks: List<TranscriptChunk>): List<ScriptLine> {
    val lines = mutableListOf<ScriptLine>()
    val text = StringBuilder()
    /** 每个字开始的时刻；断行时最后补一个，是整段结束的时刻。 */
    var times = mutableListOf<Double>()
    /** 原来两小段之间的位置 → 中间停了多久。 */
    var joints = mutableMapOf<Int, Double>()
    var end = 0.0
    fun flush() {
        if (text.isNotEmpty()) lines += breakLines(text.toString(), times + end, joints)
        text.clear()
        times = mutableListOf()
        joints = mutableMapOf()
    }
    for (chunk in chunks) {
        val part = SPACE_BETWEEN_JAPANESE.replace(SPACES.replace(chunk.text, " "), "").trim()
        if (part.isEmpty()) continue
        if (text.isNotEmpty() && chunk.start - end > LINE_GAP_MS) flush()
        if (text.isNotEmpty()) {
            if (text.last().isAsciiWord() && part.first().isAsciiWord()) {
                text.append(' ')
                times += end
            }
            joints[text.length] = max(0.0, chunk.start - end)
        }
        for (i in part.indices) times += chunk.start + (chunk.end - chunk.start) * i / part.length
        text.append(part)
        end = chunk.end
    }
    flush()
    return lines
}

/** 系统的日文分词给出的「词从哪里开始」；这个平台没有时为 null。 */
internal expect fun systemWordStarts(text: String): Set<Int>?

/** 桌面的 Java 没带日文词典，一串平假名不管多长都算一个词：那样就自己找能断的地方。 */
private val systemHasDictionary: Boolean by lazy { (systemWordStarts("そうなんですけど")?.count { it in 1..7 } ?: 0) > 0 }

private fun wordBoundaries(text: String): Set<Int> = (if (systemHasDictionary) systemWordStarts(text) else null) ?: guessBoundaries(text)

private const val HIRAGANA = "\\p{script=Hiragana}"
private val NEW_WORD = Regex("^[${HAN_KATA}A-Za-z0-9]")
private val ENDS_IN_HIRAGANA = Regex("$HIRAGANA$")

/** 「お願い」「ご飯」的お、ご：后面是汉字也不是新的词。 */
private val HONORIFIC = Regex("(?:^|[^$HIRAGANA]|[はがをにでとも])[おご]$")
private val SAID = Regex("(?:です|ます|ました|ません|でした|けど|から|ので|よね|ですね|ますね|だよ|[。、！？!?])$")
private val AFTER_MARK = Regex("[。、！？!?$WS]$")

/**
 * 没有词典时自己找能断的地方：假名后面换成汉字、片假名、英文的位置，标点后面，还有句尾、分句的说法后面。
 * 不在汉字和后面的假名之间断：那里多半是送假名（「お願｜いします」）。
 */
internal fun guessBoundaries(text: String): Set<Int> = buildSet {
    for (at in 1 until text.length) {
        val before = text.substring(max(0, at - 8), at)
        val after = text.substring(at, min(text.length, at + 4))
        val newWord = NEW_WORD.containsMatchIn(after) && ENDS_IN_HIRAGANA.containsMatchIn(before) && !HONORIFIC.containsMatchIn(before)
        val said = (SENTENCE_END.containsMatchIn(before) || CLAUSE_END.containsMatchIn(before)) &&
            SAID.containsMatchIn(before) && !CONTINUES.containsMatchIn(after)
        if (newWord || said || AFTER_MARK.containsMatchIn(before)) add(at)
    }
}

private fun breakLines(text: String, times: List<Double>, joints: Map<Int, Double>): List<ScriptLine> {
    val words = wordBoundaries(text)
    val lines = mutableListOf<ScriptLine>()
    fun push(from: Int, to: Int) {
        val line = text.substring(from, to).trim()
        if (line.isNotEmpty()) lines += ScriptLine(times[from], times[to], line)
    }
    fun score(from: Int, at: Int): Double {
        val before = text.substring(max(from, at - 8), at)
        val open = CONTINUES.containsMatchIn(text.substring(at, min(text.length, at + 4)))
        val finished = when {
            SENTENCE_END.containsMatchIn(before) && !open -> 2.2
            CLAUSE_END.containsMatchIn(before) && !open -> 1.1
            PARTICLE_END.containsMatchIn(before) -> 0.4
            else -> 0.0
        }
        val gap = joints[at]
        val pause = if (gap == null) 0.0 else if (gap >= 250) 1.3 else 0.4
        return finished + pause - abs(at - from - LINE_IDEAL) * 0.06
    }
    var from = 0
    while (from < text.length) {
        val rest = text.length - from
        val long = times[text.length] - times[from] > LINE_MAX_MS
        if (rest <= LINE_IDEAL && !long) break
        var best = -1
        var bestScore = Double.NEGATIVE_INFINITY
        // 先只在词的边界上找；一处都没有时哪里都能断，不能让后面的话全挤进这一行。
        for (anywhere in listOf(false, true)) {
            for (at in from + LINE_MIN..min(from + LINE_MAX, text.length - LINE_MIN)) {
                if (!anywhere && at !in words) continue
                val ms = times[at] - times[from]
                if (ms > LINE_MAX_MS && (best >= 0 || (!anywhere && ms > LINE_MAX_MS * 1.4))) break
                val value = score(from, at)
                if (value > bestScore) {
                    bestScore = value
                    best = at
                }
            }
            if (best >= 0) break
        }
        // 剩下的本来就够短，又没有像样的断点：整段留着。
        if (best < 0 || (rest <= LINE_MAX && !long && bestScore < 0.6)) break
        push(from, best)
        from = best
    }
    push(from, text.length)
    return lines
}
