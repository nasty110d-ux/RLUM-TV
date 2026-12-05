package com.example.ui.screens

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.graphics.Matrix
import android.graphics.Rect
import android.media.AudioManager
import android.os.Build
import android.view.Gravity
import android.view.LayoutInflater
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.Brightness6
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ClosedCaption
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PictureInPicture
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Tune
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
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem as ExoMediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.TrackGroup
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.example.R
import com.example.data.firebase.findActivity
import com.example.data.playback.CapturedStream
import com.example.data.playback.EmbedStreamExtractor
import com.example.data.playback.ExtractedStreamCache
import com.example.data.playback.NetworkQualityAdvisor
import com.example.data.playback.NxshaAudioPolicy
import com.example.data.playback.NxshaNetworkConfig
import com.example.data.playback.NxshaResolutionPolicy
import com.example.data.playback.PlaybackManager
import com.example.data.playback.PlaybackProvider
import com.example.data.playback.ResilientOkHttpDataSource
import com.example.data.playback.StreamDiagnosticsService
import com.example.model.AudioTrackStatus
import com.example.model.DownloadOption
import com.example.model.EpisodeItem
import com.example.model.MediaItem
import com.example.model.MediaType
import com.example.model.PlaybackServer
import com.example.model.PlayerLaunchRequest
import com.example.model.PreStreamTrackSummary
import com.example.model.ServerHealthStatus
import com.example.model.ServerProbeResult
import com.example.model.StreamProviderType
import com.example.model.SubtitleCandidate
import com.example.vega.SmartVegaProviderRecommendation
import com.example.vega.UnavailableSourceEntry
import com.example.vega.VegaProviderHealthTracker
import com.example.vega.VegaProviderIds
import com.example.vega.VegaProviderProfileRegistry
import com.example.vega.VegaProviderRuntimeStatus
import com.example.ui.player.PipHelper
import com.example.ui.theme.CardSurface
import com.example.ui.theme.DeepSurface
import com.example.ui.theme.ElevatedSurface
import com.example.ui.theme.ErrorCrimson
import com.example.ui.theme.LumAmber
import com.example.ui.theme.LumGold
import com.example.ui.theme.LumYellow
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.SubtleBorder
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt

private data class TrackOption(
    val id: String,
    val label: String,
    val group: TrackGroup? = null,
    val trackIndex: Int = -1,
    val isSelected: Boolean = false
)

private enum class PlayerSheetType {
    QUALITY,
    AUDIO,
    SUBTITLES,
    SERVERS,
    DIAGNOSTICS,
    SPEED,
    EPISODES,
    DOWNLOAD,
    SETTINGS
}

@OptIn(UnstableApi::class)
private fun syncPlayerViewSurfaceLayout(
    container: FrameLayout,
    playerView: PlayerView,
    targetResizeMode: Int
) {
    val applyPass = {
        runCatching {
            val pvLp = playerView.layoutParams as? FrameLayout.LayoutParams
            if (pvLp == null ||
                pvLp.width != FrameLayout.LayoutParams.MATCH_PARENT ||
                pvLp.height != FrameLayout.LayoutParams.MATCH_PARENT ||
                pvLp.gravity != Gravity.CENTER
            ) {
                playerView.layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    Gravity.CENTER
                )
            }
            if (playerView.resizeMode != targetResizeMode) {
                playerView.resizeMode = targetResizeMode
            }
            val contentFrame = playerView.findViewById<AspectRatioFrameLayout>(
                androidx.media3.ui.R.id.exo_content_frame
            )
            if (contentFrame != null) {
                contentFrame.resizeMode = targetResizeMode
                val cfLp = contentFrame.layoutParams as? FrameLayout.LayoutParams
                if (cfLp != null && cfLp.gravity != Gravity.CENTER) {
                    cfLp.gravity = Gravity.CENTER
                    contentFrame.layoutParams = cfLp
                }
                contentFrame.requestLayout()
            }
            val surfaceView = playerView.videoSurfaceView
            if (surfaceView is TextureView) {
                surfaceView.setTransform(Matrix())
                val svLp = surfaceView.layoutParams as? FrameLayout.LayoutParams
                if (svLp != null && (svLp.gravity != Gravity.CENTER || svLp.width != FrameLayout.LayoutParams.MATCH_PARENT || svLp.height != FrameLayout.LayoutParams.MATCH_PARENT)) {
                    svLp.width = FrameLayout.LayoutParams.MATCH_PARENT
                    svLp.height = FrameLayout.LayoutParams.MATCH_PARENT
                    svLp.gravity = Gravity.CENTER
                    surfaceView.layoutParams = svLp
                }
                surfaceView.requestLayout()
            }
            playerView.requestLayout()
            playerView.invalidate()
            container.requestLayout()
        }
    }
    applyPass()
    playerView.post { applyPass() }
}

