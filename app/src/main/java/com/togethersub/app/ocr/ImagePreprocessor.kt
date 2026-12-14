package com.togethersub.app.ocr

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import com.togethersub.app.model.IntRect
import kotlin.math.abs
import kotlin.math.roundToInt

object ImagePreprocessor {

    /**
     * Computes the local rectangle inside [captureRect] that overlaps with [overlayRect],
     * used to black out our own subtitle/dock overlays so self-OCR feedback loops cannot happen.
     */
    fun computeLocalExclusionRect(captureRect: IntRect, overlayRect: IntRect): IntRect? {
        val intersection = captureRect.intersect(overlayRect) ?: return null
        return IntRect(
            left = intersection.left - captureRect.left,
            top = intersection.top - captureRect.top,
            right = intersection.right - captureRect.left,
            bottom = intersection.bottom - captureRect.top
        )
    }

    /**
     * Insets [rect] on all four sides (clipped safely so dimensions never collapse below [minWidth]/[minHeight]),
     * preventing CaptureRegionView's own dashed border from appearing inside the OCR crop.
     */
    fun insetRect(
        rect: IntRect,
        insetPx: Int,
        minWidth: Int = 24,
        minHeight: Int = 16
    ): IntRect {
        if (insetPx <= 0) return rect
        val maxHorizontalInset = ((rect.width - minWidth) / 2).coerceAtLeast(0)
        val maxVerticalInset = ((rect.height - minHeight) / 2).coerceAtLeast(0)
        val dx = insetPx.coerceAtMost(maxHorizontalInset)
        val dy = insetPx.coerceAtMost(maxVerticalInset)
        return IntRect(
            left = rect.left + dx,
            top = rect.top + dy,
            right = rect.right - dx,
            bottom = rect.bottom - dy
        )
    }

    /**
     * True when the captured video strip has a dark/medium background (typical video subtitles are
     * bright white/yellow on a darker scene), meaning inverting to dark ink on white improves Tesseract OCR.
     */
    fun shouldInvertDarkBackground(meanLuminance: Float): Boolean = meanLuminance < 0.54f

    /**
     * Scales a screen-pixel rectangle into VirtualDisplay/ImageReader pixel space when they differ.
     */
    fun scaleRect(
        rect: IntRect,
        fromWidth: Int,
        fromHeight: Int,
        toWidth: Int,
        toHeight: Int
    ): IntRect {
        if (fromWidth <= 0 || fromHeight <= 0 || toWidth <= 0 || toHeight <= 0) return rect
        if (fromWidth == toWidth && fromHeight == toHeight) return rect
        val sx = toWidth.toFloat() / fromWidth.toFloat()
        val sy = toHeight.toFloat() / fromHeight.toFloat()
        return IntRect(
            left = (rect.left * sx).roundToInt(),
            top = (rect.top * sy).roundToInt(),
            right = (rect.right * sx).roundToInt(),
            bottom = (rect.bottom * sy).roundToInt()
        )
    }

    /**
     * Computes mean absolute luminance difference in [0f, 1f] between two downsampled frame signatures.
     */
    fun computeNormalizedMad(previous: FloatArray?, current: FloatArray): Float {
        if (previous == null || previous.size != current.size || current.isEmpty()) return 1f
        var sum = 0f
        for (i in current.indices) {
            sum += abs(current[i] - previous[i])
        }
        return sum / current.size
    }

    /**
     * Returns true when either average frame luminance changed enough OR a localized subtitle band
     * (>= 1.2% of sampled cells) changed strongly, so short 2-3 char Chinese subtitles are never skipped.
     */
    fun hasSignificantFrameChange(
        previous: FloatArray?,
        current: FloatArray,
        madThreshold: Float,
        cellDeltaThreshold: Float = 0.10f,
        changedCellRatioThreshold: Float = 0.012f
    ): Boolean {
        if (previous == null || previous.size != current.size || current.isEmpty()) return true
        var sum = 0f
        var changedCells = 0
        for (i in current.indices) {
            val delta = abs(current[i] - previous[i])
            sum += delta
            if (delta >= cellDeltaThreshold) {
                changedCells++
            }
        }
        val mad = sum / current.size
        val changedRatio = changedCells.toFloat() / current.size.toFloat()
        return mad >= madThreshold || changedRatio >= changedCellRatioThreshold
    }

