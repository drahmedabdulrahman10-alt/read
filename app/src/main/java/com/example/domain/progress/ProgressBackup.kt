package com.example.domain.progress

import com.example.data.local.db.DailyPracticeEntity
import com.example.data.local.db.DictationMistakeEntity
import com.example.data.local.db.ReadingSessionSummaryEntity
import com.example.data.local.db.TextProgressEntity
import com.example.data.local.db.WordBankEntity
import com.squareup.moshi.JsonClass

/**
 * Progress backup file ("حفظ واستعادة التقدّم").
 *
 * Holds the child's learning progress only. It never contains the parent PIN, the Gemini key,
 * consent choices or recordings.
 */
@JsonClass(generateAdapter = true)
data class ProgressBackupPayload(
    val format: String = FORMAT_ID,
    val schemaVersion: Int = SCHEMA_VERSION,
    val exportedAtIso: String = "",
    val appVersion: String = "",
    val parentUnlockedUpToLevel: Int = 1,
    val hiddenStoryIds: List<String> = emptyList(),
    val textProgress: List<TextProgressEntity> = emptyList(),
    val wordBank: List<WordBankEntity> = emptyList(),
    val dailyPractice: List<DailyPracticeEntity> = emptyList(),
    val readingSummaries: List<ReadingSessionSummaryEntity> = emptyList(),
    val dictationMistakes: List<DictationMistakeEntity> = emptyList()
) {
    companion object {
        const val FORMAT_ID = "qiraa-imlaa-progress"
        const val SCHEMA_VERSION = 1
    }
}

/** What an import will bring, shown to the parent before confirming. */
data class BackupImportPreview(
    val storiesWithProgress: Int,
    val passedStories: Int,
    val wordBankWords: Int,
    val practiceDays: Int,
    val exportedAtIso: String
)

/** Result of merging a backup into the local data. */
data class MergedProgress(
    val textProgress: List<TextProgressEntity>,
    val wordBank: List<WordBankEntity>,
    val dailyPractice: List<DailyPracticeEntity>,
    /** Rows to insert (de-duplicated against local rows); ids are reset so Room assigns new ones. */
    val newReadingSummaries: List<ReadingSessionSummaryEntity>,
    val newDictationMistakes: List<DictationMistakeEntity>
)

object ProgressBackupLogic {

    sealed class ValidationError(val messageAr: String) {
        object NotABackup : ValidationError("هذا الملف ليس نسخة احتياطية من تطبيق قراءة وإملاء.")
        object NewerVersion : ValidationError("هذه النسخة من إصدار أحدث من التطبيق؛ حدّث التطبيق ثم جرّب مرة أخرى.")
        object Empty : ValidationError("الملف لا يحتوي على أي تقدّم لاستعادته.")
    }

    fun validate(payload: ProgressBackupPayload?): ValidationError? = when {
        payload == null || payload.format != ProgressBackupPayload.FORMAT_ID -> ValidationError.NotABackup
        payload.schemaVersion < 1 -> ValidationError.NotABackup
        payload.schemaVersion > ProgressBackupPayload.SCHEMA_VERSION -> ValidationError.NewerVersion
        payload.textProgress.isEmpty() && payload.wordBank.isEmpty() &&
            payload.dailyPractice.isEmpty() && payload.readingSummaries.isEmpty() &&
            payload.dictationMistakes.isEmpty() && payload.parentUnlockedUpToLevel <= 1 -> ValidationError.Empty
        else -> null
    }

    fun preview(payload: ProgressBackupPayload): BackupImportPreview = BackupImportPreview(
        storiesWithProgress = payload.textProgress.size,
        passedStories = payload.textProgress.count { it.passedReading },
        wordBankWords = payload.wordBank.size,
        practiceDays = payload.dailyPractice.count { it.secondsPractised > 0 || it.roundsCompleted > 0 },
        exportedAtIso = payload.exportedAtIso
    )

    private fun csvInts(csv: String): Set<Int> =
        csv.split(",").mapNotNull { it.trim().toIntOrNull() }.toSet()

    private fun csvStrings(csv: String): Set<String> =
        csv.split(",").map { it.trim() }.filter { it.isNotEmpty() }.toSet()