@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(
    request: PlayerLaunchRequest,
    defaultAudioLanguage: String,
    defaultSubtitleLanguage: String = PlaybackProvider.DEFAULT_SUBTITLE_LANG,
    autoAudioSelectionEnabled: Boolean = true,
    defaultStreamQuality: String = PlaybackProvider.DEFAULT_QUALITY_PREF,
    defaultServerPriority: String = PlaybackProvider.PRIORITY_AUTO_HINDI_FIRST,
    defaultPlaybackSpeed: Float = 1.0f,
    dataSaverEnabled: Boolean = false,
    preferredMaxQuality: String = "1080p",
    autoProviderFallback: Boolean = true,
    pipEnabledByDefault: Boolean,
    isInPipMode: Boolean,
    autoPlayNextEpisode: Boolean,
    onToggleAutoPlayNextEpisode: (Boolean) -> Unit,
    onTogglePipEnabledByDefault: (Boolean) -> Unit = {},
    onSelectAudioLanguage: (String) -> Unit = {},
    onSelectSubtitleLanguage: (String) -> Unit = {},
    onSelectStreamQuality: (String) -> Unit = {},
    onSelectServerPriority: (String) -> Unit = {},
    onSelectPlaybackSpeed: (Float) -> Unit = {},
    onReportServerHealth: (serverId: String, succeeded: Boolean, httpCode: Int) -> Unit = { _, _, _ -> },
    probeServers: suspend (List<PlaybackServer>) -> List<ServerProbeResult> = { emptyList() },
    resolveServers: (PlayerLaunchRequest, String, String, String?, String) -> List<PlaybackServer>,
    resolveServersAsync: (suspend (PlayerLaunchRequest, String, String, String?, String) -> List<PlaybackServer>)? = null,
    resolveFailoverServersAsync: (suspend (PlayerLaunchRequest, String, String, String?, String) -> List<PlaybackServer>)? = null,
    onProgressUpdate: (
        request: PlayerLaunchRequest,
        positionMs: Long,
        durationMs: Long,
        serverName: String
    ) -> Unit,
    onSwitchEpisode: (PlayerLaunchRequest) -> Unit,
    onClose: () -> Unit,
    playbackManager: PlaybackManager? = null,
    cachedSubtitles: List<SubtitleCandidate> = emptyList(),
    preStreamTracks: PreStreamTrackSummary = PreStreamTrackSummary(),
    onLoadSubtitles: (PlayerLaunchRequest) -> Unit = {},
    onSelectSubtitleCandidate: (SubtitleCandidate?) -> Unit = {},
    onLiveTracksSynced: (
        media: MediaItem,
        seasonNumber: Int,
        episodeNumber: Int,
        audioTracks: List<Pair<String, String>>,
        activeAudioLabel: String,
        activeAudioCode: String,
        availableHeights: List<Int>,
        activeHeight: Int,
        bitrateKbps: Int
    ) -> Unit = { _, _, _, _, _, _, _, _, _ -> },
    unavailableProviders: List<UnavailableSourceEntry> = emptyList(),
    vegaRuntimeHealth: Map<String, VegaProviderRuntimeStatus> = emptyMap(),
    vegaActive: Boolean = false,
    isInAppMiniMode: Boolean = false,
    onToggleInAppMiniMode: () -> Unit = {},
    onExpandFromMiniMode: () -> Unit = {},
    smartVegaRecommendations: List<SmartVegaProviderRecommendation> = emptyList(),
    resolveVerifiedDownloadCandidates: (suspend (MediaItem, Int, Int, String) -> Pair<List<DownloadOption>, List<UnavailableSourceEntry>>)? = null,
    onActivateVegaProviderForDownload: (String, MediaItem, Int, Int, String, (List<DownloadOption>, List<UnavailableSourceEntry>) -> Unit) -> Unit = { _, _, _, _, _, _ -> },
    onStartDownload: (MediaItem, DownloadOption, Int, Int, String) -> Unit = { _, _, _, _, _ -> },
    onSwitchToVegaForDownloads: () -> Unit = {},
    onRetryUnavailableProvider: (String) -> Unit = {},
    onRefreshServerLink: (suspend (PlayerLaunchRequest, String, String, String?) -> List<PlaybackServer>)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val activity = remember(context) { context.findActivity() }
    val componentActivity = activity as? ComponentActivity
    val playbackProvider = remember { PlaybackProvider() }

    // Direct-to-landscape immersive playback + screen lock state
    var isScreenLocked by remember { mutableStateOf(false) }
    var showUnlockPill by remember { mutableStateOf(false) }
    var controlsVisible by remember { mutableStateOf(true) }
    var embedControlsExpanded by remember { mutableStateOf(true) }
    var activeSheet by remember { mutableStateOf<PlayerSheetType?>(null) }

    // Automatic Hindi-first audio preference (never silently downgraded before Nxsha server request)
    var selectedLangCode by remember(request, defaultAudioLanguage, autoAudioSelectionEnabled) {
        val rawInitial = request.initialAudioLang?.takeIf { it.isNotBlank() }
            ?: if (autoAudioSelectionEnabled) {
                defaultAudioLanguage.ifBlank { PlaybackProvider.DEFAULT_AUDIO_LANG }
            } else {
                NxshaAudioPolicy.CODE_DEFAULT
            }
        mutableStateOf(NxshaAudioPolicy.normalizeCode(rawInitial))
    }
    var selectedQualityCode by remember(request, defaultStreamQuality) {
        val rawInitial = request.initialResolution?.takeIf { it.isNotBlank() }
            ?: defaultStreamQuality.ifBlank { PlaybackProvider.DEFAULT_QUALITY_PREF }
        mutableStateOf<String?>(
            if (playbackProvider.isAutoQuality(rawInitial)) {
                "auto"
            } else {
                playbackProvider.resolveResolutionCode(rawInitial)
            }
        )
    }
    val isAutoQualityMode = playbackProvider.isAutoQuality(selectedQualityCode)
    val networkSnapshot = remember(context, selectedQualityCode) {
        NetworkQualityAdvisor.inspectNetwork(context)
    }
    val qualityDecision = remember(selectedQualityCode, dataSaverEnabled, preferredMaxQuality, networkSnapshot) {
        NetworkQualityAdvisor.resolveDecision(
            requestedQuality = selectedQualityCode ?: PlaybackProvider.DEFAULT_QUALITY_PREF,
            dataSaverEnabled = dataSaverEnabled,
            preferredMaxQuality = preferredMaxQuality,
            network = networkSnapshot
        )
    }
    val effectiveResolutionCode = qualityDecision.effectiveResolutionCode
    var selectedSubCode by remember(request, defaultSubtitleLanguage) {
        mutableStateOf(
            defaultSubtitleLanguage.trim().lowercase().ifBlank { PlaybackProvider.DEFAULT_SUBTITLE_LANG }
        )
    }
    var activeServerPriority by remember(request, defaultServerPriority) {
        mutableStateOf(
            request.preferredRepoId?.takeIf { it.isNotBlank() }
                ?: defaultServerPriority.ifBlank { PlaybackProvider.PRIORITY_AUTO_HINDI_FIRST }
        )
    }
    var embedReloadNonce by remember { mutableIntStateOf(0) }
    var webViewRecoveryKey by remember { mutableIntStateOf(0) }
    var manualAudioSelected by remember(request) { mutableStateOf(false) }
    var qualityPresetMode by remember(request, isAutoQualityMode, dataSaverEnabled) {
        mutableStateOf(if (isAutoQualityMode || dataSaverEnabled) "auto_saver" else "manual")
    }
    var playbackSpeed by remember(defaultPlaybackSpeed) {
        mutableFloatStateOf(defaultPlaybackSpeed.coerceIn(0.5f, 2.0f))
    }
    var resizeMode by remember { mutableIntStateOf(AspectRatioFrameLayout.RESIZE_MODE_FIT) }
    var playerViewportSize by remember { mutableStateOf(IntSize.Zero) }
    var refreshedProvidersThisSession by remember(request) { mutableStateOf<Set<String>>(emptySet()) }
    var isRefreshingExpiredLink by remember(request) { mutableStateOf(false) }
    val playerRefreshScope = rememberCoroutineScope()
    var isDisposed by remember { mutableStateOf(false) }

    // Live Stream Diagnostics & Audio Unmute state
    var isStreamMuted by remember(request) { mutableStateOf(false) }
    var diagnosedAudioTrack by remember(request) { mutableStateOf("") }
    var diagnosedAudioTrackCount by remember(request) { mutableIntStateOf(0) }
    var diagnosedVideoWidth by remember(request) { mutableIntStateOf(0) }
    var diagnosedVideoHeight by remember(request) { mutableIntStateOf(0) }
    var diagnosedVideoBitrateKbps by remember(request) { mutableIntStateOf(0) }
    var embedDetectedHeights by remember(request) { mutableStateOf<List<Int>>(emptyList()) }
    var embedDetectedAudioTracks by remember(request) { mutableStateOf<List<Pair<Int, String>>>(emptyList()) }
    var embedActiveQualityHeight by remember(request) { mutableIntStateOf(0) }
    var embedActiveAudioIndex by remember(request) { mutableIntStateOf(-1) }
    var serverProbes by remember(request) { mutableStateOf<Map<String, ServerProbeResult>>(emptyMap()) }
    var isProbingServers by remember(request) { mutableStateOf(false) }
    var probeTriggerNonce by remember { mutableIntStateOf(0) }

    // Advanced PiP state: actual video dimensions, smooth sourceRectHint, DRM/close guards, embed control bridge
    val isPipSupported = remember(context) { PipHelper.isPipSupported(context) }
    var videoWidth by remember(request) { mutableIntStateOf(1920) }
    var videoHeight by remember(request) { mutableIntStateOf(1080) }
    var videoPixelRatio by remember(request) { mutableFloatStateOf(1f) }
    var videoSourceRect by remember { mutableStateOf<Rect?>(null) }
    var isClosingPlayer by remember { mutableStateOf(false) }
    var isProtectedContentBlocked by remember { mutableStateOf(false) }
    var embedCommandInvoker by remember { mutableStateOf<((String) -> Unit)?>(null) }

    // Double-tap seek & vertical brightness/volume gesture HUD
    var seekHudText by remember { mutableStateOf<String?>(null) }
    var isPortraitMode by remember { mutableStateOf(false) }
    var gestureHudKind by remember { mutableStateOf<String?>(null) } // "brightness" or "volume"
    var gestureHudPercent by remember { mutableIntStateOf(50) }
    var gestureHudTick by remember { mutableIntStateOf(0) }
    val audioManager = remember(context) { context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager }
    var currentBrightness by remember(activity) {
        val initial = activity?.window?.attributes?.screenBrightness?.takeIf { it in 0.05f..1f } ?: 0.6f
        mutableFloatStateOf(initial)
    }

    val initialDirectFromPreStream = remember(
        request.media.mediaKey,
        request.seasonNumber,
        request.episodeNumber,
        preStreamTracks
    ) {
        if (
            preStreamTracks.mediaKey == request.media.mediaKey &&
            preStreamTracks.resolvedDirectServers.isNotEmpty()
        ) {
            preStreamTracks.resolvedDirectServers
        } else {
            null
        }
    }

    var asyncResolvedServers by remember(request.media.mediaKey, request.seasonNumber, request.episodeNumber, selectedLangCode, selectedSubCode, activeServerPriority) {
        mutableStateOf<List<PlaybackServer>?>(initialDirectFromPreStream)
    }
    var asyncResolutionCompleted by remember(request.media.mediaKey, request.seasonNumber, request.episodeNumber, selectedLangCode, selectedSubCode, activeServerPriority) {
        mutableStateOf(initialDirectFromPreStream != null || resolveServersAsync == null)
    }

    LaunchedEffect(initialDirectFromPreStream) {
        if (initialDirectFromPreStream != null && asyncResolvedServers.isNullOrEmpty()) {
            asyncResolvedServers = initialDirectFromPreStream
            asyncResolutionCompleted = true
        }
    }

    var linkRefreshNonce by remember(request) { mutableIntStateOf(0) }
    var hasRefreshedSignedLinks by remember(request) { mutableStateOf(false) }
    var hasAttemptedCrossEngineFailover by remember(request) { mutableStateOf(false) }
    var isResolvingCrossEngineFailover by remember(request) { mutableStateOf(false) }
    var retryPlaybackNonce by remember(request) { mutableIntStateOf(0) }
    val isRecoveringFailover = !asyncResolutionCompleted || isResolvingCrossEngineFailover || isRefreshingExpiredLink

    LaunchedEffect(
        request.media.mediaKey,
        request.seasonNumber,
        request.episodeNumber,
        selectedLangCode,
        selectedSubCode,
        activeServerPriority,
        linkRefreshNonce
    ) {
        val resolver = resolveServersAsync ?: return@LaunchedEffect
        val isLocalOffline = request.media.previewStreamUrl?.startsWith("file://") == true
        if (isLocalOffline) {
            asyncResolutionCompleted = true
            return@LaunchedEffect
        }
        val effectivePriority = if (linkRefreshNonce > 0) {
            "refresh:$activeServerPriority"
        } else {
            activeServerPriority
        }
        val fetched = runCatching {
            resolver(request, selectedLangCode, selectedSubCode, selectedQualityCode, effectivePriority)
        }.getOrNull()
        if (!isDisposed) {
            if (!fetched.isNullOrEmpty()) {
                asyncResolvedServers = fetched
                if (linkRefreshNonce > 0) {
                    retryPlaybackNonce++
                }
            }
            asyncResolutionCompleted = true
        }
    }

    val baseResolvedServers = remember(
        request,
        selectedLangCode,
        selectedSubCode,
        selectedQualityCode,
        activeServerPriority,
        asyncResolvedServers,
        asyncResolutionCompleted,
        vegaActive
    ) {
        val isLocalOffline = request.media.previewStreamUrl?.startsWith("file://") == true
        val baseServers = when {
            !asyncResolvedServers.isNullOrEmpty() -> asyncResolvedServers.orEmpty()
            isLocalOffline || asyncResolutionCompleted ->
                resolveServers(request, selectedLangCode, selectedSubCode, selectedQualityCode, activeServerPriority)
            else -> emptyList()
        }
        val localDirect = baseServers.filter { it.streamUrl.startsWith("file://") }
        if (localDirect.isNotEmpty()) {
            localDirect
        } else {
            val nativeDirect = baseServers.filter {
                it.providerType == StreamProviderType.DIRECT_MP4 ||
                    it.providerType == StreamProviderType.ADAPTIVE_HLS
            }
            val webEmbed = baseServers.filter {
                it.providerType == StreamProviderType.WEB_EMBED
            }
            // When Providers are ON, direct Provider (Vega/CloudStream) streams are always prioritized first,
            // followed by Nxsha WEB_EMBED backup routes (Providers > Nxsha failover).
            nativeDirect + webEmbed
        }
    }

    // Exclude providers temporarily cooling down due to 403/429/errors from primary pool,
    // while keeping them inspectable & retryable in Unavailable Sources.
    val healthyResolvedServers = remember(baseResolvedServers, vegaRuntimeHealth) {
        val tracker = VegaProviderHealthTracker.shared
        baseResolvedServers.filterNot { srv ->
            val cleanProv = VegaProviderIds.extractVegaValue(srv.repoId).lowercase(Locale.US)
            val runtime = vegaRuntimeHealth[cleanProv]
            (runtime?.isCoolingDown() == true) ||
                tracker.isUrlOrProviderUnavailable(srv.streamUrl, srv.repoId)
        }.ifEmpty { baseResolvedServers }
    }

    var refreshedServers by remember(request) { mutableStateOf<List<PlaybackServer>>(emptyList()) }

    // Rank servers smoothly using live simultaneous diagnostic probes while preserving Hindi -> English -> Original Audio & Resolution priority
    val servers = remember(healthyResolvedServers, refreshedServers, serverProbes, activeServerPriority, selectedLangCode, effectiveResolutionCode, request.media.originalLanguage) {
        val ranked = StreamDiagnosticsService.rankServersByHealth(
            servers = healthyResolvedServers,
            probesById = serverProbes,
            preferredPriority = activeServerPriority,
            preferredAudioLang = selectedLangCode,
            targetResolutionCode = effectiveResolutionCode,
            originalLanguage = request.media.originalLanguage
        )
        if (refreshedServers.isEmpty()) ranked else (refreshedServers + ranked).distinctBy { it.id }
    }

    val streamCacheKey = remember(request) {
        ExtractedStreamCache.buildKey(request.media.mediaKey, request.seasonNumber, request.episodeNumber)
    }
    var capturedNativeStream by remember(request) {
        mutableStateOf(
            if (request.media.previewStreamUrl?.startsWith("file://") == true) {
                null
            } else {
                ExtractedStreamCache.getFresh(streamCacheKey)
            }
        )
    }
    var embedVideoDetected by remember(request) { mutableStateOf(false) }

    var activeServerId by remember(request) { mutableStateOf<String?>(null) }
    var userManuallySelectedServer by remember(request) { mutableStateOf(false) }
    var failedServerIds by remember(request) { mutableStateOf<Set<String>>(emptySet()) }
    var autoFailoverAttempts by remember(request) { mutableIntStateOf(0) }
    var autoSwitchNotice by remember(request) {
        mutableStateOf(
            if (request.resumePositionMs > 1500L) {
                "Resumed from ${formatDurationMs(request.resumePositionMs)}"
            } else {
                null
            }
        )
    }
    val activeServer: PlaybackServer? = remember(servers, activeServerId) {
        activeServerId?.let { pinnedId -> servers.firstOrNull { it.id == pinnedId } }
            ?: servers.firstOrNull()
    }
    var autoAudioAttemptedForServer by remember(request, activeServer?.id) { mutableStateOf(false) }
    var autoAudioServerHops by remember(request, selectedLangCode) { mutableIntStateOf(0) }
    LaunchedEffect(servers, asyncResolvedServers, selectedLangCode, selectedQualityCode, linkRefreshNonce) {
        if (!userManuallySelectedServer) {
            val allHealthy = servers.filter { it.id !in failedServerIds }
            val directHealthy = allHealthy.filter { it.providerType != StreamProviderType.WEB_EMBED }
            // Keep Direct Provider (Vega/CloudStream) streams strictly ahead of Nxsha WEB_EMBED (Providers > Nxsha)
            val candidatePool = directHealthy.ifEmpty { allHealthy }
            if (candidatePool.isNotEmpty()) {
                val targetHeight = (NxshaResolutionPolicy.parseHeight(selectedQualityCode) ?: 0)
                    .takeIf { it > 0 }
                    ?: 480
                val bestCandidate = candidatePool.minWithOrNull(
                    compareBy<PlaybackServer> { srv ->
                        // #1 Priority: Preferred Audio Track (Hindi -> English -> Original)
                        StreamDiagnosticsService.resolveServerAudioRank(
                            server = srv,
                            preferredAudioLang = selectedLangCode,
                            originalLanguage = request.media.originalLanguage
                        )
                    }.thenBy { srv ->
                        // #2 Priority: Preferred Resolution (480p or higher always preferred over <480p)
                        if (isAutoQualityMode) {
                            NetworkQualityAdvisor.resolutionLadderRank(srv.resolutionLabel)
                        } else {
                            val h = (NxshaResolutionPolicy.parseHeight(srv.resolutionLabel) ?: 0).takeIf { it > 0 } ?: 480
                            val sub480Penalty = if (h < NxshaResolutionPolicy.MIN_PREFERRED_HEIGHT &&
                                targetHeight >= NxshaResolutionPolicy.MIN_PREFERRED_HEIGHT
                            ) 10_000 else 0
                            sub480Penalty + kotlin.math.abs(h - targetHeight)
                        }
                    }
                )
                val current = activeServer
                val currentAudioRank = current?.let {
                    StreamDiagnosticsService.resolveServerAudioRank(
                        server = it,
                        preferredAudioLang = selectedLangCode,
                        originalLanguage = request.media.originalLanguage
                    )
                } ?: Int.MAX_VALUE
                val bestAudioRank = bestCandidate?.let {
                    StreamDiagnosticsService.resolveServerAudioRank(
                        server = it,
                        preferredAudioLang = selectedLangCode,
                        originalLanguage = request.media.originalLanguage
                    )
                } ?: Int.MAX_VALUE
                if (bestCandidate != null && (
                        current == null ||
                            current.id in failedServerIds ||
                            (current.providerType == StreamProviderType.WEB_EMBED && bestCandidate.providerType != StreamProviderType.WEB_EMBED) ||
                            (autoAudioSelectionEnabled && !manualAudioSelected && bestAudioRank < currentAudioRank)
                        )
                ) {
                    activeServerId = bestCandidate.id
                }
            }
        }
    }
    LaunchedEffect(activeServer?.id) {
        if (activeServerId == null && activeServer != null) {
            activeServerId = activeServer.id
        }
        // Reset live-detected track state whenever active server changes
        autoAudioAttemptedForServer = false
        embedVideoDetected = false
        embedDetectedHeights = emptyList()
        embedDetectedAudioTracks = emptyList()
        embedActiveQualityHeight = 0
        embedActiveAudioIndex = -1
        diagnosedVideoWidth = 0
        diagnosedVideoHeight = 0
        diagnosedVideoBitrateKbps = 0
        diagnosedAudioTrack = ""
        diagnosedAudioTrackCount = 0
    }
    val safeServerIndex = remember(servers, activeServer?.id) {
        activeServer?.let { srv -> servers.indexOfFirst { it.id == srv.id } }
            ?.takeIf { it >= 0 }
            ?: 0
    }
    val effectivePlaybackServer: PlaybackServer? = remember(activeServer, capturedNativeStream) {
        val srv = activeServer ?: return@remember null
        if (srv.streamUrl.startsWith("file://") || srv.providerType == StreamProviderType.WEB_EMBED) {
            srv
        } else {
            val captured = capturedNativeStream
            if (captured != null) {
                srv.copy(
                    providerType = StreamProviderType.DIRECT_MP4,
                    streamUrl = captured.mediaUrl,
                    headers = captured.headers
                )
            } else {
                srv
            }
        }
    }
    val isEmbedMode = effectivePlaybackServer?.providerType == StreamProviderType.WEB_EMBED
    val activeServerName = activeServer?.name ?: "Auto Stream"
    val activeServerProbe = activeServer?.let { serverProbes[it.id] }
    val audioTrackStatus: AudioTrackStatus = remember(
        isEmbedMode,
        embedDetectedAudioTracks,
        embedActiveAudioIndex,
        selectedLangCode,
        autoAudioSelectionEnabled,
        request.media.isHindiDubbed
    ) {
        NxshaAudioPolicy.resolveTrackStatus(
            detectedAudioTracks = if (isEmbedMode) embedDetectedAudioTracks else emptyList(),
            activeAudioIndex = if (isEmbedMode) embedActiveAudioIndex else -1,
            preferredLangCode = selectedLangCode,
            autoSelectionEnabled = autoAudioSelectionEnabled,
            hasConfirmedHindiMetadata = request.media.isHindiDubbed
        )
    }
    val activeAudioLabel = remember(
        diagnosedAudioTrack,
        embedDetectedAudioTracks,
        embedActiveAudioIndex,
        activeServer?.audioPriorityLabel,
        activeServer?.supportedLanguages
    ) {
        val activeEmbedAudio = if (embedActiveAudioIndex >= 0) {
            embedDetectedAudioTracks.firstOrNull { it.first == embedActiveAudioIndex }?.second
        } else {
            null
        }
        val directServerAudio = activeServer
            ?.takeIf { it.providerType != StreamProviderType.WEB_EMBED }
            ?.let { srv ->
                srv.supportedLanguages.firstOrNull {
                    it.isNotBlank() && !it.equals("Default Audio", ignoreCase = true)
                } ?: srv.audioPriorityLabel.takeIf {
                    (srv.supportedLanguages.isNotEmpty() || srv.streamUrl.startsWith("file://")) &&
                        it.isNotBlank() &&
                        !it.equals("Default Audio", ignoreCase = true) &&
                        !it.contains(">")
                }
            }
        activeEmbedAudio?.takeIf { it.isNotBlank() && !NxshaAudioPolicy.isSubtitleOrCaptionLabel(it) }
            ?: diagnosedAudioTrack.takeIf { it.isNotBlank() && !it.contains(">") && !NxshaAudioPolicy.isSubtitleOrCaptionLabel(it) }
            ?: directServerAudio
            ?: ""
    }
    val activeQualityShort = remember(
        selectedQualityCode,
        effectiveResolutionCode,
        diagnosedVideoWidth,
        diagnosedVideoHeight,
        embedActiveQualityHeight,
        activeServer?.resolutionLabel
    ) {
        val isAutoSelected = playbackProvider.isAutoQuality(selectedQualityCode)
        val directServerRes = activeServer
            ?.takeIf { it.providerType != StreamProviderType.WEB_EMBED }
            ?.resolutionLabel
            ?.takeIf { it.isNotBlank() && !it.equals("auto", ignoreCase = true) }
        when {
            embedActiveQualityHeight > 0 -> {
                if (embedActiveQualityHeight >= 2160) "4K" else "${embedActiveQualityHeight}p"
            }
            diagnosedVideoHeight > 0 -> {
                StreamDiagnosticsService.diagnoseResolutionLabel(
                    width = diagnosedVideoWidth,
                    height = diagnosedVideoHeight,
                    requestedResolution = effectiveResolutionCode
                )
            }
            !directServerRes.isNullOrBlank() -> {
                if (directServerRes == "2160p") "4K" else directServerRes
            }
            !isAutoSelected -> {
                playbackProvider.resolveQualityShortTag(selectedQualityCode)
            }
            else -> "Auto"
        }
    }

    val emitLiveTracksSync: (
        overrideAudioTracks: List<Pair<String, String>>?,
        overrideActiveAudioLabel: String?,
        overrideActiveAudioCode: String?,
        overrideHeights: List<Int>?,
        overrideActiveHeight: Int?,
        overrideBitrateKbps: Int?
    ) -> Unit = { overrideAudio, overrideAudioLabel, overrideAudioCode, overrideHeights, overrideActiveH, overrideBitrate ->
        val syncedAudioList = overrideAudio
            ?: if (embedDetectedAudioTracks.isNotEmpty()) {
                embedDetectedAudioTracks.map { (_, lbl) ->
                    playbackProvider.mapLanguageNameToCode(lbl) to lbl
                }.distinctBy { "${it.first.lowercase()}|${it.second.lowercase()}" }
            } else {
                emptyList()
            }
        val syncedHeights = (overrideHeights ?: embedDetectedHeights)
            .filter { it > 0 }
            .distinct()
            .sorted()
            .ifEmpty {
                val h = overrideActiveH ?: embedActiveQualityHeight.takeIf { it > 0 } ?: diagnosedVideoHeight
                if (h > 0) listOf(h) else emptyList()
            }
        val syncedActiveH = overrideActiveH ?: embedActiveQualityHeight.takeIf { it > 0 } ?: diagnosedVideoHeight
        val syncedLabel = (overrideAudioLabel ?: activeAudioLabel).trim()
        val syncedCode = (overrideAudioCode ?: selectedLangCode).trim()
        val syncedBitrate = overrideBitrate ?: diagnosedVideoBitrateKbps
        if (syncedAudioList.isNotEmpty() || syncedHeights.isNotEmpty() || syncedLabel.isNotBlank()) {
            onLiveTracksSynced(
                request.media,
                request.seasonNumber,
                request.episodeNumber,
                syncedAudioList,
                syncedLabel,
                syncedCode,
                syncedHeights,
                syncedActiveH,
                syncedBitrate
            )
        }
    }

    var isPlaying by remember(request) { mutableStateOf(true) }
    var isBuffering by remember(request) { mutableStateOf(true) }
    var currentPositionMs by remember(request) { mutableLongStateOf(request.resumePositionMs) }
    var durationMs by remember(request) {
        mutableLongStateOf(request.media.runtimeMinutes?.let { (it * 60_000L).takeIf { d -> d > 0L } } ?: 0L)
    }
    var playbackError by remember(request) { mutableStateOf<String?>(null) }
    var pendingSeekPositionMs by remember(request) { mutableLongStateOf(request.resumePositionMs) }
    val exoPositionProvider = remember { java.util.concurrent.atomic.AtomicReference<(() -> Long)?>(null) }

    val tryNextAutoServer: (String) -> Boolean = { reason ->
        val failedId = activeServer?.id
        if (failedId != null) {
            onReportServerHealth(failedId, false, 503)
        }
        val nextFailed = if (failedId != null) failedServerIds + failedId else failedServerIds
        failedServerIds = nextFailed
        val failedGroups = servers.filter { it.id in nextFailed }.map { it.upstreamGroup }.toSet()
        val remainingAll = servers.filter { it.id !in nextFailed }
        val remainingDirect = remainingAll.filter { it.providerType != StreamProviderType.WEB_EMBED }
        val candidatePool = remainingDirect.ifEmpty { remainingAll }

        val targetHeight = (NxshaResolutionPolicy.parseHeight(effectiveResolutionCode) ?: 0)
            .takeIf { it > 0 }
            ?: 480

        val nextCandidate = candidatePool.minWithOrNull(
            compareBy<PlaybackServer> { srv ->
                when (serverProbes[srv.id]?.status) {
                    ServerHealthStatus.ONLINE -> 0
                    ServerHealthStatus.SLOW -> 1
                    ServerHealthStatus.PROBING, null -> 2
                    ServerHealthStatus.OFFLINE -> 3
                }
            }.thenBy { srv ->
                // #1 Priority: Preferred Audio Track
                StreamDiagnosticsService.resolveServerAudioRank(
                    server = srv,
                    preferredAudioLang = selectedLangCode,
                    originalLanguage = request.media.originalLanguage
                )
            }.thenBy { srv ->
                if (srv.upstreamGroup !in failedGroups) 0 else 1
            }.thenBy { srv ->
                // #2 Priority: Preferred Resolution (480p or higher always preferred over <480p)
                if (isAutoQualityMode) {
                    NetworkQualityAdvisor.resolutionLadderRank(srv.resolutionLabel)
                } else {
                    val h = NxshaResolutionPolicy.parseHeight(srv.resolutionLabel) ?: 0
                    if (h > 0) {
                        val sub480Penalty = if (h < NxshaResolutionPolicy.MIN_PREFERRED_HEIGHT &&
                            targetHeight >= NxshaResolutionPolicy.MIN_PREFERRED_HEIGHT
                        ) 10_000 else 0
                        sub480Penalty + kotlin.math.abs(h - targetHeight)
                    } else {
                        NetworkQualityAdvisor.resolutionLadderRank(srv.resolutionLabel)
                    }
                }
            }
        )

        val maxAttempts = (servers.size.coerceAtLeast(4) + 6)
        when {
            autoProviderFallback && nextCandidate != null && autoFailoverAttempts < maxAttempts -> {
                autoFailoverAttempts++
                val livePos = (exoPositionProvider.get()?.invoke() ?: currentPositionMs)
                if (livePos > 1500L) pendingSeekPositionMs = livePos
                val prevQual = selectedQualityCode
                if (!prevQual.isNullOrBlank() &&
                    !prevQual.equals("auto", ignoreCase = true) &&
                    nextCandidate.availableQualities.isNotEmpty() &&
                    nextCandidate.availableQualities.none { it.equals(prevQual, ignoreCase = true) }
                ) {
                    selectedQualityCode = "auto"
                    qualityPresetMode = "auto_saver"
                }
                playbackError = null
                isBuffering = true
                capturedNativeStream = null
                embedVideoDetected = false
                embedDetectedHeights = emptyList()
                embedDetectedAudioTracks = emptyList()
                embedActiveQualityHeight = 0
                embedActiveAudioIndex = -1
                diagnosedVideoWidth = 0
                diagnosedVideoHeight = 0
                diagnosedVideoBitrateKbps = 0
                diagnosedAudioTrack = ""
                diagnosedAudioTrackCount = 0
                autoSwitchNotice = "Switching to ${nextCandidate.name}..."
                activeServerId = nextCandidate.id
                true
            }
            autoProviderFallback &&
                !hasRefreshedSignedLinks &&
                !hasAttemptedCrossEngineFailover &&
                resolveServersAsync != null &&
                request.media.previewStreamUrl?.startsWith("file://") != true -> {
                val livePos = (exoPositionProvider.get()?.invoke() ?: currentPositionMs)
                if (livePos > 1500L) pendingSeekPositionMs = livePos
                hasRefreshedSignedLinks = true
                failedServerIds = emptySet()
                autoFailoverAttempts = 0
                asyncResolutionCompleted = false
                playbackError = null
                isBuffering = true
                capturedNativeStream = null
                embedVideoDetected = false
                autoSwitchNotice = "Refreshing stream sources..."
                linkRefreshNonce++
                true
            }
            else -> {
                // Strict One-Way Failover: VEGA -> ALL SUITABLE VEGA SOURCES -> VEGA EXHAUSTED -> NXSHA -> SUCCESS OR CLEAR FAILURE.
                // Never restart Vega discovery or loop back once Nxsha fallback has begun.
                val hasEmbedInPool = servers.any { it.providerType == StreamProviderType.WEB_EMBED }
                val emergencyNxsha = if (
                    autoProviderFallback &&
                    !hasAttemptedCrossEngineFailover &&
                    !hasEmbedInPool &&
                    request.media.hasNxshaPlayableId &&
                    request.media.previewStreamUrl?.startsWith("file://") != true
                ) {
                    hasAttemptedCrossEngineFailover = true
                    val livePos = (exoPositionProvider.get()?.invoke() ?: currentPositionMs)
                    if (livePos > 1500L) pendingSeekPositionMs = livePos
                    playbackProvider.resolveServers(
                        media = request.media,
                        seasonNumber = request.seasonNumber,
                        episodeNumber = request.episodeNumber,
                        preferredLang = selectedLangCode,
                        preferredSub = selectedSubCode,
                        preferredQuality = selectedQualityCode ?: "auto",
                        serverPriority = activeServerPriority,
                        dataSaverEnabled = dataSaverEnabled,
                        preferredMaxQuality = preferredMaxQuality
                    )
                } else {
                    emptyList()
                }
                if (emergencyNxsha.isNotEmpty()) {
                    asyncResolvedServers = (asyncResolvedServers.orEmpty() + emergencyNxsha).distinctBy { it.id }
                    playbackError = null
                    isBuffering = true
                    autoSwitchNotice = if (vegaActive) {
                        "Repository stream unavailable · Switched to Nxsha backup"
                    } else {
                        "Connecting backup stream..."
                    }
                    activeServerId = emergencyNxsha.first().id
                    true
                } else if (
                    autoProviderFallback &&
                    !hasAttemptedCrossEngineFailover &&
                    resolveFailoverServersAsync != null &&
                    request.media.hasNxshaPlayableId &&
                    request.media.previewStreamUrl?.startsWith("file://") != true
                ) {
                    isResolvingCrossEngineFailover = true
                    isBuffering = true
                    autoSwitchNotice = "Switching to backup streaming engine..."
                    playbackError = reason
                    true
                } else {
                    com.example.core.LumTvDiagnostics.recordPlaybackError(reason)
                    playbackError = reason
                    false
                }
            }
        }
    }

    LaunchedEffect(request.media.mediaKey, request.seasonNumber, request.episodeNumber) {
        onLoadSubtitles(request)
    }

    LaunchedEffect(request.media.mediaKey, activeServerName, isPlaying, isBuffering) {
        playbackManager?.updatePlaybackSession(
            mediaKey = request.media.mediaKey,
            serverName = activeServerName,
            playing = isPlaying,
            buffering = isBuffering
        )
    }

    // Automatic simultaneous parallel probe across all background streams so fastest buffer-free stream wins
    LaunchedEffect(baseResolvedServers, probeTriggerNonce) {
        if (baseResolvedServers.isEmpty()) return@LaunchedEffect
        isProbingServers = true
        val results = runCatching { probeServers(baseResolvedServers) }.getOrDefault(emptyList())
        if (!isDisposed && results.isNotEmpty()) {
            val map = results.associateBy { it.serverId }
            serverProbes = map
            val currentSrv = activeServer
            val currentStatus = currentSrv?.let { map[it.id]?.status }
            // Never interrupt an active playing stream; only auto-switch if still buffering on a verified OFFLINE host
            if (isBuffering && currentSrv != null && currentStatus == ServerHealthStatus.OFFLINE) {
                val ranked = StreamDiagnosticsService.rankServersByHealth(
                    servers = baseResolvedServers,
                    probesById = map,
                    preferredPriority = activeServerPriority,
                    preferredAudioLang = selectedLangCode,
                    targetResolutionCode = effectiveResolutionCode,
                    originalLanguage = request.media.originalLanguage
                )
                val best = ranked.firstOrNull { srv ->
                    srv.id != currentSrv.id &&
                        srv.id !in failedServerIds &&
                        map[srv.id]?.status in setOf(ServerHealthStatus.ONLINE, ServerHealthStatus.SLOW)
                }
                if (best != null) {
                    failedServerIds = failedServerIds + currentSrv.id
                    activeServerId = best.id
                    autoFailoverAttempts++
                    autoSwitchNotice = "Connected to fastest stream"
                }
            }
        }
        isProbingServers = false
    }

    // Ensure audible media volume / unmuted state when player starts (never silent by default)
    DisposableEffect(audioManager) {
        runCatching {
            if (audioManager != null) {
                val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                val curVol = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                // If media volume is completely 0 on start, bump gently to ~45% so playback is never unexpectedly silent
                if (curVol == 0) {
                    val safeAudibleVol = (maxVol * 0.45f).roundToInt().coerceIn(1, maxVol)
                    audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, safeAudibleVol, 0)
                }
                @Suppress("DEPRECATION")
                audioManager.requestAudioFocus(
                    null,
                    AudioManager.STREAM_MUSIC,
                    AudioManager.AUDIOFOCUS_GAIN
                )
            }
        }
        onDispose {
            runCatching {
                @Suppress("DEPRECATION")
                audioManager?.abandonAudioFocus(null)
            }
        }
    }

    val runtimeMins = request.media.runtimeMinutes ?: 120
    var qualityOptions by remember(request, activeServer?.id) {
        mutableStateOf<List<TrackOption>>(emptyList())
    }
    var exoAudioTracks by remember(request, activeServer?.id) {
        mutableStateOf<List<ExoAudioTrackItem>>(emptyList())
    }
    var subtitleOptions by remember(request, activeServer?.id) {
        mutableStateOf(listOf(TrackOption("off", "Off", isSelected = true)))
    }

    val previousEpisode: EpisodeItem? = remember(request) {
        if (request.episodesInSeason.isEmpty() || request.episodeNumber <= 0) null
        else {
            val idx = request.episodesInSeason.indexOfFirst {
                it.seasonNumber == request.seasonNumber && it.episodeNumber == request.episodeNumber
            }
            if (idx > 0) request.episodesInSeason[idx - 1] else null
        }
    }

    val nextEpisode: EpisodeItem? = remember(request) {
        if (request.episodesInSeason.isEmpty() || request.episodeNumber <= 0) null
        else {
            val idx = request.episodesInSeason.indexOfFirst {
                it.seasonNumber == request.seasonNumber && it.episodeNumber == request.episodeNumber
            }
            if (idx >= 0 && idx + 1 < request.episodesInSeason.size) request.episodesInSeason[idx + 1] else null
        }
    }
    var showNextEpisodeOverlay by remember(request) { mutableStateOf(false) }
    var nextEpisodeCountdown by remember(request) { mutableIntStateOf(10) }

    val trackSelector = remember(context) {
        val adaptiveFactory = androidx.media3.exoplayer.trackselection.AdaptiveTrackSelection.Factory(
            /* minDurationForQualityIncreaseMs = */ 6_000,
            /* maxDurationForQualityDecreaseMs = */ 10_000,
            /* minDurationToRetainAfterDiscardMs = */ 10_000,
            /* bandwidthFraction = */ 0.75f
        )
        DefaultTrackSelector(context, adaptiveFactory)
    }

    // Fast-start, buffer-free ExoPlayer with AdaptiveTrackSelection (480p -> 720p -> 1080p -> higher)
    val exoPlayer = remember(context, trackSelector) {
        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build()
        val fastLoadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                15_000, // minBufferMs
                45_000, // maxBufferMs
                800,    // bufferForPlaybackMs (fast <1s start)
                1_800   // bufferForPlaybackAfterRebufferMs
            )
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()
        trackSelector.setParameters(
            buildDataSaverHindiParameters(
                base = trackSelector.parameters,
                preferredLang = selectedLangCode,
                targetResolutionCode = selectedQualityCode ?: effectiveResolutionCode,
                dataSaverMode = dataSaverEnabled,
                subtitlesOff = selectedSubCode == "off",
                isAutoQuality = isAutoQualityMode,
                preferredMaxQuality = preferredMaxQuality
            )
        )
        ExoPlayer.Builder(context)
            .setTrackSelector(trackSelector)
            .setLoadControl(fastLoadControl)
            .setAudioAttributes(audioAttributes, true)
            .setHandleAudioBecomingNoisy(true)
            .build()
            .apply {
                volume = 1f
                playbackParameters = PlaybackParameters(playbackSpeed)
                playWhenReady = true
            }
    }
    exoPositionProvider.set {
        if (!isEmbedMode && !isDisposed) {
            runCatching { exoPlayer.currentPosition }.getOrDefault(currentPositionMs)
        } else {
            currentPositionMs
        }
    }

    // Clear stale track overrides & cached track lists whenever active provider switches
    LaunchedEffect(activeServer?.id, trackSelector) {
        qualityOptions = emptyList()
        exoAudioTracks = emptyList()
        subtitleOptions = listOf(TrackOption("off", "Off", isSelected = selectedSubCode == "off"))
        if (!isDisposed) {
            trackSelector.setParameters(
                trackSelector.buildUponParameters()
                    .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
                    .clearOverridesOfType(C.TRACK_TYPE_VIDEO)
                    .build()
            )
        }
    }

    val realAudioTrackCount = remember(
        isEmbedMode,
        embedDetectedAudioTracks,
        exoAudioTracks,
        servers,
        activeServer?.supportedLanguages
    ) {
        if (isEmbedMode) {
            maxOf(
                embedDetectedAudioTracks.size,
                activeServer?.supportedLanguages?.size ?: 0
            )
        } else {
            val exoCodes = exoAudioTracks
                .filter { !it.isAutoOption }
                .map { item ->
                    val raw = item.languageCode.trim().lowercase(Locale.US)
                    if (raw.isBlank() || raw == "und" || raw == "default") {
                        item.languageLabel.trim().lowercase(Locale.US)
                    } else {
                        playbackProvider.mapLanguageNameToCode(raw).let { mapped ->
                            if (mapped == NxshaAudioPolicy.CODE_DEFAULT) raw else mapped
                        }
                    }
                }
            val extraDubLangs = servers.filter {
                it.providerType != StreamProviderType.WEB_EMBED &&
                    !it.streamUrl.startsWith("file://") &&
                    it.supportedLanguages.isNotEmpty()
            }.flatMap { srv ->
                srv.supportedLanguages.filter {
                    it.isNotBlank() &&
                        !it.equals("Default Audio", ignoreCase = true) &&
                        !it.equals("Original Audio", ignoreCase = true)
                }
            }.map { langName ->
                val mapped = playbackProvider.mapLanguageNameToCode(langName)
                if (mapped == NxshaAudioPolicy.CODE_DEFAULT) {
                    langName.trim().lowercase(Locale.US)
                } else {
                    mapped
                }
            }
            maxOf(exoCodes.size, (exoCodes + extraDubLangs).distinct().size)
        }
    }
    val hasMultipleAudioTracks = realAudioTrackCount > 1

    val hasMultipleQualities = remember(
        isEmbedMode,
        embedDetectedHeights,
        qualityOptions,
        servers,
        activeServer?.availableQualities
    ) {
        if (isEmbedMode) {
            embedDetectedHeights.distinct().size > 1 ||
                (activeServer?.availableQualities?.size ?: 0) > 1
        } else {
            val exoVariantCount = qualityOptions.count { it.id != "auto_saver" }
            val directServerQualities = servers.filter {
                it.providerType != StreamProviderType.WEB_EMBED &&
                    !it.streamUrl.startsWith("file://") &&
                    it.resolutionLabel.isNotBlank() &&
                    !it.resolutionLabel.equals("auto", ignoreCase = true)
            }.distinctBy { it.resolutionLabel.lowercase(Locale.US) }.size
            exoVariantCount > 1 || directServerQualities > 1
        }
    }

    // Fullscreen Landscape / Portrait orientation + In-App Mini-Player portrait restoration + Keep Screen On
    LaunchedEffect(isScreenLocked, isInPipMode, isInAppMiniMode, isPortraitMode) {
        activity?.let { act ->
            if (isInAppMiniMode) {
                runCatching {
                    act.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    act.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                    WindowCompat.getInsetsController(act.window, act.window.decorView)
                        .show(WindowInsetsCompat.Type.systemBars())
                }
            } else if (!isInPipMode) {
                runCatching {
                    act.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    act.requestedOrientation = when {
                        isScreenLocked -> ActivityInfo.SCREEN_ORIENTATION_LOCKED
                        isPortraitMode -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
                        else -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                    }
                    val controller = WindowCompat.getInsetsController(act.window, act.window.decorView)
                    controller.systemBarsBehavior =
                        WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    controller.hide(WindowInsetsCompat.Type.systemBars())
                }
            }
        }
    }

    val latestRequest by rememberUpdatedState(request)
    val latestIsEmbedMode by rememberUpdatedState(isEmbedMode)
    val latestCurrentPos by rememberUpdatedState(currentPositionMs)
    val latestDuration by rememberUpdatedState(durationMs)
    val latestServerName by rememberUpdatedState(activeServerName)
    val latestOnProgressUpdate by rememberUpdatedState(onProgressUpdate)
    val latestOnClose by rememberUpdatedState(onClose)
    val latestIsPlaying by rememberUpdatedState(isPlaying)
    val latestVideoWidth by rememberUpdatedState(videoWidth)
    val latestVideoHeight by rememberUpdatedState(videoHeight)
    val latestVideoPixelRatio by rememberUpdatedState(videoPixelRatio)
    val latestVideoSourceRect by rememberUpdatedState(videoSourceRect)
    val latestEmbedCommandInvoker by rememberUpdatedState(embedCommandInvoker)

    val shouldAutoEnterPip = PipHelper.shouldAutoEnterPip(
        autoPipEnabled = pipEnabledByDefault,
        isPlaying = isPlaying,
        hasPlaybackError = playbackError != null,
        isClosing = isClosingPlayer,
        isProtectedContentBlocked = isProtectedContentBlocked
    )
    val latestShouldAutoEnterPip by rememberUpdatedState(shouldAutoEnterPip)

    // Unified helper: pauses playback, persists exact resume position, disables PiP auto-enter, and exits player
    val pauseAndExitPlayer: () -> Unit = {
        isClosingPlayer = true
        isPlaying = false
        if (latestIsEmbedMode) {
            latestEmbedCommandInvoker?.invoke("pause")
        }
        val exoDurSafe = if (!isDisposed) runCatching { exoPlayer.duration }.getOrDefault(-1L) else -1L
        val exoPosSafe = if (!isDisposed) runCatching { exoPlayer.currentPosition }.getOrDefault(0L) else 0L
        if (!isDisposed) runCatching { exoPlayer.pause() }
        val rawPos = if (latestIsEmbedMode) {
            latestCurrentPos
        } else {
            exoPosSafe.coerceAtLeast(latestCurrentPos)
        }
        val finalPos = rawPos.coerceAtLeast(2_500L)
        val finalDur = (if (latestIsEmbedMode || exoDurSafe < 30_000L) {
            latestDuration
        } else {
            exoDurSafe.coerceAtLeast(latestDuration)
        }).coerceAtLeast(60_000L)

        latestOnProgressUpdate(latestRequest, finalPos, finalDur, latestServerName)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && isPipSupported && activity != null) {
            runCatching {
                activity.setPictureInPictureParams(
                    PipHelper.buildPipParams(
                        context = context,
                        isPlaying = false,
                        autoEnterEnabled = false,
                        videoWidth = latestVideoWidth,
                        videoHeight = latestVideoHeight,
                        pixelWidthHeightRatio = latestVideoPixelRatio,
                        sourceRectHint = latestVideoSourceRect
                    )
                )
            }
        }
        latestOnClose()
    }

    var wasInPipMode by remember { mutableStateOf(isInPipMode) }

    // Smooth PiP <-> Fullscreen transition: preserve playback position, speed, audio, and subtitles without restarting
    LaunchedEffect(isInPipMode) {
        if (isInPipMode) {
            wasInPipMode = true
            activeSheet = null
            controlsVisible = false
            embedControlsExpanded = false
        } else if (wasInPipMode) {
            wasInPipMode = false
            // If PiP ended while activity is not RESUMED (user dismissed PiP window via X/drag), pause and exit cleanly
            if (!lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                pauseAndExitPlayer()
            }
        }
    }

    // Observe Lifecycle ON_PAUSE / ON_STOP:
    // - Always flush resume position on pause/background so progress is never lost
    // - If dismissed while in PiP -> save resume and close player cleanly
    // - If backgrounded without entering PiP -> pause playback cleanly
    DisposableEffect(lifecycleOwner, isInPipMode) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                val livePos = if (!latestIsEmbedMode && !isDisposed) {
                    runCatching { exoPlayer.currentPosition }.getOrDefault(latestCurrentPos)
                        .coerceAtLeast(latestCurrentPos)
                } else {
                    latestCurrentPos
                }
                val liveDur = if (!latestIsEmbedMode && !isDisposed) {
                    runCatching { exoPlayer.duration }.getOrDefault(latestDuration)
                        .takeIf { it >= 30_000L } ?: latestDuration
                } else {
                    latestDuration
                }
                if (livePos >= 2_000L) {
                    latestOnProgressUpdate(latestRequest, livePos, liveDur.coerceAtLeast(60_000L), latestServerName)
                }
            }
            if (event == Lifecycle.Event.ON_STOP) {
                if (isInPipMode || activity?.isInPictureInPictureMode == true) {
                    pauseAndExitPlayer()
                } else if (!latestShouldAutoEnterPip) {
                    if (latestIsEmbedMode) {
                        latestEmbedCommandInvoker?.invoke("pause")
                    } else if (!isDisposed) {
                        runCatching { exoPlayer.pause() }
                    }
                    isPlaying = false
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    // Register BroadcastReceiver for native Android PiP RemoteActions: Rewind 10s, Play/Pause, Forward 10s
    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                if (isDisposed) return
                when (intent?.action) {
                    PipHelper.ACTION_PIP_REWIND_10 -> {
                        if (latestIsEmbedMode) {
                            latestEmbedCommandInvoker?.invoke("rewind10")
                            currentPositionMs = (latestCurrentPos - 10_000L).coerceAtLeast(0L)
                        } else {
                            runCatching {
                                val exoDur = exoPlayer.duration
                                val basePos = if (exoDur >= 30_000L) {
                                    exoPlayer.currentPosition.coerceAtLeast(latestCurrentPos)
                                } else {
                                    latestCurrentPos
                                }
                                val target = (basePos - 10_000L).coerceAtLeast(0L)
                                currentPositionMs = target
                                if (exoDur in 1..29_999L) {
                                    exoPlayer.seekTo(target % exoDur)
                                } else {
                                    exoPlayer.seekTo(target)
                                }
                            }
                        }
                    }

                    PipHelper.ACTION_PIP_PLAY_PAUSE -> {
                        val nextPlaying = !latestIsPlaying
                        isPlaying = nextPlaying
                        if (latestIsEmbedMode) {
                            if (nextPlaying) {
                                latestEmbedCommandInvoker?.invoke("play")
                            } else {
                                latestEmbedCommandInvoker?.invoke("pause")
                            }
                        } else {
                            runCatching {
                                if (nextPlaying) {
                                    exoPlayer.play()
                                } else {
                                    exoPlayer.pause()
                                }
                            }
                        }
                    }

                    PipHelper.ACTION_PIP_FORWARD_10 -> {
                        if (latestIsEmbedMode) {
                            latestEmbedCommandInvoker?.invoke("forward10")
                            currentPositionMs = (latestCurrentPos + 10_000L).coerceAtMost(latestDuration)
                        } else {
                            runCatching {
                                val exoDur = exoPlayer.duration
                                val basePos = if (exoDur >= 30_000L) {
                                    exoPlayer.currentPosition.coerceAtLeast(latestCurrentPos)
                                } else {
                                    latestCurrentPos
                                }
                                val maxDur = exoDur.takeIf { it >= 30_000L } ?: latestDuration
                                val target = (basePos + 10_000L).coerceAtMost(maxDur)
                                currentPositionMs = target
                                if (exoDur in 1..29_999L) {
                                    exoPlayer.seekTo(target % exoDur)
                                } else {
                                    exoPlayer.seekTo(target)
                                }
                            }
                        }
                    }
                }
            }
        }
        val filter = IntentFilter().apply {
            addAction(PipHelper.ACTION_PIP_REWIND_10)
            addAction(PipHelper.ACTION_PIP_PLAY_PAUSE)
            addAction(PipHelper.ACTION_PIP_FORWARD_10)
        }
        ContextCompat.registerReceiver(
            context,
            receiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        onDispose {
            runCatching { context.unregisterReceiver(receiver) }
        }
    }

    // Keep Android PiP params synced with dynamic video aspect ratio, sourceRectHint, Play/Pause state, & Android 12+ auto-enter
    LaunchedEffect(
        isPipSupported,
        shouldAutoEnterPip,
        isPlaying,
        videoWidth,
        videoHeight,
        videoPixelRatio,
        videoSourceRect
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && isPipSupported && activity != null) {
            runCatching {
                activity.setPictureInPictureParams(
                    PipHelper.buildPipParams(
                        context = context,
                        isPlaying = isPlaying,
                        autoEnterEnabled = shouldAutoEnterPip,
                        videoWidth = videoWidth,
                        videoHeight = videoHeight,
                        pixelWidthHeightRatio = videoPixelRatio,
                        sourceRectHint = videoSourceRect
                    )
                )
            }
        }
    }

    // Android 8.0–11 (API 26–30) automatic PiP entry fallback via onUserLeaveHint (Android 12+ uses native setAutoEnterEnabled)
    if (Build.VERSION.SDK_INT in Build.VERSION_CODES.O until Build.VERSION_CODES.S &&
        isPipSupported &&
        componentActivity != null
    ) {
        DisposableEffect(componentActivity) {
            val leaveHintListener = Runnable {
                if (latestShouldAutoEnterPip && !componentActivity.isInPictureInPictureMode) {
                    runCatching {
                        componentActivity.enterPictureInPictureMode(
                            PipHelper.buildPipParams(
                                context = context,
                                isPlaying = latestIsPlaying,
                                autoEnterEnabled = false,
                                videoWidth = latestVideoWidth,
                                videoHeight = latestVideoHeight,
                                pixelWidthHeightRatio = latestVideoPixelRatio,
                                sourceRectHint = latestVideoSourceRect
                            )
                        )
                    }
                }
            }
            componentActivity.addOnUserLeaveHintListener(leaveHintListener)
            onDispose {
                componentActivity.removeOnUserLeaveHintListener(leaveHintListener)
            }
        }
    }

    val enterPipManually: () -> Boolean = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            isPipSupported &&
            !isProtectedContentBlocked &&
            activity != null &&
            !activity.isInPictureInPictureMode
        ) {
            runCatching {
                activity.enterPictureInPictureMode(
                    PipHelper.buildPipParams(
                        context = context,
                        isPlaying = latestIsPlaying,
                        autoEnterEnabled = latestShouldAutoEnterPip,
                        videoWidth = latestVideoWidth,
                        videoHeight = latestVideoHeight,
                        pixelWidthHeightRatio = latestVideoPixelRatio,
                        sourceRectHint = latestVideoSourceRect
                    )
                )
            }.getOrDefault(false)
        } else {
            false
        }
    }

    val handleBackOrExit: () -> Unit = {
        if (isScreenLocked) {
            showUnlockPill = true
        } else {
            pauseAndExitPlayer()
        }
    }

    // Clean disposal: save progress, restore orientation & bars, disable PiP auto-enter, release ExoPlayer
    DisposableEffect(Unit) {
        onDispose {
            isDisposed = true
            playbackManager?.clearSession()
            val exoDurSafe = runCatching { exoPlayer.duration }.getOrDefault(-1L)
            val exoPosSafe = runCatching { exoPlayer.currentPosition }.getOrDefault(0L)
            val rawPos = if (latestIsEmbedMode) {
                latestCurrentPos
            } else {
                exoPosSafe.coerceAtLeast(latestCurrentPos)
            }
            val finalPos = rawPos.coerceAtLeast(2_500L)
            val finalDur = (if (latestIsEmbedMode || exoDurSafe < 30_000L) {
                latestDuration
            } else {
                exoDurSafe.coerceAtLeast(latestDuration)
            }).coerceAtLeast(60_000L)
            latestOnProgressUpdate(latestRequest, finalPos, finalDur, latestServerName)
            activity?.let { act ->
                runCatching {
                    act.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    act.window.attributes = act.window.attributes.apply {
                        screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                    }
                    act.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                    WindowCompat.getInsetsController(act.window, act.window.decorView)
                        .show(WindowInsetsCompat.Type.systemBars())
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && isPipSupported) {
                    runCatching {
                        act.setPictureInPictureParams(
                            PipHelper.buildPipParams(
                                context = context,
                                isPlaying = false,
                                autoEnterEnabled = false,
                                videoWidth = latestVideoWidth,
                                videoHeight = latestVideoHeight,
                                pixelWidthHeightRatio = latestVideoPixelRatio,
                                sourceRectHint = latestVideoSourceRect
                            )
                        )
                    }
                }
            }
            runCatching { exoPlayer.release() }
        }
    }

    BackHandler(enabled = !isInAppMiniMode) {
        handleBackOrExit()
    }

    // Auto-hide unlock pill after 3 seconds
    LaunchedEffect(showUnlockPill) {
        if (showUnlockPill) {
            delay(3000L)
            showUnlockPill = false
        }
    }

    // Auto-hide seek gesture HUD
    LaunchedEffect(seekHudText) {
        if (seekHudText != null) {
            delay(900L)
            seekHudText = null
        }
    }

    // Auto-hide brightness / volume gesture HUD
    LaunchedEffect(gestureHudTick) {
        if (gestureHudKind != null) {
            delay(950L)
            gestureHudKind = null
        }
    }

    LaunchedEffect(autoSwitchNotice) {
        if (autoSwitchNotice != null) {
            delay(2600L)
            autoSwitchNotice = null
        }
    }

    // Resilient empty-stream recovery: when Vega is OFF, auto-populate Nxsha routes;
    // when Vega is ON and returns 0 streams, immediately invoke cross-engine Nxsha failover
    // BEFORE ever raising a visible error card.
    LaunchedEffect(asyncResolutionCompleted, servers.size, isDisposed, isClosingPlayer, vegaActive) {
        if (asyncResolutionCompleted && servers.isEmpty() && !isDisposed && !isClosingPlayer) {
            val emergencyRoutes = if (!vegaActive && request.media.hasNxshaPlayableId) {
                playbackProvider.resolveServers(
                    media = request.media,
                    seasonNumber = request.seasonNumber,
                    episodeNumber = request.episodeNumber,
                    preferredLang = selectedLangCode,
                    preferredSub = selectedSubCode,
                    preferredQuality = selectedQualityCode ?: "auto",
                    serverPriority = activeServerPriority,
                    dataSaverEnabled = dataSaverEnabled,
                    preferredMaxQuality = preferredMaxQuality
                )
            } else if (
                autoProviderFallback &&
                !hasAttemptedCrossEngineFailover &&
                resolveFailoverServersAsync != null &&
                request.media.hasNxshaPlayableId &&
                request.media.previewStreamUrl?.startsWith("file://") != true
            ) {
                isResolvingCrossEngineFailover = true
                hasAttemptedCrossEngineFailover = true
                isBuffering = true
                autoSwitchNotice = "Connecting to Nxsha backup..."
                runCatching {
                    resolveFailoverServersAsync(
                        request,
                        selectedLangCode,
                        selectedSubCode,
                        selectedQualityCode ?: effectiveResolutionCode,
                        activeServerPriority
                    )
                }.getOrDefault(emptyList())
            } else {
                emptyList()
            }
            isResolvingCrossEngineFailover = false
            if (emergencyRoutes.isNotEmpty() && !isDisposed && !isClosingPlayer) {
                asyncResolvedServers = emergencyRoutes
                playbackError = null
                isBuffering = true
            } else if (!isDisposed && !isClosingPlayer) {
                isBuffering = false
                if (playbackError == null) {
                    playbackError = "Unable to connect for ${request.media.title}. Tap Retry or choose another source."
                }
            }
        }
    }

    // Smart Auto-Resolution Rebuffer Step-Down for single-URL multi-res direct streams:
    // If a high-res (1080p/4K) single-URL stream stalls in Auto mode while a 720p or 480p mirror
    // with the same audio exists, seamlessly step down without losing playback position.
    LaunchedEffect(activeServer?.id, isBuffering, isEmbedMode, isAutoQualityMode, playbackError) {
        val currentSrv = activeServer
        if (isAutoQualityMode &&
            !isEmbedMode &&
            isBuffering &&
            playbackError == null &&
            currentSrv != null &&
            !currentSrv.streamUrl.startsWith("file://")
        ) {
            val currentHeight = NxshaResolutionPolicy.parseHeight(currentSrv.resolutionLabel) ?: 0
            if (currentHeight > 480) {
                delay(6_500L)
                if (isBuffering && !isDisposed && !isClosingPlayer && playbackError == null) {
                    val lowerMirror = servers
                        .filter { srv ->
                            srv.id != currentSrv.id &&
                                srv.id !in failedServerIds &&
                                srv.providerType != StreamProviderType.WEB_EMBED &&
                                !srv.streamUrl.startsWith("file://") &&
                                StreamDiagnosticsService.resolveServerAudioRank(
                                    server = srv,
                                    preferredAudioLang = selectedLangCode,
                                    originalLanguage = request.media.originalLanguage
                                ) <= StreamDiagnosticsService.resolveServerAudioRank(
                                    server = currentSrv,
                                    preferredAudioLang = selectedLangCode,
                                    originalLanguage = request.media.originalLanguage
                                )
                        }
                        .filter { srv ->
                            val h = NxshaResolutionPolicy.parseHeight(srv.resolutionLabel) ?: 0
                            h in 480 until currentHeight
                        }
                        .minByOrNull { NetworkQualityAdvisor.resolutionLadderRank(it.resolutionLabel) }
                    if (lowerMirror != null) {
                        val livePos = (exoPositionProvider.get()?.invoke() ?: currentPositionMs)
                        if (livePos > 1500L) pendingSeekPositionMs = livePos
                        autoSwitchNotice = "Auto quality · ${lowerMirror.resolutionLabel}"
                        activeServerId = lowerMirror.id
                    }
                }
            }
        }
    }

    // Smart Failover Watchdog: switches to next mirror if an embed or stream fails to start playing
    LaunchedEffect(activeServer?.id, isEmbedMode, isBuffering, embedVideoDetected, playbackError, embedReloadNonce, asyncResolutionCompleted) {
        val srv = activeServer
        val waitingForPlay = isBuffering || (isEmbedMode && !embedVideoDetected)
        if (srv != null && asyncResolutionCompleted && waitingForPlay && playbackError == null) {
            val posBeforeWait = currentPositionMs
            val waitTimeoutMs = if (isEmbedMode) 15_000L else 22_000L
            delay(waitTimeoutMs)
            val exoActuallyPlaying = !isEmbedMode && !isDisposed && runCatching { exoPlayer.isPlaying }.getOrDefault(false)
            val stillWaiting = (isBuffering || (isEmbedMode && !embedVideoDetected)) &&
                !exoActuallyPlaying &&
                currentPositionMs <= posBeforeWait + 500L
            if (stillWaiting && playbackError == null && !isDisposed && !isClosingPlayer) {
                tryNextAutoServer("Reconnecting on faster stream...")
            }
        }
    }

    // Bounded Unified Auto cross-engine failover: attempts Nxsha failover once when all Vega
    // streams fail before presenting the calm user recovery card (never loops endlessly).
    LaunchedEffect(playbackError) {
        if (playbackError != null &&
            !isDisposed &&
            !isClosingPlayer &&
            autoProviderFallback &&
            !hasAttemptedCrossEngineFailover &&
            resolveFailoverServersAsync != null &&
            request.media.hasNxshaPlayableId &&
            request.media.previewStreamUrl?.startsWith("file://") != true
        ) {
            isResolvingCrossEngineFailover = true
            hasAttemptedCrossEngineFailover = true
            val existingIds = servers.map { it.id }.toSet()
            val backupServers = runCatching {
                resolveFailoverServersAsync(
                    request,
                    selectedLangCode,
                    selectedSubCode,
                    selectedQualityCode ?: effectiveResolutionCode,
                    activeServerPriority
                )
            }.getOrDefault(emptyList()).filter { it.id !in existingIds }
            isResolvingCrossEngineFailover = false

            if (backupServers.isNotEmpty() && !isDisposed && !isClosingPlayer) {
                asyncResolvedServers = (asyncResolvedServers.orEmpty() + backupServers).distinctBy { it.id }
                playbackError = null
                isBuffering = true
                autoSwitchNotice = "Switched to backup streaming engine"
                activeServerId = backupServers.first().id
            } else {
                isBuffering = false
            }
        } else if (playbackError != null) {
            isResolvingCrossEngineFailover = false
            isBuffering = false
        }
    }

    // Auto-collapse embed overlay bar after 5s so fullscreen cinema stays clean
    LaunchedEffect(embedControlsExpanded, isEmbedMode, activeSheet, isScreenLocked) {
        if (isEmbedMode && embedControlsExpanded && activeSheet == null && !isScreenLocked) {
            delay(5000L)
            embedControlsExpanded = false
        }
    }

    // Sync track selector preferences cleanly in-place without re-preparing active ExoPlayer source
    LaunchedEffect(selectedLangCode, selectedQualityCode, effectiveResolutionCode, dataSaverEnabled, preferredMaxQuality, selectedSubCode, isAutoQualityMode) {
        if (!isDisposed) {
            trackSelector.setParameters(
                buildDataSaverHindiParameters(
                    base = trackSelector.parameters,
                    preferredLang = selectedLangCode,
                    targetResolutionCode = selectedQualityCode ?: effectiveResolutionCode,
                    dataSaverMode = dataSaverEnabled,
                    subtitlesOff = selectedSubCode == "off",
                    isAutoQuality = isAutoQualityMode,
                    preferredMaxQuality = preferredMaxQuality
                )
            )
        }
    }

    // Bind effective server (offline file, live captured native HLS/MP4/DASH, or direct URL) into ExoPlayer
    LaunchedEffect(effectivePlaybackServer?.id, effectivePlaybackServer?.streamUrl, retryPlaybackNonce) {
        val server = effectivePlaybackServer ?: return@LaunchedEffect
        if (isDisposed) return@LaunchedEffect
        playbackError = null
        if (server.providerType == StreamProviderType.WEB_EMBED) {
            runCatching { exoPlayer.stop() }
            isBuffering = true
            return@LaunchedEffect
        }
        val resolvedUri = server.streamUrl
        val resolvedHeaders: Map<String, String> = server.headers

        if (isDisposed) return@LaunchedEffect
        runCatching {
            exoPlayer.repeatMode = Player.REPEAT_MODE_OFF
            exoPlayer.volume = 1f
            isStreamMuted = false
            isBuffering = true
            val mediaItemBuilder = ExoMediaItem.Builder().setUri(resolvedUri)
            val cleanLowerUri = resolvedUri.lowercase().substringBefore("?").substringBefore("#")
            if (cleanLowerUri.endsWith(".m3u8") ||
                cleanLowerUri.contains(".m3u8") ||
                (server.providerType == StreamProviderType.ADAPTIVE_HLS && !cleanLowerUri.contains(".mpd")) ||
                capturedNativeStream?.isHls == true
            ) {
                mediaItemBuilder.setMimeType(MimeTypes.APPLICATION_M3U8)
            } else if (cleanLowerUri.endsWith(".mpd") || cleanLowerUri.contains(".mpd")) {
                mediaItemBuilder.setMimeType(MimeTypes.APPLICATION_MPD)
            }
            // Only attach verified local subtitle files so failed remote caption URLs never abort video playback
            val subConfigs = buildList {
                cachedSubtitles.forEach { sub ->
                    val path = sub.localFilePath?.takeIf { it.isNotBlank() } ?: return@forEach
                    val localFile = File(path).takeIf { it.exists() && it.length() > 0L } ?: return@forEach
                    val mimeType = if (sub.format.equals("vtt", ignoreCase = true)) {
                        MimeTypes.TEXT_VTT
                    } else {
                        MimeTypes.APPLICATION_SUBRIP
                    }
                    add(
                        ExoMediaItem.SubtitleConfiguration.Builder(localFile.toUri())
                            .setMimeType(mimeType)
                            .setLanguage(sub.languageCode)
                            .setLabel("${sub.languageLabel} (Sub)")
                            .build()
                    )
                }
            }
            if (subConfigs.isNotEmpty()) {
                mediaItemBuilder.setSubtitleConfigurations(subConfigs)
            }
            trackSelector.setParameters(
                buildDataSaverHindiParameters(
                    base = trackSelector.parameters,
                    preferredLang = selectedLangCode,
                    targetResolutionCode = selectedQualityCode ?: effectiveResolutionCode,
                    dataSaverMode = dataSaverEnabled,
                    subtitlesOff = selectedSubCode == "off",
                    isAutoQuality = isAutoQualityMode,
                    preferredMaxQuality = preferredMaxQuality
                )
            )
            exoPlayer.playbackParameters = PlaybackParameters(playbackSpeed)

            val effectiveHeaders = buildMap {
                if (NxshaNetworkConfig.isNxshaHost(resolvedUri)) {
                    putAll(NxshaNetworkConfig.defaultNxshaHeaders())
                }
                put("User-Agent", EmbedStreamExtractor.DEFAULT_MOBILE_USER_AGENT)
                resolvedHeaders.forEach { (k, v) -> if (k.isNotBlank()) put(k, v) }
            }

            if (!resolvedUri.startsWith("file://")) {
                val httpFactory = ResilientOkHttpDataSource.Factory(initialHeaders = effectiveHeaders)
                val dataSourceFactory = DefaultDataSource.Factory(context, httpFactory)
                val isHlsStream = cleanLowerUri.endsWith(".m3u8") ||
                    cleanLowerUri.contains(".m3u8") ||
                    server.providerType == StreamProviderType.ADAPTIVE_HLS ||
                    capturedNativeStream?.isHls == true
                val mediaSource = if (isHlsStream) {
                    androidx.media3.exoplayer.hls.HlsMediaSource.Factory(dataSourceFactory)
                        .createMediaSource(mediaItemBuilder.build())
                } else {
                    DefaultMediaSourceFactory(dataSourceFactory).createMediaSource(mediaItemBuilder.build())
                }
                exoPlayer.setMediaSource(mediaSource)
            } else {
                exoPlayer.setMediaItem(mediaItemBuilder.build())
            }
            exoPlayer.prepare()
            exoPlayer.playWhenReady = true
        }.onFailure { err ->
            isBuffering = false
            if (capturedNativeStream != null) {
                ExtractedStreamCache.invalidate(streamCacheKey)
                capturedNativeStream = null
            }
            val msg = err.localizedMessage.orEmpty()
            val reason = if (msg.contains("429") || msg.contains("Rate limit", ignoreCase = true)) {
                "Server rate limited (429) · Switching mirror..."
            } else {
                msg.ifBlank { "Stream failed to initialize · Switching mirror..." }
            }
            autoSwitchNotice = reason
            tryNextAutoServer(reason)
        }
    }

    // ExoPlayer listener: enforces Hindi-first audio with English fallback, updates tracks & next episode
    DisposableEffect(exoPlayer, request, autoPlayNextEpisode, nextEpisode, isEmbedMode) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (isEmbedMode) return
                val bufferingNow = playbackState == Player.STATE_BUFFERING
                isBuffering = bufferingNow
                playbackManager?.updateBufferingState(bufferingNow)
                if (playbackState == Player.STATE_READY) {
                    activeServer?.let { onReportServerHealth(it.id, true, 200) }
                    val actualDur = runCatching { exoPlayer.duration }.getOrDefault(-1L)
                    if (actualDur >= 30_000L) {
                        durationMs = actualDur
                    } else if (actualDur > 0L) {
                        durationMs = actualDur
                    }
                    // Detect short ~10-minute preview clips on full-length movies (e.g. Castle TV preview cap)
                    // and transparently switch to the next verified full-length Vega source.
                    val srvNow = activeServer
                    val isSeriesEp = request.media.mediaType == MediaType.SERIES
                    val isTruncatedPreview = srvNow != null &&
                        !srvNow.streamUrl.startsWith("file://") &&
                        VegaProviderProfileRegistry.isTruncatedMoviePreviewDuration(
                            actualDurationMs = actualDur,
                            expectedRuntimeMinutes = runtimeMins.takeIf { it > 0 },
                            isSeriesEpisode = isSeriesEp,
                            providerId = srvNow.repoId
                        )
                    if (isTruncatedPreview && !userManuallySelectedServer && autoProviderFallback) {
                        val hasAlternateServer = servers.any { it.id != srvNow.id && it.id !in failedServerIds }
                        if (hasAlternateServer) {
                            tryNextAutoServer("Short preview clip detected — switching to full movie source...")
                            return
                        }
                    }
                    if (pendingSeekPositionMs > 1_500L) {
                        val canSeek = actualDur >= 10_000L || runCatching { exoPlayer.isCurrentMediaItemSeekable }.getOrDefault(false)
                        if (canSeek) {
                            val targetSeek = if (actualDur > 2_000L) {
                                pendingSeekPositionMs.coerceIn(0L, (actualDur - 1_500L).coerceAtLeast(0L))
                            } else {
                                pendingSeekPositionMs
                            }
                            runCatching { exoPlayer.seekTo(targetSeek) }
                            currentPositionMs = targetSeek
                            pendingSeekPositionMs = 0L
                        }
                    }
                }
                if (playbackState == Player.STATE_ENDED) {
                    val actualEndDur = runCatching { exoPlayer.duration }.getOrDefault(-1L)
                    val livePos = runCatching { exoPlayer.currentPosition }.getOrDefault(currentPositionMs)
                    val srvNow = activeServer
                    val isMovie = request.media.mediaType == MediaType.MOVIE
                    val expectedFullMs = if (runtimeMins >= 60) runtimeMins * 60_000L else 0L
                    val hitPreviewOrEarlyCutoff = isMovie &&
                        srvNow != null &&
                        !srvNow.streamUrl.startsWith("file://") &&
                        (
                            VegaProviderProfileRegistry.isTruncatedMoviePreviewDuration(
                                actualDurationMs = actualEndDur.takeIf { it > 0L } ?: livePos,
                                expectedRuntimeMinutes = runtimeMins.takeIf { it > 0 },
                                isSeriesEpisode = false,
                                providerId = srvNow.repoId
                            ) || (
                                expectedFullMs >= 3_600_000L &&
                                    livePos in 120_000L..1_500_000L &&
                                    livePos < (expectedFullMs * 0.40).toLong()
                                )
                            )

                    if (hitPreviewOrEarlyCutoff && !isDisposed && autoProviderFallback) {
                        if (livePos > 1_500L) pendingSeekPositionMs = livePos
                        val provId = srvNow.repoId
                        val refreshLinkFn = onRefreshServerLink
                        val canRefreshOnce = refreshLinkFn != null &&
                            provId.startsWith("vega_") &&
                            provId !in refreshedProvidersThisSession &&
                            !isRefreshingExpiredLink &&
                            !VegaProviderProfileRegistry.isTruncatedMoviePreviewDuration(
                                actualDurationMs = actualEndDur,
                                expectedRuntimeMinutes = runtimeMins.takeIf { it > 0 },
                                isSeriesEpisode = false,
                                providerId = provId
                            )
                        if (canRefreshOnce) {
                            refreshedProvidersThisSession = refreshedProvidersThisSession + provId
                            isRefreshingExpiredLink = true
                            isBuffering = true
                            autoSwitchNotice = "Refreshing full movie stream..."
                            playerRefreshScope.launch {
                                val refreshed = runCatching {
                                    refreshLinkFn.invoke(
                                        latestRequest,
                                        provId,
                                        selectedLangCode,
                                        selectedQualityCode
                                    )
                                }.getOrDefault(emptyList())
                                isRefreshingExpiredLink = false
                                val freshMatch = refreshed.firstOrNull { cand ->
                                    cand.streamUrl.isNotBlank() && cand.streamUrl != srvNow.streamUrl
                                }
                                if (freshMatch != null && !isDisposed) {
                                    refreshedServers = listOf(freshMatch) + refreshedServers.filter { it.id != freshMatch.id }
                                    activeServerId = freshMatch.id
                                    autoSwitchNotice = "Resuming full movie stream..."
                                } else if (!isDisposed) {
                                    tryNextAutoServer("Stream ended early — switching to full-length source...")
                                }
                            }
                            return
                        }
                        if (tryNextAutoServer("Stream ended early — switching to full-length source...")) {
                            return
                        }
                    }

                    val dur = actualEndDur.takeIf { it >= 30_000L } ?: durationMs
                    latestOnProgressUpdate(latestRequest, dur, dur, latestServerName)
                    if (autoPlayNextEpisode && nextEpisode != null) {
                        nextEpisodeCountdown = 8
                        showNextEpisodeOverlay = true
                    }
                }
            }

            override fun onIsPlayingChanged(playing: Boolean) {
                if (!isEmbedMode) {
                    isPlaying = playing
                }
            }

            override fun onTracksChanged(tracks: Tracks) {
                if (!isEmbedMode) {
                    if (autoAudioSelectionEnabled && !manualAudioSelected) {
                        applyPreferredAudioCascade(
                            tracks = tracks,
                            trackSelector = trackSelector,
                            preferredLang = selectedLangCode,
                            originalLang = request.media.originalLanguage
                        )
                    }
                    val actualDurMs = runCatching { exoPlayer.duration }.getOrDefault(durationMs)
                        .takeIf { it >= 30_000L } ?: durationMs
                    val serverAudioFallback = activeServer
                        ?.takeIf { it.providerType != StreamProviderType.WEB_EMBED }
                        ?.let { srv ->
                            srv.supportedLanguages.firstOrNull {
                                it.isNotBlank() && !it.equals("Default Audio", ignoreCase = true)
                            } ?: srv.audioPriorityLabel.takeIf {
                                (srv.supportedLanguages.isNotEmpty() || srv.streamUrl.startsWith("file://")) &&
                                    it.isNotBlank() &&
                                    !it.equals("Default Audio", ignoreCase = true)
                            }
                        }
                    val fallbackAudioLabel = serverAudioFallback
                        ?: playbackProvider.resolveTruthfulAudioLabelForMedia(
                            request.media,
                            selectedLangCode
                        )
                    qualityOptions = extractVideoQualityOptions(
                        tracks = tracks,
                        player = exoPlayer,
                        presetMode = qualityPresetMode,
                        durationMs = actualDurMs,
                        runtimeMinutes = runtimeMins
                    )
                    exoAudioTracks = enumerateAudioTracksWithTrackSelector(
                        trackSelector = trackSelector,
                        currentTracks = tracks,
                        playbackProvider = playbackProvider,
                        fallbackLabel = fallbackAudioLabel,
                        preferredLangCode = selectedLangCode
                    )
                    val concreteAudioTracks = exoAudioTracks.filterNot { it.isAutoOption }
                    val currentSrv = activeServer
                    val streamHasHindiTrack = concreteAudioTracks.any {
                        it.languageCode.equals(NxshaAudioPolicy.CODE_HINDI, ignoreCase = true) ||
                            NxshaAudioPolicy.normalizeCode(it.languageLabel) == NxshaAudioPolicy.CODE_HINDI
                    }
                    val streamHasEnglishTrack = concreteAudioTracks.any {
                        it.languageCode.equals(NxshaAudioPolicy.CODE_ENG, ignoreCase = true) ||
                            NxshaAudioPolicy.normalizeCode(it.languageLabel) == NxshaAudioPolicy.CODE_ENG
                    }
                    val normalizedPrefAudio = NxshaAudioPolicy.normalizeCode(selectedLangCode)
                    val actualStreamAudioRank = when (normalizedPrefAudio) {
                        NxshaAudioPolicy.CODE_ENG -> when {
                            streamHasEnglishTrack -> 0
                            streamHasHindiTrack -> 1
                            else -> 2
                        }
                        NxshaAudioPolicy.CODE_DEFAULT -> 0
                        else -> when {
                            streamHasHindiTrack -> 0
                            streamHasEnglishTrack -> 1
                            else -> 2
                        }
                    }
                    if (autoAudioSelectionEnabled &&
                        !manualAudioSelected &&
                        !userManuallySelectedServer &&
                        actualStreamAudioRank > 0 &&
                        concreteAudioTracks.isNotEmpty() &&
                        currentSrv != null &&
                        !currentSrv.streamUrl.startsWith("file://")
                    ) {
                        val remainingPool = servers.filter { candidate ->
                            candidate.id != currentSrv.id && candidate.id !in failedServerIds
                        }
                        val preferredDirectPool = remainingPool.filter {
                            it.providerType != StreamProviderType.WEB_EMBED
                        }.ifEmpty { remainingPool }
                        val betterAudioServer = preferredDirectPool
                            .filter { candidate ->
                                StreamDiagnosticsService.resolveServerAudioRank(
                                    server = candidate,
                                    preferredAudioLang = selectedLangCode,
                                    originalLanguage = request.media.originalLanguage
                                ) < actualStreamAudioRank
                            }
                            .minByOrNull { candidate ->
                                StreamDiagnosticsService.resolveServerAudioRank(
                                    server = candidate,
                                    preferredAudioLang = selectedLangCode,
                                    originalLanguage = request.media.originalLanguage
                                )
                            }
                        if (betterAudioServer != null) {
                            failedServerIds = failedServerIds + currentSrv.id
                            capturedNativeStream = null
                            isBuffering = true
                            activeServerId = betterAudioServer.id
                            val targetBadge = betterAudioServer.audioPriorityLabel.ifBlank {
                                playbackProvider.resolveAudioPriorityLabel(selectedLangCode)
                            }
                            autoSwitchNotice = "Switching to ${betterAudioServer.name} ($targetBadge)..."
                            return
                        }
                    }
                    subtitleOptions = extractSubtitleOptions(tracks, exoPlayer)
                    val activeAudio = concreteAudioTracks.firstOrNull { it.isSelected }?.languageLabel
                        ?: exoAudioTracks.firstOrNull { it.isSelected }?.languageLabel.orEmpty()
                    if (activeAudio.isNotBlank()) {
                        diagnosedAudioTrack = activeAudio
                        diagnosedAudioTrackCount = concreteAudioTracks.size.coerceAtLeast(1)
                    }
                    playbackManager?.updateDecodedAudioTracks(
                        tracks = concreteAudioTracks.map { it.languageLabel },
                        activeLanguageLabel = activeAudio.ifBlank { fallbackAudioLabel }
                    )
                    val selectedVideoFormat = tracks.groups
                        .filter { it.type == C.TRACK_TYPE_VIDEO }
                        .flatMap { group ->
                            (0 until group.length)
                                .filter { group.isTrackSelected(it) }
                                .map { group.getTrackFormat(it) }
                        }
                        .firstOrNull()
                    if (selectedVideoFormat != null && selectedVideoFormat.bitrate > 0) {
                        diagnosedVideoBitrateKbps = selectedVideoFormat.bitrate / 1000
                    }
                    val nativeHeights = qualityOptions
                        .mapNotNull { it.id.removePrefix("v_").toIntOrNull() }
                        .filter { it > 0 }
                        .distinct()
                        .sorted()
                    val nativeAudioPairs = concreteAudioTracks.map { item ->
                        item.languageCode to item.languageLabel
                    }.distinctBy { "${it.first.lowercase()}|${it.second.lowercase()}" }
                    emitLiveTracksSync(
                        nativeAudioPairs.takeIf { it.isNotEmpty() },
                        activeAudio.takeIf { it.isNotBlank() },
                        concreteAudioTracks.firstOrNull { it.isSelected }?.languageCode
                            ?: activeAudio.takeIf { it.isNotBlank() }?.let { playbackProvider.mapLanguageNameToCode(it) },
                        nativeHeights.takeIf { it.isNotEmpty() },
                        selectedVideoFormat?.height?.takeIf { it > 0 } ?: diagnosedVideoHeight,
                        diagnosedVideoBitrateKbps
                    )
                }
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (!isEmbedMode && videoSize.width > 0 && videoSize.height > 0) {
                    videoWidth = videoSize.width
                    videoHeight = videoSize.height
                    diagnosedVideoWidth = videoSize.width
                    diagnosedVideoHeight = videoSize.height
                    videoPixelRatio = videoSize.pixelWidthHeightRatio
                    emitLiveTracksSync(
                        null,
                        null,
                        null,
                        null,
                        videoSize.height,
                        null
                    )
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                if (error.errorCode in 6000..6008) {
                    isProtectedContentBlocked = true
                }
                if (!isEmbedMode) {
                    isBuffering = false
                    val livePos = runCatching { exoPlayer.currentPosition }.getOrDefault(currentPositionMs)
                    if (livePos > 1_500L) pendingSeekPositionMs = livePos
                    val isTransientNetwork = error.errorCode in setOf(
                        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
                        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
                        PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
                        PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW
                    )
                    if (isTransientNetwork && autoFailoverAttempts < 2 && !isDisposed) {
                        autoFailoverAttempts++
                        isBuffering = true
                        autoSwitchNotice = "Reconnecting stream..."
                        runCatching {
                            exoPlayer.prepare()
                            exoPlayer.playWhenReady = true
                        }
                        return
                    }
                    if (capturedNativeStream != null) {
                        ExtractedStreamCache.invalidate(streamCacheKey)
                        capturedNativeStream = null
                    }
                    val rootHttp = generateSequence(error as Throwable) { it.cause }
                        .filterIsInstance<androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException>()
                        .firstOrNull()
                    val plainReason = when (rootHttp?.responseCode) {
                        401, 403, 410 -> "Refreshing stream link..."
                        404 -> "Switching to next stream..."
                        429 -> "Switching to faster mirror..."
                        else -> "Reconnecting stream..."
                    }
                    tryNextAutoServer(plainReason)
                }
            }
        }
        exoPlayer.addListener(listener)
        onDispose { exoPlayer.removeListener(listener) }
    }

    // Reliable watch history / Continue Watching sync for EVERY streaming mode (ExoPlayer + WebView Embed)
    LaunchedEffect(request.media.mediaKey, request.seasonNumber, request.episodeNumber) {
        var ticks = 0
        var lastSavedPos = -1L
        while (true) {
            delay(250L)
            if (isDisposed) break
            if (latestIsEmbedMode) {
                if (playbackError == null && !isBuffering && latestIsPlaying) {
                    currentPositionMs += 250L
                }
            } else {
                val exoPos = runCatching { exoPlayer.currentPosition }.getOrDefault(currentPositionMs)
                val exoDur = runCatching { exoPlayer.duration }.getOrDefault(-1L)
                if (exoDur > 0L) {
                    durationMs = exoDur
                    if (exoPos >= 0L) {
                        currentPositionMs = exoPos.coerceIn(0L, exoDur)
                    }
                } else if (exoPos > 0L) {
                    currentPositionMs = exoPos
                }
            }
            ticks++
            // Save every 4 seconds whenever position has meaningfully progressed
            if (ticks % 16 == 0 && currentPositionMs >= 2_000L && kotlin.math.abs(currentPositionMs - lastSavedPos) >= 1_500L) {
                lastSavedPos = currentPositionMs
                latestOnProgressUpdate(
                    latestRequest,
                    currentPositionMs,
                    durationMs.coerceAtLeast(60_000L),
                    latestServerName
                )
            }
        }
    }

    // Auto-hide controls in native player mode
    LaunchedEffect(controlsVisible, isPlaying, activeSheet, isEmbedMode, isScreenLocked) {
        if (!isEmbedMode && controlsVisible && isPlaying && activeSheet == null && !isScreenLocked) {
            delay(3800L)
            controlsVisible = false
        }
    }

    // Auto-play next episode countdown
    LaunchedEffect(showNextEpisodeOverlay, nextEpisode) {
        if (showNextEpisodeOverlay && nextEpisode != null) {
            while (nextEpisodeCountdown > 0) {
                delay(1000L)
                nextEpisodeCountdown--
            }
            showNextEpisodeOverlay = false
            onSwitchEpisode(
                request.copy(
                    seasonNumber = nextEpisode.seasonNumber,
                    episodeNumber = nextEpisode.episodeNumber,
                    episodeTitle = nextEpisode.title,
                    resumePositionMs = 0L,
                    initialAudioLang = selectedLangCode,
                    initialResolution = selectedQualityCode
                )
            )
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        if (isEmbedMode && activeServer != null) {
            key(webViewRecoveryKey) {
                EmbedStreamWebView(
                    embedUrl = activeServer.streamUrl,
                    serverId = activeServer.id,
                    reloadNonce = embedReloadNonce,
                    preferredAudioLang = selectedLangCode,
                    originalAudioLang = request.media.originalLanguage,
                    autoAudioSelectionEnabled = autoAudioSelectionEnabled,
                    preferredResolutionCode = selectedQualityCode ?: effectiveResolutionCode,
                    isAutoQuality = isAutoQualityMode,
                    resumePositionMs = maxOf(pendingSeekPositionMs, currentPositionMs, request.resumePositionMs),
                    isInPipMode = isInPipMode || isInAppMiniMode,
                    onDownloadRequested = { activeSheet = PlayerSheetType.DOWNLOAD },
                    onLoadingChanged = { loading -> isBuffering = loading },
                    onPlayingChanged = { playing ->
                        isPlaying = playing
                        if (playing) {
                            embedVideoDetected = true
                            isBuffering = false
                            onReportServerHealth(activeServer.id, true, 200)
                        }
                    },
                    onVideoDetected = {
                        embedVideoDetected = true
                        isBuffering = false
                    },
                    onStreamCaptured = { captured ->
                        ExtractedStreamCache.put(streamCacheKey, captured)
                        val existing = capturedNativeStream
                        val shouldUpgrade = existing == null ||
                            (captured.hasHindiTrack && !existing.hasHindiTrack) ||
                            (captured.isMasterPlaylist && !existing.isMasterPlaylist)
                        if (shouldUpgrade && !isDisposed) {
                            pendingSeekPositionMs = currentPositionMs.coerceAtLeast(request.resumePositionMs)
                            capturedNativeStream = captured
                            embedVideoDetected = true
                            isStreamMuted = false
                            val audioSummary = if (captured.hasHindiTrack) {
                                "Hindi Ready"
                            } else {
                                activeAudioLabel
                            }
                            autoSwitchNotice = "Native Player · $audioSummary"
                        }
                    },
                    onTimeUpdate = { posMs, durMs ->
                        embedVideoDetected = true
                        if (posMs > 1000L) {
                            currentPositionMs = posMs
                        }
                        if (durMs >= 30_000L) {
                            durationMs = durMs
                        }
                    },
                    onVideoSizeChanged = { w, h ->
                        if (w > 0 && h > 0) {
                            embedVideoDetected = true
                            videoWidth = w
                            videoHeight = h
                            diagnosedVideoWidth = w
                            diagnosedVideoHeight = h
                            videoPixelRatio = 1f
                            emitLiveTracksSync(
                                null,
                                null,
                                null,
                                embedDetectedHeights.takeIf { it.isNotEmpty() } ?: listOf(h),
                                embedActiveQualityHeight.takeIf { it > 0 } ?: h,
                                null
                            )
                        }
                    },
                    onAudioDiagnostics = { muted, trackName, trackCount ->
                        isStreamMuted = muted
                        if (trackName.isNotBlank()) {
                            diagnosedAudioTrack = trackName
                            emitLiveTracksSync(
                                null,
                                trackName,
                                playbackProvider.mapLanguageNameToCode(trackName),
                                null,
                                null,
                                null
                            )
                        }
                        if (trackCount > 0) {
                            diagnosedAudioTrackCount = trackCount
                        }
                    },
                    onDetectedQualityLevels = { heights, activeH, bitrateKbps ->
                        val sortedHeights = heights.distinct().sorted()
                        if (sortedHeights.isNotEmpty()) {
                            embedDetectedHeights = sortedHeights
                        }
                        val bestPreferredHeight = NxshaResolutionPolicy.selectBestHeight(
                            availableHeights = sortedHeights,
                            preferredCode = selectedQualityCode ?: effectiveResolutionCode
                        )
                        val chosenHeight = if (!isAutoQualityMode && qualityPresetMode == "manual") {
                            if (bestPreferredHeight != null && bestPreferredHeight > 0 && bestPreferredHeight != activeH) {
                                embedCommandInvoker?.invoke("quality_height:$bestPreferredHeight")
                                bestPreferredHeight
                            } else {
                                activeH.takeIf { it > 0 } ?: (bestPreferredHeight ?: 0)
                            }
                        } else {
                            // Auto mode: enforce 480p or higher whenever any 480p+ level exists
                            if (activeH in 1 until NxshaResolutionPolicy.MIN_PREFERRED_HEIGHT &&
                                bestPreferredHeight != null &&
                                bestPreferredHeight >= NxshaResolutionPolicy.MIN_PREFERRED_HEIGHT
                            ) {
                                embedCommandInvoker?.invoke("auto_quality_height:$bestPreferredHeight")
                                bestPreferredHeight
                            } else {
                                activeH.takeIf { it > 0 } ?: (bestPreferredHeight ?: 0)
                            }
                        }
                        embedActiveQualityHeight = chosenHeight
                        if (chosenHeight > 0) {
                            diagnosedVideoHeight = chosenHeight
                        }
                        if (bitrateKbps > 0) {
                            diagnosedVideoBitrateKbps = bitrateKbps
                        }
                        emitLiveTracksSync(
                            null,
                            null,
                            null,
                            sortedHeights.takeIf { it.isNotEmpty() },
                            chosenHeight.takeIf { it > 0 } ?: diagnosedVideoHeight,
                            bitrateKbps.takeIf { it > 0 }
                        )
                    },
                    onDetectedAudioTracks = { tracksList, activeIdx ->
                        val cleanTracks = tracksList.filterNot { (_, lbl) ->
                            NxshaAudioPolicy.isSubtitleOrCaptionLabel(lbl)
                        }
                        if (cleanTracks.isNotEmpty()) {
                            embedDetectedAudioTracks = cleanTracks
                            diagnosedAudioTrackCount = cleanTracks.size
                        }
                        embedActiveAudioIndex = activeIdx
                        // Automatically switch to Hindi -> English -> Original Source Language
                        if (autoAudioSelectionEnabled && !manualAudioSelected && cleanTracks.isNotEmpty()) {
                            val targetIdx = NxshaAudioPolicy.findPreferredAudioTrackIndex(
                                detectedAudioTracks = cleanTracks,
                                preferredLangCode = selectedLangCode,
                                originalLangCode = request.media.originalLanguage
                            )
                            if (targetIdx != null && targetIdx != activeIdx && !autoAudioAttemptedForServer) {
                                autoAudioAttemptedForServer = true
                                embedCommandInvoker?.invoke("auto_audio_index:$targetIdx")
                            }
                            // If current Nxsha mirror lacks preferred audio (e.g. Hindi) and another multi-lang
                            // Nxsha mirror is untried, automatically switch up to 2 times to find preferred audio.
                            val normPref = NxshaAudioPolicy.normalizeCode(selectedLangCode)
                            val hasHindiTrack = cleanTracks.any { (_, lbl) ->
                                NxshaAudioPolicy.normalizeCode(lbl) == NxshaAudioPolicy.CODE_HINDI
                            }
                            val hasEngTrack = cleanTracks.any { (_, lbl) ->
                                NxshaAudioPolicy.normalizeCode(lbl) == NxshaAudioPolicy.CODE_ENG
                            }
                            val currentEmbedAudioRank = when (normPref) {
                                NxshaAudioPolicy.CODE_ENG -> when {
                                    hasEngTrack -> 0
                                    hasHindiTrack -> 1
                                    else -> 2
                                }
                                NxshaAudioPolicy.CODE_DEFAULT -> 0
                                else -> when {
                                    hasHindiTrack -> 0
                                    hasEngTrack -> 1
                                    else -> 2
                                }
                            }
                            val currentSrv = activeServer
                            if (!userManuallySelectedServer &&
                                autoProviderFallback &&
                                currentEmbedAudioRank > 0 &&
                                autoAudioServerHops < 2
                            ) {
                                val betterMirror = servers.firstOrNull { cand ->
                                    cand.id != currentSrv.id &&
                                        cand.id !in failedServerIds &&
                                        StreamDiagnosticsService.resolveServerAudioRank(
                                            server = cand,
                                            preferredAudioLang = selectedLangCode,
                                            originalLanguage = request.media.originalLanguage
                                        ) < currentEmbedAudioRank &&
                                        (cand.isPrimaryMirror ||
                                            cand.name.contains("Multi-Lang", ignoreCase = true) ||
                                            cand.name.contains("Hindi", ignoreCase = true) ||
                                            cand.id == "nxsha_en_fallback")
                                }
                                if (betterMirror != null) {
                                    autoAudioServerHops++
                                    failedServerIds = failedServerIds + currentSrv.id
                                    isBuffering = true
                                    activeServerId = betterMirror.id
                                    autoSwitchNotice = "Switching to ${betterMirror.name}..."
                                    return@EmbedStreamWebView
                                }
                            }
                        }
                        val activeLbl = cleanTracks.firstOrNull { it.first == activeIdx }?.second
                            ?: cleanTracks.firstOrNull()?.second
                        if (!activeLbl.isNullOrBlank()) {
                            diagnosedAudioTrack = activeLbl
                            val mappedCode = playbackProvider.mapLanguageNameToCode(activeLbl)
                            val mappedPairs = cleanTracks.map { (_, lbl) ->
                                playbackProvider.mapLanguageNameToCode(lbl) to lbl
                            }
                            emitLiveTracksSync(
                                mappedPairs,
                                activeLbl,
                                mappedCode,
                                null,
                                null,
                                null
                            )
                        }
                    },
                    onRegisterCommandHandler = { handler ->
                        embedCommandInvoker = handler
                    },
                    onRenderProcessCrash = { msg ->
                        isBuffering = false
                        webViewRecoveryKey++
                        tryNextAutoServer(msg)
                    },
                    onError = { errMsg ->
                        isBuffering = false
                        tryNextAutoServer(errMsg)
                    },
                    modifier = Modifier
                        .fillMaxSize()
                        .onGloballyPositioned { coords ->
                            val bounds = coords.boundsInWindow()
                            if (bounds.width > 0f && bounds.height > 0f) {
                                videoSourceRect = Rect(
                                    bounds.left.roundToInt(),
                                    bounds.top.roundToInt(),
                                    bounds.right.roundToInt(),
                                    bounds.bottom.roundToInt()
                                )
                            }
                        }
                )
            }

            // Prominent One-Tap Unmute Pill if any embed player starts muted
            if (!isInPipMode && !isInAppMiniMode && isStreamMuted && playbackError == null && !isRecoveringFailover) {
                Surface(
                    onClick = {
                        isStreamMuted = false
                        runCatching {
                            audioManager?.let { am ->
                                val maxVol = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                                if (am.getStreamVolume(AudioManager.STREAM_MUSIC) == 0) {
                                    am.setStreamVolume(AudioManager.STREAM_MUSIC, (maxVol * 0.6f).roundToInt().coerceIn(1, maxVol), 0)
                                }
                            }
                        }
                        embedCommandInvoker?.invoke("unmute")
                        autoSwitchNotice = "Audio Unmuted · ${playbackProvider.resolveAudioPriorityLabel(selectedLangCode)}"
                    },
                    shape = CircleShape,
                    color = LumGold,
                    border = BorderStroke(1.5.dp, Color.White.copy(alpha = 0.7f)),
                    modifier = Modifier
                        .align(Alignment.Center)
                        .testTag("player_unmute_audio_pill")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
                            contentDescription = "Tap to unmute audio",
                            tint = Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = "Tap to Unmute Audio",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.ExtraBold),
                            color = Color.White
                        )
                    }
                }
            }

            // Clean minimal floating top & bottom bars in fullscreen player (hidden in PiP/mini mode or when locked)
            if (!isInPipMode && !isInAppMiniMode && !isScreenLocked) {
                androidx.compose.animation.AnimatedVisibility(
                    visible = embedControlsExpanded,
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = Modifier.align(Alignment.TopCenter)
                ) {
                    PlayerTopBar(
                        request = request,
                        activeAudioLabel = activeAudioLabel,
                        activeQualityLabel = activeQualityShort,
                        showPipButton = isPipSupported && !isProtectedContentBlocked,
                        onBack = handleBackOrExit,
                        onClose = pauseAndExitPlayer,
                        onEnterPip = { enterPipManually() },
                        onToggleInAppMiniMode = {
                            activeSheet = null
                            onToggleInAppMiniMode()
                        },
                        onToggleOrientation = { isPortraitMode = !isPortraitMode },
                        onToggleLock = {
                            isScreenLocked = true
                            showUnlockPill = true
                        },
                        onOpenSettings = { activeSheet = PlayerSheetType.SETTINGS },
                        onOpenAudioQuality = { activeSheet = PlayerSheetType.QUALITY }
                    )
                }

                // Center transport controls for Embed playback (-10s, Play/Pause, +10s)
                androidx.compose.animation.AnimatedVisibility(
                    visible = embedControlsExpanded &&
                        !isStreamMuted &&
                        playbackError == null &&
                        (embedVideoDetected || !isBuffering),
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = Modifier.align(Alignment.Center)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(28.dp)
                    ) {
                        Surface(
                            onClick = {
                                val target = (currentPositionMs - 10_000L).coerceAtLeast(0L)
                                currentPositionMs = target
                                embedCommandInvoker?.invoke("rewind10")
                                seekHudText = "-10s"
                            },
                            shape = CircleShape,
                            color = ObsidianBlack.copy(alpha = 0.65f),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)),
                            modifier = Modifier
                                .size(52.dp)
                                .testTag("embed_rewind_button")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.Replay10,
                                    contentDescription = "Back 10 seconds",
                                    tint = Color.White,
                                    modifier = Modifier.size(28.dp)
                                )
                            }
                        }

                        Surface(
                            onClick = {
                                val nextPlaying = !isPlaying
                                isPlaying = nextPlaying
                                embedCommandInvoker?.invoke(if (nextPlaying) "play" else "pause")
                            },
                            shape = CircleShape,
                            color = Color.White.copy(alpha = 0.94f),
                            modifier = Modifier
                                .size(62.dp)
                                .testTag("embed_play_pause_button")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                    contentDescription = if (isPlaying) "Pause" else "Play",
                                    tint = ObsidianBlack,
                                    modifier = Modifier.size(34.dp)
                                )
                            }
                        }

                        Surface(
                            onClick = {
                                val maxDur = durationMs.takeIf { it > 0L } ?: (currentPositionMs + 10_000L)
                                val target = (currentPositionMs + 10_000L).coerceAtMost(maxDur)
                                currentPositionMs = target
                                embedCommandInvoker?.invoke("forward10")
                                seekHudText = "+10s"
                            },
                            shape = CircleShape,
                            color = ObsidianBlack.copy(alpha = 0.65f),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)),
                            modifier = Modifier
                                .size(52.dp)
                                .testTag("embed_forward_button")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.Forward10,
                                    contentDescription = "Forward 10 seconds",
                                    tint = Color.White,
                                    modifier = Modifier.size(28.dp)
                                )
                            }
                        }
                    }
                }

                // Compact floating controls toggle button when HUD is collapsed
                if (!embedControlsExpanded) {
                    Surface(
                        onClick = { embedControlsExpanded = true },
                        shape = CircleShape,
                        color = ObsidianBlack.copy(alpha = 0.65f),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.18f)),
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(14.dp)
                            .testTag("embed_expand_controls_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Tune,
                                contentDescription = "Show controls",
                                tint = LumGold,
                                modifier = Modifier.size(15.dp)
                            )
                            val pillLabel = listOf(activeAudioLabel, activeQualityShort)
                                .filter { it.isNotBlank() }
                                .joinToString(" · ")
                                .ifBlank { "Controls" }
                            Text(
                                text = pillLabel,
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = Color.White
                            )
                        }
                    }
                }

                androidx.compose.animation.AnimatedVisibility(
                    visible = embedControlsExpanded,
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = Modifier.align(Alignment.BottomCenter)
                ) {
                    Surface(
                        color = ObsidianBlack.copy(alpha = 0.80f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            LazyRow(
                                modifier = Modifier.weight(1f),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                if (hasMultipleAudioTracks) {
                                    item {
                                        PlayerActionChip(
                                            icon = Icons.Rounded.GraphicEq,
                                            label = activeAudioLabel.ifBlank { stringResource(R.string.player_audio) },
                                            highlighted = true,
                                            onClick = { activeSheet = PlayerSheetType.AUDIO },
                                            testTag = "embed_audio_button"
                                        )
                                    }
                                }
                                item {
                                    PlayerActionChip(
                                        icon = Icons.Rounded.HighQuality,
                                        label = activeQualityShort,
                                        highlighted = hasMultipleQualities,
                                        enabled = hasMultipleQualities,
                                        onClick = { if (hasMultipleQualities) activeSheet = PlayerSheetType.QUALITY },
                                        testTag = "embed_quality_button"
                                    )
                                }
                                if (isStreamMuted) {
                                    item {
                                        PlayerActionChip(
                                            icon = Icons.AutoMirrored.Rounded.VolumeOff,
                                            label = "Unmute",
                                            highlighted = true,
                                            onClick = {
                                                isStreamMuted = false
                                                embedCommandInvoker?.invoke("unmute")
                                                autoSwitchNotice = "Sound On · $activeAudioLabel"
                                            },
                                            testTag = "embed_unmute_button"
                                        )
                                    }
                                }
                                item {
                                    PlayerActionChip(
                                        icon = Icons.Rounded.ClosedCaption,
                                        label = when {
                                            selectedSubCode == "off" -> "Sub: Off"
                                            selectedSubCode.isBlank() -> "Sub: Auto"
                                            else -> "Sub: ${selectedSubCode.uppercase()}"
                                        },
                                        onClick = { activeSheet = PlayerSheetType.SUBTITLES },
                                        testTag = "embed_subtitles_button"
                                    )
                                }
                                item {
                                    PlayerActionChip(
                                        icon = Icons.Rounded.Speed,
                                        label = "${playbackSpeed}x",
                                        onClick = { activeSheet = PlayerSheetType.SPEED },
                                        testTag = "embed_speed_button"
                                    )
                                }
                                item {
                                    PlayerActionChip(
                                        icon = Icons.Rounded.Dns,
                                        label = "Streams",
                                        onClick = { activeSheet = PlayerSheetType.SERVERS },
                                        testTag = "embed_server_priority_button"
                                    )
                                }
                                if (request.media.previewStreamUrl?.startsWith("file://") != true) {
                                    item {
                                        PlayerActionChip(
                                            icon = Icons.Rounded.Download,
                                            label = "Download",
                                            highlighted = true,
                                            onClick = { activeSheet = PlayerSheetType.DOWNLOAD },
                                            testTag = "embed_download_button"
                                        )
                                    }
                                }
                                if (request.episodesInSeason.isNotEmpty()) {
                                    item {
                                        PlayerActionChip(
                                            icon = Icons.AutoMirrored.Rounded.PlaylistPlay,
                                            label = "Episodes",
                                            onClick = { activeSheet = PlayerSheetType.EPISODES },
                                            testTag = "embed_episodes_button"
                                        )
                                    }
                                }
                                if (previousEpisode != null) {
                                    item {
                                        PlayerActionChip(
                                            icon = Icons.Rounded.SkipPrevious,
                                            label = "Prev",
                                            onClick = {
                                                onSwitchEpisode(
                                                    request.copy(
                                                        seasonNumber = previousEpisode.seasonNumber,
                                                        episodeNumber = previousEpisode.episodeNumber,
                                                        episodeTitle = previousEpisode.title,
                                                        resumePositionMs = 0L,
                                                        initialAudioLang = selectedLangCode,
                                                        initialResolution = selectedQualityCode
                                                    )
                                                )
                                            },
                                            testTag = "embed_prev_episode_button"
                                        )
                                    }
                                }
                                if (nextEpisode != null) {
                                    item {
                                        PlayerActionChip(
                                            icon = Icons.Rounded.SkipNext,
                                            label = "Next",
                                            onClick = {
                                                onSwitchEpisode(
                                                    request.copy(
                                                        seasonNumber = nextEpisode.seasonNumber,
                                                        episodeNumber = nextEpisode.episodeNumber,
                                                        episodeTitle = nextEpisode.title,
                                                        resumePositionMs = 0L,
                                                        initialAudioLang = selectedLangCode,
                                                        initialResolution = selectedQualityCode
                                                    )
                                                )
                                            },
                                            testTag = "embed_next_episode_button"
                                        )
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.width(8.dp))

                            PlayerActionChip(
                                icon = Icons.Rounded.LockOpen,
                                label = "Lock",
                                onClick = {
                                    isScreenLocked = true
                                    showUnlockPill = true
                                },
                                testTag = "embed_lock_button"
                            )
                        }
                    }
                }
            }
        } else {
            // Native Media3 ExoPlayer View backed by TextureView inside a centered FrameLayout.
            // Explicitly resets stale TextureView transforms & re-centers AspectRatioFrameLayout
            // on orientation / container size / video aspect changes to prevent left-shifted landscape glitches.
            AndroidView(
                factory = { ctx ->
                    val container = FrameLayout(ctx).apply {
                        setBackgroundColor(android.graphics.Color.BLACK)
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                    }
                    val inflated = runCatching {
                        LayoutInflater.from(ctx)
                            .inflate(R.layout.lumtv_texture_player_view, container, false) as PlayerView
                    }.getOrElse {
                        PlayerView(ctx)
                    }
                    inflated.apply {
                        useController = false
                        player = exoPlayer
                        this.resizeMode = resizeMode
                        layoutParams = FrameLayout.LayoutParams(
                            FrameLayout.LayoutParams.MATCH_PARENT,
                            FrameLayout.LayoutParams.MATCH_PARENT,
                            Gravity.CENTER
                        )
                        setBackgroundColor(android.graphics.Color.BLACK)
                    }
                    container.addView(inflated)
                    container.addOnLayoutChangeListener { _, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom ->
                        val wChanged = (right - left) != (oldRight - oldLeft)
                        val hChanged = (bottom - top) != (oldBottom - oldTop)
                        if (wChanged || hChanged) {
                            syncPlayerViewSurfaceLayout(container, inflated, inflated.resizeMode)
                        }
                    }
                    container
                },
                update = { container ->
                    val view = container.getChildAt(0) as? PlayerView ?: return@AndroidView
                    if (view.player !== exoPlayer) view.player = exoPlayer
                    if (view.resizeMode != resizeMode) view.resizeMode = resizeMode
                    // Read viewport & video dimension states so Compose triggers resync on rotation/aspect updates
                    val unusedViewportW = playerViewportSize.width
                    val unusedVideoW = videoWidth
                    val unusedVideoH = videoHeight
                    if (unusedViewportW >= 0 && unusedVideoW >= 0 && unusedVideoH >= 0) {
                        syncPlayerViewSurfaceLayout(container, view, resizeMode)
                    }
                },
                modifier = Modifier
                    .fillMaxSize()
                    .onSizeChanged { newSize ->
                        if (newSize != playerViewportSize) {
                            playerViewportSize = newSize
                        }
                    }
                    .onGloballyPositioned { coords ->
                        val bounds = coords.boundsInWindow()
                        if (bounds.width > 0f && bounds.height > 0f) {
                            videoSourceRect = Rect(
                                bounds.left.roundToInt(),
                                bounds.top.roundToInt(),
                                bounds.right.roundToInt(),
                                bounds.bottom.roundToInt()
                            )
                        }
                    }
                    .pointerInput(isScreenLocked, isInPipMode, isInAppMiniMode) {
                        if (isScreenLocked || isInPipMode || isInAppMiniMode) return@pointerInput
                        detectTapGestures(
                            onTap = { controlsVisible = !controlsVisible },
                            onDoubleTap = { offset ->
                                val isLeft = offset.x < size.width / 2f
                                val exoDur = exoPlayer.duration
                                val basePos = if (exoDur >= 30_000L) {
                                    exoPlayer.currentPosition.coerceAtLeast(currentPositionMs)
                                } else {
                                    currentPositionMs
                                }
                                val maxDur = exoDur.takeIf { it >= 30_000L } ?: durationMs
                                val target = if (isLeft) {
                                    (basePos - 10_000L).coerceAtLeast(0L)
                                } else {
                                    (basePos + 10_000L).coerceAtMost(maxDur)
                                }
                                currentPositionMs = target
                                if (exoDur in 1..29_999L) {
                                    exoPlayer.seekTo(target % exoDur)
                                } else {
                                    exoPlayer.seekTo(target)
                                }
                                seekHudText = if (isLeft) "-10s" else "+10s"
                            }
                        )
                    }
            )

            // Native ExoPlayer Controls Overlay (hidden in PiP/mini mode or when locked)
            if (!isInPipMode && !isInAppMiniMode && !isScreenLocked) {
                androidx.compose.animation.AnimatedVisibility(
                    visible = controlsVisible || (playbackError != null && !isRecoveringFailover),
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = Modifier.fillMaxSize()
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    colorStops = arrayOf(
                                        0.0f to Color.Black.copy(alpha = 0.78f),
                                        0.35f to Color.Black.copy(alpha = 0.18f),
                                        0.65f to Color.Black.copy(alpha = 0.18f),
                                        1.0f to Color.Black.copy(alpha = 0.86f)
                                    )
                                )
                            )
                    ) {
                        PlayerTopBar(
                            request = request,
                            activeAudioLabel = activeAudioLabel,
                            activeQualityLabel = activeQualityShort,
                            showPipButton = isPipSupported && !isProtectedContentBlocked,
                            onBack = handleBackOrExit,
                            onClose = pauseAndExitPlayer,
                            onEnterPip = { enterPipManually() },
                            onToggleInAppMiniMode = {
                                activeSheet = null
                                onToggleInAppMiniMode()
                            },
                            onToggleOrientation = { isPortraitMode = !isPortraitMode },
                            onToggleLock = {
                                isScreenLocked = true
                                controlsVisible = false
                                showUnlockPill = true
                            },
                            onOpenSettings = { activeSheet = PlayerSheetType.SETTINGS },
                            onOpenAudioQuality = { activeSheet = PlayerSheetType.QUALITY },
                            modifier = Modifier.align(Alignment.TopCenter)
                        )

                        // Clean left-edge "Tap to Lock" pill
                        Surface(
                            onClick = {
                                isScreenLocked = true
                                controlsVisible = false
                                showUnlockPill = true
                            },
                            shape = CircleShape,
                            color = ObsidianBlack.copy(alpha = 0.56f),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)),
                            modifier = Modifier
                                .align(Alignment.CenterStart)
                                .padding(start = 18.dp)
                                .testTag("player_left_lock_pill")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.LockOpen,
                                    contentDescription = "Tap to Lock",
                                    tint = Color.White,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = "Tap to Lock",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Color.White
                                )
                            }
                        }

                        if (playbackError == null) {
                            Row(
                                modifier = Modifier.align(Alignment.Center),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(32.dp)
                            ) {
                                Surface(
                                    onClick = {
                                        val exoDur = exoPlayer.duration
                                        val basePos = if (exoDur >= 30_000L) {
                                            exoPlayer.currentPosition.coerceAtLeast(currentPositionMs)
                                        } else {
                                            currentPositionMs
                                        }
                                        val target = (basePos - 10_000L).coerceAtLeast(0L)
                                        currentPositionMs = target
                                        if (exoDur in 1..29_999L) {
                                            exoPlayer.seekTo(target % exoDur)
                                        } else {
                                            exoPlayer.seekTo(target)
                                        }
                                    },
                                    shape = CircleShape,
                                    color = Color.Black.copy(alpha = 0.45f),
                                    modifier = Modifier
                                        .size(54.dp)
                                        .testTag("player_rewind_button")
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Rounded.Replay10,
                                            contentDescription = "Back 10s",
                                            tint = Color.White,
                                            modifier = Modifier.size(30.dp)
                                        )
                                    }
                                }

                                Surface(
                                    onClick = {
                                        if (exoPlayer.playbackState == Player.STATE_ENDED) {
                                            exoPlayer.seekTo(0L)
                                            exoPlayer.play()
                                            isPlaying = true
                                        } else if (isPlaying) {
                                            isPlaying = false
                                            exoPlayer.pause()
                                        } else {
                                            isPlaying = true
                                            exoPlayer.play()
                                        }
                                    },
                                    shape = CircleShape,
                                    color = Color.White,
                                    modifier = Modifier
                                        .size(66.dp)
                                        .testTag("player_play_pause_button")
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                            contentDescription = if (isPlaying) "Pause" else "Play",
                                            tint = ObsidianBlack,
                                            modifier = Modifier.size(36.dp)
                                        )
                                    }
                                }

                                Surface(
                                    onClick = {
                                        val exoDur = exoPlayer.duration
                                        val basePos = if (exoDur >= 30_000L) {
                                            exoPlayer.currentPosition.coerceAtLeast(currentPositionMs)
                                        } else {
                                            currentPositionMs
                                        }
                                        val maxDur = exoDur.takeIf { it >= 30_000L } ?: durationMs
                                        val target = (basePos + 10_000L).coerceAtMost(maxDur)
                                        currentPositionMs = target
                                        if (exoDur in 1..29_999L) {
                                            exoPlayer.seekTo(target % exoDur)
                                        } else {
                                            exoPlayer.seekTo(target)
                                        }
                                    },
                                    shape = CircleShape,
                                    color = Color.Black.copy(alpha = 0.45f),
                                    modifier = Modifier
                                        .size(54.dp)
                                        .testTag("player_forward_button")
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Rounded.Forward10,
                                            contentDescription = "Forward 10s",
                                            tint = Color.White,
                                            modifier = Modifier.size(30.dp)
                                        )
                                    }
                                }
                            }

                            Column(
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .fillMaxWidth()
                                    .padding(horizontal = 20.dp, vertical = 12.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Text(
                                        text = formatDurationMs(currentPositionMs),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = Color.White
                                    )
                                    Slider(
                                        value = if (durationMs > 0L) (currentPositionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f,
                                        onValueChange = { fraction ->
                                            if (durationMs > 0L) {
                                                val seekTarget = (fraction * durationMs).toLong()
                                                currentPositionMs = seekTarget
                                                val exoDur = exoPlayer.duration
                                                if (exoDur in 1..29_999L) {
                                                    exoPlayer.seekTo(seekTarget % exoDur)
                                                } else {
                                                    exoPlayer.seekTo(seekTarget)
                                                }
                                            }
                                        },
                                        colors = SliderDefaults.colors(
                                            thumbColor = LumGold,
                                            activeTrackColor = LumGold,
                                            inactiveTrackColor = Color.White.copy(alpha = 0.28f)
                                        ),
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("player_seek_slider")
                                    )
                                    Text(
                                        text = formatDurationMs(durationMs),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = TextSecondary
                                    )
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    LazyRow(
                                        modifier = Modifier.weight(1f),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        if (hasMultipleAudioTracks) {
                                            item {
                                                PlayerActionChip(
                                                    icon = Icons.Rounded.GraphicEq,
                                                    label = activeAudioLabel.ifBlank { stringResource(R.string.player_audio) },
                                                    highlighted = true,
                                                    onClick = { activeSheet = PlayerSheetType.AUDIO },
                                                    testTag = "player_audio_button"
                                                )
                                            }
                                        }
                                        item {
                                            PlayerActionChip(
                                                icon = Icons.Rounded.HighQuality,
                                                label = activeQualityShort,
                                                highlighted = hasMultipleQualities,
                                                enabled = hasMultipleQualities,
                                                onClick = { if (hasMultipleQualities) activeSheet = PlayerSheetType.QUALITY },
                                                testTag = "player_quality_button"
                                            )
                                        }
                                        item {
                                            PlayerActionChip(
                                                icon = Icons.Rounded.ClosedCaption,
                                                label = "Sub",
                                                onClick = { activeSheet = PlayerSheetType.SUBTITLES },
                                                testTag = "player_subtitles_button"
                                            )
                                        }
                                        item {
                                            PlayerActionChip(
                                                icon = Icons.Rounded.Speed,
                                                label = "${playbackSpeed}x",
                                                onClick = { activeSheet = PlayerSheetType.SPEED },
                                                testTag = "player_speed_button"
                                            )
                                        }
                                        item {
                                            val fallbackSourceLabel = stringResource(R.string.player_source)
                                            val sourceChipLabel = remember(activeServer?.name, servers.size, fallbackSourceLabel) {
                                                val base = activeServer?.name?.trim().orEmpty()
                                                    .takeIf { it.isNotBlank() }
                                                    ?.let { if (it.length > 16) it.take(15) + "…" else it }
                                                    ?: fallbackSourceLabel
                                                if (servers.size > 1) "$base (${servers.size})" else base
                                            }
                                            PlayerActionChip(
                                                icon = Icons.Rounded.SwapHoriz,
                                                label = sourceChipLabel,
                                                highlighted = servers.size > 1,
                                                onClick = { activeSheet = PlayerSheetType.SERVERS },
                                                testTag = "player_server_priority_button"
                                            )
                                        }
                                        if (request.media.previewStreamUrl?.startsWith("file://") != true) {
                                            item {
                                                PlayerActionChip(
                                                    icon = Icons.Rounded.Download,
                                                    label = "Download",
                                                    highlighted = true,
                                                    onClick = { activeSheet = PlayerSheetType.DOWNLOAD },
                                                    testTag = "player_download_button"
                                                )
                                            }
                                        }
                                        if (request.episodesInSeason.isNotEmpty()) {
                                            item {
                                                PlayerActionChip(
                                                    icon = Icons.AutoMirrored.Rounded.PlaylistPlay,
                                                    label = "Episodes",
                                                    onClick = { activeSheet = PlayerSheetType.EPISODES },
                                                    testTag = "player_episodes_button"
                                                )
                                            }
                                        }
                                        if (previousEpisode != null) {
                                            item {
                                                PlayerActionChip(
                                                    icon = Icons.Rounded.SkipPrevious,
                                                    label = "Prev",
                                                    onClick = {
                                                        onSwitchEpisode(
                                                            request.copy(
                                                                seasonNumber = previousEpisode.seasonNumber,
                                                                episodeNumber = previousEpisode.episodeNumber,
                                                                episodeTitle = previousEpisode.title,
                                                                resumePositionMs = 0L,
                                                                initialAudioLang = selectedLangCode,
                                                                initialResolution = selectedQualityCode
                                                            )
                                                        )
                                                    },
                                                    testTag = "player_prev_episode_button"
                                                )
                                            }
                                        }
                                        if (nextEpisode != null) {
                                            item {
                                                PlayerActionChip(
                                                    icon = Icons.Rounded.SkipNext,
                                                    label = "Next",
                                                    onClick = {
                                                        onSwitchEpisode(
                                                            request.copy(
                                                                seasonNumber = nextEpisode.seasonNumber,
                                                                episodeNumber = nextEpisode.episodeNumber,
                                                                episodeTitle = nextEpisode.title,
                                                                resumePositionMs = 0L,
                                                                initialAudioLang = selectedLangCode,
                                                                initialResolution = selectedQualityCode
                                                            )
                                                        )
                                                    },
                                                    testTag = "player_next_episode_button"
                                                )
                                            }
                                        }
                                    }

                                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        IconButton(
                                            onClick = {
                                                resizeMode = when (resizeMode) {
                                                    AspectRatioFrameLayout.RESIZE_MODE_FIT -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                                                    AspectRatioFrameLayout.RESIZE_MODE_ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                                                    else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                                                }
                                            },
                                            modifier = Modifier.testTag("player_aspect_button")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.AspectRatio,
                                                contentDescription = "Resize video",
                                                tint = Color.White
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

        // Double-tap seek feedback HUD
        if (!isInPipMode && !isInAppMiniMode && seekHudText != null) {
            Surface(
                color = ObsidianBlack.copy(alpha = 0.78f),
                shape = CircleShape,
                border = BorderStroke(1.dp, LumGold.copy(alpha = 0.65f)),
                modifier = Modifier.align(Alignment.Center)
            ) {
                Text(
                    text = seekHudText.orEmpty(),
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    color = Color.White,
                    modifier = Modifier.padding(horizontal = 22.dp, vertical = 10.dp)
                )
            }
        }

        // Brightness / Volume vertical swipe HUD
        if (!isInPipMode && !isInAppMiniMode && gestureHudKind != null) {
            val isBrightness = gestureHudKind == "brightness"
            Surface(
                color = ObsidianBlack.copy(alpha = 0.84f),
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, LumGold.copy(alpha = 0.65f)),
                modifier = Modifier
                    .align(Alignment.Center)
                    .width(180.dp)
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = when {
                                isBrightness -> Icons.Rounded.Brightness6
                                gestureHudPercent == 0 -> Icons.AutoMirrored.Rounded.VolumeOff
                                else -> Icons.AutoMirrored.Rounded.VolumeUp
                            },
                            contentDescription = if (isBrightness) "Brightness" else "Volume",
                            tint = LumGold,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = "${if (isBrightness) "Brightness" else "Volume"} $gestureHudPercent%",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                            color = Color.White
                        )
                    }
                    LinearProgressIndicator(
                        progress = { (gestureHudPercent / 100f).coerceIn(0f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .clip(CircleShape),
                        color = LumGold,
                        trackColor = Color.White.copy(alpha = 0.22f)
                    )
                }
            }
        }

        // Screen Lock Transparent Touch Shield + Floating Unlock Pill
        if (isScreenLocked && !isInPipMode && !isInAppMiniMode) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) {
                        showUnlockPill = !showUnlockPill
                    }
                    .testTag("player_lock_shield")
            ) {
                androidx.compose.animation.AnimatedVisibility(
                    visible = showUnlockPill,
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 28.dp)
                ) {
                    Surface(
                        onClick = {
                            isScreenLocked = false
                            showUnlockPill = false
                            controlsVisible = true
                            embedControlsExpanded = true
                        },
                        shape = CircleShape,
                        color = ObsidianBlack.copy(alpha = 0.84f),
                        border = BorderStroke(1.dp, LumGold),
                        modifier = Modifier.testTag("player_unlock_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Lock,
                                contentDescription = "Unlock screen",
                                tint = LumGold,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "Screen Locked · Tap to Unlock",
                                style = MaterialTheme.typography.labelLarge,
                                color = Color.White
                            )
                        }
                    }
                }
            }
        }

        // Auto-Server Switch Notice Banner
        if (!isInPipMode && !isInAppMiniMode && autoSwitchNotice != null) {
            Surface(
                color = ObsidianBlack.copy(alpha = 0.86f),
                shape = CircleShape,
                border = BorderStroke(1.dp, LumGold.copy(alpha = 0.7f)),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 64.dp)
            ) {
                Text(
                    text = autoSwitchNotice.orEmpty(),
                    style = MaterialTheme.typography.labelLarge,
                    color = LumYellow,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                )
            }
        }

        // Buffering spinner (stays active while async resolution or automatic failover is recovering)
        if ((isBuffering || isRecoveringFailover) && (playbackError == null || isRecoveringFailover)) {
            CircularProgressIndicator(
                color = LumGold,
                modifier = Modifier.align(Alignment.Center)
            )
        }

        // Clean Playback Recovery Card (shown ONLY after all automatic failovers are exhausted)
        if (!isInPipMode && !isInAppMiniMode && playbackError != null && !isRecoveringFailover) {
            Surface(
                color = DeepSurface.copy(alpha = 0.96f),
                shape = RoundedCornerShape(20.dp),
                border = BorderStroke(1.dp, ErrorCrimson.copy(alpha = 0.45f)),
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(24.dp)
                    .widthIn(max = 400.dp)
                    .fillMaxWidth()
                    .testTag("player_error_recovery_card")
            ) {
                Column(
                    modifier = Modifier.padding(22.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ErrorOutline,
                        contentDescription = "Stream unavailable",
                        tint = LumGold,
                        modifier = Modifier.size(34.dp)
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "Unable to Play Stream",
                        style = MaterialTheme.typography.titleLarge,
                        color = TextPrimary
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = playbackError.orEmpty().ifBlank { "All available sources failed to connect. Try another source or check your connection." },
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                        textAlign = TextAlign.Center,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = {
                                playbackError = null
                                val nextCandidate = servers.firstOrNull { it.id !in failedServerIds && it.id != activeServer?.id }
                                    ?: servers.getOrNull((safeServerIndex + 1) % servers.size.coerceAtLeast(1))
                                        ?.takeIf { servers.size > 1 && it.id != activeServer?.id }
                                if (nextCandidate != null) {
                                    autoFailoverAttempts = 0
                                    isBuffering = true
                                    diagnosedVideoWidth = 0
                                    diagnosedVideoHeight = 0
                                    capturedNativeStream = null
                                    embedVideoDetected = false
                                    activeServerId = nextCandidate.id
                                    autoSwitchNotice = "Switched to ${nextCandidate.name}"
                                } else if (isEmbedMode) {
                                    failedServerIds = emptySet()
                                    autoFailoverAttempts = 0
                                    capturedNativeStream = null
                                    embedVideoDetected = false
                                    isBuffering = true
                                    embedReloadNonce++
                                } else {
                                    failedServerIds = emptySet()
                                    autoFailoverAttempts = 0
                                    hasRefreshedSignedLinks = false
                                    isBuffering = true
                                    if (resolveServersAsync != null &&
                                        request.media.previewStreamUrl?.startsWith("file://") != true
                                    ) {
                                        asyncResolutionCompleted = false
                                        autoSwitchNotice = "Refreshing stream link..."
                                        linkRefreshNonce++
                                    } else {
                                        retryPlaybackNonce++
                                    }
                                }
                            },
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = LumGold,
                                contentColor = Color.White
                            )
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (servers.size > 1) "Next Server" else "Retry",
                                fontWeight = FontWeight.Bold
                            )
                        }
                        OutlinedButton(
                            onClick = { activeSheet = PlayerSheetType.SERVERS },
                            shape = CircleShape,
                            border = BorderStroke(1.dp, SubtleBorder)
                        ) {
                            Icon(Icons.Rounded.Dns, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Switch Source")
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    OutlinedButton(
                        onClick = {
                            isClosingPlayer = true
                            onClose()
                        },
                        shape = CircleShape,
                        border = BorderStroke(1.dp, SubtleBorder)
                    ) {
                        Text("Close Player", color = TextSecondary)
                    }
                }
            }
        }

        // In-App Floating PiP Mini-Player Compact Corner Controls
        if (isInAppMiniMode && !isInPipMode) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable { onExpandFromMiniMode() }
                    .padding(6.dp)
            ) {
                Row(
                    modifier = Modifier.align(Alignment.TopEnd),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Surface(
                        onClick = onExpandFromMiniMode,
                        shape = CircleShape,
                        color = ObsidianBlack.copy(alpha = 0.78f),
                        modifier = Modifier
                            .size(28.dp)
                            .testTag("mini_pip_expand_button")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Fullscreen,
                                contentDescription = "Expand player",
                                tint = Color.White,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                    Surface(
                        onClick = pauseAndExitPlayer,
                        shape = CircleShape,
                        color = ObsidianBlack.copy(alpha = 0.78f),
                        modifier = Modifier
                            .size(28.dp)
                            .testTag("mini_pip_close_button")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Close mini player",
                                tint = Color.White,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                    }
                }
                Surface(
                    onClick = {
                        val nextPlaying = !isPlaying
                        isPlaying = nextPlaying
                        if (isEmbedMode) {
                            embedCommandInvoker?.invoke(if (nextPlaying) "play" else "pause")
                        } else if (!isDisposed) {
                            if (nextPlaying) exoPlayer.play() else exoPlayer.pause()
                        }
                    },
                    shape = CircleShape,
                    color = ObsidianBlack.copy(alpha = 0.78f),
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .size(32.dp)
                        .testTag("mini_pip_play_pause_button")
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (isPlaying) "Pause mini player" else "Play mini player",
                            tint = LumGold,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }

        // Auto-Play Next Episode Overlay
        if (showNextEpisodeOverlay && nextEpisode != null && !isInPipMode && !isInAppMiniMode) {
            Surface(
                color = DeepSurface.copy(alpha = 0.95f),
                shape = RoundedCornerShape(18.dp),
                border = BorderStroke(1.dp, LumGold),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(20.dp)
                    .widthIn(max = 290.dp)
                    .fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "${stringResource(R.string.player_next_episode).uppercase(Locale.US)} · ${nextEpisodeCountdown}S",
                        style = MaterialTheme.typography.labelSmall,
                        color = LumYellow
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "${nextEpisode.codeLabel} · ${nextEpisode.title}",
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                showNextEpisodeOverlay = false
                                onSwitchEpisode(
                                    request.copy(
                                        seasonNumber = nextEpisode.seasonNumber,
                                        episodeNumber = nextEpisode.episodeNumber,
                                        episodeTitle = nextEpisode.title,
                                        resumePositionMs = 0L,
                                        initialAudioLang = selectedLangCode,
                                        initialResolution = selectedQualityCode
                                    )
                                )
                            },
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = LumGold,
                                contentColor = Color.White
                            ),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Play Now", fontWeight = FontWeight.Bold)
                        }
                        OutlinedButton(
                            onClick = { showNextEpisodeOverlay = false },
                            shape = CircleShape,
                            border = BorderStroke(1.dp, SubtleBorder)
                        ) {
                            Text("Cancel")
                        }
                    }
                }
            }
        }

        // Bottom Selection Sheets
        if (!isInPipMode && !isInAppMiniMode) {
            when (activeSheet) {
                PlayerSheetType.QUALITY -> {
                    if (isEmbedMode) {
                        val embedQualRows: List<Triple<String, String, Boolean>> = remember(
                            embedDetectedHeights,
                            embedActiveQualityHeight,
                            diagnosedVideoHeight,
                            selectedQualityCode,
                            effectiveResolutionCode
                        ) {
                            when {
                                embedDetectedHeights.distinct().size > 1 -> {
                                    val sorted = embedDetectedHeights.distinct().sorted()
                                    buildList {
                                        add(
                                            Triple(
                                                "auto",
                                                "Auto",
                                                embedActiveQualityHeight == 0
                                            )
                                        )
                                        sorted.forEach { h ->
                                            val tag = if (h >= 2160) "4K" else "${h}p"
                                            add(
                                                Triple(
                                                    "h_$h",
                                                    tag,
                                                    embedActiveQualityHeight == h
                                                )
                                            )
                                        }
                                    }
                                }
                                else -> {
                                    val curCode = (selectedQualityCode ?: effectiveResolutionCode).lowercase(Locale.US)
                                    listOf(
                                        Triple("auto", "Auto (480p → 720p → 1080p+)", curCode == "auto"),
                                        Triple("h_480", "480p", curCode.contains("480")),
                                        Triple("h_720", "720p HD", curCode.contains("720")),
                                        Triple("h_1080", "1080p Full HD", curCode.contains("1080"))
                                    )
                                }
                            }
                        }
                        PlayerSelectionSheet(
                            title = stringResource(R.string.player_quality),
                            subtitle = "Current: $activeQualityShort",
                            options = embedQualRows.map { it.second to it.third },
                            onDismiss = { activeSheet = null },
                            onSelectIndex = { idx ->
                                embedQualRows.getOrNull(idx)?.let { (key, label, _) ->
                                    when {
                                        key == "auto" -> {
                                            qualityPresetMode = "auto_saver"
                                            embedActiveQualityHeight = 0
                                            selectedQualityCode = "auto"
                                            onSelectStreamQuality("auto")
                                            embedCommandInvoker?.invoke("quality_auto")
                                            emitLiveTracksSync(null, null, null, null, 0, null)
                                            autoSwitchNotice = "Auto (480p → 720p → 1080p+) · ${activeAudioLabel.ifBlank { "Auto Audio" }}"
                                        }
                                        key.startsWith("h_") -> {
                                            val h = key.removePrefix("h_").toIntOrNull() ?: 0
                                            if (h > 0) {
                                                qualityPresetMode = "manual"
                                                embedActiveQualityHeight = h
                                                diagnosedVideoHeight = h
                                                val code = if (h >= 2160) "2160p" else "${h}p"
                                                selectedQualityCode = code
                                                onSelectStreamQuality(code)
                                                embedCommandInvoker?.invoke("quality_height:$h")
                                                emitLiveTracksSync(null, null, null, null, h, null)
                                                autoSwitchNotice = "${playbackProvider.resolveQualityShortTag(code)} · ${activeAudioLabel.ifBlank { "Auto Audio" }}"
                                            }
                                        }
                                        key.startsWith("fixed_") -> {
                                            autoSwitchNotice = label
                                        }
                                        else -> {
                                            selectedQualityCode = key
                                            onSelectStreamQuality(key)
                                            val h = key.filter { it.isDigit() }.toIntOrNull() ?: 0
                                            if (h > 0) {
                                                qualityPresetMode = "manual"
                                                embedActiveQualityHeight = h
                                                diagnosedVideoHeight = h
                                                embedCommandInvoker?.invoke("quality_height:$h")
                                                emitLiveTracksSync(null, null, null, null, h, null)
                                            } else {
                                                qualityPresetMode = "auto_saver"
                                                embedActiveQualityHeight = 0
                                                embedCommandInvoker?.invoke("quality_auto")
                                                emitLiveTracksSync(null, null, null, null, 0, null)
                                            }
                                            autoSwitchNotice = "$label · ${activeAudioLabel.ifBlank { "Auto Audio" }}"
                                        }
                                    }
                                }
                                activeSheet = null
                            }
                        )
                    } else {
                        val directQualityServers = remember(servers, activeServer?.audioPriorityLabel) {
                            val activeAudio = activeServer?.audioPriorityLabel.orEmpty()
                            val matchingAudioDirect = servers.filter {
                                it.providerType != StreamProviderType.WEB_EMBED &&
                                    !it.streamUrl.startsWith("file://") &&
                                    it.resolutionLabel.isNotBlank() &&
                                    !it.resolutionLabel.equals("auto", ignoreCase = true) &&
                                    (activeAudio.isBlank() || it.audioPriorityLabel.equals(activeAudio, ignoreCase = true))
                            }.distinctBy { it.resolutionLabel.lowercase(Locale.US) }
                            val pool = matchingAudioDirect.ifEmpty {
                                servers.filter {
                                    it.providerType != StreamProviderType.WEB_EMBED &&
                                        !it.streamUrl.startsWith("file://") &&
                                        it.resolutionLabel.isNotBlank() &&
                                        !it.resolutionLabel.equals("auto", ignoreCase = true)
                                }.distinctBy { it.resolutionLabel.lowercase(Locale.US) }
                            }
                            pool.sortedBy { NetworkQualityAdvisor.resolutionLadderRank(it.resolutionLabel) }
                        }
                        val exoHasMultiQuality = qualityOptions.count { it.id != "auto_saver" } > 1

                        if (!exoHasMultiQuality && directQualityServers.size > 1) {
                            val directRows = listOf(
                                "Auto (480p → 720p → 1080p+)" to isAutoQualityMode
                            ) + directQualityServers.map { srv ->
                                val resTag = if (srv.resolutionLabel == "2160p") "4K" else srv.resolutionLabel
                                val sizeNote = srv.statusNote?.takeIf { it.isNotBlank() && it != "Direct Stream" }
                                    ?.let { " · $it" }.orEmpty()
                                val isSel = !isAutoQualityMode && (
                                    srv.id == activeServer?.id ||
                                        srv.resolutionLabel.equals(selectedQualityCode, ignoreCase = true)
                                    )
                                "$resTag$sizeNote" to isSel
                            }
                            PlayerSelectionSheet(
                                title = "Available Quality",
                                subtitle = "Active: $activeQualityShort · Auto 480p → 720p → 1080p+",
                                options = directRows,
                                onDismiss = { activeSheet = null },
                                onSelectIndex = { idx ->
                                    if (idx == 0) {
                                        qualityPresetMode = "auto_saver"
                                        selectedQualityCode = "auto"
                                        onSelectStreamQuality("auto")
                                        val autoBest = directQualityServers.firstOrNull()
                                        if (autoBest != null && autoBest.id != activeServer?.id) {
                                            if (!isDisposed) {
                                                pendingSeekPositionMs = runCatching { exoPlayer.currentPosition }
                                                    .getOrDefault(currentPositionMs)
                                                    .coerceAtLeast(0L)
                                            }
                                            userManuallySelectedServer = false
                                            activeServerId = autoBest.id
                                            isBuffering = true
                                        }
                                        autoSwitchNotice = "Auto (480p → 720p → 1080p+) · $activeAudioLabel"
                                    } else {
                                        val pickedSrv = directQualityServers.getOrNull(idx - 1)
                                        if (pickedSrv != null) {
                                            qualityPresetMode = "manual"
                                            selectedQualityCode = pickedSrv.resolutionLabel
                                            onSelectStreamQuality(pickedSrv.resolutionLabel)
                                            if (pickedSrv.id != activeServer?.id) {
                                                if (!isDisposed) {
                                                    pendingSeekPositionMs = runCatching { exoPlayer.currentPosition }
                                                        .getOrDefault(currentPositionMs)
                                                        .coerceAtLeast(0L)
                                                }
                                                userManuallySelectedServer = true
                                                activeServerId = pickedSrv.id
                                                isBuffering = true
                                            }
                                            val resTag = if (pickedSrv.resolutionLabel == "2160p") "4K" else pickedSrv.resolutionLabel
                                            autoSwitchNotice = "$resTag · $activeAudioLabel"
                                        }
                                    }
                                    activeSheet = null
                                }
                            )
                        } else {
                            val nativeQualityRows: List<Pair<String, Boolean>> = remember(
                                qualityOptions,
                                diagnosedVideoHeight
                            ) {
                                when {
                                    qualityOptions.isNotEmpty() -> qualityOptions.map { it.label to it.isSelected }
                                    diagnosedVideoHeight > 0 -> {
                                        val tag = if (diagnosedVideoHeight >= 2160) "4K" else "${diagnosedVideoHeight}p"
                                        listOf(tag to true)
                                    }
                                    else -> listOf("Auto (480p → 720p → 1080p+)" to true)
                                }
                            }
                            PlayerSelectionSheet(
                                title = stringResource(R.string.player_quality),
                                subtitle = "Current: $activeQualityShort",
                                options = nativeQualityRows,
                                onDismiss = { activeSheet = null },
                                onSelectIndex = { idx ->
                                    val chosen = qualityOptions.getOrNull(idx)
                                    if (chosen != null) {
                                        when (chosen.id) {
                                            "auto_saver" -> {
                                                qualityPresetMode = "auto_saver"
                                                selectedQualityCode = "auto"
                                                onSelectStreamQuality("auto")
                                                exoPlayer.trackSelectionParameters = buildDataSaverHindiParameters(
                                                    base = exoPlayer.trackSelectionParameters.buildUpon()
                                                        .clearOverridesOfType(C.TRACK_TYPE_VIDEO)
                                                        .build(),
                                                    preferredLang = selectedLangCode,
                                                    targetResolutionCode = "auto",
                                                    dataSaverMode = dataSaverEnabled,
                                                    subtitlesOff = selectedSubCode == "off",
                                                    isAutoQuality = true,
                                                    preferredMaxQuality = preferredMaxQuality
                                                )
                                                autoSwitchNotice = "Auto (480p → 720p → 1080p+) · $activeAudioLabel"
                                            }
                                            else -> {
                                                if (chosen.group != null) {
                                                    qualityPresetMode = "manual"
                                                    val h = chosen.id.removePrefix("v_").toIntOrNull()
                                                    if (h != null && h > 0) {
                                                        val code = if (h >= 2160) "2160p" else "${h}p"
                                                        selectedQualityCode = code
                                                        onSelectStreamQuality(code)
                                                    }
                                                    val builder = exoPlayer.trackSelectionParameters.buildUpon()
                                                        .clearVideoSizeConstraints()
                                                        .setMaxVideoBitrate(Int.MAX_VALUE)
                                                        .setOverrideForType(TrackSelectionOverride(chosen.group, chosen.trackIndex))
                                                    exoPlayer.trackSelectionParameters = builder.build()
                                                    autoSwitchNotice = "${chosen.label} · $activeAudioLabel"
                                                }
                                            }
                                        }
                                        qualityOptions = qualityOptions.mapIndexed { i, opt -> opt.copy(isSelected = i == idx) }
                                    }
                                    activeSheet = null
                                }
                            )
                        }
                    }
                }

                PlayerSheetType.AUDIO -> {
                    if (isEmbedMode) {
                        val canTryNextServerForHindi = selectedLangCode == NxshaAudioPolicy.CODE_HINDI &&
                            servers.size > 1 &&
                            audioTrackStatus != AudioTrackStatus.HINDI_SELECTED
                        val embedItems = remember(embedDetectedAudioTracks, embedActiveAudioIndex, selectedLangCode) {
                            if (embedDetectedAudioTracks.isNotEmpty()) {
                                val activeIdx = embedActiveAudioIndex.takeIf { it >= 0 }
                                    ?: embedDetectedAudioTracks.first().first
                                embedDetectedAudioTracks.map { (trackIdx, rawLabel) ->
                                    val code = playbackProvider.mapLanguageNameToCode(rawLabel)
                                    val friendly = playbackProvider.resolveAudioTrackLabel(code)
                                    val displayName = if (rawLabel.equals(code, ignoreCase = true) && friendly.isNotBlank()) {
                                        friendly
                                    } else {
                                        rawLabel
                                    }
                                    ExoAudioTrackItem(
                                        id = "embed_$trackIdx",
                                        languageCode = code,
                                        languageLabel = displayName,
                                        secondaryDetail = "",
                                        badgeTag = "",
                                        isSelected = trackIdx == activeIdx,
                                        trackIndex = trackIdx
                                    )
                                }
                            } else {
                                val cur = NxshaAudioPolicy.normalizeCode(selectedLangCode)
                                listOf(
                                    ExoAudioTrackItem(
                                        id = "embed_lang_hi",
                                        languageCode = NxshaAudioPolicy.CODE_HINDI,
                                        languageLabel = "Prefer Hindi (when available)",
                                        secondaryDetail = "Selects Hindi only if the stream contains a Hindi track",
                                        badgeTag = "PREF",
                                        isSelected = cur == NxshaAudioPolicy.CODE_HINDI,
                                        trackIndex = 0
                                    ),
                                    ExoAudioTrackItem(
                                        id = "embed_lang_en",
                                        languageCode = NxshaAudioPolicy.CODE_ENG,
                                        languageLabel = "English",
                                        secondaryDetail = "English audio stream",
                                        badgeTag = "ENG",
                                        isSelected = cur == NxshaAudioPolicy.CODE_ENG,
                                        trackIndex = 1
                                    ),
                                    ExoAudioTrackItem(
                                        id = "embed_lang_default",
                                        languageCode = NxshaAudioPolicy.CODE_DEFAULT,
                                        languageLabel = "Original Audio",
                                        secondaryDetail = "Source default audio track",
                                        badgeTag = "ORIG",
                                        isSelected = cur == NxshaAudioPolicy.CODE_DEFAULT,
                                        trackIndex = 2
                                    )
                                )
                            }
                        }
                        ExoAudioTrackBottomSheet(
                            title = stringResource(R.string.player_audio),
                            subtitle = audioTrackStatus.displayLabel,
                            tracks = embedItems,
                            showSearchHindiNextServer = canTryNextServerForHindi,
                            onSelectTrack = { chosen ->
                                manualAudioSelected = true
                                embedActiveAudioIndex = chosen.trackIndex
                                diagnosedAudioTrack = chosen.languageLabel
                                val prevLang = selectedLangCode
                                selectedLangCode = chosen.languageCode
                                onSelectAudioLanguage(chosen.languageCode)
                                if (chosen.id.startsWith("embed_lang_")) {
                                    embedCommandInvoker?.invoke("audio:${chosen.languageCode}")
                                    if (!prevLang.equals(chosen.languageCode, ignoreCase = true)) {
                                        embedReloadNonce++
                                    }
                                } else {
                                    embedCommandInvoker?.invoke("audio_index:${chosen.trackIndex}")
                                }
                                val pairs = embedItems.map { it.languageCode to it.languageLabel }
                                emitLiveTracksSync(pairs, chosen.languageLabel, chosen.languageCode, null, null, null)
                                autoSwitchNotice = "Audio: ${chosen.languageLabel}"
                                activeSheet = null
                            },
                            onSearchHindiNextServer = {
                                tryNextAutoServer("Trying next server for Hindi audio...")
                                activeSheet = null
                            },
                            onDismiss = { activeSheet = null }
                        )
                    } else {
                        val fallbackAudioLabel = remember(request.media, selectedLangCode, activeServer?.id) {
                            activeServer
                                ?.takeIf { it.providerType != StreamProviderType.WEB_EMBED }
                                ?.let { srv ->
                                    srv.supportedLanguages.firstOrNull {
                                        it.isNotBlank() && !it.equals("Default Audio", ignoreCase = true)
                                    } ?: srv.audioPriorityLabel.takeIf {
                                        (srv.supportedLanguages.isNotEmpty() || srv.streamUrl.startsWith("file://")) &&
                                            it.isNotBlank() &&
                                            !it.equals("Default Audio", ignoreCase = true)
                                    }
                                }
                                ?: playbackProvider.resolveTruthfulAudioLabelForMedia(request.media, selectedLangCode)
                        }
                        val baseExoTracks = remember(exoAudioTracks, exoPlayer.currentTracks, fallbackAudioLabel, selectedLangCode) {
                            exoAudioTracks.ifEmpty {
                                enumerateAudioTracksWithTrackSelector(
                                    trackSelector = trackSelector,
                                    currentTracks = exoPlayer.currentTracks,
                                    playbackProvider = playbackProvider,
                                    fallbackLabel = fallbackAudioLabel,
                                    preferredLangCode = selectedLangCode
                                )
                            }
                        }
                        val directAudioServersByLang = remember(servers) {
                            servers.filter {
                                it.providerType != StreamProviderType.WEB_EMBED &&
                                    !it.streamUrl.startsWith("file://") &&
                                    it.supportedLanguages.isNotEmpty()
                            }.groupBy { srv ->
                                val langName = srv.supportedLanguages.firstOrNull {
                                    it.isNotBlank() &&
                                        !it.equals("Default Audio", ignoreCase = true) &&
                                        !it.equals("Original Audio", ignoreCase = true)
                                }.orEmpty()
                                val mapped = playbackProvider.mapLanguageNameToCode(langName)
                                if (mapped == NxshaAudioPolicy.CODE_DEFAULT) {
                                    langName.trim().lowercase(Locale.US)
                                } else {
                                    mapped
                                }
                            }.filterKeys { it.isNotBlank() }
                        }
                        val sheetTracks = remember(baseExoTracks, directAudioServersByLang, selectedLangCode, activeServer?.id) {
                            val existingCodes = baseExoTracks.filterNot { it.isAutoOption }
                                .map { it.languageCode.lowercase(Locale.US) }
                                .toSet()
                            val extraDubTracks = directAudioServersByLang.entries
                                .filter { (code, _) -> code.lowercase(Locale.US) !in existingCodes }
                                .map { (code, srvList) ->
                                    val sample = srvList.first()
                                    val label = sample.audioPriorityLabel.ifBlank {
                                        playbackProvider.resolveAudioTrackLabel(code)
                                    }
                                    ExoAudioTrackItem(
                                        id = "dub_srv_$code",
                                        languageCode = code,
                                        languageLabel = label,
                                        secondaryDetail = "",
                                        badgeTag = "",
                                        isSelected = code.equals(selectedLangCode, ignoreCase = true)
                                    )
                                }
                            baseExoTracks + extraDubTracks
                        }
                        val concreteTracks = sheetTracks.filterNot { it.isAutoOption }
                        val hasHindiTrack = concreteTracks.any {
                            it.languageCode.equals("hi", ignoreCase = true) ||
                                it.languageLabel.contains("hindi", ignoreCase = true)
                        }
                        val canSearchNextForHindi = !hasHindiTrack &&
                            selectedLangCode == NxshaAudioPolicy.CODE_HINDI &&
                            servers.size > 1 &&
                            !(activeServer?.streamUrl?.startsWith("file://") == true)
                        val nativeAudioStatus = NxshaAudioPolicy.resolveTrackStatus(
                            detectedAudioTracks = concreteTracks.mapIndexed { idx, item -> idx to item.languageLabel },
                            activeAudioIndex = concreteTracks.indexOfFirst { it.isSelected },
                            preferredLangCode = selectedLangCode,
                            autoSelectionEnabled = autoAudioSelectionEnabled,
                            hasConfirmedHindiMetadata = request.media.isHindiDubbed
                        )

                        ExoAudioTrackBottomSheet(
                            title = stringResource(R.string.player_audio),
                            subtitle = nativeAudioStatus.displayLabel,
                            tracks = sheetTracks,
                            showSearchHindiNextServer = canSearchNextForHindi,
                            onSelectTrack = { chosen ->
                                val isExternalDubServer = chosen.id.startsWith("dub_srv_")
                                val matchingDirectLangServers = directAudioServersByLang[chosen.languageCode].orEmpty()
                                val currentIsDifferentLangDirect = activeServer?.providerType != StreamProviderType.WEB_EMBED &&
                                    matchingDirectLangServers.isNotEmpty() &&
                                    (isExternalDubServer || !activeServer?.audioPriorityLabel.equals(chosen.languageLabel, ignoreCase = true))

                                if (currentIsDifferentLangDirect) {
                                    val targetSrv = matchingDirectLangServers.firstOrNull {
                                        it.resolutionLabel.equals(selectedQualityCode, ignoreCase = true)
                                    } ?: matchingDirectLangServers.first()
                                    if (targetSrv.id != activeServer?.id) {
                                        if (!isDisposed) {
                                            pendingSeekPositionMs = runCatching { exoPlayer.currentPosition }
                                                .getOrDefault(currentPositionMs)
                                                .coerceAtLeast(0L)
                                        }
                                        userManuallySelectedServer = true
                                        activeServerId = targetSrv.id
                                        isBuffering = true
                                    }
                                } else {
                                    selectAudioTrackWithTrackSelector(trackSelector, chosen)
                                }
                                manualAudioSelected = !chosen.isAutoOption
                                selectedLangCode = chosen.languageCode
                                onSelectAudioLanguage(chosen.languageCode)
                                diagnosedAudioTrack = if (chosen.isAutoOption) {
                                    concreteTracks.firstOrNull {
                                        it.languageCode.equals(selectedLangCode, ignoreCase = true)
                                    }?.languageLabel ?: chosen.languageLabel
                                } else {
                                    chosen.languageLabel
                                }
                                exoAudioTracks = enumerateAudioTracksWithTrackSelector(
                                    trackSelector = trackSelector,
                                    currentTracks = exoPlayer.currentTracks,
                                    playbackProvider = playbackProvider,
                                    fallbackLabel = fallbackAudioLabel,
                                    preferredLangCode = chosen.languageCode
                                )
                                val pairs = concreteTracks.map { it.languageCode to it.languageLabel }
                                    .distinctBy { "${it.first.lowercase()}|${it.second.lowercase()}" }
                                emitLiveTracksSync(
                                    pairs.takeIf { it.isNotEmpty() },
                                    diagnosedAudioTrack,
                                    chosen.languageCode,
                                    null,
                                    null,
                                    null
                                )
                                autoSwitchNotice = "Audio: ${chosen.languageLabel} · $activeQualityShort"
                                activeSheet = null
                            },
                            onSearchHindiNextServer = {
                                ExtractedStreamCache.invalidate(streamCacheKey)
                                capturedNativeStream = null
                                embedVideoDetected = false
                                tryNextAutoServer("Searching next stream for Hindi audio...")
                                activeSheet = null
                            },
                            onDismiss = { activeSheet = null }
                        )
                    }
                }

                PlayerSheetType.SUBTITLES -> {
                    val subNote = "Independent of audio language"
                    if (isEmbedMode) {
                        val embedSubEntries = buildList {
                            PlaybackProvider.SUPPORTED_SUBTITLES.forEach { (code, name) ->
                                add(
                                    Triple(
                                        code,
                                        name,
                                        null as SubtitleCandidate?
                                    )
                                )
                            }
                            cachedSubtitles.forEach { cand ->
                                if (PlaybackProvider.SUPPORTED_SUBTITLES.none { it.first.equals(cand.languageCode, ignoreCase = true) }) {
                                    add(
                                        Triple(
                                            cand.languageCode,
                                            cand.languageLabel,
                                            cand
                                        )
                                    )
                                }
                            }
                        }
                        PlayerSelectionSheet(
                            title = stringResource(R.string.player_subtitles),
                            subtitle = subNote,
                            options = embedSubEntries.map { (code, label, _) ->
                                label to (code.equals(selectedSubCode, ignoreCase = true))
                            },
                            onDismiss = { activeSheet = null },
                            onSelectIndex = { idx ->
                                embedSubEntries.getOrNull(idx)?.let { (code, _, cand) ->
                                    selectedSubCode = code
                                    onSelectSubtitleLanguage(code)
                                    playbackManager?.updateSelectedSubtitle(cand)
                                    onSelectSubtitleCandidate(cand)
                                    embedReloadNonce++
                                }
                                activeSheet = null
                            }
                        )
                    } else {
                        PlayerSelectionSheet(
                            title = stringResource(R.string.player_subtitles),
                            subtitle = subNote,
                            options = subtitleOptions.map { it.label to it.isSelected },
                            onDismiss = { activeSheet = null },
                            onSelectIndex = { idx ->
                                val chosen = subtitleOptions.getOrNull(idx)
                                if (chosen != null) {
                                    val builder = exoPlayer.trackSelectionParameters.buildUpon()
                                    if (chosen.id == "off" || chosen.group == null) {
                                        selectedSubCode = "off"
                                        onSelectSubtitleLanguage("off")
                                        playbackManager?.updateSelectedSubtitle(null)
                                        onSelectSubtitleCandidate(null)
                                        builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                                        builder.setIgnoredTextSelectionFlags(
                                            C.SELECTION_FLAG_DEFAULT or C.SELECTION_FLAG_FORCED or C.SELECTION_FLAG_AUTOSELECT
                                        )
                                        builder.clearOverridesOfType(C.TRACK_TYPE_TEXT)
                                    } else {
                                        val matchingCand = cachedSubtitles.firstOrNull {
                                            chosen.label.contains(it.languageLabel, ignoreCase = true)
                                        }
                                        val resolvedSubCode = matchingCand?.languageCode
                                            ?: playbackProvider.mapLanguageNameToCode(chosen.label).takeIf { it != "default" }
                                            ?: "en"
                                        selectedSubCode = resolvedSubCode
                                        onSelectSubtitleLanguage(resolvedSubCode)
                                        playbackManager?.updateSelectedSubtitle(matchingCand)
                                        onSelectSubtitleCandidate(matchingCand)
                                        builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                                        builder.setIgnoredTextSelectionFlags(0)
                                        builder.setOverrideForType(TrackSelectionOverride(chosen.group, chosen.trackIndex))
                                    }
                                    exoPlayer.trackSelectionParameters = builder.build()
                                    subtitleOptions = subtitleOptions.mapIndexed { i, opt -> opt.copy(isSelected = i == idx) }
                                }
                                activeSheet = null
                            }
                        )
                    }
                }

                PlayerSheetType.SERVERS -> {
                    val usableSources = remember(servers, failedServerIds, vegaRuntimeHealth) {
                        val tracker = VegaProviderHealthTracker.shared
                        servers.filterNot { srv ->
                            srv.id in failedServerIds ||
                                tracker.isUrlOrProviderUnavailable(srv.streamUrl, srv.repoId)
                        }
                    }
                    val unavailableServerEntries = remember(baseResolvedServers, failedServerIds, unavailableProviders, vegaRuntimeHealth) {
                        val list = mutableListOf<UnavailableSourceEntry>()
                        baseResolvedServers.filter { it.id in failedServerIds }.forEach { srv ->
                            list.add(
                                UnavailableSourceEntry(
                                    id = srv.id,
                                    providerId = VegaProviderIds.extractVegaValue(srv.repoId),
                                    providerName = srv.name,
                                    reason = "Playback failed on this source",
                                    url = srv.streamUrl
                                )
                            )
                        }
                        unavailableProviders.forEach { list.add(it) }
                        list.distinctBy { "${it.providerId}|${it.id}" }
                    }
                    PlayerServerPrioritySheet(
                        servers = usableSources,
                        unavailableEntries = unavailableServerEntries,
                        serverProbes = serverProbes,
                        isProbing = isProbingServers,
                        activeServerId = activeServer?.id,
                        activeLangLabel = activeAudioLabel,
                        activeQualityLabel = activeQualityShort,
                        onReprobeAll = { probeTriggerNonce++ },
                        onRetryUnavailable = { entry ->
                            failedServerIds = failedServerIds - entry.id
                            onRetryUnavailableProvider(entry.providerId)
                            probeTriggerNonce++
                        },
                        onSelectAutoFastest = {
                            activeServerPriority = PlaybackProvider.PRIORITY_AUTO_HINDI_FIRST
                            onSelectServerPriority(PlaybackProvider.PRIORITY_AUTO_HINDI_FIRST)
                            failedServerIds = emptySet()
                            capturedNativeStream = null
                            embedVideoDetected = false
                            val nextBest = usableSources.firstOrNull() ?: servers.firstOrNull()
                            if (nextBest != null && nextBest.id != activeServer?.id) {
                                if (!isEmbedMode && !isDisposed) {
                                    val livePos = runCatching { exoPlayer.currentPosition }.getOrDefault(currentPositionMs)
                                    if (livePos > 1500L) pendingSeekPositionMs = livePos
                                } else if (currentPositionMs > 1500L) {
                                    pendingSeekPositionMs = currentPositionMs
                                }
                                activeServerId = nextBest.id
                            }
                            autoFailoverAttempts = 0
                            playbackError = null
                            isBuffering = true
                            probeTriggerNonce++
                            autoSwitchNotice = "Auto-selected best source"
                            activeSheet = null
                        },
                        onDismiss = { activeSheet = null },
                        onSelectServer = { picked ->
                            if (picked.id != activeServer?.id) {
                                if (!isEmbedMode && !isDisposed) {
                                    val livePos = runCatching { exoPlayer.currentPosition }.getOrDefault(currentPositionMs)
                                    if (livePos > 1500L) pendingSeekPositionMs = livePos
                                } else if (currentPositionMs > 1500L) {
                                    pendingSeekPositionMs = currentPositionMs
                                }
                                // Adjust quality if new provider does not support previous manual quality
                                val prevQual = selectedQualityCode
                                if (!prevQual.isNullOrBlank() &&
                                    !prevQual.equals("auto", ignoreCase = true) &&
                                    picked.availableQualities.isNotEmpty() &&
                                    picked.availableQualities.none { it.equals(prevQual, ignoreCase = true) }
                                ) {
                                    selectedQualityCode = "auto"
                                    qualityPresetMode = "auto_saver"
                                }
                                failedServerIds = emptySet()
                                autoFailoverAttempts = 0
                                capturedNativeStream = null
                                embedVideoDetected = false
                                playbackError = null
                                isBuffering = true
                                diagnosedVideoWidth = 0
                                diagnosedVideoHeight = 0
                                diagnosedAudioTrack = ""
                                diagnosedAudioTrackCount = 0
                                embedDetectedAudioTracks = emptyList()
                                embedDetectedHeights = emptyList()
                                userManuallySelectedServer = true
                                activeServerId = picked.id
                                autoSwitchNotice = "Switched to ${picked.name}"
                            }
                            activeSheet = null
                        }
                    )
                }

                PlayerSheetType.DIAGNOSTICS -> {
                    StreamDiagnosticsSheet(
                        activeProbe = activeServerProbe,
                        servers = servers,
                        serverProbes = serverProbes,
                        isProbing = isProbingServers,
                        isStreamMuted = isStreamMuted,
                        diagnosedAudioLabel = activeAudioLabel.ifBlank { "Single Track" },
                        diagnosedResolutionLabel = activeQualityShort,
                        showAudioChange = hasMultipleAudioTracks,
                        showQualityChange = hasMultipleQualities,
                        onUnmute = {
                            isStreamMuted = false
                            embedCommandInvoker?.invoke("unmute")
                            autoSwitchNotice = "Sound On"
                        },
                        onChangeAudio = { activeSheet = PlayerSheetType.AUDIO },
                        onChangeQuality = { activeSheet = PlayerSheetType.QUALITY },
                        onReprobeAll = { probeTriggerNonce++ },
                        onSwitchToFastest = {
                            val fastest = servers.minByOrNull { srv ->
                                val probe = serverProbes[srv.id]
                                when (probe?.status) {
                                    ServerHealthStatus.ONLINE -> probe.latencyMs.coerceAtLeast(1L)
                                    ServerHealthStatus.SLOW -> 10_000L + probe.latencyMs.coerceAtLeast(1L)
                                    else -> Long.MAX_VALUE
                                }
                            }
                            if (fastest != null) {
                                failedServerIds = emptySet()
                                capturedNativeStream = null
                                embedVideoDetected = false
                                activeServerId = fastest.id
                                playbackError = null
                                isBuffering = true
                                autoSwitchNotice = "Connected to fastest stream"
                            }
                            activeSheet = null
                        },
                        onDismiss = { activeSheet = null }
                    )
                }

                PlayerSheetType.SPEED -> {
                    val speeds = listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
                    PlayerSelectionSheet(
                        title = stringResource(R.string.player_speed),
                        options = speeds.map { spd ->
                            (if (spd == 1.0f) "1.0x (Normal)" else "${spd}x") to (spd == playbackSpeed)
                        },
                        onDismiss = { activeSheet = null },
                        onSelectIndex = { idx ->
                            speeds.getOrNull(idx)?.let { spd ->
                                playbackSpeed = spd
                                onSelectPlaybackSpeed(spd)
                                if (isEmbedMode) {
                                    embedCommandInvoker?.invoke("speed:$spd")
                                    autoSwitchNotice = "Speed ${spd}x"
                                } else {
                                    exoPlayer.playbackParameters = PlaybackParameters(spd)
                                }
                            }
                            activeSheet = null
                        }
                    )
                }

                PlayerSheetType.EPISODES -> {
                    PlayerSelectionSheet(
                        title = "Episodes",
                        options = request.episodesInSeason.map { ep ->
                            "${ep.codeLabel} · ${ep.title}" to
                                (ep.seasonNumber == request.seasonNumber && ep.episodeNumber == request.episodeNumber)
                        },
                        onDismiss = { activeSheet = null },
                        onSelectIndex = { idx ->
                            request.episodesInSeason.getOrNull(idx)?.let { ep ->
                                activeSheet = null
                                onSwitchEpisode(
                                    request.copy(
                                        seasonNumber = ep.seasonNumber,
                                        episodeNumber = ep.episodeNumber,
                                        episodeTitle = ep.title,
                                        resumePositionMs = 0L,
                                        initialAudioLang = selectedLangCode,
                                        initialResolution = selectedQualityCode
                                    )
                                )
                            }
                        }
                    )
                }

                PlayerSheetType.DOWNLOAD -> {
                    PlayerDownloadOptionsSheet(
                        media = request.media,
                        seasonNumber = request.seasonNumber,
                        episodeNumber = request.episodeNumber,
                        episodeTitle = request.episodeTitle,
                        preferredAudioLang = selectedLangCode,
                        preferredQualityCode = selectedQualityCode ?: effectiveResolutionCode,
                        vegaActive = vegaActive,
                        smartVegaRecommendations = smartVegaRecommendations,
                        resolveVerifiedCandidates = resolveVerifiedDownloadCandidates,
                        onActivateVegaProviderForDownload = onActivateVegaProviderForDownload,
                        onSwitchToVegaForDownloads = {
                            onSwitchToVegaForDownloads()
                            activeSheet = null
                        },
                        onStartDownload = { opt ->
                            onStartDownload(
                                request.media,
                                opt,
                                request.seasonNumber,
                                request.episodeNumber,
                                request.episodeTitle
                            )
                            autoSwitchNotice = "Downloading ${opt.resolutionLabel}..."
                            activeSheet = null
                        },
                        onDismiss = { activeSheet = null }
                    )
                }

                PlayerSheetType.SETTINGS -> {
                    PlayerSettingsSheet(
                        autoPlayNextEpisode = autoPlayNextEpisode,
                        autoPipEnabled = pipEnabledByDefault,
                        isPipSupported = isPipSupported,
                        onToggleAutoPlayNextEpisode = onToggleAutoPlayNextEpisode,
                        onToggleAutoPip = onTogglePipEnabledByDefault,
                        onEnterInAppMiniMode = {
                            activeSheet = null
                            onToggleInAppMiniMode()
                        },
                        onOpenServers = { activeSheet = PlayerSheetType.SERVERS },
                        onOpenAudio = { activeSheet = PlayerSheetType.AUDIO },
                        onOpenDiagnostics = { activeSheet = PlayerSheetType.DIAGNOSTICS },
                        onDismiss = { activeSheet = null }
                    )
                }

                null -> Unit
            }
        }
    }
}

