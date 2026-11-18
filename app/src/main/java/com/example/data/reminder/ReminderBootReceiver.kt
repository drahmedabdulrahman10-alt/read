package com.example.data.reminder

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.QiraaApp
import com.example.data.local.prefs.SettingsDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class ReminderBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) {
            return
        }
        val app = context.applicationContext as? QiraaApp ?: return
        val pendingResult: PendingResult? = goAsync()

        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                rescheduleOnBoot(context = app, settingsDataStore = app.container.settingsDataStore)
            } finally {
                pendingResult?.finish()
            }
        }
    }

    companion object {
        suspend fun rescheduleOnBoot(
            context: Context,
            settingsDataStore: SettingsDataStore,
            nowMillis: Long = System.currentTimeMillis()
        ) {
            val settings = settingsDataStore.settingsFlow.first()
            ReminderScheduler.scheduleOrCancel(
                context = context,
                settings = settings,
                nowMillis = nowMillis
            )
        }
    }
}
