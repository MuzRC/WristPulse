package com.muzrc.wristpulse.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.view.HapticFeedbackConstants
import android.widget.Toast
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BluetoothSearching
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.muzrc.wristpulse.BuildConfig
import com.muzrc.wristpulse.ble.GloryFitProtocol
import com.muzrc.wristpulse.i18n.AppStrings
import com.muzrc.wristpulse.model.BleLogEntry
import com.muzrc.wristpulse.model.ScannedDevice
import com.muzrc.wristpulse.ui.components.BouncyAssistChip
import com.muzrc.wristpulse.ui.components.BouncyButton
import com.muzrc.wristpulse.ui.components.BouncyOutlinedButton
import com.muzrc.wristpulse.ui.components.PulsingStatusDot
import com.muzrc.wristpulse.ui.theme.CyanSecondary
import com.muzrc.wristpulse.ui.theme.DarkTerminalBg
import com.muzrc.wristpulse.ui.theme.EmeraldPrimary
import com.muzrc.wristpulse.ui.theme.ErrorRed
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun BleLabScreen(
    strings: AppStrings,
    isScanning: Boolean,
    isChannelReady: Boolean,
    scannedDevices: List<ScannedDevice>,
    logs: List<BleLogEntry>,
    onToggleScan: () -> Unit,
    onSelectDevice: (ScannedDevice) -> Unit,
    onSendHex: (String) -> Boolean,
    onClearLogs: () -> Unit
) {
    val context = LocalContext.current
    val view = LocalView.current
    var hexInput by rememberSaveable { mutableStateOf("") }
    var hexError by rememberSaveable { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // 1. Manual Hex Sender Card
        item {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .animateContentSize(spring(stiffness = Spring.StiffnessMediumLow)),
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Terminal, contentDescription = null, tint = CyanSecondary, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = strings.hexConsoleTitle,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = hexInput,
                            onValueChange = {
                                hexInput = it.uppercase()
                                hexError = false
                            },
                            label = { Text(strings.hexInputLabel) },
                            placeholder = { Text(strings.hexConsoleDesc, style = MaterialTheme.typography.labelSmall) },
                            singleLine = true,
                            isError = hexError,
                            modifier = Modifier.weight(1f),
                            textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)
                        )

                        BouncyButton(
                            onClick = {
                                val ok = onSendHex(hexInput)
                                hexError = !ok && GloryFitProtocol.parseHexString(hexInput) == null
                            },
                            enabled = isChannelReady && hexInput.isNotBlank(),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = CyanSecondary,
                                contentColor = Color(0xFF042228)
                            ),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 14.dp)
                        ) {
                            Icon(
                                Icons.Default.Send,
                                contentDescription = strings.hexSendBtn,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(strings.hexSendBtn, maxLines = 1, softWrap = false, fontWeight = FontWeight.SemiBold)
                        }
                    }

                    if (hexError) {
                        Text(
                            text = strings.hexInvalidError,
                            style = MaterialTheme.typography.labelSmall,
                            color = ErrorRed
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        BouncyAssistChip(
                            onClick = {
                                hexInput = GloryFitProtocol.toHexString(GloryFitProtocol.buildFindWatchPacket())
                                hexError = false
                            },
                            label = { Text(strings.presetFindWatch, maxLines = 1) }
                        )
                        BouncyAssistChip(
                            onClick = {
                                hexInput = GloryFitProtocol.toHexString(GloryFitProtocol.buildSyncTimePacket())
                                hexError = false
                            },
                            label = { Text(strings.presetSyncTime, maxLines = 1) }
                        )
                        BouncyAssistChip(
                            onClick = {
                                hexInput = GloryFitProtocol.toHexString(GloryFitProtocol.buildGetBatteryPacket())
                                hexError = false
                            },
                            label = { Text(strings.presetBattery, maxLines = 1) }
                        )
                    }
                }
            }
        }

        // 2. Compact BLE Scanner Card with Animated Color & Pulse
        item {
            val scanBtnColor by animateColorAsState(
                targetValue = if (isScanning) ErrorRed else EmeraldPrimary,
                animationSpec = tween(260),
                label = "scan_btn_color"
            )

            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .animateContentSize(spring(stiffness = Spring.StiffnessMediumLow)),
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = strings.bleScanner,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            if (isScanning) {
                                Spacer(modifier = Modifier.width(6.dp))
                                PulsingStatusDot(
                                    color = CyanSecondary,
                                    active = true,
                                    size = 6.dp
                                )
                            }
                        }
                        BouncyButton(
                            onClick = onToggleScan,
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = scanBtnColor),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                        ) {
                            Icon(
                                imageVector = if (isScanning) Icons.Default.Stop else Icons.Default.BluetoothSearching,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = if (isScanning) strings.stopScan else strings.startScan,
                                maxLines = 1,
                                softWrap = false,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    if (scannedDevices.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        scannedDevices.take(8).forEachIndexed { idx, device ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                    Text(
                                        text = device.name,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1
                                    )
                                    Text(
                                        text = "${device.address} • ${device.rssi} dBm",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        fontFamily = FontFamily.Monospace
                                    )
                                }
                                BouncyOutlinedButton(
                                    onClick = { onSelectDevice(device) },
                                    shape = RoundedCornerShape(10.dp),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                ) {
                                    Text(strings.selectDevice, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                                }
                            }
                            if (idx < scannedDevices.take(8).lastIndex) {
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            }
                        }
                    }
                }
            }
        }

        // 3. Terminal Log Header + Compact Single-Line Toolbar
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${strings.liveLog} (${logs.size})",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(
                        onClick = {
                            runCatching { view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK) }
                            val formatted = formatBleLogsForExport(logs)
                            val clipboard =
                                context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            clipboard?.setPrimaryClip(ClipData.newPlainText("WristPulse BLE Log", formatted))
                            Toast.makeText(context, strings.logCopiedMsg, Toast.LENGTH_SHORT).show()
                        },
                        enabled = logs.isNotEmpty(),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(strings.copyLog, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                    }

                    TextButton(
                        onClick = {
                            runCatching { view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK) }
                            val savedName = exportBleLogsToDownloads(context, logs)
                            val msg = if (savedName != null) {
                                "${strings.logExportedMsg} $savedName"
                            } else {
                                strings.logExportFailedMsg
                            }
                            Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                        },
                        enabled = logs.isNotEmpty(),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Icon(Icons.Default.FileDownload, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(strings.exportLog, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                    }

                    TextButton(
                        onClick = {
                            runCatching { view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK) }
                            onClearLogs()
                        },
                        enabled = logs.isNotEmpty(),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Icon(Icons.Default.DeleteOutline, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(modifier = Modifier.width(2.dp))
                        Text(strings.clearLog, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                    }
                }
            }
        }

        // 4. Compact Terminal Log Lines
        if (logs.isEmpty()) {
            item {
                Text(
                    text = strings.noLogsYet,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.surface)
                        .padding(14.dp)
                )
            }
        } else {
            itemsIndexed(logs) { index, log ->
                val isFirst = index == 0
                val isLast = index == logs.lastIndex
                val shape = when {
                    isFirst && isLast -> RoundedCornerShape(14.dp)
                    isFirst -> RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp)
                    isLast -> RoundedCornerShape(bottomStart = 14.dp, bottomEnd = 14.dp)
                    else -> RoundedCornerShape(0.dp)
                }

                val tagColor = when {
                    log.isError -> ErrorRed
                    log.tag.startsWith("RX") -> EmeraldPrimary
                    log.tag.startsWith("TX") -> CyanSecondary
                    else -> EmeraldPrimary
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(shape)
                        .background(DarkTerminalBg)
                ) {
                    Text(
                        text = buildAnnotatedString {
                            withStyle(SpanStyle(color = Color(0xFF94A3B8))) {
                                append("${log.timestamp} ")
                            }
                            withStyle(SpanStyle(color = tagColor, fontWeight = FontWeight.SemiBold)) {
                                append("[${log.tag}] ")
                            }
                            withStyle(SpanStyle(color = Color(0xFFE6EDF3))) {
                                append(log.message)
                            }
                        },
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.5.sp,
                        lineHeight = 16.sp,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                    if (!isLast) {
                        HorizontalDivider(color = Color(0xFF1E2B3A))
                    }
                }
            }
        }
    }
}

