package com.togethersub.app.translate

import com.togethersub.app.model.AppLanguage
import com.togethersub.app.model.AppSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

data class ShowProfileResult(
    val identified: Boolean,
    val title: String,
    val glossaryPrompt: String
)

@Serializable
private data class ShowChatMessage(
    val role: String,
    val content: String
)

@Serializable
private data class ShowChatRequest(
    val model: String,
    val temperature: Double = 0.1,
    @SerialName("max_tokens")
    val maxTokens: Int = 360,
    val messages: List<ShowChatMessage>
)

@Serializable
private data class ShowChoiceMsg(
    val content: String? = null
)

@Serializable
private data class ShowChoice(
    val message: ShowChoiceMsg? = null
)

@Serializable
private data class ShowChatResponse(
    val choices: List<ShowChoice> = emptyList()
)

@Serializable
private data class ShowProfileJson(
    val identified: Boolean = false,
    val title: String = "",
    val style: JsonElement? = null,
    val glossary: JsonElement? = null,
    val ocrHints: JsonElement? = null
)

/**
 * Identifies the movie or TV show from full-screen OCR text (e.g. YouTube/Togetherly title bar)
 * and/or recent subtitle lines, then builds a concise character-name glossary, genre tone guide,
 * and common OCR typo correction hints for the active translation session.
 */
