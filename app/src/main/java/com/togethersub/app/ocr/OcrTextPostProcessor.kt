package com.togethersub.app.ocr

import com.togethersub.app.model.AppLanguage
import com.togethersub.app.model.ScriptDetector
import kotlin.math.max

data class OcrCandidate(
    val text: String,
    val detectedLanguage: AppLanguage?,
    val engineTag: String,
    val qualityScore: Double
)

object OcrTextPostProcessor {

    private val noiseBorderRegex = Regex("""^[|_~`^=+*<>\\/\s]+|[|_~`^=+*<>\\/\s]+$""")
    private val multiSpaceRegex = Regex("""[ \t]{2,}""")
    private val purePunctOrSymbolRegex = Regex("""^[\p{P}\p{S}\s]+$""")
    private val timestampOnlyRegex = Regex("""^\d{1,2}:\d{2}(:\d{2})?$""")

    fun cleanSubtitleText(raw: String, maxLines: Int = 3): String {
        val cleanedLines = raw
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .lineSequence()
            .map { line ->
                line
                    .replace(multiSpaceRegex, " ")
                    .replace(noiseBorderRegex, "")
                    .trim()
            }
            .filter { line ->
                line.isNotEmpty() &&
                    !purePunctOrSymbolRegex.matches(line) &&
                    !timestampOnlyRegex.matches(line) &&
                    hasMeaningfulContent(line)
            }
            .take(maxLines)
            .toList()

        return cleanedLines.joinToString("\n").trim()
    }

    private fun hasMeaningfulContent(line: String): Boolean {
        val stats = ScriptDetector.analyze(line)
        val alpha = stats.cjkCount + stats.cyrillicCount + stats.latinCount
        if (alpha == 0) return false
        if (alpha == 1 && stats.cjkCount == 0 && stats.cyrillicCount == 0) {
            // Single stray Latin char like "I" or "l" from video artifacts
            return false
        }
        return stats.junkCount <= alpha
    }

    /**
     * Normalized Levenshtein similarity in [0.0, 1.0] for deduplicating jittery OCR frames.
     */
    fun similarity(a: String, b: String): Double {
        val na = normalizeForComparison(a)
        val nb = normalizeForComparison(b)
        if (na == nb) return 1.0
        if (na.isEmpty() || nb.isEmpty()) return 0.0

        val maxLen = max(na.length, nb.length)
        val dist = levenshteinDistance(na, nb)
        return (1.0 - dist.toDouble() / maxLen.toDouble()).coerceIn(0.0, 1.0)
    }

    fun normalizeForComparison(text: String): String {
        return text
            .lowercase()
            .replace(Regex("""\s+"""), " ")
            .trim()
    }

    fun chooseBestCandidate(
        mlKitRaw: String?,
        tesseractRaw: String?,
        sourcePreference: AppLanguage
    ): OcrCandidate? {
        val candidates = buildList {
            mlKitRaw?.let { raw ->
                val cleaned = cleanSubtitleText(raw)
                if (cleaned.isNotEmpty()) {
                    val lang = ScriptDetector.detectLikelyLanguage(cleaned)
                    val score = ScriptDetector.scoreOcrQuality(cleaned, sourcePreference)
                    if (score > 0.0) {
                        add(OcrCandidate(cleaned, lang, "ML Kit OCR", score))
                    }
                }
            }
            tesseractRaw?.let { raw ->
                val cleaned = cleanSubtitleText(raw)
                if (cleaned.isNotEmpty()) {
                    val lang = ScriptDetector.detectLikelyLanguage(cleaned)
                    val score = ScriptDetector.scoreOcrQuality(cleaned, sourcePreference)
                    if (score > 0.0) {
                        add(OcrCandidate(cleaned, lang, "Tesseract OCR", score))
                    }
                }
            }
        }
        return candidates.maxByOrNull { it.qualityScore }
    }

    private fun levenshteinDistance(s: String, t: String): Int {
        val n = s.length
        val m = t.length
        var prev = IntArray(m + 1) { it }
        var curr = IntArray(m + 1)

        for (i in 1..n) {
            curr[0] = i
            val sc = s[i - 1]
            for (j in 1..m) {
                val cost = if (sc == t[j - 1]) 0 else 1
                curr[j] = minOf(
                    curr[j - 1] + 1,
                    prev[j] + 1,
                    prev[j - 1] + cost
                )
            }
            val tmp = prev
            prev = curr
            curr = tmp
        }
        return prev[m]
    }
}
