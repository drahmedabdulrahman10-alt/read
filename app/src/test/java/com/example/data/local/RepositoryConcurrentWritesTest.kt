package com.example.data.local

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.db.AppDatabase
import com.example.data.local.db.TextProgressEntity
import com.example.data.seed.SeedRepository
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RepositoryConcurrentWritesTest {
    private lateinit var db: AppDatabase
    private lateinit var repositories: List<AppRepository>

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries().build()
        val seed = SeedRepository(context)
        // Separate instances ensure the database protects writes beyond a single Mutex.
        repositories = List(2) { AppRepository(context, db, seed) }
    }

    @After
    fun tearDown() { db.close() }

    private suspend fun concurrentCalls(action: suspend (Int, AppRepository) -> Unit) = coroutineScope {
        val start = CompletableDeferred<Unit>()
        val jobs = (1..20).map { index ->
            launch(Dispatchers.Default) {
                start.await()
                action(index, repositories[index % repositories.size])
            }
        }
        start.complete(Unit)
        jobs.joinAll()
    }

    @Test
    fun `concurrent question answers retain maximum count and other progress`() = runBlocking {
        db.textProgressDao().upsert(TextProgressEntity(textId = "concurrent", bestAccuracy = 1f))
        concurrentCalls { count, repo -> repo.recordQuestionsAnswered("concurrent", count) }
        val progress = db.textProgressDao().getById("concurrent")!!
        // answeredCount is a cumulative total, not an increment.
        assertEquals(20, progress.questionsAnswered)
        assertEquals(1f, progress.bestAccuracy, 0f)
        assertTrue(progress.passedReading)
    }

    @Test
    fun `concurrent daily rounds lose no increments`() = runBlocking {
        concurrentCalls { _, repo -> repo.incrementDailyRounds(dateIsoOverride = "2026-11-28") }
        assertEquals(20, db.dailyPracticeDao().getByDate("2026-11-28")!!.roundsCompleted)
    }
}
