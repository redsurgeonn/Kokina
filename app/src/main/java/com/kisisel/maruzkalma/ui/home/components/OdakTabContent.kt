package com.kisisel.maruzkalma.ui.home.components

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.kisisel.maruzkalma.data.local.entity.TaskEntity
import com.kisisel.maruzkalma.domain.focus.ActiveFocusSession
import com.kisisel.maruzkalma.domain.focus.FocusPhase
import com.kisisel.maruzkalma.domain.focus.FocusPreferences
import com.kisisel.maruzkalma.ui.components.KokinaIcons
import com.kisisel.maruzkalma.ui.components.KokinaMascot
import com.kisisel.maruzkalma.ui.components.KokinaMood
import com.kisisel.maruzkalma.ui.components.TactileButton
import com.kisisel.maruzkalma.ui.components.TactileButtonVariant
import com.kisisel.maruzkalma.ui.components.TactileCard
import com.kisisel.maruzkalma.ui.theme.LocalSemanticColors
import com.kisisel.maruzkalma.ui.theme.LocalTactileColors
import kotlinx.coroutines.delay

@Composable
fun OdakTabContent(
    selectedFocusTask: TaskEntity?,
    activeSession: ActiveFocusSession?,
    focusPreferences: FocusPreferences,
    onClearLinkedTask: () -> Unit,
    onUpdatePreferences: (FocusPreferences) -> Unit,
    onStartFocus: (focusMinutes: Int, breakMinutes: Int, cycles: Int) -> Unit,
    onTogglePause: () -> Unit,
    onStopFocus: () -> Unit,
    onCompleteLinkedTask: (ActiveFocusSession) -> Unit,
    onAdvancePhase: () -> Unit
) {
    val context = LocalContext.current
    val tactile = LocalTactileColors.current
    val semantic = LocalSemanticColors.current

    var focusMinutesText by remember(focusPreferences.defaultFocusMinutes) {
        mutableStateOf(focusPreferences.defaultFocusMinutes.toString())
    }
    var breakMinutesText by remember(focusPreferences.defaultBreakMinutes) {
        mutableStateOf(focusPreferences.defaultBreakMinutes.toString())
    }
    var cyclesText by remember(focusPreferences.defaultCycles) {
        mutableStateOf(focusPreferences.defaultCycles.toString())
    }
    var vibrationEnabled by remember(focusPreferences.vibrationEnabled) {
        mutableStateOf(focusPreferences.vibrationEnabled)
    }
    var customSoundUri by remember(focusPreferences.customSoundUri) {
        mutableStateOf(focusPreferences.customSoundUri)
    }
    var customSoundLabel by remember(focusPreferences.customSoundLabel) {
        mutableStateOf(focusPreferences.customSoundLabel)
    }

    // Yalnızca bu sekme ekranda görünürken görsel geri sayımı günceller; arka planda sıfır döngü.
    var nowMillis by remember(activeSession?.endTimeMillis, activeSession?.isPaused) {
        mutableLongStateOf(System.currentTimeMillis())
    }
    LaunchedEffect(activeSession?.endTimeMillis, activeSession?.isPaused) {
        val session = activeSession ?: return@LaunchedEffect
        while (!session.isPaused) {
            nowMillis = System.currentTimeMillis()
            if (nowMillis >= session.endTimeMillis) break
            delay(1_000L)
        }
    }

    val audioPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            val label = resolveAudioDisplayName(context, uri) ?: "Özel ses dosyası"
            customSoundUri = uri.toString()
            customSoundLabel = label
            onUpdatePreferences(
                focusPreferences.copy(
                    vibrationEnabled = vibrationEnabled,
                    customSoundUri = uri.toString(),
                    customSoundLabel = label
                )
            )
        }
    }

    val needsFullScreenPermission = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            nm?.canUseFullScreenIntent() == false
        } else {
            false
        }
    }

    val parsedFocus = focusMinutesText.toIntOrNull()?.coerceIn(1, 240) ?: 25
    val parsedBreak = breakMinutesText.toIntOrNull()?.coerceIn(0, 60) ?: 0
    val parsedCycles = cyclesText.toIntOrNull()?.coerceIn(1, 12) ?: 1

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 36.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. Bağlı Görev Şeridi
        item(key = "focus_linked_task") {
            TactileCard(
                borderColor = if (selectedFocusTask != null) semantic.amberEdge else tactile.cardBorder,
                edgeColor = if (selectedFocusTask != null) semantic.amberEdge else tactile.cardEdge,
                contentPadding = PaddingValues(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(
                            text = if (selectedFocusTask != null) "Odak Hedefi" else "Bağımsız Odak",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = semantic.amberFill
                        )
                        Text(
                            text = selectedFocusTask?.title
                                ?: "İstersen Görevler veya Rutinler'den Başla ile görev bağla.",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = if (selectedFocusTask != null) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (selectedFocusTask != null) tactile.onSurface else tactile.onSurfaceVariant
                        )
                        if (!selectedFocusTask?.smallestFirstStep.isNullOrBlank()) {
                            Text(
                                text = "İlk adım: ${selectedFocusTask?.smallestFirstStep}",
                                style = MaterialTheme.typography.labelMedium,
                                color = tactile.onSurfaceVariant
                            )
                        }
                    }

                    if (selectedFocusTask != null && activeSession == null) {
                        val chipShape = RoundedCornerShape(10.dp)
                        Box(
                            modifier = Modifier
                                .clip(chipShape)
                                .background(tactile.surfaceVariant)
                                .border(1.5.dp, tactile.cardBorder, chipShape)
                                .clickable(onClick = onClearLinkedTask)
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = "Kaldır",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = tactile.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        // 2. Aktif Sayaç veya Süre Seçici
        if (activeSession != null) {
            item(key = "focus_active_dial") {
                val remainingSec = activeSession.remainingSecondsAt(nowMillis)
                val totalSec = if (activeSession.phase == FocusPhase.BREAK) {
                    (activeSession.breakMinutes * 60).coerceAtLeast(1)
                } else {
                    (activeSession.focusMinutes * 60).coerceAtLeast(1)
                }
                val progress = (remainingSec.toFloat() / totalSec.toFloat()).coerceIn(0f, 1f)
                val ringColor = if (activeSession.phase == FocusPhase.BREAK) {
                    semantic.routinesFill
                } else {
                    semantic.amberFill
                }
                val ringEdge = if (activeSession.phase == FocusPhase.BREAK) {
                    semantic.routinesEdge
                } else {
                    semantic.amberEdge
                }

                TactileCard(
                    borderColor = ringEdge,
                    edgeColor = ringEdge,
                    contentPadding = PaddingValues(20.dp)
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        val phaseLabel = if (activeSession.phase == FocusPhase.BREAK) {
                            "Mola (${activeSession.breakMinutes} dk)"
                        } else {
                            val cycle = if (activeSession.totalCycles > 1) {
                                " • Döngü ${activeSession.currentCycle}/${activeSession.totalCycles}"
                            } else {
                                ""
                            }
                            "Odak (${activeSession.focusMinutes} dk)$cycle"
                        }
                        Text(
                            text = phaseLabel,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = ringColor
                        )

                        // Dairesel geri sayım kadranı
                        Box(
                            modifier = Modifier.size(196.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Canvas(modifier = Modifier.matchParentSize()) {
                                val stroke = 12.dp.toPx()
                                val inset = stroke / 2f + 4.dp.toPx()
                                val arcSize = Size(size.width - inset * 2f, size.height - inset * 2f)
                                val topLeft = Offset(inset, inset)
                                drawArc(
                                    color = tactile.cardBorder,
                                    startAngle = -90f,
                                    sweepAngle = 360f,
                                    useCenter = false,
                                    topLeft = topLeft,
                                    size = arcSize,
                                    style = Stroke(width = stroke, cap = StrokeCap.Round)
                                )
                                drawArc(
                                    color = ringColor,
                                    startAngle = -90f,
                                    sweepAngle = 360f * progress,
                                    useCenter = false,
                                    topLeft = topLeft,
                                    size = arcSize,
                                    style = Stroke(width = stroke, cap = StrokeCap.Round)
                                )
                            }

                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                KokinaMascot(
                                    mood = if (remainingSec == 0) KokinaMood.PROUD else KokinaMood.FOCUSED,
                                    modifier = Modifier.size(48.dp)
                                )
                                Text(
                                    text = if (remainingSec == 0) {
                                        "Süre Doldu"
                                    } else {
                                        "%02d:%02d".format(remainingSec / 60, remainingSec % 60)
                                    },
                                    style = MaterialTheme.typography.headlineMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = tactile.onSurface,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            if (remainingSec > 0) {
                                TactileButton(
                                    onClick = onTogglePause,
                                    variant = TactileButtonVariant.SECONDARY,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text(
                                        text = if (activeSession.isPaused) "Devam Et" else "Duraklat",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = tactile.onSurface
                                    )
                                }
                            } else if (activeSession.canTransitionToBreak || activeSession.canTransitionToNextCycle) {
                                TactileButton(
                                    onClick = onAdvancePhase,
                                    variant = TactileButtonVariant.ACCENT,
                                    accentFillOverride = semantic.routinesFill,
                                    accentEdgeOverride = semantic.routinesEdge,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text(
                                        text = if (activeSession.canTransitionToBreak) "Molaya Geç" else "Sonraki Döngü",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = semantic.onRoutines
                                    )
                                }
                            }

                            TactileButton(
                                onClick = onStopFocus,
                                variant = TactileButtonVariant.GHOST,
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(
                                    text = "Durdur",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = tactile.onSurfaceVariant
                                )
                            }
                        }

                        if (activeSession.taskId != null) {
                            TactileButton(
                                onClick = { onCompleteLinkedTask(activeSession) },
                                variant = TactileButtonVariant.ACCENT,
                                accentFillOverride = semantic.amberFill,
                                accentEdgeOverride = semantic.amberEdge,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "Görevi Tamamla (Kör Değerlendirme)",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = semantic.onAmber
                                )
                            }
                        }
                    }
                }
            }
        } else {
            item(key = "focus_presets_card") {
                TactileCard(contentPadding = PaddingValues(16.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(
                            text = "Hazır Başlangıç",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = tactile.onSurface
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            listOf(listOf(5, 25), listOf(45, 60)).forEach { rowPresets ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    rowPresets.forEach { presetMin ->
                                        TactileButton(
                                            onClick = { onStartFocus(presetMin, 0, 1) },
                                            variant = TactileButtonVariant.ACCENT,
                                            accentFillOverride = semantic.amberFill,
                                            accentEdgeOverride = semantic.amberEdge,
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Icon(
                                                imageVector = KokinaIcons.Play,
                                                contentDescription = null,
                                                tint = semantic.onAmber,
                                                modifier = Modifier.size(15.dp)
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(
                                                text = "$presetMin dk Başla",
                                                style = MaterialTheme.typography.labelLarge,
                                                fontWeight = FontWeight.Bold,
                                                color = semantic.onAmber
                                            )
                                        }
                                    }
                                }
                            }
                            TactileButton(
                                onClick = { onStartFocus(90, 0, 1) },
                                variant = TactileButtonVariant.ACCENT,
                                accentFillOverride = semantic.amberFill,
                                accentEdgeOverride = semantic.amberEdge,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(
                                    imageVector = KokinaIcons.Play,
                                    contentDescription = null,
                                    tint = semantic.onAmber,
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "90 dk Başla",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = semantic.onAmber
                                )
                            }
                        }

                        Text(
                            text = "Özel Odak Ayarı",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = tactile.onSurface,
                            modifier = Modifier.padding(top = 4.dp)
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = focusMinutesText,
                                onValueChange = { focusMinutesText = it.filter(Char::isDigit).take(3) },
                                label = { Text("Odak (dk)") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = breakMinutesText,
                                onValueChange = { breakMinutesText = it.filter(Char::isDigit).take(2) },
                                label = { Text("Mola (dk)") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = cyclesText,
                                onValueChange = { cyclesText = it.filter(Char::isDigit).take(2) },
                                label = { Text("Döngü") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(1f)
                            )
                        }

                        TactileButton(
                            onClick = {
                                onUpdatePreferences(
                                    focusPreferences.copy(
                                        defaultFocusMinutes = parsedFocus,
                                        defaultBreakMinutes = parsedBreak,
                                        defaultCycles = parsedCycles,
                                        vibrationEnabled = vibrationEnabled,
                                        customSoundUri = customSoundUri,
                                        customSoundLabel = customSoundLabel
                                    )
                                )
                                onStartFocus(parsedFocus, parsedBreak, parsedCycles)
                            },
                            variant = TactileButtonVariant.ACCENT,
                            accentFillOverride = semantic.amberFill,
                            accentEdgeOverride = semantic.amberEdge,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(
                                imageVector = KokinaIcons.Play,
                                contentDescription = null,
                                tint = semantic.onAmber,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Odağı Başlat ($parsedFocus dk)",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = semantic.onAmber
                            )
                        }
                    }
                }
            }
        }

        // 3. Ses & Titreşim Ayarları Kartı
        item(key = "focus_sound_card") {
            TactileCard(contentPadding = PaddingValues(14.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Bitiş Titreşimi",
                                style = MaterialTheme.typography.bodyLarge,
                                color = tactile.onSurface
                            )
                            Text(
                                text = "Süre dolduğunda telefon titresin",
                                style = MaterialTheme.typography.labelMedium,
                                color = tactile.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = vibrationEnabled,
                            onCheckedChange = { enabled ->
                                vibrationEnabled = enabled
                                onUpdatePreferences(
                                    focusPreferences.copy(
                                        vibrationEnabled = enabled,
                                        customSoundUri = customSoundUri,
                                        customSoundLabel = customSoundLabel
                                    )
                                )
                            }
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            modifier = Modifier.weight(1f).padding(end = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = KokinaIcons.Bell,
                                contentDescription = null,
                                tint = semantic.amberFill,
                                modifier = Modifier.size(18.dp)
                            )
                            Column {
                                Text(
                                    text = "Bitiş Sesi",
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = tactile.onSurface
                                )
                                Text(
                                    text = customSoundLabel ?: "Varsayılan sistem alarm sesi",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = tactile.onSurfaceVariant
                                )
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (customSoundUri != null) {
                                TextButton(
                                    onClick = {
                                        customSoundUri = null
                                        customSoundLabel = null
                                        onUpdatePreferences(
                                            focusPreferences.copy(
                                                vibrationEnabled = vibrationEnabled,
                                                customSoundUri = null,
                                                customSoundLabel = null
                                            )
                                        )
                                    }
                                ) {
                                    Text("Sıfırla")
                                }
                            }
                            TactileButton(
                                onClick = { audioPickerLauncher.launch(arrayOf("audio/*")) },
                                variant = TactileButtonVariant.SECONDARY,
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    text = "Ses Seç",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = tactile.onSurface
                                )
                            }
                        }
                    }

                    if (needsFullScreenPermission && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                        TextButton(
                            onClick = {
                                val intent = Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT).apply {
                                    data = Uri.parse("package:${context.packageName}")
                                }
                                runCatching { context.startActivity(intent) }
                            }
                        ) {
                            Text("Kilit ekranını uyandırma iznini aç")
                        }
                    }
                }
            }
        }
    }
}

private fun resolveAudioDisplayName(context: Context, uri: Uri): String? {
    return runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) cursor.getString(idx) else null
                } else {
                    null
                }
            }
    }.getOrNull()
}
