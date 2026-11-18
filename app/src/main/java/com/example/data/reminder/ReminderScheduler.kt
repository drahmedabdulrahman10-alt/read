package com.example.data.reminder

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.example.data.local.prefs.AppSettings
import com.example.domain.practice.PracticeGoalLogic

object ReminderScheduler {
    const val ACTION_DAILY_REMINDER = "com.example.action.DAILY_PRACTICE_REMINDER"
    private const val ALARM_REQUEST_CODE = 4102
    private const val NEAR_TERM_THRESHOLD_MS = 15 * 60_000L
    private const val SHORT_WINDOW_LENGTH_MS = 60_000L

    @Synchronized
    fun scheduleOrCancel(
        context: Context,
        settings: AppSettings,
        nowMillis: Long = System.currentTimeMillis()
    ) {
        val appCtx = context.applicationContext
        val alarmManager = appCtx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return

        if (!settings.reminderEnabled || settings.practiceDays.isEmpty()) {
            cancelExistingAlarm(appCtx, alarmManager)
            return
        }

        val triggerAtMillis = PracticeGoalLogic.computeNextReminderTriggerMillis(
            nowMillis = nowMillis,
            reminderHour = settings.reminderHour,
            reminderMinute = settings.reminderMinute,
            practiceDays = settings.practiceDays
        )
        if (triggerAtMillis == null) {
            cancelExistingAlarm(appCtx, alarmManager)
            return
        }

        ReminderNotificationHelper.ensureChannelCreated(appCtx)
        val pendingIntent = buildAlarmPendingIntent(appCtx, PendingIntent.FLAG_UPDATE_CURRENT) ?: return

        runCatching {
            val delayMs = triggerAtMillis - nowMillis
            if (delayMs <= NEAR_TERM_THRESHOLD_MS) {
                // Inexact window alarm (no exact-alarm permission required) for prompt delivery when awake
                alarmManager.setWindow(
                    AlarmManager.RTC_WAKEUP,
                    triggerAtMillis,
                    SHORT_WINDOW_LENGTH_MS,
                    pendingIntent
                )
            } else {
                // Inexact Doze-aware alarm (no exact-alarm permission required)
                alarmManager.setAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    triggerAtMillis,
                    pendingIntent
                )
            }
        }
    }

    private fun cancelExistingAlarm(context: Context, alarmManager: AlarmManager) {
        val pendingIntent = buildAlarmPendingIntent(context, PendingIntent.FLAG_UPDATE_CURRENT)
        if (pendingIntent != null) {
            runCatching {
                alarmManager.cancel(pendingIntent)
                pendingIntent.cancel()
            }
        }
    }

    private fun buildAlarmPendingIntent(context: Context, extraFlags: Int): PendingIntent? {
        val intent = Intent(context, ReminderAlarmReceiver::class.java).apply {
            action = ACTION_DAILY_REMINDER
        }
        return PendingIntent.getBroadcast(
            context,
            ALARM_REQUEST_CODE,
            intent,
            extraFlags or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
