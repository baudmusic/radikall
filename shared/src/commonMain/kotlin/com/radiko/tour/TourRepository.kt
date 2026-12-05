package com.radiko.tour

import com.radiko.platform.PlatformPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/*
 * 新版导览（canvas「第七轮 · 新版导览」），和网页版 webApp/src/tour/useTour.ts 同一套规则：
 * - 欢迎页：更新后第一次打开出现一次（新装的也一样）。
 * - 小纸条：第一次走到那个地方、目标在屏幕上停稳了（1.2 秒）才出现；一次只出一张，同一次打开最多两张
 *   （「回听」那张是用户自己切进回听时出现的，不算在内）。点「知道了」、点别处、做了那个动作都会收起，以后不再出现。
 * - 播放页第一次打开时整页轻轻下沉一下（提示可以下拉收起），搜索页第一次打开时页面里有一段提示。
 * - 「设置 › 关于 › 再看一遍新版导览」全部重来。
 */

enum class TipId(val key: String) {
    Replay("replay"),
    Scrub("scrub"),
    Log("log"),
    MineHold("mineHold"),
    ;

    companion object {
        fun fromKey(key: String): TipId? = entries.firstOrNull { it.key == key }
    }
}

data class TourState(
    val welcomeSeen: Boolean = false,
    val tipsSeen: Set<TipId> = emptySet(),
    val dipSeen: Boolean = false,
    val searchHintSeen: Boolean = false,
)

class TourRepository(
    private val load: () -> String = { PlatformPreferences.getString(KEY, "") },
    private val save: (String) -> Unit = { PlatformPreferences.putString(KEY, it) },
) {
    private val _state = MutableStateFlow(decode(load()))
    val state: StateFlow<TourState> = _state.asStateFlow()

    fun closeWelcome() = change { it.copy(welcomeSeen = true) }

    fun markTip(id: TipId) = change { if (id in it.tipsSeen) it else it.copy(tipsSeen = it.tipsSeen + id) }

    fun markDip() = change { it.copy(dipSeen = true) }

    fun dismissSearchHint() = change { it.copy(searchHintSeen = true) }

    /** 设置里的「再看一遍新版导览」。 */
    fun restart() = change { TourState() }

    private fun change(transform: (TourState) -> TourState) {
        val previous = _state.value
        val next = transform(previous)
        if (next == previous) return
        _state.value = next
        save(encode(next))
    }

    companion object {
        const val KEY = "tour.v1"

        /** 「welcome;dip;search;tips=scrub,log」：一个开关一段，看过的小纸条用逗号连起来。 */
        fun encode(state: TourState): String = buildList {
            if (state.welcomeSeen) add("welcome")
            if (state.dipSeen) add("dip")
            if (state.searchHintSeen) add("search")
            if (state.tipsSeen.isNotEmpty()) add("tips=" + TipId.entries.filter { it in state.tipsSeen }.joinToString(",") { it.key })
        }.joinToString(";")

        fun decode(raw: String): TourState {
            val parts = raw.split(';').map { it.trim() }.filter { it.isNotEmpty() }
            val tips = parts.firstOrNull { it.startsWith("tips=") }
                ?.removePrefix("tips=")
                ?.split(',')
                ?.mapNotNull { TipId.fromKey(it.trim()) }
                ?.toSet()
                .orEmpty()
            return TourState(
                welcomeSeen = "welcome" in parts,
                tipsSeen = tips,
                dipSeen = "dip" in parts,
                searchHintSeen = "search" in parts,
            )
        }
    }
}

/**
 * 决定现在出哪一张小纸条（纯函数，方便测试）。
 *
 * [visible]：每张小纸条的目标现在是不是在屏幕上、四周放得下一张小纸条（页面不对时调用方直接不给）。
 * [since]：每张目标从什么时候起一直在屏幕上（毫秒），会被更新；停稳 [SETTLE_MILLIS] 才出。
 * [shownThisLaunch]：这次打开已经出过几张（「回听」那张不算）。
 */
object TourScheduler {
    const val SETTLE_MILLIS = 1_200L
    const val MAX_PER_LAUNCH = 2

    /** 同时满足条件时先出前面的。 */
    private val ORDER = listOf(TipId.Replay, TipId.Scrub, TipId.Log, TipId.MineHold)

    fun pick(
        nowMillis: Long,
        state: TourState,
        visible: Set<TipId>,
        since: MutableMap<TipId, Long>,
        shownThisLaunch: Int,
    ): TipId? {
        if (!state.welcomeSeen) return null
        for (id in ORDER) {
            val allowed = id !in state.tipsSeen && (id == TipId.Replay || shownThisLaunch < MAX_PER_LAUNCH)
            if (!allowed || id !in visible) {
                since.remove(id)
                continue
            }
            val first = since.getOrPut(id) { nowMillis }
            if (nowMillis - first >= SETTLE_MILLIS) {
                since.clear()
                return id
            }
        }
        return null
    }
}
