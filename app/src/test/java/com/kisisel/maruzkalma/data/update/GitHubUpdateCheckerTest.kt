package com.kisisel.maruzkalma.data.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GitHubUpdateCheckerTest {

    @Test
    fun `release urls point to Kokina repository releases endpoint`() {
        assertEquals(
            "https://api.github.com/repos/redsurgeonn/Kokina/releases?per_page=10",
            GitHubUpdateChecker.RELEASES_LIST_URL
        )
        assertEquals(
            "https://github.com/redsurgeonn/Kokina/releases/latest",
            GitHubUpdateChecker.LATEST_RELEASE_WEB_URL
        )
    }

    @Test
    fun `selectLatestAndroidRelease skips windows exe-only releases and drafts and picks newest apk`() {
        val json = """
            [
              {
                "tag_name": "v2.0.0",
                "html_url": "https://github.com/redsurgeonn/Kokina/releases/tag/v2.0.0",
                "draft": false,
                "prerelease": false,
                "assets": [
                  {
                    "name": "Kokina_2.0.0_x64-setup.exe",
                    "browser_download_url": "https://github.com/redsurgeonn/Kokina/releases/download/v2.0.0/Kokina_2.0.0_x64-setup.exe"
                  }
                ]
              },
              {
                "tag_name": "v1.9.5",
                "html_url": "https://github.com/redsurgeonn/Kokina/releases/tag/v1.9.5",
                "draft": true,
                "prerelease": false,
                "assets": [
                  {
                    "name": "app-release.apk",
                    "browser_download_url": "https://github.com/redsurgeonn/Kokina/releases/download/v1.9.5/app-release.apk"
                  }
                ]
              },
              {
                "tag_name": "v1.9",
                "html_url": "https://github.com/redsurgeonn/Kokina/releases/tag/v1.9",
                "draft": false,
                "prerelease": false,
                "assets": [
                  {
                    "name": "app-release.apk",
                    "browser_download_url": "https://github.com/redsurgeonn/Kokina/releases/download/v1.9/app-release.apk"
                  }
                ]
              },
              {
                "tag_name": "v1.8.2",
                "html_url": "https://github.com/redsurgeonn/Kokina/releases/tag/v1.8.2",
                "draft": false,
                "prerelease": false,
                "assets": [
                  {
                    "name": "app-release.apk",
                    "browser_download_url": "https://github.com/redsurgeonn/Kokina/releases/download/v1.8.2/app-release.apk"
                  }
                ]
              }
            ]
        """.trimIndent()

        val selected = GitHubUpdateChecker.selectLatestAndroidRelease(json)
        assertEquals("v1.9", selected?.tag)
        assertEquals("https://github.com/redsurgeonn/Kokina/releases/tag/v1.9", selected?.releaseUrl)
        assertEquals("https://github.com/redsurgeonn/Kokina/releases/download/v1.9/app-release.apk", selected?.apkDownloadUrl)
    }

    @Test
    fun `selectLatestAndroidRelease returns null when no apk asset exists`() {
        val exeOnlyJson = """
            [
              {
                "tag_name": "v1.9.1",
                "html_url": "https://github.com/redsurgeonn/Kokina/releases/tag/v1.9.1",
                "draft": false,
                "prerelease": false,
                "assets": [
                  {
                    "name": "Kokina-desktop.exe",
                    "browser_download_url": "https://example.com/Kokina-desktop.exe"
                  }
                ]
              }
            ]
        """.trimIndent()

        assertNull(GitHubUpdateChecker.selectLatestAndroidRelease(exeOnlyJson))
        assertNull(GitHubUpdateChecker.selectLatestAndroidRelease(""))
    }

    @Test
    fun `parseTagFromRedirectLocation parses full url, relative path, trailing slash and query`() {
        assertEquals(
            "v1.2" to "https://github.com/redsurgeonn/Kokina/releases/tag/v1.2",
            GitHubUpdateChecker.parseTagFromRedirectLocation(
                "https://github.com/redsurgeonn/Kokina/releases/tag/v1.2"
            )
        )
        assertEquals(
            "v1.2.1" to "https://github.com/redsurgeonn/Kokina/releases/tag/v1.2.1",
            GitHubUpdateChecker.parseTagFromRedirectLocation(
                "/redsurgeonn/Kokina/releases/tag/v1.2.1/?ref=head#top"
            )
        )
    }

    @Test
    fun `parseTagFromRedirectLocation rejects invalid or empty locations`() {
        assertNull(GitHubUpdateChecker.parseTagFromRedirectLocation(null))
        assertNull(GitHubUpdateChecker.parseTagFromRedirectLocation("   "))
        assertNull(GitHubUpdateChecker.parseTagFromRedirectLocation("https://github.com/redsurgeonn/Kokina/releases"))
        assertNull(GitHubUpdateChecker.parseTagFromRedirectLocation("https://github.com/redsurgeonn/Kokina/releases/tag/"))
        assertNull(GitHubUpdateChecker.parseTagFromRedirectLocation("https://github.com/redsurgeonn/Kokina/releases/tag/v1.2/extra"))
    }
}
