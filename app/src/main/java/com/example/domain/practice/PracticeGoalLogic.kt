package com.example.domain.practice

import com.example.data.local.db.DailyPracticeEntity
import com.example.domain.model.MasteryConfig
import com.example.domain.model.PracticeDay
import com.example.domain.model.StoryRound
import com.example.domain.model.StoryText
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import kotlin.math.roundToInt

/**
 * Tracks active foreground practice time while capping idle gaps longer than [maxIdleGapMs]
 * (default 2 minutes) and pausing completely when the app/screen goes to the background.
 */
class PracticeSessionAccumulator(
    private val maxIdleGapMs: Long = MasteryConfig.MAX_PRACTICE_IDLE_GAP_MS
) {
    private var isResumed: Boolean = false
    private var segmentStartMs: Long = 0L
    private var creditedInSegmentMs: Long = 0L
    private var pendingMs: Long = 0L

    val isActiveInForeground: Boolean
        get() = isResumed

    fun onResume(nowMs: Long) {
        if (!isResumed) {
            isResumed = true
            segmentStartMs = nowMs
            creditedInSegmentMs = 0L
        }
    }

    fun onUserActivity(nowMs: Long): Int {
        if (!isResumed) return 0
        sampleUpTo(nowMs)
        segmentStartMs = maxOf(segmentStartMs, nowMs)
        creditedInSegmentMs = 0L
        return drainWholeSeconds()
    }

    fun onTick(nowMs: Long, isMediaOrMicActive: Boolean = false): Int {
        if (!isResumed) return 0
        return if (isMediaOrMicActive) {
            onUserActivity(nowMs)
        } else {
            sampleUpTo(nowMs)
            drainWholeSeconds()
        }
    }

    fun onPause(nowMs: Long): Int {
        if (!isResumed) return drainWholeSeconds()
        sampleUpTo(nowMs)
        isResumed = false
        segmentStartMs = 0L
        creditedInSegmentMs = 0L
        return drainWholeSeconds()
    }

    private fun sampleUpTo(nowMs: Long) {
        if (!isResumed) return
        val elapsed = (nowMs - segmentStartMs).coerceAtLeast(0L)
        val capped = minOf(elapsed, maxIdleGapMs)
        val delta = (capped - creditedInSegmentMs).coerceAtLeast(0L)
        creditedInSegmentMs += delta
        pendingMs += delta
    }

    private fun drainWholeSeconds(): Int {
        val wholeSeconds = (pendingMs / 1_000L).toInt()
        pendingMs %= 1_000L
        return wholeSeconds
    }
}

data class WeeklyPracticeProgress(
    val practicedDays: Int,
    val targetDays: Int
)

object PracticeGoalLogic {

    /**
     * Splits a story into short reading rounds (default 3 sentences per round).
     * Example: a story of 6 sentences becomes 2 reading rounds of 3 sentences each.
     */
    fun splitStoryIntoRounds(
        story: StoryText,
        sentencesPerRound: Int = MasteryConfig.SENTENCES_PER_ROUND
    ): List<StoryRound> {
        val chunkSize = sentencesPerRound.coerceAtLeast(1)
        if (story.sentences.isEmpty()) return emptyList()
        val chunks = story.sentences.chunked(chunkSize)
        var startIdx = 0
        return chunks.mapIndexed { roundIdx, chunk ->
            val round = StoryRound(
                storyId = story.id,
                roundIndex = roundIdx,
                totalRounds = chunks.size,
                sentenceStartIndex = startIdx,
                sentences = chunk
            )
            startIdx += chunk.size
            round
        }
    }

    /**
     * Migrates a legacy daily minutes goal (e.g., 5, 10, 15, 20, 30) to the nearest valid rounds
     * option in [MasteryConfig.DAILY_GOAL_ROUNDS_CHOICES] (2..5, where 1 round ≈ 3.5 minutes).
     */
    fun migrateMinutesGoalToRounds(legacyMinutes: Int): Int {
        val approxRounds = (legacyMinutes.coerceAtLeast(1) / MasteryConfig.MINUTES_PER_ROUND_APPROX).roundToInt()
        return approxRounds.coerceIn(
            MasteryConfig.DAILY_GOAL_ROUNDS_CHOICES.first(),
            MasteryConfig.DAILY_GOAL_ROUNDS_CHOICES.last()
        )
    }

    fun approxMinutesForRounds(rounds: Int): Int {
        return (rounds.coerceAtLeast(1) * MasteryConfig.MINUTES_PER_ROUND_APPROX).roundToInt()
    }

