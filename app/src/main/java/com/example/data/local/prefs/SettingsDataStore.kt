package com.example.data.local.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.domain.model.GeminiModelsConfig
import com.example.domain.model.MasteryConfig
import com.example.domain.model.PracticeDay
import com.example.domain.model.ReadingListenerDefaultPreference
import com.example.domain.model.ReadingListenerMode
import com.example.domain.model.SpeechEngineMode
import com.example.domain.practice.PracticeGoalLogic
import com.example.domain.progress.LevelControls
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.util.concurrent.atomic.AtomicReference

/** DataStore file name -> datastore/qiraa_settings.preferences_pb (referenced by the backup rules). */
private const val SETTINGS_DATASTORE_NAME = "qiraa_settings"

private val Context.appDataStore: DataStore<Preferences> by preferencesDataStore(name = SETTINGS_DATASTORE_NAME)

data class AppSettings(
    val aiEnabled: Boolean = false,
    val hasApiKey: Boolean = false,
    val aiHintDismissed: Boolean = false,
    val ttsNoticeDismissed: Boolean = false,
    val offlineArabicUnsupported: Boolean = false,
    val engineMode: SpeechEngineMode = SpeechEngineMode.DEVICE,
    val storyTextSizeSp: Float = MasteryConfig.DEFAULT_TEXT_SIZE_SP,
    val isPinSet: Boolean = false,
    val modelsConfig: GeminiModelsConfig = GeminiModelsConfig(),
    val dailyGoalRounds: Int = MasteryConfig.DAILY_GOAL_ROUNDS_DEFAULT,
    val dailyGoalMinutes: Int = MasteryConfig.DAILY_GOAL_MINUTES,
    val practiceDays: Set<PracticeDay> = PracticeDay.ALL_DAYS,
    val reminderEnabled: Boolean = false,
    val reminderHour: Int = MasteryConfig.DEFAULT_REMINDER_HOUR,
    val reminderMinute: Int = MasteryConfig.DEFAULT_REMINDER_MINUTE,
    val advancedDictationEnabled: Boolean = false,
    val keepDiagnosticRecordings: Boolean = false,
    val readingListenerDefault: ReadingListenerDefaultPreference = ReadingListenerDefaultPreference.ASK_EVERY_TIME,
    val lastReadingListenerMode: ReadingListenerMode? = null,
    /** Parent's explicit consent to send the child's voice/photos to Gemini. Default: no. */
    val childDataAiConsent: Boolean = false,
    val childDataAiConsentAtMs: Long = 0L,
    /** Parent choice: levels 1..N are open in addition to the levels the child earned. */
    val parentUnlockedUpToLevel: Int = 1,
    /** Stories the parent hid from the child's home screen. */
    val hiddenStoryIds: Set<String> = emptySet(),
    /** Highlights the active sentence and dims the rest in the READ step. Default: on. */
    val readingRulerEnabled: Boolean = true
) {
    /**
     * True only when AI is on, a key exists AND the parent consented to child data leaving the device.
     * Gate for every feature that uploads child audio/photos or shows the smart summary.
     */
    val childDataAiAllowed: Boolean
        get() = aiEnabled && hasApiKey && childDataAiConsent
}

