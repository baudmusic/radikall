package com.radiko.translate

import com.radiko.platform.PlatformFileStore
import com.radiko.settings.AppLanguage
import com.radiko.subtitles.Provider
import com.radiko.subtitles.SubtitleUsageRepository
import com.radiko.subtitles.engine.ProblemKind
import com.radiko.subtitles.engine.SubtitleApi
import com.radiko.subtitles.engine.problemOf
import io.ktor.client.HttpClient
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
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.datetime.Clock
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** 哪种文字、译成什么语言、原文，认出一段译文。 */
data class TextKey(val format: TextFormat, val language: AppLanguage, val source: String)

/** [texts] 是已经有的译文，[failed] 是没翻成的（页面照旧显示日文，用户可以再点一次）。 */
class TranslatedTexts internal constructor(private val texts: Map<String, String>, private val failed: Set<String>) {
    operator fun get(key: TextKey): String? = texts[key.id]
    fun failed(key: TextKey): Boolean = key.id in failed
}

/** 提示词改过以后，以前记下的译文不再用。 */
private const val EDITION = 3

/** FNV-1a 64 位散列：只用来认同一段文字，不用来保密。 */
private val TextKey.id: String
    get() {
        var hash = 0xcbf29ce484222325uL
        for (char in source) hash = (hash xor char.code.toULong()) * 0x100000001b3uL
        return "$EDITION|${language.name}|${format.tag}|${hash.toString(36)}"
    }

/**
 * 页面文字的翻译：排队、限速、记住译过的。时间轴、节目详情、人物简介、每一期的介绍共用。和 Web 端 translate/store.ts 是同一套规则。
 *
 * - 同时最多两个请求，用户点的先走；开着字幕时自动翻的只占一个。字幕永远先走：自动翻的要等字幕攒够一分钟。
 * - 限速、断网时自动翻的停一会儿再试，页面上照旧显示日文，不报错；用户点的才说明原因（[problems]）。
 * - 译文里有原文没有的名字、作品、数字就不用（[isInvented]），再翻一次还是这样就显示日文。
 * - 译文记在这台设备上，同一段文字不翻第二遍。字幕和逐字稿不走这里，不存盘。
 *
 * 所有状态只在 [main] 上改；页面收集 [texts]。
 */
