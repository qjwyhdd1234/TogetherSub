package com.togethersub.app.data

import android.content.Context
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.TranslateRemoteModel
import com.togethersub.app.model.AppLanguage
import com.togethersub.app.model.ModelKind
import com.togethersub.app.model.OfflineModelItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream

class OfflineModelManager(
    private val context: Context,
    private val httpClient: OkHttpClient
) {
    val tesseractRootDir: File
        get() = File(context.filesDir, "tesseract")

    val tessDataDir: File
        get() = File(tesseractRootDir, "tessdata")

    private val remoteModelManager = RemoteModelManager.getInstance()

    fun isTesseractModelDownloaded(language: AppLanguage): Boolean {
        val code = language.tesseractCode ?: return false
        val file = File(tessDataDir, "$code.traineddata")
        return file.exists() && file.length() > MIN_TRAINEDDATA_BYTES
    }

    suspend fun copyBundledTessDataIfAny() = withContext(Dispatchers.IO) {
        if (!tessDataDir.exists()) tessDataDir.mkdirs()
        val bundledFiles = runCatching { context.assets.list("tessdata") }.getOrNull() ?: return@withContext
        for (name in bundledFiles) {
            if (!name.endsWith(".traineddata")) continue
            val target = File(tessDataDir, name)
            if (target.exists() && target.length() > MIN_TRAINEDDATA_BYTES) continue
            runCatching {
                context.assets.open("tessdata/$name").use { input ->
                    FileOutputStream(target).use { output -> input.copyTo(output) }
                }
            }
        }
    }

    suspend fun downloadTesseractModel(
        language: AppLanguage,
        preferredMirrorBaseUrl: String,
        onProgress: (Int) -> Unit = {}
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val code = language.tesseractCode
            ?: return@withContext Result.failure(IllegalArgumentException("不支持的 OCR 语言"))
        if (!tessDataDir.exists()) tessDataDir.mkdirs()

        val candidates = listOf(
            "${preferredMirrorBaseUrl.trimEnd('/')}/$code.traineddata",
            "https://github.com/tesseract-ocr/tessdata_fast/raw/main/$code.traineddata"
        ).distinct()

        var lastError: Throwable? = null
        for (url in candidates) {
            val result = downloadSingleFile(url, File(tessDataDir, "$code.traineddata"), onProgress)
            if (result.isSuccess) return@withContext result
            lastError = result.exceptionOrNull()
        }
        Result.failure(lastError ?: IllegalStateException("模型下载失败"))
    }

    fun deleteTesseractModel(language: AppLanguage) {
        val code = language.tesseractCode ?: return
        File(tessDataDir, "$code.traineddata").delete()
    }

    suspend fun downloadMlKitTranslationModel(language: AppLanguage): Result<Unit> = runCatching {
        val code = toMlKitLangCode(language)
            ?: throw IllegalArgumentException("不支持的翻译语言")
        val model = TranslateRemoteModel.Builder(code).build()
        val conditions = DownloadConditions.Builder().build()
        remoteModelManager.download(model, conditions).await()
        Unit
    }

    suspend fun deleteMlKitTranslationModel(language: AppLanguage): Result<Unit> = runCatching {
        val code = toMlKitLangCode(language) ?: return@runCatching
        val model = TranslateRemoteModel.Builder(code).build()
        remoteModelManager.deleteDownloadedModel(model).await()
        Unit
    }

    suspend fun getAllModelItems(): List<OfflineModelItem> {
        copyBundledTessDataIfAny()
        val downloadedMlKit = runCatching {
            remoteModelManager.getDownloadedModels(TranslateRemoteModel::class.java)
                .await()
                .map { it.language }
                .toSet()
        }.getOrDefault(emptySet())

        val ocrItems = listOf(
            OfflineModelItem(
                id = "ocr_ru",
                language = AppLanguage.RU,
                kind = ModelKind.TESSERACT_OCR,
                title = "俄语离线 OCR (Tesseract rus)",
                description = "看俄语剧必备：已随安装包内置，首次启动自动释放到本地",
                approxSizeLabel = "~3.8 MB",
                isDownloaded = isTesseractModelDownloaded(AppLanguage.RU)
            ),
            OfflineModelItem(
                id = "ocr_en",
                language = AppLanguage.EN,
                kind = ModelKind.TESSERACT_OCR,
                title = "英语备用离线 OCR (Tesseract eng)",
                description = "可选增强包；默认英语也可直接由内置 ML Kit 识别",
                approxSizeLabel = "~4 MB",
                isDownloaded = isTesseractModelDownloaded(AppLanguage.EN)
            ),
            OfflineModelItem(
                id = "ocr_zh",
                language = AppLanguage.ZH,
                kind = ModelKind.TESSERACT_OCR,
                title = "简体中文备用 OCR (Tesseract chi_sim)",
                description = "可选增强包；默认中文优先使用高精度内置 ML Kit",
                approxSizeLabel = "~2.5 MB",
                isDownloaded = isTesseractModelDownloaded(AppLanguage.ZH)
            )
        )

        val translateItems = listOf(
            OfflineModelItem(
                id = "trans_zh",
                language = AppLanguage.ZH,
                kind = ModelKind.MLKIT_TRANSLATION,
                title = "中文离线翻译模型 (ML Kit)",
                description = "离线互译为中文或从中文译出",
                approxSizeLabel = "~30 MB",
                isDownloaded = TranslateLanguage.CHINESE in downloadedMlKit
            ),
            OfflineModelItem(
                id = "trans_en",
                language = AppLanguage.EN,
                kind = ModelKind.MLKIT_TRANSLATION,
                title = "英语离线翻译模型 (ML Kit)",
                description = "离线英↔中 / 英↔俄互译桥梁模型（强烈建议下载）",
                approxSizeLabel = "~30 MB",
                isDownloaded = TranslateLanguage.ENGLISH in downloadedMlKit
            ),
            OfflineModelItem(
                id = "trans_ru",
                language = AppLanguage.RU,
                kind = ModelKind.MLKIT_TRANSLATION,
                title = "俄语离线翻译模型 (ML Kit)",
                description = "离线俄↔中 / 俄↔英互译必需模型",
                approxSizeLabel = "~30 MB",
                isDownloaded = TranslateLanguage.RUSSIAN in downloadedMlKit
            )
        )

        return ocrItems + translateItems
    }

    private fun downloadSingleFile(
        url: String,
        target: File,
        onProgress: (Int) -> Unit
    ): Result<Unit> = runCatching {
        val tempFile = File(target.parentFile, "${target.name}.tmp")
        if (tempFile.exists()) tempFile.delete()

        val request = Request.Builder().url(url).build()
        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IllegalStateException("HTTP ${response.code} 下载失败: $url")
            }
            val body = response.body ?: throw IllegalStateException("空响应体")
            val total = body.contentLength()
            var downloaded = 0L
            var lastReported = -1

            body.byteStream().use { input ->
                FileOutputStream(tempFile).use { output ->
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val read = input.read(buf)
                        if (read == -1) break
                        output.write(buf, 0, read)
                        downloaded += read
                        if (total > 0) {
                            val pct = ((downloaded * 100) / total).toInt().coerceIn(0, 100)
                            if (pct != lastReported) {
                                lastReported = pct
                                onProgress(pct)
                            }
                        }
                    }
                    output.flush()
                }
            }
        }

        if (tempFile.length() < MIN_TRAINEDDATA_BYTES) {
            tempFile.delete()
            throw IllegalStateException("下载的文件异常过小，可能被镜像拦截")
        }
        if (target.exists()) target.delete()
        if (!tempFile.renameTo(target)) {
            tempFile.copyTo(target, overwrite = true)
            tempFile.delete()
        }
        onProgress(100)
    }

    companion object {
        private const val MIN_TRAINEDDATA_BYTES = 100_000L

        fun toMlKitLangCode(language: AppLanguage): String? = when (language) {
            AppLanguage.ZH -> TranslateLanguage.CHINESE
            AppLanguage.EN -> TranslateLanguage.ENGLISH
            AppLanguage.RU -> TranslateLanguage.RUSSIAN
            AppLanguage.AUTO -> null
        }
    }
}
