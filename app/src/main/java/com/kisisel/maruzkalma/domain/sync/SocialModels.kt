package com.kisisel.maruzkalma.domain.sync

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Serializable
data class MascotConfig(
    val hat: String? = null,
    val accessory: String? = null,
    val colorVariant: String? = null,
    val rawJson: String = "{}"
)

@Serializable
data class UserProfile(
    val id: String = "",
    val displayName: String = "",
    val friendCode: String = "",
    val dailyPoints: Int = 0,
    val dailyTarget: Int = 150,
    val isOffDay: Boolean = false,
    val statsDate: String = "",
    val updatedAt: String = "",
    val lastActiveAt: String = "",
    val focusEndsAt: String = "",
    val mascotConfig: MascotConfig = MascotConfig()
)

data class EffectiveDailyStats(
    val dailyPoints: Int,
    val dailyTarget: Int,
    val isOffDay: Boolean,
    val isCurrentDay: Boolean
)

object ProfileStatsNormalizer {
    fun effectiveStatsForDate(
        profile: UserProfile?,
        localTodayKey: String
    ): EffectiveDailyStats {
        val target = (profile?.dailyTarget ?: 150).coerceAtLeast(1)
        val today = localTodayKey.trim()
        if (profile != null && today.isNotBlank() && profile.statsDate.trim() == today) {
            return EffectiveDailyStats(
                dailyPoints = profile.dailyPoints.coerceAtLeast(0),
                dailyTarget = target,
                isOffDay = profile.isOffDay,
                isCurrentDay = true
            )
        }
        return EffectiveDailyStats(
            dailyPoints = 0,
            dailyTarget = target,
            isOffDay = false,
            isCurrentDay = false
        )
    }
}

