package com.togethersub.app.translate

import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.languageid.LanguageIdentification
import com.google.mlkit.nl.translate.TranslateRemoteModel
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import com.togethersub.app.data.OfflineModelManager
import com.togethersub.app.model.AppLanguage
import com.togethersub.app.model.ScriptDetector
import kotlinx.coroutines.tasks.await
import java.util.concurrent.ConcurrentHashMap

class MlKitTranslationEngine {

    private val languageIdentifier by lazy { LanguageIdentification.getClient() }
    private val translators = ConcurrentHashMap<String, Translator>()

    suspend fun detectLanguage(text: String): AppLanguage? {
        // Fast synchronous script check first (handles ZH and RU reliably)
        val scriptLang = ScriptDetector.detectLikelyLanguage(text)
        if (scriptLang == AppLanguage.ZH || scriptLang == AppLanguage.RU) {
            return scriptLang
        }

        val identified = runCatching {
            languageIdentifier.identifyLanguage(text).await()
        }.getOrNull()

        return when (identified) {
            "zh" -> AppLanguage.ZH
            "ru" -> AppLanguage.RU
            "en" -> AppLanguage.EN
            else -> scriptLang ?: AppLanguage.EN
        }
    }

    suspend fun isPairDownloaded(sourceLang: AppLanguage, targetLang: AppLanguage): Boolean {
        val srcCode = OfflineModelManager.toMlKitLangCode(sourceLang) ?: return false
        val dstCode = OfflineModelManager.toMlKitLangCode(targetLang) ?: return false
        if (srcCode == dstCode) return true
        val downloaded = runCatching {
            RemoteModelManager.getInstance()
                .getDownloadedModels(TranslateRemoteModel::class.java)
                .await()
                .map { it.language }
                .toSet()
        }.getOrDefault(emptySet())
        return srcCode in downloaded && dstCode in downloaded
    }

    suspend fun translateIfDownloaded(
        text: String,
        sourceLang: AppLanguage,
        targetLang: AppLanguage
    ): Result<String>? {
        if (!isPairDownloaded(sourceLang, targetLang)) return null
        return translate(text, sourceLang, targetLang)
    }

    suspend fun translate(
        text: String,
        sourceLang: AppLanguage,
        targetLang: AppLanguage
    ): Result<String> = runCatching {
        val srcCode = OfflineModelManager.toMlKitLangCode(sourceLang)
            ?: throw IllegalArgumentException("无法确定源语言")
        val dstCode = OfflineModelManager.toMlKitLangCode(targetLang)
            ?: throw IllegalArgumentException("目标语言无效")
        if (srcCode == dstCode) return@runCatching text

        val key = "$srcCode->$dstCode"
        val translator = translators.getOrPut(key) {
            val options = TranslatorOptions.Builder()
                .setSourceLanguage(srcCode)
                .setTargetLanguage(dstCode)
                .build()
            Translation.getClient(options)
        }

        translator.downloadModelIfNeeded(DownloadConditions.Builder().build()).await()
        translator.translate(text).await().trim()
    }

    fun close() {
        translators.values.forEach { runCatching { it.close() } }
        translators.clear()
        runCatching { languageIdentifier.close() }
    }
}
