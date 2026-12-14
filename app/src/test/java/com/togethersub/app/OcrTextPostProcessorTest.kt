package com.togethersub.app

import com.togethersub.app.model.AppLanguage
import com.togethersub.app.ocr.OcrLineBox
import com.togethersub.app.ocr.OcrTextPostProcessor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OcrTextPostProcessorTest {

    @Test
    fun cleansNoiseBordersAndTimestamps() {
        val raw = "  | 12:34 | \n  Hello   world!  _ \n  ===\n  How are you?  "
        val cleaned = OcrTextPostProcessor.cleanSubtitleText(raw)
        assertEquals("Hello world!\nHow are you?", cleaned)
    }

    @Test
    fun dropsSingleLatinArtifactCharacter() {
        val raw = "I\nПривет мир"
        val cleaned = OcrTextPostProcessor.cleanSubtitleText(raw)
        assertEquals("Привет мир", cleaned)
    }

    @Test
    fun computesHighSimilarityForMinorJitter() {
        val sim = OcrTextPostProcessor.similarity(
            "Don't worry about it.",
            "Don't worry about it"
        )
        assertTrue(sim > 0.92)
    }

    @Test
    fun choosesRussianCandidateInAutoModeWhenMlKitFailsScriptPurity() {
        val best = OcrTextPostProcessor.chooseBestCandidate(
            mlKitRaw = "NpuBeT # kak @ena",
            tesseractRaw = "Привет, как дела",
            sourcePreference = AppLanguage.AUTO,
            tesseractConfidence = 84
        )
        assertNotNull(best)
        assertEquals(AppLanguage.RU, best?.detectedLanguage)
        assertEquals("Привет, как дела", best?.text)
    }

    @Test
    fun keepsCleanEnglishOverLowConfidenceRussianTesseractNoiseInAutoMode() {
        val best = OcrTextPostProcessor.chooseBestCandidate(
            mlKitRaw = "Let's go now",
            tesseractRaw = "Летс гоу нау паолтз",
            sourcePreference = AppLanguage.AUTO,
            tesseractConfidence = 36,
            tesseractHasEng = false
        )
        assertNotNull(best)
        assertEquals(AppLanguage.EN, best?.detectedLanguage)
        assertEquals("Let's go now", best?.text)
    }

    @Test
    fun ignoresPunctuationAndSpacingJitterOnShortSubtitles() {
        assertTrue(OcrTextPostProcessor.isEffectivelySameSubtitle("Wait...", "Wait"))
        assertTrue(OcrTextPostProcessor.isEffectivelySameSubtitle("你好！", "你好"))
        assertFalse(OcrTextPostProcessor.isEffectivelySameSubtitle("你好", "再见"))
    }

    @Test
    fun filtersTinyBackgroundWatermarksAndMergesSplitChineseRow() {
        val lines = listOf(
            OcrLineBox("VIP", left = 20, top = 8, right = 60, bottom = 22), // 14px height watermark
            OcrLineBox("走吧", left = 480, top = 50, right = 580, bottom = 100), // 50px main subtitle (right half)
            OcrLineBox("我们", left = 370, top = 52, right = 470, bottom = 100), // 48px main subtitle (left half)
            OcrLineBox("别等了", left = 390, top = 115, right = 560, bottom = 165) // second row
        )
        assertEquals("我们走吧\n别等了", OcrTextPostProcessor.assembleFilteredLines(lines))
    }

    @Test
    fun confirmsAndUpgradesClippedChineseLinesWithoutFlickeringBack() {
        assertTrue(OcrTextPostProcessor.isPendingConfirmationMatch("真的吗", "的吗"))
        assertFalse(OcrTextPostProcessor.isPendingConfirmationMatch("你好", "再见"))
        assertTrue(OcrTextPostProcessor.isSubstantiallyCompleteExpansion("真的吗？", "的吗"))
        assertTrue(OcrTextPostProcessor.isShrunkJitterFragment("的吗", "真的吗"))
    }

    @Test
    fun protectsShortChineseFromLowConfidenceCyrillicNoiseInAutoMode() {
        val best = OcrTextPostProcessor.chooseBestCandidate(
            mlKitRaw = "走吧",
            tesseractRaw = "Шла бап",
            sourcePreference = AppLanguage.AUTO,
            tesseractConfidence = 48,
            tesseractHasEng = false
        )
        assertNotNull(best)
        assertEquals(AppLanguage.ZH, best?.detectedLanguage)
        assertEquals("走吧", best?.text)
    }

    @Test
    fun dropsSingleCharGeometricCjkBackgroundArtifactsButKeepsRealExclamations() {
        assertEquals("", OcrTextPostProcessor.cleanSubtitleText("口"))
        assertEquals("", OcrTextPostProcessor.cleanSubtitleText("一"))
        assertEquals("", OcrTextPostProcessor.cleanSubtitleText("十"))
        assertEquals("", OcrTextPostProcessor.cleanSubtitleText("大"))
        assertEquals("好", OcrTextPostProcessor.cleanSubtitleText("好"))
        assertEquals("走", OcrTextPostProcessor.cleanSubtitleText("走"))
    }

    @Test
    fun recognizesCleanMultiCharChineseForImmediateDisplay() {
        assertTrue(OcrTextPostProcessor.isHighConfidenceImmediateChinese("曾小贤你又闯祸了"))
        assertFalse(OcrTextPostProcessor.isHighConfidenceImmediateChinese("走吧"))
        assertFalse(OcrTextPostProcessor.isHighConfidenceImmediateChinese("VIP 走吧"))
    }
}
