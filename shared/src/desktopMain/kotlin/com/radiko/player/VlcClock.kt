package com.radiko.player

import kotlin.math.abs
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/**
 * 现在放到第几毫秒。VLC 大约每秒才更新一次自己的时间，中间一直是旧值，还会来回抖 1 毫秒；
 * 只在它真的更新的那一刻对一次表，中间按真实流逝的时间推算。每次对表差几十毫秒，慢慢靠过去，不跳。
 */
internal class VlcClock(private val time: TimeSource = TimeSource.Monotonic) {
    private var reported = -1L
    private var estimate = 0.0
    private var estimatedAt: TimeMark? = null
    private var updatedAt: TimeMark? = null

    /** 声音真的响起来了。 */
    val started: Boolean get() = updatedAt != null

    /** 从这一刻开始响，VLC 自己还没报过时间。 */
    fun start() {
        estimate = 0.0
        estimatedAt = time.markNow()
        updatedAt = time.markNow()
    }

    /** [raw] 是 VLC 现在报的时间，[playing] 为 false 时表停着。还没响时返回 null。 */
    fun read(raw: Long, speed: Float = 1f, playing: Boolean = true): Long? {
        val before = estimatedAt
        val elapsed = before?.elapsedNow()?.inWholeMicroseconds?.div(1_000.0) ?: 0.0
        // 更新过了很久还没有下一次：卡住了，不再往前推。
        val stalled = updatedAt?.let { it.elapsedNow().inWholeMilliseconds > STALLED_MS } == true
        if (before != null && playing && !stalled) estimate += elapsed * speed
        estimatedAt = time.markNow()
        if (raw > 0 && abs(raw - reported) >= UPDATE_STEP_MS) {
            val first = updatedAt == null
            reported = raw
            updatedAt = time.markNow()
            val off = raw - estimate
            estimate = if (first || abs(off) > SNAP_MS) raw.toDouble() else estimate + off * BLEND
        }
        return if (started) estimate.toLong() else null
    }

    /** 拖动、暂停以后：下一次更新直接采用，不慢慢靠。 */
    fun reset() {
        reported = -1L
        updatedAt = null
        estimatedAt = null
    }

    private companion object {
        /** 变化小于这么多的是抖动，不是更新。 */
        const val UPDATE_STEP_MS = 40L
        const val SNAP_MS = 1_200.0
        const val BLEND = 0.25
        const val STALLED_MS = 2_500L
    }
}
