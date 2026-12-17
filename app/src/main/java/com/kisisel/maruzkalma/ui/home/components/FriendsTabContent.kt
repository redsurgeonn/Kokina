package com.kisisel.maruzkalma.ui.home.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.kisisel.maruzkalma.domain.mascot.KokinaMoodResolver
import com.kisisel.maruzkalma.domain.sync.FriendCodeFormatter
import com.kisisel.maruzkalma.domain.sync.ProfileStatsNormalizer
import com.kisisel.maruzkalma.domain.sync.ResolvedFriend
import com.kisisel.maruzkalma.domain.sync.UserProfile
import com.kisisel.maruzkalma.ui.components.KokinaIcons
import com.kisisel.maruzkalma.ui.components.KokinaMascot
import com.kisisel.maruzkalma.ui.components.KokinaMood
import com.kisisel.maruzkalma.ui.components.TactileButton
import com.kisisel.maruzkalma.ui.components.TactileButtonVariant
import com.kisisel.maruzkalma.ui.components.TactileCard
import com.kisisel.maruzkalma.ui.theme.LocalSemanticColors
import com.kisisel.maruzkalma.ui.theme.LocalTactileColors
import kotlin.math.roundToInt

@Composable
fun FriendsTabContent(
    isSignedIn: Boolean,
    myProfile: UserProfile?,
    acceptedFriends: List<ResolvedFriend>,
    incomingRequests: List<ResolvedFriend>,
    outgoingRequests: List<ResolvedFriend>,
    currentDateKey: String,
    currentHour: Int,
    nowMillis: Long = System.currentTimeMillis(),
    isBusy: Boolean,
    onSendFriendRequest: (String) -> Unit,
    onAcceptRequest: (String) -> Unit,
    onRemoveOrReject: (String, Boolean) -> Unit,
    onCopyCodeMessage: (String) -> Unit,
    onNavigateToSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tactile = LocalTactileColors.current
    val semantic = LocalSemanticColors.current
    val context = LocalContext.current

    var friendCodeInput by remember { mutableStateOf("") }
    var pendingRemoveFriend by remember { mutableStateOf<ResolvedFriend?>(null) }

    if (!isSignedIn) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            contentAlignment = Alignment.TopCenter
        ) {
            TactileCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    KokinaMascot(
                        mood = KokinaMood.CALM,
                        modifier = Modifier.size(64.dp)
                    )
                    Text(
                        text = "Arkadaşlarınla günlük enerjini ve ortak adımlarını paylaşmak için hesabına giriş yap.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = tactile.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                    TactileButton(
                        onClick = onNavigateToSettings,
                        variant = TactileButtonVariant.ACCENT,
                        accentFillOverride = semantic.friendsFill,
                        accentEdgeOverride = semantic.friendsEdge,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Hesaba Giriş Yap",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = semantic.onFriends
                        )
                    }
                }
            }
        }
        return
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "friend_code_card") {
            val formattedMyCode = myProfile?.friendCode
                ?.takeIf { it.isNotBlank() }
                ?.let { FriendCodeFormatter.formatDisplay(it) }

            TactileCard(modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (formattedMyCode != null) {
                        val codeShape = RoundedCornerShape(12.dp)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(codeShape)
                                .background(tactile.surfaceVariant)
                                .border(1.5.dp, tactile.cardBorder, codeShape)
                                .clickable {
                                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                    clipboard?.setPrimaryClip(ClipData.newPlainText("Kokina Kodu", formattedMyCode))
                                    onCopyCodeMessage("Kokina Kodu kopyalandı: $formattedMyCode")
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(
                                    text = "Kokina Kodun",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = tactile.onSurfaceVariant
                                )
                                Text(
                                    text = formattedMyCode,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = tactile.onSurface
                                )
                            }
                            Icon(
                                imageVector = Icons.Outlined.ContentCopy,
                                contentDescription = "Kokina Kodunu Kopyala",
                                tint = semantic.friendsFill,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = friendCodeInput,
                            onValueChange = { raw ->
                                friendCodeInput = FriendCodeFormatter.formatDisplay(raw)
                            },
                            label = { Text("Arkadaş Kodu Gir") },
                            placeholder = { Text("XXX-XXX") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        TactileButton(
                            onClick = {
                                val submitted = friendCodeInput
                                friendCodeInput = ""
                                onSendFriendRequest(submitted)
                            },
                            enabled = !isBusy && FriendCodeFormatter.isValid(friendCodeInput),
                            variant = TactileButtonVariant.ACCENT,
                            accentFillOverride = semantic.friendsFill,
                            accentEdgeOverride = semantic.friendsEdge,
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 14.dp)
                        ) {
                            Text(
                                text = "Ekle",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = semantic.onFriends
                            )
                        }
                    }
                }
            }
        }

        if (incomingRequests.isNotEmpty() || outgoingRequests.isNotEmpty()) {
            item(key = "pending_requests_card") {
                TactileCard(modifier = Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (incomingRequests.isNotEmpty()) {
                            Text(
                                text = "Gelen İstekler",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = tactile.onSurface
                            )
                            incomingRequests.forEach { req ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(tactile.surfaceVariant)
                                        .border(1.dp, tactile.cardBorder, RoundedCornerShape(10.dp))
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = req.displayName,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = tactile.onSurface
                                        )
                                        if (req.friendCode.isNotBlank()) {
                                            Text(
                                                text = req.friendCode,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = tactile.onSurfaceVariant
                                            )
                                        }
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Box(
                                            modifier = Modifier
                                                .size(34.dp)
                                                .clip(RoundedCornerShape(9.dp))
                                                .background(semantic.routinesFill)
                                                .border(1.5.dp, semantic.routinesEdge, RoundedCornerShape(9.dp))
                                                .clickable(enabled = !isBusy) {
                                                    onAcceptRequest(req.friendshipId)
                                                },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = KokinaIcons.Check,
                                                contentDescription = "Kabul Et",
                                                tint = semantic.onRoutines,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                        Box(
                                            modifier = Modifier
                                                .size(34.dp)
                                                .clip(RoundedCornerShape(9.dp))
                                                .background(tactile.cardBackground)
                                                .border(1.5.dp, tactile.cardBorder, RoundedCornerShape(9.dp))
                                                .clickable(enabled = !isBusy) {
                                                    onRemoveOrReject(req.friendshipId, true)
                                                },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = KokinaIcons.Close,
                                                contentDescription = "Reddet",
                                                tint = tactile.onSurfaceVariant,
                                                modifier = Modifier.size(15.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        if (outgoingRequests.isNotEmpty()) {
                            Text(
                                text = "Gönderilen İstekler",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = tactile.onSurfaceVariant
                            )
                            outgoingRequests.forEach { req ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(tactile.surfaceVariant)
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "${req.displayName} · Onay bekliyor",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = tactile.onSurfaceVariant,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Box(
                                        modifier = Modifier
                                            .size(28.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .clickable(enabled = !isBusy) {
                                                onRemoveOrReject(req.friendshipId, true)
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = KokinaIcons.Close,
                                            contentDescription = "İsteği İptal Et",
                                            tint = tactile.onSurfaceVariant,
                                            modifier = Modifier.size(14.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        if (acceptedFriends.isEmpty()) {
            item(key = "friends_empty") {
                TactileCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        KokinaMascot(
                            mood = KokinaMood.CALM,
                            modifier = Modifier.size(64.dp)
                        )
                        Text(
                            text = "Henüz arkadaşın yok. Kokina Kodunu paylaş veya arkadaşının kodunu yukarıya gir.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = tactile.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        } else {
            items(
                items = acceptedFriends,
                key = { "friend_peer_${it.friendshipId}_${it.partnerId}" }
            ) { friend ->
                FriendPeerCard(
                    friend = friend,
                    currentDateKey = currentDateKey,
                    currentHour = currentHour,
                    nowMillis = nowMillis,
                    onClick = { pendingRemoveFriend = friend },
                    modifier = Modifier.animateItem()
                )
            }
        }
    }

    pendingRemoveFriend?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingRemoveFriend = null },
            title = { Text("Arkadaşı çıkar?") },
            text = { Text("${target.displayName} arkadaş listenden çıkarılacak.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        val id = target.friendshipId
                        pendingRemoveFriend = null
                        onRemoveOrReject(id, false)
                    }
                ) {
                    Text("Çıkar")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingRemoveFriend = null }) {
                    Text("Vazgeç")
                }
            }
        )
    }
}

@Composable
private fun FriendPeerCard(
    friend: ResolvedFriend,
    currentDateKey: String,
    currentHour: Int,
    nowMillis: Long,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tactile = LocalTactileColors.current
    val semantic = LocalSemanticColors.current

    val effectiveStats = ProfileStatsNormalizer.effectiveStatsForDate(
        profile = friend.profile,
        localTodayKey = currentDateKey
    )
    val isFriendFocusing = !effectiveStats.isOffDay &&
        KokinaMoodResolver.isFocusActiveAt(friend.profile?.focusEndsAt, nowMillis)
    val friendMood = KokinaMoodResolver.resolve(
        hourOfDay = currentHour,
        dailyPoints = effectiveStats.dailyPoints,
        dailyTarget = effectiveStats.dailyTarget,
        isOffDay = effectiveStats.isOffDay,
        lastActiveAtIso = friend.profile?.lastActiveAt,
        focusEndsAtIso = friend.profile?.focusEndsAt,
        nowMillis = nowMillis
    )

    val rawFraction = effectiveStats.dailyPoints.toFloat() / effectiveStats.dailyTarget.toFloat()
    val progressTarget = rawFraction.coerceIn(0f, 1f)
    val percent = (rawFraction * 100f).roundToInt()
    val isCompleted = effectiveStats.dailyPoints >= effectiveStats.dailyTarget

    val animatedProgress by animateFloatAsState(
        targetValue = progressTarget,
        animationSpec = spring(dampingRatio = 0.88f, stiffness = Spring.StiffnessMediumLow),
        label = "friend_energy_progress"
    )
    val barFillColor by animateColorAsState(
        targetValue = if (isCompleted) semantic.routinesFill else semantic.amberFill,
        animationSpec = spring(dampingRatio = 1.0f, stiffness = Spring.StiffnessMediumLow),
        label = "friend_energy_fill"
    )

    TactileCard(
        onClick = onClick,
        borderColor = if (isFriendFocusing) semantic.amberEdge else tactile.cardBorder,
        edgeColor = if (isFriendFocusing) semantic.amberEdge else tactile.cardEdge,
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            KokinaMascot(
                mood = friendMood,
                modifier = Modifier.size(48.dp)
            )

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = friend.displayName,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = tactile.onSurface
                        )
                        if (isFriendFocusing) {
                            val focusBadgeShape = RoundedCornerShape(6.dp)
                            Box(
                                modifier = Modifier
                                    .clip(focusBadgeShape)
                                    .background(semantic.amberFill.copy(alpha = 0.22f))
                                    .border(1.dp, semantic.amberEdge, focusBadgeShape)
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = "Odakta",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = semantic.amberFill
                                )
                            }
                        }
                    }
                    if (!effectiveStats.isOffDay) {
                        Text(
                            text = "${effectiveStats.dailyPoints} / ${effectiveStats.dailyTarget}",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = if (isCompleted) semantic.routinesFill else tactile.onSurfaceVariant
                        )
                    }
                }

                if (effectiveStats.isOffDay) {
                    val badgeShape = RoundedCornerShape(8.dp)
                    Row(
                        modifier = Modifier
                            .clip(badgeShape)
                            .background(semantic.offDay)
                            .border(1.dp, semantic.offDayEdge, badgeShape)
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = KokinaIcons.SleepZz,
                            contentDescription = "Off-Day'de",
                            tint = semantic.onOffDay,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = "Off-Day'de",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = semantic.onOffDay
                        )
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val barTrackShape = RoundedCornerShape(6.dp)
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(10.dp)
                                .clip(barTrackShape)
                                .background(tactile.surfaceVariant)
                                .border(1.dp, tactile.cardBorder, barTrackShape)
                        ) {
                            if (animatedProgress > 0.005f) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .graphicsLayer {
                                            scaleX = animatedProgress
                                            transformOrigin = TransformOrigin(0f, 0.5f)
                                        }
                                        .background(barFillColor)
                                )
                            }
                        }
                        Text(
                            text = "%$percent",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = if (isCompleted) semantic.routinesFill else tactile.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}
