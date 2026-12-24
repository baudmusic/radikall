package com.radiko.ui.viewmodel

import com.radiko.auth.TokenManager
import com.radiko.i18n.AppLocalizer
import com.radiko.platform.ConnectionType
import com.radiko.platform.PlatformConnectionInfo
import com.radiko.player.PlaybackQueue
import com.radiko.player.PlayerControlRequest
import com.radiko.player.RadioPlayer
import com.radiko.player.StreamPlaybackRequest
import com.radiko.player.TimefreePlayback
import com.radiko.program.NowOnAirRepository
import com.radiko.program.ProgramRepository
import com.radiko.program.isReplayableAt
import com.radiko.program.parseTokyoCompactTimestamp
import com.radiko.program.tokyoCompactTimestamp
import com.radiko.settings.SettingsRepository
import com.radiko.station.ProgramEntry
import com.radiko.station.Station
import com.radiko.station.StationRegistry
import com.radiko.stream.StreamUrlResolver
import com.radiko.subtitles.LIVE_DELAY_SEC
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.datetime.Clock
import kotlinx.datetime.Instant

/** 播放模式。界面的颜色、进度条和按钮都按它来：直播是蓝色舞台，回听是韓紅花。 */
sealed interface PlaybackMode {
    /** 直播。 */
    data object Live : PlaybackMode

    /**
     * 回听 [program]。[position] 是当前位置，也就是正在放的真实播出时刻，始终落在 [startAt]..[endAt] 之间：
     * - 放的时候大约每秒前进一次（来自 [RadioPlayer.playbackDateTime]）；
     * - 拖动、前进后退时马上变成目标位置，不等新会话建好；新会话开始出声后再按实际位置校正；
     * - 暂停时停在暂停的地方；播完时等于 [endAt]。
     */
    data class Timefree(
        val program: ProgramEntry,
        val position: Instant,
    ) : PlaybackMode {
        val startAt: Instant = parseTokyoCompactTimestamp(program.startAt) ?: position
        val endAt: Instant = parseTokyoCompactTimestamp(program.endAt) ?: position

        /** 从节目开头算起放到了哪里。 */
        val offset: Duration get() = position - startAt

        /** 节目总长。 */
        val duration: Duration get() = endAt - startAt

        /** 播完了，停在节目结尾。这时按播放会从头开始。 */
        val isAtEnd: Boolean get() = position >= endAt
    }
}

data class PlayerState(
    val currentStation: Station? = null,
    val currentProgram: ProgramEntry? = null,
    val isPlaying: Boolean = false,
    val isLoading: Boolean = false,
    /** 用户正在浏览的地区（地区选择器和电台列表），只由 [PlayerViewModel.switchArea] 改变。 */
    val currentAreaId: String = "JP13",
    /** 当前电台实际用来认证的地区，可以和浏览地区不同；还没播放成功过时为 null。 */
    val playbackAreaId: String? = null,
    val pendingMobileDataStationId: String? = null,
    val sleepTimerEndsAtMillis: Long? = null,
    val error: String? = null,
    /**
     * 直播还是回听；回听时还带着节目和当前位置。
     * 回听时 [currentStation] / [currentProgram] 就是正在回听的电台和节目，不随时间刷新。
     */
    val mode: PlaybackMode = PlaybackMode.Live,
)

