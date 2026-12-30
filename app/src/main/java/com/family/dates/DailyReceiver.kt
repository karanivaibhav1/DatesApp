package com.family.dates

import android.Manifest
import android.app.*
import android.content.*
import java.time.*

private const val CHANNEL = "daily_dates"

class DailyReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == null) notifyToday(context)   // our own alarm
        schedule(context)
    }
}

fun createChannel(c: Context) {
    c.getSystemService(NotificationManager::class.java).createNotificationChannel(
        NotificationChannel(CHANNEL, "Birthdays and anniversaries", NotificationManager.IMPORTANCE_HIGH))
}

fun channelId() = CHANNEL

/** Next 12:10 am. */
fun schedule(c: Context) {
    var next = LocalDate.now().atTime(0, 10).atZone(ZoneId.systemDefault())
    if (!next.isAfter(ZonedDateTime.now())) next = next.plusDays(1)
    val pi = PendingIntent.getBroadcast(c, 1, Intent(c, DailyReceiver::class.java),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    c.getSystemService(AlarmManager::class.java).setExactAndAllowWhileIdle(
        AlarmManager.RTC_WAKEUP, next.toInstant().toEpochMilli(), pi)
}

fun notifyToday(c: Context) {
    createChannel(c)
    val today = LocalDate.now()
    val list = Store.load(c).filter { it.day == today.dayOfMonth && it.month == today.monthValue }
    if (list.isEmpty()) return
    val (remember, wish) = list.partition { it.type == "Remembrance" }
    fun line(e: Entry) = "${e.name} (${e.type})" + if (e.review) " - check first" else ""
    var text = wish.joinToString("\n", transform = ::line)
    if (remember.isNotEmpty())
        text += "\n\nRemembrance, do not wish:\n" + remember.joinToString("\n") { it.name }
    val open = PendingIntent.getActivity(c, 0, Intent(c, MainActivity::class.java),
        PendingIntent.FLAG_IMMUTABLE)
    c.getSystemService(NotificationManager::class.java).notify(1,
        Notification.Builder(c, CHANNEL)
            .setSmallIcon(R.drawable.ic_cake)
            .setContentTitle("Today's dates: ${list.size}")
            .setContentText(text.trim().lines().first())
            .setStyle(Notification.BigTextStyle().bigText(text.trim()))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build())
}