@OptIn(UnstableApi::class)
internal fun buildDataSaverHindiParameters(
    base: androidx.media3.common.TrackSelectionParameters,
    preferredLang: String,
    targetResolutionCode: String = PlaybackProvider.DEFAULT_QUALITY_PREF,
    dataSaverMode: Boolean,
    subtitlesOff: Boolean = true,
    isAutoQuality: Boolean = false,
    preferredMaxQuality: String = "2160p"
): androidx.media3.common.TrackSelectionParameters {
    val normalizedPref = NxshaAudioPolicy.normalizeCode(preferredLang)
    val priorityLangs = if (
        preferredLang.equals("default", ignoreCase = true) ||
        preferredLang.equals("orig", ignoreCase = true)
    ) {
        emptyArray()
    } else {
        buildList {
            if (normalizedPref == NxshaAudioPolicy.CODE_ENG) {
                add("en")
                add("eng")
                add("en-US")
                add("en-GB")
                add("en-IN")
                add("hi")
                add("hin")
                add("hi-IN")
                add("hnd")
            } else {
                if (preferredLang.isNotBlank() && preferredLang != "auto") add(preferredLang)
                add("hi")
                add("hin")
                add("hi-IN")
                add("hnd")
                add("en")
                add("eng")
                add("en-US")
                add("en-GB")
                add("en-IN")
            }
        }.distinct().toTypedArray()
    }

    val builder = base.buildUpon()
        .apply {
            if (priorityLangs.isNotEmpty()) {
                setPreferredAudioLanguages(*priorityLangs)
            } else {
                setPreferredAudioLanguage(null)
            }
        }
        .clearVideoSizeConstraints()
        .setMaxVideoBitrate(Int.MAX_VALUE)
        .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, subtitlesOff)
        .setIgnoredTextSelectionFlags(
            if (subtitlesOff) {
                C.SELECTION_FLAG_DEFAULT or C.SELECTION_FLAG_FORCED or C.SELECTION_FLAG_AUTOSELECT
            } else {
                0
            }
        )

    val cleanRes = targetResolutionCode.lowercase(Locale.US)
    val autoMode = isAutoQuality || cleanRes.isBlank() || cleanRes == "auto"
    when {
        autoMode && !dataSaverMode -> {
            // Adaptive Auto ladder: focus 480p+ first and scale smoothly 480p -> 720p -> 1080p -> higher
            // setExceedVideoConstraintsIfNecessary(true) ensures 360p-only streams still play without error.
            val maxCap = preferredMaxQuality.lowercase(Locale.US)
            val (maxW, maxH) = when {
                maxCap.contains("480") -> 854 to 480
                maxCap.contains("720") -> 1280 to 720
                maxCap.contains("1080") -> 1920 to 1080
                else -> 3840 to 2160
            }
            builder
                .setMinVideoSize(640, 460)
                .setMaxVideoSize(maxW, maxH)
                .setMaxVideoBitrate(Int.MAX_VALUE)
        }
        autoMode && dataSaverMode -> {
            builder
                .setMinVideoSize(640, 460)
                .setMaxVideoSize(1280, 720)
                .setMaxVideoBitrate(2_500_000)
        }
        cleanRes.contains("360") -> {
            builder
                .setMaxVideoSize(640, 360)
                .setMaxVideoBitrate(850_000)
        }
        cleanRes.contains("480") -> {
            builder
                .setMinVideoSize(640, 460)
                .setMaxVideoSize(854, 480)
                .setMaxVideoBitrate(1_800_000)
        }
        cleanRes.contains("720") -> {
            builder
                .setMinVideoSize(640, 460)
                .setMaxVideoSize(1280, 720)
                .setMaxVideoBitrate(3_800_000)
        }
        cleanRes.contains("1080") -> {
            builder
                .setMinVideoSize(640, 460)
                .setMaxVideoSize(1920, 1080)
                .setMaxVideoBitrate(8_500_000)
        }
        cleanRes.contains("1440") || cleanRes.contains("2k") -> {
            builder
                .setMinVideoSize(640, 460)
                .setMaxVideoSize(2560, 1440)
                .setMaxVideoBitrate(14_000_000)
        }
        cleanRes.contains("2160") || cleanRes.contains("4k") -> {
            builder
                .setMinVideoSize(640, 460)
                .setMaxVideoSize(3840, 2160)
                .setMaxVideoBitrate(Int.MAX_VALUE)
        }
        else -> {
            builder
                .setMinVideoSize(640, 460)
                .setMaxVideoSize(3840, 2160)
                .setMaxVideoBitrate(Int.MAX_VALUE)
        }
    }
    return builder.build()
}

