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
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.AlertDialog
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
import androidx.compose.material3.TextButton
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
import com.example.vega.ProviderDiagnosticStageStatus
import com.example.vega.ProviderRepositoryType
import com.example.vega.ProviderSortOrder
import com.example.vega.SmartContentFilterEngine
import com.example.vega.SmartSourceFilter
import com.example.vega.SmartVegaProviderRecommendation
import com.example.vega.UserRepositoryConfig
import com.example.vega.VegaCompatibilityLevel
import com.example.vega.VegaProviderDiagnosticReport
import com.example.vega.VegaProviderProfileRegistry
import com.example.vega.VegaProviderRepository
import com.example.vega.VegaProviderRuntimeStatus
import com.example.vega.VegaProviderUiState

enum class ProviderFilterChip(val label: String) {
    ALL("All"),
    WORKING("Working"),
    VEGA("Vega"),
    CLOUDSTREAM("CloudStream"),
    FAST("Fast"),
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
    installedRepositories: List<UserRepositoryConfig> = emptyList(),
    isAddingRepository: Boolean = false,
    repositoryActionError: String? = null,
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
    @Suppress("UNUSED_PARAMETER")
    onEnableCastleAndMovieBox: () -> Unit = {},
    onEnableAll: () -> Unit = {},
    onDisableAll: () -> Unit = {},
    onAddRepository: (url: String, customName: String, onDone: (Boolean, String) -> Unit) -> Unit = { _, _, _ -> },
    onSyncRepository: (String) -> Unit = {},
    onRemoveRepository: (String) -> Unit = {},
    onClearRepositoryError: () -> Unit = {},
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
    var sortOrder by remember { mutableStateOf(ProviderSortOrder.SMART_BEST) }
    var selectedRepoIdFilter by remember { mutableStateOf("") }
    var unavailableExpanded by remember { mutableStateOf(false) }
    var showAddRepoDialog by remember { mutableStateOf(false) }
    var repoUrlInput by remember { mutableStateOf("") }
    var repoNameInput by remember { mutableStateOf("") }

    val compatibleProviders = remember(vegaProviders) {
        vegaProviders.filter { !it.manifest.disabled }
    }

    val smartRecommendations = remember(compatibleProviders) {
        VegaProviderRepository.buildSmartProviderRecommendationsForStreamingAndDownloading(
            states = compatibleProviders,
            limit = 6
        )
    }

