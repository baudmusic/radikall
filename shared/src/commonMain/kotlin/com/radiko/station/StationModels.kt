package com.radiko.station

import kotlinx.serialization.Serializable

@Serializable
data class Station(
    val id: String,
    val name: String,
    val areaIds: List<String>,
    /** 不经 radiko 的台直接放这条流：不用认证，也没有回听。radiko 的台为 null。 */
    val liveUrl: String? = null,
    val customLogoUrl: String? = null,
    /** 只有有活动的那天才列出来（见 EventStation.kt）。 */
    val eventOnly: Boolean = false,
)

val Station.logoUrl: String
    get() = customLogoUrl ?: "https://radiko.jp/v2/static/station/logo/$id/224x100.png"

@Serializable
data class Prefecture(
    val id: String,
    val name: String,
)

@Serializable
data class Region(
    val id: String,
    val name: String,
)

@Serializable
data class ProgramEntry(
    val stationId: String,
    val title: String,
    val description: String,
    val performer: String?,
    val startAt: String,
    val endAt: String,
    val info: String?,
    val imageUrl: String?,
    val url: String?,
    /** radiko 有没有标记这档节目不能回听（节目表里的 ts_in_ng ≠ 0 时为 false）。期限另算，见 program/BroadcastDay.kt。 */
    val timefreeAvailable: Boolean = true,
)

@Serializable
data class OnAirSong(
    val title: String,
    val artist: String,
    /** radiko 没有封面（给的是一张灰图）时为 null，界面自己去 iTunes 找，见 songs/SongCovers.kt。 */
    val imageUrl: String?,
    val stampDate: String,
    /** 没有封面时，购买链接里的 iTunes 编号：有它就能一次查一批。 */
    val appleId: String? = null,
)
