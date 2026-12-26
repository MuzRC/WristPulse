package com.muzrc.wristpulse.ui.screens

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.view.HapticFeedbackConstants
import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.BluetoothConnected
import androidx.compose.material.icons.filled.BluetoothDisabled
import androidx.compose.material.icons.filled.DirectionsWalk
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.NightsStay
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SignalCellularAlt
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.Watch
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.muzrc.wristpulse.i18n.AppStrings
import com.muzrc.wristpulse.model.ConnectionState
import com.muzrc.wristpulse.model.HealthSnapshot
import com.muzrc.wristpulse.ui.components.BouncyButton
import com.muzrc.wristpulse.ui.components.BouncyOutlinedButton
import com.muzrc.wristpulse.ui.components.SmoothProgressBar
import com.muzrc.wristpulse.ui.components.SpinningIcon
import com.muzrc.wristpulse.ui.components.TriggerSpinIcon
import com.muzrc.wristpulse.ui.theme.CyanSecondary
import com.muzrc.wristpulse.ui.theme.EmeraldPrimary
import com.muzrc.wristpulse.ui.theme.WarningAmber
import java.io.File
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun DashboardScreen(
    strings: AppStrings,
    watchName: String,
    watchMac: String,
    connectionState: ConnectionState,
    gloryChannelReady: Boolean,
    batteryLevel: Int?,
    rssi: Int?,
    healthSnapshot: HealthSnapshot,
    healthHistory: List<HealthSnapshot>,
    dailyStepGoal: Int,
    isSyncingHealth: Boolean,
    isBluetoothEnabled: Boolean,
    blePermissionGranted: Boolean,
    onConnectClick: () -> Unit,
    onDisconnectClick: () -> Unit,
    onRefreshClick: () -> Unit,
    onSyncHealthClick: () -> Unit,
    onGetAllHealthHistory: () -> List<HealthSnapshot>,
    onRequestPermissions: () -> Unit
) {
    val context = LocalContext.current
    val view = LocalView.current
    var refreshSpinKey by remember { mutableIntStateOf(0) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (!isBluetoothEnabled) {
            WarningBanner(text = strings.bluetoothOffWarning)
        }

        if (!blePermissionGranted) {
            WarningBanner(
                text = strings.permissionRequiredWarning,
                actionLabel = strings.requestBlePerm,
                onAction = onRequestPermissions
            )
        }

        // Compact Watch Hero Card
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .animateContentSize(spring(stiffness = Spring.StiffnessMediumLow)),
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f).padding(end = 8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(42.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primaryContainer),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Watch,
                                contentDescription = null,
                                tint = EmeraldPrimary,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text(
                                text = watchName,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = watchMac,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1
                            )
                            if (!healthSnapshot.firmwareVersion.isNullOrBlank()) {
                                Text(
                                    text = "${strings.firmwareLabel}: ${healthSnapshot.firmwareVersion}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = CyanSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        if (connectionState == ConnectionState.CONNECTED) {
                            IconButton(
                                onClick = {
                                    runCatching { view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK) }
                                    refreshSpinKey++
                                    onRefreshClick()
                                },
                                modifier = Modifier.size(36.dp)
                            ) {
                                TriggerSpinIcon(
                                    imageVector = Icons.Default.Refresh,
                                    contentDescription = strings.btnRefresh,
                                    triggerKey = refreshSpinKey,
                                    tint = CyanSecondary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }

                        val isActiveConn = connectionState == ConnectionState.CONNECTED ||
                            connectionState == ConnectionState.CONNECTING
                        AnimatedContent(
                            targetState = isActiveConn,
                            transitionSpec = {
                                fadeIn(tween(200)) togetherWith fadeOut(tween(140))
                            },
                            label = "connect_btn_anim"
                        ) { active ->
                            if (active) {
                                BouncyOutlinedButton(
                                    onClick = onDisconnectClick,
                                    shape = RoundedCornerShape(10.dp),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                                ) {
                                    Icon(
                                        Icons.Default.BluetoothDisabled,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(strings.btnDisconnect, maxLines = 1, style = MaterialTheme.typography.labelMedium)
                                }
                            } else {
                                BouncyButton(
                                    onClick = onConnectClick,
                                    shape = RoundedCornerShape(10.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldPrimary),
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                                ) {
                                    Icon(
                                        Icons.Default.BluetoothConnected,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        strings.btnConnect,
                                        maxLines = 1,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                // Compact Live Telemetry Strip (Battery + Signal)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Default.BatteryChargingFull,
                                    contentDescription = null,
                                    tint = EmeraldPrimary,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = strings.watchBattery,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(
                                text = batteryLevel?.let { "$it%" } ?: "--%",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        SmoothProgressBar(
                            progress = ((batteryLevel ?: 0).coerceIn(0, 100)) / 100f,
                            color = EmeraldPrimary,
                            trackColor = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(5.dp)
                                .clip(RoundedCornerShape(4.dp))
                        )
                    }

                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Default.SignalCellularAlt,
                                    contentDescription = null,
                                    tint = CyanSecondary,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = strings.signalRssi,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(
                                text = rssi?.let { "$it dBm" } ?: "--",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        val quality = when {
                            rssi == null -> strings.signalUnknown
                            rssi >= -65 -> strings.signalStrong
                            rssi >= -82 -> strings.signalMedium
                            else -> strings.signalWeak
                        }
                        Text(
                            text = quality,
                            style = MaterialTheme.typography.labelSmall,
                            color = CyanSecondary,
                            maxLines = 1
                        )
                    }
                }

                if (connectionState == ConnectionState.DISCONNECTED) {
                    Text(
                        text = strings.tapToConnectHint,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // Health Overview Header + Animated Sync Button
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                Text(
                    text = strings.healthOverview,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                val syncTimeLabel = if (healthSnapshot.updatedAtMs > 0L) {
                    val formatted = SimpleDateFormat("dd MMM, HH:mm", Locale.getDefault())
                        .format(Date(healthSnapshot.updatedAtMs))
                    "${strings.lastSyncedPrefix}: $formatted"
                } else {
                    strings.notSyncedYet
                }
                Text(
                    text = syncTimeLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            BouncyButton(
                onClick = onSyncHealthClick,
                enabled = connectionState == ConnectionState.CONNECTED && gloryChannelReady && !isSyncingHealth,
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = CyanSecondary,
                    contentColor = Color.Black,
                    disabledContainerColor = if (isSyncingHealth) CyanSecondary.copy(alpha = 0.72f) else MaterialTheme.colorScheme.surfaceVariant,
                    disabledContentColor = if (isSyncingHealth) Color.Black else MaterialTheme.colorScheme.onSurfaceVariant
                ),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
            ) {
                SpinningIcon(
                    imageVector = Icons.Default.Sync,
                    contentDescription = null,
                    isSpinning = isSyncingHealth,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = if (isSyncingHealth) strings.syncingHealth else strings.btnSyncHealth,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
            }
        }

        // 2x2 Health Metric Grid
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            val numberFmt = NumberFormat.getIntegerInstance(Locale.US)
            val currentSteps = healthSnapshot.steps
            val stepsText = currentSteps?.let { numberFmt.format(it) } ?: "--"
            val safeGoal = dailyStepGoal.coerceAtLeast(1)
            val goalPct = if (currentSteps != null) {
                ((currentSteps * 100) / safeGoal).coerceAtMost(999)
            } else {
                0
            }
            val goalFraction = if (currentSteps != null) {
                (currentSteps.toFloat() / safeGoal.toFloat()).coerceIn(0f, 1f)
            } else {
                0f
            }
            val goalShort = if (safeGoal % 1000 == 0) "${safeGoal / 1000}K" else numberFmt.format(safeGoal)
            val stepsSub = "${strings.stepGoalShortPrefix} $goalShort ($goalPct%)"

            HealthMetricCard(
                modifier = Modifier.weight(1f),
                icon = Icons.Default.DirectionsWalk,
                iconTint = EmeraldPrimary,
                title = strings.steps,
                value = stepsText,
                subtitle = stepsSub,
                progress = goalFraction
            )

            val hrText = healthSnapshot.heartRateBpm?.toString() ?: "--"
            HealthMetricCard(
                modifier = Modifier.weight(1f),
                icon = Icons.Default.Favorite,
                iconTint = Color(0xFFF43F5E),
                title = strings.heartRate,
                value = hrText,
                subtitle = strings.bpmUnit
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            val spo2Text = healthSnapshot.spo2Percent?.let { "$it%" } ?: "--%"
            HealthMetricCard(
                modifier = Modifier.weight(1f),
                icon = Icons.Default.WaterDrop,
                iconTint = CyanSecondary,
                title = strings.spo2,
                value = spo2Text,
                subtitle = strings.spo2Subtitle
            )

            val sleepText = healthSnapshot.sleepMinutes?.let { mins ->
                val h = mins / 60
                val m = mins % 60
                "${h}j ${m}m"
            } ?: "--"
            HealthMetricCard(
                modifier = Modifier.weight(1f),
                icon = Icons.Default.NightsStay,
                iconTint = Color(0xFF818CF8),
                title = strings.sleep,
                value = sleepText,
                subtitle = strings.sleepSubtitle
            )
        }

        // 7-Day Health History Card
        HealthHistoryCard(
            strings = strings,
            history = healthHistory,
            onExportCsvClick = {
                val allRecords = onGetAllHealthHistory()
                if (allRecords.isEmpty()) {
                    Toast.makeText(context, strings.csvNoDataMsg, Toast.LENGTH_SHORT).show()
                } else {
                    val fileName = exportHealthHistoryToCsv(context, allRecords)
                    val msg = if (fileName != null) {
                        "${strings.csvExportedMsg} $fileName"
                    } else {
                        strings.csvExportFailedMsg
                    }
                    Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                }
            }
        )
    }
}

@Composable
private fun HealthHistoryCard(
    strings: AppStrings,
    history: List<HealthSnapshot>,
    onExportCsvClick: () -> Unit
) {
    val todayKey = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
    val maxSteps = (history.mapNotNull { it.steps }.maxOrNull() ?: 0).coerceAtLeast(1)

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize(spring(stiffness = Spring.StiffnessMediumLow)),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Default.History,
                        contentDescription = null,
                        tint = EmeraldPrimary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = strings.healthHistoryTitle,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                }

                BouncyOutlinedButton(
                    onClick = onExportCsvClick,
                    enabled = history.isNotEmpty(),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.FileDownload,
                        contentDescription = null,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(strings.exportCsvBtn, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                }
            }

            if (history.isEmpty()) {
                Text(
                    text = strings.noHistoryYet,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                history.forEachIndexed { index, item ->
                    val displayDate = if (item.dateKey == todayKey) {
                        "${strings.todayLabel} (${formatShortDate(item.dateKey)})"
                    } else {
                        formatShortDate(item.dateKey)
                    }
                    val stepCount = item.steps ?: 0
                    val stepFraction = if (item.steps != null) {
                        (stepCount.toFloat() / maxSteps.toFloat()).coerceIn(0.04f, 1f)
                    } else {
                        0f
                    }
                    val stepsStr = item.steps?.let {
                        NumberFormat.getIntegerInstance(Locale.US).format(it)
                    } ?: "--"
                    val hrStr = item.heartRateBpm?.let { "$it BPM" } ?: "--"
                    val spo2Str = item.spo2Percent?.let { "$it%" } ?: "--"
                    val sleepStr = item.sleepMinutes?.let { "${it / 60}j ${it % 60}m" } ?: "--"

                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = displayDate,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "$stepsStr ${strings.stepsUnit}",
                                style = MaterialTheme.typography.labelMedium,
                                color = EmeraldPrimary,
                                fontWeight = FontWeight.Bold
                            )
                        }

                        SmoothProgressBar(
                            progress = stepFraction,
                            color = EmeraldPrimary,
                            trackColor = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(5.dp)
                                .clip(RoundedCornerShape(4.dp))
                        )

                        Text(
                            text = "♥ $hrStr  •  SpO2 $spo2Str  •  ☾ $sleepStr",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    if (index < history.lastIndex) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                }
            }
        }
    }
}

private fun exportHealthHistoryToCsv(context: Context, records: List<HealthSnapshot>): String? {
    val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
    val fileName = "WristPulse_Health_$stamp.csv"
    val timeFmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)

    val sb = StringBuilder()
    sb.appendLine("date,steps,heart_rate_bpm,spo2_percent,sleep_minutes,firmware,updated_at")
    records.forEach { item ->
        val updatedStr = if (item.updatedAtMs > 0L) timeFmt.format(Date(item.updatedAtMs)) else ""
        sb.appendLine(
            listOf(
                item.dateKey,
                item.steps?.toString().orEmpty(),
                item.heartRateBpm?.toString().orEmpty(),
                item.spo2Percent?.toString().orEmpty(),
                item.sleepMinutes?.toString().orEmpty(),
                item.firmwareVersion.orEmpty().replace(",", " "),
                updatedStr
            ).joinToString(",")
        )
    }
    val content = sb.toString()

    return try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, "text/csv")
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

private fun formatShortDate(dateKey: String): String {
    return try {
        val parsed = SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(dateKey)
        if (parsed != null) {
            SimpleDateFormat("dd MMM", Locale.getDefault()).format(parsed)
        } else {
            dateKey
        }
    } catch (_: Exception) {
        dateKey
    }
}

@Composable
private fun HealthMetricCard(
    modifier: Modifier,
    icon: ImageVector,
    iconTint: Color,
    title: String,
    value: String,
    subtitle: String,
    progress: Float? = null
) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            AnimatedContent(
                targetState = value,
                transitionSpec = {
                    fadeIn(tween(240)) togetherWith fadeOut(tween(150))
                },
                label = "metric_value_anim"
            ) { animatedVal ->
                Text(
                    text = animatedVal,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
            }
            if (progress != null) {
                Spacer(modifier = Modifier.height(6.dp))
                SmoothProgressBar(
                    progress = progress,
                    color = iconTint,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(RoundedCornerShape(4.dp))
                )
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun WarningBanner(
    text: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = WarningAmber.copy(alpha = 0.14f))
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Warning, contentDescription = null, tint = WarningAmber, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(text = text, style = MaterialTheme.typography.bodySmall)
            }
            if (actionLabel != null && onAction != null) {
                Spacer(modifier = Modifier.height(8.dp))
                BouncyButton(
                    onClick = onAction,
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = WarningAmber)
                ) {
                    Text(actionLabel, color = Color.Black, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}
