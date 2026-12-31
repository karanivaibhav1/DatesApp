package com.family.dates.tests

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import com.family.dates.DailyReceiver
import com.family.dates.Entry
import com.family.dates.EntryType
import com.family.dates.ReminderPrefs
import com.family.dates.ReminderTime
import com.family.dates.RescheduleReceiver
import com.family.dates.Store
import com.family.dates.buildNotificationText
import com.family.dates.channelId
import com.family.dates.createChannel
import com.family.dates.notifyToday
import com.family.dates.schedule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowAlarmManager
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ReminderAndReceiverTest {

    private lateinit var context: Context
    private lateinit var alarmManager: AlarmManager
    private lateinit var notificationManager: NotificationManager

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        alarmManager = context.getSystemService(AlarmManager::class.java)
        notificationManager = context.getSystemService(NotificationManager::class.java)
        context.getSharedPreferences("dates_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        File(context.filesDir, "dates.json").delete()
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
    }

    @Test
    fun reminderTime_formattedPadsSingleDigits() {
        assertEquals("00:10", ReminderTime(0, 10).formatted())
        assertEquals("07:05", ReminderTime(7, 5).formatted())
        assertEquals("23:59", ReminderTime(23, 59).formatted())
    }

    @Test
    fun reminderPrefs_loadsDefaultAndSavedValues() {
        assertEquals(ReminderTime(0, 10), ReminderPrefs.load(context))

        ReminderPrefs.save(context, 0, 0)
        assertEquals(ReminderTime(0, 0), ReminderPrefs.load(context))

        ReminderPrefs.save(context, 23, 59)
        assertEquals(ReminderTime(23, 59), ReminderPrefs.load(context))

        ReminderPrefs.save(context, 8, 30)
        assertEquals(ReminderTime(8, 30), ReminderPrefs.load(context))
    }

    @Test
    fun reminderPrefs_fallsBackToDefaultsWhenStoredValuesOutOfRange() {
        context.getSharedPreferences("dates_prefs", Context.MODE_PRIVATE)
            .edit()
            .putInt("reminder_hour", 25)
            .putInt("reminder_minute", -1)
            .commit()

        assertEquals(ReminderTime(0, 10), ReminderPrefs.load(context))

        context.getSharedPreferences("dates_prefs", Context.MODE_PRIVATE)
            .edit()
            .putInt("reminder_hour", 9)
            .putInt("reminder_minute", 60)
            .commit()

        assertEquals(ReminderTime(9, 10), ReminderPrefs.load(context))
    }

    @Test(expected = IllegalArgumentException::class)
    fun reminderPrefs_saveRejectsNegativeHour() {
        ReminderPrefs.save(context, -1, 10)
    }

    @Test(expected = IllegalArgumentException::class)
    fun reminderPrefs_saveRejectsHourOver23() {
        ReminderPrefs.save(context, 24, 10)
    }

    @Test(expected = IllegalArgumentException::class)
    fun reminderPrefs_saveRejectsNegativeMinute() {
        ReminderPrefs.save(context, 10, -1)
    }

    @Test(expected = IllegalArgumentException::class)
    fun reminderPrefs_saveRejectsMinuteOver59() {
        ReminderPrefs.save(context, 10, 60)
    }

    @Test
    fun createChannel_registersHighImportanceChannel() {
        createChannel(context)
        val channel = notificationManager.getNotificationChannel(channelId())
        assertNotNull(channel)
        assertEquals("daily_dates", channelId())
        assertEquals("Birthdays and anniversaries", channel.name.toString())
        assertEquals(NotificationManager.IMPORTANCE_HIGH, channel.importance)
    }

    @Test
    fun buildNotificationText_returnsNullWhenNoEntriesMatch() {
        val entries = listOf(Entry("Jane", 1, 2, type = EntryType.BIRTHDAY))
        assertNull(buildNotificationText(emptyList(), LocalDate.of(2025, 1, 1)))
        assertNull(buildNotificationText(entries, LocalDate.of(2025, 1, 1)))
    }

    @Test
    fun buildNotificationText_formatsWishAndRemembranceSections() {
        val today = LocalDate.of(2025, 5, 10)
        val entries = listOf(
            Entry("Jane", 10, 5, type = EntryType.BIRTHDAY),
            Entry("Alex", 10, 5, type = EntryType.ANNIVERSARY, review = true),
            Entry("Grandpa", 10, 5, type = EntryType.REMEMBRANCE),
            Entry("Ignored", 11, 5, type = EntryType.BIRTHDAY)
        )

        val expected = "Jane (Birthday)\n" +
            "Alex (Anniversary) - check first\n\n" +
            "Remembrance, do not wish:\n" +
            "Grandpa"

        assertEquals(expected, buildNotificationText(entries, today))
    }

    @Test
    fun buildNotificationText_formatsOnlyRemembranceEntries() {
        val today = LocalDate.of(2025, 5, 10)
        val entries = listOf(
            Entry("Grandpa", 10, 5, type = EntryType.REMEMBRANCE),
            Entry("Grandma", 10, 5, type = EntryType.REMEMBRANCE)
        )

        val expected = "Remembrance, do not wish:\nGrandpa\nGrandma"
        assertEquals(expected, buildNotificationText(entries, today))
    }

    @Test
    fun buildNotificationText_formatsLeapDayNotesInNonLeapAndLeapYears() {
        val entries = listOf(
            Entry("Leap Kid", 29, 2, type = EntryType.BIRTHDAY),
            Entry("Leap Elder", 29, 2, type = EntryType.REMEMBRANCE, review = true)
        )

        val nonLeapExpected = "Leap Kid (Birthday) - 29 Feb (wish in advance, not a leap year)\n\n" +
            "Remembrance, do not wish:\n" +
            "Leap Elder - 29 Feb (not a leap year)"
        assertEquals(nonLeapExpected, buildNotificationText(entries, LocalDate.of(2025, 2, 28)))

        val leapExpected = "Leap Kid (Birthday)\n\n" +
            "Remembrance, do not wish:\n" +
            "Leap Elder"
        assertEquals(leapExpected, buildNotificationText(entries, LocalDate.of(2024, 2, 29)))
    }

    @Test
    fun notifyToday_returnsFalseWhenNoDatesToday() {
        val tomorrow = LocalDate.now().plusDays(1)
        Store.save(context, listOf(Entry("Tomorrow", tomorrow.dayOfMonth, tomorrow.monthValue, type = EntryType.BIRTHDAY)))

        assertFalse(notifyToday(context))
        assertTrue(shadowOf(notificationManager).allNotifications.isEmpty())
        assertNotNull(notificationManager.getNotificationChannel(channelId()))
    }

    @Test
    fun notifyToday_postsNotificationWhenDatesMatchToday() {
        val today = LocalDate.now()
        Store.save(
            context,
            listOf(
                Entry("Jane", today.dayOfMonth, today.monthValue, type = EntryType.BIRTHDAY),
                Entry("Grandpa", today.dayOfMonth, today.monthValue, type = EntryType.REMEMBRANCE)
            )
        )

        assertTrue(notifyToday(context))
        val notifications = shadowOf(notificationManager).allNotifications
        assertEquals(1, notifications.size)
        val notification = notifications[0]
        assertEquals("Today's dates: 2", notification.extras.getString(Notification.EXTRA_TITLE))
        assertEquals("Jane (Birthday)", notification.extras.getString(Notification.EXTRA_TEXT))
        assertTrue(notification.extras.getString(Notification.EXTRA_BIG_TEXT)!!.contains("Remembrance, do not wish:\nGrandpa"))
        assertTrue(notification.flags and Notification.FLAG_AUTO_CANCEL != 0)
        assertNotNull(notification.contentIntent)
    }

    @Test
    fun schedule_usesExactAlarmForNextDayWhenReminderTimeAlreadyPassedOrFutureToday() {
        val now = ZonedDateTime.now(ZoneId.systemDefault())
        // Pick a time clearly in the past (00:00 today is <= now)
        ReminderPrefs.save(context, 0, 0)
        schedule(context)

        val scheduled = shadowOf(alarmManager).nextScheduledAlarm!!
        assertEquals(AlarmManager.RTC_WAKEUP, scheduled.type)
        val triggerDate = Instant.ofEpochMilli(scheduled.triggerAtMs).atZone(ZoneId.systemDefault()).toLocalDate()
        assertEquals(now.toLocalDate().plusDays(1), triggerDate)

        val intent = shadowOf(scheduled.operation).savedIntent
        assertEquals("com.family.dates.ACTION_DAILY_ALARM", intent.action)
    }

    @Test
    fun schedule_schedulesLaterTodayWhenTimeIsInFuture() {
        val now = ZonedDateTime.now(ZoneId.systemDefault())
        if (now.hour == 23 && now.minute == 59) return
        val future = now.plusMinutes(1)
        val targetDate = future.toLocalDate()
        ReminderPrefs.save(context, future.hour, future.minute)
        schedule(context)

        val scheduled = shadowOf(alarmManager).nextScheduledAlarm!!
        val trigger = Instant.ofEpochMilli(scheduled.triggerAtMs).atZone(ZoneId.systemDefault())
        assertEquals(targetDate, trigger.toLocalDate())
        assertEquals(future.hour, trigger.hour)
        assertEquals(future.minute, trigger.minute)
    }

    @Test
    fun schedule_fallsBackToInexactWhenExactAlarmPermissionUnavailable() {
        ShadowAlarmManager.setCanScheduleExactAlarms(false)
        ReminderPrefs.save(context, 12, 30)

        schedule(context)

        val scheduled = shadowOf(alarmManager).nextScheduledAlarm!!
        assertEquals(AlarmManager.RTC_WAKEUP, scheduled.type)
    }

    @Test
    @Config(shadows = [ThrowingExactAlarmManagerShadow::class])
    fun schedule_fallsBackToInexactWhenSetExactThrowsSecurityException() {
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
        ReminderPrefs.save(context, 12, 30)

        schedule(context)

        val scheduled = shadowOf(alarmManager).nextScheduledAlarm!!
        assertEquals(AlarmManager.RTC_WAKEUP, scheduled.type)
    }

    @Test
    fun dailyReceiver_ignoresUnexpectedActionAndHandlesDailyAlarm() {
        val today = LocalDate.now()
        Store.save(context, listOf(Entry("Jane", today.dayOfMonth, today.monthValue, type = EntryType.BIRTHDAY)))

        val receiver = DailyReceiver()
        receiver.onReceive(context, Intent("com.example.WRONG_ACTION"))
        assertTrue(shadowOf(notificationManager).allNotifications.isEmpty())
        assertNull(shadowOf(alarmManager).nextScheduledAlarm)

        receiver.onReceive(context, Intent("com.family.dates.ACTION_DAILY_ALARM"))
        assertEquals(1, shadowOf(notificationManager).allNotifications.size)
        assertNotNull(shadowOf(alarmManager).nextScheduledAlarm)
    }

    @Test
    fun rescheduleReceiver_reschedulesForAllAllowedActionsAndIgnoresOthers() {
        val receiver = RescheduleReceiver()
        receiver.onReceive(context, Intent("com.example.WRONG_ACTION"))
        assertNull(shadowOf(alarmManager).nextScheduledAlarm)

        val allowedActions = listOf(
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_TIME_CHANGED,
            AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED
        )
        allowedActions.forEach { action ->
            while (shadowOf(alarmManager).nextScheduledAlarm != null) {
                // drain previously scheduled alarms
            }
            receiver.onReceive(context, Intent(action))
            assertNotNull("Expected alarm scheduled for $action", shadowOf(alarmManager).nextScheduledAlarm)
        }
    }

    @Implements(AlarmManager::class)
    class ThrowingExactAlarmManagerShadow : ShadowAlarmManager() {
        @Implementation
        override fun setExactAndAllowWhileIdle(
            type: Int,
            triggerAtMillis: Long,
            operation: android.app.PendingIntent
        ) {
            throw SecurityException("Exact alarms denied")
        }
    }
}
