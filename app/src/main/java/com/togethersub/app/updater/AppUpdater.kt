package com.togethersub.app.updater

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream

@Serializable
data class RemoteVersionManifest(
    val versionCode: Int? = null,
    val versionName: String = "",
    val apkUrl: String = "",
    val changelog: String = ""
)

@Serializable
private data class GitHubAssetDto(
    val name: String = "",
    val browser_download_url: String = ""
)

@Serializable
private data class GitHubReleaseDto(
    val tag_name: String = "",
    val name: String = "",
    val body: String = "",
    val assets: List<GitHubAssetDto> = emptyList()
)

data class SemVer(
    val major: Int,
    val minor: Int,
    val patch: Int
) : Comparable<SemVer> {
    override fun compareTo(other: SemVer): Int {
        if (major != other.major) return major.compareTo(other.major)
        if (minor != other.minor) return minor.compareTo(other.minor)
        return patch.compareTo(other.patch)
    }
}

data class UpdateInfo(
    val versionCode: Int?,
    val versionName: String,
    val apkUrl: String,
    val changelog: String
)

sealed interface UpdateCheckResult {
    data class Available(val info: UpdateInfo) : UpdateCheckResult
    data class UpToDate(val latestName: String) : UpdateCheckResult
    data class Error(val reason: String, val notFound: Boolean = false) : UpdateCheckResult
}

