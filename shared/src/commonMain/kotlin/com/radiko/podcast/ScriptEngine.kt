package com.radiko.podcast

import com.radiko.subtitles.Provider
import com.radiko.subtitles.SubtitleUsageRepository
import com.radiko.subtitles.engine.ContextLine
import com.radiko.subtitles.engine.Cue
import com.radiko.subtitles.engine.EngineStatus
import com.radiko.subtitles.engine.Glossary
import com.radiko.subtitles.engine.HALLUCINATIONS
import com.radiko.subtitles.engine.ProblemKind
import com.radiko.subtitles.engine.SubtitleApi
import com.radiko.subtitles.engine.SubtitleProblem
import com.radiko.subtitles.engine.SubtitleSnapshot
import com.radiko.subtitles.engine.ZhState
import com.radiko.subtitles.engine.absorbGlossaryNotes
import com.radiko.subtitles.engine.buildPrompt
import com.radiko.subtitles.engine.cleanFillers
import com.radiko.subtitles.engine.cleanScript
import com.radiko.subtitles.engine.isTransient
import com.radiko.subtitles.engine.parseTranslations
import com.radiko.subtitles.engine.problemOf
import com.radiko.subtitles.engine.segmentScript
import com.radiko.station.ProgramEntry
import kotlin.math.min
import kotlin.math.pow
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 播客的字幕：只有官方逐字稿这一个来源。断句、整理、翻译和回听的字幕用同一套。
 * 时刻都是从这一集开头算的毫秒。译文只提前准备播放位置往后几分钟的，不整集一次翻完；逐字稿和译文都不存盘。
 * 所有状态只在 [scope]（主线程）上改；断句放到后台。和 Web 端 podcast/scriptEngine.ts 是同一套规则。
 */
