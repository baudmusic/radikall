package com.radiko.subtitles.engine

import com.radiko.content.TranscriptChunk
import com.radiko.program.parseTokyoCompactTimestamp
import com.radiko.program.tokyoCompactTimestamp
import com.radiko.station.OnAirSong
import com.radiko.station.ProgramEntry
import com.radiko.subtitles.Provider
import com.radiko.subtitles.SubtitleUsageRepository
import com.radiko.subtitles.fixed
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.time.TimeSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.datetime.Clock
import kotlinx.datetime.Instant

/** 一句字幕。时间是真实播出时刻（毫秒）。 */
internal data class Cue(
    val id: Int,
    val start: Long,
    val end: Long,
    /** 转写的原始结果（去重后），翻译用它。 */
    val jaRaw: String,
    /** 显示用：清理口头语、按术语表更正过。 */
    val ja: String,
    val zh: String? = null,
    val zhState: ZhState = ZhState.Pending,
    /** 翻译请求失败过几次（服务拒绝 2 次就不再试，只显示日文；断网、限流不算在内，一直试到播过去）。 */
    val zhTries: Int = 0,
)

/** Off：没有翻译服务，只显示日文。 */
internal enum class ZhState { Pending, Streaming, Done, Failed, Off }

/** 一段连着的音乐（毫秒）。 */
internal class MusicSpan(
    val start: Long,
    val end: Long,
    /** 从歌的中间开始听的：[start] 只是开始处理的那一刻，歌其实更早就响了。 */
    val cutStart: Boolean = false,
)

/** 切出来的一段：说话、音乐，或者转写服务不收。[speechStart]..[speechEnd] 是两头修剪后剩下的说话部分。 */
internal class ChunkSpan(val start: Long, val end: Long, val speechStart: Long, val speechEnd: Long, val kind: ChunkKind)

internal enum class ChunkKind { Speech, Music, Failed }

/** 没填 key 又没有官方逐字稿 / key 无效 / 余额不足 / 限流 / 服务拒绝（模型名填错之类，重试也没用）/ 网络 / 其他。 */
internal enum class ProblemKind { NoKey, Key, Balance, Limit, Rejected, Network, Other }

internal data class SubtitleProblem(val kind: ProblemKind, val detail: String)

internal sealed interface EngineStatus {
    data object Starting : EngineStatus
    data object Working : EngineStatus

    /** 已经处理到播放位置往后多少秒。 */
    data class Ahead(val seconds: Int) : EngineStatus

    /** 直播：跟上了，等下一个分片。 */
    data object Live : EngineStatus
    data object Paused : EngineStatus
    data object Done : EngineStatus
    data class Failed(val problem: SubtitleProblem) : EngineStatus
}

/** 某个播放位置上该显示什么。 */
internal class CueLookup(
    val cue: Cue?,
    val previous: Cue?,
    /** 播放位置落在被跳过的音乐里。 */
    val music: Boolean,
    /** 播放位置已经处理过（不管有没有字幕）。 */
    val covered: Boolean,
    /** 播放位置这一段转写服务不收，没有字幕。 */
    val failed: Boolean,
)

/** 引擎某一刻的全部结果，不可变，界面随便在哪个线程读。 */
internal class SubtitleSnapshot(
    val status: EngineStatus = EngineStatus.Starting,
    /** 翻译出了问题、字幕只剩日文时有。 */
    val translateProblem: SubtitleProblem? = null,
    val cues: List<Cue> = emptyList(),
    private val chunks: List<ChunkSpan> = emptyList(),
    private val covered: List<LongRange> = emptyList(),
    private val spans: List<MusicSpan> = emptyList(),
    /** 音乐段里的音，按时间排好；有新的时换一个列表。 */
    val onsets: List<Onset> = emptyList(),
    /** 有没有在翻译（没填 key 时只有日文）。 */
    val translating: Boolean = true,
) {
    /** 开始得不晚于 [position] 的最后一句；一句都没有时是 -1。 */
    fun indexAt(position: Long): Int = cues.binarySearch { if (it.start <= position) -1 else 1 }.let { -it - 2 }

    /** 播放位置所在（或者 [aheadMs] 以内就要开始）的那段音乐。 */
    fun musicAt(position: Long, aheadMs: Long = 0): MusicSpan? = spans.firstOrNull { position + aheadMs >= it.start && position < it.end }

    /** 这段时间里还有没翻好的。 */
    fun awaitsChinese(from: Long, to: Long): Boolean =
        cues.any { (it.zhState == ZhState.Pending || it.zhState == ZhState.Streaming) && it.end >= from && it.start <= to }

    fun lookup(position: Long): CueLookup {
        val next = indexAt(position) + 1
        val last = cues.getOrNull(next - 1)
        val current = last?.takeIf { position < it.end }
        // 「上一句」只留最近的：拖动以后不要把半小时前那句显示出来。
        val previous = (if (current != null) cues.getOrNull(next - 2) else last)?.takeIf { position - it.end <= 15_000 }
        val chunk = chunks.firstOrNull { position >= it.start && position < it.end }
        // 被两头剪掉的那一截也是歌：没字幕时显示「♪」。
        val trimmed = chunk?.kind == ChunkKind.Speech && (position < chunk.speechStart || position >= chunk.speechEnd)
        return CueLookup(
            cue = current,
            previous = previous,
            music = chunk?.kind == ChunkKind.Music || trimmed,
            // 播放器跳过去以后常常停在目标前面一点点：引擎也把这点差距当成同一段（见 runFor）。
            covered = covered.any { position >= it.first - 1_500 && position <= it.last },
            failed = chunk?.kind == ChunkKind.Failed,
        )
    }
}

internal fun problemOf(error: Throwable): SubtitleProblem {
    val detail = error.message ?: error::class.simpleName.orEmpty()
    if (error !is ApiError) return SubtitleProblem(ProblemKind.Other, detail)
    val kind = when {
        error.network -> ProblemKind.Network
        error.status == 401 || error.status == 403 -> ProblemKind.Key
        error.status == 402 -> ProblemKind.Balance
        error.status == 429 -> ProblemKind.Limit
        error.status in 400..499 -> ProblemKind.Rejected
        else -> ProblemKind.Other
    }
    return SubtitleProblem(kind, detail)
}

/** 过一会再试可能就好了的。 */
internal val ProblemKind.isTransient: Boolean
    get() = this == ProblemKind.Network || this == ProblemKind.Limit || this == ProblemKind.Other

