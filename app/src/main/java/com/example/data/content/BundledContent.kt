package com.example.data.content

import android.content.Context
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory

@JsonClass(generateAdapter = true)
internal data class RawBundledTextEntry(
    val sentences: Map<String, String?>? = null,
    val dictation: Map<String, String?>? = null,
    val cover: String? = null,
    val words: Map<String, List<List<Long>?>?>? = null,
    val dictationWords: Map<String, List<List<Long>?>?>? = null
)

@JsonClass(generateAdapter = true)
internal data class RawBundledManifest(
    val version: Int? = 1,
    val texts: Map<String, RawBundledTextEntry?>? = null
)

data class BundledWordClip(
    val assetPath: String,
    val startMs: Long,
    val endMs: Long
)

data class BundledTextAssets(
    val sentences: Map<Int, String> = emptyMap(),
    val dictation: Map<Int, String> = emptyMap(),
    val cover: String? = null,
    val words: Map<Int, List<Pair<Long, Long>>> = emptyMap(),
    val dictationWords: Map<Int, List<Pair<Long, Long>>> = emptyMap()
)

/**
 * Reads `assets/content/manifest.json` once and exposes bundled narration audio,
 * optional per-word [startMs, endMs] timings, and cover image asset paths per story ID.
 * Missing or malformed manifests gracefully resolve to empty content.
 */
