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
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.unit.dp
import com.kisisel.maruzkalma.data.local.entity.TaskEntity
import com.kisisel.maruzkalma.domain.focus.FocusPreferences
import com.kisisel.maruzkalma.ui.components.TactileButton
import com.kisisel.maruzkalma.ui.components.TactileButtonVariant
import com.kisisel.maruzkalma.ui.components.TactileCard
import com.kisisel.maruzkalma.ui.theme.LocalSemanticColors
import com.kisisel.maruzkalma.ui.theme.LocalTactileColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FocusModeSheet(
    linkedTask: TaskEntity?,
    preTensionScore: Int?,
    focusPreferences: FocusPreferences,
    onDismiss: () -> Unit,
    onUpdatePreferences: (FocusPreferences) -> Unit,
    onStartFocus: (focusMinutes: Int, breakMinutes: Int, cycles: Int) -> Unit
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
            val label = resolveAudioFileName(context, uri) ?: "Özel ses dosyası"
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

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        contentWindowInsets = { WindowInsets(0, 0, 0, 0) }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "Odak Modu",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = tactile.onSurface
            )

            if (linkedTask != null) {
                Text(
                    text = linkedTask.title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = tactile.onSurfaceVariant
                )
            }

            // Hazır süreler: 5 / 15 / 25 / 45 dk
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(5, 15, 25, 45).forEach { preset ->
                    val selected = parsedFocus == preset
                    val shape = RoundedCornerShape(10.dp)
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(shape)
                            .background(if (selected) semantic.amberFill else tactile.surfaceVariant)
                            .border(
                                width = 1.5.dp,
                                color = if (selected) semantic.amberEdge else tactile.cardBorder,
                                shape = shape
                            )
                            .clickable { focusMinutesText = preset.toString() }
                            .padding(vertical = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "$preset dk",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = if (selected) semantic.onAmber else tactile.onSurface
                        )
                    }
                }
            }

            // Özel süre, mola ve döngü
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

            // Ses & Titreşim ayarları
            TactileCard(
                cornerRadius = 14.dp,
                contentPadding = PaddingValues(12.dp)
            ) {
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
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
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

private fun resolveAudioFileName(context: Context, uri: Uri): String? {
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
