package com.togethersub.app

import com.togethersub.app.updater.AppUpdater
import com.togethersub.app.updater.UpdateSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdaterTest {

    @Test
    fun parsesGitCodeGitHubAndManifestUpdateSources() {
        assertEquals(
            UpdateSource.GitCode("qjwyhdd/TogetherSub", null),
            AppUpdater.parseUpdateSource("https://gitcode.com/qjwyhdd/TogetherSub")
        )
        assertEquals(
            UpdateSource.GitCode("qjwyhdd/TogetherSub", null),
            AppUpdater.parseUpdateSource("https://gitcode.com/qjwyhdd/TogetherSub.git/")
        )
        assertEquals(
            UpdateSource.GitCode("qjwyhdd/TogetherSub", null),
            AppUpdater.parseUpdateSource("gitcode:qjwyhdd/TogetherSub")
        )
        assertEquals(
            UpdateSource.GitCode(
                "qjwyhdd/TogetherSub",
                "https://api.gitcode.com/api/v5/repos/qjwyhdd/TogetherSub/releases/latest"
            ),
            AppUpdater.parseUpdateSource("https://api.gitcode.com/api/v5/repos/qjwyhdd/TogetherSub/releases/latest")
        )
        assertEquals(
            UpdateSource.DirectManifest("https://example.com/version.json?t=1"),
            AppUpdater.parseUpdateSource("https://example.com/version.json?t=1")
        )
        assertEquals(
            UpdateSource.GitHub("a/b"),
            AppUpdater.parseUpdateSource("a/b")
        )
        assertNull(AppUpdater.parseUpdateSource(""))
    }

    @Test
    fun normalizesGitHubRepoSlugsAndUrls() {
        assertEquals("daniubidani-debug/TogetherSub", AppUpdater.normalizeRepoSlug("daniubidani-debug/TogetherSub"))
        assertEquals("daniubidani-debug/TogetherSub", AppUpdater.normalizeRepoSlug("https://github.com/daniubidani-debug/TogetherSub"))
        assertEquals("daniubidani-debug/TogetherSub", AppUpdater.normalizeRepoSlug("https://github.com/daniubidani-debug/TogetherSub.git/"))
        assertNull(AppUpdater.normalizeRepoSlug("invalid-only-one-part"))
    }

    @Test
    fun comparesVersionCodesAndSemVerTagsCorrectly() {
        assertTrue(AppUpdater.isNewerVersion("v1.0.2", null, "1.0.1", 2))
        assertTrue(AppUpdater.isNewerVersion("1.1.0", 3, "1.0.1", 2))
        assertTrue(AppUpdater.isNewerVersion("1.0.1", 3, "1.0.1", 2))
        assertFalse(AppUpdater.isNewerVersion("v1.0.1", 2, "1.0.1", 2))
        assertFalse(AppUpdater.isNewerVersion("v1.0.0", 1, "1.0.1", 2))
    }

    @Test
    fun parsesReleaseTagAndApkLinksFromGitHubHtml() {
        val tag = AppUpdater.parseReleaseTagFromRedirectUrl(
            "https://github.com/daniubidani-debug/TogetherSub/releases/tag/v1.0.2?foo=1"
        )
        assertEquals("v1.0.2", tag)

        val html = """
            <a href="/daniubidani-debug/TogetherSub/releases/download/v1.0.2/TogetherSub-v1.0.2-release.apk">APK</a>
            <a href="/daniubidani-debug/TogetherSub/releases/download/v1.0.2/version.json">JSON</a>
        """.trimIndent()
        val links = AppUpdater.parseApkLinksFromExpandedAssetsHtml(html)
        assertEquals(
            listOf("/daniubidani-debug/TogetherSub/releases/download/v1.0.2/TogetherSub-v1.0.2-release.apk"),
            links
        )
    }

    @Test
    fun buildsMirrorFirstCandidateUrls() {
        val raw = "https://github.com/a/b/releases/download/v1.0.2/app.apk"
        assertEquals(
            listOf("https://ghfast.top/$raw", raw),
            AppUpdater.buildCandidateDownloadUrls(raw, "https://ghfast.top/")
        )
        assertEquals(listOf(raw), AppUpdater.buildCandidateDownloadUrls(raw, ""))
    }
}
