package com.togethersub.app.translate

import com.togethersub.app.model.AppLanguage
import com.togethersub.app.ocr.OcrTextPostProcessor

/**
 * Thread-safe LRU cache with fuzzy similarity matching to prevent movie subtitle flicker
 * and avoid duplicate API calls when single-character OCR noise appears across frames.
 */
class TranslationCache(private val maxSize: Int = 200) {

    data class CacheKey(
        val normalizedSource: String,
        val sourceLang: AppLanguage,
        val targetLang: AppLanguage,
        val modeTag: String
    )

    private val map = object : LinkedHashMap<CacheKey, String>(maxSize + 1, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<CacheKey, String>?): Boolean {
            return size > maxSize
        }
    }

    @Synchronized
    fun get(
        sourceText: String,
        sourceLang: AppLanguage,
        targetLang: AppLanguage,
        modeTag: String,
        fuzzyThreshold: Double = 0.90
    ): String? {
        val normalized = OcrTextPostProcessor.normalizeForComparison(sourceText)
        if (normalized.isEmpty()) return null

        val exactKey = CacheKey(normalized, sourceLang, targetLang, modeTag)
        map[exactKey]?.let { return it }

        // Check recent entries in reverse insertion/access order for near-identical subtitle jitter
        val recentEntries = map.entries.toList().asReversed().take(12)
        for ((key, value) in recentEntries) {
            if (key.sourceLang == sourceLang &&
                key.targetLang == targetLang &&
                key.modeTag == modeTag &&
                OcrTextPostProcessor.similarity(normalized, key.normalizedSource) >= fuzzyThreshold
            ) {
                return value
            }
        }
        return null
    }

    @Synchronized
    fun put(
        sourceText: String,
        sourceLang: AppLanguage,
        targetLang: AppLanguage,
        modeTag: String,
        translatedText: String
    ) {
        val normalized = OcrTextPostProcessor.normalizeForComparison(sourceText)
        if (normalized.isEmpty() || translatedText.isBlank()) return
        map[CacheKey(normalized, sourceLang, targetLang, modeTag)] = translatedText
    }

    @Synchronized
    fun clear() {
        map.clear()
    }
}
