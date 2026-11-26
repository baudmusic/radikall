package com.radiko.platform

import com.radiko.library.Reminder

/** iOS 原生版已经不做了（iPhone 用网页版）。 */
actual object PlatformReminderScheduler {
    actual fun sync(reminders: List<Reminder>) = Unit
    actual fun requestPermission() = Unit
}
