package com.pocketcoach.app.reminder

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.pocketcoach.app.AppPrefs
import com.pocketcoach.app.ExhibitionStore
import com.pocketcoach.app.MainActivity
import com.pocketcoach.app.R
import com.pocketcoach.engine.exhibition.Historic
import com.pocketcoach.engine.exhibition.StreakReminder
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * The optional daily Historic Moment streak reminder. One inexact daily alarm (no special alarm permission
 * needed) wakes [ReminderReceiver] at the picked time; it shows a notification only if today's moment hasn't
 * been played yet, then sets the alarm for tomorrow. [RescheduleReceiver] puts the alarm back after a restart,
 * an app update or a clock or time zone change. What the reminder says is decided in the engine (StreakReminder).
 */
object DailyReminder {
    private const val CHANNEL = "daily_moment"
    private const val NOTIFICATION_ID = 1907
    private const val REQUEST_ALARM = 1
    private const val REQUEST_OPEN = 2

    /** Set by the notification's tap so the app opens straight to today's moment. */
    const val EXTRA_OPEN_DAILY = "open_daily_moment"

    /** Android may fire an inexact alarm anywhere in this window after the picked time. */
    private const val WINDOW_MS = 10 * 60 * 1000L

    /** True when the phone lets this app post notifications (Android 13+ asks; older phones allow by default). */
    fun canNotify(context: Context): Boolean {
        val granted = Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        return granted && NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    /** Set (or clear) tomorrow's or today's alarm to match the saved setting. Safe to call any time. */
    fun sync(context: Context) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        val pi = alarmIntent(context)
        am.cancel(pi)
        if (!AppPrefs.reminderOn(context)) return
        val next = StreakReminder.nextFire(LocalDateTime.now(), AppPrefs.reminderMinute(context))
        val at = next.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        am.setWindow(AlarmManager.RTC_WAKEUP, at, WINDOW_MS, pi)
    }

    /** Show today's reminder if it's still needed. Returns true when one was posted. */
    fun postIfNeeded(context: Context): Boolean {
        if (!AppPrefs.reminderOn(context) || !canNotify(context)) return false
        val today = LocalDate.now().toEpochDay()
        val save = ExhibitionStore(context).load()
        val r = StreakReminder.reminder(save, today, Historic.daily(today)?.title) ?: return false
        ensureChannel(context)
        val open = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra(EXTRA_OPEN_DAILY, true)
        val tap = PendingIntent.getActivity(context, REQUEST_OPEN, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(r.title)
            .setContentText(r.text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(r.text))
            .setContentIntent(tap)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        return try {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, n)
            true
        } catch (_: SecurityException) {
            false
        }
    }

    /** Clear a reminder that's still showing (called once today's moment is played). */
    fun dismiss(context: Context) {
        NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)
    }

    private fun ensureChannel(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL) != null) return
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Daily Historic Moment", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "One reminder a day, only if you haven't played today's Historic Moment yet."
            },
        )
    }

    private fun alarmIntent(context: Context): PendingIntent =
        PendingIntent.getBroadcast(
            context, REQUEST_ALARM, Intent(context, ReminderReceiver::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
}

/** The daily alarm: show the reminder if today's moment is still unplayed, then set tomorrow's alarm. */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        runCatching { DailyReminder.postIfNeeded(context) }
        DailyReminder.sync(context)
    }
}

/** Alarms are wiped by a restart and can drift after clock or time zone changes: put the daily one back. */
class RescheduleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        DailyReminder.sync(context)
    }
}
