package com.example.data.reminder

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.QiraaApp
import com.example.data.local.AppRepository
import com.example.data.local.prefs.SettingsDataStore
import com.example.domain.model.PracticeDay
import com.example.domain.practice.PracticeGoalLogic
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.Calendar

class ReminderAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != ReminderScheduler.ACTION_DAILY_REMINDER) return
        val app = context.applicationContext as? QiraaApp ?: return
        val pendingResult: PendingResult? = goAsync()

        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                handleAlarmTrigger(
                    context = app,
                    settingsDataStore = app.container.settingsDataStore,
                    repository = app.container.repository
                )
            } finally {
                pendingResult?.finish()
            }
        }
    }

    companion object {
        suspend fun handleAlarmTrigger(
            context: Context,
            settingsDataStore: SettingsDataStore,
            repository: AppRepository,
            nowMillis: Long = System.currentTimeMillis()
        ) {
            val settings = settingsDataStore.settingsFlow.first()

            // Reschedule the next day's reminder first
            ReminderScheduler.scheduleOrCancel(
                context = context,
                settings = settings,
                nowMillis = nowMillis + 60_000L
            )

            val cal = Calendar.getInstance().apply { timeInMillis = nowMillis }
            val todayDay = PracticeDay.fromCalendarDayOfWeek(cal.get(Calendar.DAY_OF_WEEK))
            val todayMinutes = repository.getTodayMinutesSnapshot()

            if (PracticeGoalLogic.shouldNotifyToday(
                    reminderEnabled = settings.reminderEnabled,
                    todayDay = todayDay,
                    practiceDays = settings.practiceDays,
                    todayMinutes = todayMinutes,
                    dailyGoalMinutes = settings.dailyGoalMinutes
                )
            ) {
                ReminderNotificationHelper.showDailyReminderNotification(
                    context = context,
                    todayMinutes = todayMinutes,
                    dailyGoalMinutes = settings.dailyGoalMinutes
                )
            }
        }
    }
}
