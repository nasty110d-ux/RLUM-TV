package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.Cached
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.PersonOutline
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import com.example.BuildConfig
import com.example.data.firebase.onGoogleSignInClicked
import com.example.data.playback.NxshaAudioPolicy
import com.example.data.playback.NxshaProvider
import com.example.data.playback.PlaybackProvider
import com.example.domain.provider.ProviderHealthCheck
import com.example.domain.provider.ProviderHealthStatus
import com.example.model.AuthSession
import com.example.model.DownloadRecord
import com.example.model.DownloadStorageTarget
import com.example.model.GuestAvatars
import com.example.model.UserPreferences
import com.example.ui.components.UserAvatarBadge
import com.example.ui.theme.CardSurface
import com.example.ui.theme.DeepSurface
import com.example.ui.theme.ErrorCrimson
import com.example.ui.theme.LumGold
import com.example.ui.theme.LumYellow
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.SubtleBorder
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.vega.VegaCompatibilityLevel
import com.example.vega.VegaProviderRuntimeStatus
import com.example.vega.VegaProviderUiState

@Composable
fun SettingsScreen(
    authSession: AuthSession,
    preferences: UserPreferences,
    downloadsStorageBytes: Long = 0L,
    downloadsCount: Int = 0,
    availableStorageBytes: Long = 0L,
    providerHealthChecks: Map<String, ProviderHealthCheck> = emptyMap(),
    vegaMasterEnabled: Boolean = false,
    vegaEffectiveActive: Boolean = vegaMasterEnabled,
    vegaStreamingCount: Int = 0,
    vegaDownloadingCount: Int = 0,
    vegaProviders: List<VegaProviderUiState> = emptyList(),
    vegaRuntimeHealth: Map<String, VegaProviderRuntimeStatus> = emptyMap(),
    unavailableProvidersCount: Int = 0,
    isSyncingVegaManifest: Boolean = false,
    testingVegaProviderId: String? = null,
    isTestingAllVegaProviders: Boolean = false,
    onGoogleSignInSuccess: () -> Unit,
    onSignOut: () -> Unit,
    onSelectGuestAvatar: (String) -> Unit,
    onSelectAudioLanguage: (String) -> Unit,
    onSelectSubtitleLanguage: (String) -> Unit = {},
    onSelectPreferredProvider: (String) -> Unit = {},
    onSelectStreamQuality: (String) -> Unit,
    onToggleDataSaver: (Boolean) -> Unit,
    onSelectMaxQuality: (String) -> Unit,
    onToggleAutoAudioSelection: (Boolean) -> Unit = {},
    onToggleAutoSourceSelection: (Boolean) -> Unit,
    onToggleAutoProviderFallback: (Boolean) -> Unit,
    onToggleAutoPlayNextEpisode: (Boolean) -> Unit,
    onTogglePipByDefault: (Boolean) -> Unit,
    onSelectDownloadStorageTarget: (DownloadStorageTarget) -> Unit,
    onToggleWatchmode: (Boolean) -> Unit,
    onOpenProviderSettings: () -> Unit,
    onOpenVegaProviderSettings: () -> Unit = onOpenProviderSettings,
    onOpenManageProviders: () -> Unit = onOpenVegaProviderSettings,
    onSelectNxshaEngine: () -> Unit = {},
    onToggleVegaMaster: (Boolean) -> Unit = {},
    onToggleVegaProvider: (String, Boolean) -> Unit = { _, _ -> },
    onToggleVegaStreaming: (String, Boolean) -> Unit = { _, _ -> },
    onToggleVegaDownloading: (String, Boolean) -> Unit = { _, _ -> },
    onEnableAllVega: () -> Unit = {},
    onDisableAllVega: () -> Unit = {},
    onEnableRecommendedVega: () -> Unit = {},
    onSyncVegaManifest: () -> Unit = {},
    onTestVegaProvider: (String) -> Unit = {},
    onTestAllVegaProviders: () -> Unit = {},
    onClearCache: () -> Unit = {},
    onClearWatchHistory: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }
    val qualityHelper = remember { PlaybackProvider() }

    var isLinking by remember { mutableStateOf(false) }
    var authError by remember { mutableStateOf<String?>(null) }
    var showClearCacheDialog by remember { mutableStateOf(false) }
    var showClearHistoryDialog by remember { mutableStateOf(false) }

    val activePreset = remember(preferences.guestAvatarId) {
        GuestAvatars.byId(preferences.guestAvatarId)
    }
    val activeResCode = remember(preferences.preferredStreamQuality) {
        qualityHelper.resolveResolutionCode(preferences.preferredStreamQuality)
    }
    val normalizedAudioPref = remember(preferences.preferredAudioLanguage) {
        NxshaAudioPolicy.normalizeCode(preferences.preferredAudioLanguage)
    }

    val healthyActiveVegaCount = remember(vegaProviders, vegaRuntimeHealth, vegaEffectiveActive, vegaStreamingCount) {
        if (!vegaEffectiveActive) {
            0
        } else if (vegaProviders.isEmpty()) {
            vegaStreamingCount
        } else {
            val now = System.currentTimeMillis()
            vegaProviders.count { item ->
                val rt = vegaRuntimeHealth[item.manifest.value.lowercase()]
                    ?: vegaRuntimeHealth[item.manifest.value]
                !item.manifest.disabled &&
                    item.switchState.isEnabled &&
                    rt?.isCoolingDown(now) != true &&
                    item.compatibility.level != VegaCompatibilityLevel.UNAVAILABLE &&
                    item.compatibility.level != VegaCompatibilityLevel.DISABLED_UPSTREAM
            }
        }
    }

    val computedUnavailableCount = remember(vegaProviders, vegaRuntimeHealth, unavailableProvidersCount) {
        if (unavailableProvidersCount > 0) {
            unavailableProvidersCount
        } else {
            val now = System.currentTimeMillis()
            vegaProviders.count { item ->
                val rt = vegaRuntimeHealth[item.manifest.value.lowercase()]
                    ?: vegaRuntimeHealth[item.manifest.value]
                !item.manifest.disabled && (
                    rt?.isCoolingDown(now) == true ||
                        item.compatibility.level == VegaCompatibilityLevel.UNAVAILABLE ||
                        item.compatibility.level == VegaCompatibilityLevel.DISABLED_UPSTREAM
                    )
            }
        }
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(ObsidianBlack)
            .statusBarsPadding()
            .testTag("settings_screen_list"),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // 1. Clean Header
        item(key = "settings_header") {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Tune,
                    contentDescription = null,
                    tint = LumGold,
                    modifier = Modifier.size(24.dp)
                )
                Text(
                    text = "Settings",
                    style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.ExtraBold),
                    color = TextPrimary
                )
            }
        }

        // 2. Account Row
        item(key = "settings_account_card") {
            Surface(
                color = DeepSurface,
                shape = RoundedCornerShape(18.dp),
                border = BorderStroke(1.dp, SubtleBorder),
                modifier = Modifier.fillMaxWidth()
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
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        UserAvatarBadge(
                            authSession = authSession,
                            guestAvatarId = preferences.guestAvatarId,
                            size = 46.dp,
                            onClick = {}
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            when (authSession) {
                                is AuthSession.GoogleUser -> {
                                    Text(
                                        text = authSession.displayName.ifBlank { "LUMTV Member" },
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                        color = TextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.CloudDone,
                                            contentDescription = null,
                                            tint = SuccessGreen,
                                            modifier = Modifier.size(13.dp)
                                        )
                                        Text(
                                            text = authSession.email,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = TextSecondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                else -> {
                                    Text(
                                        text = activePreset.name,
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                        color = TextPrimary
                                    )
                                    Text(
                                        text = "Guest Profile · On Device",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TextSecondary
                                    )
                                }
                            }
                        }

                        if (authSession !is AuthSession.GoogleUser) {
                            Button(
                                onClick = {
                                    authError = null
                                    isLinking = true
                                    onGoogleSignInClicked(
                                        context = context,
                                        credentialManager = credentialManager,
                                        onAuthSuccess = {
                                            isLinking = false
                                            onGoogleSignInSuccess()
                                        },
                                        onAuthError = { msg ->
                                            isLinking = false
                                            authError = msg
                                        },
                                        scope = scope,
                                        onAuthCancelled = { isLinking = false }
                                    )
                                },
                                enabled = !isLinking,
                                shape = CircleShape,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = LumGold,
                                    contentColor = Color.White
                                ),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 40.dp)
                                    .testTag("settings_google_sign_in_button")
                            ) {
                                if (isLinking) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        color = Color.White,
                                        strokeWidth = 2.dp
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Rounded.AccountCircle,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "Sign In",
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold)
                                    )
                                }
                            }
                        } else {
                            OutlinedButton(
                                onClick = onSignOut,
                                shape = CircleShape,
                                border = BorderStroke(1.dp, SubtleBorder),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 40.dp)
                                    .testTag("settings_sign_out_button")
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.Logout,
                                    contentDescription = null,
                                    tint = TextPrimary,
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(modifier = Modifier.width(5.dp))
                                Text(
                                    text = "Sign Out",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = TextPrimary
                                )
                            }
                        }
                    }

                    if (authError != null) {
                        Text(
                            text = authError.orEmpty(),
                            style = MaterialTheme.typography.labelSmall,
                            color = ErrorCrimson
                        )
                    }
                }
            }
        }

        // 3. SECTION 1 — Streaming Engine (Strict Mutual Exclusion)
        item(key = "settings_streaming_engine_section") {
            val nxshaActive = !vegaEffectiveActive
            Surface(
                color = DeepSurface,
                shape = RoundedCornerShape(18.dp),
                border = BorderStroke(1.dp, SubtleBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("settings_engine_switcher_card")
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "Streaming Engine",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = TextPrimary
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Surface(
                            onClick = { if (!nxshaActive) onSelectNxshaEngine() },
                            shape = RoundedCornerShape(14.dp),
                            color = if (nxshaActive) LumGold.copy(alpha = 0.16f) else CardSurface,
                            border = BorderStroke(
                                1.2.dp,
                                if (nxshaActive) LumGold else SubtleBorder
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 64.dp)
                                .testTag("engine_mode_nxsha")
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Dns,
                                        contentDescription = null,
                                        tint = if (nxshaActive) LumGold else TextSecondary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = "Nxsha",
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.ExtraBold),
                                        color = if (nxshaActive) TextPrimary else TextSecondary
                                    )
                                }
                                Text(
                                    text = if (nxshaActive) "Active · Streaming" else "Disabled",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = if (nxshaActive) LumYellow else TextSecondary,
                                    maxLines = 1
                                )
                            }
                        }

                        Surface(
                            onClick = { if (!vegaEffectiveActive) onToggleVegaMaster(true) },
                            shape = RoundedCornerShape(14.dp),
                            color = if (vegaEffectiveActive) SuccessGreen.copy(alpha = 0.14f) else CardSurface,
                            border = BorderStroke(
                                1.2.dp,
                                if (vegaEffectiveActive) SuccessGreen else SubtleBorder
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 64.dp)
                                .testTag("engine_mode_vega")
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Extension,
                                        contentDescription = null,
                                        tint = if (vegaEffectiveActive) SuccessGreen else TextSecondary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = "Vega",
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.ExtraBold),
                                        color = if (vegaEffectiveActive) TextPrimary else TextSecondary
                                    )
                                }
                                Text(
                                    text = if (vegaEffectiveActive) "Active · Stream & DL" else "Off",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = if (vegaEffectiveActive) SuccessGreen else TextSecondary,
                                    maxLines = 1
                                )
                            }
                        }
                    }

                    Text(
                        text = if (vegaEffectiveActive) {
                            "Nxsha remains disabled while Vega is turned on."
                        } else {
                            "Turning on any Vega provider disables Nxsha automatically."
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary
                    )
                }
            }
        }

        // 4. SECTION 2 — Provider Management (Summary + Dedicated Manage Providers Screen)
        item(key = "settings_provider_management_section") {
            val nxshaCheck = providerHealthChecks[NxshaProvider.PROVIDER_ID]
            val activeServerSummary = preferences.preferredNxshaServer.ifBlank { "Auto Routing" }
            val nxshaStatusText = when (nxshaCheck?.status) {
                ProviderHealthStatus.HEALTHY -> "Online"
                ProviderHealthStatus.SLOW -> "Slow"
                else -> "Ready"
            }

            Surface(
                color = DeepSurface,
                shape = RoundedCornerShape(18.dp),
                border = BorderStroke(1.dp, SubtleBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("settings_provider_management_card")
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Provider Management",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = TextPrimary
                            )
                            Text(
                                text = buildString {
                                    if (vegaEffectiveActive) {
                                        append("$healthyActiveVegaCount healthy active")
                                    } else {
                                        append("Vega OFF")
                                    }
                                    if (computedUnavailableCount > 0) {
                                        append(" · $computedUnavailableCount unavailable")
                                    }
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = if (vegaEffectiveActive) LumYellow else TextSecondary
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
                            modifier = Modifier.testTag("vega_master_switch")
                        )
                    }

                    // Manage Providers Button -> Dedicated ManageProvidersScreen
                    Surface(
                        onClick = onOpenManageProviders,
                        color = CardSurface,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, LumGold.copy(alpha = 0.45f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 52.dp)
                            .testTag("settings_manage_providers_button")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Extension,
                                contentDescription = null,
                                tint = LumGold,
                                modifier = Modifier.size(20.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Manage Vega Providers",
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                    color = TextPrimary
                                )
                                Text(
                                    text = "Enable, search, filter, or retry unavailable sources",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Icon(
                                imageVector = Icons.Rounded.ChevronRight,
                                contentDescription = "Open Manage Providers",
                                tint = LumGold
                            )
                        }
                    }

                    // Nxsha Server Routing Row
                    Surface(
                        onClick = onOpenProviderSettings,
                        color = CardSurface,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, SubtleBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 52.dp)
                            .testTag("settings_provider_settings_button")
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
                                tint = if (vegaEffectiveActive) TextSecondary else LumGold,
                                modifier = Modifier.size(20.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Nxsha Server ($activeServerSummary)",
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                    color = if (vegaEffectiveActive) TextSecondary else TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = if (vegaEffectiveActive) "Disabled while Vega is active" else nxshaStatusText,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (vegaEffectiveActive) TextSecondary else LumYellow
                                )
                            }
                            Icon(
                                imageVector = Icons.Rounded.ChevronRight,
                                contentDescription = "Open Nxsha Server Settings",
                                tint = TextSecondary
                            )
                        }
                    }
                }
            }
        }

        // 5. SECTION 3 — Playback (Preferred Audio, Quality, Player Behavior)
        item(key = "settings_playback_section") {
            Surface(
                color = DeepSurface,
                shape = RoundedCornerShape(18.dp),
                border = BorderStroke(1.dp, SubtleBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("settings_playback_section")
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Text(
                        text = "Playback",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = TextPrimary
                    )

                    // Preferred Audio Track
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.GraphicEq,
                            contentDescription = null,
                            tint = LumGold,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "Preferred Audio Language",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = TextPrimary
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        val audioChoices = listOf(
                            "hi" to "Hindi",
                            "en" to "English",
                            "default" to "Original"
                        )
                        audioChoices.forEach { (code, label) ->
                            val active = normalizedAudioPref.equals(code, ignoreCase = true)
                            Surface(
                                onClick = { onSelectAudioLanguage(code) },
                                shape = CircleShape,
                                color = if (active) LumGold else CardSurface,
                                border = if (active) null else BorderStroke(1.dp, SubtleBorder),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("settings_audio_$code")
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontWeight = if (active) FontWeight.ExtraBold else FontWeight.Medium
                                    ),
                                    color = if (active) Color.White else TextPrimary,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.padding(vertical = 9.dp),
                                    maxLines = 1
                                )
                            }
                        }
                    }

                    HorizontalDivider(color = SubtleBorder.copy(alpha = 0.45f))

                    // Default Stream Quality
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.HighQuality,
                            contentDescription = null,
                            tint = LumGold,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "Preferred Quality",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = TextPrimary
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        PlaybackProvider.QUALITY_PILLS.forEach { (code, shortLabel, _) ->
                            val active = activeResCode.equals(code, ignoreCase = true)
                            Surface(
                                onClick = { onSelectStreamQuality(code) },
                                shape = CircleShape,
                                color = if (active) LumGold else CardSurface,
                                border = if (active) null else BorderStroke(1.dp, SubtleBorder),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("settings_quality_$shortLabel")
                            ) {
                                Text(
                                    text = shortLabel,
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontWeight = if (active) FontWeight.ExtraBold else FontWeight.Medium
                                    ),
                                    color = if (active) Color.White else TextPrimary,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.padding(vertical = 9.dp),
                                    maxLines = 1
                                )
                            }
                        }
                    }

                    HorizontalDivider(color = SubtleBorder.copy(alpha = 0.45f))

                    SettingsToggleRow(
                        label = "Auto-Select Preferred Audio",
                        checked = preferences.autoAudioSelectionEnabled,
                        onCheckedChange = onToggleAutoAudioSelection
                    )
                    SettingsToggleRow(
                        label = "Auto-Play Next Episode",
                        checked = preferences.autoPlayNextEpisode,
                        onCheckedChange = onToggleAutoPlayNextEpisode
                    )
                    SettingsToggleRow(
                        label = "Automatic Source Fallback",
                        subtitle = "Switch automatically if the current source fails",
                        checked = preferences.autoProviderFallback,
                        onCheckedChange = onToggleAutoProviderFallback
                    )
                    SettingsToggleRow(
                        label = "Data Saver",
                        subtitle = "Prefer efficient resolution on metered data",
                        checked = preferences.dataSaverEnabled,
                        onCheckedChange = onToggleDataSaver
                    )
                    SettingsToggleRow(
                        label = "Picture-in-Picture",
                        checked = preferences.pipEnabledByDefault,
                        onCheckedChange = onTogglePipByDefault
                    )
                }
            }
        }

        // 6. SECTION 4 — Downloads & Storage
        item(key = "settings_storage_and_cache") {
            val formattedDownloads = if (downloadsStorageBytes > 0L) {
                DownloadRecord.formatBytes(downloadsStorageBytes)
            } else {
                "0 MB"
            }
            val freeSpaceText = if (availableStorageBytes > 0L) {
                " · ${DownloadRecord.formatBytes(availableStorageBytes)} free"
            } else {
                ""
            }
            Surface(
                color = DeepSurface,
                shape = RoundedCornerShape(18.dp),
                border = BorderStroke(1.dp, SubtleBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("settings_downloads_section")
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Download,
                            contentDescription = null,
                            tint = LumGold,
                            modifier = Modifier.size(18.dp)
                        )
                        Column {
                            Text(
                                text = "Downloads & Storage",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = TextPrimary
                            )
                            Text(
                                text = "$formattedDownloads · $downloadsCount saved$freeSpaceText",
                                style = MaterialTheme.typography.labelSmall,
                                color = LumYellow
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        DownloadStorageTarget.entries.forEach { target ->
                            val active = preferences.downloadStorageTarget == target
                            Surface(
                                onClick = { onSelectDownloadStorageTarget(target) },
                                shape = RoundedCornerShape(10.dp),
                                color = if (active) LumGold else CardSurface,
                                border = if (active) null else BorderStroke(1.dp, SubtleBorder),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("settings_storage_${target.name.lowercase()}")
                            ) {
                                Text(
                                    text = target.label,
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontWeight = if (active) FontWeight.ExtraBold else FontWeight.Medium
                                    ),
                                    color = if (active) Color.White else TextPrimary,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.padding(vertical = 10.dp, horizontal = 8.dp),
                                    maxLines = 1
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { showClearCacheDialog = true },
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, SubtleBorder),
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 44.dp)
                                .testTag("settings_clear_cache_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Cached,
                                contentDescription = null,
                                tint = LumGold,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Clear Cache",
                                style = MaterialTheme.typography.labelMedium,
                                color = TextPrimary
                            )
                        }

                        OutlinedButton(
                            onClick = { showClearHistoryDialog = true },
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, SubtleBorder),
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 44.dp)
                                .testTag("settings_clear_history_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteSweep,
                                contentDescription = null,
                                tint = TextSecondary,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Clear History",
                                style = MaterialTheme.typography.labelMedium,
                                color = TextPrimary
                            )
                        }
                    }
                }
            }
        }

        // 7. Compact Footer
        item(key = "settings_footer") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "LUMTV v${BuildConfig.VERSION_NAME}",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary
                )
                if (authSession !is AuthSession.GoogleUser) {
                    TextButton(
                        onClick = onSignOut,
                        modifier = Modifier.testTag("settings_sign_out_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PersonOutline,
                            contentDescription = null,
                            tint = TextSecondary,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Switch Account",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(20.dp))
        }
    }

    if (showClearCacheDialog) {
        AlertDialog(
            onDismissRequest = { showClearCacheDialog = false },
            containerColor = DeepSurface,
            titleContentColor = TextPrimary,
            textContentColor = TextSecondary,
            title = { Text("Clear Temporary Cache?") },
            text = {
                Text("This removes cached posters and temporary link caches. Your Offline Downloads, Watchlist, and Watch History remain intact.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        showClearCacheDialog = false
                        onClearCache()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = LumGold, contentColor = Color.White)
                ) {
                    Text("Clear Cache")
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearCacheDialog = false }) {
                    Text("Cancel", color = TextSecondary)
                }
            }
        )
    }

    if (showClearHistoryDialog) {
        AlertDialog(
            onDismissRequest = { showClearHistoryDialog = false },
            containerColor = DeepSurface,
            titleContentColor = TextPrimary,
            textContentColor = TextSecondary,
            title = { Text("Clear Watch History?") },
            text = {
                Text("This clears your Continue Watching progress and recently watched history. Your Watchlist and Offline Downloads are not affected.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        showClearHistoryDialog = false
                        onClearWatchHistory()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ErrorCrimson, contentColor = Color.White)
                ) {
                    Text("Clear History")
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearHistoryDialog = false }) {
                    Text("Cancel", color = TextSecondary)
                }
            }
        )
    }
}

@Composable
private fun SettingsToggleRow(
    label: String,
    checked: Boolean,
    subtitle: String? = null,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                color = TextPrimary
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary
                )
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = LumGold,
                uncheckedThumbColor = TextSecondary,
                uncheckedTrackColor = CardSurface,
                uncheckedBorderColor = SubtleBorder
            )
        )
    }
}