private fun formatBleLogsForExport(logs: List<BleLogEntry>): String {
    val exportedAt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
    val sb = StringBuilder()
    sb.appendLine("=== WristPulse BLE Log Export ===")
    sb.appendLine("App Version : v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})")
    sb.appendLine("Exported At : $exportedAt")
    sb.appendLine("Entries     : ${logs.size} (chronological order)")
    sb.appendLine("=================================")
    logs.asReversed().forEach { entry ->
        val errMark = if (entry.isError) " [ERR]" else ""
        sb.appendLine("${entry.timestamp} [${entry.tag}]$errMark ${entry.message}")
    }
    return sb.toString()
}

private fun exportBleLogsToDownloads(context: Context, logs: List<BleLogEntry>): String? {
    val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
    val fileName = "WristPulse_BLE_Log_$stamp.txt"
    val content = formatBleLogsForExport(logs)

    return try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, "text/plain")
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: return null
            resolver.openOutputStream(uri)?.use { out ->
                out.write(content.toByteArray(Charsets.UTF_8))
                out.flush()
            } ?: return null
            values.clear()
            values.put(MediaStore.Downloads.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            fileName
        } else {
            val fallbackDir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
                ?: context.filesDir
            if (!fallbackDir.exists()) fallbackDir.mkdirs()
            val outFile = File(fallbackDir, fileName)
            outFile.writeText(content, Charsets.UTF_8)
            outFile.absolutePath
        }
    } catch (_: Exception) {
        null
    }
}
