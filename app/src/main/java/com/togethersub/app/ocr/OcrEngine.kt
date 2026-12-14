package com.togethersub.app.ocr

import android.graphics.Bitmap
import com.togethersub.app.data.OfflineModelManager
import com.togethersub.app.model.AppLanguage
import com.togethersub.app.model.AppSettings
import com.togethersub.app.model.EngineMode
import com.togethersub.app.model.ScriptDetector

data class OcrOutput(
    val text: String,
    val detectedLanguage: AppLanguage?,
    val engineTag: String,
    val alreadyTranslated: Boolean = false,
    val qualityScore: Double = 0.0
)

class OcrCoordinator(
    private val mlKitOcrEngine: MlKitOcrEngine,
    private val tesseractOcrEngine: TesseractOcrEngine,
    private val cloudVisionOcrEngine: CloudVisionOcrEngine,
    private val offlineModelManager: OfflineModelManager
) {

    suspend fun processFrame(
        bitmap: Bitmap,
        settings: AppSettings
    ): Result<OcrOutput?> = runCatching {
        if (settings.engineMode == EngineMode.CLOUD_VISION_DIRECT &&
            settings.visionApiKey.isNotBlank()
        ) {
            val direct = cloudVisionOcrEngine.recognizeAndTranslate(
                bitmap = bitmap,
                sourceLang = settings.sourceLanguage,
                targetLang = settings.targetLanguage,
                baseUrl = settings.visionApiBaseUrl,
                apiKey = settings.visionApiKey,
                model = settings.visionModel
            )
            if (direct.isSuccess) {
                val translated = direct.getOrNull().orEmpty()
                return@runCatching if (translated.isBlank()) {
                    null
                } else {
                    OcrOutput(
                        text = translated,
                        detectedLanguage = settings.sourceLanguage.takeIf { it != AppLanguage.AUTO },
                        engineTag = "云端视觉直译 (${settings.visionModel})",
                        alreadyTranslated = true
                    )
                }
            }
        }

        val candidate = recognizeLocally(bitmap, settings) ?: return@runCatching null
        OcrOutput(
            text = candidate.text,
            detectedLanguage = candidate.detectedLanguage,
            engineTag = candidate.engineTag,
            alreadyTranslated = false,
            qualityScore = candidate.qualityScore
        )
    }

    private suspend fun recognizeLocally(bitmap: Bitmap, settings: AppSettings): OcrCandidate? {
        val hasRus = offlineModelManager.isTesseractModelDownloaded(AppLanguage.RU)
        val hasEng = offlineModelManager.isTesseractModelDownloaded(AppLanguage.EN)
        val hasChi = offlineModelManager.isTesseractModelDownloaded(AppLanguage.ZH)

        return when (settings.sourceLanguage) {
            AppLanguage.RU -> {
                if (!hasRus) {
                    throw IllegalStateException("请先在「离线模型」页面下载俄语离线 OCR 包 (rus)")
                }
                val langSpec = if (hasEng) "rus+eng" else "rus"
                val res = tesseractOcrEngine.recognize(bitmap, langSpec, settings.enhanceSubtitleContrast)
                OcrTextPostProcessor.chooseBestCandidate(
                    mlKitRaw = null,
                    tesseractRaw = res.text,
                    sourcePreference = AppLanguage.RU,
                    tesseractConfidence = res.meanConfidence,
                    tesseractHasEng = hasEng
                )
            }

            AppLanguage.ZH -> {
                val (mlResult, mlRaw) = recognizeChineseWithDualPass(bitmap, settings, AppLanguage.ZH)
                val tessRes = if (mlRaw.isNullOrBlank() && hasChi) {
                    tesseractOcrEngine.recognize(bitmap, "chi_sim", settings.enhanceSubtitleContrast)
                } else {
                    null
                }
                if (mlResult.isFailure && tessRes?.text.isNullOrBlank()) {
                    throw mlResult.exceptionOrNull()!!
                }
                OcrTextPostProcessor.chooseBestCandidate(
                    mlKitRaw = mlRaw,
                    tesseractRaw = tessRes?.text,
                    sourcePreference = AppLanguage.ZH,
                    tesseractConfidence = tessRes?.meanConfidence
                )
            }

            AppLanguage.EN -> {
                val mlResult = runMlKitSafely(bitmap)
                val mlRaw = mlResult.getOrNull()
                val tessRes = if (mlRaw.isNullOrBlank() && hasEng) {
                    tesseractOcrEngine.recognize(bitmap, "eng", settings.enhanceSubtitleContrast)
                } else {
                    null
                }
                if (mlResult.isFailure && tessRes?.text.isNullOrBlank()) {
                    throw mlResult.exceptionOrNull()!!
                }
                OcrTextPostProcessor.chooseBestCandidate(
                    mlKitRaw = mlRaw,
                    tesseractRaw = tessRes?.text,
                    sourcePreference = AppLanguage.EN,
                    tesseractConfidence = tessRes?.meanConfidence,
                    tesseractHasEng = hasEng
                )
            }

            AppLanguage.AUTO -> {
                val (mlResult, mlRaw) = recognizeChineseWithDualPass(bitmap, settings, AppLanguage.AUTO)
                val mlClean = mlRaw?.let { OcrTextPostProcessor.cleanSubtitleText(it) }.orEmpty()
                val mlStats = ScriptDetector.analyze(mlClean)

                // Fast path only when Chinese is unmistakable (avoids Cyrillic lookalikes like "П Д" short-circuiting)
                if (mlStats.cjkCount >= 4 && mlStats.latinCount <= 1 && mlStats.junkCount == 0) {
                    return OcrTextPostProcessor.chooseBestCandidate(mlRaw, null, AppLanguage.AUTO)
                }

                val tessRes = if (hasRus) {
                    val spec = if (hasEng) "rus+eng" else "rus"
                    tesseractOcrEngine.recognize(bitmap, spec, settings.enhanceSubtitleContrast)
                } else if (mlClean.isEmpty() && hasEng) {
                    tesseractOcrEngine.recognize(bitmap, "eng", settings.enhanceSubtitleContrast)
                } else {
                    null
                }

                if (mlResult.isFailure && tessRes?.text.isNullOrBlank()) {
                    throw mlResult.exceptionOrNull()!!
                }
                OcrTextPostProcessor.chooseBestCandidate(
                    mlKitRaw = mlRaw,
                    tesseractRaw = tessRes?.text,
                    sourcePreference = AppLanguage.AUTO,
                    tesseractConfidence = tessRes?.meanConfidence,
                    tesseractHasEng = hasEng
                )
            }
        }
    }

    /**
     * Runs ML Kit on the cleanly upscaled RGB strip first (best for natural bright indoor scenes
     * like sitcoms with outlined subtitles), and ONLY runs bright-glyph isolation Pass 2 as a
     * rescue fallback when Pass 1 missed the subtitle or returned noisy/non-CJK artifacts.
     */
    private suspend fun recognizeChineseWithDualPass(
        bitmap: Bitmap,
        settings: AppSettings,
        preference: AppLanguage
    ): Pair<Result<String>, String?> {
        val pass1Result = runMlKitSafely(bitmap)
        val raw1 = pass1Result.getOrNull()
        val clean1 = raw1?.let { OcrTextPostProcessor.cleanSubtitleText(it) }.orEmpty()
        val stats1 = ScriptDetector.analyze(clean1)

        val shouldRunRescuePass = settings.enhanceSubtitleContrast && (
            clean1.isEmpty() ||
                stats1.junkCount > 0 ||
                (preference == AppLanguage.ZH && stats1.cjkCount == 0)
            )

        if (!shouldRunRescuePass) {
            return pass1Result to raw1
        }

        val pass2Result = runMlKitIsolatedSafely(bitmap)
        val raw2 = pass2Result.getOrNull()
        val clean2 = raw2?.let { OcrTextPostProcessor.cleanSubtitleText(it) }.orEmpty()
        if (clean2.isEmpty()) {
            return (if (pass1Result.isSuccess) pass1Result else pass2Result) to raw1
        }
        if (clean1.isEmpty()) {
            return pass2Result to raw2
        }

        val score1 = ScriptDetector.scoreOcrQuality(clean1, preference)
        val score2 = ScriptDetector.scoreOcrQuality(clean2, preference)
        return if (score2 > score1 + 1.5) {
            pass2Result to raw2
        } else {
            pass1Result to raw1
        }
    }

    private suspend fun runMlKitSafely(bitmap: Bitmap): Result<String> {
        val prepared = ImagePreprocessor.prepareForMlKit(bitmap)
        return try {
            runCatching { mlKitOcrEngine.recognize(prepared) }
        } finally {
            if (prepared !== bitmap && !prepared.isRecycled) {
                prepared.recycle()
            }
        }
    }

    private suspend fun runMlKitIsolatedSafely(bitmap: Bitmap): Result<String> {
        val prepared = ImagePreprocessor.prepareHighContrastSubtitleStrip(
            source = bitmap,
            enhanceContrast = true,
            targetHeightDesired = 220,
            isolateGlyphColors = true
        )
        return try {
            runCatching { mlKitOcrEngine.recognize(prepared) }
        } finally {
            if (prepared !== bitmap && !prepared.isRecycled) {
                prepared.recycle()
            }
        }
    }

    suspend fun release() {
        mlKitOcrEngine.close()
        tesseractOcrEngine.release()
    }
}
