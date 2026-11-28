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
     * (>= 2.5% of sampled cells) changed strongly, so thin subtitles on dark scenes are never skipped.
     */
    fun hasSignificantFrameChange(
        previous: FloatArray?,
        current: FloatArray,
        madThreshold: Float,
        cellDeltaThreshold: Float = 0.12f,
        changedCellRatioThreshold: Float = 0.025f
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
     * Ensures small subtitle crops meet ML Kit's comfortable minimum dimensions (>= 64px height/width).
     */
    fun prepareForMlKit(source: Bitmap): Bitmap {
        if (source.width >= 96 && source.height >= 96) return source
        val scale = if (source.height < 48) 3 else 2
        return Bitmap.createScaledBitmap(
            source,
            (source.width * scale).coerceAtLeast(64),
            (source.height * scale).coerceAtLeast(64),
            true
        )
    }

    /**
     * Upscales small subtitle strips and optionally boosts contrast for cleaner Tesseract LSTM OCR.
     */
    fun prepareForTesseract(source: Bitmap, enhanceContrast: Boolean): Bitmap {
        val targetBitmap = if (source.height < 120) {
            val scale = 2
            Bitmap.createScaledBitmap(
                source,
                (source.width * scale).coerceAtLeast(48),
                (source.height * scale).coerceAtLeast(48),
                true
            )
        } else {
            source.copy(Bitmap.Config.ARGB_8888, true)
        }

        if (!enhanceContrast) return targetBitmap

        val output = Bitmap.createBitmap(targetBitmap.width, targetBitmap.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val contrast = 1.45f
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
        targetBitmap.recycle()
        return output
    }
}
