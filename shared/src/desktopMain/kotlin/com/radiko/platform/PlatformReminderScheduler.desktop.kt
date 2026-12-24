package com.radiko.platform

import com.radiko.i18n.AppLocalizer
import com.radiko.library.Reminder
import com.radiko.station.StationRegistry
import com.radiko.ui.viewmodel.RadikoAppGraph
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/** 桌面：应用开着（包括缩到托盘）时用计时器到点发托盘通知。退出了就不提醒。 */
actual object PlatformReminderScheduler {
    private val executor = Executors.newSingleThreadScheduledExecutor { runnable ->
        Thread(runnable, "radikall-reminders").apply { isDaemon = true }
    }
    private val futures = mutableListOf<ScheduledFuture<*>>()

    /** 桌面应用把托盘通知接上来：标题、正文、要放的台。 */
    @Volatile
    var notifier: ((title: String, body: String, stationId: String) -> Unit)? = null

    @Synchronized
    actual fun sync(reminders: List<Reminder>) {
        futures.forEach { it.cancel(false) }
        futures.clear()
        val now = System.currentTimeMillis()
        for (reminder in reminders) {
            val at = reminder.fireAt()?.toEpochMilliseconds() ?: continue
            if (at <= now) continue
            val id = reminder.id
            futures += executor.schedule({ fire(id) }, at - now, TimeUnit.MILLISECONDS)
        }
    }

    private fun fire(id: String) {
        runCatching {
            val library = RadikoAppGraph.libraryRepository
            val reminder = library.state.value.reminders.firstOrNull { it.id == id } ?: return
            val strings = AppLocalizer.strings(RadikoAppGraph.settingsRepository.state.value.language)
            val station = StationRegistry.getStation(reminder.stationId)?.name ?: reminder.stationId
            val time = reminder.startAt.substring(8, 10) + ":" + reminder.startAt.substring(10, 12)
            notifier?.invoke(strings.reminderNotificationTitle(reminder.title), strings.reminderNotificationBody(station, time), reminder.stationId)
            library.onReminderFired(id)
        }
    }

    actual fun requestPermission() = Unit

    actual fun notifyEpisode(title: String, body: String, channelId: String, episodeId: String) {
        notifier?.invoke(title, body, "")
    }
}
