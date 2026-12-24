package com.radiko.discover

import com.radiko.content.RadikoContentRepository
import com.radiko.platform.PlatformFileStore
import com.radiko.search.PopularProgram
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.datetime.Clock
import kotlinx.datetime.Instant
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * 飙升榜：radiko 官方的「正在升」的 15 档，全国一份。只给名次，不给涨了多少。
 * 一次就带齐每一档的资料，点开看点时每档再要一个请求。和 Web 端 discover/trend.ts 是同一套规则。
 */
class TrendRepository(
    private val content: RadikoContentRepository,
    private val clock: Clock = Clock.System,
    private val read: () -> String? = { PlatformFileStore.read(STORE) },
    private val write: (String) -> Unit = { PlatformFileStore.write(STORE, it) },
    dispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    @Serializable
    private data class Item(val stationId: String, val title: String, val performer: String, val startAt: String, val endAt: String, val imageUrl: String?)

    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val _programs = MutableStateFlow(emptyList<PopularProgram>())

    /** 上次取到的存在本机：下次打开先显示它，新的到了再换（一样就不动）。 */
    val programs: StateFlow<List<PopularProgram>> = _programs.asStateFlow()

    private var restored = false
    private var fetchedAt = Instant.DISTANT_PAST
    private var running: Job? = null

    /** 打开发现页时看一次要不要更新。 */
    fun refresh() {
        if (running?.isActive == true || restored && clock.now() - fetchedAt < FRESH) return
        running = scope.launch {
            if (!restored) {
                restored = true
                val stored = runCatching { read()?.let { json.decodeFromString(ListSerializer(Item.serializer()), it) } }.getOrNull().orEmpty()
                if (_programs.value.isEmpty()) _programs.value = stored.map { PopularProgram(it.stationId, it.title, it.performer, it.startAt, it.endAt, it.imageUrl) }
            }
            val fresh = try {
                content.trend()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                emptyList()
            }
            if (fresh.isEmpty()) return@launch
            fetchedAt = clock.now()
            if (fresh == _programs.value) return@launch
            _programs.value = fresh
            runCatching { write(json.encodeToString(ListSerializer(Item.serializer()), fresh.map { Item(it.stationId, it.title, it.performer, it.startAt, it.endAt, it.imageUrl) })) }
        }
    }

    private companion object {
        const val STORE = "trend"
        val FRESH = 30.minutes
        val json = Json { ignoreUnknownKeys = true }
    }
}
