package com.kisisel.maruzkalma.data.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GitHubUpdateCheckerTest {

    @Test
    fun `release urls point to Kokina repository`() {
        assertEquals(
            "https://api.github.com/repos/redsurgeonn/Kokina/releases/latest",
            GitHubUpdateChecker.LATEST_RELEASE_URL
        )
        assertEquals(
            "https://github.com/redsurgeonn/Kokina/releases/latest",
            GitHubUpdateChecker.LATEST_RELEASE_WEB_URL
        )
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
