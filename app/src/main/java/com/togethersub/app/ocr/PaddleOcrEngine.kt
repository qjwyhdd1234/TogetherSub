package com.togethersub.app.ocr

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import android.content.Context
import android.graphics.Bitmap
import com.togethersub.app.model.AppLanguage
import com.togethersub.app.model.IntRect
import com.togethersub.app.model.ScriptDetector
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.nio.FloatBuffer

data class PaddleOcrOutput(
    val text: String,
    val confidence: Float,
    val engineTag: String
)

enum class PaddleScriptModel {
    ZH_EN,
    ESLAV_RU_EN
}

/**
 * On-device PaddleOCR PP-OCRv5 Mobile engine powered by ONNX Runtime Android.
 * Bundles:
 *  - ppocrv5_mobile_det.onnx (script-agnostic text detection for ZH / EN / RU)
 *  - ppocrv5_mobile_rec.onnx + dict_zh.txt (Chinese Simplified/Traditional + English)
 *  - eslav_ppocrv5_mobile_rec.onnx + dict_eslav.txt (Russian / Cyrillic + English)
 */
class PaddleOcrEngine(
    private val context: Context
) {
    private val mutex = Mutex()
    private val modelDir: File get() = File(context.filesDir, "paddleocr_v5")

    private var ortEnv: OrtEnvironment? = null
    private var detSession: OrtSession? = null
    private var recZhSession: OrtSession? = null
    private var recEslavSession: OrtSession? = null
    private var zhDict: List<String> = emptyList()
    private var eslavDict: List<String> = emptyList()

    fun isBundledAvailable(): Boolean {
        val files = runCatching { context.assets.list(ASSET_DIR) }.getOrNull().orEmpty().toSet()
        return DET_MODEL_FILE in files &&
            REC_ZH_MODEL_FILE in files &&
            REC_ESLAV_MODEL_FILE in files &&
            DICT_ZH_FILE in files &&
            DICT_ESLAV_FILE in files
    }

    /**
     * Pre-extracts and initializes the required ONNX sessions in the background on app launch
     * so the first captured subtitle frame runs immediately with zero cold-start stutter.
     */
    suspend fun warmUp(sourcePreference: AppLanguage) = withContext(Dispatchers.IO) {
        if (!isBundledAvailable()) return@withContext
        runCatching {
            mutex.withLock {
                ensureInitialized(
                    needZh = sourcePreference != AppLanguage.RU,
                    needEslav = sourcePreference == AppLanguage.RU
                )
            }
        }
    }

    /**
     * Recognizes subtitle text from [bitmap] for the requested [sourcePreference].
     * In AUTO mode, detection runs ONCE and Cyrillic recognition only runs on the already-detected
     * boxes when Chinese/English output isn't unambiguously clean, keeping latency low.
     */
    suspend fun recognizeSubtitle(
        bitmap: Bitmap,
        sourcePreference: AppLanguage
    ): PaddleOcrOutput? = withContext(Dispatchers.Default) {
        mutex.withLock {
            ensureInitialized(needZh = sourcePreference != AppLanguage.RU, needEslav = sourcePreference == AppLanguage.RU || sourcePreference == AppLanguage.AUTO)
            val boxes = detectBoxesInternal(bitmap, maxSideLen = 640, maxBoxes = 8)

            when (sourcePreference) {
                AppLanguage.RU -> {
                    recognizeWithModelInternal(bitmap, boxes, PaddleScriptModel.ESLAV_RU_EN)
                }

                AppLanguage.ZH, AppLanguage.EN -> {
                    recognizeWithModelInternal(bitmap, boxes, PaddleScriptModel.ZH_EN)
                }

                AppLanguage.AUTO -> {
                    val zhOut = recognizeWithModelInternal(bitmap, boxes, PaddleScriptModel.ZH_EN)
                    val zhClean = zhOut?.text?.let { OcrTextPostProcessor.cleanSubtitleText(it) }.orEmpty()
                    val zhStats = ScriptDetector.analyze(zhClean)

                    // Fast path: high-confidence pure Chinese or English skips second recognizer
                    if (zhOut != null && zhClean.isNotEmpty()) {
                        val strongZh = zhStats.cjkCount >= 3 && zhStats.latinCount <= 1 && zhStats.junkCount == 0 && zhOut.confidence >= 0.72f
                        val strongEn = zhStats.latinCount >= 5 && zhStats.cjkCount == 0 && zhStats.junkCount == 0 && zhOut.confidence >= 0.80f
                        if (strongZh || strongEn) {
                            return@withLock zhOut
                        }
                    }

                    val ruOut = recognizeWithModelInternal(bitmap, boxes, PaddleScriptModel.ESLAV_RU_EN)
                    chooseBetterAutoOutput(zhOut, ruOut)
                }
            }
        }
    }

    /**
     * Scans a full-screen frame (e.g., YouTube/Togetherly video title bar & header) to extract
     * readable text clues for automatic movie/TV-show identification.
     */
    suspend fun recognizeFullScreenTitles(fullScreenBitmap: Bitmap): String = withContext(Dispatchers.Default) {
        mutex.withLock {
            ensureInitialized(needZh = true, needEslav = false)
            val boxes = detectBoxesInternal(fullScreenBitmap, maxSideLen = 768, maxBoxes = 16)
            if (boxes.isEmpty()) return@withLock ""
            val lines = mutableListOf<OcrLineBox>()
            for (box in boxes) {
                val rec = recognizeBoxInternal(fullScreenBitmap, box, PaddleScriptModel.ZH_EN)
                if (rec.text.isNotBlank() && rec.confidence >= 0.55f) {
                    lines.add(OcrLineBox(rec.text, box.left, box.top, box.right, box.bottom))
                }
            }
            OcrTextPostProcessor.assembleFilteredLines(lines)
        }
    }

    private fun chooseBetterAutoOutput(
        zhOut: PaddleOcrOutput?,
        ruOut: PaddleOcrOutput?
    ): PaddleOcrOutput? {
        val zhClean = zhOut?.text?.let { OcrTextPostProcessor.cleanSubtitleText(it) }.orEmpty()
        val ruClean = ruOut?.text?.let { OcrTextPostProcessor.cleanSubtitleText(it) }.orEmpty()
        if (zhClean.isEmpty()) return ruOut?.takeIf { ruClean.isNotEmpty() }
        if (ruClean.isEmpty()) return zhOut

        val zhScore = ScriptDetector.scoreOcrQuality(zhClean, AppLanguage.AUTO) + (zhOut?.confidence ?: 0f) * 10.0
        val ruScore = ScriptDetector.scoreOcrQuality(ruClean, AppLanguage.AUTO) + (ruOut?.confidence ?: 0f) * 10.0
        return if (ruScore > zhScore + 1.0) ruOut else zhOut
    }

    private fun recognizeWithModelInternal(
        bitmap: Bitmap,
        boxes: List<IntRect>,
        model: PaddleScriptModel
    ): PaddleOcrOutput? {
        val tag = when (model) {
            PaddleScriptModel.ZH_EN -> "PaddleOCR v5 (ZH/EN)"
            PaddleScriptModel.ESLAV_RU_EN -> "PaddleOCR v5 (RU/EN)"
        }

        if (boxes.isNotEmpty()) {
            val lineBoxes = mutableListOf<OcrLineBox>()
            var confSum = 0f
            for (box in boxes) {
                val rec = recognizeBoxInternal(bitmap, box, model)
                if (rec.text.isNotBlank() && rec.confidence >= MIN_BOX_CONFIDENCE) {
                    lineBoxes.add(OcrLineBox(rec.text, box.left, box.top, box.right, box.bottom))
                    confSum += rec.confidence
                }
            }
            if (lineBoxes.isNotEmpty()) {
                val assembled = OcrTextPostProcessor.assembleFilteredLines(lineBoxes)
                if (assembled.isNotBlank()) {
                    return PaddleOcrOutput(
                        text = assembled,
                        confidence = confSum / lineBoxes.size.toFloat(),
                        engineTag = tag
                    )
                }
            }
        }

        // Fallback for very short or tightly cropped single-line strips where DBNet missed
        if (bitmap.height in 16..240 && bitmap.width >= 24) {
            val direct = recognizeSingleBitmapInternal(bitmap, model)
            if (direct.text.isNotBlank() && direct.confidence >= MIN_DIRECT_FALLBACK_CONFIDENCE) {
                return PaddleOcrOutput(
                    text = direct.text,
                    confidence = direct.confidence,
                    engineTag = "$tag · 直读"
                )
            }
        }

        return null
    }

    private fun detectBoxesInternal(bitmap: Bitmap, maxSideLen: Int, maxBoxes: Int): List<IntRect> {
        val env = ortEnv ?: return emptyList()
        val session = detSession ?: return emptyList()
        val (inW, inH) = PaddleOcrPostProcessor.computeDetInputSize(bitmap.width, bitmap.height, maxSideLen)
        val scaled = if (bitmap.width == inW && bitmap.height == inH) {
            bitmap
        } else {
            Bitmap.createScaledBitmap(bitmap, inW, inH, true)
        }
        val pixels = IntArray(inW * inH)
        scaled.getPixels(pixels, 0, inW, 0, 0, inW, inH)
        if (scaled !== bitmap && !scaled.isRecycled) scaled.recycle()

        val tensorData = PaddleOcrPostProcessor.buildDetInputTensor(pixels, inW, inH)
        val inputName = session.inputNames.first()
        val shape = longArrayOf(1L, 3L, inH.toLong(), inW.toLong())

        OnnxTensor.createTensor(env, FloatBuffer.wrap(tensorData), shape).use { inputTensor ->
            session.run(mapOf(inputName to inputTensor)).use { outputs ->
                val outTensor = outputs[0] as OnnxTensor
                val outShape = (outTensor.info as TensorInfo).shape
                val mapH = outShape.getOrNull(2)?.toInt() ?: inH
                val mapW = outShape.getOrNull(3)?.toInt() ?: inW
                val buf = outTensor.floatBuffer
                val probMap = FloatArray(buf.remaining())
                buf.get(probMap)
                return PaddleOcrPostProcessor.extractTextBoxesFromProbMap(
                    probMap = probMap,
                    mapW = mapW,
                    mapH = mapH,
                    origW = bitmap.width,
                    origH = bitmap.height,
                    maxBoxes = maxBoxes
                )
            }
        }
    }

    private fun recognizeBoxInternal(
        source: Bitmap,
        box: IntRect,
        model: PaddleScriptModel
    ): PaddleRecResult {
        val padX = (box.height * 0.10f).toInt().coerceIn(2, 10)
        val padY = (box.height * 0.08f).toInt().coerceIn(2, 8)
        val l = (box.left - padX).coerceIn(0, (source.width - 1).coerceAtLeast(0))
        val t = (box.top - padY).coerceIn(0, (source.height - 1).coerceAtLeast(0))
        val r = (box.right + padX).coerceIn(l + 1, source.width)
        val b = (box.bottom + padY).coerceIn(t + 1, source.height)
        val w = r - l
        val h = b - t
        if (w < 6 || h < 6) return PaddleRecResult("", 0f)

        val crop = Bitmap.createBitmap(source, l, t, w, h)
        return try {
            recognizeSingleBitmapInternal(crop, model)
        } finally {
            if (!crop.isRecycled) crop.recycle()
        }
    }

    private fun recognizeSingleBitmapInternal(
        crop: Bitmap,
        model: PaddleScriptModel
    ): PaddleRecResult {
        val env = ortEnv ?: return PaddleRecResult("", 0f)
        val session = when (model) {
            PaddleScriptModel.ZH_EN -> recZhSession
            PaddleScriptModel.ESLAV_RU_EN -> recEslavSession
        } ?: return PaddleRecResult("", 0f)
        val dict = when (model) {
            PaddleScriptModel.ZH_EN -> zhDict
            PaddleScriptModel.ESLAV_RU_EN -> eslavDict
        }
        if (dict.isEmpty()) return PaddleRecResult("", 0f)

        val targetH = PaddleOcrPostProcessor.REC_INPUT_HEIGHT
        val targetW = PaddleOcrPostProcessor.computeRecInputWidth(crop.width, crop.height)
        val resized = if (crop.width == targetW && crop.height == targetH) {
            crop
        } else {
            Bitmap.createScaledBitmap(crop, targetW, targetH, true)
        }
        val pixels = IntArray(targetW * targetH)
        resized.getPixels(pixels, 0, targetW, 0, 0, targetW, targetH)
        if (resized !== crop && !resized.isRecycled) resized.recycle()

        val tensorData = PaddleOcrPostProcessor.buildRecInputTensor(pixels, targetW, targetH)
        val inputName = session.inputNames.first()
        val shape = longArrayOf(1L, 3L, targetH.toLong(), targetW.toLong())

        OnnxTensor.createTensor(env, FloatBuffer.wrap(tensorData), shape).use { inputTensor ->
            session.run(mapOf(inputName to inputTensor)).use { outputs ->
                val outTensor = outputs[0] as OnnxTensor
                val outShape = (outTensor.info as TensorInfo).shape
                if (outShape.size < 3) return PaddleRecResult("", 0f)
                val seqLen = outShape[1].toInt()
                val numClasses = outShape[2].toInt()
                val buf = outTensor.floatBuffer
                val raw = FloatArray(buf.remaining())
                buf.get(raw)
                return PaddleOcrPostProcessor.decodeCtc(raw, seqLen, numClasses, dict)
            }
        }
    }

    private fun ensureInitialized(needZh: Boolean, needEslav: Boolean) {
        val env = ortEnv ?: OrtEnvironment.getEnvironment().also { ortEnv = it }
        if (!modelDir.exists()) modelDir.mkdirs()

        val threads = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)

        if (detSession == null) {
            val detFile = ensureAssetExtracted(DET_MODEL_FILE)
            detSession = createSession(env, detFile, threads)
        }
        if (needZh && recZhSession == null) {
            val recFile = ensureAssetExtracted(REC_ZH_MODEL_FILE)
            zhDict = readAssetDict(DICT_ZH_FILE)
            recZhSession = createSession(env, recFile, threads)
        }
        if (needEslav && recEslavSession == null) {
            val recFile = ensureAssetExtracted(REC_ESLAV_MODEL_FILE)
            eslavDict = readAssetDict(DICT_ESLAV_FILE)
            recEslavSession = createSession(env, recFile, threads)
        }
    }

    private fun createSession(env: OrtEnvironment, modelFile: File, threads: Int): OrtSession {
        val opts = OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(threads)
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
        }
        return opts.use { env.createSession(modelFile.absolutePath, it) }
    }

    private fun ensureAssetExtracted(fileName: String): File {
        val outFile = File(modelDir, fileName)
        val assetPath = "$ASSET_DIR/$fileName"
        if (outFile.exists() && outFile.length() > 1024L) {
            return outFile
        }
        val tmpFile = File(modelDir, "$fileName.tmp")
        context.assets.open(assetPath).use { input ->
            FileOutputStream(tmpFile).use { output ->
                input.copyTo(output, bufferSize = 32 * 1024)
            }
        }
        if (outFile.exists()) outFile.delete()
        if (!tmpFile.renameTo(outFile)) {
            tmpFile.copyTo(outFile, overwrite = true)
            tmpFile.delete()
        }
        return outFile
    }

    private fun readAssetDict(fileName: String): List<String> {
        val text = context.assets.open("$ASSET_DIR/$fileName").bufferedReader(Charsets.UTF_8).use { it.readText() }
        return PaddleOcrPostProcessor.parseDictionary(text)
    }

    suspend fun release() = withContext(Dispatchers.IO) {
        mutex.withLock {
            runCatching { detSession?.close() }
            runCatching { recZhSession?.close() }
            runCatching { recEslavSession?.close() }
            detSession = null
            recZhSession = null
            recEslavSession = null
        }
    }

    companion object {
        const val ASSET_DIR = "paddleocr"
        const val DET_MODEL_FILE = "ppocrv5_mobile_det.onnx"
        const val REC_ZH_MODEL_FILE = "ppocrv5_mobile_rec.onnx"
        const val REC_ESLAV_MODEL_FILE = "eslav_ppocrv5_mobile_rec.onnx"
        const val DICT_ZH_FILE = "dict_zh.txt"
        const val DICT_ESLAV_FILE = "dict_eslav.txt"

        private const val MIN_BOX_CONFIDENCE = 0.48f
        private const val MIN_DIRECT_FALLBACK_CONFIDENCE = 0.64f
    }
}
