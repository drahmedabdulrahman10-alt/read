package com.example.domain.model

import com.squareup.moshi.JsonClass
import java.util.Calendar

object MasteryConfig {
    const val PASS_ACCURACY_THRESHOLD = 0.90f
    const val REQUIRED_QUESTIONS_ANSWERED = 2
    const val DAILY_GOAL_MINUTES = 10
    val DAILY_GOAL_CHOICES = listOf(5, 10, 15, 20, 30)
    const val DAILY_GOAL_ROUNDS_DEFAULT = 3
    val DAILY_GOAL_ROUNDS_CHOICES = listOf(2, 3, 4, 5)
    const val MINUTES_PER_ROUND_APPROX = 3.5f
    const val SENTENCES_PER_ROUND = 3
    const val DICTATION_TARGETS_PER_ROUND = 2
    const val MOVEMENT_BREAK_EVERY_ROUNDS = 2
    const val MOVEMENT_BREAK_SECONDS = 30
    const val DAILY_SOFT_CAP_MINUTES = 12
    const val DAILY_SOFT_CAP_SECONDS = DAILY_SOFT_CAP_MINUTES * 60
    const val MAX_FLAGGED_WORDS_PER_SENTENCE = 2
    const val DIAGNOSTIC_RECORDINGS_RETENTION_DAYS = 7
    const val DEFAULT_REMINDER_HOUR = 17
    const val DEFAULT_REMINDER_MINUTE = 0
    const val MAX_PRACTICE_IDLE_GAP_MS = 120_000L
    const val MAX_RE_READINGS = 3
    const val MIN_TEXT_SIZE_SP = 24f
    const val DEFAULT_TEXT_SIZE_SP = 26f
    const val MAX_TEXT_SIZE_SP = 36f
    var readingFuzzyMinLength: Int = 4
    var readingFuzzyMaxDistance: Int = 1
}

enum class PracticeDay(
    val calendarDayOfWeek: Int,
    val labelAr: String,
    val shortLabelAr: String
) {
    SATURDAY(Calendar.SATURDAY, "السبت", "سبت"),
    SUNDAY(Calendar.SUNDAY, "الأحد", "أحد"),
    MONDAY(Calendar.MONDAY, "الاثنين", "اثنين"),
    TUESDAY(Calendar.TUESDAY, "الثلاثاء", "ثلاثاء"),
    WEDNESDAY(Calendar.WEDNESDAY, "الأربعاء", "أربعاء"),
    THURSDAY(Calendar.THURSDAY, "الخميس", "خميس"),
    FRIDAY(Calendar.FRIDAY, "الجمعة", "جمعة");

    companion object {
        val ALL_DAYS: Set<PracticeDay> = entries.toSet()

        fun fromCalendarDayOfWeek(calendarDay: Int): PracticeDay {
            return entries.firstOrNull { it.calendarDayOfWeek == calendarDay } ?: SATURDAY
        }

        fun toCsv(days: Set<PracticeDay>): String {
            return entries.filter { it in days }.joinToString(",") { it.name }
        }

        fun fromCsvOrDefault(csv: String?): Set<PracticeDay> {
            if (csv == null) return ALL_DAYS
            if (csv.isBlank()) return emptySet()
            return csv.split(",")
                .mapNotNull { token ->
                    val trimmed = token.trim()
                    entries.firstOrNull { it.name == trimmed }
                }
                .toSet()
        }
    }
}

enum class PracticeSessionType {
    READING,
    DICTATION
}

@JsonClass(generateAdapter = true)
data class GeminiModelsConfig(
    val transcriptionModel: String = AUTO_FAST_FLASH,
    val coachModel: String = AUTO_FAST_FLASH,
    val visionModel: String = AUTO_FAST_FLASH,
    val imageModel: String = "gemini-nano-banana-2.1",
    val ttsModel: String = "gemini-3.8-flash-tts",
    val ttsVoice: String = "Vindemiatrix"
) {
    companion object {
        const val AUTO_FAST_FLASH = "auto"
        const val LEGACY_DEFAULT_TEXT_MODEL = "gemini-4-hydrogen"

        fun isAutoFastFlash(modelId: String?): Boolean {
            val clean = modelId?.trim()?.lowercase().orEmpty()
            return clean.isEmpty() || clean == AUTO_FAST_FLASH || clean == "auto-flash"
        }

        fun displayModelLabel(modelId: String): String {
            return if (isAutoFastFlash(modelId)) {
                "تلقائي (أسرع Flash)"
            } else {
                modelId.trim()
            }
        }
    }
}

enum class SpeechEngineMode(val labelAr: String) {
    DEVICE("الجهاز"),
    GEMINI("Gemini"),
    BOTH("الاثنان")
}

enum class ReadingListenerMode(val labelAr: String) {
    APP("التطبيق يستمع"),
    HUMAN("مستمع بجانبي")
}

enum class ReadingListenerDefaultPreference(val labelAr: String) {
    APP("التطبيق يستمع"),
    HUMAN("مستمع بجانبي"),
    ASK_EVERY_TIME("اسأل في كل مرة")
}

