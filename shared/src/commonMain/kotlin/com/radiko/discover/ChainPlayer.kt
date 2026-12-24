package com.radiko.discover

import com.radiko.player.PlaybackQueue
import com.radiko.player.PlayerControlRequest
import com.radiko.program.parseTokyoCompactTimestamp
import com.radiko.station.ProgramEntry
import com.radiko.station.StationRegistry
import com.radiko.ui.viewmodel.PlaybackMode
import com.radiko.ui.viewmodel.PlayerState
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.datetime.Clock
import kotlinx.datetime.Instant

/** 正在连着听哪个话题的哪一档。 */
data class ChainNow(val topicId: String, val talkId: String, val playing: Boolean)

enum class ChainEvent {
    /** 这个话题听完了。 */
    Finished,

    /** 有一档放不了，跳过去了。 */
    Skipped,
}

/**
 * 连着听一个话题：一段放到结尾就接下一段，自动换台；都放完了就停。
 * 自己拖到别处、改放别的、点「留在这一档」（[stay]）就不再接着换，正在放的照常放下去。
 * 放不了的那一档跳过去，连着两档都放不了才停在错误上。
 * Web 端在 App.tsx 的 playChainAt / advanceChain / seekChain，是同一套规则。
 */
class ChainPlayer(
    private val playerState: StateFlow<PlayerState>,
    /** 回听播到了节目结尾。 */
    private val ended: Flow<ProgramEntry>,
    /** 这一档放不了：一开始就没放成，或者断了很多次都接不上。 */
    private val failed: Flow<ProgramEntry>,
    /** 通知栏、锁屏上的上一档、下一档、进度条。 */
    private val requests: Flow<PlayerControlRequest>,
    private val play: (ProgramEntry, Duration) -> Unit,
    private val stop: () -> Unit,
    private val toggle: () -> Unit,
    /** 下一档的地区和地址先准备好，换过去时少等一次网络。 */
    private val prepare: (ProgramEntry) -> Unit,
    /** 告诉系统控件整个话题多长、放到哪里了；null 是不再连着听。 */
    private val queue: (PlaybackQueue?) -> Unit,
    /** 有没有网：没网时跳到下一档也没用。 */
    private val online: () -> Boolean = { true },
    private val known: (stationId: String) -> Boolean = { StationRegistry.getStation(it) != null },
    private val clock: Clock = Clock.System,
) {
    private val _chain = MutableStateFlow<Chain?>(null)
    val chain: StateFlow<Chain?> = _chain.asStateFlow()

    private val _events = MutableSharedFlow<ChainEvent>(extraBufferCapacity = 2)
    val events: SharedFlow<ChainEvent> = _events.asSharedFlow()

    private val _otherEnds = MutableSharedFlow<ProgramEntry>(extraBufferCapacity = 1)

    /** 播完的节目里不归连着听管的：稍后听接着看要不要放下一档。 */
    val otherEnds: SharedFlow<ProgramEntry> = _otherEnds.asSharedFlow()

    private var scope: CoroutineScope? = null
    private var failures = 0
    private var stuck: Job? = null

    /** 连着两次报的位置都不在这个话题里，才算用户自己去了别处。 */
    private var awayAt: Instant? = null

    fun start(scope: CoroutineScope) {
        this.scope = scope
        scope.launch { ended.collect { program -> if (_chain.value?.talk?.plays(program) == true) advance() else _otherEnds.emit(program) } }
        scope.launch { failed.collect { program -> if (_chain.value?.talk?.plays(program) == true) skipBroken() } }
        scope.launch {
            requests.collect { request ->
                when (request) {
                    is PlayerControlRequest.QueueSeek -> seekTo(request.offset.inWholeMilliseconds)
                    is PlayerControlRequest.QueueStep -> _chain.value?.let { jump(it.index + request.by) }
                    else -> Unit
                }
            }
        }
        scope.launch { playerState.collectLatest(::watch) }
    }

    /** 能连着听的那几档。 */
    fun playable(topic: Topic): List<TopicTalk> = playableTalks(topic, clock.now(), known)

    /** 开始连着听，从 [from] 那一档起；没说从哪档、正在听的就是这个话题时，是暂停、接着放。 */
    fun play(topic: Topic, dayKey: String, areaId: String, from: TopicTalk? = null) {
        if (from == null && _chain.value?.topic?.id == topic.id) {
            toggle()
            return
        }
        val items = playable(topic)
        val index = if (from == null) 0 else items.indexOfFirst { it.id == from.id }
        if (index !in items.indices) return
        failures = 0
        playAt(Chain(topic, dayKey, areaId, items, index, 0))
    }

    /** 去第几档。 */
    fun jump(index: Int) {
        val current = _chain.value ?: return
        if (index in current.items.indices && index != current.index) playAt(current.copy(index = index, part = 0))
    }

    /** 后退、前进几秒，能跨节目。连着点时从刚才要去的地方接着算。 */
    fun skip(by: Duration) {
        val current = _chain.value ?: return
        val position = position() ?: return
        seekTo(chainTimeline(current, position).position + by.inWholeMilliseconds)
    }

    /** 去整个话题的第几毫秒：可能还在这一档，也可能是前面、后面的某一档。过了最后一档的结尾就是听完了。 */
    fun seekTo(offset: Long) {
        val current = _chain.value ?: return
        val point = chainPoint(current, offset)
        if (point == null) finish() else playAt(current.copy(index = point.index, part = point.part), point.at)
    }

    /** 留在这一档，不再接着换。 */
    fun stay() = set(null)

    private fun position(): Long? = (playerState.value.mode as? PlaybackMode.Timefree)?.position?.toEpochMilliseconds()

    private fun set(next: Chain?) {
        _chain.value = next
        awayAt = null
        if (next == null) stuck?.cancel()
        queue(
            next?.let {
                PlaybackQueue(
                    duration = chainTimeline(it, it.span.start).duration.milliseconds,
                    hasPrevious = it.index > 0,
                    hasNext = it.hasNext,
                    offsetOf = { at -> chainTimeline(it, at.toEpochMilliseconds()).position.milliseconds },
                )
            },
        )
    }

    private fun playAt(next: Chain, at: Long = next.span.start) {
        val program = next.talk.toProgram()
        val start = parseTokyoCompactTimestamp(program.startAt) ?: return
        set(next)
        play(program, Instant.fromEpochMilliseconds(at) - start)
        // 当场就放不了、已经跳到下一档了。
        if (_chain.value !== next) return
        // 过了回听期这类：播放那边没有理它。
        if (!next.talk.plays((playerState.value.mode as? PlaybackMode.Timefree)?.program)) {
            skipBroken()
            return
        }
        stuck?.cancel()
        stuck = scope?.launch {
            delay(STUCK_MS)
            if (_chain.value === next && playerState.value.isLoading) skipBroken()
        }
    }

    /** 这一段放完了：同一档还有一段就接那一段，没有就换下一档；都放完了就停。 */
    private fun advance() {
        val current = _chain.value ?: return
        when {
            current.part < current.talk.parts.lastIndex -> playAt(current.copy(part = current.part + 1))
            current.hasNext -> playAt(current.copy(index = current.index + 1, part = 0))
            else -> finish()
        }
    }

    private fun finish() {
        set(null)
        if (playerState.value.run { isPlaying || isLoading }) stop()
        _events.tryEmit(ChainEvent.Finished)
    }

    private fun skipBroken() {
        val current = _chain.value ?: return
        if (!current.hasNext || failures >= MAX_FAILURES || !online()) return
        failures += 1
        _events.tryEmit(ChainEvent.Skipped)
        playAt(current.copy(index = current.index + 1, part = 0))
    }

    /** 播放状态变了（放着时大约每秒一次）：看看播到哪儿了。快到结尾时等到准确的那一刻换下一段。 */
    private suspend fun watch(state: PlayerState) {
        val current = _chain.value ?: return
        val mode = state.mode as? PlaybackMode.Timefree
        if (mode == null || !current.talk.plays(mode.program)) {
            // 改放别的了。
            set(null)
            return
        }
        if (!state.isPlaying || state.isLoading) return
        stuck?.cancel()
        failures = 0
        when (val step = chainStep(current, mode.position.toEpochMilliseconds())) {
            ChainStep.Away -> {
                if (awayAt != null && awayAt != mode.position) set(null) else awayAt = mode.position
                return
            }
            is ChainStep.Part -> set(current.copy(part = step.part))
            ChainStep.Next -> advance()
            is ChainStep.Playing -> {
                awayAt = null
                if (current.hasNext) prepare(current.items[current.index + 1].toProgram())
                if (step.left > EXACT_MS) return
                delay(step.left)
                if (_chain.value === current) advance()
            }
        }
    }

    private companion object {
        /** 离结尾这么近时，不等下一次报位置，定好时间换。 */
        const val EXACT_MS = 1_600L

        /** 一直转圈这么久还没出声，当作放不了。 */
        const val STUCK_MS = 25_000L
        const val MAX_FAILURES = 2
    }
}
