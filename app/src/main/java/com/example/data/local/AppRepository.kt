package com.example.data.local

import android.content.Context
import com.example.data.local.db.AppDatabase
import com.example.data.local.db.DailyPracticeEntity
import com.example.data.local.db.DictationMistakeEntity
import com.example.data.local.db.ReadingAttemptLogEntity
import com.example.data.local.db.ReadingSessionSummaryEntity
import com.example.data.local.db.TextProgressEntity
import com.example.data.local.db.WordBankEntity
import com.example.data.seed.SeedRepository
import com.example.data.speech.WavRecorder
import com.example.domain.model.DictationCategory
import com.example.domain.model.DictationInputMethod
import com.example.domain.model.DictationMode
import com.example.domain.model.MasteryConfig
import com.example.domain.model.PracticeDay
import com.example.domain.model.PracticeSessionType
import com.example.domain.model.SpeechEngineMode
import com.example.domain.model.StoryText
import com.example.domain.model.WordResult
import com.example.domain.model.WordStatus
import com.example.domain.practice.ErrorPatternItem
import com.example.domain.practice.ErrorPatternReportBuilder
import com.example.domain.practice.PracticeGoalLogic
import com.example.domain.reading.ENGINE_MODE_HUMAN
import com.example.domain.reading.HUMAN_EVALUATION_LABEL_AR
import com.example.domain.progress.BackupImportPreview
import com.example.domain.progress.LevelControls
import com.example.domain.progress.LevelProgressLogic
import com.example.domain.progress.ProgressBackupLogic
import com.example.domain.progress.ProgressBackupPayload
import com.example.domain.progress.StoryCompletion
import androidx.room.withTransaction
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

@JsonClass(generateAdapter = true)
data class LabAttemptExportItem(
    val id: Long,
    val timestampIso: String,
    val textId: String,
    val sentenceId: String,
    val expectedSentence: String,
    val engineMode: String,
    val deviceTranscript: String?,
    val geminiTranscript: String?,
    val alternatives: List<String>,
    val perWordResults: List<WordResult>,
    val extraWords: List<String>,
    val durationMs: Long,
    val overriddenCount: Int,
    val overriddenWords: List<String>,
    val wavFileName: String?,
    val engineNote: String?,
    val isHumanGraded: Boolean = false
)

@JsonClass(generateAdapter = true)
data class LabExportPayload(
    val exportedAtIso: String,
    val totalAttempts: Int,
    val attempts: List<LabAttemptExportItem>
)

data class DayPracticeUi(
    val dateIso: String,
    val shortLabel: String,
    val dayLabelAr: String = "",
    val dayOfWeek: PracticeDay = PracticeDay.SATURDAY,
    val minutes: Float,
    val rounds: Int = 0
)

