package com.kisisel.maruzkalma.domain.sync

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.util.Locale

@Serializable
data class UserProfile(
    val id: String = "",
    val displayName: String = "",
    val friendCode: String = ""
)

@Serializable
data class FriendshipRecord(
    val id: String = "",
    val requesterId: String = "",
    val addresseeId: String = "",
    val status: String = "pending",
    val createdAt: String = ""
)

@Serializable
data class SharedItemRecord(
    val id: String = "",
    val ownerId: String = "",
    val partnerId: String = "",
    val friendshipId: String = "",
    val title: String = "",
    val itemType: String = SharedCompletionMatcher.ITEM_TYPE_TASK,
    val isArchived: Boolean = false,
    val createdAt: String = ""
)

@Serializable
data class SharedCompletionRecord(
    val id: String = "",
    val itemId: String = "",
    val userId: String = "",
    val completionDate: String = ""
)

@Serializable
data class SocialCacheState(
    val myProfile: UserProfile? = null,
    val profilesById: Map<String, UserProfile> = emptyMap(),
    val friendships: List<FriendshipRecord> = emptyList(),
    val sharedItems: List<SharedItemRecord> = emptyList(),
    val sharedCompletions: List<SharedCompletionRecord> = emptyList(),
    val lastSyncedAtMillis: Long = 0L
)

data class ResolvedFriend(
    val friendshipId: String,
    val partnerId: String,
    val displayName: String,
    val friendCode: String,
    val isIncoming: Boolean,
    val status: String
) {
    val initial: String
        get() = FriendCodeFormatter.extractInitial(displayName)
}

data class ResolvedSharedItem(
    val item: SharedItemRecord,
    val partnerId: String,
    val partnerDisplayName: String,
    val partnerInitial: String,
    val completionDateKey: String,
    val myCompleted: Boolean,
    val partnerCompleted: Boolean
)

data class ParsedAuthSession(
    val accessToken: String,
    val refreshToken: String,
    val expiresAtMillis: Long,
    val userId: String,
    val email: String,
    val displayName: String = ""
)

sealed class AuthSignUpResult {
    data class Authenticated(val session: ParsedAuthSession) : AuthSignUpResult()
    data class PendingOtpVerification(val email: String) : AuthSignUpResult()
}

object FriendCodeFormatter {
    private val trLocale = Locale("tr", "TR")

    fun normalizeRaw(input: String): String {
        val cleaned = input.trim().uppercase(Locale.US).filter { it.isLetterOrDigit() }
        return cleaned.take(6)
    }

    fun formatDisplay(raw: String): String {
        val norm = normalizeRaw(raw)
        if (norm.length <= 3) return norm
        return "${norm.substring(0, 3)}-${norm.substring(3)}"
    }

    fun isValid(input: String): Boolean = normalizeRaw(input).length == 6

    fun extractInitial(name: String): String {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return "?"
        return trimmed.substring(0, 1).uppercase(trLocale)
    }
}

object SupabaseAuthParser {
    private val json = Json { ignoreUnknownKeys = true }

    fun parseSession(
        rawBody: String,
        fallbackEmail: String,
        nowMillis: Long = System.currentTimeMillis()
    ): ParsedAuthSession {
        val root = json.parseToJsonElement(rawBody).jsonObject
        return extractSessionOrNull(root, fallbackEmail, nowMillis)
            ?: error("Geçersiz Supabase oturum yanıtı.")
    }

