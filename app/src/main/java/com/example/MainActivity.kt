@file:OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)

package com.example

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Log
import androidx.annotation.StringRes
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import androidx.core.app.PictureInPictureModeChangedInfo
import androidx.core.content.ContextCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.util.Consumer
import androidx.credentials.CredentialManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.data.catalog.CatalogRepository
import com.example.data.download.DownloadRepository
import com.example.data.firebase.FirestoreUserLibraryRepository
import com.example.data.firebase.GuestUserLibraryRepository
import com.example.data.firebase.attemptAutoSignIn
import com.example.data.firebase.signOutGoogleAccount
import com.example.data.playback.ApiHubManager
import com.example.data.playback.NetworkQualityAdvisor
import com.example.data.playback.PlaybackManager
import com.example.data.playback.ProviderRegistry
import com.example.data.prefs.UserPreferencesRepository
import com.example.model.AuthSession
import com.example.model.DownloadState
import com.example.model.MediaItem
import com.example.model.PlayerLaunchRequest
import com.example.model.UserPreferences
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.DetailsScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.LibraryTab
import com.example.ui.screens.LumTvSplashIntroScreen
import com.example.ui.screens.ManageProvidersScreen
import com.example.ui.screens.MyListScreen
import com.example.ui.screens.PlayerScreen
import com.example.ui.screens.ProviderSettingsSheet
import com.example.ui.screens.SearchScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.CardSurface
import com.example.ui.theme.DeepSurface
import com.example.ui.theme.LumGold
import com.example.ui.theme.LumTvTheme
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.SubtleBorder
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.viewmodel.LumTvViewModel
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

enum class LumTvTab(
    val route: String,
    @param:StringRes val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
) {
    HOME("home", R.string.nav_home, Icons.Rounded.Home, Icons.Outlined.Home),
    SEARCH("search", R.string.nav_search, Icons.Rounded.Search, Icons.Outlined.Search),
    DOWNLOADS("downloads", R.string.nav_downloads, Icons.Rounded.DownloadDone, Icons.Outlined.Download),
    WATCHLIST("watchlist", R.string.nav_my_list, Icons.Rounded.Bookmark, Icons.Outlined.BookmarkBorder),
    SETTINGS("settings", R.string.nav_settings, Icons.Rounded.Settings, Icons.Outlined.Settings)
}

internal fun parseOpenTabExtra(intent: Intent?): LumTvTab? {
    val raw = intent?.getStringExtra("open_tab")?.trim()?.lowercase() ?: return null
    return when (raw) {
        "home" -> LumTvTab.HOME
        "search" -> LumTvTab.SEARCH
        "downloads" -> LumTvTab.DOWNLOADS
        "watchlist", "my_list" -> LumTvTab.WATCHLIST
        "settings" -> LumTvTab.SETTINGS
        else -> null
    }
}

private data class DetailsNavState(
    val media: MediaItem,
    val transitionKey: String
)

class MainActivity : ComponentActivity() {
    companion object {
        private val coilConfigured = java.util.concurrent.atomic.AtomicBoolean(false)
        private val crashLoggerInstalled = java.util.concurrent.atomic.AtomicBoolean(false)
    }

