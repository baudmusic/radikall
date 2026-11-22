package com.radiko.station

import kotlinx.serialization.Serializable

@Serializable
data class Station(
    val id: String,
    val name: String,
    val areaIds: List<String>,
)

val Station.logoUrl: String
    get() = "https://radiko.jp/v2/static/station/logo/$id/224x100.png"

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
    val imageUrl: String?,
    val stampDate: String,
)
