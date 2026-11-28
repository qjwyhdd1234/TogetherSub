package com.togethersub.app

import com.togethersub.app.model.AppLanguage
import com.togethersub.app.translate.TranslationCache
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TranslationCacheTest {

    @Test
    fun hitsExactAndFuzzyRecentSubtitle() {
        val cache = TranslationCache(maxSize = 5)
        cache.put(
            sourceText = "Where are we going tonight?",
            sourceLang = AppLanguage.EN,
            targetLang = AppLanguage.ZH,
            modeTag = "offline",
            translatedText = "我们今晚要去哪里？"
        )

        val exact = cache.get("Where are we going tonight?", AppLanguage.EN, AppLanguage.ZH, "offline")
        assertEquals("我们今晚要去哪里？", exact)

        val fuzzy = cache.get("Where are we going tonight", AppLanguage.EN, AppLanguage.ZH, "offline")
        assertEquals("我们今晚要去哪里？", fuzzy)
    }

    @Test
    fun isolatesCacheByTargetLanguage() {
        val cache = TranslationCache(maxSize = 5)
        cache.put("Hello", AppLanguage.EN, AppLanguage.ZH, "offline", "你好")

        assertNull(cache.get("Hello", AppLanguage.EN, AppLanguage.RU, "offline"))
    }
}