enum class SharedCompletionStatus {
    PENDING,
    DONE,
    SKIPPED
}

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
    val completionDate: String = "",
    val status: String = SharedCompletionMatcher.STATUS_DONE,
    val loggedDateKey: String = ""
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
    val status: String,
    val profile: UserProfile? = null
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
    val myStatus: SharedCompletionStatus,
    val partnerStatus: SharedCompletionStatus,
    val myLoggedDateKey: String = ""
) {
    val myCompleted: Boolean get() = myStatus == SharedCompletionStatus.DONE
    val mySkipped: Boolean get() = myStatus == SharedCompletionStatus.SKIPPED
    val myHandled: Boolean get() = myStatus != SharedCompletionStatus.PENDING
    val partnerCompleted: Boolean get() = partnerStatus == SharedCompletionStatus.DONE
}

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
    const val STATUS_DONE = "done"
    const val STATUS_SKIPPED = "skipped"
    const val DEFAULT_SHARED_ITEM_SCORE = 45

    fun completionDateFor(itemType: String, localTodayKey: String): String {
        return if (itemType == ITEM_TYPE_ROUTINE) localTodayKey else TASK_SENTINEL_DATE
    }

    fun parseStatus(raw: String?): SharedCompletionStatus {
        if (raw == null) return SharedCompletionStatus.PENDING
        return when (raw.trim().lowercase(Locale.US)) {
            STATUS_SKIPPED -> SharedCompletionStatus.SKIPPED
            else -> SharedCompletionStatus.DONE
        }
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
                val myRow = rows.lastOrNull { it.userId == myUserId }
                val partnerRow = rows.lastOrNull { it.userId == partnerId }
                val myStatus = parseStatus(myRow?.status)
                val partnerStatus = parseStatus(partnerRow?.status)
                val profile = state.profilesById[partnerId]
                val partnerName = profile?.displayName?.takeIf { it.isNotBlank() } ?: "Arkadaş"
                ResolvedSharedItem(
                    item = item,
                    partnerId = partnerId,
                    partnerDisplayName = partnerName,
                    partnerInitial = FriendCodeFormatter.extractInitial(partnerName),
                    completionDateKey = dateKey,
                    myStatus = myStatus,
                    partnerStatus = partnerStatus,
                    myLoggedDateKey = myRow?.loggedDateKey.orEmpty()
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

    fun nextStatusForPrimaryToggle(current: SharedCompletionStatus): String? {
        return if (current == SharedCompletionStatus.PENDING) STATUS_DONE else null
    }

    fun nextStatusForExplicitSkip(): String = STATUS_SKIPPED

    fun updateLocalSharedItem(
        items: List<SharedItemRecord>,
        itemId: String,
        title: String,
        itemType: String
    ): List<SharedItemRecord> {
        val cleanedTitle = title.trim()
        if (cleanedTitle.isEmpty()) return items
        return items.map { item ->
            if (item.id == itemId) {
                item.copy(title = cleanedTitle, itemType = itemType)
            } else {
                item
            }
        }
    }

    fun setLocalStatus(
        completions: List<SharedCompletionRecord>,
        itemId: String,
        userId: String,
        completionDate: String,
        status: String?,
        loggedDateKey: String = ""
    ): List<SharedCompletionRecord> {
        val filtered = completions.filterNot {
            it.itemId == itemId && it.userId == userId && it.completionDate == completionDate
        }
        if (status == null) return filtered
        return filtered + SharedCompletionRecord(
            id = "",
            itemId = itemId,
            userId = userId,
            completionDate = completionDate,
            status = status,
            loggedDateKey = loggedDateKey
        )
    }

    fun toggleLocalCompletion(
        completions: List<SharedCompletionRecord>,
        itemId: String,
        userId: String,
        completionDate: String
    ): Pair<List<SharedCompletionRecord>, Boolean> {
        val exists = completions.any {
            it.itemId == itemId && it.userId == userId && it.completionDate == completionDate &&
                parseStatus(it.status) == SharedCompletionStatus.DONE
        }
        return if (exists) {
            setLocalStatus(completions, itemId, userId, completionDate, status = null) to false
        } else {
            setLocalStatus(completions, itemId, userId, completionDate, status = STATUS_DONE) to true
        }
    }

    fun dailyScoreForMyCompletions(
        state: SocialCacheState,
        myUserId: String,
        localTodayKey: String
    ): Int {
        if (myUserId.isBlank() || localTodayKey.isBlank()) return 0
        val completionsByKey = state.sharedCompletions
            .groupBy { "${it.itemId}|${it.completionDate}" }

        return state.sharedItems
            .asSequence()
            .filter { !it.isArchived }
            .sumOf { item ->
                val dateKey = completionDateFor(item.itemType, localTodayKey)
                val myRow = completionsByKey["${item.id}|$dateKey"]
                    ?.lastOrNull { it.userId == myUserId }
                    ?: return@sumOf 0
                if (parseStatus(myRow.status) != SharedCompletionStatus.DONE) return@sumOf 0
                val countsForToday = item.itemType == ITEM_TYPE_ROUTINE ||
                    myRow.loggedDateKey == localTodayKey
                if (countsForToday) DEFAULT_SHARED_ITEM_SCORE else 0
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
            status = record.status,
            profile = profile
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

    private fun JsonObject.str(vararg keys: String): String? {
        for (k in keys) {
            val prim = this[k] as? JsonPrimitive ?: continue
            val value = prim.contentOrNull
            if (value != null) return value
        }
        return null
    }

    private fun JsonObject.intVal(vararg keys: String): Int? {
        for (k in keys) {
            val prim = this[k] as? JsonPrimitive ?: continue
            val value = prim.intOrNull
            if (value != null) return value
        }
        return null
    }

    private fun JsonObject.boolVal(vararg keys: String): Boolean? {
        for (k in keys) {
            val prim = this[k] as? JsonPrimitive ?: continue
            val value = prim.booleanOrNull
            if (value != null) return value
        }
        return null
    }

    fun parseProfileObject(obj: JsonObject): UserProfile? {
        val id = obj.str("id").orEmpty()
        if (id.isBlank()) return null
        val displayName = obj.str("display_name", "displayName").orEmpty()
        val friendCode = obj.str("friend_code", "friendCode").orEmpty()
        val dailyPoints = obj.intVal("daily_points", "dailyPoints") ?: 0
        val dailyTarget = (obj.intVal("daily_target", "dailyTarget") ?: 150).coerceAtLeast(1)
        val isOffDay = obj.boolVal("is_off_day", "isOffDay") ?: false
        val statsDate = obj.str("stats_date", "statsDate").orEmpty()
        val updatedAt = obj.str("updated_at", "updatedAt").orEmpty()
        val lastActiveAt = obj.str("last_active_at", "lastActiveAt").orEmpty()
        val focusEndsAt = obj.str("focus_ends_at", "focusEndsAt").orEmpty()
        val mascotConfig = parseMascotConfig(obj["mascot_config"] ?: obj["mascotConfig"])
        return UserProfile(
            id = id,
            displayName = displayName,
            friendCode = FriendCodeFormatter.formatDisplay(friendCode),
            dailyPoints = dailyPoints.coerceAtLeast(0),
            dailyTarget = dailyTarget,
            isOffDay = isOffDay,
            statsDate = statsDate,
            updatedAt = updatedAt,
            lastActiveAt = lastActiveAt,
            focusEndsAt = focusEndsAt,
            mascotConfig = mascotConfig
        )
    }

    fun parseMascotConfig(element: kotlinx.serialization.json.JsonElement?): MascotConfig {
        if (element == null) return MascotConfig()
        val obj = when (element) {
            is JsonObject -> element
            is JsonPrimitive -> if (element.isString) {
                runCatching { json.parseToJsonElement(element.content) as? JsonObject }.getOrNull()
            } else {
                null
            }
            else -> null
        } ?: return MascotConfig()
        val hat = (obj["hat"] as? JsonPrimitive)?.takeIf { it.isString }?.content
        val accessory = (obj["accessory"] as? JsonPrimitive)?.takeIf { it.isString }?.content
        val colorVariant = ((obj["color_variant"] ?: obj["colorVariant"]) as? JsonPrimitive)
            ?.takeIf { it.isString }
            ?.content
        return MascotConfig(
            hat = hat,
            accessory = accessory,
            colorVariant = colorVariant,
            rawJson = obj.toString()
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
        val dateRegex = Regex("""^\d{4}-\d{2}-\d{2}""")
        val localZone = ZoneId.systemDefault()
        return arr.mapNotNull { el ->
            val obj = el as? JsonObject ?: return@mapNotNull null
            val id = obj.str("id").orEmpty()
            val itemId = obj.str("item_id", "shared_item_id").orEmpty()
            val userId = obj.str("user_id").orEmpty()
            val date = obj.str("completion_date").orEmpty()
            if (itemId.isBlank() || userId.isBlank() || date.isBlank()) return@mapNotNull null
            val statusRaw = obj.str("status")?.takeIf { it.isNotBlank() }
                ?: SharedCompletionMatcher.STATUS_DONE
            val loggedDateKey = if (date != SharedCompletionMatcher.TASK_SENTINEL_DATE) {
                date
            } else {
                val ts = obj.str("updated_at", "completed_at", "created_at")
                if (!ts.isNullOrBlank()) {
                    runCatching {
                        Instant.parse(ts).atZone(localZone).toLocalDate()
                            .format(DateTimeFormatter.ISO_LOCAL_DATE)
                    }.getOrElse {
                        dateRegex.find(ts)?.value.orEmpty()
                    }
                } else {
                    ""
                }
            }
            SharedCompletionRecord(
                id = id,
                itemId = itemId,
                userId = userId,
                completionDate = date,
                status = statusRaw,
                loggedDateKey = loggedDateKey
            )
        }
    }
}
