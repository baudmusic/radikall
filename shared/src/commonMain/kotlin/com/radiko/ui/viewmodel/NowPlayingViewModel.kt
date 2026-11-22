package com.radiko.ui.viewmodel

import com.radiko.program.ProgramRepository
import com.radiko.program.broadcastDayKey
import com.radiko.program.groupByBroadcastDay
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
) {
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

    fun show(stationId: String) {
        val stationChanged = _state.value.stationId != stationId
        if (stationChanged) pinnedDayKey = null
        _state.update { current ->
            current.copy(
                isVisible = true,
                stationId = stationId,
                onAirSongs = if (stationChanged) emptyList() else current.onAirSongs,
                weeklyPrograms = if (stationChanged) emptyList() else current.weeklyPrograms,
                todayPrograms = if (stationChanged) emptyList() else current.todayPrograms,
                scheduleDays = if (stationChanged) emptyList() else current.scheduleDays,
                selectedDayKey = if (stationChanged) null else current.selectedDayKey,
                isLoadingSongs = true,
                isLoadingSchedule = stationChanged || current.weeklyPrograms.isEmpty(),
                showAllSongs = false,
            )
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
            while (isActive) {
                // 周节目表本来就是往前 7 个播出日到之后几天，正好是能回听的范围加上预告，不再过滤。
                val weeklyPrograms = programRepository.fetchWeeklyPrograms(stationId)
                _state.update { current ->
                    if (current.stationId != stationId) {
                        current
                    } else {
                        current.withSchedule(weeklyPrograms).copy(isLoadingSchedule = false)
                    }
                }
                delay(300_000L)
            }
        }
    }

    /** 按播出日分组，选中用户选的那天；没选过（或那天已经不在数据里）就选今天。 */
    private fun NowPlayingState.withSchedule(weeklyPrograms: List<ProgramEntry>): NowPlayingState {
        val days = weeklyPrograms.groupByBroadcastDay()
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
}