enum class DictationMode(val order: Int, val labelAr: String, val descriptionAr: String) {
    COPIED(0, "المنقول", "النص ظاهر أمامك لتنسخه بهدوء وتتعلّم رسم الكلمات."),
    OBSERVED(1, "المنظور", "اقرأ الجملة، ثم اضغط «جاهز» ليُخفى النص وتكتبها من الذاكرة."),
    AUDIO(2, "الاستماعي", "النص مخفي منذ البداية، استمع واكتب جملة بجملة."),
    TEST(3, "الاختباري", "إعادة سماع واحدة فقط دون تباطؤ، وتظهر النتيجة في النهاية.")
}

enum class DictationInputMethod(val labelAr: String) {
    STAGED("الإملاء المرحلي"),
    SCREEN("على الشاشة"),
    PAPER("على الورق")
}

@JsonClass(generateAdapter = true)
data class SentenceItem(
    val id: String,
    val text: String
)

@JsonClass(generateAdapter = true)
data class ComprehensionQuestion(
    val question: String,
    val options: List<String>,
    val correctIndex: Int
)

@JsonClass(generateAdapter = true)
data class DictationSentenceItem(
    val text: String,
    val reviewed: Boolean
)

@JsonClass(generateAdapter = true)
data class StoryText(
    val id: String,
    val level: Int,
    val title: String,
    val topic: String = "",
    val reviewed: Boolean,
    val language: String = "ar",
    val direction: String = "rtl",
    val sentences: List<SentenceItem>,
    val questions: List<ComprehensionQuestion>,
    val dictationSentences: List<DictationSentenceItem>
) {
    val fullText: String
        get() = sentences.joinToString(" ") { it.text }
}

enum class WordStatus {
    CORRECT,
    WRONG,
    SKIPPED,
    UNCERTAIN;

    val isFlaggedForPractice: Boolean
        get() = this == WRONG || this == SKIPPED

    val isAccepted: Boolean
        get() = this == CORRECT || this == UNCERTAIN
}

data class StoryRound(
    val storyId: String,
    val roundIndex: Int,
    val totalRounds: Int,
    val sentenceStartIndex: Int,
    val sentences: List<SentenceItem>
)

@JsonClass(generateAdapter = true)
data class WordResult(
    val position: Int,
    val expectedWord: String,
    val heardWord: String? = null,
    val status: WordStatus,
    val wasOverridden: Boolean = false
)

data class ReadingAlignmentResult(
    val wordResults: List<WordResult>,
    val extraWords: List<String>
)

data class ReadingMetrics(
    val correctCount: Int,
    val expectedCount: Int,
    val accuracy: Float,
    val wcpm: Float
)

enum class DictationCategory(val labelAr: String, val ruleAr: String) {
    TA_MARBUTA_HA(
        "التاء المربوطة والهاء",
        "التاء المربوطة (ة) تُنطق تاءً عند الوصل وهاءً عند الوقف، أمّا الهاء (ه) فتُنطق هاءً دائمًا."
    ),
    TA_MARBUTA_MAFTUHA(
        "التاء المربوطة والمفتوحة",
        "التاء المربوطة (ة) تصير هاءً عند الوقف مثل «مدرسة»، والمفتوحة (ت) تبقى تاءً مثل «ذهبتْ»."
    ),
    HAMZAT(
        "الهمزات",
        "انتبه لموضع الهمزة (أ إ ء ؤ ئ)؛ فحركتها وحركة الحرف قبلها تحدّدان شكل كتابتها."
    ),
    ALIF_MAQSURA_YA(
        "الألف المقصورة والياء",
        "الألف المقصورة (ى) تُنطق ألفًا ولا تُنقط مثل «مستشفى»، أمّا الياء (ي) فتُنقط مثل «في»."
    ),
    TANWEEN(
        "التنوين",
        "تنوين الفتح نون تُلفظ لا تُكتب، ويُزاد بعده ألف في أغلب الكلمات مثل «هدفًا» و«سؤالًا»."
    ),
    SHAMSIYYA_LAM(
        "ال الشمسية",
        "لام «ال» الشمسية تُكتب ولا تُنطق، ويتبعها حرف مشدّد مثل «الشَّمس» و«الشَّاشة»."
    ),
    MADD(
        "المدّ",
        "حروف المدّ (ا، و، ي) تطيل صوت الحرف قبلها؛ انتبه لكتابتها وعدم زيادتها أو نقصانها."
    ),
    WAW_AL_JAMAA(
        "واو الجماعة",
        "تُزاد ألف فارقة بعد واو الجماعة في الأفعال الماضية والمضارعة مثل «لَعِبُوا»."
    ),
    SIMILAR_SOUNDS(
        "حرف متقارب الصوت",
        "ميّز بالتفخيم والترقيق بين الحروف المتقاربة صوتًا مثل (س/ص، ت/ط، ذ/ز/ظ، د/ض، ق/ك)."
    ),
    MISSING_WORD(
        "كلمة ناقصة",
        "سقطت كلمة من الجملة أثناء الكتابة؛ راجع الجملة كلمة بكلمة للتأكد من اكتمالها."
    ),
    OTHER(
        "أخرى",
        "راجع حروف الكلمة وموضعها مقارنةً بالكلمة الصحيحة ثم أعد كتابتها."
    )
}

data class CharDiffPart(
    val text: String,
    val isHighlighted: Boolean
)

data class DictationResult(
    val position: Int,
    val expectedWord: String,
    val typedWord: String?,
    val isCorrect: Boolean,
    val category: DictationCategory?,
    val ruleAr: String?,
    val expectedHighlights: List<CharDiffPart>,
    val typedHighlights: List<CharDiffPart>,
    val wasOverridden: Boolean = false
)
