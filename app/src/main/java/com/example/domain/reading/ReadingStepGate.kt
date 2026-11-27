package com.example.domain.reading

const val LOCKED_STEP_HINT_AR = "كمّل الخطوة الحالية الأول 🙂"
const val PARENT_SKIP_DIALOG_TITLE_AR = "تخطّي بإذن ولي الأمر"
const val NO_PIN_CONFIGURED_MESSAGE_AR = "اضبط الرقم السري من منطقة ولي الأمر أولًا"
const val WRONG_PIN_CALM_MESSAGE_AR = "الرقم السري غير مطابق، جرّب مرة أخرى بهدوء."
const val PIN_MAX_FAILED_ATTEMPTS = 5
const val PIN_LOCKOUT_DURATION_MS = 30_000L

fun canChildSelectStep(targetStepIndex: Int, maxReachedStepIndex: Int): Boolean {
    return targetStepIndex <= maxReachedStepIndex
}

fun areAllRoundSentencesAttempted(
    roundSentenceIds: List<String>,
    attemptedSentenceIds: Set<String>
): Boolean {
    return roundSentenceIds.isNotEmpty() && roundSentenceIds.all { it in attemptedSentenceIds }
}

fun findNextUnattemptedSentenceIndex(
    roundSentenceIds: List<String>,
    attemptedSentenceIds: Set<String>,
    currentSentenceIdx: Int
): Int? {
    if (roundSentenceIds.isEmpty()) return null
    val safeCur = currentSentenceIdx.coerceIn(0, roundSentenceIds.lastIndex)
    val afterCurrent = ((safeCur + 1) until roundSentenceIds.size)
        .firstOrNull { idx -> roundSentenceIds[idx] !in attemptedSentenceIds }
    if (afterCurrent != null) return afterCurrent
    return (0..safeCur)
        .firstOrNull { idx -> roundSentenceIds[idx] !in attemptedSentenceIds }
}

fun isRoundCompletable(
    roundSentenceIds: List<String>,
    attemptedSentenceIds: Set<String>,
    hasDictationTargets: Boolean,
    isDictationFinished: Boolean,
    parentSkipped: Boolean
): Boolean {
    if (parentSkipped) return true
    val allSentencesAttempted = areAllRoundSentencesAttempted(roundSentenceIds, attemptedSentenceIds)
    val dictationComplete = !hasDictationTargets || isDictationFinished
    return allSentencesAttempted && dictationComplete
}

fun formatPinLockoutMessageAr(remainingSeconds: Int): String =
    "تم إيقاف المحاولة مؤقتًا — انتظر ${remainingSeconds.coerceAtLeast(1)} ثانية ثم جرّب بهدوء."

data class PinAttemptOutcome(
    val failedAttempts: Int,
    val isLockedOut: Boolean,
    val remainingSeconds: Int
)

class PinLockoutTracker(
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val maxFailedAttempts: Int = PIN_MAX_FAILED_ATTEMPTS,
    private val lockoutDurationMs: Long = PIN_LOCKOUT_DURATION_MS
) {
    var failedAttempts: Int = 0
        private set
    private var lockedUntilMs: Long = 0L

    fun isLockedOut(): Boolean {
        val now = clockMs()
        resetIfExpired(now)
        return now < lockedUntilMs
    }

    fun remainingLockoutSeconds(): Int {
        val now = clockMs()
        resetIfExpired(now)
        if (now >= lockedUntilMs) return 0
        return ((lockedUntilMs - now + 999L) / 1_000L).toInt()
    }

    fun recordWrongAttempt(): PinAttemptOutcome {
        val now = clockMs()
        resetIfExpired(now)
        if (now < lockedUntilMs) {
            return PinAttemptOutcome(
                failedAttempts = failedAttempts,
                isLockedOut = true,
                remainingSeconds = ((lockedUntilMs - now + 999L) / 1_000L).toInt()
            )
        }
        failedAttempts += 1
        if (failedAttempts >= maxFailedAttempts) {
            lockedUntilMs = now + lockoutDurationMs
            return PinAttemptOutcome(
                failedAttempts = failedAttempts,
                isLockedOut = true,
                remainingSeconds = ((lockoutDurationMs + 999L) / 1_000L).toInt()
            )
        }
        return PinAttemptOutcome(
            failedAttempts = failedAttempts,
            isLockedOut = false,
            remainingSeconds = 0
        )
    }

    fun recordSuccess() {
        failedAttempts = 0
        lockedUntilMs = 0L
    }

    private fun resetIfExpired(nowMs: Long) {
        if (lockedUntilMs > 0L && nowMs >= lockedUntilMs) {
            failedAttempts = 0
            lockedUntilMs = 0L
        }
    }
}
