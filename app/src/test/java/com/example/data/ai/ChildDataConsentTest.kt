package com.example.data.ai

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.prefs.AppSettings
import com.example.data.local.prefs.SettingsDataStore
import com.example.data.speech.DeviceListener
import com.example.data.speech.EngineTranscript
import com.example.data.speech.ReadingCoordinator
import com.example.data.speech.SpeechListener
import com.example.data.speech.WavRecorder
import com.example.domain.model.SpeechEngineMode
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import kotlin.math.PI
import kotlin.math.sin

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ChildDataConsentTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val encryptedKeyPref = stringPreferencesKey("encrypted_api_key")

    private fun writeSineWav(file: File): File {
        val sampleRate = WavRecorder.SAMPLE_RATE
        val count = sampleRate
        val pcm = ByteArray(count * 2)
        for (i in 0 until count) {
            val v = (sin(2.0 * PI * 320.0 * i / sampleRate) * 0.2 * 32767.0).toInt()
            pcm[i * 2] = (v and 0xFF).toByte()
            pcm[i * 2 + 1] = ((v shr 8) and 0xFF).toByte()
        }
        WavRecorder.writePcmAsWav(pcm, file, sampleRate = sampleRate)
        return file
    }

    // ---- pure guard ------------------------------------------------------------------------

    @Test
    fun `guard blocks everything when AI is disabled`() {
        val off = AppSettings(aiEnabled = false, hasApiKey = true, childDataAiConsent = true)
        assertEquals(
            GeminiAccessGuard.Denial.AI_DISABLED,
            GeminiAccessGuard.checkSettings(off, requiresChildDataConsent = false)
        )
        assertEquals(
            GeminiAccessGuard.Denial.AI_DISABLED,
            GeminiAccessGuard.checkSettings(off, requiresChildDataConsent = true)
        )
    }

    @Test
    fun `guard blocks child audio and image uploads without consent but allows content-only calls`() {
        val noConsent = AppSettings(aiEnabled = true, hasApiKey = true, childDataAiConsent = false)
        assertEquals(
            GeminiAccessGuard.Denial.CHILD_DATA_CONSENT_MISSING,
            GeminiAccessGuard.checkSettings(noConsent, requiresChildDataConsent = true)
        )
        assertNull(GeminiAccessGuard.checkSettings(noConsent, requiresChildDataConsent = false))
    }

    @Test
    fun `guard allows child data uploads when AI is on and consent is given`() {
        val ok = AppSettings(aiEnabled = true, hasApiKey = true, childDataAiConsent = true)
        assertNull(GeminiAccessGuard.checkSettings(ok, requiresChildDataConsent = true))
        assertNull(GeminiAccessGuard.checkSettings(ok, requiresChildDataConsent = false))
    }

    @Test
    fun `childDataAiAllowed needs AI enabled and key and consent`() {
        assertFalse(AppSettings().childDataAiAllowed)
        assertFalse(AppSettings(aiEnabled = true, hasApiKey = true).childDataAiAllowed)
        assertFalse(AppSettings(aiEnabled = false, hasApiKey = true, childDataAiConsent = true).childDataAiAllowed)
        assertFalse(AppSettings(aiEnabled = true, hasApiKey = false, childDataAiConsent = true).childDataAiAllowed)
        assertTrue(AppSettings(aiEnabled = true, hasApiKey = true, childDataAiConsent = true).childDataAiAllowed)
    }

    // ---- real provider, no network is ever reached (key cannot be decrypted in unit tests) --

    @Test
    fun `generateParentSmartSummary fails when AI is disabled even with a key present`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        // A key exists (hasApiKey = true) but the parent turned AI OFF.
        val dataStore = PreferenceDataStoreFactory.create(scope = backgroundScope) {
            tempFolder.newFile("summary_off.preferences_pb")
        }
        dataStore.edit { it[encryptedKeyPref] = "not-a-real-ciphertext" }
        val offStore = SettingsDataStore(dataStore, apiKeyUsable = { true })
        offStore.setAiEnabled(false)
        val settings = offStore.settingsFlow.first()
        assertTrue(settings.hasApiKey)
        assertFalse(settings.aiEnabled)

        val provider = GeminiProvider(context, offStore)
        val res = provider.generateParentSmartSummary("تقرير تجريبي", "gemini-2.5-flash")

        assertTrue(res.isFailure)
        assertEquals(GeminiAccessGuard.AI_DISABLED_MESSAGE_AR, res.exceptionOrNull()?.message)
    }

    @Test
    fun `transcribeAudio and suggestPaperMistakes fail fast without child data consent`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dataStore = PreferenceDataStoreFactory.create(scope = backgroundScope) {
            tempFolder.newFile("no_consent.preferences_pb")
        }
        dataStore.edit { it[encryptedKeyPref] = "not-a-real-ciphertext" }
        val store = SettingsDataStore(dataStore, apiKeyUsable = { true })
        val settings = store.settingsFlow.first()
        assertTrue(settings.aiEnabled && settings.hasApiKey)
        assertFalse(settings.childDataAiConsent)

        val provider = GeminiProvider(context, store)
        val wav = writeSineWav(tempFolder.newFile("child.wav"))
        val photo = tempFolder.newFile("notebook.jpg").apply { writeBytes(ByteArray(32) { 1 }) }

        val audio = provider.transcribeAudio(wav, "gemini-2.5-flash")
        val image = provider.suggestPaperMistakes(photo, "ذهب سامي", "gemini-2.5-flash")

        assertTrue(audio.isFailure)
        assertEquals(GeminiAccessGuard.CHILD_DATA_CONSENT_MESSAGE_AR, audio.exceptionOrNull()?.message)
        assertTrue(image.isFailure)
        assertEquals(GeminiAccessGuard.CHILD_DATA_CONSENT_MESSAGE_AR, image.exceptionOrNull()?.message)
    }

    @Test
    fun `with consent the audio and image calls pass the consent guard`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dataStore = PreferenceDataStoreFactory.create(scope = backgroundScope) {
            tempFolder.newFile("with_consent.preferences_pb")
        }
        dataStore.edit { it[encryptedKeyPref] = "not-a-real-ciphertext" }
        val store = SettingsDataStore(dataStore, apiKeyUsable = { true })
        store.setChildDataAiConsent(true)

        val provider = GeminiProvider(context, store)
        val wav = writeSineWav(tempFolder.newFile("child2.wav"))
        val photo = tempFolder.newFile("notebook2.jpg").apply { writeBytes(ByteArray(32) { 1 }) }

        // The stored "key" cannot be decrypted, so the call stops at the key check (no network),
        // but crucially NOT at the AI-disabled / consent guards.
        val audio = provider.transcribeAudio(wav, "gemini-2.5-flash")
        val image = provider.suggestPaperMistakes(photo, "ذهب سامي", "gemini-2.5-flash")
        assertEquals(GeminiAccessGuard.MISSING_KEY_MESSAGE_AR, audio.exceptionOrNull()?.message)
        assertEquals(GeminiAccessGuard.MISSING_KEY_MESSAGE_AR, image.exceptionOrNull()?.message)
    }

    @Test
    fun `turning consent off takes effect immediately`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dataStore = PreferenceDataStoreFactory.create(scope = backgroundScope) {
            tempFolder.newFile("toggle.preferences_pb")
        }
        dataStore.edit { it[encryptedKeyPref] = "not-a-real-ciphertext" }
        val store = SettingsDataStore(dataStore, apiKeyUsable = { true })
        val provider = GeminiProvider(context, store)
        val wav = writeSineWav(tempFolder.newFile("child3.wav"))

        store.setChildDataAiConsent(true)
        assertEquals(
            GeminiAccessGuard.MISSING_KEY_MESSAGE_AR,
            provider.transcribeAudio(wav, "gemini-2.5-flash").exceptionOrNull()?.message
        )
        store.setChildDataAiConsent(false)
        assertEquals(
            GeminiAccessGuard.CHILD_DATA_CONSENT_MESSAGE_AR,
            provider.transcribeAudio(wav, "gemini-2.5-flash").exceptionOrNull()?.message
        )
    }

    // ---- settings persistence --------------------------------------------------------------

    @Test
    fun `SettingsDataStore persists child data consent and timestamp`() = runTest {
        val store = SettingsDataStore(
            PreferenceDataStoreFactory.create(scope = backgroundScope) {
                tempFolder.newFile("consent_prefs.preferences_pb")
            }
        )
        val initial = store.settingsFlow.first()
        assertFalse(initial.childDataAiConsent)
        assertEquals(0L, initial.childDataAiConsentAtMs)

        store.setChildDataAiConsent(true, nowMs = 123_456L)
        val granted = store.settingsFlow.first()
        assertTrue(granted.childDataAiConsent)
        assertEquals(123_456L, granted.childDataAiConsentAtMs)

        store.setChildDataAiConsent(false)
        val revoked = store.settingsFlow.first()
        assertFalse(revoked.childDataAiConsent)
        assertEquals(0L, revoked.childDataAiConsentAtMs)
    }

    // ---- ReadingCoordinator: DEVICE never reaches Gemini -----------------------------------

    private class CountingGemini : SpeechListener {
        var calls = 0
        override suspend fun transcribe(wavFile: File?): EngineTranscript {
            calls++
            return EngineTranscript(primary = "نص من جيميني", alternatives = listOf("نص من جيميني"))
        }
    }

    private fun coordinator(context: Context, devicePrimary: String, gemini: SpeechListener) = ReadingCoordinator(
        context = context,
        wavRecorder = WavRecorder(context),
        deviceListener = object : DeviceListener(context) {
            override suspend fun transcribe(wavFile: File?): EngineTranscript = EngineTranscript(primary = devicePrimary)
        },
        geminiListener = gemini
    )

    @Test
    fun `DEVICE mode never invokes Gemini when the device result is blank`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val gemini = CountingGemini()
        val coord = coordinator(context, devicePrimary = "", gemini = gemini)

        val voiced = coord.transcribeRecordedWav(
            mode = SpeechEngineMode.DEVICE,
            wavFile = writeSineWav(tempFolder.newFile("dev_blank_voiced.wav")),
            durationMs = 4_000L,
            expectedText = "ذَهَبَ سَامِي إِلَى المَلْعَبِ."
        )
        assertEquals(0, gemini.calls)
        assertEquals("", voiced.primaryTranscript)
        assertEquals(null, voiced.geminiTranscript)
        assertEquals(ReadingCoordinator.SILENCE_RETRY_MESSAGE_AR, voiced.errorMessage)

        val silentFile = tempFolder.newFile("dev_blank_silent.wav")
        WavRecorder.writePcmAsWav(ByteArray(WavRecorder.SAMPLE_RATE * 2), silentFile, sampleRate = WavRecorder.SAMPLE_RATE)
        val silent = coord.transcribeRecordedWav(
            mode = SpeechEngineMode.DEVICE,
            wavFile = silentFile,
            durationMs = 4_000L
        )
        assertEquals(0, gemini.calls)
        assertEquals(ReadingCoordinator.SILENCE_RETRY_MESSAGE_AR, silent.errorMessage)

        val missing = coord.transcribeRecordedWav(
            mode = SpeechEngineMode.DEVICE,
            wavFile = null,
            durationMs = 4_000L
        )
        assertEquals(0, gemini.calls)
        assertEquals(ReadingCoordinator.SILENCE_RETRY_MESSAGE_AR, missing.errorMessage)
    }

    @Test
    fun `DEVICE mode uses the device transcript and never invokes Gemini`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val gemini = CountingGemini()
        val coord = coordinator(context, devicePrimary = "ذهب سامي", gemini = gemini)

        val res = coord.transcribeRecordedWav(
            mode = SpeechEngineMode.DEVICE,
            wavFile = writeSineWav(tempFolder.newFile("dev_ok.wav")),
            durationMs = 3_000L
        )
        assertEquals(0, gemini.calls)
        assertEquals("ذهب سامي", res.primaryTranscript)
        assertEquals(SpeechEngineMode.DEVICE, res.effectiveMode)
        assertNull(res.errorMessage)
    }

    @Test
    fun `capture stays on-device live recognition for DEVICE mode and without consent on any API level`() {
        fun s(mode: SpeechEngineMode, ai: Boolean = true, key: Boolean = true, consent: Boolean = true) =
            AppSettings(aiEnabled = ai, hasApiKey = key, childDataAiConsent = consent, engineMode = mode)

        // DEVICE: always local, even with AI on + key + consent.
        assertTrue(ReadingCoordinator.usesLiveDeviceCapture(s(SpeechEngineMode.DEVICE)))
        // Without consent / AI / key: local regardless of the chosen engine.
        assertTrue(ReadingCoordinator.usesLiveDeviceCapture(s(SpeechEngineMode.BOTH, consent = false)))
        assertTrue(ReadingCoordinator.usesLiveDeviceCapture(s(SpeechEngineMode.GEMINI, consent = false)))
        assertTrue(ReadingCoordinator.usesLiveDeviceCapture(s(SpeechEngineMode.BOTH, ai = false)))
        assertTrue(ReadingCoordinator.usesLiveDeviceCapture(s(SpeechEngineMode.GEMINI, key = false)))
        // Only explicit consent + AI + key + non-DEVICE engine may record a WAV for Gemini.
        assertFalse(ReadingCoordinator.usesLiveDeviceCapture(s(SpeechEngineMode.BOTH)))
        assertFalse(ReadingCoordinator.usesLiveDeviceCapture(s(SpeechEngineMode.GEMINI)))
    }
}