class SettingsDataStore(
    private val dataStore: DataStore<Preferences>,
    private val decryptApiKey: (String) -> String = KeystoreCrypto::decrypt,
    /**
     * True when the stored ciphertext really decrypts to a non-blank key. Overridable for tests;
     * production uses the AndroidKeyStore-backed [decryptApiKey].
     */
    private val apiKeyUsable: (String) -> Boolean = { decryptApiKey(it).isNotBlank() }
) {
    constructor(context: Context) : this(context.appDataStore)

    /** Last ciphertext known to decrypt fine (avoids a Keystore call on every settings emission). */
    private val knownGoodCipher = AtomicReference<String?>(null)

    private fun isCipherUsable(cipher: String): Boolean {
        if (cipher.isBlank()) return false
        if (knownGoodCipher.get() == cipher) return true
        val ok = try {
            apiKeyUsable(cipher)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
        if (ok) knownGoodCipher.set(cipher)
        return ok
    }

    private object Keys {
        val AI_ENABLED = booleanPreferencesKey("ai_enabled")
        val ENCRYPTED_API_KEY = stringPreferencesKey("encrypted_api_key")
        val AI_HINT_DISMISSED = booleanPreferencesKey("ai_hint_dismissed")
        val TTS_NOTICE_DISMISSED = booleanPreferencesKey("tts_notice_dismissed")
        val OFFLINE_ARABIC_UNSUPPORTED = booleanPreferencesKey("offline_arabic_unsupported")
        val ENGINE_MODE = stringPreferencesKey("engine_mode")
        val STORY_TEXT_SIZE_SP = floatPreferencesKey("story_text_size_sp")
        val PARENT_PIN_HASH = stringPreferencesKey("parent_pin_hash")
        val MODEL_TRANSCRIPTION = stringPreferencesKey("model_transcription")
        val MODEL_COACH = stringPreferencesKey("model_coach")
        val MODEL_VISION = stringPreferencesKey("model_vision")
        val MODEL_IMAGE = stringPreferencesKey("model_image")
        val MODEL_TTS = stringPreferencesKey("model_tts")
        val TTS_VOICE = stringPreferencesKey("tts_voice")
        val MODELS_EXPLICIT_VERSION = intPreferencesKey("models_explicit_version")
        val DAILY_GOAL_MINUTES = intPreferencesKey("daily_goal_minutes")
        val DAILY_GOAL_ROUNDS = intPreferencesKey("daily_goal_rounds")
        val PRACTICE_DAYS_CSV = stringPreferencesKey("practice_days_csv")
        val REMINDER_ENABLED = booleanPreferencesKey("reminder_enabled")
        val REMINDER_HOUR = intPreferencesKey("reminder_hour")
        val REMINDER_MINUTE = intPreferencesKey("reminder_minute")
        val ADVANCED_DICTATION_ENABLED = booleanPreferencesKey("advanced_dictation_enabled")
        val KEEP_DIAGNOSTIC_RECORDINGS = booleanPreferencesKey("keep_diagnostic_recordings")
        val READING_LISTENER_DEFAULT = stringPreferencesKey("reading_listener_default")
        val LAST_READING_LISTENER_MODE = stringPreferencesKey("last_reading_listener_mode")
        val CHILD_DATA_AI_CONSENT = booleanPreferencesKey("child_data_ai_consent")
        val CHILD_DATA_AI_CONSENT_AT_MS = longPreferencesKey("child_data_ai_consent_at_ms")
        val PARENT_UNLOCKED_UP_TO_LEVEL = intPreferencesKey("parent_unlocked_up_to_level")
        val HIDDEN_STORY_IDS_CSV = stringPreferencesKey("hidden_story_ids_csv")
        val READING_RULER_ENABLED = booleanPreferencesKey("reading_ruler_enabled")
    }

    private fun parseHiddenIds(csv: String?): Set<String> =
        csv.orEmpty().split(",").map { it.trim() }.filter { it.isNotEmpty() }.toSet()

    /** Level controls only (no Keystore work); drives level unlocking and the child's home list. */
    val levelControlsFlow: Flow<LevelControls> = dataStore.data.map { prefs ->
        LevelControls(
            parentUnlockedUpToLevel = (prefs[Keys.PARENT_UNLOCKED_UP_TO_LEVEL] ?: 1).coerceAtLeast(1),
            hiddenStoryIds = parseHiddenIds(prefs[Keys.HIDDEN_STORY_IDS_CSV])
        )
    }.distinctUntilChanged()

    suspend fun setParentUnlockedUpToLevel(level: Int) {
        dataStore.edit { prefs ->
            prefs[Keys.PARENT_UNLOCKED_UP_TO_LEVEL] = level.coerceAtLeast(1)
        }
    }

    suspend fun setHiddenStoryIds(ids: Set<String>) {
        dataStore.edit { prefs ->
            prefs[Keys.HIDDEN_STORY_IDS_CSV] = ids.filter { it.isNotBlank() }.sorted().joinToString(",")
        }
    }

    /** Atomically reads the current level controls, applies [transform] and stores the result. */
    suspend fun updateLevelControls(transform: (LevelControls) -> LevelControls) {
        dataStore.edit { prefs ->
            val current = LevelControls(
                parentUnlockedUpToLevel = (prefs[Keys.PARENT_UNLOCKED_UP_TO_LEVEL] ?: 1).coerceAtLeast(1),
                hiddenStoryIds = parseHiddenIds(prefs[Keys.HIDDEN_STORY_IDS_CSV])
            )
            val next = transform(current)
            prefs[Keys.PARENT_UNLOCKED_UP_TO_LEVEL] = next.parentUnlockedUpToLevel.coerceAtLeast(1)
            prefs[Keys.HIDDEN_STORY_IDS_CSV] =
                next.hiddenStoryIds.filter { it.isNotBlank() }.sorted().joinToString(",")
        }
    }

    suspend fun getLevelControls(): LevelControls = levelControlsFlow.first()

    val settingsFlow: Flow<AppSettings> = dataStore.data.map { prefs ->
        val defaults = GeminiModelsConfig()
        val encryptedKey = prefs[Keys.ENCRYPTED_API_KEY].orEmpty()
        // Ciphertext alone is not enough: after a restore the Keystore key is gone and the
        // ciphertext decrypts to "" (ghost key). Only a really usable key counts.
        val hasKey = isCipherUsable(encryptedKey)
        val defaultMode = if (hasKey) SpeechEngineMode.BOTH else SpeechEngineMode.DEVICE
        val storedEngineName = prefs[Keys.ENGINE_MODE]
        val engineMode = storedEngineName
            ?.let { name -> SpeechEngineMode.entries.firstOrNull { it.name == name } }
            ?: defaultMode

        val rawLegacyMinutes = prefs[Keys.DAILY_GOAL_MINUTES]
        val rawStoredRounds = prefs[Keys.DAILY_GOAL_ROUNDS]
        val goalRounds = when {
            rawStoredRounds != null && rawStoredRounds in MasteryConfig.DAILY_GOAL_ROUNDS_CHOICES -> rawStoredRounds
            rawLegacyMinutes != null -> PracticeGoalLogic.migrateMinutesGoalToRounds(rawLegacyMinutes)
            else -> MasteryConfig.DAILY_GOAL_ROUNDS_DEFAULT
        }
        val goalMinutes = PracticeGoalLogic.approxMinutesForRounds(goalRounds)

        val explicitModelsVersion = prefs[Keys.MODELS_EXPLICIT_VERSION] ?: 0
        fun resolveTextRoleModel(stored: String?, fallback: String): String {
            val trimmed = stored?.trim().orEmpty()
            if (trimmed.isEmpty()) return fallback
            // For users upgrading from older installs who never explicitly chose gemini-4-hydrogen
            // in the new settings UI, migrate the old default automatically to fast flash auto.
            if (explicitModelsVersion < CURRENT_MODELS_EXPLICIT_VERSION &&
                trimmed.equals(GeminiModelsConfig.LEGACY_DEFAULT_TEXT_MODEL, ignoreCase = true)
            ) {
                return fallback
            }
            return trimmed
        }

        AppSettings(
            aiEnabled = if (hasKey) (prefs[Keys.AI_ENABLED] ?: true) else false,
            hasApiKey = hasKey,
            aiHintDismissed = prefs[Keys.AI_HINT_DISMISSED] ?: false,
            ttsNoticeDismissed = prefs[Keys.TTS_NOTICE_DISMISSED] ?: false,
            offlineArabicUnsupported = prefs[Keys.OFFLINE_ARABIC_UNSUPPORTED] ?: false,
            engineMode = engineMode,
            storyTextSizeSp = (prefs[Keys.STORY_TEXT_SIZE_SP] ?: MasteryConfig.DEFAULT_TEXT_SIZE_SP)
                .coerceIn(MasteryConfig.MIN_TEXT_SIZE_SP, MasteryConfig.MAX_TEXT_SIZE_SP),
            isPinSet = !prefs[Keys.PARENT_PIN_HASH].isNullOrBlank(),
            modelsConfig = GeminiModelsConfig(
                transcriptionModel = resolveTextRoleModel(
                    prefs[Keys.MODEL_TRANSCRIPTION],
                    defaults.transcriptionModel
                ),
                coachModel = resolveTextRoleModel(
                    prefs[Keys.MODEL_COACH],
                    defaults.coachModel
                ),
                visionModel = resolveTextRoleModel(
                    prefs[Keys.MODEL_VISION],
                    defaults.visionModel
                ),
                imageModel = prefs[Keys.MODEL_IMAGE]?.takeIf { it.isNotBlank() }
                    ?: defaults.imageModel,
                ttsModel = prefs[Keys.MODEL_TTS]?.takeIf { it.isNotBlank() }
                    ?: defaults.ttsModel,
                ttsVoice = prefs[Keys.TTS_VOICE]?.takeIf { it.isNotBlank() }
                    ?: defaults.ttsVoice
            ),
            dailyGoalRounds = goalRounds,
            dailyGoalMinutes = goalMinutes,
            practiceDays = PracticeDay.fromCsvOrDefault(prefs[Keys.PRACTICE_DAYS_CSV]),
            reminderEnabled = prefs[Keys.REMINDER_ENABLED] ?: false,
            reminderHour = (prefs[Keys.REMINDER_HOUR] ?: MasteryConfig.DEFAULT_REMINDER_HOUR).coerceIn(0, 23),
            reminderMinute = (prefs[Keys.REMINDER_MINUTE] ?: MasteryConfig.DEFAULT_REMINDER_MINUTE).coerceIn(0, 59),
            advancedDictationEnabled = prefs[Keys.ADVANCED_DICTATION_ENABLED] ?: false,
            keepDiagnosticRecordings = prefs[Keys.KEEP_DIAGNOSTIC_RECORDINGS] ?: false,
            readingListenerDefault = prefs[Keys.READING_LISTENER_DEFAULT]
                ?.let { name -> ReadingListenerDefaultPreference.entries.firstOrNull { it.name == name } }
                ?: ReadingListenerDefaultPreference.ASK_EVERY_TIME,
            lastReadingListenerMode = prefs[Keys.LAST_READING_LISTENER_MODE]
                ?.let { name -> ReadingListenerMode.entries.firstOrNull { it.name == name } },
            childDataAiConsent = prefs[Keys.CHILD_DATA_AI_CONSENT] ?: false,
            childDataAiConsentAtMs = if (prefs[Keys.CHILD_DATA_AI_CONSENT] == true) {
                prefs[Keys.CHILD_DATA_AI_CONSENT_AT_MS] ?: 0L
            } else {
                0L
            },
            parentUnlockedUpToLevel = (prefs[Keys.PARENT_UNLOCKED_UP_TO_LEVEL] ?: 1).coerceAtLeast(1),
            hiddenStoryIds = parseHiddenIds(prefs[Keys.HIDDEN_STORY_IDS_CSV]),
            readingRulerEnabled = prefs[Keys.READING_RULER_ENABLED] ?: true
        )
    }

    suspend fun getDecryptedApiKey(): String {
        val prefs = dataStore.data.first()
        val encrypted = prefs[Keys.ENCRYPTED_API_KEY].orEmpty()
        return KeystoreCrypto.decrypt(encrypted)
    }

    suspend fun setApiKey(rawApiKey: String) {
        val trimmed = rawApiKey.trim()
        val encrypted = if (trimmed.isEmpty()) "" else KeystoreCrypto.encrypt(trimmed)
        dataStore.edit { prefs ->
            prefs[Keys.ENCRYPTED_API_KEY] = encrypted
            if (trimmed.isEmpty()) {
                prefs[Keys.AI_ENABLED] = false
            } else if (prefs[Keys.ENGINE_MODE] == null) {
                prefs[Keys.ENGINE_MODE] = SpeechEngineMode.BOTH.name
            }
        }
    }

    suspend fun activateAiAndBothMode() {
        dataStore.edit { prefs ->
            prefs[Keys.AI_ENABLED] = true
            prefs[Keys.ENGINE_MODE] = SpeechEngineMode.BOTH.name
            prefs[Keys.AI_HINT_DISMISSED] = true
        }
    }

    suspend fun setAiEnabled(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[Keys.AI_ENABLED] = enabled
            if (enabled && prefs[Keys.ENGINE_MODE] == null) {
                prefs[Keys.ENGINE_MODE] = SpeechEngineMode.BOTH.name
            }
        }
    }

    suspend fun setOfflineArabicUnsupported(unsupported: Boolean) {
        dataStore.edit { prefs ->
            prefs[Keys.OFFLINE_ARABIC_UNSUPPORTED] = unsupported
        }
    }

    suspend fun getOfflineArabicUnsupported(): Boolean {
        return dataStore.data.first()[Keys.OFFLINE_ARABIC_UNSUPPORTED] ?: false
    }

    suspend fun dismissTtsNotice() {
        dataStore.edit { prefs ->
            prefs[Keys.TTS_NOTICE_DISMISSED] = true
        }
    }

    suspend fun setEngineMode(mode: SpeechEngineMode) {
        dataStore.edit { prefs ->
            prefs[Keys.ENGINE_MODE] = mode.name
        }
    }

    suspend fun setStoryTextSizeSp(sizeSp: Float) {
        dataStore.edit { prefs ->
            prefs[Keys.STORY_TEXT_SIZE_SP] = sizeSp.coerceIn(
                MasteryConfig.MIN_TEXT_SIZE_SP,
                MasteryConfig.MAX_TEXT_SIZE_SP
            )
        }
    }

    suspend fun setModelsConfig(config: GeminiModelsConfig) {
        val defaults = GeminiModelsConfig()
        dataStore.edit { prefs ->
            prefs[Keys.MODEL_TRANSCRIPTION] = config.transcriptionModel.trim().ifBlank { defaults.transcriptionModel }
            prefs[Keys.MODEL_COACH] = config.coachModel.trim().ifBlank { defaults.coachModel }
            prefs[Keys.MODEL_VISION] = config.visionModel.trim().ifBlank { defaults.visionModel }
            prefs[Keys.MODEL_IMAGE] = config.imageModel.trim().ifBlank { defaults.imageModel }
            prefs[Keys.MODEL_TTS] = config.ttsModel.trim().ifBlank { defaults.ttsModel }
            prefs[Keys.TTS_VOICE] = config.ttsVoice.trim().ifBlank { defaults.ttsVoice }
            prefs[Keys.MODELS_EXPLICIT_VERSION] = CURRENT_MODELS_EXPLICIT_VERSION
        }
    }

    suspend fun dismissAiHint() {
        dataStore.edit { prefs ->
            prefs[Keys.AI_HINT_DISMISSED] = true
        }
    }

    suspend fun setParentPin(pin: String) {
        dataStore.edit { prefs ->
            prefs[Keys.PARENT_PIN_HASH] = KeystoreCrypto.hashPin(pin)
        }
    }

    suspend fun verifyParentPin(pin: String): Boolean {
        val prefs = dataStore.data.first()
        val storedHash = prefs[Keys.PARENT_PIN_HASH] ?: return false
        return storedHash == KeystoreCrypto.hashPin(pin)
    }

    suspend fun setDailyGoalRounds(rounds: Int) {
        val valid = if (rounds in MasteryConfig.DAILY_GOAL_ROUNDS_CHOICES) {
            rounds
        } else {
            MasteryConfig.DAILY_GOAL_ROUNDS_DEFAULT
        }
        dataStore.edit { prefs ->
            prefs[Keys.DAILY_GOAL_ROUNDS] = valid
            prefs[Keys.DAILY_GOAL_MINUTES] = PracticeGoalLogic.approxMinutesForRounds(valid)
        }
    }

    suspend fun setDailyGoalMinutes(minutes: Int) {
        dataStore.edit { prefs ->
            prefs[Keys.DAILY_GOAL_MINUTES] = minutes
            prefs.remove(Keys.DAILY_GOAL_ROUNDS)
        }
    }

    suspend fun setAdvancedDictationEnabled(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[Keys.ADVANCED_DICTATION_ENABLED] = enabled
        }
    }

    suspend fun setKeepDiagnosticRecordings(keep: Boolean) {
        dataStore.edit { prefs ->
            prefs[Keys.KEEP_DIAGNOSTIC_RECORDINGS] = keep
        }
    }

    suspend fun setReadingListenerDefault(preference: ReadingListenerDefaultPreference) {
        dataStore.edit { prefs ->
            prefs[Keys.READING_LISTENER_DEFAULT] = preference.name
        }
    }

    suspend fun setLastReadingListenerMode(mode: ReadingListenerMode) {
        dataStore.edit { prefs ->
            prefs[Keys.LAST_READING_LISTENER_MODE] = mode.name
        }
    }

    suspend fun setReadingRulerEnabled(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[Keys.READING_RULER_ENABLED] = enabled
        }
    }

    /** Records (or revokes) the parent's consent to send child audio/photos to Gemini. Takes effect immediately. */
    suspend fun setChildDataAiConsent(consent: Boolean, nowMs: Long = System.currentTimeMillis()) {
        dataStore.edit { prefs ->
            prefs[Keys.CHILD_DATA_AI_CONSENT] = consent
            if (consent) {
                prefs[Keys.CHILD_DATA_AI_CONSENT_AT_MS] = nowMs
            } else {
                prefs.remove(Keys.CHILD_DATA_AI_CONSENT_AT_MS)
            }
        }
    }

    suspend fun setPracticeDays(days: Set<PracticeDay>) {
        dataStore.edit { prefs ->
            prefs[Keys.PRACTICE_DAYS_CSV] = PracticeDay.toCsv(days)
        }
    }

    suspend fun setReminderEnabled(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[Keys.REMINDER_ENABLED] = enabled
        }
    }

    suspend fun setReminderTime(hour: Int, minute: Int) {
        dataStore.edit { prefs ->
            prefs[Keys.REMINDER_HOUR] = hour.coerceIn(0, 23)
            prefs[Keys.REMINDER_MINUTE] = minute.coerceIn(0, 59)
        }
    }

    companion object {
        const val CURRENT_MODELS_EXPLICIT_VERSION = 2
    }
}
