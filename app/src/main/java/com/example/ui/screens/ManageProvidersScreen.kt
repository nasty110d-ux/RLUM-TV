package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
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
import com.example.vega.VegaCompatibilityLevel
import com.example.vega.VegaProviderProfileRegistry
import com.example.vega.VegaProviderRuntimeStatus
import com.example.vega.VegaProviderUiState

enum class ProviderFilterChip(val label: String) {
    ALL("All"),
    WORKING("Working"),
    HINDI("Hindi"),
    MULTI_RES("Multi-Res"),
    ANIME("Anime"),
    STREAMING("Streaming"),
    DOWNLOADING("Downloading")
}

@Composable
fun ManageProvidersScreen(
    vegaEffectiveActive: Boolean,
    vegaProviders: List<VegaProviderUiState>,
    runtimeHealth: Map<String, VegaProviderRuntimeStatus> = emptyMap(),
    isSyncingManifest: Boolean = false,
    testingProviderId: String? = null,
    isTestingAll: Boolean = false,
    testingProgress: Pair<Int, Int> = 0 to 0,
    vegaExpandEnabled: Boolean = false,
    onSelectNxshaEngine: () -> Unit = {},
    onToggleVegaMaster: (Boolean) -> Unit = {},
    onToggleVegaExpand: (Boolean) -> Unit = {},
    onToggleStreaming: (String, Boolean) -> Unit = { _, _ -> },
    onToggleDownloading: (String, Boolean) -> Unit = { _, _ -> },
    onEnableRecommended: () -> Unit = {},
    onEnableCastleAndMovieBox: () -> Unit = {},
    onEnableAll: () -> Unit = {},
    onDisableAll: () -> Unit = {},
    onSyncManifest: () -> Unit = {},
    onTestProvider: (String) -> Unit = {},
    onTestAll: () -> Unit = {},
    onRetryUnavailableProvider: (String) -> Unit = {},
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)

    var searchQuery by remember { mutableStateOf("") }
    var activeFilter by remember { mutableStateOf(ProviderFilterChip.ALL) }
    var unavailableExpanded by remember { mutableStateOf(false) }

    val compatibleProviders = remember(vegaProviders) {
        vegaProviders.filter { !it.manifest.disabled }
    }

    val (healthyPool, unavailablePool) = remember(compatibleProviders, runtimeHealth) {
        val now = System.currentTimeMillis()
        val (visible, unavailable) = compatibleProviders.partition { item ->
            if (item.switchState.isEnabled) {
                // Never hide providers that the user toggled ON (even in cooldown)
                true
            } else {
                val rt = runtimeHealth[item.manifest.value.lowercase()]
                    ?: runtimeHealth[item.manifest.value]
                val coolingDown = rt?.isCoolingDown(now) == true
                !coolingDown &&
                    item.compatibility.level != VegaCompatibilityLevel.UNAVAILABLE &&
                    item.compatibility.level != VegaCompatibilityLevel.DISABLED_UPSTREAM
            }
        }
        // Keep enabled, working, and fastest Hindi + Multi-Res + Download providers at the top
        val rankedVisible = visible.sortedWith(
            compareByDescending<VegaProviderUiState> { it.switchState.isEnabled }
                .thenBy {
                    when (it.compatibility.level) {
                        VegaCompatibilityLevel.WORKING -> 0
                        VegaCompatibilityLevel.STREAMING_ONLY -> 1
                        VegaCompatibilityLevel.UNCHECKED -> 2
                        VegaCompatibilityLevel.LIMITED -> 3
                        VegaCompatibilityLevel.UNAVAILABLE -> 4
                        VegaCompatibilityLevel.DISABLED_UPSTREAM -> 5
                    }
                }
                .thenByDescending { it.compatibility.compositeScore }
        )
        rankedVisible to unavailable
    }

    val filteredHealthy = remember(healthyPool, searchQuery, activeFilter) {
        val q = searchQuery.trim()
        healthyPool.filter { item ->
            val profile = VegaProviderProfileRegistry.profileFor(item.manifest.value)
            val matchesQuery = q.isBlank() ||
                item.manifest.displayName.contains(q, ignoreCase = true) ||
                item.manifest.value.contains(q, ignoreCase = true)
            val matchesFilter = when (activeFilter) {
                ProviderFilterChip.ALL -> true
                ProviderFilterChip.WORKING -> item.compatibility.level == VegaCompatibilityLevel.WORKING ||
                    item.compatibility.level == VegaCompatibilityLevel.STREAMING_ONLY
                ProviderFilterChip.HINDI -> item.compatibility.supportsHindi || profile.supportsHindi
                ProviderFilterChip.MULTI_RES -> item.compatibility.supportsMultiRes || profile.supportsMultiRes
                ProviderFilterChip.ANIME -> profile.categories.any { it.equals("Anime", ignoreCase = true) }
                ProviderFilterChip.STREAMING -> item.switchState.streamingEnabled
                ProviderFilterChip.DOWNLOADING -> item.switchState.downloadingEnabled
            }
            matchesQuery && matchesFilter
        }
    }

    val healthyActiveCount = remember(healthyPool, vegaEffectiveActive) {
        if (!vegaEffectiveActive) 0 else healthyPool.count { it.switchState.isEnabled }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(ObsidianBlack)
            .statusBarsPadding()
            .navigationBarsPadding()
            .testTag("manage_providers_screen")
    ) {
        // Top App Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("manage_providers_back_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Back to Settings",
                    tint = TextPrimary
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Manage Providers",
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.ExtraBold),
                    color = TextPrimary
                )
                Text(
                    text = if (vegaEffectiveActive) {
                        "$healthyActiveCount active · Unified Auto with Nxsha failover"
                    } else {
                        "Vega OFF · Nxsha active for streaming"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (vegaEffectiveActive) SuccessGreen else TextSecondary
                )
            }
            Switch(
                checked = vegaEffectiveActive,
                onCheckedChange = onToggleVegaMaster,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Color.White,
                    checkedTrackColor = LumGold,
                    uncheckedThumbColor = TextSecondary,
                    uncheckedTrackColor = CardSurface,
                    uncheckedBorderColor = SubtleBorder
                ),
                modifier = Modifier.testTag("manage_providers_master_switch")
            )
        }

        // Vega Expand Smart Search Card (synced with Search screen)
        Surface(
            onClick = { onToggleVegaExpand(!vegaExpandEnabled) },
            shape = RoundedCornerShape(14.dp),
            color = if (vegaExpandEnabled) LumGold.copy(alpha = 0.14f) else CardSurface,
            border = BorderStroke(
                width = 1.dp,
                color = if (vegaExpandEnabled) LumGold.copy(alpha = 0.65f) else SubtleBorder
            ),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp)
                .defaultMinSize(minHeight = 56.dp)
                .testTag("manage_providers_expand_card")
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Extension,
                    contentDescription = "Vega Expand Smart Search",
                    tint = if (vegaExpandEnabled) LumGold else TextSecondary,
                    modifier = Modifier.size(20.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Vega Expand Smart Search",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = TextPrimary
                    )
                    Text(
                        text = if (vegaExpandEnabled) {
                            "Separate section per enabled provider during search"
                        } else {
                            "Unified deduplicated results across enabled providers"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Switch(
                    checked = vegaExpandEnabled,
                    onCheckedChange = onToggleVegaExpand,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = LumGold,
                        uncheckedThumbColor = TextSecondary,
                        uncheckedTrackColor = DeepSurface,
                        uncheckedBorderColor = SubtleBorder
                    ),
                    modifier = Modifier.testTag("manage_providers_expand_switch")
                )
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        // Search Field
        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            placeholder = {
                Text("Search providers...", color = TextSecondary)
            },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Rounded.Search,
                    contentDescription = null,
                    tint = LumGold
                )
            },
            trailingIcon = {
                if (searchQuery.isNotEmpty()) {
                    IconButton(onClick = { searchQuery = "" }) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Clear provider search",
                            tint = TextSecondary
                        )
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = CardSurface,
                unfocusedContainerColor = CardSurface,
                focusedBorderColor = LumGold,
                unfocusedBorderColor = SubtleBorder,
                focusedTextColor = TextPrimary,
                unfocusedTextColor = TextPrimary,
                cursorColor = LumGold
            ),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .testTag("manage_providers_search_field")
        )

        Spacer(modifier = Modifier.height(10.dp))

        // Filter Chips
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(ProviderFilterChip.entries) { chip ->
                val active = activeFilter == chip
                Surface(
                    onClick = { activeFilter = chip },
                    shape = CircleShape,
                    color = if (active) LumGold else CardSurface,
                    border = if (active) null else BorderStroke(1.dp, SubtleBorder),
                    modifier = Modifier.testTag("manage_providers_filter_${chip.name.lowercase()}")
                ) {
                    Text(
                        text = chip.label,
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium
                        ),
                        color = if (active) Color.White else TextPrimary,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // Quick Actions Row
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                Button(
                    onClick = onEnableRecommended,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = LumGold, contentColor = Color.White),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    modifier = Modifier
                        .defaultMinSize(minHeight = 40.dp)
                        .testTag("manage_providers_recommended_btn")
                ) {
                    Icon(Icons.Rounded.CheckCircle, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(modifier = Modifier.width(5.dp))
                    Text("Recommended", style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold))
                }
            }
            item {
                OutlinedButton(
                    onClick = onEnableCastleAndMovieBox,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, LumGold.copy(alpha = 0.65f)),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    modifier = Modifier
                        .defaultMinSize(minHeight = 40.dp)
                        .testTag("manage_providers_castle_moviebox_btn")
                ) {
                    Icon(Icons.Rounded.Star, contentDescription = null, tint = LumYellow, modifier = Modifier.size(15.dp))
                    Spacer(modifier = Modifier.width(5.dp))
                    Text("Castle + MovieBox", style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold), color = LumYellow)
                }
            }
            item {
                OutlinedButton(
                    onClick = onEnableAll,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, SubtleBorder),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    modifier = Modifier
                        .defaultMinSize(minHeight = 40.dp)
                        .testTag("manage_providers_enable_all_btn")
                ) {
                    Text("Enable All", style = MaterialTheme.typography.labelMedium, color = TextPrimary)
                }
            }
            item {
                OutlinedButton(
                    onClick = if (vegaEffectiveActive) onDisableAll else onSelectNxshaEngine,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, SubtleBorder),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    modifier = Modifier
                        .defaultMinSize(minHeight = 40.dp)
                        .testTag("manage_providers_disable_all_btn")
                ) {
                    Text("Disable All", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                }
            }
            item {
                OutlinedButton(
                    onClick = onSyncManifest,
                    enabled = !isSyncingManifest,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, SubtleBorder),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    modifier = Modifier
                        .defaultMinSize(minHeight = 40.dp)
                        .testTag("manage_providers_sync_btn")
                ) {
                    if (isSyncingManifest) {
                        CircularProgressIndicator(modifier = Modifier.size(14.dp), color = LumGold, strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Sync providers", tint = LumGold, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Sync", style = MaterialTheme.typography.labelMedium, color = TextPrimary)
                    }
                }
            }
            item {
                OutlinedButton(
                    onClick = onTestAll,
                    enabled = !isTestingAll,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, LumGold.copy(alpha = 0.5f)),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    modifier = Modifier
                        .defaultMinSize(minHeight = 40.dp)
                        .testTag("manage_providers_test_all_btn")
                ) {
                    if (isTestingAll) {
                        CircularProgressIndicator(modifier = Modifier.size(14.dp), color = LumGold, strokeWidth = 2.dp)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Checking...", style = MaterialTheme.typography.labelMedium, color = LumYellow)
                    } else {
                        Icon(Icons.Rounded.Verified, contentDescription = null, tint = LumYellow, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Test Health", style = MaterialTheme.typography.labelMedium, color = TextPrimary)
                    }
                }
            }
        }

        if (isTestingAll) {
            Spacer(modifier = Modifier.height(8.dp))
            val (doneCount, totalCount) = testingProgress
            val progressText = if (totalCount > 0) {
                "Auto-testing providers ($doneCount/$totalCount) · Ranking working Hindi & Multi-Res sources first..."
            } else {
                "Auto-testing providers · Ranking working Hindi & Multi-Res sources first..."
            }
            Surface(
                color = LumGold.copy(alpha = 0.14f),
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, LumGold.copy(alpha = 0.5f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .testTag("manage_providers_autotest_banner")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        color = LumGold,
                        strokeWidth = 2.dp
                    )
                    Text(
                        text = progressText,
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = LumYellow,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .testTag("manage_providers_list"),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (filteredHealthy.isEmpty()) {
                item(key = "manage_providers_empty") {
                    Surface(
                        color = CardSurface,
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, SubtleBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Extension,
                                contentDescription = null,
                                tint = TextSecondary,
                                modifier = Modifier.size(28.dp)
                            )
                            Text(
                                text = "No matching providers",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = TextPrimary
                            )
                            Text(
                                text = "Try clearing filters or syncing the provider list.",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                        }
                    }
                }
            } else {
                items(filteredHealthy, key = { it.manifest.value }) { item ->
                    val rtStatus = runtimeHealth[item.manifest.value.lowercase()]
                        ?: runtimeHealth[item.manifest.value]
                    ManageProviderRowCard(
                        item = item,
                        runtimeStatus = rtStatus,
                        isTesting = testingProviderId == item.manifest.value,
                        onToggleStreaming = { onToggleStreaming(item.manifest.value, it) },
                        onToggleDownloading = { onToggleDownloading(item.manifest.value, it) },
                        onTest = { onTestProvider(item.manifest.value) },
                        onRetryCooldown = { onRetryUnavailableProvider(item.manifest.value) }
                    )
                }
            }

            // Small Expandable Unavailable Sources Section (never deletes or changes user switches)
            if (unavailablePool.isNotEmpty()) {
                item(key = "manage_providers_unavailable_header") {
                    Spacer(modifier = Modifier.height(4.dp))
                    Surface(
                        color = DeepSurface,
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, SubtleBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("manage_providers_unavailable_section")
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { unavailableExpanded = !unavailableExpanded }
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "Unavailable Sources (${unavailablePool.size})",
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                    color = TextSecondary
                                )
                                Icon(
                                    imageVector = if (unavailableExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                    contentDescription = if (unavailableExpanded) "Collapse unavailable sources" else "Expand unavailable sources",
                                    tint = TextSecondary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }

                            if (unavailableExpanded) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 14.dp, end = 14.dp, bottom = 12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    unavailablePool.forEach { entry ->
                                        val rt = runtimeHealth[entry.manifest.value.lowercase()]
                                            ?: runtimeHealth[entry.manifest.value]
                                        val reasonText = rt?.reason?.ifBlank { entry.compatibility.note }
                                            ?: entry.compatibility.note.ifBlank { "Temporarily unavailable" }
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .testTag("manage_provider_unavailable_${entry.manifest.value}"),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Column(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .padding(end = 8.dp)
                                            ) {
                                                Text(
                                                    text = entry.manifest.displayName,
                                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                                    color = TextPrimary,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    text = reasonText,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = ErrorCrimson.copy(alpha = 0.85f),
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            OutlinedButton(
                                                onClick = { onRetryUnavailableProvider(entry.manifest.value) },
                                                shape = CircleShape,
                                                border = BorderStroke(1.dp, SubtleBorder),
                                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                                modifier = Modifier
                                                    .defaultMinSize(minHeight = 36.dp)
                                                    .testTag("manage_provider_retry_${entry.manifest.value}")
                                            ) {
                                                Text(
                                                    text = "Retry",
                                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                                    color = LumGold
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ManageProviderRowCard(
    item: VegaProviderUiState,
    runtimeStatus: VegaProviderRuntimeStatus? = null,
    isTesting: Boolean,
    onToggleStreaming: (Boolean) -> Unit,
    onToggleDownloading: (Boolean) -> Unit,
    onTest: () -> Unit,
    onRetryCooldown: () -> Unit = {}
) {
    val entry = item.manifest
    val sw = item.switchState
    val comp = item.compatibility
    val isActive = sw.isEnabled
    val isCoolingDown = runtimeStatus?.isCoolingDown() == true

    val profile = remember(entry.value) { VegaProviderProfileRegistry.profileFor(entry.value) }
    val (badgeColor, badgeLabel) = when {
        isCoolingDown -> ErrorCrimson to "Cooldown"
        comp.level == VegaCompatibilityLevel.WORKING -> SuccessGreen to if (comp.latencyMs > 0L) "Working · ${comp.latencyMs}ms" else "Working"
        comp.level == VegaCompatibilityLevel.STREAMING_ONLY -> LumYellow to if (comp.latencyMs > 0L) "Stream · ${comp.latencyMs}ms" else "Stream Only"
        comp.level == VegaCompatibilityLevel.LIMITED -> LumAmber to "Retryable"
        else -> TextSecondary to "Ready"
    }
    val hasHindi = comp.supportsHindi || profile.supportsHindi
    val hasMultiRes = comp.supportsMultiRes || profile.supportsMultiRes
    val hasDownloads = comp.supportsDownloads && profile.supportsDownloads &&
        comp.level != VegaCompatibilityLevel.STREAMING_ONLY
    val categorySummary = remember(profile.categories) {
        listOf("Movies", "Series", "Anime").filter { c ->
            profile.categories.any { it.equals(c, ignoreCase = true) }
        }.joinToString(" · ")
    }

    Surface(
        color = CardSurface,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, if (isActive) LumGold.copy(alpha = 0.55f) else SubtleBorder),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("manage_provider_card_${entry.value}")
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
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = entry.displayName,
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Surface(
                            color = badgeColor.copy(alpha = 0.16f),
                            shape = CircleShape
                        ) {
                            Text(
                                text = badgeLabel,
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = badgeColor,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                        }
                    }
                    if (categorySummary.isNotBlank()) {
                        Text(
                            text = categorySummary,
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 2.dp)
                        )
                    }
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (isCoolingDown) {
                        OutlinedButton(
                            onClick = onRetryCooldown,
                            shape = CircleShape,
                            border = BorderStroke(1.dp, ErrorCrimson.copy(alpha = 0.6f)),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            modifier = Modifier
                                .defaultMinSize(minHeight = 36.dp)
                                .testTag("manage_provider_retry_inline_${entry.value}")
                        ) {
                            Text("Retry", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold), color = LumGold)
                        }
                    }
                    OutlinedButton(
                        onClick = onTest,
                        enabled = !isTesting,
                        shape = CircleShape,
                        border = BorderStroke(1.dp, SubtleBorder),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        modifier = Modifier
                            .defaultMinSize(minHeight = 36.dp)
                            .testTag("manage_provider_test_${entry.value}")
                    ) {
                        if (isTesting) {
                            CircularProgressIndicator(modifier = Modifier.size(12.dp), color = LumGold, strokeWidth = 2.dp)
                        } else {
                            Text("Test", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold), color = TextPrimary)
                        }
                    }
                }
            }

            // Capability pills (Hindi · Multi-Res · Stream + DL)
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (hasHindi) {
                    item(key = "hindi_${entry.value}") {
                        Surface(
                            color = LumGold.copy(alpha = 0.15f),
                            shape = CircleShape
                        ) {
                            Text(
                                text = "Hindi Audio",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = LumYellow,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
                if (hasMultiRes) {
                    item(key = "res_${entry.value}") {
                        Surface(
                            color = DeepSurface,
                            shape = CircleShape,
                            border = BorderStroke(1.dp, SubtleBorder)
                        ) {
                            Text(
                                text = "Multi-Res HD+",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextPrimary,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
                if (hasDownloads) {
                    item(key = "dl_${entry.value}") {
                        Surface(
                            color = SuccessGreen.copy(alpha = 0.14f),
                            shape = CircleShape
                        ) {
                            Text(
                                text = "Stream + DL",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = SuccessGreen,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    color = DeepSurface,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, if (sw.streamingEnabled) LumGold.copy(alpha = 0.45f) else SubtleBorder),
                    modifier = Modifier.weight(1f)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onToggleStreaming(!sw.streamingEnabled) }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Stream",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (sw.streamingEnabled) TextPrimary else TextSecondary
                        )
                        Switch(
                            checked = sw.streamingEnabled,
                            onCheckedChange = onToggleStreaming,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.White,
                                checkedTrackColor = LumGold,
                                uncheckedThumbColor = TextSecondary,
                                uncheckedTrackColor = CardSurface
                            ),
                            modifier = Modifier.testTag("manage_provider_stream_${entry.value}")
                        )
                    }
                }

                Surface(
                    color = DeepSurface,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, if (sw.downloadingEnabled) SuccessGreen.copy(alpha = 0.45f) else SubtleBorder),
                    modifier = Modifier.weight(1f)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onToggleDownloading(!sw.downloadingEnabled) }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Download",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (sw.downloadingEnabled) TextPrimary else TextSecondary
                        )
                        Switch(
                            checked = sw.downloadingEnabled,
                            onCheckedChange = onToggleDownloading,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.White,
                                checkedTrackColor = SuccessGreen,
                                uncheckedThumbColor = TextSecondary,
                                uncheckedTrackColor = CardSurface
                            ),
                            modifier = Modifier.testTag("manage_provider_download_${entry.value}")
                        )
                    }
                }
            }
        }
    }
}
