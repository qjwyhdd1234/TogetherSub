package com.togethersub.app.ocr

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import kotlinx.coroutines.tasks.await

/**
 * On-device ML Kit OCR supporting Chinese (ZH) and Latin/English (EN).
 * Note: ML Kit on-device text recognition does not support Cyrillic (Russian).
 */
class MlKitOcrEngine {

    private val recognizer by lazy {
        TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
    }

    suspend fun recognize(bitmap: Bitmap): String {
        val image = InputImage.fromBitmap(bitmap, 0)
        val visionText = recognizer.process(image).await()
        if (visionText.textBlocks.isEmpty()) return ""
        return visionText.textBlocks
            .sortedBy { it.boundingBox?.top ?: 0 }
            .joinToString("\n") { it.text }
    }

    fun close() {
        runCatching { recognizer.close() }
    }
}