    /** Never loses progress: flags are OR'ed, bests are max'ed, sets are unioned. */
    fun mergeTextProgress(local: TextProgressEntity?, imported: TextProgressEntity): TextProgressEntity {
        if (local == null) return imported
        val passedByChild = (local.passedReading && !local.passedByParent) ||
            (imported.passedReading && !imported.passedByParent)
        return local.copy(
            passedReading = local.passedReading || imported.passedReading,
            bestAccuracy = maxOf(local.bestAccuracy, imported.bestAccuracy),
            bestWcpm = maxOf(local.bestWcpm, imported.bestWcpm),
            questionsAnswered = maxOf(local.questionsAnswered, imported.questionsAnswered),
            passedDictationModesCsv = (csvStrings(local.passedDictationModesCsv) +
                csvStrings(imported.passedDictationModesCsv)).sorted().joinToString(","),
            completedRoundsCsv = (csvInts(local.completedRoundsCsv) + csvInts(imported.completedRoundsCsv))
                .sorted().joinToString(","),
            passedByHuman = local.passedByHuman || imported.passedByHuman,
            // A real pass by the child always wins over a parent mark.
            passedByParent = !passedByChild && (local.passedByParent || imported.passedByParent)
        )
    }

    fun mergeWordBank(local: WordBankEntity?, imported: WordBankEntity): WordBankEntity {
        if (local == null) return imported
        val newer = if (imported.lastSeenTimestamp > local.lastSeenTimestamp) imported else local
        return newer.copy(
            wrongCount = maxOf(local.wrongCount, imported.wrongCount),
            lastSeenTimestamp = maxOf(local.lastSeenTimestamp, imported.lastSeenTimestamp)
        )
    }

    fun mergeDailyPractice(local: DailyPracticeEntity?, imported: DailyPracticeEntity): DailyPracticeEntity {
        if (local == null) return imported
        return local.copy(
            secondsPractised = maxOf(local.secondsPractised, imported.secondsPractised),
            readingSeconds = maxOf(local.readingSeconds, imported.readingSeconds),
            dictationSeconds = maxOf(local.dictationSeconds, imported.dictationSeconds),
            lastUpdatedMillis = maxOf(local.lastUpdatedMillis, imported.lastUpdatedMillis),
            roundsCompleted = maxOf(local.roundsCompleted, imported.roundsCompleted)
        )
    }

    private fun ReadingSessionSummaryEntity.dedupKey() = "$timestamp|$textId|$readingNumber"
    private fun DictationMistakeEntity.dedupKey() = "$timestamp|$textId|$expectedWord|$typedWord"

    fun merge(
        localProgress: List<TextProgressEntity>,
        localWordBank: List<WordBankEntity>,
        localDaily: List<DailyPracticeEntity>,
        localSummaries: List<ReadingSessionSummaryEntity>,
        localMistakes: List<DictationMistakeEntity>,
        imported: ProgressBackupPayload
    ): MergedProgress {
        val progressById = localProgress.associateBy { it.textId }
        val mergedProgress = imported.textProgress
            .filter { it.textId.isNotBlank() }
            .map { mergeTextProgress(progressById[it.textId], it) }

        val wordsByKey = localWordBank.associateBy { it.word }
        val mergedWords = imported.wordBank
            .filter { it.word.isNotBlank() }
            .map { mergeWordBank(wordsByKey[it.word], it) }

        val dailyByDate = localDaily.associateBy { it.dateIso }
        val mergedDaily = imported.dailyPractice
            .filter { it.dateIso.isNotBlank() }
            .map { mergeDailyPractice(dailyByDate[it.dateIso], it) }

        val summaryKeys = localSummaries.mapTo(mutableSetOf()) { it.dedupKey() }
        val newSummaries = imported.readingSummaries
            .filter { summaryKeys.add(it.dedupKey()) }
            .map { it.copy(id = 0) }

        val mistakeKeys = localMistakes.mapTo(mutableSetOf()) { it.dedupKey() }
        val newMistakes = imported.dictationMistakes
            .filter { mistakeKeys.add(it.dedupKey()) }
            .map { it.copy(id = 0) }

        return MergedProgress(
            textProgress = mergedProgress,
            wordBank = mergedWords,
            dailyPractice = mergedDaily,
            newReadingSummaries = newSummaries,
            newDictationMistakes = newMistakes
        )
    }
}