class AppUpdater(
    private val context: Context,
    private val httpClient: OkHttpClient
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val noRedirectClient = httpClient.newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    suspend fun checkForUpdate(
        repoOrManifestInput: String,
        mirrorPrefix: String,
        currentVersionCode: Int,
        currentVersionName: String
    ): UpdateCheckResult = withContext(Dispatchers.IO) {
        val trimmed = repoOrManifestInput.trim()
        if (trimmed.isEmpty()) {
            return@withContext UpdateCheckResult.Error("未配置更新仓库")
        }

        // Direct custom JSON manifest URL support
        if (trimmed.startsWith("http", ignoreCase = true) && trimmed.endsWith(".json", ignoreCase = true)) {
            val manifest = fetchManifestJson(trimmed)
                ?: return@withContext UpdateCheckResult.Error("无法读取更新配置文件")
            return@withContext evaluateCandidate(
                remoteName = manifest.versionName,
                remoteCode = manifest.versionCode,
                apkUrl = manifest.apkUrl,
                changelog = manifest.changelog,
                currentVersionCode = currentVersionCode,
                currentVersionName = currentVersionName
            )
        }

        val slug = normalizeRepoSlug(trimmed)
            ?: return@withContext UpdateCheckResult.Error("GitHub 仓库格式应为 用户名/仓库名")

        // Strategy 1: Direct Release version.json (bypasses api.github.com 60 req/hr IP rate limit)
        val manifestUrl = "https://github.com/$slug/releases/latest/download/version.json"
        for (url in buildCandidateDownloadUrls(manifestUrl, mirrorPrefix)) {
            fetchManifestJson(url)?.let { m ->
                if (m.apkUrl.isNotBlank()) {
                    return@withContext evaluateCandidate(
                        remoteName = m.versionName,
                        remoteCode = m.versionCode,
                        apkUrl = m.apkUrl,
                        changelog = m.changelog,
                        currentVersionCode = currentVersionCode,
                        currentVersionName = currentVersionName
                    )
                }
            }
        }

        // Strategy 2: GitHub web latest redirect + expanded_assets HTML (no API rate limit)
        val webResult = checkViaGitHubWebRelease(slug, mirrorPrefix)
        if (webResult is WebProbe.Found) {
            return@withContext evaluateCandidate(
                remoteName = webResult.tagName,
                remoteCode = null,
                apkUrl = webResult.apkUrl,
                changelog = "",
                currentVersionCode = currentVersionCode,
                currentVersionName = currentVersionName
            )
        }

        // Strategy 3: GitHub REST API fallback
        val apiRelease = fetchGitHubReleaseApi(slug)
        if (apiRelease != null) {
            val apkAsset = apiRelease.assets.firstOrNull { it.name.endsWith("-release.apk", ignoreCase = true) }
                ?: apiRelease.assets.firstOrNull { it.name.endsWith(".apk", ignoreCase = true) }
            if (apkAsset != null && apkAsset.browser_download_url.isNotBlank()) {
                return@withContext evaluateCandidate(
                    remoteName = apiRelease.tag_name.ifBlank { apiRelease.name },
                    remoteCode = null,
                    apkUrl = apkAsset.browser_download_url,
                    changelog = apiRelease.body.take(400),
                    currentVersionCode = currentVersionCode,
                    currentVersionName = currentVersionName
                )
            }
        }

        if (webResult is WebProbe.NotFound) {
            return@withContext UpdateCheckResult.Error(
                reason = "未找到仓库或尚未发布 Release ($slug)",
                notFound = true
            )
        }

        UpdateCheckResult.Error("检查更新失败，请检查网络或配置加速镜像")
    }

    suspend fun downloadApk(
        apkUrl: String,
        mirrorPrefix: String,
        onProgress: (Int) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
        val targetFile = File(updatesDir, "TogetherSub-update.apk")
        val tempFile = File(updatesDir, "TogetherSub-update.apk.tmp")

        var lastError: Throwable? = null
        for (candidateUrl in buildCandidateDownloadUrls(apkUrl, mirrorPrefix)) {
            val res = runCatching {
                if (tempFile.exists()) tempFile.delete()
                val req = Request.Builder()
                    .url(candidateUrl)
                    .header("User-Agent", "TogetherSub-Updater")
                    .build()
                httpClient.newCall(req).execute().use { response ->
                    if (!response.isSuccessful) {
                        throw IllegalStateException("HTTP ${response.code}")
                    }
                    val body = response.body ?: throw IllegalStateException("Empty body")
                    val total = body.contentLength()
                    var downloaded = 0L
                    var lastPct = -1

                    body.byteStream().use { input ->
                        FileOutputStream(tempFile).use { output ->
                            val buf = ByteArray(32 * 1024)
                            while (true) {
                                val read = input.read(buf)
                                if (read == -1) break
                                output.write(buf, 0, read)
                                downloaded += read
                                if (total > 0) {
                                    val pct = ((downloaded * 100) / total).toInt().coerceIn(0, 100)
                                    if (pct != lastPct) {
                                        lastPct = pct
                                        onProgress(pct)
                                    }
                                }
                            }
                            output.flush()
                        }
                    }
                }

                if (tempFile.length() < MIN_APK_BYTES || !hasZipMagicHeader(tempFile)) {
                    tempFile.delete()
                    throw IllegalStateException("下载的文件不是有效的 APK 安装包")
                }
                if (targetFile.exists()) targetFile.delete()
                if (!tempFile.renameTo(targetFile)) {
                    tempFile.copyTo(targetFile, overwrite = true)
                    tempFile.delete()
                }
                onProgress(100)
                targetFile
            }
            if (res.isSuccess) return@withContext res
            lastError = res.exceptionOrNull()
        }
        Result.failure(lastError ?: IllegalStateException("下载安装包失败"))
    }

    fun canRequestPackageInstalls(): Boolean {
        return context.packageManager.canRequestPackageInstalls()
    }

    fun createInstallIntent(apkFile: File): Intent {
        val uri: Uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile
        )
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    private sealed interface WebProbe {
        data class Found(val tagName: String, val apkUrl: String) : WebProbe
        data object NotFound : WebProbe
        data object Failed : WebProbe
    }

    private fun checkViaGitHubWebRelease(slug: String, mirrorPrefix: String): WebProbe {
        val latestUrl = "https://github.com/$slug/releases/latest"
        val redirectLocation = runCatching {
            val req = Request.Builder()
                .url(latestUrl)
                .header("User-Agent", "Mozilla/5.0")
                .build()
            noRedirectClient.newCall(req).execute().use { resp ->
                if (resp.code == 404) return WebProbe.NotFound
                resp.header("Location")
            }
        }.getOrNull() ?: return WebProbe.Failed

        val tag = parseReleaseTagFromRedirectUrl(redirectLocation) ?: return WebProbe.Failed
        val assetsUrl = "https://github.com/$slug/releases/expanded_assets/$tag"
        val html = runCatching {
            for (url in buildCandidateDownloadUrls(assetsUrl, mirrorPrefix)) {
                val req = Request.Builder().url(url).header("User-Agent", "Mozilla/5.0").build()
                httpClient.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) {
                        return@runCatching resp.body?.string()
                    }
                }
            }
            null
        }.getOrNull() ?: return WebProbe.Failed

        val apkLinks = parseApkLinksFromExpandedAssetsHtml(html)
        val chosen = apkLinks.firstOrNull { it.endsWith("-release.apk", ignoreCase = true) }
            ?: apkLinks.firstOrNull()
            ?: return WebProbe.Failed

        val fullApkUrl = if (chosen.startsWith("http")) chosen else "https://github.com$chosen"
        return WebProbe.Found(tag, fullApkUrl)
    }

    private fun fetchManifestJson(url: String): RemoteVersionManifest? {
        return runCatching {
            val req = Request.Builder().url(url).header("User-Agent", "TogetherSub-Updater").build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val raw = resp.body?.string().orEmpty()
                if (!raw.trimStart().startsWith("{")) return null
                json.decodeFromString<RemoteVersionManifest>(raw)
            }
        }.getOrNull()
    }

    private fun fetchGitHubReleaseApi(slug: String): GitHubReleaseDto? {
        return runCatching {
            val req = Request.Builder()
                .url("https://api.github.com/repos/$slug/releases/latest")
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "TogetherSub-Updater")
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val raw = resp.body?.string().orEmpty()
                json.decodeFromString<GitHubReleaseDto>(raw)
            }
        }.getOrNull()
    }

    private fun evaluateCandidate(
        remoteName: String,
        remoteCode: Int?,
        apkUrl: String,
        changelog: String,
        currentVersionCode: Int,
        currentVersionName: String
    ): UpdateCheckResult {
        val cleanName = remoteName.trim().ifBlank { currentVersionName }
        return if (isNewerVersion(cleanName, remoteCode, currentVersionName, currentVersionCode)) {
            UpdateCheckResult.Available(
                UpdateInfo(
                    versionCode = remoteCode,
                    versionName = cleanName,
                    apkUrl = apkUrl,
                    changelog = changelog.trim()
                )
            )
        } else {
            UpdateCheckResult.UpToDate(cleanName)
        }
    }

    private fun hasZipMagicHeader(file: File): Boolean {
        return runCatching {
            file.inputStream().use { ins ->
                val header = ByteArray(2)
                ins.read(header) == 2 && header[0] == 'P'.code.toByte() && header[1] == 'K'.code.toByte()
            }
        }.getOrDefault(false)
    }

    companion object {
        private const val MIN_APK_BYTES = 1_000_000L
        private val SEMVER_REGEX = Regex("""(\d+)\.(\d+)(?:\.(\d+))?""")
        private val APK_HREF_REGEX = Regex("""href=["']([^"']+\.apk)["']""", RegexOption.IGNORE_CASE)

        fun normalizeRepoSlug(raw: String): String? {
            var s = raw.trim().removeSuffix("/")
            if (s.endsWith(".git", ignoreCase = true)) {
                s = s.dropLast(4)
            }
            val marker = "github.com/"
            val idx = s.indexOf(marker, ignoreCase = true)
            if (idx >= 0) {
                s = s.substring(idx + marker.length)
            }
            val parts = s.split("/").filter { it.isNotBlank() }
            if (parts.size < 2) return null
            return "${parts[0]}/${parts[1]}"
        }

        fun parseSemVer(raw: String?): SemVer? {
            if (raw.isNullOrBlank()) return null
            val m = SEMVER_REGEX.find(raw) ?: return null
            val major = m.groupValues[1].toIntOrNull() ?: return null
            val minor = m.groupValues[2].toIntOrNull() ?: return null
            val patch = m.groupValues[3].toIntOrNull() ?: 0
            return SemVer(major, minor, patch)
        }

        fun isNewerVersion(
            remoteVersionName: String?,
            remoteVersionCode: Int?,
            currentVersionName: String,
            currentVersionCode: Int
        ): Boolean {
            if (remoteVersionCode != null && remoteVersionCode > currentVersionCode) {
                return true
            }
            val remoteSemVer = parseSemVer(remoteVersionName) ?: return false
            val currentSemVer = parseSemVer(currentVersionName) ?: return false
            return remoteSemVer > currentSemVer
        }

        fun parseReleaseTagFromRedirectUrl(locationUrl: String): String? {
            val marker = "/releases/tag/"
            val idx = locationUrl.indexOf(marker)
            if (idx < 0) return null
            return locationUrl.substring(idx + marker.length)
                .substringBefore('?')
                .substringBefore('#')
                .trim('/')
                .takeIf { it.isNotBlank() }
        }

        fun parseApkLinksFromExpandedAssetsHtml(html: String): List<String> {
            return APK_HREF_REGEX.findAll(html)
                .map { it.groupValues[1] }
                .distinct()
                .toList()
        }

        fun buildCandidateDownloadUrls(rawUrl: String, mirrorPrefix: String): List<String> {
            val prefix = mirrorPrefix.trim().trimEnd('/')
            if (prefix.isEmpty() || !rawUrl.startsWith("https://github.com/", ignoreCase = true)) {
                return listOf(rawUrl)
            }
            return listOf("$prefix/$rawUrl", rawUrl).distinct()
        }
    }
}
