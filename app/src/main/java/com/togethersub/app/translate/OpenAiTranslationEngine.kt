package com.togethersub.app.translate

import com.togethersub.app.model.AppLanguage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.BufferedReader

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
    val stream: Boolean = false,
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

@Serializable
private data class ChatStreamDeltaDto(
    val content: String? = null
)

@Serializable
private data class ChatStreamChoiceDto(
    val delta: ChatStreamDeltaDto? = null
)

@Serializable
private data class ChatStreamChunkDto(
    val choices: List<ChatStreamChoiceDto> = emptyList()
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
        model: String,
        showContextPrompt: String = "",
        enableStreaming: Boolean = false,
        onPartialUpdate: (suspend (String) -> Unit)? = null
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

            val systemPrompt = buildSystemPrompt(
                srcLabel = srcLabel,
                targetLang = targetLang,
                showContextPrompt = showContextPrompt
            )

            val userContent = if (contextBlock.isBlank()) {
                text
            } else {
                "Recent lines for context only:\n$contextBlock\n\nTranslate this line:\n$text"
            }

            val wantsStream = enableStreaming && onPartialUpdate != null
            val bodyDto = ChatCompletionRequestDto(
                model = model.ifBlank { com.togethersub.app.model.AppSettings.DEFAULT_API_MODEL },
                stream = wantsStream,
                messages = listOf(
                    ChatMessageDto("system", systemPrompt),
                    ChatMessageDto("user", userContent)
                )
            )

            val endpoint = "${baseUrl.trimEnd('/')}/chat/completions"
            val reqBuilder = Request.Builder()
                .url(endpoint)
                .header("Authorization", "Bearer ${apiKey.trim()}")
                .post(json.encodeToString(bodyDto).toRequestBody(jsonMediaType))
            if (wantsStream) {
                reqBuilder.header("Accept", "text/event-stream")
            }

            val call = httpClient.newCall(reqBuilder.build())
            val cancelHandle = currentCoroutineContext()[Job]?.invokeOnCompletion { cause ->
                if (cause != null) call.cancel()
            }

            try {
                call.execute().use { response ->
                    if (!response.isSuccessful) {
                        val raw = response.body?.string().orEmpty()
                        throw IllegalStateException("翻译 API 错误 ${response.code}: ${raw.take(140)}")
                    }

                    val contentType = response.header("Content-Type").orEmpty()
                    val isEventStream = wantsStream && contentType.contains("event-stream", ignoreCase = true)

                    val translated = if (isEventStream) {
                        readStreamingBody(
                            reader = response.body?.charStream()?.let(::BufferedReader),
                            onPartialUpdate = onPartialUpdate!!
                        )
                    } else {
                        val raw = response.body?.string().orEmpty()
                        val parsed = json.decodeFromString<ChatCompletionResponseDto>(raw)
                        val rawContent = parsed.choices.firstOrNull()?.message?.content.orEmpty()
                        cleanFinalOutput(rawContent)
                    }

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
            } finally {
                cancelHandle?.dispose()
            }
        }
    }

    private suspend fun readStreamingBody(
        reader: BufferedReader?,
        onPartialUpdate: suspend (String) -> Unit
    ): String {
        if (reader == null) return ""
        val rawAccumulator = StringBuilder()
        var lastEmitted = ""
        var lastEmitAtMs = 0L

        reader.use { br ->
            while (currentCoroutineContext().isActive) {
                val line = br.readLine() ?: break
                val payload = extractSseDataPayload(line) ?: continue
                if (payload == "[DONE]") break

                val delta = parseStreamDeltaContent(payload) ?: continue
                if (delta.isEmpty()) continue
                rawAccumulator.append(delta)

                val visible = stripInProgressThinkTags(rawAccumulator.toString())
                val now = System.currentTimeMillis()
                if (visible.isNotEmpty() &&
                    visible != lastEmitted &&
                    (now - lastEmitAtMs >= STREAM_UI_THROTTLE_MS || visible.length - lastEmitted.length >= 4)
                ) {
                    lastEmitted = visible
                    lastEmitAtMs = now
                    onPartialUpdate(visible)
                }
            }
        }
        return cleanFinalOutput(rawAccumulator.toString())
    }

    private fun parseStreamDeltaContent(payload: String): String? {
        return runCatching {
            val chunk = json.decodeFromString<ChatStreamChunkDto>(payload)
            chunk.choices.firstOrNull()?.delta?.content
        }.getOrNull()
    }

    fun clearContext() {
        synchronized(recentDialogue) { recentDialogue.clear() }
    }

    companion object {
        private const val STREAM_UI_THROTTLE_MS = 45L
        private val THINK_TAG_REGEX = Regex("""<(?:think|thought)>[\s\S]*?</(?:think|thought)>""")

        fun buildSystemPrompt(
            srcLabel: String,
            targetLang: AppLanguage,
            showContextPrompt: String = ""
        ): String = buildString {
            append("You are an expert film & TV drama subtitle translator supporting Chinese, English, and Russian. ")
            append("Translate the given subtitle from ")
            append(srcLabel)
            append(" into natural, colloquial ")
            append(targetLang.nativeName)
            append(" (")
            append(targetLang.displayName)
            append("). ")
            append("Silently recover minor single-character OCR typos (such as visually similar Chinese characters or homophones) using sentence and dialogue context. ")
            if (showContextPrompt.isNotBlank()) {
                append("\nActive show/movie glossary & style rules (strictly keep character names consistent and apply OCR hints):\n")
                append(showContextPrompt.trim())
                append('\n')
            }
            append("Keep the translation concise for screen reading. Output ONLY the translated subtitle text with no quotes, markdown, or explanations.")
        }

        fun extractSseDataPayload(line: String): String? {
            val trimmed = line.trim()
            if (!trimmed.startsWith("data:")) return null
            return trimmed.removePrefix("data:").trim().takeIf { it.isNotEmpty() }
        }

        fun stripInProgressThinkTags(raw: String): String {
            val withoutClosed = raw.replace(THINK_TAG_REGEX, "")
            val openThink = withoutClosed.indexOf("<think>")
            val openThought = withoutClosed.indexOf("<thought>")
            val openIdx = listOf(openThink, openThought).filter { it >= 0 }.minOrNull() ?: -1
            val safe = if (openIdx >= 0) withoutClosed.substring(0, openIdx) else withoutClosed
            return safe.lines().joinToString("\n") { it.trimEnd() }.trim()
        }

        fun cleanFinalOutput(rawContent: String): String {
            return stripInProgressThinkTags(rawContent)
        }
    }
}
