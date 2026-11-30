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
                val mlResult = runMlKitSafely(bitmap)
                val mlRaw = mlResult.getOrNull()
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
                val mlResult = runMlKitSafely(bitmap)
                val mlRaw = mlResult.getOrNull()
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

    suspend fun release() {
        mlKitOcrEngine.close()
        tesseractOcrEngine.release()
    }
}
