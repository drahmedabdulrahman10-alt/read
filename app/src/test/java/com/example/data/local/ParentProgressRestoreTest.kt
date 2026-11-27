package com.example.data.local

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.db.AppDatabase
import com.example.data.local.db.DailyPracticeEntity
import com.example.data.local.db.DictationMistakeEntity
import com.example.data.local.db.ReadingSessionSummaryEntity
import com.example.data.local.db.TextProgressEntity
import com.example.data.local.db.WordBankEntity
import com.example.data.local.prefs.SettingsDataStore
import com.example.data.seed.SeedRepository
import com.example.domain.progress.LevelControls
import com.example.domain.progress.LevelProgressLogic
import com.example.domain.progress.ProgressBackupLogic
import com.example.domain.progress.ProgressBackupPayload
import com.example.domain.progress.StoryCompletion
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ParentProgressRestoreTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var seed: SeedRepository
    private val controls = MutableStateFlow(LevelControls())
    private lateinit var repo: AppRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = newDb()
        seed = SeedRepository(context)
        repo = AppRepository(context, db, seed, levelControlsFlow = controls)
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun newDb(): AppDatabase =
        Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()

    private fun level(n: Int) = repo.allTexts.filter { it.level == n }

    // ---- level unlocking -------------------------------------------------------------------

    @Test
    fun `parent unlock opens levels 1 to N without any progress`() = runTest {
        assertEquals(setOf(1), repo.observeUnlockedLevels().first())
        controls.value = LevelControls(parentUnlockedUpToLevel = 3)
        assertEquals(setOf(1, 2, 3), repo.observeUnlockedLevels().first())
    }

    @Test
    fun `hidden story is ignored when deciding if a level is complete`() = runTest {
        val l1 = level(1)
        val hidden = l1.first().id
        l1.drop(1).forEach { db.textProgressDao().upsert(TextProgressEntity(textId = it.id, passedReading = true)) }
        assertFalse(2 in repo.observeUnlockedLevels().first())
        controls.value = LevelControls(hiddenStoryIds = setOf(hidden))
        assertTrue(2 in repo.observeUnlockedLevels().first())
    }

    @Test
    fun `the last visible story of a level can never be hidden`() {
        val l1 = level(1)
        val allButLast = l1.dropLast(1).map { it.id }.toSet()
        assertFalse(LevelProgressLogic.canHide(l1.last().id, repo.allTexts, allButLast))
        assertTrue(LevelProgressLogic.canHide(l1.last().id, repo.allTexts, emptySet()))
        // Bad data with every story hidden still leaves the level playable.
        val allHidden = l1.map { it.id }.toSet()
        assertEquals(l1.size, LevelProgressLogic.visibleStories(l1, allHidden).size)
    }

    // ---- parent marks a story done ---------------------------------------------------------

    @Test
    fun `parent mark counts for unlocking and can be undone by the parent`() = runTest {
        level(1).forEach { assertTrue(repo.setStoryDoneByParent(it.id, true)) }
        assertTrue(2 in repo.observeUnlockedLevels().first())
        val first = db.textProgressDao().getById(level(1).first().id)!!
        assertEquals(StoryCompletion.PARENT_MARKED, LevelProgressLogic.completionState(first))

        assertTrue(repo.setStoryDoneByParent(first.textId, false))
        assertFalse(db.textProgressDao().getById(first.textId)!!.passedReading)
        assertFalse(2 in repo.observeUnlockedLevels().first())
    }

    @Test
    fun `a pass the child earned cannot be removed by the parent switch`() = runTest {
        val id = level(1).first().id
        repo.recordHumanStoryPass(textId = id, totalRounds = 2, incrementRound = false)
        assertFalse(repo.setStoryDoneByParent(id, false))
        assertTrue(db.textProgressDao().getById(id)!!.passedReading)
    }

    // ---- backup file -----------------------------------------------------------------------

    private suspend fun seedSomeProgress(target: AppDatabase) {
        target.textProgressDao().upsert(
            TextProgressEntity(textId = level(1)[0].id, passedReading = true, bestAccuracy = 0.8f, completedRoundsCsv = "0,1")
        )
        target.textProgressDao().upsert(TextProgressEntity(textId = level(1)[1].id, bestAccuracy = 0.5f, completedRoundsCsv = "0"))
        target.wordBankDao().upsert(WordBankEntity("مدرسة", "مَدْرَسَة", "reading", "OTHER", 2, 1_000L))
        target.dailyPracticeDao().upsert(DailyPracticeEntity("2026-11-20", secondsPractised = 300, roundsCompleted = 2))
        target.readingSessionSummaryDao().insert(
            ReadingSessionSummaryEntity(timestamp = 5_000L, textId = level(1)[0].id, readingNumber = 1, accuracy = 0.8f, wcpm = 30f)
        )
        target.dictationMistakeDao().insert(
            DictationMistakeEntity(
                timestamp = 6_000L, textId = level(1)[0].id, mode = "AUDIO", inputMethod = "STAGED",
                expectedWord = "مدرسة", typedWord = "مدرسه", categoryName = "OTHER"
            )
        )
    }

    @Test
    fun `export then import into an empty database restores everything`() = runTest {
        seedSomeProgress(db)
        controls.value = LevelControls(parentUnlockedUpToLevel = 2, hiddenStoryIds = setOf(level(2)[0].id))
        val json = repo.encodeBackup(repo.buildBackupPayload(controls.value, "test"))

        val freshDb = newDb()
        try {
            val freshRepo = AppRepository(context, freshDb, seed)
            val payload = freshRepo.decodeBackup(json).getOrThrow()
            assertEquals(2, payload.parentUnlockedUpToLevel)
            freshRepo.importBackup(payload)

            assertTrue(freshDb.textProgressDao().getById(level(1)[0].id)!!.passedReading)
            assertEquals(1, freshDb.wordBankDao().getAllSnapshot().size)
            assertEquals(2, freshDb.dailyPracticeDao().getAllSnapshot().single().roundsCompleted)
            assertEquals(1, freshDb.readingSessionSummaryDao().getAllSnapshot().size)
            assertEquals(1, freshDb.dictationMistakeDao().getAllSnapshot().size)

            // Importing the same file again does not duplicate history rows.
            freshRepo.importBackup(payload)
            assertEquals(1, freshDb.readingSessionSummaryDao().getAllSnapshot().size)
            assertEquals(1, freshDb.dictationMistakeDao().getAllSnapshot().size)
        } finally {
            freshDb.close()
        }
    }

    @Test
    fun `import never lowers newer local progress`() = runTest {
        val id = level(1)[1].id
        val old = ProgressBackupPayload(
            textProgress = listOf(TextProgressEntity(textId = id, bestAccuracy = 0.4f, completedRoundsCsv = "0")),
            dailyPractice = listOf(DailyPracticeEntity("2026-11-20", secondsPractised = 100, roundsCompleted = 1))
        )
        db.textProgressDao().upsert(TextProgressEntity(textId = id, passedReading = true, bestAccuracy = 0.95f, completedRoundsCsv = "1"))
        db.dailyPracticeDao().upsert(DailyPracticeEntity("2026-11-20", secondsPractised = 400, roundsCompleted = 3))

        repo.importBackup(old)

        val merged = db.textProgressDao().getById(id)!!
        assertTrue(merged.passedReading)
        assertEquals(0.95f, merged.bestAccuracy, 0.0001f)
        assertEquals("0,1", merged.completedRoundsCsv)
        val day = db.dailyPracticeDao().getByDate("2026-11-20")!!
        assertEquals(400, day.secondsPractised)
        assertEquals(3, day.roundsCompleted)
    }

    @Test
    fun `child pass wins over a parent mark when merging`() {
        val parentMarked = TextProgressEntity(textId = "x", passedReading = true, passedByParent = true)
        val earned = TextProgressEntity(textId = "x", passedReading = true, bestAccuracy = 0.95f, questionsAnswered = 2)
        assertFalse(ProgressBackupLogic.mergeTextProgress(parentMarked, earned).passedByParent)
    }

    @Test
    fun `invalid, foreign and newer backups are rejected`() {
        assertTrue(repo.decodeBackup("not json").isFailure)
        assertTrue(repo.decodeBackup("""{"format":"something-else","schemaVersion":1}""").isFailure)
        val newer = repo.decodeBackup(
            """{"format":"${ProgressBackupPayload.FORMAT_ID}","schemaVersion":99,"textProgress":[{"textId":"a"}]}"""
        )
        assertTrue(newer.isFailure)
        assertEquals(ProgressBackupLogic.ValidationError.NewerVersion.messageAr, newer.exceptionOrNull()?.message)
    }

    @Test
    fun `backup file never contains the PIN, the API key or consent`() = runTest {
        seedSomeProgress(db)
        val json = repo.encodeBackup(repo.buildBackupPayload(LevelControls(), "test")).lowercase()
        listOf("pin", "api_key", "apikey", "encrypted", "consent").forEach { secret ->
            assertFalse("backup must not contain '$secret'", json.contains(secret))
        }
    }

    @Test
    fun `parent level controls merge takes the higher level and keeps hides safe`() {
        val l1 = level(1).map { it.id }
        val merged = LevelProgressLogic.mergeControls(
            local = LevelControls(parentUnlockedUpToLevel = 2),
            importedLevel = 4,
            importedHidden = l1.toSet(),
            allTexts = repo.allTexts
        )
        assertEquals(4, merged.parentUnlockedUpToLevel)
        assertEquals(l1.size - 1, merged.hiddenStoryIds.size)
    }

    // ---- ghost Gemini key ------------------------------------------------------------------

    @Test
    fun `a key that cannot be decrypted after restore is reported as missing, not deleted`() = runTest {
        val store = PreferenceDataStoreFactory.create(scope = backgroundScope) {
            File(tempFolder.root, "ghost.preferences_pb")
        }
        store.edit { it[stringPreferencesKey("encrypted_api_key")] = "restored-ciphertext" }

        val ghost = SettingsDataStore(store, decryptApiKey = { "" })
        assertFalse(ghost.settingsFlow.first().hasApiKey)
        assertEquals("restored-ciphertext", store.data.first()[stringPreferencesKey("encrypted_api_key")])

        val healthy = SettingsDataStore(store, decryptApiKey = { "AIza-test" })
        assertTrue(healthy.settingsFlow.first().hasApiKey)
    }

    // ---- Android Auto Backup rules ---------------------------------------------------------

    private fun resXml(name: String): File {
        val candidates = listOf(File("src/main/res/xml/$name"), File("app/src/main/res/xml/$name"))
        return candidates.first { it.exists() }
    }

    private fun includes(file: File, section: String? = null): List<Pair<String, String>> {
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        val root = if (section == null) doc.documentElement else doc.getElementsByTagName(section).item(0) as Element?
        assertNotNull("missing <$section> in ${file.name}", root)
        val nodes = root!!.getElementsByTagName("include")
        return (0 until nodes.length).map {
            val e = nodes.item(it) as Element
            e.getAttribute("domain") to e.getAttribute("path")
        }
    }

    private fun assertProgressOnly(list: List<Pair<String, String>>) {
        assertTrue(("database" to AppDatabase.DATABASE_NAME) in list)
        assertTrue(("file" to "datastore/qiraa_settings.preferences_pb") in list)
        val forbidden = listOf("recordings", "paper_photos", "tts_cache", "tts_words", "illustrations", "exports", "bundled_audio")
        list.forEach { (_, path) -> forbidden.forEach { assertFalse("$path must not be backed up", path.startsWith(it)) } }
    }

    @Test
    fun `backup rules keep the progress database and settings and nothing else`() {
        assertProgressOnly(includes(resXml("backup_rules.xml")))
        assertProgressOnly(includes(resXml("data_extraction_rules.xml"), "cloud-backup"))
        assertProgressOnly(includes(resXml("data_extraction_rules.xml"), "device-transfer"))
    }
}