    fun formatRoundsGoalChipLabelAr(rounds: Int): String {
        val approxMin = approxMinutesForRounds(rounds)
        val unit = if (rounds == 2) "جولتان" else "$rounds جولات"
        return "$unit (~$approxMin د)"
    }

    fun shouldShowMovementBreak(todayRoundsAfterCompletion: Int): Boolean {
        return todayRoundsAfterCompletion > 0 &&
            todayRoundsAfterCompletion % MasteryConfig.MOVEMENT_BREAK_EVERY_ROUNDS == 0
    }

    /**
     * Daily soft cap: triggered after ~12 minutes (720s) OR completing goal + 1 extra round.
     */
    fun shouldShowDailySoftCap(
        todayRounds: Int,
        dailyGoalRounds: Int,
        todaySeconds: Int
    ): Boolean {
        val effectiveGoal = dailyGoalRounds.coerceAtLeast(1)
        return todaySeconds >= MasteryConfig.DAILY_SOFT_CAP_SECONDS ||
            todayRounds >= effectiveGoal + 1
    }

    fun effectiveSecondsForEntity(entity: DailyPracticeEntity): Int {
        val categorizedSum = entity.readingSeconds.coerceAtLeast(0) + entity.dictationSeconds.coerceAtLeast(0)
        return maxOf(entity.secondsPractised.coerceAtLeast(0), categorizedSum)
    }

    fun effectiveRoundsForEntity(entity: DailyPracticeEntity): Int {
        val explicit = entity.roundsCompleted.coerceAtLeast(0)
        if (explicit > 0) return explicit
        // Preserve credit for legacy rows recorded before round tracking existed (~3.5 min/round)
        val sec = effectiveSecondsForEntity(entity)
        return if (sec >= 180) (sec / 210).coerceAtLeast(1) else 0
    }

    fun secondsToWholeMinutes(totalSeconds: Int): Int {
        return totalSeconds.coerceAtLeast(0) / 60
    }

    fun aggregateDailyMinutes(
        entities: List<DailyPracticeEntity>
    ): Map<String, Int> {
        if (entities.isEmpty()) return emptyMap()
        val secondsByDate = mutableMapOf<String, Int>()
        for (entity in entities) {
            val seconds = effectiveSecondsForEntity(entity)
            secondsByDate[entity.dateIso] = (secondsByDate[entity.dateIso] ?: 0) + seconds
        }
        return secondsByDate.mapValues { (_, totalSec) -> secondsToWholeMinutes(totalSec) }
    }

    fun aggregateDailyRounds(
        entities: List<DailyPracticeEntity>
    ): Map<String, Int> {
        if (entities.isEmpty()) return emptyMap()
        val roundsByDate = mutableMapOf<String, Int>()
        for (entity in entities) {
            val rounds = effectiveRoundsForEntity(entity)
            roundsByDate[entity.dateIso] = (roundsByDate[entity.dateIso] ?: 0) + rounds
        }
        return roundsByDate
    }

    /**
     * "رصيد الجولات": total rounds ever completed across all recorded days
     * (sum of `daily_practice.roundsCompleted`). Never negative and only grows.
     */
    fun calculateTotalRoundsBank(entities: List<DailyPracticeEntity>): Int {
        if (entities.isEmpty()) return 0
        return entities.sumOf { it.roundsCompleted.coerceAtLeast(0) }
    }

    fun aggregateExplicitDailyRounds(
        entities: List<DailyPracticeEntity>
    ): Map<String, Int> {
        if (entities.isEmpty()) return emptyMap()
        val roundsByDate = mutableMapOf<String, Int>()
        for (entity in entities) {
            val rounds = entity.roundsCompleted.coerceAtLeast(0)
            roundsByDate[entity.dateIso] = (roundsByDate[entity.dateIso] ?: 0) + rounds
        }
        return roundsByDate
    }

    /**
     * Flexible weekly target for the Saturday-start week (Saturday..Friday, matching [PracticeDay])
     * containing [todayIso]:
     * - [WeeklyPracticeProgress.practicedDays] (X): days in this Sat..Fri week with >= 1 round.
     * - [WeeklyPracticeProgress.targetDays] (Y): number of practice days chosen in [practiceDays].
     * Never returns negative counts.
     */
    fun calculateWeeklyPracticeProgress(
        todayIso: String,
        roundsByDate: Map<String, Int>,
        practiceDays: Set<PracticeDay>
    ): WeeklyPracticeProgress {
        val targetDays = practiceDays.size.coerceAtLeast(0)
        val todayCal = parseIsoDateToCalendar(todayIso)
            ?: return WeeklyPracticeProgress(practicedDays = 0, targetDays = targetDays)

        val weekCursor = todayCal.clone() as Calendar
        val dow = weekCursor.get(Calendar.DAY_OF_WEEK)
        val daysSinceSaturday = (dow - Calendar.SATURDAY + 7) % 7
        weekCursor.add(Calendar.DAY_OF_YEAR, -daysSinceSaturday)

        var practiced = 0
        for (offset in 0 until 7) {
            val iso = formatCalendarToIso(weekCursor)
            if ((roundsByDate[iso] ?: 0) >= 1) {
                practiced++
            }
            weekCursor.add(Calendar.DAY_OF_YEAR, 1)
        }
        return WeeklyPracticeProgress(
            practicedDays = practiced.coerceAtLeast(0),
            targetDays = targetDays
        )
    }

