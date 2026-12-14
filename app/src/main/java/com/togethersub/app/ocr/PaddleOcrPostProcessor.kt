package com.togethersub.app.ocr

import com.togethersub.app.model.IntRect
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class PaddleRecResult(
    val text: String,
    val confidence: Float
)

/**
 * Pure-Kotlin pre-processing & post-processing for PaddleOCR PP-OCRv5 Mobile ONNX models.
 * Deliberately free of Android Bitmap / OpenCV dependencies so every stage is directly
 * unit-tested on JVM with real ONNX Runtime weights.
 */
object PaddleOcrPostProcessor {

    // Official PP-OCRv5_mobile_det NormalizeImage parameters (ImageNet mean/std in HWC BGR order)
    private val DET_MEAN = floatArrayOf(0.485f, 0.456f, 0.406f)
    private val DET_STD = floatArrayOf(0.229f, 0.224f, 0.225f)

    const val REC_INPUT_HEIGHT = 48

    /**
     * Computes target (width, height) multiples of 32 for PP-OCRv5_mobile_det.
     */
    fun computeDetInputSize(origW: Int, origH: Int, maxSideLen: Int = 640): Pair<Int, Int> {
        val safeW = origW.coerceAtLeast(1)
        val safeH = origH.coerceAtLeast(1)
        val maxDim = max(safeW, safeH)
        val ratio = if (maxDim > maxSideLen) maxSideLen.toFloat() / maxDim.toFloat() else 1f
        val targetW = (((safeW * ratio) / 32f).roundToInt().coerceAtLeast(1)) * 32
        val targetH = (((safeH * ratio) / 32f).roundToInt().coerceAtLeast(1)) * 32
        return targetW to targetH
    }

    /**
     * Computes target width for PP-OCRv5_mobile_rec (fixed height = 48, dynamic aspect-preserving width).
     */
    fun computeRecInputWidth(origW: Int, origH: Int, maxWidth: Int = 1280): Int {
        val safeW = origW.coerceAtLeast(1)
        val safeH = origH.coerceAtLeast(1)
        val raw = ceil(REC_INPUT_HEIGHT.toDouble() * safeW.toDouble() / safeH.toDouble()).toInt()
        return raw.coerceIn(16, maxWidth)
    }

    /**
     * Converts ARGB_8888 pixel array of size [width] * [height] into NCHW BGR normalized float tensor
     * expected by PP-OCRv5_mobile_det.
     */
    fun buildDetInputTensor(argbPixels: IntArray, width: Int, height: Int): FloatArray {
        val planeSize = width * height
        val out = FloatArray(3 * planeSize)
        val inv255 = 1f / 255f
        val m0 = DET_MEAN[0]
        val m1 = DET_MEAN[1]
        val m2 = DET_MEAN[2]
        val s0 = DET_STD[0]
        val s1 = DET_STD[1]
        val s2 = DET_STD[2]

        for (i in 0 until planeSize) {
            val px = argbPixels[i]
            val r = ((px shr 16) and 0xFF) * inv255
            val g = ((px shr 8) and 0xFF) * inv255
            val b = (px and 0xFF) * inv255
            // Official DecodeImage img_mode=BGR, NormalizeImage in HWC order -> ToCHWImage:
            // channel 0 = B, channel 1 = G, channel 2 = R
            out[i] = (b - m0) / s0
            out[planeSize + i] = (g - m1) / s1
            out[2 * planeSize + i] = (r - m2) / s2
        }
        return out
    }

    /**
     * Converts ARGB_8888 pixel array of size [width] * [height] (height == 48) into NCHW BGR float tensor
     * normalized to [-1, 1] as expected by PP-OCRv5_mobile_rec & eslav_PP-OCRv5_mobile_rec.
     */
    fun buildRecInputTensor(argbPixels: IntArray, width: Int, height: Int): FloatArray {
        val planeSize = width * height
        val out = FloatArray(3 * planeSize)
        val scale = 2f / 255f
        for (i in 0 until planeSize) {
            val px = argbPixels[i]
            val r = (px shr 16) and 0xFF
            val g = (px shr 8) and 0xFF
            val b = px and 0xFF
            // (pixel / 255.0 - 0.5) / 0.5 == pixel * (2/255) - 1.0, in BGR channel order
            out[i] = b * scale - 1f
            out[planeSize + i] = g * scale - 1f
            out[2 * planeSize + i] = r * scale - 1f
        }
        return out
    }

