package com.togethersub.app.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.togethersub.app.BuildConfig
import com.togethersub.app.model.AppLanguage
import com.togethersub.app.model.AppSettings
import com.togethersub.app.model.EngineMode
import com.togethersub.app.model.NormalizedRect
import com.togethersub.app.model.OcrBackend
import com.togethersub.app.model.SubtitlePosition
import com.togethersub.app.model.UiLanguage
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "togethersub_settings")

class SettingsRepository(private val context: Context) {

    private object Keys {
        val UI_LANGUAGE = stringPreferencesKey("ui_language")
        val SOURCE_LANG = stringPreferencesKey("source_lang")
        val TARGET_LANG = stringPreferencesKey("target_lang")
        val ENGINE_MODE = stringPreferencesKey("engine_mode")
        val OCR_BACKEND = stringPreferencesKey("ocr_backend")
        val MOTION_STATIC_SEP = booleanPreferencesKey("motion_static_sep")
        val STREAMING_TRANSLATION = booleanPreferencesKey("streaming_translation")
        val AUTO_IDENTIFY_SHOW = booleanPreferencesKey("auto_identify_show")
        val ACTIVE_SHOW_TITLE = stringPreferencesKey("active_show_title")
        val ACTIVE_SHOW_GLOSSARY = stringPreferencesKey("active_show_glossary")
        val SHOW_HISTORY_OVERLAY = booleanPreferencesKey("show_history_overlay")
        val HIDE_SAME_LANG = booleanPreferencesKey("hide_same_lang")
        val ENHANCE_CONTRAST = booleanPreferencesKey("enhance_contrast")
        val CAPTURE_INTERVAL_MS = longPreferencesKey("capture_interval_ms")
        val FRAME_DIFF_THRESHOLD = floatPreferencesKey("frame_diff_threshold")
        val SUB_FONT_SIZE = floatPreferencesKey("sub_font_size")
        val SUB_BG_ALPHA = floatPreferencesKey("sub_bg_alpha")
        val SUB_MAX_LINES = intPreferencesKey("sub_max_lines")
        val API_BASE_URL = stringPreferencesKey("api_base_url")
        val API_KEY = stringPreferencesKey("api_key")
        val API_MODEL = stringPreferencesKey("api_model")
        val VISION_API_BASE_URL = stringPreferencesKey("vision_api_base_url")
        val VISION_API_KEY = stringPreferencesKey("vision_api_key")
        val VISION_MODEL = stringPreferencesKey("vision_model")
        val TESS_MIRROR_URL = stringPreferencesKey("tess_mirror_url")
        val PORTRAIT_RECT = stringPreferencesKey("portrait_rect")
        val LANDSCAPE_RECT = stringPreferencesKey("landscape_rect")
        val PORTRAIT_SUB_POS = stringPreferencesKey("portrait_sub_pos")
        val LANDSCAPE_SUB_POS = stringPreferencesKey("landscape_sub_pos")
        val ANCHOR_SUBTITLE_ABOVE = booleanPreferencesKey("anchor_subtitle_above")
        val SHOW_SOURCE_IN_OVERLAY = booleanPreferencesKey("show_source_in_overlay")
        val OVERLAY_LOCKED = booleanPreferencesKey("overlay_locked")
        val BORDER_HIDDEN = booleanPreferencesKey("border_hidden")
        val UPDATE_REPO = stringPreferencesKey("update_repo")
        val GITHUB_MIRROR_PREFIX = stringPreferencesKey("github_mirror_prefix")
        val AUTO_CHECK_UPDATES = booleanPreferencesKey("auto_check_updates")
        val PRESET_PROFILE_VERSION = intPreferencesKey("preset_profile_version")
        val APPLIED_PRIVATE_PRESET = stringPreferencesKey("applied_private_preset")
    }

    val settingsFlow: Flow<AppSettings> = context.dataStore.data.map(::readSettings)

