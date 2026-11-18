package com.example.data.local.db

import android.Manifest
import android.app.AlarmManager
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.database.sqlite.SQLiteDatabase
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.QiraaApp
import com.example.data.local.AppRepository
import com.example.data.local.prefs.AppSettings
import com.example.data.local.prefs.SettingsDataStore
import com.example.data.reminder.ReminderAlarmReceiver
import com.example.data.reminder.ReminderBootReceiver
import com.example.data.reminder.ReminderNotificationHelper
import com.example.data.reminder.ReminderScheduler
import com.example.data.seed.SeedRepository
import com.example.domain.model.PracticeDay
import com.example.domain.model.PracticeSessionType
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PracticeDatabaseMigrationAndRepoTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `Room MIGRATION_1_2 preserves existing v1 progress and daily_practice data and enables v2 columns`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbFile = tempFolder.newFile("legacy_v1_qiraa.db")
        if (dbFile.exists()) dbFile.delete()

        // 1. Create an authentic version-1 SQLite database matching v1 schema and insert user data
        val rawV1 = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        try {
            rawV1.execSQL(
                "CREATE TABLE IF NOT EXISTS `text_progress` (`textId` TEXT NOT NULL, `passedReading` INTEGER NOT NULL, `bestAccuracy` REAL NOT NULL, `bestWcpm` REAL NOT NULL, `questionsAnswered` INTEGER NOT NULL, `passedDictationModesCsv` TEXT NOT NULL, PRIMARY KEY(`textId`))"
            )
            rawV1.execSQL(
                "CREATE TABLE IF NOT EXISTS `reading_attempt_logs` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `timestamp` INTEGER NOT NULL, `textId` TEXT NOT NULL, `sentenceId` TEXT NOT NULL, `expectedSentence` TEXT NOT NULL, `engineMode` TEXT NOT NULL, `deviceTranscript` TEXT, `geminiTranscript` TEXT, `alternativesJson` TEXT NOT NULL, `perWordResultJson` TEXT NOT NULL, `extraWordsJson` TEXT NOT NULL, `durationMs` INTEGER NOT NULL, `overriddenCount` INTEGER NOT NULL, `overriddenWordsJson` TEXT NOT NULL, `wavFileName` TEXT, `engineNote` TEXT)"
            )
            rawV1.execSQL(
                "CREATE TABLE IF NOT EXISTS `reading_session_summaries` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `timestamp` INTEGER NOT NULL, `textId` TEXT NOT NULL, `readingNumber` INTEGER NOT NULL, `accuracy` REAL NOT NULL, `wcpm` REAL NOT NULL)"
            )
            rawV1.execSQL(
                "CREATE TABLE IF NOT EXISTS `dictation_mistakes` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `timestamp` INTEGER NOT NULL, `textId` TEXT NOT NULL, `mode` TEXT NOT NULL, `inputMethod` TEXT NOT NULL, `expectedWord` TEXT NOT NULL, `typedWord` TEXT NOT NULL, `categoryName` TEXT NOT NULL, `wasOverridden` INTEGER NOT NULL)"
            )
            rawV1.execSQL(
                "CREATE TABLE IF NOT EXISTS `word_bank` (`word` TEXT NOT NULL, `correctForm` TEXT NOT NULL, `source` TEXT NOT NULL, `categoryName` TEXT NOT NULL, `wrongCount` INTEGER NOT NULL, `lastSeenTimestamp` INTEGER NOT NULL, PRIMARY KEY(`word`))"
            )
            rawV1.execSQL(
                "CREATE TABLE IF NOT EXISTS `daily_practice` (`dateIso` TEXT NOT NULL, `secondsPractised` INTEGER NOT NULL, PRIMARY KEY(`dateIso`))"
            )
            rawV1.execSQL(
                "CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)"
            )
            rawV1.execSQL(
                "INSERT OR REPLACE INTO room_master_table (id,identity_hash) VALUES(42, '194e861fc834569aa955746923589861')"
            )

            // Seed v1 rows
            rawV1.execSQL(
                "INSERT INTO `text_progress` VALUES ('level1_goal', 1, 0.95, 48.0, 2, 'COPIED,OBSERVED')"
            )
            rawV1.execSQL(
                "INSERT INTO `daily_practice` VALUES ('2026-11-17', 720)"
            )
            rawV1.version = 1
        } finally {
            rawV1.close()
        }

        // 2. Open with Room v2 + MIGRATION_1_2 (no destructive migration)
        val migratedDb = Room.databaseBuilder(
            context,
            AppDatabase::class.java,
            dbFile.absolutePath
        )
            .addMigrations(AppDatabase.MIGRATION_1_2)
            .allowMainThreadQueries()
            .build()

        try {
            // Verify v1 text_progress row survived intact
            val progress = migratedDb.textProgressDao().getById("level1_goal")
            assertNotNull(progress)
            assertTrue(progress!!.passedReading)
            assertEquals("COPIED,OBSERVED", progress.passedDictationModesCsv)

            // Verify v1 daily_practice row survived intact with new v2 default columns
            val legacyPractice = migratedDb.dailyPracticeDao().getByDate("2026-11-17")
            assertNotNull(legacyPractice)
            assertEquals(720, legacyPractice!!.secondsPractised)
            assertEquals(0, legacyPractice.readingSeconds)
            assertEquals(0, legacyPractice.dictationSeconds)

            // Verify AppRepository aggregates reading + dictation seconds onto existing & new days
            val repo = AppRepository(context, migratedDb, SeedRepository(context))
            repo.addPracticeSeconds(
                seconds = 180,
                sessionType = PracticeSessionType.READING,
                dateIsoOverride = "2026-11-17"
            )
            repo.addPracticeSeconds(
                seconds = 120,
                sessionType = PracticeSessionType.DICTATION,
                dateIsoOverride = "2026-11-18"
            )
            repo.addPracticeSeconds(
                seconds = 210,
                sessionType = PracticeSessionType.READING,
                dateIsoOverride = "2026-11-18"
            )

            val updatedNov17 = migratedDb.dailyPracticeDao().getByDate("2026-11-17")!!
            assertEquals(900, updatedNov17.secondsPractised) // 720 + 180
            assertEquals(180, updatedNov17.readingSeconds)
            assertEquals(0, updatedNov17.dictationSeconds)

            val updatedNov18 = migratedDb.dailyPracticeDao().getByDate("2026-11-18")!!
            assertEquals(330, updatedNov18.secondsPractised) // 120 + 210
            assertEquals(210, updatedNov18.readingSeconds)
            assertEquals(120, updatedNov18.dictationSeconds)

            val minutesMap = repo.observeDailyMinutesMap().first()
            assertEquals(15, minutesMap["2026-11-17"]) // 900s = 15m
            assertEquals(5, minutesMap["2026-11-18"])  // 330s = 5m
        } finally {
            migratedDb.close()
        }
    }

    @Test
    fun `SettingsDataStore persists goal days and reminder settings and ReminderScheduler updates AlarmManager`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val testDataStore = PreferenceDataStoreFactory.create(scope = backgroundScope) {
            tempFolder.newFile("settings_test_1.preferences_pb")
        }
        val store = SettingsDataStore(testDataStore)

        // Verify defaults
        val initial = store.settingsFlow.first()
        assertEquals(10, initial.dailyGoalMinutes)
        assertEquals(PracticeDay.ALL_DAYS, initial.practiceDays)
        assertEquals(false, initial.reminderEnabled)
        assertEquals(17, initial.reminderHour)
        assertEquals(0, initial.reminderMinute)

        // Persist updated parent settings
        val chosenDays = setOf(PracticeDay.SATURDAY, PracticeDay.MONDAY, PracticeDay.WEDNESDAY)
        store.setDailyGoalMinutes(20)
        store.setPracticeDays(chosenDays)
        store.setReminderTime(18, 30)
        store.setReminderEnabled(true)

        val updated: AppSettings = store.settingsFlow.first()
        assertEquals(20, updated.dailyGoalMinutes)
        assertEquals(chosenDays, updated.practiceDays)
        assertEquals(true, updated.reminderEnabled)
        assertEquals(18, updated.reminderHour)
        assertEquals(30, updated.reminderMinute)

        // Verify AlarmManager scheduling & cancellation without exact-alarm permission
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val shadowAlarm = Shadows.shadowOf(alarmManager)

        ReminderScheduler.scheduleOrCancel(context, updated)
        assertNotNull(shadowAlarm.nextScheduledAlarm)

        store.setReminderEnabled(false)
        ReminderScheduler.scheduleOrCancel(context, store.settingsFlow.first())
        assertNull(shadowAlarm.nextScheduledAlarm)
    }

    @Test
    fun `ReminderAlarmReceiver posts notification only when goal not met and ReminderBootReceiver reschedules on boot`() = runTest {
        val app = ApplicationProvider.getApplicationContext<Application>()
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)

        val notificationManager = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val shadowNotificationManager = Shadows.shadowOf(notificationManager)
        val alarmManager = app.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val shadowAlarm = Shadows.shadowOf(alarmManager)

        val inMemoryDb = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val testDataStore = PreferenceDataStoreFactory.create(scope = backgroundScope) {
                tempFolder.newFile("settings_test_2.preferences_pb")
            }
            val store = SettingsDataStore(testDataStore)
            val repo = AppRepository(app, inMemoryDb, SeedRepository(app))

            store.setDailyGoalMinutes(10)
            store.setPracticeDays(PracticeDay.ALL_DAYS)
            store.setReminderTime(17, 0)
            store.setReminderEnabled(true)
            notificationManager.cancelAll()

            // 1. Goal not met (0 / 10 min) -> posts notification with tap intent
            ReminderAlarmReceiver.handleAlarmTrigger(
                context = app,
                settingsDataStore = store,
                repository = repo
            )
            val posted = shadowNotificationManager.getNotification(ReminderNotificationHelper.NOTIFICATION_ID)
            assertNotNull("Expected daily reminder notification when goal is not met", posted)
            val bodyText = posted.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
            assertTrue("Unexpected notification text: $bodyText", bodyText.contains("بقي لك 10 دقائق اليوم"))
            assertNotNull(posted.contentIntent)

            // 2. Goal met (600s = 10 / 10 min) -> does NOT post notification
            notificationManager.cancelAll()
            repo.addPracticeSeconds(600, PracticeSessionType.READING)
            ReminderAlarmReceiver.handleAlarmTrigger(
                context = app,
                settingsDataStore = store,
                repository = repo
            )
            assertEquals(0, shadowNotificationManager.allNotifications.size)

            // 3. Boot receiver reschedules alarm after reboot
            ReminderScheduler.scheduleOrCancel(app, store.settingsFlow.first().copy(reminderEnabled = false))
            assertNull(shadowAlarm.nextScheduledAlarm)

            ReminderBootReceiver.rescheduleOnBoot(context = app, settingsDataStore = store)
            assertNotNull("Expected boot receiver to reschedule reminder alarm", shadowAlarm.nextScheduledAlarm)
        } finally {
            inMemoryDb.close()
        }
    }
}
