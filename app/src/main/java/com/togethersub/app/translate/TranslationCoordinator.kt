package com.togethersub.app.translate

import com.togethersub.app.model.AppLanguage
import com.togethersub.app.model.AppSettings
import com.togethersub.app.model.EngineMode
import com.togethersub.app.ocr.OcrOutput

data class TranslationResult(
    val translatedText: String,
    val resolvedSourceLanguage: AppLanguage?,
    val engineLabel: String,
    val fromCache: Boolean = false
)

class TranslationCoordinator(
    private val cache: TranslationCache,
    private val mlKitEngine: MlKitTranslationEngine,
    private val openAiEngine: OpenAiTranslationEngine
) {
    @Volatile
    private var consecutiveCloudFailures = 0

    @Volatile
    private var cloudCooldownUntilMs = 0L

    suspend fun translateOcrOutput(
        ocr: OcrOutput,
        settings: AppSettings
    ): Result<TranslationResult?> = runCatching {
        if (ocr.alreadyTranslated) {
            return@runCatching TranslationResult(
                translatedText = ocr.text,
                resolvedSourceLanguage = ocr.detectedLanguage,
                engineLabel = ocr.engineTag
            )
        }

        val resolvedSource = when (settings.sourceLanguage) {
            AppLanguage.AUTO -> ocr.detectedLanguage ?: mlKitEngine.detectLanguage(ocr.text)
            else -> settings.sourceLanguage
        } ?: AppLanguage.EN

        if (settings.hideSameLanguageSubtitle && resolvedSource == settings.targetLanguage) {
            return@runCatching null
        }

        val useCloud = settings.engineMode == EngineMode.HYBRID_LOCAL_OCR_CLOUD_TRANSLATE &&
            settings.apiKey.isNotBlank()
        val modeTag = if (useCloud) "cloud:${settings.apiModel}" else "offline"

        cache.get(ocr.text, resolvedSource, settings.targetLanguage, modeTag)?.let { cached ->
            return@runCatching TranslationResult(
                translatedText = cached,
                resolvedSourceLanguage = resolvedSource,
                engineLabel = "${ocr.engineTag} · 缓存命中",
                fromCache = true
            )
        }

        if (useCloud) {
            val nowMs = System.currentTimeMillis()
            // During brief cooldown after consecutive cross-border cloud timeouts, serve instant offline ML Kit if ready
            if (nowMs < cloudCooldownUntilMs) {
                val quickOffline = mlKitEngine.translateIfDownloaded(
                    text = ocr.text,
                    sourceLang = resolvedSource,
                    targetLang = settings.targetLanguage
                )
                if (quickOffline != null && quickOffline.isSuccess) {
                    val offlineText = quickOffline.getOrThrow()
                    if (offlineText.isNotBlank()) {
                        cache.put(ocr.text, resolvedSource, settings.targetLanguage, "offline", offlineText)
                        return@runCatching TranslationResult(
                            translatedText = offlineText,
                            resolvedSourceLanguage = resolvedSource,
                            engineLabel = "${ocr.engineTag} → 离线加速回退"
                        )
                    }
                }
            }

            var lastCloudError: Throwable? = null
            for (candidateModel in buildCandidateModels(settings.apiBaseUrl, settings.apiModel)) {
                val cloudResult = openAiEngine.translate(
                    text = ocr.text,
                    sourceLang = resolvedSource,
                    targetLang = settings.targetLanguage,
                    baseUrl = settings.apiBaseUrl,
                    apiKey = settings.apiKey,
                    model = candidateModel
                )
                if (cloudResult.isSuccess) {
                    consecutiveCloudFailures = 0
                    cloudCooldownUntilMs = 0L
                    val text = cloudResult.getOrNull().orEmpty()
                    if (text.isNotBlank()) {
                        cache.put(ocr.text, resolvedSource, settings.targetLanguage, modeTag, text)
                        return@runCatching TranslationResult(
                            translatedText = text,
                            resolvedSourceLanguage = resolvedSource,
                            engineLabel = "${ocr.engineTag} → 云端 ($candidateModel)"
                        )
                    }
                } else {
                    lastCloudError = cloudResult.exceptionOrNull()
                }
            }

            consecutiveCloudFailures++
            if (consecutiveCloudFailures >= 2) {
                cloudCooldownUntilMs = System.currentTimeMillis() + CLOUD_COOLDOWN_MS
            }

            val offlineFallback = mlKitEngine.translateIfDownloaded(
                text = ocr.text,
                sourceLang = resolvedSource,
                targetLang = settings.targetLanguage
            )
            if (offlineFallback != null && offlineFallback.isSuccess) {
                val offlineText = offlineFallback.getOrThrow()
                if (offlineText.isNotBlank()) {
                    cache.put(ocr.text, resolvedSource, settings.targetLanguage, "offline", offlineText)
                }
                return@runCatching TranslationResult(
                    translatedText = offlineText,
                    resolvedSourceLanguage = resolvedSource,
                    engineLabel = "${ocr.engineTag} → 离线 ML Kit"
                )
            }

            val cloudMsg = lastCloudError?.message ?: "云端接口超时或受限"
            val offMsg = if (offlineFallback == null) "请先在「离线模型」下载中/俄离线包以便断网秒切" else (offlineFallback.exceptionOrNull()?.message ?: "离线包未就绪")
            throw IllegalStateException("云端($cloudMsg)；离线回退($offMsg)")
        }

        val offlineText = mlKitEngine.translate(
            text = ocr.text,
            sourceLang = resolvedSource,
            targetLang = settings.targetLanguage
        ).getOrThrow()

        if (offlineText.isNotBlank()) {
            cache.put(ocr.text, resolvedSource, settings.targetLanguage, "offline", offlineText)
        }

        TranslationResult(
            translatedText = offlineText,
            resolvedSourceLanguage = resolvedSource,
            engineLabel = "${ocr.engineTag} → 离线 ML Kit"
        )
    }

    fun clearSessionContext() {
        openAiEngine.clearContext()
        consecutiveCloudFailures = 0
        cloudCooldownUntilMs = 0L
    }

    fun close() {
        mlKitEngine.close()
        openAiEngine.clearContext()
    }

    companion object {
        private const val CLOUD_COOLDOWN_MS = 15_000L

        private val SILICONFLOW_FREE_BACKUPS = listOf(
            "tencent/Hunyuan-MT-7B",
            "THUDM/GLM-4-9B-0414"
        )

        fun buildCandidateModels(baseUrl: String, primaryModel: String): List<String> {
            val primary = primaryModel.trim().ifBlank { AppSettings.DEFAULT_API_MODEL }
            if (!baseUrl.contains("siliconflow", ignoreCase = true)) {
                return listOf(primary)
            }
            return (listOf(primary) + SILICONFLOW_FREE_BACKUPS).distinct()
        }
    }
}
