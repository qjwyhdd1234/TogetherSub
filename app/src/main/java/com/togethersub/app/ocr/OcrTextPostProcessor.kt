package com.togethersub.app.ocr

import com.togethersub.app.model.AppLanguage
import com.togethersub.app.model.ScriptDetector
import kotlin.math.abs
import kotlin.math.max

data class OcrLineBox(
    val text: String,
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int
) {
    val height: Int get() = (bottom - top).coerceAtLeast(1)
    val centerY: Float get() = (top + bottom) / 2f
}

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
    // Common single-glyph geometric shapes hallucinated by Chinese OCR from furniture/walls/clothing
    private val singleCharCjkArtifacts = setOf(
        '一', '二', '三', '十', '口', '丨', '人', '入', '八', '大', '小',
        '工', '土', '干', '厂', '丁', '卜', '日', '目', '田', '回', '门',
        '山', '川', '力', '刀', '又', '了', '的', '个', '上', '下'
    )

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
        val core = normalizeCoreForComparison(line)
        if (core.length == 1 && core[0] in singleCharCjkArtifacts) {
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
     * True for clean 3+ char Chinese subtitles that can bypass 2-frame delay for snappy sitcom banter.
     */
    fun isHighConfidenceImmediateChinese(text: String): Boolean {
        val stats = ScriptDetector.analyze(text)
        return stats.cjkCount >= 3 && stats.junkCount == 0 && stats.latinCount == 0 && stats.cyrillicCount == 0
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

    /**
     * Used during 2-frame debounce confirmation: tolerates a single dropped/noisy CJK stroke on short
     * Chinese lines (e.g. "真的吗" vs "的吗") so valid subtitles over moving scenes are not dropped.
     */
    fun isPendingConfirmationMatch(candidate: String, pending: String): Boolean {
        if (isEffectivelySameSubtitle(candidate, pending, rawThreshold = 0.76, coreThreshold = 0.74)) {
            return true
        }
        val ca = normalizeCoreForComparison(candidate)
        val cb = normalizeCoreForComparison(pending)
        if (minOf(ca.length, cb.length) < 2) return false
        val statsA = ScriptDetector.analyze(ca)
        val statsB = ScriptDetector.analyze(cb)
        if (statsA.cjkCount >= 2 && statsB.cjkCount >= 2) {
            val lcs = longestCommonSubstringLength(ca, cb)
            val maxCjkLen = maxOf(ca.length, cb.length)
            return lcs >= 2 && lcs.toDouble() / maxCjkLen.toDouble() >= 0.50
        }
        return false
    }

    /**
     * Allows a clipped active subtitle (e.g. "的吗") to upgrade when a cleaner frame recovers
     * its missing characters ("真的吗"), while preventing partial occlusion from shrinking active text.
     */
    fun isSubstantiallyCompleteExpansion(candidate: String, active: String): Boolean {
        val ca = normalizeCoreForComparison(candidate)
        val act = normalizeCoreForComparison(active)
        if (act.length < 2 || ca.length <= act.length) return false
        val stats = ScriptDetector.analyze(ca)
        return ca.contains(act) && (stats.cjkCount > 0 || stats.cyrillicCount > 0)
    }

    fun isShrunkJitterFragment(candidate: String, active: String): Boolean {
        val ca = normalizeCoreForComparison(candidate)
        val act = normalizeCoreForComparison(active)
        if (ca.length < 2 || act.length <= ca.length) return false
        val stats = ScriptDetector.analyze(act)
        return act.contains(ca) && (stats.cjkCount >= 2 || stats.cyrillicCount >= 3)
    }

    /**
     * Drops tiny peripheral background watermarks/wall text (< 42% of primary subtitle height),
     * merges split boxes on the same visual row, and orders rows top-to-bottom.
     */
    fun assembleFilteredLines(lines: List<OcrLineBox>): String {
        val nonBlank = lines.filter { it.text.isNotBlank() }
        if (nonBlank.isEmpty()) return ""
        val maxHeight = nonBlank.maxOf { it.height }
        val filtered = if (nonBlank.size > 1 && maxHeight >= 22) {
            nonBlank.filter { it.height >= (maxHeight * 0.42f).toInt() }
                .ifEmpty { nonBlank }
        } else {
            nonBlank
        }

        val sorted = filtered.sortedWith(compareBy<OcrLineBox> { it.top }.thenBy { it.left })
        val rows = mutableListOf<MutableList<OcrLineBox>>()
        for (line in sorted) {
            val existingRow = rows.firstOrNull { row ->
                val anchor = row.first()
                val threshold = minOf(anchor.height, line.height) * 0.60f
                abs(line.centerY - anchor.centerY) <= threshold
            }
            if (existingRow != null) {
                existingRow.add(line)
            } else {
                rows.add(mutableListOf(line))
            }
        }

        return rows.joinToString("\n") { row ->
            val ordered = row.sortedBy { it.left }
            buildString {
                ordered.forEachIndexed { idx, box ->
                    val piece = box.text.trim()
                    if (idx > 0 && piece.isNotEmpty() && isNotEmpty()) {
                        val prevChar = last()
                        val nextChar = piece.first()
                        if (!ScriptDetector.isCjk(prevChar) || !ScriptDetector.isCjk(nextChar)) {
                            append(' ')
                        }
                    }
                    append(piece)
                }
            }
        }
    }

    private fun longestCommonSubstringLength(a: String, b: String): Int {
        if (a.isEmpty() || b.isEmpty()) return 0
        var best = 0
        val dp = IntArray(b.length + 1)
        for (i in 1..a.length) {
            for (j in b.length downTo 1) {
                if (a[i - 1] == b[j - 1]) {
                    dp[j] = dp[j - 1] + 1
                    if (dp[j] > best) best = dp[j]
                } else {
                    dp[j] = 0
                }
            }
        }
        return best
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
                    // Prevent Tesseract rus-only hallucinations from overriding clean English or 2-3 char Chinese
                    if (sourcePreference == AppLanguage.AUTO &&
                        !tesseractHasEng &&
                        lang == AppLanguage.RU &&
                        mlCandidate != null
                    ) {
                        val mlStats = ScriptDetector.analyze(mlCandidate.text)
                        val cleanMlEnglish = mlCandidate.detectedLanguage == AppLanguage.EN &&
                            mlStats.latinCount >= 4 &&
                            mlStats.cjkCount == 0 &&
                            mlStats.cyrillicCount == 0 &&
                            mlStats.junkCount == 0
                        val cleanMlChinese = mlCandidate.detectedLanguage == AppLanguage.ZH &&
                            mlStats.cjkCount >= 2 &&
                            mlStats.latinCount <= 1 &&
                            mlStats.junkCount == 0
                        if (cleanMlEnglish && (tesseractConfidence == null || tesseractConfidence < 65)) {
                            score -= 7.0
                        } else if (cleanMlChinese &&
                            (stats.cyrillicCount < 4 || tesseractConfidence == null || tesseractConfidence < 62)
                        ) {
                            score -= 8.0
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
