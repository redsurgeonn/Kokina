package com.kisisel.maruzkalma.domain.sync

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.net.URLEncoder

enum class RealtimeConnectionState(val labelTr: String) {
    DISCONNECTED("Çevrimdışı"),
    CONNECTING("Bağlanıyor..."),
    CONNECTED("Canlı Bağlı")
}

@Serializable
data class SupabaseConfig(
    val projectUrl: String = "",
    val publishableKey: String = "",
    val email: String = "",
    val accessToken: String = "",
    val refreshToken: String = "",
    val accessTokenExpiresAtMillis: Long = 0L,
    val userId: String = "",
    val deviceId: String = "",
    val lastSyncedAtMillis: Long = 0L,
    val lastSyncStatus: String = ""
) {
    val isAuthenticated: Boolean
        get() = projectUrl.isNotBlank() &&
            publishableKey.isNotBlank() &&
            userId.isNotBlank() &&
            (accessToken.isNotBlank() || refreshToken.isNotBlank())
}

@Serializable
data class SupabaseSyncEnvelope(
    @SerialName("user_id")
    val userId: String,
    @SerialName("payload")
    val payload: KokinaSyncPayload,
    @SerialName("updated_at")
    val updatedAt: String,
    @SerialName("device_id")
    val deviceId: String
)

object SupabaseUrlNormalizer {
    private val knownSuffixes = listOf(
        "/rest/v1",
        "/auth/v1",
        "/realtime/v1",
        "/storage/v1"
    )

    /**
     * Kullanıcının girdiği Supabase Project URL'sinden son slash'leri ve `/rest/v1` gibi
     * yanlışlıkla eklenmiş yolları temizleyip kök adresi (`https://<proje>.supabase.co`) döndürür.
     */
    fun normalizeRootUrl(raw: String): String {
        var cleaned = raw.trim()
        if (cleaned.isEmpty()) return ""

        if (!cleaned.startsWith("http://", ignoreCase = true) &&
            !cleaned.startsWith("https://", ignoreCase = true)
        ) {
            cleaned = "https://$cleaned"
        }

        cleaned = cleaned.trimEnd('/')

        var changed = true
        while (changed) {
            changed = false
            val lower = cleaned.lowercase()
            for (suffix in knownSuffixes) {
                if (lower.endsWith(suffix)) {
                    cleaned = cleaned.dropLast(suffix.length).trimEnd('/')
                    changed = true
                    break
                }
            }
        }

        return cleaned
    }

    fun toRealtimeWebSocketUrl(rawRootUrl: String, publishableKey: String): String {
        val root = normalizeRootUrl(rawRootUrl)
        if (root.isEmpty()) return ""
        val wsRoot = when {
            root.startsWith("https://", ignoreCase = true) -> "wss://${root.substring(8)}"
            root.startsWith("http://", ignoreCase = true) -> "ws://${root.substring(7)}"
            else -> "wss://$root"
        }
        val encodedKey = URLEncoder.encode(publishableKey.trim(), "UTF-8")
        return "$wsRoot/realtime/v1/websocket?apikey=$encodedKey&vsn=1.0.0"
    }
}

object SupabaseCodec {
    val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun encodeConfig(config: SupabaseConfig): String = json.encodeToString(config)

    fun decodeConfig(raw: String?): SupabaseConfig {
        if (raw.isNullOrBlank()) return SupabaseConfig()
        return runCatching { json.decodeFromString<SupabaseConfig>(raw) }
            .getOrDefault(SupabaseConfig())
    }

    fun encodeEnvelope(envelope: SupabaseSyncEnvelope): String = json.encodeToString(envelope)

    fun decodeEnvelope(raw: String): SupabaseSyncEnvelope? =
        runCatching { json.decodeFromString<SupabaseSyncEnvelope>(raw) }.getOrNull()

    fun decodeEnvelopeList(raw: String): List<SupabaseSyncEnvelope> =
        runCatching { json.decodeFromString<List<SupabaseSyncEnvelope>>(raw) }.getOrDefault(emptyList())
}
