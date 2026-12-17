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
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.Locale
import java.util.concurrent.TimeUnit

sealed interface UpdateCheckResult {
    data class UpdateAvailable(val tag: String, val url: String) : UpdateCheckResult
    data object UpToDate : UpdateCheckResult
    data object SkippedThrottle : UpdateCheckResult
    data class Failure(val message: String) : UpdateCheckResult
}

data class ResolvedAndroidRelease(
    val tag: String,
    val releaseUrl: String,
    val apkDownloadUrl: String
)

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
            .url(RELEASES_LIST_URL)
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

                if (!resp.isSuccessful) {
                    return@use UpdateCheckResult.Failure("Güncelleme kontrolü başarısız (HTTP ${resp.code}).")
                }

                val body = resp.body?.string().orEmpty()
                val newEtag = resp.header("ETag").orEmpty()
                val resolved = selectLatestAndroidRelease(body)
                if (resolved == null) {
                    preferencesRepository.setUpdateCache(
                        cache.copy(
                            lastUpdateCheckMillis = now,
                            latestReleaseTag = "",
                            latestReleaseUrl = "",
                            releaseEtag = newEtag.ifBlank { cache.releaseEtag }
                        )
                    )
                    return@use UpdateCheckResult.UpToDate
                }

                handleResolvedRelease(
                    tag = resolved.tag,
                    url = resolved.releaseUrl,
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

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        const val RELEASES_LIST_URL = "https://api.github.com/repos/redsurgeonn/Kokina/releases?per_page=10"
        const val LATEST_RELEASE_WEB_URL = "https://github.com/redsurgeonn/Kokina/releases/latest"
        private const val GITHUB_HOST = "https://github.com"
        private const val RELEASES_TAG_SEGMENT = "/releases/tag/"
        private const val THROTTLE_MS = 30L * 60L * 1000L

        fun selectLatestAndroidRelease(releasesJson: String): ResolvedAndroidRelease? {
            if (releasesJson.isBlank()) return null
            val array = runCatching { json.parseToJsonElement(releasesJson).jsonArray }
                .getOrNull() ?: return null

            var best: ResolvedAndroidRelease? = null
            for (element in array) {
                val obj = element as? JsonObject ?: continue
                val isDraft = obj["draft"]?.jsonPrimitive?.booleanOrNull == true
                val isPrerelease = obj["prerelease"]?.jsonPrimitive?.booleanOrNull == true
                if (isDraft || isPrerelease) continue

                val tag = obj["tag_name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                val releaseUrl = obj["html_url"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                if (tag.isEmpty() || releaseUrl.isEmpty()) continue

                val assets = obj["assets"] as? JsonArray ?: continue
                val apkAsset = assets.firstNotNullOfOrNull { assetEl ->
                    val assetObj = assetEl as? JsonObject ?: return@firstNotNullOfOrNull null
                    val name = assetObj["name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                    val downloadUrl = assetObj["browser_download_url"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                    if (name.lowercase(Locale.US).endsWith(".apk") && downloadUrl.isNotEmpty()) {
                        downloadUrl
                    } else {
                        null
                    }
                } ?: continue

                if (best == null || VersionComparator.compare(tag, best.tag) > 0) {
                    best = ResolvedAndroidRelease(
                        tag = tag,
                        releaseUrl = releaseUrl,
                        apkDownloadUrl = apkAsset
                    )
                }
            }
            return best
        }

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
