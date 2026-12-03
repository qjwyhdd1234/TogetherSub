package com.togethersub.app

import com.togethersub.app.model.IntRect
import com.togethersub.app.model.NormalizedRect
import com.togethersub.app.model.SubtitlePosition
import com.togethersub.app.ocr.ImagePreprocessor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NormalizedRectTest {

    @Test
    fun mapsNormalizedRectToPixelBoundsSafely() {
        val rect = NormalizedRect(0.1f, 0.3f, 0.9f, 0.4f)
        val pixels = rect.toPixelBounds(1000, 2000)
        assertEquals(100, pixels.left)
        assertEquals(600, pixels.top)
        assertEquals(900, pixels.right)
        assertEquals(800, pixels.bottom)
    }

    @Test
    fun scalesRectBetweenScreenAndImageDimensions() {
        val rect = IntRect(100, 300, 900, 500)
        val scaled = ImagePreprocessor.scaleRect(rect, 1000, 2000, 500, 1000)
        assertEquals(IntRect(50, 150, 450, 250), scaled)
    }

    @Test
    fun computesSelfOverlayExclusionMaskInLocalCoords() {
        val capture = IntRect(100, 600, 900, 800)
        val subtitleBar = IntRect(200, 750, 800, 860)
        val localMask = ImagePreprocessor.computeLocalExclusionRect(capture, subtitleBar)

        assertNotNull(localMask)
        assertEquals(IntRect(100, 150, 700, 200), localMask)
    }

    @Test
    fun returnsNullWhenNoOverlap() {
        val capture = IntRect(100, 600, 900, 750)
        val subtitleBar = IntRect(100, 800, 900, 900)
        assertNull(ImagePreprocessor.computeLocalExclusionRect(capture, subtitleBar))
    }

    @Test
    fun detectsLocalizedSubtitleChangeEvenWhenGlobalMadIsSmall() {
        val prev = FloatArray(864) { 0.1f }
        val curr = prev.clone()
        // Simulate thin white subtitle strokes affecting ~4% (35/864) of the capture box
        for (i in 600 until 635) {
            curr[i] = 0.25f // delta = 0.15 -> global MAD = (35*0.15)/864 = 0.006 (< 0.008)
        }
        assertTrue(ImagePreprocessor.hasSignificantFrameChange(prev, curr, madThreshold = 0.008f))
    }

    @Test
    fun detectsMostlyBlackFrameForDrmDiagnostic() {
        val black = FloatArray(100) { 0.01f }
        val normal = FloatArray(100) { 0.01f }.also { it[50] = 0.85f }
        assertTrue(ImagePreprocessor.isMostlyBlackFrame(black))
        assertFalse(ImagePreprocessor.isMostlyBlackFrame(normal))
    }

    @Test
    fun placesTranslatedSubtitleAboveCaptureBoxWithoutOverlapEvenWhenMultiline() {
        val capture = IntRect(left = 80, top = 1600, right = 1000, bottom = 1780)
        val (x1, y1) = SubtitlePosition.computeAnchoredOrigin(
            captureRect = capture,
            subtitleWidth = 800,
            subtitleHeight = 100,
            screenWidth = 1080,
            screenHeight = 2400,
            gapPx = 20,
            edgeMarginPx = 20
        )
        assertEquals(140, x1) // centered over [80..1000] (center 540 - 400)
        assertEquals(1480, y1)
        assertEquals(1580, y1 + 100) // 20px above capture.top

        // Multi-line growth expands upward cleanly instead of covering original subtitles
        val (x2, y2) = SubtitlePosition.computeAnchoredOrigin(
            captureRect = capture,
            subtitleWidth = 800,
            subtitleHeight = 220,
            screenWidth = 1080,
            screenHeight = 2400,
            gapPx = 20,
            edgeMarginPx = 20
        )
        assertEquals(140, x2)
        assertEquals(1360, y2)
        assertEquals(1580, y2 + 220)
    }

    @Test
    fun flipsBelowCaptureBoxNearTopEdgeAndClampsHorizontally() {
        val topEdgeCapture = IntRect(left = 0, top = 40, right = 300, bottom = 180)
        val (x, y) = SubtitlePosition.computeAnchoredOrigin(
            captureRect = topEdgeCapture,
            subtitleWidth = 600,
            subtitleHeight = 120,
            screenWidth = 1080,
            screenHeight = 2400,
            gapPx = 20,
            edgeMarginPx = 20
        )
        assertEquals(0, x) // clamped to left edge
        assertEquals(200, y) // 180 + 20 below capture box
    }

    @Test
    fun insetsCaptureRectWithoutCollapsingBelowMinimumSize() {
        val normal = IntRect(100, 200, 500, 320)
        assertEquals(IntRect(112, 212, 488, 308), ImagePreprocessor.insetRect(normal, 12))

        val tiny = IntRect(0, 0, 28, 18)
        val insetTiny = ImagePreprocessor.insetRect(tiny, 12, minWidth = 24, minHeight = 16)
        assertEquals(24, insetTiny.width)
        assertEquals(16, insetTiny.height)
    }

    @Test
    fun invertsDarkSubtitleStripsForTesseractWhileKeepingBrightBackground() {
        assertTrue(ImagePreprocessor.shouldInvertDarkBackground(0.22f))
        assertFalse(ImagePreprocessor.shouldInvertDarkBackground(0.75f))
    }

    @Test
    fun favorsWhiteAndYellowSubtitleStrokesOverColorfulBackgrounds() {
        val whiteSignal = ImagePreprocessor.computeSubtitleGlyphSignal(245, 245, 245)
        val yellowSignal = ImagePreprocessor.computeSubtitleGlyphSignal(255, 215, 20)
        val blueSkySignal = ImagePreprocessor.computeSubtitleGlyphSignal(110, 175, 245)
        val greenLeafSignal = ImagePreprocessor.computeSubtitleGlyphSignal(80, 195, 75)
        val redShirtSignal = ImagePreprocessor.computeSubtitleGlyphSignal(230, 55, 55)

        assertTrue(whiteSignal > 230f)
        assertTrue(yellowSignal > 200f)
        assertTrue(yellowSignal > blueSkySignal + 60f)
        assertTrue(yellowSignal > greenLeafSignal + 80f)
        assertTrue(yellowSignal > redShirtSignal + 100f)
    }

    @Test
    fun detectsShortTwoCharChineseSubtitleChangeInWideBox() {
        val prev = FloatArray(864) { 0.1f }
        val curr = prev.clone()
        // Only 14/864 cells (~1.6%) change for a short 2-char Chinese line
        for (i in 420 until 434) {
            curr[i] = 0.25f
        }
        assertTrue(ImagePreprocessor.hasSignificantFrameChange(prev, curr, madThreshold = 0.008f))
    }
}
