package com.radiko.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.animateTo
import androidx.compose.animation.core.tween
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.radiko.subtitles.engine.Cue
import com.radiko.ui.theme.radikoPalette
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

private const val MOVE_MS = 620

/** 现在这一句前后各画这么多句；前面按 20 句一档地裁，不会每换一句就动一次。 */
private const val AROUND = 30
private const val TRIM_STEP = 20

/** 自己往上翻看以后，这么久没动就回到现在这一句。 */
private const val RESUME_MS = 8_000L

/** 跳到别的地方以后，界面最多这么久认出现在是哪一句（见 SubtitleBoard 的 TICK_MS）。 */
private const val SEEK_SETTLE_MS = 260L

/** 大字显示什么：译文，或者（没有翻译时）日文。 */
@Immutable
internal data class LyricText(val text: String, val japanese: Boolean)

/** 几种大小（播放页里、手机整页、桌面大字幕）的字号和间距。 */
@Immutable
internal data class LyricMetrics(
    val main: Float,
    val japanese: Float,
    val gap: Dp,
    /** 现在这一句的顶边离上边缘多远（占高度的比例）。 */
    val offset: Float,
    /** 上下边缘从哪里开始淡出。 */
    val fadeTop: Float,
    val fadeBottom: Float,
    /** 桌面大字幕：每句左边写时间。 */
    val times: Boolean = false,
    /** 播放页里地方小：直播识别出来的一句可能很长，日文最多两行、译文最多三行，放大以后看全部。 */
    val clamp: Boolean = false,
)

/**
 * 字幕滚到哪里。位置不是「离顶上多少」，而是离「对准的那一句」多少（[shift]）：
 * 前面裁掉几句、插进来几句、译文到了变高，对准的那一句都不会动，不用再去补滚动位置。
 */
private class LyricScroller {
    /** 对准的那一句；null 是还没到第一句，第一句先放在靠下的位置等着。 */
    var anchor: Int? = null
    var tops: Map<Int, Int> = emptyMap()
    var ready = false

    /** 离目标位置还差多少像素；换句时先等于差的距离，再滑到 0。 */
    var shift by mutableFloatStateOf(0f)

    /** 换一次对准的句子加一，滑动从头开始。 */
    var glides by mutableIntStateOf(0)

    /** 上一次排版时正在自己翻看。 */
    private var away = false

    /** 自己翻的时候最多翻到哪里。 */
    var range = 0f..0f

    private fun baseOf(id: Int?, height: Int, offset: Float, tops: Map<Int, Int>): Float? =
        if (id == null) height * WAITING_AT else tops[id]?.let { height * offset - it }

    /** 每次排版以后调用：[next] 是新量到的每一句的位置。返回第一句该放在哪里（不含 [shift]）。 */
    fun settle(current: Int?, following: Boolean, next: Map<Int, Int>, total: Int, height: Int, offset: Float): Float {
        val target = baseOf(current, height, offset, next) ?: (height * offset)
        if (!ready) {
            ready = true
            anchor = current
        } else if (following && anchor != current) {
            val before = baseOf(anchor, height, offset, next)
            anchor = current
            val distance = if (before == null) Float.POSITIVE_INFINITY else before + shift - target
            // 自己翻远了再回来：从一屏半以外滑回来；拖到别处去的直接就位。
            shift = if (abs(distance) <= height * 1.5f) distance else if (away) distance.coerceIn(-height * 1.5f, height * 1.5f) else 0f
            glides++
        } else if (anchor != null && anchor !in next) {
            // 自己翻了很久，对准的那一句已经裁掉了：换成还在的一句，画面不动。
            val kept = next.keys.firstOrNull { it in tops }
            if (kept != null) shift += (tops.getValue(kept) - tops.getValue(anchor!!)).toFloat()
            anchor = kept ?: current
        }
        away = !following
        tops = next
        val base = baseOf(anchor, height, offset, next) ?: target
        // 最上面一句不低于现在这一句的位置，最下面一句不高过它。
        range = min(0f, height * offset - (total + base) + height * 0.3f)..max(0f, height * offset - base)
        return base
    }

