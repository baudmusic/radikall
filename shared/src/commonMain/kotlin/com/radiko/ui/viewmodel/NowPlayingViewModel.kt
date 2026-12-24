package com.radiko.ui.viewmodel

import com.radiko.program.ProgramRepository
import com.radiko.program.broadcastDayKey
import com.radiko.program.groupByBroadcastDay
import com.radiko.program.parseTokyoCompactTimestamp
import com.radiko.station.OnAirSong
import com.radiko.station.ProgramEntry
import kotlinx.datetime.Clock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.time.Duration.Companion.minutes

enum class OnAirHistoryMode {
    CURRENT_PROGRAM,
    FULL_STATION,
}

data class NowPlayingState(
    val isVisible: Boolean = false,
    val stationId: String? = null,
    val onAirSongs: List<OnAirSong> = emptyList(),
    /** 选中那个播出日的节目。 */
    val todayPrograms: List<ProgramEntry> = emptyList(),
    /** radiko 周节目表的全部节目：往前 7 个播出日、今天和之后几天。 */
    val weeklyPrograms: List<ProgramEntry> = emptyList(),
    /** 节目表里的播出日（yyyyMMdd，05:00 换日），从早到晚。 */
    val scheduleDays: List<String> = emptyList(),
    /** 选中的播出日；没有数据时为 null。默认是今天。 */
    val selectedDayKey: String? = null,
    val isLoadingSongs: Boolean = false,
    val isLoadingSchedule: Boolean = false,
    val showAllSongs: Boolean = false,
    val historyMode: OnAirHistoryMode = OnAirHistoryMode.CURRENT_PROGRAM,
    /** 完整节目表页是否打开。它叠在播放页上面，关掉后回到播放页。 */
    val isScheduleVisible: Boolean = false,
    /**
     * 已经播完的节目里播过的歌，按节目开始时刻（yyyyMMddHHmmss）存。回听的那一档、日志里往前的那几档用；
     * [onAirSongs] 只有最近几十首，几天前的节目要单独按时段取（见 [NowPlayingViewModel.loadProgramSongs]）。
     */
    val programSongs: Map<String, List<OnAirSong>> = emptyMap(),
    /** 连着听时打开的：节目表和歌都没取。 */
    val isQuiet: Boolean = false,
    /** [programSongs] 里还在取的那几档。 */
    val loadingSongs: Set<String> = emptySet(),
) {
    /** 最近的歌加上按节目取过的歌，播放页按节目时段从里面挑。 */
    val allSongs: List<OnAirSong>
        get() = if (programSongs.isEmpty()) onAirSongs else onAirSongs + programSongs.values.flatten()

    val selectedDayIndex: Int
        get() = scheduleDays.indexOf(selectedDayKey).coerceAtLeast(0)
}