    /**
     * One-time upgrade helper for Russian-locale phones (promoting AUTO -> ZH -> RU + PaddleOCR v5)
     * and optional private pre-configured builds (promoting saved API settings on first launch).
     */
    suspend fun ensureLocalePresetApplied() {
        context.dataStore.edit { prefs ->
            val currentVer = prefs[Keys.PRESET_PROFILE_VERSION] ?: 0
            val privateTag = BuildConfig.PRIVATE_PRESET_TAG
            val needPrivateApply = privateTag.isNotBlank() && prefs[Keys.APPLIED_PRIVATE_PRESET] != privateTag
            if (currentVer >= CURRENT_PRESET_PROFILE_VERSION && !needPrivateApply) return@edit

            val resolved = readSettings(prefs)
            prefs[Keys.SOURCE_LANG] = resolved.sourceLanguage.code
            prefs[Keys.TARGET_LANG] = resolved.targetLanguage.code
            prefs[Keys.OCR_BACKEND] = resolved.ocrBackend.name
            prefs[Keys.ENGINE_MODE] = resolved.engineMode.name
            prefs[Keys.UPDATE_REPO] = resolved.updateRepo
            prefs[Keys.PRESET_PROFILE_VERSION] = CURRENT_PRESET_PROFILE_VERSION

            if (needPrivateApply) {
                prefs[Keys.API_BASE_URL] = resolved.apiBaseUrl
                prefs[Keys.API_MODEL] = resolved.apiModel
                prefs[Keys.API_KEY] = resolved.apiKey
                prefs[Keys.VISION_API_BASE_URL] = resolved.visionApiBaseUrl
                prefs[Keys.VISION_MODEL] = resolved.visionModel
                prefs[Keys.VISION_API_KEY] = resolved.visionApiKey
                prefs[Keys.APPLIED_PRIVATE_PRESET] = privateTag
            }
        }
    }

    suspend fun updateSettings(transform: (AppSettings) -> AppSettings) {
        context.dataStore.edit { prefs ->
            val updated = transform(readSettings(prefs))
            prefs[Keys.UI_LANGUAGE] = updated.uiLanguage.code
            prefs[Keys.SOURCE_LANG] = updated.sourceLanguage.code
            prefs[Keys.TARGET_LANG] = updated.targetLanguage.code
            prefs[Keys.ENGINE_MODE] = updated.engineMode.name
            prefs[Keys.OCR_BACKEND] = updated.ocrBackend.name
            prefs[Keys.MOTION_STATIC_SEP] = updated.enableMotionStaticSeparation
            prefs[Keys.STREAMING_TRANSLATION] = updated.enableStreamingTranslation
            prefs[Keys.AUTO_IDENTIFY_SHOW] = updated.autoIdentifyShow
            prefs[Keys.ACTIVE_SHOW_TITLE] = updated.activeShowTitle
            prefs[Keys.ACTIVE_SHOW_GLOSSARY] = updated.activeShowGlossary
            prefs[Keys.SHOW_HISTORY_OVERLAY] = updated.showHistoryOverlay
            prefs[Keys.HIDE_SAME_LANG] = updated.hideSameLanguageSubtitle
            prefs[Keys.ENHANCE_CONTRAST] = updated.enhanceSubtitleContrast
            prefs[Keys.CAPTURE_INTERVAL_MS] = updated.captureIntervalMs
            prefs[Keys.FRAME_DIFF_THRESHOLD] = updated.frameDiffThreshold
            prefs[Keys.SUB_FONT_SIZE] = updated.subtitleFontSizeSp
            prefs[Keys.SUB_BG_ALPHA] = updated.subtitleBgAlpha
            prefs[Keys.SUB_MAX_LINES] = updated.subtitleMaxLines
            prefs[Keys.API_BASE_URL] = updated.apiBaseUrl
            prefs[Keys.API_KEY] = updated.apiKey
            prefs[Keys.API_MODEL] = updated.apiModel
            prefs[Keys.VISION_API_BASE_URL] = updated.visionApiBaseUrl
            prefs[Keys.VISION_API_KEY] = updated.visionApiKey
            prefs[Keys.VISION_MODEL] = updated.visionModel
            prefs[Keys.TESS_MIRROR_URL] = updated.tessMirrorBaseUrl
            prefs[Keys.PORTRAIT_RECT] = serializeRect(updated.portraitCaptureRect.clamped())
            prefs[Keys.LANDSCAPE_RECT] = serializeRect(updated.landscapeCaptureRect.clamped())
            prefs[Keys.PORTRAIT_SUB_POS] = serializePos(updated.portraitSubtitlePos.clamped())
            prefs[Keys.LANDSCAPE_SUB_POS] = serializePos(updated.landscapeSubtitlePos.clamped())
            prefs[Keys.ANCHOR_SUBTITLE_ABOVE] = updated.anchorSubtitleAbove
            prefs[Keys.SHOW_SOURCE_IN_OVERLAY] = updated.showSourceTextInOverlay
            prefs[Keys.OVERLAY_LOCKED] = updated.overlayLocked
            prefs[Keys.BORDER_HIDDEN] = updated.borderHidden
            prefs[Keys.UPDATE_REPO] = updated.updateRepo
            prefs[Keys.GITHUB_MIRROR_PREFIX] = updated.githubMirrorPrefix
            prefs[Keys.AUTO_CHECK_UPDATES] = updated.autoCheckUpdates
            prefs[Keys.PRESET_PROFILE_VERSION] = CURRENT_PRESET_PROFILE_VERSION
            if (BuildConfig.PRIVATE_PRESET_TAG.isNotBlank()) {
                prefs[Keys.APPLIED_PRIVATE_PRESET] = BuildConfig.PRIVATE_PRESET_TAG
            }
        }
    }

