package com.kisisel.maruzkalma.data.sync

import com.kisisel.maruzkalma.domain.sync.AuthSignUpResult
import com.kisisel.maruzkalma.domain.sync.ParsedAuthSession
import com.kisisel.maruzkalma.domain.sync.SupabaseAuthParser
import com.kisisel.maruzkalma.domain.sync.SupabaseCodec
import com.kisisel.maruzkalma.domain.sync.SupabaseSyncEnvelope
import com.kisisel.maruzkalma.domain.sync.SupabaseUrlNormalizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class SupabaseAuthSession(
    val accessToken: String,
    val refreshToken: String,
    val expiresAtMillis: Long,
    val userId: String,
    val email: String
)

/**
 * Hafif OkHttp tabanlı Supabase Auth + REST istemcisi.
 * KRİTİK: `sb_publishable_...` anahtarı YALNIZCA `apikey` başlığında gönderilir;
 * `Authorization: Bearer` başlığına KESİNLİKLE yalnızca girişten dönen JWT `access_token` konur.
 */
class SupabaseSyncClient(
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    suspend fun signInWithPassword(
        rawUrl: String,
        publishableKey: String,
        email: String,
        password: String
    ): Result<SupabaseAuthSession> = withContext(Dispatchers.IO) {
        runCatching {
            val root = SupabaseUrlNormalizer.normalizeRootUrl(rawUrl)
            require(root.isNotBlank()) { "Supabase Project URL boş olamaz." }
            val bodyJson = buildJsonObject {
                put("email", email.trim())
                put("password", password)
            }.toString()

            val request = Request.Builder()
                .url("$root/auth/v1/token?grant_type=password")
                .header("apikey", publishableKey.trim())
                .header("Content-Type", "application/json")
                .post(bodyJson.toRequestBody(jsonMediaType))
                .build()

            httpClient.newCall(request).execute().use { resp ->
                val rawBody = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    error(extractErrorMessage(rawBody, "Giriş başarısız (HTTP ${resp.code})"))
                }
                parseAuthSession(rawBody, email.trim())
            }
        }
    }

    suspend fun refreshSession(
        rawUrl: String,
        publishableKey: String,
        refreshToken: String,
        fallbackEmail: String
    ): Result<SupabaseAuthSession> = withContext(Dispatchers.IO) {
        runCatching {
            val root = SupabaseUrlNormalizer.normalizeRootUrl(rawUrl)
            val bodyJson = buildJsonObject {
                put("refresh_token", refreshToken)
            }.toString()

            val request = Request.Builder()
                .url("$root/auth/v1/token?grant_type=refresh_token")
                .header("apikey", publishableKey.trim())
                .header("Content-Type", "application/json")
                .post(bodyJson.toRequestBody(jsonMediaType))
                .build()

            httpClient.newCall(request).execute().use { resp ->
                val rawBody = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    error(extractErrorMessage(rawBody, "Oturum yenilenemedi (HTTP ${resp.code})"))
                }
                parseAuthSession(rawBody, fallbackEmail)
            }
        }
    }

    suspend fun fetchSyncRow(
        rawUrl: String,
        publishableKey: String,
        accessToken: String,
        userId: String
    ): Result<SupabaseSyncEnvelope?> = withContext(Dispatchers.IO) {
        runCatching {
            val root = SupabaseUrlNormalizer.normalizeRootUrl(rawUrl)
            val encodedUid = URLEncoder.encode(userId, "UTF-8")
            val request = Request.Builder()
                .url("$root/rest/v1/kokina_sync?user_id=eq.$encodedUid&select=*")
                .header("apikey", publishableKey.trim())
                .header("Authorization", "Bearer $accessToken")
                .header("Accept", "application/json")
                .get()
                .build()

            httpClient.newCall(request).execute().use { resp ->
                val rawBody = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    error(extractErrorMessage(rawBody, "Sunucudan veri okunamadı (HTTP ${resp.code})"))
                }
                SupabaseCodec.decodeEnvelopeList(rawBody).firstOrNull()
            }
        }
    }

    suspend fun upsertSyncRow(
        rawUrl: String,
        publishableKey: String,
        accessToken: String,
        envelope: SupabaseSyncEnvelope
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val root = SupabaseUrlNormalizer.normalizeRootUrl(rawUrl)
            val payloadJson = SupabaseCodec.encodeEnvelope(envelope)
            val request = Request.Builder()
                .url("$root/rest/v1/kokina_sync")
                .header("apikey", publishableKey.trim())
                .header("Authorization", "Bearer $accessToken")
                .header("Content-Type", "application/json")
                .header("Prefer", "resolution=merge-duplicates,return=minimal")
                .post(payloadJson.toRequestBody(jsonMediaType))
                .build()

            httpClient.newCall(request).execute().use { resp ->
                val rawBody = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    error(extractErrorMessage(rawBody, "Sunucuya yazılamadı (HTTP ${resp.code})"))
                }
            }
        }
    }

    suspend fun signUpWithEmail(
        rawUrl: String,
        publishableKey: String,
        displayName: String,
        email: String,
        password: String
    ): Result<AuthSignUpResult> = withContext(Dispatchers.IO) {
        runCatching {
            val root = SupabaseUrlNormalizer.normalizeRootUrl(rawUrl)
            require(root.isNotBlank()) { "Supabase Project URL boş olamaz." }
            val trimmedName = displayName.trim()
            val trimmedEmail = email.trim()
            val bodyJson = buildJsonObject {
                put("email", trimmedEmail)
                put("password", password)
                put(
                    "data",
                    buildJsonObject {
                        put("display_name", trimmedName)
                    }
                )
            }.toString()

            val request = Request.Builder()
                .url("$root/auth/v1/signup")
                .header("apikey", publishableKey.trim())
                .header("Content-Type", "application/json")
                .post(bodyJson.toRequestBody(jsonMediaType))
                .build()

            httpClient.newCall(request).execute().use { resp ->
                val rawBody = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    error(extractErrorMessage(rawBody, "Kayıt başarısız (HTTP ${resp.code})"))
                }
                SupabaseAuthParser.parseSignUpResponse(rawBody, trimmedEmail)
            }
        }
    }

    suspend fun verifySignUpOtp(
        rawUrl: String,
        publishableKey: String,
        email: String,
        token: String
    ): Result<SupabaseAuthSession> = withContext(Dispatchers.IO) {
        runCatching {
            val root = SupabaseUrlNormalizer.normalizeRootUrl(rawUrl)
            val trimmedEmail = email.trim()
            val cleanToken = token.trim().filter { it.isDigit() }
            require(cleanToken.length == 6) { "6 haneli doğrulama kodunu eksiksiz gir." }

            val bodyJson = buildJsonObject {
                put("email", trimmedEmail)
                put("token", cleanToken)
                put("type", "signup")
            }.toString()

            val request = Request.Builder()
                .url("$root/auth/v1/verify")
                .header("apikey", publishableKey.trim())
                .header("Content-Type", "application/json")
                .post(bodyJson.toRequestBody(jsonMediaType))
                .build()

            httpClient.newCall(request).execute().use { resp ->
                val rawBody = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    error(extractErrorMessage(rawBody, "Doğrulama kodu geçersiz (HTTP ${resp.code})"))
                }
                SupabaseAuthParser.parseSession(rawBody, trimmedEmail).toSyncSession()
            }
        }
    }

    suspend fun resendSignUpOtp(
        rawUrl: String,
        publishableKey: String,
        email: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val root = SupabaseUrlNormalizer.normalizeRootUrl(rawUrl)
            val bodyJson = buildJsonObject {
                put("type", "signup")
                put("email", email.trim())
            }.toString()

            val request = Request.Builder()
                .url("$root/auth/v1/resend")
                .header("apikey", publishableKey.trim())
                .header("Content-Type", "application/json")
                .post(bodyJson.toRequestBody(jsonMediaType))
                .build()

            httpClient.newCall(request).execute().use { resp ->
                val rawBody = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    error(extractErrorMessage(rawBody, "Kod tekrar gönderilemedi (HTTP ${resp.code})"))
                }
            }
        }
    }

    suspend fun requestPasswordRecovery(
        rawUrl: String,
        publishableKey: String,
        email: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val root = SupabaseUrlNormalizer.normalizeRootUrl(rawUrl)
            val trimmedEmail = email.trim()
            require(trimmedEmail.isNotBlank()) { "Geçerli bir e-posta adresi gir." }

            val bodyJson = buildJsonObject {
                put("email", trimmedEmail)
            }.toString()

            val request = Request.Builder()
                .url("$root/auth/v1/recover")
                .header("apikey", publishableKey.trim())
                .header("Content-Type", "application/json")
                .post(bodyJson.toRequestBody(jsonMediaType))
                .build()

            httpClient.newCall(request).execute().use { resp ->
                val rawBody = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    error(extractErrorMessage(rawBody, "Şifre sıfırlama kodu gönderilemedi (HTTP ${resp.code})"))
                }
            }
        }
    }

    suspend fun verifyRecoveryOtp(
        rawUrl: String,
        publishableKey: String,
        email: String,
        token: String
    ): Result<SupabaseAuthSession> = withContext(Dispatchers.IO) {
        runCatching {
            val root = SupabaseUrlNormalizer.normalizeRootUrl(rawUrl)
            val trimmedEmail = email.trim()
            val cleanToken = token.trim().filter { it.isDigit() }
            require(cleanToken.length == 6) { "6 haneli sıfırlama kodunu eksiksiz gir." }

            val bodyJson = buildJsonObject {
                put("email", trimmedEmail)
                put("token", cleanToken)
                put("type", "recovery")
            }.toString()

            val request = Request.Builder()
                .url("$root/auth/v1/verify")
                .header("apikey", publishableKey.trim())
                .header("Content-Type", "application/json")
                .post(bodyJson.toRequestBody(jsonMediaType))
                .build()

            httpClient.newCall(request).execute().use { resp ->
                val rawBody = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    error(extractErrorMessage(rawBody, "Sıfırlama kodu geçersiz (HTTP ${resp.code})"))
                }
                SupabaseAuthParser.parseSession(rawBody, trimmedEmail).toSyncSession()
            }
        }
    }

    suspend fun updateUserPassword(
        rawUrl: String,
        publishableKey: String,
        accessToken: String,
        newPassword: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val root = SupabaseUrlNormalizer.normalizeRootUrl(rawUrl)
            require(newPassword.length >= 6) { "Yeni şifre en az 6 karakter olmalı." }

            val bodyJson = buildJsonObject {
                put("password", newPassword)
            }.toString()

            val request = Request.Builder()
                .url("$root/auth/v1/user")
                .header("apikey", publishableKey.trim())
                .header("Authorization", "Bearer $accessToken")
                .header("Content-Type", "application/json")
                .put(bodyJson.toRequestBody(jsonMediaType))
                .build()

            httpClient.newCall(request).execute().use { resp ->
                val rawBody = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    error(extractErrorMessage(rawBody, "Şifre güncellenemedi (HTTP ${resp.code})"))
                }
            }
        }
    }

    private fun ParsedAuthSession.toSyncSession(): SupabaseAuthSession = SupabaseAuthSession(
        accessToken = accessToken,
        refreshToken = refreshToken,
        expiresAtMillis = expiresAtMillis,
        userId = userId,
        email = email
    )

    private fun parseAuthSession(rawBody: String, fallbackEmail: String): SupabaseAuthSession {
        return SupabaseAuthParser.parseSession(rawBody, fallbackEmail).toSyncSession()
    }

    private fun extractErrorMessage(rawBody: String, fallback: String): String {
        return runCatching {
            val obj = json.parseToJsonElement(rawBody).jsonObject
            obj["error_description"]?.jsonPrimitive?.content
                ?: obj["msg"]?.jsonPrimitive?.content
                ?: obj["message"]?.jsonPrimitive?.content
                ?: fallback
        }.getOrDefault(fallback)
    }
}