    fun parseSignUpResponse(
        rawBody: String,
        fallbackEmail: String,
        nowMillis: Long = System.currentTimeMillis()
    ): AuthSignUpResult {
        val root = json.parseToJsonElement(rawBody).jsonObject
        val session = extractSessionOrNull(root, fallbackEmail, nowMillis)
        if (session != null) {
            return AuthSignUpResult.Authenticated(session)
        }

        val userObj = (root["user"] as? JsonObject) ?: root
        val identities = userObj["identities"] as? JsonArray
        if (identities != null && identities.isEmpty()) {
            error("Bu e-posta adresi zaten kayıtlı. Giriş Yap sekmesini kullanabilirsin.")
        }

        val email = userObj["email"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
            ?: fallbackEmail.trim()
        require(email.isNotBlank()) { "Geçersiz kayıt yanıtı." }
        return AuthSignUpResult.PendingOtpVerification(email = email)
    }

    private fun extractSessionOrNull(
        root: JsonObject,
        fallbackEmail: String,
        nowMillis: Long
    ): ParsedAuthSession? {
        val sessionObj = (root["session"] as? JsonObject) ?: root
        val accessToken = sessionObj["access_token"]?.jsonPrimitive?.content.orEmpty()
        if (accessToken.isBlank()) return null

        val refreshToken = sessionObj["refresh_token"]?.jsonPrimitive?.content.orEmpty()
        val expiresInSec = sessionObj["expires_in"]?.jsonPrimitive?.longOrNull ?: 3600L
        val userObj = (sessionObj["user"] as? JsonObject) ?: (root["user"] as? JsonObject)
        val userId = userObj?.get("id")?.jsonPrimitive?.content.orEmpty()
        if (userId.isBlank()) return null

        val email = userObj?.get("email")?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
            ?: fallbackEmail.trim()
        val metadata = userObj?.get("user_metadata") as? JsonObject
        val displayName = metadata?.get("display_name")?.jsonPrimitive?.content.orEmpty()

        return ParsedAuthSession(
            accessToken = accessToken,
            refreshToken = refreshToken,
            expiresAtMillis = nowMillis + (expiresInSec * 1000L),
            userId = userId,
            email = email,
            displayName = displayName
        )
    }
}

object SharedCompletionMatcher {
    const val TASK_SENTINEL_DATE = "1970-01-01"
    const val ITEM_TYPE_TASK = "task"
    const val ITEM_TYPE_ROUTINE = "routine"

    fun completionDateFor(itemType: String, localTodayKey: String): String {
        return if (itemType == ITEM_TYPE_ROUTINE) localTodayKey else TASK_SENTINEL_DATE
    }

    fun resolveAcceptedFriends(state: SocialCacheState, myUserId: String): List<ResolvedFriend> {
        if (myUserId.isBlank()) return emptyList()
        return state.friendships
            .filter { it.status == "accepted" }
            .mapNotNull { toResolvedFriend(it, state.profilesById, myUserId) }
            .distinctBy { it.partnerId }
            .sortedBy { it.displayName.lowercase(Locale("tr", "TR")) }
    }

    fun resolveIncomingRequests(state: SocialCacheState, myUserId: String): List<ResolvedFriend> {
        if (myUserId.isBlank()) return emptyList()
        return state.friendships
            .filter { it.status == "pending" && it.addresseeId == myUserId }
            .mapNotNull { toResolvedFriend(it, state.profilesById, myUserId) }
    }

    fun resolveOutgoingRequests(state: SocialCacheState, myUserId: String): List<ResolvedFriend> {
        if (myUserId.isBlank()) return emptyList()
        return state.friendships
            .filter { it.status == "pending" && it.requesterId == myUserId }
            .mapNotNull { toResolvedFriend(it, state.profilesById, myUserId) }
    }

    fun resolveItems(
        state: SocialCacheState,
        myUserId: String,
        itemType: String,
        localTodayKey: String
    ): List<ResolvedSharedItem> {
        if (myUserId.isBlank()) return emptyList()
        val completionsByKey = state.sharedCompletions
            .groupBy { "${it.itemId}|${it.completionDate}" }

        return state.sharedItems
            .asSequence()
            .filter { !it.isArchived && it.itemType == itemType }
            .mapNotNull { item ->
                val partnerId = partnerIdFor(item, state.friendships, myUserId)
                if (partnerId.isBlank()) return@mapNotNull null
                val dateKey = completionDateFor(item.itemType, localTodayKey)
                val rows = completionsByKey["${item.id}|$dateKey"].orEmpty()
                val myCompleted = rows.any { it.userId == myUserId }
                val partnerCompleted = rows.any { it.userId == partnerId }
                val profile = state.profilesById[partnerId]
                val partnerName = profile?.displayName?.takeIf { it.isNotBlank() } ?: "Arkadaş"
                ResolvedSharedItem(
                    item = item,
                    partnerId = partnerId,
                    partnerDisplayName = partnerName,
                    partnerInitial = FriendCodeFormatter.extractInitial(partnerName),
                    completionDateKey = dateKey,
                    myCompleted = myCompleted,
                    partnerCompleted = partnerCompleted
                )
            }
            .toList()
    }