class AppRepository(
    private val context: Context,
    private val db: AppDatabase,
    private val seedRepository: SeedRepository,
    private val moshi: Moshi = Moshi.Builder().add(KotlinJsonAdapterFactory()).build(),
    /** Parent level controls (unlock-up-to-level, hidden stories); defaults to none. */
    private val levelControlsFlow: Flow<LevelControls> = flowOf(LevelControls())
) {
    private val wordResultListType = Types.newParameterizedType(List::class.java, WordResult::class.java)
    private val stringListType = Types.newParameterizedType(List::class.java, String::class.java)
    private val practiceWriteMutex = Mutex()
    private val persistenceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val allTexts: List<StoryText> get() = seedRepository.getAllTexts()

    fun getTextById(id: String): StoryText? = seedRepository.getTextById(id)

    fun observeProgressMap(): Flow<Map<String, TextProgressEntity>> =
        db.textProgressDao().observeAll().map { list -> list.associateBy { it.textId } }

    fun observeUnlockedLevels(): Flow<Set<Int>> =
        combine(observeProgressMap(), levelControlsFlow) { progressMap, controls ->
            LevelProgressLogic.computeUnlockedLevels(seedRepository.getAllTexts(), progressMap, controls)
        }

    fun observeTodayMinutes(): Flow<Int> = db.dailyPracticeDao().observeLast14Days().map { list ->
        val today = todayIso()
        val entity = list.firstOrNull { it.dateIso == today }
        val seconds = entity?.let { PracticeGoalLogic.effectiveSecondsForEntity(it) } ?: 0
        PracticeGoalLogic.secondsToWholeMinutes(seconds)
    }

    fun observeTodayRounds(): Flow<Int> = db.dailyPracticeDao().observeLast14Days().map { list ->
        val today = todayIso()
        val entity = list.firstOrNull { it.dateIso == today }
        entity?.let { PracticeGoalLogic.effectiveRoundsForEntity(it) } ?: 0
    }

    fun observeTodaySeconds(): Flow<Int> = db.dailyPracticeDao().observeLast14Days().map { list ->
        val today = todayIso()
        val entity = list.firstOrNull { it.dateIso == today }
        entity?.let { PracticeGoalLogic.effectiveSecondsForEntity(it) } ?: 0
    }

    fun observeDailyMinutesMap(): Flow<Map<String, Int>> =
        db.dailyPracticeDao().observeAll().map { rows ->
            PracticeGoalLogic.aggregateDailyMinutes(rows)
        }

    fun observeDailyRoundsMap(): Flow<Map<String, Int>> =
        db.dailyPracticeDao().observeAll().map { rows ->
            PracticeGoalLogic.aggregateDailyRounds(rows)
        }

    fun observeDailyPracticeEntities(): Flow<List<DailyPracticeEntity>> =
        db.dailyPracticeDao().observeAll()

    fun observeLast7DaysPractice(): Flow<List<DayPracticeUi>> =
        observeRecentDaysPractice(daysCount = 7)

    fun observeLast14DaysPractice(): Flow<List<DayPracticeUi>> =
        observeRecentDaysPractice(daysCount = 14)

    private fun observeRecentDaysPractice(daysCount: Int): Flow<List<DayPracticeUi>> =
        db.dailyPracticeDao().observeLast14Days().map { rows ->
            val byDate = rows.associateBy { it.dateIso }
            val sdfIso = SimpleDateFormat("yyyy-MM-dd", Locale.US)
            val sdfShort = SimpleDateFormat("d/M", Locale.forLanguageTag("ar"))
            val cal = Calendar.getInstance()
            cal.add(Calendar.DAY_OF_YEAR, -(daysCount - 1))
            (0 until daysCount).map {
                val iso = sdfIso.format(cal.time)
                val shortLabel = sdfShort.format(cal.time)
                val practiceDay = PracticeDay.fromCalendarDayOfWeek(cal.get(Calendar.DAY_OF_WEEK))
                val entity = byDate[iso]
                val seconds = entity?.let { PracticeGoalLogic.effectiveSecondsForEntity(it) } ?: 0
                val rounds = entity?.let { PracticeGoalLogic.effectiveRoundsForEntity(it) } ?: 0
                cal.add(Calendar.DAY_OF_YEAR, 1)
                DayPracticeUi(
                    dateIso = iso,
                    shortLabel = shortLabel,
                    dayLabelAr = practiceDay.shortLabelAr,
                    dayOfWeek = practiceDay,
                    minutes = seconds / 60f,
                    rounds = rounds
                )
            }
        }

    fun observeReadingSummaries(): Flow<List<ReadingSessionSummaryEntity>> =
        db.readingSessionSummaryDao().observeAll()

    fun observeDictationMistakes(): Flow<List<DictationMistakeEntity>> =
        db.dictationMistakeDao().observeAll()

    fun observeWordBank(): Flow<List<WordBankEntity>> =
        db.wordBankDao().observeAll()

    fun observeTotalOverrides(): Flow<Int> = combine(
        db.readingAttemptLogDao().observeTotalReadingOverrides(),
        db.dictationMistakeDao().observeTotalDictationOverrides()
    ) { r, d -> r + d }

    fun observeLabAttempts(): Flow<List<ReadingAttemptLogEntity>> =
        db.readingAttemptLogDao().observeAll()

    fun observeErrorPatterns(): Flow<List<ErrorPatternItem>> = combine(
        db.readingAttemptLogDao().observeAll(),
        db.dictationMistakeDao().observeAll()
    ) { readingLogs, dictationMistakes ->
        ErrorPatternReportBuilder.buildPatterns(
            readingLogs = readingLogs,
            dictationMistakes = dictationMistakes,
            decodeWordResults = ::decodeWordResults
        )
    }

    suspend fun getTodayMinutesSnapshot(): Int {
        val existing = db.dailyPracticeDao().getByDate(todayIso()) ?: return 0
        return PracticeGoalLogic.secondsToWholeMinutes(
            PracticeGoalLogic.effectiveSecondsForEntity(existing)
        )
    }

    suspend fun getTodayRoundsSnapshot(): Int {
        val existing = db.dailyPracticeDao().getByDate(todayIso()) ?: return 0
        return PracticeGoalLogic.effectiveRoundsForEntity(existing)
    }

    suspend fun getTodaySecondsSnapshot(): Int {
        val existing = db.dailyPracticeDao().getByDate(todayIso()) ?: return 0
        return PracticeGoalLogic.effectiveSecondsForEntity(existing)
    }

    suspend fun incrementDailyRounds(
        count: Int = 1,
        dateIsoOverride: String? = null
    ): Int {
        if (count <= 0) return getTodayRoundsSnapshot()
        return practiceWriteMutex.withLock {
            db.withTransaction {
                val targetDate = dateIsoOverride ?: todayIso()
                val existing = db.dailyPracticeDao().getByDate(targetDate)
                val newRounds = (existing?.roundsCompleted ?: 0) + count
                db.dailyPracticeDao().upsert(
                    DailyPracticeEntity(
                        dateIso = targetDate,
                        secondsPractised = existing?.secondsPractised ?: 0,
                        readingSeconds = existing?.readingSeconds ?: 0,
                        dictationSeconds = existing?.dictationSeconds ?: 0,
                        lastUpdatedMillis = System.currentTimeMillis(),
                        roundsCompleted = newRounds
                    )
                )
                newRounds
            }
        }
    }

    suspend fun recordStoryRoundCompleted(
        textId: String,
        roundIndex: Int,
        totalRounds: Int,
        dateIsoOverride: String? = null
    ): Int {
        db.withTransaction {
            val existing = db.textProgressDao().getById(textId) ?: TextProgressEntity(textId = textId)
            val completedSet = existing.completedRoundsCsv
                .split(",")
                .mapNotNull { it.trim().toIntOrNull() }
                .toMutableSet()
            completedSet.add(roundIndex)
            val allRoundsDone = totalRounds > 0 && (0 until totalRounds).all { it in completedSet }
            db.textProgressDao().upsert(
                existing.copy(
                    completedRoundsCsv = completedSet.sorted().joinToString(","),
                    passedReading = existing.passedReading || allRoundsDone
                )
            )
        }
        return incrementDailyRounds(count = 1, dateIsoOverride = dateIsoOverride)
    }

    /**
     * Saves an intermediate (non-final) round completed in human-listener mode ("مستمع بجانبي").
     * Tracks completed round progress and daily rounds without prematurely passing the story.
     */
    suspend fun recordHumanStoryRoundCompleted(
        textId: String,
        roundIndex: Int,
        totalRounds: Int,
        accuracy: Float? = null,
        wcpm: Float? = null,
        dateIsoOverride: String? = null
    ): Int {
        db.withTransaction {
            val existing = db.textProgressDao().getById(textId) ?: TextProgressEntity(textId = textId)
            val completedSet = existing.completedRoundsCsv
                .split(",")
                .mapNotNull { it.trim().toIntOrNull() }
                .toMutableSet()
            completedSet.add(roundIndex)
            val updatedBestAcc = if (accuracy != null) maxOf(existing.bestAccuracy, accuracy) else existing.bestAccuracy
            val updatedBestWcpm = if (wcpm != null) maxOf(existing.bestWcpm, wcpm) else existing.bestWcpm
            db.textProgressDao().upsert(
                existing.copy(
                    bestAccuracy = updatedBestAcc,
                    bestWcpm = updatedBestWcpm,
                    completedRoundsCsv = completedSet.sorted().joinToString(",")
                )
            )
            if (accuracy != null) {
                db.readingSessionSummaryDao().insert(
                    ReadingSessionSummaryEntity(
                        timestamp = System.currentTimeMillis(),
                        textId = textId,
                        readingNumber = roundIndex + 1,
                        accuracy = accuracy,
                        wcpm = wcpm ?: 0f,
                        isHumanGraded = true
                    )
                )
            }
        }
        return incrementDailyRounds(count = 1, dateIsoOverride = dateIsoOverride)
    }

    /**
     * Marks a story as passed via human listener decision ("يجتاز الدرس"), unlocking mastery and
     * level progression identically to an AI/speech pass while flagging it as "تقييم مستمع".
     */
    suspend fun recordHumanStoryPass(
        textId: String,
        totalRounds: Int,
        accuracy: Float = 1f,
        wcpm: Float = 0f,
        incrementRound: Boolean = true,
        dateIsoOverride: String? = null
    ): Int {
        db.withTransaction {
            val existing = db.textProgressDao().getById(textId) ?: TextProgressEntity(textId = textId)
            val completedSet = existing.completedRoundsCsv
                .split(",")
                .mapNotNull { it.trim().toIntOrNull() }
                .toMutableSet()
            for (i in 0 until totalRounds.coerceAtLeast(1)) {
                completedSet.add(i)
            }
            db.textProgressDao().upsert(
                existing.copy(
                    passedReading = true,
                    passedByHuman = true,
                    bestAccuracy = maxOf(existing.bestAccuracy, accuracy.coerceIn(0f, 1f)),
                    bestWcpm = maxOf(existing.bestWcpm, wcpm.coerceAtLeast(0f)),
                    completedRoundsCsv = completedSet.sorted().joinToString(",")
                )
            )
            db.readingSessionSummaryDao().insert(
                ReadingSessionSummaryEntity(
                    timestamp = System.currentTimeMillis(),
                    textId = textId,
                    readingNumber = totalRounds.coerceAtLeast(1),
                    accuracy = accuracy.coerceIn(0f, 1f),
                    wcpm = wcpm.coerceAtLeast(0f),
                    isHumanGraded = true
                )
            )
        }
        return if (incrementRound) {
            incrementDailyRounds(count = 1, dateIsoOverride = dateIsoOverride)
        } else {
            getTodayRoundsSnapshot()
        }
    }

    /**
     * Records that the human listener chose "نعيد القصة لاحقًا": does NOT mark the story as passed,
     * while still logging the human-graded session summary and counting the practice round towards
     * today's daily goal.
     */
    suspend fun recordHumanStoryDeferred(
        textId: String,
        accuracy: Float? = null,
        wcpm: Float? = null,
        incrementRound: Boolean = true,
        dateIsoOverride: String? = null
    ): Int {
        if (accuracy != null) {
            db.readingSessionSummaryDao().insert(
                ReadingSessionSummaryEntity(
                    timestamp = System.currentTimeMillis(),
                    textId = textId,
                    readingNumber = 1,
                    accuracy = accuracy.coerceIn(0f, 1f),
                    wcpm = (wcpm ?: 0f).coerceAtLeast(0f),
                    isHumanGraded = true
                )
            )
        }
        return if (incrementRound) {
            incrementDailyRounds(count = 1, dateIsoOverride = dateIsoOverride)
        } else {
            getTodayRoundsSnapshot()
        }
    }

    suspend fun cleanupPrivacyMedia(
        keepDiagnosticRecordings: Boolean,
        nowMillis: Long = System.currentTimeMillis()
    ) {
        WavRecorder.cleanupPaperPhotos(context)
        val deletedWavs = WavRecorder.cleanupRecordings(
            context = context,
            keepForDiagnostic = keepDiagnosticRecordings,
            retentionDays = MasteryConfig.DIAGNOSTIC_RECORDINGS_RETENTION_DAYS,
            nowMillis = nowMillis
        )
        if (deletedWavs.isNotEmpty()) {
            runCatching {
                if (!keepDiagnosticRecordings) {
                    db.readingAttemptLogDao().clearAllWavFileNames()
                } else {
                    val cutoff = nowMillis - MasteryConfig.DIAGNOSTIC_RECORDINGS_RETENTION_DAYS.toLong() * 24L * 3600L * 1000L
                    db.readingAttemptLogDao().clearWavFileNamesOlderThan(cutoff)
                }
            }
        }
    }

    fun recordPracticeSecondsAsync(
        seconds: Int,
        sessionType: PracticeSessionType
    ) {
        if (seconds <= 0) return
        persistenceScope.launch {
            addPracticeSeconds(seconds = seconds, sessionType = sessionType)
        }
    }

    suspend fun addPracticeSeconds(
        seconds: Int,
        sessionType: PracticeSessionType? = null,
        dateIsoOverride: String? = null
    ) {
        if (seconds <= 0) return
        practiceWriteMutex.withLock {
            db.withTransaction {
                val targetDate = dateIsoOverride ?: todayIso()
                val existing = db.dailyPracticeDao().getByDate(targetDate)
                val baseTotal = existing?.let { PracticeGoalLogic.effectiveSecondsForEntity(it) } ?: 0
                val newTotal = baseTotal + seconds
                val newReading = (existing?.readingSeconds ?: 0) +
                    if (sessionType == PracticeSessionType.READING) seconds else 0
                val newDictation = (existing?.dictationSeconds ?: 0) +
                    if (sessionType == PracticeSessionType.DICTATION) seconds else 0
                db.dailyPracticeDao().upsert(
                    DailyPracticeEntity(
                        dateIso = targetDate,
                        secondsPractised = newTotal,
                        readingSeconds = newReading,
                        dictationSeconds = newDictation,
                        lastUpdatedMillis = System.currentTimeMillis(),
                        roundsCompleted = existing?.roundsCompleted ?: 0
                    )
                )
            }
        }
    }

    suspend fun logReadingAttempt(
        textId: String,
        sentenceId: String,
        expectedSentence: String,
        engineMode: SpeechEngineMode,
        deviceTranscript: String?,
        geminiTranscript: String?,
        alternatives: List<String>,
        wordResults: List<WordResult>,
        extraWords: List<String>,
        durationMs: Long,
        wavFileName: String?,
        engineNote: String?
    ): Long {
        val wordAdapter = moshi.adapter<List<WordResult>>(wordResultListType)
        val strAdapter = moshi.adapter<List<String>>(stringListType)
        return db.readingAttemptLogDao().insert(
            ReadingAttemptLogEntity(
                timestamp = System.currentTimeMillis(),
                textId = textId,
                sentenceId = sentenceId,
                expectedSentence = expectedSentence,
                engineMode = engineMode.name,
                deviceTranscript = deviceTranscript,
                geminiTranscript = geminiTranscript,
                alternativesJson = strAdapter.toJson(alternatives),
                perWordResultJson = wordAdapter.toJson(wordResults),
                extraWordsJson = strAdapter.toJson(extraWords),
                durationMs = durationMs,
                overriddenCount = 0,
                overriddenWordsJson = strAdapter.toJson(emptyList()),
                wavFileName = wavFileName,
                engineNote = engineNote,
                isHumanGraded = false
            )
        )
    }

    suspend fun logHumanReadingAttempt(
        textId: String,
        sentenceId: String,
        expectedSentence: String,
        wordResults: List<WordResult>,
        durationMs: Long,
        engineNote: String? = HUMAN_EVALUATION_LABEL_AR
    ): Long {
        val wordAdapter = moshi.adapter<List<WordResult>>(wordResultListType)
        val strAdapter = moshi.adapter<List<String>>(stringListType)
        return db.readingAttemptLogDao().insert(
            ReadingAttemptLogEntity(
                timestamp = System.currentTimeMillis(),
                textId = textId,
                sentenceId = sentenceId,
                expectedSentence = expectedSentence,
                engineMode = ENGINE_MODE_HUMAN,
                deviceTranscript = null,
                geminiTranscript = null,
                alternativesJson = strAdapter.toJson(emptyList()),
                perWordResultJson = wordAdapter.toJson(wordResults),
                extraWordsJson = strAdapter.toJson(emptyList()),
                durationMs = durationMs.coerceAtLeast(1000L),
                overriddenCount = 0,
                overriddenWordsJson = strAdapter.toJson(emptyList()),
                wavFileName = null,
                engineNote = engineNote?.takeIf { it.isNotBlank() } ?: HUMAN_EVALUATION_LABEL_AR,
                isHumanGraded = true
            )
        )
    }

    suspend fun updateAttemptOverride(
        attemptId: Long,
        updatedWords: List<WordResult>,
        overriddenWord: String
    ) {
        db.withTransaction {
            val existing = db.readingAttemptLogDao().getById(attemptId) ?: return@withTransaction
            val wordAdapter = moshi.adapter<List<WordResult>>(wordResultListType)
            val strAdapter = moshi.adapter<List<String>>(stringListType)
            val currentOverridden = runCatching {
                strAdapter.fromJson(existing.overriddenWordsJson).orEmpty()
            }.getOrDefault(emptyList()).toMutableList()
            if (overriddenWord.isNotBlank()) {
                currentOverridden.add(overriddenWord)
            }
            db.readingAttemptLogDao().updateOverride(
                id = attemptId,
                perWordResultJson = wordAdapter.toJson(updatedWords),
                overriddenCount = currentOverridden.size,
                overriddenWordsJson = strAdapter.toJson(currentOverridden)
            )
        }
    }

    suspend fun appendAttemptEngineNote(
        attemptId: Long,
        extraNote: String
    ) {
        db.withTransaction {
            val clean = extraNote.trim()
            if (attemptId <= 0L || clean.isEmpty()) return@withTransaction
            val existing = db.readingAttemptLogDao().getById(attemptId) ?: return@withTransaction
            val combined = if (existing.engineNote.isNullOrBlank()) {
                clean
            } else {
                "${existing.engineNote} | $clean"
            }
            db.readingAttemptLogDao().updateEngineNote(attemptId, combined)
        }
    }

    suspend fun recordReadingSessionSummary(
        textId: String,
        readingNumber: Int,
        accuracy: Float,
        wcpm: Float,
        isHumanGraded: Boolean = false
    ) {
        db.withTransaction {
            db.readingSessionSummaryDao().insert(
                ReadingSessionSummaryEntity(
                    timestamp = System.currentTimeMillis(),
                    textId = textId,
                    readingNumber = readingNumber,
                    accuracy = accuracy,
                    wcpm = wcpm,
                    isHumanGraded = isHumanGraded
                )
            )
            val existing = db.textProgressDao().getById(textId) ?: TextProgressEntity(textId = textId)
            val bestAcc = maxOf(existing.bestAccuracy, accuracy)
            val bestWcpm = maxOf(existing.bestWcpm, wcpm)
            val passed = existing.passedReading ||
                (bestAcc >= MasteryConfig.PASS_ACCURACY_THRESHOLD &&
                    existing.questionsAnswered >= MasteryConfig.REQUIRED_QUESTIONS_ANSWERED)
            db.textProgressDao().upsert(
                existing.copy(
                    bestAccuracy = bestAcc,
                    bestWcpm = bestWcpm,
                    passedReading = passed
                )
            )
        }
    }

    suspend fun recordQuestionsAnswered(textId: String, answeredCount: Int) {
        db.withTransaction {
            val existing = db.textProgressDao().getById(textId) ?: TextProgressEntity(textId = textId)
            val updatedCount = maxOf(existing.questionsAnswered, answeredCount)
            val passed = existing.passedReading ||
                (existing.bestAccuracy >= MasteryConfig.PASS_ACCURACY_THRESHOLD &&
                    updatedCount >= MasteryConfig.REQUIRED_QUESTIONS_ANSWERED)
            db.textProgressDao().upsert(
                existing.copy(
                    questionsAnswered = updatedCount,
                    passedReading = passed
                )
            )
        }
    }

    suspend fun recordDictationModePassed(textId: String, mode: DictationMode) {
        db.withTransaction {
            val existing = db.textProgressDao().getById(textId) ?: TextProgressEntity(textId = textId)
            val modes = existing.passedDictationModesCsv
                .split(",")
                .filter { it.isNotBlank() }
                .toMutableSet()
            modes.add(mode.name)
            db.textProgressDao().upsert(
                existing.copy(passedDictationModesCsv = modes.joinToString(","))
            )
        }
    }

    suspend fun logDictationMistake(
        textId: String,
        mode: DictationMode,
        inputMethod: DictationInputMethod,
        expectedWord: String,
        typedWord: String,
        category: DictationCategory
    ): Long {
        addWordToBank(
            word = expectedWord,
            correctForm = expectedWord,
            source = "الإملاء",
            category = category
        )
        return db.dictationMistakeDao().insert(
            DictationMistakeEntity(
                timestamp = System.currentTimeMillis(),
                textId = textId,
                mode = mode.name,
                inputMethod = inputMethod.name,
                expectedWord = expectedWord,
                typedWord = typedWord,
                categoryName = category.name,
                wasOverridden = false
            )
        )
    }

    suspend fun overrideDictationMistake(mistakeId: Long) {
        db.dictationMistakeDao().markOverridden(mistakeId)
    }

    suspend fun addWordToBank(
        word: String,
        correctForm: String,
        source: String,
        category: DictationCategory?
    ) {
        val clean = word.trim()
        if (clean.isEmpty()) return
        db.withTransaction {
            val existing = db.wordBankDao().getByWord(clean)
            val catName = category?.labelAr ?: (existing?.categoryName ?: "قراءة")
            db.wordBankDao().upsert(
                WordBankEntity(
                    word = clean,
                    correctForm = correctForm,
                    source = source,
                    categoryName = catName,
                    wrongCount = (existing?.wrongCount ?: 0) + 1,
                    lastSeenTimestamp = System.currentTimeMillis()
                )
            )
        }
    }

    suspend fun removeWordFromBank(word: String) {
        db.wordBankDao().deleteByWord(word)
    }

    // --- Parent level management ("إدارة المستويات والقصص") ---

    /**
     * Parent marks a story as already done ("عدّاها قبل كده") or undoes their own mark.
     * Returns false (and changes nothing) when undoing would erase a pass the child really earned.
     */
    suspend fun setStoryDoneByParent(textId: String, done: Boolean): Boolean {
        val story = seedRepository.getTextById(textId) ?: return false
        return db.withTransaction {
            val existing = db.textProgressDao().getById(textId)
            if (done) {
                if (existing?.passedReading == true) return@withTransaction true
                val totalRounds = PracticeGoalLogic.splitStoryIntoRounds(story).size.coerceAtLeast(1)
                val base = existing ?: TextProgressEntity(textId = textId)
                val rounds = (base.completedRoundsCsv.split(",").mapNotNull { it.trim().toIntOrNull() } +
                    (0 until totalRounds)).toSortedSet().joinToString(",")
                db.textProgressDao().upsert(
                    base.copy(passedReading = true, passedByParent = true, completedRoundsCsv = rounds)
                )
                return@withTransaction true
            }
            if (existing == null || !existing.passedReading) return@withTransaction true
            if (LevelProgressLogic.completionState(existing) != StoryCompletion.PARENT_MARKED) return@withTransaction false
            db.textProgressDao().upsert(
                existing.copy(passedReading = false, passedByParent = false, completedRoundsCsv = "")
            )
            return@withTransaction true
        }
    }

    // --- Progress backup file ("حفظ واستعادة التقدّم") ---

    private val backupAdapter by lazy { moshi.adapter(ProgressBackupPayload::class.java) }

    suspend fun buildBackupPayload(controls: LevelControls, appVersion: String): ProgressBackupPayload {
        val isoFormat = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
            timeZone = java.util.TimeZone.getTimeZone("UTC")
        }
        return ProgressBackupPayload(
            exportedAtIso = isoFormat.format(Date()),
            appVersion = appVersion,
            parentUnlockedUpToLevel = controls.parentUnlockedUpToLevel,
            hiddenStoryIds = controls.hiddenStoryIds.sorted(),
            textProgress = db.textProgressDao().getAllSnapshot(),
            wordBank = db.wordBankDao().getAllSnapshot(),
            dailyPractice = db.dailyPracticeDao().getAllSnapshot(),
            readingSummaries = db.readingSessionSummaryDao().getAllSnapshot(),
            dictationMistakes = db.dictationMistakeDao().getAllSnapshot()
        )
    }

    fun encodeBackup(payload: ProgressBackupPayload): String = backupAdapter.indent("  ").toJson(payload)

    /** Parses and validates a backup file; failure carries a calm Arabic message. */
    fun decodeBackup(json: String): Result<ProgressBackupPayload> {
        val payload = runCatching { backupAdapter.fromJson(json) }.getOrNull()
        val error = ProgressBackupLogic.validate(payload)
        return if (error != null || payload == null) {
            Result.failure(IllegalArgumentException((error ?: ProgressBackupLogic.ValidationError.NotABackup).messageAr))
        } else {
            Result.success(payload)
        }
    }

    fun previewBackup(payload: ProgressBackupPayload): BackupImportPreview = ProgressBackupLogic.preview(payload)

    suspend fun writeBackupFile(controls: LevelControls, appVersion: String): File {
        val payload = buildBackupPayload(controls, appVersion)
        val dir = File(context.filesDir, "exports").apply { mkdirs() }
        dir.listFiles()?.filter { it.name.startsWith("qiraa_progress_") }?.forEach { runCatching { it.delete() } }
        val file = File(dir, "qiraa_progress_${todayIso()}.json")
        file.writeText(encodeBackup(payload), Charsets.UTF_8)
        return file
    }

    /** Merges a backup into the local database in one transaction; never deletes local progress. */
    suspend fun importBackup(payload: ProgressBackupPayload) {
        db.withTransaction {
            val merged = ProgressBackupLogic.merge(
                localProgress = db.textProgressDao().getAllSnapshot(),
                localWordBank = db.wordBankDao().getAllSnapshot(),
                localDaily = db.dailyPracticeDao().getAllSnapshot(),
                localSummaries = db.readingSessionSummaryDao().getAllSnapshot(),
                localMistakes = db.dictationMistakeDao().getAllSnapshot(),
                imported = payload
            )
            merged.textProgress.forEach { db.textProgressDao().upsert(it) }
            merged.wordBank.forEach { db.wordBankDao().upsert(it) }
            merged.dailyPractice.forEach { db.dailyPracticeDao().upsert(it) }
            merged.newReadingSummaries.forEach { db.readingSessionSummaryDao().insert(it) }
            merged.newDictationMistakes.forEach { db.dictationMistakeDao().insert(it) }
        }
    }

    suspend fun resetAllProgress() {
        db.textProgressDao().clearAll()
        db.readingAttemptLogDao().clearAll()
        db.readingSessionSummaryDao().clearAll()
        db.dictationMistakeDao().clearAll()
        db.wordBankDao().clearAll()
        db.dailyPracticeDao().clearAll()
    }

    fun decodeWordResults(json: String): List<WordResult> {
        val adapter = moshi.adapter<List<WordResult>>(wordResultListType)
        return runCatching { adapter.fromJson(json).orEmpty() }.getOrDefault(emptyList())
    }

    fun decodeStringList(json: String): List<String> {
        val adapter = moshi.adapter<List<String>>(stringListType)
        return runCatching { adapter.fromJson(json).orEmpty() }.getOrDefault(emptyList())
    }

    suspend fun exportLabJsonFile(): File {
        val rows = db.readingAttemptLogDao().getAllSnapshot()
        val isoFormat = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
        val items = rows.map { row ->
            LabAttemptExportItem(
                id = row.id,
                timestampIso = isoFormat.format(Date(row.timestamp)),
                textId = row.textId,
                sentenceId = row.sentenceId,
                expectedSentence = row.expectedSentence,
                engineMode = row.engineMode,
                deviceTranscript = row.deviceTranscript,
                geminiTranscript = row.geminiTranscript,
                alternatives = decodeStringList(row.alternativesJson),
                perWordResults = decodeWordResults(row.perWordResultJson),
                extraWords = decodeStringList(row.extraWordsJson),
                durationMs = row.durationMs,
                overriddenCount = row.overriddenCount,
                overriddenWords = decodeStringList(row.overriddenWordsJson),
                wavFileName = row.wavFileName,
                engineNote = row.engineNote,
                isHumanGraded = row.isHumanGraded || row.engineMode == ENGINE_MODE_HUMAN
            )
        }
        val payload = LabExportPayload(
            exportedAtIso = isoFormat.format(Date()),
            totalAttempts = items.size,
            attempts = items
        )
        val adapter = moshi.adapter(LabExportPayload::class.java).indent("  ")
        val dir = File(context.filesDir, "exports").apply { mkdirs() }
        val file = File(dir, "qiraa_lab_attempts_${System.currentTimeMillis()}.json")
        file.writeText(adapter.toJson(payload), Charsets.UTF_8)
        return file
    }

    suspend fun buildLast14DaysMistakesReport(): String {
        val cutoffMillis = System.currentTimeMillis() - 14L * 24L * 3600L * 1000L
        val practiceDays = observeLast14DaysPractice().first()
        val activeDays = practiceDays.count { it.minutes >= 1f }
        val totalMinutes = practiceDays.sumOf { it.minutes.toDouble() }.toInt()

        val recentSummaries = db.readingSessionSummaryDao()
            .observeAll()
            .first()
            .filter { it.timestamp >= cutoffMillis }

        val recentReadingLogs = db.readingAttemptLogDao()
            .getAllSnapshot()
            .filter { it.timestamp >= cutoffMillis }

        val readingWordIssues = mutableListOf<WordResult>()
        var totalWordsChecked = 0
        var totalWordsCorrect = 0
        for (log in recentReadingLogs) {
            val words = decodeWordResults(log.perWordResultJson)
            totalWordsChecked += words.size
            totalWordsCorrect += words.count { it.status.isAccepted }
            readingWordIssues.addAll(
                words.filter { it.status.isFlaggedForPractice && !it.wasOverridden }
            )
        }

        val topReadingMistakes = readingWordIssues
            .groupBy { it.expectedWord }
            .entries
            .sortedByDescending { it.value.size }
            .take(8)
            .map { (expected, list) ->
                val sampleHeard = list.mapNotNull { w ->
                    if (w.status == WordStatus.SKIPPED) "تخطّي" else w.heardWord?.takeIf { it.isNotBlank() }
                }.distinct().take(2).joinToString("/")
                "$expected (${list.size} مرات، سُمع: ${sampleHeard.ifBlank { "—" }})"
            }

        val recentDictation = db.dictationMistakeDao()
            .observeAll()
            .first()
            .filter { it.timestamp >= cutoffMillis && !it.wasOverridden }

        val topDictationCategories = recentDictation
            .groupBy { it.categoryName }
            .entries
            .sortedByDescending { it.value.size }
            .take(5)
            .map { (catName, list) ->
                val label = DictationCategory.entries.firstOrNull { it.name == catName }?.labelAr ?: catName
                val examples = list.map { "${it.expectedWord} (كُتبت: ${it.typedWord})" }
                    .distinct()
                    .take(3)
                    .joinToString("، ")
                "$label (${list.size} أخطاء — أمثلة: $examples)"
            }

        return buildString {
            appendLine("- الانتظام خلال 14 يومًا: تدرّب في $activeDays يومًا بإجمالي $totalMinutes دقيقة.")
            if (recentSummaries.isNotEmpty()) {
                val avgAcc = (recentSummaries.map { it.accuracy }.average() * 100).toInt()
                val bestAcc = ((recentSummaries.maxOfOrNull { it.accuracy } ?: 0f) * 100).toInt()
                val bestWcpm = (recentSummaries.maxOfOrNull { it.wcpm } ?: 0f).toInt()
                val humanCount = recentSummaries.count { it.isHumanGraded }
                val humanNote = if (humanCount > 0) " (منها $humanCount $HUMAN_EVALUATION_LABEL_AR)" else ""
                appendLine("- جلسات القراءة المكتملة: ${recentSummaries.size} جلسات$humanNote، متوسط الدقة $avgAcc%، أفضل دقة $bestAcc%، أعلى سرعة $bestWcpm كلمة/دقيقة.")
            } else if (totalWordsChecked > 0) {
                val acc = (totalWordsCorrect * 100) / totalWordsChecked
                appendLine("- محاولات القراءة: قُرئت $totalWordsChecked كلمة بدقة إجمالية $acc%.")
            } else {
                appendLine("- جلسات القراءة: لا توجد محاولات قراءة مسجّلة في آخر 14 يومًا.")
            }

            if (topReadingMistakes.isNotEmpty()) {
                appendLine("- أبرز كلمات تعثّر فيها بالقراءة: ${topReadingMistakes.joinToString(" ؛ ")}.")
            } else {
                appendLine("- أخطاء القراءة: لا توجد أخطاء قراءة متكررة مسجّلة.")
            }

            if (topDictationCategories.isNotEmpty()) {
                appendLine("- أنماط أخطاء الإملاء: ${topDictationCategories.joinToString(" ؛ ")}.")
            } else {
                appendLine("- أخطاء الإملاء: لا توجد أخطاء إملاء مسجّلة في آخر 14 يومًا.")
            }
        }.trim()
    }

    fun currentDateIso(): String = todayIso()

    private fun todayIso(): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
}
