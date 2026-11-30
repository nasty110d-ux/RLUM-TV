package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.MonitorHeart
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.playback.ManagedProviderState
import com.example.data.playback.NxshaNetworkConfig
import com.example.data.playback.NxshaProvider
import com.example.data.playback.PlaybackProvider
import com.example.data.playback.ProviderAvailabilityStatus
import com.example.data.playback.ProviderCategory
import com.example.data.playback.ProviderCompatibilityStatus
import com.example.domain.provider.ProviderHealthCheck
import com.example.domain.provider.ProviderHealthStatus
import com.example.ui.theme.CardSurface
import com.example.ui.theme.DeepSurface
import com.example.ui.theme.ErrorCrimson
import com.example.ui.theme.LumAmber
import com.example.ui.theme.LumGold
import com.example.ui.theme.LumYellow
import com.example.ui.theme.SubtleBorder
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Clean Nxsha-Only Stream & Embed Health Dashboard.
 *
 * Strictly configures **Nxsha (`https://nxsha.space`)** for streaming & downloads,
 * synced server routing (`?server=...` & `?one_server=true`), download button visibility
 * (`?disable_dl_button=true`), and displays metadata-only catalog sources separately.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProviderSettingsSheet(
    providers: List<ManagedProviderState>,
    preferredProviderId: String = NxshaProvider.PROVIDER_ID,
    preferredNxshaServer: String = "",
    nxshaOneServerOnly: Boolean = false,
    nxshaDisableDownloadButton: Boolean = false,
    nxshaDisableAppAd: Boolean = true,
    syncedServerNames: List<String> = emptyList(),
    healthChecks: Map<String, ProviderHealthCheck> = emptyMap(),
    isCheckingHealth: Boolean,
    onSelectPreferredProvider: (String) -> Unit = {},
    onSelectPreferredNxshaServer: (String) -> Unit = {},
    onToggleNxshaOneServerOnly: (Boolean) -> Unit = {},
    onToggleNxshaDisableDownloadButton: (Boolean) -> Unit = {},
    onToggleNxshaDisableAppAd: (Boolean) -> Unit = {},
    onRunHealthCheck: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var showDiagnostics by remember { mutableStateOf(false) }

    val playbackProviders = remember(providers) {
        providers.filter { it.compatibilityStatus.isStreamableInApp }
    }
    val metadataServices = remember(providers) {
        providers.filter { it.compatibilityStatus == ProviderCompatibilityStatus.METADATA_ONLY }
    }
    val availableServers = remember(syncedServerNames) {
        (syncedServerNames + PlaybackProvider.DEFAULT_NXSHA_SERVERS)
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = DeepSurface,
        contentColor = TextPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.86f)
                .padding(horizontal = 18.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (showDiagnostics) "Nxsha Diagnostics" else "Nxsha Stream Engine",
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.ExtraBold),
                        color = TextPrimary
                    )
                    Text(
                        text = "nxsha.space · Exclusive Streaming & Downloads",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }

                OutlinedButton(
                    onClick = { showDiagnostics = !showDiagnostics },
                    shape = CircleShape,
                    border = BorderStroke(1.dp, SubtleBorder),
                    modifier = Modifier
                        .defaultMinSize(minHeight = 40.dp)
                        .testTag("provider_diagnostics_toggle_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MonitorHeart,
                        contentDescription = null,
                        tint = if (showDiagnostics) LumYellow else LumGold,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (showDiagnostics) "Simple" else "Details",
                        style = MaterialTheme.typography.labelMedium,
                        color = TextPrimary
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Preferred Nxsha Server Selector
            Text(
                text = "Default Nxsha Server",
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                color = LumYellow
            )
            Spacer(modifier = Modifier.height(6.dp))
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.testTag("nxsha_server_picker_row")
            ) {
                item(key = "nxsha_srv_auto") {
                    val selected = preferredNxshaServer.isBlank()
                    Surface(
                        onClick = {
                            onSelectPreferredProvider(NxshaProvider.PROVIDER_ID)
                            onSelectPreferredNxshaServer("")
                        },
                        shape = CircleShape,
                        color = if (selected) LumGold else CardSurface,
                        border = if (selected) null else BorderStroke(1.dp, SubtleBorder),
                        modifier = Modifier
                            .defaultMinSize(minHeight = 42.dp)
                            .testTag("nxsha_server_chip_auto")
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp)
                        ) {
                            Text(
                                text = "Auto (Nxsha Smart)",
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.Medium
                                ),
                                color = if (selected) Color.White else TextPrimary
                            )
                        }
                    }
                }
                items(availableServers, key = { it }) { srvName ->
                    val selected = preferredNxshaServer.equals(srvName, ignoreCase = true)
                    Surface(
                        onClick = {
                            onSelectPreferredProvider(NxshaProvider.PROVIDER_ID)
                            onSelectPreferredNxshaServer(srvName)
                        },
                        shape = CircleShape,
                        color = if (selected) LumGold else CardSurface,
                        border = if (selected) null else BorderStroke(1.dp, SubtleBorder),
                        modifier = Modifier
                            .defaultMinSize(minHeight = 42.dp)
                            .testTag("nxsha_server_chip_$srvName")
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp)
                        ) {
                            Text(
                                text = srvName,
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.Medium
                                ),
                                color = if (selected) Color.White else TextPrimary
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            Button(
                onClick = onRunHealthCheck,
                enabled = !isCheckingHealth,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = LumGold,
                    contentColor = Color.White
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp)
                    .testTag("provider_run_health_check_button")
            ) {
                if (isCheckingHealth) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        color = Color.White,
                        strokeWidth = 2.dp
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Syncing Nxsha Servers...", fontWeight = FontWeight.Bold)
                } else {
                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Sync & Check Nxsha Status", fontWeight = FontWeight.Bold)
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(bottom = 24.dp)
            ) {
                items(playbackProviders, key = { it.id }) { provider ->
                    NxshaProviderStatusCard(
                        provider = provider,
                        healthCheck = healthChecks[provider.id],
                        showDiagnostics = showDiagnostics
                    )
                }

                item(key = "nxsha_embed_options_card") {
                    Surface(
                        color = CardSurface,
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, SubtleBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            NxshaParamSwitchRow(
                                title = "Lock to Selected Server (one_server)",
                                subtitle = "Use only your chosen Nxsha server instead of showing switchers",
                                checked = nxshaOneServerOnly && preferredNxshaServer.isNotBlank(),
                                enabled = preferredNxshaServer.isNotBlank(),
                                onCheckedChange = onToggleNxshaOneServerOnly,
                                testTag = "nxsha_one_server_switch"
                            )
                            NxshaParamSwitchRow(
                                title = "Show Nxsha Download Button",
                                subtitle = "Keep Nxsha's in-player download option enabled",
                                checked = !nxshaDisableDownloadButton,
                                enabled = true,
                                onCheckedChange = { show -> onToggleNxshaDisableDownloadButton(!show) },
                                testTag = "nxsha_dl_button_switch"
                            )
                            NxshaParamSwitchRow(
                                title = "Disable App Ad Banner",
                                subtitle = "Passes disable_app_ad=true cleanly to Nxsha embed",
                                checked = nxshaDisableAppAd,
                                enabled = true,
                                onCheckedChange = onToggleNxshaDisableAppAd,
                                testTag = "nxsha_disable_ad_switch"
                            )
                        }
                    }
                }

                if (metadataServices.isNotEmpty()) {
                    item(key = "metadata_services_header") {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Catalog & Metadata (Not Used for Playback)",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                            color = TextSecondary
                        )
                    }
                    items(metadataServices, key = { it.id }) { service ->
                        MetadataOnlyServiceRow(service)
                    }
                }
            }
        }
    }
}

