package com.example.domain.practice

import com.example.data.local.db.DailyPracticeEntity
import com.example.domain.model.MasteryConfig
import com.example.domain.model.PracticeDay
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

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

object PracticeGoalLogic {

    fun effectiveSecondsForEntity(entity: DailyPracticeEntity): Int {
        val categorizedSum = entity.readingSeconds.coerceAtLeast(0) + entity.dictationSeconds.coerceAtLeast(0)
        return maxOf(entity.secondsPractised.coerceAtLeast(0), categorizedSum)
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

    /**
     * Counts consecutive practice days up to [todayIso] that met [goalMinutes].
     * - Non-practice days (days not in [practiceDays]) do NOT break the streak.
     * - If [todayIso] has not met [goalMinutes] yet, today does not break an existing streak from
     *   yesterday; once today meets [goalMinutes], today adds +1 immediately.
     * - Any past scheduled practice day (before [todayIso]) with minutes < [goalMinutes] breaks the streak.
     */
    fun calculatePracticeStreak(
        todayIso: String,
        minutesByDate: Map<String, Int>,
        goalMinutes: Int,
        practiceDays: Set<PracticeDay>
    ): Int {
        val effectiveGoal = goalMinutes.coerceAtLeast(1)
        val earliestMetIso = minutesByDate
            .filter { (_, mins) -> mins >= effectiveGoal }
            .keys
            .minOrNull() ?: return 0

        val todayCal = parseIsoDateToCalendar(todayIso) ?: return 0
        var streak = 0
        val cursor = todayCal.clone() as Calendar

        for (step in 0..3660) {
            val iso = formatCalendarToIso(cursor)
            val mins = minutesByDate[iso] ?: 0
            val metGoal = mins >= effectiveGoal

            if (metGoal) {
                streak++
            } else if (step > 0) {
                val day = PracticeDay.fromCalendarDayOfWeek(cursor.get(Calendar.DAY_OF_WEEK))
                if (day in practiceDays) {
                    break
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
     * Pure predicate deciding whether today's reminder notification should be shown right now.
     */
    fun shouldNotifyToday(
        reminderEnabled: Boolean,
        todayDay: PracticeDay,
        practiceDays: Set<PracticeDay>,
        todayMinutes: Int,
        dailyGoalMinutes: Int
    ): Boolean {
        if (!reminderEnabled) return false
        if (todayDay !in practiceDays) return false
        val goal = dailyGoalMinutes.coerceAtLeast(1)
        return todayMinutes < goal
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
            streakDays <= 0 -> "ابدأ سلسلتك اليوم"
            streakDays == 1 -> "يوم واحد متواصل"
            streakDays == 2 -> "يومان متتاليان"
            streakDays in 3..10 -> "$streakDays أيام متتالية"
            else -> "$streakDays يومًا متتاليًا"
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
            // Force validation of non-lenient date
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
