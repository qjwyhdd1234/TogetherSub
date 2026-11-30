package com.togethersub.app

import com.togethersub.app.model.AppLanguage
import com.togethersub.app.model.ScriptDetector
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LanguageDetectorTest {

    @Test
    fun detectsChineseEnglishAndRussianCorrectly() {
        assertEquals(AppLanguage.ZH, ScriptDetector.detectLikelyLanguage("我们一起看这部电影吧！"))
        assertEquals(AppLanguage.EN, ScriptDetector.detectLikelyLanguage("Let's watch this movie together."))
        assertEquals(AppLanguage.RU, ScriptDetector.detectLikelyLanguage("Привет, давай посмотрим фильм вместе!"))
    }

    @Test
    fun returnsNullForPurePunctuationOrEmpty() {
        assertNull(ScriptDetector.detectLikelyLanguage("   "))
        assertNull(ScriptDetector.detectLikelyLanguage("... --- !!!"))
    }

    @Test
    fun prefersCleanRussianOverMixedGarbage() {
        val cleanRussian = "Я люблю этот фильм"
        val garbledLatin = "R m06no 3ror #uabm"
        val scoreRu = ScriptDetector.scoreOcrQuality(cleanRussian)
        val scoreGarbled = ScriptDetector.scoreOcrQuality(garbledLatin)
        assertTrue(scoreRu > scoreGarbled)
    }

    @Test
    fun penalizesSpacedSingleCharNoiseAndMixedCaseCyrillicLookalikes() {
        val cleanRussian = "Привет"
        val spacedNoise = "п а | ш ч"
        val mixedCaseLatin = "NpuBeT"
        val scoreClean = ScriptDetector.scoreOcrQuality(cleanRussian)
        assertTrue(scoreClean > ScriptDetector.scoreOcrQuality(spacedNoise))
        assertTrue(scoreClean > ScriptDetector.scoreOcrQuality(mixedCaseLatin))
    }
}