    /**
     * Detects pitch-black cropped frames (e.g. DRM-protected FLAG_SECURE players or off-app single-window capture).
     */
    fun isMostlyBlackFrame(signature: FloatArray): Boolean {
        if (signature.isEmpty()) return false
        var maxVal = 0f
        for (v in signature) {
            if (v > maxVal) maxVal = v
        }
        return maxVal < 0.035f
    }

    fun cropAndMask(
        source: Bitmap,
        captureRect: IntRect,
        excludeScreenRects: List<IntRect>
    ): Bitmap? {
        val left = captureRect.left.coerceIn(0, (source.width - 1).coerceAtLeast(0))
        val top = captureRect.top.coerceIn(0, (source.height - 1).coerceAtLeast(0))
        val right = captureRect.right.coerceIn(left + 1, source.width)
        val bottom = captureRect.bottom.coerceIn(top + 1, source.height)
        val width = right - left
        val height = bottom - top
        if (width <= 8 || height <= 8) return null

        val safeCapture = IntRect(left, top, right, bottom)
        val cropped = Bitmap.createBitmap(source, left, top, width, height)

        val localMasks = excludeScreenRects.mapNotNull { computeLocalExclusionRect(safeCapture, it) }
        if (localMasks.isNotEmpty()) {
            val mutable = if (cropped.isMutable) cropped else cropped.copy(Bitmap.Config.ARGB_8888, true).also {
                cropped.recycle()
            }
            val canvas = Canvas(mutable)
            val paint = Paint().apply { color = Color.BLACK }
            for (mask in localMasks) {
                canvas.drawRect(
                    mask.left.toFloat(),
                    mask.top.toFloat(),
                    mask.right.toFloat(),
                    mask.bottom.toFloat(),
                    paint
                )
            }
            return mutable
        }

        return cropped
    }

    fun computeSignature(bitmap: Bitmap, cols: Int = 48, rows: Int = 18): FloatArray {
        val scaled = Bitmap.createScaledBitmap(bitmap, cols, rows, true)
        val pixels = IntArray(cols * rows)
        scaled.getPixels(pixels, 0, cols, 0, 0, cols, rows)
        if (scaled !== bitmap) scaled.recycle()

        val result = FloatArray(pixels.size)
        for (i in pixels.indices) {
            val px = pixels[i]
            val r = (px shr 16) and 0xFF
            val g = (px shr 8) and 0xFF
            val b = px and 0xFF
            result[i] = (0.299f * r + 0.587f * g + 0.114f * b) / 255f
        }
        return result
    }

    /**
     * Computes subtitle glyph brightness favoring neutral white and bright yellow text over
     * saturated colorful changing video backgrounds (blue sky, foliage, red clothing).
     */
    fun computeSubtitleGlyphSignal(r: Int, g: Int, b: Int): Float {
        val luma = 0.299f * r + 0.587f * g + 0.114f * b
        val minRg = minOf(r, g).toFloat()
        return 0.40f * luma + 0.60f * minRg
    }

