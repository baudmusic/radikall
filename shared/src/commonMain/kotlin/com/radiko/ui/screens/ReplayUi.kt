package com.radiko.ui.screens

import com.radiko.station.ProgramEntry
import kotlinx.datetime.Instant
import kotlin.time.Duration

/**
 * 回听（タイムフリー）的界面入口：可拖动的进度条、后退 15 秒 / 前进 30 秒、播出日志里歌曲旁的 ▶、
 * 节目表里点可回听的节目进入回听页、回听时右上角的「回到直播」。
 *
 * 关掉时入口照样画出来，但全部置灰：▶ 和后退 15 秒不能按，进度条不能拖，节目表里点可回听的节目只展开详情。
 * 需要临时下线回听时（比如 radiko 改了协议）把它改成 false。
 */
const val REPLAY_UI_ENABLED = true

/**
 * 回听入口要调用的操作，由 HomeScreen 用 PlayerViewModel 拼出来。
 * 只有 [REPLAY_UI_ENABLED] 打开、而且传了这个对象时，入口才能用（见 [activeReplayActions]）。
 */
class ReplayActions(
    /** 拖动进度条松手：在舞台上这一档里跳到这一刻，立即播放。直播时等于从这一刻开始追着听。 */
    val seekTo: (Instant) -> Unit,
    /** 后退 15 秒 / 前进 30 秒。直播时后退 15 秒等于进入回听。 */
    val skipBy: (Duration) -> Unit,
    /** 点歌曲旁的 ▶：回听这首歌所在的那一档，从这首开始，立即播放。 */
    val playFrom: (ProgramEntry, Instant) -> Unit,
    /** 节目表里点可回听的节目：进入回听页，停在节目开头，不自动播放。 */
    val openProgram: (ProgramEntry) -> Unit,
    /** 「回到直播」，或把进度条拖回最右边。 */
    val backToLive: () -> Unit,
)

/** 开关关着时一律当作没有回听操作，入口全部置灰。 */
internal fun ReplayActions?.activeReplayActions(): ReplayActions? = takeIf { REPLAY_UI_ENABLED }
