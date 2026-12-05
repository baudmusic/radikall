package com.radiko.tour

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import kotlinx.coroutines.flow.StateFlow

/**
 * 小纸条挂的目标。[secondary]：备用的目标（日志里节目旁的 ▶），屏幕上没有正式目标（歌旁的 ▶）时才用，文案也换一句。
 */
class TourTarget(val rect: Rect, val secondary: Boolean)

/**
 * 小纸条挂在哪、现在出哪一张。页面上的目标用 Modifier.tourAnchor 把自己在窗口里的位置报上来，
 * TourHost 每 0.3 秒问一次 [tick]；主页最外层看着每一次按下（[onPress]），按在小纸条外面就收起。
 * 放在 RadikoAppGraph 里：打开设置时主页被拿掉，「这次打开出过几张」不能跟着清零。
 */
@Stable
class TourController(private val repository: TourRepository) {
    private val anchors = mutableStateMapOf<TipId, Map<Any, TourTarget>>()

    /** 看过哪些（欢迎页、各张小纸条）。 */
    val state: StateFlow<TourState> get() = repository.state

    fun closeWelcome() = repository.closeWelcome()

    var active: TipId? by mutableStateOf(null)
        private set

    /** 正在显示的小纸条在窗口里的位置（按在它上面不算「点别处」）。 */
    var tipBounds: Rect? = null

    private var shownThisLaunch = 0
    private val since = mutableMapOf<TipId, Long>()

    fun register(id: TipId, token: Any, rect: Rect, secondary: Boolean = false) {
        val current = anchors[id].orEmpty()
        val existing = current[token]
        if (existing != null && existing.rect == rect && existing.secondary == secondary) return
        anchors[id] = current + (token to TourTarget(rect, secondary))
    }

    fun unregister(id: TipId, token: Any) {
        val current = anchors[id] ?: return
        if (token !in current) return
        anchors[id] = current - token
    }

    /**
     * 这张小纸条的目标里，在 [area] 以内、上面留出 [topMargin]、下面留出 [bottomMargin] 的：
     * 正式目标优先，备用的其次；同一种里取最靠上的。
     */
    fun targetIn(id: TipId, area: Rect, topMargin: Float, bottomMargin: Float): TourTarget? =
        anchors[id]?.values
            ?.filter { target ->
                val it = target.rect
                it.width > 0f && it.height > 0f &&
                    it.top >= area.top + topMargin && it.bottom <= area.bottom - bottomMargin &&
                    it.left >= area.left - 1f && it.right <= area.right + 1f
            }
            ?.minWithOrNull(compareBy<TourTarget>({ it.secondary }, { it.rect.top }))

    /** 用户自己做了那个动作（拖了进度条、长按了格子……）：这张以后不用再教。 */
    fun done(id: TipId) {
        repository.markTip(id)
        if (active == id) close()
    }

    /** 「知道了」、点了别处、目标不在了：收起，以后不再出。 */
    fun dismiss() {
        val id = active ?: return
        repository.markTip(id)
        close()
    }

    fun onPress(windowPosition: Offset) {
        if (active == null) return
        if (tipBounds?.contains(windowPosition) == true) return
        dismiss()
    }

    fun tick(nowMillis: Long, visible: Set<TipId>) {
        val current = active
        if (current != null) {
            if (current !in visible) dismiss()
            return
        }
        val picked = TourScheduler.pick(nowMillis, repository.state.value, visible, since, shownThisLaunch) ?: return
        if (picked != TipId.Replay) shownThisLaunch += 1
        active = picked
    }

    /** 设置里的「再看一遍新版导览」。 */
    fun restart() {
        shownThisLaunch = 0
        since.clear()
        close()
        repository.restart()
    }

    private fun close() {
        active = null
        tipBounds = null
    }
}