    /**
     * Pure-Kotlin DBNet text-box extraction from probability map (1, 1, [mapH], [mapW]).
     * Uses connected-component BFS + DBNet unclip expansion, avoiding any OpenCV binary dependency.
     */
    fun extractTextBoxesFromProbMap(
        probMap: FloatArray,
        mapW: Int,
        mapH: Int,
        origW: Int,
        origH: Int,
        pixelThresh: Float = 0.30f,
        boxThresh: Float = 0.50f,
        unclipRatio: Float = 1.6f,
        maxBoxes: Int = 10
    ): List<IntRect> {
        if (mapW <= 0 || mapH <= 0 || probMap.size < mapW * mapH) return emptyList()
        val total = mapW * mapH
        val visited = BooleanArray(total)
        val queue = IntArray(total)

        val scaleX = origW.toFloat() / mapW.toFloat()
        val scaleY = origH.toFloat() / mapH.toFloat()

        data class ScoredBox(val rect: IntRect, val score: Float)

        val rawBoxes = mutableListOf<ScoredBox>()

        for (startIdx in 0 until total) {
            if (visited[startIdx] || probMap[startIdx] < pixelThresh) continue

            var head = 0
            var tail = 0
            queue[tail++] = startIdx
            visited[startIdx] = true

            var minX = startIdx % mapW
            var maxX = minX
            var minY = startIdx / mapW
            var maxY = minY
            var compCount = 0
            var compScoreSum = 0f

            while (head < tail) {
                val cur = queue[head++]
                val cx = cur % mapW
                val cy = cur / mapW
                compCount++
                compScoreSum += probMap[cur]
                if (cx < minX) minX = cx
                if (cx > maxX) maxX = cx
                if (cy < minY) minY = cy
                if (cy > maxY) maxY = cy

                // 4-connected neighbors
                if (cx > 0) {
                    val n = cur - 1
                    if (!visited[n] && probMap[n] >= pixelThresh) {
                        visited[n] = true
                        queue[tail++] = n
                    }
                }
                if (cx + 1 < mapW) {
                    val n = cur + 1
                    if (!visited[n] && probMap[n] >= pixelThresh) {
                        visited[n] = true
                        queue[tail++] = n
                    }
                }
                if (cy > 0) {
                    val n = cur - mapW
                    if (!visited[n] && probMap[n] >= pixelThresh) {
                        visited[n] = true
                        queue[tail++] = n
                    }
                }
                if (cy + 1 < mapH) {
                    val n = cur + mapW
                    if (!visited[n] && probMap[n] >= pixelThresh) {
                        visited[n] = true
                        queue[tail++] = n
                    }
                }
            }

            if (compCount < 6) continue
            val bw = maxX - minX + 1
            val bh = maxY - minY + 1
            if (bw < 3 || bh < 3) continue

            // Compute DBNet box mean score inside bounding rectangle
            var boxSum = 0f
            val boxArea = bw * bh
            for (y in minY..maxY) {
                val rowOff = y * mapW
                for (x in minX..maxX) {
                    boxSum += probMap[rowOff + x]
                }
            }
            val boxMean = boxSum / boxArea.toFloat()
            val compMean = compScoreSum / compCount.toFloat()
            val score = max(boxMean, compMean * 0.85f)
            if (score < boxThresh) continue

            // DBNet polygon unclip distance approximated for axis-aligned horizontal subtitle boxes
            val perimeter = 2f * (bw + bh).toFloat()
            val expandBase = (boxArea.toFloat() * unclipRatio / perimeter).coerceAtLeast(1.5f)
            val expandY = (expandBase * 0.85f).coerceIn(2f, bh * 0.65f + 4f)
            val expandX = (expandBase * 0.95f).coerceIn(3f, bh * 0.80f + 8f)

            val l = ((minX - expandX) * scaleX).roundToInt().coerceIn(0, (origW - 1).coerceAtLeast(0))
            val t = ((minY - expandY) * scaleY).roundToInt().coerceIn(0, (origH - 1).coerceAtLeast(0))
            val r = ((maxX + 1 + expandX) * scaleX).roundToInt().coerceIn(l + 1, origW)
            val b = ((maxY + 1 + expandY) * scaleY).roundToInt().coerceIn(t + 1, origH)

            if (r - l >= 8 && b - t >= 8) {
                rawBoxes.add(ScoredBox(IntRect(l, t, r, b), score))
            }
        }

        if (rawBoxes.isEmpty()) return emptyList()

        // Sort top-to-bottom, left-to-right, and drop tiny peripheral watermarks when main subtitle boxes exist
        val maxH = rawBoxes.maxOf { it.rect.height }
        val filtered = if (rawBoxes.size > 1 && maxH >= 20) {
            rawBoxes.filter { it.rect.height >= (maxH * 0.38f).toInt() }.ifEmpty { rawBoxes }
        } else {
            rawBoxes
        }

        return filtered
            .sortedWith(compareBy<ScoredBox> { it.rect.top / max(1, maxH / 2) }.thenBy { it.rect.left })
            .take(maxBoxes)
            .map { it.rect }
    }

