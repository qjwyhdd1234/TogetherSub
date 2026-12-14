package com.togethersub.app

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import com.togethersub.app.ocr.PaddleOcrPostProcessor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.DataInputStream
import java.io.File
import java.nio.FloatBuffer
import java.util.zip.GZIPInputStream

class PaddleOcrPostProcessorTest {

    private data class RawImage(val width: Int, val height: Int, val pixels: IntArray)

    @Test
    fun detInputSizeIsMultipleOf32AndRespectsMaxSide() {
        val (w1, h1) = PaddleOcrPostProcessor.computeDetInputSize(1000, 200, maxSideLen = 640)
        assertEquals(0, w1 % 32)
        assertEquals(0, h1 % 32)
        assertTrue(w1 <= 640)
        assertTrue(h1 >= 32)

        val (w2, h2) = PaddleOcrPostProcessor.computeDetInputSize(20, 15, maxSideLen = 640)
        assertEquals(32, w2)
        assertEquals(32, h2)
    }

    @Test
    fun recInputTensorUsesOfficialBgrChannelOrderAndMinusOneToOneRange() {
        val px = intArrayOf((0xFF shl 24) or (255 shl 16) or (127 shl 8) or 0)
        val tensor = PaddleOcrPostProcessor.buildRecInputTensor(px, 1, 1)
        assertEquals(3, tensor.size)
        assertEquals(-1f, tensor[0], 0.01f) // Channel 0 = B (0 -> -1)
        assertEquals(0f, tensor[1], 0.02f)  // Channel 1 = G (127 -> ~0)
        assertEquals(1f, tensor[2], 0.01f)  // Channel 2 = R (255 -> +1)
    }

    @Test
    fun extractsSortedSubtitleBoxesAndDropsTinyWatermarkFromProbMap() {
        val mapW = 128
        val mapH = 64
        val prob = FloatArray(mapW * mapH)

        // Tiny top-left watermark (6x4)
        for (y in 2..5) for (x in 4..9) prob[y * mapW + x] = 0.9f
        // Main subtitle row 1
        for (y in 18..30) for (x in 20..108) prob[y * mapW + x] = 0.92f
        // Main subtitle row 2
        for (y in 40..52) for (x in 30..98) prob[y * mapW + x] = 0.88f

        val boxes = PaddleOcrPostProcessor.extractTextBoxesFromProbMap(
            probMap = prob,
            mapW = mapW,
            mapH = mapH,
            origW = 640,
            origH = 320
        )
        assertEquals(2, boxes.size)
        assertTrue(boxes[0].top < boxes[1].top)
        assertTrue(boxes[0].width > 300)
    }

    @Test
    fun ctcDecoderCollapsesDuplicatesHandlesBlanksAndSpaceToken() {
        val dict = listOf("你", "好", "吗")
        val numClasses = 5 // 0:blank, 1:你, 2:好, 3:吗, 4:space
        val steps = listOf(1, 1, 0, 1, 4, 2, 0, 3)
        val probs = FloatArray(steps.size * numClasses)
        steps.forEachIndexed { t, cls -> probs[t * numClasses + cls] = 0.95f }
        val res = PaddleOcrPostProcessor.decodeCtc(probs, steps.size, numClasses, dict)
        assertEquals("你你 好吗", res.text)
        assertTrue(res.confidence > 0.9f)
    }

