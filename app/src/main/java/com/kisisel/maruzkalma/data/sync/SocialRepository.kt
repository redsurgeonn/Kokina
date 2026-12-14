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

    @Volatile
    private var lastSyncedStatsSignature: String? = null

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
        lastSyncedStatsSignature = null
        commitState(SocialCacheState())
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
            updatedAtIso = updatedAtIso
        )
        if (res.isSuccess) {
            lastSyncedStatsSignature = signature
            val prev = _socialState.value
            val baseProfile = prev.myProfile ?: prev.profilesById[config.userId]
            if (baseProfile != null) {
                val updatedProfile = baseProfile.copy(
                    dailyPoints = normalizedPoints,
                    dailyTarget = normalizedTarget,
                    isOffDay = isOffDay,
                    statsDate = statsDate,
                    updatedAt = updatedAtIso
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
