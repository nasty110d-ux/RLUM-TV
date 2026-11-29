package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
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
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.work.WorkManager
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.data.playback.PlaybackProvider
import com.example.model.CastMember
import com.example.model.DownloadOption
import com.example.model.DownloadRecord
import com.example.model.DownloadState
import com.example.model.EpisodeItem
import com.example.model.MediaDetails
import com.example.model.MediaItem
import com.example.model.MediaType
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
    downloads: List<DownloadRecord> = emptyList(),
    defaultAudioLanguage: String = PlaybackProvider.DEFAULT_AUDIO_LANG,
    defaultStreamQuality: String = PlaybackProvider.DEFAULT_QUALITY_PREF,
    dataSaverEnabled: Boolean = true,
    resolveDownloadOptions: (MediaItem, Int, Int, String) -> List<DownloadOption> = { _, _, _, _ -> emptyList() },
    resolveDownloadOptionsAsync: (suspend (MediaItem, Int, Int, String) -> List<DownloadOption>)? = null,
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
    val isPlayableStreamResolved = remember(media, activePreStream) {
        media.hasNxshaPlayableId ||
            media.hasContentApiPlayable ||
            activePreStream?.resolvedDirectServers?.isNotEmpty() == true ||
            !media.youtubeId.isNullOrBlank() ||
            !media.vimeoId.isNullOrBlank() ||
            !media.previewStreamUrl.isNullOrBlank()
    }
    val genuineAudioOptions = remember(activePreStream, media) {
        activePreStream?.availableAudioOptions?.takeIf { it.isNotEmpty() }
            ?: qualityHelper.resolveTruthfulAudioOptionsForMedia(media)
    }
    val effectiveHasHindi = remember(
        media.isHindiDubbed,
        media.spokenLanguages,
        genuineAudioOptions
    ) {
        media.isHindiDubbed ||
            media.spokenLanguages.any {
                it.contains("hindi", ignoreCase = true) ||
                    it.equals("hi", ignoreCase = true) ||
                    it.equals("hin", ignoreCase = true)
            } ||
            genuineAudioOptions.any { (code, label) ->
                code.equals("hi", ignoreCase = true) ||
                    code.equals("hin", ignoreCase = true) ||
                    label.contains("hindi", ignoreCase = true)
            }
    }
    val effectiveAudioBadge = remember(media.audioBadge, effectiveHasHindi, genuineAudioOptions) {
        when {
            effectiveHasHindi && !media.audioBadge.contains("HINDI", ignoreCase = true) -> {
                when {
                    media.audioBadge.isBlank() || media.audioBadge.equals("ENG", ignoreCase = true) ->
                        if (genuineAudioOptions.size > 1) "HINDI · DUAL" else "HINDI"
                    else -> "HINDI · ${media.audioBadge}"
                }
            }
            media.audioBadge.isBlank() ->
                genuineAudioOptions.firstOrNull()?.second?.uppercase() ?: "AUDIO"
            else -> media.audioBadge
        }
    }
    val genuineQualityOptions = remember(activePreStream, isPlayableStreamResolved) {
        activePreStream?.availableQualityOptions?.takeIf { it.isNotEmpty() }
            ?: if (isPlayableStreamResolved) {
                listOf("auto" to "Auto (Adaptive · Syncs Live)")
            } else {
                emptyList()
            }
    }

    var selectedSeasonIndex by remember(media.mediaKey, seasons.size) { mutableIntStateOf(0) }
    var userManuallyPickedAudio by remember(media.mediaKey) { mutableStateOf(false) }
    var userManuallyPickedQuality by remember(media.mediaKey) { mutableStateOf(false) }
    var selectedAudioLang by remember(media.mediaKey, media.isHindiDubbed, media.originalLanguage, defaultAudioLanguage) {
        mutableStateOf(
            qualityHelper.resolveAvailableAudioCodeForMedia(
                media = media,
                preferredLang = defaultAudioLanguage.ifBlank { PlaybackProvider.DEFAULT_AUDIO_LANG }
            )
        )
    }
    var selectedResolutionCode by remember(media.mediaKey, defaultStreamQuality) {
        mutableStateOf(qualityHelper.resolveResolutionCode(defaultStreamQuality))
    }

    LaunchedEffect(genuineAudioOptions, activePreStream?.isLiveSynced, activePreStream?.activeAudioLabel) {
        if (genuineAudioOptions.isNotEmpty()) {
            val liveLabel = activePreStream?.takeIf { it.isLiveSynced }?.activeAudioLabel.orEmpty()
            val liveMatch = if (liveLabel.isNotBlank()) {
                genuineAudioOptions.firstOrNull { it.second.equals(liveLabel, ignoreCase = true) }
            } else {
                null
            }
            if (liveMatch != null) {
                selectedAudioLang = liveMatch.first
            } else if (!userManuallyPickedAudio) {
                // Automatic priority: Hindi > English > Default/Original
                val hindiOpt = genuineAudioOptions.firstOrNull { (code, label) ->
                    code.equals("hi", ignoreCase = true) ||
                        code.equals("hin", ignoreCase = true) ||
                        label.contains("hindi", ignoreCase = true)
                }
                val englishOpt = genuineAudioOptions.firstOrNull { (code, label) ->
                    code.equals("en", ignoreCase = true) ||
                        code.equals("eng", ignoreCase = true) ||
                        label.contains("english", ignoreCase = true)
                }
                selectedAudioLang = (hindiOpt ?: englishOpt ?: genuineAudioOptions.first()).first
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
            if (liveMatch != null) {
                selectedResolutionCode = liveMatch.first
            } else if (!userManuallyPickedQuality) {
                // Automatic priority: 480p or nearest concrete resolution to 480p (480p -> 360p -> 720p -> 1080p)
                val concreteNearest480 = genuineQualityOptions
                    .filter { (code, _) -> !code.equals("auto", ignoreCase = true) }
                    .minByOrNull { (code, _) ->
                        val h = when (code.lowercase()) {
                            "360p" -> 360
                            "480p" -> 480
                            "720p" -> 720
                            "1080p" -> 1080
                            "2160p", "4k" -> 2160
                            else -> 480
                        }
                        val dist = kotlin.math.abs(h - 480)
                        if (h <= 480) dist else dist + 1
                    }
                selectedResolutionCode = (concreteNearest480 ?: genuineQualityOptions.first()).first
            } else if (genuineQualityOptions.none { it.first.equals(selectedResolutionCode, ignoreCase = true) }) {
                selectedResolutionCode = genuineQualityOptions.first().first
            }
        }
    }

    var downloadTargetEpisode by remember(media.mediaKey) { mutableStateOf<EpisodeItem?>(null) }
    var showDownloadSheet by remember(media.mediaKey) { mutableStateOf(false) }
    var showAudioPickerSheet by remember(media.mediaKey) { mutableStateOf(false) }
    var showQualityPickerSheet by remember(media.mediaKey) { mutableStateOf(false) }
    var overviewExpanded by remember(media.mediaKey) { mutableStateOf(false) }

    val activeAudioLabel = remember(selectedAudioLang, genuineAudioOptions) {
        genuineAudioOptions.firstOrNull { it.first.equals(selectedAudioLang, ignoreCase = true) }?.second
            ?: qualityHelper.resolveAudioTrackLabel(selectedAudioLang)
    }
    val activeQualityShort = remember(selectedResolutionCode, genuineQualityOptions) {
        when (selectedResolutionCode.lowercase()) {
            "direct" -> "Direct"
            "auto" -> "Auto"
            else -> qualityHelper.resolveQualityShortTag(selectedResolutionCode)
        }
    }
    val activeQualitySub = remember(selectedResolutionCode, genuineQualityOptions, activePreStream, dataSaverEnabled) {
        val matchedLabel = genuineQualityOptions
            .firstOrNull { it.first.equals(selectedResolutionCode, ignoreCase = true) }
            ?.second
        val concreteResCount = genuineQualityOptions.count { !it.first.equals("auto", ignoreCase = true) }
        when {
            activePreStream?.isInspecting == true -> "Checking..."
            matchedLabel != null && matchedLabel.contains("·") ->
                matchedLabel.substringAfter("·").trim()
            selectedResolutionCode.equals("auto", ignoreCase = true) ->
                if (activePreStream?.isVerifiedManifest == true) "Adaptive"
                else if (dataSaverEnabled) "Data Saver"
                else "Live Sync"
            concreteResCount > 1 -> "$concreteResCount Qualities"
            else -> "Verified"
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

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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

                            Surface(
                                onClick = { onToggleWatchlist(media) },
                                shape = CircleShape,
                                color = if (isSaved) LumGold.copy(alpha = 0.24f) else ObsidianBlack.copy(alpha = 0.68f),
                                border = BorderStroke(
                                    1.dp,
                                    if (isSaved) LumGold else Color.White.copy(alpha = 0.16f)
                                ),
                                modifier = Modifier
                                    .size(48.dp)
                                    .scale(saveScale)
                                    .testTag("details_watchlist_button")
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = if (isSaved) Icons.Rounded.Bookmark else Icons.Outlined.BookmarkAdd,
                                        contentDescription = if (isSaved) "Remove from My List" else "Add to My List",
                                        tint = if (isSaved) LumGold else Color.White
                                    )
                                }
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
                                if (media.releaseYear.isNotBlank()) {
                                    Text(
                                        text = "· ${media.releaseYear}",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = TextPrimary.copy(alpha = 0.88f)
                                    )
                                }
                                media.runtimeMinutes?.let { runtime ->
                                    Text(
                                        text = "· ${runtime}m",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = TextSecondary
                                    )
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
                    if (activePreStream?.isInspecting == true || activePreStream?.isLiveSynced == true) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 10.dp)
                                .testTag("details_verified_tracks_banner"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (activePreStream.isInspecting) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(13.dp),
                                    color = LumGold,
                                    strokeWidth = 2.dp
                                )
                                Text(
                                    text = "Checking available streams...",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextSecondary
                                )
                            } else {
                                Box(
                                    modifier = Modifier
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(SuccessGreen)
                                )
                                Text(
                                    text = "Stream ready · ${genuineAudioOptions.joinToString(", ") { it.second }}",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = SuccessGreen,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    // Sleek 2-card Audio & Quality quick selectors
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Surface(
                            onClick = { showAudioPickerSheet = true },
                            color = CardSurface,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, SubtleBorder),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("details_audio_selector")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 11.dp),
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
                                        text = "Audio",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TextSecondary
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
                                    contentDescription = "Change audio",
                                    tint = TextSecondary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }

                        Surface(
                            onClick = { showQualityPickerSheet = true },
                            color = CardSurface,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, SubtleBorder),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("details_quality_selector")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 11.dp),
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
                                        text = "Quality",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TextSecondary
                                    )
                                    Text(
                                        text = "$activeQualityShort · $activeQualitySub",
                                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                        color = TextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Icon(
                                    imageVector = Icons.Rounded.KeyboardArrowDown,
                                    contentDescription = "Change quality",
                                    tint = TextSecondary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }

                    if (genuineAudioOptions.size > 1) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = "Audio",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = TextSecondary
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.testTag("details_preplay_audio_chips")
                        ) {
                            items(genuineAudioOptions, key = { it.first }) { (code, label) ->
                                val isSelectedChip = code.equals(selectedAudioLang, ignoreCase = true)
                                Surface(
                                    onClick = {
                                        selectedAudioLang = code
                                        onSelectAudioLanguage(code)
                                    },
                                    shape = CircleShape,
                                    color = if (isSelectedChip) LumGold else CardSurface,
                                    border = if (isSelectedChip) null else BorderStroke(1.dp, SubtleBorder),
                                    modifier = Modifier
                                        .defaultMinSize(minHeight = 48.dp)
                                        .testTag("details_preplay_audio_chip_$code")
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Icon(
                                            imageVector = if (isSelectedChip) Icons.Rounded.Check else Icons.Rounded.GraphicEq,
                                            contentDescription = null,
                                            tint = if (isSelectedChip) Color.White else LumGold,
                                            modifier = Modifier.size(15.dp)
                                        )
                                        Text(
                                            text = label,
                                            style = MaterialTheme.typography.labelMedium.copy(
                                                fontWeight = if (isSelectedChip) FontWeight.ExtraBold else FontWeight.SemiBold
                                            ),
                                            color = if (isSelectedChip) Color.White else TextPrimary,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    // Side-by-side Play & Download Buttons
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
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
                                .weight(1.3f)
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
                                        "Resume S${resumeHistory.seasonNumber}E${resumeHistory.episodeNumber}"
                                    canResume -> "Resume"
                                    media.mediaType == MediaType.SERIES && activeHeroEpisode != null ->
                                        "Play ${activeHeroEpisode.codeLabel}"
                                    else -> "Play Now"
                                },
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.ExtraBold),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        val activeDownloadForTarget = remember(downloads, media.mediaKey, activeHeroEpisode) {
                            val targetSeason = activeHeroEpisode?.seasonNumber ?: 0
                            val targetEpisode = activeHeroEpisode?.episodeNumber ?: 0
                            downloads.firstOrNull { rec ->
                                rec.mediaKey == media.mediaKey &&
                                    rec.seasonNumber == targetSeason &&
                                    rec.episodeNumber == targetEpisode
                            } ?: downloads.firstOrNull { it.mediaKey == media.mediaKey }
                        }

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
                                .height(52.dp)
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
                                        modifier = Modifier.size(20.dp)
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
                                        modifier = Modifier.size(20.dp)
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
                    if (overviewText.length > 140) {
                        Text(
                            text = if (overviewExpanded) "Less" else "More",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            color = LumGold,
                            modifier = Modifier
                                .padding(top = 4.dp)
                                .clickable { overviewExpanded = !overviewExpanded }
                                .testTag("details_overview_toggle")
                        )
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

                    if (subtitles.isNotEmpty() || !subtitleStatusMessage.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        val subSummary = if (subtitles.isNotEmpty()) {
                            "Subtitles: ${subtitles.map { it.languageLabel }.distinct().joinToString(" / ")}"
                        } else {
                            subtitleStatusMessage.orEmpty()
                        }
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
                                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(offer.webUrl)))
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
                            val epResumeMs = if (
                                resumeHistory != null &&
                                !resumeHistory.completed &&
                                resumeHistory.positionMs > 0L &&
                                resumeHistory.seasonNumber == ep.seasonNumber &&
                                resumeHistory.episodeNumber == ep.episodeNumber
                            ) {
                                resumeHistory.positionMs
                            } else {
                                0L
                            }
                            EpisodeCard(
                                episode = ep,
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

        if (showAudioPickerSheet) {
            val audioSubtitle = if (genuineAudioOptions.size <= 1) {
                "Verified audio track available for this title"
            } else {
                "Switch between ${genuineAudioOptions.size} verified audio tracks available for streaming"
            }
            DetailsSelectionBottomSheet(
                title = "Available Audio",
                subtitle = audioSubtitle,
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

        if (showQualityPickerSheet) {
            val qualOpts = genuineQualityOptions.ifEmpty {
                listOf("auto" to "Metadata Only · No playable video stream")
            }
            val qualSubtitle = when {
                activePreStream?.isInspecting == true -> "Inspecting stream resolutions..."
                activePreStream?.isVerifiedManifest == true -> "Verified resolutions from stream manifest"
                else -> "Exact adaptive levels sync automatically once playback begins"
            }
            DetailsSelectionBottomSheet(
                title = "Available Quality",
                subtitle = qualSubtitle,
                options = qualOpts,
                selectedId = selectedResolutionCode,
                onSelect = { code ->
                    userManuallyPickedQuality = true
                    selectedResolutionCode = code
                    val prefLabel = when (code) {
                        "auto" -> "Auto"
                        "480p" -> "480p Data Saver"
                        "720p" -> "720p HD"
                        "1080p" -> "1080p Full HD"
                        "2160p" -> "2160p 4K UHD"
                        else -> "Auto"
                    }
                    onSelectStreamQuality(prefLabel)
                    showQualityPickerSheet = false
                },
                onDismiss = { showQualityPickerSheet = false }
            )
        }

        if (showDownloadSheet) {
            MultiResolutionDownloadSheet(
                media = media,
                episode = downloadTargetEpisode,
                initialAudioLang = selectedAudioLang,
                availableAudioOptions = genuineAudioOptions,
                preferredQualityCode = selectedResolutionCode,
                downloads = downloads,
                resolveOptions = resolveDownloadOptions,
                resolveOptionsAsync = resolveDownloadOptionsAsync,
                preStreamTracksKey = activePreStream,
                onSelectAudio = { code ->
                    userManuallyPickedAudio = true
                    selectedAudioLang = code
                    onSelectAudioLanguage(code)
                },
                onSelectDownload = { option ->
                    userManuallyPickedQuality = true
                    selectedResolutionCode = option.resolutionCode
                    onStartDownload(
                        media,
                        option,
                        downloadTargetEpisode?.seasonNumber ?: 0,
                        downloadTargetEpisode?.episodeNumber ?: 0,
                        downloadTargetEpisode?.title.orEmpty()
                    )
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
    onDownload: () -> Unit = {}
) {
    Surface(
        color = CardSurface,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, SubtleBorder),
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
                    color = LumGold,
                    shape = CircleShape,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(34.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = "Play ${episode.title}",
                            tint = Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                    }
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
                if (episode.runtimeMinutes != null) {
                    Text(
                        text = "${episode.runtimeMinutes}m",
                        style = MaterialTheme.typography.labelSmall,
                        color = LumYellow
                    )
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
    initialAudioLang: String,
    availableAudioOptions: List<Pair<String, String>>,
    preferredQualityCode: String,
    downloads: List<DownloadRecord> = emptyList(),
    resolveOptions: (MediaItem, Int, Int, String) -> List<DownloadOption>,
    resolveOptionsAsync: (suspend (MediaItem, Int, Int, String) -> List<DownloadOption>)? = null,
    preStreamTracksKey: Any? = null,
    onSelectAudio: (String) -> Unit,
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
    var asyncResolvedOptions by remember(media.mediaKey, targetSeason, targetEpisode) {
        mutableStateOf<List<DownloadOption>?>(null)
    }
    val audioPool = remember(availableAudioOptions, media, asyncResolvedOptions) {
        val base = availableAudioOptions.ifEmpty { helper.resolveTruthfulAudioOptionsForMedia(media) }
        val merged = linkedMapOf<String, String>()
        base.forEach { (c, l) -> merged[c.lowercase()] = l }
        asyncResolvedOptions.orEmpty().forEach { opt ->
            val label = opt.audioLabel.trim()
            if (label.isNotBlank()) {
                val code = when {
                    label.contains("hindi", ignoreCase = true) -> "hi"
                    label.contains("english", ignoreCase = true) -> "en"
                    label.contains("tamil", ignoreCase = true) -> "ta"
                    label.contains("telugu", ignoreCase = true) -> "te"
                    label.contains("malayalam", ignoreCase = true) -> "ml"
                    label.contains("kannada", ignoreCase = true) -> "kn"
                    else -> label.take(2).lowercase()
                }
                merged.putIfAbsent(code, label)
            }
        }
        merged.entries
            .map { it.key to it.value }
            .sortedBy { (code, _) ->
                when (code) {
                    "hi" -> 0
                    "en" -> 1
                    else -> 2
                }
            }
    }
    var userPickedSheetAudio by remember(media.mediaKey, targetSeason, targetEpisode) { mutableStateOf(false) }
    var chosenAudioLang by remember(initialAudioLang, media.mediaKey) {
        val validInitial = audioPool.firstOrNull { it.first.equals(initialAudioLang, ignoreCase = true) }?.first
            ?: audioPool.firstOrNull()?.first
            ?: PlaybackProvider.DEFAULT_AUDIO_LANG
        mutableStateOf(validInitial)
    }
    LaunchedEffect(audioPool) {
        if (!userPickedSheetAudio && audioPool.isNotEmpty()) {
            val hindi = audioPool.firstOrNull { it.first.equals("hi", ignoreCase = true) }
            val english = audioPool.firstOrNull { it.first.equals("en", ignoreCase = true) }
            val preferred = hindi ?: english ?: audioPool.first()
            if (audioPool.none { it.first.equals(chosenAudioLang, ignoreCase = true) } || hindi != null) {
                chosenAudioLang = preferred.first
            }
        }
    }
    val chosenAudioLabel = remember(chosenAudioLang, audioPool) {
        audioPool.firstOrNull { it.first.equals(chosenAudioLang, ignoreCase = true) }?.second
            ?: helper.resolveAudioTrackLabel(chosenAudioLang)
    }
    val syncOptions = remember(media.mediaKey, targetSeason, targetEpisode, chosenAudioLang, preStreamTracksKey) {
        resolveOptions(media, targetSeason, targetEpisode, chosenAudioLang)
    }
    var isResolvingDirectLinks by remember(media.mediaKey, targetSeason, targetEpisode, chosenAudioLang) {
        mutableStateOf(false)
    }
    LaunchedEffect(media.mediaKey, targetSeason, targetEpisode, chosenAudioLang, preStreamTracksKey) {
        val fetcher = resolveOptionsAsync ?: return@LaunchedEffect
        isResolvingDirectLinks = true
        val fetched = runCatching {
            fetcher(media, targetSeason, targetEpisode, chosenAudioLang)
        }.getOrNull()
        if (!fetched.isNullOrEmpty()) {
            asyncResolvedOptions = fetched
        }
        isResolvingDirectLinks = false
    }
    val downloadOptions = remember(asyncResolvedOptions, syncOptions, chosenAudioLabel) {
        val raw = asyncResolvedOptions ?: syncOptions
        val filteredByAudio = raw.filter { it.audioLabel.equals(chosenAudioLabel, ignoreCase = true) }
            .ifEmpty { raw }
        filteredByAudio.sortedWith(
            compareBy<DownloadOption> { opt ->
                val h = when (opt.resolutionCode.lowercase()) {
                    "360p" -> 360
                    "480p" -> 480
                    "720p" -> 720
                    "1080p" -> 1080
                    "2160p", "4k" -> 2160
                    else -> 480
                }
                val dist = kotlin.math.abs(h - 480)
                if (h <= 480) dist else dist + 1
            }
        )
    }
    val matchingDownloads = remember(downloads, media.mediaKey, targetSeason, targetEpisode) {
        downloads.filter { rec ->
            rec.mediaKey == media.mediaKey &&
                (episode == null || (rec.seasonNumber == targetSeason && rec.episodeNumber == targetEpisode))
        }.sortedByDescending { it.createdAtMs }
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

    ModalBottomSheet(
        onDismissRequest = onDismiss,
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
                                text = "$chosenAudioLabel · Offline",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = LumYellow
                            )
                        }
                    }
                }
            }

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

            Spacer(modifier = Modifier.height(18.dp))

            Text(
                text = "Available Audio",
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                color = TextSecondary
            )
            Spacer(modifier = Modifier.height(8.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(audioPool, key = { it.first }) { (code, label) ->
                    val selected = chosenAudioLang.equals(code, ignoreCase = true)
                    Surface(
                        onClick = {
                            userPickedSheetAudio = true
                            chosenAudioLang = code
                            onSelectAudio(code)
                        },
                        shape = CircleShape,
                        color = if (selected) LumGold else CardSurface,
                        border = if (selected) null else BorderStroke(1.dp, SubtleBorder),
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("download_audio_$code")
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.Medium
                                ),
                                color = if (selected) Color.White else TextPrimary
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(18.dp))

            val hasAuthorizedDirect = downloadOptions.any { it.isAuthorizedDirect }

            if (isResolvingDirectLinks && !hasAuthorizedDirect) {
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
                        text = "Checking available downloads...",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
            } else if (!hasAuthorizedDirect) {
                Surface(
                    color = LumAmber.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, LumAmber.copy(alpha = 0.45f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 12.dp)
                        .testTag("download_stream_only_banner")
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Info,
                            contentDescription = null,
                            tint = LumAmber,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "Download not available for this content.",
                            style = MaterialTheme.typography.bodySmall,
                            color = LumYellow
                        )
                    }
                }
            }

            if (downloadOptions.isNotEmpty()) {
                Text(
                    text = "Select Quality",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    color = TextSecondary
                )
                Spacer(modifier = Modifier.height(8.dp))
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                downloadOptions.forEach { option ->
                    val isPreferred = option.resolutionCode.equals(preferredQualityCode, ignoreCase = true)
                    val isRecommended = option.resolutionCode.equals("480p", ignoreCase = true)
                    val enabled = option.isAuthorizedDirect
                    val activeOptionDownload = matchingDownloads.firstOrNull { rec ->
                        rec.resolution.equals(option.resolutionCode, ignoreCase = true)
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
                                    "Download not available for this content.",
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
                                        Surface(
                                            color = LumGold.copy(alpha = 0.2f),
                                            shape = RoundedCornerShape(6.dp)
                                        ) {
                                            Text(
                                                text = option.audioLabel,
                                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                                color = LumYellow,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                        if (isRecommended && enabled && activeOptionDownload == null) {
                                            Surface(
                                                color = LumGold,
                                                shape = RoundedCornerShape(6.dp)
                                            ) {
                                                Text(
                                                    text = "480p",
                                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.ExtraBold),
                                                    color = Color.White,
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
                                        else -> option.estimatedSizeLabel
                                    }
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

                                IconButton(
                                    onClick = {
                                        if (!enabled) {
                                            Toast.makeText(
                                                sheetContext,
                                                "Download not available for this content.",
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
                                            contentDescription = if (enabled) "Download ${option.resolutionLabel}" else "Stream only",
                                            tint = if (enabled) LumGold else TextSecondary,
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
        }
    }
}
