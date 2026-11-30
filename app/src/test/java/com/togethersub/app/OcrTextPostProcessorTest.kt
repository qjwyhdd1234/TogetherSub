package com.togethersub.app

import com.togethersub.app.model.AppLanguage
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
}
