package com.family.dates

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Locale

private const val TAG = "DatesApp"
private const val CHANNEL = "daily_dates"
private const val NOTIFICATION_ID = 1
private const val ALARM_REQUEST_CODE = 1
private const val OPEN_APP_REQUEST_CODE = 0
private const val ACTION_DAILY_ALARM = "com.family.dates.ACTION_DAILY_ALARM"

private const val PREFS_NAME = "dates_prefs"
private const val KEY_REMINDER_HOUR = "reminder_hour"
private const val KEY_REMINDER_MINUTE = "reminder_minute"
private const val DEFAULT_REMINDER_HOUR = 0
private const val DEFAULT_REMINDER_MINUTE = 10

private val RESCHEDULE_ACTIONS = setOf(
    Intent.ACTION_BOOT_COMPLETED,
    Intent.ACTION_MY_PACKAGE_REPLACED,
    Intent.ACTION_TIMEZONE_CHANGED,
    Intent.ACTION_TIME_CHANGED,
    AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED
)

data class ReminderTime(val hour: Int, val minute: Int) {
    fun formatted(): String = String.format(Locale.getDefault(), "%02d:%02d", hour, minute)
}

object ReminderPrefs {
    fun load(context: Context): ReminderTime {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val hour = prefs.getInt(KEY_REMINDER_HOUR, DEFAULT_REMINDER_HOUR)
            .takeIf { it in 0..23 } ?: DEFAULT_REMINDER_HOUR
        val minute = prefs.getInt(KEY_REMINDER_MINUTE, DEFAULT_REMINDER_MINUTE)
            .takeIf { it in 0..59 } ?: DEFAULT_REMINDER_MINUTE
        return ReminderTime(hour, minute)
    }

    fun save(context: Context, hour: Int, minute: Int) {
        require(hour in 0..23) { "Hour must be 0..23" }
        require(minute in 0..59) { "Minute must be 0..59" }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_REMINDER_HOUR, hour)
            .putInt(KEY_REMINDER_MINUTE, minute)
            .apply()
    }
}

/** Internal receiver fired by the scheduled daily alarm. */
class DailyReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_DAILY_ALARM) {
            Log.w(TAG, "Ignoring unexpected alarm intent action: ${intent.action}")
            return
        }
        notifyToday(context)
        schedule(context)
    }
}

/** Exported receiver that reschedules the alarm after system events. */
class RescheduleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action !in RESCHEDULE_ACTIONS) {
            Log.w(TAG, "Ignoring unexpected reschedule intent action: ${intent.action}")
            return
        }
        schedule(context)
    }
}

fun createChannel(context: Context) {
    context.getSystemService(NotificationManager::class.java).createNotificationChannel(
        NotificationChannel(CHANNEL, "Birthdays and anniversaries", NotificationManager.IMPORTANCE_HIGH)
    )
}

fun channelId() = CHANNEL

/** Schedules the next daily reminder at the configured time. */
fun schedule(context: Context) {
    val reminderTime = ReminderPrefs.load(context)
    val now = ZonedDateTime.now(ZoneId.systemDefault())
    var next = now.toLocalDate()
        .atTime(reminderTime.hour, reminderTime.minute)
        .atZone(ZoneId.systemDefault())
    if (!next.isAfter(now)) next = next.plusDays(1)

    val alarmIntent = Intent(context, DailyReceiver::class.java).setAction(ACTION_DAILY_ALARM)
    val pendingIntent = PendingIntent.getBroadcast(
        context,
        ALARM_REQUEST_CODE,
        alarmIntent,
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )
    val triggerAtMillis = next.toInstant().toEpochMilli()
    val alarmManager = context.getSystemService(AlarmManager::class.java)

    if (alarmManager.canScheduleExactAlarms()) {
        try {
            alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pendingIntent)
            return
        } catch (exception: SecurityException) {
            Log.w(TAG, "Exact alarm denied; falling back to inexact alarm", exception)
        }
    } else {
        Log.w(TAG, "Exact alarm permission unavailable; falling back to inexact alarm")
    }
    alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pendingIntent)
}

/** Formats the notification body for [entries] occurring on [today]. Returns null if none match. */
internal fun buildNotificationText(entries: List<Entry>, today: LocalDate): String? {
    val matching = entries.filter { it.occursOn(today) }
    if (matching.isEmpty()) return null

    val (remember, wish) = matching.partition { it.type == EntryType.REMEMBRANCE }
    fun leapDayNote(entry: Entry): String =
        if (entry.isObservedEarlyOn(today)) {
            if (entry.type == EntryType.REMEMBRANCE) {
                " - 29 Feb (not a leap year)"
            } else {
                " - 29 Feb (wish in advance, not a leap year)"
            }
        } else {
            ""
        }

    fun line(entry: Entry) = "${entry.name} (${entry.type.label})${leapDayNote(entry)}" +
        if (entry.review) " - check first" else ""

    val sections = buildList {
        if (wish.isNotEmpty()) {
            add(wish.joinToString("\n", transform = ::line))
        }
        if (remember.isNotEmpty()) {
            add(
                "Remembrance, do not wish:\n" +
                    remember.joinToString("\n") { "${it.name}${leapDayNote(it)}" }
            )
        }
    }
    return sections.joinToString("\n\n")
}

/** Posts today's notification if there are matching entries. Returns true if posted. */
fun notifyToday(context: Context): Boolean {
    createChannel(context)
    val today = LocalDate.now()
    val entries = Store.load(context).filter { it.occursOn(today) }
    val text = buildNotificationText(entries, today) ?: return false

    val open = PendingIntent.getActivity(
        context,
        OPEN_APP_REQUEST_CODE,
        Intent(context, MainActivity::class.java),
        PendingIntent.FLAG_IMMUTABLE
    )
    context.getSystemService(NotificationManager::class.java).notify(
        NOTIFICATION_ID,
        Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_cake)
            .setContentTitle("Today's dates: ${entries.size}")
            .setContentText(text.lines().first())
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
    )
    return true
}