class ShowContextManager(
    private val httpClient: OkHttpClient
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    suspend fun identifyFromClues(
        fullScreenText: String,
        dialogueSamples: List<String>,
        targetLang: AppLanguage,
        settings: AppSettings
    ): Result<ShowProfileResult> = withContext(Dispatchers.IO) {
        runCatching {
            val clueBlock = buildString {
                if (fullScreenText.isNotBlank()) {
                    append("Visible screen text (video title / app UI / watermarks):\n")
                    append(fullScreenText.take(600))
                    append("\n\n")
                }
                if (dialogueSamples.isNotEmpty()) {
                    append("Recent subtitle lines:\n")
                    dialogueSamples.takeLast(8).forEach { line ->
                        append("- ").append(line).append('\n')
                    }
                }
            }.trim()

            require(clueBlock.isNotBlank()) { "画面中暂未识别到可用的剧名或台词线索" }

            val prompt = buildString {
                append("Identify what TV drama, sitcom, anime, or movie is being played based on the clues below. ")
                append("Respond with STRICT JSON ONLY (no markdown, no explanation):\n")
                append("""{"identified":true/false,"title":"canonical title","style":"1 short phrase on tone/genre for ${targetLang.displayName} subtitle style","glossary":"key character names & recurring terms mapped to ${targetLang.nativeName} (e.g. Name1=Translit1; Name2=Translit2, max 12 items)","ocrHints":"common visually similar OCR typo corrections for character names if applicable"}""")
                append("\nIf you are NOT confident which show/movie it is, set identified=false and empty strings.\n\n")
                append(clueBlock)
            }

            requestProfile(prompt, settings)
        }
    }

    suspend fun generateProfileForTitle(
        manualTitle: String,
        targetLang: AppLanguage,
        settings: AppSettings
    ): Result<ShowProfileResult> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanTitle = manualTitle.trim()
            require(cleanTitle.isNotBlank()) { "请输入剧名或电影名" }

            val prompt = buildString {
                append("Create a compact subtitle translation glossary for the TV show / movie: \"$cleanTitle\". ")
                append("Target subtitle language: ${targetLang.nativeName} (${targetLang.displayName}). ")
                append("Respond with STRICT JSON ONLY (no markdown, no explanation):\n")
                append("""{"identified":true,"title":"$cleanTitle","style":"1 short phrase on tone/genre","glossary":"main character names & signature terms mapped to ${targetLang.nativeName} (Name=Translation, semicolon separated, max 12 items)","ocrHints":"2-4 common OCR typo fixes for main character names if applicable"}""")
            }

            requestProfile(prompt, settings)
        }
    }

    private fun requestProfile(userPrompt: String, settings: AppSettings): ShowProfileResult {
        val apiKey = settings.apiKey.trim()
        require(apiKey.isNotBlank()) { "需要配置云端 AI API Key 才能自动识剧与生成专词表" }

        val models = resolveChatModels(settings.apiBaseUrl, settings.apiModel)
        var lastError: Throwable? = null

        for (model in models) {
            val result = runCatching {
                val payload = ShowChatRequest(
                    model = model,
                    messages = listOf(
                        ShowChatMessage(
                            "system",
                            "You are a film & TV encyclopedia assistant. Always output valid compact JSON only."
                        ),
                        ShowChatMessage("user", userPrompt)
                    )
                )
                val endpoint = "${settings.apiBaseUrl.trimEnd('/')}/chat/completions"
                val request = Request.Builder()
                    .url(endpoint)
                    .header("Authorization", "Bearer $apiKey")
                    .post(json.encodeToString(payload).toRequestBody(jsonMediaType))
                    .build()

                httpClient.newCall(request).execute().use { resp ->
                    val raw = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        throw IllegalStateException("识剧接口错误 ${resp.code}: ${raw.take(120)}")
                    }
                    val parsedResp = json.decodeFromString<ShowChatResponse>(raw)
                    val content = parsedResp.choices.firstOrNull()?.message?.content.orEmpty()
                    parseShowProfileResponse(content)
                }
            }
            if (result.isSuccess) return result.getOrThrow()
            lastError = result.exceptionOrNull()
        }

        throw lastError ?: IllegalStateException("自动识剧请求失败")
    }

    companion object {
        private val jsonParser = Json { ignoreUnknownKeys = true }

        /**
         * Pure MT models (like tencent/Hunyuan-MT-7B) cannot follow JSON reasoning instructions well;
         * switch to a free chat-capable SiliconFlow model automatically for one-shot show identification.
         */
        fun resolveChatModels(baseUrl: String, configuredModel: String): List<String> {
            val trimmed = configuredModel.trim()
            val isSiliconFlow = baseUrl.contains("siliconflow", ignoreCase = true)
            val isPureMt = trimmed.contains("Hunyuan-MT", ignoreCase = true)
            return if (isSiliconFlow && (trimmed.isEmpty() || isPureMt)) {
                listOf("THUDM/GLM-4-9B-0414", "Qwen/Qwen2.5-7B-Instruct")
            } else if (isSiliconFlow) {
                listOf(trimmed, "THUDM/GLM-4-9B-0414").distinct()
            } else {
                listOf(trimmed.ifBlank { AppSettings.DEFAULT_API_MODEL })
            }
        }

        fun parseShowProfileResponse(rawContent: String): ShowProfileResult {
            val cleaned = OpenAiTranslationEngine.stripInProgressThinkTags(rawContent)
                .replace("```json", "", ignoreCase = true)
                .replace("```", "")
                .trim()
            val start = cleaned.indexOf('{')
            val end = cleaned.lastIndexOf('}')
            if (start < 0 || end <= start) {
                return ShowProfileResult(identified = false, title = "", glossaryPrompt = "")
            }
            val jsonSlice = cleaned.substring(start, end + 1)
            val dto = runCatching { jsonParser.decodeFromString<ShowProfileJson>(jsonSlice) }.getOrNull()
                ?: return ShowProfileResult(identified = false, title = "", glossaryPrompt = "")

            val title = dto.title.trim()
            if (!dto.identified || title.isEmpty()) {
                return ShowProfileResult(identified = false, title = "", glossaryPrompt = "")
            }

            val styleText = flattenJsonField(dto.style)
            val glossaryText = flattenJsonField(dto.glossary)
            val ocrHintsText = flattenJsonField(dto.ocrHints)

            val assembled = buildString {
                if (styleText.isNotBlank()) {
                    append("Style: ").append(styleText).append('\n')
                }
                if (glossaryText.isNotBlank()) {
                    append("Glossary: ").append(glossaryText).append('\n')
                }
                if (ocrHintsText.isNotBlank()) {
                    append("OCR hints: ").append(ocrHintsText)
                }
            }.trim()

            return ShowProfileResult(
                identified = true,
                title = title,
                glossaryPrompt = assembled
            )
        }

        private fun flattenJsonField(element: JsonElement?): String {
            return when (element) {
                null -> ""
                is JsonPrimitive -> element.contentOrNull?.trim().orEmpty()
                is JsonObject -> element.entries.mapNotNull { (k, v) ->
                    val valStr = flattenJsonField(v)
                    if (valStr.isBlank()) null else "$k=$valStr"
                }.joinToString("; ")
                is JsonArray -> element.mapNotNull { item ->
                    flattenJsonField(item).takeIf { it.isNotBlank() }
                }.joinToString("; ")
            }
        }
    }
}
