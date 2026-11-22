package com.radiko.ui.screens

import com.radiko.station.ProgramEntry
import kotlinx.datetime.Instant
import kotlin.time.Duration

/**
 * 回听（タイムフリー）的界面入口：可拖动的进度条、后退 15 秒 / 前进 30 秒、播出日志里歌曲旁的 ▶、
 * 节目表里点可回听的节目进入回听页、回听时右上角的「回到直播」。
 *
 * 这些入口现在都画出来了，但先关着：▶ 和后退 15 秒置灰，进度条不能拖，节目表里点可回听的节目只展开详情。
 * 第 4 步接上回听引擎后改成 true，并在 HomeScreen 里传入 [ReplayActions]。
 */
const val REPLAY_UI_ENABLED = false

/**
 * 回听入口要调用的操作，第 4 步由 PlayerViewModel 提供。
 * 只有 [REPLAY_UI_ENABLED] 打开、而且传了这个对象时，入口才能用（见 [activeReplayActions]）。
 */
class ReplayActions(
    /** 拖动进度条松手、或点歌曲旁的 ▶：从这一刻开始回听，立即播放。 */
    val seekTo: (Instant) -> Unit,
    /** 后退 15 秒 / 前进 30 秒。直播时后退 15 秒等于进入回听。 */
    val skipBy: (Duration) -> Unit,
    /** 节目表里点可回听的节目：进入回听页，停在节目开头，不自动播放。 */
    val openProgram: (ProgramEntry) -> Unit,
    /** 「回到直播」，或把进度条拖回最右边。 */
    val backToLive: () -> Unit,
)

/** 开关关着时一律当作没有回听操作，入口全部置灰。 */
internal fun ReplayActions?.activeReplayActions(): ReplayActions? = takeIf { REPLAY_UI_ENABLED }