@Composable
private fun NxshaParamSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                color = if (enabled) TextPrimary else TextSecondary
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary
            )
        }
        Switch(
            checked = checked,
            enabled = enabled,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = LumGold,
                uncheckedThumbColor = TextSecondary,
                uncheckedTrackColor = DeepSurface,
                uncheckedBorderColor = SubtleBorder
            ),
            modifier = Modifier.testTag(testTag)
        )
    }
}

@Composable
private fun NxshaProviderStatusCard(
    provider: ManagedProviderState,
    healthCheck: ProviderHealthCheck?,
    showDiagnostics: Boolean
) {
    val timeFormatter = remember { SimpleDateFormat("HH:mm:ss", Locale.US) }

    val (statusLabel, statusColor) = when (healthCheck?.status) {
        ProviderHealthStatus.HEALTHY -> {
            val ms = healthCheck.latencyMs.takeIf { it > 0L }?.let { " · ${it}ms" }.orEmpty()
            "Online$ms" to SuccessGreen
        }
        ProviderHealthStatus.SLOW -> {
            val ms = healthCheck.latencyMs.takeIf { it > 0L }?.let { " · ${it}ms" }.orEmpty()
            "Slow$ms" to LumAmber
        }
        ProviderHealthStatus.DEGRADED -> "Degraded" to LumAmber
        ProviderHealthStatus.UNAVAILABLE -> "Unavailable" to ErrorCrimson
        ProviderHealthStatus.UNCHECKED, null -> {
            when (provider.availabilityStatus) {
                ProviderAvailabilityStatus.HEALTHY -> "Online" to SuccessGreen
                ProviderAvailabilityStatus.SLOW -> "Slow" to LumAmber
                ProviderAvailabilityStatus.DEGRADED -> "Degraded" to LumAmber
                ProviderAvailabilityStatus.OFFLINE -> "Unavailable" to ErrorCrimson
                ProviderAvailabilityStatus.UNCHECKED -> "Not Checked" to TextSecondary
            }
        }
    }

    val statusMessage = healthCheck?.message?.takeIf { it.isNotBlank() }
        ?: provider.lastError?.takeIf { it.isNotBlank() }
        ?: provider.sharedUpstreamNote.orEmpty()

    Surface(
        color = CardSurface,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, LumGold.copy(alpha = 0.55f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("provider_card_${provider.id}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(statusColor)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = provider.name,
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Surface(
                            color = LumGold.copy(alpha = 0.18f),
                            shape = CircleShape
                        ) {
                            Text(
                                text = "Exclusive",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = LumGold,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = buildList {
                            if (provider.supportsMovies) add("Movies")
                            if (provider.supportsTv) add("Series")
                            if (ProviderCategory.ANIME in provider.categories) add("Anime")
                            if (provider.availableQualities.isNotEmpty()) {
                                add(provider.availableQualities.joinToString("/"))
                            }
                        }.joinToString(" · "),
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = when (statusColor) {
                        SuccessGreen -> Icons.Rounded.CheckCircle
                        ErrorCrimson -> Icons.Rounded.ErrorOutline
                        else -> Icons.Rounded.Dns
                    },
                    contentDescription = null,
                    tint = statusColor,
                    modifier = Modifier.size(15.dp)
                )
                Text(
                    text = statusLabel,
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                    color = statusColor
                )
                if (statusMessage.isNotBlank()) {
                    Text(
                        text = "· $statusMessage",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            if (showDiagnostics) {
                val checkedMs = healthCheck?.checkedAtMs ?: provider.lastSuccessMs
                val checkedLabel = if (checkedMs > 0L) timeFormatter.format(Date(checkedMs)) else "Not checked"
                Surface(
                    color = DeepSurface,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, SubtleBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Text(
                            text = "Base URL: ${NxshaNetworkConfig.BASE_URL} · ID: ${provider.id}",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary
                        )
                        Text(
                            text = "Last Check: $checkedLabel · Priority: Hindi > Eng > Default Audio (480p+)",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MetadataOnlyServiceRow(service: ManagedProviderState) {
    Surface(
        color = CardSurface.copy(alpha = 0.72f),
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, SubtleBorder),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("metadata_service_${service.id}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Info,
                contentDescription = null,
                tint = TextSecondary,
                modifier = Modifier.size(18.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = service.name,
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "Metadata / Subtitles Only",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary
                )
            }
            Surface(
                shape = CircleShape,
                color = DeepSurface,
                border = BorderStroke(1.dp, SubtleBorder)
            ) {
                Text(
                    text = "Metadata",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                )
            }
        }
    }
}
