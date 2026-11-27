package com.example.data.local.db

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

@Dao
interface TextProgressDao {
    @Query("SELECT * FROM text_progress")
    fun observeAll(): Flow<List<TextProgressEntity>>

    @Query("SELECT * FROM text_progress WHERE textId = :textId")
    suspend fun getById(textId: String): TextProgressEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: TextProgressEntity)

    @Query("SELECT * FROM text_progress")
    suspend fun getAllSnapshot(): List<TextProgressEntity>

    @Query("DELETE FROM text_progress")
    suspend fun clearAll()
}

@Dao
interface ReadingAttemptLogDao {
    @Query("SELECT * FROM reading_attempt_logs ORDER BY timestamp DESC")
    fun observeAll(): Flow<List<ReadingAttemptLogEntity>>

    @Query("SELECT * FROM reading_attempt_logs ORDER BY timestamp DESC")
    suspend fun getAllSnapshot(): List<ReadingAttemptLogEntity>

    @Query("SELECT * FROM reading_attempt_logs WHERE id = :id")
    suspend fun getById(id: Long): ReadingAttemptLogEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: ReadingAttemptLogEntity): Long

    @Query("UPDATE reading_attempt_logs SET perWordResultJson = :perWordResultJson, overriddenCount = :overriddenCount, overriddenWordsJson = :overriddenWordsJson WHERE id = :id")
    suspend fun updateOverride(
        id: Long,
        perWordResultJson: String,
        overriddenCount: Int,
        overriddenWordsJson: String
    )

    @Query("UPDATE reading_attempt_logs SET engineNote = :engineNote WHERE id = :id")
    suspend fun updateEngineNote(
        id: Long,
        engineNote: String?
    )

    @Query("SELECT COALESCE(SUM(overriddenCount), 0) FROM reading_attempt_logs")
    fun observeTotalReadingOverrides(): Flow<Int>

    @Query("UPDATE reading_attempt_logs SET wavFileName = NULL WHERE wavFileName IS NOT NULL")
    suspend fun clearAllWavFileNames()

    @Query("UPDATE reading_attempt_logs SET wavFileName = NULL WHERE wavFileName IS NOT NULL AND timestamp < :cutoffTimestamp")
    suspend fun clearWavFileNamesOlderThan(cutoffTimestamp: Long)

    @Query("DELETE FROM reading_attempt_logs")
    suspend fun clearAll()
}

@Dao
interface ReadingSessionSummaryDao {
    @Query("SELECT * FROM reading_session_summaries ORDER BY timestamp ASC")
    fun observeAll(): Flow<List<ReadingSessionSummaryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: ReadingSessionSummaryEntity)

    @Query("SELECT * FROM reading_session_summaries ORDER BY timestamp ASC")
    suspend fun getAllSnapshot(): List<ReadingSessionSummaryEntity>

    @Query("DELETE FROM reading_session_summaries")
    suspend fun clearAll()
}

@Dao
interface DictationMistakeDao {
    @Query("SELECT * FROM dictation_mistakes ORDER BY timestamp DESC")
    fun observeAll(): Flow<List<DictationMistakeEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: DictationMistakeEntity): Long

    @Query("SELECT * FROM dictation_mistakes ORDER BY timestamp DESC")
    suspend fun getAllSnapshot(): List<DictationMistakeEntity>

    @Query("UPDATE dictation_mistakes SET wasOverridden = 1 WHERE id = :id")
    suspend fun markOverridden(id: Long)

    @Query("SELECT COUNT(*) FROM dictation_mistakes WHERE wasOverridden = 1")
    fun observeTotalDictationOverrides(): Flow<Int>

    @Query("DELETE FROM dictation_mistakes")
    suspend fun clearAll()
}

@Dao
interface WordBankDao {
    @Query("SELECT * FROM word_bank ORDER BY wrongCount DESC, lastSeenTimestamp DESC")
    fun observeAll(): Flow<List<WordBankEntity>>

    @Query("SELECT * FROM word_bank WHERE word = :word")
    suspend fun getByWord(word: String): WordBankEntity?

    @Query("SELECT * FROM word_bank")
    suspend fun getAllSnapshot(): List<WordBankEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: WordBankEntity)

    @Query("DELETE FROM word_bank WHERE word = :word")
    suspend fun deleteByWord(word: String)

    @Query("DELETE FROM word_bank")
    suspend fun clearAll()
}

@Dao
interface DailyPracticeDao {
    @Query("SELECT * FROM daily_practice ORDER BY dateIso DESC")
    fun observeAll(): Flow<List<DailyPracticeEntity>>

    @Query("SELECT * FROM daily_practice ORDER BY dateIso DESC LIMIT 14")
    fun observeLast14Days(): Flow<List<DailyPracticeEntity>>

    @Query("SELECT * FROM daily_practice WHERE dateIso = :dateIso")
    suspend fun getByDate(dateIso: String): DailyPracticeEntity?

    @Query("SELECT * FROM daily_practice ORDER BY dateIso ASC")
    suspend fun getAllSnapshot(): List<DailyPracticeEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: DailyPracticeEntity)

    @Query("DELETE FROM daily_practice")
    suspend fun clearAll()
}

@Database(
    entities = [
        TextProgressEntity::class,
        ReadingAttemptLogEntity::class,
        ReadingSessionSummaryEntity::class,
        DictationMistakeEntity::class,
        WordBankEntity::class,
        DailyPracticeEntity::class
    ],
    version = 5,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun textProgressDao(): TextProgressDao
    abstract fun readingAttemptLogDao(): ReadingAttemptLogDao
    abstract fun readingSessionSummaryDao(): ReadingSessionSummaryDao
    abstract fun dictationMistakeDao(): DictationMistakeDao
    abstract fun wordBankDao(): WordBankDao
    abstract fun dailyPracticeDao(): DailyPracticeDao

    companion object {
        /** Real on-disk database name (databases/qiraa_imlaa_db, + -wal/-shm). Used by backup rules. */
        const val DATABASE_NAME = "qiraa_imlaa_db"

        val MIGRATION_4_5: Migration = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `text_progress` ADD COLUMN `passedByParent` INTEGER NOT NULL DEFAULT 0"
                )
            }
        }

        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `daily_practice` ADD COLUMN `readingSeconds` INTEGER NOT NULL DEFAULT 0"
                )
                db.execSQL(
                    "ALTER TABLE `daily_practice` ADD COLUMN `dictationSeconds` INTEGER NOT NULL DEFAULT 0"
                )
                db.execSQL(
                    "ALTER TABLE `daily_practice` ADD COLUMN `lastUpdatedMillis` INTEGER NOT NULL DEFAULT 0"
                )
            }
        }

        val MIGRATION_2_3: Migration = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `text_progress` ADD COLUMN `completedRoundsCsv` TEXT NOT NULL DEFAULT ''"
                )
                db.execSQL(
                    "ALTER TABLE `daily_practice` ADD COLUMN `roundsCompleted` INTEGER NOT NULL DEFAULT 0"
                )
            }
        }

        val MIGRATION_3_4: Migration = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `text_progress` ADD COLUMN `passedByHuman` INTEGER NOT NULL DEFAULT 0"
                )
                db.execSQL(
                    "ALTER TABLE `reading_attempt_logs` ADD COLUMN `isHumanGraded` INTEGER NOT NULL DEFAULT 0"
                )
                db.execSQL(
                    "ALTER TABLE `reading_session_summaries` ADD COLUMN `isHumanGraded` INTEGER NOT NULL DEFAULT 0"
                )
            }
        }
    }
}