    fun partnerIdFor(
        item: SharedItemRecord,
        friendships: List<FriendshipRecord>,
        myUserId: String
    ): String {
        if (item.ownerId == myUserId && item.partnerId.isNotBlank() && item.partnerId != myUserId) {
            return item.partnerId
        }
        if (item.partnerId == myUserId && item.ownerId.isNotBlank() && item.ownerId != myUserId) {
            return item.ownerId
        }
        if (item.friendshipId.isNotBlank()) {
            val f = friendships.firstOrNull { it.id == item.friendshipId }
            if (f != null) {
                return if (f.requesterId == myUserId) f.addresseeId else f.requesterId
            }
        }
        return if (item.ownerId != myUserId) item.ownerId else item.partnerId
    }

    fun toggleLocalCompletion(
        completions: List<SharedCompletionRecord>,
        itemId: String,
        userId: String,
        completionDate: String
    ): Pair<List<SharedCompletionRecord>, Boolean> {
        val exists = completions.any {
            it.itemId == itemId && it.userId == userId && it.completionDate == completionDate
        }
        return if (exists) {
            val updated = completions.filterNot {
                it.itemId == itemId && it.userId == userId && it.completionDate == completionDate
            }
            updated to false
        } else {
            val updated = completions + SharedCompletionRecord(
                id = "",
                itemId = itemId,
                userId = userId,
                completionDate = completionDate
            )
            updated to true
        }
    }

    private fun toResolvedFriend(
        record: FriendshipRecord,
        profilesById: Map<String, UserProfile>,
        myUserId: String
    ): ResolvedFriend? {
        val isIncoming = record.addresseeId == myUserId
        val partnerId = if (record.requesterId == myUserId) record.addresseeId else record.requesterId
        if (partnerId.isBlank() || partnerId == myUserId) return null
        val profile = profilesById[partnerId]
        val displayName = profile?.displayName?.takeIf { it.isNotBlank() } ?: "Kokina Kullanıcısı"
        val code = profile?.friendCode?.let { FriendCodeFormatter.formatDisplay(it) }.orEmpty()
        return ResolvedFriend(
            friendshipId = record.id,
            partnerId = partnerId,
            displayName = displayName,
            friendCode = code,
            isIncoming = isIncoming,
            status = record.status
        )
    }
}

object SocialJsonParser {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun encodeCache(state: SocialCacheState): String = json.encodeToString(state)

    fun decodeCache(raw: String?): SocialCacheState {
        if (raw.isNullOrBlank()) return SocialCacheState()
        return runCatching { json.decodeFromString<SocialCacheState>(raw) }
            .getOrDefault(SocialCacheState())
    }

    fun parseProfileObject(obj: JsonObject): UserProfile? {
        val id = obj["id"]?.jsonPrimitive?.content.orEmpty()
        if (id.isBlank()) return null
        val displayName = obj["display_name"]?.jsonPrimitive?.content
            ?: obj["displayName"]?.jsonPrimitive?.content
            ?: ""
        val friendCode = obj["friend_code"]?.jsonPrimitive?.content
            ?: obj["friendCode"]?.jsonPrimitive?.content
            ?: ""
        return UserProfile(
            id = id,
            displayName = displayName,
            friendCode = FriendCodeFormatter.formatDisplay(friendCode)
        )
    }

    fun parseProfileList(raw: String): List<UserProfile> {
        if (raw.isBlank()) return emptyList()
        val element = runCatching { json.parseToJsonElement(raw) }.getOrNull() ?: return emptyList()
        return when (element) {
            is JsonArray -> element.mapNotNull { (it as? JsonObject)?.let(::parseProfileObject) }
            is JsonObject -> listOfNotNull(parseProfileObject(element))
            else -> emptyList()
        }
    }