@OptIn(UnstableApi::class)
internal fun applyPreferredAudioCascade(
    tracks: Tracks,
    trackSelector: DefaultTrackSelector,
    preferredLang: String,
    originalLang: String = ""
): String? {
    val rawPref = preferredLang.trim().lowercase(Locale.US)
    val normalizedPref = NxshaAudioPolicy.normalizeCode(preferredLang)
        .takeIf { it != NxshaAudioPolicy.CODE_DEFAULT }
        ?: NxshaAudioPolicy.CODE_HINDI
    val rawOrig = originalLang.trim().lowercase(Locale.US)
    val normalizedOrig = if (rawOrig.isNotBlank()) NxshaAudioPolicy.normalizeCode(rawOrig) else ""
    val audioGroups = tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
    if (audioGroups.isEmpty()) return null

    data class AudioTrackCandidate(
        val group: TrackGroup,
        val trackIndex: Int,
        val resolvedLangCode: String,
        val priority: Int,
        val isCommentary: Boolean,
        val channelCount: Int,
        val bitrate: Int
    )

    val candidates = mutableListOf<AudioTrackCandidate>()
    audioGroups.forEach { group ->
        for (i in 0 until group.length) {
            if (!group.isTrackSupported(i)) continue
            val fmt = group.getTrackFormat(i)
            val lang = fmt.language.orEmpty().trim().lowercase(Locale.US)
            val label = fmt.label.orEmpty().trim().lowercase(Locale.US)
            val idTag = fmt.id.orEmpty().trim().lowercase(Locale.US)
            if (NxshaAudioPolicy.isSubtitleOrCaptionLabel(label)) continue

            val combined = "$lang $label $idTag"
            val normalizedTrackCode = NxshaAudioPolicy.normalizeCode(combined)
            val isHindi = normalizedTrackCode == NxshaAudioPolicy.CODE_HINDI ||
                lang == "hi" || lang == "hin" || lang == "hnd" || lang.startsWith("hi-")
            val isEnglish = normalizedTrackCode == NxshaAudioPolicy.CODE_ENG ||
                lang == "en" || lang == "eng" || lang.startsWith("en-")
            val isOriginal = rawOrig.isNotBlank() && (
                (normalizedOrig.isNotBlank() && normalizedOrig != NxshaAudioPolicy.CODE_DEFAULT && normalizedTrackCode == normalizedOrig) ||
                    lang == rawOrig ||
                    lang.startsWith("$rawOrig-") ||
                    label.contains(rawOrig)
                )
            val matchesPreferred = when {
                rawPref == "default" || rawPref == "orig" -> isOriginal
                normalizedPref == NxshaAudioPolicy.CODE_HINDI -> isHindi
                normalizedPref == NxshaAudioPolicy.CODE_ENG -> isEnglish
                else -> lang == rawPref || lang.startsWith("$rawPref-") || label.contains(rawPref)
            }

            // Strict 4-tier cascade:
            // 0 = User-preferred (Hindi by default)
            // 1 = Hindi
            // 2 = English
            // 3 = Original source language
            // 4 = First valid non-subtitle audio track (guarantees audible playback)
            val priority = when {
                matchesPreferred -> 0
                isHindi -> 1
                isEnglish -> 2
                isOriginal -> 3
                else -> 4
            }
            val resolvedCode = when {
                isHindi -> NxshaAudioPolicy.CODE_HINDI
                isEnglish -> NxshaAudioPolicy.CODE_ENG
                normalizedTrackCode != NxshaAudioPolicy.CODE_DEFAULT -> normalizedTrackCode
                else -> lang.ifBlank { NxshaAudioPolicy.CODE_DEFAULT }
            }
            val isCommentary = (fmt.roleFlags and C.ROLE_FLAG_COMMENTARY) != 0 ||
                label.contains("commentary") ||
                label.contains("descriptive")
            candidates.add(
                AudioTrackCandidate(
                    group = group.mediaTrackGroup,
                    trackIndex = i,
                    resolvedLangCode = resolvedCode,
                    priority = priority,
                    isCommentary = isCommentary,
                    channelCount = fmt.channelCount.coerceAtLeast(0),
                    bitrate = fmt.bitrate.coerceAtLeast(0)
                )
            )
        }
    }

    val best = candidates.minWithOrNull(
        compareBy<AudioTrackCandidate> { it.priority }
            .thenBy { if (it.isCommentary) 1 else 0 }
            .thenByDescending { it.channelCount }
            .thenByDescending { it.bitrate }
    ) ?: return null

    val currentOverride = trackSelector.parameters.overrides[best.group]
    if (currentOverride?.trackIndices?.contains(best.trackIndex) == true) {
        return best.resolvedLangCode
    }

    trackSelector.setParameters(
        trackSelector.buildUponParameters()
            .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
            .setOverrideForType(TrackSelectionOverride(best.group, best.trackIndex))
    )
    return best.resolvedLangCode
}

