package com.kisisel.maruzkalma.data.sync

import com.kisisel.maruzkalma.domain.sync.FriendCodeFormatter
import com.kisisel.maruzkalma.domain.sync.FriendshipRecord
import com.kisisel.maruzkalma.domain.sync.SharedCompletionMatcher
import com.kisisel.maruzkalma.domain.sync.SharedCompletionRecord
import com.kisisel.maruzkalma.domain.sync.SharedItemRecord
import com.kisisel.maruzkalma.domain.sync.SocialJsonParser
import com.kisisel.maruzkalma.domain.sync.SupabaseUrlNormalizer
import com.kisisel.maruzkalma.domain.sync.UserProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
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

class SupabaseSocialClient(
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .dispatcher(BackgroundSyncDispatcher.createOkHttpDispatcher())
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    @Volatile
    private var completionItemCol: String = "item_id"

    suspend fun fetchOwnProfile(
        rawUrl: String,
        publishableKey: String,
        accessToken: String,
        userId: String
    ): Result<UserProfile?> = withContext(Dispatchers.IO) {
        runCatching {
            val root = SupabaseUrlNormalizer.normalizeRootUrl(rawUrl)
            val uid = URLEncoder.encode(userId, "UTF-8")
            val body = executeGet("$root/rest/v1/profiles?id=eq.$uid&select=*", publishableKey, accessToken)
            SocialJsonParser.parseProfileList(body).firstOrNull()
        }
    }

    suspend fun updateOwnProfileStats(
        rawUrl: String,
        publishableKey: String,
        accessToken: String,
        userId: String,
        dailyPoints: Int,
        dailyTarget: Int,
        isOffDay: Boolean,
        statsDate: String,
        updatedAtIso: String,
        lastActiveAtIso: String? = null
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val root = SupabaseUrlNormalizer.normalizeRootUrl(rawUrl)
            val uid = URLEncoder.encode(userId, "UTF-8")
            val payloads = buildList {
                if (!lastActiveAtIso.isNullOrBlank()) {
                    add(
                        buildJsonObject {
                            put("daily_points", dailyPoints.coerceAtLeast(0))
                            put("daily_target", dailyTarget.coerceAtLeast(1))
                            put("is_off_day", isOffDay)
                            put("stats_date", statsDate)
                            put("updated_at", updatedAtIso)
                            put("last_active_at", lastActiveAtIso)
                        }.toString()
                    )
                }
                add(
                    buildJsonObject {
                        put("daily_points", dailyPoints.coerceAtLeast(0))
                        put("daily_target", dailyTarget.coerceAtLeast(1))
                        put("is_off_day", isOffDay)
                        put("stats_date", statsDate)
                        put("updated_at", updatedAtIso)
                    }.toString()
                )
            }

            var lastError = "Profil istatistikleri güncellenemedi."
            for (payload in payloads) {
                val request = Request.Builder()
                    .url("$root/rest/v1/profiles?id=eq.$uid")
                    .header("apikey", publishableKey.trim())
                    .header("Authorization", "Bearer $accessToken")
                    .header("Content-Type", "application/json")
                    .header("Prefer", "return=minimal")
                    .patch(payload.toRequestBody(jsonMediaType))
                    .build()

                httpClient.newCall(request).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (resp.isSuccessful) return@runCatching
                    lastError = extractError(body, "Profil istatistikleri güncellenemedi (HTTP ${resp.code})")
                    if (!body.contains("PGRST204") && !body.contains("42703")) {
                        error(lastError)
                    }
                }
            }
            error(lastError)
        }
    }

    suspend fun updateOwnProfilePresence(
        rawUrl: String,
        publishableKey: String,
        accessToken: String,
        userId: String,
        lastActiveAtIso: String?,
        focusEndsAtIso: String?,
        updateFocusEndsAt: Boolean
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val root = SupabaseUrlNormalizer.normalizeRootUrl(rawUrl)
            val uid = URLEncoder.encode(userId, "UTF-8")
            val payload = buildJsonObject {
                if (!lastActiveAtIso.isNullOrBlank()) {
                    put("last_active_at", lastActiveAtIso)
                }
                if (updateFocusEndsAt) {
                    if (focusEndsAtIso.isNullOrBlank()) {
                        put("focus_ends_at", JsonNull)
                    } else {
                        put("focus_ends_at", focusEndsAtIso)
                    }
                }
            }
            if (payload.isEmpty()) return@runCatching

            val request = Request.Builder()
                .url("$root/rest/v1/profiles?id=eq.$uid")
                .header("apikey", publishableKey.trim())
                .header("Authorization", "Bearer $accessToken")
                .header("Content-Type", "application/json")
                .header("Prefer", "return=minimal")
                .patch(payload.toString().toRequestBody(jsonMediaType))
                .build()

            httpClient.newCall(request).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (resp.isSuccessful) return@runCatching
                if (body.contains("PGRST204") || body.contains("42703")) return@runCatching
                error(extractError(body, "Profil durumu güncellenemedi (HTTP ${resp.code})"))
            }
        }
    }

    suspend fun fetchProfilesByIds(
        rawUrl: String,
        publishableKey: String,
        accessToken: String,
        userIds: Collection<String>
    ): Result<List<UserProfile>> = withContext(Dispatchers.IO) {
        runCatching {
            val cleaned = userIds.map { it.trim() }.filter { it.isNotBlank() }.distinct()
            if (cleaned.isEmpty()) return@runCatching emptyList()
            val root = SupabaseUrlNormalizer.normalizeRootUrl(rawUrl)
            val inList = cleaned.joinToString(",") { URLEncoder.encode(it, "UTF-8") }
            val body = executeGet("$root/rest/v1/profiles?id=in.($inList)&select=*", publishableKey, accessToken)
            SocialJsonParser.parseProfileList(body)
        }
    }

    suspend fun lookupProfileByCode(
        rawUrl: String,
        publishableKey: String,
        accessToken: String,
        rawCode: String
    ): Result<UserProfile?> = withContext(Dispatchers.IO) {
        runCatching {
            val root = SupabaseUrlNormalizer.normalizeRootUrl(rawUrl)
            val formatted = FriendCodeFormatter.formatDisplay(rawCode)
            val compact = FriendCodeFormatter.normalizeRaw(rawCode)
            require(compact.length == 6) { "6 haneli geçerli bir Kokina Kodu gir." }

            val paramCandidates = listOf("code", "p_code", "friend_code")
            val codeCandidates = listOf(formatted, compact).distinct()

            var lastError: String? = null
            for (paramName in paramCandidates) {
                var paramMatched = false
                var paramMismatch = false
                for (codeVal in codeCandidates) {
                    if (paramMismatch) break
                    val payload = buildJsonObject { put(paramName, codeVal) }.toString()
                    val request = Request.Builder()
                        .url("$root/rest/v1/rpc/lookup_profile_by_code")
                        .header("apikey", publishableKey.trim())
                        .header("Authorization", "Bearer $accessToken")
                        .header("Content-Type", "application/json")
                        .header("Accept", "application/json")
                        .post(payload.toRequestBody(jsonMediaType))
                        .build()

                    httpClient.newCall(request).execute().use { resp ->
                        val body = resp.body?.string().orEmpty()
                        if (resp.isSuccessful) {
                            paramMatched = true
                            val found = SocialJsonParser.parseProfileList(body).firstOrNull()
                            if (found != null) return@runCatching found
                        } else if (body.contains("PGRST202")) {
                            lastError = extractError(body, "Kod sorgulanamadı (HTTP ${resp.code})")
                            paramMismatch = true
                        } else {
                            error(extractError(body, "Kod sorgulanamadı (HTTP ${resp.code})"))
                        }
                    }
                }
                if (paramMatched) return@runCatching null
            }
            if (lastError != null) error(lastError!!)
            null
        }
    }

    suspend fun fetchFriendships(
        rawUrl: String,
        publishableKey: String,
        accessToken: String
    ): Result<List<FriendshipRecord>> = withContext(Dispatchers.IO) {
        runCatching {
            val root = SupabaseUrlNormalizer.normalizeRootUrl(rawUrl)
            val body = executeGet(
                "$root/rest/v1/friendships?select=*&order=created_at.desc",
                publishableKey,
                accessToken
            )
            SocialJsonParser.parseFriendshipList(body)
        }
    }

    suspend fun sendFriendRequest(
        rawUrl: String,
        publishableKey: String,
        accessToken: String,
        myUserId: String,
        targetUserId: String
    ): Result<FriendshipRecord?> = withContext(Dispatchers.IO) {
        runCatching {
            val root = SupabaseUrlNormalizer.normalizeRootUrl(rawUrl)
            val payload = buildJsonObject {
                put("requester_id", myUserId)
                put("addressee_id", targetUserId)
                put("status", "pending")
            }.toString()

            val request = Request.Builder()
                .url("$root/rest/v1/friendships")
                .header("apikey", publishableKey.trim())
                .header("Authorization", "Bearer $accessToken")
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .header("Prefer", "return=representation")
                .post(payload.toRequestBody(jsonMediaType))
                .build()

            httpClient.newCall(request).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    if (resp.code == 409 || body.contains("23505")) {
                        error("Bu kişiyle zaten bekleyen veya aktif bir arkadaşlık var.")
                    }
                    error(extractError(body, "İstek gönderilemedi (HTTP ${resp.code})"))
                }
                SocialJsonParser.parseFriendshipList(body).firstOrNull()
            }
        }
    }

    suspend fun acceptFriendRequest(
        rawUrl: String,
        publishableKey: String,
        accessToken: String,
        friendshipId: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val root = SupabaseUrlNormalizer.normalizeRootUrl(rawUrl)
            val fid = URLEncoder.encode(friendshipId, "UTF-8")
            val payload = buildJsonObject { put("status", "accepted") }.toString()
            val request = Request.Builder()
                .url("$root/rest/v1/friendships?id=eq.$fid")
                .header("apikey", publishableKey.trim())
                .header("Authorization", "Bearer $accessToken")
                .header("Content-Type", "application/json")
                .header("Prefer", "return=minimal")
                .patch(payload.toRequestBody(jsonMediaType))
                .build()

            httpClient.newCall(request).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    error(extractError(body, "İstek kabul edilemedi (HTTP ${resp.code})"))
                }
            }
        }
    }

    suspend fun deleteFriendship(
        rawUrl: String,
        publishableKey: String,
        accessToken: String,
        friendshipId: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val root = SupabaseUrlNormalizer.normalizeRootUrl(rawUrl)
            val fid = URLEncoder.encode(friendshipId, "UTF-8")
            val request = Request.Builder()
                .url("$root/rest/v1/friendships?id=eq.$fid")
                .header("apikey", publishableKey.trim())
                .header("Authorization", "Bearer $accessToken")
                .delete()
                .build()

            httpClient.newCall(request).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    error(extractError(body, "İşlem tamamlanamadı (HTTP ${resp.code})"))
                }
            }
        }
    }

    suspend fun fetchSharedItems(
        rawUrl: String,
        publishableKey: String,
        accessToken: String
    ): Result<List<SharedItemRecord>> = withContext(Dispatchers.IO) {
        runCatching {
            val root = SupabaseUrlNormalizer.normalizeRootUrl(rawUrl)
            val body = executeGet(
                "$root/rest/v1/shared_items?select=*&order=created_at.desc",
                publishableKey,
                accessToken
            )
            SocialJsonParser.parseSharedItemList(body)
        }
    }

    suspend fun createSharedItem(
        rawUrl: String,
        publishableKey: String,
        accessToken: String,
        ownerId: String,
        partnerId: String,
        friendshipId: String,
        title: String,
        itemType: String
    ): Result<SharedItemRecord> = withContext(Dispatchers.IO) {
        runCatching {
            val root = SupabaseUrlNormalizer.normalizeRootUrl(rawUrl)
            val candidates = buildList {
                add(
                    buildJsonObject {
                        put("owner_id", ownerId)
                        put("partner_id", partnerId)
                        put("title", title.trim())
                        put("item_type", itemType)
                    }
                )
                add(
                    buildJsonObject {
                        put("creator_id", ownerId)
                        put("partner_id", partnerId)
                        put("title", title.trim())
                        put("item_type", itemType)
                    }
                )
                if (friendshipId.isNotBlank()) {
                    add(
                        buildJsonObject {
                            put("friendship_id", friendshipId)
                            put("created_by", ownerId)
                            put("title", title.trim())
                            put("item_type", itemType)
                        }
                    )
                    add(
                        buildJsonObject {
                            put("friendship_id", friendshipId)
                            put("owner_id", ownerId)
                            put("title", title.trim())
                            put("item_type", itemType)
                        }
                    )
                }
            }

            var lastError = "Ortak görev oluşturulamadı."
            for (payload in candidates) {
                val request = Request.Builder()
                    .url("$root/rest/v1/shared_items")
                    .header("apikey", publishableKey.trim())
                    .header("Authorization", "Bearer $accessToken")
                    .header("Content-Type", "application/json")
                    .header("Accept", "application/json")
                    .header("Prefer", "return=representation")
                    .post(payload.toString().toRequestBody(jsonMediaType))
                    .build()

                httpClient.newCall(request).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (resp.isSuccessful) {
                        val created = SocialJsonParser.parseSharedItemList(body).firstOrNull()
                        if (created != null) return@runCatching created
                        return@runCatching SharedItemRecord(
                            id = "",
                            ownerId = ownerId,
                            partnerId = partnerId,
                            friendshipId = friendshipId,
                            title = title.trim(),
                            itemType = itemType
                        )
                    }
                    lastError = extractError(body, "Ortak görev oluşturulamadı (HTTP ${resp.code})")
                    if (!body.contains("PGRST204") && !body.contains("42703")) {
                        error(lastError)
                    }
                }
            }
            error(lastError)
        }
    }

    suspend fun updateSharedItem(
        rawUrl: String,
        publishableKey: String,
        accessToken: String,
        itemId: String,
        title: String,
        itemType: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val root = SupabaseUrlNormalizer.normalizeRootUrl(rawUrl)
            val id = URLEncoder.encode(itemId, "UTF-8")
            val cleanTitle = title.trim()
            val payloads = listOf(
                buildJsonObject {
                    put("title", cleanTitle)
                    put("item_type", itemType)
                }.toString(),
                buildJsonObject {
                    put("title", cleanTitle)
                }.toString()
            )
            var lastError = "Ortak öğe güncellenemedi."
            for (payload in payloads) {
                val request = Request.Builder()
                    .url("$root/rest/v1/shared_items?id=eq.$id")
                    .header("apikey", publishableKey.trim())
                    .header("Authorization", "Bearer $accessToken")
                    .header("Content-Type", "application/json")
                    .header("Prefer", "return=minimal")
                    .patch(payload.toRequestBody(jsonMediaType))
                    .build()

                httpClient.newCall(request).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (resp.isSuccessful) return@runCatching
                    lastError = extractError(body, "Ortak öğe güncellenemedi (HTTP ${resp.code})")
                    if (!body.contains("PGRST204") && !body.contains("42703")) {
                        error(lastError)
                    }
                }
            }
            error(lastError)
        }
    }

    suspend fun deleteSharedItem(
        rawUrl: String,
        publishableKey: String,
        accessToken: String,
        itemId: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val root = SupabaseUrlNormalizer.normalizeRootUrl(rawUrl)
            val id = URLEncoder.encode(itemId, "UTF-8")
            val request = Request.Builder()
                .url("$root/rest/v1/shared_items?id=eq.$id")
                .header("apikey", publishableKey.trim())
                .header("Authorization", "Bearer $accessToken")
                .delete()
                .build()

            httpClient.newCall(request).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    error(extractError(body, "Ortak öğe silinemedi (HTTP ${resp.code})"))
                }
            }
        }
    }

    suspend fun fetchSharedCompletions(
        rawUrl: String,
        publishableKey: String,
        accessToken: String
    ): Result<List<SharedCompletionRecord>> = withContext(Dispatchers.IO) {
        runCatching {
            val root = SupabaseUrlNormalizer.normalizeRootUrl(rawUrl)
            val body = executeGet(
                "$root/rest/v1/shared_completions?select=*",
                publishableKey,
                accessToken
            )
            if (body.contains("\"shared_item_id\"")) {
                completionItemCol = "shared_item_id"
            } else if (body.contains("\"item_id\"")) {
                completionItemCol = "item_id"
            }
            SocialJsonParser.parseSharedCompletionList(body)
        }
    }

    suspend fun upsertSharedCompletion(
        rawUrl: String,
        publishableKey: String,
        accessToken: String,
        itemId: String,
        userId: String,
        completionDate: String,
        status: String = SharedCompletionMatcher.STATUS_DONE
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val root = SupabaseUrlNormalizer.normalizeRootUrl(rawUrl)
            val encItem = URLEncoder.encode(itemId, "UTF-8")
            val encUser = URLEncoder.encode(userId, "UTF-8")
            val encDate = URLEncoder.encode(completionDate, "UTF-8")
            val cols = listOf(completionItemCol, if (completionItemCol == "item_id") "shared_item_id" else "item_id")
            var lastError = "Tamamlama kaydedilemedi."
            for (col in cols) {
                val payload = buildJsonObject {
                    put(col, itemId)
                    put("user_id", userId)
                    put("completion_date", completionDate)
                    put("status", status)
                }.toString()

                val upsertUrl = "$root/rest/v1/shared_completions?on_conflict=$col,user_id,completion_date"
                val request = Request.Builder()
                    .url(upsertUrl)
                    .header("apikey", publishableKey.trim())
                    .header("Authorization", "Bearer $accessToken")
                    .header("Content-Type", "application/json")
                    .header("Prefer", "resolution=merge-duplicates,return=minimal")
                    .post(payload.toRequestBody(jsonMediaType))
                    .build()

                httpClient.newCall(request).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (resp.isSuccessful) {
                        completionItemCol = col
                        return@runCatching
                    }
                    if (resp.code == 409 || body.contains("23505")) {
                        // Satır zaten varsa status'u PATCH ile güncelle
                        val patchPayload = buildJsonObject { put("status", status) }.toString()
                        val patchReq = Request.Builder()
                            .url("$root/rest/v1/shared_completions?$col=eq.$encItem&user_id=eq.$encUser&completion_date=eq.$encDate")
                            .header("apikey", publishableKey.trim())
                            .header("Authorization", "Bearer $accessToken")
                            .header("Content-Type", "application/json")
                            .header("Prefer", "return=minimal")
                            .patch(patchPayload.toRequestBody(jsonMediaType))
                            .build()
                        httpClient.newCall(patchReq).execute().use { patchResp ->
                            if (patchResp.isSuccessful) {
                                completionItemCol = col
                                return@runCatching
                            }
                        }
                    } else if (body.contains("42P10")) {
                        // on_conflict için benzersiz kısıtlama eşleşmezse önce PATCH, yoksa POST dene
                        val patchPayload = buildJsonObject { put("status", status) }.toString()
                        val patchReq = Request.Builder()
                            .url("$root/rest/v1/shared_completions?$col=eq.$encItem&user_id=eq.$encUser&completion_date=eq.$encDate")
                            .header("apikey", publishableKey.trim())
                            .header("Authorization", "Bearer $accessToken")
                            .header("Content-Type", "application/json")
                            .header("Prefer", "return=representation")
                            .patch(patchPayload.toRequestBody(jsonMediaType))
                            .build()
                        val patchedAny = httpClient.newCall(patchReq).execute().use { patchResp ->
                            val patchBody = patchResp.body?.string().orEmpty()
                            patchResp.isSuccessful && patchBody.trim().startsWith("[") && patchBody.trim() != "[]"
                        }
                        if (patchedAny) {
                            completionItemCol = col
                            return@runCatching
                        }
                        val plainPost = Request.Builder()
                            .url("$root/rest/v1/shared_completions")
                            .header("apikey", publishableKey.trim())
                            .header("Authorization", "Bearer $accessToken")
                            .header("Content-Type", "application/json")
                            .header("Prefer", "return=minimal")
                            .post(payload.toRequestBody(jsonMediaType))
                            .build()
                        httpClient.newCall(plainPost).execute().use { postResp ->
                            if (postResp.isSuccessful || postResp.code == 409) {
                                completionItemCol = col
                                return@runCatching
                            }
                        }
                    }
                    lastError = extractError(body, "Tamamlama kaydedilemedi (HTTP ${resp.code})")
                    if (!body.contains("PGRST204") && !body.contains("42703")) {
                        error(lastError)
                    }
                }
            }
            error(lastError)
        }
    }

    suspend fun deleteSharedCompletion(
        rawUrl: String,
        publishableKey: String,
        accessToken: String,
        itemId: String,
        userId: String,
        completionDate: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val root = SupabaseUrlNormalizer.normalizeRootUrl(rawUrl)
            val encItem = URLEncoder.encode(itemId, "UTF-8")
            val encUser = URLEncoder.encode(userId, "UTF-8")
            val encDate = URLEncoder.encode(completionDate, "UTF-8")
            val cols = listOf(completionItemCol, if (completionItemCol == "item_id") "shared_item_id" else "item_id")
            var lastError = "Tamamlama geri alınamadı."
            for (col in cols) {
                val url = "$root/rest/v1/shared_completions?$col=eq.$encItem&user_id=eq.$encUser&completion_date=eq.$encDate"
                val request = Request.Builder()
                    .url(url)
                    .header("apikey", publishableKey.trim())
                    .header("Authorization", "Bearer $accessToken")
                    .delete()
                    .build()

                httpClient.newCall(request).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (resp.isSuccessful) {
                        completionItemCol = col
                        return@runCatching
                    }
                    lastError = extractError(body, "Tamamlama geri alınamadı (HTTP ${resp.code})")
                    if (!body.contains("PGRST204") && !body.contains("42703")) {
                        error(lastError)
                    }
                }
            }
            error(lastError)
        }
    }

    private fun executeGet(url: String, publishableKey: String, accessToken: String): String {
        val request = Request.Builder()
            .url(url)
            .header("apikey", publishableKey.trim())
            .header("Authorization", "Bearer $accessToken")
            .header("Accept", "application/json")
            .get()
            .build()

        httpClient.newCall(request).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                error(extractError(body, "Veri okunamadı (HTTP ${resp.code})"))
            }
            return body
        }
    }

    private fun extractError(rawBody: String, fallback: String): String {
        return runCatching {
            val obj = json.parseToJsonElement(rawBody) as? JsonObject ?: return fallback
            obj["error_description"]?.jsonPrimitive?.content
                ?: obj["msg"]?.jsonPrimitive?.content
                ?: obj["message"]?.jsonPrimitive?.content
                ?: fallback
        }.getOrDefault(fallback)
    }
}
