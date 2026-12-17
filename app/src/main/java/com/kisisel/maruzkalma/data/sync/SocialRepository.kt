package com.kisisel.maruzkalma.data.sync

import com.kisisel.maruzkalma.domain.sync.SharedCompletionMatcher
import com.kisisel.maruzkalma.domain.sync.SocialCacheState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant

class SocialRepository(
    private val cacheStore: SocialCacheStore,
    private val syncManager: KokinaSyncManager,
    private val socialClient: SupabaseSocialClient = SupabaseSocialClient(),
    private val onCacheUpdated: (() -> Unit)? = null
) {
    private val scope = CoroutineScope(SupervisorJob() + BackgroundSyncDispatcher.dispatcher)
    private val refreshMutex = Mutex()
    private var realtimeDebounceJob: Job? = null
    private var profileStatsSyncJob: Job? = null
    private var activitySyncJob: Job? = null
    private var focusSyncJob: Job? = null

    @Volatile
    private var lastSyncedStatsSignature: String? = null

    @Volatile
    private var lastActivityPushedMs: Long = 0L

    @Volatile
    private var lastLocalActivityUpdatedMs: Long = 0L

    private val _socialState = MutableStateFlow(cacheStore.readSync())
    val socialState: StateFlow<SocialCacheState> = _socialState.asStateFlow()

    init {
        syncManager.setSocialTableChangedListener {
            scheduleRealtimeRefresh()
        }
    }

    private fun scheduleRealtimeRefresh() {
        realtimeDebounceJob?.cancel()
        realtimeDebounceJob = scope.launch {
            delay(250L)
            refreshAll()
        }
    }

    suspend fun refreshAll(): Result<SocialCacheState> = refreshMutex.withLock {
        val config = syncManager.getFreshSupabaseConfig()
            ?: return@withLock Result.failure(IllegalStateException("Oturum açık değil."))

        val ownProfile = socialClient.fetchOwnProfile(
            rawUrl = config.projectUrl,
            publishableKey = config.publishableKey,
            accessToken = config.accessToken,
            userId = config.userId
        ).getOrNull() ?: _socialState.value.myProfile

        val friendshipsRes = socialClient.fetchFriendships(
            rawUrl = config.projectUrl,
            publishableKey = config.publishableKey,
            accessToken = config.accessToken
        )
        val itemsRes = socialClient.fetchSharedItems(
            rawUrl = config.projectUrl,
            publishableKey = config.publishableKey,
            accessToken = config.accessToken
        )
        val completionsRes = socialClient.fetchSharedCompletions(
            rawUrl = config.projectUrl,
            publishableKey = config.publishableKey,
            accessToken = config.accessToken
        )

        val friendships = friendshipsRes.getOrElse { _socialState.value.friendships }
        val items = itemsRes.getOrElse { _socialState.value.sharedItems }
        val prevLoggedByKey = _socialState.value.sharedCompletions
            .associateBy { "${it.itemId}|${it.userId}|${it.completionDate}" }
        val completions = completionsRes.getOrElse { _socialState.value.sharedCompletions }.map { row ->
            if (row.loggedDateKey.isBlank()) {
                val prevKey = prevLoggedByKey["${row.itemId}|${row.userId}|${row.completionDate}"]?.loggedDateKey.orEmpty()
                if (prevKey.isNotBlank()) row.copy(loggedDateKey = prevKey) else row
            } else {
                row
            }
        }

        val relatedUserIds = buildSet {
            add(config.userId)
            friendships.forEach {
                if (it.requesterId.isNotBlank()) add(it.requesterId)
                if (it.addresseeId.isNotBlank()) add(it.addresseeId)
            }
            items.forEach {
                if (it.ownerId.isNotBlank()) add(it.ownerId)
                if (it.partnerId.isNotBlank()) add(it.partnerId)
            }
        }

        val fetchedProfiles = socialClient.fetchProfilesByIds(
            rawUrl = config.projectUrl,
            publishableKey = config.publishableKey,
            accessToken = config.accessToken,
            userIds = relatedUserIds
        ).getOrDefault(emptyList())

        val mergedProfiles = _socialState.value.profilesById.toMutableMap()
        if (ownProfile != null && ownProfile.id.isNotBlank()) {
            mergedProfiles[ownProfile.id] = ownProfile
        }
        fetchedProfiles.forEach { p ->
            if (p.id.isNotBlank()) mergedProfiles[p.id] = p
        }

        val updated = SocialCacheState(
            myProfile = ownProfile ?: mergedProfiles[config.userId],
            profilesById = mergedProfiles,
            friendships = friendships,
            sharedItems = items,
            sharedCompletions = completions,
            lastSyncedAtMillis = System.currentTimeMillis()
        )
        commitState(updated)
        Result.success(updated)
    }

    private suspend fun commitState(state: SocialCacheState) {
        _socialState.value = state
        cacheStore.write(state)
        onCacheUpdated?.invoke()
    }

    fun triggerRefreshAsync() {
        scope.launch { refreshAll() }
    }

    suspend fun clearLocalCache() {
        profileStatsSyncJob?.cancel()
        profileStatsSyncJob = null
        activitySyncJob?.cancel()
        activitySyncJob = null
        focusSyncJob?.cancel()
        focusSyncJob = null
        lastSyncedStatsSignature = null
        lastActivityPushedMs = 0L
        lastLocalActivityUpdatedMs = 0L
        commitState(SocialCacheState())
    }

    fun touchLastActiveDebounced(force: Boolean = false) {
        val now = System.currentTimeMillis()
        val nowIso = Instant.ofEpochMilli(now).toString()

        if (force || (now - lastLocalActivityUpdatedMs) >= 15_000L) {
            lastLocalActivityUpdatedMs = now
            val prev = _socialState.value
            val myProfile = prev.myProfile
            if (myProfile != null && myProfile.id.isNotBlank()) {
                val updated = myProfile.copy(lastActiveAt = nowIso)
                val updatedMap = prev.profilesById.toMutableMap().apply {
                    put(myProfile.id, updated)
                }
                _socialState.value = prev.copy(myProfile = updated, profilesById = updatedMap)
            }
        }

        if (!force && (now - lastActivityPushedMs) < 30_000L) return

        activitySyncJob?.cancel()
        activitySyncJob = scope.launch {
            delay(1_500L)
            val config = syncManager.getFreshSupabaseConfig() ?: return@launch
            val pushNow = System.currentTimeMillis()
            if (!force && (pushNow - lastActivityPushedMs) < 30_000L) return@launch
            val pushIso = Instant.ofEpochMilli(pushNow).toString()
            val res = socialClient.updateOwnProfilePresence(
                rawUrl = config.projectUrl,
                publishableKey = config.publishableKey,
                accessToken = config.accessToken,
                userId = config.userId,
                lastActiveAtIso = pushIso,
                focusEndsAtIso = null,
                updateFocusEndsAt = false
            )
            if (res.isSuccess) {
                lastActivityPushedMs = pushNow
                val prev = _socialState.value
                val baseProfile = prev.myProfile ?: prev.profilesById[config.userId]
                if (baseProfile != null) {
                    val updated = baseProfile.copy(lastActiveAt = pushIso)
                    val updatedMap = prev.profilesById.toMutableMap().apply {
                        put(config.userId, updated)
                    }
                    commitState(prev.copy(myProfile = updated, profilesById = updatedMap))
                }
            }
        }
    }

    fun syncFocusEndsAt(focusEndsAtMillis: Long?) {
        val now = System.currentTimeMillis()
        val nowIso = Instant.ofEpochMilli(now).toString()
        val focusIso = focusEndsAtMillis?.let { Instant.ofEpochMilli(it).toString() }

        focusSyncJob?.cancel()
        focusSyncJob = scope.launch {
            val config = syncManager.getFreshSupabaseConfig() ?: return@launch
            val prev = _socialState.value
            val baseProfile = prev.myProfile ?: prev.profilesById[config.userId]
            if (baseProfile != null) {
                val updated = baseProfile.copy(
                    focusEndsAt = focusIso.orEmpty(),
                    lastActiveAt = nowIso
                )
                val updatedMap = prev.profilesById.toMutableMap().apply {
                    put(config.userId, updated)
                }
                commitState(prev.copy(myProfile = updated, profilesById = updatedMap))
            }

            val res = socialClient.updateOwnProfilePresence(
                rawUrl = config.projectUrl,
                publishableKey = config.publishableKey,
                accessToken = config.accessToken,
                userId = config.userId,
                lastActiveAtIso = nowIso,
                focusEndsAtIso = focusIso,
                updateFocusEndsAt = true
            )
            if (res.isSuccess) {
                lastActivityPushedMs = now
            }
        }
    }

    fun scheduleDebouncedProfileStatsSync(
        dailyPoints: Int,
        dailyTarget: Int,
        isOffDay: Boolean,
        statsDate: String
    ) {
        if (statsDate.isBlank()) return
        val normalizedPoints = dailyPoints.coerceAtLeast(0)
        val normalizedTarget = dailyTarget.coerceAtLeast(1)
        val signature = "$normalizedPoints|$normalizedTarget|$isOffDay|$statsDate"
        if (signature == lastSyncedStatsSignature) return

        profileStatsSyncJob?.cancel()
        profileStatsSyncJob = scope.launch {
            delay(1_200L)
            syncProfileStatsNow(normalizedPoints, normalizedTarget, isOffDay, statsDate)
        }
    }

    suspend fun syncProfileStatsNow(
        dailyPoints: Int,
        dailyTarget: Int,
        isOffDay: Boolean,
        statsDate: String
    ) {
        if (statsDate.isBlank()) return
        val normalizedPoints = dailyPoints.coerceAtLeast(0)
        val normalizedTarget = dailyTarget.coerceAtLeast(1)
        val signature = "$normalizedPoints|$normalizedTarget|$isOffDay|$statsDate"
        val config = syncManager.getFreshSupabaseConfig() ?: return
        val updatedAtIso = Instant.now().toString()
        val res = socialClient.updateOwnProfileStats(
            rawUrl = config.projectUrl,
            publishableKey = config.publishableKey,
            accessToken = config.accessToken,
            userId = config.userId,
            dailyPoints = normalizedPoints,
            dailyTarget = normalizedTarget,
            isOffDay = isOffDay,
            statsDate = statsDate,
            updatedAtIso = updatedAtIso,
            lastActiveAtIso = updatedAtIso
        )
        if (res.isSuccess) {
            lastSyncedStatsSignature = signature
            lastActivityPushedMs = System.currentTimeMillis()
            val prev = _socialState.value
            val baseProfile = prev.myProfile ?: prev.profilesById[config.userId]
            if (baseProfile != null) {
                val updatedProfile = baseProfile.copy(
                    dailyPoints = normalizedPoints,
                    dailyTarget = normalizedTarget,
                    isOffDay = isOffDay,
                    statsDate = statsDate,
                    updatedAt = updatedAtIso,
                    lastActiveAt = updatedAtIso
                )
                val updatedMap = prev.profilesById.toMutableMap().apply {
                    put(config.userId, updatedProfile)
                }
                val next = prev.copy(
                    myProfile = updatedProfile,
                    profilesById = updatedMap
                )
                commitState(next)
            }
        }
    }

    suspend fun sendFriendRequestByCode(rawCode: String): Result<String> {
        val config = syncManager.getFreshSupabaseConfig()
            ?: return Result.failure(IllegalStateException("Önce hesabına giriş yap."))

        val lookupRes = socialClient.lookupProfileByCode(
            rawUrl = config.projectUrl,
            publishableKey = config.publishableKey,
            accessToken = config.accessToken,
            rawCode = rawCode
        )
        val target = lookupRes.getOrElse { return Result.failure(it) }
            ?: return Result.failure(IllegalArgumentException("Bu Kokina Koduna ait kullanıcı bulunamadı."))

        if (target.id == config.userId) {
            return Result.failure(IllegalArgumentException("Kendi Kokina Kodunu ekleyemezsin."))
        }

        val sendRes = socialClient.sendFriendRequest(
            rawUrl = config.projectUrl,
            publishableKey = config.publishableKey,
            accessToken = config.accessToken,
            myUserId = config.userId,
            targetUserId = target.id
        )
        return sendRes.fold(
            onSuccess = {
                refreshAll()
                val label = target.displayName.ifBlank { target.friendCode }
                Result.success("$label kişisine arkadaşlık isteği gönderildi.")
            },
            onFailure = { Result.failure(it) }
        )
    }

    suspend fun acceptFriendRequest(friendshipId: String): Result<Unit> {
        val config = syncManager.getFreshSupabaseConfig()
            ?: return Result.failure(IllegalStateException("Oturum açık değil."))
        return socialClient.acceptFriendRequest(
            rawUrl = config.projectUrl,
            publishableKey = config.publishableKey,
            accessToken = config.accessToken,
            friendshipId = friendshipId
        ).onSuccess { refreshAll() }
    }

    suspend fun removeOrRejectFriendship(friendshipId: String): Result<Unit> {
        val config = syncManager.getFreshSupabaseConfig()
            ?: return Result.failure(IllegalStateException("Oturum açık değil."))
        return socialClient.deleteFriendship(
            rawUrl = config.projectUrl,
            publishableKey = config.publishableKey,
            accessToken = config.accessToken,
            friendshipId = friendshipId
        ).onSuccess { refreshAll() }
    }

    suspend fun createSharedItem(
        title: String,
        itemType: String,
        partnerId: String,
        friendshipId: String
    ): Result<Unit> {
        val config = syncManager.getFreshSupabaseConfig()
            ?: return Result.failure(IllegalStateException("Ortak öğe eklemek için giriş yap."))
        return socialClient.createSharedItem(
            rawUrl = config.projectUrl,
            publishableKey = config.publishableKey,
            accessToken = config.accessToken,
            ownerId = config.userId,
            partnerId = partnerId,
            friendshipId = friendshipId,
            title = title,
            itemType = itemType
        ).map {
            refreshAll()
        }
    }

    suspend fun updateSharedItem(
        itemId: String,
        title: String,
        itemType: String
    ): Result<Unit> {
        val cleaned = title.trim()
        if (cleaned.isEmpty()) {
            return Result.failure(IllegalArgumentException("Başlık boş olamaz."))
        }
        val config = syncManager.getFreshSupabaseConfig()
            ?: return Result.failure(IllegalStateException("Ortak öğeyi düzenlemek için giriş yap."))
        val previous = _socialState.value
        val optimistic = previous.copy(
            sharedItems = SharedCompletionMatcher.updateLocalSharedItem(
                items = previous.sharedItems,
                itemId = itemId,
                title = cleaned,
                itemType = itemType
            )
        )
        commitState(optimistic)

        return socialClient.updateSharedItem(
            rawUrl = config.projectUrl,
            publishableKey = config.publishableKey,
            accessToken = config.accessToken,
            itemId = itemId,
            title = cleaned,
            itemType = itemType
        ).onFailure {
            commitState(previous)
        }.onSuccess {
            refreshAll()
        }
    }

    suspend fun deleteSharedItem(itemId: String): Result<Unit> {
        val config = syncManager.getFreshSupabaseConfig()
            ?: return Result.failure(IllegalStateException("Oturum açık değil."))
        val previous = _socialState.value
        val optimistic = previous.copy(
            sharedItems = previous.sharedItems.filterNot { it.id == itemId },
            sharedCompletions = previous.sharedCompletions.filterNot { it.itemId == itemId }
        )
        commitState(optimistic)

        return socialClient.deleteSharedItem(
            rawUrl = config.projectUrl,
            publishableKey = config.publishableKey,
            accessToken = config.accessToken,
            itemId = itemId
        ).onFailure {
            commitState(previous)
        }.onSuccess {
            refreshAll()
        }
    }

    suspend fun setOwnCompletionStatus(
        itemId: String,
        itemType: String,
        localTodayKey: String,
        status: String?
    ): Result<Unit> {
        val config = syncManager.getFreshSupabaseConfig()
            ?: return Result.failure(IllegalStateException("Oturum açık değil."))
        val dateKey = SharedCompletionMatcher.completionDateFor(itemType, localTodayKey)

        val previous = _socialState.value
        val updatedCompletions = SharedCompletionMatcher.setLocalStatus(
            completions = previous.sharedCompletions,
            itemId = itemId,
            userId = config.userId,
            completionDate = dateKey,
            status = status,
            loggedDateKey = localTodayKey
        )
        val optimistic = previous.copy(sharedCompletions = updatedCompletions)
        commitState(optimistic)

        val remoteRes = if (status != null) {
            socialClient.upsertSharedCompletion(
                rawUrl = config.projectUrl,
                publishableKey = config.publishableKey,
                accessToken = config.accessToken,
                itemId = itemId,
                userId = config.userId,
                completionDate = dateKey,
                status = status
            )
        } else {
            socialClient.deleteSharedCompletion(
                rawUrl = config.projectUrl,
                publishableKey = config.publishableKey,
                accessToken = config.accessToken,
                itemId = itemId,
                userId = config.userId,
                completionDate = dateKey
            )
        }

        return remoteRes.fold(
            onSuccess = { Result.success(Unit) },
            onFailure = { err ->
                commitState(previous)
                Result.failure(err)
            }
        )
    }

    suspend fun toggleOwnCompletion(
        itemId: String,
        itemType: String,
        localTodayKey: String
    ): Result<Boolean> {
        val config = syncManager.getFreshSupabaseConfig()
            ?: return Result.failure(IllegalStateException("Oturum açık değil."))
        val dateKey = SharedCompletionMatcher.completionDateFor(itemType, localTodayKey)
        val alreadyDone = _socialState.value.sharedCompletions.any {
            it.itemId == itemId &&
                it.userId == config.userId &&
                it.completionDate == dateKey &&
                SharedCompletionMatcher.parseStatus(it.status) ==
                com.kisisel.maruzkalma.domain.sync.SharedCompletionStatus.DONE
        }
        val targetStatus = if (alreadyDone) null else SharedCompletionMatcher.STATUS_DONE
        return setOwnCompletionStatus(itemId, itemType, localTodayKey, targetStatus)
            .map { !alreadyDone }
    }
}
