package com.radiko.ui.viewmodel

import com.radiko.auth.AuthSession
import com.radiko.auth.TokenManager
import com.radiko.program.NowOnAirRepository
import com.radiko.program.ProgramRepository
import com.radiko.settings.AppSettings
import com.radiko.settings.SettingsRepository
import com.radiko.station.ProgramEntry
import com.radiko.station.Station
import com.radiko.stream.StreamUrlResolver
import kotlinx.coroutines.flow.StateFlow

/**
 * [PlayerViewModel] 建播放会话要用到的网络操作：认证、拼播放地址、查当前节目。
 * 抽出来是为了测试时换成不联网的假实现；正式环境用 [RadikoPlaybackSessionSource]。
 */
internal interface PlaybackSessionSource {
    suspend fun authSession(station: Station, preferredAreaId: String): AuthSession

    /** 丢掉这个地区缓存的令牌，下次重新认证。 */
    fun invalidateSession(areaId: String)

    /** [windowSeconds]：比最新的分片晚多少秒开始播。 */
    suspend fun liveStreamUrl(stationId: String, windowSeconds: Int): String

    /** [ft]、[to]、[seek] 都是东京时间 yyyyMMddHHmmss。 */
    suspend fun timefreeStreamUrl(stationId: String, ft: String, to: String, seek: String): String

    /** 这个台现在正在播的节目；取不到时返回 null 或抛异常都行，ViewModel 会兜住。 */
    suspend fun currentProgram(station: Station, areaId: String?): ProgramEntry?
}

internal class RadikoPlaybackSessionSource(
    private val tokenManager: TokenManager,
    private val streamUrlResolver: StreamUrlResolver,
    private val programRepository: ProgramRepository,
    private val nowOnAirRepository: NowOnAirRepository,
) : PlaybackSessionSource {
    override suspend fun authSession(station: Station, preferredAreaId: String): AuthSession =
        tokenManager.getSessionForStation(station = station, preferredAreaId = preferredAreaId)

    override fun invalidateSession(areaId: String) = tokenManager.invalidate(areaId)

    override suspend fun liveStreamUrl(stationId: String, windowSeconds: Int): String =
        streamUrlResolver.buildLiveStreamUrl(stationId, windowSeconds)

    override suspend fun timefreeStreamUrl(stationId: String, ft: String, to: String, seek: String): String =
        streamUrlResolver.buildTimefreeStreamUrl(stationId = stationId, ft = ft, to = to, seek = seek)

    /**
     * 先从地区 now 数据取（约 60KB，和首页卡片共用缓存，5 分钟内不重复请求），
     * 取不到再退回该台的周节目表（约 700KB）。
     */
    override suspend fun currentProgram(station: Station, areaId: String?): ProgramEntry? =
        nowOnAirRepository.currentProgram(station, listOfNotNull(areaId))
            ?: programRepository.currentProgram(station.id)
}

/** [PlayerViewModel] 用到的那部分设置。测试时换成内存里的假实现，不去动本机真实的偏好设置。 */
internal interface PlayerSettingsStore {
    val state: StateFlow<AppSettings>
    fun rememberLastStation(stationId: String)
    fun rememberLastArea(areaId: String)
    /** 移动网络确认框里勾了「不再提示」：把设置里的「用移动网络前确认」关掉。 */
    fun disableMobileDataConfirmation()
}

internal fun SettingsRepository.asPlayerSettingsStore(): PlayerSettingsStore {
    val repository = this
    return object : PlayerSettingsStore {
        override val state: StateFlow<AppSettings> get() = repository.state
        override fun rememberLastStation(stationId: String) = repository.rememberLastStation(stationId)
        override fun rememberLastArea(areaId: String) = repository.rememberLastArea(areaId)
        override fun disableMobileDataConfirmation() = repository.updateConfirmMobileDataPlayback(false)
    }
}
