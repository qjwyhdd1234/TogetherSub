package com.togethersub.app.model

import com.togethersub.app.BuildConfig
import kotlin.math.roundToInt

enum class UiLanguage(val code: String) {
    SYSTEM("system"),
    ZH("zh"),
    EN("en"),
    RU("ru");

    companion object {
        fun fromCode(code: String?): UiLanguage {
            return entries.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: SYSTEM
        }
    }
}

enum class EngineMode(
    val title: String,
    val subtitle: String
) {
    OFFLINE_ONLY(
        title = "纯离线本地模式",
        subtitle = "本地 OCR + ML Kit 离线翻译（无网可用，零 API 费用）"
    ),
    HYBRID_LOCAL_OCR_CLOUD_TRANSLATE(
        title = "本地 OCR + 云端 AI 翻译",
        subtitle = "本地识字延迟低 + 大模型上下文润色（断网自动切回离线）"
    ),
    CLOUD_VISION_DIRECT(
        title = "云端视觉直译模式",
        subtitle = "直接发送字幕截图给多模态 AI 识图翻译（适合花体/极低对比度字幕）"
    )
}

enum class OcrBackend(
    val title: String,
    val subtitle: String
) {
    PADDLE_OCR(
        title = "PaddleOCR PP-OCRv5（推荐默认）",
        subtitle = "离线内置中/英/俄高精度影视字幕模型，抗花背景和描边能力最强"
    ),
    MLKIT_TESSERACT(
        title = "ML Kit + Tesseract（兼容备用）",
        subtitle = "原版轻量引擎，适合作为老机型或极端场景的对比备用"
    )
}

data class SubtitleHistoryItem(
    val sourceText: String,
    val translatedText: String,
    val timestampMs: Long = System.currentTimeMillis()
)

/**
 * Normalized screen-space rectangle in [0f, 1f] coordinates so portrait & landscape
 * Togetherly layouts remain consistent across different device resolutions.
 */
data class NormalizedRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
) {
    val width: Float get() = (right - left).coerceAtLeast(0f)
    val height: Float get() = (bottom - top).coerceAtLeast(0f)

    fun clamped(minWidth: Float = 0.14f, minHeight: Float = 0.05f): NormalizedRect {
        val w = width.coerceIn(minWidth, 1f)
        val h = height.coerceIn(minHeight, 0.8f)
        val l = left.coerceIn(0f, (1f - w).coerceAtLeast(0f))
        val t = top.coerceIn(0f, (1f - h).coerceAtLeast(0f))
        return NormalizedRect(
            left = l,
            top = t,
            right = (l + w).coerceAtMost(1f),
            bottom = (t + h).coerceAtMost(1f)
        )
    }

    fun toPixelBounds(screenWidth: Int, screenHeight: Int): IntRect {
        val safe = clamped()
        val l = (safe.left * screenWidth).roundToInt().coerceIn(0, (screenWidth - 1).coerceAtLeast(0))
        val t = (safe.top * screenHeight).roundToInt().coerceIn(0, (screenHeight - 1).coerceAtLeast(0))
        val r = (safe.right * screenWidth).roundToInt().coerceIn(l + 1, screenWidth.coerceAtLeast(l + 1))
        val b = (safe.bottom * screenHeight).roundToInt().coerceIn(t + 1, screenHeight.coerceAtLeast(t + 1))
        return IntRect(l, t, r, b)
    }

    companion object {
        // Togetherly portrait Watch Together usually places the video in the upper half.
        val DEFAULT_PORTRAIT = NormalizedRect(0.05f, 0.30f, 0.95f, 0.41f)
        val DEFAULT_LANDSCAPE = NormalizedRect(0.14f, 0.77f, 0.86f, 0.91f)

        fun fromPixelBounds(
            left: Int,
            top: Int,
            right: Int,
            bottom: Int,
            screenWidth: Int,
            screenHeight: Int
        ): NormalizedRect {
            if (screenWidth <= 0 || screenHeight <= 0) return DEFAULT_PORTRAIT
            return NormalizedRect(
                left = left.toFloat() / screenWidth,
                top = top.toFloat() / screenHeight,
                right = right.toFloat() / screenWidth,
                bottom = bottom.toFloat() / screenHeight
            ).clamped()
        }
    }
}

data class IntRect(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int
) {
    val width: Int get() = (right - left).coerceAtLeast(0)
    val height: Int get() = (bottom - top).coerceAtLeast(0)

    fun intersect(other: IntRect): IntRect? {
        val l = maxOf(left, other.left)
        val t = maxOf(top, other.top)
        val r = minOf(right, other.right)
        val b = minOf(bottom, other.bottom)
        return if (r > l && b > t) IntRect(l, t, r, b) else null
    }
}

