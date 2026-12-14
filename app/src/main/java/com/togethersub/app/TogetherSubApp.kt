package com.togethersub.app

import android.app.Application
import android.graphics.Bitmap
import com.togethersub.app.data.OfflineModelManager
import com.togethersub.app.data.SettingsRepository
import com.togethersub.app.model.SubtitleState
import com.togethersub.app.ocr.CloudVisionOcrEngine
import com.togethersub.app.ocr.MlKitOcrEngine
import com.togethersub.app.ocr.OcrCoordinator
import com.togethersub.app.ocr.PaddleOcrEngine
import com.togethersub.app.ocr.TesseractOcrEngine
import com.togethersub.app.translate.MlKitTranslationEngine
import com.togethersub.app.translate.OpenAiTranslationEngine
import com.togethersub.app.translate.ShowContextManager
import com.togethersub.app.translate.TranslationCache
import com.togethersub.app.translate.TranslationCoordinator
import com.togethersub.app.updater.AppUpdater
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

class AppContainer(app: Application) {

    val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()

    // Tighter timeout for real-time subtitle translation so slow cross-border packets fail fast
    val translationHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .writeTimeout(6, TimeUnit.SECONDS)
        .build()

    val settingsRepository = SettingsRepository(app)
    val offlineModelManager = OfflineModelManager(app, httpClient)
    val appUpdater = AppUpdater(app, httpClient)

    val paddleOcrEngine = PaddleOcrEngine(app)
    val mlKitOcrEngine = MlKitOcrEngine()
    val tesseractOcrEngine = TesseractOcrEngine(offlineModelManager)
    val cloudVisionOcrEngine = CloudVisionOcrEngine(translationHttpClient)

    val ocrCoordinator = OcrCoordinator(
        paddleOcrEngine = paddleOcrEngine,
        mlKitOcrEngine = mlKitOcrEngine,
        tesseractOcrEngine = tesseractOcrEngine,
        cloudVisionOcrEngine = cloudVisionOcrEngine,
        offlineModelManager = offlineModelManager
    )

    val translationCache = TranslationCache()
    val mlKitTranslationEngine = MlKitTranslationEngine()
    val openAiTranslationEngine = OpenAiTranslationEngine(translationHttpClient)
    val showContextManager = ShowContextManager(httpClient)

    val translationCoordinator = TranslationCoordinator(
        cache = translationCache,
        mlKitEngine = mlKitTranslationEngine,
        openAiEngine = openAiTranslationEngine
    )

    private val _subtitleState = MutableStateFlow(SubtitleState())
    val subtitleState: StateFlow<SubtitleState> = _subtitleState.asStateFlow()

    private val _latestCropPreview = MutableStateFlow<Bitmap?>(null)
    val latestCropPreview: StateFlow<Bitmap?> = _latestCropPreview.asStateFlow()

    fun updateSubtitleState(transform: (SubtitleState) -> SubtitleState) {
        _subtitleState.update(transform)
    }

    fun updateCropPreview(source: Bitmap?) {
        if (source == null || source.isRecycled) {
            _latestCropPreview.value = null
            return
        }
        val maxW = 480
        val copy = if (source.width > maxW && source.width > 0) {
            val scale = maxW.toFloat() / source.width.toFloat()
            val targetH = (source.height * scale).toInt().coerceAtLeast(16)
            Bitmap.createScaledBitmap(source, maxW, targetH, true)
        } else {
            source.copy(Bitmap.Config.ARGB_8888, false)
        }
        _latestCropPreview.value = copy
    }
}

class TogetherSubApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
