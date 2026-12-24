package com.radiko.library

import com.radiko.program.tokyoCompactTimestamp
import com.radiko.ui.viewmodel.PlaybackMode
import com.radiko.ui.viewmodel.PlayerState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.datetime.Clock

/**
 * 把正在放的东西记进收听记录（「我的」→ 继续收听）。开始出声时记一条；放着的时候每 15 秒更新一次
 * （回听的位置、直播听了多久）；停下时再记一次最后的位置。
 */
class ListeningRecorder(
    private val library: LibraryRepository,
    private val clock: Clock = Clock.System,
    /** 正在连着听：一个话题里换十来档，每档几分钟，不往「继续收听」里塞。 */
    private val chaining: () -> Boolean = { false },
) {
    private var started = false

    fun start(scope: CoroutineScope, states: StateFlow<PlayerState>) {
        if (started) return
        started = true
        scope.launch {
            var currentKey: String? = null
            var sessionStart = 0L
            var lastSaved = 0L
            var lastEntry: HistoryEntry? = null
            states.collect { state ->
                val now = clock.now().toEpochMilliseconds()
                val entry = if (state.isPlaying && !chaining()) entryFor(state, now) else null
                if (entry == null) {
                    // 停了：把最后的位置、时长记下来。
                    lastEntry?.let { library.recordListen(it.copy(listenedAtMillis = now, listenedMillis = now - sessionStart)) }
                    currentKey = null
                    lastEntry = null
                    return@collect
                }
                if (entry.key != currentKey) {
                    currentKey = entry.key
                    sessionStart = now
                    lastSaved = now
                    library.recordListen(entry)
                } else if (now - lastSaved >= SAVE_EVERY_MILLIS) {
                    lastSaved = now
                    library.recordListen(entry.copy(listenedMillis = now - sessionStart))
                }
                lastEntry = entry
            }
        }
    }

    private fun entryFor(state: PlayerState, now: Long): HistoryEntry? {
        val station = state.currentStation ?: return null
        return when (val mode = state.mode) {
            is PlaybackMode.Timefree -> HistoryEntry(
                stationId = station.id,
                title = mode.program.title,
                performer = mode.program.performer.orEmpty(),
                imageUrl = mode.program.imageUrl,
                replay = true,
                programStartAt = mode.program.startAt,
                programEndAt = mode.program.endAt,
                positionAt = tokyoCompactTimestamp(mode.position),
                listenedAtMillis = now,
            )
            PlaybackMode.Live -> {
                val program = state.currentProgram
                HistoryEntry(
                    stationId = station.id,
                    title = program?.title ?: station.name,
                    performer = program?.performer.orEmpty(),
                    imageUrl = program?.imageUrl,
                    replay = false,
                    programStartAt = program?.startAt,
                    programEndAt = program?.endAt,
                    listenedAtMillis = now,
                )
            }
        }
    }

    private companion object {
        const val SAVE_EVERY_MILLIS = 15_000L
    }
}
