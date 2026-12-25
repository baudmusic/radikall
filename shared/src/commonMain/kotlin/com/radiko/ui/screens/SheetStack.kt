package com.radiko.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import com.radiko.i18n.appStrings
import com.radiko.library.HeardAt
import com.radiko.songs.SongRef
import com.radiko.ui.theme.radikoPalette
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/** 弹层里的一页。[key] 相同就是同一页。 */
internal sealed interface Sheet {
    val key: String

    data class Program(val target: DetailTarget) : Sheet {
        override val key get() = "program:${target.stationId}@${target.startAt}:${target.title}"
    }

    data class Person(val name: String, val imageUrl: String?) : Sheet {
        override val key get() = "person:$name"
    }

    data class Song(val song: SongRef, val heard: HeardAt?) : Sheet {
        override val key get() = "song:${song.key}"
    }

    data class Share(val moment: Moment) : Sheet {
        override val key get() = "share:${moment.program.stationId}@${moment.at}"
    }

    data class Read(val text: ReaderText) : Sheet {
        override val key get() = "read:${text.kind}:${text.title}:${text.meta}"
    }

    data class Topic(val topic: com.radiko.discover.Topic, val dayKey: String, val areaId: String) : Sheet {
        override val key get() = "topic:${topic.id}"
    }

    data class Podcast(val channel: com.radiko.podcast.ChannelRef) : Sheet {
        override val key get() = "podcast:${channel.id}"
    }

    data class Special(val poster: com.radiko.posters.Poster) : Sheet {
        override val key get() = "special:${poster.target}"
    }

    data class Discover(val page: DiscoverPage) : Sheet {
        override val key get() = "discover:$page"
    }

    data object Songs : Sheet {
        override val key get() = "songs"
    }

    data object Later : Sheet {
        override val key get() = "later"
    }
}

/** 叠着的几页，最后一页在最上面。关掉时还记着每页滚到哪里，退回去时回到原处。 */
internal class SheetStackState {
    var pages by mutableStateOf(emptyList<Sheet>())
        private set
    private val scrolls = HashMap<String, ScrollState>()

    /** [inside]：从弹层里点进去的，叠在上面，能退回来；从页面上点的，换掉原来那张。 */
    fun open(sheet: Sheet, inside: Boolean) {
        if (pages.lastOrNull()?.key == sheet.key) return
        if (!inside) scrolls.clear()
        scrolls.remove(sheet.key)
        pages = if (inside) pages + sheet else listOf(sheet)
    }

    fun replace(old: Sheet, new: Sheet) {
        pages = pages.map { if (it === old) new else it }
    }

    fun back() {
        pages = pages.dropLast(1)
    }

    fun dismiss() {
        pages = emptyList()
    }

    fun scrollOf(sheet: Sheet): ScrollState = scrolls.getOrPut(sheet.key) { ScrollState(0) }
}

/** 弹层滑进来停稳了没有：滑动的途中到的资料等停稳了再放出来，不在半路上重排。 */
internal val LocalSheetSettled = compositionLocalOf { true }

/** 内容到了没有，能不能放出来（一打开就有的跟着一起滑上来）。 */
@Composable
internal fun rememberArrived(here: Boolean): Boolean {
    val settled = LocalSheetSettled.current
    val shown = remember { booleanArrayOf(here) }
    if (!here) shown[0] = false else if (settled) shown[0] = true
    return shown[0]
}

/** 资料齐了才一次显示，不一块一块往外冒；从 [started] 起最多等 [limitMs]，到时有什么先显示什么。变成 true 以后不再变回去。 */
@Composable
internal fun rememberReady(done: Boolean, limitMs: Long, started: Boolean = true): Boolean {
    var late by remember { mutableStateOf(false) }
    val ready = remember { booleanArrayOf(false) }
    LaunchedEffect(started) {
        if (!started) return@LaunchedEffect
        delay(limitMs)
        late = true
    }
    if (started && (done || late)) ready[0] = true
    return ready[0]
}

/**
 * 节目主页、人物、歌曲卡、分享共用的弹层：手机从下面推上来一张卡片（没有灰色遮罩，上面露出一截原来的页面），往下拉就关
 * （按住顶上那一条，或者内容已经在最顶上时在任何地方往下拉）；桌面是右边一栏（520dp）。
 * 里面能一层层点进去（节目 → 主持的人 → 另一档节目）：左上角「‹」和手机的返回键退一层，✕ 全部关掉。
 * Web 的 sections/SheetLayer.tsx 是同一套设计。
 */
