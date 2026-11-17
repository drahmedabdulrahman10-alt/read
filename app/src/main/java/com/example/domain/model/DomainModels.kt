package com.example.domain.model

import com.squareup.moshi.JsonClass

object MasteryConfig {
    const val PASS_ACCURACY_THRESHOLD = 0.90f
    const val REQUIRED_QUESTIONS_ANSWERED = 2
    const val DAILY_GOAL_MINUTES = 10
    const val MAX_RE_READINGS = 3
    const val MIN_TEXT_SIZE_SP = 24f
    const val DEFAULT_TEXT_SIZE_SP = 26f
    const val MAX_TEXT_SIZE_SP = 36f
    var readingFuzzyMinLength: Int = 4
    var readingFuzzyMaxDistance: Int = 1
}

@JsonClass(generateAdapter = true)
data class GeminiModelsConfig(
    val transcriptionModel: String = "gemini-4-hydrogen",
    val coachModel: String = "gemini-4-hydrogen",
    val visionModel: String = "gemini-4-hydrogen",
    val imageModel: String = "gemini-nano-banana-2.1",
    val ttsModel: String = "gemini-3.8-flash-tts",
    val ttsVoice: String = "Vindemiatrix"
)

enum class SpeechEngineMode(val labelAr: String) {
    DEVICE("الجهاز"),
    GEMINI("Gemini"),
    BOTH("الاثنان")
}

enum class DictationMode(val order: Int, val labelAr: String, val descriptionAr: String) {
    COPIED(0, "المنقول", "النص ظاهر أمامك لتنسخه بهدوء وتتعلّم رسم الكلمات."),
    OBSERVED(1, "المنظور", "اقرأ الجملة، ثم اضغط «جاهز» ليُخفى النص وتكتبها من الذاكرة."),
    AUDIO(2, "الاستماعي", "النص مخفي منذ البداية، استمع واكتب جملة بجملة."),
    TEST(3, "الاختباري", "إعادة سماع واحدة فقط دون تباطؤ، وتظهر النتيجة في النهاية.")
}

enum class DictationInputMethod(val labelAr: String) {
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
    SKIPPED
}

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
