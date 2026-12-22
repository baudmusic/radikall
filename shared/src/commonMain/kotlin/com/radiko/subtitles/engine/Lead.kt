package com.radiko.subtitles.engine

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/*
 * 提前处理到播放位置往后多远（spec 第 6 节）：换位置后先只提前 LEAD_MIN_MS，连续听下去每听 1 分钟加 1 分钟，最多 LEAD_MAX_MS。
 * 固定提前 5 分钟的话，来回拖的人每拖一次都多转写 5 分钟。1.5 分钟够 +30 s 按钮连按两次还落在处理过的地方。
 * 和 Web 端 engine/lead.ts 一致。
 */
internal const val LEAD_MIN_MS = 90_000L
internal const val LEAD_MAX_MS = 5 * 60_000L

/** 位置变化超过预期这么多算「换位置」，连续收听从头算。播放器的 −15 s / +30 s 按钮、暂停都不算。 */
private const val JUMP_MS = 45_000L

internal fun leadFor(listenedMs: Long): Long = min(LEAD_MAX_MS, LEAD_MIN_MS + max(0, listenedMs))

/** 判成换位置的那一次：位置比推算的差了多少（正数往后），之前停了多久（暂停或在后台，没停是 0）。 */
internal class ListenReset(val deltaMs: Long, val stoppedMs: Long)

/** 这次连续听了多久（播放时间）。 */
internal class ListenTracker {
    private class Last(val position: Long, val at: Long, var frozen: Boolean)

    private var anchor: Long? = null
    private var last: Last? = null

    /** 最近一次 observe 判成了换位置就是那次的情况，否则 null（第一次 observe 不算）。 */
    var reset: ListenReset? = null
        private set

    /**
     * 报告现在的播放位置（毫秒）和现在的时间（单调时钟，毫秒），返回连续收听的时长。
     * 按上次看到的位置加上经过的时间推算现在应该在哪，差得超过 [JUMP_MS]（或者退到了起点之前）就是换了位置，从这里重新算。
     */
    fun observe(position: Long, now: Long): Long {
        val previous = last
        val expected = if (previous == null) position else previous.position + if (previous.frozen) 0 else now - previous.at
        reset = null
        val from = anchor
        if (from == null) {
            anchor = position
        } else if (abs(position - expected) > JUMP_MS || position < from) {
            reset = ListenReset(position - expected, if (previous?.frozen == true) now - previous.at else 0)
            anchor = position
        }
        last = Last(position, now, frozen = false)
        return position - (anchor ?: position)
    }

    /**
     * 暂停或 App 在后台：这段时间不按时间推算位置（暂停不算换位置）。在后台接着听超过 [JUMP_MS]，回来也算换位置、从 [LEAD_MIN_MS] 起：
     * 那段时间没在看字幕，回来多半只是看一眼。
     */
    fun pause() {
        last?.frozen = true
    }
}
