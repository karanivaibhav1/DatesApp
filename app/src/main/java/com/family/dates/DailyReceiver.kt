package com.family.dates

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

fun createChannel(context: Context) {
    context.getSystemService(NotificationManager::class.java).createNotificationChannel(
        NotificationChannel(CHANNEL, "Birthdays and anniversaries", NotificationManager.IMPORTANCE_HIGH)
    )
}

fun channelId() = CHANNEL

/** Next 12:10 am. */
fun schedule(context: Context) {
    var next = LocalDate.now().atTime(0, 10).atZone(ZoneId.systemDefault())
    if (!next.isAfter(ZonedDateTime.now())) next = next.plusDays(1)
    val pendingIntent = PendingIntent.getBroadcast(
        context, 1, Intent(context, DailyReceiver::class.java),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )
    context.getSystemService(AlarmManager::class.java).setExactAndAllowWhileIdle(
        AlarmManager.RTC_WAKEUP, next.toInstant().toEpochMilli(), pendingIntent
    )
}

fun notifyToday(context: Context) {
    createChannel(context)
    val today = LocalDate.now()
    val entries = Store.load(context).filter {
        it.day == today.dayOfMonth && it.month == today.monthValue
    }
    if (entries.isEmpty()) return
    val (remember, wish) = entries.partition { it.type == EntryType.REMEMBRANCE }
    fun line(entry: Entry) = "${entry.name} (${entry.type.label})" +
        if (entry.review) " - check first" else ""
    var text = wish.joinToString("\n", transform = ::line)
    if (remember.isNotEmpty())
        text += "\n\nRemembrance, do not wish:\n" + remember.joinToString("\n") { it.name }
    val open = PendingIntent.getActivity(
        context, 0, Intent(context, MainActivity::class.java),
        PendingIntent.FLAG_IMMUTABLE
    )
    context.getSystemService(NotificationManager::class.java).notify(
        1,
        Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_cake)
            .setContentTitle("Today's dates: ${entries.size}")
            .setContentText(text.trim().lines().first())
            .setStyle(Notification.BigTextStyle().bigText(text.trim()))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
    )
}
