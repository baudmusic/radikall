package com.radiko.ui.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import com.radiko.content.Chapter
import com.radiko.content.ChapterKind
import com.radiko.i18n.AppStrings
import com.radiko.station.ProgramEntry
import com.radiko.subtitles.TranslateKind
import com.radiko.translate.TextFormat
import com.radiko.ui.viewmodel.RadikoAppGraph
import kotlin.time.TimeSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

/** 译成界面语言的标题和摘要。 */
internal class ChapterText(val title: String, val summary: String)

/** 路况、新闻这几类的标题每次都一样，直接用界面文案，不花钱翻。 */
internal val Chapter.needsTranslation: Boolean get() = kind != ChapterKind.Music && !isBrief
internal val Chapter.source: String get() = "$title｜${summary.ifEmpty { "-" }}"
private val EMPTY_SUMMARY = Regex("^[-－—–]?$")

internal fun chapterText(text: String?): ChapterText? {
    if (text.isNullOrEmpty()) return null
    val at = text.indexOfFirst { it == '｜' || it == '|' }
    if (at < 0) return ChapterText(text, "")
    val summary = text.substring(at + 1).trim()
    return ChapterText(text.substring(0, at).trim(), if (EMPTY_SUMMARY.matches(summary)) "" else summary)
}

/** 正在回听的那一档的章节，和标题、摘要的译文。 */
@Stable
internal class ProgramChapters(
    /** null：没有（还没生成、这个台没有、取不到），或者还在取。 */
    val chapters: List<Chapter>?,
    val loading: Boolean,
    val translate: Translate,
    private val context: String,
    private val asked: SnapshotStateList<String>,
) {
    private fun shows(chapter: Chapter) = chapter.needsTranslation && (translate.auto(TranslateKind.Timeline) || chapter.id in asked)

    /** 要显示的译文；没有就显示日文。 */
    fun text(chapter: Chapter): ChapterText? = if (shows(chapter)) chapterText(translate.text(TextFormat.Part, chapter.source)) else null

    /** 译文在路上。 */
    fun waiting(chapter: Chapter): Boolean = shows(chapter) && translate.provider != null &&
        !translate.failed(TextFormat.Part, chapter.source) && translate.text(TextFormat.Part, chapter.source) == null

    /** 只翻这一段。 */
    fun ask(chapter: Chapter) {
        if (chapter.id !in asked) asked += chapter.id
        translate.ask(TextFormat.Part, context, listOf(chapter.source))
    }

    fun chapterAt(at: Long): Chapter? = chapters?.firstOrNull { at >= it.start && at < it.end }
}

/** 播放页推上来这段时间里不往里加东西，免得动画顿一下。 */
private const val SETTLE_MS = 520L

/**
 * [program] 的章节；为 null（直播）时不取。
 * 「时间轴摘要」开着自动翻译时整档都翻，从正在听的那段开始；关着时只翻用户点过的那几段。
 */
@Composable
internal fun rememberProgramChapters(program: ProgramEntry?, position: () -> Long? = { null }): ProgramChapters {
    val translate = rememberTranslate()
    val repository = remember { RadikoAppGraph.contentRepository }
    val openedAt = remember { TimeSource.Monotonic.markNow() }
    val key = program?.let { "${it.stationId}@${it.startAt}" }
    var chapters by remember(key) { mutableStateOf(program?.let { repository.knownChapters(it.stationId, it.startAt) }) }
    var loading by remember(key) { mutableStateOf(program != null && chapters == null) }
    val asked = remember(key) { mutableStateListOf<String>() }
    LaunchedEffect(key) {
        if (program == null || chapters != null) return@LaunchedEffect
        val found = try {
            repository.chapters(program.stationId, program.startAt)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            null
        }
        delay(SETTLE_MS - openedAt.elapsedNow().inWholeMilliseconds)
        chapters = found
        loading = false
    }
    val sources = remember(chapters) {
        val todo = chapters.orEmpty().filter { it.needsTranslation }
        val now = position()
        val from = if (now == null) 0 else todo.indexOfFirst { it.end > now }.coerceAtLeast(0)
        (todo.drop(from) + todo.take(from)).map { it.source }
    }
    val context = program?.title.orEmpty()
    WantTexts(translate, translate.auto(TranslateKind.Timeline), TextFormat.Part, context, sources)
    return remember(key, chapters, loading, translate) { ProgramChapters(chapters, loading, translate, context, asked) }
}

/** 新闻、路况每次标题都一样，用界面自己的说法。 */
internal fun chapterTitle(strings: AppStrings, chapter: Chapter, text: ChapterText?): String =
    if (chapter.isBrief) strings.partKind(chapter.kind) else text?.title ?: chapter.title

/** 「嘉宾 竹内まりや」「谈话」。 */
internal fun chapterWho(strings: AppStrings, chapter: Chapter): String = when {
    chapter.kind == ChapterKind.Music -> ""
    chapter.guest != null -> "${strings.partKind(ChapterKind.Guest)} ${chapter.guest}"
    else -> strings.partKind(chapter.kind)
}
