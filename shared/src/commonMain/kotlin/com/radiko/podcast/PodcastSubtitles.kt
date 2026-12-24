package com.radiko.podcast

import com.radiko.subtitles.Provider
import com.radiko.subtitles.SubtitleDisplay
import com.radiko.subtitles.SubtitleSettingsRepository
import com.radiko.subtitles.SubtitleUsageRepository
import com.radiko.subtitles.engine.SubtitleApi
import com.radiko.subtitles.engine.SubtitleSnapshot
import com.radiko.subtitles.providers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * 播客的字幕什么时候开：开了字幕、这一集有逐字稿、播放页打开过才取，一集一个请求。
 * 收起播放页时留着，不再往前翻；再打开接着用，不重新取、不重新翻。换一集就换一个。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class PodcastSubtitles internal constructor(
    private val player: PodcastPlayer,
    private val repository: PodcastRepository,
    private val settings: SubtitleSettingsRepository,
    private val usage: SubtitleUsageRepository,
    private val api: SubtitleApi,
    /** App 现在看不看得见。 */
    private val appVisible: StateFlow<Boolean>,
    private val scope: CoroutineScope,
) {
    private data class Target(val episode: Episode, val mt: Provider?)

    private val pageOpen = MutableStateFlow(false)

    /** 在播放页上看到过的那一集。 */
    private val seen = MutableStateFlow<String?>(null)
    private val engine = MutableStateFlow<ScriptEngine?>(null)

    internal val snapshot: StateFlow<SubtitleSnapshot?> = engine.flatMapLatest { it?.snapshot ?: flowOf(null) }.stateIn(scope, SharingStarted.Eagerly, null)

    /** 问过了，这一集没有逐字稿。 */
    val none: StateFlow<Boolean> = engine.flatMapLatest { it?.none ?: flowOf(false) }.stateIn(scope, SharingStarted.Eagerly, false)
    val isRunning: Boolean get() = engine.value != null

    fun start() {
        scope.launch {
            combine(player.state.map { it.episode?.id }.distinctUntilChanged(), pageOpen) { id, open -> id.takeIf { open } }.collect { if (it != null) seen.value = it }
        }
        scope.launch {
            combine(player.state.map { it.episode }.distinctUntilChanged { a, b -> a?.id == b?.id }, seen, settings.state) { episode, seenId, current ->
                episode?.takeIf { current.enabled && it.hasTranscript && it.id == seenId }?.let { Target(it, current.providers().mt) }
            }.distinctUntilChanged().collectLatest { if (it != null) run(it) }
        }
        scope.launch { settings.state.map { it.display != SubtitleDisplay.Ja }.distinctUntilChanged().collect { engine.value?.setWantsChinese(it) } }
    }

    private suspend fun run(target: Target) {
        val current = ScriptEngine(target.episode, target.mt, repository, api, usage, position = ::position, parent = scope)
        current.setWantsChinese(settings.state.value.display != SubtitleDisplay.Ja)
        engine.value = current
        current.start()
        try {
            combine(player.state.map { it.busy }.distinctUntilChanged(), appVisible, pageOpen) { busy, visible, open -> busy to (visible && open) }.collect { (busy, visible) ->
                current.setPlaying(busy)
                current.setVisible(visible)
            }
        } finally {
            engine.value = null
            current.stop()
        }
    }

    fun setPageOpen(open: Boolean) {
        pageOpen.value = open
    }

    /** 播到第几毫秒。 */
    fun position(): Long = (player.position() * 1000).toLong()
    fun retryTranslation() = engine.value?.retryTranslation() ?: Unit
    fun needsTurn(withinMs: Long): Boolean = engine.value?.needsTurn(withinMs) == true
    internal fun summary(): List<String> = engine.value?.summary().orEmpty()
    internal fun report(): String? = engine.value?.report()
}