class TextTranslator internal constructor(
    private val chat: Chat,
    private val usage: SubtitleUsageRepository,
    /** 播放位置往后这么久以内，字幕还缺译文。 */
    private val subtitlesNeedTurn: (Long) -> Boolean,
    private val subtitlesRunning: () -> Boolean,
    private val read: () -> String? = { PlatformFileStore.read(STORE) },
    private val write: (String) -> Unit = { PlatformFileStore.write(STORE, it) },
    private val clock: Clock = Clock.System,
    main: CoroutineDispatcher = Dispatchers.Main,
    private val background: CoroutineDispatcher = Dispatchers.Default,
) {
    internal fun interface Chat {
        suspend fun ask(provider: Provider, prompt: String, maxTokens: Int, tries: Int, onText: suspend (String) -> Unit): com.radiko.subtitles.engine.ChatResult
    }

    constructor(http: HttpClient, usage: SubtitleUsageRepository, subtitlesNeedTurn: (Long) -> Boolean, subtitlesRunning: () -> Boolean) : this(
        chat = SubtitleApi(http).let { api ->
            Chat { provider, prompt, maxTokens, tries, onText -> api.chat(provider, prompt, maxTokens, tries, TEMPERATURE, onText) }
        },
        usage = usage,
        subtitlesNeedTurn = subtitlesNeedTurn,
        subtitlesRunning = subtitlesRunning,
    )

    @Serializable
    private class Saved(val texts: Map<String, Entry> = emptyMap())

    /** 译文，和最后一次用到是哪一天。 */
    @Serializable
    private class Entry(val text: String, val day: Long)

    private class Batch(
        val provider: Provider,
        val format: TextFormat,
        val language: AppLanguage,
        /** 哪档节目、哪个人，写进提示词。 */
        val context: String,
        var sources: List<String>,
        /** 用户点了才翻的：排在自动翻的前面，出错时告诉他。 */
        var tapped: Boolean,
        val since: Long,
    ) {
        /** 还有几处要用；离开了页面、还没开始翻的就不翻了。 */
        var refs = 1
        var running = false
        var attempts = 0
    }

    private val scope = CoroutineScope(SupervisorJob() + main)
    private val entries = mutableMapOf<String, Entry>()
    private val failed = mutableSetOf<String>()
    private val jobs = mutableListOf<Batch>()
    private val _texts = MutableStateFlow(TranslatedTexts(emptyMap(), emptySet()))
    private val _problems = MutableSharedFlow<ProblemKind>(extraBufferCapacity = 4)
    private var pausedUntil = 0L

    /** 这把 key 不能用（无效、没余额）：换掉之前不再自动请求。 */
    private var blocked: Provider? = null
    private var timer: Job? = null
    private var saving: Job? = null

    val texts: StateFlow<TranslatedTexts> = _texts.asStateFlow()

    /** 用户点了翻译、没翻成的原因。 */
    internal val problems: SharedFlow<ProblemKind> = _problems.asSharedFlow()

    init {
        runCatching { read()?.let { JSON.decodeFromString<Saved>(it) } }.getOrNull()?.texts
            ?.filterKeys { it.startsWith("$EDITION|") }
            ?.let { entries.putAll(it) }
        publish()
    }

    private fun now() = clock.now().toEpochMilliseconds()
    private fun today() = now() / DAY_MS

    private fun publish() {
        _texts.value = TranslatedTexts(entries.mapValues { it.value.text }, failed.toSet())
    }

    /** 清掉这台设备上记的译文（设置里的「清除缓存」）。 */
    fun clear() {
        entries.clear()
        failed.clear()
        saving?.cancel()
        write("{}")
        publish()
    }

    /** 要这几段的译文。返回「不要了」：还没开始翻的就不翻了，已经在翻的翻完记下来。在主线程上调用。 */
    fun want(provider: Provider, format: TextFormat, language: AppLanguage, context: String, sources: List<String>, tapped: Boolean): () -> Unit {
        fun id(source: String) = TextKey(format, language, source).id
        if (tapped) {
            // 用户又点了一次：之前没翻成的、停下来的都重来。
            if (failed.removeAll(sources.map(::id).toSet())) publish()
            blocked = null
            pausedUntil = 0
        }
        if (blocked != null && blocked != provider) {
            blocked = null
            failed.clear()
        }
        touch(sources.map(::id))
        val missing = sources.distinct().filter { it.isNotBlank() && id(it) !in entries && id(it) !in failed }
        val mine = mutableListOf<Batch>()
        val rest = missing.filter { source ->
            val same = jobs.firstOrNull { it.format == format && it.language == language && source in it.sources } ?: return@filter true
            if (same !in mine) {
                same.refs++
                same.tapped = same.tapped || tapped
                mine += same
            }
            false
        }
        fun add(batch: List<String>) {
            if (batch.isEmpty()) return
            val job = Batch(provider, format, language, context, batch, tapped, now())
            jobs += job
            mine += job
        }
        var batch = mutableListOf<String>()
        for (source in rest) {
            if (batch.size >= format.items || (batch.isNotEmpty() && batch.sumOf { it.length } + source.length > format.chars)) {
                add(batch)
                batch = mutableListOf()
            }
            batch += source
        }
        add(batch)
        pump()
        var released = false
        return {
            if (!released) {
                released = true
                mine.forEach { job ->
                    job.refs--
                    if (job.refs <= 0 && !job.running) jobs -= job
                }
            }
        }
    }

    /** 又用到了：记下是今天，存不下时先删最久没用到的。 */
    private fun touch(ids: List<String>) {
        val day = today()
        var changed = false
        for (id in ids) {
            val entry = entries[id] ?: continue
            if (entry.day == day) continue
            entries[id] = Entry(entry.text, day)
            changed = true
        }
        if (changed) save()
    }

    private fun save() {
        saving?.cancel()
        saving = scope.launch {
            delay(800)
            var total = 0
            val kept = linkedMapOf<String, Entry>()
            for ((id, entry) in entries.entries.sortedByDescending { it.value.day }) {
                total += entry.text.length + id.length
                if (total > MAX_CHARS) break
                kept[id] = entry
            }
            withContext(background) { write(JSON.encodeToString(Saved(kept))) }
        }
    }

    private fun later(ms: Long) {
        timer?.cancel()
        timer = scope.launch {
            delay(ms)
            pump()
        }
    }

    private fun running() = jobs.count { it.running }

    private fun pump() {
        val now = now()
        val tapped = jobs.firstOrNull { it.tapped && !it.running }
        if (tapped != null && running() < 2) {
            if (subtitlesNeedTurn(TAPPED_LEAD_MS) && now - tapped.since < TAPPED_WAIT_MS) later(CHECK_MS) else launch(tapped)
        }
        val auto = jobs.firstOrNull { !it.tapped && !it.running } ?: return
        if (running() >= if (subtitlesRunning()) 1 else 2) return
        when {
            blocked == auto.provider -> {
                fail(auto)
                pump()
            }
            now < pausedUntil -> later(pausedUntil - now + 50)
            subtitlesNeedTurn(SUBTITLE_LEAD_MS) -> later(CHECK_MS)
            else -> {
                launch(auto)
                if (jobs.any { !it.running }) pump()
            }
        }
    }

    /** 这几段不翻了：页面照旧显示日文。 */
    private fun fail(job: Batch) {
        jobs -= job
        job.sources.forEach { failed += TextKey(job.format, job.language, it).id }
        publish()
    }

    private fun launch(job: Batch) {
        job.running = true
        job.attempts++
        scope.launch { run(job) }
    }

    private suspend fun run(job: Batch) {
        val batch = job.sources
        fun id(source: String) = TextKey(job.format, job.language, source).id
        fun apply(content: String, complete: Boolean) {
            var added = false
            for ((n, text) in parseTextLines(content, batch.size, complete)) {
                val source = batch[n - 1]
                if (id(source) in entries || isInvented(source + job.context, text)) continue
                entries[id(source)] = Entry(text, today())
                added = true
            }
            if (!added) return
            save()
            publish()
        }
        try {
            val prompt = buildTextPrompt(job.format, job.language, job.context, batch)
            val result = chat.ask(job.provider, prompt, textMaxTokens(batch), if (job.tapped) 3 else 1) { apply(it, complete = false) }
            usage.recordChat(job.provider.custom, result.usage)
            apply(result.content, complete = true)
            job.sources = batch.filter { id(it) !in entries }
            job.running = false
            // 少译了几段、或者有编造的：只补一次。
            if (job.sources.isEmpty()) jobs -= job else if (job.attempts >= 2) fail(job)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            job.running = false
            val problem = problemOf(error).kind
            val refused = problem == ProblemKind.Key || problem == ProblemKind.Balance
            if (refused) blocked = job.provider
            when {
                job.tapped -> {
                    fail(job)
                    _problems.tryEmit(problem)
                }
                refused || problem == ProblemKind.Rejected || job.attempts >= MAX_ATTEMPTS -> fail(job)
                else -> pausedUntil = now() + PAUSE_MS * job.attempts
            }
        }
        if (job.refs <= 0) jobs -= job
        pump()
    }

    private companion object {
        const val STORE = "translations_v1"
        const val DAY_MS = 86_400_000L

        /** 存的译文总共这么多字，超过时先删最久没用到的。 */
        const val MAX_CHARS = 300_000

        /** 自动翻的要等字幕领先这么多；用户点的只在下一句字幕都没翻好时才等，也不会等太久。 */
        const val SUBTITLE_LEAD_MS = 60_000L
        const val TAPPED_LEAD_MS = 10_000L
        const val TAPPED_WAIT_MS = 5_000L
        const val CHECK_MS = 1_200L
        const val PAUSE_MS = 30_000L
        const val MAX_ATTEMPTS = 3
        const val TEMPERATURE = 0.1
        val JSON = Json { ignoreUnknownKeys = true }
    }
}
