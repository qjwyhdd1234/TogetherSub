package com.togethersub.app

import com.togethersub.app.model.AppLanguage
import com.togethersub.app.model.SubtitleState
import com.togethersub.app.ocr.ImagePreprocessor
import com.togethersub.app.translate.OpenAiTranslationEngine
import com.togethersub.app.translate.ShowContextManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class V107FeaturesTest {

    @Test
    fun motionStaticSeparationPreservesStaticSubtitleAndAttenuatesMovingBackground() {
        val white = (0xFF shl 24) or (250 shl 16) or (250 shl 8) or 250
        val brightRed = (0xFF shl 24) or (240 shl 16) or (30 shl 8) or 30
        val brightCyan = (0xFF shl 24) or (30 shl 16) or (230 shl 8) or 240

        // Pixels 0..3 stay static white (subtitle), pixels 4..9 flash from red to cyan (moving background)
        val prev = IntArray(10) { if (it < 4) white else brightRed }
        val curr = IntArray(10) { if (it < 4) white else brightCyan }

        val res = ImagePreprocessor.computeMotionSuppressedPixels(prev, curr)
        assertTrue(res != null)
        val (out, movingRatio) = res!!
        assertEquals(0.6f, movingRatio, 0.01f)

        // Static subtitle pixels preserved verbatim
        for (i in 0 until 4) {
            assertEquals(white, out[i])
        }
        // Moving bright cyan background pixels attenuated strongly toward muted dark matte
        val bgBlue = out[5] and 0xFF
        assertTrue("Expected moving cyan blue channel attenuated (< 100), got $bgBlue", bgBlue < 100)
    }

    @Test
    fun sseParserAndThinkTagStripperHandlePartialStreamingChunks() {
        assertNull(OpenAiTranslationEngine.extractSseDataPayload(": keep-alive"))
        assertNull(OpenAiTranslationEngine.extractSseDataPayload("event: message"))
        assertEquals("[DONE]", OpenAiTranslationEngine.extractSseDataPayload("data: [DONE]"))
        assertEquals("{\"id\":1}", OpenAiTranslationEngine.extractSseDataPayload("data: {\"id\":1}"))

        assertEquals("", OpenAiTranslationEngine.stripInProgressThinkTags("<think>thinking about translation"))
        assertEquals("", OpenAiTranslationEngine.stripInProgressThinkTags("<thought>analyzing line"))
        assertEquals("Привет!", OpenAiTranslationEngine.stripInProgressThinkTags("<think>reasoning</think>\nПривет!"))
        assertEquals("Привет!", OpenAiTranslationEngine.stripInProgressThinkTags("<thought>reasoning</thought>\nПривет!"))
    }

    @Test
    fun showContextManagerResolvesChatModelAndParsesJsonProfile() {
        val sfModels = ShowContextManager.resolveChatModels("https://api.siliconflow.cn/v1", "tencent/Hunyuan-MT-7B")
        assertEquals("THUDM/GLM-4-9B-0414", sfModels.first())

        val geminiModels = ShowContextManager.resolveChatModels(
            "https://generativelanguage.googleapis.com/v1beta/openai",
            "gemini-3.5-flash-lite"
        )
        assertEquals(listOf("gemini-3.5-flash-lite"), geminiModels)

        val raw = """
            ```json
            {"identified":true,"title":"爱情公寓","style":"都市爆笑情景喜剧，轻松口语化","glossary":"胡一菲=Ху Ифэй; 曾小贤=Цзэн Сяосянь","ocrHints":"曾小闲→曾小贤"}
            ```
        """.trimIndent()
        val parsed = ShowContextManager.parseShowProfileResponse(raw)
        assertTrue(parsed.identified)
        assertEquals("爱情公寓", parsed.title)
        assertTrue(parsed.glossaryPrompt.contains("Ху Ифэй"))
        assertTrue(parsed.glossaryPrompt.contains("曾小闲→曾小贤"))

        // Gemini 3.5 sometimes emits JSON object/array for glossary & ocrHints
        val objectRaw = """{"identified":true,"title":"爱情公寓","style":["sitcom"],"glossary":{"胡一菲":"Ху Ифэй","曾小贤":"Цзэн Сяосянь"},"ocrHints":["曾小闲→曾小贤"]}"""
        val parsedObj = ShowContextManager.parseShowProfileResponse(objectRaw)
        assertTrue(parsedObj.identified)
        assertTrue(parsedObj.glossaryPrompt.contains("胡一菲=Ху Ифэй"))
        assertTrue(parsedObj.glossaryPrompt.contains("曾小闲→曾小贤"))

        val unidentified = ShowContextManager.parseShowProfileResponse("""{"identified":false,"title":""}""")
        assertFalse(unidentified.identified)
    }

    @Test
    fun systemPromptIncludesShowGlossaryWhenPresent() {
        val prompt = OpenAiTranslationEngine.buildSystemPrompt(
            srcLabel = "中文",
            targetLang = AppLanguage.RU,
            showContextPrompt = "Title: 爱情公寓\nGlossary: 胡一菲=Ху Ифэй"
        )
        assertTrue(prompt.contains("爱情公寓"))
        assertTrue(prompt.contains("Ху Ифэй"))
    }

    @Test
    fun subtitleStateHistoryDeduplicatesAndCapsItems() {
        var state = SubtitleState()
        state = state.copy(subtitleHistory = state.appendHistory("你好", "Привет", maxItems = 4))
        state = state.copy(subtitleHistory = state.appendHistory("你好", "Привет", maxItems = 4))
        assertEquals(1, state.subtitleHistory.size)

        for (i in 1..6) {
            state = state.copy(subtitleHistory = state.appendHistory("句$i", "Фраза $i", maxItems = 4))
        }
        assertEquals(4, state.subtitleHistory.size)
        assertEquals("Фраза 3", state.subtitleHistory.first().translatedText)
        assertEquals("Фраза 6", state.subtitleHistory.last().translatedText)
    }
}
