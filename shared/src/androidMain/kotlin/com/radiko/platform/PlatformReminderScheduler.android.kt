package com.radiko.platform

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import com.radiko.i18n.AppLocalizer
import com.radiko.library.Reminder
import com.radiko.station.StationRegistry
import com.radiko.ui.viewmodel.RadikoAppGraph

/**
 * Android：每个提醒排一个系统闹钟，到点由 [ProgramReminderReceiver] 发通知；点通知直接打开 App 开始听这个台的直播。
 * 排过哪些记在设置里，重排时先全部取消。
 */
actual object PlatformReminderScheduler {
    const val EXTRA_REMINDER_ID = "radikall.reminder_id"
    const val EXTRA_PLAY_STATION = "radikall.play_station"
    const val EXTRA_OPEN_PODCAST = "radikall.open_podcast"
    private const val PREF_SCHEDULED = "reminders.scheduled"
    internal const val CHANNEL_ID = "program_reminders"

    /** MainActivity 把请求通知权限的办法接上来（Android 13+ 要在界面上请求）。 */
    @Volatile
    var permissionRequester: (() -> Unit)? = null

    actual fun sync(reminders: List<Reminder>) {
        val context = AndroidPlatformContext.requireContext()
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        PlatformPreferences.getString(PREF_SCHEDULED, "").split('\n').filter { it.isNotBlank() }.forEach { id ->
            alarmManager.cancel(alarmIntent(context, id))
        }
        val now = System.currentTimeMillis()
        val scheduled = mutableListOf<String>()
        for (reminder in reminders) {
            val at = reminder.fireAt()?.toEpochMilliseconds() ?: continue
            if (at <= now) continue
            val pending = alarmIntent(context, reminder.id)
            runCatching {
                if (Build.VERSION.SDK_INT < 31 || alarmManager.canScheduleExactAlarms()) {
                    alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
                } else {
                    alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
                }
                scheduled += reminder.id
            }
        }
        PlatformPreferences.putString(PREF_SCHEDULED, scheduled.joinToString("\n"))
    }

    actual fun requestPermission() {
        if (Build.VERSION.SDK_INT < 33) return
        val context = AndroidPlatformContext.requireContext()
        if (context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            permissionRequester?.invoke()
        }
    }

    actual fun notifyEpisode(title: String, body: String, channelId: String, episodeId: String) {
        val context = AndroidPlatformContext.requireContext()
        val strings = AppLocalizer.strings(RadikoAppGraph.settingsRepository.state.value.language)
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) manager.createNotificationChannel(NotificationChannel(CHANNEL_ID, strings.reminderChannelName, NotificationManager.IMPORTANCE_HIGH))
        val launch = context.packageManager.getLaunchIntentForPackage(context.packageName)?.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra(EXTRA_OPEN_PODCAST, channelId)
        } ?: return
        val content = PendingIntent.getActivity(context, episodeId.hashCode(), launch, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        @Suppress("DEPRECATION")
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(context, CHANNEL_ID) else Notification.Builder(context)
        val notification = builder.setSmallIcon(context.applicationInfo.icon).setContentTitle(title).setContentText(body).setContentIntent(content).setAutoCancel(true).build()
        runCatching { manager.notify(episodeId.hashCode(), notification) }
    }

    private fun alarmIntent(context: Context, id: String): PendingIntent {
        val intent = Intent(context, ProgramReminderReceiver::class.java)
            .setData(Uri.parse("radikall-reminder://" + Uri.encode(id)))
            .putExtra(EXTRA_REMINDER_ID, id)
        return PendingIntent.getBroadcast(context, id.hashCode(), intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    internal fun notify(context: Context, reminder: Reminder) {
        val strings = AppLocalizer.strings(RadikoAppGraph.settingsRepository.state.value.language)
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(NotificationChannel(CHANNEL_ID, strings.reminderChannelName, NotificationManager.IMPORTANCE_HIGH))
        }
        val launch = context.packageManager.getLaunchIntentForPackage(context.packageName)?.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra(EXTRA_PLAY_STATION, reminder.stationId)
        } ?: return
        val content = PendingIntent.getActivity(context, reminder.id.hashCode(), launch, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val station = StationRegistry.getStation(reminder.stationId)?.name ?: reminder.stationId
        val time = reminder.startAt.substring(8, 10) + ":" + reminder.startAt.substring(10, 12)
        @Suppress("DEPRECATION")
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(context, CHANNEL_ID) else Notification.Builder(context)
        val notification = builder
            .setSmallIcon(context.applicationInfo.icon)
            .setContentTitle(strings.reminderNotificationTitle(reminder.title))
            .setContentText(strings.reminderNotificationBody(station, time))
            .setContentIntent(content)
            .setAutoCancel(true)
            .build()
        runCatching { manager.notify(reminder.id.hashCode(), notification) }
    }
}

/** 开播提醒到点：发通知，再把每周的挪到下一周（一次性的删掉），重排。 */
class ProgramReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        AndroidPlatformContext.initialize(context.applicationContext)
        val id = intent.getStringExtra(PlatformReminderScheduler.EXTRA_REMINDER_ID) ?: return
        val library = RadikoAppGraph.libraryRepository
        val reminder = library.state.value.reminders.firstOrNull { it.id == id } ?: return
        PlatformReminderScheduler.notify(context.applicationContext, reminder)
        library.onReminderFired(id)
    }
}
