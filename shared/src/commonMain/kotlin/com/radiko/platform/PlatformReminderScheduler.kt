package com.radiko.platform

import com.radiko.library.Reminder

/** 开播提醒排到系统里：Android 用闹钟 + 通知，桌面用计时器 + 托盘通知；iOS 原生版不做。 */
expect object PlatformReminderScheduler {
    /** 旧的全部取消，按 [reminders] 重排。 */
    fun sync(reminders: List<Reminder>)

    /** 第一次设提醒时请求通知权限（Android 13+）；其他平台什么都不做。 */
    fun requestPermission()

    /** 收藏的播客有新的一集：马上发一条通知，点了打开这个播客。 */
    fun notifyEpisode(title: String, body: String, channelId: String, episodeId: String)
}
