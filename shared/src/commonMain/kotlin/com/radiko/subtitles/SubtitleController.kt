package com.radiko.subtitles

import com.radiko.auth.AuthSession
import com.radiko.auth.TokenManager
import com.radiko.content.RadikoContentRepository
import com.radiko.platform.PlatformEnvironment
import com.radiko.platform.PlatformType
import com.radiko.program.ProgramRepository
import com.radiko.program.NowOnAirRepository
import com.radiko.program.parseTokyoCompactTimestamp
import com.radiko.program.programAt
import com.radiko.station.ProgramEntry
import com.radiko.station.Station
import com.radiko.stream.StreamUrlResolver
import com.radiko.subtitles.engine.EngineOptions
import com.radiko.subtitles.engine.KeyCheck
import com.radiko.subtitles.engine.LiveMaster
import com.radiko.subtitles.engine.LiveSource
import com.radiko.subtitles.engine.MasterRequest
import com.radiko.subtitles.engine.ProblemKind
import com.radiko.subtitles.engine.SelfTestResult
import com.radiko.subtitles.engine.SubtitleApi
import com.radiko.subtitles.engine.SubtitleDiagnostics
import com.radiko.subtitles.engine.SubtitleEngine
import com.radiko.subtitles.engine.SubtitleSnapshot
import com.radiko.subtitles.engine.TimefreeMaster
import com.radiko.subtitles.engine.TimefreeSource
import com.radiko.subtitles.engine.Yamnet
import com.radiko.subtitles.engine.runSelfTest
import com.radiko.ui.viewmodel.PlaybackMode
import com.radiko.ui.viewmodel.PlayerState
import io.ktor.client.HttpClient
import kotlin.concurrent.Volatile
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.datetime.Clock
import kotlinx.datetime.Instant
import org.jetbrains.compose.resources.ExperimentalResourceApi
import radiko_app.shared.generated.resources.Res

/** 有没有字幕功能：安卓和桌面有；没有原生 iOS 版（苹果用户用网页版）。 */
val subtitlesSupported: Boolean = PlatformEnvironment.platformType != PlatformType.IOS