    @Test
    fun realBundledPaddleOcrV5OnnxRecognizesChineseAndRussianSubtitles() {
        val assetDir = resolveAssetDir()
        val detFile = File(assetDir, "ppocrv5_mobile_det.onnx")
        val recZhFile = File(assetDir, "ppocrv5_mobile_rec.onnx")
        val recRuFile = File(assetDir, "eslav_ppocrv5_mobile_rec.onnx")
        val dictZhFile = File(assetDir, "dict_zh.txt")
        val dictRuFile = File(assetDir, "dict_eslav.txt")

        assertTrue("Missing det model: ${detFile.absolutePath}", detFile.exists() && detFile.length() > 1_000_000L)
        assertTrue("Missing zh rec model", recZhFile.exists() && recZhFile.length() > 5_000_000L)
        assertTrue("Missing eslav rec model", recRuFile.exists() && recRuFile.length() > 3_000_000L)
        assertTrue("Missing dict_zh.txt", dictZhFile.exists() && dictZhFile.length() > 10_000L)
        assertTrue("Missing dict_eslav.txt", dictRuFile.exists() && dictRuFile.length() > 500L)

        val dictZh = PaddleOcrPostProcessor.parseDictionary(dictZhFile.readText(Charsets.UTF_8))
        val dictRu = PaddleOcrPostProcessor.parseDictionary(dictRuFile.readText(Charsets.UTF_8))

        val zhImg = loadTestResource("paddle_test_zh.argb.gz")
        val ruImg = loadTestResource("paddle_test_ru.argb.gz")

        val env = OrtEnvironment.getEnvironment()
        OrtSession.SessionOptions().use { opts ->
            env.createSession(detFile.absolutePath, opts).use { detSession ->
                env.createSession(recZhFile.absolutePath, opts).use { recZhSession ->
                    env.createSession(recRuFile.absolutePath, opts).use { recRuSession ->
                        val zhResult = runFullPipeline(env, detSession, recZhSession, dictZh, zhImg)
                        println("PaddleOCR v5 ZH test output: '$zhResult'")
                        assertTrue(
                            "Expected Chinese recognition to contain '爱情公寓', got: '$zhResult'",
                            zhResult.contains("爱情公寓")
                        )

                        val ruResult = runFullPipeline(env, detSession, recRuSession, dictRu, ruImg)
                        println("PaddleOCR v5 RU test output: '$ruResult'")
                        assertTrue(
                            "Expected Russian recognition to contain 'Привет', got: '$ruResult'",
                            ruResult.contains("Привет", ignoreCase = true)
                        )
                    }
                }
            }
        }
    }

    private fun resolveAssetDir(): File {
        val candidates = listOf(
            File("src/main/assets/paddleocr"),
            File("app/src/main/assets/paddleocr")
        )
        return candidates.firstOrNull { it.exists() } ?: candidates.first()
    }

    private fun loadTestResource(name: String): RawImage {
        val stream = requireNotNull(javaClass.classLoader?.getResourceAsStream(name)) {
            "Missing test resource $name"
        }
        DataInputStream(GZIPInputStream(stream)).use { dis ->
            val w = dis.readInt()
            val h = dis.readInt()
            val pixels = IntArray(w * h)
            for (i in pixels.indices) {
                pixels[i] = dis.readInt()
            }
            return RawImage(w, h, pixels)
        }
    }

    private fun cropRaw(src: RawImage, left: Int, top: Int, right: Int, bottom: Int): RawImage {
        val l = left.coerceIn(0, src.width - 1)
        val t = top.coerceIn(0, src.height - 1)
        val r = right.coerceIn(l + 1, src.width)
        val b = bottom.coerceIn(t + 1, src.height)
        val w = r - l
        val h = b - t
        val out = IntArray(w * h)
        for (y in 0 until h) {
            System.arraycopy(src.pixels, (t + y) * src.width + l, out, y * w, w)
        }
        return RawImage(w, h, out)
    }

