package com.togethersub.app.translate

import com.togethersub.app.model.AppLanguage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

@Serializable
private data class ChatMessageDto(
    val role: String,
    val content: String
)

@Serializable
private data class ChatCompletionRequestDto(
    val model: String,
    val temperature: Double = 0.2,
    @SerialName("max_tokens")
    val maxTokens: Int = 220,
    val messages: List<ChatMessageDto>
)

@Serializable
private data class ChatChoiceMsgDto(
    val content: String? = null
)

@Serializable
private data class ChatChoiceDto(
    val message: ChatChoiceMsgDto? = null
)

@Serializable
private data class ChatCompletionResponseDto(
    val choices: List<ChatChoiceDto> = emptyList()
)

class OpenAiTranslationEngine(
    private val httpClient: OkHttpClient
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()
    private val recentDialogue = ArrayDeque<Pair<String, String>>(4)
    private var activeLanguagePairKey: String = ""

    suspend fun translate(
        text: String,
        sourceLang: AppLanguage,
        targetLang: AppLanguage,
        baseUrl: String,
        apiKey: String,
        model: String
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            require(apiKey.isNotBlank()) { "未填写云端翻译 API Key" }

            val srcLabel = if (sourceLang == AppLanguage.AUTO) "auto-detected (ZH/EN/RU)" else sourceLang.nativeName
            val pairKey = "${sourceLang.code}->${targetLang.code}"
            val contextBlock = synchronized(recentDialogue) {
                if (activeLanguagePairKey != pairKey) {
                    recentDialogue.clear()
                    activeLanguagePairKey = pairKey
                }
                if (recentDialogue.isEmpty()) {
                    ""
                } else {
                    recentDialogue.joinToString("\n") { (s, t) -> "- \"$s\" => \"$t\"" }
                }
            }

            val systemPrompt = buildString {
                append("You are an expert film & TV drama subtitle translator supporting Chinese, English, and Russian. ")
                append("Translate the given subtitle from ")
                append(srcLabel)
                append(" into natural, colloquial ")
                append(targetLang.nativeName)
                append(" (")
                append(targetLang.displayName)
                append("). ")
                append("Silently recover minor single-character OCR typos (such as visually similar Chinese characters or homophones) using sentence and dialogue context. ")
                append("Keep the translation concise for screen reading. Output ONLY the translated subtitle text with no quotes, markdown, or explanations.")
            }

            val userContent = if (contextBlock.isBlank()) {
                text
            } else {
                "Recent lines for context only:\n$contextBlock\n\nTranslate this line:\n$text"
            }

            val bodyDto = ChatCompletionRequestDto(
                model = model.ifBlank { com.togethersub.app.model.AppSettings.DEFAULT_API_MODEL },
                messages = listOf(
                    ChatMessageDto("system", systemPrompt),
                    ChatMessageDto("user", userContent)
                )
            )

            val endpoint = "${baseUrl.trimEnd('/')}/chat/completions"
            val request = Request.Builder()
                .url(endpoint)
                .header("Authorization", "Bearer ${apiKey.trim()}")
                .post(json.encodeToString(bodyDto).toRequestBody(jsonMediaType))
                .build()

            httpClient.newCall(request).execute().use { response ->
                val raw = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    throw IllegalStateException("翻译 API 错误 ${response.code}: ${raw.take(140)}")
                }
                val parsed = json.decodeFromString<ChatCompletionResponseDto>(raw)
                val rawContent = parsed.choices.firstOrNull()?.message?.content.orEmpty()
                val translated = rawContent
                    .replace(THINK_TAG_REGEX, "")
                    .lines()
                    .joinToString("\n") { it.trimEnd() }
                    .trim()
                if (translated.isNotEmpty() &&
                    text.trim().length >= 2 &&
                    translated.length <= text.length * 6 + 40
                ) {
                    synchronized(recentDialogue) {
                        if (recentDialogue.size >= 3) recentDialogue.removeFirst()
                        recentDialogue.addLast(text to translated)
                    }
                }
                translated
            }
        }
    }

    fun clearContext() {
        synchronized(recentDialogue) { recentDialogue.clear() }
    }

    companion object {
        private val THINK_TAG_REGEX = Regex("""<think>[\s\S]*?</think>""")
    }
}
