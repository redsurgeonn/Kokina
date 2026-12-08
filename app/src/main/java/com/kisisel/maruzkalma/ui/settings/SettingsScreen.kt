package com.kisisel.maruzkalma.ui.settings

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.Upload
import androidx.compose.ui.text.input.PasswordVisualTransformation
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kisisel.maruzkalma.BuildConfig
import com.kisisel.maruzkalma.domain.model.ThemeMode
import com.kisisel.maruzkalma.domain.util.DateKeyProvider
import com.kisisel.maruzkalma.ui.components.TactileButton
import com.kisisel.maruzkalma.ui.components.TactileButtonVariant
import com.kisisel.maruzkalma.ui.components.TactileCard
import com.kisisel.maruzkalma.ui.components.TactileSegmentedControl
import com.kisisel.maruzkalma.ui.theme.LocalSemanticColors
import com.kisisel.maruzkalma.ui.theme.LocalTactileColors
import com.kisisel.maruzkalma.worker.NotificationHelper

private enum class NotificationTarget {
    DAILY_REMINDER,
    END_OF_DAY
}

private enum class TargetEditKind(
    val title: String,
    val step: Int,
    val hint: String
) {
    DAILY("Günlük Hedef", 25, "Önerilen: 100 – 200"),
    WEEKLY("Haftalık Hedef", 50, "Önerilen: 600 – 1.100 • Off-Day paylı"),
    MONTHLY("Aylık Hedef", 250, "Önerilen: 2.500 – 4.500"),
    YEARLY("Yıllık Hedef", 1000, "Önerilen: 30.000 – 50.000")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    onNavigateBack: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val tactile = LocalTactileColors.current
    val semantic = LocalSemanticColors.current
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }

    var pendingImportUri by remember { mutableStateOf<Uri?>(null) }
    var pendingPermissionTarget by remember { mutableStateOf<NotificationTarget?>(null) }
    var editingTimeTarget by remember { mutableStateOf<NotificationTarget?>(null) }
    var editingTargetKind by remember { mutableStateOf<TargetEditKind?>(null) }

    LaunchedEffect(state.snackbarMessage) {
        val message = state.snackbarMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        viewModel.consumeSnackbar()
    }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            viewModel.exportBackup(context, uri)
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            pendingImportUri = uri
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        val target = pendingPermissionTarget
        pendingPermissionTarget = null
        if (granted && target != null) {
            when (target) {
                NotificationTarget.DAILY_REMINDER -> {
                    viewModel.updateDailyReminder(
                        context = context,
                        enabled = true,
                        hour = state.dailyReminderHour,
                        minute = state.dailyReminderMinute
                    )
                }
                NotificationTarget.END_OF_DAY -> {
                    viewModel.updateEndOfDayNotification(
                        context = context,
                        enabled = true,
                        hour = state.endOfDayNotificationHour,
                        minute = state.endOfDayNotificationMinute
                    )
                }
            }
        } else if (!granted) {
            viewModel.showMessage("Bildirim izni verilmedi; sistem ayarlarından daha sonra açabilirsin.")
        }
    }

    fun requestOrEnableNotification(target: NotificationTarget) {
        if (NotificationHelper.hasNotificationPermission(context)) {
            when (target) {
                NotificationTarget.DAILY_REMINDER -> {
                    viewModel.updateDailyReminder(
                        context = context,
                        enabled = true,
                        hour = state.dailyReminderHour,
                        minute = state.dailyReminderMinute
                    )
                }
                NotificationTarget.END_OF_DAY -> {
                    viewModel.updateEndOfDayNotification(
                        context = context,
                        enabled = true,
                        hour = state.endOfDayNotificationHour,
                        minute = state.endOfDayNotificationMinute
                    )
                }
            }
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pendingPermissionTarget = target
            permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    Scaffold(
        containerColor = tactile.background,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "Ayarlar",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = tactile.onSurface
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = "Geri",
                            tint = tactile.onSurface
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = tactile.background
                )
            )
        },
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (state.isBusy) {
                item(key = "progress") {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }

            item(key = "appearance_section") {
                SettingsSectionCard(
                    title = "Görünüm",
                    subtitle = "Yüksek kontrastlı karanlık (AMOLED) veya aydınlık modu seçebilirsin."
                ) {
                    TactileSegmentedControl(
                        options = ThemeMode.entries,
                        selected = state.themeMode,
                        onSelect = viewModel::setThemeMode,
                        labelProvider = { it.labelTr }
                    )
                }
            }

            item(key = "targets_section") {
                SettingsSectionCard(
                    title = "Performans Hedefleri",
                    subtitle = "Her dönem bağımsızdır. Sayıya dokunarak doğrudan değer girebilir veya +/- ile ayarlayabilirsin."
                ) {
                    TargetEditorRow(
                        label = TargetEditKind.DAILY.title,
                        value = state.dailyScoreTarget,
                        hint = TargetEditKind.DAILY.hint,
                        onDecrease = { viewModel.setDailyTarget(state.dailyScoreTarget - TargetEditKind.DAILY.step) },
                        onIncrease = { viewModel.setDailyTarget(state.dailyScoreTarget + TargetEditKind.DAILY.step) },
                        onValueClick = { editingTargetKind = TargetEditKind.DAILY }
                    )
                    HorizontalDivider(color = tactile.cardBorder)
                    TargetEditorRow(
                        label = TargetEditKind.WEEKLY.title,
                        value = state.weeklyScoreTarget,
                        hint = TargetEditKind.WEEKLY.hint,
                        onDecrease = { viewModel.setWeeklyTarget(state.weeklyScoreTarget - TargetEditKind.WEEKLY.step) },
                        onIncrease = { viewModel.setWeeklyTarget(state.weeklyScoreTarget + TargetEditKind.WEEKLY.step) },
                        onValueClick = { editingTargetKind = TargetEditKind.WEEKLY }
                    )
                    HorizontalDivider(color = tactile.cardBorder)
                    TargetEditorRow(
                        label = TargetEditKind.MONTHLY.title,
                        value = state.monthlyScoreTarget,
                        hint = TargetEditKind.MONTHLY.hint,
                        onDecrease = { viewModel.setMonthlyTarget(state.monthlyScoreTarget - TargetEditKind.MONTHLY.step) },
                        onIncrease = { viewModel.setMonthlyTarget(state.monthlyScoreTarget + TargetEditKind.MONTHLY.step) },
                        onValueClick = { editingTargetKind = TargetEditKind.MONTHLY }
                    )
                    HorizontalDivider(color = tactile.cardBorder)
                    TargetEditorRow(
                        label = TargetEditKind.YEARLY.title,
                        value = state.yearlyScoreTarget,
                        hint = TargetEditKind.YEARLY.hint,
                        onDecrease = { viewModel.setYearlyTarget(state.yearlyScoreTarget - TargetEditKind.YEARLY.step) },
                        onIncrease = { viewModel.setYearlyTarget(state.yearlyScoreTarget + TargetEditKind.YEARLY.step) },
                        onValueClick = { editingTargetKind = TargetEditKind.YEARLY }
                    )

                    TactileButton(
                        onClick = viewModel::resetTargetsToRecommended,
                        variant = TactileButtonVariant.GHOST,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Önerilenlere Sıfırla",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = tactile.onSurface
                        )
                    }
                }
            }

            item(key = "ai_report_section") {
                SettingsSectionCard(
                    title = "Yapay Zeka Analizine Hazırlık",
                    subtitle = "Son 7 günün tamamlananlarını, öncesi/sonrası beklenti ihlali farklarını ve pas geçme nedenlerini tek metin olarak panoya kopyalar."
                ) {
                    TactileButton(
                        onClick = {
                            viewModel.copyLast7DaysReport { report ->
                                copyTextToClipboard(
                                    context = context,
                                    label = "Son 7 Gün Özeti",
                                    text = report
                                )
                            }
                        },
                        enabled = !state.isBusy,
                        variant = TactileButtonVariant.ACCENT,
                        accentFillOverride = semantic.amberFill,
                        accentEdgeOverride = semantic.amberEdge,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.ContentCopy,
                            contentDescription = null,
                            tint = semantic.onAmber
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Son 7 Günü Kopyala",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = semantic.onAmber
                        )
                    }
                }
            }

            item(key = "supabase_sync_section") {
                var sbUrl by remember(state.supabaseConfig.projectUrl) {
                    mutableStateOf(state.supabaseConfig.projectUrl)
                }
                var sbKey by remember(state.supabaseConfig.publishableKey) {
                    mutableStateOf(state.supabaseConfig.publishableKey)
                }
                var sbEmail by remember(state.supabaseConfig.email) {
                    mutableStateOf(state.supabaseConfig.email)
                }
                var sbPassword by remember { mutableStateOf("") }

                SettingsSectionCard(
                    title = "Anlık Sunucu (Supabase)",
                    subtitle = "Birincil anlık senkronizasyon. Ön plandayken WebSocket ile cihazlar arası anlık eşitler, arka planda sıfır soket tutar."
                ) {
                    val statusBadgeShape = RoundedCornerShape(8.dp)
                    val isConnected = state.realtimeState == com.kisisel.maruzkalma.domain.sync.RealtimeConnectionState.CONNECTED
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Bağlantı durumu",
                            style = MaterialTheme.typography.labelLarge,
                            color = tactile.onSurfaceVariant
                        )
                        Box(
                            modifier = Modifier
                                .clip(statusBadgeShape)
                                .background(if (isConnected) semantic.routinesFill else tactile.surfaceVariant)
                                .border(
                                    1.5.dp,
                                    if (isConnected) semantic.routinesEdge else tactile.cardBorder,
                                    statusBadgeShape
                                )
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        ) {
                            Text(
                                text = state.realtimeState.labelTr,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = if (isConnected) semantic.onRoutines else tactile.onSurfaceVariant
                            )
                        }
                    }

                    OutlinedTextField(
                        value = sbUrl,
                        onValueChange = { sbUrl = it },
                        label = { Text("Project URL") },
                        placeholder = { Text("https://proje.supabase.co") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = sbKey,
                        onValueChange = { sbKey = it },
                        label = { Text("Publishable / Anon Key") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = sbEmail,
                        onValueChange = { sbEmail = it },
                        label = { Text("E-posta") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = sbPassword,
                        onValueChange = { sbPassword = it },
                        label = { Text("Şifre") },
                        placeholder = {
                            Text(
                                if (state.supabaseConfig.isAuthenticated) "Oturum aktif (yeniden giriş için gir)" else "Şifrenizi girin"
                            )
                        },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth()
                    )

                    TactileButton(
                        onClick = {
                            if (sbPassword.isNotBlank()) {
                                viewModel.connectSupabaseAndSync(sbUrl, sbKey, sbEmail, sbPassword)
                                sbPassword = ""
                            } else if (state.supabaseConfig.isAuthenticated) {
                                viewModel.syncSupabaseNow()
                            } else {
                                viewModel.showMessage("Giriş için şifre girin.")
                            }
                        },
                        enabled = !state.isBusy,
                        variant = TactileButtonVariant.ACCENT,
                        accentFillOverride = semantic.amberFill,
                        accentEdgeOverride = semantic.amberEdge,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Sync,
                            contentDescription = null,
                            tint = semantic.onAmber,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Bağlan & Eşitle",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = semantic.onAmber
                        )
                    }

                    if (state.supabaseConfig.lastSyncedAtMillis > 0L) {
                        val formatted = remember(state.supabaseConfig.lastSyncedAtMillis) {
                            SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault())
                                .format(Date(state.supabaseConfig.lastSyncedAtMillis))
                        }
                        Text(
                            text = "Son eşitleme: $formatted",
                            style = MaterialTheme.typography.labelMedium,
                            color = tactile.onSurfaceVariant
                        )
                    }
                    if (state.supabaseConfig.lastSyncStatus.isNotBlank()) {
                        Text(
                            text = state.supabaseConfig.lastSyncStatus,
                            style = MaterialTheme.typography.labelMedium,
                            color = tactile.onSurfaceVariant
                        )
                    }
                }
            }

            item(key = "device_sync_section") {
                var tokenInput by remember(state.syncConfig.token) {
                    mutableStateOf(state.syncConfig.token)
                }
                var gistIdInput by remember(state.syncConfig.gistId) {
                    mutableStateOf(state.syncConfig.gistId)
                }

                SettingsSectionCard(
                    title = "Cihaz Senkronizasyonu (Windows ↔ Android)",
                    subtitle = "Offline-first çalışır. Gizli (public: false) GitHub Gist üzerinden Windows ve Android cihazlarını eşitler; Gist ID boş bırakılırsa ilk eşitlemede otomatik oluşturulur."
                ) {
                    OutlinedTextField(
                        value = tokenInput,
                        onValueChange = { tokenInput = it },
                        label = { Text("GitHub Token (gist yetkili)") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = gistIdInput,
                        onValueChange = { gistIdInput = it },
                        label = { Text("Gist ID (opsiyonel)") },
                        placeholder = { Text("Boş bırakılırsa otomatik oluşturulur") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    if (state.syncConfig.gistId.isNotBlank()) {
                        val copyShape = RoundedCornerShape(10.dp)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(copyShape)
                                .background(tactile.surfaceVariant)
                                .border(1.5.dp, tactile.cardBorder, copyShape)
                                .clickable {
                                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                    clipboard?.setPrimaryClip(
                                        ClipData.newPlainText("Kokina Gist ID", state.syncConfig.gistId)
                                    )
                                    viewModel.showMessage("Gist ID panoya kopyalandı.")
                                }
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Windows için Gist ID (dokun kopyala)",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = tactile.onSurfaceVariant
                                )
                                Text(
                                    text = state.syncConfig.gistId,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = tactile.onSurface
                                )
                            }
                            Icon(
                                imageVector = Icons.Outlined.ContentCopy,
                                contentDescription = "Gist ID Kopyala",
                                tint = semantic.amberFill,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    TactileButton(
                        onClick = { viewModel.saveAndSyncNow(tokenInput, gistIdInput) },
                        enabled = !state.isBusy,
                        variant = TactileButtonVariant.ACCENT,
                        accentFillOverride = semantic.amberFill,
                        accentEdgeOverride = semantic.amberEdge,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Sync,
                            contentDescription = null,
                            tint = semantic.onAmber,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (state.syncConfig.gistId.isBlank()) {
                                "Eşitlemeyi Başlat"
                            } else {
                                "Şimdi Eşitle"
                            },
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = semantic.onAmber
                        )
                    }

                    if (state.syncConfig.lastSyncedAtMillis > 0L) {
                        val formatted = remember(state.syncConfig.lastSyncedAtMillis) {
                            SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault())
                                .format(Date(state.syncConfig.lastSyncedAtMillis))
                        }
                        Text(
                            text = "Son eşitleme: $formatted",
                            style = MaterialTheme.typography.labelMedium,
                            color = tactile.onSurfaceVariant
                        )
                    }
                    if (state.syncConfig.lastSyncStatus.isNotBlank()) {
                        Text(
                            text = state.syncConfig.lastSyncStatus,
                            style = MaterialTheme.typography.labelMedium,
                            color = tactile.onSurfaceVariant
                        )
                    }
                }
            }

            item(key = "backup_section") {
                SettingsSectionCard(
                    title = "Yerel Yedekleme (.json)",
                    subtitle = "Verilerin cihazında tutulur. Güncelleme veya cihaz değişimi öncesi tüm görev ve geçmişini JSON dosyası olarak yedekleyebilirsin."
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        TactileButton(
                            onClick = {
                                val fileName = "kokina-backup-${DateKeyProvider.todayKey()}.json"
                                exportLauncher.launch(fileName)
                            },
                            enabled = !state.isBusy,
                            variant = TactileButtonVariant.SECONDARY,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Upload,
                                contentDescription = null,
                                tint = tactile.onSurface
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Yedekle",
                                style = MaterialTheme.typography.labelLarge,
                                color = tactile.onSurface
                            )
                        }

                        TactileButton(
                            onClick = {
                                importLauncher.launch(
                                    arrayOf("application/json", "text/plain", "*/*")
                                )
                            },
                            enabled = !state.isBusy,
                            variant = TactileButtonVariant.GHOST,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Download,
                                contentDescription = null,
                                tint = tactile.onSurface
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Geri Yükle",
                                style = MaterialTheme.typography.labelLarge,
                                color = tactile.onSurface
                            )
                        }
                    }
                }
            }

            item(key = "notifications_section") {
                SettingsSectionCard(
                    title = "Sakin Bildirimler",
                    subtitle = "Opsiyoneldir. Gün içinde yalnızca nazik bir hatırlatma gönderir."
                ) {
                    NotificationSettingRow(
                        title = "Günlük Görev Hatırlatması",
                        timeLabel = formatTime(state.dailyReminderHour, state.dailyReminderMinute),
                        checked = state.dailyReminderEnabled,
                        onCheckedChange = { enabled ->
                            if (enabled) {
                                requestOrEnableNotification(NotificationTarget.DAILY_REMINDER)
                            } else {
                                viewModel.updateDailyReminder(
                                    context = context,
                                    enabled = false,
                                    hour = state.dailyReminderHour,
                                    minute = state.dailyReminderMinute
                                )
                            }
                        },
                        onTimeClick = {
                            editingTimeTarget = NotificationTarget.DAILY_REMINDER
                        }
                    )

                    NotificationSettingRow(
                        title = "Gün Sonu Kapanış Bildirimi",
                        timeLabel = formatTime(
                            state.endOfDayNotificationHour,
                            state.endOfDayNotificationMinute
                        ),
                        checked = state.endOfDayNotificationEnabled,
                        onCheckedChange = { enabled ->
                            if (enabled) {
                                requestOrEnableNotification(NotificationTarget.END_OF_DAY)
                            } else {
                                viewModel.updateEndOfDayNotification(
                                    context = context,
                                    enabled = false,
                                    hour = state.endOfDayNotificationHour,
                                    minute = state.endOfDayNotificationMinute
                                )
                            }
                        },
                        onTimeClick = {
                            editingTimeTarget = NotificationTarget.END_OF_DAY
                        }
                    )
                }
            }

            item(key = "day_rollover_section") {
                SettingsSectionCard(
                    title = "Gün Devri",
                    subtitle = "Pano her gece 00:00'dan sonra otomatik sıfırlanır. İstersen bugün tamamlanan tek seferlik görevleri şimdi arşivleyebilirsin."
                ) {
                    TactileButton(
                        onClick = viewModel::closeDayNow,
                        enabled = !state.isBusy,
                        variant = TactileButtonVariant.GHOST,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Tamamlanan Tek Seferlikleri Şimdi Arşivle",
                            style = MaterialTheme.typography.labelLarge,
                            color = tactile.onSurface
                        )
                    }
                }
            }

            item(key = "app_version") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    TactileButton(
                        onClick = viewModel::checkUpdatesManually,
                        enabled = !state.isBusy,
                        variant = TactileButtonVariant.SECONDARY,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Güncellemeleri Kontrol Et",
                            style = MaterialTheme.typography.labelLarge,
                            color = tactile.onSurface
                        )
                    }
                    Text(
                        text = "Kokina v${BuildConfig.VERSION_NAME} · Offline-first (${BuildConfig.APPLICATION_ID})",
                        style = MaterialTheme.typography.labelMedium,
                        color = tactile.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                }
            }
        }
    }

    editingTargetKind?.let { kind ->
        val currentValue = when (kind) {
            TargetEditKind.DAILY -> state.dailyScoreTarget
            TargetEditKind.WEEKLY -> state.weeklyScoreTarget
            TargetEditKind.MONTHLY -> state.monthlyScoreTarget
            TargetEditKind.YEARLY -> state.yearlyScoreTarget
        }
        var inputText by remember(kind, currentValue) { mutableStateOf(currentValue.toString()) }

        AlertDialog(
            onDismissRequest = { editingTargetKind = null },
            title = { Text(kind.title) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = kind.hint,
                        style = MaterialTheme.typography.bodyMedium,
                        color = tactile.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = inputText,
                        onValueChange = { raw ->
                            inputText = raw.filter { it.isDigit() }
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        label = { Text("Puan hedefi") },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val parsed = inputText.toIntOrNull()
                        if (parsed != null) {
                            when (kind) {
                                TargetEditKind.DAILY -> viewModel.setDailyTarget(parsed)
                                TargetEditKind.WEEKLY -> viewModel.setWeeklyTarget(parsed)
                                TargetEditKind.MONTHLY -> viewModel.setMonthlyTarget(parsed)
                                TargetEditKind.YEARLY -> viewModel.setYearlyTarget(parsed)
                            }
                        }
                        editingTargetKind = null
                    }
                ) {
                    Text("Kaydet")
                }
            },
            dismissButton = {
                TextButton(onClick = { editingTargetKind = null }) {
                    Text("İptal")
                }
            }
        )
    }

    pendingImportUri?.let { uri ->
        AlertDialog(
            onDismissRequest = { pendingImportUri = null },
            title = { Text("Yedekten Geri Yükle") },
            text = {
                Text(
                    "Mevcut görevler ve geçmiş kayıtlar seçtiğin JSON yedeğindeki verilerle değiştirilecek. Devam etmek istiyor musun?"
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingImportUri = null
                        viewModel.importBackup(context, uri)
                    }
                ) {
                    Text("Geri Yükle")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingImportUri = null }) {
                    Text("Vazgeç")
                }
            }
        )
    }

    editingTimeTarget?.let { target ->
        val initialHour = when (target) {
            NotificationTarget.DAILY_REMINDER -> state.dailyReminderHour
            NotificationTarget.END_OF_DAY -> state.endOfDayNotificationHour
        }
        val initialMinute = when (target) {
            NotificationTarget.DAILY_REMINDER -> state.dailyReminderMinute
            NotificationTarget.END_OF_DAY -> state.endOfDayNotificationMinute
        }
        val pickerState = rememberTimePickerState(
            initialHour = initialHour,
            initialMinute = initialMinute,
            is24Hour = true
        )

        AlertDialog(
            onDismissRequest = { editingTimeTarget = null },
            title = { Text("Bildirim Saatini Seç") },
            text = { TimePicker(state = pickerState) },
            confirmButton = {
                Button(
                    onClick = {
                        editingTimeTarget = null
                        when (target) {
                            NotificationTarget.DAILY_REMINDER -> {
                                viewModel.updateDailyReminder(
                                    context = context,
                                    enabled = state.dailyReminderEnabled,
                                    hour = pickerState.hour,
                                    minute = pickerState.minute
                                )
                            }
                            NotificationTarget.END_OF_DAY -> {
                                viewModel.updateEndOfDayNotification(
                                    context = context,
                                    enabled = state.endOfDayNotificationEnabled,
                                    hour = pickerState.hour,
                                    minute = pickerState.minute
                                )
                            }
                        }
                    }
                ) {
                    Text("Kaydet")
                }
            },
            dismissButton = {
                TextButton(onClick = { editingTimeTarget = null }) {
                    Text("İptal")
                }
            }
        )
    }
}