    fun calculateWeeklyPracticeProgress(
        todayIso: String,
        entities: List<DailyPracticeEntity>,
        practiceDays: Set<PracticeDay>
    ): WeeklyPracticeProgress = calculateWeeklyPracticeProgress(
        todayIso = todayIso,
        roundsByDate = aggregateExplicitDailyRounds(entities),
        practiceDays = practiceDays
    )

    fun formatRoundsBankLabelAr(totalRounds: Int): String {
        val safeTotal = totalRounds.coerceAtLeast(0)
        return "رصيد الجولات: $safeTotal"
    }

    fun formatWeeklyPracticeLabelAr(practicedDays: Int, targetDays: Int): String {
        val safePracticed = practicedDays.coerceAtLeast(0)
        val safeTarget = targetDays.coerceAtLeast(0)
        return "$safePracticed من $safeTarget أيام الأسبوع ده"
    }

    /**
     * Forgiving practice streak ("سلسلة مرنة"):
     * Counts practice days up to [todayIso] that met [goalValue] (rounds or minutes).
     * - Non-practice (rest) days do NOT break the streak.
     * - Today (step 0) not yet completed does NOT break an existing streak; completing today adds +1.
     * - Up to ONE missed scheduled practice day per Sat–Fri calendar week is forgiven (does NOT
     *   break the streak). A second missed scheduled practice day in the same week breaks it.
     */
    fun calculateForgivingPracticeStreak(
        todayIso: String,
        valueByDate: Map<String, Int>,
        goalValue: Int,
        practiceDays: Set<PracticeDay>
    ): Int {
        val effectiveGoal = goalValue.coerceAtLeast(1)
        val earliestMetIso = valueByDate
            .filter { (_, v) -> v >= effectiveGoal }
            .keys
            .minOrNull() ?: return 0

        val todayCal = parseIsoDateToCalendar(todayIso) ?: return 0
        var streak = 0
        val cursor = todayCal.clone() as Calendar
        val missedPerWeek = mutableMapOf<String, Int>()

        for (step in 0..3660) {
            val iso = formatCalendarToIso(cursor)
            val value = valueByDate[iso] ?: 0
            val metGoal = value >= effectiveGoal

            if (metGoal) {
                streak++
            } else if (step > 0) {
                val day = PracticeDay.fromCalendarDayOfWeek(cursor.get(Calendar.DAY_OF_WEEK))
                if (day in practiceDays) {
                    val wkKey = saturdayWeekKey(cursor)
                    val misses = (missedPerWeek[wkKey] ?: 0) + 1
                    missedPerWeek[wkKey] = misses
                    if (misses > 1) {
                        break
                    }
                }
            }

            if (iso <= earliestMetIso) {
                break
            }
            cursor.add(Calendar.DAY_OF_YEAR, -1)
        }

        return streak
    }

    /**
     * Computes a stable key for the Saturday..Friday week containing [cal] by rolling back
     * to the Saturday that started this week.
     */
    private fun saturdayWeekKey(cal: Calendar): String {
        val copy = cal.clone() as Calendar
        val dow = copy.get(Calendar.DAY_OF_WEEK)
        val daysSinceSaturday = (dow - Calendar.SATURDAY + 7) % 7
        copy.add(Calendar.DAY_OF_YEAR, -daysSinceSaturday)
        return formatCalendarToIso(copy)
    }

    /**
     * Backwards-compatible alias delegating to the forgiving streak logic.
     */
    fun calculatePracticeStreak(
        todayIso: String,
        minutesByDate: Map<String, Int>,
        goalMinutes: Int,
        practiceDays: Set<PracticeDay>
    ): Int = calculateForgivingPracticeStreak(
        todayIso = todayIso,
        valueByDate = minutesByDate,
        goalValue = goalMinutes,
        practiceDays = practiceDays
    )