    companion object {
        const val WAITING_AT = 0.6f
    }
}

/**
 * 像歌词一样往上走的字幕：现在这一句是墨色大字，前后的淡一点；换句时整体平滑上移。
 * [scrollable] 时可以自己翻，点一句就从那句听；翻走以后出现「回到现在」。
 * 每一句各自一层，滑动时只挪位置，不重新排版、不重画字。
 */
@Composable
internal fun LyricFlow(
    cues: List<Cue>,
    /** 现在这一句；-1 是还没到第一句。 */
    currentIndex: Int,
    mainText: (Cue, Boolean) -> LyricText,
    showJapanese: Boolean,
    metrics: LyricMetrics,
    scrollable: Boolean,
    clockOf: (Long) -> String,
    onSeek: ((Cue) -> Unit)?,
    backLabel: String,
    modifier: Modifier = Modifier,
) {
    val palette = radikoPalette()
    val scroller = remember { LyricScroller() }
    var following by remember { mutableStateOf(true) }
    var touches by remember { mutableIntStateOf(0) }
    var returning by remember { mutableIntStateOf(0) }
    val from = max(0, max(0, currentIndex - AROUND) / TRIM_STEP * TRIM_STEP)
    val shown = cues.subList(from.coerceAtMost(cues.size), min(cues.size, max(0, currentIndex) + AROUND))
    val currentId = cues.getOrNull(currentIndex)?.id

    LaunchedEffect(scroller) {
        // 自己翻的时候停掉正在滑的；回到跟随时从翻到的地方滑回去。
        snapshotFlow { if (following) scroller.glides else -1 }.collectLatest { glide ->
            if (glide >= 0 && scroller.shift != 0f) {
                AnimationState(scroller.shift).animateTo(0f, tween(MOVE_MS, easing = RadikoMotion.EaseSlide)) { scroller.shift = value }
            }
        }
    }
    // 自己翻的时候停下跟随，过一会没动再回去。
    LaunchedEffect(touches) {
        if (following) return@LaunchedEffect
        delay(RESUME_MS)
        following = true
    }
    // 点了一句从那里听：等「现在这一句」换过去了再跟，不先往原来那句滑一下。
    LaunchedEffect(returning) {
        if (returning == 0) return@LaunchedEffect
        delay(SEEK_SETTLE_MS)
        following = true
    }
    val scrollState = remember(scroller) {
        ScrollableState { delta ->
            val before = scroller.shift
            following = false
            touches++
            scroller.shift = (before + delta).coerceIn(min(before, scroller.range.start), max(before, scroller.range.endInclusive))
            // 翻到头了也算自己用掉，不带着整页走。
            delta
        }
    }

    Box(modifier = modifier) {
        Layout(
            modifier = Modifier
                .fillMaxSize()
                .clipToBounds()
                .edgeFade(palette.page, metrics.fadeTop, metrics.fadeBottom)
                .then(if (scrollable) Modifier.scrollable(scrollState, Orientation.Vertical) else Modifier),
            content = {
                shown.forEach { cue ->
                    key(cue.id) {
                        val current = cue.id == currentId
                        LyricLine(
                            cue = cue,
                            current = current,
                            main = mainText(cue, current),
                            showJapanese = showJapanese,
                            metrics = metrics,
                            time = if (metrics.times) clockOf(cue.start) else null,
                            onClick = onSeek?.takeIf { scrollable }?.let { seek ->
                                {
                                    returning++
                                    seek(cue)
                                }
                            },
                            modifier = Modifier.layoutId(cue.id),
                        )
                    }
                }
            },
        ) { measurables, constraints ->
            val width = constraints.maxWidth
            val height = constraints.maxHeight
            val lines = measurables.map { it.layoutId as Int to it.measure(Constraints(maxWidth = width)) }
            val tops = LinkedHashMap<Int, Int>(lines.size)
            var total = 0
            lines.forEach { (id, line) ->
                tops[id] = total
                total += line.height
            }
            // 点了「回到现在」要马上重新对准现在这一句：翻看的时候它已经往后走了几句。
            val follow = following
            // 滑动的每一帧只重新摆位置，不重新量：这里读 shift 不算数。
            val base = Snapshot.withoutReadObservation { scroller.settle(currentId, follow, tops, total, height, metrics.offset) }
            layout(width, height) {
                val start = (base + scroller.shift).roundToInt()
                lines.forEach { (id, line) ->
                    val y = start + tops.getValue(id)
                    // 离得远的不用画。
                    if (y > -height && y < height * 2) line.placeWithLayer(0, y)
                }
            }
        }
        if (!following && scrollable) {
            val interaction = remember { MutableInteractionSource() }
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 14.dp)
                    .height(36.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(palette.page)
                    .border(1.dp, palette.lineStrong, RoundedCornerShape(18.dp))
                    .hoverIfSupported(interaction)
                    .clickable(interactionSource = interaction, indication = null, role = Role.Button) { following = true }
                    .padding(horizontal = 20.dp),
                contentAlignment = Alignment.Center,
            ) { Text(backLabel, style = playerTextStyle(13, FontWeight.SemiBold), color = palette.info) }
        }
    }
}