internal class ScriptEngine(
    private val episode: Episode,
    private val mt: Provider?,
    private val repository: PodcastRepository,
    private val api: SubtitleApi,
    private val usage: SubtitleUsageRepository,
    /** 播到第几毫秒。 */
    private val position: () -> Long,
    parent: CoroutineScope,
) {
    private val scope = CoroutineScope(parent.coroutineContext + SupervisorJob(parent.coroutineContext[Job]))
    private val _snapshot = MutableStateFlow(SubtitleSnapshot(translating = mt != null))
    val snapshot: StateFlow<SubtitleSnapshot> = _snapshot.asStateFlow()

    private val _none = MutableStateFlow(false)

    /** 这一集没有逐字稿：字幕那一块不显示。 */
    val none: StateFlow<Boolean> = _none.asStateFlow()

    private var status: EngineStatus = EngineStatus.Starting
    private var cues: List<Cue> = emptyList()
    private var problem: SubtitleProblem? = null
    private var glossary = Glossary()
    private var playing = true
    private var wantsChinese = true
    private var visible = true
    private var inflight = 0
    private var failures = 0
    private var retryAt: TimeMark? = null
    private var batches = 0
    private val events = ArrayDeque<String>()

    fun start() {
        scope.launch { load() }
        scope.launch {
            while (isActive) {
                pump()
                delay(CHECK)
            }
        }
    }

    fun stop() = scope.cancel()

    fun setPlaying(value: Boolean) {
        playing = value
        pump()
    }

    fun setWantsChinese(value: Boolean) {
        wantsChinese = value
        pump()
    }

    /** 播放页收起来了、锁屏了：看不到字幕，先不翻，回来再接着。 */
    fun setVisible(value: Boolean) {
        visible = value
        pump()
    }

    fun retryTranslation() {
        val now = position()
        cues = cues.map { if (it.zhState == ZhState.Failed && it.zh == null && it.end >= now - BEHIND_MS) it.copy(zhState = ZhState.Pending, zhTries = 0) else it }
        retryAt = null
        pump()
    }

    fun note(kind: String, text: String) {
        events += "$kind $text"
        if (events.size > 120) events.removeFirst()
    }

    fun summary(): List<String> = listOf(
        "${episode.channelTitle}「${episode.rawTitle}」",
        if (cues.isNotEmpty()) "官方逐字稿 ${cues.size} 句" else "还没有逐字稿",
        "翻译：${mt?.label ?: "没有（只显示日文）"}，发了 $batches 批",
    )

    fun report(): String = (listOf("播客字幕") + summary() + "" + events).joinToString("\n")

    /** 播放位置往后这么久以内还有没翻好的字幕：页面上别的翻译先等一等。 */
    fun needsTurn(withinMs: Long): Boolean {
        if (!playing || !visible || !wantsChinese || mt == null) return false
        if (problem?.kind == ProblemKind.Limit) return true
        val now = position()
        return _snapshot.value.awaitsChinese(now, now + withinMs)
    }

    // ───────────── 内部 ─────────────

    private fun publish() {
        _snapshot.value = SubtitleSnapshot(
            status = status,
            translateProblem = problem,
            cues = cues,
            covered = if (cues.isEmpty()) emptyList() else listOf(0L..Long.MAX_VALUE / 2),
            translating = mt != null,
        )
    }

    private suspend fun load() {
        // 嘉宾的名字给翻译用；章节多半已经取过了，取不到也不要紧。
        val chapters = try {
            repository.chapters(episode.id)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            null
        }
        val guests = (listOf(episode.title.guest) + chapters.orEmpty().map { it.guest }).filterNotNull().distinct()
        // 提示词要一份「节目」：频道名当节目名。
        glossary = Glossary.fromProgram(ProgramEntry("", episode.channelTitle, "", guests.joinToString("、"), "", "", null, null, null))
        for (tries in 1..LOAD_RETRIES) {
            try {
                val chunks = repository.transcript(episode.id)
                if (chunks == null) {
                    _none.value = true
                    return
                }
                cues = withContext(Dispatchers.Default) {
                    segmentScript(cleanScript(chunks).chunks)
                        .filterNot { HALLUCINATIONS.containsMatchIn(it.text) }
                        .mapIndexed { index, line ->
                            Cue(index + 1, line.start.toLong(), line.end.toLong(), jaRaw = line.text, ja = cleanFillers(line.text), zhState = if (mt == null) ZhState.Off else ZhState.Pending)
                        }
                        .filter { it.ja.isNotEmpty() }
                }
                status = EngineStatus.Done
                note("script", "${cues.size} 句")
                publish()
                pump()
                return
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                note("script", error.message.orEmpty())
                if (tries == LOAD_RETRIES) {
                    status = EngineStatus.Failed(SubtitleProblem(ProblemKind.Network, error.message.orEmpty()))
                    publish()
                } else {
                    delay((1_500L * tries).milliseconds)
                }
            }
        }
    }

    /** 播放位置往后还没翻的，一批一批发；眼前的急，可以多开一个请求。 */
    private fun pump() {
        if (mt == null || !wantsChinese || !visible || retryAt?.hasNotPassedNow() == true) return
        while (inflight < 2) {
            val now = position()
            val until = now + if (playing) LEAD_MS else PAUSED_LEAD_MS
            val pending = cues.filter { it.zhState == ZhState.Pending && it.end >= now - BEHIND_MS && it.start <= until }
            val first = pending.firstOrNull() ?: return
            val urgent = first.start - now < URGENT_MS
            if (inflight > 0 && !urgent) return
            // 离得还远、又攒不够一批的，等一等再发，省得一两句就发一次。
            if (!urgent && until - first.start < BATCH_MS) return
            val batch = pending.filter { it.start - first.start < BATCH_MS }.take(BATCH_LINES)
            val ids = batch.map { it.id }.toSet()
            change(ids) { it.copy(zhState = ZhState.Streaming) }
            inflight += 1
            scope.launch {
                try {
                    translate(mt, batch)
                } finally {
                    inflight -= 1
                }
                pump()
            }
        }
    }

    private fun change(ids: Set<Int>, change: (Cue) -> Cue) {
        cues = cues.map { if (it.id in ids) change(it) else it }
    }

    private suspend fun translate(mt: Provider, batch: List<Cue>) {
        batches += 1
        val order = batch.map { it.id }
        val ids = order.toSet()
        val lines = batch.map { it.jaRaw }
        val before = cues.filter { it.zh != null && it.zhState == ZhState.Done && it.end <= batch.first().start + 1 }.takeLast(6).map { ContextLine(it.jaRaw, it.zh.orEmpty()) }
        val prompt = buildPrompt(episode.stationName, episode.channelTitle, glossary, before, lines)
        var shown = emptyMap<Int, String>()
        fun apply(content: String, complete: Boolean) {
            val parsed = parseTranslations(content, batch.size, complete)
            if (parsed == shown) return
            shown = parsed
            change(ids) { cue -> parsed[order.indexOf(cue.id) + 1]?.let { cue.copy(zh = it) } ?: cue }
            publish()
        }
        try {
            val result = api.chat(mt, prompt, min(2000, 400 + 2 * lines.sumOf { it.length })) { apply(it, complete = false) }
            usage.recordChat(mt.custom, result.usage)
            failures = 0
            problem = null
            apply(result.content, complete = true)
            change(ids) { it.copy(zhState = if (it.zh != null) ZhState.Done else ZhState.Failed) }
            if (absorbGlossaryNotes(result.content, glossary, lines.joinToString("\n")).corrected.isNotEmpty()) {
                cues = cues.map { it.copy(ja = glossary.applyCorrections(cleanFillers(it.jaRaw))) }
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            val found = problemOf(error)
            val retry = found.kind.isTransient
            note("translate", found.detail)
            change(ids) { cue ->
                when {
                    cue.zh != null -> cue.copy(zhState = ZhState.Done)
                    retry || cue.zhTries < 1 -> cue.copy(zhTries = cue.zhTries + 1, zhState = ZhState.Pending)
                    else -> cue.copy(zhTries = cue.zhTries + 1, zhState = ZhState.Failed)
                }
            }
            failures += 1
            retryAt = TimeSource.Monotonic.markNow() + min(30_000.0, 1_500 * 2.0.pow(failures - 1)).milliseconds
            if (!retry || failures >= 2) problem = found
        }
        publish()
    }

    private companion object {
        /** 译文提前准备这么多；停着的时候只准备眼前的一点。 */
        const val LEAD_MS = 3 * 60_000L
        const val PAUSED_LEAD_MS = 40_000L

        /** 一批这么长、最多这么多句（和回听的一样）。 */
        const val BATCH_MS = 40_000L
        const val BATCH_LINES = 24
        const val URGENT_MS = 30_000L
        const val BEHIND_MS = 5_000L
        const val LOAD_RETRIES = 3
        val CHECK = 1.seconds
    }
}