    var onUserLeaveHintCallback: (() -> Unit)? = null
    private var pendingRequestedTab by mutableStateOf<LumTvTab?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        pendingRequestedTab = parseOpenTabExtra(intent)
        installDelegatingCrashLogger()
        configureGlobalCoilImageLoader()
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT)
        )
        setContent {
            LumTvTheme {
                LumTvRoot(
                    activity = this,
                    requestedTab = pendingRequestedTab,
                    onConsumeRequestedTab = { pendingRequestedTab = null }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        parseOpenTabExtra(intent)?.let { target ->
            pendingRequestedTab = target
        }
    }

    private fun installDelegatingCrashLogger() {
        if (!crashLoggerInstalled.compareAndSet(false, true)) return
        val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching {
                Log.e("LumTV", "Uncaught exception on thread ${thread.name}", throwable)
            }
            previousHandler?.uncaughtException(thread, throwable)
        }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        onUserLeaveHintCallback?.invoke()
    }

    private fun configureGlobalCoilImageLoader() {
        if (!coilConfigured.compareAndSet(false, true)) return
        val activityManager = getSystemService(Context.ACTIVITY_SERVICE) as? android.app.ActivityManager
        val isLowRam = activityManager?.isLowRamDevice == true ||
            (activityManager?.memoryClass ?: 256) <= 128

        val imageHttpClient = okhttp3.OkHttpClient.Builder()
            .connectTimeout(4, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(8, java.util.concurrent.TimeUnit.SECONDS)
            .writeTimeout(8, java.util.concurrent.TimeUnit.SECONDS)
            .connectionPool(
                okhttp3.ConnectionPool(
                    if (isLowRam) 10 else 20,
                    if (isLowRam) 3 else 5,
                    java.util.concurrent.TimeUnit.MINUTES
                )
            )
            .followRedirects(true)
            .followSslRedirects(true)
            .retryOnConnectionFailure(true)
            .addInterceptor { chain ->
                val req = chain.request().newBuilder()
                    .header(
                        "User-Agent",
                        "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) LUMTV/1.0"
                    )
                    .header("Accept", "image/avif,image/webp,image/apng,image/*,*/*;q=0.8")
                    .header("Accept-Encoding", "gzip, deflate, br")
                    .build()
                chain.proceed(req)
            }
            .build()

        val imageLoader = coil.ImageLoader.Builder(applicationContext)
            .okHttpClient(imageHttpClient)
            .crossfade(if (isLowRam) 120 else 180)
            .allowRgb565(true)
            .respectCacheHeaders(false)
            .memoryCachePolicy(coil.request.CachePolicy.ENABLED)
            .diskCachePolicy(coil.request.CachePolicy.ENABLED)
            .networkCachePolicy(coil.request.CachePolicy.ENABLED)
            .memoryCache {
                coil.memory.MemoryCache.Builder(applicationContext)
                    .maxSizePercent(if (isLowRam) 0.14 else 0.22)
                    .build()
            }
            .diskCache {
                coil.disk.DiskCache.Builder()
                    .directory(applicationContext.cacheDir.resolve("lum_ultra_poster_cache"))
                    .maxSizeBytes(if (isLowRam) 64L * 1024L * 1024L else 120L * 1024L * 1024L)
                    .build()
            }
            .build()
        coil.Coil.setImageLoader(imageLoader)
    }
}

@Composable
fun LumTvRoot(
    activity: ComponentActivity,
    requestedTab: LumTvTab? = null,
    onConsumeRequestedTab: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }
    val prefsRepo = remember(context) { UserPreferencesRepository(context.applicationContext) }

    var firebaseUser by remember {
        mutableStateOf(runCatching { Firebase.auth.currentUser }.getOrNull())
    }
    var guestModeActive by remember { mutableStateOf(false) }
    var startupResolved by remember { mutableStateOf(false) }
    var splashIntroCompleted by remember { mutableStateOf(false) }
    var guestAvatarId by remember { mutableStateOf("cyber_fox") }
    var isInPipMode by remember { mutableStateOf(activity.isInPictureInPictureMode) }

    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(950L)
        splashIntroCompleted = true
    }

    // Hard failsafe watchdog: guarantees app never gets stuck on splash screen
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(3200L)
        if (!startupResolved) {
            startupResolved = true
        }
        if (!splashIntroCompleted) {
            splashIntroCompleted = true
        }
    }

    DisposableEffect(activity) {
        val pipListener = Consumer<PictureInPictureModeChangedInfo> { info ->
            isInPipMode = info.isInPictureInPictureMode
        }
        activity.addOnPictureInPictureModeChangedListener(pipListener)
        onDispose { activity.removeOnPictureInPictureModeChangedListener(pipListener) }
    }

    DisposableEffect(Unit) {
        val listener = FirebaseAuth.AuthStateListener { auth ->
            firebaseUser = runCatching { auth.currentUser }.getOrNull()
        }
        runCatching { Firebase.auth.addAuthStateListener(listener) }
        onDispose { runCatching { Firebase.auth.removeAuthStateListener(listener) } }
    }

    LaunchedEffect(Unit) {
        val savedPrefs = kotlinx.coroutines.withTimeoutOrNull(1800L) {
            runCatching { prefsRepo.preferences.first() }.getOrNull()
        }
        guestAvatarId = savedPrefs?.guestAvatarId ?: "cyber_fox"
        val currentUser = runCatching { Firebase.auth.currentUser }.getOrNull()
        if (currentUser != null) {
            startupResolved = true
        } else if (savedPrefs?.guestModeEnabled == true) {
            guestModeActive = true
            startupResolved = true
        } else {
            runCatching {
                attemptAutoSignIn(
                    context = context,
                    credentialManager = credentialManager,
                    onAuthSuccess = {
                        firebaseUser = runCatching { Firebase.auth.currentUser }.getOrNull()
                        startupResolved = true
                    },
                    onUnauthenticated = {
                        startupResolved = true
                    },
                    scope = scope
                )
            }.onFailure {
                startupResolved = true
            }
        }
    }

    val currentUser = firebaseUser
    val authSession: AuthSession = when {
        !startupResolved || !splashIntroCompleted -> AuthSession.Checking
        currentUser != null -> {
            AuthSession.GoogleUser(
                uid = currentUser.uid,
                displayName = currentUser.displayName.orEmpty(),
                email = currentUser.email.orEmpty(),
                photoUrl = currentUser.photoUrl?.toString()
            )
        }
        guestModeActive -> AuthSession.Guest
        else -> AuthSession.SignedOut
    }

    Crossfade(
        targetState = authSession,
        animationSpec = tween(320),
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBlack),
        label = "lumtv_splash_to_home_transition"
    ) { session ->
        when (session) {
            AuthSession.Checking -> {
                LumTvSplashIntroScreen()
            }

            AuthSession.SignedOut -> {
                AuthScreen(
                    guestAvatarId = guestAvatarId,
                    onGoogleAuthSuccess = {
                        guestModeActive = false
                        scope.launch { prefsRepo.setGuestModeEnabled(false) }
                        firebaseUser = runCatching { Firebase.auth.currentUser }.getOrNull()
                    },
                    onContinueAsGuest = {
                        guestModeActive = true
                        scope.launch { prefsRepo.setGuestModeEnabled(true) }
                    }
                )
            }

            is AuthSession.GoogleUser -> {
                key(session.uid) {
                    LumTvMainScaffold(
                        sessionKey = session.uid,
                        authSession = session,
                        isCloudAccount = true,
                        isInPipMode = isInPipMode,
                        requestedTab = requestedTab,
                        onConsumeRequestedTab = onConsumeRequestedTab,
                        onGoogleSignInSuccess = {
                            firebaseUser = runCatching { Firebase.auth.currentUser }.getOrNull()
                        },
                        onSignOut = {
                            guestModeActive = false
                            scope.launch { prefsRepo.setGuestModeEnabled(false) }
                            signOutGoogleAccount(
                                credentialManager = credentialManager,
                                scope = scope,
                                onSignOutComplete = { firebaseUser = null }
                            )
                        }
                    )
                }
            }

            AuthSession.Guest -> {
                key("guest") {
                    LumTvMainScaffold(
                        sessionKey = "guest",
                        authSession = session,
                        isCloudAccount = false,
                        isInPipMode = isInPipMode,
                        requestedTab = requestedTab,
                        onConsumeRequestedTab = onConsumeRequestedTab,
                        onGoogleSignInSuccess = {
                            guestModeActive = false
                            scope.launch { prefsRepo.setGuestModeEnabled(false) }
                            firebaseUser = runCatching { Firebase.auth.currentUser }.getOrNull()
                        },
                        onSignOut = {
                            guestModeActive = false
                            scope.launch { prefsRepo.setGuestModeEnabled(false) }
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun LumTvMainScaffold(
    sessionKey: String,
    authSession: AuthSession,
    isCloudAccount: Boolean,
    isInPipMode: Boolean,
    requestedTab: LumTvTab?,
    onConsumeRequestedTab: () -> Unit,
    onGoogleSignInSuccess: () -> Unit,
    onSignOut: () -> Unit
) {
    val prefsHolder = remember { java.util.concurrent.atomic.AtomicReference(UserPreferences()) }
    val viewModel: LumTvViewModel = viewModel(
        key = sessionKey,
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                val libraryRepository = if (isCloudAccount) {
                    runCatching {
                        val databaseId = app.getString(R.string.firestore_database_id)
                        val db = FirebaseFirestore.getInstance(databaseId)
                        FirestoreUserLibraryRepository(db)
                    }.getOrElse {
                        GuestUserLibraryRepository(app)
                    }
                } else {
                    GuestUserLibraryRepository(app)
                }
                val container = com.example.di.AppContainer.getInstance(app)
                val playbackManager = PlaybackManager()
                val downloadRepository = DownloadRepository(
                    context = app,
                    playbackManager = playbackManager,
                    storageTargetProvider = { prefsHolder.get().downloadStorageTarget },
                    dataSaverProvider = { prefsHolder.get().dataSaverEnabled }
                )
                LumTvViewModel(
                    catalogRepository = CatalogRepository(container.nxshaLiveTrackStore),
                    libraryRepository = libraryRepository,
                    playbackProvider = container.playbackProvider,
                    preferencesRepository = container.userPreferencesRepository,
                    apiHubManager = ApiHubManager(app),
                    downloadRepository = downloadRepository,
                    playbackManager = playbackManager,
                    centralProviderManager = container.centralProviderManager,
                    providerRegistry = ProviderRegistry(app),
                    networkSnapshotProvider = { NetworkQualityAdvisor.inspectNetwork(app) },
                    providerOrchestrator = container.providerOrchestrator,
                    continueWatchingRepository = container.continueWatchingRepository,
                    offlineLibraryRepository = container.offlineLibraryRepository,
                    nxshaLiveTrackStore = container.nxshaLiveTrackStore,
                    networkMonitor = container.networkMonitor,
                    vegaProviderRepository = container.vegaProviderRepository
                )
            }
        }
    )

    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {}
    val homeState by viewModel.homeState.collectAsStateWithLifecycle()
    val dynamicSuggestions by viewModel.dynamicSuggestions.collectAsStateWithLifecycle()
    val filmsState by viewModel.filmsState.collectAsStateWithLifecycle()
    val filmsGenre by viewModel.filmsGenre.collectAsStateWithLifecycle()
    val seriesState by viewModel.seriesState.collectAsStateWithLifecycle()
    val seriesGenre by viewModel.seriesGenre.collectAsStateWithLifecycle()
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val searchHints by viewModel.searchHints.collectAsStateWithLifecycle()
    val isHintsLoading by viewModel.isHintsLoading.collectAsStateWithLifecycle()
    val searchState by viewModel.searchState.collectAsStateWithLifecycle()
    val detailsState by viewModel.detailsState.collectAsStateWithLifecycle()
    val preStreamTracks by viewModel.preStreamTracks.collectAsStateWithLifecycle()
    val subtitlesState by viewModel.subtitlesState.collectAsStateWithLifecycle()
    val subtitleStatusMessage by viewModel.subtitleStatusMessage.collectAsStateWithLifecycle()
    val watchlistState by viewModel.watchlistState.collectAsStateWithLifecycle()
    val watchHistoryState by viewModel.watchHistoryState.collectAsStateWithLifecycle()
    val continueWatching by viewModel.continueWatching.collectAsStateWithLifecycle()
    val episodeProgressMap by viewModel.episodeProgressMap.collectAsStateWithLifecycle()
    val preferences by viewModel.preferences.collectAsStateWithLifecycle()
    val downloads by viewModel.downloads.collectAsStateWithLifecycle()
    val managedProviders by viewModel.managedProviders.collectAsStateWithLifecycle()
    val apiHubs by viewModel.apiHubs.collectAsStateWithLifecycle()
    val providerHealthChecks by viewModel.providerHealthChecks.collectAsStateWithLifecycle()
    val downloadsStorageBytes by viewModel.downloadsStorageBytes.collectAsStateWithLifecycle()
    val availableStorageBytes by viewModel.availableStorageBytes.collectAsStateWithLifecycle()
    val isProbingServers by viewModel.isProbingServers.collectAsStateWithLifecycle()
    val popularSearchTerms by viewModel.popularSearchTerms.collectAsStateWithLifecycle()
    val vegaMasterEnabled by viewModel.vegaMasterEnabled.collectAsStateWithLifecycle()
    val vegaEffectiveActive by viewModel.vegaEffectiveActive.collectAsStateWithLifecycle()
    val vegaProviders by viewModel.vegaProviders.collectAsStateWithLifecycle()
    val activeVegaCount = remember(vegaProviders, vegaEffectiveActive) {
        if (!vegaEffectiveActive) 0
        else vegaProviders.count { !it.manifest.disabled && it.switchState.isEnabled }
    }
    val isSyncingVegaManifest by viewModel.isSyncingVegaManifest.collectAsStateWithLifecycle()
    val testingVegaProviderId by viewModel.testingVegaProviderId.collectAsStateWithLifecycle()
    val isTestingAllVegaProviders by viewModel.isTestingAllVegaProviders.collectAsStateWithLifecycle()
    val vegaTestingProgress by viewModel.vegaTestingProgress.collectAsStateWithLifecycle()
    val vegaRuntimeHealth by viewModel.vegaRuntimeHealth.collectAsStateWithLifecycle()
    val smartVegaRecommendations by viewModel.smartVegaRecommendations.collectAsStateWithLifecycle()
    val unavailableVegaProviders by viewModel.unavailableVegaProviders.collectAsStateWithLifecycle()
    val vegaExpandEnabled by viewModel.vegaExpandEnabled.collectAsStateWithLifecycle()
    val vegaExpandSections by viewModel.vegaExpandSections.collectAsStateWithLifecycle()
    val isVegaExpandSearching by viewModel.isVegaExpandSearching.collectAsStateWithLifecycle()
    val installedRepositories by viewModel.installedRepositories.collectAsStateWithLifecycle()
    val isAddingRepository by viewModel.isAddingRepository.collectAsStateWithLifecycle()
    val repositoryActionError by viewModel.repositoryActionError.collectAsStateWithLifecycle()
    val smartFilter by viewModel.smartFilter.collectAsStateWithLifecycle()
    val isOnline by viewModel.isOnline.collectAsStateWithLifecycle()

    LaunchedEffect(preferences) {
        prefsHolder.set(preferences)
    }

    LaunchedEffect(isCloudAccount) {
        viewModel.syncCloudProviderSettingsOnAuthChanged(isCloudAccount)
    }

    // Automatically refresh new releases & dynamic suggestions whenever user resumes the app after staleness window
    DisposableEffect(lifecycleOwner, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshHomeIfStale()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var currentTab by remember { mutableStateOf(LumTvTab.HOME) }
    var libraryTab by remember { mutableStateOf(LibraryTab.WATCHLIST) }
    var selectedDetailsNav by remember { mutableStateOf<DetailsNavState?>(null) }
    var activePlayerRequest by remember { mutableStateOf<PlayerLaunchRequest?>(null) }
    var isInAppMiniMode by remember { mutableStateOf(false) }
    var miniOffsetX by remember { mutableFloatStateOf(0f) }
    var miniOffsetY by remember { mutableFloatStateOf(0f) }
    var showProviderSettingsSheet by remember { mutableStateOf(false) }
    var providerSheetInitialTab by remember { mutableStateOf(1) }
    var showManageProvidersScreen by remember { mutableStateOf(false) }

    LaunchedEffect(activePlayerRequest?.media?.mediaKey, activePlayerRequest?.seasonNumber, activePlayerRequest?.episodeNumber) {
        if (activePlayerRequest == null) {
            isInAppMiniMode = false
            miniOffsetX = 0f
            miniOffsetY = 0f
        }
    }

    val homeListState = rememberLazyListState()

    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(viewModel) {
        viewModel.snackbarEvents.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    LaunchedEffect(currentTab) {
        when (currentTab) {
            LumTvTab.DOWNLOADS -> viewModel.refreshDownloadStatuses()
            LumTvTab.SETTINGS -> viewModel.refreshDownloadsStorageBytes()
            else -> Unit
        }
    }

    LaunchedEffect(requestedTab) {
        val target = requestedTab ?: return@LaunchedEffect
        selectedDetailsNav = null
        showManageProvidersScreen = false
        showProviderSettingsSheet = false
        if (activePlayerRequest != null) {
            isInAppMiniMode = true
        }
        currentTab = target
        onConsumeRequestedTab()
    }

    LaunchedEffect(showProviderSettingsSheet) {
        if (showProviderSettingsSheet && providerHealthChecks.isEmpty()) {
            viewModel.runLiveProviderHealthCheck(silent = true)
        }
    }

    // Smooth Back behavior: return to Home tab from secondary tabs
    BackHandler(enabled = selectedDetailsNav == null && !showManageProvidersScreen && activePlayerRequest == null && currentTab != LumTvTab.HOME) {
        currentTab = LumTvTab.HOME
    }

    val copyLinkToClipboard: (String, String) -> Unit = { label, url ->
        if (url.isNotBlank()) {
            runCatching {
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                cm?.setPrimaryClip(ClipData.newPlainText(label, url))
            }
            scope.launch {
                snackbarHostState.showSnackbar("Download link copied")
            }
        }
    }

    val openDetails: (MediaItem, String) -> Unit = { media, transitionKey ->
        selectedDetailsNav = DetailsNavState(media = media, transitionKey = transitionKey)
        viewModel.loadDetails(media)
    }

    val launchQuickPlay: (MediaItem) -> Unit = { media ->
        val resume = viewModel.getResumePosition(media.mediaKey)
        activePlayerRequest = PlayerLaunchRequest(
            media = media,
            seasonNumber = resume?.seasonNumber ?: 0,
            episodeNumber = resume?.episodeNumber ?: 0,
            episodeTitle = resume?.episodeTitle.orEmpty(),
            resumePositionMs = if (resume != null && !resume.completed) resume.positionMs else 0L
        )
    }

    // Keep main navigation UI mounted when player is closed or minimized into the in-app floating PiP window
    val playerReq = activePlayerRequest
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBlack)
    ) {
        if (playerReq == null || isInAppMiniMode) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(ObsidianBlack)
            ) {
                Crossfade(
                    targetState = selectedDetailsNav,
                    animationSpec = tween(260),
                    label = "poster_to_details_cinema_transition"
                ) { detailsNav ->
                    if (detailsNav != null) {
                        DetailsScreen(
                            previewMedia = detailsNav.media,
                            transitionKey = detailsNav.transitionKey,
                            detailsState = detailsState,
                            isSaved = viewModel.isInWatchlist(detailsNav.media.mediaKey),
                            resumeHistory = viewModel.getResumePosition(detailsNav.media.mediaKey),
                            episodeProgressMap = episodeProgressMap,
                            downloads = downloads,
                            defaultAudioLanguage = preferences.preferredAudioLanguage,
                            defaultStreamQuality = preferences.preferredStreamQuality,
                            dataSaverEnabled = preferences.dataSaverEnabled,
                            resolveDownloadOptions = { media, s, e, lang ->
                                viewModel.resolveDownloadOptions(
                                    media = media,
                                    seasonNumber = s,
                                    episodeNumber = e,
                                    preferredLang = lang
                                )
                            },
                            resolveDownloadOptionsAsync = { media, s, e, lang ->
                                viewModel.resolveDownloadOptionsAsync(
                                    media = media,
                                    seasonNumber = s,
                                    episodeNumber = e,
                                    preferredLang = lang
                                )
                            },
                            resolveVerifiedDownloadCandidates = { media, s, e, lang ->
                                viewModel.resolveVerifiedDownloadCandidates(
                                    media = media,
                                    seasonNumber = s,
                                    episodeNumber = e,
                                    preferredLang = lang
                                )
                            },
                            resolveStreamingServersAsync = { media, s, e, lang ->
                                viewModel.resolvePlaybackServersAsync(
                                    media = media,
                                    seasonNumber = s,
                                    episodeNumber = e,
                                    preferredLang = lang
                                )
                            },
                            unavailableProviders = unavailableVegaProviders,
                            onRetryUnavailableProvider = { id ->
                                viewModel.retryUnavailableVegaProvider(id)
                            },
                            onSelectAudioLanguage = { viewModel.updatePreferredAudioLanguage(it) },
                            onSelectStreamQuality = { viewModel.updatePreferredStreamQuality(it) },
                            onStartDownload = { media, option, s, e, epTitle ->
                                if (option.isAuthorizedDirect &&
                                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                    ContextCompat.checkSelfPermission(
                                        context,
                                        Manifest.permission.POST_NOTIFICATIONS
                                    ) != PackageManager.PERMISSION_GRANTED
                                ) {
                                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                }
                                viewModel.startDownload(
                                    media = media,
                                    option = option,
                                    seasonNumber = s,
                                    episodeNumber = e,
                                    episodeTitle = epTitle
                                )
                            },
                            onCopyDownloadLink = { option ->
                                copyLinkToClipboard(detailsNav.media.title, option.downloadUrl)
                            },
                            onPauseDownload = { recordId -> viewModel.pauseDownload(recordId) },
                            onResumeDownload = { recordId -> viewModel.resumeDownload(recordId) },
                            onRetryDownload = { recordId -> viewModel.retryDownload(recordId) },
                            onCancelDownload = { record ->
                                viewModel.cancelDownload(record.id, record.downloadManagerId)
                            },
                            onOpenDownloadsTab = {
                                selectedDetailsNav = null
                                currentTab = LumTvTab.DOWNLOADS
                            },
                            onBack = { selectedDetailsNav = null },
                            onRetry = { viewModel.loadDetails(detailsNav.media) },
                            onToggleWatchlist = { viewModel.toggleWatchlist(it) },
                            onPlayRequest = { req ->
                                isInAppMiniMode = false
                                activePlayerRequest = req
                            },
                            onOpenSimilar = openDetails,
                            preStreamTracks = preStreamTracks,
                            subtitles = subtitlesState,
                            subtitleStatusMessage = subtitleStatusMessage,
                            vegaActive = vegaEffectiveActive,
                            smartVegaRecommendations = smartVegaRecommendations,
                            onActivateVegaProviderForDownload = { provId, media, s, e, lang, onRes ->
                                viewModel.activateVegaProviderForDownloads(
                                    providerId = provId,
                                    media = media,
                                    seasonNumber = s,
                                    episodeNumber = e,
                                    preferredLang = lang,
                                    onResolved = onRes
                                )
                            },
                            onSwitchToVegaForDownloads = { viewModel.setVegaMasterEnabled(true) }
                        )
                    } else if (showManageProvidersScreen) {
                        ManageProvidersScreen(
                            vegaEffectiveActive = vegaEffectiveActive,
                            vegaProviders = vegaProviders,
                            runtimeHealth = vegaRuntimeHealth,
                            installedRepositories = installedRepositories,
                            isAddingRepository = isAddingRepository,
                            repositoryActionError = repositoryActionError,
                            isSyncingManifest = isSyncingVegaManifest,
                            testingProviderId = testingVegaProviderId,
                            isTestingAll = isTestingAllVegaProviders,
                            testingProgress = vegaTestingProgress,
                            vegaExpandEnabled = vegaExpandEnabled,
                            onSelectNxshaEngine = { viewModel.setNxshaEngineEnabled(true) },
                            onToggleVegaMaster = { viewModel.setVegaMasterEnabled(it) },
                            onToggleVegaExpand = { viewModel.setVegaExpandEnabled(it) },
                            onToggleProvider = { id, enabled -> viewModel.setVegaProviderEnabled(id, enabled) },
                            onEnableRecommended = { viewModel.enableRecommendedVegaProviders() },
                            onEnableAll = { viewModel.enableAllVegaProviders() },
                            onDisableAll = { viewModel.disableAllVegaProviders() },
                            onAddRepository = { url, name, onDone ->
                                viewModel.addRepository(url = url, customName = name, onComplete = onDone)
                            },
                            onSyncRepository = { repoId -> viewModel.syncRepository(repoId) },
                            onRemoveRepository = { repoId -> viewModel.removeRepository(repoId) },
                            onClearRepositoryError = { viewModel.clearRepositoryActionError() },
                            onSyncManifest = { viewModel.syncVegaManifest(silent = false) },
                            onTestProvider = { id -> viewModel.testVegaProvider(id) },
                            onTestAll = { viewModel.testAllVegaProviders() },
                            onRetryUnavailableProvider = { id -> viewModel.retryUnavailableVegaProvider(id) },
                            onBack = { showManageProvidersScreen = false }
                        )
                    } else {
                        BoxWithConstraints(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(ObsidianBlack)
                        ) {
                            val useRail = maxWidth >= 720.dp

                            Scaffold(
                                containerColor = ObsidianBlack,
                                contentWindowInsets = WindowInsets(0, 0, 0, 0),
                                snackbarHost = {
                                    SnackbarHost(hostState = snackbarHostState) { data ->
                                        Snackbar(
                                            snackbarData = data,
                                            containerColor = CardSurface,
                                            contentColor = TextPrimary
                                        )
                                    }
                                },
                                bottomBar = {
                                    if (!useRail) {
                                        Column {
                                            HorizontalDivider(color = Color.White.copy(alpha = 0.06f))
                                            NavigationBar(
                                                containerColor = DeepSurface.copy(alpha = 0.96f),
                                                contentColor = TextPrimary,
                                                windowInsets = WindowInsets.navigationBars,
                                                tonalElevation = 0.dp
                                            ) {
                                                LumTvTab.entries.forEach { tab ->
                                                    val selected = tab == currentTab
                                                    val tabLabel = stringResource(tab.labelRes)
                                                    NavigationBarItem(
                                                        selected = selected,
                                                        onClick = { currentTab = tab },
                                                        icon = {
                                                            Icon(
                                                                imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                                                contentDescription = tabLabel
                                                            )
                                                        },
                                                        label = { Text(tabLabel, maxLines = 1, softWrap = false) },
                                                        colors = NavigationBarItemDefaults.colors(
                                                            selectedIconColor = LumGold,
                                                            selectedTextColor = TextPrimary,
                                                            indicatorColor = LumGold.copy(alpha = 0.16f),
                                                            unselectedIconColor = TextSecondary,
                                                            unselectedTextColor = TextSecondary
                                                        ),
                                                        modifier = Modifier.testTag("nav_tab_${tab.route}")
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            ) { innerPadding ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(innerPadding)
                                ) {
                                    if (useRail) {
                                        NavigationRail(
                                            containerColor = DeepSurface,
                                            contentColor = TextPrimary,
                                            modifier = Modifier.fillMaxHeight()
                                        ) {
                                            LumTvTab.entries.forEach { tab ->
                                                val selected = tab == currentTab
                                                val tabLabel = stringResource(tab.labelRes)
                                                NavigationRailItem(
                                                    selected = selected,
                                                    onClick = { currentTab = tab },
                                                    icon = {
                                                        Icon(
                                                            imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                                            contentDescription = tabLabel
                                                        )
                                                    },
                                                    label = { Text(tabLabel, maxLines = 1, softWrap = false) },
                                                    colors = NavigationRailItemDefaults.colors(
                                                        selectedIconColor = LumGold,
                                                        selectedTextColor = TextPrimary,
                                                        indicatorColor = LumGold.copy(alpha = 0.16f),
                                                        unselectedIconColor = TextSecondary,
                                                        unselectedTextColor = TextSecondary
                                                    ),
                                                    modifier = Modifier.testTag("rail_tab_${tab.route}")
                                                )
                                            }
                                        }
                                    }

                                    Crossfade(
                                        targetState = currentTab,
                                        animationSpec = tween(160),
                                        modifier = Modifier.weight(1f).fillMaxHeight(),
                                        label = "lumtv_tab_transition"
                                    ) { tabState ->
                                        when (tabState) {
                                            LumTvTab.HOME -> {
                                                HomeScreen(
                                                    homeState = homeState,
                                                    dynamicSuggestions = dynamicSuggestions,
                                                    filmsState = filmsState,
                                                    filmsGenre = filmsGenre,
                                                    seriesState = seriesState,
                                                    seriesGenre = seriesGenre,
                                                    authSession = authSession,
                                                    guestAvatarId = preferences.guestAvatarId,
                                                    categories = viewModel.categories,
                                                    continueWatching = continueWatching,
                                                    isSaved = { key -> viewModel.isInWatchlist(key) },
                                                    onRetry = { viewModel.refreshHome() },
                                                    onRetryFilms = { viewModel.loadFilms() },
                                                    onRetrySeries = { viewModel.loadSeries() },
                                                    onSelectFilmsGenre = { viewModel.selectFilmsGenre(it) },
                                                    onSelectSeriesGenre = { viewModel.selectSeriesGenre(it) },
                                                    onWatchNow = launchQuickPlay,
                                                    onResumeHistory = { history ->
                                                        val cached = viewModel.getCachedItem(history.id) ?: history.toMediaItem()
                                                        activePlayerRequest = PlayerLaunchRequest(
                                                            media = cached,
                                                            seasonNumber = history.seasonNumber,
                                                            episodeNumber = history.episodeNumber,
                                                            episodeTitle = history.episodeTitle,
                                                            resumePositionMs = if (!history.completed) history.positionMs else 0L
                                                        )
                                                    },
                                                    onRemoveContinueWatching = { viewModel.removeFromWatchHistory(it) },
                                                    onOpenDetails = openDetails,
                                                    onToggleWatchlist = { viewModel.toggleWatchlist(it) },
                                                    onNavigateSearch = { currentTab = LumTvTab.SEARCH },
                                                    onOpenSettings = { currentTab = LumTvTab.SETTINGS },
                                                    isOnline = isOnline,
                                                    onOpenDownloads = { currentTab = LumTvTab.DOWNLOADS },
                                                    listState = homeListState
                                                )
                                            }

                                            LumTvTab.SEARCH -> {
                                                val catalogPool = remember(homeState, filmsState, seriesState) {
                                                    viewModel.getAllCatalogItems()
                                                }
                                                val activeEnabledProviders = remember(vegaProviders, vegaEffectiveActive) {
                                                    if (!vegaEffectiveActive) {
                                                        emptyList()
                                                    } else {
                                                        vegaProviders
                                                            .filter { !it.manifest.disabled && it.switchState.isEnabled }
                                                            .map { it.manifest.value to it.manifest.displayName }
                                                    }
                                                }
                                                SearchScreen(
                                                    query = searchQuery,
                                                    searchHints = searchHints,
                                                    isHintsLoading = isHintsLoading,
                                                    popularHints = popularSearchTerms,
                                                    searchState = searchState,
                                                    recentSearches = preferences.recentSearches,
                                                    recentSearchedItems = preferences.recentSearchedItems,
                                                    categories = viewModel.categories,
                                                    catalogPool = catalogPool,
                                                    onQueryChange = { viewModel.setSearchQuery(it) },
                                                    onSubmitQuery = { viewModel.submitSearchQuery(it) },
                                                    onRemoveRecentSearch = { viewModel.removeRecentSearch(it) },
                                                    onRemoveRecentItem = { viewModel.removeRecentSearchedMedia(it) },
                                                    onClearRecentSearches = { viewModel.clearRecentSearches() },
                                                    onSelectCategory = { cat ->
                                                        viewModel.submitSearchQuery(cat.searchTerm)
                                                    },
                                                    onItemClick = { item, key ->
                                                        viewModel.recordSearchedMedia(item, searchQuery)
                                                        openDetails(item, key)
                                                    },
                                                    onRecentItemClick = { item, key ->
                                                        viewModel.recordSearchedMedia(item, "")
                                                        openDetails(item, key)
                                                    },
                                                    vegaActive = vegaEffectiveActive,
                                                    activeVegaCount = activeVegaCount,
                                                    enabledVegaProviders = activeEnabledProviders,
                                                    vegaExpandEnabled = vegaExpandEnabled,
                                                    vegaExpandSections = vegaExpandSections,
                                                    isVegaExpandSearching = isVegaExpandSearching,
                                                    onToggleVegaExpand = { viewModel.setVegaExpandEnabled(it) },
                                                    onRetryVegaExpandProvider = { viewModel.retryVegaExpandProvider(it) },
                                                    smartFilter = smartFilter,
                                                    onUpdateSmartFilter = { viewModel.updateSmartFilter(it) },
                                                    onResetSmartFilter = { viewModel.resetSmartFilter() }
                                                )
                                            }

                                            LumTvTab.DOWNLOADS, LumTvTab.WATCHLIST -> {
                                                val effectiveTab = if (tabState == LumTvTab.DOWNLOADS) {
                                                    LibraryTab.DOWNLOADS
                                                } else {
                                                    if (libraryTab == LibraryTab.DOWNLOADS) LibraryTab.WATCHLIST else libraryTab
                                                }
                                                MyListScreen(
                                                    selectedTab = effectiveTab,
                                                    isCloudSynced = viewModel.isCloudSynced,
                                                    watchlistState = watchlistState,
                                                    watchHistoryState = watchHistoryState,
                                                    continueWatching = continueWatching,
                                                    downloads = downloads,
                                                    availableStorageBytes = availableStorageBytes,
                                                    showLibraryTabs = tabState == LumTvTab.WATCHLIST,
                                                    onSelectTab = { libraryTab = it },
                                                    onExploreContent = { currentTab = LumTvTab.HOME },
                                                    onOpenDetails = openDetails,
                                                    onRemoveWatchlist = { viewModel.toggleWatchlist(it) },
                                                    onResumeHistory = { history ->
                                                        val cached = viewModel.getCachedItem(history.id) ?: history.toMediaItem()
                                                        activePlayerRequest = PlayerLaunchRequest(
                                                            media = cached,
                                                            seasonNumber = history.seasonNumber,
                                                            episodeNumber = history.episodeNumber,
                                                            episodeTitle = history.episodeTitle,
                                                            resumePositionMs = if (!history.completed) history.positionMs else 0L
                                                        )
                                                    },
                                                    onRemoveHistory = { viewModel.removeFromWatchHistory(it) },
                                                    onClearHistory = { viewModel.clearWatchHistory() },
                                                    onOpenDownload = { record ->
                                                        if (record.state == DownloadState.COMPLETED && record.localFilePath.isNotBlank()) {
                                                            val localFile = java.io.File(record.localFilePath)
                                                            if (localFile.exists() && localFile.length() > 0L) {
                                                                val fileUri = Uri.fromFile(localFile)
                                                                val cached = viewModel.getCachedItem(record.mediaKey)
                                                                    ?: MediaItem(
                                                                        id = record.mediaId.ifBlank { record.mediaKey },
                                                                        mediaType = com.example.model.MediaType.fromWire(record.mediaType),
                                                                        title = record.title,
                                                                        overview = "",
                                                                        posterUrl = record.posterUrl,
                                                                        backdropUrl = record.backdropUrl,
                                                                        rating = 0.0,
                                                                        releaseYear = "",
                                                                        previewStreamUrl = fileUri.toString()
                                                                    )
                                                                activePlayerRequest = PlayerLaunchRequest(
                                                                    media = cached.copy(previewStreamUrl = fileUri.toString()),
                                                                    seasonNumber = record.seasonNumber,
                                                                    episodeNumber = record.episodeNumber,
                                                                    episodeTitle = record.episodeTitle,
                                                                    initialResolution = record.resolution.lowercase()
                                                                )
                                                            } else {
                                                                viewModel.retryDownload(record.id)
                                                            }
                                                        } else if (record.state == DownloadState.PAUSED) {
                                                            viewModel.resumeDownload(record.id)
                                                        } else {
                                                            viewModel.retryDownload(record.id)
                                                        }
                                                    },
                                                    onCopyDownloadLink = { record ->
                                                        copyLinkToClipboard(record.title, record.downloadUrl)
                                                    },
                                                    onPauseDownload = { record ->
                                                        viewModel.pauseDownload(record.id)
                                                    },
                                                    onResumeDownload = { record ->
                                                        viewModel.resumeDownload(record.id)
                                                    },
                                                    onRetryDownload = { record ->
                                                        viewModel.retryDownload(record.id)
                                                    },
                                                    onCancelDownload = { record ->
                                                        viewModel.cancelDownload(record.id, record.downloadManagerId)
                                                    },
                                                    onRemoveDownload = { record ->
                                                        viewModel.removeDownload(record.id, record.downloadManagerId)
                                                    },
                                                    onClearDownloads = { viewModel.clearAllDownloads() },
                                                    onOpenProfileForSync = { currentTab = LumTvTab.SETTINGS }
                                                )
                                            }

                                            LumTvTab.SETTINGS -> {
                                                SettingsScreen(
                                                    authSession = authSession,
                                                    preferences = preferences,
                                                    downloadsStorageBytes = downloadsStorageBytes,
                                                    downloadsCount = downloads.size,
                                                    availableStorageBytes = availableStorageBytes,
                                                    providerHealthChecks = providerHealthChecks,
                                                    vegaMasterEnabled = vegaMasterEnabled,
                                                    vegaEffectiveActive = vegaEffectiveActive,
                                                    vegaStreamingCount = activeVegaCount,
                                                    vegaProviders = vegaProviders,
                                                    vegaRuntimeHealth = vegaRuntimeHealth,
                                                    unavailableProvidersCount = unavailableVegaProviders.size,
                                                    onGoogleSignInSuccess = onGoogleSignInSuccess,
                                                    onSignOut = onSignOut,
                                                    onSelectGuestAvatar = { viewModel.updateGuestAvatarId(it) },
                                                    onSelectAudioLanguage = { viewModel.updatePreferredAudioLanguage(it) },
                                                    onSelectSubtitleLanguage = { viewModel.updatePreferredSubtitleLanguage(it) },
                                                    onSelectStreamQuality = { viewModel.updatePreferredStreamQuality(it) },
                                                    onToggleDataSaver = { viewModel.updateDataSaverEnabled(it) },
                                                    onSelectMaxQuality = { viewModel.updatePreferredMaxQuality(it) },
                                                    onToggleAutoAudioSelection = { viewModel.updateAutoAudioSelectionEnabled(it) },
                                                    onToggleAutoSourceSelection = { viewModel.updateAutoSourceSelection(it) },
                                                    onToggleAutoProviderFallback = { viewModel.updateAutoProviderFallback(it) },
                                                    onToggleAutoPlayNextEpisode = { viewModel.updateAutoPlayNextEpisode(it) },
                                                    onTogglePipByDefault = { viewModel.updatePipEnabledByDefault(it) },
                                                    onSelectDownloadStorageTarget = { viewModel.updateDownloadStorageTarget(it) },
                                                    onSelectMaxConcurrentDownloads = { viewModel.updateMaxConcurrentDownloads(it) },
                                                    onToggleWatchmode = { viewModel.updateWatchmodeEnabled(it) },
                                                    onOpenProviderSettings = {
                                                        providerSheetInitialTab = 0
                                                        showProviderSettingsSheet = true
                                                    },
                                                    onOpenVegaProviderSettings = {
                                                        providerSheetInitialTab = 1
                                                        showProviderSettingsSheet = true
                                                    },
                                                    onOpenManageProviders = {
                                                        showManageProvidersScreen = true
                                                    },
                                                    onSelectNxshaEngine = { viewModel.setNxshaEngineEnabled(true) },
                                                    onToggleVegaMaster = { viewModel.setVegaMasterEnabled(it) },
                                                    onClearCache = { viewModel.clearAppCache(context) },
                                                    onClearWatchHistory = { viewModel.clearWatchHistory() },
                                                    onExportBackupJson = { viewModel.exportLibraryBackupJson() },
                                                    onImportBackupJson = { viewModel.importLibraryBackupJson(it) },
                                                    isOnline = isOnline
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

        // Dedicated Direct-to-Landscape Video Player + Draggable In-App Floating PiP Mini Window
        if (playerReq != null) {
            val playerContainerModifier = if (isInAppMiniMode) {
                Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 12.dp, bottom = 86.dp)
                    .offset { IntOffset(miniOffsetX.roundToInt(), miniOffsetY.roundToInt()) }
                    .width(216.dp)
                    .aspectRatio(16f / 9f)
                    .pointerInput(Unit) {
                        detectDragGestures { change, dragAmount ->
                            change.consume()
                            miniOffsetX = (miniOffsetX + dragAmount.x).coerceIn(-600f, 120f)
                            miniOffsetY = (miniOffsetY + dragAmount.y).coerceIn(-900f, 120f)
                        }
                    }
                    .testTag("inapp_mini_player_container")
            } else {
                Modifier.fillMaxSize()
            }
            Surface(
                shape = if (isInAppMiniMode) RoundedCornerShape(14.dp) else RoundedCornerShape(0.dp),
                shadowElevation = if (isInAppMiniMode) 12.dp else 0.dp,
                border = if (isInAppMiniMode) BorderStroke(1.5.dp, LumGold.copy(alpha = 0.8f)) else null,
                color = ObsidianBlack,
                modifier = playerContainerModifier
            ) {
                PlayerScreen(
                    request = playerReq,
                    defaultAudioLanguage = preferences.preferredAudioLanguage,
                    defaultSubtitleLanguage = preferences.preferredSubtitleLanguage,
                    autoAudioSelectionEnabled = preferences.autoAudioSelectionEnabled,
                    defaultStreamQuality = preferences.preferredStreamQuality,
                    defaultServerPriority = preferences.preferredServerPriority,
                    dataSaverEnabled = preferences.dataSaverEnabled,
                    preferredMaxQuality = preferences.preferredMaxQuality,
                    autoProviderFallback = preferences.autoProviderFallback,
                    vegaActive = vegaEffectiveActive,
                    isInAppMiniMode = isInAppMiniMode,
                    onToggleInAppMiniMode = { isInAppMiniMode = !isInAppMiniMode },
                    onExpandFromMiniMode = { isInAppMiniMode = false },
                    smartVegaRecommendations = smartVegaRecommendations,
                    resolveVerifiedDownloadCandidates = { media, s, e, lang ->
                        viewModel.resolveVerifiedDownloadCandidates(
                            media = media,
                            seasonNumber = s,
                            episodeNumber = e,
                            preferredLang = lang
                        )
                    },
                    onActivateVegaProviderForDownload = { provId, media, s, e, lang, onRes ->
                        viewModel.activateVegaProviderForDownloads(
                            providerId = provId,
                            media = media,
                            seasonNumber = s,
                            episodeNumber = e,
                            preferredLang = lang,
                            onResolved = onRes
                        )
                    },
                    onStartDownload = { media, option, s, e, epTitle ->
                        if (option.isAuthorizedDirect &&
                            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                            ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.POST_NOTIFICATIONS
                            ) != PackageManager.PERMISSION_GRANTED
                        ) {
                            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                        viewModel.startDownload(
                            media = media,
                            option = option,
                            seasonNumber = s,
                            episodeNumber = e,
                            episodeTitle = epTitle
                        )
                    },
                    onSwitchToVegaForDownloads = { viewModel.setVegaMasterEnabled(true) },
                    pipEnabledByDefault = preferences.pipEnabledByDefault,
                    isInPipMode = isInPipMode,
                    autoPlayNextEpisode = preferences.autoPlayNextEpisode,
                    defaultPlaybackSpeed = preferences.preferredPlaybackSpeed,
                    onSelectPlaybackSpeed = { viewModel.updatePreferredPlaybackSpeed(it) },
                    onToggleAutoPlayNextEpisode = { viewModel.updateAutoPlayNextEpisode(it) },
                    onTogglePipEnabledByDefault = { viewModel.updatePipEnabledByDefault(it) },
                    onSelectAudioLanguage = { viewModel.updatePreferredAudioLanguage(it) },
                    onSelectSubtitleLanguage = { viewModel.updatePreferredSubtitleLanguage(it) },
                    onSelectStreamQuality = { viewModel.updatePreferredStreamQuality(it) },
                    onSelectServerPriority = { viewModel.updatePreferredServerPriority(it) },
                    onReportServerHealth = { srvId, ok, code ->
                        viewModel.reportServerHealth(srvId, ok, code)
                    },
                    probeServers = { srvs -> viewModel.probeServersSimultaneously(srvs) },
                    resolveServers = { req, lang, sub, quality, priority ->
                        viewModel.resolvePlaybackServers(
                            media = req.media,
                            seasonNumber = req.seasonNumber,
                            episodeNumber = req.episodeNumber,
                            preferredLang = lang,
                            preferredSub = sub,
                            preferredQuality = quality,
                            serverPriority = priority
                        )
                    },
                    resolveServersAsync = { req, lang, sub, quality, priority ->
                        viewModel.resolvePlaybackServersAsync(
                            media = req.media,
                            seasonNumber = req.seasonNumber,
                            episodeNumber = req.episodeNumber,
                            preferredLang = lang,
                            preferredSub = sub,
                            preferredQuality = quality,
                            serverPriority = priority
                        )
                    },
                    resolveFailoverServersAsync = { req, lang, sub, quality, priority ->
                        viewModel.resolveFailoverServersAsync(
                            media = req.media,
                            seasonNumber = req.seasonNumber,
                            episodeNumber = req.episodeNumber,
                            preferredLang = lang,
                            preferredSub = sub,
                            preferredQuality = quality,
                            serverPriority = priority
                        )
                    },
                    onRefreshServerLink = { req, providerId, lang, quality ->
                        viewModel.refreshVegaServerLink(
                            media = req.media,
                            seasonNumber = req.seasonNumber,
                            episodeNumber = req.episodeNumber,
                            providerId = providerId,
                            preferredLang = lang,
                            preferredQuality = quality ?: preferences.preferredStreamQuality
                        )
                    },
                    onProgressUpdate = { req, posMs, durMs, serverName ->
                        viewModel.recordPlaybackProgress(
                            item = req.media,
                            seasonNumber = req.seasonNumber,
                            episodeNumber = req.episodeNumber,
                            episodeTitle = req.episodeTitle,
                            positionMs = posMs,
                            durationMs = durMs,
                            serverName = serverName
                        )
                    },
                    onSwitchEpisode = { nextReq ->
                        activePlayerRequest = nextReq
                    },
                    onClose = {
                        isInAppMiniMode = false
                        activePlayerRequest = null
                    },
                    playbackManager = viewModel.playbackManager,
                    preStreamTracks = preStreamTracks,
                    cachedSubtitles = subtitlesState,
                    onLoadSubtitles = { req ->
                        viewModel.loadSubtitlesForMedia(
                            context = context,
                            media = req.media,
                            seasonNumber = req.seasonNumber,
                            episodeNumber = req.episodeNumber
                        )
                    },
                    onSelectSubtitleCandidate = { sub ->
                        viewModel.playbackManager.updateSelectedSubtitle(sub)
                    },
                    onLiveTracksSynced = { media, season, episode, audioTracks, activeAudioLabel, activeAudioCode, availableHeights, activeHeight, bitrateKbps ->
                        viewModel.recordLiveNxshaTracks(
                            media = media,
                            seasonNumber = season,
                            episodeNumber = episode,
                            audioTracks = audioTracks,
                            activeAudioLabel = activeAudioLabel,
                            activeAudioCode = activeAudioCode,
                            availableHeights = availableHeights,
                            activeHeight = activeHeight,
                            bitrateKbps = bitrateKbps
                        )
                    },
                    unavailableProviders = unavailableVegaProviders,
                    vegaRuntimeHealth = vegaRuntimeHealth,
                    onRetryUnavailableProvider = { id ->
                        viewModel.retryUnavailableVegaProvider(id)
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
    }

    if (showProviderSettingsSheet) {
        val syncedServerNames = remember(apiHubs) {
            apiHubs.flatMap { it.providers }.map { it.name }.distinct()
        }
        ProviderSettingsSheet(
            providers = managedProviders,
            preferredProviderId = preferences.preferredProvider,
            preferredNxshaServer = preferences.preferredNxshaServer,
            nxshaOneServerOnly = preferences.nxshaOneServerOnly,
            nxshaDisableDownloadButton = preferences.nxshaDisableDownloadButton,
            nxshaDisableAppAd = preferences.nxshaDisableAppAd,
            syncedServerNames = syncedServerNames,
            healthChecks = providerHealthChecks,
            isCheckingHealth = isProbingServers,
            vegaMasterEnabled = vegaMasterEnabled,
            vegaEffectiveActive = vegaEffectiveActive,
            vegaProviders = vegaProviders,
            isSyncingVegaManifest = isSyncingVegaManifest,
            testingVegaProviderId = testingVegaProviderId,
            isTestingAllVegaProviders = isTestingAllVegaProviders,
            initialEngineTab = providerSheetInitialTab,
            onSelectPreferredProvider = { viewModel.updatePreferredProvider(it) },
            onSelectPreferredNxshaServer = { viewModel.updatePreferredNxshaServer(it) },
            onToggleNxshaOneServerOnly = { viewModel.updateNxshaOneServerOnly(it) },
            onToggleNxshaDisableDownloadButton = { viewModel.updateNxshaDisableDownloadButton(it) },
            onToggleNxshaDisableAppAd = { viewModel.updateNxshaDisableAppAd(it) },
            onSelectNxshaEngine = { viewModel.setNxshaEngineEnabled(true) },
            onToggleVegaMaster = { viewModel.setVegaMasterEnabled(it) },
            onToggleVegaProvider = { id, enabled -> viewModel.setVegaProviderEnabled(id, enabled) },
            onEnableAllVega = { viewModel.enableAllVegaProviders() },
            onDisableAllVega = { viewModel.disableAllVegaProviders() },
            onEnableRecommendedVega = { viewModel.enableRecommendedVegaProviders() },
            onSyncVegaManifest = { viewModel.syncVegaManifest(silent = false) },
            onTestVegaProvider = { id -> viewModel.testVegaProvider(id) },
            onTestAllVegaProviders = { viewModel.testAllVegaProviders() },
            onRunHealthCheck = { viewModel.runLiveProviderHealthCheck(silent = false) },
            onDismiss = { showProviderSettingsSheet = false }
        )
    }
}
