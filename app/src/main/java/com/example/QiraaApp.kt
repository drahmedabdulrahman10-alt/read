package com.example

import android.app.Application
import androidx.room.Room
import com.example.data.ai.AiProvider
import com.example.data.ai.GeminiListener
import com.example.data.ai.GeminiProvider
import com.example.data.content.BundledContent
import com.example.data.local.AppRepository
import com.example.data.local.db.AppDatabase
import com.example.data.local.prefs.SettingsDataStore
import com.example.data.reminder.ReminderNotificationHelper
import com.example.data.reminder.ReminderScheduler
import com.example.data.seed.SeedRepository
import com.example.data.speech.AudioPlayer
import com.example.data.speech.DeviceListener
import com.example.data.speech.ReadingCoordinator
import com.example.data.speech.TtsEngine
import com.example.data.speech.WavRecorder
import com.example.data.speech.WordSpeaker
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class AppContainer(application: Application) {
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val moshi: Moshi = Moshi.Builder().add(KotlinJsonAdapterFactory()).build()

    val database: AppDatabase = Room.databaseBuilder(
        application,
        AppDatabase::class.java,
        AppDatabase.DATABASE_NAME
    ).addMigrations(
        AppDatabase.MIGRATION_1_2,
        AppDatabase.MIGRATION_2_3,
        AppDatabase.MIGRATION_3_4,
        AppDatabase.MIGRATION_4_5
    ).build()

    val seedRepository: SeedRepository = SeedRepository(application, moshi)
    val bundledContent: BundledContent = BundledContent(application, moshi)
    val settingsDataStore: SettingsDataStore = SettingsDataStore(application)
    val repository: AppRepository = AppRepository(
        application,
        database,
        seedRepository,
        moshi,
        levelControlsFlow = settingsDataStore.levelControlsFlow
    )

    val wavRecorder: WavRecorder = WavRecorder(application)
    val audioPlayer: AudioPlayer = AudioPlayer(application)
    val ttsEngine: TtsEngine = TtsEngine(application)
    val deviceListener: DeviceListener = DeviceListener(application, settingsDataStore).also {
        it.initializeStartupSupport()
    }

    val aiProvider: AiProvider = GeminiProvider(application, settingsDataStore)
    val geminiListener: GeminiListener = GeminiListener(aiProvider, settingsDataStore)
    val wordSpeaker: WordSpeaker = WordSpeaker(
        ttsEngine = ttsEngine,
        audioPlayer = audioPlayer,
        aiProvider = aiProvider,
        settingsDataStore = settingsDataStore,
        bundledContent = bundledContent
    )

    val readingCoordinator: ReadingCoordinator = ReadingCoordinator(
        context = application,
        wavRecorder = wavRecorder,
        deviceListener = deviceListener,
        geminiListener = geminiListener
    )

    init {
        ReminderNotificationHelper.ensureChannelCreated(application)
        appScope.launch {
            runCatching {
                val initialSettings = settingsDataStore.settingsFlow.first()
                repository.cleanupPrivacyMedia(initialSettings.keepDiagnosticRecordings)
                if (initialSettings.reminderEnabled) {
                    ReminderScheduler.scheduleOrCancel(application, initialSettings)
                }
            }
        }
    }
}

class QiraaApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
