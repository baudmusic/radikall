package com.radiko.subtitles

import com.radiko.auth.AuthSession
import com.radiko.auth.TokenManager
import com.radiko.platform.PlatformEnvironment
import com.radiko.platform.PlatformType
import com.radiko.program.ProgramRepository
import com.radiko.program.parseTokyoCompactTimestamp
import com.radiko.station.ProgramEntry
import com.radiko.station.Station
import com.radiko.stream.StreamUrlResolver
import com.radiko.subtitles.engine.EngineOptions
import com.radiko.subtitles.engine.KeyCheck
import com.radiko.subtitles.engine.MasterRequest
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
import kotlinx.datetime.Instant
import org.jetbrains.compose.resources.ExperimentalResourceApi
import radiko_app.shared.generated.resources.Res

/** 有没有字幕功能：安卓和桌面有；没有原生 iOS 版（苹果用户用网页版）。 */
val subtitlesSupported: Boolean = PlatformEnvironment.platformType != PlatformType.IOS

/**
 * 什么时候开字幕引擎：打开了字幕、正在回听、转写和翻译都有能用的服务时，按「这一档节目 + 服务设置」建一个；
 * 任何一项不满足就停掉，换节目或改设置就换一个（术语表也随之重来）。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SubtitleController internal constructor(
    private val playerState: StateFlow<PlayerState>,
    private val settings: SubtitleSettingsRepository,
    private val usage: SubtitleUsageRepository,
    private val http: HttpClient,
    private val programs: ProgramRepository,
    private val master: (Station) -> TimefreeMaster,
    private val main: CoroutineDispatcher = Dispatchers.Main,
) {
    private data class Target(val station: Station, val program: ProgramEntry, val asr: Provider, val mt: Provider)

    private val scope = CoroutineScope(SupervisorJob() + main)
    private val api by lazy { SubtitleApi(http) }
    private val clock = PlaybackClock()
    private val _visible = MutableStateFlow(true)

    /** App 现在看不看得见（见 [setVisible]）。 */
    val visible: StateFlow<Boolean> = _visible.asStateFlow()
    private val engine = MutableStateFlow<SubtitleEngine?>(null)
    private var started = false

    /** 引擎的结果；没在跑时是 null。 */
    internal val snapshot: StateFlow<SubtitleSnapshot?> =
        engine.flatMapLatest { it?.snapshot ?: flowOf(null) }.stateIn(scope, SharingStarted.Eagerly, null)

    fun start() {
        if (started || !subtitlesSupported) return
        started = true
        scope.launch { playerState.collect(clock::observe) }
        scope.launch {
            combine(playerState.map { it.replaying() }.distinctUntilChanged(), settings.state) { replaying, current ->
                val providers = current.providers()
                if (replaying == null || !current.enabled || providers.asr == null || providers.mt == null) null
                else Target(replaying.first, replaying.second, providers.asr, providers.mt)
            }.distinctUntilChanged().collectLatest { target -> if (target != null) run(target) }
        }
    }

    /** App 退到后台、窗口最小化或收进托盘时传 false：看不到字幕就不转写，回来再补。 */
    fun setVisible(value: Boolean) {
        _visible.value = value
    }

    private suspend fun run(target: Target) {
        val (station, program) = target
        val diag = SubtitleDiagnostics(target.asr, target.mt, "${program.stationId} ${program.startAt}–${program.endAt}「${program.title}」")
        val current = SubtitleEngine(
            options = EngineOptions(
                asr = target.asr,
                mt = target.mt,
                program = program,
                stationName = station.name,
                position = clock::now,
                loadModel = ::musicModel,
                fetchSongs = {
                    val from = parseTokyoCompactTimestamp(program.startAt)
                    val to = parseTokyoCompactTimestamp(program.endAt)
                    if (from == null || to == null) emptyList() else programs.fetchSongs(program.stationId, from, to)
                },
            ),
            api = api,
            source = TimefreeSource(program, http, master(station), diag),
            usage = usage,
            diag = diag,
        )
        engine.value = current
        current.start()
        try {
            // 换位置时播放器要重建会话，中间有一两秒不出声（转圈）：这也算在播，字幕马上从新位置开始处理。
            combine(playerState.map { it.isPlaying || it.isLoading }.distinctUntilChanged(), visible) { playing, seen -> playing to seen }
                .collect { (playing, seen) -> current.setActive(playing, seen) }
        } finally {
            engine.value = null
            current.stop()
        }
    }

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

private fun PlayerState.replaying(): Pair<Station, ProgramEntry>? {
    val program = (mode as? PlaybackMode.Timefree)?.program ?: return null
    return currentStation?.let { it to program }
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

    fun observe(state: PlayerState) {
        val position = (state.mode as? PlaybackMode.Timefree)?.position
        val previous = anchor
        if (position == null) {
            anchor = null
        } else if (previous == null || previous.position != position || previous.running != state.isPlaying) {
            anchor = Anchor(position, time.markNow(), state.isPlaying)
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