    val (healthyPool, unavailablePool) = remember(compatibleProviders, runtimeHealth) {
        val now = System.currentTimeMillis()
        val (visible, unavailable) = compatibleProviders.partition { item ->
            if (item.switchState.isEnabled) {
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
        visible to unavailable
    }

    val filteredHealthy = remember(healthyPool, searchQuery, activeFilter, selectedRepoIdFilter, sortOrder, runtimeHealth) {
        val repoFilter = when (activeFilter) {
            ProviderFilterChip.VEGA -> SmartSourceFilter.VEGA
            ProviderFilterChip.CLOUDSTREAM -> SmartSourceFilter.CLOUDSTREAM
            else -> SmartSourceFilter.ALL
        }
        SmartContentFilterEngine.filterAndSortProviders(
            providers = healthyPool,
            query = searchQuery,
            repoFilter = repoFilter,
            onlyWorking = activeFilter == ProviderFilterChip.WORKING,
            onlyHindi = activeFilter == ProviderFilterChip.HINDI,
            onlyMultiRes = activeFilter == ProviderFilterChip.MULTI_RES,
            onlyStreamEnabled = activeFilter == ProviderFilterChip.STREAMING,
            onlyDownloadEnabled = activeFilter == ProviderFilterChip.DOWNLOADING,
            onlyAnime = activeFilter == ProviderFilterChip.ANIME,
            onlyFast = activeFilter == ProviderFilterChip.FAST,
            repositoryIdFilter = selectedRepoIdFilter,
            sortOrder = sortOrder,
            runtimeHealth = runtimeHealth
        )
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
                    text = "Repositories & Providers",
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.ExtraBold),
                    color = TextPrimary
                )
                Text(
                    text = if (vegaEffectiveActive) {
                        "$healthyActiveCount active · Vega & CloudStream with Nxsha failover"
                    } else {
                        "Repositories OFF · Nxsha active for streaming"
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

        if (showAddRepoDialog) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = DeepSurface,
                border = BorderStroke(1.dp, LumGold.copy(alpha = 0.5f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
                    .testTag("add_repo_dialog_card")
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Add Repository",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold),
                        color = TextPrimary
                    )
                    Text(
                        text = "Paste a Vega manifest.json, GitHub owner/repo, or CloudStream repo.json / plugins.json / cloudstreamrepo:// URL, or pick a verified preset:",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("add_repo_presets_row")
                    ) {
                        items(
                            VegaProviderRepository.PRESET_COMMUNITY_REPOSITORIES,
                            key = { it.second }
                        ) { (presetName, presetUrl) ->
                            val isCsPreset = presetUrl.startsWith("cloudstreamrepo://", ignoreCase = true) ||
                                presetName.contains("(CS)", ignoreCase = true)
                            val presetColor = if (isCsPreset) LumYellow else LumGold
                            Surface(
                                color = presetColor.copy(alpha = 0.14f),
                                shape = CircleShape,
                                border = BorderStroke(1.dp, presetColor.copy(alpha = 0.45f)),
                                modifier = Modifier
                                    .clickable {
                                        repoUrlInput = presetUrl
                                        repoNameInput = presetName
                                        if (repositoryActionError != null) onClearRepositoryError()
                                    }
                                    .testTag("add_repo_preset_${presetName.lowercase().replace(" ", "_")}")
                            ) {
                                Text(
                                    text = presetName,
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = presetColor,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                    OutlinedTextField(
                        value = repoUrlInput,
                        onValueChange = {
                            repoUrlInput = it
                            if (repositoryActionError != null) onClearRepositoryError()
                        },
                        label = { Text("Repository URL or owner/repo") },
                        placeholder = { Text("https://.../manifest.json or repo.json") },
                        singleLine = true,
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
                            .testTag("add_repo_url_input")
                    )
                    OutlinedTextField(
                        value = repoNameInput,
                        onValueChange = { repoNameInput = it },
                        label = { Text("Custom Name (optional)") },
                        singleLine = true,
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
                            .testTag("add_repo_name_input")
                    )
                    if (!repositoryActionError.isNullOrBlank()) {
                        Text(
                            text = repositoryActionError,
                            style = MaterialTheme.typography.labelSmall,
                            color = ErrorCrimson
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(
                            onClick = {
                                showAddRepoDialog = false
                                onClearRepositoryError()
                            },
                            enabled = !isAddingRepository,
                            modifier = Modifier.testTag("add_repo_cancel_btn")
                        ) {
                            Text("Cancel", color = TextSecondary)
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Button(
                            onClick = {
                                val trimmed = repoUrlInput.trim()
                                if (trimmed.isNotEmpty()) {
                                    onAddRepository(trimmed, repoNameInput.trim()) { ok, _ ->
                                        if (ok) {
                                            repoUrlInput = ""
                                            repoNameInput = ""
                                            showAddRepoDialog = false
                                        }
                                    }
                                }
                            },
                            enabled = !isAddingRepository && repoUrlInput.trim().isNotEmpty(),
                            colors = ButtonDefaults.buttonColors(containerColor = LumGold, contentColor = Color.White),
                            modifier = Modifier.testTag("add_repo_confirm_btn")
                        ) {
                            if (isAddingRepository) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(15.dp),
                                    color = Color.White,
                                    strokeWidth = 2.dp
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Importing...")
                            } else {
                                Text("Add", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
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
                    contentDescription = "Expand Multi-Provider Search",
                    tint = if (vegaExpandEnabled) LumGold else TextSecondary,
                    modifier = Modifier.size(20.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Expand Multi-Provider Search",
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
                Text("Search Vega & CloudStream providers...", color = TextSecondary.copy(alpha = 0.8f))
            },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Rounded.Search,
                    contentDescription = null,
                    tint = TextSecondary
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
            shape = RoundedCornerShape(16.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = CardSurface,
                unfocusedContainerColor = DeepSurface,
                focusedBorderColor = LumGold.copy(alpha = 0.7f),
                unfocusedBorderColor = Color.White.copy(alpha = 0.08f),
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
                    color = if (active) LumGold else DeepSurface,
                    border = if (active) null else BorderStroke(1.dp, Color.White.copy(alpha = 0.08f)),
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

        // Quick Actions Row (Add Repo + Smart Sort + Batch Controls)
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                Button(
                    onClick = {
                        onClearRepositoryError()
                        showAddRepoDialog = true
                    },
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(containerColor = LumGold, contentColor = Color.White),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    modifier = Modifier
                        .defaultMinSize(minHeight = 40.dp)
                        .testTag("manage_providers_add_repo_btn")
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(5.dp))
                    Text("Add Repo", style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold))
                }
            }
            item {
                OutlinedButton(
                    onClick = {
                        val orders = ProviderSortOrder.entries
                        sortOrder = orders[(orders.indexOf(sortOrder) + 1) % orders.size]
                    },
                    shape = CircleShape,
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.12f)),
                    contentPadding = PaddingValues(horizontal = 13.dp, vertical = 8.dp),
                    modifier = Modifier
                        .defaultMinSize(minHeight = 40.dp)
                        .testTag("manage_providers_sort_btn")
                ) {
                    Icon(Icons.AutoMirrored.Rounded.Sort, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(15.dp))
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(sortOrder.label, style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold), color = TextPrimary)
                }
            }
            item {
                OutlinedButton(
                    onClick = onEnableRecommended,
                    shape = CircleShape,
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.12f)),
                    contentPadding = PaddingValues(horizontal = 13.dp, vertical = 8.dp),
                    modifier = Modifier
                        .defaultMinSize(minHeight = 40.dp)
                        .testTag("manage_providers_recommended_btn")
                ) {
                    Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = LumGold, modifier = Modifier.size(15.dp))
                    Spacer(modifier = Modifier.width(5.dp))
                    Text("Recommended", style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold), color = TextPrimary)
                }
            }
            item {
                OutlinedButton(
                    onClick = onEnableAll,
                    shape = CircleShape,
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.12f)),
                    contentPadding = PaddingValues(horizontal = 13.dp, vertical = 8.dp),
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
                    shape = CircleShape,
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.10f)),
                    contentPadding = PaddingValues(horizontal = 13.dp, vertical = 8.dp),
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
                    shape = CircleShape,
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.12f)),
                    contentPadding = PaddingValues(horizontal = 13.dp, vertical = 8.dp),
                    modifier = Modifier
                        .defaultMinSize(minHeight = 40.dp)
                        .testTag("manage_providers_sync_btn")
                ) {
                    if (isSyncingManifest) {
                        CircularProgressIndicator(modifier = Modifier.size(14.dp), color = LumGold, strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Sync providers", tint = LumGold, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(5.dp))
                        Text("Sync All", style = MaterialTheme.typography.labelMedium, color = TextPrimary)
                    }
                }
            }
            item {
                OutlinedButton(
                    onClick = onTestAll,
                    enabled = !isTestingAll,
                    shape = CircleShape,
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.12f)),
                    contentPadding = PaddingValues(horizontal = 13.dp, vertical = 8.dp),
                    modifier = Modifier
                        .defaultMinSize(minHeight = 40.dp)
                        .testTag("manage_providers_test_all_btn")
                ) {
                    if (isTestingAll) {
                        CircularProgressIndicator(modifier = Modifier.size(14.dp), color = LumGold, strokeWidth = 2.dp)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Checking...", style = MaterialTheme.typography.labelMedium, color = LumYellow)
                    } else {
                        Icon(Icons.Rounded.Verified, contentDescription = null, tint = SuccessGreen, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(5.dp))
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
            // Installed Repositories Hub (Vega + CloudStream)
            if (installedRepositories.isNotEmpty()) {
                item(key = "manage_providers_repos_hub") {
                    Surface(
                        color = DeepSurface,
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, SubtleBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("manage_providers_repos_section")
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "Installed Repositories (${installedRepositories.size})",
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                    color = TextPrimary
                                )
                                if (selectedRepoIdFilter.isNotBlank()) {
                                    TextButton(
                                        onClick = { selectedRepoIdFilter = "" },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                                    ) {
                                        Text("Show All", style = MaterialTheme.typography.labelSmall, color = LumGold)
                                    }
                                }
                            }
                            installedRepositories.forEach { repo ->
                                val isFiltered = selectedRepoIdFilter.equals(repo.id, ignoreCase = true)
                                val badgeColor = if (repo.type == ProviderRepositoryType.CLOUDSTREAM) LumYellow else LumGold
                                Surface(
                                    color = if (isFiltered) badgeColor.copy(alpha = 0.14f) else CardSurface,
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(
                                        1.dp,
                                        if (isFiltered) badgeColor else SubtleBorder
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("manage_repo_card_${repo.id}")
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(start = 10.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Column(
                                            modifier = Modifier
                                                .weight(1f)
                                                .clickable {
                                                    selectedRepoIdFilter = if (isFiltered) "" else repo.id
                                                }
                                                .padding(end = 6.dp, top = 2.dp, bottom = 2.dp)
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                Text(
                                                    text = repo.name,
                                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                                    color = TextPrimary,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f, fill = false)
                                                )
                                                Surface(
                                                    color = badgeColor.copy(alpha = 0.16f),
                                                    shape = CircleShape
                                                ) {
                                                    Text(
                                                        text = repo.type.badgeLabel,
                                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                                        color = badgeColor,
                                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                    )
                                                }
                                            }
                                            Text(
                                                text = "${repo.providerCount} providers · Tap to filter",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = TextSecondary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            IconButton(
                                                onClick = { onSyncRepository(repo.id) },
                                                enabled = !isSyncingManifest,
                                                modifier = Modifier
                                                    .size(48.dp)
                                                    .testTag("manage_repo_sync_${repo.id}")
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Refresh,
                                                    contentDescription = "Sync ${repo.name}",
                                                    tint = LumGold,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                            IconButton(
                                                onClick = {
                                                    if (isFiltered) selectedRepoIdFilter = ""
                                                    onRemoveRepository(repo.id)
                                                },
                                                modifier = Modifier
                                                    .size(48.dp)
                                                    .testTag("manage_repo_remove_${repo.id}")
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.DeleteOutline,
                                                    contentDescription = "Remove ${repo.name}",
                                                    tint = ErrorCrimson,
                                                    modifier = Modifier.size(18.dp)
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

            // Smart Best Choices for Streaming & Downloading (shown for full repos or diagnosed pools)
            if (smartRecommendations.isNotEmpty() &&
                (compatibleProviders.size > 3 || compatibleProviders.any { it.diagnosticReport != null })
            ) {
                item(key = "manage_providers_smart_recommendations_hub") {
                    Surface(
                        color = DeepSurface,
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, LumGold.copy(alpha = 0.45f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("manage_providers_smart_recommendations_section")
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Best Choices for Stream & Download",
                                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                        color = LumGold
                                    )
                                    Text(
                                        text = "Ranked by Hindi audio priority, 480p+ multi-res, & direct download extraction",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TextSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                TextButton(
                                    onClick = onEnableRecommended,
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                    modifier = Modifier.testTag("manage_providers_apply_smart_picks_btn")
                                ) {
                                    Text("Apply Best", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold), color = SuccessGreen)
                                }
                            }
                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                items(smartRecommendations, key = { it.providerId }) { rec ->
                                    val isCsRec = rec.sourceType == ProviderRepositoryType.CLOUDSTREAM
                                    val recBadgeColor = if (isCsRec) LumYellow else LumGold
                                    Surface(
                                        color = CardSurface,
                                        shape = RoundedCornerShape(12.dp),
                                        border = BorderStroke(1.dp, SubtleBorder),
                                        modifier = Modifier
                                            .clickable {
                                                onToggleStreaming(rec.providerId, true)
                                                if (rec.supportsDownloads) {
                                                    onToggleDownloading(rec.providerId, true)
                                                }
                                            }
                                            .testTag("manage_smart_rec_${rec.providerId}")
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                            verticalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                Text(
                                                    text = rec.displayName,
                                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                                    color = TextPrimary,
                                                    maxLines = 1
                                                )
                                                Surface(
                                                    color = recBadgeColor.copy(alpha = 0.16f),
                                                    shape = CircleShape
                                                ) {
                                                    Text(
                                                        text = rec.sourceType.badgeLabel,
                                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                                        color = recBadgeColor,
                                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                                                    )
                                                }
                                            }
                                            Text(
                                                text = buildString {
                                                    append(if (rec.supportsDownloads) "Stream + DL" else "Stream")
                                                    if (rec.supportsHindi) append(" · Hindi")
                                                    if (rec.supportsMultiRes) append(" · 480p+")
                                                },
                                                style = MaterialTheme.typography.labelSmall,
                                                color = SuccessGreen,
                                                maxLines = 1
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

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
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = if (compatibleProviders.isEmpty()) Icons.Rounded.Link else Icons.Rounded.Extension,
                                contentDescription = null,
                                tint = LumGold,
                                modifier = Modifier.size(28.dp)
                            )
                            Text(
                                text = if (compatibleProviders.isEmpty()) "No repositories installed yet" else "No matching providers",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = TextPrimary
                            )
                            Text(
                                text = if (compatibleProviders.isEmpty()) {
                                    "Add a Vega or CloudStream repository URL to load real-time streaming and download providers."
                                } else {
                                    "Try clearing filters or syncing your installed repositories."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                            if (compatibleProviders.isEmpty()) {
                                Button(
                                    onClick = {
                                        onClearRepositoryError()
                                        showAddRepoDialog = true
                                    },
                                    shape = CircleShape,
                                    colors = ButtonDefaults.buttonColors(containerColor = LumGold, contentColor = Color.White),
                                    modifier = Modifier
                                        .defaultMinSize(minHeight = 44.dp)
                                        .testTag("manage_providers_empty_add_repo_btn")
                                ) {
                                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Add Repository", fontWeight = FontWeight.Bold)
                                }
                            }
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

            // Capability pills (Ecosystem · Hindi · Multi-Res · Stream + DL)
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                item(key = "eco_${entry.value}") {
                    val isCs = entry.sourceType == ProviderRepositoryType.CLOUDSTREAM
                    val ecoColor = if (isCs) LumYellow else LumGold
                    Surface(
                        color = ecoColor.copy(alpha = 0.14f),
                        shape = CircleShape
                    ) {
                        Text(
                            text = entry.repositoryName.ifBlank { entry.sourceType.badgeLabel },
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = ecoColor,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                    }
                }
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

            // Real-time 4-stage diagnostic report (Bundle · Search · Meta · Stream/DL + Auto-Mirror Repair)
            item.diagnosticReport?.let { diag ->
                DiagnosticStageRow(
                    providerValue = entry.value,
                    report = diag
                )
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

@Composable
private fun DiagnosticStageRow(
    providerValue: String,
    report: VegaProviderDiagnosticReport
) {
    Surface(
        color = DeepSurface,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, SubtleBorder),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("manage_provider_diag_${providerValue}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                item(key = "stage_bundle") {
                    DiagnosticStagePill(label = "Bundle", status = report.bundleStage)
                }
                item(key = "stage_search") {
                    DiagnosticStagePill(label = "Search (${report.searchMatchCount})", status = report.searchStage)
                }
                item(key = "stage_meta") {
                    DiagnosticStagePill(label = "Meta (${report.metaLinkGroupCount})", status = report.metaStage)
                }
                item(key = "stage_stream_dl") {
                    DiagnosticStagePill(
                        label = "Stream/DL (${report.resolvedStreamCount}/${report.resolvedDownloadCount})",
                        status = report.streamAndDownloadStage
                    )
                }
                if (report.repairedMirror) {
                    item(key = "stage_repaired") {
                        Surface(
                            color = LumGold.copy(alpha = 0.18f),
                            shape = CircleShape
                        ) {
                            Text(
                                text = "Mirror Repaired",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = LumGold,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
            }
            if (report.summaryNote.isNotBlank()) {
                Text(
                    text = report.summaryNote,
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun DiagnosticStagePill(
    label: String,
    status: ProviderDiagnosticStageStatus
) {
    val (pillColor, statusIcon) = when (status) {
        ProviderDiagnosticStageStatus.PASSED -> SuccessGreen to "✓"
        ProviderDiagnosticStageStatus.REPAIRED -> LumGold to "↻"
        ProviderDiagnosticStageStatus.WARN -> LumAmber to "!"
        ProviderDiagnosticStageStatus.FAILED -> ErrorCrimson to "✕"
        ProviderDiagnosticStageStatus.UNCHECKED -> TextSecondary to "·"
    }
    Surface(
        color = pillColor.copy(alpha = 0.14f),
        shape = CircleShape
    ) {
        Text(
            text = "$statusIcon $label",
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
            color = pillColor,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
        )
    }
}

