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
import com.example.data.seed.SeedRepository
import com.example.data.speech.AudioPlayer
import com.example.data.speech.DeviceListener
import com.example.data.speech.ReadingCoordinator
import com.example.data.speech.TtsEngine
import com.example.data.speech.WavRecorder
import com.example.data.speech.WordSpeaker
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory

class AppContainer(application: Application) {
    val moshi: Moshi = Moshi.Builder().add(KotlinJsonAdapterFactory()).build()

    val database: AppDatabase = Room.databaseBuilder(
        application,
        AppDatabase::class.java,
        "qiraa_imlaa_db"
    ).build()

    val seedRepository: SeedRepository = SeedRepository(application, moshi)
    val bundledContent: BundledContent = BundledContent(application, moshi)
    val settingsDataStore: SettingsDataStore = SettingsDataStore(application)
    val repository: AppRepository = AppRepository(application, database, seedRepository, moshi)

    val wavRecorder: WavRecorder = WavRecorder(application)
    val audioPlayer: AudioPlayer = AudioPlayer()
    val ttsEngine: TtsEngine = TtsEngine(application)
    val deviceListener: DeviceListener = DeviceListener(application, settingsDataStore).also {
        it.initializeStartupSupport()
    }

    val aiProvider: AiProvider = GeminiProvider(application, settingsDataStore)
    val geminiListener: GeminiListener = GeminiListener(aiProvider, settingsDataStore)
    val wordSpeaker: WordSpeaker = WordSpeaker(ttsEngine, audioPlayer, aiProvider, settingsDataStore)

    val readingCoordinator: ReadingCoordinator = ReadingCoordinator(
        context = application,
        wavRecorder = wavRecorder,
        deviceListener = deviceListener,
        geminiListener = geminiListener
    )
}

class QiraaApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