@Composable
private fun TargetEditorRow(
    label: String,
    value: Int,
    hint: String,
    onDecrease: () -> Unit,
    onIncrease: () -> Unit,
    onValueClick: () -> Unit
) {
    val tactile = LocalTactileColors.current
    val semantic = LocalSemanticColors.current

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold,
                color = tactile.onSurface
            )
            Text(
                text = hint,
                style = MaterialTheme.typography.labelMedium,
                color = tactile.onSurfaceVariant
            )
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            TactileButton(
                onClick = onDecrease,
                variant = TactileButtonVariant.SECONDARY,
                contentPadding = PaddingValues(0.dp),
                modifier = Modifier.size(40.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Remove,
                    contentDescription = "Azalt",
                    tint = tactile.onSurface,
                    modifier = Modifier.size(18.dp)
                )
            }

            Box(
                modifier = Modifier
                    .defaultMinSize(minWidth = 76.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(tactile.surfaceVariant)
                    .border(1.dp, tactile.cardBorder, RoundedCornerShape(10.dp))
                    .clickable(onClick = onValueClick)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "$value",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = semantic.amberFill,
                    textAlign = TextAlign.Center
                )
            }

            TactileButton(
                onClick = onIncrease,
                variant = TactileButtonVariant.SECONDARY,
                contentPadding = PaddingValues(0.dp),
                modifier = Modifier.size(40.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Add,
                    contentDescription = "Artır",
                    tint = tactile.onSurface,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
private fun SettingsSectionCard(
    title: String,
    subtitle: String,
    content: @Composable () -> Unit
) {
    val tactile = LocalTactileColors.current
    TactileCard {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = tactile.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = tactile.onSurfaceVariant
            )
            content()
        }
    }
}

@Composable
private fun NotificationSettingRow(
    title: String,
    timeLabel: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    onTimeClick: () -> Unit
) {
    val tactile = LocalTactileColors.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.bodyLarge, color = tactile.onSurface)
            TextButton(
                onClick = onTimeClick,
                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Schedule,
                    contentDescription = null
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("Saat: $timeLabel")
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange
        )
    }
}

private fun formatTime(hour: Int, minute: Int): String {
    return "%02d:%02d".format(hour, minute)
}

private fun copyTextToClipboard(
    context: Context,
    label: String,
    text: String
) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        ?: return
    clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
}
