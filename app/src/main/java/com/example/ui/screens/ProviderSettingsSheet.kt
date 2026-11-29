package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.MonitorHeart
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.playback.ApiHubManager
import com.example.data.playback.ManagedProviderState
import com.example.data.playback.ProviderAvailabilityStatus
import com.example.data.playback.ProviderCategory
import com.example.data.playback.ProviderCompatibilityStatus
import com.example.data.playback.ProviderGroup
import com.example.data.playback.ProviderRegistry
import com.example.domain.provider.NxshaProvider
import com.example.model.ProviderHubState
import com.example.model.RepoSyncStatus
import com.example.ui.theme.CardSurface
import com.example.ui.theme.DeepSurface
import com.example.ui.theme.ErrorCrimson
import com.example.ui.theme.LumAmber
import com.example.ui.theme.LumGold
import com.example.ui.theme.LumYellow
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.SubtleBorder
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class ProviderFilterTab(val label: String) {
    ALL("All Providers"),
    ENABLED("Enabled"),
    MOVIES("Movies"),
    WEB_SERIES("Web Series"),
    ANIME("Anime"),
    STATUS("Provider Status")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProviderSettingsSheet(
    providers: List<ManagedProviderState>,
    hubs: List<ProviderHubState>,
    isSyncing: Boolean,
    isProbing: Boolean,
    onToggleProvider: (String, Boolean) -> Unit,
    onToggleHub: (String, Boolean) -> Unit,
    onSyncAll: () -> Unit,
    onProbeAll: () -> Unit,
    onAddHub: (name: String, url: String) -> Unit,
    onRemoveHub: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var selectedTab by remember { mutableStateOf(ProviderFilterTab.ALL) }
    var searchQuery by remember { mutableStateOf("") }
    var showAdvancedDiagnostics by remember { mutableStateOf(false) }
    var showAddRepoDialog by remember { mutableStateOf(false) }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val filteredProviders = remember(providers, selectedTab, searchQuery) {
        val q = searchQuery.trim().lowercase(Locale.US)
        providers.filter { p ->
            val tabMatch = when (selectedTab) {
                ProviderFilterTab.ALL -> true
                ProviderFilterTab.ENABLED -> p.enabled
                ProviderFilterTab.MOVIES -> ProviderCategory.MOVIES in p.categories
                ProviderFilterTab.WEB_SERIES -> ProviderCategory.WEB_SERIES in p.categories
                ProviderFilterTab.ANIME -> ProviderCategory.ANIME in p.categories
                ProviderFilterTab.STATUS -> true
            }
            val queryMatch = q.isEmpty() ||
                p.name.lowercase(Locale.US).contains(q) ||
                p.group.label.lowercase(Locale.US).contains(q) ||
                (p.repoSourceName?.lowercase(Locale.US)?.contains(q) == true)
            tabMatch && queryMatch
        }
    }

    val groupedProviders = remember(filteredProviders) {
        ProviderGroup.entries.mapNotNull { group ->
            val items = filteredProviders.filter { it.group == group }
            if (items.isEmpty()) null else group to items
        }
    }

    val enabledCount = remember(providers) { providers.count { it.enabled } }
    val syncedHubCount = remember(hubs) { hubs.count { it.syncStatus == RepoSyncStatus.SYNCED } }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = DeepSurface,
        contentColor = TextPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.88f)
                .padding(horizontal = 18.dp)
        ) {
            // Top Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (showAdvancedDiagnostics) "Provider Health Dashboard" else "Provider Settings",
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.ExtraBold),
                        color = TextPrimary
                    )
                    Text(
                        text = if (showAdvancedDiagnostics) {
                            "Live telemetry · ${providers.size} registered · $syncedHubCount/${hubs.size} hubs synced"
                        } else {
                            "$enabledCount active · $syncedHubCount/${hubs.size} free API hubs synced"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    IconButton(
                        onClick = { showAddRepoDialog = true },
                        modifier = Modifier.testTag("provider_add_repo_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = "Add API Hub",
                            tint = LumGold
                        )
                    }
                    IconButton(
                        onClick = {
                            onSyncAll()
                            onProbeAll()
                        },
                        enabled = !isSyncing && !isProbing,
                        modifier = Modifier.testTag("provider_refresh_all_button")
                    ) {
                        if (isSyncing || isProbing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                color = LumGold,
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = "Refresh providers",
                                tint = LumGold
                            )
                        }
                    }
                    IconButton(
                        onClick = { showAdvancedDiagnostics = !showAdvancedDiagnostics },
                        modifier = Modifier.testTag("provider_diagnostics_toggle_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MonitorHeart,
                            contentDescription = "Advanced Diagnostics",
                            tint = if (showAdvancedDiagnostics) LumYellow else TextSecondary
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            if (showAdvancedDiagnostics) {
                AdvancedDiagnosticsView(
                    providers = providers,
                    isChecking = isSyncing || isProbing,
                    onRunHealthCheck = {
                        onSyncAll()
                        onProbeAll()
                    },
                    onBackToSimple = { showAdvancedDiagnostics = false }
                )
            } else {
                // Search Providers bar
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Search providers...", color = TextSecondary) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = "Search providers",
                            tint = TextSecondary
                        )
                    },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Clear search",
                                    tint = TextSecondary
                                )
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = LumGold,
                        unfocusedBorderColor = SubtleBorder,
                        focusedContainerColor = CardSurface,
                        unfocusedContainerColor = CardSurface,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("provider_search_input")
                )

                Spacer(modifier = Modifier.height(10.dp))

                // Filter tabs: All Providers, Enabled, Movies, Web Series, Anime, Provider Status
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(end = 8.dp)
                ) {
                    items(ProviderFilterTab.entries, key = { it.name }) { tab ->
                        val selected = selectedTab == tab
                        Surface(
                            onClick = { selectedTab = tab },
                            shape = CircleShape,
                            color = if (selected) LumGold else CardSurface,
                            border = if (selected) null else BorderStroke(1.dp, SubtleBorder),
                            modifier = Modifier.testTag("provider_tab_${tab.name.lowercase()}")
                        ) {
                            Text(
                                text = tab.label,
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.Medium
                                ),
                                color = if (selected) Color.White else TextPrimary,
                                modifier = Modifier.padding(horizontal = 13.dp, vertical = 8.dp),
                                maxLines = 1
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                if (selectedTab == ProviderFilterTab.STATUS) {
                    ApiHubStatusList(
                        hubs = hubs,
                        onToggleHub = onToggleHub,
                        onAddHubClick = { showAddRepoDialog = true },
                        onRemoveHub = onRemoveHub,
                        onOpenDiagnostics = { showAdvancedDiagnostics = true }
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(bottom = 22.dp)
                    ) {
                        item(key = "nxsha_primary_engine_card") {
                            val nxshaProvider = providers.firstOrNull {
                                it.id.contains(NxshaProvider.PROVIDER_ID, ignoreCase = true)
                            }
                            NxshaPrimaryEngineCard(
                                providerState = nxshaProvider,
                                isChecking = isSyncing || isProbing,
                                onRunHealthCheck = {
                                    onSyncAll()
                                    onProbeAll()
                                }
                            )
                        }
                        if (groupedProviders.isEmpty()) {
                            item {
                                Surface(
                                    color = CardSurface,
                                    shape = RoundedCornerShape(14.dp),
                                    border = BorderStroke(1.dp, SubtleBorder),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = "No providers match your current filter.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = TextSecondary,
                                        modifier = Modifier.padding(18.dp)
                                    )
                                }
                            }
                        } else {
                            groupedProviders.forEach { (group, groupItems) ->
                                item(key = "hdr_${group.name}") {
                                    Text(
                                        text = "${group.label} (${groupItems.size})",
                                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                        color = LumYellow,
                                        modifier = Modifier.padding(top = 4.dp, bottom = 2.dp)
                                    )
                                }
                                items(groupItems, key = { it.id }) { provider ->
                                    SimpleProviderCard(
                                        provider = provider,
                                        onToggle = { enabled -> onToggleProvider(provider.id, enabled) }
                                    )
                                }
                            }
                        }

                        item(key = "open_advanced_diagnostics_footer") {
                            Spacer(modifier = Modifier.height(4.dp))
                            OutlinedButton(
                                onClick = { showAdvancedDiagnostics = true },
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, SubtleBorder),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("open_advanced_diagnostics_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.MonitorHeart,
                                    contentDescription = null,
                                    tint = LumGold,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "Advanced Diagnostics",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = TextPrimary
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddRepoDialog) {
        AddApiHubDialog(
            onDismiss = { showAddRepoDialog = false },
            onConfirm = { name, url ->
                showAddRepoDialog = false
                onAddHub(name, url)
            }
        )
    }
}

@Composable
private fun SimpleProviderCard(
    provider: ManagedProviderState,
    onToggle: (Boolean) -> Unit
) {
    val isMetadataOnly = provider.compatibilityStatus == ProviderCompatibilityStatus.METADATA_ONLY
    val isCompatible = provider.compatibilityStatus.isStreamableInApp
    val (statusLabel, statusColor) = when {
        isMetadataOnly -> "Metadata / Subtitles Only" to LumYellow
        !isCompatible && provider.compatibilityStatus == ProviderCompatibilityStatus.NOT_FOUND_IN_MANIFEST ->
            "Unavailable" to TextSecondary
        !isCompatible ->
            "Pending API Sync" to TextSecondary
        provider.availabilityStatus == ProviderAvailabilityStatus.HEALTHY ->
            "Healthy" to SuccessGreen
        provider.availabilityStatus == ProviderAvailabilityStatus.SLOW ->
            "Slow" to LumAmber
        provider.availabilityStatus == ProviderAvailabilityStatus.OFFLINE ->
            "Offline" to ErrorCrimson
        provider.availabilityStatus == ProviderAvailabilityStatus.DEGRADED ->
            "Degraded" to LumAmber
        else ->
            "Not Checked" to TextSecondary
    }
    val typeBadges = buildList {
        if (provider.supportsMovies) add("Movies")
        if (provider.supportsTv) add("TV")
        if (ProviderCategory.ANIME in provider.categories) add("Anime")
    }.joinToString(" · ")
    val detailsLine = buildList {
        if (provider.supportedLanguages.isNotEmpty()) {
            add("Audio: ${provider.supportedLanguages.take(3).joinToString(", ")}")
        }
        if (provider.availableQualities.isNotEmpty()) {
            add(provider.availableQualities.joinToString("/"))
        }
        if (provider.supportedSubtitles.isNotEmpty() && isCompatible) {
            add("Subs: hi/en")
        }
    }.joinToString(" · ")

    Surface(
        color = CardSurface,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(
            width = 1.dp,
            color = if (provider.enabled && isCompatible) LumGold.copy(alpha = 0.45f) else SubtleBorder
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("provider_card_${provider.id}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(statusColor)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = provider.name,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(3.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = typeBadges.ifBlank { provider.categories.joinToString(" · ") { it.label } },
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "• $statusLabel",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = statusColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (detailsLine.isNotBlank()) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = detailsLine,
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary.copy(alpha = 0.85f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (!provider.sharedUpstreamNote.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = provider.sharedUpstreamNote,
                        style = MaterialTheme.typography.labelSmall,
                        color = LumAmber,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (isCompatible || provider.id == "watchmode_ott") {
                Switch(
                    checked = provider.enabled,
                    onCheckedChange = onToggle,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = LumGold,
                        uncheckedThumbColor = TextSecondary,
                        uncheckedTrackColor = DeepSurface,
                        uncheckedBorderColor = SubtleBorder
                    ),
                    modifier = Modifier.testTag("provider_switch_${provider.id}")
                )
            } else {
                Surface(
                    shape = CircleShape,
                    color = DeepSurface,
                    border = BorderStroke(1.dp, SubtleBorder)
                ) {
                    Text(
                        text = if (isMetadataOnly) "Metadata" else "Info Only",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun ApiHubStatusList(
    hubs: List<ProviderHubState>,
    onToggleHub: (String, Boolean) -> Unit,
    onAddHubClick: () -> Unit,
    onRemoveHub: (String) -> Unit,
    onOpenDiagnostics: () -> Unit
) {
    val defaultIds = remember { ApiHubManager.DEFAULT_HUBS.map { it.id }.toSet() }

    LazyColumn(
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(bottom = 22.dp)
    ) {
        item {
            Button(
                onClick = onAddHubClick,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = LumGold, contentColor = Color.White),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("status_add_repository_button")
            ) {
                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Add Free API Hub", fontWeight = FontWeight.Bold)
            }
        }
        items(hubs, key = { it.id }) { hub ->
            val (statusText, statusColor) = when (hub.syncStatus) {
                RepoSyncStatus.SYNCED -> "Synced · ${hub.totalProviders} indexed (${hub.hindiProviders} Hindi)" to SuccessGreen
                RepoSyncStatus.SYNCING -> "Syncing..." to LumYellow
                RepoSyncStatus.ERROR -> (hub.errorMessage ?: "Sync error") to ErrorCrimson
                RepoSyncStatus.IDLE -> "Not checked yet" to TextSecondary
            }
            val isCustom = hub.id !in defaultIds
            Surface(
                color = CardSurface,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, SubtleBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Dns,
                        contentDescription = null,
                        tint = if (hub.enabled) LumGold else TextSecondary,
                        modifier = Modifier.size(20.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = hub.displayName,
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = statusText,
                            style = MaterialTheme.typography.labelSmall,
                            color = statusColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (hub.latencyMs > 0L) {
                            Text(
                                text = "Response: ${hub.latencyMs}ms",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary
                            )
                        }
                    }
                    if (isCustom) {
                        IconButton(onClick = { onRemoveHub(hub.id) }) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = "Remove API hub",
                                tint = ErrorCrimson
                            )
                        }
                    }
                    Switch(
                        checked = hub.enabled,
                        onCheckedChange = { onToggleHub(hub.id, it) },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = LumGold
                        )
                    )
                }
            }
        }
        item {
            OutlinedButton(
                onClick = onOpenDiagnostics,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, SubtleBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Rounded.MonitorHeart, contentDescription = null, tint = LumGold, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Open Provider Health Dashboard", color = TextPrimary)
            }
        }
    }
}

@Composable
private fun AdvancedDiagnosticsView(
    providers: List<ManagedProviderState>,
    isChecking: Boolean,
    onRunHealthCheck: () -> Unit,
    onBackToSimple: () -> Unit
) {
    val timeFormatter = remember { SimpleDateFormat("HH:mm:ss", Locale.US) }

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = onRunHealthCheck,
                enabled = !isChecking,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = LumGold, contentColor = Color.White),
                modifier = Modifier
                    .weight(1f)
                    .testTag("diagnostics_run_health_check_button")
            ) {
                Text(
                    text = if (isChecking) "Checking..." else "Run Health Check",
                    fontWeight = FontWeight.Bold
                )
            }
            OutlinedButton(
                onClick = onBackToSimple,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, SubtleBorder)
            ) {
                Text("Simple View", color = TextPrimary)
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        Surface(
            color = CardSurface,
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, LumGold.copy(alpha = 0.35f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.VerifiedUser,
                    contentDescription = null,
                    tint = LumGold,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = "Security policy active: Free API endpoints and JSON manifests are validated over HTTPS. Health-gated mirrors never show Healthy before a live check.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(bottom = 22.dp)
        ) {
            items(providers, key = { "diag_${it.id}" }) { p ->
                val availColor = when (p.availabilityStatus) {
                    ProviderAvailabilityStatus.HEALTHY -> SuccessGreen
                    ProviderAvailabilityStatus.SLOW, ProviderAvailabilityStatus.DEGRADED -> LumAmber
                    ProviderAvailabilityStatus.OFFLINE -> ErrorCrimson
                    ProviderAvailabilityStatus.UNCHECKED -> TextSecondary
                }
                val lastCheckText = if (p.lastSuccessMs > 0L) {
                    timeFormatter.format(Date(p.lastSuccessMs))
                } else {
                    "Never checked"
                }
                val respTimeText = if (p.responseTimeMs > 0L) "${p.responseTimeMs} ms" else "—"

                Surface(
                    color = CardSurface,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, SubtleBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = p.name,
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = TextPrimary,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = if (p.availabilityStatus == ProviderAvailabilityStatus.HEALTHY) {
                                        Icons.Rounded.CheckCircle
                                    } else {
                                        Icons.Rounded.ErrorOutline
                                    },
                                    contentDescription = null,
                                    tint = availColor,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = p.availabilityStatus.label,
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = availColor
                                )
                            }
                        }

                        DiagnosticLine("Status", if (p.enabled) "Enabled" else "Disabled")
                        DiagnosticLine("Compatibility", p.compatibilityStatus.label)
                        DiagnosticLine("Categories", p.categories.joinToString(", ") { it.label })
                        DiagnosticLine("Last Success", "$lastCheckText · Response: $respTimeText")
                        DiagnosticLine("Errors", "${p.errorCount}${p.lastError?.let { " · $it" } ?: ""}")
                    }
                }
            }
        }
    }
}

@Composable
private fun DiagnosticLine(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = "$label:",
            style = MaterialTheme.typography.labelSmall,
            color = TextSecondary
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelSmall,
            color = TextPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun AddApiHubDialog(
    onDismiss: () -> Unit,
    onConfirm: (name: String, url: String) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = DeepSurface,
        titleContentColor = TextPrimary,
        textContentColor = TextPrimary,
        title = {
            Text(
                text = "Add Free API Hub",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Enter an HTTPS JSON manifest or supported free API endpoint URL. Executable binaries are blocked.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("API Hub Name (Optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = url,
                    onValueChange = {
                        url = it
                        errorMsg = null
                    },
                    label = { Text("HTTPS Endpoint or JSON URL") },
                    placeholder = { Text("https://.../manifest.json") },
                    singleLine = true,
                    isError = errorMsg != null,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("add_repo_url_input")
                )
                if (errorMsg != null) {
                    Text(
                        text = errorMsg.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = ErrorCrimson
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val err = ProviderRegistry.validateRepositoryUrl(url)
                    if (err != null) {
                        errorMsg = err
                    } else {
                        onConfirm(name, url)
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = LumGold, contentColor = Color.White),
                modifier = Modifier.testTag("add_repo_confirm_button")
            ) {
                Text("Add & Verify", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = TextSecondary)
            }
        }
    )
}

@Composable
private fun NxshaPrimaryEngineCard(
    providerState: ManagedProviderState?,
    isChecking: Boolean,
    onRunHealthCheck: () -> Unit
) {
    val status = providerState?.availabilityStatus ?: ProviderAvailabilityStatus.UNCHECKED
    val (statusLabel, statusColor) = when (status) {
        ProviderAvailabilityStatus.HEALTHY -> "Online & Ready" to SuccessGreen
        ProviderAvailabilityStatus.SLOW -> "Slow Response" to LumAmber
        ProviderAvailabilityStatus.DEGRADED -> "Degraded" to LumAmber
        ProviderAvailabilityStatus.OFFLINE -> "Temporarily Unreachable" to ErrorCrimson
        ProviderAvailabilityStatus.UNCHECKED -> "Ready (Tap to Verify)" to TextSecondary
    }
    val latencyLabel = providerState?.responseTimeMs?.takeIf { it > 0L }?.let { " · ${it}ms" }.orEmpty()

    Surface(
        color = CardSurface,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, LumGold.copy(alpha = 0.55f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("nxsha_primary_engine_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Nxsha Primary Streaming Engine",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.ExtraBold),
                        color = TextPrimary
                    )
                    Text(
                        text = "Official Embed Stream · Real-Time Audio & Resolution Sync",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary
                    )
                }
                Surface(
                    shape = CircleShape,
                    color = statusColor.copy(alpha = 0.16f),
                    border = BorderStroke(1.dp, statusColor.copy(alpha = 0.45f))
                ) {
                    Text(
                        text = "$statusLabel$latencyLabel",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = statusColor,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }

            Surface(
                color = DeepSurface,
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, SubtleBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.VerifiedUser,
                        contentDescription = null,
                        tint = LumGold,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "Nxsha embeds stream via documented TMDB/IMDb routes with live track sync. Offline downloads apply strictly to authorized direct media sources.",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary
                    )
                }
            }

            Button(
                onClick = onRunHealthCheck,
                enabled = !isChecking,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = LumGold,
                    contentColor = Color.White
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("nxsha_check_health_button")
            ) {
                if (isChecking) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        color = Color.White,
                        strokeWidth = 2.dp
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Checking Nxsha...", fontWeight = FontWeight.Bold)
                } else {
                    Icon(
                        imageVector = Icons.Rounded.MonitorHeart,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Verify Nxsha Server Health", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}