@Composable
private fun PlayerTopBar(
    request: PlayerLaunchRequest,
    activeAudioLabel: String,
    activeQualityLabel: String,
    showPipButton: Boolean = true,
    onBack: () -> Unit,
    onClose: () -> Unit,
    onEnterPip: () -> Unit,
    onToggleInAppMiniMode: () -> Unit = {},
    onToggleOrientation: () -> Unit = {},
    onToggleLock: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenAudioQuality: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = ObsidianBlack.copy(alpha = 0.72f),
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.testTag("player_back_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Exit player",
                    tint = Color.White
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = request.media.title,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (request.seasonNumber > 0 && request.episodeNumber > 0) {
                        Text(
                            text = "S${request.seasonNumber} E${request.episodeNumber}",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary,
                            maxLines = 1
                        )
                    }
                    val metaPillText = listOfNotNull(
                        activeAudioLabel.takeIf { it.isNotBlank() },
                        activeQualityLabel.takeIf { it.isNotBlank() }
                    ).joinToString(" · ")
                    if (metaPillText.isNotBlank()) {
                        Surface(
                            onClick = onOpenAudioQuality,
                            shape = CircleShape,
                            color = LumGold.copy(alpha = 0.20f),
                            border = BorderStroke(0.8.dp, LumGold.copy(alpha = 0.55f)),
                            modifier = Modifier.testTag("player_live_audio_quality_pill")
                        ) {
                            Text(
                                text = metaPillText,
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = LumYellow,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                IconButton(
                    onClick = onToggleOrientation,
                    modifier = Modifier.testTag("player_rotate_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ScreenRotation,
                        contentDescription = "Rotate orientation",
                        tint = Color.White
                    )
                }

                IconButton(
                    onClick = onToggleLock,
                    modifier = Modifier.testTag("player_lock_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.LockOpen,
                        contentDescription = "Lock screen",
                        tint = Color.White
                    )
                }

                IconButton(
                    onClick = onToggleInAppMiniMode,
                    modifier = Modifier.testTag("player_inapp_pip_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PictureInPicture,
                        contentDescription = "In-app mini player",
                        tint = LumYellow
                    )
                }

                if (showPipButton) {
                    IconButton(
                        onClick = onEnterPip,
                        modifier = Modifier.testTag("player_pip_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PictureInPictureAlt,
                            contentDescription = "Picture in Picture",
                            tint = Color.White
                        )
                    }
                }

                IconButton(
                    onClick = onOpenSettings,
                    modifier = Modifier.testTag("player_settings_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Settings,
                        contentDescription = "Player settings",
                        tint = LumGold
                    )
                }

                IconButton(
                    onClick = onClose,
                    modifier = Modifier.testTag("player_close_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Close player",
                        tint = Color.White
                    )
                }
            }
        }
    }
}

@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlayerSettingsSheet(
    autoPlayNextEpisode: Boolean,
    autoPipEnabled: Boolean,
    isPipSupported: Boolean,
    onToggleAutoPlayNextEpisode: (Boolean) -> Unit,
    onToggleAutoPip: (Boolean) -> Unit,
    onEnterInAppMiniMode: () -> Unit = {},
    onOpenServers: () -> Unit,
    onOpenAudio: () -> Unit,
    onOpenDiagnostics: () -> Unit = {},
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
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "Playback Settings",
                style = MaterialTheme.typography.titleLarge,
                color = TextPrimary
            )
            if (isPipSupported) {
                Surface(
                    color = CardSurface,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, SubtleBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PictureInPictureAlt,
                            contentDescription = null,
                            tint = if (autoPipEnabled) LumGold else TextSecondary
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Picture-in-Picture",
                                style = MaterialTheme.typography.titleSmall,
                                color = TextPrimary
                            )
                            Text(
                                text = "Continue watching in a mini window",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                        }
                        Switch(
                            checked = autoPipEnabled,
                            onCheckedChange = onToggleAutoPip,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.White,
                                checkedTrackColor = LumGold
                            ),
                            modifier = Modifier.testTag("player_auto_pip_switch")
                        )
                    }
                }
            }
            Surface(
                color = CardSurface,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, SubtleBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SkipNext,
                        contentDescription = null,
                        tint = if (autoPlayNextEpisode) LumGold else TextSecondary
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Auto-Play Next Episode",
                            style = MaterialTheme.typography.titleSmall,
                            color = TextPrimary
                        )
                        Text(
                            text = "Start the next episode automatically",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }
                    Switch(
                        checked = autoPlayNextEpisode,
                        onCheckedChange = onToggleAutoPlayNextEpisode,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = LumGold
                        ),
                        modifier = Modifier.testTag("player_autoplay_next_switch")
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    onClick = onOpenServers,
                    shape = RoundedCornerShape(12.dp),
                    color = CardSurface,
                    border = BorderStroke(1.dp, SubtleBorder),
                    modifier = Modifier.weight(1f)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 13.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(Icons.Rounded.Dns, contentDescription = null, tint = LumGold, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Switch Stream", style = MaterialTheme.typography.labelLarge, color = TextPrimary)
                    }
                }
                Surface(
                    onClick = onEnterInAppMiniMode,
                    shape = RoundedCornerShape(12.dp),
                    color = CardSurface,
                    border = BorderStroke(1.dp, SubtleBorder),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("player_sheet_inapp_pip_button")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 13.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(Icons.Rounded.PictureInPicture, contentDescription = null, tint = LumYellow, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Mini Player", style = MaterialTheme.typography.labelLarge, color = LumYellow)
                    }
                }
            }
            Surface(
                onClick = onOpenDiagnostics,
                shape = RoundedCornerShape(12.dp),
                color = CardSurface,
                border = BorderStroke(1.dp, LumGold.copy(alpha = 0.4f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 13.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Icon(Icons.Rounded.Tune, contentDescription = null, tint = LumGold, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Stream Info & Speed", style = MaterialTheme.typography.labelLarge, color = LumYellow)
                }
            }
            Spacer(modifier = Modifier.height(18.dp))
        }
    }
}

