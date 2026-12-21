package com.togethersub.app.ocr

import android.graphics.Bitmap
import android.util.Base64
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
import java.io.ByteArrayOutputStream

@Serializable
private data class VisionImageUrl(
    val url: String
)

@Serializable
private data class VisionContentPart(
    val type: String,
    val text: String? = null,
    @SerialName("image_url")
    val imageUrl: VisionImageUrl? = null
)

@Serializable
private data class VisionMessage(
    val role: String,
    val content: List<VisionContentPart>
)

@Serializable
private data class VisionChatRequest(
    val model: String,
    val temperature: Double = 0.1,
    @SerialName("max_tokens")
    val maxTokens: Int = 200,
    val messages: List<VisionMessage>
)

@Serializable
private data class VisionChoiceMessage(
    val content: String? = null
)

@Serializable
private data class VisionChoice(
    val message: VisionChoiceMessage? = null
)

@Serializable
private data class VisionChatResponse(
    val choices: List<VisionChoice> = emptyList()
)

/**
 * Single-pass multimodal Vision OCR + translation via any OpenAI-compatible vision endpoint.
 */
class CloudVisionOcrEngine(
    private val httpClient: OkHttpClient
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    suspend fun recognizeAndTranslate(
        bitmap: Bitmap,
        sourceLang: AppLanguage,
        targetLang: AppLanguage,
        baseUrl: String,
        apiKey: String,
        model: String
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            require(apiKey.isNotBlank()) { "未配置视觉大模型 API Key" }

            val base64Jpeg = encodeBitmapAsBase64Jpeg(bitmap)
            val sourceHint = if (sourceLang == AppLanguage.AUTO) {
                "Chinese, English, or Russian"
            } else {
                sourceLang.nativeName
            }
            val prompt = buildString {
                append("Read the movie/TV subtitle visible in this cropped frame (expected language: ")
                append(sourceHint)
                append("). Translate it naturally into ")
                append(targetLang.nativeName)
                append(" (")
                append(targetLang.displayName)
                append("). Output ONLY the translated subtitle text with no quotes, notes, or original text. ")
                append("If no readable subtitle exists, output exactly: NONE")
            }

            val payload = VisionChatRequest(
                model = model.ifBlank { com.togethersub.app.model.AppSettings.DEFAULT_VISION_MODEL },
                messages = listOf(
                    VisionMessage(
                        role = "user",
                        content = listOf(
                            VisionContentPart(type = "text", text = prompt),
                            VisionContentPart(
                                type = "image_url",
                                imageUrl = VisionImageUrl("data:image/jpeg;base64,$base64Jpeg")
                            )
                        )
                    )
                )
            )

            val endpoint = "${baseUrl.trimEnd('/')}/chat/completions"
            val request = Request.Builder()
                .url(endpoint)
                .header("Authorization", "Bearer ${apiKey.trim()}")
                .post(json.encodeToString(payload).toRequestBody(jsonMediaType))
                .build()

            httpClient.newCall(request).execute().use { response ->
                val rawBody = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    throw IllegalStateException("视觉 API 错误 ${response.code}: ${rawBody.take(140)}")
                }
                val parsed = json.decodeFromString<VisionChatResponse>(rawBody)
                val output = parsed.choices.firstOrNull()?.message?.content?.trim().orEmpty()
                if (output.equals("NONE", ignoreCase = true)) "" else output
            }
        }
    }

    private fun encodeBitmapAsBase64Jpeg(bitmap: Bitmap): String {
        val scaled = if (bitmap.width > 960) {
            val ratio = 960f / bitmap.width
            Bitmap.createScaledBitmap(bitmap, 960, (bitmap.height * ratio).toInt().coerceAtLeast(16), true)
        } else {
            bitmap
        }
        val stream = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, 82, stream)
        if (scaled !== bitmap) scaled.recycle()
        return Base64.encodeToString(stream.toByteArray(), Base64.NO_WRAP)
    }
}