class PlayerViewModel internal constructor(
    private val sessions: PlaybackSessionSource,
    private val radioPlayer: RadioPlayer,
    private val settings: PlayerSettingsStore,
    private val clock: Clock,
    private val connectionType: () -> ConnectionType,
    dispatcher: CoroutineDispatcher,
) {
    constructor(
        tokenManager: TokenManager,
        streamUrlResolver: StreamUrlResolver,
        programRepository: ProgramRepository,
        nowOnAirRepository: NowOnAirRepository,
        radioPlayer: RadioPlayer,
        settingsRepository: SettingsRepository,
    ) : this(
        sessions = RadikoPlaybackSessionSource(
            tokenManager = tokenManager,
            streamUrlResolver = streamUrlResolver,
            programRepository = programRepository,
            nowOnAirRepository = nowOnAirRepository,
        ),
        radioPlayer = radioPlayer,
        settings = settingsRepository.asPlayerSettingsStore(),
        clock = Clock.System,
        connectionType = PlatformConnectionInfo::currentConnectionType,
        dispatcher = Dispatchers.Main,
    )

    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val _state = MutableStateFlow(
        PlayerState(currentAreaId = settings.state.value.resolvedStartupAreaId()),
    )
    val state: StateFlow<PlayerState> = _state.asStateFlow()

    private val _livePosition = MutableStateFlow<Instant?>(null)

    /** 听直播时正在放的真实播出时刻，大约每秒更新一次；回听、停着、正在换会话时是 null。直播字幕按它对时间。 */
    val livePosition: StateFlow<Instant?> = _livePosition.asStateFlow()

    private val _timefreeEnded = MutableSharedFlow<ProgramEntry>(extraBufferCapacity = 1)

    /** 回听自己播到了节目结尾（不是用户拖过去的）：稍后听接着放下一档。 */
    val timefreeEnded: SharedFlow<ProgramEntry> = _timefreeEnded.asSharedFlow()

    private val _timefreeFailed = MutableSharedFlow<ProgramEntry>(extraBufferCapacity = 1)

    /** 这一档回听放不了：一开始就没放成，或者断了很多次都接不上（错误已经写在 [PlayerState.error] 里）。连着听会跳到下一档。 */
    val timefreeFailed: SharedFlow<ProgramEntry> = _timefreeFailed.asSharedFlow()

    private val _queueRequests = MutableSharedFlow<PlayerControlRequest>(extraBufferCapacity = 4)

    /** 连着听时系统控件发来的上一档、下一档、拖动。 */
    val queueRequests: SharedFlow<PlayerControlRequest> = _queueRequests.asSharedFlow()

    /** 直播要不要晚一点播，见 [setLiveDelayed]。 */
    private var liveDelayed = false

    private var activePlayJob: Job? = null
    private var programRefreshJob: Job? = null
    private var sleepTimerJob: Job? = null
    private var recoveryJob: Job? = null

    /**
     * 现在想放的东西：直播哪个台，或者回听哪档节目（位置在 [PlayerState.mode] 里）。停止、暂停后为 null。
     * [PlayerState.currentStation] 一按下就换成新台（界面即按即有），重连也用这个。
     */
    private var activeTarget: PlaybackTarget? = null

    /**
     * 播放器手里是不是 [activeTarget] 的会话。只有是的时候，播放器报上来的位置、失败、播完才算数：
     * 新会话交给播放器之前，旧会话还在放、还在报旧位置，收了进度条会先跳回去再跳过来。
     */
    private var playerHasSession = false
        set(value) {
            field = value
            if (!value) _livePosition.value = null
        }

    /** 移动网络确认框点「继续」后要做的事。 */
    private var pendingPlayback: (() -> Unit)? = null

    /**
     * 这次启动里已经同意过用移动网络播放：之后换台、回听都不再问（一般软件的做法），
     * 下次启动再问一次。设置里把「用移动网络前确认」重新打开时也会重新开始问。
     */
    private var mobileDataApprovedThisLaunch = false
    private var recoveryAttempts = 0
    private var lastFailureAtMillis = 0L
    private var hasAttemptedStartupPlayback = false

    init {
        scope.launch {
            var confirming = settings.state.value.confirmMobileDataPlayback
            settings.state.collect { current ->
                if (current.confirmMobileDataPlayback && !confirming) mobileDataApprovedThisLaunch = false
                confirming = current.confirmMobileDataPlayback
            }
        }
        scope.launch {
            radioPlayer.isPlaying.collect { isPlaying ->
                // 转圈一直转到真的出声为止：会话交给播放器以后它还要缓冲，中间不能先变回三角。
                _state.update {
                    it.copy(isPlaying = isPlaying, isLoading = if (isPlaying && playerHasSession) false else it.isLoading)
                }
            }
        }
        scope.launch {
            radioPlayer.playbackFailures.collect {
                if (playerHasSession) recoverFromPlaybackFailure()
            }
        }
        scope.launch {
            radioPlayer.playbackEnded.collect {
                if (playerHasSession) onPlaybackEnded()
            }
        }
        scope.launch {
            radioPlayer.playbackDateTime.collect { at ->
                if (at != null && playerHasSession) {
                    when (activeTarget) {
                        is PlaybackTarget.Timefree -> updateTimefreePosition(at)
                        is PlaybackTarget.Live -> _livePosition.value = at
                        null -> Unit
                    }
                }
            }
        }
        // 系统媒体控件发来的操作，和界面上的同一套逻辑（都靠重建会话）。
        scope.launch {
            radioPlayer.controlRequests.collect { request ->
                when (request) {
                    is PlayerControlRequest.SeekTo -> if (_state.value.mode is PlaybackMode.Timefree) seekTo(request.at)
                    is PlayerControlRequest.QueueSeek, is PlayerControlRequest.QueueStep -> _queueRequests.emit(request)
                    PlayerControlRequest.Pause -> if (activeTarget != null) stop()
                    PlayerControlRequest.Play -> if (activeTarget == null) togglePlayback()
                }
            }
        }
    }

    /**
     * 播放器自己停了（网络断太久、令牌过期、回听会话失效等）：丢掉旧令牌重新连，间隔逐次拉长。
     * 回听时从最后的位置重建会话，不会跳回直播；已经到了节目结尾就当播完。
     * 重连本身失败（刚恢复的网络还不稳，认证请求也断了）同样走这里，排下一次，而不是立刻放弃。
     * 连续失败超过 [RECOVERY_DELAYS_MS] 的次数（约 1 分钟）才放弃：彻底停下并提示，
     * 这样留下的是干净的「已停止」状态（回听时位置还留着），之后再按播放会重新开始。
     */
    private fun recoverFromPlaybackFailure() {
        val target = activeTarget ?: return
        captureTimefreePosition()
        playerHasSession = false
        if (target is PlaybackTarget.Timefree && isTimefreeNearEnd()) {
            finishTimefree()
            return
        }

        val now = clock.now().toEpochMilliseconds()
        if (now - lastFailureAtMillis > RECOVERY_RESET_AFTER_MS) {
            recoveryAttempts = 0
        }
        lastFailureAtMillis = now

        if (recoveryAttempts >= RECOVERY_DELAYS_MS.size) {
            stop()
            _state.update { it.copy(error = strings().playbackConnectionLost) }
            if (target is PlaybackTarget.Timefree) _timefreeFailed.tryEmit(target.program)
            return
        }

        val delayMillis = RECOVERY_DELAYS_MS[recoveryAttempts++]
        if (_state.value.currentStation?.liveUrl == null) _state.value.playbackAreaId?.let(sessions::invalidateSession)
        recoveryJob?.cancel()
        recoveryJob = scope.launch {
            _state.update { it.copy(isLoading = true, error = null) }
            delay(delayMillis)
            startSession(target, isRecovery = true)
        }
    }

    /**
     * 流放到头了。回听时位置到了节目结尾就是播完（停在结尾）；离结尾还远说明是会话中途断了，按失败重连。
     * 直播不该有结尾，也按断线处理。
     */
    private fun onPlaybackEnded() {
        when (activeTarget) {
            null -> Unit
            is PlaybackTarget.Live -> recoverFromPlaybackFailure()
            is PlaybackTarget.Timefree -> {
                captureTimefreePosition()
                if (isTimefreeNearEnd()) finishTimefree() else recoverFromPlaybackFailure()
            }
        }
    }

    /** 听直播。回听中调用就切回直播。 */
    fun playStation(
        stationId: String,
        bypassCellularConfirmation: Boolean = false,
    ) {
        requestPlayback(stationId, bypassCellularConfirmation) { startLive(stationId) }
    }

    /**
     * 移动网络确认框点了「继续播放」。之后这次启动里不再问；[dontAskAgain]（勾了「不再提示」）时
     * 把设置里的确认关掉，以后都不问。
     */
    fun confirmMobileDataPlayback(dontAskAgain: Boolean = false) {
        if (_state.value.pendingMobileDataStationId == null) return
        mobileDataApprovedThisLaunch = true
        if (dontAskAgain) settings.disableMobileDataConfirmation()
        val start = pendingPlayback
        pendingPlayback = null
        _state.update { it.copy(pendingMobileDataStationId = null, error = null) }
        start?.invoke()
    }

    fun dismissMobileDataPlaybackPrompt() {
        pendingPlayback = null
        _state.update { it.copy(pendingMobileDataStationId = null) }
    }

    fun restorePlaybackIfNeeded() {
        if (hasAttemptedStartupPlayback) {
            return
        }
        hasAttemptedStartupPlayback = true
        val current = settings.state.value
        val lastStationId = current.lastStationId ?: return
        if (!current.autoPlayOnLaunch) {
            return
        }
        playStation(lastStationId)
    }

    /** 定时关闭到点了：在放播客的也要停。 */
    var onSleep: () -> Unit = {}

    fun setSleepTimer(durationMinutes: Int?) {
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        if (durationMinutes == null) {
            _state.update { it.copy(sleepTimerEndsAtMillis = null) }
            return
        }

        val endsAt = clock.now().toEpochMilliseconds() + durationMinutes * 60_000L
        _state.update { it.copy(sleepTimerEndsAtMillis = endsAt) }
        sleepTimerJob = scope.launch {
            delay(durationMinutes * 60_000L)
            stop()
            onSleep()
            _state.update { current ->
                current.copy(sleepTimerEndsAtMillis = null)
            }
        }
    }

    /**
     * 回听 [program]，从节目开头往后 [offset] 的地方开始。
     * - 从节目表点进来：`offset = 0`、`autoPlay = false`，停在节目开头等用户按播放（正在放的会停掉）；
     * - 从歌曲的 ▶ 点进来：`offset` = 歌曲开始时刻 − 节目开始时刻，`autoPlay = true`。
     *
     * 能放的节目：已经播完并且能回听的（[isReplayableAt]），以及正在播、radiko 没标记不能回听的
     * （从头「追着听」，最多追到直播点前 [LIVE_EDGE_MARGIN]；`autoPlay` 时位置落在这之后就直接听直播）。
     * 其它（还没播、超出回听期限、radiko 标记不能回听）直接忽略。
     */
    fun playTimefree(
        program: ProgramEntry,
        offset: Duration = Duration.ZERO,
        autoPlay: Boolean = false,
    ) {
        val start = parseTokyoCompactTimestamp(program.startAt) ?: return
        val station = StationRegistry.getStation(program.stationId) ?: return
        goTo(station, program, start + offset, play = autoPlay)
    }

    /** 要放播客：和广播一样先看网络设置（只用 Wi-Fi、用流量前确认），可以了再 [start]。[title] 写在确认框里。 */
    fun requestPodcast(title: String, start: () -> Unit) = requestPlayback(title, bypassCellularConfirmation = false, start = start)

    /** 去听播客了：广播收掉，不再有「正在放的台」。播放器原样留给播客接着用。 */
    fun handOver() {
        captureTimefreePosition()
        pendingPlayback = null
        recoveryJob?.cancel()
        recoveryJob = null
        activePlayJob?.cancel()
        activePlayJob = null
        programRefreshJob?.cancel()
        programRefreshJob = null
        activeTarget = null
        playerHasSession = false
        _state.update {
            it.copy(currentStation = null, currentProgram = null, isPlaying = false, isLoading = false, pendingMobileDataStationId = null, error = null, mode = PlaybackMode.Live)
        }
    }

    /** 连着听时系统控件上显示整个话题；null 是照正在放的那一档。 */
    fun setQueue(queue: PlaybackQueue?) = radioPlayer.setQueue(queue)

    private var preparedFor: String? = null

    /** 连着听的下一档：地区的认证和播放地址先取好（都有缓存），换过去时少等一次网络。 */
    fun prepareTimefree(program: ProgramEntry) {
        if (preparedFor == program.stationId) return
        val station = StationRegistry.getStation(program.stationId) ?: return
        preparedFor = program.stationId
        scope.launch {
            runCatching {
                sessions.authSession(station, preferredAuthAreaFor(station))
                sessions.timefreeStreamUrl(station.id, program.startAt, program.endAt, program.startAt)
            }.onFailure { if (it is CancellationException) throw it }
        }
    }

    /**
     * 拖动进度条松手：跳到 [instant]（真实播出时刻）并马上播放，通过重建会话实现。
     * - 回听时在正在回听的这档里跳；拖到节目结尾就停在结尾（等于播完）。
     * - 直播时进度条就是当前这档节目，往回拖就切到回听（追着听）。
     * - 拖到直播点附近（离现在不到 [LIVE_EDGE_MARGIN]，也就是进度条最右边）等于 [returnToLive]。
     */
    fun seekTo(instant: Instant) {
        val current = _state.value
        val station = current.currentStation ?: return
        when (val mode = current.mode) {
            is PlaybackMode.Timefree -> goTo(station, mode.program, instant, play = true)
            PlaybackMode.Live -> {
                val program = current.currentProgram
                val end = program?.let { parseTokyoCompactTimestamp(it.endAt) }
                if (program == null || end == null || instant >= minOf(end, clock.now() - LIVE_EDGE_MARGIN)) {
                    returnToLive()
                } else {
                    goTo(station, program, instant, play = true)
                }
            }
        }
    }

    /**
     * 前进 / 后退 [delta]（负数是后退），比如 `seekBy((-15).seconds)`、`seekBy(30.seconds)`。也是重建会话。
     * - 回听时从当前位置算；正在放就接着放，暂停中只挪位置、不出声。超过结尾就停在结尾。
     * - 直播时只能往回（往前什么都不做）：从直播点往回 [delta]，切到回听。
     */
    fun seekBy(delta: Duration) {
        val current = _state.value
        val station = current.currentStation ?: return
        val playing = activeTarget != null
        when (val mode = current.mode) {
            is PlaybackMode.Timefree -> {
                captureTimefreePosition()
                val position = (_state.value.mode as? PlaybackMode.Timefree)?.position ?: mode.position
                goTo(station, mode.program, position + delta, play = playing)
            }
            PlaybackMode.Live -> {
                if (delta >= Duration.ZERO) return
                val program = current.currentProgram ?: return
                val now = clock.now()
                val reported = radioPlayer.playbackDateTime.value?.takeIf { playerHasSession }
                val livePosition = minOf(reported ?: now, now - LIVE_EDGE_MARGIN)
                goTo(station, program, livePosition + delta, play = playing)
            }
        }
    }

    /**
     * 直播要不要晚 [LIVE_DELAY_SEC] 秒播：开着直播字幕时要，转写和翻译才赶得上声音。
     * 改的时候正在听直播就重新接流（声音断一两秒）；换台、重连也按它来。
     */
    fun setLiveDelayed(delayed: Boolean) {
        if (liveDelayed == delayed) return
        liveDelayed = delayed
        val target = activeTarget as? PlaybackTarget.Live ?: return
        if (StationRegistry.getStation(target.stationId)?.liveUrl == null) startSession(target)
    }

    /** 回到直播（顶栏的「● 回到直播」，或者进度条拖到最右边）。已经在听直播时什么都不做。 */
    fun returnToLive() {
        val current = _state.value
        val station = current.currentStation ?: return
        if (current.mode == PlaybackMode.Live && activeTarget != null) return
        requestPlayback(station.id, bypassCellularConfirmation = activeTarget != null) {
            startLive(station.id)
        }
    }

    /**
     * 跳到 [program] 里的 [target]，[play] 决定跳过去以后放不放。
     * 返回 false 表示这档节目现在不能回听，什么都没做。
     */
    private fun goTo(station: Station, program: ProgramEntry, target: Instant, play: Boolean): Boolean {
        val start = parseTokyoCompactTimestamp(program.startAt) ?: return false
        val end = parseTokyoCompactTimestamp(program.endAt) ?: return false
        val now = clock.now()
        val liveEdge = now - LIVE_EDGE_MARGIN
        // 这档还在播（或者刚播完、回听那边还没跟上）：最多只能追到 liveEdge，再往后就是直播。
        val reachesLive = end > liveEdge
        if (reachesLive && target >= liveEdge && play && program.timefreeAvailable && start <= now) {
            requestPlayback(station.id, bypassCellularConfirmation = activeTarget != null) {
                startLive(station.id)
            }
            return true
        }
        if (!program.canPlayTimefreeAt(now)) return false

        val latest = if (reachesLive) liveEdge else end
        val position = target.coerceIn(start, maxOf(start, latest))
        // 跳到结尾（或者只剩几秒）就是播完了，不用再建会话。
        val ended = !reachesLive && end - position < MIN_TIMEFREE_REMAINING
        val startsSession = play && !ended
        val wasActive = activeTarget != null
        if (!startsSession) {
            captureTimefreePosition()
            // 还是这一档（回听里拖动，或者直播停着时往回退）：系统控件留着。换了一档就收掉，上面还是旧节目的样子。
            val before = _state.value
            val sameProgram = before.currentStation?.id == station.id && before.currentProgram?.startAt == program.startAt
            stopSession(keepControls = sameProgram, position = if (ended) end else position)
        }
        _state.update {
            it.copy(
                currentStation = station,
                currentProgram = program,
                mode = PlaybackMode.Timefree(program, if (ended) end else position),
                isPlaying = if (startsSession) it.isPlaying else false,
                isLoading = if (startsSession) it.isLoading else false,
                pendingMobileDataStationId = null,
                error = null,
            )
        }
        if (startsSession) {
            requestPlayback(station.id, bypassCellularConfirmation = wasActive) {
                startSession(PlaybackTarget.Timefree(program))
            }
        }
        return true
    }

    /**
     * 要开始出声之前统一检查网络设置：只用 Wi-Fi 时在移动网络下拒绝；需要确认时先弹确认框，
     * 用户点「继续」后再执行 [start]。
     */
    private fun requestPlayback(
        stationId: String,
        bypassCellularConfirmation: Boolean,
        start: () -> Unit,
    ) {
        val current = settings.state.value
        val strings = AppLocalizer.strings(current.language)
        val connection = connectionType()
        if (current.wifiOnlyPlayback && connection == ConnectionType.CELLULAR) {
            pendingPlayback = null
            _state.update {
                it.copy(
                    isLoading = false,
                    pendingMobileDataStationId = null,
                    error = strings.wifiOnlyPlaybackError,
                )
            }
            return
        }
        if (!bypassCellularConfirmation &&
            !mobileDataApprovedThisLaunch &&
            current.confirmMobileDataPlayback &&
            connection == ConnectionType.CELLULAR
        ) {
            pendingPlayback = start
            _state.update {
                it.copy(
                    isLoading = false,
                    pendingMobileDataStationId = stationId,
                    error = null,
                )
            }
            return
        }
        start()
    }

    private fun startLive(stationId: String) {
        if (_state.value.mode != PlaybackMode.Live) {
            // 回听的节目不再是「当前节目」；直播的节目等开播后再查。
            _state.update { it.copy(mode = PlaybackMode.Live, currentProgram = null) }
        }
        startSession(PlaybackTarget.Live(stationId))
    }

    /**
     * 建一个新会话交给播放器：直播，或者从 [PlayerState.mode] 里记的位置开始回听。
     * @param isRecovery 自动重连发起的。这时失败不立刻停，而是交回 [recoverFromPlaybackFailure] 排下一次。
     */
    private fun startSession(target: PlaybackTarget, isRecovery: Boolean = false) {
        val strings = strings()
        val station = StationRegistry.getStation(target.stationId)
            ?: run {
                _state.update { it.copy(error = "${strings.unknownStationFallback}: ${target.stationId}") }
                return
            }

        // 用户换台、拖动或重连本身都会走到这里；不管哪种，之前排着的重连都作废。
        recoveryJob?.cancel()
        recoveryJob = null
        activePlayJob?.cancel()
        activeTarget = target
        playerHasSession = false
        if (target is PlaybackTarget.Timefree) {
            // 回听时节目固定，不用每 30 秒查「正在播什么」。
            programRefreshJob?.cancel()
            programRefreshJob = null
        }
        // 即按即有：选中的台和转圈马上出现，不等认证、取流和查节目（那些要好几秒）。
        // 换了台，上一个台的节目先清掉；界面在拿到新节目前用首页列表里的节目顶着。
        _state.update {
            it.copy(
                currentStation = station,
                currentProgram = if (it.currentStation?.id == station.id) it.currentProgram else null,
                isLoading = true,
                pendingMobileDataStationId = null,
                error = null,
            )
        }
        activePlayJob = scope.launch {
            runCatching {
                station.liveUrl?.let { url ->
                    // 不是 radiko 的台：不认证，更不能把 radiko 的令牌发过去。这种台没有回听，只会是直播。
                    radioPlayer.play(StreamPlaybackRequest(station = station, streamUrl = url, headers = emptyMap()))
                    playerHasSession = true
                    val areaId = station.areaIds.first()
                    val program = runCatching { sessions.currentProgram(station, areaId) }
                        .onFailure { if (it is CancellationException) throw it }
                        .getOrNull()
                    return@runCatching areaId to program
                }
                val authSession = sessions.authSession(
                    station = station,
                    preferredAreaId = preferredAuthAreaFor(station),
                )
                val headers = mapOf(
                    "X-Radiko-AuthToken" to authSession.token,
                    "X-Radiko-AreaId" to authSession.areaId,
                )
                val program = when (target) {
                    is PlaybackTarget.Live -> {
                        val streamUrl = sessions.liveStreamUrl(station.id, if (liveDelayed) LIVE_DELAY_SEC else LIVE_WINDOW_SEC)
                        radioPlayer.play(
                            StreamPlaybackRequest(
                                station = station,
                                streamUrl = streamUrl,
                                headers = headers,
                            )
                        )
                        playerHasSession = true
                        // 节目信息取不到不影响收听：流已经在放了，别因为它把播放停掉。
                        runCatching { sessions.currentProgram(station, authSession.areaId) }
                            .onFailure { if (it is CancellationException) throw it }
                            .getOrNull()
                    }
                    is PlaybackTarget.Timefree -> {
                        val program = target.program
                        val seekAt = (_state.value.mode as? PlaybackMode.Timefree)
                            ?.takeIf { it.program == program }
                            ?.position
                            ?: parseTokyoCompactTimestamp(program.startAt)
                            ?: error("Invalid program start: ${program.startAt}")
                        val streamUrl = sessions.timefreeStreamUrl(
                            stationId = station.id,
                            ft = program.startAt,
                            to = program.endAt,
                            seek = tokyoCompactTimestamp(seekAt),
                        )
                        radioPlayer.play(
                            StreamPlaybackRequest(
                                station = station,
                                streamUrl = streamUrl,
                                headers = headers,
                                timefree = TimefreePlayback(program = program, seekAt = seekAt),
                            )
                        )
                        playerHasSession = true
                        program
                    }
                }
                authSession.areaId to program
            }.onSuccess { (areaId, program) ->
                // 只记录播放地区；浏览地区和"上次地区"设置都保持用户自己的选择。
                _state.update {
                    it.copy(
                        currentStation = station,
                        currentProgram = program,
                        playbackAreaId = areaId,
                        // 播放器还在缓冲就接着转圈，出声时（isPlaying 变 true）再停。
                        isLoading = !radioPlayer.isPlaying.value,
                        error = null,
                    )
                }
                radioPlayer.updateMetadata(station, program)
                settings.rememberLastStation(station.id)
                if (target is PlaybackTarget.Live) {
                    startProgramRefresh(station)
                }
            }.onFailure { throwable ->
                // 被换台/停止取消的旧任务，什么都别动（以前这里会把刚换上的播放器一起停掉）。
                if (throwable is CancellationException) return@onFailure
                if (isRecovery) {
                    recoverFromPlaybackFailure()
                    return@onFailure
                }
                activeTarget = null
                playerHasSession = false
                radioPlayer.stop()
                _state.update {
                    it.copy(
                        isLoading = false,
                        isPlaying = false,
                        error = throwable.message ?: strings.genericPlaybackError,
                    )
                }
                if (target is PlaybackTarget.Timefree) _timefreeFailed.tryEmit(target.program)
            }
        }
    }

    /** 只切换浏览的地区。正在播放的电台继续播放，即使它不属于新地区。 */
    fun switchArea(areaId: String) {
        _state.update { it.copy(currentAreaId = areaId, error = null) }
        settings.rememberLastArea(areaId)
    }

    /**
     * 认证地区必须覆盖该电台才能放流：优先用正在浏览的地区，其次沿用上次播放成功的地区，
     * 都不覆盖时用电台自己的第一个收听地区。[TokenManager] 仍会优先复用已缓存的会话。
     */
    private fun preferredAuthAreaFor(station: Station): String {
        val current = _state.value
        return listOfNotNull(current.currentAreaId, current.playbackAreaId)
            .firstOrNull { it in station.areaIds }
            ?: station.areaIds.firstOrNull()
            ?: current.currentAreaId
    }

    /**
     * 停止。回听时就是暂停：先记下当前位置（[PlaybackMode.Timefree.position]），再停掉播放器；
     * 再按播放时从这个位置重建会话（会话停太久会失效，不能指望原来那个接着放）。
     * 系统的媒体控件留着（见 [RadioPlayer.pause]），在通知栏、锁屏上也能接着放。
     */
    fun stop() {
        captureTimefreePosition()
        pendingPlayback = null
        stopSession()
        _state.update {
            it.copy(
                isPlaying = false,
                isLoading = false,
                pendingMobileDataStationId = null,
            )
        }
    }

    private fun stopSession(
        keepControls: Boolean = true,
        position: Instant? = (_state.value.mode as? PlaybackMode.Timefree)?.position,
    ) {
        recoveryJob?.cancel()
        recoveryJob = null
        activePlayJob?.cancel()
        activePlayJob = null
        programRefreshJob?.cancel()
        programRefreshJob = null
        activeTarget = null
        playerHasSession = false
        if (keepControls) radioPlayer.pause(position) else radioPlayer.stop()
    }

    /** 回听播完：停在节目结尾，不自动回到直播。再按播放从头开始。 */
    private fun finishTimefree() {
        stopSession(position = (_state.value.mode as? PlaybackMode.Timefree)?.endAt)
        _state.update { current ->
            val mode = current.mode as? PlaybackMode.Timefree
            current.copy(
                mode = mode?.copy(position = mode.endAt) ?: current.mode,
                isPlaying = false,
                isLoading = false,
            )
        }
        (_state.value.mode as? PlaybackMode.Timefree)?.let { _timefreeEnded.tryEmit(it.program) }
    }

    /** 播放器手里是当前回听会话时，把它最新报的位置记进状态（暂停、重连、前进后退前用，免得差一秒）。 */
    private fun captureTimefreePosition() {
        if (!playerHasSession || activeTarget !is PlaybackTarget.Timefree) return
        radioPlayer.playbackDateTime.value?.let(::updateTimefreePosition)
    }

    private fun updateTimefreePosition(at: Instant) {
        val target = activeTarget as? PlaybackTarget.Timefree ?: return
        _state.update { current ->
            val mode = current.mode as? PlaybackMode.Timefree
            if (mode == null || mode.program != target.program) {
                current
            } else {
                current.copy(mode = mode.copy(position = at.coerceIn(mode.startAt, mode.endAt)))
            }
        }
    }

    private fun isTimefreeNearEnd(): Boolean {
        val mode = _state.value.mode as? PlaybackMode.Timefree ?: return false
        return mode.endAt - mode.position <= END_TOLERANCE
    }

    /**
     * 每 30 秒看一次节目有没有换（只在直播时）。大多数时候只是读缓存（缓存里已有下一档），
     * 不再像以前那样每分钟重新下载整份周节目表；只有节目真的变了才更新状态和系统媒体信息。
     */
    private fun startProgramRefresh(station: Station) {
        programRefreshJob?.cancel()
        programRefreshJob = scope.launch {
            while (isActive) {
                delay(30_000L)
                if (_state.value.mode != PlaybackMode.Live) continue
                runCatching { sessions.currentProgram(station, _state.value.playbackAreaId) }
                    .onSuccess { program ->
                        if (_state.value.mode == PlaybackMode.Live && program != _state.value.currentProgram) {
                            _state.update { current -> current.copy(currentProgram = program) }
                            radioPlayer.updateMetadata(station, program)
                        }
                    }
            }
        }
    }

    /**
     * 播放 / 暂停。
     * - 直播：停止，或者重新连上直播点。
     * - 回听：暂停 = 记住位置后停止；继续 = 从记住的位置重建会话；播完以后再按从头开始。
     */
    fun togglePlayback() {
        val current = _state.value
        when (val mode = current.mode) {
            PlaybackMode.Live -> {
                if (current.isPlaying) {
                    stop()
                } else {
                    current.currentStation?.let { playStation(it.id) }
                }
            }
            is PlaybackMode.Timefree -> {
                if (activeTarget != null) {
                    stop()
                    return
                }
                val station = current.currentStation ?: return
                val from = if (mode.endAt - mode.position < MIN_TIMEFREE_REMAINING) mode.startAt else mode.position
                if (!goTo(station, mode.program, from, play = true)) {
                    // 暂停太久，节目已经过了回听期限。
                    _state.update { it.copy(error = strings().genericPlaybackError) }
                }
            }
        }
    }

    fun playPreviousStation() {
        cycleStation(step = -1)
    }

    fun playNextStation() {
        cycleStation(step = 1)
    }

    /** 重新查一次当前节目。回听时节目是固定的，什么都不做。 */
    fun refreshProgram() {
        val station = _state.value.currentStation ?: return
        if (_state.value.mode != PlaybackMode.Live) return
        scope.launch {
            runCatching { sessions.currentProgram(station, _state.value.playbackAreaId) }
                .onSuccess { currentProgram ->
                    if (_state.value.mode != PlaybackMode.Live) return@onSuccess
                    _state.update { it.copy(currentProgram = currentProgram) }
                    radioPlayer.updateMetadata(station, currentProgram)
                }
        }
    }

    fun dispose() {
        stop()
        radioPlayer.stop()
        sleepTimerJob?.cancel()
        scope.coroutineContext[Job]?.cancel()
    }

    private fun strings() = AppLocalizer.strings(settings.state.value.language)

    private fun cycleStation(step: Int) {
        val currentState = _state.value
        val currentStation = currentState.currentStation ?: return
        // 上一台/下一台在播放地区的电台列表里循环，不受浏览地区影响。
        val cycleAreaId = listOfNotNull(currentState.playbackAreaId, currentState.currentAreaId)
            .firstOrNull { it in currentStation.areaIds }
            ?: currentStation.areaIds.firstOrNull()
            ?: return
        val stations = StationRegistry.getStationsForArea(cycleAreaId).filterNot { it.eventOnly }
        if (stations.isEmpty()) {
            return
        }

        val currentIndex = stations.indexOfFirst { it.id == currentStation.id }
        if (currentIndex < 0) {
            return
        }

        val nextIndex = (currentIndex + step).floorMod(stations.size)
        playStation(stations[nextIndex].id)
    }

    internal companion object {
        /** 自动重连的等待时间（合计约 1 分钟），用完就放弃。 */
        val RECOVERY_DELAYS_MS = longArrayOf(2_000L, 4_000L, 8_000L, 15_000L, 30_000L)

        /** 距上次失败超过这么久，说明中间已经好好放了一阵，重连次数重新算。 */
        const val RECOVERY_RESET_AFTER_MS = 2 * 60_000L

        /** 平时听直播要的窗口（3 个分片）。播放器从窗口开头放，也就是比最新的分片晚这么多秒。 */
        const val LIVE_WINDOW_SEC = 15

        /**
         * 回听最多追到「现在」之前多久。正在播的节目，radiko 的回听流只给到大约这么近；
         * 拖动 / 前进到这之后就直接听直播。
         */
        val LIVE_EDGE_MARGIN: Duration = 90.seconds

        /** 「流放完了」时离节目结尾不到这么多，就算播完；更远说明是会话中途断了。 */
        val END_TOLERANCE: Duration = 15.seconds

        /** 离节目结尾不到这么多就不建会话了：跳到这里等于播完，播完再按播放从头开始。 */
        val MIN_TIMEFREE_REMAINING: Duration = 5.seconds
    }
}

/** [PlayerViewModel] 现在想放的东西。 */
private sealed interface PlaybackTarget {
    val stationId: String

    data class Live(override val stationId: String) : PlaybackTarget

    data class Timefree(val program: ProgramEntry) : PlaybackTarget {
        override val stationId: String get() = program.stationId
    }
}

/**
 * 能不能用回听来放：已经播完并且能回听（[isReplayableAt]），
 * 或者正在播、radiko 没标记不能回听（从头「追着听」；开播还不到 [PlayerViewModel.LIVE_EDGE_MARGIN] 时没东西可追）。
 * 正在播的节目的回听标记要等播完才定下来（docs/timefree-feasibility.md 第 3 节），这里只能先信它。
 */
private fun ProgramEntry.canPlayTimefreeAt(now: Instant): Boolean {
    if (isReplayableAt(now)) return true
    val start = parseTokyoCompactTimestamp(startAt) ?: return false
    val end = parseTokyoCompactTimestamp(endAt) ?: return false
    return timefreeAvailable && now < end && start < now - PlayerViewModel.LIVE_EDGE_MARGIN
}

private fun Int.floorMod(size: Int): Int {
    if (size <= 0) {
        return 0
    }
    val result = this % size
    return if (result < 0) result + size else result
}