data class SubtitlePosition(
    val centerXFraction: Float,
    val topYFraction: Float
) {
    fun clamped(): SubtitlePosition = SubtitlePosition(
        centerXFraction = centerXFraction.coerceIn(0.1f, 0.9f),
        topYFraction = topYFraction.coerceIn(0.02f, 0.90f)
    )

    companion object {
        // Placed just beneath the portrait Togetherly video viewport by default
        val DEFAULT_PORTRAIT = SubtitlePosition(0.5f, 0.43f)
        val DEFAULT_LANDSCAPE = SubtitlePosition(0.5f, 0.67f)

        /**
         * Places the translated subtitle bar centered right above [captureRect] so its bottom edge
         * stays clear of the original subtitles even when wrapping to 2-3 lines. Falls back just
         * below [captureRect] if there is not enough room near the top edge of the screen.
         */
        fun computeAnchoredOrigin(
            captureRect: IntRect,
            subtitleWidth: Int,
            subtitleHeight: Int,
            screenWidth: Int,
            screenHeight: Int,
            gapPx: Int,
            edgeMarginPx: Int
        ): Pair<Int, Int> {
            val safeW = subtitleWidth.coerceAtLeast(1)
            val safeH = subtitleHeight.coerceAtLeast(1)
            val maxX = (screenWidth - safeW).coerceAtLeast(0)
            val maxY = (screenHeight - safeH).coerceAtLeast(0)

            val centerX = (captureRect.left + captureRect.right) / 2f
            val x = (centerX - safeW / 2f).roundToInt().coerceIn(0, maxX)

            val aboveTop = captureRect.top - gapPx - safeH
            val minTop = edgeMarginPx.coerceAtMost(maxY)
            val y = if (aboveTop >= minTop) {
                aboveTop.coerceIn(0, maxY)
            } else {
                val belowTop = captureRect.bottom + gapPx
                val bottomLimit = (screenHeight - edgeMarginPx).coerceAtLeast(safeH)
                if (belowTop + safeH <= bottomLimit) {
                    belowTop.coerceIn(0, maxY)
                } else {
                    aboveTop.coerceIn(0, maxY)
                }
            }
            return x to y
        }
    }
}

data class AppSettings(
    val uiLanguage: UiLanguage = UiLanguage.SYSTEM,
    val sourceLanguage: AppLanguage = AppLanguage.defaultSourceForSystemLocale(),
    val targetLanguage: AppLanguage = AppLanguage.defaultForSystemLocale(),
    val engineMode: EngineMode = EngineMode.HYBRID_LOCAL_OCR_CLOUD_TRANSLATE,
    val ocrBackend: OcrBackend = OcrBackend.PADDLE_OCR,
    val enableMotionStaticSeparation: Boolean = true,
    val enableStreamingTranslation: Boolean = true,
    val autoIdentifyShow: Boolean = true,
    val activeShowTitle: String = "",
    val activeShowGlossary: String = "",
    val showHistoryOverlay: Boolean = true,
    val hideSameLanguageSubtitle: Boolean = true,
    val enhanceSubtitleContrast: Boolean = true,
    val captureIntervalMs: Long = 400L,
    val frameDiffThreshold: Float = 0.008f,
    val subtitleFontSizeSp: Float = 18f,
    val subtitleBgAlpha: Float = 0.74f,
    val subtitleMaxLines: Int = 3,
    val apiBaseUrl: String = DEFAULT_API_BASE_URL,
    val apiKey: String = DEFAULT_API_KEY,
    val apiModel: String = DEFAULT_API_MODEL,
    val visionApiBaseUrl: String = DEFAULT_VISION_API_BASE_URL,
    val visionApiKey: String = DEFAULT_VISION_API_KEY,
    val visionModel: String = DEFAULT_VISION_MODEL,
    val tessMirrorBaseUrl: String = "https://cdn.jsdelivr.net/gh/tesseract-ocr/tessdata_fast@main",
    val portraitCaptureRect: NormalizedRect = NormalizedRect.DEFAULT_PORTRAIT,
    val landscapeCaptureRect: NormalizedRect = NormalizedRect.DEFAULT_LANDSCAPE,
    val portraitSubtitlePos: SubtitlePosition = SubtitlePosition.DEFAULT_PORTRAIT,
    val landscapeSubtitlePos: SubtitlePosition = SubtitlePosition.DEFAULT_LANDSCAPE,
    val anchorSubtitleAbove: Boolean = true,
    val showSourceTextInOverlay: Boolean = false,
    val overlayLocked: Boolean = false,
    val borderHidden: Boolean = false,
    val updateRepo: String = DEFAULT_UPDATE_REPO,
    val githubMirrorPrefix: String = "",
    val autoCheckUpdates: Boolean = true
) {
    companion object {
        val DEFAULT_API_BASE_URL: String get() = BuildConfig.DEFAULT_API_BASE_URL
        val DEFAULT_API_MODEL: String get() = BuildConfig.DEFAULT_API_MODEL
        val DEFAULT_API_KEY: String get() = BuildConfig.DEFAULT_API_KEY
        val DEFAULT_VISION_API_BASE_URL: String get() = BuildConfig.DEFAULT_VISION_API_BASE_URL
        val DEFAULT_VISION_MODEL: String get() = BuildConfig.DEFAULT_VISION_MODEL
        val DEFAULT_VISION_API_KEY: String get() = BuildConfig.DEFAULT_VISION_API_KEY
        const val LEGACY_GITHUB_UPDATE_REPO = "daniubidani-debug/TogetherSub"
        const val LEGACY_GITCODE_UPDATE_REPO = "https://gitcode.com/qjwyhdd/TogetherSub"
        const val DEFAULT_UPDATE_REPO = "https://github.com/qjwyhdd1234/TogetherSub"
    }
}
