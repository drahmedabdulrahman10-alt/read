package com.example.data.local.db

import android.Manifest
import android.app.AlarmManager
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AppRepository
import com.example.data.local.prefs.AppSettings
import com.example.data.local.prefs.SettingsDataStore
import com.example.data.reminder.ReminderAlarmReceiver
import com.example.data.reminder.ReminderBootReceiver
import com.example.data.reminder.ReminderNotificationHelper
import com.example.data.reminder.ReminderScheduler
import com.example.data.seed.SeedRepository
import com.example.data.speech.WavRecorder
import com.example.domain.model.DictationCategory
import com.example.domain.model.DictationInputMethod
import com.example.domain.model.DictationMode
import com.example.domain.model.PracticeDay
import com.example.domain.model.PracticeSessionType
import com.example.domain.model.ReadingListenerDefaultPreference
import com.example.domain.model.ReadingListenerMode
import com.example.domain.model.SpeechEngineMode
import com.example.domain.model.WordResult
import com.example.domain.model.WordStatus
import com.example.domain.practice.ErrorPatternReportBuilder
import com.example.domain.reading.ENGINE_MODE_HUMAN
import com.example.domain.reading.HUMAN_EVALUATION_LABEL_AR
import com.example.domain.reading.buildHumanGradedWordResults
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PracticeDatabaseMigrationAndRepoTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `Room MIGRATION_1_2 and MIGRATION_2_3 preserve existing data and add round columns without destructive migration`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbFile = tempFolder.newFile("legacy_v1_to_v3_qiraa.db")
        if (dbFile.exists()) dbFile.delete()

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

        val migratedDb = Room.databaseBuilder(
            context,
            AppDatabase::class.java,
            dbFile.absolutePath
        )
            .addMigrations(
                AppDatabase.MIGRATION_1_2,
                AppDatabase.MIGRATION_2_3,
                AppDatabase.MIGRATION_3_4,
                AppDatabase.MIGRATION_4_5
            )
            .allowMainThreadQueries()
            .build()

        try {
            val progress = migratedDb.textProgressDao().getById("level1_goal")
            assertNotNull(progress)
            assertTrue(progress!!.passedReading)
            assertFalse(progress.passedByHuman)
            assertEquals("COPIED,OBSERVED", progress.passedDictationModesCsv)
            assertEquals("", progress.completedRoundsCsv)

            val legacyPractice = migratedDb.dailyPracticeDao().getByDate("2026-11-17")
            assertNotNull(legacyPractice)
            assertEquals(720, legacyPractice!!.secondsPractised)
            assertEquals(0, legacyPractice.readingSeconds)
            assertEquals(0, legacyPractice.dictationSeconds)
            assertEquals(0, legacyPractice.roundsCompleted)

            val repo = AppRepository(context, migratedDb, SeedRepository(context))
            repo.addPracticeSeconds(
                seconds = 180,
                sessionType = PracticeSessionType.READING,
                dateIsoOverride = "2026-11-17"
            )
            val newTodayRounds = repo.recordStoryRoundCompleted(
                textId = "level1_cycling",
                roundIndex = 0,
                totalRounds = 2,
                dateIsoOverride = "2026-11-18"
            )
            assertEquals(1, newTodayRounds)
            val cyclingProgress = migratedDb.textProgressDao().getById("level1_cycling")!!
            assertEquals("0", cyclingProgress.completedRoundsCsv)
            assertFalse(cyclingProgress.passedReading)

            val afterRound2 = repo.recordStoryRoundCompleted(
                textId = "level1_cycling",
                roundIndex = 1,
                totalRounds = 2,
                dateIsoOverride = "2026-11-18"
            )
            assertEquals(2, afterRound2)
            val cyclingDone = migratedDb.textProgressDao().getById("level1_cycling")!!
            assertEquals("0,1", cyclingDone.completedRoundsCsv)
            assertTrue(cyclingDone.passedReading)

            val updatedNov17 = migratedDb.dailyPracticeDao().getByDate("2026-11-17")!!
            assertEquals(900, updatedNov17.secondsPractised)
            assertEquals(180, updatedNov17.readingSeconds)

            val roundsMap = repo.observeDailyRoundsMap().first()
            assertEquals(2, roundsMap["2026-11-18"])
        } finally {
            migratedDb.close()
        }
    }

    @Test
    fun `SettingsDataStore migrates legacy minutes goal to rounds and persists privacy and advanced flags`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val testDataStore = PreferenceDataStoreFactory.create(scope = backgroundScope) {
            tempFolder.newFile("settings_test_1.preferences_pb")
        }
        val store = SettingsDataStore(testDataStore)

        // Verify defaults
        val initial = store.settingsFlow.first()
        assertEquals(3, initial.dailyGoalRounds)
        assertEquals(false, initial.advancedDictationEnabled)
        assertEquals(false, initial.keepDiagnosticRecordings)
        assertEquals(ReadingListenerDefaultPreference.ASK_EVERY_TIME, initial.readingListenerDefault)
        assertNull(initial.lastReadingListenerMode)
        assertEquals(PracticeDay.ALL_DAYS, initial.practiceDays)
        assertEquals(false, initial.reminderEnabled)
        assertEquals(17, initial.reminderHour)
        assertEquals(0, initial.reminderMinute)

        // Legacy minutes goal migrates to nearest rounds option
        val legacyMinutesKey = intPreferencesKey("daily_goal_minutes")
        testDataStore.edit { it[legacyMinutesKey] = 15 }
        assertEquals(4, store.settingsFlow.first().dailyGoalRounds)
        testDataStore.edit { it[legacyMinutesKey] = 5 }
        assertEquals(2, store.settingsFlow.first().dailyGoalRounds)

        // Explicit rounds + parent settings + human listener mode preferences
        val chosenDays = setOf(PracticeDay.SATURDAY, PracticeDay.MONDAY, PracticeDay.WEDNESDAY)
        store.setDailyGoalRounds(5)
        store.setPracticeDays(chosenDays)
        store.setReminderTime(18, 30)
        store.setReminderEnabled(true)
        store.setAdvancedDictationEnabled(true)
        store.setKeepDiagnosticRecordings(true)
        store.setReadingListenerDefault(ReadingListenerDefaultPreference.HUMAN)
        store.setLastReadingListenerMode(ReadingListenerMode.HUMAN)

        val updated: AppSettings = store.settingsFlow.first()
        assertEquals(5, updated.dailyGoalRounds)
        assertEquals(chosenDays, updated.practiceDays)
        assertEquals(true, updated.reminderEnabled)
        assertEquals(18, updated.reminderHour)
        assertEquals(30, updated.reminderMinute)
        assertEquals(true, updated.advancedDictationEnabled)
        assertEquals(true, updated.keepDiagnosticRecordings)
        assertEquals(ReadingListenerDefaultPreference.HUMAN, updated.readingListenerDefault)
        assertEquals(ReadingListenerMode.HUMAN, updated.lastReadingListenerMode)

        store.setReadingListenerDefault(ReadingListenerDefaultPreference.APP)
        store.setLastReadingListenerMode(ReadingListenerMode.APP)
        val updated2 = store.settingsFlow.first()
        assertEquals(ReadingListenerDefaultPreference.APP, updated2.readingListenerDefault)
        assertEquals(ReadingListenerMode.APP, updated2.lastReadingListenerMode)

        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val shadowAlarm = Shadows.shadowOf(alarmManager)

        ReminderScheduler.scheduleOrCancel(context, updated)
        assertNotNull(shadowAlarm.nextScheduledAlarm)

        store.setReminderEnabled(false)
        ReminderScheduler.scheduleOrCancel(context, store.settingsFlow.first())
        assertNull(shadowAlarm.nextScheduledAlarm)
    }

    @Test
    fun `ReminderAlarmReceiver posts rounds notification only when rounds goal not met and ReminderBootReceiver reschedules`() = runTest {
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

            store.setDailyGoalRounds(3)
            store.setPracticeDays(PracticeDay.ALL_DAYS)
            store.setReminderTime(17, 0)
            store.setReminderEnabled(true)
            notificationManager.cancelAll()

            // 1. Goal not met (0 / 3 rounds) -> posts notification mentioning remaining rounds
            ReminderAlarmReceiver.handleAlarmTrigger(
                context = app,
                settingsDataStore = store,
                repository = repo
            )
            val posted = shadowNotificationManager.getNotification(ReminderNotificationHelper.NOTIFICATION_ID)
            assertNotNull("Expected daily reminder notification when rounds goal is not met", posted)
            val bodyText = posted.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
            assertTrue("Unexpected notification text: $bodyText", bodyText.contains("بقيت لك 3 جولات اليوم"))
            assertNotNull(posted.contentIntent)

            // 2. Goal met (3 / 3 rounds) -> does NOT post notification
            notificationManager.cancelAll()
            repo.incrementDailyRounds(3)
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

    @Test
    fun `P0-4 privacy cleanup deletes recordings and paper photos and error patterns report aggregates plain Arabic`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val recDir = WavRecorder.getRecordingsDir(context).apply { mkdirs() }
        val photoDir = WavRecorder.getPaperPhotosDir(context).apply { mkdirs() }

        val now = 1_700_000_000_000L
        val recentWav = File(recDir, "recent.wav").apply {
            writeBytes(ByteArray(64))
            setLastModified(now - 2L * 24L * 3600L * 1000L) // 2 days old
        }
        val expiredWav = File(recDir, "expired.wav").apply {
            writeBytes(ByteArray(64))
            setLastModified(now - 9L * 24L * 3600L * 1000L) // 9 days old (> 7 days)
        }
        val paperPhoto = File(photoDir, "paper_test.jpg").apply { writeBytes(ByteArray(32)) }

        // Keep diagnostic recordings ON -> deletes only > 7 day file, keeps recent file
        WavRecorder.cleanupRecordings(context, keepForDiagnostic = true, retentionDays = 7, nowMillis = now)
        assertTrue(recentWav.exists())
        assertFalse(expiredWav.exists())

        // Keep diagnostic recordings OFF (default) -> deletes all WAVs; paper cleanup deletes photos
        WavRecorder.cleanupRecordings(context, keepForDiagnostic = false, retentionDays = 7, nowMillis = now)
        WavRecorder.cleanupPaperPhotos(context)
        assertFalse(recentWav.exists())
        assertFalse(paperPhoto.exists())

        // Error pattern aggregation produces plain-Arabic patterns and excludes UNCERTAIN/overridden
        val inMemoryDb = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val repo = AppRepository(context, inMemoryDb, SeedRepository(context))
            repo.logDictationMistake(
                textId = "level1_goal",
                mode = DictationMode.AUDIO,
                inputMethod = DictationInputMethod.STAGED,
                expectedWord = "المدرسة",
                typedWord = "المدرسه",
                category = DictationCategory.TA_MARBUTA_HA
            )
            repo.logDictationMistake(
                textId = "level1_goal",
                mode = DictationMode.AUDIO,
                inputMethod = DictationInputMethod.STAGED,
                expectedWord = "سؤال",
                typedWord = "سوال",
                category = DictationCategory.HAMZAT
            )
            repo.logReadingAttempt(
                textId = "level1_goal",
                sentenceId = "s1",
                expectedSentence = "ذَهَبَ سَامِي إِلَى المَلْعَبِ.",
                engineMode = SpeechEngineMode.DEVICE,
                deviceTranscript = "ذهب سامي الملعب",
                geminiTranscript = null,
                alternatives = emptyList(),
                wordResults = listOf(
                    WordResult(0, "ذَهَبَ", "ذهب", WordStatus.CORRECT),
                    WordResult(1, "سَامِي", "سامي", WordStatus.UNCERTAIN), // must be ignored!
                    WordResult(2, "إِلَى", null, WordStatus.SKIPPED),       // small skipped word -> حذف الكلمات الصغيرة
                    WordResult(3, "المَلْعَبِ", "الملعب", WordStatus.CORRECT)
                ),
                extraWords = emptyList(),
                durationMs = 3_000L,
                wavFileName = null,
                engineNote = null
            )

            val patterns = repo.observeErrorPatterns().first()
            val titles = patterns.map { it.patternTitleAr }
            assertTrue("Expected التاء المربوطة/الهاء in $titles", "التاء المربوطة/الهاء" in titles)
            assertTrue("Expected الهمزات in $titles", "الهمزات" in titles)
            assertTrue("Expected حذف الكلمات الصغيرة in $titles", "حذف الكلمات الصغيرة" in titles)
        } finally {
            inMemoryDb.close()
        }
    }

    @Test
    fun `Room MIGRATION_3_4 preserves v3 rows and human pass unlocks next level identically to AI pass`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbFile = tempFolder.newFile("v3_to_v4_human_listener.db")
        if (dbFile.exists()) dbFile.delete()

        val rawV3 = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        try {
            rawV3.execSQL(
                "CREATE TABLE IF NOT EXISTS `text_progress` (`textId` TEXT NOT NULL, `passedReading` INTEGER NOT NULL, `bestAccuracy` REAL NOT NULL, `bestWcpm` REAL NOT NULL, `questionsAnswered` INTEGER NOT NULL, `passedDictationModesCsv` TEXT NOT NULL, `completedRoundsCsv` TEXT NOT NULL DEFAULT '', PRIMARY KEY(`textId`))"
            )
            rawV3.execSQL(
                "CREATE TABLE IF NOT EXISTS `reading_attempt_logs` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `timestamp` INTEGER NOT NULL, `textId` TEXT NOT NULL, `sentenceId` TEXT NOT NULL, `expectedSentence` TEXT NOT NULL, `engineMode` TEXT NOT NULL, `deviceTranscript` TEXT, `geminiTranscript` TEXT, `alternativesJson` TEXT NOT NULL, `perWordResultJson` TEXT NOT NULL, `extraWordsJson` TEXT NOT NULL, `durationMs` INTEGER NOT NULL, `overriddenCount` INTEGER NOT NULL, `overriddenWordsJson` TEXT NOT NULL, `wavFileName` TEXT, `engineNote` TEXT)"
            )
            rawV3.execSQL(
                "CREATE TABLE IF NOT EXISTS `reading_session_summaries` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `timestamp` INTEGER NOT NULL, `textId` TEXT NOT NULL, `readingNumber` INTEGER NOT NULL, `accuracy` REAL NOT NULL, `wcpm` REAL NOT NULL)"
            )
            rawV3.execSQL(
                "CREATE TABLE IF NOT EXISTS `dictation_mistakes` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `timestamp` INTEGER NOT NULL, `textId` TEXT NOT NULL, `mode` TEXT NOT NULL, `inputMethod` TEXT NOT NULL, `expectedWord` TEXT NOT NULL, `typedWord` TEXT NOT NULL, `categoryName` TEXT NOT NULL, `wasOverridden` INTEGER NOT NULL)"
            )
            rawV3.execSQL(
                "CREATE TABLE IF NOT EXISTS `word_bank` (`word` TEXT NOT NULL, `correctForm` TEXT NOT NULL, `source` TEXT NOT NULL, `categoryName` TEXT NOT NULL, `wrongCount` INTEGER NOT NULL, `lastSeenTimestamp` INTEGER NOT NULL, PRIMARY KEY(`word`))"
            )
            rawV3.execSQL(
                "CREATE TABLE IF NOT EXISTS `daily_practice` (`dateIso` TEXT NOT NULL, `secondsPractised` INTEGER NOT NULL, `readingSeconds` INTEGER NOT NULL DEFAULT 0, `dictationSeconds` INTEGER NOT NULL DEFAULT 0, `lastUpdatedMillis` INTEGER NOT NULL DEFAULT 0, `roundsCompleted` INTEGER NOT NULL DEFAULT 0, PRIMARY KEY(`dateIso`))"
            )

            // Seed one existing v3 AI-passed story + attempt + summary
            rawV3.execSQL(
                "INSERT INTO `text_progress` VALUES ('level1_goal', 1, 0.94, 42.0, 2, '', '0,1')"
            )
            rawV3.execSQL(
                "INSERT INTO `reading_attempt_logs` VALUES (1, 1700000000000, 'level1_goal', 's1', 'ذَهَبَ سَامِي إِلَى المَلْعَبِ.', 'DEVICE', 'ذهب سامي الى الملعب', NULL, '[]', '[]', '[]', 4000, 0, '[]', NULL, NULL)"
            )
            rawV3.execSQL(
                "INSERT INTO `reading_session_summaries` VALUES (1, 1700000000000, 'level1_goal', 1, 0.94, 42.0)"
            )
            rawV3.version = 3
        } finally {
            rawV3.close()
        }

        val migratedDb = Room.databaseBuilder(
            context,
            AppDatabase::class.java,
            dbFile.absolutePath
        )
            .addMigrations(AppDatabase.MIGRATION_3_4, AppDatabase.MIGRATION_4_5)
            .allowMainThreadQueries()
            .build()

        try {
            // Existing v3 rows default new human flags to false
            val existingProgress = migratedDb.textProgressDao().getById("level1_goal")!!
            assertTrue(existingProgress.passedReading)
            assertFalse(existingProgress.passedByHuman)

            val existingAttempt = migratedDb.readingAttemptLogDao().getById(1L)!!
            assertEquals("DEVICE", existingAttempt.engineMode)
            assertFalse(existingAttempt.isHumanGraded)

            val existingSummaries = migratedDb.readingSessionSummaryDao().observeAll().first()
            assertEquals(1, existingSummaries.size)
            assertFalse(existingSummaries.first().isHumanGraded)

            val seedRepo = SeedRepository(context)
            val repo = AppRepository(context, migratedDb, seedRepo)
            val level1Texts = seedRepo.getTextsForLevel(1)
            assertEquals(6, level1Texts.size)

            // Log a human-graded sentence attempt and verify engineMode = "HUMAN" and isHumanGraded = true
            val humanWords = buildHumanGradedWordResults("ذَهَبَ سَامِي إِلَى المَلْعَبِ.", setOf(3))
            val humanAttemptId = repo.logHumanReadingAttempt(
                textId = "level1_cycling",
                sentenceId = "s1",
                expectedSentence = "ذَهَبَ سَامِي إِلَى المَلْعَبِ.",
                wordResults = humanWords,
                durationMs = 5_000L
            )
            val savedHumanAttempt = migratedDb.readingAttemptLogDao().getById(humanAttemptId)!!
            assertEquals(ENGINE_MODE_HUMAN, savedHumanAttempt.engineMode)
            assertTrue(savedHumanAttempt.isHumanGraded)
            assertNull(savedHumanAttempt.wavFileName)
            assertNull(savedHumanAttempt.deviceTranscript)
            assertNull(savedHumanAttempt.geminiTranscript)
            assertEquals(HUMAN_EVALUATION_LABEL_AR, savedHumanAttempt.engineNote)

            // Deferred human decision ("نعيد القصة لاحقًا") must NOT pass the story, but counts daily round
            val roundsAfterDefer = repo.recordHumanStoryDeferred(
                textId = "level1_cycling",
                accuracy = 0.75f,
                wcpm = 24f,
                dateIsoOverride = "2026-11-20"
            )
            assertEquals(1, roundsAfterDefer)
            val cyclingAfterDefer = migratedDb.textProgressDao().getById("level1_cycling")
            assertFalse(cyclingAfterDefer?.passedReading == true)
            assertEquals(setOf(1), repo.observeUnlockedLevels().first())

            // Pass the remaining 5 Level 1 stories via human listener decision ("يجتاز الدرس")
            val remainingLevel1 = level1Texts.filter { it.id != "level1_goal" }
            remainingLevel1.forEach { story ->
                repo.recordHumanStoryPass(
                    textId = story.id,
                    totalRounds = 2,
                    accuracy = 0.80f, // Even below 90% auto threshold, explicit human pass unlocks mastery!
                    wcpm = 30f,
                    dateIsoOverride = "2026-11-20"
                )
            }

            // Answering comprehension questions afterwards must NOT revoke the human pass
            repo.recordQuestionsAnswered("level1_cycling", 1)

            val cyclingAfterPass = migratedDb.textProgressDao().getById("level1_cycling")!!
            assertTrue(cyclingAfterPass.passedReading)
            assertTrue(cyclingAfterPass.passedByHuman)
            assertEquals("0,1", cyclingAfterPass.completedRoundsCsv)

            // Level 2 is now unlocked identically to an AI pass!
            val unlockedLevels = repo.observeUnlockedLevels().first()
            assertTrue("Expected level 2 unlocked after human passes, got $unlockedLevels", 2 in unlockedLevels)

            // Daily rounds counted both deferred and passed human sessions (1 + 5 = 6)
            val dailyRounds = repo.observeDailyRoundsMap().first()
            assertEquals(6, dailyRounds["2026-11-20"])

            // Reading session summaries carry isHumanGraded = true for parent progress display
            val allSummaries = migratedDb.readingSessionSummaryDao().observeAll().first()
            assertTrue(allSummaries.any { it.textId == "level1_cycling" && it.isHumanGraded })
        } finally {
            migratedDb.close()
        }
    }
}
