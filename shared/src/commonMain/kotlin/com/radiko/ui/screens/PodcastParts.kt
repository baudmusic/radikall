package com.radiko.ui.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.radiko.content.Chapter
import com.radiko.i18n.AppStrings
import com.radiko.i18n.PodcastStrings
import com.radiko.i18n.appStrings
import com.radiko.i18n.podcastStrings
import com.radiko.podcast.Channel
import com.radiko.podcast.Episode
import com.radiko.program.broadcastDayKey
import com.radiko.program.tokyoCompactTimestamp
import com.radiko.subtitles.TranslateKind
import com.radiko.translate.TextFormat
import com.radiko.ui.theme.NipponColors
import com.radiko.ui.theme.RadikoPalette
import com.radiko.ui.theme.radikoPalette
import com.radiko.ui.viewmodel.RadikoAppGraph
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.days
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.datetime.Instant

/** 播客的舞台和播放条：墨色（直播是瑠璃，回听是韓紅花）。深色模式比页面再深一点，描一圈细边。Web 端是 podcast/podcast.css。 */
internal fun RadikoPalette.podcastColors() = HeroColors(
    background = if (isDark) Color(0xFF0A0A0A) else NipponColors.Sumi,
    ink = NipponColors.Gofun,
    ink2 = NipponColors.Gofun.copy(alpha = 0.78f),
    panel = NipponColors.Gofun.copy(alpha = 0.10f),
    border = if (isDark) NipponColors.Gofun.copy(alpha = 0.16f) else Color.Transparent,
    trackAvailable = NipponColors.Gofun.copy(alpha = 0.45f),
    trackUnavailable = NipponColors.Gofun.copy(alpha = 0.18f),
    playBackground = NipponColors.Gofun,
    playContent = NipponColors.Sumi,
    replay = replay,
    onStage = true,
)

/** 27:36；超过一小时也按分钟写（61:07），和 radiko 的章节一样。 */
internal fun elapsed(seconds: Double): String {
    val whole = max(0, floor(seconds).toInt())
    return "${whole / 60}:${(whole % 60).toString().padStart(2, '0')}"
}

internal fun wholeMinutes(seconds: Double): Int = max(1, (seconds / 60).roundToInt())
internal fun wholeMinutes(seconds: Int): Int = wholeMinutes(seconds.toDouble())

// ───────────── 日期 ─────────────

private fun monthDay(day: String) = "${day.substring(4, 6).toInt()}/${day.substring(6, 8)}"
internal fun AppStrings.dayLabelOf(day: String): String = dayKeyDate(day)?.let { monthDayWeekday(it.monthNumber, it.dayOfMonth, it.dayOfWeek) }.orEmpty()
private fun tokyoDay(at: Instant) = tokyoCompactTimestamp(at).take(8)

/** 隔了大半年的要写上哪一年。 */
internal fun isLongAgo(day: String, now: Instant): Boolean = day < tokyoDay(now - 300.days)

/** 12/21；隔了大半年的是 2025/12/21。 */
internal fun shortDay(day: String, now: Instant): String = if (isLongAgo(day, now)) "${day.take(4)}/${monthDay(day)}" else monthDay(day)

/** 今天、昨天、12/21。 */
internal fun relativeDay(copy: PodcastStrings, day: String, now: Instant): String = when (day) {
    tokyoDay(now) -> copy.today
    tokyoDay(now - 1.days) -> copy.yesterday
    else -> shortDay(day, now)
}

/** 「11 集 · 昨天更新」。 */
internal fun channelFacts(copy: PodcastStrings, channel: Channel, now: Instant): String = listOfNotNull(
    copy.episodes(channel.episodeCount).takeIf { channel.episodeCount > 0 },
    channel.updatedAt?.let { copy.updated(relativeDay(copy, tokyoDay(it), now)) },
).joinToString(" · ")

/** 每一集的日期那一栏：播出日是今天的写「今天」。 */
internal fun episodeDate(strings: AppStrings, day: String, now: Instant): String = if (day == broadcastDayKey(now)) strings.todayLabel else shortDay(day, now)

