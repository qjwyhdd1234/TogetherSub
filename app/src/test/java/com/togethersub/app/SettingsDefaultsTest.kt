package com.togethersub.app

import com.togethersub.app.model.AppLanguage
import com.togethersub.app.model.AppSettings
import com.togethersub.app.model.EngineMode
import com.togethersub.app.model.OcrBackend
import com.togethersub.app.translate.TranslationCoordinator
import org.junit.Assert.assertEquals
import org.junit.Test

class SettingsDefaultsTest {

    @Test
    fun defaultTargetLanguageFollowsPhoneLocale() {
        assertEquals(AppLanguage.ZH, AppLanguage.defaultForSystemLocale("zh"))
        assertEquals(AppLanguage.RU, AppLanguage.defaultForSystemLocale("ru"))
        assertEquals(AppLanguage.EN, AppLanguage.defaultForSystemLocale("en"))
        assertEquals(AppLanguage.EN, AppLanguage.defaultForSystemLocale("fr"))
    }

    @Test
    fun russianPhonePreconfiguresChineseSourceToRussianTarget() {
        assertEquals(AppLanguage.ZH, AppLanguage.defaultSourceForSystemLocale("ru"))
        assertEquals(AppLanguage.RU, AppLanguage.defaultForSystemLocale("ru"))
        assertEquals(AppLanguage.AUTO, AppLanguage.defaultSourceForSystemLocale("zh"))
        assertEquals(AppLanguage.AUTO, AppLanguage.defaultSourceForSystemLocale("en"))
    }

    @Test
    fun preconfiguredDefaultsPointToGeminiWithoutKeysAndEnablePaddleOcr() {
        val defaults = AppSettings()
        assertEquals(EngineMode.HYBRID_LOCAL_OCR_CLOUD_TRANSLATE, defaults.engineMode)
        assertEquals(AppLanguage.defaultSourceForSystemLocale(), defaults.sourceLanguage)
        assertEquals(AppLanguage.defaultForSystemLocale(), defaults.targetLanguage)
        assertEquals("https://generativelanguage.googleapis.com/v1beta/openai", defaults.apiBaseUrl)
        assertEquals("gemini-3.5-flash-lite", defaults.apiModel)
        assertEquals("", defaults.apiKey)
        assertEquals("https://generativelanguage.googleapis.com/v1beta/openai", defaults.visionApiBaseUrl)
        assertEquals("gemini-3.5-flash-lite", defaults.visionModel)
        assertEquals("", defaults.visionApiKey)
        assertEquals("https://github.com/qjwyhdd1234/TogetherSub", defaults.updateRepo)
        assertEquals(true, defaults.autoCheckUpdates)
        assertEquals(true, defaults.anchorSubtitleAbove)
        assertEquals(OcrBackend.PADDLE_OCR, defaults.ocrBackend)
        assertEquals(true, defaults.enableMotionStaticSeparation)
        assertEquals(true, defaults.enableStreamingTranslation)
        assertEquals(true, defaults.autoIdentifyShow)
        assertEquals(true, defaults.showHistoryOverlay)
    }

    @Test
    fun siliconFlowCandidateListIncludesFreeBackupsWithoutDuplicates() {
        val list = TranslationCoordinator.buildCandidateModels(
            baseUrl = "https://api.siliconflow.cn/v1",
            primaryModel = "Qwen/Qwen2.5-7B-Instruct"
        )
        assertEquals(
            listOf(
                "Qwen/Qwen2.5-7B-Instruct",
                "tencent/Hunyuan-MT-7B",
                "THUDM/GLM-4-9B-0414"
            ),
            list
        )

        val geminiFallback = TranslationCoordinator.buildCandidateModels(
            baseUrl = "https://generativelanguage.googleapis.com/v1beta/openai",
            primaryModel = "gemini-2.5-flash-lite"
        )
        assertEquals(listOf("gemini-2.5-flash-lite", "gemini-3.5-flash-lite"), geminiFallback)
    }
}
