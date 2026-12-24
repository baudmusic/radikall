package com.radiko.podcast

import kotlin.math.max
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** 一个播客的往期取到哪里了。 */
data class ArchiveProgress(
    val state: State = State.Idle,
    /** 翻的途中：取到了多少集。 */
    val got: Int = 0,
    /** 翻完了还差几集（刚下架的、搜不到的）。 */
    val missing: Int = 0,
) {
    enum class State { Idle, Running, Failed, Done }
}

/**
 * 一个播客的全部单集。radiko 没有公开「往前翻」的接口，但单集搜索是公开的、能一页页翻：
 * 用播客的名字去搜，这个播客的每一集都在里面（2026-12-24 抽查 40 个，全的都能取全，最大的 3014 集 61 页）。
 * 搜出来的不按日期排，还夹着别的播客，所以要翻完了才能放进列表，翻的途中只说取到了多少。
 * 和 Web 端 podcast/archive.ts 是同一套规则。
 */
class PodcastArchive(private val repository: PodcastRepository, dispatcher: CoroutineDispatcher = Dispatchers.Default) {
    private class Walk {
        /** 下一页从哪里接着；第一页是空的。 */
        var cursor = ""
        val found = LinkedHashMap<String, Episode>()
        var pages = 0

        /** 还有几处在等：都走了就停下，下次从停的地方接着翻。 */
        var holders = 0
        var running: Deferred<Unit>? = null
    }

    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val mutex = Mutex()
    private val walks = HashMap<String, Walk>()
    private val _progress = MutableStateFlow(emptyMap<String, ArchiveProgress>())

    /** 按频道。 */
    val progress: StateFlow<Map<String, ArchiveProgress>> = _progress.asStateFlow()

    private fun report(id: String, change: (ArchiveProgress) -> ArchiveProgress) = _progress.update { it + (id to change(it[id] ?: ArchiveProgress())) }

    /** 开着这个播客的页面时要一直占着；都放开了就停在手上这一页。 */
    suspend fun hold(id: String) = mutex.withLock { walks.getOrPut(id) { Walk() }.holders += 1 }
    suspend fun release(id: String) = mutex.withLock { walks[id]?.let { it.holders -= 1 } }

    /** 界面上用的：占着，返回放开的办法。 */
    fun keep(id: String): () -> Unit {
        val held = scope.launch { hold(id) }
        return {
            scope.launch {
                held.join()
                release(id)
            }
        }
    }

    /** 取全部的单集；已经在取、取完了的不重复。 */
    suspend fun load(channel: Channel) {
        val request = mutex.withLock {
            if (_progress.value[channel.id]?.state == ArchiveProgress.State.Done) return
            val walk = walks.getOrPut(channel.id) { Walk() }
            walk.running ?: scope.async {
                try {
                    walk(channel, walk)
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    report(channel.id) { it.copy(state = ArchiveProgress.State.Failed) }
                } finally {
                    mutex.withLock { walk.running = null }
                }
            }.also {
                walk.running = it
                report(channel.id) { known -> known.copy(state = ArchiveProgress.State.Running) }
            }
        }
        request.await()
    }

    private suspend fun walk(channel: Channel, walk: Walk) {
        // 名字很普通的播客会夹很多别的，多翻一些；还不全就算了。
        val most = (channel.episodeCount + PAGE - 1) / PAGE * 2 + 6
        while (mutex.withLock { walk.holders > 0 }) {
            val page = repository.episodePage(channel.title, walk.cursor, PAGE) ?: error("没能翻到往期")
            page.episodes.filter { it.channelId == channel.id }.forEach { walk.found[it.id] = it }
            walk.pages += 1
            if (walk.found.size >= channel.episodeCount || page.next == null || walk.pages >= most) {
                val all = repository.addEpisodes(channel.id, walk.found.values.toList())
                walk.found.clear()
                report(channel.id) { ArchiveProgress(ArchiveProgress.State.Done, all.size, max(0, channel.episodeCount - all.size)) }
                return
            }
            walk.cursor = page.next
            report(channel.id) { it.copy(got = walk.found.size) }
        }
        report(channel.id) { it.copy(state = ArchiveProgress.State.Idle) }
    }

    /** 接着放要用的前后几集：新的在最新 10 集里就有；老的，集数不多时把全部取来。 */
    suspend fun queueFor(episode: Episode): List<Episode>? {
        val newest = repository.episodes(episode.channelId)
        if (newest?.any { it.id == episode.id } == true) return newest
        val channel = repository.channel(episode.channelId)?.takeIf { it.episodeCount <= AUTO_LIMIT } ?: return null
        hold(channel.id)
        try {
            load(channel)
        } finally {
            kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) { release(channel.id) }
        }
        return repository.shelves.value[channel.id]
    }

    companion object {
        private const val PAGE = 50

        /** 这么多集以内（最多 4 页）才不问用户就去取。 */
        const val AUTO_LIMIT = 200
    }
}