    /**
     * Adjacent dual-frame temporal motion-vs-static separation (动静分离) on raw ARGB pixel arrays.
     * Pixels that remain stable across consecutive frames (hardcoded subtitles & their outline)
     * are preserved intact, while moving video background pixels (walking actors, camera flashes)
     * are attenuated toward a muted dark-neutral matte so OCR locks onto the static subtitle text.
     *
     * Returns (suppressedPixels, movingPixelRatio) or null if the frames are unsuitable (dimensions differ).
     */
    fun computeMotionSuppressedPixels(
        prevPixels: IntArray,
        currPixels: IntArray,
        staticDeltaThreshold: Int = 36,
        fullAttenuateDelta: Int = 126
    ): Pair<IntArray, Float>? {
        if (prevPixels.size != currPixels.size || currPixels.isEmpty()) return null
        val out = IntArray(currPixels.size)
        val span = (fullAttenuateDelta - staticDeltaThreshold).coerceAtLeast(1).toFloat()
        var movingCount = 0

        // Neutral matte background (dark slate) that keeps bright white/yellow subtitle outlines legible
        val bgR = 32f
        val bgG = 34f
        val bgB = 38f

        for (i in currPixels.indices) {
            val p0 = prevPixels[i]
            val p1 = currPixels[i]
            val r0 = (p0 shr 16) and 0xFF
            val g0 = (p0 shr 8) and 0xFF
            val b0 = p0 and 0xFF
            val r1 = (p1 shr 16) and 0xFF
            val g1 = (p1 shr 8) and 0xFF
            val b1 = p1 and 0xFF

            val delta = abs(r1 - r0) + abs(g1 - g0) + abs(b1 - b0)
            if (delta <= staticDeltaThreshold) {
                // Static pixel (subtitle glyph or stable stroke): preserve crisp original color
                out[i] = p1
            } else {
                movingCount++
                val alpha = (((delta - staticDeltaThreshold) / span).coerceIn(0f, 1f)) * 0.86f
                val nr = (r1 * (1f - alpha) + bgR * alpha).roundToInt().coerceIn(0, 255)
                val ng = (g1 * (1f - alpha) + bgG * alpha).roundToInt().coerceIn(0, 255)
                val nb = (b1 * (1f - alpha) + bgB * alpha).roundToInt().coerceIn(0, 255)
                out[i] = (0xFF shl 24) or (nr shl 16) or (ng shl 8) or nb
            }
        }

        val movingRatio = movingCount.toFloat() / currPixels.size.toFloat()
        return out to movingRatio
    }

    /**
     * Builds a motion-suppressed Bitmap from adjacent cropped subtitle frames when there is partial
     * background motion (10%..78% moving pixels). Returns null on scene cuts or still frames where
     * temporal suppression would not help (or could hide a brand-new subtitle on its first frame).
     */
    fun buildMotionSuppressedStrip(
        previousFrame: Bitmap?,
        currentFrame: Bitmap
    ): Bitmap? {
        if (previousFrame == null || previousFrame.isRecycled || currentFrame.isRecycled) return null
        if (previousFrame.width != currentFrame.width || previousFrame.height != currentFrame.height) return null
        val w = currentFrame.width
        val h = currentFrame.height
        if (w < 16 || h < 12) return null

        val prevPx = IntArray(w * h)
        val currPx = IntArray(w * h)
        previousFrame.getPixels(prevPx, 0, w, 0, 0, w, h)
        currentFrame.getPixels(currPx, 0, w, 0, 0, w, h)

        val (suppressed, movingRatio) = computeMotionSuppressedPixels(prevPx, currPx) ?: return null
        // Skip if background barely moved (< 8%) or entire frame jumped/scene cut (> 80%)
        if (movingRatio < 0.08f || movingRatio > 0.80f) return null

        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(suppressed, 0, w, 0, 0, w, h)
        return out
    }

    /**
     * Upscales subtitle strips comfortably (>= 220px height) so thin CJK strokes stay sharp in ML Kit.
     */
    fun prepareForMlKit(source: Bitmap): Bitmap {
        val targetH = 220
        if (source.width >= 160 && source.height >= targetH) return source
        val scale = if (source.height > 0) {
            (targetH.toFloat() / source.height.toFloat()).coerceIn(1.5f, 3.0f)
        } else {
            2f
        }
        val scaledW = (source.width * scale).roundToInt().coerceIn(96, 1600)
        val scaledH = (source.height * scale).roundToInt().coerceIn(96, 640)
        return Bitmap.createScaledBitmap(source, scaledW, scaledH, true)
    }

