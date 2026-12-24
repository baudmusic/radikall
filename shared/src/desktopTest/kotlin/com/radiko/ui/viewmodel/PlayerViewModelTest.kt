package com.radiko.ui.viewmodel

import com.radiko.auth.AuthSession
import com.radiko.device.DeviceSpoofing
import com.radiko.platform.ConnectionType
import com.radiko.player.PlayerControlRequest
import com.radiko.player.RadioPlayer
import com.radiko.player.StreamPlaybackRequest
import com.radiko.program.parseTokyoCompactTimestamp
import com.radiko.settings.AppSettings
import com.radiko.station.ProgramEntry
import com.radiko.station.Station
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.Clock
import kotlinx.datetime.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class PlayerViewModelTest {
    // 东京时间 2026-11-22 23:20:00，正在播 23:00–23:45 那档。
    private val startOfTest = Instant.parse("2026-11-22T14:20:00Z")

    private val past = program("20261122220000", "20261122223000", "井上芳雄 by MYSELF")
    private val onAir = program("20261122230000", "20261122234500", "VIVANT 悪役会議室")
    private val notReplayable = program("20261122210000", "20261122220000", "スポーツ中継", timefreeAvailable = false)
    private val upcoming = program("20261123000000", "20261123010000", "深夜番組")
    private val expired = program("20261114220000", "20261114223000", "8 日前")

    private val pastStart = instant(past.startAt)
    private val pastEnd = instant(past.endAt)

    private class FakeRadioPlayer : RadioPlayer {
        val playing = MutableStateFlow(false)
        override val isPlaying = playing
        val failures = MutableSharedFlow<Unit>(extraBufferCapacity = 8)
        override val playbackFailures = failures
        val ended = MutableSharedFlow<Unit>(extraBufferCapacity = 8)
        override val playbackEnded = ended
        val dateTime = MutableStateFlow<Instant?>(null)
        override val playbackDateTime = dateTime
        val controls = MutableSharedFlow<PlayerControlRequest>(extraBufferCapacity = 8)
        override val controlRequests = controls

        val requests = mutableListOf<StreamPlaybackRequest>()
        /** 停下来的次数：暂停（系统控件留着）和彻底停止都算。 */
        var stopCount = 0

        /** 系统的媒体控件还在不在，停在哪里。 */
        var controlsShown = false
        var pausedAt: Instant? = null

        override suspend fun play(request: StreamPlaybackRequest) {
            requests += request
            controlsShown = true
            pausedAt = null
            playing.value = false
            dateTime.value = null
        }

        override fun updateMetadata(station: Station, program: ProgramEntry?) = Unit

        override fun pause(position: Instant?) {
            val shown = controlsShown
            stop()
            controlsShown = shown
            pausedAt = position
        }

        override fun stop() {
            stopCount++
            controlsShown = false
            playing.value = false
            dateTime.value = null
        }

        /** 新会话开始出声：位置从会话起点开始。 */
        fun startSounding(at: Instant? = requests.last().timefree?.seekAt) {
            playing.value = true
            dateTime.value = at
        }

        fun advance(by: Duration) {
            dateTime.update { it?.plus(by) }
        }
    }

    private class FakeSessions : PlaybackSessionSource {
        var currentProgram: ProgramEntry? = null
        var currentProgramCalls = 0
        val invalidated = mutableListOf<String>()

        override suspend fun authSession(station: Station, preferredAreaId: String) = AuthSession(
            token = "token",
            areaId = preferredAreaId,
            deviceInfo = DeviceSpoofing.generate(),
            requestedAt = Instant.DISTANT_PAST,
        )

        override fun invalidateSession(areaId: String) {
            invalidated += areaId
        }

        override suspend fun liveStreamUrl(stationId: String, windowSeconds: Int) =
            if (windowSeconds == 15) "live://$stationId" else "live://$stationId?l=$windowSeconds"

        override suspend fun timefreeStreamUrl(stationId: String, ft: String, to: String, seek: String) =
            "tf://$stationId?ft=$ft&to=$to&seek=$seek"

        override suspend fun currentProgram(station: Station, areaId: String?): ProgramEntry? {
            currentProgramCalls++
            return currentProgram
        }
    }

    private class FakeSettings(initial: AppSettings) : PlayerSettingsStore {
        override val state = MutableStateFlow(initial)
        override fun rememberLastStation(stationId: String) = state.update { it.copy(lastStationId = stationId) }
        override fun rememberLastArea(areaId: String) = state.update { it.copy(lastAreaId = areaId) }
        override fun disableMobileDataConfirmation() = state.update { it.copy(confirmMobileDataPlayback = false) }
    }

    private class Harness(
        val scope: TestScope,
        val vm: PlayerViewModel,
        val player: FakeRadioPlayer,
        val sessions: FakeSessions,
        val now: () -> Instant,
        val settings: FakeSettings,
    ) {
        val state get() = vm.state.value
        val timefree get() = assertIs<PlaybackMode.Timefree>(state.mode)
        fun runCurrent() = scope.runCurrent()
        fun advance(by: Duration) {
            scope.advanceTimeBy(by)
            scope.runCurrent()
        }
    }

    /** 湘南ビーチFM 只在特供版里：用 -Pradikall.special=true 跑测试时才检查。 */
    @Test
    fun stationsOutsideRadikoPlayDirectlyWithoutRadikoTokens() = vmTest {
        if (!com.radiko.SpecialEdition.ENABLED) return@vmTest
        val station = com.radiko.station.shonanBeachFm
        sessions.currentProgram = onAir.copy(stationId = station.id, timefreeAvailable = false)
        vm.playStation(station.id)
        runCurrent()
        val live = player.requests.single()
        assertEquals(station.liveUrl, live.streamUrl)
        assertTrue(live.headers.isEmpty())
        assertEquals("JP14", state.playbackAreaId)
        assertEquals(onAir.title, state.currentProgram?.title)
        vm.seekBy((-15).seconds)
        runCurrent()
        assertIs<PlaybackMode.Live>(state.mode)
        player.failures.tryEmit(Unit)
        runCurrent()
        advance(3.seconds)
        assertTrue(sessions.invalidated.isEmpty())
        assertEquals(2, player.requests.size)
        vm.playStation("TBS")
        runCurrent()
        assertEquals("token", player.requests.last().headers["X-Radiko-AuthToken"])
    }

    private fun vmTest(
        connection: ConnectionType = ConnectionType.WIFI,
        settings: AppSettings = AppSettings(),
        block: Harness.() -> Unit,
    ) = runTest {
        val clock = object : Clock {
            override fun now() = startOfTest + testScheduler.currentTime.milliseconds
        }
        val player = FakeRadioPlayer()
        val sessions = FakeSessions().apply { currentProgram = onAir }
        val fakeSettings = FakeSettings(settings)
        val vm = PlayerViewModel(
            sessions = sessions,
            radioPlayer = player,
            settings = fakeSettings,
            clock = clock,
            connectionType = { connection },
            dispatcher = StandardTestDispatcher(testScheduler),
        )
        try {
            Harness(this, vm, player, sessions, clock::now, fakeSettings).apply {
                runCurrent()
                block()
            }
        } finally {
            vm.dispose()
        }
    }

    @Test
    fun scheduleEntryStopsLiveAndWaitsAtProgramStart() = vmTest {
        vm.playStation("TBS")
        runCurrent()
        assertEquals("live://TBS", player.requests.single().streamUrl)
        assertEquals(PlaybackMode.Live, state.mode)

        vm.playTimefree(past)
        runCurrent()

        assertEquals(PlaybackMode.Timefree(past, pastStart), state.mode)
        assertEquals(past, state.currentProgram)
        assertEquals("TBS", state.currentStation?.id)
        assertFalse(state.isPlaying)
        assertFalse(state.isLoading)
        assertEquals(1, player.stopCount, "正在放的直播要停掉")
        assertEquals(1, player.requests.size, "不自动播放")

        vm.togglePlayback()
        runCurrent()

        val request = player.requests.last()
        assertEquals(pastStart, request.timefree?.seekAt)
        assertEquals(past, request.timefree?.program)
        assertEquals("tf://TBS?ft=20261122220000&to=20261122223000&seek=20261122220000", request.streamUrl)
        assertTrue(state.mode is PlaybackMode.Timefree)
    }

    @Test
    fun songPlayButtonStartsAtOffsetAndPlays() = vmTest {
        vm.playTimefree(past, offset = 12.minutes + 30.seconds, autoPlay = true)
        runCurrent()

        val request = player.requests.single()
        assertEquals(pastStart + 12.minutes + 30.seconds, request.timefree?.seekAt)
        assertTrue(request.streamUrl.endsWith("seek=20261122221230"))
        assertEquals(pastStart + 12.minutes + 30.seconds, timefree.position)
        assertTrue(state.isLoading, "会话交给播放器以后还在缓冲，接着转圈")

        player.startSounding()
        runCurrent()
        assertFalse(state.isLoading)
        assertTrue(state.isPlaying)
    }

    @Test
    fun selectionAndSpinnerAppearBeforeTheSessionIsReady() = vmTest {
        vm.playStation("TBS")
        // 还没跑任何协程（认证、取流都没开始），界面已经是新台、在转圈。
        assertEquals("TBS", state.currentStation?.id)
        assertTrue(state.isLoading)
        runCurrent()
        assertTrue(state.isLoading, "播放器还没出声")
        player.startSounding()
        runCurrent()
        assertFalse(state.isLoading)

        vm.playStation("LFR")
        assertEquals("LFR", state.currentStation?.id)
        assertNull(state.currentProgram, "上一个台的节目不能留在新台上")
        assertTrue(state.isLoading)
    }

    @Test
    fun ignoresProgramsThatCannotBeReplayed() = vmTest {
        for (program in listOf(notReplayable, upcoming, expired)) {
            vm.playTimefree(program, autoPlay = true)
            vm.playTimefree(program)
        }
        runCurrent()

        assertEquals(PlaybackMode.Live, state.mode)
        assertNull(state.currentStation)
        assertTrue(player.requests.isEmpty())
        assertEquals(0, player.stopCount)
    }

    @Test
    fun positionFollowsPlayerAndPauseResumesFromIt() = vmTest {
        vm.playTimefree(past, autoPlay = true)
        runCurrent()
        player.startSounding()
        player.advance(30.seconds)
        runCurrent()
        assertEquals(pastStart + 30.seconds, timefree.position)
        assertTrue(state.isPlaying)

        // 位置刚走到 31 秒还没被收进状态，暂停时也要记下最新的。
        player.advance(1.seconds)
        vm.togglePlayback()
        runCurrent()

        assertEquals(pastStart + 31.seconds, timefree.position)
        assertFalse(state.isPlaying)
        assertEquals(1, player.stopCount)

        // 暂停期间位置不动，时间过去多久都一样。
        advance(10.minutes)
        assertEquals(pastStart + 31.seconds, timefree.position)

        vm.togglePlayback()
        runCurrent()
        assertEquals(pastStart + 31.seconds, player.requests.last().timefree?.seekAt)
        assertEquals(2, player.requests.size)
    }

    @Test
    fun seekRebuildsSessionAndIgnoresTheOldSessionsPosition() = vmTest {
        vm.playTimefree(past, autoPlay = true)
        runCurrent()
        player.startSounding()
        player.advance(30.seconds)
        runCurrent()

        vm.seekTo(pastStart + 20.minutes)
        assertEquals(pastStart + 20.minutes, timefree.position, "松手马上显示目标位置")
        // 新会话交给播放器之前，旧会话又报了一次位置。
        player.advance(1.seconds)
        runCurrent()

        assertEquals(pastStart + 20.minutes, timefree.position)
        assertEquals(pastStart + 20.minutes, player.requests.last().timefree?.seekAt)
        assertEquals(2, player.requests.size)

        // radiko 从包含 seek 的那个分片开头开始放，位置按播放器报的校正。
        player.startSounding(pastStart + 20.minutes - 2.seconds)
        runCurrent()
        assertEquals(pastStart + 20.minutes - 2.seconds, timefree.position)
    }

    @Test
    fun seekToEndStopsAtEnd() = vmTest {
        vm.playTimefree(past, autoPlay = true)
        runCurrent()
        player.startSounding()

        vm.seekTo(pastEnd + 5.minutes)
        runCurrent()

        assertEquals(pastEnd, timefree.position)
        assertTrue(timefree.isAtEnd)
        assertFalse(state.isPlaying)
        assertEquals(1, player.requests.size)
        assertEquals(1, player.stopCount)

        // 播完再按播放：从头开始。
        vm.togglePlayback()
        runCurrent()
        assertEquals(pastStart, player.requests.last().timefree?.seekAt)
    }

    @Test
    fun seekByIsRelativeAndKeepsPausedState() = vmTest {
        vm.playTimefree(past, offset = 30.seconds)
        runCurrent()

        vm.seekBy((-15).seconds)
        assertEquals(pastStart + 15.seconds, timefree.position)
        vm.seekBy(30.seconds)
        assertEquals(pastStart + 45.seconds, timefree.position)
        vm.seekBy((-1).hours)
        assertEquals(pastStart, timefree.position, "不能退到节目开头之前")
        runCurrent()
        assertTrue(player.requests.isEmpty(), "暂停中只挪位置、不出声")

        vm.togglePlayback()
        runCurrent()
        player.startSounding()
        player.advance(10.seconds)
        runCurrent()

        vm.seekBy(30.seconds)
        runCurrent()
        assertEquals(pastStart + 40.seconds, player.requests.last().timefree?.seekAt)
        assertEquals(2, player.requests.size)
    }

    @Test
    fun liveDragBackChasesOnAirProgramAndRightEdgeReturnsToLive() = vmTest {
        vm.playStation("TBS")
        runCurrent()
        assertEquals(onAir, state.currentProgram)

        vm.seekTo(now() - 10.minutes)
        runCurrent()
        assertEquals(PlaybackMode.Timefree(onAir, now() - 10.minutes), state.mode)
        assertEquals(now() - 10.minutes, player.requests.last().timefree?.seekAt)

        vm.seekTo(now() - 5.seconds)
        runCurrent()
        assertEquals(PlaybackMode.Live, state.mode)
        assertEquals("live://TBS", player.requests.last().streamUrl)
        assertEquals(3, player.requests.size)
    }

    @Test
    fun skipBackFromLiveSwitchesToTimefreeAndForwardIsIgnored() = vmTest {
        vm.playStation("TBS")
        runCurrent()
        player.startSounding(now() - 25.seconds)
        runCurrent()

        vm.seekBy(30.seconds)
        runCurrent()
        assertEquals(PlaybackMode.Live, state.mode)
        assertEquals(1, player.requests.size)

        vm.seekBy((-15).seconds)
        runCurrent()
        // 回听最多追到现在之前 LIVE_EDGE_MARGIN，再往回 15 秒。
        val expected = now() - PlayerViewModel.LIVE_EDGE_MARGIN - 15.seconds
        assertEquals(PlaybackMode.Timefree(onAir, expected), state.mode)
        assertEquals(expected, player.requests.last().timefree?.seekAt)

        // 追着听时往前跳过了直播点，就回到直播。
        vm.seekBy(30.seconds)
        runCurrent()
        assertEquals(PlaybackMode.Live, state.mode)
        assertEquals("live://TBS", player.requests.last().streamUrl)
    }

    @Test
    fun returnToLiveFromPausedTimefree() = vmTest {
        vm.playTimefree(past, offset = 5.minutes)
        runCurrent()

        vm.returnToLive()
        runCurrent()

        assertEquals(PlaybackMode.Live, state.mode)
        assertEquals("live://TBS", player.requests.single().streamUrl)
        assertEquals(onAir, state.currentProgram)
    }

    @Test
    fun failureDuringTimefreeRebuildsFromLastPosition() = vmTest {
        vm.playTimefree(past, autoPlay = true)
        runCurrent()
        player.startSounding()
        player.advance(10.minutes)
        runCurrent()

        player.failures.tryEmit(Unit)
        runCurrent()
        assertTrue(state.isLoading)
        assertEquals(1, player.requests.size)

        advance(PlayerViewModel.RECOVERY_DELAYS_MS[0].milliseconds)

        val request = player.requests.last()
        assertEquals(2, player.requests.size)
        assertEquals(pastStart + 10.minutes, request.timefree?.seekAt, "不能跳回直播")
        assertEquals(past, (state.mode as PlaybackMode.Timefree).program)
        assertEquals(listOf("JP13"), sessions.invalidated)
    }

    @Test
    fun failureDuringLiveStillReconnectsLive() = vmTest {
        vm.playStation("TBS")
        runCurrent()
        player.startSounding(now() - 20.seconds)

        player.failures.tryEmit(Unit)
        runCurrent()
        advance(PlayerViewModel.RECOVERY_DELAYS_MS[0].milliseconds)

        assertEquals(2, player.requests.size)
        assertEquals("live://TBS", player.requests.last().streamUrl)
        assertEquals(PlaybackMode.Live, state.mode)
    }

    @Test
    fun repeatedFailuresGiveUpButKeepPosition() = vmTest {
        vm.playTimefree(past, offset = 3.minutes, autoPlay = true)
        runCurrent()
        for (delayMs in PlayerViewModel.RECOVERY_DELAYS_MS) {
            player.failures.tryEmit(Unit)
            runCurrent()
            advance(delayMs.milliseconds)
        }
        assertEquals(1 + PlayerViewModel.RECOVERY_DELAYS_MS.size, player.requests.size)

        player.failures.tryEmit(Unit)
        runCurrent()

        assertNotNull(state.error)
        assertFalse(state.isLoading)
        assertEquals(pastStart + 3.minutes, timefree.position)
        vm.togglePlayback()
        runCurrent()
        assertEquals(pastStart + 3.minutes, player.requests.last().timefree?.seekAt)
    }

    @Test
    fun endedNearProgramEndStopsAtEnd() = vmTest {
        vm.playTimefree(past, offset = 29.minutes, autoPlay = true)
        runCurrent()
        player.startSounding()
        player.advance(57.seconds)
        runCurrent()

        player.ended.tryEmit(Unit)
        runCurrent()

        assertEquals(pastEnd, timefree.position)
        assertFalse(state.isPlaying)
        assertFalse(state.isLoading)
        assertEquals(1, player.stopCount)
        advance(1.minutes)
        assertEquals(1, player.requests.size, "播完不重连，也不回直播")
        assertTrue(state.mode is PlaybackMode.Timefree)
    }

    @Test
    fun endedFarFromProgramEndIsTreatedAsFailure() = vmTest {
        vm.playTimefree(past, autoPlay = true)
        runCurrent()
        player.startSounding()
        player.advance(10.minutes)
        runCurrent()

        player.ended.tryEmit(Unit)
        runCurrent()
        advance(PlayerViewModel.RECOVERY_DELAYS_MS[0].milliseconds)

        assertEquals(2, player.requests.size)
        assertEquals(pastStart + 10.minutes, player.requests.last().timefree?.seekAt)
    }

    @Test
    fun programRefreshStopsDuringTimefree() = vmTest {
        vm.playStation("TBS")
        runCurrent()
        val callsAfterStart = sessions.currentProgramCalls
        advance(30.seconds)
        assertEquals(callsAfterStart + 1, sessions.currentProgramCalls)

        vm.playTimefree(past, autoPlay = true)
        runCurrent()
        val callsAfterTimefree = sessions.currentProgramCalls
        advance(3.minutes)

        assertEquals(callsAfterTimefree, sessions.currentProgramCalls)
        assertEquals(past, state.currentProgram)
        vm.refreshProgram()
        runCurrent()
        assertEquals(past, state.currentProgram)
    }

    @Test
    fun sleepTimerPausesTimefreeAndKeepsPosition() = vmTest {
        vm.playTimefree(past, autoPlay = true)
        runCurrent()
        player.startSounding()
        vm.setSleepTimer(1)
        // 播放器每秒报一次位置。
        repeat(60) {
            player.advance(1.seconds)
            advance(1.seconds)
        }

        assertFalse(state.isPlaying)
        assertTrue(timefree.position >= pastStart + 59.seconds)
        assertTrue(state.mode is PlaybackMode.Timefree)
    }

    @Test
    fun cellularConfirmationAppliesToTimefreeButNotToSeeksWhilePlaying() = vmTest(
        connection = ConnectionType.CELLULAR,
    ) {
        vm.playTimefree(past, autoPlay = true)
        runCurrent()
        assertEquals("TBS", state.pendingMobileDataStationId)
        assertTrue(player.requests.isEmpty())
        assertEquals(pastStart, timefree.position)

        vm.confirmMobileDataPlayback()
        runCurrent()
        assertEquals(1, player.requests.size)

        vm.seekTo(pastStart + 5.minutes)
        runCurrent()
        assertNull(state.pendingMobileDataStationId)
        assertEquals(2, player.requests.size)
    }

    @Test
    fun mobileDataIsAskedOncePerLaunch() = vmTest(connection = ConnectionType.CELLULAR) {
        vm.playStation("TBS")
        runCurrent()
        assertEquals("TBS", state.pendingMobileDataStationId)

        vm.confirmMobileDataPlayback()
        runCurrent()
        assertEquals(1, player.requests.size)

        // 换台、停了再放都不再问。
        vm.playStation("LFR")
        runCurrent()
        assertNull(state.pendingMobileDataStationId)
        assertEquals("live://LFR", player.requests.last().streamUrl)
        vm.stop()
        vm.playStation("TBS")
        runCurrent()
        assertNull(state.pendingMobileDataStationId)
        assertEquals(3, player.requests.size)
        assertTrue(settings.state.value.confirmMobileDataPlayback, "没勾「不再提示」，设置不变")
    }

    @Test
    fun dontAskAgainTurnsOffTheSettingAndReEnablingAsksAgain() = vmTest(connection = ConnectionType.CELLULAR) {
        vm.playStation("TBS")
        runCurrent()
        vm.confirmMobileDataPlayback(dontAskAgain = true)
        runCurrent()
        assertFalse(settings.state.value.confirmMobileDataPlayback)
        assertEquals(1, player.requests.size)

        // 用户在设置里又把确认打开：重新开始问。
        settings.state.update { it.copy(confirmMobileDataPlayback = true) }
        runCurrent()
        vm.playStation("LFR")
        runCurrent()
        assertEquals("LFR", state.pendingMobileDataStationId)
    }

    @Test
    fun wifiOnlyBlocksTimefreeOnCellular() = vmTest(
        connection = ConnectionType.CELLULAR,
        settings = AppSettings(wifiOnlyPlayback = true),
    ) {
        vm.playTimefree(past, autoPlay = true)
        runCurrent()
        assertNotNull(state.error)
        assertTrue(player.requests.isEmpty())
    }

    @Test
    fun switchingStationLeavesTimefree() = vmTest {
        vm.playTimefree(past, autoPlay = true)
        runCurrent()

        vm.playStation("LFR")
        runCurrent()

        assertEquals(PlaybackMode.Live, state.mode)
        assertEquals("LFR", state.currentStation?.id)
        assertEquals("live://LFR", player.requests.last().streamUrl)
    }

    private fun program(
        startAt: String,
        endAt: String,
        title: String,
        timefreeAvailable: Boolean = true,
    ) = ProgramEntry(
        stationId = "TBS",
        title = title,
        description = "",
        performer = null,
        startAt = startAt,
        endAt = endAt,
        info = null,
        imageUrl = null,
        url = null,
        timefreeAvailable = timefreeAvailable,
    )

    private fun instant(compact: String) = parseTokyoCompactTimestamp(compact)!!

    @Test
    fun systemControlsDuringReplayGoThroughTheSameLogic() = vmTest {
        vm.playTimefree(past, autoPlay = true)
        runCurrent()
        player.startSounding()
        player.advance(2.minutes)
        runCurrent()

        // 通知栏拖到 10 分钟：重建会话，从那里开始放。
        player.controls.tryEmit(PlayerControlRequest.SeekTo(pastStart + 10.minutes))
        runCurrent()
        assertEquals(pastStart + 10.minutes, player.requests.last().timefree?.seekAt)
        player.startSounding()
        player.advance(5.seconds)
        runCurrent()

        // 通知栏暂停：记住位置后停止；再按播放从这里继续。
        val stopsBefore = player.stopCount
        player.controls.tryEmit(PlayerControlRequest.Pause)
        runCurrent()
        assertEquals(stopsBefore + 1, player.stopCount)
        assertEquals(pastStart + 10.minutes + 5.seconds, timefree.position)
        assertTrue(player.controlsShown, "暂停以后通知栏、锁屏上还能接着放")
        assertEquals(pastStart + 10.minutes + 5.seconds, player.pausedAt)

        val requestsBefore = player.requests.size
        player.controls.tryEmit(PlayerControlRequest.Play)
        runCurrent()
        assertEquals(requestsBefore + 1, player.requests.size)
        assertEquals(pastStart + 10.minutes + 5.seconds, player.requests.last().timefree?.seekAt)
    }

    /** 开直播字幕：重新接流，窗口加长到 30 秒；换台照旧；新的流出声之前没有位置（旧的流还在报，不能给字幕用）。 */
    @Test
    fun liveSubtitlesDelayTheLiveStream() = vmTest {
        vm.setLiveDelayed(true)
        runCurrent()
        assertTrue(player.requests.isEmpty(), "没在播就只记着")
        vm.setLiveDelayed(false)

        vm.playStation("TBS")
        runCurrent()
        val sounding = now() - 40.seconds
        player.startSounding(sounding)
        runCurrent()
        assertEquals(sounding, vm.livePosition.value)

        vm.setLiveDelayed(true)
        assertNull(vm.livePosition.value)
        player.dateTime.value = sounding + 1.seconds
        runCurrent()
        assertEquals("live://TBS?l=30", player.requests.last().streamUrl)
        assertNull(vm.livePosition.value)
        player.startSounding(sounding - 15.seconds)
        runCurrent()
        assertEquals(sounding - 15.seconds, vm.livePosition.value)

        vm.playStation("QRR")
        runCurrent()
        assertEquals("live://QRR?l=30", player.requests.last().streamUrl)
        player.failures.tryEmit(Unit)
        runCurrent()
        advance(3.seconds)
        assertEquals("live://QRR?l=30", player.requests.last().streamUrl)

        vm.playTimefree(past, autoPlay = true)
        runCurrent()
        player.startSounding()
        runCurrent()
        assertNull(vm.livePosition.value)
        val requests = player.requests.size
        vm.setLiveDelayed(false)
        runCurrent()
        assertEquals(requests, player.requests.size, "回听时不重新接流")
        vm.returnToLive()
        runCurrent()
        assertEquals("live://TBS", player.requests.last().streamUrl)
    }

    /** 直播：没有进度条可拖；暂停就是停止，但系统控件留着，再按播放重新连上直播点。 */
    @Test
    fun systemControlsPauseAndResumeLive() = vmTest {
        vm.playStation("TBS")
        runCurrent()
        player.startSounding(now())
        runCurrent()
        val requestsBefore = player.requests.size
        player.controls.tryEmit(PlayerControlRequest.SeekTo(pastStart))
        runCurrent()
        assertEquals(PlaybackMode.Live, state.mode)
        assertEquals(requestsBefore, player.requests.size)
        assertEquals(0, player.stopCount)

        player.controls.tryEmit(PlayerControlRequest.Pause)
        runCurrent()
        assertEquals(1, player.stopCount)
        assertTrue(player.controlsShown)

        player.controls.tryEmit(PlayerControlRequest.Play)
        runCurrent()
        assertEquals("live://TBS", player.requests.last().streamUrl)
        assertEquals(requestsBefore + 1, player.requests.size)
    }
}
