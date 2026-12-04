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
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Upload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kisisel.maruzkalma.BuildConfig
import com.kisisel.maruzkalma.domain.model.AccentPalette
import com.kisisel.maruzkalma.domain.model.ThemeMode
import com.kisisel.maruzkalma.domain.util.DateKeyProvider
import com.kisisel.maruzkalma.worker.NotificationHelper

private enum class NotificationTarget {
    DAILY_REMINDER,
    END_OF_DAY
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    onNavigateBack: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }

    var pendingImportUri by remember { mutableStateOf<Uri?>(null) }
    var pendingPermissionTarget by remember { mutableStateOf<NotificationTarget?>(null) }
    var editingTimeTarget by remember { mutableStateOf<NotificationTarget?>(null) }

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
        topBar = {
            TopAppBar(
                title = { Text("Ayarlar") },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = "Geri"
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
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
                    title = "Görünüm ve Tema",
                    subtitle = "Arka plan modunu ve sakin vurgu rengini anlık olarak değiştirebilirsin."
                ) {
                    Text(
                        text = "Arka Plan Modu",
                        style = MaterialTheme.typography.labelLarge
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        ThemeMode.entries.forEach { mode ->
                            FilterChip(
                                selected = state.themeMode == mode,
                                onClick = { viewModel.setThemeMode(mode) },
                                label = { Text(mode.labelTr) }
                            )
                        }
                    }

                    Text(
                        text = "Vurgu Rengi",
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        AccentPalette.entries.forEach { palette ->
                            val isSelected = state.accentPalette == palette
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier.clickable { viewModel.setAccentPalette(palette) }
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(CircleShape)
                                        .background(Color(palette.previewHex))
                                        .then(
                                            if (isSelected) {
                                                Modifier.border(
                                                    width = 2.5.dp,
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                    shape = CircleShape
                                                )
                                            } else {
                                                Modifier
                                            }
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (isSelected) {
                                        Icon(
                                            imageVector = Icons.Outlined.Check,
                                            contentDescription = palette.labelTr,
                                            tint = Color.White,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                                Text(
                                    text = palette.labelTr,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (isSelected) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                            }
                        }
                    }
                }
            }

            item(key = "ai_report_section") {
                SettingsSectionCard(
                    title = "Yapay Zeka Analizine Hazırlık",
                    subtitle = "Son 7 günün tamamlananlarını, öncesi/sonrası beklenti ihlali farklarını ve pas geçme nedenlerini tek metin olarak panoya kopyalar."
                ) {
                    Button(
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
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.ContentCopy,
                            contentDescription = null
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Son 7 Günü Kopyala")
                    }
                }
            }

            item(key = "backup_section") {
                SettingsSectionCard(
                    title = "Yerel Yedekleme (.json)",
                    subtitle = "Verilerin yalnızca cihazında tutulur. Güncelleme veya cihaz değişimi öncesi tüm görev ve geçmişini JSON dosyası olarak yedekleyebilirsin."
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        FilledTonalButton(
                            onClick = {
                                val fileName = "maruz_kalma_yedek_${DateKeyProvider.todayKey()}.json"
                                exportLauncher.launch(fileName)
                            },
                            enabled = !state.isBusy,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Upload,
                                contentDescription = null
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Yedekle")
                        }

                        OutlinedButton(
                            onClick = {
                                importLauncher.launch(
                                    arrayOf("application/json", "text/plain", "*/*")
                                )
                            },
                            enabled = !state.isBusy,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Download,
                                contentDescription = null
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Geri Yükle")
                        }
                    }
                }
            }

            item(key = "notifications_section") {
                SettingsSectionCard(
                    title = "Sakin Bildirimler",
                    subtitle = "Opsiyoneldir. Kırmızı uyarı veya baskı olmadan gün içinde yalnızca nazik bir hatırlatma gönderir."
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
                    OutlinedButton(
                        onClick = viewModel::closeDayNow,
                        enabled = !state.isBusy,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Tamamlanan Tek Seferlikleri Şimdi Arşivle")
                    }
                }
            }

            item(key = "app_version") {
                Text(
                    text = "Sürüm ${BuildConfig.VERSION_NAME} · Tamamen offline (${BuildConfig.APPLICATION_ID})",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
            }
        }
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
private fun SettingsSectionCard(
    title: String,
    subtitle: String,
    content: @Composable () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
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
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.bodyLarge)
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