internal class EngineOptions(
    /** 转写、翻译各用哪家（默认都是硅基流动国内站）。没填 key 时是 null：只有官方逐字稿的日文。 */
    val asr: Provider?,
    val mt: Provider?,
    /** 回听的那一档；直播时是打开字幕那一刻的节目，换档以后按 [liveProgramAt]。 */
    val program: ProgramEntry,
    val stationName: String,
    /** 播放器正在播的真实播出时刻；还不知道时为 null。 */
    val position: () -> Instant?,
    val loadModel: suspend () -> Yamnet,
    val fetchSongs: suspend (ProgramEntry) -> List<OnAirSong>,
    /** 直播时：某一刻（毫秒）在播的节目，还不知道时为 null。 */
    val liveProgramAt: (Long) -> ProgramEntry? = { null },
    /** radiko 官方的逐字稿；没有时为 null。直播没有。 */
    val fetchTranscript: suspend (ProgramEntry) -> List<TranscriptChunk>? = { null },
    /** 「只看日文」时先不翻译。 */
    val wantsChinese: Boolean = true,
)

/**
 * 字幕引擎（回听见 spec 第 0、4、6 节，直播见第 5 节），和 Web 端 engine/subtitleEngine.ts 是同一套流程。
 *
 * 一轮循环处理播放位置往后的一个窗口（第一窗 24 s，之后 60 s）：
 *   拉分片 → 解码成 16 kHz → 找停顿切 8–15 s 的段 → 音乐识别（唱歌、纯音乐跳过）
 *   → 说话的段：回听先用 radiko 官方的逐字稿（Transcript.kt，时间准、不花钱），稿子里没有的才换成 m4a 并发送转写 → 按顺序：非日语丢弃、硬切处去重、分句、按字数估时间 → 进翻译队列（约 40 s 一批）。
 * 唱歌、放音乐的段顺手算出每个音什么时候响（Onsets.kt），播放页上的「五音谱」照它画。没填 key 时也能开：官方逐字稿显示日文，不翻译。
 * 只提前处理到播放位置往后 1.5–5 分钟；暂停、App 看不见时停下，回来再补。拖动到没处理过的地方，从新位置开一段新的。
 *
 * 直播（[source] 是 [LiveSource]）：播放器晚 30 秒播，新分片一到、攒够一段就处理，每段单独翻译；换节目就换一份术语表。
 *
 * 所有状态只在 [scope] 的单线程调度器上改；解码和音乐识别放到后台线程；结果用 [snapshot] 交给界面。
 * 字幕只在内存里，停掉就没了，不存盘（用户 12-22 定的）。
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal class SubtitleEngine(
    private val options: EngineOptions,
    private val api: SubtitleApi,
    private val source: AudioSource,
    private val usage: SubtitleUsageRepository,
    private val diag: SubtitleDiagnostics,
) {
    /** 连着处理过的一段。[lastText] 是最后几段说话的转写，硬切处去重用。 */
    private class Run(val start: Double) {
        var end = start
        var forcedEnd = false
        var fresh = true
        var lastText = ""
    }

    /** 切出来还没收尾的一段（时间都是毫秒）。 */
    private class Work(val plan: PlannedChunk, val music: Boolean, val sendStart: Double, val sendEnd: Double, speechStart: Double, speechEnd: Double, val origin: Double) {
        var speechStart = speechStart
            private set
        var speechEnd = speechEnd
            private set
        val ownStart = origin + plan.ownStart * 1000
        val ownEnd = origin + plan.ownEnd * 1000

        /** 开头被剪过就没有和上一段重叠的那截了，不用去重。 */
        var overlapsPrevious = plan.forcedStart && sendStart == origin + plan.start * 1000
            private set
        var text = ""

        /** 用官方逐字稿，不送转写。 */
        var scripted = false

        /** 没人说话，也不是音乐：什么都不出。 */
        var quiet = false
        var rejected = false
        var failure: ApiError? = null

        /** 切成两半重发、只回来一半时，没回来的那一截。 */
        private var lost: Pair<Double, Double>? = null

        /** 切成两半重发的结果，没回来的是 null。只回来一半时，句子只分到回来的那一截里；都没回来就当服务不收。 */
        fun keep(head: String?, tail: String?, middle: Double) {
            text = head.orEmpty() + tail.orEmpty()
            when {
                head == null && tail == null -> rejected = true
                head == null -> {
                    lost = ownStart to middle
                    speechStart = middle
                    overlapsPrevious = false
                }
                tail == null -> {
                    lost = middle to ownEnd
                    speechEnd = middle
                }
            }
        }

        fun spans(kind: ChunkKind): List<ChunkSpan> {
            fun span(from: Double, to: Double, of: ChunkKind) =
                ChunkSpan(from.toLong(), to.toLong(), max(from, speechStart).toLong(), min(to, speechEnd).toLong(), of)
            val (from, to) = lost ?: return listOf(span(ownStart, ownEnd, kind))
            val kept = if (from == ownStart) span(to, ownEnd, kind) else span(ownStart, from, kind)
            return listOf(kept, span(from, to, ChunkKind.Failed))
        }
    }

    /** 一档节目和它的术语表。回听只有一个；直播换档就换。[songsAt] 是上次取 ON AIR 曲的时间。 */
    private class Scene(val program: ProgramEntry, val glossary: Glossary, val start: Long, val end: Long, var songsAt: Long)

    private val live = source as? LiveSource
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default.limitedParallelism(1))
    private val clock = TimeSource.Monotonic.markNow()
    private val wake = Channel<Unit>(Channel.CONFLATED)

    private val _snapshot = MutableStateFlow(SubtitleSnapshot())
    val snapshot: StateFlow<SubtitleSnapshot> = _snapshot.asStateFlow()

    private var scenes = listOf(sceneOf(options.program))
    private val listening = ListenTracker()
    private val runs = mutableListOf<Run>()
    private var cues = listOf<Cue>()
    private var chunks = listOf<ChunkSpan>()
    private var spans = listOf<MusicSpan>()
    private var onsets = listOf<Onset>()

    /** 官方逐字稿；没有、还没取到时是 null。 */
    private var script: CleanScript? = null

    /** 逐字稿重新断好的一行行。 */
    private var scriptText = listOf<ScriptLine>()
    private var scriptLoading: Job? = null

    /** 已经放进字幕的那几行（[scriptText] 里第几行）。 */
    private val scriptUsed = mutableSetOf<Int>()

    /** 分过类的窗口，按时间排好，[YamnetWindow.t] 是绝对时刻（秒）：看前面是不是一直在放歌、哪里没人说话。 */
    private var heard = listOf<YamnetWindow>()
    private var wantsChinese = options.wantsChinese
    private var status: EngineStatus = EngineStatus.Starting
    private var translateProblem: SubtitleProblem? = null
    private var model: Yamnet? = null
    private var active = true
    private var nextCueId = 1

    /** 正在进行的翻译请求数（最多 2，见 [pumpTranslation]）。 */
    private var inflight = 0
    private var windowBusy = false
    private var errorStreak = 0

    /** 出了重试也没用的错，不再处理（改了设置会重新建引擎）。 */
    private var halted = false

    /** 直播：播放器接上以后，晚多少记过一次了；离得太近也只记一次。 */
    private var liveNoted = false
    private var tooCloseNoted = false

    /** 连着被转写服务拒绝了几段。 */
    private var rejectedInRow = 0
    private var translateFailures = 0
    private var translateRetryAt = 0L

    private fun now(): Long = clock.elapsedNow().inWholeMilliseconds

    fun start() {
        scope.launch {
            diag.event("start", "${options.program.stationId} ${if (live != null) "直播 " else ""}${options.program.startAt}「${options.program.title}」")
            launch { addSongs(scenes.first()) }
            if (live == null) scriptLoading = launch { loadScript() }
            loadModel()
            loop()
        }
    }

    private suspend fun loadScript() {
        val started = now()
        try {
            val found = options.fetchTranscript(options.program)?.let(::cleanScript)
            script = found
            scriptText = withContext(Dispatchers.Default) { segmentScript(found?.chunks.orEmpty()) }
            val stuck = if (found == null || found.stuck.isEmpty()) "" else "，卡住 ${found.stuck.size} 处"
            diag.event("script", if (found == null) "没有官方逐字稿，全部送转写" else "官方逐字稿 ${found.chunks.size} 小段$stuck，${now() - started} ms")
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            diag.event("script", "取官方逐字稿失败：${error.message}")
        }
        wake.trySend(Unit)
    }

    fun stop() = scope.cancel()

    /** 正在播放、而且 App 看得见时才干活；否则停下，恢复时接着补。 */
    fun setActive(playing: Boolean, visible: Boolean) {
        scope.launch {
            val next = playing && visible
            if (next != active) diag.event("player", if (next) "继续" else if (!playing) "暂停" else "App 在后台或窗口收起")
            active = next
            wake.trySend(Unit)
        }
    }

    /** 「只看日文」时不翻译，不花钱；切回来再从现在这一句翻起。 */
    fun setWantsChinese(on: Boolean) {
        scope.launch {
            if (wantsChinese == on) return@launch
            wantsChinese = on
            diag.event(SubtitleDiagnostics.TRANSLATE, if (on) "显示中文，开始翻译" else "只看日文，不翻译")
            pumpTranslation()
        }
    }

    /** 翻译出了问题时，用户点了「重试」：不等间隔，马上再试；被拒绝过的也重来。 */
    fun retryTranslation() {
        scope.launch {
            val position = position() ?: 0
            cues = cues.map { if (it.zhState == ZhState.Failed && it.zh == null && it.end >= position - 5_000) it.copy(zhState = ZhState.Pending, zhTries = 0) else it }
            translateRetryAt = 0
            pumpTranslation()
        }
    }

    /** 引擎外面的事（比如屏幕常亮）也记进诊断报告的事件里。 */
    fun note(kind: String, text: String) {
        scope.launch { diag.event(kind, text) }
    }

    suspend fun report(): String = withContext(scope.coroutineContext) { diag.report(scenes.last().glossary) }

    suspend fun summary(): List<String> = withContext(scope.coroutineContext) { diag.summary() }

    // ───────────── 主循环 ─────────────

    private fun publish() {
        _snapshot.value = SubtitleSnapshot(
            status = status,
            translateProblem = translateProblem,
            cues = cues,
            chunks = chunks,
            covered = runs.map { it.start.toLong() until it.end.toLong() },
            spans = spans.map { span ->
                // 音乐从处理范围的最开头就在响，说明是从歌的中间开始听的。
                MusicSpan(span.start, span.end, cutStart = runs.any { span.start >= it.start - 1_000 && span.start <= it.start + CUT_START_MS })
            },
            onsets = onsets,
            translating = options.mt != null,
        )
    }

    private fun setStatus(next: EngineStatus) {
        if (next == status) return
        status = next
        publish()
    }

    private suspend fun idle(ms: Long) {
        withTimeoutOrNull(ms) { wake.receive() }
    }

    private suspend fun loadModel() {
        val started = now()
        try {
            model = options.loadModel()
            diag.modelLoadMs = now() - started
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            // 没有音乐识别也能用，只是歌也会送去转写。
            diag.modelError = error.message ?: error::class.simpleName
        }
    }

    private fun sceneOf(program: ProgramEntry): Scene {
        val glossary = Glossary.fromProgram(program)
        if (live == null) return Scene(program, glossary, Long.MIN_VALUE, Long.MAX_VALUE, now())
        // 节目表还没到、用台名顶着的那一份没有起止时间：哪一刻都不算它的，每次都再问。
        val start = parseTokyoCompactTimestamp(program.startAt)?.toEpochMilliseconds() ?: Long.MIN_VALUE
        val end = parseTokyoCompactTimestamp(program.endAt)?.toEpochMilliseconds() ?: Long.MIN_VALUE
        return Scene(program, glossary, start, end, now())
    }

    /** 这一刻属于哪一档。直播走到没见过的时间就问一次节目表；还问不到时先用最近的一档，下次再问。 */
    private fun sceneAt(ms: Long): Scene {
        scenes.firstOrNull { ms >= it.start && ms < it.end }?.let { return it }
        val program = options.liveProgramAt(ms) ?: return scenes.last()
        val scene = sceneOf(program)
        scenes = (scenes.filter { it.end > ms - LIVE_KEEP_MS } + scene).sortedBy { it.start }
        diag.event("program", "${program.startAt}「${program.title}」")
        scope.launch { addSongs(scene) }
        return scene
    }

    private suspend fun addSongs(scene: Scene) {
        scene.songsAt = now()
        val glossary = scene.glossary
        val songs = options.fetchSongs(scene.program)
        var added = 0
        songs.take(30).forEach { song ->
            if (song.artist.isNotBlank() && glossary.add(GlossaryEntry(song.artist, TermKind.Artist))) added++
            if (song.title.isNotBlank() && glossary.add(GlossaryEntry(song.title, TermKind.Song))) added++
        }
        if (live == null || added > 0) diag.event("glossary", "出演者 ${glossary.entries.count { it.kind == TermKind.Performer }} 个，ON AIR 曲 +$added")
    }

    /** 播放位置（毫秒）；离这档节目太远（播放器刚换会话时可能给出奇怪的值）就当还不知道。 */
    private fun position(): Long? = options.position()?.toEpochMilliseconds()?.takeIf {
        if (live != null) abs(Clock.System.now().toEpochMilliseconds() - it) < POSITION_MARGIN_MS
        else it in source.programStart - POSITION_MARGIN_MS..source.programEnd + POSITION_MARGIN_MS
    }

    private fun runFor(position: Long): Run =
        runs.firstOrNull { position >= it.start - 1500 && position <= it.end + 3000 }
            // 拖到了没处理过的地方：从这里开一段新的（第一窗短一些，字幕出得快）。
            ?: Run(position.toDouble()).also { run ->
                runs += run
                runs.sortBy { it.start }
                diag.startJump(position)
                diag.event("run", "从 ${clock(position)} 开始处理")
            }

    private suspend fun loop() {
        // 没填 key 时字幕全靠官方逐字稿，等它有了结果再开始。
        if (options.asr == null) {
            scriptLoading?.join()
            if (script == null) {
                halted = true
                setStatus(EngineStatus.Failed(SubtitleProblem(ProblemKind.NoKey, "没有官方逐字稿")))
                return
            }
        }
        while (!halted) {
            if (!active) {
                listening.pause()
                if (status !is EngineStatus.Failed) setStatus(EngineStatus.Paused)
                idle(5_000)
                continue
            }
            val position = position()
            if (position == null) {
                liveNoted = false
                tooCloseNoted = false
                // 播放器还在接流：先把直播的列表取来，出声以后马上就能处理。
                if (live != null) attempt { live.newest() }
                idle(500)
                continue
            }
            if (live != null) {
                attempt { stepLive(live, position) }
                continue
            }
            val listened = listening.observe(position, now())
            listening.reset?.let { reset ->
                val stopped = if (reset.stoppedMs > 0) "，之前停了约 ${reset.stoppedMs / 1000} s" else ""
                diag.event("lead", "换位置（比预期${if (reset.deltaMs >= 0) "往后" else "往前"} ${abs(reset.deltaMs) / 1000} s$stopped），提前量重新算")
            }
            val run = runFor(position)
            val done = run.end >= source.programEnd - 300
            val lead = leadFor(listened)
            diag.lead = lead to done
            val ahead = run.end - position
            if (done || ahead > lead) {
                setStatus(if (done) EngineStatus.Done else EngineStatus.Ahead((ahead / 10_000).roundToInt() * 10))
                pumpTranslation()
                idle(if (done) 2_000 else 1_000)
                continue
            }
            if (status !is EngineStatus.Failed) setStatus(EngineStatus.Working)
            attempt { processWindow(run) }
        }
    }

    /** 做一步，出错时按种类处理：能重试的隔一会儿再来，重试也没用的（key、余额、模型名填错）停下来。 */
    private suspend fun attempt(step: suspend () -> Unit) {
        try {
            step()
            errorStreak = 0
            if (status is EngineStatus.Failed) setStatus(EngineStatus.Working)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            errorStreak++
            val problem = problemOf(error)
            diag.event("error", problem.detail)
            if (!problem.kind.isTransient) {
                setStatus(EngineStatus.Failed(problem))
                halted = true
                return
            }
            // 第一次多半是抖了一下，提前量还够，不吓人；连着两次再提示。
            if (errorStreak >= 2) setStatus(EngineStatus.Failed(problem))
            // 直播没有多少提前量，重试要快一些，最多隔 8 秒。
            idle(if (live != null) min(8_000L, 1_000L * errorStreak) else min(30_000L, 2_000L * errorStreak))
        }
    }

    /** 直播的一步：有够切一段的新音频就处理，没有就等下一个分片。 */
    private suspend fun stepLive(live: LiveSource, position: Long) {
        val newest = live.newest()
        if (newest == null) {
            idle(live.pollInMs)
            return
        }
        val behind = (newest - position).toLong()
        if (!liveNoted) {
            liveNoted = true
            val lag = Clock.System.now().toEpochMilliseconds() - newest.toLong()
            diag.event("live", "播放器接上：落后最新音频 ${(behind / 1000.0).fixed(1)} s（这个台最新的音频比真实时间晚 ${(lag / 1000.0).fixed(0)} s）")
        }
        if (behind < LIVE_TOO_CLOSE_MS && !tooCloseNoted) {
            tooCloseNoted = true
            diag.event("live", "播放位置只落后 ${(behind / 1000.0).fixed(1)} s，字幕会来不及")
        }
        dropOld(position)
        val scene = sceneAt(position)
        if (now() - scene.songsAt > LIVE_SONGS_MS) {
            scene.songsAt = now()
            scope.launch { addSongs(scene) }
        }
        val run = runFor(position)
        diag.live = behind to (run.end - position).toLong()
        if (newest - run.end > LIVE_MIN_AUDIO_MS) {
            if (run.end <= position && status !is EngineStatus.Failed) setStatus(EngineStatus.Working)
            processWindow(run)
            return
        }
        setStatus(EngineStatus.Live)
        pumpTranslation()
        idle(live.pollInMs)
    }

    /** 直播一开就是几个小时，过去的字幕只留 [LIVE_KEEP_MS]。 */
    private fun dropOld(position: Long) {
        val oldest = position - LIVE_KEEP_MS
        if ((chunks.firstOrNull()?.end ?: Long.MAX_VALUE) >= oldest) return
        cues = cues.filter { it.end >= oldest }
        chunks = chunks.filter { it.end >= oldest }
        runs.removeAll { it.end < oldest }
        spans = spans.filter { it.end >= oldest }
        onsets = onsets.filter { it.at >= oldest }
        heard = heard.filter { it.t * 1000 >= oldest }
    }

    /** 隔得很近的几段音乐当成同一首。 */
    private fun joinMusic(ranges: List<MusicSpan>): List<MusicSpan> {
        val joined = mutableListOf<MusicSpan>()
        ranges.filter { it.end > it.start }.sortedBy { it.start }.forEach { range ->
            val last = joined.lastOrNull()
            if (last != null && range.start - last.end < MUSIC_JOIN_MS) joined[joined.lastIndex] = MusicSpan(last.start, max(last.end, range.end))
            else joined += range
        }
        return joined
    }

    /** 记下几段音乐，并算出里面的音。[pcm] 从 [origin] 开始。不等它算完，字幕照常往下走。 */
    private fun addMusic(ranges: List<MusicSpan>, pcm: FloatArray, origin: Double) {
        // 先并成一整段一整段再算：一首歌里各段的强弱才是同一把尺子。
        val joined = joinMusic(ranges)
        if (joined.isEmpty()) return
        spans = joinMusic(spans + joined)
        publish()
        scope.launch {
            for (range in joined) {
                val found = withContext(Dispatchers.Default) { detectOnsets(pcm, (range.start - origin) / 1000, (range.end - origin) / 1000, origin) }
                onsets = (onsets.filter { it.at < range.start || it.at >= range.end } + found).sortedBy { it.at }
                publish()
            }
        }
    }

    private suspend fun processWindow(run: Run) {
        windowBusy = true
        try {
            // 直播一次只处理十几秒，太短，算不准「比平时安静多少」：往前多看一截。
            val fetchStart = run.end - if (live != null) LIVE_CONTEXT_MS else if (run.forcedEnd) 1500 else 0
            suspend fun waitForAudio() = idle(live?.pollInMs ?: 5_000)
            val next = runs.firstOrNull { it !== run && it.start > run.end }
            val limit = min(next?.start ?: Double.POSITIVE_INFINITY, source.programEnd.toDouble())
            val windowEnd = min(run.end + if (run.fresh) FIRST_WINDOW_MS else WINDOW_MS, limit)

            val range = source.fetchRange(fetchStart, windowEnd)
            if (range == null) {
                // 正在播的节目追到直播点附近了，等一会儿再拉。
                waitForAudio()
                return
            }
            val origin = range.frames.first().t
            val reachedLimit = windowEnd >= limit - 50 && range.endMs >= windowEnd - 200
            val pcm = decode(range)
            val duration = min(pcm.size / PCM_RATE.toDouble(), (range.endMs - origin) / 1000)

            val pauses = withContext(Dispatchers.Default) { findPauses(frameLoudness(pcm)) }
            var planned = planPauseChunks(duration, pauses, firstStart = max(0.0, (run.end - origin) / 1000), firstForced = run.forcedEnd)
            if (!reachedLimit) {
                if (planned.size <= 1) {
                    // 窗口太短切不出段（追到直播点）：等更多音频。
                    waitForAudio()
                    return
                }
                // 最后一段的结尾是窗口边界，不是停顿，留给下一窗。
                planned = planned.dropLast(1)
            }

            remember(classify(pcm, duration, from = if (live != null) planned.first().start else 0.0), origin)
            val works = screenMusic(planned, origin)
            // 歌的段，加上被两头剪掉的那几截。
            addMusic(
                works.flatMap { work ->
                    if (work.music) listOf(musicSpan(work.ownStart, work.ownEnd))
                    else listOf(musicSpan(work.ownStart, work.speechStart), musicSpan(work.speechEnd, work.ownEnd)).filter { it.end - it.start > 1_500 }
                },
                pcm,
                origin,
            )
            chooseScripted(works)
            transcribe(works.filterNot { it.music || it.scripted || it.quiet }, range)

            // 有一段没转成（断网、限流、服务出错）：从那一段起整个退回去，过一会从那里重来，不留空档。
            // 它后面已经转好的也不要了（最多多转几十秒，约 1 分钱），免得和重来的重复。
            val failedAt = works.indexOfFirst { it.failure != null }
            val finished = if (failedAt >= 0) works.take(failedAt) else works
            addMusic(finish(run, finished), pcm, origin)

            val last = finished.lastOrNull()
            if (last != null) {
                run.end = last.ownEnd
                run.forcedEnd = last.plan.forcedEnd
            } else if (failedAt < 0) {
                // 离下一段或节目结尾只剩不到 0.3 s，切不出段（只有到了边界才会这样）：当作处理到了边界。
                run.end = max(run.end, windowEnd)
                run.forcedEnd = false
            }
            if (last != null || failedAt < 0) run.fresh = false
            if (reachedLimit && next != null && run.end >= next.start - 50) {
                // 追上了后面一段已经处理过的范围：合并成一段。
                run.end = max(run.end, next.end)
                run.forcedEnd = next.forcedEnd
                run.lastText = next.lastText
                runs -= next
            }
            publish()
            pumpTranslation()
            if (failedAt >= 0) throw works[failedAt].failure!!
        } finally {
            windowBusy = false
        }
    }

    private suspend fun decode(range: RangeAudio): FloatArray {
        val started = now()
        val pcm = withContext(Dispatchers.Default) { resampleTo16k(decodeAac(range.config, range.frames)) }
        diag.decodes += pcm.size / PCM_RATE.toDouble() to now() - started
        return pcm
    }

    /** 从 [from] 秒往后分类（直播往前多看的那一截已经分过了）。 */
    private suspend fun classify(pcm: FloatArray, duration: Double, from: Double): List<YamnetWindow>? {
        val yamnet = model ?: return null
        val started = now()
        return try {
            val windows = if (from <= 0) yamnet.classify(pcm) else {
                yamnet.classify(pcm.copyOfRange((from * PCM_RATE).toInt().coerceAtMost(pcm.size), pcm.size))
                    .map { YamnetWindow(it.t + from, it.speech, it.music) }
            }
            diag.classify += duration - from to now() - started
            windows
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            diag.event("yamnet", "分类失败：${error.message}")
            null
        }
    }

    /** 这一窗分好类的窗口接到 [heard] 上；重叠的那截以新的为准。 */
    private fun remember(windows: List<YamnetWindow>?, origin: Double) {
        if (windows.isNullOrEmpty()) return
        val fresh = windows.map { YamnetWindow(it.t + origin / 1000, it.speech, it.music) }
        val from = fresh.first().t - 0.01
        val to = fresh.last().t + 0.01
        heard = (heard.filter { it.t < from || it.t > to } + fresh).sortedBy { it.t }
    }

    /** 每段是不是音乐；说话的段两头要不要剪（DJ 压着前奏说完、歌就开始了的段，只送说话那一截）。 */
    private fun screenMusic(planned: List<PlannedChunk>, origin: Double): List<Work> = planned.map { plan ->
        fun at(sec: Double) = origin + sec * 1000
        val zero = origin / 1000
        val windows = heard.filter { it.t > zero + plan.ownStart - SONG_WINDOWS * 2 && it.t < zero + plan.ownEnd }.takeIf { it.isNotEmpty() }
        val kept = when {
            windows == null -> plan.ownStart to plan.ownEnd
            isMusic(windows, zero + plan.ownStart, zero + plan.ownEnd) -> null
            else -> trimMusicEdges(windows, zero + plan.ownStart, zero + plan.ownEnd)?.let { (from, to) -> from - zero to to - zero }
        }
        if (kept == null) {
            diag.musicSkipped++
            return@map Work(plan, music = true, at(plan.start), at(plan.end), at(plan.ownStart), at(plan.ownEnd), origin)
        }
        if (windows == null) diag.unscreened++
        diag.trimmedSec += (plan.ownEnd - plan.ownStart) - (kept.second - kept.first)
        Work(
            plan = plan,
            music = false,
            sendStart = at(if (kept.first > plan.ownStart) kept.first else plan.start),
            sendEnd = at(if (kept.second < plan.ownEnd) kept.second else plan.end),
            speechStart = at(kept.first),
            speechEnd = at(kept.second),
            origin = origin,
        ).also { work ->
            if (windows != null && isQuiet(windows, zero + kept.first, zero + kept.second)) {
                work.quiet = true
                diag.quietSkipped++
            }
        }
    }

    private fun musicSpan(start: Double, end: Double) = MusicSpan(start.toLong(), end.toLong())

    /** 官方逐字稿写到的段不送转写。能转写时最多等它几秒；等不到这一窗先转写，下一窗再看。 */
    private suspend fun chooseScripted(works: List<Work>) {
        if (options.asr == null) scriptLoading?.join() else withTimeoutOrNull(SCRIPT_WAIT_MS) { scriptLoading?.join() }
        val script = script ?: return
        for (work in works) {
            if (work.music || work.quiet) continue
            val missed = script.stuck.any { (from, to) -> min(to, work.speechEnd) - max(from, work.speechStart) > STUCK_WORTH_MS }
            work.scripted = options.asr == null || (!missed && scriptCoverage(script.chunks, work.speechStart, work.speechEnd) >= SCRIPT_MIN_COVERAGE)
        }
    }

    private suspend fun transcribe(works: List<Work>, range: RangeAudio) {
        mapLimit(works, ASR_CONCURRENCY) { work ->
            try {
                listen(work, range)
                rejectedInRow = 0
            } catch (error: ApiError) {
                diag.asrErrors += error.message.orEmpty()
                val refused = problemOf(error).kind == ProblemKind.Rejected
                if (refused) rejectedInRow++
                // 服务不收这一段：单独一段就跳过；模型不存在（404）或者连着几段都不收，是设置不对。
                if (refused && error.status != 404 && rejectedInRow < MAX_REJECTED) work.rejected = true else work.failure = error
            }
        }
    }

    /**
     * 转写一段。Qwen3-ASR 碰到某些声音会卡住：一直重复到输出上限才回应，要 20–30 秒，结果还缺一大截
     * （12-23 安卓真机碰到，电脑上用同一段音频重现）。同一段切成两半再发多半 1 秒多就回来，字也全，
     * 所以 [SPLIT_AFTER_MS] 还没回应就把两半也发出去，谁先回来用谁。
     * 马上要听到的（直播，或者回听时离播放位置近）等不起，到 [GIVE_UP_MS] 还没回来的就不要了；离得远就慢慢等。
     * 自定义的服务快慢说不准，不这样做。
     */
    private suspend fun listen(work: Work, range: RangeAudio): Unit = coroutineScope {
        suspend fun ask(from: Double, to: Double): Result<String> = try {
            Result.success(request(range, from, to))
        } catch (error: ApiError) {
            Result.failure(error)
        }
        val whole = async { ask(work.sendStart, work.sendEnd) }
        val prompt = if (options.asr?.custom == true) whole.await() else withTimeoutOrNull(SPLIT_AFTER_MS) { whole.await() }
        if (prompt != null) {
            work.text = prompt.getOrThrow()
            return@coroutineScope
        }

        val started = now()
        val middle = (work.sendStart + work.sendEnd) / 2
        val halves = listOf(async { ask(work.sendStart, middle) }, async { ask(middle, work.sendEnd) })
        // 两半都成了才算数；有一半出错就是 null，等整段的。
        val joined = async { halves.awaitAll().takeIf { parts -> parts.all { it.isSuccess } }?.joinToString("") { it.getOrThrow() } }
        suspend fun firstAnswer(): Result<String> {
            val first = select<Result<String>?> {
                whole.onAwait { it }
                joined.onAwait { text -> text?.let { Result.success(it) } }
            }
            // 两半没成就等整段；整段报错（断网之类）不用再等两半，照常退回去重试。
            return first ?: whole.await()
        }
        val urgent = live != null || work.sendStart - (position() ?: 0) < URGENT_MS
        val answer = if (!urgent) firstAnswer() else withTimeoutOrNull(GIVE_UP_MS - SPLIT_AFTER_MS) { firstAnswer() }
        if (answer != null) {
            work.text = answer.getOrThrow()
        } else {
            val (head, tail) = halves.map { half -> if (half.isCompleted) half.await().getOrNull() else null }
            work.keep(head, tail, middle)
        }
        val outcome = when {
            answer == null -> "有一截没等到，不要了"
            joined.isCompleted -> "两半先回来"
            else -> "整段先回来"
        }
        diag.event("asr", "${clock(work.sendStart.toLong())} 那段 ${(SPLIT_AFTER_MS / 1000.0).fixed(1)} 秒没有回应，切成两半重发：又过了 ${now() - started} ms，$outcome")
        coroutineContext.cancelChildren()
    }

    private suspend fun request(range: RangeAudio, from: Double, to: Double): String {
        val asr = checkNotNull(options.asr) { "没有转写服务" }
        val m4a = muxM4a(range.config, range.frames.filter { it.t >= from - 1 && it.t < to })
        val seconds = (to - from) / 1000
        val result = try {
            api.transcribe(asr, m4a)
        } catch (error: CancellationException) {
            // 不等了，但服务那边多半照样算钱。
            usage.recordAsr(asr.custom, seconds)
            throw error
        }
        diag.asrDone += SubtitleDiagnostics.Asr(result.ms, m4a.size, seconds)
        usage.recordAsr(asr.custom, seconds)
        return squashRepeats(result.text)
    }

    /** 按顺序收尾：非日语丢弃、硬切处去重、分句、估时间。返回转写以后才知道是歌的几段。 */
    private fun finish(run: Run, works: List<Work>): List<MusicSpan> {
        val spans = mutableListOf<ChunkSpan>()
        val songs = mutableListOf<MusicSpan>()
        val scripted = if (works.any { it.scripted }) scriptLinesFor(works) else emptyMap()
        for (work in works) {
            if (work.music || work.rejected) {
                spans += work.spans(if (work.music) ChunkKind.Music else ChunkKind.Failed)
                run.lastText = ""
                continue
            }
            if (work.quiet) {
                spans += work.spans(ChunkKind.Speech)
                run.lastText = ""
                continue
            }
            val lines = if (work.scripted) scripted[work].orEmpty() else null
            var text = lines?.joinToString("") { it.text } ?: work.text
            if (isNonJapanese(text)) {
                spans += work.spans(ChunkKind.Music)
                songs += musicSpan(work.ownStart, work.ownEnd)
                diag.nonJapanese++
                run.lastText = ""
                continue
            }
            spans += work.spans(ChunkKind.Speech)
            if (lines != null) {
                run.lastText = ""
                val kept = lines.filterNot { HALLUCINATIONS.containsMatchIn(it.text) }
                diag.scriptViews++
                diag.scriptSec += (work.speechEnd - work.speechStart) / 1000
                if (kept.isNotEmpty()) diag.speech++
                pushCues(kept)
                continue
            }
            if (work.overlapsPrevious && run.lastText.isNotEmpty()) {
                val repeated = seamMatchLen(run.lastText.takeLast(80), text)
                if (repeated > 0) text = text.substring(cutNormalized(text, repeated))
            }
            val sentences = splitSentences(text).filterNot { HALLUCINATIONS.containsMatchIn(it) }
            if (sentences.isEmpty()) continue
            diag.speech++
            run.lastText = (run.lastText + text).takeLast(160)
            addCues(work, sentences)
        }
        chunks = (chunks + spans).sortedBy { it.start }
        return songs
    }

    /**
     * 逐字稿的哪几行归哪一段。先按声音对一遍时间（见 [fitToVoice]），再看每行的中点落在哪段的说话里；每行只用一次。
     * 对时间时用到后面的声音，上一窗还没听到，所以同一行在两窗里算出来的位置会差一点：上一窗没收的，这一窗开头补上。
     */
    private fun scriptLinesFor(works: List<Work>): Map<Work, List<ScriptLine>> {
        val from = works.first().ownStart
        val to = works.last().ownEnd
        val chunks = script?.chunks.orEmpty()
        val near = scriptText.indices.filter { scriptText[it].end > from - SCRIPT_REACH_MS && scriptText[it].start < to + SCRIPT_REACH_MS && it !in scriptUsed }
        val gaps = musicGaps(heard.filter { it.t * 1000 > from - 2 * SCRIPT_REACH_MS && it.t * 1000 < to + SCRIPT_REACH_MS }).map { (a, b) -> a * 1000 to b * 1000 }
        val fitted = fitToVoice(near.map { scriptText[it] }, chunks, gaps)
        val result = LinkedHashMap<Work, MutableList<ScriptLine>>()
        near.forEachIndexed { i, index ->
            val line = fitted[i]
            val middle = (line.start + line.end) / 2
            val work = works.firstOrNull { it.scripted && middle >= it.speechStart && middle < it.speechEnd }
                ?: works.first().takeIf { it.scripted && middle < it.speechStart && middle > it.speechStart - LATE_LINE_MS && scriptText[index].end > from }
                ?: return@forEachIndexed
            scriptUsed += index
            result.getOrPut(work) { mutableListOf() } += if (line.start < work.speechStart && middle < work.speechStart) ScriptLine(work.speechStart, max(work.speechStart + 500, line.end), line.text) else line
        }
        return result
    }

    /** 一段的句子按字数比例分到这段说话的时间范围里（Qwen3-ASR 没有时间戳；两头剪过的段只分到剩下的那一截）。 */
    private fun addCues(work: Work, sentences: List<String>) {
        val weights = sentences.map { max(1, norm(it).length) }
        val total = weights.sum()
        val span = work.speechEnd - work.speechStart
        var from = work.speechStart
        pushCues(
            sentences.mapIndexed { i, sentence ->
                val to = if (i == sentences.lastIndex) work.speechEnd else from + span * weights[i] / total
                ScriptLine(from, to, sentence).also { from = to }
            },
        )
    }

    /** 时间已经定好的几句，加进字幕。 */
    private fun pushCues(lines: List<ScriptLine>) {
        val added = lines.mapNotNull { line ->
            val ja = sceneAt(line.start.toLong()).glossary.applyCorrections(cleanFillers(line.text))
            if (ja.isEmpty()) return@mapNotNull null
            Cue(
                id = nextCueId++,
                start = line.start.toLong(),
                end = line.end.toLong(),
                jaRaw = line.text,
                ja = ja,
                zhState = if (options.mt == null) ZhState.Off else ZhState.Pending,
            )
        }
        if (added.isEmpty()) return
        cues = (cues + added).sortedBy { it.start }
        added.forEach { diag.noteCue(chinese = false, it.start) }
    }

    // ───────────── 翻译 ─────────────

    /**
     * 翻译队列，两条通道：平时一次一批（约 40 s，不急时攒够再发）；正在翻一批不急的时候，
     * 播放位置附近又出现没翻的句子（刚拖动过、或者刚开字幕），另开一个请求先翻它们，不排队。
     */
    private fun pumpTranslation() {
        if (options.mt == null || !wantsChinese || now() < translateRetryAt) return
        while (inflight < 2) {
            val position = position() ?: 0
            val pending = cues.filter { it.zhState == ZhState.Pending && it.end >= position - 5_000 }
            val first = pending.firstOrNull() ?: return
            val urgent = first.start - position < URGENT_MS
            if (inflight > 0 && !urgent) return
            val moreComing = windowBusy || status == EngineStatus.Working
            if (!urgent && pending.last().end - first.start < BATCH_MS && moreComing) return
            val scene = sceneAt(first.start)
            val batch = pending.take(24).takeWhile { it.start - first.start < BATCH_MS && sceneAt(it.start) === scene }
            // 先标成「翻译中」，下一轮不会重复取到。
            updateCues(batch.map { it.id }) { it.copy(zhState = ZhState.Streaming) }
            inflight++
            scope.launch {
                try {
                    translate(batch, scene)
                } finally {
                    inflight--
                }
                pumpTranslation()
            }
        }
    }

    private fun updateCues(ids: List<Int>, change: (Cue) -> Cue) {
        cues = cues.map { if (it.id in ids) change(it) else it }
    }

    private suspend fun translate(batch: List<Cue>, scene: Scene) {
        val mt = options.mt ?: return
        val ids = batch.map { it.id }
        val lines = batch.map { it.jaRaw }
        // 上一档节目的话对这一档没有帮助。
        val context = cues.filter { it.start >= scene.start && it.end <= batch.first().start + 1 && it.zhState == ZhState.Done && it.zh != null }
            .takeLast(6)
            .map { ContextLine(it.jaRaw, it.zh.orEmpty()) }
        val prompt = buildPrompt(options.stationName, scene.program.title, scene.glossary, context, lines)
        val chars = lines.sumOf { it.length }
        diag.event(SubtitleDiagnostics.TRANSLATE, "发出 ${batch.size} 行（$chars 字），第一句离播放位置 ${((batch.first().start - (position() ?: batch.first().start)) / 1000.0).fixed(0)} s")

        var shown = emptyMap<Int, String>()
        fun apply(content: String, complete: Boolean) {
            val parsed = parseTranslations(content, batch.size, complete)
            if (parsed == shown) return
            parsed.keys.filter { it !in shown }.forEach { diag.noteCue(chinese = true, batch[it - 1].start) }
            shown = parsed
            updateCues(ids) { cue -> parsed[ids.indexOf(cue.id) + 1]?.let { cue.copy(zh = it) } ?: cue }
            publish()
        }
        try {
            val result = api.chat(mt, prompt, min(2000, 400 + 2 * chars)) { apply(it, complete = false) }
            usage.recordChat(mt.custom, result.usage)
            translateFailures = 0
            translateProblem = null
            apply(result.content, complete = true)
            updateCues(ids) { it.copy(zhState = if (it.zh != null) ZhState.Done else ZhState.Failed) }
            diag.event(SubtitleDiagnostics.TRANSLATE, "完成：首字 ${result.firstTextMs ?: -1} ms，全部 ${result.totalMs} ms")
            diag.translations += SubtitleDiagnostics.Translation(batch.size, result.firstTextMs, result.totalMs, result.usage)
            learnTerms(scene.glossary, result.content, lines)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            val problem = problemOf(error)
            diag.translateErrors += problem.detail
            val retry = problem.kind.isTransient
            updateCues(ids) { cue ->
                when {
                    cue.zh != null -> cue.copy(zhState = ZhState.Done)
                    retry || cue.zhTries < 1 -> cue.copy(zhTries = cue.zhTries + 1, zhState = ZhState.Pending)
                    else -> cue.copy(zhTries = cue.zhTries + 1, zhState = ZhState.Failed)
                }
            }
            // 越失败隔得越久再试（1.5 s → 最多 30 s）；转写照常往前走，先显示日文。
            translateFailures++
            translateRetryAt = now() + min(30_000.0, 1_500 * 2.0.pow(translateFailures - 1)).toLong()
            if (!retry || translateFailures >= 2) translateProblem = problem
        }
        publish()
    }

    private fun learnTerms(glossary: Glossary, content: String, lines: List<String>) {
        val notes = absorbGlossaryNotes(content, glossary, lines.joinToString("\n"))
        fun log(what: String, items: List<String>) {
            if (items.isNotEmpty()) diag.glossaryNotes += "$what ${items.joinToString("、")}"
        }
        log("新增", notes.added)
        log("更正", notes.corrected)
        log("更正没改日文（只统一译法）", notes.ignoredCorrections)
        log("满 $MAX_NEW_TERMS 个，没收", notes.full)
        if (notes.corrected.isNotEmpty()) {
            cues = cues.map { if (sceneAt(it.start).glossary === glossary) it.copy(ja = glossary.applyCorrections(cleanFillers(it.jaRaw))) else it }
        }
    }

    private companion object {
        const val FIRST_WINDOW_MS = 24_000
        const val WINDOW_MS = 60_000
        const val BATCH_MS = 40_000
        const val ASR_CONCURRENCY = 3

        /** 连着这么多段被转写服务拒绝（4xx），就当是设置不对，停下来提示。 */
        const val MAX_REJECTED = 3
        const val POSITION_MARGIN_MS = 10 * 60_000L

        /** 一段说话里官方逐字稿写到的不到这么多，就当稿子缺了，照旧送转写。 */
        const val SCRIPT_MIN_COVERAGE = 0.4

        /** 能转写时，官方逐字稿最多等这么久。 */
        const val SCRIPT_WAIT_MS = 4_000L

        /** 官方稿卡住的地方在一段说话里超过这么久，这一段改送转写。 */
        const val STUCK_WORTH_MS = 1_500.0

        /** 对时间时往前往后各多看这么远的逐字稿和声音。 */
        const val SCRIPT_REACH_MS = 60_000.0

        /** 上一窗没收、这一窗算出来又早了一点的行，差这么多以内补在开头。 */
        const val LATE_LINE_MS = 6_000.0

        /** 两段音乐隔得这么近就当是同一首。 */
        const val MUSIC_JOIN_MS = 2_500L

        /** 音乐在处理范围开头的这么久以内就响了，算是从歌的中间开始听的。 */
        const val CUT_START_MS = 4_000

        /** 转写一般不到 1 秒。超过这么久还没回应，就当是卡住了，切成两半重发。断网时第三次重试在第 3 秒，要比它晚，免得白切。 */
        const val SPLIT_AFTER_MS = 3_500L

        /** 离播放位置不到这么远的算急的。 */
        const val URGENT_MS = 30_000

        /** 急的一段从发出去算起最多等这么久。 */
        const val GIVE_UP_MS = 8_000L

        /** 直播：没处理的音频超过这么多才动手切。停顿在 8–15 秒之间找，要看到 15 秒才知道哪个最好；硬切时后面还要重叠 1.5 秒。 */
        const val LIVE_MIN_AUDIO_MS = 16_500
        const val LIVE_CONTEXT_MS = 20_000

        /** 播放器离最新的分片比这还近，字幕就赶不上了。 */
        const val LIVE_TOO_CLOSE_MS = 18_000
        const val LIVE_KEEP_MS = 10 * 60_000L

        /** 直播时隔这么久重新取一次 ON AIR 曲，更新术语表。 */
        const val LIVE_SONGS_MS = 3 * 60_000L
    }
}

/** 播出时刻 HH:mm:ss（东京时间），诊断里用。 */
internal fun clock(epochMillis: Long): String =
    tokyoCompactTimestamp(Instant.fromEpochMilliseconds(epochMillis)).let { "${it.substring(8, 10)}:${it.substring(10, 12)}:${it.substring(12, 14)}" }