    /**
     * Parses a UTF-8 PaddleOCR dictionary text (one character per line; preserves space characters).
     */
    fun parseDictionary(rawText: String): List<String> {
        val cleaned = rawText.removePrefix("\uFEFF")
        val lines = cleaned.replace("\r\n", "\n").replace('\r', '\n').split('\n')
        // Drop only trailing empty line caused by final newline
        val trimmedTail = if (lines.isNotEmpty() && lines.last().isEmpty()) lines.dropLast(1) else lines
        return trimmedTail
    }

    /**
     * CTC greedy decoder compatible with official PP-OCRv5_mobile_rec & eslav_PP-OCRv5_mobile_rec outputs.
     * - Index 0 is always CTC blank.
     * - Indices 1..dict.size map to dict[idx - 1].
     * - Index dict.size + 1 maps to " " if numClasses == dict.size + 2 (use_space_char=true).
     * Automatically handles both post-softmax probability outputs and raw logits.
     */
    fun decodeCtc(
        output: FloatArray,
        seqLen: Int,
        numClasses: Int,
        dict: List<String>
    ): PaddleRecResult {
        if (seqLen <= 0 || numClasses <= 1 || output.size < seqLen * numClasses) {
            return PaddleRecResult("", 0f)
        }

        val sb = StringBuilder(seqLen)
        var prevIdx = -1
        var confSum = 0.0
        var charCount = 0

        for (t in 0 until seqLen) {
            val offset = t * numClasses
            var bestIdx = 0
            var bestVal = output[offset]
            var minVal = bestVal
            for (c in 1 until numClasses) {
                val v = output[offset + c]
                if (v > bestVal) {
                    bestVal = v
                    bestIdx = c
                }
                if (v < minVal) minVal = v
            }

            if (bestIdx != 0 && bestIdx != prevIdx) {
                val token = when {
                    bestIdx - 1 < dict.size -> dict[bestIdx - 1]
                    bestIdx - 1 == dict.size -> " "
                    else -> ""
                }
                if (token.isNotEmpty()) {
                    sb.append(token)
                    val prob = if (minVal >= -0.001f && bestVal <= 1.001f) {
                        bestVal.coerceIn(0f, 1f)
                    } else {
                        // Numerically stable softmax probability for bestIdx when model emits raw logits
                        var sumExp = 0.0
                        for (c in 0 until numClasses) {
                            sumExp += exp((output[offset + c] - bestVal).toDouble())
                        }
                        if (sumExp > 0.0) (1.0 / sumExp).toFloat().coerceIn(0f, 1f) else 0f
                    }
                    confSum += prob
                    charCount++
                }
            }
            prevIdx = bestIdx
        }

        val avgConf = if (charCount > 0) (confSum / charCount).toFloat() else 0f
        return PaddleRecResult(sb.toString().trim(), avgConf)
    }
}
