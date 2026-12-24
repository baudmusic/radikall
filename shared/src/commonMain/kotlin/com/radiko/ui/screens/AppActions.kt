package com.radiko.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.Immutable
import com.radiko.discover.Topic
import com.radiko.library.HeardAt
import com.radiko.library.LaterItem
import com.radiko.program.ProgramLink
import com.radiko.songs.SongRef
import com.radiko.station.ProgramEntry
import com.radiko.subtitles.TranslateKind
import com.radiko.ui.theme.radikoPalette
import kotlinx.datetime.Instant
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** 要分享的那一刻：哪一档、哪个时刻，那时在放什么 / 聊什么（从节目开头分享时 [about] 为 null）。 */
@Immutable
internal data class Moment(val program: ProgramEntry, val at: Instant, val about: MomentAbout? = null)

internal sealed interface MomentAbout {
    /** 那首歌、那一段从什么时候开始。 */
    val start: Instant

    data class Song(val song: SongRef, override val start: Instant) : MomentAbout
    data class Part(val title: String, val who: String, val imageUrl: String?, override val start: Instant) : MomentAbout
}

/** 读全文的一页：节目详情、某一期的介绍、人物简介。[lines] 是日文原文，一行一段；[kind] 这一类开着自动翻译时，打开就看译文。 */
@Immutable
internal data class ReaderText(val kind: TranslateKind, val title: String, val meta: String, val lines: List<String>, val links: List<ProgramLink> = emptyList())

/** 各个页面里都可能用到、但要由主页来做的事：歌、人、分享、长按菜单在时间轴、字幕、播放页里到处要用，不一层层往下传。 */
internal class AppActions(
    /** 底下冒出一句话，几秒后自己走。 */
    val say: (String) -> Unit = {},
    /** 去设置里填 key。 */
    val openTranslateSettings: () -> Unit = {},
    val openSong: (SongRef, HeardAt?) -> Unit = { _, _ -> },
    val toggleSong: (SongRef, HeardAt?) -> Unit = { _, _ -> },
    val openPerson: (name: String, imageUrl: String?) -> Unit = { _, _ -> },
    val openMenu: (RowMenuTarget) -> Unit = {},
    val share: (Moment) -> Unit = {},
    /** 加到稍后听（已经在里面的移出去），底下出一条可以撤销的提示。 */
    val toggleLater: (LaterItem) -> Unit = {},
    /** 节目主页。 */
    val openProgram: (DetailTarget) -> Unit = {},
    val openReader: (ReaderText) -> Unit = {},
    /** 今日话题里的一个话题。 */
    val openTopic: (topic: Topic, dayKey: String, areaId: String) -> Unit = { _, _, _ -> },
    val podcasts: PodcastActions = PodcastActions(),
)

/** 歌在这一档的这个时刻播过。 */
internal fun ProgramEntry.heardAt(stamp: String): HeardAt = HeardAt(stationId, title, startAt, endAt, stamp)

internal val LocalAppActions = staticCompositionLocalOf { AppActions() }

/** 一句话的提示。[id] 变了就重新计时。 */
internal data class Notice(val id: Long, val text: String)

@Composable
internal fun BoxScope.NoticeToast(notice: Notice?, bottom: Dp, onDone: () -> Unit) {
    val palette = radikoPalette()
    var shown by remember { mutableStateOf(notice) }
    if (notice != null) shown = notice
    LaunchedEffect(notice?.id) {
        if (notice != null) {
            delay(2_600)
            onDone()
        }
    }
    AnimatedVisibility(
        visible = notice != null,
        enter = fadeIn(tween(240, easing = RadikoMotion.Ease)) + slideInVertically(tween(320, easing = RadikoMotion.Ease)) { it / 2 },
        exit = fadeOut(tween(200)),
        modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = bottom, start = 20.dp, end = 20.dp),
    ) {
        Text(
            text = shown?.text.orEmpty(),
            style = playerTextStyle(14),
            color = palette.page,
            modifier = Modifier
                .widthIn(max = 420.dp)
                .background(palette.ink, RoundedCornerShape(12.dp))
                .padding(horizontal = 16.dp, vertical = 11.dp),
        )
    }
}

/**
 * 手机的返回键一次退一层：每个打开着的菜单、整页、卡片用 [BackLayer] 登记自己，最后打开的先关。
 * MainActivity 的 BackHandler 先问这里，没有才关播放页、换分区。
 */
object BackLayers {
    private val layers = mutableListOf<() -> Unit>()
    private val _canGoBack = MutableStateFlow(false)
    val canGoBack: StateFlow<Boolean> = _canGoBack

    fun goBack() {
        layers.lastOrNull()?.invoke()
    }

    internal fun push(close: () -> Unit) {
        layers += close
        _canGoBack.value = true
    }

    internal fun remove(close: () -> Unit) {
        layers -= close
        _canGoBack.value = layers.isNotEmpty()
    }
}

@Composable
internal fun BackLayer(open: Boolean, onClose: () -> Unit) {
    val latest by rememberUpdatedState(onClose)
    if (!open) return
    DisposableEffect(Unit) {
        val close = { latest() }
        BackLayers.push(close)
        onDispose { BackLayers.remove(close) }
    }
}
