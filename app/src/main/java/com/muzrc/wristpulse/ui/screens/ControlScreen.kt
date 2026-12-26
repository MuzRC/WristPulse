package com.muzrc.wristpulse.ui.screens

import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.Autorenew
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.Vibration
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.muzrc.wristpulse.i18n.AppStrings
import com.muzrc.wristpulse.ui.components.AnimatedExpandChevron
import com.muzrc.wristpulse.ui.components.BouncyButton
import com.muzrc.wristpulse.ui.components.BouncyFilterChip
import com.muzrc.wristpulse.ui.components.BouncyOutlinedButton
import com.muzrc.wristpulse.ui.components.PulsingStatusDot
import com.muzrc.wristpulse.ui.components.TriggerSpinIcon
import com.muzrc.wristpulse.ui.components.WiggleIcon
import com.muzrc.wristpulse.ui.theme.CyanSecondary
import com.muzrc.wristpulse.ui.theme.EmeraldPrimary
import com.muzrc.wristpulse.ui.theme.WarningAmber

@Composable
fun ControlScreen(
    strings: AppStrings,
    isChannelReady: Boolean,
    keepAliveEnabled: Boolean,
    autoReconnectEnabled: Boolean,
    autoSyncIntervalMinutes: Int,
    autoSyncTimeDailyEnabled: Boolean,
    remoteBroadcastEnabled: Boolean,
    lastRxHex: String?,
    notificationListenerGranted: Boolean,
    smartNotifEnabled: Boolean,
    whatsappKeywords: String,
    phoneAlertsEnabled: Boolean,
    lowBatteryThreshold: Int,
    highTempThresholdC: Int,
    lastSmartAlert: String?,
    onFindWatchClick: () -> Unit,
    onSyncTimeClick: () -> Unit,
    onKeepAliveToggle: (Boolean) -> Unit,
    onAutoReconnectToggle: (Boolean) -> Unit,
    onAutoSyncIntervalChange: (Int) -> Unit,
    onAutoSyncTimeDailyToggle: (Boolean) -> Unit,
    onRemoteBroadcastToggle: (Boolean) -> Unit,
    onOpenNotifAccessSettings: () -> Unit,
    onSmartNotifToggle: (Boolean) -> Unit,
    onWhatsappKeywordsChange: (String) -> Unit,
    onPhoneAlertsToggle: (Boolean) -> Unit,
    onLowBatteryThresholdChange: (Int) -> Unit,
    onHighTempThresholdChange: (Int) -> Unit,
    onTestSmartAlertClick: () -> Unit
) {
    val view = LocalView.current
    var macroDroidExpanded by rememberSaveable { mutableStateOf(false) }
    var findWatchTrigger by remember { mutableIntStateOf(0) }
    var syncTimeTrigger by remember { mutableIntStateOf(0) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. Quick Actions Card
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                val pillColor by animateColorAsState(
                    targetValue = if (isChannelReady) EmeraldPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                    animationSpec = tween(260),
                    label = "channel_pill_color"
                )
                val pillBg by animateColorAsState(
                    targetValue = if (isChannelReady) EmeraldPrimary.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surfaceVariant,
                    animationSpec = tween(260),
                    label = "channel_pill_bg"
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = strings.quickActions,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(pillBg)
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        PulsingStatusDot(
                            color = pillColor,
                            active = isChannelReady,
                            size = 6.dp
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = if (isChannelReady) strings.channelReady else strings.channelNotReady,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = pillColor
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    BouncyButton(
                        onClick = {
                            findWatchTrigger++
                            onFindWatchClick()
                        },
                        enabled = isChannelReady,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = EmeraldPrimary),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp)
                    ) {
                        WiggleIcon(
                            imageVector = Icons.Default.Vibration,
                            contentDescription = null,
                            triggerKey = findWatchTrigger,
                            modifier = Modifier.size(17.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(strings.findWatch, maxLines = 1, softWrap = false, fontWeight = FontWeight.SemiBold)
                    }
                    BouncyOutlinedButton(
                        onClick = {
                            syncTimeTrigger++
                            onSyncTimeClick()
                        },
                        enabled = isChannelReady,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp)
                    ) {
                        TriggerSpinIcon(
                            imageVector = Icons.Default.AccessTime,
                            contentDescription = null,
                            triggerKey = syncTimeTrigger,
                            modifier = Modifier.size(17.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(strings.syncTime, maxLines = 1, softWrap = false)
                    }
                }
            }
        }

        // 2. Unified Connection & Sync Card
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Autorenew, contentDescription = null, tint = CyanSecondary, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = strings.connectionSyncTitle,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                }

                CompactToggleRow(
                    title = strings.keepAliveTitle,
                    subtitle = strings.keepAliveDesc,
                    checked = keepAliveEnabled,
                    onCheckedChange = onKeepAliveToggle
                )

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                CompactToggleRow(
                    title = strings.autoReconnectTitle,
                    subtitle = strings.autoReconnectDesc,
                    checked = autoReconnectEnabled,
                    onCheckedChange = onAutoReconnectToggle
                )

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                CompactToggleRow(
                    title = strings.autoSyncTimeTitle,
                    subtitle = strings.autoSyncTimeDesc,
                    checked = autoSyncTimeDailyEnabled,
                    onCheckedChange = onAutoSyncTimeDailyToggle
                )

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = strings.autoSyncIntervalLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(
                            0 to strings.autoSyncOff,
                            30 to strings.autoSync30m,
                            60 to strings.autoSync1h,
                            120 to strings.autoSync2h
                        ).forEach { (minutes, label) ->
                            BouncyFilterChip(
                                selected = autoSyncIntervalMinutes == minutes,
                                onClick = { onAutoSyncIntervalChange(minutes) },
                                label = { Text(label, maxLines = 1) }
                            )
                        }
                    }
                }
            }
        }

        // 3. Smart Notifications & Phone Alerts (Smooth Progressive Disclosure)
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
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Default.NotificationsActive,
                            contentDescription = null,
                            tint = EmeraldPrimary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = strings.smartNotifications,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    if (notificationListenerGranted) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Default.CheckCircle,
                                contentDescription = null,
                                tint = EmeraldPrimary,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = strings.notifAccessGranted,
                                style = MaterialTheme.typography.labelSmall,
                                color = EmeraldPrimary,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }

                if (!notificationListenerGranted) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(WarningAmber.copy(alpha = 0.12f))
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                Icons.Default.ErrorOutline,
                                contentDescription = null,
                                tint = WarningAmber,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "${strings.notifAccessLabel}: ${strings.notifAccessMissing}",
                                style = MaterialTheme.typography.labelSmall,
                                color = WarningAmber,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        TextButton(
                            onClick = {
                                runCatching { view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK) }
                                onOpenNotifAccessSettings()
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Text(strings.openNotifAccessBtn, fontWeight = FontWeight.Bold, maxLines = 1)
                        }
                    }
                }

                CompactToggleRow(
                    title = strings.whatsappFilterTitle,
                    subtitle = strings.whatsappFilterDesc,
                    checked = smartNotifEnabled,
                    onCheckedChange = onSmartNotifToggle
                )

                AnimatedVisibility(
                    visible = smartNotifEnabled,
                    enter = fadeIn(tween(220)) + expandVertically(tween(240)),
                    exit = fadeOut(tween(160)) + shrinkVertically(tween(200))
                ) {
                    OutlinedTextField(
                        value = whatsappKeywords,
                        onValueChange = onWhatsappKeywordsChange,
                        label = { Text(strings.whatsappKeywordsLabel) },
                        placeholder = { Text(strings.whatsappKeywordsHint, style = MaterialTheme.typography.bodySmall) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        textStyle = MaterialTheme.typography.bodySmall
                    )
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                CompactToggleRow(
                    title = strings.phoneAlertsTitle,
                    subtitle = strings.phoneAlertsDesc,
                    checked = phoneAlertsEnabled,
                    onCheckedChange = onPhoneAlertsToggle
                )

                AnimatedVisibility(
                    visible = phoneAlertsEnabled,
                    enter = fadeIn(tween(220)) + expandVertically(tween(240)),
                    exit = fadeOut(tween(160)) + shrinkVertically(tween(200))
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = strings.lowBatteryLimitLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf(15, 20, 25).forEach { pct ->
                                    BouncyFilterChip(
                                        selected = lowBatteryThreshold == pct,
                                        onClick = { onLowBatteryThresholdChange(pct) },
                                        label = { Text("$pct%", maxLines = 1) }
                                    )
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = strings.highTempLimitLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf(40, 42, 45).forEach { temp ->
                                    BouncyFilterChip(
                                        selected = highTempThresholdC == temp,
                                        onClick = { onHighTempThresholdChange(temp) },
                                        label = { Text("${temp}°C", maxLines = 1) }
                                    )
                                }
                            }
                        }
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(
                            text = strings.lastAlertLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = CyanSecondary
                        )
                        Text(
                            text = lastSmartAlert ?: strings.noAlertYet,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    BouncyOutlinedButton(
                        onClick = onTestSmartAlertClick,
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Icon(Icons.Default.Send, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(strings.testAlertBtn, style = MaterialTheme.typography.labelMedium, maxLines = 1)
                    }
                }
            }
        }

        // 4. Collapsible MacroDroid Card
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .animateContentSize(spring(stiffness = Spring.StiffnessMediumLow)),
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable {
                            runCatching { view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK) }
                            macroDroidExpanded = !macroDroidExpanded
                        }
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        Icon(
                            Icons.Default.TouchApp,
                            contentDescription = null,
                            tint = CyanSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = strings.remoteTrigger,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = if (remoteBroadcastEnabled) strings.statusActive else strings.statusOff,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (remoteBroadcastEnabled) EmeraldPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        AnimatedExpandChevron(
                            expanded = macroDroidExpanded,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                AnimatedVisibility(
                    visible = macroDroidExpanded,
                    enter = fadeIn(tween(220)) + expandVertically(tween(240)),
                    exit = fadeOut(tween(160)) + shrinkVertically(tween(200))
                ) {
                    Column(
                        modifier = Modifier.padding(top = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        CompactToggleRow(
                            title = strings.remoteTrigger,
                            subtitle = strings.remoteTriggerDesc,
                            checked = remoteBroadcastEnabled,
                            onCheckedChange = onRemoteBroadcastToggle
                        )
                        Text(
                            text = "${strings.lastRxLabel} ${lastRxHex ?: strings.noRxYet}",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = CyanSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CompactToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val view = LocalView.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = { newVal ->
                runCatching { view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK) }
                onCheckedChange(newVal)
            }
        )
    }
}
