package com.example.domain.practice

import com.example.data.local.db.DictationMistakeEntity
import com.example.data.local.db.ReadingAttemptLogEntity
import com.example.domain.model.DictationCategory
import com.example.domain.model.WordResult
import com.example.domain.model.WordStatus
import com.example.domain.reading.ArabicTextUtils

data class ErrorPatternItem(
    val patternTitleAr: String,
    val count: Int,
    val guidanceAr: String
)

/**
 * Aggregates plain-Arabic error patterns from recent reading attempts and dictation mistakes
 * for the parent overview ("تقرير أنماط الأخطاء") without exposing raw learner audio.
 */
object ErrorPatternReportBuilder {

    private val HAMZA_CHARS = setOf('أ', 'إ', 'آ', 'ء', 'ؤ', 'ئ')
    private val LONG_VOWEL_CHARS = setOf('ا', 'و', 'ي')

    fun buildPatterns(
        readingLogs: List<ReadingAttemptLogEntity>,
        dictationMistakes: List<DictationMistakeEntity>,
        decodeWordResults: (String) -> List<WordResult>,
        nowMillis: Long = System.currentTimeMillis(),
        windowDays: Int = 14
    ): List<ErrorPatternItem> {
        val cutoff = nowMillis - windowDays.toLong() * 24L * 3600L * 1000L
        val counts = linkedMapOf<String, Int>()
        val guidance = mutableMapOf<String, String>()

        fun addPattern(title: String, hint: String) {
            counts[title] = (counts[title] ?: 0) + 1
            guidance.putIfAbsent(title, hint)
        }

        // 1. Dictation patterns
        for (mistake in dictationMistakes) {
            if (mistake.timestamp < cutoff || mistake.wasOverridden) continue
            val cat = DictationCategory.entries.firstOrNull { it.name == mistake.categoryName }
            when (cat) {
                DictationCategory.TA_MARBUTA_HA,
                DictationCategory.TA_MARBUTA_MAFTUHA -> addPattern(
                    "التاء المربوطة/الهاء",
                    "المقارنة الهادئة بين التاء المربوطة (ة) والهاء (ه) عند الوقف والوصل."
                )
                DictationCategory.HAMZAT -> addPattern(
                    "الهمزات",
                    "التدرّب على أشكال الهمزة (أ، إ، ؤ، ئ، ء) في بداية الكلمة ووسطها."
                )
                DictationCategory.MADD -> addPattern(
                    "المدود",
                    "إطالة صوت المدّ (ا، و، ي) بوضوح أثناء السماع والكتابة."
                )
                DictationCategory.ALIF_MAQSURA_YA -> addPattern(
                    "الألف المقصورة والياء",
                    "التمييز بين الألف المقصورة (ى) والياء (ي) في أواخر الكلمات."
                )
                DictationCategory.TANWEEN -> addPattern(
                    "التنوين",
                    "الانتباه إلى ألف تنوين الفتح وعدم كتابة التنوين نونًا."
                )
                DictationCategory.SHAMSIYYA_LAM -> addPattern(
                    "ال الشمسية والقمرية",
                    "تذكّر كتابة لام «ال» الشمسية رغم عدم نطقها."
                )
                DictationCategory.WAW_AL_JAMAA -> addPattern(
                    "واو الجماعة",
                    "كتابة الألف الفارقة بعد واو الجماعة في الأفعال."
                )
                DictationCategory.SIMILAR_SOUNDS -> addPattern(
                    "الحروف المتقاربة في الصوت",
                    "الاستماع المتمهّل للتمييز بين الحروف المتقاربة مثل (س/ص، ت/ط، ذ/ز)."
                )
                DictationCategory.MISSING_WORD -> addPattern(
                    "حذف الكلمات الصغيرة",
                    "التمهّل عند قراءة حروف الجر والربط القصيرة وعدم القفز عنها."
                )
                else -> Unit
            }
        }

        // 2. Reading patterns (flagged non-overridden words only; never UNCERTAIN)
        for (log in readingLogs) {
            if (log.timestamp < cutoff) continue
            val words = decodeWordResults(log.perWordResultJson)
            for (word in words) {
                if (!word.status.isFlaggedForPractice || word.wasOverridden) continue
                val clean = ArabicTextUtils.stripTashkeelKeepSpaces(word.expectedWord)
                if (clean.isEmpty()) continue

                when {
                    word.status == WordStatus.SKIPPED && clean.length <= 3 -> addPattern(
                        "حذف الكلمات الصغيرة",
                        "التمهّل عند الكلمات القصيرة (مثل في، من، إلى، مع) وتتبّع السطر بهدوء."
                    )
                    word.status == WordStatus.SKIPPED -> addPattern(
                        "تخطّي بعض الكلمات أثناء القراءة",
                        "القراءة جملةً بجملة مع الإشارة البصرية لكل كلمة."
                    )
                    clean.any { it in HAMZA_CHARS } -> addPattern(
                        "الهمزات",
                        "التمهّل عند الكلمات التي تحتوي على همزات وملاحظة نطقها في الاستماع أولًا."
                    )
                    clean.length >= 4 && clean.substring(1, clean.lastIndex).any { it in LONG_VOWEL_CHARS } -> addPattern(
                        "المدود",
                        "قراءة حروف المدّ (ا، و، ي) بوضوح دون اختصار الصوت."
                    )
                    clean.endsWith('ة') || clean.endsWith('ه') -> addPattern(
                        "التاء المربوطة/الهاء",
                        "الاستماع لنطق نهاية الكلمة بوضوح وتكرارها بهدوء."
                    )
                    clean.length >= 6 -> addPattern(
                        "الكلمات الطويلة",
                        "تقسيم الكلمة الطويلة إلى مقاطع قصيرة قبل نطقها كاملة."
                    )
                    else -> addPattern(
                        "دقّة نطق الكلمات",
                        "الاستماع للجملة أولًا ثم قراءتها بإيقاع هادئ دون استعجال."
                    )
                }
            }
        }

        return counts.entries
            .sortedByDescending { it.value }
            .take(5)
            .map { (title, count) ->
                ErrorPatternItem(
                    patternTitleAr = title,
                    count = count,
                    guidanceAr = guidance[title].orEmpty()
                )
            }
    }
}
