package com.example.data.local.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "text_progress")
data class TextProgressEntity(
    @PrimaryKey val textId: String,
    val passedReading: Boolean = false,
    val bestAccuracy: Float = 0f,
    val bestWcpm: Float = 0f,
    val questionsAnswered: Int = 0,
    val passedDictationModesCsv: String = "",
    @ColumnInfo(defaultValue = "") val completedRoundsCsv: String = "",
    @ColumnInfo(defaultValue = "0") val passedByHuman: Boolean = false,
    /** True when a parent marked the story "already done" from the parent area (not earned by the child). */
    @ColumnInfo(defaultValue = "0") val passedByParent: Boolean = false
)

@Entity(tableName = "reading_attempt_logs")
data class ReadingAttemptLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestamp: Long,
    val textId: String,
    val sentenceId: String,
    val expectedSentence: String,
    val engineMode: String,
    val deviceTranscript: String?,
    val geminiTranscript: String?,
    val alternativesJson: String,
    val perWordResultJson: String,
    val extraWordsJson: String,
    val durationMs: Long,
    val overriddenCount: Int,
    val overriddenWordsJson: String,
    val wavFileName: String?,
    val engineNote: String? = null,
    @ColumnInfo(defaultValue = "0") val isHumanGraded: Boolean = false
)

@Entity(tableName = "reading_session_summaries")
data class ReadingSessionSummaryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestamp: Long,
    val textId: String,
    val readingNumber: Int,
    val accuracy: Float,
    val wcpm: Float,
    @ColumnInfo(defaultValue = "0") val isHumanGraded: Boolean = false
)

@Entity(tableName = "dictation_mistakes")
data class DictationMistakeEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestamp: Long,
    val textId: String,
    val mode: String,
    val inputMethod: String,
    val expectedWord: String,
    val typedWord: String,
    val categoryName: String,
    val wasOverridden: Boolean = false
)

@Entity(tableName = "word_bank")
data class WordBankEntity(
    @PrimaryKey val word: String,
    val correctForm: String,
    val source: String,
    val categoryName: String,
    val wrongCount: Int = 1,
    val lastSeenTimestamp: Long
)

@Entity(tableName = "daily_practice")
data class DailyPracticeEntity(
    @PrimaryKey val dateIso: String,
    val secondsPractised: Int = 0,
    @ColumnInfo(defaultValue = "0") val readingSeconds: Int = 0,
    @ColumnInfo(defaultValue = "0") val dictationSeconds: Int = 0,
    @ColumnInfo(defaultValue = "0") val lastUpdatedMillis: Long = 0L,
    @ColumnInfo(defaultValue = "0") val roundsCompleted: Int = 0
)
