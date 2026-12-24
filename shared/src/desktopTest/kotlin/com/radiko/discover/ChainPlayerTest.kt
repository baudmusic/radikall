package com.radiko.discover

import com.radiko.player.PlaybackQueue
import com.radiko.player.PlayerControlRequest
import com.radiko.program.parseTokyoCompactTimestamp
import com.radiko.station.ProgramEntry
import com.radiko.ui.viewmodel.PlaybackMode
import com.radiko.ui.viewmodel.PlayerState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.Clock
import kotlinx.datetime.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class ChainPlayerTest {
    private fun at(stamp: String) = parseTokyoCompactTimestamp(stamp)!!

    /** 从 [from] 分钟到 [to] 分钟的一段。 */
    private fun talk(id: String, hour: String, vararg parts: Pair<Double, Double>): TopicTalk {
        val start = at("20261223${hour}0000").toEpochMilliseconds()
        return TopicTalk(
            id, "S$id", "番組$id", "", null, "20261223${hour}0000", "20261223${hour}5500", true,
            parts.map { TopicPart(start + (it.first * 60_000).toLong(), start + (it.second * 60_000).toLong()) }, null,
        )
    }

    private val a = talk("a", "08", 10.0 to 12.0)
    private val b = talk("b", "10", 5.0 to 6.0, 20.0 to 22.0)
    private val c = talk("c", "12", 53.0 to 55.0)
    private val topic = Topic("t", "話題", "", listOf(a, b, c), emptyList())

    private class Rig(scope: TestScope, broken: Set<String> = emptySet()) {
        val state = MutableStateFlow(PlayerState())
        val ended = MutableSharedFlow<ProgramEntry>(extraBufferCapacity = 4)
        val failed = MutableSharedFlow<ProgramEntry>(extraBufferCapacity = 4)
        val requests = MutableSharedFlow<PlayerControlRequest>(extraBufferCapacity = 4)
        val plays = mutableListOf<String>()
        val events = mutableListOf<ChainEvent>()
        val others = mutableListOf<String>()
        var stops = 0
        var toggles = 0
        var queue: PlaybackQueue? = null
        var online = true
        val chains = ChainPlayer(
            playerState = state,
            ended = ended,
            failed = failed,
            requests = requests,
            play = { program, offset ->
                plays += "${program.stationId}+${offset.inWholeSeconds}"
                val start = parseTokyoCompactTimestamp(program.startAt)!!
                state.value = state.value.copy(mode = PlaybackMode.Timefree(program, start + offset), isPlaying = false, isLoading = true)
                if (program.stationId in broken) failed.tryEmit(program)
            },
            stop = { stops++; state.value = state.value.copy(isPlaying = false, isLoading = false) },
            toggle = { toggles++ },
            prepare = {},
            queue = { queue = it },
            online = { online },
            known = { it != "Sx" },
            clock = object : Clock { override fun now(): Instant = parseTokyoCompactTimestamp("20261224120000")!! },
        )

        init {
            chains.start(scope.backgroundScope)
            scope.backgroundScope.launch { chains.events.collect { events += it } }
            scope.backgroundScope.launch { chains.otherEnds.collect { others += it.title } }
            scope.runCurrent()
        }

        fun hear(offset: Duration) {
            val mode = state.value.mode as PlaybackMode.Timefree
            state.value = state.value.copy(mode = mode.copy(position = mode.startAt + offset), isPlaying = true, isLoading = false)
        }

        val where: String? get() = chains.chain.value?.let { "${it.talk.id}${it.part}" }
    }

    private fun test(run: suspend TestScope.() -> Unit) = runTest(UnconfinedTestDispatcher()) { run() }

    @Test
    fun goesFromPartToPartAndStopsAtTheEnd() = test {
        val rig = Rig(this)
        rig.chains.play(topic, "20261223", "JP13")
        assertEquals(listOf("Sa+600"), rig.plays)
        rig.hear(11.minutes)
        assertEquals("a0", rig.where)
        // 离结尾一秒：到准确的那一刻才换。
        rig.hear(11.minutes + 59.seconds)
        advanceTimeBy(900)
        assertEquals("a0", rig.where)
        advanceTimeBy(200)
        assertEquals("b0", rig.where)
        // 同一档的第二段。
        rig.hear(6.minutes + 1.seconds)
        assertEquals("b1", rig.where)
        rig.hear(22.minutes + 1.seconds)
        assertEquals(listOf("Sa+600", "Sb+300", "Sb+1200", "Sc+3180"), rig.plays)
        // 最后一段正好到节目结尾：由「播完了」接手。
        rig.hear(54.minutes)
        rig.ended.emit((rig.state.value.mode as PlaybackMode.Timefree).program)
        assertNull(rig.where)
        assertNull(rig.queue)
        assertEquals(listOf(ChainEvent.Finished), rig.events)
        assertEquals(emptyList(), rig.others)
    }

    @Test
    fun leavesWhenTheListenerGoesElsewhere() = test {
        val rig = Rig(this)
        rig.chains.play(topic, "20261223", "JP13")
        rig.hear(30.minutes)
        assertNotNull(rig.where)
        rig.hear(30.minutes + 1.seconds)
        assertNull(rig.where)
        assertEquals(0, rig.stops)
        // 播完的归稍后听管。
        rig.ended.emit((rig.state.value.mode as PlaybackMode.Timefree).program)
        assertEquals(listOf("番組a"), rig.others)

        rig.chains.play(topic, "20261223", "JP13", b)
        assertEquals("b0", rig.where)
        // 在字幕上点到了同一档的另一段。
        rig.hear(21.minutes)
        assertEquals("b1", rig.where)
        // 改听直播。
        rig.state.value = PlayerState(isPlaying = true)
        assertNull(rig.where)
    }

    @Test
    fun skipsWhatWillNotPlayTwoTimesAtMost() = test {
        val rig = Rig(this, broken = setOf("Sa"))
        rig.chains.play(topic, "20261223", "JP13")
        assertEquals("b0", rig.where)
        assertEquals(listOf(ChainEvent.Skipped), rig.events)
        // 一直转圈也算放不了。
        advanceTimeBy(26_000)
        assertEquals("c0", rig.where)
        advanceTimeBy(60_000)
        assertEquals("c0", rig.where)

        val offline = Rig(this, broken = setOf("Sa")).apply { online = false }
        offline.chains.play(topic, "20261223", "JP13")
        assertEquals("a0", offline.where)
    }

    @Test
    fun theWholeTopicIsOneTimeline() = test {
        val rig = Rig(this)
        rig.chains.play(topic, "20261223", "JP13")
        assertEquals(7.minutes, rig.queue?.duration)
        rig.hear(11.minutes)
        assertEquals(1.minutes, rig.queue?.offsetOf?.invoke(at("20261223081100")))
        // 剩一分钟时前进两分钟：跨到下一档的第二段。
        rig.chains.skip(130.seconds)
        assertEquals("b1", rig.where)
        assertEquals("Sb+1210", rig.plays.last())
        rig.requests.emit(PlayerControlRequest.QueueStep(1))
        assertEquals("c0", rig.where)
        assertEquals(false, rig.queue?.hasNext)
        rig.requests.emit(PlayerControlRequest.QueueSeek(30.seconds))
        assertEquals("Sa+630", rig.plays.last())
        // 正在听的话题再按一次是暂停、接着放。
        rig.chains.play(topic, "20261223", "JP13")
        assertEquals(1, rig.toggles)
        rig.chains.skip(30.minutes)
        assertNull(rig.where)
        assertEquals(1, rig.stops)
    }
}