    fun parseFriendshipList(raw: String): List<FriendshipRecord> {
        if (raw.isBlank()) return emptyList()
        val arr = runCatching { json.parseToJsonElement(raw).jsonArray }.getOrNull() ?: return emptyList()
        return arr.mapNotNull { el ->
            val obj = el as? JsonObject ?: return@mapNotNull null
            val id = obj["id"]?.jsonPrimitive?.content.orEmpty()
            val req = obj["requester_id"]?.jsonPrimitive?.content
                ?: obj["user_id"]?.jsonPrimitive?.content
                ?: obj["sender_id"]?.jsonPrimitive?.content
                ?: ""
            val addr = obj["addressee_id"]?.jsonPrimitive?.content
                ?: obj["friend_id"]?.jsonPrimitive?.content
                ?: obj["receiver_id"]?.jsonPrimitive?.content
                ?: ""
            val status = obj["status"]?.jsonPrimitive?.content ?: "pending"
            val createdAt = obj["created_at"]?.jsonPrimitive?.content.orEmpty()
            if (id.isBlank() || req.isBlank() || addr.isBlank()) return@mapNotNull null
            FriendshipRecord(
                id = id,
                requesterId = req,
                addresseeId = addr,
                status = status,
                createdAt = createdAt
            )
        }
    }

    fun parseSharedItemList(raw: String): List<SharedItemRecord> {
        if (raw.isBlank()) return emptyList()
        val arr = runCatching { json.parseToJsonElement(raw).jsonArray }.getOrNull() ?: return emptyList()
        return arr.mapNotNull { el ->
            val obj = el as? JsonObject ?: return@mapNotNull null
            val id = obj["id"]?.jsonPrimitive?.content.orEmpty()
            val title = obj["title"]?.jsonPrimitive?.content.orEmpty()
            if (id.isBlank() || title.isBlank()) return@mapNotNull null
            val ownerId = obj["owner_id"]?.jsonPrimitive?.content
                ?: obj["creator_id"]?.jsonPrimitive?.content
                ?: obj["created_by"]?.jsonPrimitive?.content
                ?: ""
            val partnerId = obj["partner_id"]?.jsonPrimitive?.content
                ?: obj["assignee_id"]?.jsonPrimitive?.content
                ?: ""
            val friendshipId = obj["friendship_id"]?.jsonPrimitive?.content.orEmpty()
            val itemType = obj["item_type"]?.jsonPrimitive?.content
                ?: SharedCompletionMatcher.ITEM_TYPE_TASK
            val isArchived = obj["is_archived"]?.jsonPrimitive?.booleanOrNull ?: false
            val createdAt = obj["created_at"]?.jsonPrimitive?.content.orEmpty()
            SharedItemRecord(
                id = id,
                ownerId = ownerId,
                partnerId = partnerId,
                friendshipId = friendshipId,
                title = title,
                itemType = itemType,
                isArchived = isArchived,
                createdAt = createdAt
            )
        }
    }

    fun parseSharedCompletionList(raw: String): List<SharedCompletionRecord> {
        if (raw.isBlank()) return emptyList()
        val arr = runCatching { json.parseToJsonElement(raw).jsonArray }.getOrNull() ?: return emptyList()
        return arr.mapNotNull { el ->
            val obj = el as? JsonObject ?: return@mapNotNull null
            val id = obj["id"]?.jsonPrimitive?.content.orEmpty()
            val itemId = obj["item_id"]?.jsonPrimitive?.content
                ?: obj["shared_item_id"]?.jsonPrimitive?.content
                ?: ""
            val userId = obj["user_id"]?.jsonPrimitive?.content.orEmpty()
            val date = obj["completion_date"]?.jsonPrimitive?.content.orEmpty()
            if (itemId.isBlank() || userId.isBlank() || date.isBlank()) return@mapNotNull null
            SharedCompletionRecord(
                id = id,
                itemId = itemId,
                userId = userId,
                completionDate = date
            )
        }
    }
}