// ───────────── 一集叫什么 ─────────────

internal class EpisodeName(val text: String, /** 是日文原文（没翻、不用翻）。 */ val japanese: Boolean)

/** 单集的名字：有译文用译文；标题里什么都没写的用看点当标题，取到了界面跟着换。 */
@Stable
internal class EpisodeNames(private val copy: PodcastStrings, private val strings: AppStrings, val translate: Translate, private val chapters: State<Map<String, List<Chapter>>>) {
    /** 没有标题的用 radiko 挑的第一段看点；章节还没取、没有时为 null。 */
    private fun headline(episode: Episode): String? {
        val parts = chapters.value[episode.id] ?: RadikoAppGraph.podcastRepository.knownParts(episode.id) ?: return null
        val spoken = parts.filterNot { it.isBrief }
        return (spoken.firstOrNull { it.highlight } ?: spoken.firstOrNull())?.title
    }

    /** 要翻译的标题；只写了嘉宾、什么都没写的为 null。 */
    fun source(episode: Episode): String? = if (episode.title.guest != null) null else episode.title.text.ifEmpty { null } ?: headline(episode)

    /** 只写了嘉宾的是「嘉宾 花澤香菜」，[plain] 时只写名字；什么都没写、看点也没有的写「12/8 周二那一集」。 */
    fun of(episode: Episode, plain: Boolean = false, kind: TranslateKind = TranslateKind.Episode): EpisodeName {
        episode.title.guest?.let { return EpisodeName(if (plain) it else copy.guest(it), false) }
        val source = source(episode) ?: return EpisodeName(copy.untitled(strings.dayLabelOf(episode.day)), false)
        val translated = if (translate.auto(kind)) translate.text(TextFormat.Text, source) else null
        return EpisodeName(translated ?: source, translated == null)
    }
}

@Composable
internal fun rememberEpisodeNames(): EpisodeNames {
    val copy = podcastStrings()
    val strings = appStrings()
    val translate = rememberTranslate()
    val chapters = RadikoAppGraph.podcastRepository.chapters.collectAsState()
    return remember(copy, strings, translate, chapters) { EpisodeNames(copy, strings, translate, chapters) }
}

/** 没有标题的一集停在眼前时，取一次章节，用看点当标题；飞快滑过去的不取。 */
@Composable
internal fun Modifier.wantHeadline(episode: Episode): Modifier {
    val repository = RadikoAppGraph.podcastRepository
    if (!episode.isUntitled || !episode.hasChapters) return this
    var visible by remember(episode.id) { mutableStateOf(false) }
    LaunchedEffect(episode.id, visible) {
        if (!visible || repository.knownParts(episode.id) != null) return@LaunchedEffect
        delay(HEADLINE_SETTLE_MS)
        try {
            repository.chapters(episode.id)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            // 取不到就写日期。
        }
    }
    return onGloballyPositioned { visible = !it.boundsInWindow().isEmpty }
}

private const val HEADLINE_SETTLE_MS = 350L

/** 取一样东西：记着的马上有；没有的去取。[Loaded.done] 是问过了，这时 [Loaded.value] 为 null 就是没有、取不到。 */
internal class Loaded<T>(val value: T?, val done: Boolean)

@Composable
internal fun <T : Any> rememberLoaded(key: Any?, known: () -> T?, load: suspend () -> T?): Loaded<T> {
    var state by remember(key) { mutableStateOf(known()?.let { Loaded<T>(it, true) } ?: Loaded<T>(null, false)) }
    LaunchedEffect(key) {
        if (key == null || state.value != null) return@LaunchedEffect
        val found = try {
            load()
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            null
        }
        state = Loaded(found, true)
    }
    return state
}

/** 正在放（停着）的是不是这一集、在不在放：只取这一点，位置每秒变也不用跟着重画。 */
internal class PodcastNow(val episodeId: String?, val channelId: String?, val busy: Boolean) {
    override fun equals(other: Any?) = other is PodcastNow && other.episodeId == episodeId && other.channelId == channelId && other.busy == busy
    override fun hashCode() = episodeId.hashCode() * 31 + busy.hashCode()
}