class BundledContent private constructor(
    loader: () -> Map<String, BundledTextAssets>
) {
    constructor(
        context: Context,
        moshi: Moshi = Moshi.Builder().add(KotlinJsonAdapterFactory()).build()
    ) : this({ loadFromAssets(context, moshi) })

    internal constructor(
        manifestJson: String,
        moshi: Moshi = Moshi.Builder().add(KotlinJsonAdapterFactory()).build()
    ) : this({ parseManifest(manifestJson, moshi) })

    private val entries: Map<String, BundledTextAssets> by lazy(loader)

    fun sentenceAudio(textId: String, index: Int): String? {
        if (textId.isBlank() || index < 0) return null
        val fileName = entries[textId]?.sentences?.get(index) ?: return null
        return resolveAssetPath(textId, fileName)
    }

    fun dictationAudio(textId: String, index: Int): String? {
        if (textId.isBlank() || index < 0) return null
        val fileName = entries[textId]?.dictation?.get(index) ?: return null
        return resolveAssetPath(textId, fileName)
    }

    fun wordSegment(storyId: String, sentenceIndex: Int, wordIndex: Int): Pair<Long, Long>? {
        if (storyId.isBlank() || sentenceIndex < 0 || wordIndex < 0) return null
        return entries[storyId]?.words?.get(sentenceIndex)?.getOrNull(wordIndex)
    }

    fun sentenceWordTimings(storyId: String, sentenceIndex: Int): List<Pair<Long, Long>>? {
        if (storyId.isBlank() || sentenceIndex < 0) return null
        return entries[storyId]?.words?.get(sentenceIndex)?.takeIf { it.isNotEmpty() }
    }

    fun dictationWordSegment(storyId: String, sentenceIndex: Int, wordIndex: Int): Pair<Long, Long>? {
        if (storyId.isBlank() || sentenceIndex < 0 || wordIndex < 0) return null
        return entries[storyId]?.dictationWords?.get(sentenceIndex)?.getOrNull(wordIndex)
    }

    fun dictationSentenceWordTimings(storyId: String, sentenceIndex: Int): List<Pair<Long, Long>>? {
        if (storyId.isBlank() || sentenceIndex < 0) return null
        return entries[storyId]?.dictationWords?.get(sentenceIndex)?.takeIf { it.isNotEmpty() }
    }

    fun wordClip(
        storyId: String,
        sentenceIndex: Int,
        wordIndex: Int,
        isDictation: Boolean = false
    ): BundledWordClip? {
        val assetPath = if (isDictation) {
            dictationAudio(storyId, sentenceIndex)
        } else {
            sentenceAudio(storyId, sentenceIndex)
        } ?: return null
        val seg = if (isDictation) {
            dictationWordSegment(storyId, sentenceIndex, wordIndex)
        } else {
            wordSegment(storyId, sentenceIndex, wordIndex)
        } ?: return null
        return BundledWordClip(assetPath = assetPath, startMs = seg.first, endMs = seg.second)
    }

    fun cover(textId: String): String? {
        if (textId.isBlank()) return null
        val fileName = entries[textId]?.cover ?: return null
        return resolveAssetPath(textId, fileName)
    }

    fun coverUri(textId: String): String? = cover(textId)?.let { "file:///android_asset/$it" }

    companion object {
        const val CONTENT_DIR = "content"
        const val MANIFEST_PATH = "$CONTENT_DIR/manifest.json"

        private fun loadFromAssets(context: Context, moshi: Moshi): Map<String, BundledTextAssets> {
            val rawJson = try {
                context.assets.open(MANIFEST_PATH).bufferedReader(Charsets.UTF_8).use { it.readText() }
            } catch (_: Exception) {
                return emptyMap()
            }
            return parseManifest(rawJson, moshi)
        }

        fun parseManifest(
            json: String,
            moshi: Moshi = Moshi.Builder().add(KotlinJsonAdapterFactory()).build()
        ): Map<String, BundledTextAssets> {
            if (json.isBlank()) return emptyMap()
            return try {
                val adapter = moshi.adapter(RawBundledManifest::class.java)
                val parsed = adapter.fromJson(json) ?: return emptyMap()
                val rawTexts = parsed.texts ?: return emptyMap()
                buildMap {
                    for ((textId, rawEntry) in rawTexts) {
                        if (textId.isBlank() || rawEntry == null) continue
                        val sentences = sanitizeIndexMap(rawEntry.sentences)
                        val dictation = sanitizeIndexMap(rawEntry.dictation)
                        val cover = rawEntry.cover?.trim()?.takeIf { it.isNotEmpty() }
                        val words = sanitizeWordTimingsMap(rawEntry.words)
                        val dictationWords = sanitizeWordTimingsMap(rawEntry.dictationWords)
                        if (sentences.isNotEmpty() ||
                            dictation.isNotEmpty() ||
                            cover != null ||
                            words.isNotEmpty() ||
                            dictationWords.isNotEmpty()
                        ) {
                            put(
                                textId,
                                BundledTextAssets(
                                    sentences = sentences,
                                    dictation = dictation,
                                    cover = cover,
                                    words = words,
                                    dictationWords = dictationWords
                                )
                            )
                        }
                    }
                }
            } catch (_: Exception) {
                emptyMap()
            }
        }

        private fun sanitizeIndexMap(raw: Map<String, String?>?): Map<Int, String> {
            if (raw.isNullOrEmpty()) return emptyMap()
            return buildMap {
                for ((key, value) in raw) {
                    val idx = key.trim().toIntOrNull() ?: continue
                    val fileName = value?.trim()?.takeIf { it.isNotEmpty() } ?: continue
                    if (idx >= 0) {
                        put(idx, fileName)
                    }
                }
            }
        }

        private fun sanitizeWordTimingsMap(
            raw: Map<String, List<List<Long>?>?>?
        ): Map<Int, List<Pair<Long, Long>>> {
            if (raw.isNullOrEmpty()) return emptyMap()
            return buildMap {
                for ((key, rawPairs) in raw) {
                    val idx = key.trim().toIntOrNull() ?: continue
                    if (idx < 0 || rawPairs.isNullOrEmpty()) continue
                    val parsedPairs = ArrayList<Pair<Long, Long>>(rawPairs.size)
                    var prevStart = -1L
                    var prevEnd = -1L
                    var valid = true
                    for (pair in rawPairs) {
                        if (pair == null || pair.size != 2) {
                            valid = false
                            break
                        }
                        val startMs = pair[0]
                        val endMs = pair[1]
                        if (startMs < 0L || endMs <= startMs || startMs < prevStart || endMs < prevEnd) {
                            valid = false
                            break
                        }
                        prevStart = startMs
                        prevEnd = endMs
                        parsedPairs.add(startMs to endMs)
                    }
                    if (valid && parsedPairs.isNotEmpty()) {
                        put(idx, parsedPairs)
                    }
                }
            }
        }

        private fun resolveAssetPath(textId: String, fileName: String): String {
            val trimmed = fileName.trimStart('/')
            return if (trimmed.startsWith("$CONTENT_DIR/")) {
                trimmed
            } else {
                "$CONTENT_DIR/$textId/$trimmed"
            }
        }
    }
}
