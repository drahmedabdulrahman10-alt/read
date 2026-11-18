package com.example.domain.practice

import com.example.data.local.db.DailyPracticeEntity
import com.example.domain.model.PracticeDay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class PracticeGoalLogicTest {

    @Test
    fun `PracticeDay order starts on Saturday through Friday and defaults to all 7 days`() {
        val order = PracticeDay.entries
        assertEquals(
            listOf(
                PracticeDay.SATURDAY,
                PracticeDay.SUNDAY,
                PracticeDay.MONDAY,
                PracticeDay.TUESDAY,
                PracticeDay.WEDNESDAY,
                PracticeDay.THURSDAY,
                PracticeDay.FRIDAY
            ),
            order
        )
        assertEquals("السبت", PracticeDay.SATURDAY.labelAr)
        assertEquals("الجمعة", PracticeDay.FRIDAY.labelAr)
        assertEquals(PracticeDay.ALL_DAYS, PracticeDay.fromCsvOrDefault(null))
        assertEquals(emptySet<PracticeDay>(), PracticeDay.fromCsvOrDefault(""))

        val subset = setOf(PracticeDay.SATURDAY, PracticeDay.MONDAY, PracticeDay.WEDNESDAY)
        val csv = PracticeDay.toCsv(subset)
        assertEquals(subset, PracticeDay.fromCsvOrDefault(csv))
    }

    @Test
    fun `streak calculation counts consecutive practice days and skips non-practice days without breaking`() {
        // 2026-11-18 is Wednesday.
        // Preceding days:
        // Tue 2026-11-17, Mon 2026-11-16, Sun 2026-11-15, Sat 2026-11-14,
        // Fri 2026-11-13 (OFF), Thu 2026-11-12 (OFF), Wed 2026-11-11.
        val practiceDays = setOf(
            PracticeDay.SATURDAY,
            PracticeDay.SUNDAY,
            PracticeDay.MONDAY,
            PracticeDay.TUESDAY,
            PracticeDay.WEDNESDAY
        )
        val minutesByDate = mapOf(
            "2026-11-11" to 10, // Wed (met)
            "2026-11-12" to 0,  // Thu (non-practice day -> must NOT break streak)
            "2026-11-13" to 3,  // Fri (non-practice day -> must NOT break streak)
            "2026-11-14" to 12, // Sat (met)
            "2026-11-15" to 10, // Sun (met)
            "2026-11-16" to 15, // Mon (met)
            "2026-11-17" to 10, // Tue (met)
            "2026-11-18" to 4   // Wed = today (not met yet -> must NOT break yesterday's streak)
        )

        val streakBeforeTodayDone = PracticeGoalLogic.calculatePracticeStreak(
            todayIso = "2026-11-18",
            minutesByDate = minutesByDate,
            goalMinutes = 10,
            practiceDays = practiceDays
        )
        assertEquals(5, streakBeforeTodayDone)

        // Once today's goal is met, streak immediately increments to 6
        val streakAfterTodayDone = PracticeGoalLogic.calculatePracticeStreak(
            todayIso = "2026-11-18",
            minutesByDate = minutesByDate + ("2026-11-18" to 10),
            goalMinutes = 10,
            practiceDays = practiceDays
        )
        assertEquals(6, streakAfterTodayDone)
    }

    @Test
    fun `streak calculation breaks when a past scheduled practice day missed the goal`() {
        val minutesByDate = mapOf(
            "2026-11-15" to 12,
            "2026-11-16" to 11,
            "2026-11-17" to 6,  // Missed 10-min goal on a scheduled practice day
            "2026-11-18" to 10  // Met today
        )

        val streak = PracticeGoalLogic.calculatePracticeStreak(
            todayIso = "2026-11-18",
            minutesByDate = minutesByDate,
            goalMinutes = 10,
            practiceDays = PracticeDay.ALL_DAYS
        )
        assertEquals(1, streak)

        // And if today also hasn't met the goal yet, streak is 0
        val streakTodayZero = PracticeGoalLogic.calculatePracticeStreak(
            todayIso = "2026-11-18",
            minutesByDate = minutesByDate + ("2026-11-18" to 2),
            goalMinutes = 10,
            practiceDays = PracticeDay.ALL_DAYS
        )
        assertEquals(0, streakTodayZero)
    }

    @Test
    fun `streak calculation preserves streak when today itself is a non-practice day with zero minutes`() {
        // 2026-11-20 is Friday (non-practice day)
        val practiceDays = PracticeDay.ALL_DAYS - PracticeDay.FRIDAY
        val minutesByDate = mapOf(
            "2026-11-18" to 10, // Wed
            "2026-11-19" to 12, // Thu
            "2026-11-20" to 0   // Fri (today, rest day)
        )

        val streak = PracticeGoalLogic.calculatePracticeStreak(
            todayIso = "2026-11-20",
            minutesByDate = minutesByDate,
            goalMinutes = 10,
            practiceDays = practiceDays
        )
        assertEquals(2, streak)
    }

    @Test
    fun `shouldNotifyToday checks reminderEnabled selected practice day and whether goal is met`() {
        val selectedDays = setOf(PracticeDay.SATURDAY, PracticeDay.MONDAY, PracticeDay.WEDNESDAY)

        // Chosen day + goal NOT met + enabled -> notify!
        assertTrue(
            PracticeGoalLogic.shouldNotifyToday(
                reminderEnabled = true,
                todayDay = PracticeDay.WEDNESDAY,
                practiceDays = selectedDays,
                todayMinutes = 4,
                dailyGoalMinutes = 10
            )
        )

        // Chosen day + goal ALREADY met -> do NOT notify!
        assertFalse(
            PracticeGoalLogic.shouldNotifyToday(
                reminderEnabled = true,
                todayDay = PracticeDay.WEDNESDAY,
                practiceDays = selectedDays,
                todayMinutes = 10,
                dailyGoalMinutes = 10
            )
        )
        assertFalse(
            PracticeGoalLogic.shouldNotifyToday(
                reminderEnabled = true,
                todayDay = PracticeDay.WEDNESDAY,
                practiceDays = selectedDays,
                todayMinutes = 14,
                dailyGoalMinutes = 10
            )
        )

        // Non-selected day + goal not met -> do NOT notify!
        assertFalse(
            PracticeGoalLogic.shouldNotifyToday(
                reminderEnabled = true,
                todayDay = PracticeDay.THURSDAY,
                practiceDays = selectedDays,
                todayMinutes = 0,
                dailyGoalMinutes = 10
            )
        )

        // Reminder disabled -> do NOT notify!
        assertFalse(
            PracticeGoalLogic.shouldNotifyToday(
                reminderEnabled = false,
                todayDay = PracticeDay.WEDNESDAY,
                practiceDays = selectedDays,
                todayMinutes = 0,
                dailyGoalMinutes = 10
            )
        )
    }

    @Test
    fun `formatRemainingMinutesNotificationText builds clear Arabic message`() {
        assertEquals(
            "حان وقت القراءة! بقي لك 10 دقائق اليوم",
            PracticeGoalLogic.formatRemainingMinutesNotificationText(todayMinutes = 0, dailyGoalMinutes = 10)
        )
        assertEquals(
            "حان وقت القراءة! بقي لك 6 دقائق اليوم",
            PracticeGoalLogic.formatRemainingMinutesNotificationText(todayMinutes = 4, dailyGoalMinutes = 10)
        )
        assertEquals(
            "حان وقت القراءة! بقي لك 15 دقيقة اليوم",
            PracticeGoalLogic.formatRemainingMinutesNotificationText(todayMinutes = 5, dailyGoalMinutes = 20)
        )
        assertEquals(
            "حان وقت القراءة! بقي لك دقيقة واحدة اليوم",
            PracticeGoalLogic.formatRemainingMinutesNotificationText(todayMinutes = 9, dailyGoalMinutes = 10)
        )
    }

    @Test
    fun `computeNextReminderTriggerMillis picks today if before time else next chosen practice day`() {
        val tz = TimeZone.getTimeZone("UTC")
        // 2026-11-18 is Wednesday, 15:30 UTC
        val nowCal = Calendar.getInstance(tz).apply {
            clear()
            set(2026, Calendar.NOVEMBER, 18, 15, 30, 0)
        }

        // Same day at 17:00 when Wednesday is selected
        val sameDayTrigger = PracticeGoalLogic.computeNextReminderTriggerMillis(
            nowMillis = nowCal.timeInMillis,
            reminderHour = 17,
            reminderMinute = 0,
            practiceDays = setOf(PracticeDay.WEDNESDAY, PracticeDay.SATURDAY),
            timeZone = tz
        )
        assertNotNull(sameDayTrigger)
        val triggerCal1 = Calendar.getInstance(tz).apply { timeInMillis = sameDayTrigger!! }
        assertEquals(18, triggerCal1.get(Calendar.DAY_OF_MONTH))
        assertEquals(17, triggerCal1.get(Calendar.HOUR_OF_DAY))
        assertEquals(0, triggerCal1.get(Calendar.MINUTE))

        // After 17:00 on Wednesday (e.g. 18:00) -> jumps to Saturday Nov 21 at 17:00
        val afterTimeCal = Calendar.getInstance(tz).apply {
            clear()
            set(2026, Calendar.NOVEMBER, 18, 18, 0, 0)
        }
        val nextDayTrigger = PracticeGoalLogic.computeNextReminderTriggerMillis(
            nowMillis = afterTimeCal.timeInMillis,
            reminderHour = 17,
            reminderMinute = 0,
            practiceDays = setOf(PracticeDay.WEDNESDAY, PracticeDay.SATURDAY),
            timeZone = tz
        )
        assertNotNull(nextDayTrigger)
        val triggerCal2 = Calendar.getInstance(tz).apply { timeInMillis = nextDayTrigger!! }
        assertEquals(21, triggerCal2.get(Calendar.DAY_OF_MONTH))
        assertEquals(Calendar.SATURDAY, triggerCal2.get(Calendar.DAY_OF_WEEK))
        assertEquals(17, triggerCal2.get(Calendar.HOUR_OF_DAY))

        // Empty days -> null
        assertNull(
            PracticeGoalLogic.computeNextReminderTriggerMillis(
                nowMillis = nowCal.timeInMillis,
                reminderHour = 17,
                reminderMinute = 0,
                practiceDays = emptySet(),
                timeZone = tz
            )
        )
    }

    @Test
    fun `PracticeSessionAccumulator counts foreground time pauses in background and caps idle gaps over 2 minutes`() {
        val acc = PracticeSessionAccumulator(maxIdleGapMs = 120_000L)
        var totalSeconds = 0

        // Start foreground session at t = 0
        acc.onResume(0L)
        // Active touch at 45s -> 45s credited
        totalSeconds += acc.onUserActivity(45_000L)
        assertEquals(45, totalSeconds)

        // Idle in foreground for 5 minutes (300s, up to t = 345s) -> capped at 2 minutes (120s)!
        totalSeconds += acc.onTick(105_000L) // +60s
        totalSeconds += acc.onTick(200_000L) // +60s (hits 120s cap)
        totalSeconds += acc.onTick(345_000L) // +0s (still idle beyond 2 min cap)
        assertEquals(165, totalSeconds)

        // User taps again at t = 345s and reads for 20.6s, then app goes to background at t = 365.6s
        totalSeconds += acc.onUserActivity(345_000L)
        totalSeconds += acc.onPause(365_600L)
        assertEquals(185, totalSeconds) // 165 + 20 = 185s (0.6s retained in sub-second buffer)

        // App stays in background for 10 minutes (up to t = 965.6s) -> 0s counted!
        totalSeconds += acc.onTick(600_000L)
        assertEquals(185, totalSeconds)

        // App resumes at t = 1_000_000ms for 14.5s -> 0.6s + 14.5s = 15.1s -> +15s = 200s!
        acc.onResume(1_000_000L)
        totalSeconds += acc.onPause(1_014_500L)
        assertEquals(200, totalSeconds)
    }

    @Test
    fun `minutes aggregation combines reading dictation and migrated v1 seconds into whole minutes`() {
        val rows = listOf(
            // Migrated v1 row where reading/dictation breakdown was 0
            DailyPracticeEntity(
                dateIso = "2026-11-16",
                secondsPractised = 615,
                readingSeconds = 0,
                dictationSeconds = 0
            ),
            // v2 row with reading + dictation active seconds
            DailyPracticeEntity(
                dateIso = "2026-11-17",
                secondsPractised = 590,
                readingSeconds = 350,
                dictationSeconds = 240
            ),
            DailyPracticeEntity(
                dateIso = "2026-11-18",
                secondsPractised = 900,
                readingSeconds = 540,
                dictationSeconds = 360
            )
        )

        val aggregated = PracticeGoalLogic.aggregateDailyMinutes(rows)
        assertEquals(10, aggregated["2026-11-16"]) // 615s -> 10m
        assertEquals(9, aggregated["2026-11-17"])  // 590s -> 9m
        assertEquals(15, aggregated["2026-11-18"]) // 900s -> 15m
    }
}