    /**
     * Extracts bright white/yellow subtitle glyphs onto a clean white background (dark-on-white),
     * suppressing busy/changing colored scenes for Pass-2 Chinese ML Kit recovery & Tesseract OCR.
     */
    fun prepareHighContrastSubtitleStrip(
        source: Bitmap,
        enhanceContrast: Boolean = true,
        targetHeightDesired: Int = 220,
        isolateGlyphColors: Boolean = false
    ): Bitmap {
        val targetBitmap = if (source.height in 1 until targetHeightDesired) {
            val scale = (targetHeightDesired.toFloat() / source.height.toFloat()).coerceIn(1.5f, 3.0f)
            val scaledW = (source.width * scale).roundToInt().coerceIn(48, 1600)
            val scaledH = (source.height * scale).roundToInt().coerceIn(48, 640)
            Bitmap.createScaledBitmap(source, scaledW, scaledH, true)
        } else {
            source.copy(Bitmap.Config.ARGB_8888, true)
        }

        if (!enhanceContrast) return targetBitmap

        val w = targetBitmap.width
        val h = targetBitmap.height
        val pixels = IntArray(w * h)
        targetBitmap.getPixels(pixels, 0, w, 0, 0, w, h)

        var lumaSum = 0.0
        var sampleCount = 0
        val step = maxOf(1, (w * h) / 2048)
        for (i in pixels.indices step step) {
            val px = pixels[i]
            val r = (px shr 16) and 0xFF
            val g = (px shr 8) and 0xFF
            val b = px and 0xFF
            lumaSum += (0.299 * r + 0.587 * g + 0.114 * b) / 255.0
            sampleCount++
        }
        val meanLuma = if (sampleCount > 0) (lumaSum / sampleCount).toFloat() else 0.3f

        if (shouldInvertDarkBackground(meanLuma)) {
            val floorOffset = if (isolateGlyphColors) 36f else 22f
            val minFloor = if (isolateGlyphColors) 95f else 60f
            val maxFloor = if (isolateGlyphColors) 188f else 165f
            val bgFloor = (meanLuma * 255f + floorOffset).coerceIn(minFloor, maxFloor)
            val span = (242f - bgFloor).coerceAtLeast(45f)
            for (i in pixels.indices) {
                val px = pixels[i]
                val r = (px shr 16) and 0xFF
                val g = (px shr 8) and 0xFF
                val b = px and 0xFF
                val signal = if (isolateGlyphColors) {
                    computeSubtitleGlyphSignal(r, g, b)
                } else {
                    0.299f * r + 0.587f * g + 0.114f * b
                }
                val normalized = ((signal - bgFloor) / span).coerceIn(0f, 1f)
                val out = ((1f - normalized) * 255f).roundToInt().coerceIn(0, 255)
                pixels[i] = (0xFF shl 24) or (out shl 16) or (out shl 8) or out
            }
            val output = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            output.setPixels(pixels, 0, w, 0, 0, w, h)
            if (targetBitmap !== source && !targetBitmap.isRecycled) targetBitmap.recycle()
            return output
        }

        val output = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val contrast = 1.55f
        val translate = (-0.5f * contrast + 0.5f) * 255f
        val cm = ColorMatrix().apply {
            setSaturation(0f)
            postConcat(
                ColorMatrix(
                    floatArrayOf(
                        contrast, 0f, 0f, 0f, translate,
                        0f, contrast, 0f, 0f, translate,
                        0f, 0f, contrast, 0f, translate,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
            )
        }
        val paint = Paint().apply { colorFilter = ColorMatrixColorFilter(cm) }
        canvas.drawBitmap(targetBitmap, 0f, 0f, paint)
        if (targetBitmap !== source && !targetBitmap.isRecycled) targetBitmap.recycle()
        return output
    }

    /**
     * Upscales small subtitle strips and converts light-on-dark video subtitles into crisp
     * black-on-white glyphs so Tesseract LSTM accurately reads Russian/English without scene noise.
     */
    fun prepareForTesseract(source: Bitmap, enhanceContrast: Boolean): Bitmap {
        return prepareHighContrastSubtitleStrip(
            source = source,
            enhanceContrast = enhanceContrast,
            targetHeightDesired = 180,
            isolateGlyphColors = false
        )
    }
}
