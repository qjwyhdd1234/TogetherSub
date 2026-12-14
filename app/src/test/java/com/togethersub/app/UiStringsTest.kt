package com.togethersub.app

import com.togethersub.app.model.AppLanguage
import com.togethersub.app.model.UiLanguage
import com.togethersub.app.ui.i18n.AppI18n
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UiStringsTest {

    @Test
    fun resolvesSystemLocaleAmongChineseEnglishAndRussian() {
        assertEquals(AppLanguage.ZH, AppI18n.resolveLanguage(UiLanguage.SYSTEM, "zh"))
        assertEquals(AppLanguage.RU, AppI18n.resolveLanguage(UiLanguage.SYSTEM, "ru"))
        assertEquals(AppLanguage.EN, AppI18n.resolveLanguage(UiLanguage.SYSTEM, "en"))
        assertEquals(AppLanguage.EN, AppI18n.resolveLanguage(UiLanguage.SYSTEM, "fr"))
    }

    @Test
    fun explicitSelectionOverridesSystemLocale() {
        assertEquals(AppLanguage.RU, AppI18n.resolveLanguage(UiLanguage.RU, "zh"))
        assertEquals(AppLanguage.ZH, AppI18n.resolveLanguage(UiLanguage.ZH, "ru"))
        assertEquals(AppLanguage.EN, AppI18n.resolveLanguage(UiLanguage.EN, "zh"))
    }

    @Test
    fun allThreeLanguagesHaveNonEmptyCoreLabels() {
        listOf(AppI18n.ZH, AppI18n.EN, AppI18n.RU).forEach { strings ->
            assertTrue(strings.tabHome.isNotBlank())
            assertTrue(strings.startOverlayButton.isNotBlank())
            assertTrue(strings.overlayBoxHint.isNotBlank())
            assertTrue(strings.dockStop.isNotBlank())
            assertTrue(strings.statusReadyLabel.isNotBlank())
            assertTrue(strings.testChineseBtn.isNotBlank())
            assertTrue(strings.historyBoxTitle.isNotBlank())
            assertTrue(strings.showStatusScanning.isNotBlank())
        }
    }
}