class NowPlayingViewModel(
    private val programRepository: ProgramRepository,
    private val clock: Clock = Clock.System,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val _state = MutableStateFlow(NowPlayingState())
    val state: StateFlow<NowPlayingState> = _state.asStateFlow()

    private var songsRefreshJob: Job? = null
    private var scheduleRefreshJob: Job? = null

    /** 用户手动选的播出日；null 表示跟着「今天」走。换台时清掉。 */
    private var pinnedDayKey: String? = null

    /** 上一次取到周节目表的台和时刻：5 分钟内重新打开同一个台的播放页，不重新下载、解析。 */
    private var scheduleFetched: Pair<String, kotlinx.datetime.Instant>? = null

    /** [load]：连着听一个话题时为 false，十来档换来换去，用不上每个台的节目表和歌，不取。 */
    fun show(stationId: String, load: Boolean = true) {
        val stationChanged = _state.value.stationId != stationId
        if (stationChanged) pinnedDayKey = null
        _state.update { current ->
            current.copy(
                isVisible = true,
                stationId = stationId,
                onAirSongs = if (stationChanged) emptyList() else current.onAirSongs,
                weeklyPrograms = if (stationChanged) emptyList() else current.weeklyPrograms,
                programSongs = if (stationChanged) emptyMap() else current.programSongs,
                loadingSongs = if (stationChanged) emptySet() else current.loadingSongs,
                todayPrograms = if (stationChanged) emptyList() else current.todayPrograms,
                scheduleDays = if (stationChanged) emptyList() else current.scheduleDays,
                selectedDayKey = if (stationChanged) null else current.selectedDayKey,
                isQuiet = !load,
                isLoadingSongs = load,
                isLoadingSchedule = load && (stationChanged || current.weeklyPrograms.isEmpty()),
                showAllSongs = false,
            )
        }

        if (!load) {
            songsRefreshJob?.cancel()
            scheduleRefreshJob?.cancel()
            return
        }
        startSongsRefresh(stationId)
        startScheduleRefresh(stationId)
    }

    fun hide() {
        songsRefreshJob?.cancel()
        scheduleRefreshJob?.cancel()
        _state.update {
            it.copy(
                isVisible = false,
                isLoadingSongs = false,
                isLoadingSchedule = false,
                isScheduleVisible = false,
            )
        }
    }

    /** 从播放页打开完整节目表，默认显示今天（清掉之前手动选的日期）。 */
    fun showSchedule() {
        pinnedDayKey = null
        _state.update { current -> current.withSchedule(current.weeklyPrograms).copy(isScheduleVisible = true) }
    }

    /** 关掉完整节目表，回到播放页。 */
    fun hideSchedule() {
        _state.update { it.copy(isScheduleVisible = false) }
    }

    /**
     * 取 [program] 这一档播过的歌（只对已经播完的节目有意义，播完以后不会再变，取过就不再取）。
     * 回听几天前的节目时，日志和进度条刻度要用。
     */
    fun loadProgramSongs(program: ProgramEntry) {
        val stationId = _state.value.stationId ?: return
        if (program.stationId != stationId || program.startAt in _state.value.programSongs) return
        val from = parseTokyoCompactTimestamp(program.startAt) ?: return
        val to = parseTokyoCompactTimestamp(program.endAt) ?: return
        if (to > clock.now()) return
        // 先占位，避免同一档在取的过程中被重复请求。
        _state.update { it.copy(programSongs = it.programSongs + (program.startAt to emptyList()), loadingSongs = it.loadingSongs + program.startAt) }
        scope.launch {
            val songs = programRepository.fetchSongs(stationId, from, to)
            _state.update { current ->
                if (current.stationId != stationId) current
                else current.copy(programSongs = current.programSongs + (program.startAt to songs), loadingSongs = current.loadingSongs - program.startAt)
            }
        }
    }

    fun toggleShowAllSongs() {
        _state.update { it.copy(showAllSongs = !it.showAllSongs) }
    }

    fun setHistoryMode(mode: OnAirHistoryMode) {
        _state.update {
            it.copy(
                historyMode = mode,
                showAllSongs = false,
            )
        }
    }

    fun selectDay(dayIndex: Int) {
        pinnedDayKey = _state.value.scheduleDays.getOrNull(dayIndex)
        _state.update { current -> current.withSchedule(current.weeklyPrograms) }
    }

    private fun startSongsRefresh(stationId: String) {
        songsRefreshJob?.cancel()
        songsRefreshJob = scope.launch {
            while (isActive) {
                val songs = programRepository.fetchOnAirSongs(stationId, size = 50)
                _state.update { current ->
                    if (current.stationId != stationId) {
                        current
                    } else {
                        current.copy(
                            onAirSongs = songs,
                            isLoadingSongs = false,
                        )
                    }
                }
                delay(15_000L)
            }
        }
    }

    private fun startScheduleRefresh(stationId: String) {
        scheduleRefreshJob?.cancel()
        scheduleRefreshJob = scope.launch {
            // 刚取过（同一个台、不到 5 分钟、手上有数据）：先用手上的，等满 5 分钟再刷新。
            // 每次打开播放页都重新下载 1MB 的节目表，打开后马上往下拉就会撞上解析和重组。
            val fetched = scheduleFetched
            if (fetched != null && fetched.first == stationId && _state.value.weeklyPrograms.isNotEmpty()) {
                val age = clock.now() - fetched.second
                if (age < SCHEDULE_REFRESH) {
                    _state.update { if (it.stationId == stationId) it.copy(isLoadingSchedule = false) else it }
                    delay(SCHEDULE_REFRESH - age)
                }
            }
            while (isActive) {
                // 周节目表本来就是往前 7 个播出日到之后几天，正好是能回听的范围加上预告，不再过滤。
                val weeklyPrograms = programRepository.fetchWeeklyPrograms(stationId)
                // 按播出日分组也放到后台线程（几百档节目，每档要换算两次东京时间）。
                val days = withContext(Dispatchers.Default) { weeklyPrograms.groupByBroadcastDay() }
                scheduleFetched = stationId to clock.now()
                _state.update { current ->
                    if (current.stationId != stationId) {
                        current
                    } else {
                        current.withSchedule(weeklyPrograms, days).copy(isLoadingSchedule = false)
                    }
                }
                delay(SCHEDULE_REFRESH)
            }
        }
    }

    /** 按播出日分组，选中用户选的那天；没选过（或那天已经不在数据里）就选今天。 */
    private fun NowPlayingState.withSchedule(
        weeklyPrograms: List<ProgramEntry>,
        days: List<com.radiko.program.BroadcastDayPrograms> = weeklyPrograms.groupByBroadcastDay(),
    ): NowPlayingState {
        val dayKeys = days.map { it.dayKey }
        val today = broadcastDayKey(clock.now())
        val selected = pinnedDayKey?.takeIf { it in dayKeys }
            ?: today.takeIf { it in dayKeys }
            ?: dayKeys.lastOrNull()
        return copy(
            weeklyPrograms = weeklyPrograms,
            scheduleDays = dayKeys,
            selectedDayKey = selected,
            todayPrograms = days.firstOrNull { it.dayKey == selected }?.programs.orEmpty(),
        )
    }

    private companion object {
        val SCHEDULE_REFRESH = 5.minutes
    }
}
