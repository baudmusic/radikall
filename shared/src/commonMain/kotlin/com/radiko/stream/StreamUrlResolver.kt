package com.radiko.stream

import com.radiko.device.DeviceSpoofing
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.URLBuilder
import kotlin.concurrent.Volatile

class StreamUrlResolver(
    private val httpClient: HttpClient,
) {
    private val liveFallbackUrl = "https://si-f-radiko.smartstream.ne.jp/so/playlist.m3u8"
    private val timefreeFallbackUrl = "https://tf-f-rpaa-radiko.smartstream.ne.jp/tf/playlist.m3u8"

    /**
     * 回听地址每拖动一次就要拼一次，电台的 stream XML 只在第一次取（省掉每次约 1 秒的请求）。
     * 整个换掉而不是原地改，webProxy 那边并发调用也安全；偶尔重复取一次无所谓。
     */
    @Volatile
    private var timefreePlaylistUrlCache: Map<String, String> = emptyMap()

    suspend fun getLivePlaylistUrl(stationId: String): String =
        extractPlaylistUrl(
            stationId = stationId,
            areaFree = false,
            timeFree = false,
            fallbackUrl = liveFallbackUrl,
        )

    suspend fun getTimefreePlaylistUrl(stationId: String): String =
        extractPlaylistUrl(
            stationId = stationId,
            areaFree = false,
            timeFree = true,
            fallbackUrl = timefreeFallbackUrl,
        )

    /**
     * 直播的 master 播放列表地址。
     *
     * @param windowSeconds 窗口长度（参数 `l`），15–300 都行。radiko 的媒体列表里写着 `EXT-X-START:TIME-OFFSET=0`，播放器从窗口开头放，
     * 所以窗口多长就比最新的分片晚多少：平时 15，开直播字幕时 [com.radiko.subtitles.LIVE_DELAY_SEC]。
     */
    suspend fun buildLiveStreamUrl(
        stationId: String,
        windowSeconds: Int = 15,
        connectionType: String = "b",
    ): String {
        val baseUrl = getLivePlaylistUrl(stationId)
        return URLBuilder(baseUrl).apply {
            parameters.append("station_id", stationId)
            parameters.append("lsid", DeviceSpoofing.randomHex(32))
            parameters.append("type", connectionType)
            parameters.append("l", windowSeconds.toString())
        }.buildString()
    }

    /**
     * 回听的 master 播放列表地址（docs/timefree-feasibility.md 第 2.2 节）。
     *
     * 只有 master 需要带 `X-Radiko-AuthToken` / `X-Radiko-AreaId` 请求头，后面的 medialist 和分片都不用。
     * 返回的是一个随真实时间往前滑的窗口（播放器会当成直播），所以拖动、暂停后继续，都是用新的 [seek] 重新调一次。
     *
     * @param ft 节目开始时间，东京时间 yyyyMMddHHmmss
     * @param to 节目结束时间，同上
     * @param seek 从哪个时刻开始播，同上；为 null 时从 [ft] 开始
     * @param windowSeconds 窗口长度（参数 `l`），15–300 都行。播放器用 15，才会从窗口开头（也就是 [seek]）开始放；字幕一次要几十秒。
     */
    suspend fun buildTimefreeStreamUrl(
        stationId: String,
        ft: String,
        to: String,
        seek: String? = null,
        windowSeconds: Int = 15,
        connectionType: String = "b",
    ): String {
        val baseUrl = timefreePlaylistUrlCache[stationId]
            ?: getTimefreePlaylistUrl(stationId).also {
                timefreePlaylistUrlCache = timefreePlaylistUrlCache + (stationId to it)
            }
        return URLBuilder(baseUrl).apply {
            parameters.append("station_id", stationId)
            parameters.append("start_at", ft)
            parameters.append("ft", ft)
            parameters.append("end_at", to)
            parameters.append("to", to)
            seek?.let { parameters.append("seek", it) }
            parameters.append("l", windowSeconds.toString())
            parameters.append("lsid", DeviceSpoofing.randomHex(32))
            parameters.append("type", connectionType)
        }.buildString()
    }

    private suspend fun extractPlaylistUrl(
        stationId: String,
        areaFree: Boolean,
        timeFree: Boolean,
        fallbackUrl: String,
    ): String {
        val xml = httpClient
            .get("https://radiko.jp/v3/station/stream/pc_html5/$stationId.xml")
            .bodyAsText()

        val regex = Regex(
            """<url[^>]*areafree="${if (areaFree) 1 else 0}"[^>]*timefree="${if (timeFree) 1 else 0}"[^>]*>[\s\S]*?<playlist_create_url>(.*?)</playlist_create_url>""",
        )
        return regex.find(xml)?.groupValues?.get(1)?.trim() ?: fallbackUrl
    }
}
