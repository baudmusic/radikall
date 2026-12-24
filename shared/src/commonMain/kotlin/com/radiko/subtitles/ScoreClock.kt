package com.radiko.subtitles

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.min

/**
 * 五音谱自己走的表：播放器大约一秒报一次位置，这里每一帧匀速走。和播放器差一点时平滑地追上去，不跳；
 * 差得多的是拖到了别处：先淡出，换到新的地方再淡入。和 Web 端 subtitles/score/scoreClock.ts 是同一套规则。
 */
internal class ScoreClock {
    /** 画面现在画的是哪一刻（毫秒）；还不知道时是 NaN。 */
    var shown = Double.NaN
        private set

    /** 0 是全显示，1 是全淡掉。 */
    var veil = 0.0
        private set

    private var speed = 0.0
    private var leaving = false

    /** 走一帧。[at] 是播放器现在的位置，[elapsed] 是离上一帧多少毫秒。 */
    fun step(at: Double, elapsed: Double, playing: Boolean) {
        if (shown.isNaN()) {
            shown = at
            return
        }
        val next = if (playing) shown + elapsed else shown
        val gap = next - at
        if (leaving || abs(gap) > GLIDE_MS) {
            leaving = true
            speed = 0.0
            shown = next
            veil += elapsed / LEAVE_MS
            if (veil >= 1) {
                veil = 1.0
                shown = at
                leaving = false
            }
            return
        }
        veil = (veil - elapsed / ENTER_MS).coerceAtLeast(0.0)
        // 临界阻尼：起步和停下都是慢慢的，不来回晃。
        val seconds = min(200.0, elapsed) / 1_000
        val decay = exp(-RATE * seconds)
        val push = (speed + RATE * gap) * seconds
        speed = (speed - RATE * push) * decay
        shown = at + (gap + push) * decay
    }

    private companion object {
        /** 差这么多以内（radiko 一个分片 5 秒）滑过去。 */
        const val GLIDE_MS = 6_000.0
        const val RATE = 7.0
        const val LEAVE_MS = 160.0
        const val ENTER_MS = 320.0
    }
}
