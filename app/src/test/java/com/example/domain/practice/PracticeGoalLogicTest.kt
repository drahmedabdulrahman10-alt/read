package com.example.domain.practice

import com.example.data.local.db.DailyPracticeEntity
import com.example.domain.model.DictationSentenceItem
import com.example.domain.model.PracticeDay
import com.example.domain.model.SentenceItem
import com.example.domain.model.StoryText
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
    fun `P0-3 story splitting divides 6 sentences into 2 reading rounds of 3 sentences each`() {
        fun makeStory(sentenceCount: Int) = StoryText(
            id = "story_$sentenceCount",
            level = 1,
            title = "قصة",
            reviewed = true,
            sentences = (1..sentenceCount).map { SentenceItem("s$it", "جملة رقم $it.") },
            questions = emptyList(),
            dictationSentences = listOf(DictationSentenceItem("ذَهَبَتْ فَاطِمَةُ إِلَى المَدْرَسَةِ.", true))
        )

        val rounds6 = PracticeGoalLogic.splitStoryIntoRounds(makeStory(6))
        assertEquals(2, rounds6.size)
        assertEquals(3, rounds6[0].sentences.size)
        assertEquals(0, rounds6[0].sentenceStartIndex)
        assertEquals(3, rounds6[1].sentences.size)
        assertEquals(3, rounds6[1].sentenceStartIndex)

        val rounds5 = PracticeGoalLogic.splitStoryIntoRounds(makeStory(5))
        assertEquals(2, rounds5.size)
        assertEquals(3, rounds5[0].sentences.size)
        assertEquals(2, rounds5[1].sentences.size)

        val rounds7 = PracticeGoalLogic.splitStoryIntoRounds(makeStory(7))
        assertEquals(3, rounds7.size)
        assertEquals(listOf(3, 3, 1), rounds7.map { it.sentences.size })
    }

    @Test
    fun `P0-3 legacy minutes goal migrates to nearest rounds value in 2 to 5`() {
        assertEquals(2, PracticeGoalLogic.migrateMinutesGoalToRounds(5))
        assertEquals(3, PracticeGoalLogic.migrateMinutesGoalToRounds(10))
        assertEquals(4, PracticeGoalLogic.migrateMinutesGoalToRounds(15))
        assertEquals(5, PracticeGoalLogic.migrateMinutesGoalToRounds(20))
        assertEquals(5, PracticeGoalLogic.migrateMinutesGoalToRounds(30))

        assertEquals(7, PracticeGoalLogic.approxMinutesForRounds(2))
        assertEquals(11, PracticeGoalLogic.approxMinutesForRounds(3))
        assertEquals(14, PracticeGoalLogic.approxMinutesForRounds(4))
        assertEquals(18, PracticeGoalLogic.approxMinutesForRounds(5))
    }

    @Test
    fun `P0-3 movement break triggers every 2 rounds and soft cap triggers at 12 min or goal plus 1`() {
        assertFalse(PracticeGoalLogic.shouldShowMovementBreak(0))
        assertFalse(PracticeGoalLogic.shouldShowMovementBreak(1))
        assertTrue(PracticeGoalLogic.shouldShowMovementBreak(2))
        assertFalse(PracticeGoalLogic.shouldShowMovementBreak(3))
        assertTrue(PracticeGoalLogic.shouldShowMovementBreak(4))

        assertFalse(PracticeGoalLogic.shouldShowDailySoftCap(todayRounds = 3, dailyGoalRounds = 3, todaySeconds = 600))
        assertTrue(PracticeGoalLogic.shouldShowDailySoftCap(todayRounds = 4, dailyGoalRounds = 3, todaySeconds = 600))
        assertTrue(PracticeGoalLogic.shouldShowDailySoftCap(todayRounds = 2, dailyGoalRounds = 3, todaySeconds = 720))
    }

    @Test
    fun `P0-3 forgiving streak skips rest days and forgives one missed practice day per week`() {
        // 2026-11-18 is Wednesday.
        // Week starting Sat 2026-11-14: Sat 14, Sun 15, Mon 16, Tue 17, Wed 18.
        // Previous week starting Sat 2026-11-07: Wed 11, Thu 12 (OFF), Fri 13 (OFF).
        val practiceDays = setOf(
            PracticeDay.SATURDAY,
            PracticeDay.SUNDAY,
            PracticeDay.MONDAY,
            PracticeDay.TUESDAY,
            PracticeDay.WEDNESDAY
        )
        val roundsByDate = mapOf(
            "2026-11-11" to 3, // Wed (met)
            "2026-11-12" to 0, // Thu (rest day -> does NOT break)
            "2026-11-13" to 1, // Fri (rest day -> does NOT break)
            "2026-11-14" to 3, // Sat (met)
            "2026-11-15" to 0, // Sun (1st missed practice day this week -> FORGIVEN!)
            "2026-11-16" to 4, // Mon (met)
            "2026-11-17" to 3, // Tue (met)
            "2026-11-18" to 1  // Wed = today (not met yet -> does NOT break)
        )

        val streakBeforeToday = PracticeGoalLogic.calculateForgivingPracticeStreak(
            todayIso = "2026-11-18",
            valueByDate = roundsByDate,
            goalValue = 3,
            practiceDays = practiceDays
        )
        assertEquals(4, streakBeforeToday) // Nov 11, 14, 16, 17

        // Once today meets 3 rounds, streak increments to 5
        val streakAfterToday = PracticeGoalLogic.calculateForgivingPracticeStreak(
            todayIso = "2026-11-18",
            valueByDate = roundsByDate + ("2026-11-18" to 3),
            goalValue = 3,
            practiceDays = practiceDays
        )
        assertEquals(5, streakAfterToday)
    }

    @Test
    fun `P0-3 forgiving streak breaks on second missed practice day in the same week`() {
        // Week starting Sat 2026-11-14: Sat 14 (met), Sun 15 (met), Mon 16 (MISS #1), Tue 17 (MISS #2 -> breaks!), Wed 18 (today met)
        val roundsByDate = mapOf(
            "2026-11-14" to 3,
            "2026-11-15" to 3,
            "2026-11-16" to 0,
            "2026-11-17" to 1,
            "2026-11-18" to 3
        )

        val streak = PracticeGoalLogic.calculateForgivingPracticeStreak(
            todayIso = "2026-11-18",
            valueByDate = roundsByDate,
            goalValue = 3,
            practiceDays = PracticeDay.ALL_DAYS
        )
        assertEquals(1, streak)

        // If today also hasn't met goal yet, streak is 0
        val streakZero = PracticeGoalLogic.calculateForgivingPracticeStreak(
            todayIso = "2026-11-18",
            valueByDate = roundsByDate + ("2026-11-18" to 0),
            goalValue = 3,
            practiceDays = PracticeDay.ALL_DAYS
        )
        assertEquals(0, streakZero)
    }

    @Test
    fun `P0-3 forgiving streak allows one miss in week 1 and one miss in week 2 without breaking`() {
        // Week 1 (Sat Nov 7 .. Fri Nov 13): miss Tue Nov 10 (1 miss -> forgiven)
        // Week 2 (Sat Nov 14 .. Fri Nov 20): miss Mon Nov 16 (1 miss -> forgiven)
        val roundsByDate = mapOf(
            "2026-11-09" to 3, // Mon W1
            "2026-11-10" to 0, // Tue W1 (forgiven)
            "2026-11-11" to 3, // Wed W1
            "2026-11-12" to 3, // Thu W1
            "2026-11-13" to 3, // Fri W1
            "2026-11-14" to 3, // Sat W2
            "2026-11-15" to 3, // Sun W2
            "2026-11-16" to 0, // Mon W2 (forgiven)
            "2026-11-17" to 3, // Tue W2
            "2026-11-18" to 3  // Wed W2 (today)
        )

        val streak = PracticeGoalLogic.calculateForgivingPracticeStreak(
            todayIso = "2026-11-18",
            valueByDate = roundsByDate,
            goalValue = 3,
            practiceDays = PracticeDay.ALL_DAYS
        )
        assertEquals(8, streak)
        assertTrue(PracticeGoalLogic.formatStreakLabelAr(8).contains("سلسلة مرنة"))
    }

    @Test
    fun `shouldNotifyToday checks reminderEnabled selected practice day and rounds goal`() {
        val selectedDays = setOf(PracticeDay.SATURDAY, PracticeDay.MONDAY, PracticeDay.WEDNESDAY)

        assertTrue(
            PracticeGoalLogic.shouldNotifyToday(
                reminderEnabled = true,
                todayDay = PracticeDay.WEDNESDAY,
                practiceDays = selectedDays,
                todayRounds = 1,
                dailyGoalRounds = 3
            )
        )

        assertFalse(
            PracticeGoalLogic.shouldNotifyToday(
                reminderEnabled = true,
                todayDay = PracticeDay.WEDNESDAY,
                practiceDays = selectedDays,
                todayRounds = 3,
                dailyGoalRounds = 3
            )
        )

        assertFalse(
            PracticeGoalLogic.shouldNotifyToday(
                reminderEnabled = true,
                todayDay = PracticeDay.THURSDAY,
                practiceDays = selectedDays,
                todayRounds = 0,
                dailyGoalRounds = 3
            )
        )

        assertFalse(
            PracticeGoalLogic.shouldNotifyToday(
                reminderEnabled = false,
                todayDay = PracticeDay.WEDNESDAY,
                practiceDays = selectedDays,
                todayRounds = 0,
                dailyGoalRounds = 3
            )
        )
    }

    @Test
    fun `formatRemainingRoundsNotificationText builds clear Arabic rounds message`() {
        assertEquals(
            "حان وقت القراءة! بقيت لك 3 جولات اليوم",
            PracticeGoalLogic.formatRemainingRoundsNotificationText(todayRounds = 0, dailyGoalRounds = 3)
        )
        assertEquals(
            "حان وقت القراءة! بقيت لك جولتان اليوم",
            PracticeGoalLogic.formatRemainingRoundsNotificationText(todayRounds = 1, dailyGoalRounds = 3)
        )
        assertEquals(
            "حان وقت القراءة! بقيت لك جولة واحدة اليوم",
            PracticeGoalLogic.formatRemainingRoundsNotificationText(todayRounds = 2, dailyGoalRounds = 3)
        )
    }

    @Test
    fun `computeNextReminderTriggerMillis picks today if before time else next chosen practice day`() {
        val tz = TimeZone.getTimeZone("UTC")
        val nowCal = Calendar.getInstance(tz).apply {
            clear()
            set(2026, Calendar.NOVEMBER, 18, 15, 30, 0)
        }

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

        acc.onResume(0L)
        totalSeconds += acc.onUserActivity(45_000L)
        assertEquals(45, totalSeconds)

        totalSeconds += acc.onTick(105_000L)
        totalSeconds += acc.onTick(200_000L)
        totalSeconds += acc.onTick(345_000L)
        assertEquals(165, totalSeconds)

        totalSeconds += acc.onUserActivity(345_000L)
        totalSeconds += acc.onPause(365_600L)
        assertEquals(185, totalSeconds)

        totalSeconds += acc.onTick(600_000L)
        assertEquals(185, totalSeconds)

        acc.onResume(1_000_000L)
        totalSeconds += acc.onPause(1_014_500L)
        assertEquals(200, totalSeconds)
    }

    @Test
    fun `rounds aggregation preserves legacy rows and tracks explicit rounds`() {
        val rows = listOf(
            DailyPracticeEntity(
                dateIso = "2026-11-16",
                secondsPractised = 630,
                readingSeconds = 0,
                dictationSeconds = 0,
                roundsCompleted = 0
            ),
            DailyPracticeEntity(
                dateIso = "2026-11-17",
                secondsPractised = 590,
                readingSeconds = 350,
                dictationSeconds = 240,
                roundsCompleted = 2
            ),
            DailyPracticeEntity(
                dateIso = "2026-11-18",
                secondsPractised = 900,
                readingSeconds = 540,
                dictationSeconds = 360,
                roundsCompleted = 4
            )
        )

        val rounds = PracticeGoalLogic.aggregateDailyRounds(rows)
        assertEquals(3, rounds["2026-11-16"]) // Legacy 630s / 210s -> 3 rounds
        assertEquals(2, rounds["2026-11-17"])
        assertEquals(4, rounds["2026-11-18"])
    }

    @Test
    fun `time in an unfinished round today does not count as rounds`() {
        // Found on the tablet: ~11 minutes inside one unfinished lesson showed "3 من 3 جولات".
        val today = DailyPracticeEntity(
            dateIso = "2026-12-04",
            secondsPractised = 660,
            readingSeconds = 400,
            dictationSeconds = 260,
            roundsCompleted = 0
        )
        assertEquals(0, PracticeGoalLogic.effectiveRoundsForEntity(today))
        assertEquals(0, PracticeGoalLogic.aggregateDailyRounds(listOf(today))["2026-12-04"])
        assertEquals(2, PracticeGoalLogic.effectiveRoundsForEntity(today.copy(roundsCompleted = 2)))
    }

    @Test
    fun `total rounds bank sums roundsCompleted only grows and is never negative`() {
        assertEquals(0, PracticeGoalLogic.calculateTotalRoundsBank(emptyList()))
        assertEquals("رصيد الجولات: 0", PracticeGoalLogic.formatRoundsBankLabelAr(0))
        assertEquals("رصيد الجولات: 0", PracticeGoalLogic.formatRoundsBankLabelAr(-5))

        val day1 = listOf(
            DailyPracticeEntity(dateIso = "2026-11-20", secondsPractised = 240, roundsCompleted = 2),
            // Warm-up seconds only (0 rounds) must NOT inflate rounds bank
            DailyPracticeEntity(dateIso = "2026-11-21", secondsPractised = 300, roundsCompleted = 0)
        )
        assertEquals(2, PracticeGoalLogic.calculateTotalRoundsBank(day1))

        // Missed days in between do not decrease the bank; new rounds only grow it
        val afterMorePractice = day1 + listOf(
            DailyPracticeEntity(dateIso = "2026-11-28", secondsPractised = 420, roundsCompleted = 3)
        )
        assertEquals(5, PracticeGoalLogic.calculateTotalRoundsBank(afterMorePractice))
        assertEquals("رصيد الجولات: 5", PracticeGoalLogic.formatRoundsBankLabelAr(5))

        // Corrupted negative values are clamped to 0 (never negative)
        val withNegative = listOf(
            DailyPracticeEntity(dateIso = "2026-11-29", roundsCompleted = -4)
        )
        assertEquals(0, PracticeGoalLogic.calculateTotalRoundsBank(withNegative))
    }

    @Test
    fun `weekly X of Y respects Saturday to Friday boundaries ignores 0-round days and is never negative`() {
        // Saturday 2026-11-28 .. Friday 2026-12-04 is one Saturday-start week.
        // Friday 2026-11-27 belongs to the PREVIOUS week; Saturday 2026-12-05 belongs to the NEXT week.
        val parentDays = setOf(
            PracticeDay.SATURDAY,
            PracticeDay.MONDAY,
            PracticeDay.WEDNESDAY,
            PracticeDay.THURSDAY
        ) // Y = 4

        val roundsByDate = mapOf(
            "2026-11-27" to 3, // Previous Friday -> outside this week
            "2026-11-28" to 2, // Saturday -> counted (1)
            "2026-11-29" to 0, // Sunday with 0 rounds -> NOT counted
            "2026-11-30" to 1, // Monday -> counted (2)
            "2026-12-01" to 1, // Tuesday (unscheduled day, flexible!) -> counted (3)
            "2026-12-04" to 0, // Friday with 0 rounds -> NOT counted
            "2026-12-05" to 4  // Next Saturday -> outside this week
        )

        // Evaluated on Saturday 2026-11-28 (still same Sat..Fri week 2026-11-28..2026-12-04)
        val onSaturday = PracticeGoalLogic.calculateWeeklyPracticeProgress(
            todayIso = "2026-11-28",
            roundsByDate = roundsByDate,
            practiceDays = parentDays
        )
        assertEquals(3, onSaturday.practicedDays)
        assertEquals(4, onSaturday.targetDays)
        assertEquals(
            "3 من 4 أيام الأسبوع ده",
            PracticeGoalLogic.formatWeeklyPracticeLabelAr(onSaturday.practicedDays, onSaturday.targetDays)
        )

        // Evaluated on Friday 2026-11-27 (previous week 2026-11-21..2026-11-27 -> only Nov 27 had rounds)
        val prevFriday = PracticeGoalLogic.calculateWeeklyPracticeProgress(
            todayIso = "2026-11-27",
            roundsByDate = roundsByDate,
            practiceDays = parentDays
        )
        assertEquals(1, prevFriday.practicedDays)
        assertEquals(4, prevFriday.targetDays)

        // Never negative on empty settings, negative map entries, or invalid ISO date
        val negativeAndEmpty = PracticeGoalLogic.calculateWeeklyPracticeProgress(
            todayIso = "2026-12-02",
            roundsByDate = mapOf("2026-12-02" to -3),
            practiceDays = emptySet()
        )
        assertEquals(0, negativeAndEmpty.practicedDays)
        assertEquals(0, negativeAndEmpty.targetDays)

        val invalidDate = PracticeGoalLogic.calculateWeeklyPracticeProgress(
            todayIso = "invalid",
            roundsByDate = roundsByDate,
            practiceDays = parentDays
        )
        assertEquals(0, invalidDate.practicedDays)
        assertEquals(4, invalidDate.targetDays)
        assertEquals("0 من 0 أيام الأسبوع ده", PracticeGoalLogic.formatWeeklyPracticeLabelAr(-2, -1))
    }
}