    private fun scaleBilinear(src: RawImage, targetW: Int, targetH: Int): RawImage {
        val out = IntArray(targetW * targetH)
        val scaleX = src.width.toFloat() / targetW.toFloat()
        val scaleY = src.height.toFloat() / targetH.toFloat()
        for (y in 0 until targetH) {
            val sy = (y * scaleY).coerceIn(0f, (src.height - 1).toFloat())
            val y0 = sy.toInt()
            val y1 = (y0 + 1).coerceAtMost(src.height - 1)
            val wy = sy - y0
            for (x in 0 until targetW) {
                val sx = (x * scaleX).coerceIn(0f, (src.width - 1).toFloat())
                val x0 = sx.toInt()
                val x1 = (x0 + 1).coerceAtMost(src.width - 1)
                val wx = sx - x0

                val p00 = src.pixels[y0 * src.width + x0]
                val p10 = src.pixels[y0 * src.width + x1]
                val p01 = src.pixels[y1 * src.width + x0]
                val p11 = src.pixels[y1 * src.width + x1]

                val r = bilerp((p00 shr 16) and 0xFF, (p10 shr 16) and 0xFF, (p01 shr 16) and 0xFF, (p11 shr 16) and 0xFF, wx, wy)
                val g = bilerp((p00 shr 8) and 0xFF, (p10 shr 8) and 0xFF, (p01 shr 8) and 0xFF, (p11 shr 8) and 0xFF, wx, wy)
                val b = bilerp(p00 and 0xFF, p10 and 0xFF, p01 and 0xFF, p11 and 0xFF, wx, wy)
                out[y * targetW + x] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
        return RawImage(targetW, targetH, out)
    }

    private fun bilerp(c00: Int, c10: Int, c01: Int, c11: Int, wx: Float, wy: Float): Int {
        val top = c00 + (c10 - c00) * wx
        val bot = c01 + (c11 - c01) * wx
        return (top + (bot - top) * wy).toInt().coerceIn(0, 255)
    }

    private fun runFullPipeline(
        env: OrtEnvironment,
        detSession: OrtSession,
        recSession: OrtSession,
        dict: List<String>,
        img: RawImage
    ): String {
        val (inW, inH) = PaddleOcrPostProcessor.computeDetInputSize(img.width, img.height, 640)
        val detScaled = scaleBilinear(img, inW, inH)
        val detData = PaddleOcrPostProcessor.buildDetInputTensor(detScaled.pixels, inW, inH)

        val boxes = OnnxTensor.createTensor(
            env,
            FloatBuffer.wrap(detData),
            longArrayOf(1, 3, inH.toLong(), inW.toLong())
        ).use { inTensor ->
            detSession.run(mapOf(detSession.inputNames.first() to inTensor)).use { outs ->
                val outTensor = outs[0] as OnnxTensor
                val shape = (outTensor.info as TensorInfo).shape
                val mapH = shape[2].toInt()
                val mapW = shape[3].toInt()
                val buf = outTensor.floatBuffer
                val prob = FloatArray(buf.remaining())
                buf.get(prob)
                PaddleOcrPostProcessor.extractTextBoxesFromProbMap(prob, mapW, mapH, img.width, img.height)
            }
        }

        val crops = if (boxes.isNotEmpty()) {
            boxes.map { b -> cropRaw(img, b.left, b.top, b.right, b.bottom) }
        } else {
            listOf(img)
        }

        return crops.map { crop ->
            val recW = PaddleOcrPostProcessor.computeRecInputWidth(crop.width, crop.height)
            val recH = PaddleOcrPostProcessor.REC_INPUT_HEIGHT
            val recScaled = scaleBilinear(crop, recW, recH)
            val recData = PaddleOcrPostProcessor.buildRecInputTensor(recScaled.pixels, recW, recH)
            OnnxTensor.createTensor(
                env,
                FloatBuffer.wrap(recData),
                longArrayOf(1, 3, recH.toLong(), recW.toLong())
            ).use { inTensor ->
                recSession.run(mapOf(recSession.inputNames.first() to inTensor)).use { outs ->
                    val outTensor = outs[0] as OnnxTensor
                    val shape = (outTensor.info as TensorInfo).shape
                    val seqLen = shape[1].toInt()
                    val numClasses = shape[2].toInt()
                    assertTrue(
                        "Dictionary mismatch: numClasses=$numClasses vs dict.size=${dict.size}",
                        numClasses == dict.size + 1 || numClasses == dict.size + 2
                    )
                    val buf = outTensor.floatBuffer
                    val raw = FloatArray(buf.remaining())
                    buf.get(raw)
                    PaddleOcrPostProcessor.decodeCtc(raw, seqLen, numClasses, dict).text
                }
            }
        }.joinToString(" ").trim()
    }
}
