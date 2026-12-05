package com.example.ui.screens

import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.core.net.toUri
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
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.work.WorkManager
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.R
import com.example.data.download.DownloadRepository
import com.example.data.playback.NetworkQualityAdvisor
import com.example.data.playback.NxshaAudioPolicy
import com.example.data.playback.NxshaResolutionPolicy
import com.example.data.playback.PlaybackProvider
import com.example.model.AudioLanguageResolver
import java.util.Locale
import com.example.vega.SmartAudioFilter
import com.example.vega.SmartContentFilterEngine
import com.example.vega.SmartContentFilterState
import com.example.vega.SmartQualityFilter
import com.example.vega.SmartSortOrder
import com.example.vega.SmartVegaProviderRecommendation
import com.example.vega.UnavailableSourceEntry
import com.example.model.CastMember
import com.example.model.DownloadOption
import com.example.model.DownloadRecord
import com.example.model.DownloadState
import com.example.model.EpisodeItem
import com.example.model.MediaDetails
import com.example.model.MediaItem
import com.example.model.MediaType
import com.example.model.PlaybackServer
import com.example.model.PlayerLaunchRequest
import com.example.model.PreStreamTrackSummary
import com.example.model.SubtitleCandidate
import com.example.model.UiState
import com.example.model.WatchHistoryItem
import com.example.service.DownloadWorker
import com.example.ui.components.LumTvErrorCard
import com.example.ui.components.MediaSectionRow
import com.example.ui.components.ShimmerDetailsDiscoverySkeleton
import com.example.ui.components.lumTvSharedPosterBounds
import com.example.ui.theme.CardSurface
import com.example.ui.theme.DeepSurface
import com.example.ui.theme.ElevatedSurface
import com.example.ui.theme.ErrorCrimson
import com.example.ui.theme.LumAmber
import com.example.ui.theme.LumGold
import com.example.ui.theme.LumYellow
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.RatingGold
import com.example.ui.theme.SubtleBorder
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import kotlinx.coroutines.flow.catch

