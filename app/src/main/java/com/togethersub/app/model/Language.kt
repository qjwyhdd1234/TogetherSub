package com.togethersub.app.model

import java.util.Locale

enum class AppLanguage(
    val code: String,
    val displayName: String,
    val nativeName: String,
    val shortLabel: String,
    val tesseractCode: String?
) {
    AUTO("auto", "自动识别", "Auto", "自动", null),
    ZH("zh", "中文", "中文", "中", "chi_sim"),
    EN("en", "英语", "English", "英", "eng"),
    RU("ru", "俄语", "Русский", "俄", "rus");

    companion object {
        val selectableTargets = listOf(ZH, EN, RU)
        val selectableSources = listOf(AUTO, ZH, EN, RU)

        fun fromCode(code: String?): AppLanguage {
            return entries.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: AUTO
        }

        fun defaultForSystemLocale(
            languageCode: String = Locale.getDefault().language
        ): AppLanguage = when (languageCode.lowercase()) {
            "zh" -> ZH
            "ru" -> RU
            else -> EN
        }

        /**
         * Pre-configures Russian-locale phones directly to Chinese -> Russian (ZH -> RU)
         * so PaddleOCR skips extra Cyrillic passes and translates Chinese dramas out of the box.
         */
        fun defaultSourceForSystemLocale(
            languageCode: String = Locale.getDefault().language
        ): AppLanguage = when (languageCode.lowercase()) {
            "ru" -> ZH
            else -> AUTO
        }
    }
}

/**
 * Pure-Kotlin Unicode script analyzer for Chinese, English, and Russian.
 * Enables instant script routing without waiting on async language-ID calls.
 */
object ScriptDetector {

    data class ScriptBreakdown(
        val cjkCount: Int,
        val cyrillicCount: Int,
        val latinCount: Int,
        val digitCount: Int,
        val totalMeaningful: Int,
        val junkCount: Int
    )

    fun analyze(text: String): ScriptBreakdown {
        var cjk = 0
        var cyrillic = 0
        var latin = 0
        var digits = 0
        var junk = 0

        for (ch in text) {
            when {
                ch.isWhitespace() -> continue
                isCjk(ch) -> cjk++
                isCyrillic(ch) -> cyrillic++
                ch in 'A'..'Z' || ch in 'a'..'z' -> latin++
                ch in '0'..'9' -> digits++
                isAllowedSubtitlePunctuation(ch) -> continue
                else -> junk++
            }
        }
        return ScriptBreakdown(
            cjkCount = cjk,
            cyrillicCount = cyrillic,
            latinCount = latin,
            digitCount = digits,
            totalMeaningful = cjk + cyrillic + latin + digits,
            junkCount = junk
        )
    }

    fun detectLikelyLanguage(text: String): AppLanguage? {
        val stats = analyze(text)
        if (stats.totalMeaningful == 0) return null

        val letters = stats.cjkCount + stats.cyrillicCount + stats.latinCount
        if (letters == 0) return null

        return when {
            stats.cyrillicCount > 0 && stats.cyrillicCount >= stats.cjkCount && stats.cyrillicCount >= stats.latinCount -> AppLanguage.RU
            stats.cjkCount > 0 && stats.cjkCount >= stats.latinCount -> AppLanguage.ZH
            stats.latinCount > 0 -> AppLanguage.EN
            else -> null
        }
    }

    /**
     * Scores OCR output quality (higher is cleaner and more consistent with a single script).
     * Used in AUTO mode to pick between ML Kit (ZH/EN) and Tesseract (RU/EN).
     */
    fun scoreOcrQuality(text: String, expectedBias: AppLanguage? = null): Double {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return -1.0

        val stats = analyze(trimmed)
        if (stats.totalMeaningful == 0) return -1.0

        val totalAlpha = stats.cjkCount + stats.cyrillicCount + stats.latinCount
        if (totalAlpha == 0) return 0.0

        val dominant = maxOf(stats.cjkCount, stats.cyrillicCount, stats.latinCount)
        val scriptPurity = dominant.toDouble() / totalAlpha.toDouble()
        val junkPenalty = stats.junkCount * 1.5

        var score = dominant * 1.2 + scriptPurity * 8.0 - junkPenalty

        // Penalize suspicious short single-char noise or mixed Latin+Cyrillic lookalikes
        if (stats.cyrillicCount > 0 && stats.latinCount > 0) {
            val minor = minOf(stats.cyrillicCount, stats.latinCount)
            if (minor.toDouble() / totalAlpha > 0.2) {
                score -= minor * 1.2
            }
        }

        // Penalize fragmented single-character tokens ("п а ш ч" / "I o e") caused by video background noise
        val tokens = trimmed.split(WHITESPACE_REGEX).filter { it.isNotEmpty() }
        if (tokens.size >= 3) {
            val singleCharTokens = tokens.count { tok ->
                tok.count { it.isLetterOrDigit() } <= 1
            }
            if (singleCharTokens * 2 > tokens.size) {
                score -= singleCharTokens * 2.5
            }
        }

        // Penalize anomalous mid-word lowercase->uppercase flips (e.g. Russian OCR'd as "NpuBeT")
        val mixedCaseTokens = tokens.count { tok -> hasInternalLowerToUpperFlip(tok) }
        if (mixedCaseTokens > 0) {
            score -= mixedCaseTokens * 3.0
        }

        if (expectedBias == AppLanguage.RU && stats.cyrillicCount > 0) {
            score += 3.0
        }
        if (expectedBias == AppLanguage.ZH && stats.cjkCount > 0) {
            score += 3.0
        }
        return score
    }

    private val WHITESPACE_REGEX = Regex("""\s+""")

    private fun hasInternalLowerToUpperFlip(token: String): Boolean {
        var sawLower = false
        for (ch in token) {
            if (!ch.isLetter()) {
                sawLower = false
                continue
            }
            if (ch.isLowerCase()) {
                sawLower = true
            } else if (sawLower && ch.isUpperCase()) {
                return true
            }
        }
        return false
    }

    fun isCjk(ch: Char): Boolean {
        val code = ch.code
        return (code in 0x4E00..0x9FFF) ||
            (code in 0x3400..0x4DBF) ||
            (code in 0xF900..0xFAFF)
    }

    fun isCyrillic(ch: Char): Boolean {
        val code = ch.code
        return (code in 0x0400..0x04FF) || (code in 0x0500..0x052F)
    }

    private fun isAllowedSubtitlePunctuation(ch: Char): Boolean {
        return ch in ".,!?;:'\"-—–…()[]<>«»„“”‘’/\\+%$€₽¥@#&*·，。！？；：、（）【】《》「」『』～"
    }
}
