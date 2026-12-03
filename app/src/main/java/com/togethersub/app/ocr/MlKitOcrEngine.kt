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
        val lines = visionText.textBlocks.flatMap { block ->
            if (block.lines.isNotEmpty()) {
                block.lines.mapNotNull { line ->
                    val box = line.boundingBox
                    if (box != null) {
                        OcrLineBox(line.text, box.left, box.top, box.right, box.bottom)
                    } else null
                }
            } else {
                val box = block.boundingBox
                if (box != null) {
                    listOf(OcrLineBox(block.text, box.left, box.top, box.right, box.bottom))
                } else emptyList()
            }
        }
        if (lines.isNotEmpty()) {
            val assembled = OcrTextPostProcessor.assembleFilteredLines(lines)
            if (assembled.isNotBlank()) return assembled
        }
        return visionText.textBlocks
            .sortedBy { it.boundingBox?.top ?: 0 }
            .joinToString("\n") { it.text }
    }

    fun close() {
        runCatching { recognizer.close() }
    }
}