@Composable
private fun PlayerActionChip(
    icon: ImageVector,
    label: String,
    highlighted: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
    testTag: String
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = CircleShape,
        color = if (highlighted) LumGold.copy(alpha = 0.20f) else Color.White.copy(alpha = 0.14f),
        border = BorderStroke(
            1.dp,
            if (highlighted) LumGold.copy(alpha = 0.65f) else Color.White.copy(alpha = 0.2f)
        ),
        modifier = Modifier.testTag(testTag)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (highlighted) LumGold else Color.White,
                modifier = Modifier.size(15.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = if (highlighted) FontWeight.Bold else FontWeight.Medium
                ),
                color = if (highlighted) LumYellow else Color.White,
                maxLines = 1
            )
        }
    }
}

@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlayerSelectionSheet(
    title: String,
    subtitle: String? = null,
    options: List<Pair<String, Boolean>>,
    onDismiss: () -> Unit,
    onSelectIndex: (Int) -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = DeepSurface,
        contentColor = TextPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                color = TextPrimary
            )
            if (!subtitle.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = LumYellow
                )
            }
            Spacer(modifier = Modifier.height(12.dp))
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                itemsIndexed(options) { index, (label, selected) ->
                    Surface(
                        onClick = { onSelectIndex(index) },
                        shape = RoundedCornerShape(12.dp),
                        color = if (selected) LumGold.copy(alpha = 0.20f) else CardSurface,
                        border = BorderStroke(1.dp, if (selected) LumGold else SubtleBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 13.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.titleSmall.copy(
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                ),
                                color = if (selected) LumYellow else TextPrimary,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (selected) {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = "Selected",
                                    tint = SuccessGreen
                                )
                            }
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(22.dp))
        }
    }
}

