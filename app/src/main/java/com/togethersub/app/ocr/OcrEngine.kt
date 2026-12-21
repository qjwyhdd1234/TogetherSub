package com.togethersub.app.ocr

import android.graphics.Bitmap
import com.togethersub.app.data.OfflineModelManager
import com.togethersub.app.model.AppLanguage
import com.togethersub.app.model.AppSettings
import com.togethersub.app.model.EngineMode
import com.togethersub.app.model.OcrBackend
import com.togethersub.app.model.ScriptDetector

data class OcrOutput(
    val text: String,
    val detectedLanguage: AppLanguage?,
    val engineTag: String,
    val alreadyTranslated: Boolean = false,
    val qualityScore: Double = 0.0
)

class OcrCoordinator(
    private val paddleOcrEngine: PaddleOcrEngine,
    private val mlKitOcrEngine: MlKitOcrEngine,
    private val tesseractOcrEngine: TesseractOcrEngine,
    private val cloudVisionOcrEngine: CloudVisionOcrEngine,
    private val offlineModelManager: OfflineModelManager
) {

    suspend fun processFrame(
        bitmap: Bitmap,
        settings: AppSettings,
        previousBitmap: Bitmap? = null
    ): Result<OcrOutput?> = runCatching {
        val effectiveVisionKey = settings.visionApiKey.ifBlank {
            if (settings.visionApiBaseUrl.trimEnd('/') == settings.apiBaseUrl.trimEnd('/')) {
                settings.apiKey
            } else {
                ""
            }
        }
        if (settings.engineMode == EngineMode.CLOUD_VISION_DIRECT &&
            effectiveVisionKey.isNotBlank()
        ) {
            val direct = cloudVisionOcrEngine.recognizeAndTranslate(
                bitmap = bitmap,
                sourceLang = settings.sourceLanguage,
                targetLang = settings.targetLanguage,
                baseUrl = settings.visionApiBaseUrl,
                apiKey = effectiveVisionKey,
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

        val candidate = if (settings.ocrBackend == OcrBackend.PADDLE_OCR && paddleOcrEngine.isBundledAvailable()) {
            val paddleRes = runCatching { recognizeWithPaddle(bitmap, previousBitmap, settings) }
            if (paddleRes.isSuccess) {
                paddleRes.getOrNull()
            } else {
                recognizeWithLegacyEngines(bitmap, previousBitmap, settings)
            }
        } else {
            recognizeWithLegacyEngines(bitmap, previousBitmap, settings)
        } ?: return@runCatching null

        OcrOutput(
            text = candidate.text,
            detectedLanguage = candidate.detectedLanguage,
            engineTag = candidate.engineTag,
            alreadyTranslated = false,
            qualityScore = candidate.qualityScore
        )
    }

    /**
     * Scans a full-screen frame to extract visible title / episode text for auto show detection.
     */
    suspend fun scanFullScreenForTitleText(
        fullScreenBitmap: Bitmap,
        settings: AppSettings
    ): String {
        if (settings.ocrBackend == OcrBackend.PADDLE_OCR && paddleOcrEngine.isBundledAvailable()) {
            val paddleText = runCatching { paddleOcrEngine.recognizeFullScreenTitles(fullScreenBitmap) }.getOrNull()
            if (!paddleText.isNullOrBlank()) return paddleText
        }
        return runCatching { mlKitOcrEngine.recognize(fullScreenBitmap) }.getOrDefault("")
    }

    private suspend fun recognizeWithPaddle(
        bitmap: Bitmap,
        previousBitmap: Bitmap?,
        settings: AppSettings
    ): OcrCandidate? {
        val pass1 = paddleOcrEngine.recognizeSubtitle(bitmap, settings.sourceLanguage)
        var bestCandidate = toPaddleCandidate(pass1, settings.sourceLanguage)
        val pass1CleanStats = bestCandidate?.text?.let { ScriptDetector.analyze(it) }

        val shouldTryMotionRescue = settings.enableMotionStaticSeparation &&
            previousBitmap != null && (
                bestCandidate == null ||
                    (pass1 != null && pass1.confidence < 0.78f) ||
                    (pass1CleanStats != null && pass1CleanStats.junkCount > 0) ||
                    (settings.sourceLanguage == AppLanguage.ZH && (pass1CleanStats?.cjkCount ?: 0) == 0)
                )

        if (shouldTryMotionRescue) {
            val motionStrip = ImagePreprocessor.buildMotionSuppressedStrip(previousBitmap, bitmap)
            if (motionStrip != null) {
                try {
                    val passMotion = paddleOcrEngine.recognizeSubtitle(motionStrip, settings.sourceLanguage)
                    val motionCandidate = toPaddleCandidate(
                        passMotion?.copy(engineTag = "${passMotion.engineTag} · 动静分离"),
                        settings.sourceLanguage
                    )
                    if (motionCandidate != null &&
                        (bestCandidate == null || motionCandidate.qualityScore > bestCandidate.qualityScore + 1.2)
                    ) {
                        bestCandidate = motionCandidate
                    }
                } finally {
                    if (!motionStrip.isRecycled) motionStrip.recycle()
                }
            }
        }

        // High-contrast bright-glyph rescue ONLY when raw RGB and motion-suppressed passes both missed
        if (bestCandidate == null && settings.enhanceSubtitleContrast) {
            val isolated = ImagePreprocessor.prepareHighContrastSubtitleStrip(
                source = bitmap,
                enhanceContrast = true,
                targetHeightDesired = 200,
                isolateGlyphColors = true
            )
            try {
                val passContrast = paddleOcrEngine.recognizeSubtitle(isolated, settings.sourceLanguage)
                bestCandidate = toPaddleCandidate(
                    passContrast?.copy(engineTag = "${passContrast.engineTag} · 增强"),
                    settings.sourceLanguage
                )
            } finally {
                if (isolated !== bitmap && !isolated.isRecycled) isolated.recycle()
            }
        }

        return bestCandidate
    }

    private fun toPaddleCandidate(
        output: PaddleOcrOutput?,
        preference: AppLanguage
    ): OcrCandidate? {
        if (output == null || output.text.isBlank()) return null
        val cleaned = OcrTextPostProcessor.cleanSubtitleText(output.text)
        if (cleaned.isEmpty()) return null
        val stats = ScriptDetector.analyze(cleaned)
        if (preference == AppLanguage.ZH && stats.cjkCount == 0 && stats.latinCount <= 2) return null
        if (preference == AppLanguage.RU && stats.cyrillicCount == 0 && stats.latinCount <= 2) return null

        val lang = ScriptDetector.detectLikelyLanguage(cleaned)
        val baseScore = ScriptDetector.scoreOcrQuality(cleaned, preference)
        if (baseScore <= 0.0) return null
        val confBonus = (output.confidence * 10.0).coerceIn(0.0, 10.0)
        return OcrCandidate(
            text = cleaned,
            detectedLanguage = lang,
            engineTag = output.engineTag,
            qualityScore = baseScore + confBonus
        )
    }

    private suspend fun recognizeWithLegacyEngines(
        bitmap: Bitmap,
        previousBitmap: Bitmap?,
        settings: AppSettings
    ): OcrCandidate? {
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
                val (mlResult, mlRaw) = recognizeChineseWithDualPass(bitmap, previousBitmap, settings, AppLanguage.ZH)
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
                val (mlResult, mlRaw) = recognizeChineseWithDualPass(bitmap, previousBitmap, settings, AppLanguage.AUTO)
                val mlClean = mlRaw?.let { OcrTextPostProcessor.cleanSubtitleText(it) }.orEmpty()
                val mlStats = ScriptDetector.analyze(mlClean)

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

    private suspend fun recognizeChineseWithDualPass(
        bitmap: Bitmap,
        previousBitmap: Bitmap?,
        settings: AppSettings,
        preference: AppLanguage
    ): Pair<Result<String>, String?> {
        val pass1Result = runMlKitSafely(bitmap)
        val raw1 = pass1Result.getOrNull()
        val clean1 = raw1?.let { OcrTextPostProcessor.cleanSubtitleText(it) }.orEmpty()
        val stats1 = ScriptDetector.analyze(clean1)

        val shouldRunRescuePass = (settings.enhanceSubtitleContrast || settings.enableMotionStaticSeparation) && (
            clean1.isEmpty() ||
                stats1.junkCount > 0 ||
                (preference == AppLanguage.ZH && stats1.cjkCount == 0)
            )

        if (!shouldRunRescuePass) {
            return pass1Result to raw1
        }

        if (settings.enableMotionStaticSeparation && previousBitmap != null) {
            val motionStrip = ImagePreprocessor.buildMotionSuppressedStrip(previousBitmap, bitmap)
            if (motionStrip != null) {
                try {
                    val motionRes = runMlKitSafely(motionStrip)
                    val motionRaw = motionRes.getOrNull()
                    val motionClean = motionRaw?.let { OcrTextPostProcessor.cleanSubtitleText(it) }.orEmpty()
                    if (motionClean.isNotEmpty() &&
                        (clean1.isEmpty() || ScriptDetector.scoreOcrQuality(motionClean, preference) > ScriptDetector.scoreOcrQuality(clean1, preference) + 1.5)
                    ) {
                        return motionRes to motionRaw
                    }
                } finally {
                    if (!motionStrip.isRecycled) motionStrip.recycle()
                }
            }
        }

        if (!settings.enhanceSubtitleContrast) {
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
        paddleOcrEngine.release()
        mlKitOcrEngine.close()
        tesseractOcrEngine.release()
    }
}