/**
 * 什么时候开字幕引擎：打开了字幕时，
 * - 回听：自动开，按「这一档节目 + 服务设置」建一个。没有转写、翻译服务也开：用 radiko 的官方逐字稿，只显示日文；
 * - 直播：转写和翻译都有能用的服务、在播放页上点了才开（[setLive]），按「这个台 + 服务设置」建一个。
 * 任何一项不满足就停掉，换节目（直播是换台）或改设置就换一个（术语表也随之重来）。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SubtitleController internal constructor(
    private val playerState: StateFlow<PlayerState>,
    /** 直播正在放的真实播出时刻，和「晚一点播」的开关（见 PlayerViewModel）。 */
    private val livePosition: StateFlow<Instant?>,
    private val delayLive: (Boolean) -> Unit,
    private val settings: SubtitleSettingsRepository,
    private val usage: SubtitleUsageRepository,
    private val http: HttpClient,
    private val programs: ProgramRepository,
    private val nowOnAir: NowOnAirRepository,
    private val master: (Station) -> TimefreeMaster,
    private val liveMaster: (Station) -> LiveMaster,
    private val content: RadikoContentRepository,
    private val main: CoroutineDispatcher = Dispatchers.Main,
) {
    /** [program] 是回听的那一档；直播是 null。 */
    private data class Target(val station: Station, val program: ProgramEntry?, val asr: Provider?, val mt: Provider?)

    private val scope = CoroutineScope(SupervisorJob() + main)
    private val api by lazy { SubtitleApi(http) }
    private val clock = PlaybackClock()
    private val _visible = MutableStateFlow(true)

    /** App 现在看不看得见（见 [setVisible]）。 */
    val visible: StateFlow<Boolean> = _visible.asStateFlow()
    private val _live = MutableStateFlow(false)

    /**
     * 直播字幕开着没有。要在播放页上点了才开，只管这次启动：声音要跟着再晚一点，而且直播一开就是几个小时，费用一直在走。
     */
    val live: StateFlow<Boolean> = _live.asStateFlow()
    private val playerPageOpen = MutableStateFlow(false)
    private val engine = MutableStateFlow<SubtitleEngine?>(null)
    private var started = false

    /** 引擎的结果；没在跑时是 null。 */
    internal val snapshot: StateFlow<SubtitleSnapshot?> =
        engine.flatMapLatest { it?.snapshot ?: flowOf(null) }.stateIn(scope, SharingStarted.Eagerly, null)

    fun start() {
        if (started || !subtitlesSupported) return
        started = true
        scope.launch {
            combine(playerState, livePosition) { state, _ -> state }.collect { state ->
                // 直播的位置现取：换会话时它先变成 null，不能再用上面那一份旧的。
                clock.observe((state.mode as? PlaybackMode.Timefree)?.position ?: livePosition.value, state.isPlaying)
            }
        }
        // 在设置里关掉字幕、清掉 key 时，声音也回到平时的位置。
        scope.launch { combine(settings.state, _live) { current, on -> on && current.isReady }.distinctUntilChanged().collect { delayLive(it) } }
        scope.launch {
            combine(playerState.map { it.listening() }.distinctUntilChanged(), settings.state, _live) { listening, current, liveOn ->
                val providers = current.providers()
                if (listening == null || !current.enabled) null
                else if (listening.second == null && (!liveOn || !providers.ready)) null
                else Target(listening.first, listening.second, providers.asr, providers.mt)
            }.distinctUntilChanged().collectLatest { target -> if (target != null) run(target) }
        }
        scope.launch {
            settings.state.map { it.display != SubtitleDisplay.Ja }.distinctUntilChanged().collect { engine.value?.setWantsChinese(it) }
        }
    }

    /** 播放位置往后这么久以内还有没翻好的字幕：页面上别的翻译先等一等，字幕永远先走。 */
    fun needsTurn(withinMs: Long): Boolean {
        val current = snapshot.value ?: return false
        if (!current.translating || settings.state.value.display == SubtitleDisplay.Ja || !playerState.value.isPlaying) return false
        if (current.translateProblem?.kind == ProblemKind.Limit) return true
        val position = position() ?: return false
        return current.awaitsChinese(position, position + withinMs)
    }

    /** 字幕开着：它自己最多同时发两个翻译请求，页面文字少发一个。 */
    val isRunning: Boolean get() = engine.value != null

    fun retryTranslation() {
        engine.value?.retryTranslation()
    }

    /** 打开、关闭直播字幕。正在听直播时会重新接流：打开时退回去一点，关掉时回到平时的位置。 */
    fun setLive(on: Boolean) {
        if (_live.value == on) return
        // 先让播放器重新接流，再开引擎：不然引擎会拿旧的流的位置开始处理。
        delayLive(on && settings.state.value.isReady)
        clock.observe(livePosition.value, playing = false)
        _live.value = on
    }

    /** 播放页打开没有。直播时收起播放页就看不到字幕了，先停着，回来再接着转写。 */
    fun setPlayerPageOpen(open: Boolean) {
        playerPageOpen.value = open
    }

    /** App 退到后台、窗口最小化或收进托盘时传 false：看不到字幕就不转写，回来再补。 */
    fun setVisible(value: Boolean) {
        _visible.value = value
    }

    private suspend fun run(target: Target) {
        val station = target.station
        val isLive = target.program == null
        val program = target.program
            ?: liveProgramAt(station, Clock.System.now())
            // 节目表还没到：先用台名顶着。
            ?: ProgramEntry(station.id, station.name, "", null, "", "", null, null, null)
        val diag = SubtitleDiagnostics(target.asr, target.mt, "${program.stationId} ${if (isLive) "直播 " else ""}${program.startAt}–${program.endAt}「${program.title}」")
        val current = SubtitleEngine(
            options = EngineOptions(
                asr = target.asr,
                mt = target.mt,
                program = program,
                stationName = station.name,
                position = clock::now,
                loadModel = ::musicModel,
                fetchSongs = { current ->
                    val from = parseTokyoCompactTimestamp(current.startAt)
                    val to = parseTokyoCompactTimestamp(current.endAt)
                    if (from == null || to == null) emptyList() else programs.fetchSongs(current.stationId, from, to)
                },
                liveProgramAt = { ms -> liveProgramAt(station, Instant.fromEpochMilliseconds(ms)) },
                fetchTranscript = { current -> content.transcript(current.stationId, current.startAt) },
                wantsChinese = settings.state.value.display != SubtitleDisplay.Ja,
            ),
            api = api,
            source = if (isLive) LiveSource(http, liveMaster(station), diag) else TimefreeSource(program, http, master(station), diag),
            usage = usage,
            diag = diag,
        )
        engine.value = current
        current.start()
        try {
            // 换位置时播放器要重建会话，中间有一两秒不出声（转圈）：这也算在播，字幕马上从新位置开始处理。
            combine(playerState.map { it.isPlaying || it.isLoading }.distinctUntilChanged(), visible, playerPageOpen) { playing, seen, open ->
                playing to (seen && (open || !isLive))
            }
                .collect { (playing, seen) -> current.setActive(playing, seen) }
        } finally {
            engine.value = null
            current.stop()
        }
    }

    private fun liveProgramAt(station: Station, at: Instant): ProgramEntry? =
        nowOnAir.programAt(station.id, at)
            ?: playerState.value.takeIf { it.currentStation?.id == station.id }?.currentProgram?.let { listOf(it).programAt(at) }

    /** 播放器正在播的真实播出时刻（毫秒）。播放器约每秒报一次，中间按时间推算，字幕才跟得准。 */
    internal fun position(): Long? = clock.now()?.toEpochMilliseconds()

    internal suspend fun diagnosticsSummary(): List<String> = engine.value?.summary().orEmpty()
    internal suspend fun diagnosticsReport(): String? = engine.value?.report()
    internal fun note(kind: String, text: String) {
        engine.value?.note(kind, text)
    }

    // ───────────── 设置页用的 ─────────────

    internal suspend fun checkKey(key: String): KeyCheck = api.checkKey(key)

    internal suspend fun checkEndpoint(endpoint: CustomEndpoint): KeyCheck =
        api.checkEndpoint(Provider(custom = true, baseUrl = endpoint.baseUrl, apiKey = endpoint.apiKey, model = endpoint.model))

    @OptIn(ExperimentalResourceApi::class)
    internal suspend fun selfTest(asr: Provider, mt: Provider): SelfTestResult =
        runSelfTest(api, usage, asr, mt) { Res.readBytes("files/subtitles/test-ja.m4a") }

    /** 音乐识别模型（App 自带，约 4 MB）只在第一次开字幕时读一次。 */
    private var model: Yamnet? = null

    @OptIn(ExperimentalResourceApi::class)
    private suspend fun musicModel(): Yamnet = model ?: withContext(Dispatchers.Default) {
        Yamnet(Res.readBytes("files/subtitles/yamnet.tflite"))
    }.also { model = it }
}

