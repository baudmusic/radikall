package com.radiko.podcast

import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.datetime.Clock

/**
 * 收藏的播客有没有新的一集：一个播客问 radiko 一次，几小时内不重复。
 * 打开「我的」时查所有收藏的；平时 App 开着，只查开了提醒的那几个。和 Web 端 podcast/updates.ts 是同一套规则。
 */
class PodcastUpdates(private val library: PodcastLibrary, private val repository: PodcastRepository, private val clock: Clock = Clock.System) {
    private val mutex = Mutex()
    private val _found = MutableSharedFlow<NewEpisode>(extraBufferCapacity = 16)

    /** 开着提醒的播客有新的一集。 */
    val found: SharedFlow<NewEpisode> = _found.asSharedFlow()

    /** App 开着时一直跑：有开了提醒的，每半小时看一次谁到时间了。 */
    suspend fun run() {
        library.state.map { state -> state.saved.any { it.alerts } }.distinctUntilChanged().collectLatest { alerts ->
            while (alerts) {
                check { it.alerts }
                delay(LOOK_EVERY)
            }
        }
    }

    suspend fun checkAll() = check { true }

    /** 另一次还在查时等它查完，剩下没到时间的自然就不用再问。 */
    private suspend fun check(wanted: (SavedPodcast) -> Boolean) = mutex.withLock {
        val now = clock.now().toEpochMilliseconds()
        val due = library.state.value.saved.filter { wanted(it) && now - it.checkedAt >= CHECK_EVERY.inWholeMilliseconds }
        val gate = Semaphore(AT_ONCE)
        coroutineScope { due.map { podcast -> async { gate.withPermit { look(podcast, now) } } }.awaitAll() }
    }

    private suspend fun look(podcast: SavedPodcast, now: Long) {
        val episode = try {
            repository.latestEpisode(podcast.id)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            // 没问到：过一会儿再试。
            library.noteLatest(podcast.id, null, now - (CHECK_EVERY - RETRY).inWholeMilliseconds)
            return
        }
        library.noteLatest(podcast.id, episode, now)
        val known = maxOf(podcast.newSince, podcast.latest?.publishedAt ?: 0)
        if (episode != null && podcast.alerts && episode.publishedAt > known && episode.id !in library.state.value.heard) _found.tryEmit(NewEpisode(podcast, episode))
    }

    private companion object {
        val CHECK_EVERY = 3.hours
        val RETRY = 10.minutes
        val LOOK_EVERY = 30.minutes
        const val AT_ONCE = 4
    }
}
