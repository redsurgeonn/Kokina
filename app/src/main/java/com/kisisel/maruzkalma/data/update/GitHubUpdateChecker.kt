package com.kisisel.maruzkalma.data.update

import android.content.Context
import com.kisisel.maruzkalma.BuildConfig
import com.kisisel.maruzkalma.data.preferences.UserPreferencesRepository
import com.kisisel.maruzkalma.domain.update.UpdateCacheState
import com.kisisel.maruzkalma.domain.update.VersionComparator
import com.kisisel.maruzkalma.worker.NotificationHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

sealed interface UpdateCheckResult {
    data class UpdateAvailable(val tag: String, val url: String) : UpdateCheckResult
    data object UpToDate : UpdateCheckResult
    data object SkippedThrottle : UpdateCheckResult
    data class Failure(val message: String) : UpdateCheckResult
}

/**
 * Yalnızca uygulama açıldığında (veya Ayarlar'dan manuel tetiklendiğinde) çalışır.
 * Arka planda WorkManager / Service üzerinde KESİNLİKLE çalıştırılmaz.
 */
class GitHubUpdateChecker(
    private val appContext: Context,
    private val preferencesRepository: UserPreferencesRepository,
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()
) {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun checkForUpdates(force: Boolean = false): UpdateCheckResult = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val cache = preferencesRepository.getPreferencesOnce().updateCache

        if (!force && cache.lastUpdateCheckMillis > 0L && (now - cache.lastUpdateCheckMillis) < THROTTLE_MS) {
            return@withContext if (VersionComparator.isNewer(cache.latestReleaseTag, BuildConfig.VERSION_NAME)) {
                UpdateCheckResult.UpdateAvailable(cache.latestReleaseTag, cache.latestReleaseUrl)
            } else {
                UpdateCheckResult.SkippedThrottle
            }
        }

        val reqBuilder = Request.Builder()
            .url(LATEST_RELEASE_URL)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "Kokina-Android/${BuildConfig.VERSION_NAME}")

        if (cache.releaseEtag.isNotBlank()) {
            reqBuilder.header("If-None-Match", cache.releaseEtag)
        }

        runCatching {
            httpClient.newCall(reqBuilder.build()).execute().use { resp ->
                if (resp.code == 304) {
                    val updated = cache.copy(lastUpdateCheckMillis = now)
                    preferencesRepository.setUpdateCache(updated)
                    return@use if (VersionComparator.isNewer(updated.latestReleaseTag, BuildConfig.VERSION_NAME)) {
                        UpdateCheckResult.UpdateAvailable(updated.latestReleaseTag, updated.latestReleaseUrl)
                    } else {
                        UpdateCheckResult.UpToDate
                    }
                }

                if (resp.code == 403 || resp.code == 429) {
                    val fallback = fetchLatestReleaseViaRedirectHead()
                    if (fallback != null) {
                        return@use handleResolvedRelease(
                            tag = fallback.first,
                            url = fallback.second,
                            newEtag = "",
                            cache = cache,
                            now = now
                        )
                    }
                    return@use UpdateCheckResult.Failure("Güncelleme kontrolü başarısız (HTTP ${resp.code}).")
                }

                if (!resp.isSuccessful) {
                    return@use UpdateCheckResult.Failure("Güncelleme kontrolü başarısız (HTTP ${resp.code}).")
                }

                val body = resp.body?.string().orEmpty()
                val root = json.parseToJsonElement(body).jsonObject
                val tag = root["tag_name"]?.jsonPrimitive?.content.orEmpty().trim()
                val url = root["html_url"]?.jsonPrimitive?.content.orEmpty().trim()
                val newEtag = resp.header("ETag").orEmpty()

                handleResolvedRelease(
                    tag = tag,
                    url = url,
                    newEtag = newEtag,
                    cache = cache,
                    now = now
                )
            }
        }.getOrElse { err ->
            UpdateCheckResult.Failure(err.localizedMessage ?: "Ağ bağlantısı yok.")
        }
    }

    private suspend fun handleResolvedRelease(
        tag: String,
        url: String,
        newEtag: String,
        cache: UpdateCacheState,
        now: Long
    ): UpdateCheckResult {
        val isNewer = VersionComparator.isNewer(tag, BuildConfig.VERSION_NAME)
        var notifiedTag = cache.lastNotifiedReleaseTag

        if (isNewer && url.isNotBlank() && notifiedTag != tag) {
            NotificationHelper.showUpdateAvailableNotification(
                context = appContext,
                versionTag = tag,
                releaseUrl = url
            )
            notifiedTag = tag
        }

        val updated = cache.copy(
            lastUpdateCheckMillis = now,
            latestReleaseTag = tag,
            latestReleaseUrl = url,
            lastNotifiedReleaseTag = notifiedTag,
            releaseEtag = newEtag.ifBlank { cache.releaseEtag }
        )
        preferencesRepository.setUpdateCache(updated)

        return if (isNewer && url.isNotBlank()) {
            UpdateCheckResult.UpdateAvailable(tag, url)
        } else {
            UpdateCheckResult.UpToDate
        }
    }

    private fun fetchLatestReleaseViaRedirectHead(): Pair<String, String>? {
        val noRedirectClient = httpClient.newBuilder()
            .followRedirects(false)
            .followSslRedirects(false)
            .build()
        val request = Request.Builder()
            .url(LATEST_RELEASE_WEB_URL)
            .head()
            .header("User-Agent", "Kokina-Android/${BuildConfig.VERSION_NAME}")
            .build()
        return runCatching {
            noRedirectClient.newCall(request).execute().use { resp ->
                if (resp.code in 300..399) {
                    parseTagFromRedirectLocation(resp.header("Location"))
                } else {
                    null
                }
            }
        }.getOrNull()
    }

    companion object {
        const val LATEST_RELEASE_URL = "https://api.github.com/repos/redsurgeonn/Kokina/releases/latest"
        const val LATEST_RELEASE_WEB_URL = "https://github.com/redsurgeonn/Kokina/releases/latest"
        private const val GITHUB_HOST = "https://github.com"
        private const val RELEASES_TAG_SEGMENT = "/releases/tag/"
        private const val THROTTLE_MS = 30L * 60L * 1000L

        fun parseTagFromRedirectLocation(location: String?): Pair<String, String>? {
            val raw = location?.trim().orEmpty()
            if (raw.isEmpty()) return null
            val withoutQueryOrFragment = raw.substringBefore('?').substringBefore('#').trimEnd('/')
            val normalizedUrl = if (withoutQueryOrFragment.startsWith("/")) {
                "$GITHUB_HOST$withoutQueryOrFragment"
            } else {
                withoutQueryOrFragment
            }
            val markerIdx = normalizedUrl.indexOf(RELEASES_TAG_SEGMENT)
            if (markerIdx < 0) return null
            val tag = normalizedUrl.substring(markerIdx + RELEASES_TAG_SEGMENT.length)
            if (tag.isBlank() || '/' in tag) return null
            return tag to normalizedUrl
        }
    }
}