    private fun readSettings(prefs: Preferences): AppSettings {
        val uiLang = UiLanguage.fromCode(prefs[Keys.UI_LANGUAGE])
        val presetVer = prefs[Keys.PRESET_PROFILE_VERSION] ?: 0
        val defaultSource = AppLanguage.defaultSourceForSystemLocale()
        val rawSource = prefs[Keys.SOURCE_LANG]
        val source = when {
            rawSource == null -> defaultSource
            presetVer < CURRENT_PRESET_PROFILE_VERSION &&
                defaultSource == AppLanguage.ZH &&
                rawSource.equals(AppLanguage.AUTO.code, ignoreCase = true) -> AppLanguage.ZH
            else -> AppLanguage.fromCode(rawSource)
        }
        val target = prefs[Keys.TARGET_LANG]?.let { raw ->
            AppLanguage.fromCode(raw).takeIf { it != AppLanguage.AUTO }
        } ?: AppLanguage.defaultForSystemLocale()
        val mode = prefs[Keys.ENGINE_MODE]?.let { raw ->
            EngineMode.entries.firstOrNull { it.name == raw }
        } ?: EngineMode.HYBRID_LOCAL_OCR_CLOUD_TRANSLATE
        val ocrBackend = prefs[Keys.OCR_BACKEND]?.let { raw ->
            OcrBackend.entries.firstOrNull { it.name == raw }
        } ?: OcrBackend.PADDLE_OCR

        val rawUpdateRepo = prefs[Keys.UPDATE_REPO]?.trim()
        val isLegacyGithub = rawUpdateRepo.equals(AppSettings.LEGACY_GITHUB_UPDATE_REPO, ignoreCase = true) ||
            rawUpdateRepo.equals("https://github.com/${AppSettings.LEGACY_GITHUB_UPDATE_REPO}", ignoreCase = true)
        val isLegacyGitCodeDefault = presetVer < CURRENT_PRESET_PROFILE_VERSION && (
            rawUpdateRepo.equals(AppSettings.LEGACY_GITCODE_UPDATE_REPO, ignoreCase = true) ||
                rawUpdateRepo.equals("gitcode:qjwyhdd/TogetherSub", ignoreCase = true)
            )
        val resolvedUpdateRepo = if (
            rawUpdateRepo.isNullOrEmpty() ||
            isLegacyGithub ||
            isLegacyGitCodeDefault
        ) {
            AppSettings.DEFAULT_UPDATE_REPO
        } else {
            rawUpdateRepo
        }

        val forcePrivateDefaults = BuildConfig.PRIVATE_PRESET_TAG.isNotBlank() &&
            prefs[Keys.APPLIED_PRIVATE_PRESET] != BuildConfig.PRIVATE_PRESET_TAG

        return AppSettings(
            uiLanguage = uiLang,
            sourceLanguage = source,
            targetLanguage = target,
            engineMode = mode,
            ocrBackend = ocrBackend,
            enableMotionStaticSeparation = prefs[Keys.MOTION_STATIC_SEP] ?: true,
            enableStreamingTranslation = prefs[Keys.STREAMING_TRANSLATION] ?: true,
            autoIdentifyShow = prefs[Keys.AUTO_IDENTIFY_SHOW] ?: true,
            activeShowTitle = prefs[Keys.ACTIVE_SHOW_TITLE] ?: "",
            activeShowGlossary = prefs[Keys.ACTIVE_SHOW_GLOSSARY] ?: "",
            showHistoryOverlay = prefs[Keys.SHOW_HISTORY_OVERLAY] ?: true,
            hideSameLanguageSubtitle = prefs[Keys.HIDE_SAME_LANG] ?: true,
            enhanceSubtitleContrast = prefs[Keys.ENHANCE_CONTRAST] ?: true,
            captureIntervalMs = (prefs[Keys.CAPTURE_INTERVAL_MS] ?: 400L).coerceIn(200L, 1500L),
            frameDiffThreshold = (prefs[Keys.FRAME_DIFF_THRESHOLD] ?: 0.008f).coerceIn(0.003f, 0.15f),
            subtitleFontSizeSp = (prefs[Keys.SUB_FONT_SIZE] ?: 18f).coerceIn(13f, 32f),
            subtitleBgAlpha = (prefs[Keys.SUB_BG_ALPHA] ?: 0.74f).coerceIn(0.0f, 0.95f),
            subtitleMaxLines = (prefs[Keys.SUB_MAX_LINES] ?: 3).coerceIn(1, 5),
            apiBaseUrl = if (forcePrivateDefaults) AppSettings.DEFAULT_API_BASE_URL else (prefs[Keys.API_BASE_URL] ?: AppSettings.DEFAULT_API_BASE_URL),
            apiKey = if (forcePrivateDefaults) AppSettings.DEFAULT_API_KEY else (prefs[Keys.API_KEY] ?: AppSettings.DEFAULT_API_KEY),
            apiModel = if (forcePrivateDefaults) AppSettings.DEFAULT_API_MODEL else (prefs[Keys.API_MODEL] ?: AppSettings.DEFAULT_API_MODEL),
            visionApiBaseUrl = if (forcePrivateDefaults) AppSettings.DEFAULT_VISION_API_BASE_URL else (prefs[Keys.VISION_API_BASE_URL] ?: AppSettings.DEFAULT_VISION_API_BASE_URL),
            visionApiKey = if (forcePrivateDefaults) AppSettings.DEFAULT_VISION_API_KEY else (prefs[Keys.VISION_API_KEY] ?: AppSettings.DEFAULT_VISION_API_KEY),
            visionModel = if (forcePrivateDefaults) AppSettings.DEFAULT_VISION_MODEL else (prefs[Keys.VISION_MODEL] ?: AppSettings.DEFAULT_VISION_MODEL),
            tessMirrorBaseUrl = prefs[Keys.TESS_MIRROR_URL]
                ?: "https://cdn.jsdelivr.net/gh/tesseract-ocr/tessdata_fast@main",
            portraitCaptureRect = parseRect(prefs[Keys.PORTRAIT_RECT]) ?: NormalizedRect.DEFAULT_PORTRAIT,
            landscapeCaptureRect = parseRect(prefs[Keys.LANDSCAPE_RECT]) ?: NormalizedRect.DEFAULT_LANDSCAPE,
            portraitSubtitlePos = parsePos(prefs[Keys.PORTRAIT_SUB_POS]) ?: SubtitlePosition.DEFAULT_PORTRAIT,
            landscapeSubtitlePos = parsePos(prefs[Keys.LANDSCAPE_SUB_POS]) ?: SubtitlePosition.DEFAULT_LANDSCAPE,
            anchorSubtitleAbove = prefs[Keys.ANCHOR_SUBTITLE_ABOVE] ?: true,
            showSourceTextInOverlay = prefs[Keys.SHOW_SOURCE_IN_OVERLAY] ?: false,
            overlayLocked = prefs[Keys.OVERLAY_LOCKED] ?: false,
            borderHidden = prefs[Keys.BORDER_HIDDEN] ?: false,
            updateRepo = resolvedUpdateRepo,
            githubMirrorPrefix = prefs[Keys.GITHUB_MIRROR_PREFIX] ?: "",
            autoCheckUpdates = prefs[Keys.AUTO_CHECK_UPDATES] ?: true
        )
    }

    private fun serializeRect(r: NormalizedRect): String =
        "${r.left},${r.top},${r.right},${r.bottom}"

    private fun parseRect(raw: String?): NormalizedRect? {
        val parts = raw?.split(",") ?: return null
        if (parts.size != 4) return null
        val nums = parts.mapNotNull { it.toFloatOrNull() }
        if (nums.size != 4) return null
        return NormalizedRect(nums[0], nums[1], nums[2], nums[3]).clamped()
    }

    private fun serializePos(p: SubtitlePosition): String =
        "${p.centerXFraction},${p.topYFraction}"

    private fun parsePos(raw: String?): SubtitlePosition? {
        val parts = raw?.split(",") ?: return null
        if (parts.size != 2) return null
        val x = parts[0].toFloatOrNull() ?: return null
        val y = parts[1].toFloatOrNull() ?: return null
        return SubtitlePosition(x, y).clamped()
    }

    companion object {
        private const val CURRENT_PRESET_PROFILE_VERSION = 3
    }
}