@Composable
private fun LyricLine(
    cue: Cue,
    current: Boolean,
    main: LyricText,
    showJapanese: Boolean,
    metrics: LyricMetrics,
    time: String?,
    onClick: (() -> Unit)?,
    modifier: Modifier,
) {
    val palette = radikoPalette()
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    // 前后的句子淡一点：不用透明度，直接用和底色混出来的颜色，换句时只过渡颜色，不重新排版。
    val share = if (current) 1f else if (hovered && onClick != null) 0.72f else 0.36f
    val ink = animateColorAsState(lerp(palette.page, palette.ink, share), tween(420, easing = RadikoMotion.Ease), label = "lyric_ink")
    val ink2 = animateColorAsState(lerp(palette.page, palette.ink2, share), tween(420, easing = RadikoMotion.Ease), label = "lyric_ink2")
    Box(
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (onClick == null) Modifier
                else Modifier.hoverIfSupported(interaction).clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick),
            )
            .padding(bottom = metrics.gap),
    ) {
        if (time != null) Text(time, style = playerTextStyle(13), color = palette.ink2, modifier = Modifier.padding(start = 14.dp, top = 3.dp))
        Column(modifier = Modifier.fillMaxWidth().padding(start = if (time != null) 104.dp else 0.dp)) {
            if (showJapanese && !main.japanese) {
                BasicText(
                    text = cue.ja,
                    style = playerTextStyle(metrics.japanese.sp, lineHeight = 1.55f),
                    color = { ink2.value },
                    maxLines = if (metrics.clamp) 2 else Int.MAX_VALUE,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            // 用日文顶上时小一号：日文比译文长。译文比日文晚到一点：到了淡入，不突然冒出来。
            BasicText(
                text = main.text,
                style = playerTextStyle((metrics.main * if (main.japanese) 0.88f else 1f).sp, FontWeight.SemiBold, lineHeight = 1.42f).copy(lineBreak = LineBreak.Heading),
                color = { ink.value },
                maxLines = if (metrics.clamp) 3 else Int.MAX_VALUE,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp).fadeInOnChange(if (main.japanese) "ja" else if (cue.zh != null) "zh" else "wait"),
            )
        }
    }
}

/** 上下边缘淡进底色里。底色是纯色，盖两条渐变就行，不用整块另开一层。 */
private fun Modifier.edgeFade(page: Color, top: Float, bottom: Float): Modifier = drawWithContent {
    drawContent()
    val clear = page.copy(alpha = 0f)
    val up = size.height * top
    val down = size.height * bottom
    if (up > 0f) drawRect(Brush.verticalGradient(listOf(page, clear), startY = 0f, endY = up), size = Size(size.width, up))
    if (down < size.height) drawRect(Brush.verticalGradient(listOf(clear, page), startY = down, endY = size.height), topLeft = Offset(0f, down), size = Size(size.width, size.height - down))
}
