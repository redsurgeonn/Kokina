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

class SocialRepository(
    private val cacheStore: SocialCacheStore,
    private val syncManager: KokinaSyncManager,
    private val socialClient: SupabaseSocialClient = SupabaseSocialClient()
) {
    private val scope = CoroutineScope(SupervisorJob() + BackgroundSyncDispatcher.dispatcher)
    private val refreshMutex = Mutex()
    private var realtimeDebounceJob: Job? = null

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
        val completions = completionsRes.getOrElse { _socialState.value.sharedCompletions }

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
        _socialState.value = updated
        cacheStore.write(updated)
        Result.success(updated)
    }

    fun triggerRefreshAsync() {
        scope.launch { refreshAll() }
    }

    suspend fun clearLocalCache() {
        _socialState.value = SocialCacheState()
        cacheStore.clear()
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
        _socialState.value = optimistic
        cacheStore.write(optimistic)

        return socialClient.deleteSharedItem(
            rawUrl = config.projectUrl,
            publishableKey = config.publishableKey,
            accessToken = config.accessToken,
            itemId = itemId
        ).onFailure {
            _socialState.value = previous
            cacheStore.write(previous)
        }.onSuccess {
            refreshAll()
        }
    }

    suspend fun toggleOwnCompletion(
        itemId: String,
        itemType: String,
        localTodayKey: String
    ): Result<Boolean> {
        val config = syncManager.getFreshSupabaseConfig()
            ?: return Result.failure(IllegalStateException("Oturum açık değil."))
        val dateKey = SharedCompletionMatcher.completionDateFor(itemType, localTodayKey)

        val previous = _socialState.value
        val (updatedCompletions, isNowCompleted) = SharedCompletionMatcher.toggleLocalCompletion(
            completions = previous.sharedCompletions,
            itemId = itemId,
            userId = config.userId,
            completionDate = dateKey
        )
        val optimistic = previous.copy(sharedCompletions = updatedCompletions)
        _socialState.value = optimistic
        cacheStore.write(optimistic)

        val remoteRes = if (isNowCompleted) {
            socialClient.insertSharedCompletion(
                rawUrl = config.projectUrl,
                publishableKey = config.publishableKey,
                accessToken = config.accessToken,
                itemId = itemId,
                userId = config.userId,
                completionDate = dateKey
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
            onSuccess = { Result.success(isNowCompleted) },
            onFailure = { err ->
                _socialState.value = previous
                cacheStore.write(previous)
                Result.failure(err)
            }
        )
    }
}