@Composable
internal fun rememberPodcastNow(): PodcastNow {
    val player = RadikoAppGraph.podcastPlayer
    val flow = remember(player) { player.state.map { PodcastNow(it.episode?.id, it.episode?.channelId, it.busy) }.distinctUntilChanged() }
    return flow.collectAsState(player.state.value.let { PodcastNow(it.episode?.id, it.episode?.channelId, it.busy) }).value
}

// ───────────── 画的 ─────────────

/** 播客的方图。 */
@Composable
internal fun PodcastCover(url: String?, size: Dp, modifier: Modifier = Modifier, corner: Dp = 8.dp, framed: Boolean = true) {
    val shape = RoundedCornerShape(corner)
    Box(modifier.size(size).clip(shape).then(if (framed) Modifier.border(1.dp, radikoPalette().line, shape) else Modifier)) {
        if (url != null) AsyncImage(url, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
    }
}

/** 满格是这么长的一集：一条线的长短就是这一集的长短。 */
private const val FULL_SEC = 90 * 60f

/**
 * 一集的长短和听到哪里：线越长这一集越长，红的是听过的，听完了的整条变灰。
 * 知道章节时（展开的那一集）在每一段之间断开。
 */
@Composable
internal fun LengthLine(duration: Int, heard: Float, modifier: Modifier = Modifier, chapters: List<Chapter>? = null) {
    val palette = radikoPalette()
    val shown by animateFloatAsState(heard, tween(600, easing = RadikoMotion.Ease), label = "heard")
    val color = if (heard >= 1f) palette.ink.copy(alpha = 0.42f) else palette.accent
    Spacer(
        modifier.fillMaxWidth().height(3.dp).drawBehind {
            val whole = size.width * (duration / FULL_SEC).coerceAtMost(1f)
            val corner = CornerRadius(2.dp.toPx())
            val total = chapters?.lastOrNull()?.end?.toFloat()
            if (chapters == null || chapters.size < 2 || total == null || total <= 0f) {
                drawRoundRect(palette.lineStrong, Offset.Zero, Size(whole, size.height), corner)
                if (shown > 0f) drawRoundRect(color, Offset.Zero, Size(whole * shown.coerceAtMost(1f), size.height), corner)
                return@drawBehind
            }
            val gap = 2.dp.toPx()
            val room = whole - gap * (chapters.size - 1)
            val lengths = chapters.map { max(1f, (it.end - it.start).toFloat()) }
            val sum = lengths.sum()
            var x = 0f
            chapters.forEachIndexed { index, chapter ->
                val width = room * lengths[index] / sum
                drawRect(palette.lineStrong, Offset(x, 0f), Size(width, size.height))
                val part = ((shown * total - chapter.start) / lengths[index]).coerceIn(0f, 1f)
                if (part > 0f) drawRect(color, Offset(x, 0f), Size(width * part, size.height))
                x += width + gap
            }
        },
    )
}

/** 很多行时先画头几行，剩下的一帧加几行，不把一整帧占满。返回现在能画几行。 */
@Composable
internal fun rememberGrowing(key: Any?, count: Int, first: Int = 10, step: Int = 3): Int {
    var allowed by remember(key) { mutableIntStateOf(first) }
    LaunchedEffect(key, count) {
        while (allowed < count) {
            withFrameNanos { }
            allowed += step
        }
    }
    return allowed.coerceAtMost(count)
}

/** 列表快到底了就叫一声。[reach]：离屏幕底边还有这么远就算。 */
@Composable
internal fun NearEnd(reach: Dp, onNear: () -> Unit) {
    var near by remember { mutableStateOf(false) }
    val latest by rememberUpdatedState(onNear)
    val margin = with(LocalDensity.current) { reach.toPx() }
    LaunchedEffect(near) { if (near) latest() }
    Spacer(
        Modifier.fillMaxWidth().height(1.dp).onGloballyPositioned {
            near = it.positionInRoot().y < it.findRootCoordinates().size.height + margin
        },
    )
}