@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlayerServerPrioritySheet(
    servers: List<PlaybackServer>,
    unavailableEntries: List<UnavailableSourceEntry> = emptyList(),
    serverProbes: Map<String, ServerProbeResult> = emptyMap(),
    isProbing: Boolean = false,
    activeServerId: String? = null,
    activeLangLabel: String,
    activeQualityLabel: String,
    onReprobeAll: () -> Unit = {},
    onRetryUnavailable: (UnavailableSourceEntry) -> Unit = {},
    onSelectAutoFastest: () -> Unit,
    onDismiss: () -> Unit,
    onSelectServer: (PlaybackServer) -> Unit
) {
    var showUnavailable by remember { mutableStateOf(false) }
    var serverFilter by remember { mutableStateOf(com.example.vega.SmartContentFilterState()) }
    var onlineFastOnly by remember { mutableStateOf(false) }

    val filteredServers = remember(servers, serverFilter, onlineFastOnly, serverProbes) {
        val base = if (serverFilter.isDefault) {
            servers
        } else {
            com.example.vega.SmartContentFilterEngine.filterAndSortServers(
                servers = servers,
                filter = serverFilter,
                fallbackToUnfiltered = false
            )
        }
        if (!onlineFastOnly) {
            base
        } else {
            val fast = base.filter { srv ->
                val st = serverProbes[srv.id]?.status
                st != ServerHealthStatus.OFFLINE
            }
            if (serverFilter.sortOrder == com.example.vega.SmartSortOrder.FASTEST) {
                fast.sortedBy { serverProbes[it.id]?.latencyMs?.takeIf { l -> l > 0L } ?: Long.MAX_VALUE }
            } else {
                fast
            }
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
                .padding(horizontal = 20.dp, vertical = 8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Change Source",
                        style = MaterialTheme.typography.titleLarge,
                        color = TextPrimary
                    )
                    val activeSummary = listOfNotNull(
                        activeLangLabel.takeIf { it.isNotBlank() },
                        activeQualityLabel.takeIf { it.isNotBlank() }
                    ).joinToString(" · ")
                    if (activeSummary.isNotBlank()) {
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = activeSummary,
                            style = MaterialTheme.typography.bodySmall,
                            color = LumYellow
                        )
                    }
                }
                IconButton(
                    onClick = onReprobeAll,
                    modifier = Modifier.testTag("player_reprobe_servers_button")
                ) {
                    if (isProbing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            color = LumGold,
                            strokeWidth = 2.dp
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Refresh sources",
                            tint = LumGold
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
            Button(
                onClick = onSelectAutoFastest,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = LumGold, contentColor = Color.White),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("server_auto_fastest_button")
            ) {
                Text(
                    text = "Auto · Best Available Source",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.ExtraBold)
                )
            }
            if (servers.size > 1) {
                Spacer(modifier = Modifier.height(10.dp))
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.testTag("player_source_filter_strip")
                ) {
                    val isAll = serverFilter.isDefault && !onlineFastOnly
                    item {
                        Surface(
                            onClick = {
                                serverFilter = com.example.vega.SmartContentFilterState()
                                onlineFastOnly = false
                            },
                            shape = CircleShape,
                            color = if (isAll) LumGold else CardSurface,
                            border = if (isAll) null else BorderStroke(1.dp, SubtleBorder),
                            modifier = Modifier.testTag("player_filter_all")
                        ) {
                            Text(
                                text = "All (${servers.size})",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = if (isAll) Color.White else TextPrimary,
                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp)
                            )
                        }
                    }
                    item {
                        val fastActive = onlineFastOnly || serverFilter.sortOrder == com.example.vega.SmartSortOrder.FASTEST
                        Surface(
                            onClick = {
                                val next = !fastActive
                                onlineFastOnly = next
                                serverFilter = serverFilter.copy(
                                    sortOrder = if (next) com.example.vega.SmartSortOrder.FASTEST else com.example.vega.SmartSortOrder.SMART_BEST
                                )
                            },
                            shape = CircleShape,
                            color = if (fastActive) SuccessGreen.copy(alpha = 0.2f) else CardSurface,
                            border = BorderStroke(1.dp, if (fastActive) SuccessGreen else SubtleBorder),
                            modifier = Modifier.testTag("player_filter_fast")
                        ) {
                            Text(
                                text = "Fastest",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = if (fastActive) SuccessGreen else TextPrimary,
                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp)
                            )
                        }
                    }
                    item {
                        val hindiActive = serverFilter.audio == com.example.vega.SmartAudioFilter.HINDI
                        Surface(
                            onClick = {
                                serverFilter = serverFilter.copy(
                                    audio = if (hindiActive) com.example.vega.SmartAudioFilter.PREFERRED else com.example.vega.SmartAudioFilter.HINDI
                                )
                            },
                            shape = CircleShape,
                            color = if (hindiActive) LumGold else CardSurface,
                            border = if (hindiActive) null else BorderStroke(1.dp, SubtleBorder),
                            modifier = Modifier.testTag("player_filter_hindi")
                        ) {
                            Text(
                                text = "Hindi",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = if (hindiActive) Color.White else TextPrimary,
                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp)
                            )
                        }
                    }
                    item {
                        val hdActive = serverFilter.quality == com.example.vega.SmartQualityFilter.HD_720
                        Surface(
                            onClick = {
                                serverFilter = serverFilter.copy(
                                    quality = if (hdActive) com.example.vega.SmartQualityFilter.PREFERRED else com.example.vega.SmartQualityFilter.HD_720
                                )
                            },
                            shape = CircleShape,
                            color = if (hdActive) LumGold else CardSurface,
                            border = if (hdActive) null else BorderStroke(1.dp, SubtleBorder),
                            modifier = Modifier.testTag("player_filter_720p")
                        ) {
                            Text(
                                text = "720p+",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = if (hdActive) Color.White else TextPrimary,
                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp)
                            )
                        }
                    }
                    item {
                        val fhdActive = serverFilter.quality == com.example.vega.SmartQualityFilter.FHD_1080
                        Surface(
                            onClick = {
                                serverFilter = serverFilter.copy(
                                    quality = if (fhdActive) com.example.vega.SmartQualityFilter.PREFERRED else com.example.vega.SmartQualityFilter.FHD_1080
                                )
                            },
                            shape = CircleShape,
                            color = if (fhdActive) LumGold else CardSurface,
                            border = if (fhdActive) null else BorderStroke(1.dp, SubtleBorder),
                            modifier = Modifier.testTag("player_filter_1080p")
                        ) {
                            Text(
                                text = "1080p+",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = if (fhdActive) Color.White else TextPrimary,
                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp)
                            )
                        }
                    }
                    item {
                        val saverActive = serverFilter.sortOrder == com.example.vega.SmartSortOrder.DATA_SAVER
                        Surface(
                            onClick = {
                                serverFilter = serverFilter.copy(
                                    sortOrder = if (saverActive) com.example.vega.SmartSortOrder.SMART_BEST else com.example.vega.SmartSortOrder.DATA_SAVER
                                )
                            },
                            shape = CircleShape,
                            color = if (saverActive) LumGold else CardSurface,
                            border = if (saverActive) null else BorderStroke(1.dp, SubtleBorder),
                            modifier = Modifier.testTag("player_filter_data_saver")
                        ) {
                            Text(
                                text = "Data Saver",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = if (saverActive) Color.White else TextPrimary,
                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (servers.isEmpty()) {
                    item {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = CardSurface,
                            border = BorderStroke(1.dp, SubtleBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "No healthy sources currently available. Check unavailable sources below or retry.",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary,
                                modifier = Modifier.padding(14.dp)
                            )
                        }
                    }
                } else if (filteredServers.isEmpty()) {
                    item {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = CardSurface,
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
                                    text = "No sources match this filter.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary
                                )
                                androidx.compose.material3.TextButton(
                                    onClick = {
                                        serverFilter = com.example.vega.SmartContentFilterState()
                                        onlineFastOnly = false
                                    }
                                ) {
                                    Text("Reset", color = LumGold)
                                }
                            }
                        }
                    }
                } else {
                    itemsIndexed(filteredServers, key = { _, srv -> srv.id }) { index, srv ->
                        val selected = srv.id == activeServerId
                        val probe = serverProbes[srv.id]
                        val (statusText, statusColor) = when (probe?.status) {
                            ServerHealthStatus.ONLINE -> "Fast · ${probe.latencyMs}ms" to SuccessGreen
                            ServerHealthStatus.SLOW -> "Steady · ${probe.latencyMs}ms" to LumAmber
                            ServerHealthStatus.OFFLINE -> "Slow" to ErrorCrimson
                            else -> "Ready" to LumYellow
                        }
                        val realAudios = srv.supportedLanguages
                            .filter { it.isNotBlank() && !it.equals("Default Audio", ignoreCase = true) }
                            .distinct()
                        val realQualities = srv.availableQualities
                            .filter { it.isNotBlank() && !it.equals("auto", ignoreCase = true) }
                            .ifEmpty {
                                if (srv.providerType != StreamProviderType.WEB_EMBED) {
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
                        val providerLabel = srv.providerGroup.takeIf {
                            it.isNotBlank() && !it.equals("Auto", ignoreCase = true) && !srv.name.contains(it, ignoreCase = true)
                        }

                        Surface(
                            onClick = { onSelectServer(srv) },
                            shape = RoundedCornerShape(14.dp),
                            color = if (selected) LumGold.copy(alpha = 0.18f) else CardSurface,
                            border = BorderStroke(1.dp, if (selected) LumGold else SubtleBorder),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("source_picker_item_$index")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text(
                                            text = srv.name.ifBlank { "Source ${index + 1}" },
                                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                            color = TextPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false)
                                        )
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = statusColor.copy(alpha = 0.16f)
                                        ) {
                                            Text(
                                                text = statusText,
                                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                                color = statusColor,
                                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                    if (providerLabel != null) {
                                        Text(
                                            text = providerLabel,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = TextSecondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    if (realAudios.isNotEmpty() || realQualities.isNotEmpty()) {
                                        LazyRow(
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            itemsIndexed(realAudios) { _, audio ->
                                                val isHindi = audio.contains("hindi", ignoreCase = true)
                                                Surface(
                                                    shape = RoundedCornerShape(6.dp),
                                                    color = if (isHindi) LumGold.copy(alpha = 0.18f) else ElevatedSurface,
                                                    border = BorderStroke(
                                                        0.75.dp,
                                                        if (isHindi) LumGold.copy(alpha = 0.48f) else SubtleBorder
                                                    )
                                                ) {
                                                    Row(
                                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                                    ) {
                                                        Icon(
                                                            imageVector = Icons.Rounded.GraphicEq,
                                                            contentDescription = null,
                                                            tint = if (isHindi) LumGold else TextSecondary,
                                                            modifier = Modifier.size(12.dp)
                                                        )
                                                        Text(
                                                            text = audio,
                                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                                            color = if (isHindi) LumGold else TextPrimary
                                                        )
                                                    }
                                                }
                                            }
                                            itemsIndexed(realQualities) { _, quality ->
                                                val isHdPlus = quality.contains("1080", ignoreCase = true) ||
                                                    quality.contains("4k", ignoreCase = true) ||
                                                    quality.contains("2160", ignoreCase = true) ||
                                                    quality.contains("720", ignoreCase = true)
                                                Surface(
                                                    shape = RoundedCornerShape(6.dp),
                                                    color = if (isHdPlus) LumYellow.copy(alpha = 0.16f) else ElevatedSurface,
                                                    border = BorderStroke(
                                                        0.75.dp,
                                                        if (isHdPlus) LumYellow.copy(alpha = 0.45f) else SubtleBorder
                                                    )
                                                ) {
                                                    Row(
                                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                                                    ) {
                                                        Icon(
                                                            imageVector = Icons.Rounded.HighQuality,
                                                            contentDescription = null,
                                                            tint = if (isHdPlus) LumYellow else TextSecondary,
                                                            modifier = Modifier.size(12.dp)
                                                        )
                                                        Text(
                                                            text = quality,
                                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                                            color = if (isHdPlus) LumYellow else TextPrimary
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                                if (selected) {
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Icon(
                                        imageVector = Icons.Rounded.Check,
                                        contentDescription = "Selected",
                                        tint = SuccessGreen
                                    )
                                }
                            }
                        }
                    }
                }

                if (unavailableEntries.isNotEmpty()) {
                    item {
                        Surface(
                            onClick = { showUnavailable = !showUnavailable },
                            shape = RoundedCornerShape(12.dp),
                            color = CardSurface.copy(alpha = 0.7f),
                            border = BorderStroke(1.dp, SubtleBorder),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("player_unavailable_sources_toggle")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "Unavailable Sources (${unavailableEntries.size})",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = TextSecondary
                                )
                                Icon(
                                    imageVector = if (showUnavailable) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                    contentDescription = if (showUnavailable) "Collapse" else "Expand",
                                    tint = TextSecondary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                    if (showUnavailable) {
                        itemsIndexed(unavailableEntries, key = { idx, item -> "${item.id}_$idx" }) { _, entry ->
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = DeepSurface,
                                border = BorderStroke(1.dp, ErrorCrimson.copy(alpha = 0.28f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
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
                                            color = ErrorCrimson,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    OutlinedButton(
                                        onClick = { onRetryUnavailable(entry) },
                                        shape = CircleShape
                                    ) {
                                        Text("Retry", style = MaterialTheme.typography.labelSmall, color = LumGold)
                                    }
                                }
                            }
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(22.dp))
        }
    }
}

@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StreamDiagnosticsSheet(
    activeProbe: ServerProbeResult?,
    servers: List<PlaybackServer>,
    serverProbes: Map<String, ServerProbeResult>,
    isProbing: Boolean,
    isStreamMuted: Boolean,
    diagnosedAudioLabel: String,
    diagnosedResolutionLabel: String,
    showAudioChange: Boolean = true,
    showQualityChange: Boolean = true,
    onUnmute: () -> Unit,
    onChangeAudio: () -> Unit,
    onChangeQuality: () -> Unit,
    onReprobeAll: () -> Unit,
    onSwitchToFastest: () -> Unit,
    onDismiss: () -> Unit
) {
    val onlineCount = remember(servers, serverProbes) {
        servers.count { srv ->
            val st = serverProbes[srv.id]?.status
            st == ServerHealthStatus.ONLINE || st == ServerHealthStatus.SLOW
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
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Stream Info",
                        style = MaterialTheme.typography.titleLarge,
                        color = TextPrimary
                    )
                    Text(
                        text = activeProbe?.latencyMs?.takeIf { it > 0L }?.let { "Speed: ${it}ms" }
                            ?: "Auto-optimized streaming",
                        style = MaterialTheme.typography.bodySmall,
                        color = LumYellow
                    )
                }
                OutlinedButton(
                    onClick = onReprobeAll,
                    enabled = !isProbing,
                    shape = CircleShape,
                    modifier = Modifier.testTag("diagnostics_reprobe_button")
                ) {
                    Text(
                        text = if (isProbing) "Checking..." else "Optimize",
                        style = MaterialTheme.typography.labelMedium,
                        color = LumGold
                    )
                }
            }

            Surface(
                color = CardSurface,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, SubtleBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Audio Track", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                            Text(
                                text = diagnosedAudioLabel,
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = if (isStreamMuted) ErrorCrimson else SuccessGreen,
                                maxLines = 1
                            )
                        }
                        if (isStreamMuted) {
                            Button(
                                onClick = onUnmute,
                                shape = CircleShape,
                                colors = ButtonDefaults.buttonColors(containerColor = LumGold, contentColor = Color.White)
                            ) {
                                Text("Unmute", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold))
                            }
                        } else if (showAudioChange) {
                            OutlinedButton(onClick = onChangeAudio, shape = CircleShape) {
                                Text("Change", style = MaterialTheme.typography.labelSmall, color = LumGold)
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Video Quality", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                            Text(
                                text = diagnosedResolutionLabel,
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = LumYellow,
                                maxLines = 1
                            )
                        }
                        if (showQualityChange) {
                            OutlinedButton(onClick = onChangeQuality, shape = CircleShape) {
                                Text("Change", style = MaterialTheme.typography.labelSmall, color = LumGold)
                            }
                        }
                    }
                }
            }

            if (onlineCount > 0) {
                Button(
                    onClick = onSwitchToFastest,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = LumGold, contentColor = Color.White),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("diagnostics_switch_fastest_button")
                ) {
                    Text(
                        text = "Boost Stream Speed Now",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.ExtraBold)
                    )
                }
            }
            Spacer(modifier = Modifier.height(18.dp))
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun EmbedStreamWebView(
    embedUrl: String,
    serverId: String = "",
    reloadNonce: Int,
    preferredAudioLang: String,
    originalAudioLang: String = "",
    autoAudioSelectionEnabled: Boolean = true,
    preferredResolutionCode: String = "auto",
    isAutoQuality: Boolean = true,
    isInPipMode: Boolean = false,
    resumePositionMs: Long = 0L,
    onDownloadRequested: () -> Unit = {},
    onLoadingChanged: (Boolean) -> Unit,
    onPlayingChanged: (Boolean) -> Unit = {},
    onVideoDetected: () -> Unit = {},
    onStreamCaptured: (CapturedStream) -> Unit = {},
    onTimeUpdate: (Long, Long) -> Unit = { _, _ -> },
    onVideoSizeChanged: (Int, Int) -> Unit = { _, _ -> },
    onAudioDiagnostics: (Boolean, String, Int) -> Unit = { _, _, _ -> },
    onDetectedQualityLevels: (List<Int>, Int, Int) -> Unit = { _, _, _ -> },
    onDetectedAudioTracks: (List<Pair<Int, String>>, Int) -> Unit = { _, _ -> },
    onRegisterCommandHandler: (((String) -> Unit)?) -> Unit = {},
    onRenderProcessCrash: (String) -> Unit = {},
    onError: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var customFullscreenView by remember { mutableStateOf<View?>(null) }
    var customViewCallback by remember { mutableStateOf<WebChromeClient.CustomViewCallback?>(null) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    val isDestroyed = remember { AtomicBoolean(false) }
    val captureScope = rememberCoroutineScope()
    val verifyHttpClient = remember {
        OkHttpClient.Builder()
            .connectTimeout(7, TimeUnit.SECONDS)
            .readTimeout(9, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }
    val inspectedMediaUrls = remember(embedUrl, reloadNonce) { ConcurrentHashMap.newKeySet<String>() }
    val latestOnLoadingChanged by rememberUpdatedState(onLoadingChanged)
    val latestOnDownloadRequested by rememberUpdatedState(onDownloadRequested)
    val latestOnPlayingChanged by rememberUpdatedState(onPlayingChanged)
    val latestOnVideoDetected by rememberUpdatedState(onVideoDetected)
    val latestOnStreamCaptured by rememberUpdatedState(onStreamCaptured)
    val latestOnTimeUpdate by rememberUpdatedState(onTimeUpdate)
    val latestOnVideoSizeChanged by rememberUpdatedState(onVideoSizeChanged)
    val latestOnAudioDiagnostics by rememberUpdatedState(onAudioDiagnostics)
    val latestOnDetectedQualityLevels by rememberUpdatedState(onDetectedQualityLevels)
    val latestOnDetectedAudioTracks by rememberUpdatedState(onDetectedAudioTracks)
    val latestOnRenderProcessCrash by rememberUpdatedState(onRenderProcessCrash)
    val latestOnError by rememberUpdatedState(onError)
    val latestEmbedUrl by rememberUpdatedState(embedUrl)
    val latestServerId by rememberUpdatedState(serverId)
    val latestResumeSeconds by rememberUpdatedState((resumePositionMs / 1000L).coerceAtLeast(0L))
    val latestAudioLang by rememberUpdatedState(preferredAudioLang)
    val latestOriginalAudioLang by rememberUpdatedState(originalAudioLang)
    val latestIsAutoQuality by rememberUpdatedState(isAutoQuality)
    val latestResHeight by rememberUpdatedState(
        preferredResolutionCode.filter { it.isDigit() }.toIntOrNull() ?: 480
    )
    val activeHost = remember(embedUrl) { runCatching { embedUrl.toUri().host.orEmpty() }.getOrDefault("") }

    // Register PiP RemoteAction + Unmute + Live Audio/Quality enforcement command bridge
    DisposableEffect(Unit) {
        onRegisterCommandHandler { command ->
            if (isDestroyed.get()) return@onRegisterCommandHandler
            val safeCmd = command.replace("'", "")
            val js = """
                (function(){
                  var cmd = '$safeCmd';
                  function applyCmd(doc, win) {
                    if (!doc) return false;
                    var handled = false;
                    var vids = doc.querySelectorAll('video');
                    for (var i = 0; i < vids.length; i++) {
                      var v = vids[i];
                      handled = true;
                      try {
                        if (cmd === 'toggle') {
                          if (v.paused) { v.muted = false; v.volume = 1.0; v.play(); } else { v.pause(); }
                        } else if (cmd === 'play') {
                          v.muted = false; v.volume = 1.0; v.play();
                        } else if (cmd === 'pause') {
                          v.pause();
                        } else if (cmd === 'unmute') {
                          v.muted = false;
                          v.volume = 1.0;
                          if (v.paused) { v.play().catch(function(){}); }
                        } else if (cmd === 'rewind10') {
                          v.currentTime = Math.max(0, (v.currentTime || 0) - 10);
                        } else if (cmd === 'forward10') {
                          var dur = isFinite(v.duration) && v.duration > 0 ? v.duration : 999999;
                          v.currentTime = Math.min(dur, (v.currentTime || 0) + 10);
                        } else if (cmd.indexOf('speed:') === 0) {
                          var spd = parseFloat(cmd.substring(6));
                          if (isFinite(spd) && spd >= 0.25 && spd <= 4.0) {
                            v.playbackRate = spd;
                          }
                        } else if (cmd.indexOf('audio_index:') === 0 || cmd.indexOf('auto_audio_index:') === 0) {
                          if (cmd.indexOf('audio_index:') === 0) window.__lumManualAudio = true;
                          var aPrefixLen = cmd.indexOf('auto_audio_index:') === 0 ? 17 : 12;
                          var targetIdx = parseInt(cmd.substring(aPrefixLen), 10);
                          if (!isNaN(targetIdx) && targetIdx >= 0 && v.audioTracks && targetIdx < v.audioTracks.length) {
                            for (var k = 0; k < v.audioTracks.length; k++) {
                              v.audioTracks[k].enabled = (k === targetIdx);
                            }
                          }
                          v.muted = false; v.volume = 1.0;
                        } else if (cmd.indexOf('audio:') === 0) {
                          window.__lumManualAudio = true;
                          var targetLang = cmd.substring(6).toLowerCase();
                          if (v.audioTracks && v.audioTracks.length > 0) {
                            var matched = -1;
                            for (var t = 0; t < v.audioTracks.length; t++) {
                              var tl = ((v.audioTracks[t].language || '') + ' ' + (v.audioTracks[t].label || '')).toLowerCase();
                              if (tl.indexOf(targetLang) !== -1 || (targetLang === 'hi' && tl.indexOf('hindi') !== -1)) {
                                matched = t; break;
                              }
                            }
                            if (matched >= 0) {
                              for (var k = 0; k < v.audioTracks.length; k++) {
                                v.audioTracks[k].enabled = (k === matched);
                              }
                            }
                          }
                          v.muted = false; v.volume = 1.0;
                        }
                      } catch(e) {}
                    }
                    if (cmd.indexOf('audio_index:') === 0 || cmd.indexOf('auto_audio_index:') === 0 || cmd.indexOf('audio:') === 0) {
                      if (cmd.indexOf('auto_audio_index:') !== 0) window.__lumManualAudio = true;
                      var idxPrefixLen = cmd.indexOf('auto_audio_index:') === 0 ? 17 : 12;
                      var idxArg = (cmd.indexOf('audio_index:') === 0 || cmd.indexOf('auto_audio_index:') === 0) ? parseInt(cmd.substring(idxPrefixLen), 10) : -1;
                      var langArg = cmd.indexOf('audio:') === 0 ? cmd.substring(6).toLowerCase() : '';
                      try {
                        if (win && typeof win.jwplayer === 'function') {
                          var jwa = win.jwplayer();
                          if (jwa && jwa.getAudioTracks && jwa.setCurrentAudioTrack) {
                            var jl = jwa.getAudioTracks();
                            var pick = idxArg;
                            if (pick < 0 && langArg) {
                              for (var jt = 0; jt < jl.length; jt++) {
                                var jh = ((jl[jt].language || '') + ' ' + (jl[jt].name || '') + ' ' + (jl[jt].label || '')).toLowerCase();
                                if (jh.indexOf(langArg) !== -1 || (langArg === 'hi' && jh.indexOf('hindi') !== -1)) { pick = jt; break; }
                              }
                            }
                            if (pick >= 0 && pick < jl.length) { jwa.setCurrentAudioTrack(pick); handled = true; }
                          }
                        }
                      } catch(e) {}
                      try {
                        var hlsList = [];
                        if (win && win.__lumHlsInstances && win.__lumHlsInstances.length) {
                          for (var hi = 0; hi < win.__lumHlsInstances.length; hi++) hlsList.push(win.__lumHlsInstances[hi]);
                        }
                        var singleHls = win && (win.hls || win.HlsPlayer || win._hls);
                        if (singleHls && hlsList.indexOf(singleHls) === -1) hlsList.push(singleHls);
                        for (var hIdx = 0; hIdx < hlsList.length; hIdx++) {
                          var ha = hlsList[hIdx];
                          if (ha && ha.audioTracks && ha.audioTracks.length > 0) {
                            var hPick = idxArg;
                            if (hPick < 0 && langArg) {
                              for (var ht = 0; ht < ha.audioTracks.length; ht++) {
                                var hh = ((ha.audioTracks[ht].lang || '') + ' ' + (ha.audioTracks[ht].name || '')).toLowerCase();
                                if (hh.indexOf(langArg) !== -1 || (langArg === 'hi' && hh.indexOf('hindi') !== -1)) { hPick = ht; break; }
                              }
                            }
                            if (hPick >= 0 && hPick < ha.audioTracks.length) {
                              ha.audioTrack = hPick;
                              handled = true;
                              if (window.LumTvBridge) {
                                var aParts = [];
                                for (var ap = 0; ap < ha.audioTracks.length; ap++) {
                                  var al = (ha.audioTracks[ap].name || ha.audioTracks[ap].lang || ('Track ' + (ap + 1))).trim();
                                  aParts.push(ap + '::' + al.replace(/\|\|/g, ' ').replace(/::/g, ' '));
                                }
                                window.LumTvBridge.onDetectedAudioTracks(aParts.join('||'), hPick);
                              }
                            }
                          }
                        }
                      } catch(e) {}
                      try {
                        if (win && typeof win.videojs === 'function' && win.videojs.getAllPlayers) {
                          var vjsPlayers = win.videojs.getAllPlayers();
                          for (var vp = 0; vp < vjsPlayers.length; vp++) {
                            var vjsA = vjsPlayers[vp].audioTracks && vjsPlayers[vp].audioTracks();
                            if (vjsA && vjsA.length > 0) {
                              var vPick = idxArg;
                              if (vPick < 0 && langArg) {
                                for (var vt = 0; vt < vjsA.length; vt++) {
                                  var vh = ((vjsA[vt].language || '') + ' ' + (vjsA[vt].label || '')).toLowerCase();
                                  if (vh.indexOf(langArg) !== -1 || (langArg === 'hi' && vh.indexOf('hindi') !== -1)) { vPick = vt; break; }
                                }
                              }
                              if (vPick >= 0 && vPick < vjsA.length) {
                                for (var vk = 0; vk < vjsA.length; vk++) vjsA[vk].enabled = (vk === vPick);
                                handled = true;
                              }
                            }
                          }
                        }
                      } catch(e) {}
                    }
                    if (cmd === 'quality_auto') {
                      window.__lumManualQuality = true;
                      try {
                        if (win && typeof win.jwplayer === 'function') {
                          var jwaq = win.jwplayer();
                          if (jwaq && jwaq.setCurrentQuality) jwaq.setCurrentQuality(0);
                        }
                      } catch(e) {}
                      try {
                        var hlsAutoList = [];
                        if (win && win.__lumHlsInstances && win.__lumHlsInstances.length) {
                          for (var hai = 0; hai < win.__lumHlsInstances.length; hai++) hlsAutoList.push(win.__lumHlsInstances[hai]);
                        }
                        var singleAuto = win && (win.hls || win.HlsPlayer || win._hls);
                        if (singleAuto && hlsAutoList.indexOf(singleAuto) === -1) hlsAutoList.push(singleAuto);
                        for (var hAutoIdx = 0; hAutoIdx < hlsAutoList.length; hAutoIdx++) {
                          var hqAuto = hlsAutoList[hAutoIdx];
                          if (hqAuto) {
                            hqAuto.currentLevel = -1;
                            hqAuto.nextLevel = -1;
                            hqAuto.loadLevel = -1;
                          }
                        }
                      } catch(e) {}
                    }
                    if (cmd.indexOf('quality:') === 0 || cmd.indexOf('quality_height:') === 0 || cmd.indexOf('auto_quality_height:') === 0) {
                      if (cmd.indexOf('auto_quality_height:') !== 0) window.__lumManualQuality = true;
                      var qTarget = parseInt(cmd.replace(/[^0-9]/g, ''), 10) || 480;
                      if (qTarget > 0) {
                        var rankH = function(h, t) {
                          if (h <= 0) return 999999;
                          if (h >= 480 || t < 480) return Math.abs(h - t);
                          return 10000 + (480 - h);
                        };
                        try {
                          if (win && typeof win.jwplayer === 'function') {
                            var jwq = win.jwplayer();
                            if (jwq && jwq.getQualityLevels && jwq.setCurrentQuality) {
                              var qList = jwq.getQualityLevels();
                              var qBest = -1, qDiff = 999999;
                              for (var qi = 0; qi < qList.length; qi++) {
                                var qh = parseInt(qList[qi].height || (qList[qi].label || '').replace(/[^0-9]/g, ''), 10) || 0;
                                var qr = rankH(qh, qTarget);
                                if (qh > 0 && qr < qDiff) { qDiff = qr; qBest = qi; }
                              }
                              if (qBest >= 0) jwq.setCurrentQuality(qBest);
                            }
                          }
                        } catch(e) {}
                        try {
                          var hlsQList = [];
                          if (win && win.__lumHlsInstances && win.__lumHlsInstances.length) {
                            for (var hqi = 0; hqi < win.__lumHlsInstances.length; hqi++) hlsQList.push(win.__lumHlsInstances[hqi]);
                          }
                          var singleQ = win && (win.hls || win.HlsPlayer || win._hls);
                          if (singleQ && hlsQList.indexOf(singleQ) === -1) hlsQList.push(singleQ);
                          for (var hQIdx = 0; hQIdx < hlsQList.length; hQIdx++) {
                            var hInst = hlsQList[hQIdx];
                            if (hInst && hInst.levels && hInst.levels.length > 0) {
                              var lBest = -1, lDiff = 999999, lHeights = [];
                              for (var li = 0; li < hInst.levels.length; li++) {
                                var lh = hInst.levels[li].height || 0;
                                if (lh > 0) {
                                  lHeights.push(lh);
                                  var lr = rankH(lh, qTarget);
                                  if (lr < lDiff) { lDiff = lr; lBest = li; }
                                }
                              }
                              if (lBest >= 0) {
                                hInst.currentLevel = lBest;
                                hInst.nextLevel = lBest;
                                hInst.loadLevel = lBest;
                                var lockedH = hInst.levels[lBest].height || qTarget;
                                var lockedKbps = hInst.levels[lBest].bitrate ? Math.floor(hInst.levels[lBest].bitrate / 1000) : 0;
                                if (window.LumTvBridge && lHeights.length > 0) {
                                  window.LumTvBridge.onDetectedQualityLevels(lHeights.join(','), lockedH, lockedKbps);
                                }
                              }
                            }
                          }
                        } catch(e) {}
                        try {
                          if (win && typeof win.videojs === 'function' && win.videojs.getAllPlayers) {
                            var vjsQs = win.videojs.getAllPlayers();
                            for (var vq = 0; vq < vjsQs.length; vq++) {
                              var qLevelsVjs = vjsQs[vq].qualityLevels && vjsQs[vq].qualityLevels();
                              if (qLevelsVjs && qLevelsVjs.length > 0) {
                                var bestVjs = -1, diffVjs = 999999;
                                for (var vi = 0; vi < qLevelsVjs.length; vi++) {
                                  var vh2 = qLevelsVjs[vi].height || 0;
                                  var vr = rankH(vh2, qTarget);
                                  if (vh2 > 0 && vr < diffVjs) { diffVjs = vr; bestVjs = vi; }
                                }
                                if (bestVjs >= 0) {
                                  for (var vi2 = 0; vi2 < qLevelsVjs.length; vi2++) qLevelsVjs[vi2].enabled = (vi2 === bestVjs);
                                }
                              }
                            }
                          }
                        } catch(e) {}
                      }
                    }
                    if (cmd === 'unmute') {
                      try {
                        if (win && typeof win.jwplayer === 'function') {
                          var jw = win.jwplayer();
                          if (jw && jw.setMute) { jw.setMute(false); jw.setVolume(100); }
                        }
                      } catch(e) {}
                      try {
                        var btns = doc.querySelectorAll('button,[role="button"],.vjs-mute-control,.jw-icon-volume,.plyr__control');
                        for (var b = 0; b < btns.length; b++) {
                          var txt = ((btns[b].getAttribute('aria-label') || '') + ' ' + (btns[b].title || '') + ' ' + (btns[b].innerText || '')).toLowerCase();
                          if (txt.indexOf('unmute') !== -1 || txt.indexOf('sound on') !== -1) {
                            btns[b].click();
                          }
                        }
                      } catch(e) {}
                    }
                    var frames = doc.querySelectorAll('iframe');
                    for (var j = 0; j < frames.length; j++) {
                      try {
                        var fw = frames[j].contentWindow;
                        var fd = frames[j].contentDocument || (fw && fw.document);
                        if (fd && applyCmd(fd, fw)) handled = true;
                      } catch(e) {}
                    }
                    return handled;
                  }
                  applyCmd(document, window);
                })();
            """.trimIndent()
            runCatching {
                webViewRef?.post {
                    if (!isDestroyed.get()) {
                        runCatching { webViewRef?.evaluateJavascript(js, null) }
                    }
                }
            }
        }
        onDispose {
            onRegisterCommandHandler(null)
            isDestroyed.set(true)
            val wv = webViewRef
            webViewRef = null
            runCatching {
                wv?.apply {
                    (parent as? FrameLayout)?.removeView(this)
                    stopLoading()
                    removeJavascriptInterface("LumTvBridge")
                    loadUrl("about:blank")
                    onPause()
                    removeAllViews()
                    destroy()
                }
            }
        }
    }

    // Release any lingering gesture touch-hold when entering PiP without resetting user playback speed
    LaunchedEffect(isInPipMode) {
        if (isInPipMode && !isDestroyed.get()) {
            runCatching {
                webViewRef?.evaluateJavascript(
                    """
                    (function(){
                      window.dispatchEvent(new Event('touchend'));
                      window.dispatchEvent(new Event('pointerup'));
                      window.dispatchEvent(new Event('mouseup'));
                    })();
                    """.trimIndent(),
                    null
                )
            }
        }
    }

    Box(modifier = modifier.background(Color.Black)) {
        AndroidView(
            factory = { ctx ->
                val container = FrameLayout(ctx).apply {
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                    setBackgroundColor(android.graphics.Color.BLACK)
                }
                runCatching {
                    val createdWebView = WebView(ctx).apply {
                        webViewRef = this
                        layoutParams = FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                        setBackgroundColor(android.graphics.Color.BLACK)
                        isLongClickable = false
                        setOnLongClickListener { true }
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                            setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, true)
                        }
                        runCatching {
                            CookieManager.getInstance().setAcceptCookie(true)
                            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                        }
                        settings.apply {
                            javaScriptEnabled = true
                            domStorageEnabled = true
                            mediaPlaybackRequiresUserGesture = false
                            javaScriptCanOpenWindowsAutomatically = false
                            setSupportMultipleWindows(false)
                            loadWithOverviewMode = true
                            useWideViewPort = true
                            cacheMode = WebSettings.LOAD_DEFAULT
                            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                            userAgentString = NxshaNetworkConfig.DEFAULT_USER_AGENT
                        }
                        setDownloadListener { _, _, _, _, _ ->
                            if (!isDestroyed.get()) {
                                post { latestOnDownloadRequested() }
                            }
                        }
                        addJavascriptInterface(
                            object {
                                @android.webkit.JavascriptInterface
                                fun onMediaPlayState(playing: Boolean) {
                                    if (!isDestroyed.get()) {
                                        post { latestOnPlayingChanged(playing) }
                                    }
                                }

                                @android.webkit.JavascriptInterface
                                fun onMediaTimeUpdate(posMs: Long, durMs: Long) {
                                    if (!isDestroyed.get()) {
                                        post { latestOnTimeUpdate(posMs, durMs) }
                                    }
                                }

                                @android.webkit.JavascriptInterface
                                fun onVideoSizeChanged(width: Int, height: Int) {
                                    if (!isDestroyed.get() && width > 0 && height > 0) {
                                        post { latestOnVideoSizeChanged(width, height) }
                                    }
                                }

                                @android.webkit.JavascriptInterface
                                fun onAudioState(muted: Boolean, activeTrack: String, trackCount: Int) {
                                    if (!isDestroyed.get()) {
                                        post { latestOnAudioDiagnostics(muted, activeTrack, trackCount) }
                                    }
                                }

                                @android.webkit.JavascriptInterface
                                fun onDetectedQualityLevels(heightsCsv: String, activeHeight: Int, bitrateKbps: Int) {
                                    if (!isDestroyed.get()) {
                                        val parsed = heightsCsv.split(',')
                                            .mapNotNull { it.trim().toIntOrNull() }
                                            .filter { it > 0 }
                                            .distinct()
                                            .sorted()
                                        post {
                                            latestOnDetectedQualityLevels(parsed, activeHeight.coerceAtLeast(0), bitrateKbps.coerceAtLeast(0))
                                        }
                                    }
                                }

                                @android.webkit.JavascriptInterface
                                fun onDetectedAudioTracks(payload: String, activeIndex: Int) {
                                    if (!isDestroyed.get()) {
                                        val parsed = payload.split("||")
                                            .mapNotNull { entry ->
                                                val idx = entry.substringBefore("::", "").toIntOrNull() ?: return@mapNotNull null
                                                val lbl = entry.substringAfter("::", "").trim()
                                                if (lbl.isNotBlank()) idx to lbl else null
                                            }
                                        if (parsed.isNotEmpty()) {
                                            post { latestOnDetectedAudioTracks(parsed, activeIndex) }
                                        }
                                    }
                                }

                                @android.webkit.JavascriptInterface
                                fun onVideoDetected() {
                                    if (!isDestroyed.get()) {
                                        post {
                                            latestOnVideoDetected()
                                            latestOnLoadingChanged(false)
                                        }
                                    }
                                }

                                @android.webkit.JavascriptInterface
                                fun onMediaError(message: String) {
                                    if (!isDestroyed.get()) {
                                        post { latestOnError(message.ifBlank { "Stream failed · Switching server..." }) }
                                    }
                                }
                            },
                            "LumTvBridge"
                        )
                        webChromeClient = object : WebChromeClient() {
                            override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                                customFullscreenView = view
                                customViewCallback = callback
                            }

                            override fun onHideCustomView() {
                                customFullscreenView = null
                                customViewCallback?.onCustomViewHidden()
                                customViewCallback = null
                            }
                        }
                        webViewClient = object : WebViewClient() {
                            override fun shouldInterceptRequest(
                                view: WebView?,
                                request: WebResourceRequest?
                            ): WebResourceResponse? {
                                if (isDestroyed.get()) return null
                                val reqUrl = request?.url?.toString().orEmpty()
                                if (reqUrl.isBlank()) return null
                                val lowerReq = reqUrl.lowercase()
                                // Block third-party ad/tracker/miner scripts that bloat or crash the Chromium renderer process
                                if (lowerReq.contains("ouijarapper.com") ||
                                    lowerReq.contains("disable-devtool") ||
                                    lowerReq.contains("histats.com") ||
                                    lowerReq.contains("popads.") ||
                                    lowerReq.contains("acscdn.com") ||
                                    lowerReq.contains("doubleclick.net") ||
                                    lowerReq.contains("googlesyndication.com") ||
                                    lowerReq.contains("adsco.re") ||
                                    lowerReq.contains("propellerads") ||
                                    lowerReq.contains("adsterra") ||
                                    lowerReq.contains("exoclick") ||
                                    lowerReq.contains("juicyads") ||
                                    lowerReq.contains("clickadu") ||
                                    lowerReq.contains("hilltopads") ||
                                    lowerReq.contains("trafficjunky") ||
                                    lowerReq.contains("mc.yandex.ru") ||
                                    lowerReq.contains("clarity.ms") ||
                                    lowerReq.contains("scorecardresearch.com") ||
                                    lowerReq.contains("outbrain.com") ||
                                    lowerReq.contains("taboola.com") ||
                                    lowerReq.contains("mgid.com")
                                ) {
                                    return WebResourceResponse(
                                        "text/javascript",
                                        "UTF-8",
                                        java.io.ByteArrayInputStream(ByteArray(0))
                                    )
                                }
                                // Strict Nxsha compliance: never scrape or extract direct media URLs from Nxsha embeds
                                val lowerCurrentEmbed = latestEmbedUrl.lowercase()
                                if (lowerCurrentEmbed.contains("nxsha.space")) {
                                    return null
                                }
                                if (!EmbedStreamExtractor.isLikelyMediaUrl(reqUrl)) return null
                                post {
                                    if (!isDestroyed.get()) {
                                        latestOnVideoDetected()
                                        latestOnLoadingChanged(false)
                                    }
                                }
                                if (!inspectedMediaUrls.add(reqUrl)) return null

                                val currentEmbed = latestEmbedUrl
                                val currentSrvId = latestServerId
                                val hdrs = EmbedStreamExtractor.buildCaptureHeaders(
                                    mediaUrl = reqUrl,
                                    embedUrl = currentEmbed,
                                    requestHeaders = request?.requestHeaders.orEmpty()
                                )
                                captureScope.launch(Dispatchers.IO) {
                                    if (isDestroyed.get()) return@launch
                                    val verified = EmbedStreamExtractor.verifyStreamCandidate(
                                        client = verifyHttpClient,
                                        url = reqUrl,
                                        headers = hdrs,
                                        sourceEmbedUrl = currentEmbed,
                                        sourceServerId = currentSrvId
                                    )
                                    if (verified != null && !isDestroyed.get()) {
                                        post {
                                            if (!isDestroyed.get()) {
                                                latestOnStreamCaptured(verified)
                                            }
                                        }
                                    }
                                }
                                return null
                            }

                            override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                                super.onPageStarted(view, url, favicon)
                                if (isDestroyed.get()) return
                                // Early hook captures closure-scoped Hls.js instances so Nxsha live audio tracks & quality levels sync reliably
                                runCatching {
                                    view?.evaluateJavascript(
                                        """
                                        (function(){
                                          if (window.__lumEarlyHooksInstalled) return;
                                          window.__lumEarlyHooksInstalled = true;
                                          window.__lumHlsInstances = window.__lumHlsInstances || [];
                                          function wrapHlsCtor(orig) {
                                            if (!orig || orig.__lumWrapped) return orig;
                                            var Wrapped = function() {
                                              var inst = new (Function.prototype.bind.apply(orig, [null].concat(Array.prototype.slice.call(arguments))))();
                                              try {
                                                if (window.__lumHlsInstances.indexOf(inst) === -1) window.__lumHlsInstances.push(inst);
                                                window.__lumLastHls = inst;
                                              } catch(e) {}
                                              return inst;
                                            };
                                            Wrapped.prototype = orig.prototype;
                                            try { Object.keys(orig).forEach(function(k){ Wrapped[k] = orig[k]; }); } catch(e) {}
                                            Wrapped.__lumWrapped = true;
                                            return Wrapped;
                                          }
                                          var _hlsVal = window.Hls ? wrapHlsCtor(window.Hls) : undefined;
                                          try {
                                            Object.defineProperty(window, 'Hls', {
                                              configurable: true,
                                              get: function() { return _hlsVal; },
                                              set: function(v) { _hlsVal = wrapHlsCtor(v); }
                                            });
                                          } catch(e) {}
                                        })();
                                        """.trimIndent(),
                                        null
                                    )
                                }
                            }

                            override fun onPageFinished(view: WebView?, url: String?) {
                                if (isDestroyed.get()) return
                                post {
                                    if (!isDestroyed.get()) {
                                        latestOnLoadingChanged(false)
                                    }
                                }
                                val resumeSec = latestResumeSeconds
                                val targetLangJs = latestAudioLang.replace("'", "")
                                val origLangJs = latestOriginalAudioLang.replace("'", "")
                                val targetHeightJs = latestResHeight
                                val autoAudioJs = if (autoAudioSelectionEnabled) "true" else "false"
                                val autoQualityJs = if (latestIsAutoQuality) "true" else "false"
                                runCatching {
                                    view?.evaluateJavascript(
                                        """
                                        (function(){
                                          var appliedResume = false;
                                          var softErrorReported = false;
                                          var clickedPlayOverlay = false;
                                          var targetResumeSec = $resumeSec;
                                          var preferredLang = '$targetLangJs'.toLowerCase();
                                          var originalLang = '$origLangJs'.toLowerCase();
                                          var autoSelectAudio = $autoAudioJs;
                                          var autoQualityMode = $autoQualityJs;
                                          var targetHeight = $targetHeightJs;

                                          function rankHeight480Plus(h, t) {
                                            var effT = (t && t >= 480) ? t : 480;
                                            if (h <= 0) return 999999;
                                            if (h >= 480 || effT < 480) return Math.abs(h - effT);
                                            return 10000 + (480 - h);
                                          }

                                          function checkSoftError(doc) {
                                            if (!doc || softErrorReported) return false;
                                            try {
                                              var vids = doc.querySelectorAll('video');
                                              for (var vi = 0; vi < vids.length; vi++) {
                                                var ve = vids[vi];
                                                if (ve && (ve.readyState >= 1 || ve.currentTime > 0 || ve.videoWidth > 0)) {
                                                  return false;
                                                }
                                              }
                                              var txt = (doc.body && doc.body.innerText ? doc.body.innerText : '').toLowerCase();
                                              var phrases = [
                                                "couldn't find this content",
                                                "could not find this content",
                                                "we couldn't find",
                                                "content not found",
                                                "media not found",
                                                "video not found",
                                                "file not found",
                                                "check back another time",
                                                "this media is unavailable",
                                                "no sources found",
                                                "no stream found",
                                                "stream unavailable",
                                                "source unavailable",
                                                "failed to load",
                                                "unable to load",
                                                "server error",
                                                "playback error",
                                                "try another server",
                                                "error 404",
                                                "404 not found",
                                                "502 bad gateway",
                                                "504 gateway",
                                                "sorry, you have been blocked",
                                                "you have been blocked",
                                                "unable to access",
                                                "attention required! | cloudflare",
                                                "cloudflare ray id",
                                                "access denied",
                                                "403 forbidden"
                                              ];
                                              for (var p = 0; p < phrases.length; p++) {
                                                if (txt.indexOf(phrases[p]) !== -1) {
                                                  softErrorReported = true;
                                                  if (window.LumTvBridge) {
                                                    window.LumTvBridge.onMediaError('Content not found on this mirror · Switching server...');
                                                  }
                                                  return true;
                                                }
                                              }
                                            } catch(e) {}
                                            return false;
                                          }

                                          function isSubtitleLike(text) {
                                            return /\b(sub|subs|subtitle|subtitles|caption|captions|cc|sdh|vtt|srt)\b/i.test(text || '');
                                          }

                                          function matchesLangToken(hay, lang) {
                                            if (!hay || isSubtitleLike(hay)) return false;
                                            if (lang === 'hi') {
                                              return /\b(hi|hin|hnd|hindi)\b/i.test(hay) || hay.indexOf('हिन्दी') !== -1 || hay.indexOf('हिंदी') !== -1;
                                            }
                                            if (lang === 'en') {
                                              return /\b(en|eng|english)\b/i.test(hay);
                                            }
                                            if (!lang || lang === 'default') return false;
                                            var escaped = lang.replace(/[.*+?^${'$'}{}()|[\]\\]/g, '\\${'$'}&');
                                            return new RegExp('\\b' + escaped + '\\b', 'i').test(hay);
                                          }

                                          function pickAudioFromList(tracks, pref) {
                                            if (!tracks || tracks.length === 0) return -1;
                                            var cascade = [];
                                            if (pref === 'en') {
                                              cascade = ['en', 'hi'];
                                            } else if (pref === 'default' || pref === 'orig' || pref === 'original') {
                                              if (originalLang) cascade.push(originalLang);
                                              for (var ot = 0; ot < tracks.length; ot++) {
                                                var oHay = ((tracks[ot].language || tracks[ot].lang || '') + ' ' + (tracks[ot].label || tracks[ot].name || '')).toLowerCase();
                                                if (!isSubtitleLike(oHay) && !matchesLangToken(oHay, 'hi') && !matchesLangToken(oHay, 'en')) {
                                                  return ot;
                                                }
                                              }
                                              cascade.push('hi');
                                              cascade.push('en');
                                            } else if (pref && pref !== 'hi') {
                                              cascade = [pref, 'hi', 'en'];
                                            } else {
                                              cascade = ['hi', 'en'];
                                            }
                                            if (originalLang && cascade.indexOf(originalLang) === -1) {
                                              cascade.push(originalLang);
                                            }
                                            for (var c = 0; c < cascade.length; c++) {
                                              var targetLang = cascade[c];
                                              for (var t = 0; t < tracks.length; t++) {
                                                var tr = tracks[t];
                                                var hay = ((tr.language || tr.lang || '') + ' ' + (tr.label || tr.name || '')).toLowerCase();
                                                if (matchesLangToken(hay, targetLang)) return t;
                                              }
                                            }
                                            for (var fb = 0; fb < tracks.length; fb++) {
                                              var fbHay = ((tracks[fb].language || tracks[fb].lang || '') + ' ' + (tracks[fb].label || tracks[fb].name || '')).toLowerCase();
                                              if (!isSubtitleLike(fbHay)) return fb;
                                            }
                                            return 0;
                                          }

                                          function emitAudioTrackPayload(tracks, activeIdx) {
                                            if (!window.LumTvBridge || !tracks || tracks.length === 0) return;
                                            var parts = [];
                                            for (var ti = 0; ti < tracks.length; ti++) {
                                              var lbl = (tracks[ti].name || tracks[ti].label || tracks[ti].language || tracks[ti].lang || ('Track ' + (ti + 1))).trim();
                                              if (isSubtitleLike(lbl)) continue;
                                              lbl = lbl.replace(/\|\|/g, ' ').replace(/::/g, ' ');
                                              parts.push(ti + '::' + lbl);
                                            }
                                            if (parts.length > 0) {
                                              try { window.LumTvBridge.onDetectedAudioTracks(parts.join('||'), activeIdx); } catch(e) {}
                                            }
                                          }

                                          function enforcePlayerApis(win) {
                                            try {
                                              if (win && typeof win.jwplayer === 'function') {
                                                var jw = win.jwplayer();
                                                if (jw) {
                                                  if (jw.on && !jw.__lumErrBound) {
                                                    jw.__lumErrBound = true;
                                                    var onJwErr = function() {
                                                      if (!softErrorReported && window.LumTvBridge) {
                                                        softErrorReported = true;
                                                        window.LumTvBridge.onMediaError('Stream source error · Auto-switching server...');
                                                      }
                                                    };
                                                    jw.on('error', onJwErr);
                                                    jw.on('setupError', onJwErr);
                                                  }
                                                  if (jw.setMute) jw.setMute(false);
                                                  if (jw.setVolume && (!jw.getVolume || jw.getVolume() === 0)) jw.setVolume(100);
                                                  if (jw.getAudioTracks) {
                                                    var jwTracks = jw.getAudioTracks();
                                                    if (jwTracks && jwTracks.length > 0) {
                                                      if (autoSelectAudio && !window.__lumManualAudio && jw.setCurrentAudioTrack) {
                                                        var bestA = pickAudioFromList(jwTracks, preferredLang);
                                                        if (bestA >= 0 && jw.getCurrentAudioTrack() !== bestA) jw.setCurrentAudioTrack(bestA);
                                                      }
                                                      var curJwA = jw.getCurrentAudioTrack ? jw.getCurrentAudioTrack() : 0;
                                                      emitAudioTrackPayload(jwTracks, curJwA);
                                                    }
                                                  }
                                                  if (jw.getQualityLevels) {
                                                    var qLevels = jw.getQualityLevels();
                                                    if (qLevels && qLevels.length > 0) {
                                                      if (window.LumTvBridge) {
                                                        try { window.LumTvBridge.onVideoDetected(); } catch(e) {}
                                                      }
                                                      var heightsArr = [];
                                                      var bestQ = -1, bestDiff = 999999;
                                                      var start480Q = -1, start480QDiff = 999999;
                                                      var autoIdx = -1;
                                                      for (var q = 0; q < qLevels.length; q++) {
                                                        var lblQ = (qLevels[q].label || '').toLowerCase();
                                                        if (lblQ.indexOf('auto') !== -1) autoIdx = q;
                                                        var h = parseInt(qLevels[q].height || (qLevels[q].label || '').replace(/[^0-9]/g, ''), 10) || 0;
                                                        if (h > 0) {
                                                          heightsArr.push(h);
                                                          var qRank = rankHeight480Plus(h, targetHeight);
                                                          if (qRank < bestDiff) { bestDiff = qRank; bestQ = q; }
                                                          var q480Rank = rankHeight480Plus(h, 480);
                                                          if (q480Rank < start480QDiff) { start480QDiff = q480Rank; start480Q = q; }
                                                        }
                                                      }
                                                      var curQ = jw.getCurrentQuality ? jw.getCurrentQuality() : -1;
                                                      var curH = (curQ >= 0 && curQ < qLevels.length) ? (parseInt(qLevels[curQ].height || (qLevels[curQ].label || '').replace(/[^0-9]/g, ''), 10) || 0) : 0;
                                                      if (!window.__lumManualQuality && jw.setCurrentQuality) {
                                                        if (autoQualityMode) {
                                                          if (curH > 0 && curH < 480 && start480Q >= 0) {
                                                            jw.setCurrentQuality(start480Q);
                                                            curQ = start480Q;
                                                            curH = parseInt(qLevels[curQ].height || (qLevels[curQ].label || '').replace(/[^0-9]/g, ''), 10) || 480;
                                                          } else if (autoIdx >= 0 && !jw.__lumAutoApplied) {
                                                            jw.__lumAutoApplied = true;
                                                            jw.setCurrentQuality(autoIdx);
                                                          }
                                                        } else if (bestQ >= 0 && curQ !== bestQ) {
                                                          jw.setCurrentQuality(bestQ);
                                                          curQ = bestQ;
                                                          curH = parseInt(qLevels[curQ].height || (qLevels[curQ].label || '').replace(/[^0-9]/g, ''), 10) || 0;
                                                        }
                                                      }
                                                      var curKbps = (curQ >= 0 && curQ < qLevels.length && qLevels[curQ].bitrate) ? Math.floor(qLevels[curQ].bitrate / 1000) : 0;
                                                      if (window.LumTvBridge && heightsArr.length > 0) {
                                                        window.LumTvBridge.onDetectedQualityLevels(heightsArr.join(','), curH, curKbps);
                                                      }
                                                    }
                                                  }
                                                }
                                              }
                                            } catch(e) {}
                                            try {
                                              var allHls = [];
                                              if (win && win.__lumHlsInstances && win.__lumHlsInstances.length) {
                                                for (var ai = 0; ai < win.__lumHlsInstances.length; ai++) allHls.push(win.__lumHlsInstances[ai]);
                                              }
                                              var directHls = win && (win.hls || win.HlsPlayer || win._hls || win.__lumLastHls);
                                              if (directHls && allHls.indexOf(directHls) === -1) allHls.push(directHls);
                                              for (var hi = 0; hi < allHls.length; hi++) {
                                                var hlsInst = allHls[hi];
                                                if (!hlsInst) continue;
                                                if (hlsInst.on && !hlsInst.__lumErrBound) {
                                                  hlsInst.__lumErrBound = true;
                                                  hlsInst.on('hlsError', function(evName, data) {
                                                    if (data && data.fatal) {
                                                      if (data.type === 'mediaError' && !hlsInst.__lumRecoveredMedia && hlsInst.recoverMediaError) {
                                                        hlsInst.__lumRecoveredMedia = true;
                                                        try { hlsInst.recoverMediaError(); return; } catch(e) {}
                                                      }
                                                      if (!softErrorReported && window.LumTvBridge) {
                                                        softErrorReported = true;
                                                        window.LumTvBridge.onMediaError('HLS stream error · Auto-switching server...');
                                                      }
                                                    }
                                                  });
                                                }
                                                if (hlsInst.audioTracks && hlsInst.audioTracks.length > 0) {
                                                  if (autoSelectAudio && !window.__lumManualAudio) {
                                                    var bestHlsA = pickAudioFromList(hlsInst.audioTracks, preferredLang);
                                                    if (bestHlsA >= 0 && hlsInst.audioTrack !== bestHlsA) hlsInst.audioTrack = bestHlsA;
                                                  }
                                                  emitAudioTrackPayload(hlsInst.audioTracks, hlsInst.audioTrack);
                                                }
                                                if (hlsInst.levels && hlsInst.levels.length > 0) {
                                                  if (window.LumTvBridge) {
                                                    try { window.LumTvBridge.onVideoDetected(); } catch(e) {}
                                                  }
                                                  var hArr = [];
                                                  var bestL = -1, bestLDiff = 999999;
                                                  var start480L = -1, start480Rank = 999999;
                                                  for (var l = 0; l < hlsInst.levels.length; l++) {
                                                    var lh = hlsInst.levels[l].height || 0;
                                                    if (lh > 0) {
                                                      hArr.push(lh);
                                                      var lRank = rankHeight480Plus(lh, targetHeight);
                                                      if (lRank < bestLDiff) { bestLDiff = lRank; bestL = l; }
                                                      var rRank = rankHeight480Plus(lh, 480);
                                                      if (rRank < start480Rank) { start480Rank = rRank; start480L = l; }
                                                    }
                                                  }
                                                  var activeLvl = hlsInst.currentLevel >= 0 ? hlsInst.currentLevel : hlsInst.loadLevel;
                                                  var activeH = (activeLvl >= 0 && activeLvl < hlsInst.levels.length) ? (hlsInst.levels[activeLvl].height || 0) : 0;
                                                  if (!window.__lumManualQuality) {
                                                    if (autoQualityMode) {
                                                      if (!hlsInst.__lumAutoInit) {
                                                        hlsInst.__lumAutoInit = true;
                                                        hlsInst.autoLevelCapping = -1;
                                                        if (start480L >= 0) hlsInst.startLevel = start480L;
                                                        hlsInst.currentLevel = -1;
                                                        hlsInst.nextLevel = -1;
                                                      } else if (activeH > 0 && activeH < 480 && start480L >= 0 && hlsInst.levels[start480L].height >= 480) {
                                                        hlsInst.nextLevel = start480L;
                                                        hlsInst.currentLevel = start480L;
                                                        activeLvl = start480L;
                                                        activeH = hlsInst.levels[start480L].height || 480;
                                                      }
                                                    } else if (bestL >= 0 && hlsInst.currentLevel !== bestL && targetHeight > 0) {
                                                      hlsInst.currentLevel = bestL;
                                                      hlsInst.nextLevel = bestL;
                                                      activeLvl = bestL;
                                                      activeH = hlsInst.levels[bestL].height || 0;
                                                    }
                                                  }
                                                  var activeKbps = (activeLvl >= 0 && activeLvl < hlsInst.levels.length && hlsInst.levels[activeLvl].bitrate) ? Math.floor(hlsInst.levels[activeLvl].bitrate / 1000) : 0;
                                                  if (window.LumTvBridge && hArr.length > 0) {
                                                    window.LumTvBridge.onDetectedQualityLevels(hArr.join(','), activeH, activeKbps);
                                                  }
                                                }
                                              }
                                            } catch(e) {}
                                            try {
                                              if (win && typeof win.videojs === 'function' && win.videojs.getAllPlayers) {
                                                var vjsList = win.videojs.getAllPlayers();
                                                for (var vj = 0; vj < vjsList.length; vj++) {
                                                  var vpA = vjsList[vj].audioTracks && vjsList[vj].audioTracks();
                                                  if (vpA && vpA.length > 0) {
                                                    if (autoSelectAudio && !window.__lumManualAudio) {
                                                      var bestVjsA = pickAudioFromList(vpA, preferredLang);
                                                      if (bestVjsA >= 0) {
                                                        for (var vaSet = 0; vaSet < vpA.length; vaSet++) {
                                                          vpA[vaSet].enabled = (vaSet === bestVjsA);
                                                        }
                                                      }
                                                    }
                                                    var vAct = 0;
                                                    for (var va = 0; va < vpA.length; va++) { if (vpA[va].enabled) { vAct = va; break; } }
                                                    emitAudioTrackPayload(vpA, vAct);
                                                  }
                                                  var vpQ = vjsList[vj].qualityLevels && vjsList[vj].qualityLevels();
                                                  if (vpQ && vpQ.length > 0) {
                                                    var vHeights = [];
                                                    var vSelH = 0;
                                                    var has480PlusVjs = false;
                                                    var bestVjsIdx = -1, bestVjsRank = 999999;
                                                    for (var vqi = 0; vqi < vpQ.length; vqi++) {
                                                      var vh = vpQ[vqi].height || 0;
                                                      if (vh > 0) {
                                                        vHeights.push(vh);
                                                        if (vh >= 480) has480PlusVjs = true;
                                                        var vrk = rankHeight480Plus(vh, targetHeight);
                                                        if (vrk < bestVjsRank) { bestVjsRank = vrk; bestVjsIdx = vqi; }
                                                        if (vpQ[vqi].enabled) vSelH = vh;
                                                      }
                                                    }
                                                    if (!window.__lumManualQuality) {
                                                      if (autoQualityMode && has480PlusVjs) {
                                                        for (var vqi2 = 0; vqi2 < vpQ.length; vqi2++) {
                                                          var vh3 = vpQ[vqi2].height || 0;
                                                          if (vh3 > 0) vpQ[vqi2].enabled = (vh3 >= 480);
                                                        }
                                                      } else if (!autoQualityMode && bestVjsIdx >= 0) {
                                                        for (var vqi3 = 0; vqi3 < vpQ.length; vqi3++) {
                                                          vpQ[vqi3].enabled = (vqi3 === bestVjsIdx);
                                                        }
                                                        vSelH = vpQ[bestVjsIdx].height || vSelH;
                                                      }
                                                    }
                                                    if (window.LumTvBridge && vHeights.length > 0) {
                                                      window.LumTvBridge.onDetectedQualityLevels(vHeights.join(','), vSelH, 0);
                                                    }
                                                  }
                                                }
                                              }
                                            } catch(e) {}
                                          }

                                          function seekAndHookVideos(doc, win) {
                                            if (!doc) return;
                                            if (checkSoftError(doc)) return;
                                            enforcePlayerApis(win);
                                            var vids = doc.querySelectorAll('video');
                                            if (vids.length === 0 && !clickedPlayOverlay) {
                                              try {
                                                var playBtns = doc.querySelectorAll('button[aria-label*="Play"],button[title*="Play"],.jw-display-icon-container,.vjs-big-play-button,.plyr__control--overlaid,.play-btn,#play');
                                                for (var pb = 0; pb < Math.min(playBtns.length, 2); pb++) {
                                                  clickedPlayOverlay = true;
                                                  playBtns[pb].click();
                                                }
                                              } catch(e) {}
                                            }
                                            for (var i = 0; i < vids.length; i++) {
                                              var v = vids[i];
                                              // ALWAYS unmute video & ensure full volume so playback is NEVER silent by default
                                              try {
                                                if (v.muted) v.muted = false;
                                                if (v.volume < 0.9) v.volume = 1.0;
                                                if (v.paused && v.readyState >= 2) { v.play().catch(function(){}); }
                                              } catch(e) {}

                                              if (!v.__lumResumeApplied && targetResumeSec > 3 && v.readyState >= 1) {
                                                try {
                                                  if (Math.abs((v.currentTime || 0) - targetResumeSec) > 3) {
                                                    v.currentTime = targetResumeSec;
                                                  }
                                                  if (Math.abs((v.currentTime || 0) - targetResumeSec) <= 4) {
                                                    v.__lumResumeApplied = true;
                                                    appliedResume = true;
                                                  }
                                                } catch(e) {}
                                                try {
                                                  if (win && typeof win.jwplayer === 'function') {
                                                    var jwr = win.jwplayer();
                                                    if (jwr && jwr.seek && !jwr.__lumResumeApplied) {
                                                      jwr.seek(targetResumeSec);
                                                      jwr.__lumResumeApplied = true;
                                                    }
                                                  }
                                                } catch(e) {}
                                              }

                                              var activeTrackLabel = '';
                                              var trackCount = 0;
                                              var activeTrackIdx = -1;
                                              try {
                                                if (v.audioTracks && v.audioTracks.length > 0) {
                                                  trackCount = v.audioTracks.length;
                                                  if (!window.__lumManualAudio) {
                                                    var bestIdx = pickAudioFromList(v.audioTracks, preferredLang);
                                                    if (bestIdx >= 0) {
                                                      for (var t = 0; t < v.audioTracks.length; t++) {
                                                        v.audioTracks[t].enabled = (t === bestIdx);
                                                      }
                                                      activeTrackIdx = bestIdx;
                                                      activeTrackLabel = (v.audioTracks[bestIdx].label || v.audioTracks[bestIdx].language || '').trim();
                                                    }
                                                  }
                                                  if (activeTrackIdx < 0) {
                                                    for (var t2 = 0; t2 < v.audioTracks.length; t2++) {
                                                      if (v.audioTracks[t2].enabled) {
                                                        activeTrackIdx = t2;
                                                        activeTrackLabel = (v.audioTracks[t2].label || v.audioTracks[t2].language || '').trim();
                                                        break;
                                                      }
                                                    }
                                                  }
                                                  emitAudioTrackPayload(v.audioTracks, activeTrackIdx);
                                                }
                                              } catch(e) {}

                                              if (window.LumTvBridge) {
                                                try {
                                                  window.LumTvBridge.onAudioState(Boolean(v.muted || v.volume < 0.05), activeTrackLabel, trackCount);
                                                } catch(e) {}
                                              }

                                              if (!v.__lumHooked) {
                                                v.__lumHooked = true;
                                                var reportSize = function(el) {
                                                  if (window.LumTvBridge && el && el.videoWidth > 0 && el.videoHeight > 0) {
                                                    window.LumTvBridge.onVideoSizeChanged(el.videoWidth, el.videoHeight);
                                                  }
                                                };
                                                var tryApplyResume = function(el) {
                                                  if (!el || el.__lumResumeApplied || targetResumeSec <= 3) return;
                                                  try {
                                                    if (Math.abs((el.currentTime || 0) - targetResumeSec) > 3) {
                                                      el.currentTime = targetResumeSec;
                                                    }
                                                    if (Math.abs((el.currentTime || 0) - targetResumeSec) <= 4) {
                                                      el.__lumResumeApplied = true;
                                                      appliedResume = true;
                                                    }
                                                  } catch(e) {}
                                                };
                                                reportSize(v);
                                                v.addEventListener('loadedmetadata', function(ev) {
                                                  try { ev.target.muted = false; ev.target.volume = 1.0; } catch(e) {}
                                                  reportSize(ev.target);
                                                  tryApplyResume(ev.target);
                                                });
                                                v.addEventListener('canplay', function(ev) {
                                                  tryApplyResume(ev.target);
                                                });
                                                v.addEventListener('playing', function(ev) {
                                                  try { ev.target.muted = false; ev.target.volume = 1.0; } catch(e) {}
                                                  reportSize(ev.target);
                                                  tryApplyResume(ev.target);
                                                  if (window.LumTvBridge) {
                                                    window.LumTvBridge.onAudioState(Boolean(ev.target.muted || ev.target.volume < 0.05), activeTrackLabel, trackCount);
                                                  }
                                                });
                                                v.addEventListener('resize', function(ev) {
                                                  reportSize(ev.target);
                                                });
                                                v.addEventListener('volumechange', function(ev) {
                                                  if (window.LumTvBridge) {
                                                    window.LumTvBridge.onAudioState(Boolean(ev.target.muted || ev.target.volume < 0.05), activeTrackLabel, trackCount);
                                                  }
                                                });
                                                v.addEventListener('error', function() {
                                                  if (window.LumTvBridge) {
                                                    window.LumTvBridge.onMediaError('Stream source error · Auto-switching server...');
                                                  }
                                                });
                                                v.addEventListener('timeupdate', function(ev) {
                                                  if (window.LumTvBridge) {
                                                    var cur = Math.floor((ev.target.currentTime || 0) * 1000);
                                                    var dur = Math.floor((ev.target.duration || 5400) * 1000);
                                                    if (!isFinite(dur) || dur <= 0) dur = 5400000;
                                                    window.LumTvBridge.onMediaTimeUpdate(cur, dur);
                                                  }
                                                });
                                              }
                                            }
                                            var frames = doc.querySelectorAll('iframe');
                                            for (var f = 0; f < frames.length; f++) {
                                              try {
                                                var fw = frames[f].contentWindow;
                                                var fd = frames[f].contentDocument || (fw && fw.document);
                                                if (fd) seekAndHookVideos(fd, fw);
                                              } catch(e) {}
                                            }
                                          }
                                          seekAndHookVideos(document, window);
                                          if (window.__lumInterval) { clearInterval(window.__lumInterval); }
                                          window.__lumInterval = setInterval(function(){ seekAndHookVideos(document, window); }, 1400);
                                          if (!document.__lumEventsBound) {
                                            document.__lumEventsBound = true;
                                            document.addEventListener('play', function(){ if(window.LumTvBridge) window.LumTvBridge.onMediaPlayState(true); }, true);
                                            document.addEventListener('playing', function(){ if(window.LumTvBridge) window.LumTvBridge.onMediaPlayState(true); }, true);
                                            document.addEventListener('pause', function(){ if(window.LumTvBridge) window.LumTvBridge.onMediaPlayState(false); }, true);
                                            document.addEventListener('ended', function(){ if(window.LumTvBridge) window.LumTvBridge.onMediaPlayState(false); }, true);
                                            document.addEventListener('contextmenu', function(e){ e.preventDefault(); }, true);
                                          }
                                        })();
                                        """.trimIndent(),
                                        null
                                    )
                                }
                            }

                            override fun shouldOverrideUrlLoading(
                                view: WebView?,
                                request: WebResourceRequest?
                            ): Boolean {
                                val host = request?.url?.host.orEmpty()
                                if (request?.isForMainFrame == false) return false
                                val currentEmbedHost = runCatching {
                                    (view?.url ?: embedUrl).toUri().host.orEmpty()
                                }.getOrDefault(activeHost)
                                return !PlaybackProvider.isTrustedMainFrameNavigation(host, currentEmbedHost)
                            }

                            override fun onReceivedError(
                                view: WebView?,
                                request: WebResourceRequest?,
                                error: WebResourceError?
                            ) {
                                if (!isDestroyed.get() && request?.isForMainFrame == true) {
                                    post {
                                        if (!isDestroyed.get()) {
                                            latestOnError(error?.description?.toString() ?: "Unable to connect to stream")
                                        }
                                    }
                                }
                            }

                            override fun onReceivedHttpError(
                                view: WebView?,
                                request: WebResourceRequest?,
                                errorResponse: WebResourceResponse?
                            ) {
                                val status = errorResponse?.statusCode ?: 0
                                if (!isDestroyed.get() && request?.isForMainFrame == true && status >= 400) {
                                    post {
                                        if (!isDestroyed.get()) {
                                            latestOnError("Server returned HTTP $status · Auto-switching...")
                                        }
                                    }
                                }
                            }

                            override fun onRenderProcessGone(
                                view: WebView?,
                                detail: RenderProcessGoneDetail?
                            ): Boolean {
                                isDestroyed.set(true)
                                webViewRef = null
                                runCatching {
                                    // Detach only from our owned FrameLayout container, never from Compose's AndroidViewHolder
                                    container.removeView(view)
                                    view?.destroy()
                                }
                                android.os.Handler(android.os.Looper.getMainLooper()).post {
                                    latestOnRenderProcessCrash("Player engine recovered · Switching server...")
                                }
                                return true
                            }
                        }
                        tag = "$embedUrl#$reloadNonce"
                        val initialHeaders = if (NxshaNetworkConfig.isNxshaHost(embedUrl)) {
                            NxshaNetworkConfig.defaultNxshaHeaders()
                        } else {
                            emptyMap()
                        }
                        if (initialHeaders.isNotEmpty()) {
                            loadUrl(embedUrl, initialHeaders)
                        } else {
                            loadUrl(embedUrl)
                        }
                    }
                    container.addView(createdWebView)
                }.onFailure { err ->
                    latestOnError("WebView unavailable (${err.localizedMessage ?: "system update"})")
                    container.addView(
                        TextView(ctx).apply {
                            text = ctx.getString(R.string.player_initializing_fallback)
                            setTextColor(android.graphics.Color.WHITE)
                        }
                    )
                }
                container
            },
            update = { view ->
                val webView = webViewRef ?: (view as? ViewGroup)?.getChildAt(0) as? WebView ?: return@AndroidView
                if (!isDestroyed.get()) {
                    val expectedTag = "$embedUrl#$reloadNonce"
                    if (webView.tag != expectedTag) {
                        webView.tag = expectedTag
                        latestOnLoadingChanged(true)
                        val reloadHeaders = if (NxshaNetworkConfig.isNxshaHost(embedUrl)) {
                            NxshaNetworkConfig.defaultNxshaHeaders()
                        } else {
                            emptyMap()
                        }
                        runCatching {
                            if (reloadHeaders.isNotEmpty()) {
                                webView.loadUrl(embedUrl, reloadHeaders)
                            } else {
                                webView.loadUrl(embedUrl)
                            }
                        }
                    }
                }
            },
            modifier = Modifier.fillMaxSize()
        )

        val fsView = customFullscreenView
        if (fsView != null) {
            AndroidView(
                factory = { ctx ->
                    FrameLayout(ctx).apply {
                        setBackgroundColor(android.graphics.Color.BLACK)
                        (fsView.parent as? ViewGroup)?.removeView(fsView)
                        addView(
                            fsView,
                            FrameLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT
                            )
                        )
                    }
                },
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

@OptIn(UnstableApi::class)
private fun extractVideoQualityOptions(
    tracks: Tracks,
    player: ExoPlayer,
    presetMode: String,
    durationMs: Long = 0L,
    runtimeMinutes: Int = 120
): List<TrackOption> {
    val hasManualOverride = player.trackSelectionParameters.overrides.values
        .any { it.type == C.TRACK_TYPE_VIDEO }
    val heightOptions = mutableListOf<TrackOption>()
    val seenHeights = mutableSetOf<Int>()
    tracks.groups.filter { it.type == C.TRACK_TYPE_VIDEO }.forEach { group ->
        for (i in 0 until group.length) {
            if (!group.isTrackSupported(i)) continue
            val format = group.getTrackFormat(i)
            val height = format.height
            if (height > 0 && seenHeights.add(height)) {
                val resCode = if (height >= 2160) "4K" else "${height}p"
                heightOptions.add(
                    TrackOption(
                        id = "v_$height",
                        label = resCode,
                        group = group.mediaTrackGroup,
                        trackIndex = i,
                        isSelected = hasManualOverride && group.isTrackSelected(i)
                    )
                )
            }
        }
    }
    val sortedHeights = heightOptions.sortedBy {
        val h = it.id.removePrefix("v_").toIntOrNull() ?: 0
        NetworkQualityAdvisor.resolutionLadderRank("${h}p")
    }
    if (sortedHeights.size <= 1) {
        return sortedHeights.map { it.copy(isSelected = true) }
    }
    return listOf(
        TrackOption(
            id = "auto_saver",
            label = "Auto (480p → 720p → 1080p+)",
            isSelected = !hasManualOverride
        )
    ) + sortedHeights
}

@OptIn(UnstableApi::class)
private fun extractSubtitleOptions(tracks: Tracks, player: ExoPlayer): List<TrackOption> {
    val disabled = player.trackSelectionParameters.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT)
    val result = mutableListOf(
        TrackOption(id = "off", label = "Off", isSelected = disabled)
    )
    var anySelected = false
    tracks.groups.filter { it.type == C.TRACK_TYPE_TEXT }.forEachIndexed { gIdx, group ->
        for (i in 0 until group.length) {
            if (!group.isTrackSupported(i)) continue
            val format = group.getTrackFormat(i)
            val langName = format.language?.let { code ->
                Locale.forLanguageTag(code).getDisplayLanguage(Locale.ENGLISH).ifBlank { code.uppercase() }
            }
            val label = listOfNotNull(format.label, langName)
                .distinct()
                .joinToString(" · ")
                .ifBlank { "Subtitle ${result.size}" }
            val selected = !disabled && group.isTrackSelected(i)
            if (selected) anySelected = true
            result.add(
                TrackOption(
                    id = "s_${gIdx}_$i",
                    label = label,
                    group = group.mediaTrackGroup,
                    trackIndex = i,
                    isSelected = selected
                )
            )
        }
    }
    if (!anySelected && result.isNotEmpty()) {
        result[0] = result[0].copy(isSelected = true)
    }
    return result
}

private fun formatDurationMs(ms: Long): String {
    if (ms <= 0L) return "--:--"
    val totalSeconds = (ms / 1000L).coerceAtLeast(0L)
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%02d:%02d", minutes, seconds)
    }
}

@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlayerDownloadOptionsSheet(
    media: MediaItem,
    seasonNumber: Int,
    episodeNumber: Int,
    episodeTitle: String,
    preferredAudioLang: String,
    preferredQualityCode: String,
    vegaActive: Boolean,
    smartVegaRecommendations: List<SmartVegaProviderRecommendation>,
    resolveVerifiedCandidates: (suspend (MediaItem, Int, Int, String) -> Pair<List<DownloadOption>, List<UnavailableSourceEntry>>)?,
    onActivateVegaProviderForDownload: (String, MediaItem, Int, Int, String, (List<DownloadOption>, List<UnavailableSourceEntry>) -> Unit) -> Unit,
    onSwitchToVegaForDownloads: () -> Unit,
    onStartDownload: (DownloadOption) -> Unit,
    onDismiss: () -> Unit
) {
    var isLoading by remember(media.mediaKey, seasonNumber, episodeNumber, preferredAudioLang, vegaActive) {
        mutableStateOf(vegaActive)
    }
    var activatingProviderId by remember(media.mediaKey, seasonNumber, episodeNumber) {
        mutableStateOf<String?>(null)
    }
    var resolvedOptions by remember(media.mediaKey, seasonNumber, episodeNumber, preferredAudioLang, vegaActive) {
        mutableStateOf<List<DownloadOption>>(emptyList())
    }

    LaunchedEffect(media.mediaKey, seasonNumber, episodeNumber, preferredAudioLang, vegaActive) {
        if (!vegaActive || resolveVerifiedCandidates == null) {
            isLoading = false
            return@LaunchedEffect
        }
        isLoading = true
        val pair = runCatching {
            resolveVerifiedCandidates(media, seasonNumber, episodeNumber, preferredAudioLang)
        }.getOrNull()
        resolvedOptions = pair?.first.orEmpty()
        isLoading = false
    }

    val sortedOptions = remember(resolvedOptions, preferredAudioLang, preferredQualityCode) {
        val prefCode = NxshaAudioPolicy.normalizeCode(preferredAudioLang)
        val isAutoPref = preferredQualityCode.isBlank() || preferredQualityCode.equals("auto", ignoreCase = true)
        val targetHeight = (NxshaResolutionPolicy.parseHeight(preferredQualityCode) ?: 0).takeIf { it > 0 } ?: 480
        resolvedOptions
            .filter { it.isAuthorizedDirect }
            .distinctBy { "${it.resolutionCode}|${it.providerRepoId}|${it.audioLabel}" }
            .sortedWith(
                compareBy<DownloadOption> { opt ->
                    val code = NxshaAudioPolicy.normalizeCode(opt.audioLabel)
                    if (prefCode != NxshaAudioPolicy.CODE_DEFAULT && code == prefCode) 0
                    else if (prefCode == NxshaAudioPolicy.CODE_HINDI && opt.audioLabel.contains("dual", ignoreCase = true)) 1
                    else 2
                }.thenBy { opt ->
                    val h = NxshaResolutionPolicy.parseHeight(opt.resolutionCode) ?: 0
                    if (isAutoPref || h <= 0) NxshaResolutionPolicy.rankNear480pOrMore(opt.resolutionCode)
                    else kotlin.math.abs(h - targetHeight)
                }
            )
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = DeepSurface,
        contentColor = TextPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = if (seasonNumber > 0 && episodeNumber > 0) {
                    "Download ${media.title} · S${seasonNumber}E${episodeNumber}"
                } else {
                    "Download ${media.title}"
                },
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = TextPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (episodeTitle.isNotBlank()) {
                Text(
                    text = episodeTitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (isLoading) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), color = LumGold, strokeWidth = 2.dp)
                    Text(
                        text = "Resolving verified download links...",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
            } else if (sortedOptions.isEmpty()) {
                Surface(
                    color = CardSurface,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, LumGold.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Rounded.Info, contentDescription = null, tint = LumGold, modifier = Modifier.size(18.dp))
                            Text(
                                text = if (!vegaActive) {
                                    "Nxsha is streaming-only. Pick a Vega or CloudStream provider below to fetch direct downloads:"
                                } else {
                                    "No direct downloads resolved from active providers. Try enabling one of these providers:"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = TextPrimary
                            )
                        }
                        if (smartVegaRecommendations.isNotEmpty()) {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                itemsIndexed(smartVegaRecommendations) { _, rec ->
                                    Surface(
                                        onClick = {
                                            if (activatingProviderId == null) {
                                                activatingProviderId = rec.providerId
                                                isLoading = true
                                                onActivateVegaProviderForDownload(
                                                    rec.providerId,
                                                    media,
                                                    seasonNumber,
                                                    episodeNumber,
                                                    preferredAudioLang
                                                ) { opts, _ ->
                                                    resolvedOptions = opts
                                                    activatingProviderId = null
                                                    isLoading = false
                                                }
                                            }
                                        },
                                        shape = RoundedCornerShape(12.dp),
                                        color = LumGold.copy(alpha = 0.16f),
                                        border = BorderStroke(1.dp, LumGold.copy(alpha = 0.55f)),
                                        modifier = Modifier.testTag("player_smart_vega_dl_${rec.providerId}")
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Icon(Icons.Rounded.Download, contentDescription = null, tint = LumGold, modifier = Modifier.size(14.dp))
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
                                colors = ButtonDefaults.buttonColors(containerColor = LumGold, contentColor = Color.White),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 46.dp)
                            ) {
                                Text("Enable Repositories", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    itemsIndexed(sortedOptions) { idx, opt ->
                        Surface(
                            onClick = { onStartDownload(opt) },
                            shape = RoundedCornerShape(12.dp),
                            color = CardSurface,
                            border = BorderStroke(1.dp, SubtleBorder),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("player_download_option_$idx")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "${opt.resolutionLabel} · ${opt.audioLabel.ifBlank { "Multi Audio" }}",
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                        color = TextPrimary
                                    )
                                    val sub = listOfNotNull(
                                        opt.providerRepoName.takeIf { it.isNotBlank() },
                                        opt.estimatedSizeLabel.takeIf { it.isNotBlank() }
                                    ).joinToString(" · ")
                                    if (sub.isNotBlank()) {
                                        Text(
                                            text = sub,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = LumYellow
                                        )
                                    }
                                }
                                Icon(
                                    imageVector = Icons.Rounded.Download,
                                    contentDescription = "Download ${opt.resolutionLabel}",
                                    tint = LumGold
                                )
                            }
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(14.dp))
        }
    }
}
