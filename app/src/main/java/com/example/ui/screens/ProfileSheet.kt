package com.example.ui.screens

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.PersonOutline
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import com.example.data.firebase.onGoogleSignInClicked
import com.example.data.playback.PlaybackProvider
import com.example.model.AuthSession
import com.example.model.DownloadStorageTarget
import com.example.model.GuestAvatars
import com.example.model.UserPreferences
import com.example.ui.components.DeveloperContactPills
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileSheet(
    authSession: AuthSession,
    preferences: UserPreferences,
    onDismiss: () -> Unit,
    onGoogleSignInSuccess: () -> Unit,
    onSignOut: () -> Unit,
    onSelectGuestAvatar: (String) -> Unit,
    onSelectAudioLanguage: (String) -> Unit = {},
    onSelectStreamQuality: (String) -> Unit = {},
    onToggleDataSaver: (Boolean) -> Unit = {},
    onSelectMaxQuality: (String) -> Unit = {},
    onToggleAutoSourceSelection: (Boolean) -> Unit = {},
    onToggleAutoProviderFallback: (Boolean) -> Unit = {},
    onToggleAutoPlayNextEpisode: (Boolean) -> Unit = {},
    onTogglePipByDefault: (Boolean) -> Unit = {},
    onSelectDownloadStorageTarget: (DownloadStorageTarget) -> Unit = {},
    onToggleWatchmode: (Boolean) -> Unit = {},
    onOpenProviderSettings: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }
    val qualityHelper = remember { PlaybackProvider() }

    var isLinking by remember { mutableStateOf(false) }
    var authError by remember { mutableStateOf<String?>(null) }

    val activePreset = remember(preferences.guestAvatarId) {
        GuestAvatars.byId(preferences.guestAvatarId)
    }
    val activeResCode = remember(preferences.preferredStreamQuality) {
        qualityHelper.resolveResolutionCode(preferences.preferredStreamQuality)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = DeepSurface,
        contentColor = TextPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 4.dp)
        ) {
            // Minimal Account Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                UserAvatarBadge(
                    authSession = authSession,
                    guestAvatarId = preferences.guestAvatarId,
                    size = 48.dp,
                    onClick = {}
                )
                Column(modifier = Modifier.weight(1f)) {
                    when (authSession) {
                        is AuthSession.GoogleUser -> {
                            Text(
                                text = authSession.displayName.ifBlank { "LUMTV Member" },
                                style = MaterialTheme.typography.titleMedium,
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
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        else -> {
                            Text(
                                text = activePreset.name,
                                style = MaterialTheme.typography.titleMedium,
                                color = TextPrimary
                            )
                            Text(
                                text = "Guest Profile",
                                style = MaterialTheme.typography.bodySmall,
                                color = LumYellow
                            )
                        }
                    }
                }
            }

            // Guest Avatar Picker (shown only in Guest Mode)
            if (authSession !is AuthSession.GoogleUser) {
                Spacer(modifier = Modifier.height(12.dp))
                LazyRow(
                    contentPadding = PaddingValues(end = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(GuestAvatars.all, key = { it.id }) { preset ->
                        val selected = preset.id == preferences.guestAvatarId
                        val itemScale by animateFloatAsState(
                            targetValue = if (selected) 1.06f else 1f,
                            animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
                            label = "avatar_scale"
                        )
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .scale(itemScale)
                                .clickable { onSelectGuestAvatar(preset.id) }
                                .testTag("guest_avatar_${preset.id}")
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .background(
                                        Brush.linearGradient(listOf(preset.startColor, preset.endColor))
                                    )
                                    .border(
                                        width = if (selected) 2.5.dp else 1.dp,
                                        color = if (selected) LumGold else preset.ringColor.copy(alpha = 0.45f),
                                        shape = CircleShape
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = preset.icon,
                                    contentDescription = preset.name,
                                    tint = Color.White,
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                            if (selected) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .size(16.dp)
                                        .clip(CircleShape)
                                        .background(LumGold)
                                        .border(1.5.dp, DeepSurface, CircleShape),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Check,
                                        contentDescription = "Selected",
                                        tint = ObsidianBlack,
                                        modifier = Modifier.size(11.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))
                if (authError != null) {
                    Text(
                        text = authError.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = ErrorCrimson,
                        modifier = Modifier.padding(bottom = 8.dp)
                    )
                }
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
                        contentColor = ObsidianBlack
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("profile_google_sign_in_button")
                ) {
                    if (isLinking) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            color = ObsidianBlack,
                            strokeWidth = 2.dp
                        )
                    } else {
                        Icon(Icons.Rounded.AccountCircle, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Sync with Google", fontWeight = FontWeight.Bold)
                    }
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            // Audio Track (Wide 12-language single-name pills)
            Text(
                text = "Audio Track",
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                color = TextSecondary
            )
            Spacer(modifier = Modifier.height(3.dp))
            Text(
                text = "Automatically switches to English if your chosen track isn't available",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary.copy(alpha = 0.78f)
            )
            Spacer(modifier = Modifier.height(10.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(PlaybackProvider.SUPPORTED_LANGUAGES, key = { it.first }) { (code, label) ->
                    val active = preferences.preferredAudioLanguage.equals(code, ignoreCase = true)
                    Surface(
                        onClick = { onSelectAudioLanguage(code) },
                        shape = CircleShape,
                        color = if (active) LumGold else CardSurface,
                        border = if (active) null else BorderStroke(1.dp, SubtleBorder),
                        modifier = Modifier.testTag("profile_audio_lang_$code")
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = if (active) FontWeight.ExtraBold else FontWeight.Medium
                            ),
                            color = if (active) ObsidianBlack else TextPrimary,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                            maxLines = 1
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(18.dp))

            // Streaming Quality (Auto default + 480p / 720p / 1080p / 4K)
            Text(
                text = "Streaming Quality",
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                color = TextSecondary
            )
            Spacer(modifier = Modifier.height(3.dp))
            Text(
                text = "Auto adapts to your connection speed and saves mobile data",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary.copy(alpha = 0.78f)
            )
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf(
                    Triple("auto", "Auto", "Auto"),
                    Triple("480p", "480p Data Saver", "480p"),
                    Triple("720p", "720p HD", "720p"),
                    Triple("1080p", "1080p Full HD", "1080p"),
                    Triple("2160p", "2160p 4K UHD", "4K")
                ).forEach { (code, prefValue, shortLabel) ->
                    val active = activeResCode.equals(code, ignoreCase = true)
                    Surface(
                        onClick = { onSelectStreamQuality(prefValue) },
                        shape = CircleShape,
                        color = if (active) LumGold else CardSurface,
                        border = if (active) null else BorderStroke(1.dp, SubtleBorder),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("profile_quality_$shortLabel")
                    ) {
                        Text(
                            text = shortLabel,
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = if (active) FontWeight.ExtraBold else FontWeight.Medium
                            ),
                            color = if (active) ObsidianBlack else TextPrimary,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(vertical = 10.dp),
                            maxLines = 1
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Max Quality Cap (for Auto mode)
            Text(
                text = "Max Auto Quality",
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                color = TextSecondary
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                PlaybackProvider.MAX_QUALITY_PILLS.forEach { (code, label) ->
                    val active = preferences.preferredMaxQuality.equals(code, ignoreCase = true)
                    Surface(
                        onClick = { onSelectMaxQuality(code) },
                        shape = CircleShape,
                        color = if (active) LumGold else CardSurface,
                        border = if (active) null else BorderStroke(1.dp, SubtleBorder),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("profile_max_quality_$label")
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = if (active) FontWeight.ExtraBold else FontWeight.Medium
                            ),
                            color = if (active) ObsidianBlack else TextPrimary,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(vertical = 9.dp),
                            maxLines = 1
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(18.dp))

            // Compact Playback & Data Preferences
            Text(
                text = "Playback & Data",
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                color = TextSecondary
            )
            Spacer(modifier = Modifier.height(8.dp))
            Surface(
                color = CardSurface,
                shape = MaterialTheme.shapes.medium,
                border = BorderStroke(1.dp, SubtleBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    ProfileToggleRow(
                        label = "Data Saver",
                        checked = preferences.dataSaverEnabled,
                        onCheckedChange = onToggleDataSaver
                    )
                    ProfileToggleRow(
                        label = "Automatic Source Selection",
                        checked = preferences.autoSourceSelection,
                        onCheckedChange = onToggleAutoSourceSelection
                    )
                    ProfileToggleRow(
                        label = "Automatic Provider Fallback",
                        checked = preferences.autoProviderFallback,
                        onCheckedChange = onToggleAutoProviderFallback
                    )
                    ProfileToggleRow(
                        label = "Auto-Play Next Episode",
                        checked = preferences.autoPlayNextEpisode,
                        onCheckedChange = onToggleAutoPlayNextEpisode
                    )
                    ProfileToggleRow(
                        label = "Picture-in-Picture",
                        checked = preferences.pipEnabledByDefault,
                        onCheckedChange = onTogglePipByDefault
                    )
                    ProfileToggleRow(
                        label = "Watchmode OTT Availability (India)",
                        subtitle = "Off by default · Official OTT links only (never direct streams)",
                        checked = preferences.watchmodeEnabled,
                        onCheckedChange = onToggleWatchmode
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            Text(
                text = "Download Storage",
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                color = TextSecondary
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                DownloadStorageTarget.entries.forEach { target ->
                    val active = preferences.downloadStorageTarget == target
                    Surface(
                        onClick = { onSelectDownloadStorageTarget(target) },
                        shape = RoundedCornerShape(12.dp),
                        color = if (active) LumGold else CardSurface,
                        border = if (active) null else BorderStroke(1.dp, SubtleBorder),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("profile_storage_${target.name.lowercase()}")
                    ) {
                        Text(
                            text = target.label,
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = if (active) FontWeight.ExtraBold else FontWeight.Medium
                            ),
                            color = if (active) ObsidianBlack else TextPrimary,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(vertical = 11.dp, horizontal = 8.dp),
                            maxLines = 1
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Clean Provider Settings & Health Dashboard entry point
            Surface(
                onClick = onOpenProviderSettings,
                color = CardSurface,
                shape = MaterialTheme.shapes.medium,
                border = BorderStroke(1.dp, LumGold.copy(alpha = 0.4f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("profile_provider_settings_button")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Dns,
                        contentDescription = null,
                        tint = LumGold,
                        modifier = Modifier.size(20.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Provider Settings",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = TextPrimary
                        )
                        Text(
                            text = "Manage free API hubs, providers & health status",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }
                    Icon(
                        imageVector = Icons.Rounded.ChevronRight,
                        contentDescription = "Open Provider Settings",
                        tint = TextSecondary
                    )
                }
            }

            Spacer(modifier = Modifier.height(18.dp))

            Text(
                text = "Free API Credits & Attribution",
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                color = TextSecondary
            )
            Spacer(modifier = Modifier.height(8.dp))
            Surface(
                color = CardSurface,
                shape = MaterialTheme.shapes.medium,
                border = BorderStroke(1.dp, SubtleBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("profile_api_attribution_card")
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "Catalog: TMDB API v3 (Non-commercial, not endorsed by TMDB) & Cinemeta",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                    Text(
                        text = "Series Fallback: TVmaze Public API (CC BY-SA)",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                    Text(
                        text = "Anime Metadata: AniList GraphQL · Subtitles: OpenSubtitles REST",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
            }

            Spacer(modifier = Modifier.height(18.dp))

            // Minimal Developer Contact Links (Telegram & Instagram)
            Text(
                text = "Developer",
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                color = TextSecondary
            )
            Spacer(modifier = Modifier.height(8.dp))
            DeveloperContactPills()

            Spacer(modifier = Modifier.height(18.dp))

            OutlinedButton(
                onClick = onSignOut,
                shape = CircleShape,
                border = BorderStroke(1.dp, SubtleBorder),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = TextPrimary),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("profile_sign_out_button")
            ) {
                Icon(
                    imageVector = if (authSession is AuthSession.GoogleUser) Icons.AutoMirrored.Rounded.Logout else Icons.Rounded.PersonOutline,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (authSession is AuthSession.GoogleUser) "Sign Out" else "Switch Account",
                    style = MaterialTheme.typography.labelLarge
                )
            }

            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

@Composable
private fun ProfileToggleRow(
    label: String,
    checked: Boolean,
    subtitle: String? = null,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 14.dp, vertical = 6.dp),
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
                checkedThumbColor = ObsidianBlack,
                checkedTrackColor = LumGold,
                uncheckedThumbColor = TextSecondary,
                uncheckedTrackColor = DeepSurface,
                uncheckedBorderColor = SubtleBorder
            )
        )
    }
}