@Composable
fun DetailsScreen(
    previewMedia: MediaItem,
    transitionKey: String,
    detailsState: UiState<MediaDetails>,
    isSaved: Boolean,
    resumeHistory: WatchHistoryItem?,
    episodeProgressMap: Map<String, WatchHistoryItem> = emptyMap(),
    downloads: List<DownloadRecord> = emptyList(),
    defaultAudioLanguage: String = PlaybackProvider.DEFAULT_AUDIO_LANG,
    defaultStreamQuality: String = PlaybackProvider.DEFAULT_QUALITY_PREF,
    dataSaverEnabled: Boolean = false,
    resolveDownloadOptions: (MediaItem, Int, Int, String) -> List<DownloadOption> = { _, _, _, _ -> emptyList() },
    resolveDownloadOptionsAsync: (suspend (MediaItem, Int, Int, String) -> List<DownloadOption>)? = null,
    resolveVerifiedDownloadCandidates: (suspend (MediaItem, Int, Int, String) -> Pair<List<DownloadOption>, List<UnavailableSourceEntry>>)? = null,
    resolveStreamingServersAsync: (suspend (MediaItem, Int, Int, String) -> List<PlaybackServer>)? = null,
    unavailableProviders: List<UnavailableSourceEntry> = emptyList(),
    onRetryUnavailableProvider: (String) -> Unit = {},
    onSelectAudioLanguage: (String) -> Unit = {},
    onSelectStreamQuality: (String) -> Unit = {},
    onStartDownload: (MediaItem, DownloadOption, Int, Int, String) -> Unit = { _, _, _, _, _ -> },
    onCopyDownloadLink: (DownloadOption) -> Unit = {},
    onPauseDownload: (String) -> Unit = {},
    onResumeDownload: (String) -> Unit = {},
    onRetryDownload: (String) -> Unit = {},
    onCancelDownload: (DownloadRecord) -> Unit = {},
    onOpenDownloadsTab: () -> Unit = {},
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onToggleWatchlist: (MediaItem) -> Unit,
    onPlayRequest: (PlayerLaunchRequest) -> Unit,
    onOpenSimilar: (MediaItem, String) -> Unit,
    subtitles: List<SubtitleCandidate> = emptyList(),
    subtitleStatusMessage: String? = null,
    preStreamTracks: PreStreamTrackSummary = PreStreamTrackSummary(),
    vegaActive: Boolean = false,
    smartVegaRecommendations: List<SmartVegaProviderRecommendation> = emptyList(),
    onActivateVegaProviderForDownload: (String, MediaItem, Int, Int, String, (List<DownloadOption>, List<UnavailableSourceEntry>) -> Unit) -> Unit = { _, _, _, _, _, _ -> },
    onSwitchToVegaForDownloads: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)

    val context = LocalContext.current
    val resolvedDetails = (detailsState as? UiState.Success)?.data
    val media = resolvedDetails?.item ?: previewMedia
    val seasons = resolvedDetails?.seasons.orEmpty()
    val qualityHelper = remember { PlaybackProvider() }
    val activePreStream = remember(preStreamTracks, media.mediaKey) {
        preStreamTracks.takeIf { it.mediaKey == media.mediaKey }
    }
    val isPlayableStreamResolved = remember(media, activePreStream, vegaActive) {
        vegaActive ||
            media.hasNxshaPlayableId ||
            activePreStream?.resolvedDirectServers?.isNotEmpty() == true ||
            !media.previewStreamUrl.isNullOrBlank()
    }
    val isStreamMetadataVerified = remember(activePreStream) {
        activePreStream != null && (activePreStream.isLiveSynced || activePreStream.isVerifiedManifest)
    }
    val genuineAudioOptions = remember(activePreStream, isStreamMetadataVerified) {
        if (!isStreamMetadataVerified) {
            emptyList()
        } else {
            activePreStream?.availableAudioOptions
                ?.filterNot { (_, label) -> NxshaAudioPolicy.isSubtitleOrCaptionLabel(label) }
                ?.distinctBy { it.first.lowercase() }
                .orEmpty()
        }
    }
    val effectiveHasHindi = remember(
        media.isHindiDubbed,
        media.spokenLanguages,
        genuineAudioOptions
    ) {
        media.isHindiDubbed ||
            media.spokenLanguages.any {
                !NxshaAudioPolicy.isSubtitleOrCaptionLabel(it) && (
                    it.contains("hindi", ignoreCase = true) ||
                        it.equals("hi", ignoreCase = true) ||
                        it.equals("hin", ignoreCase = true)
                    )
            } ||
            genuineAudioOptions.any { (code, label) ->
                code.equals("hi", ignoreCase = true) ||
                    code.equals("hin", ignoreCase = true) ||
                    label.contains("hindi", ignoreCase = true)
            }
    }
    val effectiveHasEnglish = remember(
        media.originalLanguage,
        media.spokenLanguages,
        genuineAudioOptions
    ) {
        media.originalLanguage.equals("English", ignoreCase = true) ||
            media.spokenLanguages.any {
                !NxshaAudioPolicy.isSubtitleOrCaptionLabel(it) && (
                    it.equals("English", ignoreCase = true) ||
                        it.equals("en", ignoreCase = true) ||
                        it.equals("eng", ignoreCase = true)
                    )
            } ||
            genuineAudioOptions.any { (code, label) ->
                code.equals("en", ignoreCase = true) ||
                    code.equals("eng", ignoreCase = true) ||
                    label.contains("eng", ignoreCase = true)
            }
    }
    val effectiveAudioBadge = remember(effectiveHasHindi, media.originalLanguage, isStreamMetadataVerified) {
        when {
            effectiveHasHindi -> AudioLanguageResolver.resolveStrictAudioBadge(hasHindi = true)
            media.originalLanguage.isNotBlank() -> "${media.originalLanguage} Audio"
            isStreamMetadataVerified -> AudioLanguageResolver.resolveStrictAudioBadge(hasHindi = false)
            else -> ""
        }
    }
    val genuineQualityOptions = remember(activePreStream, isStreamMetadataVerified) {
        if (!isStreamMetadataVerified) {
            emptyList()
        } else {
            activePreStream?.availableQualityOptions.orEmpty()
        }
    }

    var selectedSeasonIndex by remember(media.mediaKey, seasons.size) { mutableIntStateOf(0) }
    var userManuallyPickedAudio by remember(media.mediaKey) { mutableStateOf(false) }
    var userManuallyPickedQuality by remember(media.mediaKey) { mutableStateOf(false) }
    var selectedAudioLang by remember(media.mediaKey, defaultAudioLanguage) {
        mutableStateOf(
            NxshaAudioPolicy.normalizeCode(
                defaultAudioLanguage.ifBlank { PlaybackProvider.DEFAULT_AUDIO_LANG }
            )
        )
    }
    var selectedResolutionCode by remember(media.mediaKey, defaultStreamQuality) {
        mutableStateOf(
            if (qualityHelper.isAutoQuality(defaultStreamQuality)) {
                "auto"
            } else {
                qualityHelper.resolveResolutionCode(defaultStreamQuality)
            }
        )
    }

    LaunchedEffect(genuineAudioOptions, activePreStream?.isLiveSynced, activePreStream?.activeAudioLabel) {
        if (genuineAudioOptions.isNotEmpty()) {
            val liveLabel = activePreStream?.takeIf { it.isLiveSynced }?.activeAudioLabel.orEmpty()
            val liveMatch = if (liveLabel.isNotBlank()) {
                genuineAudioOptions.firstOrNull { it.second.equals(liveLabel, ignoreCase = true) }
            } else {
                null
            }
            if (liveMatch != null && !userManuallyPickedAudio) {
                selectedAudioLang = liveMatch.first
            } else if (genuineAudioOptions.none { it.first.equals(selectedAudioLang, ignoreCase = true) }) {
                selectedAudioLang = genuineAudioOptions.first().first
            }
        }
    }
    LaunchedEffect(genuineQualityOptions, activePreStream?.isLiveSynced, activePreStream?.activeQualityLabel) {
        if (genuineQualityOptions.isNotEmpty()) {
            val liveQuality = activePreStream?.takeIf { it.isLiveSynced }?.activeQualityLabel.orEmpty()
            val liveQCode = when {
                liveQuality.equals("4K", ignoreCase = true) -> "2160p"
                liveQuality.endsWith("p", ignoreCase = true) -> liveQuality.lowercase()
                else -> ""
            }
            val liveMatch = if (liveQCode.isNotBlank()) {
                genuineQualityOptions.firstOrNull { it.first.equals(liveQCode, ignoreCase = true) }
            } else {
                null
            }
            if (liveMatch != null && !userManuallyPickedQuality && !selectedResolutionCode.equals("auto", ignoreCase = true)) {
                selectedResolutionCode = liveMatch.first
            } else if (!userManuallyPickedQuality &&
                !selectedResolutionCode.equals("auto", ignoreCase = true) &&
                genuineQualityOptions.none { it.first.equals(selectedResolutionCode, ignoreCase = true) }
            ) {
                val concreteNearest480Plus = genuineQualityOptions
                    .filter { (code, _) -> !code.equals("auto", ignoreCase = true) }
                    .minByOrNull { (code, _) -> NetworkQualityAdvisor.resolutionLadderRank(code) }
                selectedResolutionCode = (concreteNearest480Plus ?: genuineQualityOptions.first()).first
            }
        }
    }

    var downloadTargetEpisode by remember(media.mediaKey) { mutableStateOf<EpisodeItem?>(null) }
    var showDownloadSheet by remember(media.mediaKey) { mutableStateOf(false) }
    var initialSourceSheetTab by remember(media.mediaKey) { mutableIntStateOf(1) } // 0 = Streaming, 1 = Downloads
    var showAudioPickerSheet by remember(media.mediaKey) { mutableStateOf(false) }
    var showQualityPickerSheet by remember(media.mediaKey) { mutableStateOf(false) }
    var overviewExpanded by remember(media.mediaKey) { mutableStateOf(false) }

    val activeAudioLabel = remember(selectedAudioLang, genuineAudioOptions) {
        genuineAudioOptions.firstOrNull { it.first.equals(selectedAudioLang, ignoreCase = true) }?.second
            ?: qualityHelper.resolveAudioTrackLabel(selectedAudioLang)
    }
    val activeQualityShort = remember(selectedResolutionCode) {
        when (selectedResolutionCode.lowercase()) {
            "direct" -> "Direct"
            "auto" -> "Auto"
            else -> qualityHelper.resolveQualityShortTag(selectedResolutionCode)
        }
    }

    val activeHeroEpisode: EpisodeItem? = remember(media.mediaType, seasons, resumeHistory) {
        if (media.mediaType != MediaType.SERIES || seasons.isEmpty()) null
        else {
            val allEps = seasons.flatMap { it.episodes }
            if (resumeHistory != null && !resumeHistory.completed && resumeHistory.seasonNumber > 0) {
                allEps.firstOrNull {
                    it.seasonNumber == resumeHistory.seasonNumber &&
                        it.episodeNumber == resumeHistory.episodeNumber
                } ?: allEps.firstOrNull()
            } else {
                allEps.firstOrNull()
            }
        }
    }

    val saveScale by animateFloatAsState(
        targetValue = if (isSaved) 1.08f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
        label = "details_bookmark_scale"
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(ObsidianBlack)
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .navigationBarsPadding(),
            contentPadding = PaddingValues(bottom = 36.dp)
        ) {
            // 1. Signature Expanding Cinema Hero Artwork
            item(key = "details_hero") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(372.dp)
                        .lumTvSharedPosterBounds(
                            transitionKey = transitionKey,
                            cornerRadius = 0.dp
                        )
                ) {
                    AsyncImage(
                        model = media.posterUrl.ifBlank { media.backdropUrl },
                        contentDescription = media.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )

                    if (media.backdropUrl.isNotBlank() && media.backdropUrl != media.posterUrl) {
                        AsyncImage(
                            model = ImageRequest.Builder(context)
                                .data(media.backdropUrl)
                                .crossfade(350)
                                .build(),
                            contentDescription = media.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }

                    // Cinema vignette scrim
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    colorStops = arrayOf(
                                        0.0f to ObsidianBlack.copy(alpha = 0.72f),
                                        0.38f to Color.Transparent,
                                        0.74f to ObsidianBlack.copy(alpha = 0.88f),
                                        1.0f to ObsidianBlack
                                    )
                                )
                            )
                    )

                    // Top Navigation Overlay
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .statusBarsPadding()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            onClick = onBack,
                            shape = CircleShape,
                            color = ObsidianBlack.copy(alpha = 0.68f),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)),
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("details_back_button")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                    contentDescription = "Back",
                                    tint = Color.White
                                )
                            }
                        }

                        Surface(
                            onClick = {
                                val shareText = buildString {
                                    append("Watch ${media.title}")
                                    if (media.releaseYear.isNotBlank()) append(" (${media.releaseYear})")
                                    append(" on LUMTV")
                                }
                                val intent = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_SUBJECT, media.title)
                                    putExtra(Intent.EXTRA_TEXT, shareText)
                                }
                                runCatching {
                                    context.startActivity(Intent.createChooser(intent, "Share ${media.title}"))
                                }
                            },
                            shape = CircleShape,
                            color = ObsidianBlack.copy(alpha = 0.68f),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)),
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("details_share_button")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.Share,
                                    contentDescription = "Share",
                                    tint = Color.White,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }

                    // Poster + Title & Metadata Overlay
                    Row(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .width(84.dp)
                                .aspectRatio(2f / 3f)
                                .clip(RoundedCornerShape(14.dp))
                                .background(CardSurface)
                                .border(1.dp, LumGold.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                        ) {
                            AsyncImage(
                                model = media.posterUrl.ifBlank { media.backdropUrl },
                                contentDescription = media.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        }

                        Column(modifier = Modifier.weight(1f)) {
                            if (effectiveAudioBadge.isNotBlank()) {
                                Surface(
                                    color = if (effectiveHasHindi) LumGold else Color.White.copy(alpha = 0.14f),
                                    shape = CircleShape,
                                    border = if (effectiveHasHindi) null else BorderStroke(1.dp, Color.White.copy(alpha = 0.2f)),
                                    modifier = Modifier.testTag("details_hero_audio_badge")
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.GraphicEq,
                                            contentDescription = "Audio label",
                                            tint = if (effectiveHasHindi) Color.White else LumYellow,
                                            modifier = Modifier.size(12.dp)
                                        )
                                        Text(
                                            text = effectiveAudioBadge,
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.ExtraBold),
                                            color = Color.White
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.height(6.dp))
                            }
                            Text(
                                text = media.title,
                                style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.ExtraBold),
                                color = TextPrimary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (media.rating > 0.0) {
                                    Icon(
                                        imageVector = Icons.Rounded.Star,
                                        contentDescription = null,
                                        tint = RatingGold,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Text(
                                        text = media.formattedRating,
                                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                        color = TextPrimary
                                    )
                                }
                                if (media.releaseYear.isNotBlank()) {
                                    Text(
                                        text = if (media.rating > 0.0) "· ${media.releaseYear}" else media.releaseYear,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = TextPrimary.copy(alpha = 0.88f)
                                    )
                                }
                                media.runtimeMinutes?.let { runtime ->
                                    Text(
                                        text = if (media.rating > 0.0 || media.releaseYear.isNotBlank()) "· ${runtime}m" else "${runtime}m",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = TextSecondary
                                    )
                                }
                                if (media.sourceProviderName.isNotBlank()) {
                                    Surface(
                                        color = Color.White.copy(alpha = 0.12f),
                                        shape = RoundedCornerShape(6.dp),
                                        modifier = Modifier.testTag("details_provider_source_chip")
                                    ) {
                                        Text(
                                            text = media.sourceProviderName,
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                            color = LumYellow,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 2. Modern Quick Audio & Quality Bar + Play & Download Buttons + Overview
            item(key = "details_actions") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 8.dp)
                ) {
                    val canResume = resumeHistory != null && !resumeHistory.completed && resumeHistory.positionMs > 1500L
                    val showAudioSelector = genuineAudioOptions.size > 1
                    val showQualitySelector = genuineQualityOptions.size > 1

                    if (showAudioSelector || showQualitySelector) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            if (showAudioSelector) {
                                Surface(
                                    onClick = { showAudioPickerSheet = true },
                                    color = CardSurface,
                                    shape = RoundedCornerShape(14.dp),
                                    border = BorderStroke(1.dp, SubtleBorder),
                                    modifier = Modifier
                                        .weight(1f)
                                        .defaultMinSize(minHeight = 52.dp)
                                        .testTag("details_audio_selector")
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.GraphicEq,
                                            contentDescription = null,
                                            tint = LumGold,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "Audio Track",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = TextSecondary,
                                                maxLines = 1
                                            )
                                            Text(
                                                text = activeAudioLabel,
                                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                                color = TextPrimary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        Icon(
                                            imageVector = Icons.Rounded.KeyboardArrowDown,
                                            contentDescription = "Select audio track",
                                            tint = TextSecondary,
                                            modifier = Modifier.size(17.dp)
                                        )
                                    }
                                }
                            }

                            if (showQualitySelector) {
                                Surface(
                                    onClick = { showQualityPickerSheet = true },
                                    color = CardSurface,
                                    shape = RoundedCornerShape(14.dp),
                                    border = BorderStroke(1.dp, SubtleBorder),
                                    modifier = Modifier
                                        .weight(1f)
                                        .defaultMinSize(minHeight = 52.dp)
                                        .testTag("details_quality_selector")
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.HighQuality,
                                            contentDescription = null,
                                            tint = LumGold,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "Resolution",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = TextSecondary,
                                                maxLines = 1
                                            )
                                            Text(
                                                text = activeQualityShort,
                                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                                color = TextPrimary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        Icon(
                                            imageVector = Icons.Rounded.KeyboardArrowDown,
                                            contentDescription = "Select resolution",
                                            tint = TextSecondary,
                                            modifier = Modifier.size(17.dp)
                                        )
                                    }
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(12.dp))
                    }

                    // Primary Watch / Resume button
                    Button(
                        onClick = {
                            if (!isPlayableStreamResolved) {
                                Toast.makeText(
                                    context,
                                    "No playable stream ID matched for this title",
                                    Toast.LENGTH_SHORT
                                ).show()
                            } else if (media.mediaType == MediaType.SERIES && activeHeroEpisode != null) {
                                val seasonEps = seasons
                                    .firstOrNull { it.seasonNumber == activeHeroEpisode.seasonNumber }
                                    ?.episodes.orEmpty()
                                onPlayRequest(
                                    PlayerLaunchRequest(
                                        media = media,
                                        seasonNumber = activeHeroEpisode.seasonNumber,
                                        episodeNumber = activeHeroEpisode.episodeNumber,
                                        episodeTitle = activeHeroEpisode.title,
                                        resumePositionMs = if (canResume) resumeHistory.positionMs else 0L,
                                        episodesInSeason = seasonEps,
                                        initialAudioLang = selectedAudioLang,
                                        initialResolution = selectedResolutionCode
                                    )
                                )
                            } else {
                                onPlayRequest(
                                    PlayerLaunchRequest(
                                        media = media,
                                        resumePositionMs = if (canResume) resumeHistory.positionMs else 0L,
                                        initialAudioLang = selectedAudioLang,
                                        initialResolution = selectedResolutionCode
                                    )
                                )
                            }
                        },
                        enabled = isPlayableStreamResolved || detailsState !is UiState.Loading,
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = LumGold,
                            contentColor = Color.White
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .testTag("details_play_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = when {
                                !isPlayableStreamResolved && detailsState is UiState.Loading ->
                                    "Loading..."
                                !isPlayableStreamResolved ->
                                    "Coming Soon"
                                canResume && resumeHistory.seasonNumber > 0 ->
                                    "${stringResource(R.string.resume_playback)} S${resumeHistory.seasonNumber}E${resumeHistory.episodeNumber}"
                                canResume -> stringResource(R.string.resume_playback)
                                media.mediaType == MediaType.SERIES && activeHeroEpisode != null ->
                                    "Watch ${activeHeroEpisode.codeLabel}"
                                else -> stringResource(R.string.watch_now)
                            },
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.ExtraBold),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    val activeDownloadForTarget = remember(downloads, media.mediaKey, activeHeroEpisode) {
                        val targetSeason = activeHeroEpisode?.seasonNumber ?: 0
                        val targetEpisode = activeHeroEpisode?.episodeNumber ?: 0
                        downloads.firstOrNull { rec ->
                            rec.mediaKey == media.mediaKey &&
                                rec.seasonNumber == targetSeason &&
                                rec.episodeNumber == targetEpisode
                        } ?: downloads.firstOrNull { it.mediaKey == media.mediaKey }
                    }

                    // Side-by-side Download & Watchlist Buttons
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                val completedRec = activeDownloadForTarget?.takeIf {
                                    it.state == DownloadState.COMPLETED && it.localFilePath.isNotBlank()
                                }
                                if (completedRec != null) {
                                    val offlineMedia = media.copy(
                                        previewStreamUrl = "file://${completedRec.localFilePath}"
                                    )
                                    onPlayRequest(
                                        PlayerLaunchRequest(
                                            media = offlineMedia,
                                            seasonNumber = completedRec.seasonNumber,
                                            episodeNumber = completedRec.episodeNumber,
                                            episodeTitle = completedRec.episodeTitle,
                                            resumePositionMs = if (canResume) resumeHistory.positionMs else 0L,
                                            initialAudioLang = selectedAudioLang,
                                            initialResolution = completedRec.resolution.lowercase()
                                        )
                                    )
                                } else {
                                    downloadTargetEpisode = activeHeroEpisode
                                    initialSourceSheetTab = 1
                                    showDownloadSheet = true
                                }
                            },
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(
                                1.dp,
                                when (activeDownloadForTarget?.state) {
                                    DownloadState.COMPLETED -> SuccessGreen
                                    DownloadState.DOWNLOADING, DownloadState.QUEUED -> LumYellow
                                    else -> LumGold.copy(alpha = 0.65f)
                                }
                            ),
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = when (activeDownloadForTarget?.state) {
                                    DownloadState.COMPLETED -> SuccessGreen
                                    DownloadState.DOWNLOADING, DownloadState.QUEUED -> LumYellow
                                    else -> LumGold
                                }
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("details_download_button")
                        ) {
                            when (activeDownloadForTarget?.state) {
                                DownloadState.DOWNLOADING, DownloadState.QUEUED -> {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        color = LumYellow,
                                        strokeWidth = 2.dp
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "${activeDownloadForTarget.progressPercent.coerceIn(1, 99)}%",
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                        maxLines = 1
                                    )
                                }
                                DownloadState.COMPLETED -> {
                                    Icon(
                                        imageVector = Icons.Rounded.Check,
                                        contentDescription = "Downloaded",
                                        modifier = Modifier.size(19.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "Downloaded",
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                        maxLines = 1
                                    )
                                }
                                else -> {
                                    Icon(
                                        imageVector = Icons.Rounded.Download,
                                        contentDescription = "Download",
                                        modifier = Modifier.size(19.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "Download",
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                        maxLines = 1
                                    )
                                }
                            }
                        }

                        OutlinedButton(
                            onClick = { onToggleWatchlist(media) },
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(
                                1.dp,
                                if (isSaved) LumGold else SubtleBorder
                            ),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = if (isSaved) LumGold.copy(alpha = 0.14f) else Color.Transparent,
                                contentColor = if (isSaved) LumGold else TextPrimary
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .scale(saveScale)
                                .testTag("details_watchlist_button")
                        ) {
                            Icon(
                                imageVector = if (isSaved) Icons.Rounded.Bookmark else Icons.Outlined.BookmarkAdd,
                                contentDescription = if (isSaved) "Remove from Watchlist" else "Add to Watchlist",
                                modifier = Modifier.size(19.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (isSaved) "In Watchlist" else "Watchlist",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                maxLines = 1
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    OutlinedButton(
                        onClick = {
                            downloadTargetEpisode = activeHeroEpisode
                            initialSourceSheetTab = 0
                            showDownloadSheet = true
                        },
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, SubtleBorder),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = CardSurface.copy(alpha = 0.65f),
                            contentColor = TextPrimary
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("details_sources_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Dns,
                            contentDescription = null,
                            tint = LumGold,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Streaming & Download Sources",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    if (media.genres.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(14.dp))
                        Text(
                            text = media.genres.joinToString("  ·  "),
                            style = MaterialTheme.typography.labelLarge,
                            color = LumYellow
                        )
                    }

                    Spacer(modifier = Modifier.height(10.dp))
                    val overviewText = media.overview.ifBlank { "Watch in crisp quality on LUMTV." }
                    Text(
                        text = overviewText,
                        style = MaterialTheme.typography.bodyLarge,
                        color = TextSecondary,
                        maxLines = if (overviewExpanded) 12 else 3,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (overviewText.length > 95) {
                        Box(
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .clickable { overviewExpanded = !overviewExpanded }
                                .padding(vertical = 8.dp)
                                .testTag("details_overview_toggle"),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            Text(
                                text = if (overviewExpanded) "Show Less" else "Read More",
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                color = LumGold
                            )
                        }
                    }

                    val castPreview = resolvedDetails?.cast.orEmpty()
                    if (castPreview.isNotEmpty()) {
                        val actorsLine = castPreview.filterNot { it.role.equals("Director", true) }
                            .take(4)
                            .joinToString(", ") { it.name }
                        val directorLine = castPreview.filter {
                            it.role.equals("Director", true) || it.role.equals("Creator", true)
                        }
                            .take(2)
                            .joinToString(", ") { it.name }

                        Spacer(modifier = Modifier.height(8.dp))
                        if (actorsLine.isNotBlank()) {
                            Text(
                                text = "Starring: $actorsLine",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary.copy(alpha = 0.9f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (directorLine.isNotBlank()) {
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = "Director / Creator: $directorLine",
                                style = MaterialTheme.typography.bodySmall,
                                color = LumYellow.copy(alpha = 0.88f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    val animeMeta = resolvedDetails?.animeMetadata ?: media.animeMetadata
                    if (animeMeta != null) {
                        Spacer(modifier = Modifier.height(10.dp))
                        val metaSummary = buildList {
                            animeMeta.season?.let { s ->
                                val yr = animeMeta.seasonYear?.toString().orEmpty()
                                add("$s $yr".trim())
                            }
                            animeMeta.episodesCount?.let { add("$it Episodes") }
                            animeMeta.averageScore?.let { add("AniList $it%") }
                        }.joinToString(" · ")
                        Surface(
                            color = CardSurface,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, SubtleBorder),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("details_anilist_metadata_banner")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = metaSummary.ifBlank { "AniList Metadata" },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = LumYellow,
                                    modifier = Modifier.weight(1f)
                                )
                                Surface(
                                    color = LumGold.copy(alpha = 0.16f),
                                    shape = RoundedCornerShape(6.dp)
                                ) {
                                    Text(
                                        text = "Info",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                        color = LumGold,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        }
                    }

                    if (subtitles.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        val subSummary = "Subtitles: ${subtitles.map { it.languageLabel }.distinct().joinToString(" / ")}"
                        Text(
                            text = subSummary,
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary
                        )
                    }

                    val offers = resolvedDetails?.ottOffers ?: media.ottOffers
                    if (offers.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = "Where to Watch",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = TextSecondary
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(offers, key = { "${it.sourceId}_${it.type}" }) { offer ->
                                Surface(
                                    onClick = {
                                        if (offer.webUrl.startsWith("https://")) {
                                            runCatching {
                                                context.startActivity(Intent(Intent.ACTION_VIEW, offer.webUrl.toUri()))
                                            }
                                        }
                                    },
                                    color = CardSurface,
                                    shape = CircleShape,
                                    border = BorderStroke(1.dp, SubtleBorder)
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Text(
                                            text = "${offer.sourceName} (${offer.type})",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = LumYellow
                                        )
                                        if (offer.webUrl.startsWith("https://")) {
                                            Icon(
                                                imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                                contentDescription = "Open ${offer.sourceName}",
                                                tint = TextSecondary,
                                                modifier = Modifier.size(12.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    val attrNote = resolvedDetails?.attributionNote ?: media.attributionNote
                    if (!attrNote.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = attrNote,
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary.copy(alpha = 0.78f)
                        )
                    }
                }
            }

            // 3. Cast & Crew Portraits, Seasons & Episodes, Similar Titles
            when (detailsState) {
                UiState.Loading -> {
                    item(key = "details_cast_skeleton") {
                        ShimmerDetailsDiscoverySkeleton(
                            isSeries = media.mediaType == MediaType.SERIES
                        )
                    }
                }
                is UiState.Error -> {
                    item(key = "details_error") {
                        LumTvErrorCard(message = detailsState.message, onRetry = onRetry)
                    }
                }
                is UiState.Success -> {
                    val details = detailsState.data

                    if (details.cast.isNotEmpty()) {
                        item(key = "details_cast") {
                            Spacer(modifier = Modifier.height(18.dp))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 20.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Groups,
                                        contentDescription = null,
                                        tint = LumGold,
                                        modifier = Modifier.size(22.dp)
                                    )
                                    Text(
                                        text = "Cast & Crew",
                                        style = MaterialTheme.typography.headlineMedium,
                                        color = TextPrimary
                                    )
                                }
                                Text(
                                    text = "${details.cast.size} People",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = LumYellow
                                )
                            }
                            Spacer(modifier = Modifier.height(12.dp))
                            val uniqueCast = remember(details.cast) {
                                details.cast.distinctBy { "${it.name}_${it.role}" }
                            }
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 20.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier.testTag("details_cast_row")
                            ) {
                                items(
                                    items = uniqueCast,
                                    key = { "${it.name}_${it.role}" }
                                ) { member ->
                                    CastPortraitCard(member = member)
                                }
                            }
                        }
                    }

                    if (details.seasons.isNotEmpty()) {
                        val activeSeason = details.seasons.getOrElse(selectedSeasonIndex) { details.seasons.first() }
                        item(key = "season_selector") {
                            Spacer(modifier = Modifier.height(24.dp))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 20.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.PlaylistPlay,
                                        contentDescription = null,
                                        tint = LumGold,
                                        modifier = Modifier.size(22.dp)
                                    )
                                    Text(
                                        text = "Episodes",
                                        style = MaterialTheme.typography.headlineMedium,
                                        color = TextPrimary
                                    )
                                }
                                Text(
                                    text = "${activeSeason.episodes.size} Episodes",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = LumYellow
                                )
                            }
                            Spacer(modifier = Modifier.height(10.dp))
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 20.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                items(details.seasons.size) { index ->
                                    val season = details.seasons[index]
                                    val selected = index == selectedSeasonIndex
                                    Surface(
                                        onClick = { selectedSeasonIndex = index },
                                        shape = CircleShape,
                                        color = if (selected) LumGold else CardSurface,
                                        border = if (selected) null else BorderStroke(1.dp, SubtleBorder)
                                    ) {
                                        Text(
                                            text = season.name,
                                            style = MaterialTheme.typography.labelLarge.copy(
                                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                            ),
                                            color = if (selected) Color.White else TextPrimary,
                                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                                        )
                                    }
                                }
                            }
                            Spacer(modifier = Modifier.height(12.dp))
                        }

                        val uniqueEpisodes = activeSeason.episodes.distinctBy {
                            "${it.seasonNumber}_${it.episodeNumber}_${it.id}"
                        }
                        items(uniqueEpisodes, key = { "${it.seasonNumber}_${it.episodeNumber}_${it.id}" }) { ep ->
                            val epKey = com.example.data.local.ContinueWatchingRepository.buildEpisodeKey(
                                media.mediaKey,
                                ep.seasonNumber,
                                ep.episodeNumber
                            )
                            val epProgress = episodeProgressMap[epKey] ?: resumeHistory?.takeIf {
                                it.seasonNumber == ep.seasonNumber && it.episodeNumber == ep.episodeNumber
                            }
                            val epResumeMs = if (
                                epProgress != null &&
                                !epProgress.completed &&
                                epProgress.positionMs > 0L
                            ) {
                                epProgress.positionMs
                            } else {
                                0L
                            }
                            EpisodeCard(
                                episode = ep,
                                resumeItem = epProgress,
                                onPlay = {
                                    if (!isPlayableStreamResolved) {
                                        Toast.makeText(
                                            context,
                                            "No playable stream ID matched for this title",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    } else {
                                        onPlayRequest(
                                            PlayerLaunchRequest(
                                                media = media,
                                                seasonNumber = ep.seasonNumber,
                                                episodeNumber = ep.episodeNumber,
                                                episodeTitle = ep.title,
                                                resumePositionMs = epResumeMs,
                                                episodesInSeason = activeSeason.episodes,
                                                initialAudioLang = selectedAudioLang,
                                                initialResolution = selectedResolutionCode
                                            )
                                        )
                                    }
                                },
                                onDownload = {
                                    downloadTargetEpisode = ep
                                    initialSourceSheetTab = 1
                                    showDownloadSheet = true
                                }
                            )
                        }
                    }

                    if (details.similar.isNotEmpty()) {
                        item(key = "details_similar") {
                            Spacer(modifier = Modifier.height(26.dp))
                            MediaSectionRow(
                                title = "More Like This",
                                sectionKey = "similar_${media.mediaKey}",
                                icon = Icons.Rounded.Movie,
                                items = details.similar,
                                onItemClick = onOpenSimilar
                            )
                        }
                    }
                }
            }
        }

        if (showAudioPickerSheet && genuineAudioOptions.size > 1) {
            DetailsSelectionBottomSheet(
                title = stringResource(R.string.player_audio),
                subtitle = "Available audio tracks",
                options = genuineAudioOptions,
                selectedId = selectedAudioLang,
                onSelect = { code ->
                    userManuallyPickedAudio = true
                    selectedAudioLang = code
                    onSelectAudioLanguage(code)
                    showAudioPickerSheet = false
                },
                onDismiss = { showAudioPickerSheet = false }
            )
        }

        if (showQualityPickerSheet && genuineQualityOptions.size > 1) {
            DetailsSelectionBottomSheet(
                title = stringResource(R.string.player_quality),
                subtitle = "Available stream resolutions",
                options = genuineQualityOptions,
                selectedId = selectedResolutionCode,
                onSelect = { code ->
                    userManuallyPickedQuality = true
                    selectedResolutionCode = code
                    onSelectStreamQuality(code)
                    showQualityPickerSheet = false
                },
                onDismiss = { showQualityPickerSheet = false }
            )
        }

        if (showDownloadSheet) {
            MultiResolutionDownloadSheet(
                media = media,
                episode = downloadTargetEpisode,
                initialTab = initialSourceSheetTab,
                initialAudioLang = selectedAudioLang,
                availableAudioOptions = genuineAudioOptions,
                preferredQualityCode = selectedResolutionCode,
                downloads = downloads,
                resolveOptions = resolveDownloadOptions,
                resolveOptionsAsync = resolveDownloadOptionsAsync,
                resolveVerifiedCandidates = resolveVerifiedDownloadCandidates,
                resolveStreamingServersAsync = resolveStreamingServersAsync,
                preStreamTracksKey = activePreStream,
                vegaActive = vegaActive,
                smartVegaRecommendations = smartVegaRecommendations,
                globalUnavailableProviders = unavailableProviders,
                onActivateVegaProviderForDownload = onActivateVegaProviderForDownload,
                onSwitchToVegaForDownloads = onSwitchToVegaForDownloads,
                onRetryUnavailableProvider = onRetryUnavailableProvider,
                onSelectAudio = { code ->
                    userManuallyPickedAudio = true
                    selectedAudioLang = code
                    onSelectAudioLanguage(code)
                },
                onWatchStreamingSource = { server ->
                    showDownloadSheet = false
                    val ep = downloadTargetEpisode
                    val seasonEps = if (ep != null) {
                        seasons.firstOrNull { it.seasonNumber == ep.seasonNumber }?.episodes.orEmpty()
                    } else emptyList()
                    val preferredRes = server.resolutionLabel.takeIf {
                        it.isNotBlank() && !it.equals("auto", ignoreCase = true)
                    }?.lowercase() ?: selectedResolutionCode
                    val canResumeHere = resumeHistory != null && !resumeHistory.completed && resumeHistory.positionMs > 1500L
                    onPlayRequest(
                        PlayerLaunchRequest(
                            media = media,
                            seasonNumber = ep?.seasonNumber ?: 0,
                            episodeNumber = ep?.episodeNumber ?: 0,
                            episodeTitle = ep?.title.orEmpty(),
                            resumePositionMs = if (canResumeHere) resumeHistory.positionMs else 0L,
                            episodesInSeason = seasonEps,
                            initialAudioLang = selectedAudioLang,
                            initialResolution = preferredRes,
                            preferredRepoId = server.repoId
                        )
                    )
                },
                onSelectDownload = { option ->
                    userManuallyPickedQuality = true
                    selectedResolutionCode = option.resolutionCode
                    if (option.isNxshaInPlayerDownload) {
                        showDownloadSheet = false
                        val ep = downloadTargetEpisode
                        val seasonEps = if (ep != null) {
                            seasons.firstOrNull { it.seasonNumber == ep.seasonNumber }?.episodes.orEmpty()
                        } else emptyList()
                        onPlayRequest(
                            PlayerLaunchRequest(
                                media = media,
                                seasonNumber = ep?.seasonNumber ?: 0,
                                episodeNumber = ep?.episodeNumber ?: 0,
                                episodeTitle = ep?.title.orEmpty(),
                                resumePositionMs = 0L,
                                episodesInSeason = seasonEps,
                                initialAudioLang = selectedAudioLang,
                                initialResolution = option.resolutionCode
                            )
                        )
                    } else {
                        onStartDownload(
                            media,
                            option,
                            downloadTargetEpisode?.seasonNumber ?: 0,
                            downloadTargetEpisode?.episodeNumber ?: 0,
                            downloadTargetEpisode?.title.orEmpty()
                        )
                    }
                },
                onPauseDownload = onPauseDownload,
                onResumeDownload = onResumeDownload,
                onRetryDownload = onRetryDownload,
                onCancelDownload = onCancelDownload,
                onPlayOffline = { rec ->
                    if (rec.localFilePath.isNotBlank()) {
                        showDownloadSheet = false
                        val offlineMedia = media.copy(previewStreamUrl = "file://${rec.localFilePath}")
                        onPlayRequest(
                            PlayerLaunchRequest(
                                media = offlineMedia,
                                seasonNumber = rec.seasonNumber,
                                episodeNumber = rec.episodeNumber,
                                episodeTitle = rec.episodeTitle,
                                resumePositionMs = 0L,
                                initialAudioLang = selectedAudioLang,
                                initialResolution = rec.resolution.lowercase()
                            )
                        )
                    }
                },
                onOpenDownloadsTab = {
                    showDownloadSheet = false
                    onOpenDownloadsTab()
                },
                onCopyLink = { option ->
                    onCopyDownloadLink(option)
                },
                onDismiss = { showDownloadSheet = false }
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DetailsSelectionBottomSheet(
    title: String,
    subtitle: String,
    options: List<Pair<String, String>>,
    selectedId: String,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = DeepSurface,
        contentColor = TextPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                color = TextPrimary
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )
            Spacer(modifier = Modifier.height(14.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                options.forEach { (id, label) ->
                    val active = id.equals(selectedId, ignoreCase = true)
                    Surface(
                        onClick = { onSelect(id) },
                        shape = RoundedCornerShape(14.dp),
                        color = if (active) LumGold.copy(alpha = 0.16f) else CardSurface,
                        border = BorderStroke(1.dp, if (active) LumGold else SubtleBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("details_picker_$id")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.titleSmall.copy(
                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium
                                ),
                                color = if (active) LumYellow else TextPrimary
                            )
                            if (active) {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = "Selected",
                                    tint = LumGold,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CastPortraitCard(member: CastMember) {
    val context = LocalContext.current
    val initials = remember(member.name) {
        member.name.trim().split(" ")
            .filter { it.isNotBlank() }
            .take(2)
            .joinToString("") { it.first().uppercase() }
            .ifBlank { "?" }
    }
    val isCrewLead = remember(member.role) {
        member.role.equals("Director", true) ||
            member.role.equals("Creator", true) ||
            member.role.equals("Writer", true)
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = CardSurface,
        border = BorderStroke(
            width = 1.dp,
            color = if (isCrewLead) LumGold.copy(alpha = 0.55f) else SubtleBorder
        ),
        modifier = Modifier
            .width(104.dp)
            .testTag("cast_card_${member.name.lowercase().replace(" ", "_")}")
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(76.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.linearGradient(
                            listOf(ElevatedSurface, ObsidianBlack)
                        )
                    )
                    .border(
                        width = 1.5.dp,
                        brush = Brush.linearGradient(
                            listOf(
                                LumGold.copy(alpha = 0.85f),
                                LumAmber.copy(alpha = 0.35f)
                            )
                        ),
                        shape = CircleShape
                    ),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = initials,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold),
                    color = LumYellow
                )
                if (!member.photoUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = ImageRequest.Builder(context)
                            .data(member.photoUrl)
                            .crossfade(250)
                            .build(),
                        contentDescription = member.name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(CircleShape)
                    )
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = member.name,
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                color = TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center
            )
            if (member.role.isNotBlank()) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = member.role,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isCrewLead) LumGold else TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

@Composable
private fun EpisodeCard(
    episode: EpisodeItem,
    onPlay: () -> Unit,
    onDownload: () -> Unit = {},
    resumeItem: WatchHistoryItem? = null
) {
    val hasProgress = resumeItem != null && resumeItem.positionMs > 0L
    val isWatched = resumeItem?.completed == true
    val progressFraction = when {
        isWatched -> 1f
        resumeItem != null && resumeItem.positionMs > 0L -> resumeItem.progressFraction.coerceIn(0.04f, 0.96f)
        else -> 0f
    }

    Surface(
        color = CardSurface,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(
            1.dp,
            if (hasProgress && !isWatched) LumGold.copy(alpha = 0.55f) else SubtleBorder
        ),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 6.dp)
            .clickable(onClick = onPlay)
            .testTag("episode_card_${episode.seasonNumber}_${episode.episodeNumber}")
    ) {
        Row(
            modifier = Modifier.padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .width(114.dp)
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(ElevatedSurface)
            ) {
                AsyncImage(
                    model = episode.stillUrl,
                    contentDescription = episode.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                Surface(
                    color = if (isWatched) SuccessGreen else LumGold,
                    shape = CircleShape,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(34.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (isWatched) Icons.Rounded.Check else Icons.Rounded.PlayArrow,
                            contentDescription = "Play ${episode.title}",
                            tint = Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                if (progressFraction > 0f) {
                    LinearProgressIndicator(
                        progress = { progressFraction },
                        color = if (isWatched) SuccessGreen else LumGold,
                        trackColor = ObsidianBlack.copy(alpha = 0.72f),
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .height(3.dp)
                    )
                }
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "${episode.episodeNumber}. ${episode.title}",
                    style = MaterialTheme.typography.titleSmall,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (episode.runtimeMinutes != null) {
                        Text(
                            text = "${episode.runtimeMinutes}m",
                            style = MaterialTheme.typography.labelSmall,
                            color = LumYellow
                        )
                    }
                    if (isWatched) {
                        Text(
                            text = stringResource(R.string.episode_watched),
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = SuccessGreen
                        )
                    } else if (resumeItem != null && resumeItem.positionMs > 0L) {
                        val remMins = resumeItem.remainingMinutes
                        val resumeWord = stringResource(R.string.resume_playback)
                        Text(
                            text = if (remMins > 0) "$resumeWord · ${remMins}m left" else resumeWord,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = LumGold
                        )
                    }
                }
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = episode.overview,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            IconButton(
                onClick = onDownload,
                modifier = Modifier.testTag("episode_download_${episode.seasonNumber}_${episode.episodeNumber}")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Download,
                    contentDescription = "Download ${episode.title}",
                    tint = LumGold,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MultiResolutionDownloadSheet(
    media: MediaItem,
    episode: EpisodeItem?,
    initialTab: Int = 1,
    initialAudioLang: String,
    availableAudioOptions: List<Pair<String, String>>,
    preferredQualityCode: String,
    downloads: List<DownloadRecord> = emptyList(),
    resolveOptions: (MediaItem, Int, Int, String) -> List<DownloadOption>,
    resolveOptionsAsync: (suspend (MediaItem, Int, Int, String) -> List<DownloadOption>)? = null,
    resolveVerifiedCandidates: (suspend (MediaItem, Int, Int, String) -> Pair<List<DownloadOption>, List<UnavailableSourceEntry>>)? = null,
    resolveStreamingServersAsync: (suspend (MediaItem, Int, Int, String) -> List<PlaybackServer>)? = null,
    preStreamTracksKey: Any? = null,
    vegaActive: Boolean = false,
    smartVegaRecommendations: List<SmartVegaProviderRecommendation> = emptyList(),
    globalUnavailableProviders: List<UnavailableSourceEntry> = emptyList(),
    onActivateVegaProviderForDownload: (String, MediaItem, Int, Int, String, (List<DownloadOption>, List<UnavailableSourceEntry>) -> Unit) -> Unit = { _, _, _, _, _, _ -> },
    onSwitchToVegaForDownloads: () -> Unit = {},
    onRetryUnavailableProvider: (String) -> Unit = {},
    onSelectAudio: (String) -> Unit,
    onWatchStreamingSource: (PlaybackServer) -> Unit = {},
    onSelectDownload: (DownloadOption) -> Unit,
    onPauseDownload: (String) -> Unit = {},
    onResumeDownload: (String) -> Unit = {},
    onRetryDownload: (String) -> Unit = {},
    onCancelDownload: (DownloadRecord) -> Unit = {},
    onPlayOffline: (DownloadRecord) -> Unit = {},
    onOpenDownloadsTab: () -> Unit = {},
    onCopyLink: (DownloadOption) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetContext = LocalContext.current
    val helper = remember { PlaybackProvider() }
    val targetSeason = episode?.seasonNumber ?: 0
    val targetEpisode = episode?.episodeNumber ?: 0
    var activeTab by remember(media.mediaKey, targetSeason, targetEpisode, initialTab) {
        mutableIntStateOf(initialTab.coerceIn(0, 1))
    }
    var asyncResolvedOptions by remember(media.mediaKey, targetSeason, targetEpisode) {
        mutableStateOf<List<DownloadOption>?>(null)
    }
    var streamingServers by remember(media.mediaKey, targetSeason, targetEpisode) {
        mutableStateOf<List<PlaybackServer>>(emptyList())
    }
    var isResolvingStreaming by remember(media.mediaKey, targetSeason, targetEpisode) {
        mutableStateOf(false)
    }
    var unavailableSources by remember(media.mediaKey, targetSeason, targetEpisode) {
        mutableStateOf<List<UnavailableSourceEntry>>(emptyList())
    }
    var unavailableExpanded by remember(media.mediaKey, targetSeason, targetEpisode) {
        mutableStateOf(false)
    }
    var verificationRefreshNonce by remember(media.mediaKey, targetSeason, targetEpisode) {
        mutableIntStateOf(0)
    }
    var activatingSmartProviderId by remember(media.mediaKey, targetSeason, targetEpisode) {
        mutableStateOf<String?>(null)
    }
    var sheetStreamFilter by remember(media.mediaKey, targetSeason, targetEpisode) {
        mutableStateOf(SmartContentFilterState())
    }
    var sheetDownloadFilter by remember(media.mediaKey, targetSeason, targetEpisode) {
        mutableStateOf(SmartContentFilterState())
    }
    var sheetDirectVideoOnly by remember(media.mediaKey, targetSeason, targetEpisode) {
        mutableStateOf(false)
    }

    val audioPool = remember(availableAudioOptions, asyncResolvedOptions) {
        val merged = linkedMapOf<String, String>()
        availableAudioOptions.forEach { (c, l) ->
            if (!NxshaAudioPolicy.isSubtitleOrCaptionLabel(l) && l.isNotBlank()) {
                merged[NxshaAudioPolicy.normalizeCode(c)] = l
            }
        }
        asyncResolvedOptions.orEmpty().forEach { opt ->
            val label = opt.audioLabel.trim()
            if (label.isNotBlank() && !NxshaAudioPolicy.isSubtitleOrCaptionLabel(label)) {
                val code = NxshaAudioPolicy.normalizeCode(label)
                merged.putIfAbsent(code, label)
            }
        }
        merged.entries
            .map { it.key to it.value }
            .sortedBy { (code, _) -> NxshaAudioPolicy.priorityRank(code) }
    }
    var userPickedSheetAudio by remember(media.mediaKey, targetSeason, targetEpisode) { mutableStateOf(false) }
    var chosenAudioLang by remember(initialAudioLang, media.mediaKey) {
        val validInitial = audioPool.firstOrNull { it.first.equals(initialAudioLang, ignoreCase = true) }?.first
            ?: audioPool.firstOrNull()?.first
            ?: NxshaAudioPolicy.normalizeCode(initialAudioLang.ifBlank { PlaybackProvider.DEFAULT_AUDIO_LANG })
        mutableStateOf(validInitial)
    }
    LaunchedEffect(audioPool) {
        if (!userPickedSheetAudio && audioPool.isNotEmpty()) {
            val preferredMatch = audioPool.firstOrNull { it.first.equals(initialAudioLang, ignoreCase = true) }
            val chosen = preferredMatch ?: audioPool.first()
            if (audioPool.none { it.first.equals(chosenAudioLang, ignoreCase = true) } || preferredMatch != null) {
                chosenAudioLang = chosen.first
            }
        }
    }
    val chosenAudioLabel = remember(chosenAudioLang, audioPool, media.originalLanguage) {
        audioPool.firstOrNull { it.first.equals(chosenAudioLang, ignoreCase = true) }?.second
            ?: media.originalLanguage.takeIf { it.isNotBlank() }
            ?: NxshaAudioPolicy.LABEL_DEFAULT
    }
    val syncOptions = remember(media.mediaKey, targetSeason, targetEpisode, chosenAudioLang, preStreamTracksKey, vegaActive) {
        resolveOptions(media, targetSeason, targetEpisode, chosenAudioLang)
    }
    var isResolvingDirectLinks by remember(media.mediaKey, targetSeason, targetEpisode, chosenAudioLang, vegaActive) {
        mutableStateOf(false)
    }
    LaunchedEffect(media.mediaKey, targetSeason, targetEpisode, chosenAudioLang, preStreamTracksKey, vegaActive, verificationRefreshNonce) {
        if (!vegaActive) {
            asyncResolvedOptions = null
            unavailableSources = emptyList()
            isResolvingDirectLinks = false
            return@LaunchedEffect
        }
        if (resolveVerifiedCandidates != null) {
            isResolvingDirectLinks = true
            val pair = runCatching {
                resolveVerifiedCandidates(media, targetSeason, targetEpisode, chosenAudioLang)
            }.getOrNull()
            asyncResolvedOptions = pair?.first.orEmpty()
            unavailableSources = pair?.second.orEmpty()
            isResolvingDirectLinks = false
        } else {
            val fetcher = resolveOptionsAsync ?: return@LaunchedEffect
            isResolvingDirectLinks = true
            val fetched = runCatching {
                fetcher(media, targetSeason, targetEpisode, chosenAudioLang)
            }.getOrNull()
            asyncResolvedOptions = fetched.orEmpty()
            unavailableSources = emptyList()
            isResolvingDirectLinks = false
        }
    }
    LaunchedEffect(activeTab, media.mediaKey, targetSeason, targetEpisode, chosenAudioLang, vegaActive, verificationRefreshNonce) {
        if (activeTab != 0) return@LaunchedEffect
        val streamer = resolveStreamingServersAsync ?: return@LaunchedEffect
        isResolvingStreaming = true
        val resolved = runCatching {
            streamer(media, targetSeason, targetEpisode, chosenAudioLang)
        }.getOrNull().orEmpty()
        streamingServers = resolved
        isResolvingStreaming = false
    }
    val downloadOptions = remember(asyncResolvedOptions, syncOptions, chosenAudioLang, chosenAudioLabel, preferredQualityCode) {
        val raw = asyncResolvedOptions ?: syncOptions
        val valid = raw.filter { it.isAuthorizedDirect }
        val isAutoPref = preferredQualityCode.isBlank() || preferredQualityCode.equals("auto", ignoreCase = true)
        val targetHeight = (NxshaResolutionPolicy.parseHeight(preferredQualityCode) ?: 0).takeIf { it > 0 } ?: 480
        val prefCode = NxshaAudioPolicy.normalizeCode(chosenAudioLang)
        valid.sortedWith(
            compareBy<DownloadOption> { opt ->
                val optCode = NxshaAudioPolicy.normalizeCode(opt.audioLabel)
                when {
                    opt.audioLabel.equals(chosenAudioLabel, ignoreCase = true) -> 0
                    prefCode != NxshaAudioPolicy.CODE_DEFAULT && optCode == prefCode -> 0
                    opt.audioLabel.contains("dual", ignoreCase = true) && prefCode == NxshaAudioPolicy.CODE_HINDI -> 1
                    else -> 2
                }
            }.thenBy { opt ->
                val h = NxshaResolutionPolicy.parseHeight(opt.resolutionCode) ?: 0
                if (isAutoPref || h <= 0) {
                    NxshaResolutionPolicy.rankNear480pOrMore(opt.resolutionCode)
                } else {
                    kotlin.math.abs(h - targetHeight)
                }
            }.thenBy { opt ->
                NxshaResolutionPolicy.rankNear480pOrMore(opt.resolutionCode)
            }
        )
    }
    val matchingDownloads = remember(downloads, media.mediaKey, targetSeason, targetEpisode) {
        val rawMatching = downloads.filter { rec ->
            rec.mediaKey == media.mediaKey &&
                (episode == null || (rec.seasonNumber == targetSeason && rec.episodeNumber == targetEpisode))
        }
        DownloadRepository.groupDuplicateFailedRecords(rawMatching)
    }

    val workProgressMap by produceState<Map<String, Pair<Int, Long>>>(
        initialValue = emptyMap(),
        key1 = sheetContext
    ) {
        val flow = runCatching {
            WorkManager.getInstance(sheetContext).getWorkInfosByTagFlow("lumtv_download")
        }.getOrNull() ?: return@produceState
        flow.catch { emit(emptyList()) }.collect { workInfos ->
            val updated = buildMap<String, Pair<Int, Long>> {
                workInfos.forEach { info ->
                    val key = info.progress.getString(DownloadWorker.KEY_DOWNLOAD_KEY)
                        ?: info.tags.firstOrNull { it.startsWith("lumtv_dl_") }?.removePrefix("lumtv_dl_")
                    if (!key.isNullOrBlank()) {
                        val pct = info.progress.getInt(DownloadWorker.KEY_PROGRESS_PERCENT, 0)
                        val spd = info.progress.getLong(DownloadWorker.KEY_SPEED_BPS, 0L)
                        put(key, pct to spd)
                    }
                }
            }
            value = updated
        }
    }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = DeepSurface,
        contentColor = TextPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .width(54.dp)
                        .aspectRatio(2f / 3f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(CardSurface)
                ) {
                    AsyncImage(
                        model = media.posterUrl.ifBlank { media.backdropUrl },
                        contentDescription = media.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (episode != null) "${media.title} · ${episode.codeLabel}" else media.title,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(5.dp))
                    Surface(
                        color = LumGold.copy(alpha = 0.16f),
                        shape = CircleShape,
                        border = BorderStroke(1.dp, LumGold.copy(alpha = 0.4f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.GraphicEq,
                                contentDescription = null,
                                tint = LumGold,
                                modifier = Modifier.size(13.dp)
                            )
                            Text(
                                text = if (activeTab == 0) {
                                    "$chosenAudioLabel · ${if (vegaActive) "Repository Streaming" else "Nxsha Streaming"}"
                                } else {
                                    "$chosenAudioLabel · Repository Downloads"
                                },
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = LumYellow
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Unified Streaming & Downloads segmented tabs
            Surface(
                color = CardSurface,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, SubtleBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val tabs = listOf(
                        0 to "Streaming",
                        1 to "Downloads"
                    )
                    tabs.forEach { (tabIdx, label) ->
                        val selected = activeTab == tabIdx
                        Surface(
                            onClick = { activeTab = tabIdx },
                            shape = RoundedCornerShape(10.dp),
                            color = if (selected) LumGold else Color.Transparent,
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 44.dp)
                                .testTag(
                                    if (tabIdx == 0) "source_sheet_tab_streaming"
                                    else "source_sheet_tab_downloads"
                                )
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Icon(
                                    imageVector = if (tabIdx == 0) Icons.Rounded.PlayArrow else Icons.Rounded.Download,
                                    contentDescription = null,
                                    tint = if (selected) Color.White else TextSecondary,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                    color = if (selected) Color.White else TextSecondary
                                )
                            }
                        }
                    }
                }
            }

            if (activeTab == 0) {
                Spacer(modifier = Modifier.height(14.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = if (vegaActive) "Verified Repository Streaming Sources" else "Verified Streaming Sources",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                        color = TextSecondary
                    )
                    IconButton(
                        onClick = { verificationRefreshNonce++ },
                        modifier = Modifier
                            .size(40.dp)
                            .testTag("source_sheet_streaming_refresh")
                    ) {
                        if (isResolvingStreaming) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                color = LumGold,
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = "Refresh streaming sources",
                                tint = LumGold,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(6.dp))
                val streamProviders = remember(streamingServers) {
                    streamingServers
                        .mapNotNull { srv ->
                            val id = srv.repoId.removePrefix("vega:").trim()
                            val label = srv.providerGroup.ifBlank { srv.name }.trim()
                            if (id.isNotBlank() && label.isNotBlank()) id to label else null
                        }
                        .distinctBy { it.first.lowercase(Locale.US) }
                }
                val filteredStreamingServers = remember(
                    streamingServers,
                    sheetStreamFilter,
                    chosenAudioLang,
                    preferredQualityCode,
                    media.originalLanguage
                ) {
                    if (sheetStreamFilter.isDefault) {
                        streamingServers
                    } else {
                        SmartContentFilterEngine.filterAndSortServers(
                            servers = streamingServers,
                            filter = sheetStreamFilter,
                            preferredAudioLang = chosenAudioLang,
                            preferredQuality = preferredQualityCode,
                            originalLanguage = media.originalLanguage,
                            fallbackToUnfiltered = false
                        )
                    }
                }
                if (streamingServers.isNotEmpty()) {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                        modifier = Modifier
                            .padding(bottom = 10.dp)
                            .testTag("streaming_sheet_smart_filters")
                    ) {
                        item(key = "sf_all") {
                            val active = sheetStreamFilter.isDefault
                            Surface(
                                onClick = { sheetStreamFilter = SmartContentFilterState() },
                                shape = CircleShape,
                                color = if (active) LumGold else CardSurface,
                                border = if (active) null else BorderStroke(1.dp, SubtleBorder)
                            ) {
                                Text(
                                    text = "All (${streamingServers.size})",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = if (active) Color.White else TextPrimary,
                                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp)
                                )
                            }
                        }
                        item(key = "sf_hindi") {
                            val active = sheetStreamFilter.audio == SmartAudioFilter.HINDI
                            Surface(
                                onClick = {
                                    sheetStreamFilter = sheetStreamFilter.copy(
                                        audio = if (active) SmartAudioFilter.PREFERRED else SmartAudioFilter.HINDI
                                    )
                                },
                                shape = CircleShape,
                                color = if (active) LumGold else CardSurface,
                                border = if (active) null else BorderStroke(1.dp, SubtleBorder)
                            ) {
                                Text(
                                    text = "Hindi / Dual",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = if (active) Color.White else TextPrimary,
                                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp)
                                )
                            }
                        }
                        listOf(
                            SmartQualityFilter.HD_720 to "720p",
                            SmartQualityFilter.FHD_1080 to "1080p",
                            SmartQualityFilter.UHD_4K to "4K"
                        ).forEach { (qFilter, qLabel) ->
                            item(key = "sf_$qLabel") {
                                val active = sheetStreamFilter.quality == qFilter
                                Surface(
                                    onClick = {
                                        sheetStreamFilter = sheetStreamFilter.copy(
                                            quality = if (active) SmartQualityFilter.PREFERRED else qFilter
                                        )
                                    },
                                    shape = CircleShape,
                                    color = if (active) LumGold else CardSurface,
                                    border = if (active) null else BorderStroke(1.dp, SubtleBorder)
                                ) {
                                    Text(
                                        text = qLabel,
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                        color = if (active) Color.White else TextPrimary,
                                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp)
                                    )
                                }
                            }
                        }
                        item(key = "sf_fastest") {
                            val active = sheetStreamFilter.sortOrder == SmartSortOrder.FASTEST
                            Surface(
                                onClick = {
                                    sheetStreamFilter = sheetStreamFilter.copy(
                                        sortOrder = if (active) SmartSortOrder.SMART_BEST else SmartSortOrder.FASTEST
                                    )
                                },
                                shape = CircleShape,
                                color = if (active) SuccessGreen.copy(alpha = 0.2f) else CardSurface,
                                border = BorderStroke(1.dp, if (active) SuccessGreen else SubtleBorder)
                            ) {
                                Text(
                                    text = "Fastest",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = if (active) SuccessGreen else TextPrimary,
                                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp)
                                )
                            }
                        }
                        if (streamProviders.size > 1) {
                            items(streamProviders, key = { "sf_prov_${it.first}" }) { (provId, provName) ->
                                val active = sheetStreamFilter.specificProviderId.equals(provId, ignoreCase = true)
                                Surface(
                                    onClick = {
                                        sheetStreamFilter = sheetStreamFilter.copy(
                                            specificProviderId = if (active) "" else provId
                                        )
                                    },
                                    shape = CircleShape,
                                    color = if (active) LumGold else CardSurface,
                                    border = if (active) null else BorderStroke(1.dp, SubtleBorder)
                                ) {
                                    Text(
                                        text = provName,
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                        color = if (active) Color.White else TextPrimary,
                                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp)
                                    )
                                }
                            }
                        }
                    }
                    filteredStreamingServers.firstOrNull()?.let { bestServer ->
                        Surface(
                            onClick = { onWatchStreamingSource(bestServer) },
                            color = SuccessGreen.copy(alpha = 0.14f),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, SuccessGreen.copy(alpha = 0.45f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 10.dp)
                                .testTag("streaming_best_pick_card")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Smart Best Stream",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                        color = SuccessGreen
                                    )
                                    Text(
                                        text = "${bestServer.name.ifBlank { bestServer.providerGroup }} · ${bestServer.resolutionLabel.ifBlank { "Auto" }}",
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                        color = TextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Surface(
                                    color = SuccessGreen,
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Text(
                                        text = "Watch Best",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                        color = Color.White,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                    )
                                }
                            }
                        }
                    }
                }
                if (isResolvingStreaming && streamingServers.isEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            color = LumGold,
                            strokeWidth = 2.dp
                        )
                        Text(
                            text = "Checking verified streaming sources...",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }
                } else if (streamingServers.isEmpty()) {
                    Surface(
                        color = CardSurface,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, SubtleBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "No verified streaming sources found right now. Try refreshing or switching providers in Settings.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                            modifier = Modifier.padding(14.dp)
                        )
                    }
                } else if (filteredStreamingServers.isEmpty()) {
                    Surface(
                        color = CardSurface,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, SubtleBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "No streaming sources match these filters.",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = { sheetStreamFilter = SmartContentFilterState() }) {
                                Text("Reset", color = LumGold)
                            }
                        }
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        filteredStreamingServers.forEachIndexed { idx, srv ->
                            val realAudios = srv.supportedLanguages
                                .filter { it.isNotBlank() && !it.equals("Default Audio", ignoreCase = true) }
                                .distinct()
                            val realQualities = srv.availableQualities
                                .filter { it.isNotBlank() && !it.equals("auto", ignoreCase = true) }
                                .ifEmpty {
                                    if (srv.providerType != com.example.model.StreamProviderType.WEB_EMBED) {
                                        listOfNotNull(
                                            srv.resolutionLabel.takeIf {
                                                it.isNotBlank() && !it.equals("auto", ignoreCase = true)
                                            }
                                        )
                                    } else {
                                        emptyList()
                                    }
                                }
                                .distinct()
                            Surface(
                                onClick = { onWatchStreamingSource(srv) },
                                color = if (idx == 0) LumGold.copy(alpha = 0.12f) else CardSurface,
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(1.dp, if (idx == 0) LumGold.copy(alpha = 0.6f) else SubtleBorder),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("streaming_source_card_$idx")
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Text(
                                                text = srv.name.ifBlank { srv.providerGroup.ifBlank { "Streaming Source" } },
                                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                                color = TextPrimary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f, fill = false)
                                            )
                                            Surface(
                                                color = if (idx == 0) SuccessGreen.copy(alpha = 0.16f) else ElevatedSurface,
                                                shape = RoundedCornerShape(6.dp)
                                            ) {
                                                Text(
                                                    text = if (idx == 0) "Best Match" else "Ready",
                                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                                    color = if (idx == 0) SuccessGreen else LumYellow,
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                )
                                            }
                                        }
                                        if (realAudios.isNotEmpty() || realQualities.isNotEmpty()) {
                                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                items(realAudios) { audio ->
                                                    val isHindi = audio.contains("hindi", ignoreCase = true)
                                                    Surface(
                                                        shape = RoundedCornerShape(6.dp),
                                                        color = if (isHindi) LumGold.copy(alpha = 0.16f) else ElevatedSurface
                                                    ) {
                                                        Text(
                                                            text = audio,
                                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                                            color = if (isHindi) LumGold else TextSecondary,
                                                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                                        )
                                                    }
                                                }
                                                items(realQualities) { quality ->
                                                    Surface(
                                                        shape = RoundedCornerShape(6.dp),
                                                        color = LumYellow.copy(alpha = 0.14f)
                                                    ) {
                                                        Text(
                                                            text = quality,
                                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                                            color = LumYellow,
                                                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                    Button(
                                        onClick = { onWatchStreamingSource(srv) },
                                        shape = RoundedCornerShape(10.dp),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = LumGold,
                                            contentColor = Color.White
                                        ),
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                        modifier = Modifier
                                            .defaultMinSize(minHeight = 40.dp)
                                            .testTag("streaming_source_watch_$idx")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.PlayArrow,
                                            contentDescription = "Watch",
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(
                                            text = "Watch",
                                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                val streamUnavailable = globalUnavailableProviders
                if (streamUnavailable.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(14.dp))
                    Surface(
                        color = CardSurface.copy(alpha = 0.7f),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, SubtleBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("streaming_sheet_unavailable_section")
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
                                    text = "Unavailable Providers (${streamUnavailable.size})",
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                    color = TextSecondary
                                )
                                Icon(
                                    imageVector = if (unavailableExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                    contentDescription = if (unavailableExpanded) "Collapse" else "Expand",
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
                                    streamUnavailable.forEach { entry ->
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                                Text(
                                                    text = entry.providerName,
                                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                                    color = TextPrimary,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    text = entry.reason,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = TextSecondary,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            OutlinedButton(
                                                onClick = {
                                                    onRetryUnavailableProvider(entry.providerId)
                                                    verificationRefreshNonce++
                                                },
                                                shape = CircleShape,
                                                border = BorderStroke(1.dp, SubtleBorder),
                                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                                modifier = Modifier.defaultMinSize(minHeight = 36.dp)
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

            if (activeTab == 1) {
            if (matchingDownloads.isNotEmpty()) {
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = "Downloads",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    color = LumYellow
                )
                Spacer(modifier = Modifier.height(8.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    matchingDownloads.forEach { rec ->
                        val wmEntry = workProgressMap[rec.id]
                        val effectivePercent = when (rec.state) {
                            DownloadState.COMPLETED -> 100
                            DownloadState.DOWNLOADING -> maxOf(rec.progressPercent, wmEntry?.first ?: 0).coerceIn(0, 100)
                            else -> rec.progressPercent.coerceIn(0, 100)
                        }
                        val effectiveSpeed = rec.speedBytesPerSec.takeIf { it > 0L } ?: (wmEntry?.second ?: 0L)
                        val speedLabel = when {
                            rec.formattedSpeed.isNotBlank() -> rec.formattedSpeed
                            effectiveSpeed >= 1_048_576L -> String.format(java.util.Locale.US, "%.1f MB/s", effectiveSpeed / 1_048_576.0)
                            effectiveSpeed >= 1_024L -> "${effectiveSpeed / 1_024L} KB/s"
                            else -> ""
                        }
                        val statusBadgeText = when (rec.state) {
                            DownloadState.QUEUED -> "Queued"
                            DownloadState.DOWNLOADING -> "Downloading"
                            DownloadState.PAUSED -> "Paused"
                            DownloadState.COMPLETED -> "Completed"
                            DownloadState.FAILED -> "Failed"
                            DownloadState.EXTERNAL_LINK -> "Link"
                        }
                        val statusColor = when (rec.state) {
                            DownloadState.COMPLETED -> SuccessGreen
                            DownloadState.FAILED -> ErrorCrimson
                            DownloadState.PAUSED -> LumAmber
                            else -> LumGold
                        }
                        Surface(
                            color = CardSurface,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, statusColor.copy(alpha = 0.5f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("download_sheet_task_${rec.resolution.lowercase()}")
                        ) {
                            Column(modifier = Modifier.padding(14.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Surface(
                                            color = statusColor.copy(alpha = 0.18f),
                                            shape = RoundedCornerShape(6.dp)
                                        ) {
                                            Text(
                                                text = "${rec.resolution} · $statusBadgeText",
                                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                                color = if (rec.state == DownloadState.DOWNLOADING) LumYellow else statusColor,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                            )
                                        }
                                        Text(
                                            text = rec.audioLabel,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = TextSecondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Text(
                                        text = "${effectivePercent}%",
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.ExtraBold),
                                        color = if (rec.state == DownloadState.COMPLETED) SuccessGreen else LumYellow,
                                        modifier = Modifier.testTag("download_sheet_progress_percent_${rec.resolution.lowercase()}")
                                    )
                                }
                                Spacer(modifier = Modifier.height(8.dp))
                                LinearProgressIndicator(
                                    progress = { (effectivePercent / 100f).coerceIn(0f, 1f) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(6.dp)
                                        .clip(CircleShape),
                                    color = statusColor,
                                    trackColor = SubtleBorder
                                )
                                val detailMetrics = listOfNotNull(
                                    rec.formattedFileSize.takeIf { it.isNotBlank() },
                                    speedLabel.takeIf { it.isNotBlank() },
                                    rec.formattedEta.takeIf { it.isNotBlank() }
                                ).joinToString(" · ")
                                if (detailMetrics.isNotBlank() || !rec.errorMessage.isNullOrBlank()) {
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Text(
                                        text = rec.errorMessage?.takeIf { rec.state == DownloadState.FAILED } ?: detailMetrics,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (rec.state == DownloadState.FAILED) ErrorCrimson else TextSecondary,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Spacer(modifier = Modifier.height(8.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    when (rec.state) {
                                        DownloadState.DOWNLOADING, DownloadState.QUEUED -> {
                                            OutlinedButton(
                                                onClick = { onPauseDownload(rec.id) },
                                                shape = RoundedCornerShape(10.dp),
                                                border = BorderStroke(1.dp, LumAmber.copy(alpha = 0.6f)),
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .defaultMinSize(minHeight = 48.dp)
                                                    .testTag("download_sheet_pause_${rec.resolution.lowercase()}")
                                            ) {
                                                Icon(Icons.Rounded.Pause, contentDescription = null, modifier = Modifier.size(16.dp))
                                                Spacer(modifier = Modifier.width(6.dp))
                                                Text("Pause")
                                            }
                                        }
                                        DownloadState.PAUSED -> {
                                            Button(
                                                onClick = { onResumeDownload(rec.id) },
                                                shape = RoundedCornerShape(10.dp),
                                                colors = ButtonDefaults.buttonColors(containerColor = LumGold, contentColor = Color.White),
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .defaultMinSize(minHeight = 48.dp)
                                                    .testTag("download_sheet_resume_${rec.resolution.lowercase()}")
                                            ) {
                                                Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                                                Spacer(modifier = Modifier.width(6.dp))
                                                Text("Resume")
                                            }
                                        }
                                        DownloadState.FAILED -> {
                                            Button(
                                                onClick = { onRetryDownload(rec.id) },
                                                shape = RoundedCornerShape(10.dp),
                                                colors = ButtonDefaults.buttonColors(containerColor = LumGold, contentColor = Color.White),
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .defaultMinSize(minHeight = 48.dp)
                                                    .testTag("download_sheet_retry_${rec.resolution.lowercase()}")
                                            ) {
                                                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                                Spacer(modifier = Modifier.width(6.dp))
                                                Text("Retry")
                                            }
                                        }
                                        DownloadState.COMPLETED -> {
                                            Button(
                                                onClick = { onPlayOffline(rec) },
                                                shape = RoundedCornerShape(10.dp),
                                                colors = ButtonDefaults.buttonColors(containerColor = SuccessGreen, contentColor = Color.White),
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .defaultMinSize(minHeight = 48.dp)
                                                    .testTag("download_sheet_play_offline_${rec.resolution.lowercase()}")
                                            ) {
                                                Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                                                Spacer(modifier = Modifier.width(6.dp))
                                                Text("Play Offline")
                                            }
                                        }
                                        DownloadState.EXTERNAL_LINK -> Unit
                                    }
                                    OutlinedButton(
                                        onClick = { onCancelDownload(rec) },
                                        shape = RoundedCornerShape(10.dp),
                                        border = BorderStroke(1.dp, SubtleBorder),
                                        modifier = Modifier
                                            .defaultMinSize(minHeight = 48.dp)
                                            .testTag("download_sheet_cancel_${rec.resolution.lowercase()}")
                                    ) {
                                        Icon(
                                            imageVector = if (rec.state == DownloadState.COMPLETED) Icons.Rounded.DeleteOutline else Icons.Rounded.Close,
                                            contentDescription = if (rec.state == DownloadState.COMPLETED) "Delete download" else "Cancel download",
                                            tint = TextSecondary,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(
                                            text = if (rec.state == DownloadState.COMPLETED) "Delete" else "Cancel",
                                            color = TextSecondary
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (audioPool.size > 1) {
                Spacer(modifier = Modifier.height(12.dp))
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.testTag("download_sheet_audio_chips")
                ) {
                    items(audioPool, key = { it.first }) { (code, label) ->
                        val active = code.equals(chosenAudioLang, ignoreCase = true)
                        Surface(
                            onClick = {
                                userPickedSheetAudio = true
                                chosenAudioLang = code
                                onSelectAudio(code)
                            },
                            shape = CircleShape,
                            color = if (active) LumGold else CardSurface,
                            border = if (active) null else BorderStroke(1.dp, SubtleBorder)
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium
                                ),
                                color = if (active) Color.White else TextPrimary,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            val hasAuthorizedDirect = downloadOptions.any { it.isAuthorizedDirect }

            if (isResolvingDirectLinks) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        color = LumGold,
                        strokeWidth = 2.dp
                    )
                    Text(
                        text = "Verifying downloadable sources...",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
            }
            if (!isResolvingDirectLinks && !hasAuthorizedDirect) {
                Surface(
                    color = if (!vegaActive) CardSurface else LumAmber.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(
                        1.dp,
                        if (!vegaActive) LumGold.copy(alpha = 0.45f) else LumAmber.copy(alpha = 0.45f)
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 12.dp)
                        .testTag("download_stream_only_banner")
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Info,
                                contentDescription = null,
                                tint = if (!vegaActive) LumGold else LumAmber,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = if (!vegaActive) {
                                    "Offline downloads use your Vega & CloudStream repositories. Enable repositories to download."
                                } else {
                                    "No working download links found for this title right now. Retry an unavailable source or enable another Vega or CloudStream provider."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = if (!vegaActive) TextPrimary else LumYellow
                            )
                        }
                        if (smartVegaRecommendations.isNotEmpty()) {
                            Text(
                                text = "Smart Download Providers (Tap to Enable)",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = LumYellow
                            )
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(smartVegaRecommendations.size) { recIdx ->
                                    val rec = smartVegaRecommendations[recIdx]
                                    val isActivatingThis = activatingSmartProviderId == rec.providerId
                                    Surface(
                                        onClick = {
                                            if (activatingSmartProviderId == null) {
                                                activatingSmartProviderId = rec.providerId
                                                isResolvingDirectLinks = true
                                                onActivateVegaProviderForDownload(
                                                    rec.providerId,
                                                    media,
                                                    targetSeason,
                                                    targetEpisode,
                                                    chosenAudioLang
                                                ) { resolvedOpts, unavail ->
                                                    asyncResolvedOptions = resolvedOpts
                                                    unavailableSources = unavail
                                                    activatingSmartProviderId = null
                                                    isResolvingDirectLinks = false
                                                }
                                            }
                                        },
                                        shape = RoundedCornerShape(12.dp),
                                        color = LumGold.copy(alpha = 0.16f),
                                        border = BorderStroke(1.dp, LumGold.copy(alpha = 0.55f)),
                                        modifier = Modifier
                                            .defaultMinSize(minHeight = 40.dp)
                                            .testTag("smart_vega_download_chip_${rec.providerId}")
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            if (isActivatingThis) {
                                                CircularProgressIndicator(
                                                    modifier = Modifier.size(13.dp),
                                                    color = LumGold,
                                                    strokeWidth = 2.dp
                                                )
                                            } else {
                                                Icon(
                                                    imageVector = Icons.Rounded.Download,
                                                    contentDescription = null,
                                                    tint = LumGold,
                                                    modifier = Modifier.size(15.dp)
                                                )
                                            }
                                            Column {
                                                Text(
                                                    text = rec.displayName,
                                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                                    color = TextPrimary
                                                )
                                                Text(
                                                    text = rec.reasonBadge,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = LumYellow
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        if (!vegaActive) {
                            Button(
                                onClick = onSwitchToVegaForDownloads,
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = LumGold,
                                    contentColor = Color.White
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("download_switch_to_vega_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Download,
                                    contentDescription = null,
                                    modifier = Modifier.size(17.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Enable Repositories for Downloads",
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold)
                                )
                            }
                        }
                    }
                }
            }

            if (downloadOptions.isNotEmpty()) {
                val downloadProviders = remember(downloadOptions) {
                    downloadOptions
                        .mapNotNull { opt ->
                            val id = opt.providerRepoId.removePrefix("vega:").trim()
                            val label = opt.providerRepoName.ifBlank { opt.providerServerName }.trim()
                            if (id.isNotBlank() && label.isNotBlank()) id to label else null
                        }
                        .distinctBy { it.first.lowercase(Locale.US) }
                }
                val deduplicatedOptions = remember(
                    downloadOptions,
                    chosenAudioLang,
                    chosenAudioLabel,
                    preferredQualityCode,
                    sheetDownloadFilter,
                    sheetDirectVideoOnly
                ) {
                    val isAutoPref = preferredQualityCode.isBlank() || preferredQualityCode.equals("auto", ignoreCase = true)
                    val targetHeight = (NxshaResolutionPolicy.parseHeight(preferredQualityCode) ?: 0).takeIf { it > 0 } ?: 480
                    val prefCode = NxshaAudioPolicy.normalizeCode(chosenAudioLang)
                    val base = downloadOptions
                        .filter { it.isAuthorizedDirect }
                        .distinctBy { opt ->
                            "${opt.resolutionCode.lowercase(Locale.US)}|${opt.providerRepoName.ifBlank { opt.providerRepoId }.lowercase(Locale.US)}|${opt.audioLabel.lowercase(Locale.US)}"
                        }
                    if (!sheetDownloadFilter.isDefault || sheetDirectVideoOnly) {
                        SmartContentFilterEngine.filterAndSortDownloadOptions(
                            options = base,
                            filter = sheetDownloadFilter,
                            preferredAudioLang = chosenAudioLang,
                            preferredQuality = preferredQualityCode,
                            fallbackToUnfiltered = false,
                            directVideoOnly = sheetDirectVideoOnly
                        )
                    } else {
                        base.sortedWith(
                            compareBy<DownloadOption> { opt ->
                                val optCode = NxshaAudioPolicy.normalizeCode(opt.audioLabel)
                                when {
                                    opt.audioLabel.equals(chosenAudioLabel, ignoreCase = true) -> 0
                                    prefCode != NxshaAudioPolicy.CODE_DEFAULT && optCode == prefCode -> 0
                                    opt.audioLabel.contains("dual", ignoreCase = true) && prefCode == NxshaAudioPolicy.CODE_HINDI -> 1
                                    else -> 2
                                }
                            }.thenBy { opt ->
                                val h = NxshaResolutionPolicy.parseHeight(opt.resolutionCode) ?: 0
                                if (isAutoPref || h <= 0) {
                                    NxshaResolutionPolicy.rankNear480pOrMore(opt.resolutionCode)
                                } else {
                                    kotlin.math.abs(h - targetHeight)
                                }
                            }.thenBy { opt ->
                                NetworkQualityAdvisor.resolutionLadderRank(opt.resolutionCode)
                            }.thenBy { it.providerRepoName.lowercase(Locale.US) }
                        )
                    }
                }

                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    modifier = Modifier
                        .padding(bottom = 10.dp)
                        .testTag("download_sheet_smart_filters")
                ) {
                    item(key = "dlf_all") {
                        val active = sheetDownloadFilter.isDefault && !sheetDirectVideoOnly
                        Surface(
                            onClick = {
                                sheetDownloadFilter = SmartContentFilterState()
                                sheetDirectVideoOnly = false
                            },
                            shape = CircleShape,
                            color = if (active) LumGold else CardSurface,
                            border = if (active) null else BorderStroke(1.dp, SubtleBorder)
                        ) {
                            Text(
                                text = "All (${downloadOptions.size})",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = if (active) Color.White else TextPrimary,
                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp)
                            )
                        }
                    }
                    item(key = "dlf_hindi") {
                        val active = sheetDownloadFilter.audio == SmartAudioFilter.HINDI
                        Surface(
                            onClick = {
                                sheetDownloadFilter = sheetDownloadFilter.copy(
                                    audio = if (active) SmartAudioFilter.PREFERRED else SmartAudioFilter.HINDI
                                )
                            },
                            shape = CircleShape,
                            color = if (active) LumGold else CardSurface,
                            border = if (active) null else BorderStroke(1.dp, SubtleBorder)
                        ) {
                            Text(
                                text = "Hindi / Dual",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = if (active) Color.White else TextPrimary,
                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp)
                            )
                        }
                    }
                    listOf(
                        SmartQualityFilter.SD_480 to "480p",
                        SmartQualityFilter.HD_720 to "720p",
                        SmartQualityFilter.FHD_1080 to "1080p",
                        SmartQualityFilter.UHD_4K to "4K"
                    ).forEach { (qFilter, qLabel) ->
                        item(key = "dlf_$qLabel") {
                            val active = sheetDownloadFilter.quality == qFilter
                            Surface(
                                onClick = {
                                    sheetDownloadFilter = sheetDownloadFilter.copy(
                                        quality = if (active) SmartQualityFilter.PREFERRED else qFilter
                                    )
                                },
                                shape = CircleShape,
                                color = if (active) LumGold else CardSurface,
                                border = if (active) null else BorderStroke(1.dp, SubtleBorder)
                            ) {
                                Text(
                                    text = qLabel,
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = if (active) Color.White else TextPrimary,
                                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                    item(key = "dlf_direct") {
                        Surface(
                            onClick = { sheetDirectVideoOnly = !sheetDirectVideoOnly },
                            shape = CircleShape,
                            color = if (sheetDirectVideoOnly) SuccessGreen.copy(alpha = 0.2f) else CardSurface,
                            border = BorderStroke(1.dp, if (sheetDirectVideoOnly) SuccessGreen else SubtleBorder)
                        ) {
                            Text(
                                text = "Direct MP4/MKV",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = if (sheetDirectVideoOnly) SuccessGreen else TextPrimary,
                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp)
                            )
                        }
                    }
                    item(key = "dlf_saver") {
                        val active = sheetDownloadFilter.sortOrder == SmartSortOrder.DATA_SAVER
                        Surface(
                            onClick = {
                                sheetDownloadFilter = sheetDownloadFilter.copy(
                                    sortOrder = if (active) SmartSortOrder.SMART_BEST else SmartSortOrder.DATA_SAVER
                                )
                            },
                            shape = CircleShape,
                            color = if (active) LumGold else CardSurface,
                            border = if (active) null else BorderStroke(1.dp, SubtleBorder)
                        ) {
                            Text(
                                text = "Data Saver",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = if (active) Color.White else TextPrimary,
                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp)
                            )
                        }
                    }
                    if (downloadProviders.size > 1) {
                        items(downloadProviders, key = { "dlf_prov_${it.first}" }) { (provId, provName) ->
                            val active = sheetDownloadFilter.specificProviderId.equals(provId, ignoreCase = true)
                            Surface(
                                onClick = {
                                    sheetDownloadFilter = sheetDownloadFilter.copy(
                                        specificProviderId = if (active) "" else provId
                                    )
                                },
                                shape = CircleShape,
                                color = if (active) LumGold else CardSurface,
                                border = if (active) null else BorderStroke(1.dp, SubtleBorder)
                            ) {
                                Text(
                                    text = provName,
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = if (active) Color.White else TextPrimary,
                                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                }

                deduplicatedOptions.firstOrNull()?.let { bestOpt ->
                    Surface(
                        onClick = { onSelectDownload(bestOpt) },
                        color = LumGold.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, LumGold.copy(alpha = 0.55f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 10.dp)
                            .testTag("download_best_pick_card")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Smart Best Download",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = LumGold
                                )
                                Text(
                                    text = listOfNotNull(
                                        bestOpt.resolutionLabel.takeIf { it.isNotBlank() },
                                        bestOpt.audioLabel.takeIf { it.isNotBlank() },
                                        bestOpt.providerRepoName.takeIf { it.isNotBlank() }
                                    ).joinToString(" · "),
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Surface(
                                color = LumGold,
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Text(
                                    text = "Download Best",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = Color.White,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Available Download Options (${deduplicatedOptions.size})",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                        color = TextSecondary
                    )
                    if (!sheetDownloadFilter.isDefault || sheetDirectVideoOnly) {
                        TextButton(
                            onClick = {
                                sheetDownloadFilter = SmartContentFilterState()
                                sheetDirectVideoOnly = false
                            }
                        ) {
                            Text("Reset", color = LumGold)
                        }
                    }
                }
                Spacer(modifier = Modifier.height(6.dp))

                if (deduplicatedOptions.isEmpty()) {
                    Surface(
                        color = CardSurface,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, SubtleBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "No download options match these filters.",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(
                                onClick = {
                                    sheetDownloadFilter = SmartContentFilterState()
                                    sheetDirectVideoOnly = false
                                }
                            ) {
                                Text("Show All", color = LumGold)
                            }
                        }
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        deduplicatedOptions.forEach { option ->
                    val isPreferred = option.resolutionCode.equals(preferredQualityCode, ignoreCase = true)
                    val enabled = option.isAuthorizedDirect
                    val activeOptionDownload = matchingDownloads.firstOrNull { rec ->
                        rec.downloadUrl.equals(option.downloadUrl, ignoreCase = true) ||
                            (rec.resolution.equals(option.resolutionCode, ignoreCase = true) &&
                                rec.providerName.equals(option.providerRepoName.ifBlank { option.providerServerName }, ignoreCase = true) &&
                                (rec.audioLabel.isBlank() || option.audioLabel.isBlank() ||
                                    rec.audioLabel.equals(option.audioLabel, ignoreCase = true)))
                    }
                    val optionPercent = activeOptionDownload?.let { rec ->
                        val wmPct = workProgressMap[rec.id]?.first ?: 0
                        when (rec.state) {
                            DownloadState.COMPLETED -> 100
                            DownloadState.DOWNLOADING -> maxOf(rec.progressPercent, wmPct).coerceIn(0, 100)
                            else -> rec.progressPercent.coerceIn(0, 100)
                        }
                    }
                    Surface(
                        onClick = {
                            if (!enabled) {
                                Toast.makeText(
                                    sheetContext,
                                    "Download unavailable for this source.",
                                    Toast.LENGTH_SHORT
                                ).show()
                            } else if (activeOptionDownload?.state == DownloadState.COMPLETED) {
                                onPlayOffline(activeOptionDownload)
                            } else if (activeOptionDownload?.state == DownloadState.DOWNLOADING ||
                                activeOptionDownload?.state == DownloadState.QUEUED
                            ) {
                                onPauseDownload(activeOptionDownload.id)
                            } else if (activeOptionDownload?.state == DownloadState.PAUSED) {
                                onResumeDownload(activeOptionDownload.id)
                            } else {
                                onSelectDownload(option)
                            }
                        },
                        color = if (isPreferred && enabled) LumGold.copy(alpha = 0.12f) else CardSurface,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(
                            1.dp,
                            when {
                                activeOptionDownload?.state == DownloadState.COMPLETED -> SuccessGreen.copy(alpha = 0.7f)
                                activeOptionDownload?.state == DownloadState.DOWNLOADING -> LumGold
                                isPreferred && enabled -> LumGold.copy(alpha = 0.7f)
                                else -> SubtleBorder
                            }
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("download_option_${option.resolutionCode}")
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 14.dp, end = 6.dp, top = 12.dp, bottom = 12.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = option.resolutionLabel,
                                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                            color = if (enabled) TextPrimary else TextSecondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (option.providerRepoName.isNotBlank()) {
                                            Surface(
                                                color = SuccessGreen.copy(alpha = 0.16f),
                                                shape = RoundedCornerShape(6.dp)
                                            ) {
                                                Text(
                                                    text = option.providerRepoName,
                                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                                    color = SuccessGreen,
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                )
                                            }
                                        }
                                    }
                                    Spacer(modifier = Modifier.height(3.dp))
                                    val subStatus = when (activeOptionDownload?.state) {
                                        DownloadState.COMPLETED -> "Downloaded · Tap to play offline"
                                        DownloadState.DOWNLOADING -> "Downloading ${optionPercent ?: 0}% · ${activeOptionDownload.formattedFileSize}"
                                        DownloadState.QUEUED -> "Queued (${optionPercent ?: 0}%)"
                                        DownloadState.PAUSED -> "Paused at ${optionPercent ?: 0}% · Tap to resume"
                                        DownloadState.FAILED -> activeOptionDownload.errorMessage ?: "Failed · Tap to retry"
                                        else -> listOfNotNull(
                                            option.audioLabel.takeIf { it.isNotBlank() },
                                            option.estimatedSizeLabel.takeIf { it.isNotBlank() }
                                        ).joinToString(" · ")
                                    }
                                    if (subStatus.isNotBlank()) {
                                        Text(
                                            text = subStatus,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = when (activeOptionDownload?.state) {
                                                DownloadState.COMPLETED -> SuccessGreen
                                                DownloadState.DOWNLOADING, DownloadState.QUEUED -> LumYellow
                                                DownloadState.FAILED -> ErrorCrimson
                                                else -> TextSecondary
                                            }
                                        )
                                    }
                                }

                                IconButton(
                                    onClick = {
                                        if (!enabled) {
                                            Toast.makeText(
                                                sheetContext,
                                                "Download unavailable for this source.",
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        } else if (activeOptionDownload?.state == DownloadState.COMPLETED) {
                                            onPlayOffline(activeOptionDownload)
                                        } else if (activeOptionDownload?.state == DownloadState.DOWNLOADING ||
                                            activeOptionDownload?.state == DownloadState.QUEUED
                                        ) {
                                            onPauseDownload(activeOptionDownload.id)
                                        } else if (activeOptionDownload?.state == DownloadState.PAUSED) {
                                            onResumeDownload(activeOptionDownload.id)
                                        } else {
                                            onSelectDownload(option)
                                        }
                                    },
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("download_start_${option.resolutionCode}")
                                ) {
                                    when (activeOptionDownload?.state) {
                                        DownloadState.COMPLETED -> Icon(
                                            imageVector = Icons.Rounded.PlayArrow,
                                            contentDescription = "Play offline",
                                            tint = SuccessGreen,
                                            modifier = Modifier.size(22.dp)
                                        )
                                        DownloadState.DOWNLOADING, DownloadState.QUEUED -> Icon(
                                            imageVector = Icons.Rounded.Pause,
                                            contentDescription = "Pause download",
                                            tint = LumYellow,
                                            modifier = Modifier.size(22.dp)
                                        )
                                        DownloadState.PAUSED -> Icon(
                                            imageVector = Icons.Rounded.PlayArrow,
                                            contentDescription = "Resume download",
                                            tint = LumGold,
                                            modifier = Modifier.size(22.dp)
                                        )
                                        DownloadState.FAILED -> Icon(
                                            imageVector = Icons.Rounded.Refresh,
                                            contentDescription = "Retry download",
                                            tint = ErrorCrimson,
                                            modifier = Modifier.size(22.dp)
                                        )
                                        else -> Icon(
                                            imageVector = Icons.Rounded.Download,
                                            contentDescription = "Download ${option.resolutionLabel}",
                                            tint = LumGold,
                                            modifier = Modifier.size(22.dp)
                                        )
                                    }
                                }
                            }
                            if (activeOptionDownload != null &&
                                activeOptionDownload.state in setOf(
                                    DownloadState.QUEUED,
                                    DownloadState.DOWNLOADING,
                                    DownloadState.PAUSED
                                )
                            ) {
                                Spacer(modifier = Modifier.height(8.dp))
                                LinearProgressIndicator(
                                    progress = { ((optionPercent ?: 0) / 100f).coerceIn(0f, 1f) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(end = 8.dp)
                                        .height(4.dp)
                                        .clip(CircleShape),
                                    color = if (activeOptionDownload.state == DownloadState.PAUSED) LumAmber else LumGold,
                                    trackColor = SubtleBorder
                                )
                            }
                        }
                    }
                }
                }
                }
            }

            if (unavailableSources.isNotEmpty()) {
                Spacer(modifier = Modifier.height(14.dp))
                Surface(
                    color = CardSurface.copy(alpha = 0.7f),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, SubtleBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("download_sheet_unavailable_section")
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
                                text = "Unavailable Sources (${unavailableSources.size})",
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
                                unavailableSources.forEach { entry ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                            Text(
                                                text = entry.providerName,
                                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                                color = TextPrimary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = entry.reason,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = TextSecondary,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        OutlinedButton(
                                            onClick = {
                                                onRetryUnavailableProvider(entry.providerId)
                                                verificationRefreshNonce++
                                            },
                                            shape = CircleShape,
                                            border = BorderStroke(1.dp, SubtleBorder),
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                            modifier = Modifier.defaultMinSize(minHeight = 36.dp)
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

            if (matchingDownloads.isNotEmpty()) {
                Spacer(modifier = Modifier.height(16.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onOpenDownloadsTab,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, SubtleBorder),
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("download_sheet_open_library_button")
                    ) {
                        Text("Open Offline Library", color = TextPrimary)
                    }
                    Button(
                        onClick = onDismiss,
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = LumGold, contentColor = Color.White),
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("download_sheet_done_button")
                    ) {
                        Text("Done")
                    }
                }
            }
            } // end activeTab == 1 (Downloads)
        }
    }
}
