package com.togethersub.app.ocr

import android.graphics.Bitmap
import com.googlecode.tesseract.android.TessBaseAPI
import com.togethersub.app.data.OfflineModelManager
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors

data class TesseractOcrResult(
    val text: String,
    val meanConfidence: Int
)

/**
 * Thread-safe wrapper around Tesseract4Android for offline Russian (rus),
 * English (eng), and fallback Chinese (chi_sim) subtitle recognition.
 */
class TesseractOcrEngine(
    private val modelManager: OfflineModelManager
) {
    private val singleThreadDispatcher = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private var tessApi: TessBaseAPI? = null
    private var activeLangSpec: String? = null

    suspend fun recognize(
        bitmap: Bitmap,
        langSpec: String,
        enhanceContrast: Boolean
    ): TesseractOcrResult = withContext(singleThreadDispatcher) {
        modelManager.copyBundledTessDataIfAny()

        val api = ensureInitialized(langSpec) ?: return@withContext TesseractOcrResult("", 0)
        val prepared = ImagePreprocessor.prepareForTesseract(bitmap, enhanceContrast)
        try {
            api.setPageSegMode(TessBaseAPI.PageSegMode.PSM_SINGLE_BLOCK)
            api.setImage(prepared)
            val text = api.utF8Text?.trim().orEmpty()
            val conf = if (text.isEmpty()) 0 else api.meanConfidence().coerceIn(0, 100)
            TesseractOcrResult(text = text, meanConfidence = conf)
        } finally {
            if (prepared !== bitmap && !prepared.isRecycled) {
                prepared.recycle()
            }
        }
    }

    private fun ensureInitialized(langSpec: String): TessBaseAPI? {
        if (tessApi != null && activeLangSpec == langSpec) {
            return tessApi
        }
        tessApi?.let {
            runCatching { it.recycle() }
        }
        tessApi = null
        activeLangSpec = null

        val instance = TessBaseAPI()
        val ok = runCatching {
            instance.init(modelManager.tesseractRootDir.absolutePath, langSpec)
        }.getOrDefault(false)

        if (!ok) {
            runCatching { instance.recycle() }
            return null
        }

        tessApi = instance
        activeLangSpec = langSpec
        return instance
    }

    suspend fun release() = withContext(singleThreadDispatcher) {
        tessApi?.let { runCatching { it.recycle() } }
        tessApi = null
        activeLangSpec = null
    }
}