    /**
     * Pure predicate deciding whether today's reminder notification should be shown right now.
     */
    fun shouldNotifyToday(
        reminderEnabled: Boolean,
        todayDay: PracticeDay,
        practiceDays: Set<PracticeDay>,
        todayRounds: Int,
        dailyGoalRounds: Int
    ): Boolean {
        if (!reminderEnabled) return false
        if (todayDay !in practiceDays) return false
        val goal = dailyGoalRounds.coerceAtLeast(1)
        return todayRounds < goal
    }

    fun formatRemainingRoundsNotificationText(
        todayRounds: Int,
        dailyGoalRounds: Int
    ): String {
        val remaining = (dailyGoalRounds.coerceAtLeast(1) - todayRounds.coerceAtLeast(0))
            .coerceAtLeast(1)
        val phrase = when {
            remaining == 1 -> "جولة واحدة"
            remaining == 2 -> "جولتان"
            remaining in 3..10 -> "$remaining جولات"
            else -> "$remaining جولة"
        }
        return "حان وقت القراءة! بقيت لك $phrase اليوم"
    }

    fun formatRemainingMinutesNotificationText(
        todayMinutes: Int,
        dailyGoalMinutes: Int
    ): String {
        val remaining = (dailyGoalMinutes.coerceAtLeast(1) - todayMinutes.coerceAtLeast(0))
            .coerceAtLeast(1)
        val phrase = when {
            remaining == 1 -> "دقيقة واحدة"
            remaining == 2 -> "دقيقتان"
            remaining in 3..10 -> "$remaining دقائق"
            else -> "$remaining دقيقة"
        }
        return "حان وقت القراءة! بقي لك $phrase اليوم"
    }

    fun computeNextReminderTriggerMillis(
        nowMillis: Long,
        reminderHour: Int,
        reminderMinute: Int,
        practiceDays: Set<PracticeDay>,
        timeZone: TimeZone = TimeZone.getDefault()
    ): Long? {
        if (practiceDays.isEmpty()) return null
        val hour = reminderHour.coerceIn(0, 23)
        val minute = reminderMinute.coerceIn(0, 59)

        for (dayOffset in 0..7) {
            val candidate = Calendar.getInstance(timeZone).apply {
                timeInMillis = nowMillis
                add(Calendar.DAY_OF_YEAR, dayOffset)
                set(Calendar.HOUR_OF_DAY, hour)
                set(Calendar.MINUTE, minute)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            val day = PracticeDay.fromCalendarDayOfWeek(candidate.get(Calendar.DAY_OF_WEEK))
            if (day in practiceDays && candidate.timeInMillis > nowMillis) {
                return candidate.timeInMillis
            }
        }
        return null
    }

    fun formatTime24h(hour: Int, minute: Int): String {
        return String.format(Locale.US, "%02d:%02d", hour.coerceIn(0, 23), minute.coerceIn(0, 59))
    }

    fun formatStreakLabelAr(streakDays: Int): String {
        return when {
            streakDays <= 0 -> "سلسلة مرنة · ابدأ اليوم"
            streakDays == 1 -> "سلسلة مرنة: يوم واحد"
            streakDays == 2 -> "سلسلة مرنة: يومان"
            streakDays in 3..10 -> "سلسلة مرنة: $streakDays أيام"
            else -> "سلسلة مرنة: $streakDays يومًا"
        }
    }

    fun formatCalendarToIso(cal: Calendar): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        sdf.timeZone = cal.timeZone
        return sdf.format(cal.time)
    }

    fun parseIsoDateToCalendar(
        iso: String,
        timeZone: TimeZone = TimeZone.getDefault()
    ): Calendar? {
        val parts = iso.trim().split("-")
        if (parts.size != 3) return null
        val year = parts[0].toIntOrNull() ?: return null
        val month = parts[1].toIntOrNull() ?: return null
        val day = parts[2].toIntOrNull() ?: return null
        if (month !in 1..12 || day !in 1..31) return null
        return Calendar.getInstance(timeZone).apply {
            isLenient = false
            clear()
            set(year, month - 1, day, 12, 0, 0)
            set(Calendar.MILLISECOND, 0)
            runCatching { timeInMillis }.getOrElse { return null }
        }
    }

    fun practiceDayForIsoDate(
        iso: String,
        timeZone: TimeZone = TimeZone.getDefault()
    ): PracticeDay? {
        val cal = parseIsoDateToCalendar(iso, timeZone) ?: return null
        return PracticeDay.fromCalendarDayOfWeek(cal.get(Calendar.DAY_OF_WEEK))
    }
}