@Composable
internal fun BoxScope.SheetStack(
    state: SheetStackState,
    wide: Boolean,
    topInset: Dp,
    page: @Composable ColumnScope.(Sheet) -> Unit,
) {
    val palette = radikoPalette()
    val pages = state.pages
    val open = pages.isNotEmpty()
    var shown by remember { mutableStateOf(pages) }
    if (open) shown = pages
    var settled by remember { mutableStateOf(false) }
    LaunchedEffect(open) {
        settled = false
        if (open) {
            delay(SETTLE_MS)
            settled = true
        }
    }
    // 返回键一次退一层。
    pages.forEachIndexed { index, _ -> BackLayer(true) { if (index == state.pages.lastIndex) state.back() } }
    if (open && !wide) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = state::dismiss),
        )
    }
    AnimatedVisibility(
        visible = open,
        enter = if (wide) slideInHorizontally(RadikoMotion.sheetOpen()) { it } else slideInVertically(RadikoMotion.sheetOpen()) { it },
        exit = if (wide) slideOutHorizontally(RadikoMotion.sheetClose()) { it } else slideOutVertically(RadikoMotion.sheetClose()) { it },
        modifier = Modifier.align(if (wide) Alignment.TopEnd else Alignment.BottomCenter),
    ) {
        val density = LocalDensity.current
        // 往下拉的距离。关掉时保持在拉到的位置，从那里滑出去（不先弹回顶上）。
        var pulled by remember { mutableFloatStateOf(0f) }
        LaunchedEffect(open) { if (open) pulled = 0f }
        val dismissAt = with(density) { 120.dp.toPx() }
        val settle: suspend (Float) -> Unit = { velocity ->
            if (pulled > dismissAt || velocity > 1400f) {
                state.dismiss()
            } else {
                animate(pulled, 0f, animationSpec = RadikoMotion.rise()) { value, _ -> pulled = value }
            }
        }
        // 内容滚到最顶上以后再往下拉：整张卡片跟着手指往下走；往回推先把卡片推回去，再滚内容。
        val pullToClose = remember {
            object : NestedScrollConnection {
                override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                    if (available.y < 0f && pulled > 0f) {
                        val used = maxOf(available.y, -pulled)
                        pulled += used
                        return Offset(0f, used)
                    }
                    return Offset.Zero
                }

                override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                    if (available.y > 0f && source == NestedScrollSource.UserInput) {
                        pulled += available.y
                        return Offset(0f, available.y)
                    }
                    return Offset.Zero
                }

                override suspend fun onPreFling(available: Velocity): Velocity {
                    if (pulled <= 0f) return Velocity.Zero
                    settle(available.y)
                    return available
                }
            }
        }
        val shape = if (wide) RoundedCornerShape(0.dp) else RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp)
        val current = shown.lastOrNull() ?: return@AnimatedVisibility
        val depth = shown.size
        Column(
            modifier = Modifier
                .then(
                    if (wide) {
                        Modifier.padding(top = topInset).width(520.dp).fillMaxHeight()
                    } else {
                        Modifier.statusBarsPadding().padding(top = 56.dp).widthIn(max = 600.dp).fillMaxWidth().fillMaxHeight()
                    },
                )
                .offset { IntOffset(0, pulled.roundToInt()) }
                .shadow(24.dp, shape, ambientColor = palette.shadow, spotColor = palette.shadow)
                .background(palette.page, shape)
                .then(if (wide) Modifier.border(1.dp, palette.line) else Modifier)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                .then(if (wide) Modifier else Modifier.nestedScroll(pullToClose)),
        ) {
            // 顶上一条：把手、‹、✕。手机上按住它往下拖：拖过 120dp 或往下甩就关掉，否则弹回去。
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(if (wide) 64.dp else 48.dp)
                    .then(
                        if (wide) {
                            Modifier
                        } else {
                            Modifier.draggable(
                                orientation = Orientation.Vertical,
                                state = rememberDraggableState { delta -> pulled = (pulled + delta).coerceAtLeast(0f) },
                                onDragStopped = { velocity -> settle(velocity) },
                            )
                        },
                    ),
            ) {
                if (!wide) {
                    Box(modifier = Modifier.align(Alignment.TopCenter).padding(top = 8.dp).size(36.dp, 5.dp).background(palette.lineStrong, RoundedCornerShape(3.dp)))
                }
                val top = if (wide) 16.dp else 8.dp
                val side = if (wide) 20.dp else 12.dp
                if (depth > 1) {
                    Box(modifier = Modifier.align(Alignment.TopStart).padding(top = top, start = side)) {
                        CircleActionButton(PlayerIcons.ChevronLeft, appStrings().backAction, onClick = state::back, tint = palette.ink2, size = 32.dp, iconSize = 16.dp)
                    }
                }
                Box(modifier = Modifier.align(Alignment.TopEnd).padding(top = top, end = side)) {
                    CircleActionButton(PlayerIcons.Close, appStrings().closeAction, onClick = state::dismiss, tint = palette.ink2, size = 32.dp, iconSize = 14.dp)
                }
            }
            val shift = with(density) { 28.dp.roundToPx() }
            CompositionLocalProvider(LocalSheetSettled provides settled) {
                AnimatedContent(
                    targetState = depth to current,
                    contentKey = { (_, sheet) -> sheet.key },
                    transitionSpec = {
                        val direction = if (targetState.first >= initialState.first) 1 else -1
                        (fadeIn(tween(220, delayMillis = 60, easing = RadikoMotion.Ease)) + slideInHorizontally(tween(340, easing = RadikoMotion.EaseSlide)) { shift * direction })
                            .togetherWith(fadeOut(tween(120)) + slideOutHorizontally(tween(340, easing = RadikoMotion.EaseSlide)) { -shift * direction })
                            .using(null)
                    },
                    modifier = Modifier.fillMaxWidth().weight(1f).clipToBounds(),
                    label = "sheet_page",
                ) { (_, sheet) ->
                    NoStretch {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(state.scrollOf(sheet))
                                .padding(horizontal = if (wide) 32.dp else 16.dp)
                                .navigationBarsPadding()
                                .padding(bottom = if (wide) 120.dp else 32.dp),
                        ) { page(sheet) }
                    }
                }
            }
        }
    }
}

private const val SETTLE_MS = 500L