/** 字幕打开了，转写和翻译也都有能用的服务：直播字幕要这样才能开。 */
internal val SubtitleSettings.isReady: Boolean get() = enabled && providers().ready

/** 有没有直播字幕。不经 radiko 的台（一条不断的 MP3 流）没有时间信息，做不了。 */
internal val Station.supportsLiveSubtitles: Boolean get() = liveUrl == null

/** 在听哪个台、回听哪一档（直播是 null）。做不了字幕时返回 null。 */
private fun PlayerState.listening(): Pair<Station, ProgramEntry?>? {
    val station = currentStation ?: return null
    val program = (mode as? PlaybackMode.Timefree)?.program
    return if (program != null || station.supportsLiveSubtitles) station to program else null
}

/** 用播放页同一个令牌拼直播的 master 地址，会话另开一个，不影响正在放的声音。 */
internal fun liveMaster(
    station: Station,
    tokens: TokenManager,
    urls: StreamUrlResolver,
    preferredAreaId: () -> String,
    main: CoroutineDispatcher = Dispatchers.Main,
): LiveMaster {
    var session: AuthSession? = null
    return LiveMaster { windowSeconds, renew ->
        val auth = withContext(main) {
            if (renew) session?.let { tokens.invalidate(it.areaId) }
            tokens.getSessionForStation(station, preferredAreaId())
        }
        session = auth
        MasterRequest(
            url = urls.buildLiveStreamUrl(station.id, windowSeconds = windowSeconds),
            headers = mapOf("X-Radiko-AuthToken" to auth.token, "X-Radiko-AreaId" to auth.areaId),
        )
    }
}

/** 用播放页同一个令牌（[TokenManager] 里缓存着）拼回听的 master 地址，会话另开一个，不影响正在放的声音。 */
internal fun timefreeMaster(
    station: Station,
    tokens: TokenManager,
    urls: StreamUrlResolver,
    program: () -> ProgramEntry?,
    preferredAreaId: () -> String,
    main: CoroutineDispatcher = Dispatchers.Main,
): TimefreeMaster {
    var session: AuthSession? = null
    return TimefreeMaster { seek, windowSeconds, renew ->
        val current = requireNotNull(program()) { "没有在回听" }
        val auth = withContext(main) {
            if (renew) session?.let { tokens.invalidate(it.areaId) }
            tokens.getSessionForStation(station, preferredAreaId())
        }
        session = auth
        MasterRequest(
            url = urls.buildTimefreeStreamUrl(station.id, ft = current.startAt, to = current.endAt, seek = seek, windowSeconds = windowSeconds),
            headers = mapOf("X-Radiko-AuthToken" to auth.token, "X-Radiko-AreaId" to auth.areaId),
        )
    }
}

/** 按播放器最近一次报的位置，加上之后过了多久，推算现在播到哪一刻。 */
internal class PlaybackClock(private val time: TimeSource = TimeSource.Monotonic) {
    private class Anchor(val position: Instant, val at: TimeMark, val running: Boolean)

    @Volatile
    private var anchor: Anchor? = null

    fun observe(position: Instant?, playing: Boolean) {
        val previous = anchor
        if (position == null) {
            anchor = null
        } else if (previous == null || previous.position != position || previous.running != playing) {
            anchor = Anchor(position, time.markNow(), playing)
        }
    }

    fun now(): Instant? = anchor?.let { current ->
        // 播放器卡住不再报位置时，最多往前推这么多。
        val elapsed = if (current.running) current.at.elapsedNow().coerceIn(Duration.ZERO, MAX_EXTRAPOLATION) else Duration.ZERO
        current.position + elapsed
    }

    private companion object {
        val MAX_EXTRAPOLATION = 2.seconds
    }
}
