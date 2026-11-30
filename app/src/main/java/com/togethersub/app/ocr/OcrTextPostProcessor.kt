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
    private val nonCoreTextRegex = Regex("""[\p{P}\p{S}\s]+""")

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
        if (alpha == 1 && stats.cjkCount == 0) {
            // Single stray Latin or Cyrillic glyph from video artifacts ("I", "l", "П")
            return false
        }
        if (stats.cjkCount == 0 && stats.digitCount > alpha && alpha <= 3) {
            // Watermarks/timers like "1080p", "24s"
            return false
        }
        if (stats.cjkCount == 0 && alpha <= 2 && stats.junkCount > 0) {
            return false
        }
        return stats.junkCount <= alpha
    }

    /**
     * Normalized Levenshtein similarity in [0.0, 1.0] for deduplicating jittery OCR frames.
     */
    fun similarity(a: String, b: String): Double {
        return normalizedLevenshtein(normalizeForComparison(a), normalizeForComparison(b))
    }

    /**
     * Similarity ignoring punctuation, symbol border noise, and spacing differences.
     */
    fun coreSimilarity(a: String, b: String): Double {
        return normalizedLevenshtein(normalizeCoreForComparison(a), normalizeCoreForComparison(b))
    }

    fun isEffectivelySameSubtitle(
        a: String,
        b: String,
        rawThreshold: Double = 0.85,
        coreThreshold: Double = 0.84
    ): Boolean {
        if (similarity(a, b) >= rawThreshold) return true
        val ca = normalizeCoreForComparison(a)
        val cb = normalizeCoreForComparison(b)
        if (ca.isEmpty() || cb.isEmpty()) return false
        if (ca == cb) return true
        val minLen = minOf(ca.length, cb.length)
        return minLen >= 2 && coreSimilarity(a, b) >= coreThreshold
    }

    private fun normalizedLevenshtein(na: String, nb: String): Double {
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

    fun normalizeCoreForComparison(text: String): String {
        return text
            .lowercase()
            .replace(nonCoreTextRegex, "")
            .trim()
    }

    fun chooseBestCandidate(
        mlKitRaw: String?,
        tesseractRaw: String?,
        sourcePreference: AppLanguage,
        tesseractConfidence: Int? = null,
        tesseractHasEng: Boolean = false
    ): OcrCandidate? {
        val mlCandidate = mlKitRaw?.let { raw ->
            val cleaned = cleanSubtitleText(raw)
            if (cleaned.isNotEmpty()) {
                val lang = ScriptDetector.detectLikelyLanguage(cleaned)
                val score = ScriptDetector.scoreOcrQuality(cleaned, sourcePreference)
                if (score > 0.0) OcrCandidate(cleaned, lang, "ML Kit OCR", score) else null
            } else {
                null
            }
        }

        val tessCandidate = tesseractRaw?.let { raw ->
            val cleaned = cleanSubtitleText(raw)
            if (cleaned.isNotEmpty()) {
                val stats = ScriptDetector.analyze(cleaned)
                val dominant = maxOf(stats.cjkCount, stats.cyrillicCount, stats.latinCount)
                val rejectLowConfNoise = tesseractConfidence != null && (
                    (tesseractConfidence < 38 && mlCandidate != null) ||
                        (tesseractConfidence < 32 && (dominant < 5 || stats.junkCount > 0))
                    )
                if (rejectLowConfNoise) {
                    null
                } else {
                    val lang = ScriptDetector.detectLikelyLanguage(cleaned)
                    var score = ScriptDetector.scoreOcrQuality(cleaned, sourcePreference)
                    if (tesseractConfidence != null) {
                        when {
                            tesseractConfidence < 48 -> score -= 8.0
                            tesseractConfidence < 60 -> score -= 3.5
                            tesseractConfidence >= 72 -> score += 4.5
                        }
                    }
                    // Prevent Tesseract rus-only hallucinations from overriding clean English ML Kit output
                    if (sourcePreference == AppLanguage.AUTO &&
                        !tesseractHasEng &&
                        lang == AppLanguage.RU &&
                        mlCandidate?.detectedLanguage == AppLanguage.EN
                    ) {
                        val mlStats = ScriptDetector.analyze(mlCandidate.text)
                        val cleanMlEnglish = mlStats.latinCount >= 4 &&
                            mlStats.cjkCount == 0 &&
                            mlStats.cyrillicCount == 0 &&
                            mlStats.junkCount == 0
                        if (cleanMlEnglish && (tesseractConfidence == null || tesseractConfidence < 65)) {
                            score -= 7.0
                        }
                    }
                    if (score > 0.0) OcrCandidate(cleaned, lang, "Tesseract OCR", score) else null
                }
            } else {
                null
            }
        }

        return listOfNotNull(mlCandidate, tessCandidate).maxByOrNull { it.qualityScore }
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
