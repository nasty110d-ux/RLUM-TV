package com.example.ui.viewmodel

import android.content.Context
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.NetworkMonitor
import com.example.data.catalog.CatalogRepository
import com.example.data.catalog.DynamicSuggestionRows
import com.example.data.catalog.HomeFeedData
import com.example.data.download.DownloadRepository
import com.example.data.firebase.UserLibraryRepository
import com.example.data.local.ContinueWatchingRepository
import com.example.data.local.OfflineLibraryRepository
import com.example.data.playback.ApiHubManager
import com.example.data.playback.CentralProviderManager
import com.example.data.playback.ManagedProviderState
import com.example.data.playback.NetworkQualityAdvisor
import com.example.data.playback.NetworkSnapshot
import com.example.data.playback.NxshaAudioPolicy
import com.example.data.playback.NxshaLiveTrackStore
import com.example.data.playback.NxshaProvider
import com.example.data.playback.PlaybackManager
import com.example.data.playback.PlaybackProvider
import com.example.data.playback.ProviderRegistry
import com.example.data.playback.StreamDiagnosticsService
import com.example.data.prefs.UserPreferencesRepository
import com.example.domain.provider.ProviderHealthCheck
import com.example.domain.provider.ProviderHealthStatus
import com.example.domain.provider.ProviderOrchestrator
import com.example.model.AudioLanguageResolver
import com.example.model.DownloadOption
import com.example.model.DownloadRecord
import com.example.model.DownloadState
import com.example.model.DownloadStorageTarget
import com.example.model.CloudProviderSettings
import com.example.model.MediaCategory
import com.example.model.MediaDetails
import com.example.model.MediaItem
import com.example.model.MediaType
import com.example.model.PlaybackServer
import com.example.model.PreStreamTrackSummary
import com.example.model.ProviderHubState
import com.example.model.ServerProbeResult
import com.example.model.StreamProviderType
import com.example.model.SubtitleCandidate
import com.example.model.UiState
import com.example.model.UserPreferences
import com.example.model.WatchHistoryItem
import com.example.model.WatchlistItem
import com.example.vega.SmartContentFilterState
import com.example.vega.SmartSourceFilter
import com.example.vega.SmartVegaProviderRecommendation
import com.example.vega.UnavailableSourceEntry
import com.example.vega.UserRepositoryConfig
import com.example.vega.VegaExpandedProviderSection
import com.example.vega.VegaProviderHealthTracker
import com.example.vega.VegaProviderRepository
import com.example.vega.VegaProviderRuntimeStatus
import com.example.vega.VegaProviderUiState
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.delay
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

@OptIn(FlowPreview::class)
class LumTvViewModel(
    private val catalogRepository: CatalogRepository,
    private val libraryRepository: UserLibraryRepository,
    private val playbackProvider: PlaybackProvider,
    private val preferencesRepository: UserPreferencesRepository,
    private val apiHubManager: ApiHubManager,
    private val downloadRepository: DownloadRepository,
    val playbackManager: PlaybackManager = PlaybackManager(),
    private val streamDiagnosticsService: StreamDiagnosticsService = StreamDiagnosticsService(),
    private val centralProviderManager: CentralProviderManager = CentralProviderManager(
        playbackProvider = playbackProvider,
        diagnosticsService = streamDiagnosticsService
    ),
    private val providerRegistry: ProviderRegistry = ProviderRegistry(),
    private val networkSnapshotProvider: () -> NetworkSnapshot = { NetworkSnapshot() },
    private val providerOrchestrator: ProviderOrchestrator? = null,
    private val continueWatchingRepository: ContinueWatchingRepository? = null,
    private val offlineLibraryRepository: OfflineLibraryRepository? = null,
    private val nxshaLiveTrackStore: NxshaLiveTrackStore? = null,
    private val networkMonitor: NetworkMonitor? = null,
    private val vegaProviderRepository: VegaProviderRepository? = null
) : ViewModel() {

    val isOnline: StateFlow<Boolean> = (networkMonitor?.isOnline ?: flowOf(true))
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = networkMonitor?.checkCurrentlyOnline() ?: true
        )

    val isCloudSynced: Boolean get() = libraryRepository.isCloudSynced
    val apiHubs: StateFlow<List<ProviderHubState>> = apiHubManager.hubs
    val managedProviders: StateFlow<List<ManagedProviderState>> = providerRegistry.providers
    val isSyncingHubs: StateFlow<Boolean> = apiHubManager.isSyncingAll
    val categories: List<MediaCategory> get() = catalogRepository.categories
    val popularSearchHints: List<String> get() = catalogRepository.popularSearchHints

    val vegaMasterEnabled: StateFlow<Boolean> = (vegaProviderRepository?.vegaMasterEnabled ?: flowOf(false))
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = false
        )

    /**
     * Single source of truth for strict Vega vs Nxsha mutual exclusion:
     * true iff Vega Master is ON and at least one compatible Vega provider is enabled.
     * Whenever true, Nxsha remains completely disabled until Vega is turned OFF.
     */
    val vegaEffectiveActive: StateFlow<Boolean> = (vegaProviderRepository?.vegaEffectiveActive ?: flowOf(false))
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = false
        )

    val nxshaEngineActive: StateFlow<Boolean> = vegaEffectiveActive
        .map { !it }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = true
        )

    val vegaExpandEnabled: StateFlow<Boolean> = (vegaProviderRepository?.vegaExpandEnabled ?: flowOf(false))
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = false
        )

    private val _vegaExpandSections = MutableStateFlow<List<VegaExpandedProviderSection>>(emptyList())
    val vegaExpandSections: StateFlow<List<VegaExpandedProviderSection>> = _vegaExpandSections.asStateFlow()

    private val _isVegaExpandSearching = MutableStateFlow(false)
    val isVegaExpandSearching: StateFlow<Boolean> = _isVegaExpandSearching.asStateFlow()

    val vegaProviders: StateFlow<List<VegaProviderUiState>> =
        (vegaProviderRepository?.providerUiStates ?: flowOf(emptyList()))
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000L),
                initialValue = emptyList()
            )

    val installedRepositories: StateFlow<List<UserRepositoryConfig>> =
        (vegaProviderRepository?.installedRepositories ?: flowOf(emptyList()))
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000L),
                initialValue = emptyList()
            )

    private val _isAddingRepository = MutableStateFlow(false)
    val isAddingRepository: StateFlow<Boolean> = _isAddingRepository.asStateFlow()

    private val _repositoryActionError = MutableStateFlow<String?>(null)
    val repositoryActionError: StateFlow<String?> = _repositoryActionError.asStateFlow()

    private val _smartFilter = MutableStateFlow(SmartContentFilterState())
    val smartFilter: StateFlow<SmartContentFilterState> = _smartFilter.asStateFlow()

    val vegaRuntimeHealth: StateFlow<Map<String, VegaProviderRuntimeStatus>> =
        (vegaProviderRepository?.runtimeHealth ?: VegaProviderHealthTracker.shared.runtimeHealthFlow)
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000L),
                initialValue = emptyMap()
            )

    val smartVegaRecommendations: StateFlow<List<SmartVegaProviderRecommendation>> = vegaProviders
        .map { states ->
            VegaProviderRepository.buildRecommendedSmartProvidersForDownloads(states, limit = 5)
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = emptyList()
        )

    private var cloudSettingsSaveJob: Job? = null
    private var lastSyncedAuthState: Boolean? = null

    val unavailableVegaProviders: StateFlow<List<UnavailableSourceEntry>> = combine(
        vegaProviders,
        vegaRuntimeHealth
    ) { providers, healthMap ->
        providers.mapNotNull { state ->
            val runtime = healthMap[state.manifest.value.lowercase(java.util.Locale.US)]
            val isCooling = runtime?.isCoolingDown() == true
            val isRuntimeUnavailable = isCooling ||
                (state.compatibility.level == com.example.vega.VegaCompatibilityLevel.UNAVAILABLE && state.switchState.isEnabled)
            if (!isRuntimeUnavailable) return@mapNotNull null
            UnavailableSourceEntry(
                id = state.manifest.value,
                providerId = state.manifest.value,
                providerName = state.manifest.displayName,
                reason = runtime?.reason?.ifBlank { state.compatibility.note }
                    ?: state.compatibility.note.ifBlank { "Temporarily unavailable" },
                httpStatusCode = runtime?.httpStatusCode,
                isUserDisabled = !state.switchState.isEnabled,
                retryAfterSeconds = runtime?.remainingCooldownSeconds ?: 0L
            )
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000L),
        initialValue = emptyList()
    )

    private val _isSyncingVegaManifest = MutableStateFlow(false)
    val isSyncingVegaManifest: StateFlow<Boolean> = _isSyncingVegaManifest.asStateFlow()

    private val _testingVegaProviderId = MutableStateFlow<String?>(null)
    val testingVegaProviderId: StateFlow<String?> = _testingVegaProviderId.asStateFlow()

    private val _isTestingAllVegaProviders = MutableStateFlow(false)
    val isTestingAllVegaProviders: StateFlow<Boolean> = _isTestingAllVegaProviders.asStateFlow()

    val vegaTestingProgress: StateFlow<Pair<Int, Int>> =
        (vegaProviderRepository?.testingProgress ?: flowOf(0 to 0))
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000L),
                initialValue = 0 to 0
            )

    private val _popularSearchTerms = MutableStateFlow(catalogRepository.popularSearchHints)
    val popularSearchTerms: StateFlow<List<String>> = _popularSearchTerms.asStateFlow()

    private val _repoServerProbes = MutableStateFlow<Map<String, ServerProbeResult>>(emptyMap())
    val repoServerProbes: StateFlow<Map<String, ServerProbeResult>> = _repoServerProbes.asStateFlow()

    private val _isProbingServers = MutableStateFlow(false)
    val isProbingServers: StateFlow<Boolean> = _isProbingServers.asStateFlow()

    private val _providerHealthChecks = MutableStateFlow<Map<String, ProviderHealthCheck>>(emptyMap())
    val providerHealthChecks: StateFlow<Map<String, ProviderHealthCheck>> = _providerHealthChecks.asStateFlow()

    private val _downloadsStorageBytes = MutableStateFlow(0L)
    val downloadsStorageBytes: StateFlow<Long> = _downloadsStorageBytes.asStateFlow()

    private val _availableStorageBytes = MutableStateFlow(0L)
    val availableStorageBytes: StateFlow<Long> = _availableStorageBytes.asStateFlow()

    private val _homeState = MutableStateFlow<UiState<HomeFeedData>>(UiState.Loading)
    val homeState: StateFlow<UiState<HomeFeedData>> = _homeState.asStateFlow()
    private var lastHomeRefreshMs: Long = 0L

    private val _filmsGenre = MutableStateFlow("All")
    val filmsGenre: StateFlow<String> = _filmsGenre.asStateFlow()

    private val _filmsState = MutableStateFlow<UiState<List<MediaItem>>>(UiState.Loading)
    val filmsState: StateFlow<UiState<List<MediaItem>>> = _filmsState.asStateFlow()

    private val _seriesGenre = MutableStateFlow("All")
    val seriesGenre: StateFlow<String> = _seriesGenre.asStateFlow()

    private val _seriesState = MutableStateFlow<UiState<List<MediaItem>>>(UiState.Loading)
    val seriesState: StateFlow<UiState<List<MediaItem>>> = _seriesState.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _searchHints = MutableStateFlow<List<MediaItem>>(emptyList())
    val searchHints: StateFlow<List<MediaItem>> = _searchHints.asStateFlow()

    private val _isHintsLoading = MutableStateFlow(false)
    val isHintsLoading: StateFlow<Boolean> = _isHintsLoading.asStateFlow()

    private val _searchState = MutableStateFlow<UiState<List<MediaItem>>>(UiState.Success(emptyList()))
    val searchState: StateFlow<UiState<List<MediaItem>>> = _searchState.asStateFlow()

    private val _detailsState = MutableStateFlow<UiState<MediaDetails>>(UiState.Loading)
    val detailsState: StateFlow<UiState<MediaDetails>> = _detailsState.asStateFlow()
    private var detailsLoadJob: Job? = null

    private val _preStreamTracks = MutableStateFlow(PreStreamTrackSummary())
    val preStreamTracks: StateFlow<PreStreamTrackSummary> = _preStreamTracks.asStateFlow()
    private var preStreamInspectJob: Job? = null
    private var providerRefreshJob: Job? = null

    private val _subtitlesState = MutableStateFlow<List<SubtitleCandidate>>(emptyList())
    val subtitlesState: StateFlow<List<SubtitleCandidate>> = _subtitlesState.asStateFlow()

    private val _subtitleStatusMessage = MutableStateFlow<String?>(null)
    val subtitleStatusMessage: StateFlow<String?> = _subtitleStatusMessage.asStateFlow()

    private val _snackbarEvents = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val snackbarEvents: SharedFlow<String> = _snackbarEvents.asSharedFlow()

    val watchlistState: StateFlow<UiState<List<WatchlistItem>>> = libraryRepository.observeWatchlist()
        .map<List<WatchlistItem>, UiState<List<WatchlistItem>>> { UiState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val rootError = firestoreError ?: error
            Log.w(TAG, "Error observing watchlist", rootError)
            emit(UiState.Error(rootError.message ?: "Unable to sync My List"))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = UiState.Loading
        )

    val watchHistoryState: StateFlow<UiState<List<WatchHistoryItem>>> = libraryRepository.observeWatchHistory()
        .map<List<WatchHistoryItem>, UiState<List<WatchHistoryItem>>> { UiState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val rootError = firestoreError ?: error
            Log.w(TAG, "Error observing watch history", rootError)
            emit(UiState.Error(rootError.message ?: "Unable to sync Watch History"))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = UiState.Loading
        )

    val continueWatching: StateFlow<List<WatchHistoryItem>> = watchHistoryState
        .map { state ->
            when (state) {
                is UiState.Success -> state.data.filter { !it.completed && it.positionMs > 1500L }
                else -> emptyList()
            }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = emptyList()
        )

    val episodeProgressMap: StateFlow<Map<String, WatchHistoryItem>> =
        (continueWatchingRepository?.episodeProgressMap ?: flowOf(emptyMap()))
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000L),
                initialValue = emptyMap()
            )

    val preferences: StateFlow<UserPreferences> = preferencesRepository.preferences
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = UserPreferences()
        )

    val downloads: StateFlow<List<DownloadRecord>> = downloadRepository.downloads
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = emptyList()
        )

    /**
     * Reactive Dynamic Movie & Web Series Suggestion Engine.
     */
    val dynamicSuggestions: StateFlow<DynamicSuggestionRows> = combine(
        _homeState,
        watchHistoryState,
        watchlistState,
        preferences
    ) { home, history, watchlist, prefs ->
        val feed = (home as? UiState.Success)?.data ?: return@combine DynamicSuggestionRows()
        val historyItems = (history as? UiState.Success)?.data.orEmpty()
        val watchlistItems = (watchlist as? UiState.Success)?.data.orEmpty()
        CatalogRepository.buildDynamicSuggestions(
            feed = feed,
            watchHistory = historyItems,
            watchlist = watchlistItems,
            recentSearched = prefs.recentSearchedItems
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000L),
        initialValue = DynamicSuggestionRows()
    )

    init {
        refreshHome()
        loadFilms("All")
        loadSeries("All")

        viewModelScope.launch {
            preferencesRepository.preferences
                .map { it.maxConcurrentDownloads.coerceIn(1, 3) }
                .distinctUntilChanged()
                .collect { limit ->
                    com.example.service.DownloadWorker.maxConcurrentDownloads = limit
                }
        }

        viewModelScope.launch {
            val liveTerms = runCatching { catalogRepository.fetchPopularSearchTerms() }.getOrDefault(emptyList())
            if (liveTerms.isNotEmpty()) {
                _popularSearchTerms.value = liveTerms
            }
        }

        viewModelScope.launch {
            providerRegistry.loadSavedPreferences()
            // Sync Nxsha hubs & check Nxsha health on startup
            val synced = runCatching { apiHubManager.syncAllHubs() }.getOrDefault(emptyList())
            if (synced.isNotEmpty()) {
                providerRegistry.reconcileWithSyncedHubs(synced)
            }
            runLiveProviderHealthCheck(silent = true)
        }

        // Reactive poster audio badge synchronization whenever NxshaLiveTrackStore records live tracks
        viewModelScope.launch {
            nxshaLiveTrackStore?.version?.collect {
                rehydrateAllPosterAudioBadgesWithNxsha()
            }
        }

        viewModelScope.launch {
            val interruptedKeys = offlineLibraryRepository?.recoverInterruptedDownloads().orEmpty()
            downloadRepository.recoverInterruptedDownloadsOnLaunch(interruptedKeys)
            downloadRepository.refreshDownloadStatuses()
            refreshDownloadsStorageBytes()
        }

        viewModelScope.launch {
            _searchQuery
                .debounce(110L)
                .distinctUntilChanged()
                .collect { query ->
                    fetchLiveHints(query)
                }
        }

        viewModelScope.launch {
            _searchQuery
                .debounce(260L)
                .distinctUntilChanged()
                .collect { query ->
                    performSearch(query)
                }
        }

        viewModelScope.launch {
            vegaEffectiveActive
                .drop(1)
                .distinctUntilChanged()
                .collect {
                    refreshHome(silent = false)
                    loadFilms(_filmsGenre.value)
                    loadSeries(_seriesGenre.value)
                    if (_searchQuery.value.trim().length >= 2) {
                        performSearch(_searchQuery.value)
                    }
                }
        }

        if (libraryRepository.isCloudSynced) {
            syncCloudProviderSettingsOnAuthChanged(true)
        }
    }

    fun syncCloudProviderSettingsOnAuthChanged(isSignedIn: Boolean) {
        if (!isSignedIn) {
            lastSyncedAuthState = false
            return
        }
        if (lastSyncedAuthState == true) return
        lastSyncedAuthState = true
        viewModelScope.launch {
            runCatching {
                val repo = vegaProviderRepository ?: return@runCatching
                val cloud = libraryRepository.loadProviderSettings()
                val hasLocal = repo.hasAnyConfiguredProviders()
                if (cloud != null && (!hasLocal || cloud.enabledStreamingIds.isNotEmpty() || cloud.enabledDownloadingIds.isNotEmpty() || cloud.repositoriesJson.isNotBlank())) {
                    if (!hasLocal) {
                        repo.restoreCloudSnapshot(
                            com.example.vega.CloudVegaSettingsSnapshot(
                                vegaMasterEnabled = cloud.vegaMasterEnabled,
                                vegaExpandEnabled = cloud.vegaExpandEnabled,
                                enabledStreamingIds = cloud.enabledStreamingIds,
                                enabledDownloadingIds = cloud.enabledDownloadingIds,
                                customBaseUrlsJson = cloud.customBaseUrlsJson,
                                repositoriesJson = cloud.repositoriesJson
                            )
                        )
                        if (cloud.repositoriesJson.isNotBlank()) {
                            runCatching { repo.syncAllRepositories() }
                        }
                        if (cloud.preferredNxshaServer.isNotBlank()) {
                            preferencesRepository.setPreferredNxshaServer(cloud.preferredNxshaServer)
                        }
                        if (cloud.preferredAudioLanguage.isNotBlank()) {
                            preferencesRepository.setPreferredAudioLanguage(cloud.preferredAudioLanguage)
                        }
                        if (cloud.preferredStreamQuality.isNotBlank()) {
                            preferencesRepository.setPreferredStreamQuality(cloud.preferredStreamQuality)
                        }
                    }
                } else if (hasLocal) {
                    persistCloudProviderSettingsNow()
                }
            }
        }
    }

    private fun scheduleCloudProviderSettingsSave() {
        if (!libraryRepository.isCloudSynced) return
        cloudSettingsSaveJob?.cancel()
        cloudSettingsSaveJob = viewModelScope.launch {
            delay(450L)
            persistCloudProviderSettingsNow()
        }
    }

    private suspend fun persistCloudProviderSettingsNow() {
        if (!libraryRepository.isCloudSynced) return
        val repo = vegaProviderRepository ?: return
        val snap = runCatching { repo.exportCloudSnapshot() }.getOrNull() ?: return
        val prefs = preferences.value
        runCatching {
            libraryRepository.saveProviderSettings(
                CloudProviderSettings(
                    vegaMasterEnabled = snap.vegaMasterEnabled,
                    vegaExpandEnabled = snap.vegaExpandEnabled,
                    enabledStreamingIds = snap.enabledStreamingIds,
                    enabledDownloadingIds = snap.enabledDownloadingIds,
                    customBaseUrlsJson = snap.customBaseUrlsJson,
                    repositoriesJson = snap.repositoriesJson,
                    preferredNxshaServer = prefs.preferredNxshaServer,
                    preferredAudioLanguage = prefs.preferredAudioLanguage,
                    preferredStreamQuality = prefs.preferredStreamQuality
                )
            )
        }
    }

    private fun rehydrateAllPosterAudioBadgesWithNxsha() {
        val currentHome = (_homeState.value as? UiState.Success)?.data
        if (currentHome != null) {
            _homeState.value = UiState.Success(catalogRepository.rehydrateHomeFeed(currentHome))
        }
        val currentFilms = (_filmsState.value as? UiState.Success)?.data
        if (currentFilms != null) {
            _filmsState.value = UiState.Success(catalogRepository.rehydrateList(currentFilms))
        }
        val currentSeries = (_seriesState.value as? UiState.Success)?.data
        if (currentSeries != null) {
            _seriesState.value = UiState.Success(catalogRepository.rehydrateList(currentSeries))
        }
        val currentSearch = (_searchState.value as? UiState.Success)?.data
        if (currentSearch != null && currentSearch.isNotEmpty()) {
            _searchState.value = UiState.Success(catalogRepository.rehydrateList(currentSearch))
        }
    }

    fun refreshHome(silent: Boolean = false) {
        viewModelScope.launch {
            if (!silent || _homeState.value !is UiState.Success) {
                _homeState.value = UiState.Loading
            }
            val vegaRepo = vegaProviderRepository
            val isProvidersActive = vegaRepo?.isVegaEffectivelyActiveOnce() == true
            if (isProvidersActive) {
                val directRows = runCatching {
                    vegaRepo.loadRealTimeHomeFeedFromProviders(maxProviders = 6)
                }.getOrDefault(emptyList())
                if (directRows.isNotEmpty()) {
                    val allDirect = directRows.flatMap { it.second }
                    val featuredDirect = allDirect.filter { it.posterUrl.isNotBlank() }.ifEmpty { allDirect }.take(8)
                    val hindiDirect = allDirect.filter { it.isHindiDubbed }.distinctBy { it.mediaKey }.take(16)
                    val moviesDirect = allDirect.filter { it.mediaType == MediaType.MOVIE }.distinctBy { it.mediaKey }.take(18)
                    val seriesDirect = allDirect.filter { it.mediaType == MediaType.SERIES }.distinctBy { it.mediaKey }.take(18)
                    lastHomeRefreshMs = System.currentTimeMillis()
                    _homeState.value = UiState.Success(
                        HomeFeedData(
                            featured = featuredDirect,
                            hindiIndianHits = hindiDirect,
                            trendingNow = allDirect.take(18),
                            horrorUnexplained = emptyList(),
                            highAdrenaline = emptyList(),
                            popularMovies = moviesDirect,
                            seriesSpotlight = seriesDirect,
                            recentlyReleased = allDirect.take(16),
                            newReleaseMovies = moviesDirect.take(12),
                            newReleaseSeries = seriesDirect.take(12),
                            providerDirectRows = directRows,
                            isProviderDirectSynced = true
                        )
                    )
                    return@launch
                }
            }

            runCatching { catalogRepository.loadHomeFeed() }
                .onSuccess {
                    lastHomeRefreshMs = System.currentTimeMillis()
                    _homeState.value = UiState.Success(it)
                }
                .onFailure { e ->
                    if (_homeState.value !is UiState.Success) {
                        val offline = !isOnline.value
                        _homeState.value = UiState.Error(
                            if (offline) {
                                "You're offline. Open Downloads to watch saved titles or retry when connected."
                            } else {
                                e.localizedMessage?.takeIf { it.isNotBlank() }
                                    ?: "Unable to load catalog right now. Please try again."
                            }
                        )
                    }
                }
        }
    }

    fun refreshHomeIfStale(maxAgeMs: Long = HOME_FRESHNESS_TTL_MS) {
        val now = System.currentTimeMillis()
        if (_homeState.value is UiState.Success && now - lastHomeRefreshMs < maxAgeMs) return
        refreshHome(silent = _homeState.value is UiState.Success)
    }

    fun selectFilmsGenre(genre: String) {
        _filmsGenre.value = genre
        loadFilms(genre)
    }

    fun loadFilms(genre: String = _filmsGenre.value) {
        viewModelScope.launch {
            _filmsState.value = UiState.Loading
            val vegaRepo = vegaProviderRepository
            val isProvidersActive = vegaRepo?.isVegaEffectivelyActiveOnce() == true
            if (isProvidersActive) {
                val directFilms = runCatching {
                    vegaRepo.loadRealTimeCategoryFromProviders(
                        mediaType = MediaType.MOVIE,
                        genre = genre.takeUnless { it == "All" }.orEmpty()
                    )
                }.getOrDefault(emptyList())
                if (directFilms.isNotEmpty()) {
                    _filmsState.value = UiState.Success(directFilms)
                    return@launch
                }
            }
            runCatching { catalogRepository.loadFilms(genre.takeUnless { it == "All" }) }
                .onSuccess { _filmsState.value = UiState.Success(it) }
                .onFailure { e ->
                    if (_filmsState.value !is UiState.Success) {
                        _filmsState.value = UiState.Error(
                            if (!isOnline.value) "You're offline. Connect to browse films."
                            else e.localizedMessage ?: "Unable to load films right now."
                        )
                    }
                }
        }
    }

    fun selectSeriesGenre(genre: String) {
        _seriesGenre.value = genre
        loadSeries(genre)
    }

    fun loadSeries(genre: String = _seriesGenre.value) {
        viewModelScope.launch {
            _seriesState.value = UiState.Loading
            val vegaRepo = vegaProviderRepository
            val isProvidersActive = vegaRepo?.isVegaEffectivelyActiveOnce() == true
            if (isProvidersActive) {
                val directSeries = runCatching {
                    vegaRepo.loadRealTimeCategoryFromProviders(
                        mediaType = MediaType.SERIES,
                        genre = genre.takeUnless { it == "All" }.orEmpty()
                    )
                }.getOrDefault(emptyList())
                if (directSeries.isNotEmpty()) {
                    _seriesState.value = UiState.Success(directSeries)
                    return@launch
                }
            }
            runCatching { catalogRepository.loadSeries(genre.takeUnless { it == "All" }) }
                .onSuccess { _seriesState.value = UiState.Success(it) }
                .onFailure { e ->
                    if (_seriesState.value !is UiState.Success) {
                        _seriesState.value = UiState.Error(
                            if (!isOnline.value) "You're offline. Connect to browse web series."
                            else e.localizedMessage ?: "Unable to load web series right now."
                        )
                    }
                }
        }
    }

    fun setSearchQuery(query: String) {
        _searchQuery.value = query
        if (query.isBlank()) {
            _isHintsLoading.value = false
            _isVegaExpandSearching.value = false
            _searchHints.value = emptyList()
            _vegaExpandSections.value = emptyList()
            _searchState.value = UiState.Success(emptyList())
        } else {
            _searchHints.value = emptyList()
            if (query.trim().length >= 2) {
                _isHintsLoading.value = true
            }
        }
    }

    fun submitSearchQuery(query: String) {
        val clean = query.trim()
        _searchQuery.value = clean
        if (clean.isNotEmpty()) {
            _searchHints.value = emptyList()
            viewModelScope.launch {
                preferencesRepository.addRecentSearch(clean)
                performSearch(clean)
            }
        }
    }

    fun clearRecentSearches() {
        viewModelScope.launch {
            preferencesRepository.clearRecentSearches()
            preferencesRepository.clearRecentSearchedMedia()
        }
    }

    fun removeRecentSearch(query: String) {
        viewModelScope.launch { preferencesRepository.removeRecentSearch(query) }
    }

    fun recordSearchedMedia(item: MediaItem, @Suppress("UNUSED_PARAMETER") activeQuery: String = _searchQuery.value) {
        viewModelScope.launch {
            preferencesRepository.addRecentSearchedMedia(item)
        }
    }

    fun removeRecentSearchedMedia(mediaKey: String) {
        viewModelScope.launch { preferencesRepository.removeRecentSearchedMedia(mediaKey) }
    }

    private suspend fun fetchLiveHints(query: String) {
        val clean = query.trim()
        if (clean.length < 2) {
            _isHintsLoading.value = false
            _searchHints.value = emptyList()
            return
        }
        _isHintsLoading.value = true
        val activeFilter = _smartFilter.value
        val specificId = activeFilter.specificProviderId.ifBlank { null }
        val isVegaActive = vegaProviderRepository?.isVegaEffectivelyActiveOnce() == true
        val forceNxshaOnly = activeFilter.source == SmartSourceFilter.NXSHA
        if (isVegaActive && !forceNxshaOnly) {
            val vegaItems = runCatching {
                vegaProviderRepository?.searchAcrossEnabledProviders(
                    query = clean,
                    maxProviders = 16,
                    specificProviderId = specificId
                ).orEmpty()
            }.getOrDefault(emptyList())
            if (_searchQuery.value.trim().equals(clean, ignoreCase = true)) {
                val deduped = VegaProviderRepository.deduplicateRealTimeProviderItems(vegaItems, clean)
                val filtered = if (activeFilter.isDefault) {
                    deduped
                } else {
                    com.example.vega.SmartContentFilterEngine.filterAndSortMediaItems(
                        items = deduped,
                        filter = activeFilter,
                        preferredAudioLang = preferences.value.preferredAudioLanguage,
                        preferredQuality = preferences.value.preferredStreamQuality
                    )
                }
                _searchHints.value = filtered.take(6)
            }
            _isHintsLoading.value = false
            return
        }

        val catalogHints = runCatching { catalogRepository.fetchSmartHints(clean, limit = 6) }.getOrDefault(emptyList())
        if (_searchQuery.value.trim().equals(clean, ignoreCase = true)) {
            _searchHints.value = catalogHints.take(6)
        }
        _isHintsLoading.value = false
    }

    private suspend fun performSearch(query: String) {
        val clean = query.trim()
        if (clean.isEmpty()) {
            _isHintsLoading.value = false
            _isVegaExpandSearching.value = false
            _searchHints.value = emptyList()
            _vegaExpandSections.value = emptyList()
            _searchState.value = UiState.Success(emptyList())
            return
        }
        _searchState.value = UiState.Loading
        val activeFilter = _smartFilter.value
        val specificId = activeFilter.specificProviderId.ifBlank { null }
        val isVegaActive = vegaProviderRepository?.isVegaEffectivelyActiveOnce() == true
        val forceNxshaOnly = activeFilter.source == SmartSourceFilter.NXSHA
        val isExpandOn = isVegaActive && !forceNxshaOnly && (vegaProviderRepository.isVegaExpandEnabledOnce())

        if (!isExpandOn) {
            _vegaExpandSections.value = emptyList()
            _isVegaExpandSearching.value = false
        } else {
            _isVegaExpandSearching.value = true
        }

        if (isVegaActive && !forceNxshaOnly) {
            // 100% provider-direct real-time search results (posters & links straight from active Vega/CloudStream providers)
            val vegaItems = runCatching {
                if (isExpandOn) {
                    val sections = vegaProviderRepository?.searchExpandedByProvider(
                        query = clean,
                        onlyProviderId = specificId,
                        onProgress = { progressSections ->
                            if (_searchQuery.value.trim().equals(clean, ignoreCase = true)) {
                                _vegaExpandSections.value = progressSections
                            }
                        }
                    ).orEmpty()
                    if (_searchQuery.value.trim().equals(clean, ignoreCase = true)) {
                        _vegaExpandSections.value = sections
                        _isVegaExpandSearching.value = false
                    }
                    VegaProviderRepository.deduplicateRealTimeProviderItems(
                        items = sections.flatMap { it.items },
                        targetQuery = clean
                    )
                } else {
                    vegaProviderRepository?.searchAcrossEnabledProviders(
                        query = clean,
                        specificProviderId = specificId
                    ).orEmpty()
                }
            }.getOrDefault(emptyList())
            _isVegaExpandSearching.value = false
            if (!_searchQuery.value.trim().equals(clean, ignoreCase = true)) return
            val deduped = VegaProviderRepository.deduplicateRealTimeProviderItems(vegaItems, clean)
            _searchHints.value = deduped.take(6)
            _searchState.value = UiState.Success(deduped)
            return
        }

        val catalogRes = runCatching { catalogRepository.search(clean) }
        val catalogItems = catalogRes.getOrDefault(emptyList())
        _isVegaExpandSearching.value = false
        if (!_searchQuery.value.trim().equals(clean, ignoreCase = true)) return

        _searchHints.value = catalogItems.take(6)
        _searchState.value = UiState.Success(catalogItems)
    }

    fun loadDetails(media: MediaItem) {
        detailsLoadJob?.cancel()
        val hydratedMedia = catalogRepository.hydrateWithNxshaSync(media)
        refreshPreStreamTracks(hydratedMedia)
        detailsLoadJob = viewModelScope.launch {
            _detailsState.value = UiState.Loading
            _subtitlesState.value = emptyList()
            _subtitleStatusMessage.value = null
            val watchmodeActive = preferences.value.watchmodeEnabled &&
                providerRegistry.providers.value.firstOrNull { it.id == "watchmode_ott" }?.enabled == true
            val isVegaActive = vegaProviderRepository?.isVegaEffectivelyActiveOnce() == true

            val vegaDetailsDeferred = if (hydratedMedia.isFromVegaProvider || isVegaActive) {
                async {
                    runCatching { vegaProviderRepository?.loadRealTimeProviderDetails(hydratedMedia) }.getOrNull()
                }
            } else null

            val catalogResult = runCatching {
                catalogRepository.loadDetails(hydratedMedia, watchmodeEnabled = watchmodeActive)
            }
            val vegaDetails = vegaDetailsDeferred?.await()
            val catalogDetails = catalogResult.getOrNull()

            val mergedDetails = when {
                vegaDetails != null && catalogDetails != null -> {
                    val vItem = vegaDetails.item
                    val cItem = catalogDetails.item
                    val isVegaPrimary = hydratedMedia.isFromVegaProvider
                    val catalogTitleMatches = cItem.title.equals(vItem.title, ignoreCase = true) ||
                        cItem.title.contains(vItem.title, ignoreCase = true) ||
                        vItem.title.contains(cItem.title, ignoreCase = true)
                    val safeCatalog = !isVegaPrimary || catalogTitleMatches
                    val confirmedHindi = vItem.isHindiDubbed || (safeCatalog && cItem.isHindiDubbed)
                    val mergedItem = (if (isVegaPrimary) vItem else cItem).copy(
                        id = vItem.id.ifBlank { cItem.id },
                        imdbId = vItem.imdbId ?: if (safeCatalog) cItem.imdbId else null,
                        tmdbId = (if (safeCatalog) cItem.tmdbId else null) ?: vItem.tmdbId,
                        mediaType = if (vegaDetails.seasons.isNotEmpty()) MediaType.SERIES else vItem.mediaType,
                        title = if (isVegaPrimary) vItem.title.ifBlank { cItem.title } else cItem.title.ifBlank { vItem.title },
                        overview = if (isVegaPrimary) vItem.overview.ifBlank { if (safeCatalog) cItem.overview else "" } else vItem.overview.ifBlank { cItem.overview },
                        posterUrl = if (isVegaPrimary) vItem.posterUrl.ifBlank { if (safeCatalog) cItem.posterUrl else "" } else vItem.posterUrl.ifBlank { cItem.posterUrl },
                        backdropUrl = if (isVegaPrimary) vItem.backdropUrl.ifBlank { if (safeCatalog) cItem.backdropUrl else vItem.posterUrl } else vItem.backdropUrl.ifBlank { cItem.backdropUrl },
                        genres = if (safeCatalog) (vItem.genres + cItem.genres).distinct() else vItem.genres,
                        seasonCount = vegaDetails.seasons.size.takeIf { it > 0 } ?: if (safeCatalog) cItem.seasonCount else 0,
                        isHindiDubbed = confirmedHindi,
                        audioBadge = AudioLanguageResolver.resolveStrictAudioBadge(hasHindi = confirmedHindi),
                        originalLanguage = vItem.originalLanguage.ifBlank { if (safeCatalog) cItem.originalLanguage else "" },
                        sourceProviderId = vItem.sourceProviderId.ifBlank { hydratedMedia.sourceProviderId },
                        sourceProviderName = vItem.sourceProviderName.ifBlank { hydratedMedia.sourceProviderName },
                        sourcePostUrl = vItem.sourcePostUrl.ifBlank { hydratedMedia.sourcePostUrl },
                        attributionNote = vItem.attributionNote ?: if (safeCatalog) cItem.attributionNote else null
                    )
                    (if (isVegaPrimary && !safeCatalog) vegaDetails else catalogDetails).copy(
                        item = mergedItem,
                        seasons = if (isVegaPrimary) {
                            vegaDetails.seasons.ifEmpty { if (safeCatalog) catalogDetails.seasons else emptyList() }
                        } else {
                            catalogDetails.seasons.ifEmpty { vegaDetails.seasons }
                        },
                        attributionNote = vegaDetails.attributionNote ?: if (safeCatalog) catalogDetails.attributionNote else null
                    )
                }
                vegaDetails != null -> vegaDetails
                catalogDetails != null -> catalogDetails
                else -> null
            }

            if (mergedDetails != null) {
                _detailsState.value = UiState.Success(mergedDetails)
                refreshPreStreamTracks(mergedDetails.item)
                val needsPhotos = mergedDetails.cast.isNotEmpty() &&
                    mergedDetails.cast.any { it.photoUrl.isNullOrBlank() }
                if (needsPhotos) {
                    runCatching { catalogRepository.enrichDetailsCastPhotos(mergedDetails) }
                        .onSuccess { enriched ->
                            if (_detailsState.value is UiState.Success &&
                                (_detailsState.value as UiState.Success).data.item.mediaKey == enriched.item.mediaKey
                            ) {
                                _detailsState.value = UiState.Success(enriched)
                            }
                        }
                }
            } else {
                _detailsState.value = UiState.Success(
                    MediaDetails(item = hydratedMedia)
                )
            }
        }
    }

    private fun syncDetailsItemWithAudioOptions(
        mediaKey: String,
        audioOptions: List<Pair<String, String>>,
        isLiveVerified: Boolean
    ) {
        if (!isLiveVerified) return
        val currentState = _detailsState.value as? UiState.Success ?: return
        val currentItem = currentState.data.item
        if (currentItem.mediaKey != mediaKey) return

        val hasHindiOption = audioOptions.any { (code, label) ->
            code.equals("hi", ignoreCase = true) ||
                code.equals("hin", ignoreCase = true) ||
                label.contains("hindi", ignoreCase = true)
        }
        val newHasHindi = currentItem.isHindiDubbed || hasHindiOption
        val newBadge = AudioLanguageResolver.resolveStrictAudioBadge(hasHindi = newHasHindi)
        if (newHasHindi != currentItem.isHindiDubbed || newBadge != currentItem.audioBadge) {
            _detailsState.value = UiState.Success(
                currentState.data.copy(
                    item = currentItem.copy(
                        isHindiDubbed = newHasHindi,
                        audioBadge = newBadge
                    )
                )
            )
        }
    }

    fun refreshPreStreamTracks(
        media: MediaItem,
        seasonNumber: Int = 0,
        episodeNumber: Int = 0
    ) {
        preStreamInspectJob?.cancel()
        val hydratedMedia = catalogRepository.hydrateWithNxshaSync(media)
        _preStreamTracks.value = PreStreamTrackSummary(
            mediaKey = hydratedMedia.mediaKey,
            isInspecting = true,
            availableAudioOptions = emptyList(),
            availableQualityOptions = emptyList(),
            sourceNote = ""
        )
        preStreamInspectJob = viewModelScope.launch {
            val prefs = preferences.value
            val inspected = runCatching {
                centralProviderManager.inspectPreStreamTracks(
                    media = hydratedMedia,
                    seasonNumber = seasonNumber,
                    episodeNumber = episodeNumber,
                    syncedHubs = apiHubs.value,
                    preferredAudioLang = prefs.preferredAudioLanguage,
                    preferredQuality = prefs.preferredStreamQuality
                )
            }.getOrElse {
                PreStreamTrackSummary(
                    mediaKey = hydratedMedia.mediaKey,
                    isInspecting = false,
                    availableAudioOptions = emptyList(),
                    availableQualityOptions = emptyList(),
                    sourceNote = ""
                )
            }
            if (_preStreamTracks.value.mediaKey == hydratedMedia.mediaKey) {
                _preStreamTracks.value = inspected.copy(sourceNote = "")
                syncDetailsItemWithAudioOptions(
                    mediaKey = hydratedMedia.mediaKey,
                    audioOptions = inspected.availableAudioOptions,
                    isLiveVerified = inspected.isLiveSynced
                )
            }
        }
    }

    /**
     * Real-time telemetry bridge called from PlayerScreen whenever Nxsha (or ExoPlayer)
     * detects or switches live audio tracks, active audio labels, or video resolutions.
     */
    fun recordLiveNxshaTracks(
        media: MediaItem,
        seasonNumber: Int = 1,
        episodeNumber: Int = 1,
        audioTracks: List<Pair<String, String>> = emptyList(),
        activeAudioLabel: String = "",
        activeAudioCode: String = "",
        availableHeights: List<Int> = emptyList(),
        activeHeight: Int = 0,
        bitrateKbps: Int = 0
    ) {
        val snapshot = nxshaLiveTrackStore?.record(
            mediaKey = media.mediaKey,
            seasonNumber = seasonNumber.coerceAtLeast(1),
            episodeNumber = episodeNumber.coerceAtLeast(1),
            audioTracks = audioTracks,
            activeAudioLabel = activeAudioLabel,
            activeAudioCode = activeAudioCode,
            availableHeights = availableHeights,
            activeHeight = activeHeight,
            bitrateKbps = bitrateKbps
        )

        val currentSummary = _preStreamTracks.value
        if (snapshot != null && snapshot.hasLiveData && (currentSummary.mediaKey == media.mediaKey || currentSummary.mediaKey.isBlank())) {
            val runtimeMins = media.runtimeMinutes
                ?: if (media.mediaType == MediaType.SERIES) 45 else 120
            val syncedAudio = if (snapshot.audioTracks.isNotEmpty()) {
                playbackProvider.resolveTruthfulAudioOptionsForMedia(
                    media = media,
                    detectedAudioLabels = snapshot.audioTracks.map { it.second }
                )
            } else {
                emptyList()
            }
            val syncedQuality = if (snapshot.availableHeights.isNotEmpty()) {
                centralProviderManager.buildTruthfulQualityOptions(
                    rawResolutions = snapshot.availableHeights.map { "${it}p" },
                    runtimeMinutes = runtimeMins,
                    includeAutoWhenMultiple = false
                )
            } else if (snapshot.activeHeight > 0) {
                val activeCode = playbackProvider.resolveResolutionCode("${snapshot.activeHeight}p")
                val activeDisplay = snapshot.activeQualityLabel.ifBlank { activeCode }
                listOf(activeCode to activeDisplay)
            } else {
                currentSummary.availableQualityOptions
            }
            val strictActiveLabel = snapshot.activeAudioLabel.ifBlank {
                syncedAudio.firstOrNull()?.second.orEmpty()
            }
            _preStreamTracks.value = currentSummary.copy(
                mediaKey = media.mediaKey,
                isInspecting = false,
                availableAudioOptions = syncedAudio,
                availableQualityOptions = syncedQuality,
                sourceNote = "",
                isVerifiedManifest = true,
                isLiveSynced = true,
                activeAudioLabel = strictActiveLabel,
                activeQualityLabel = snapshot.activeQualityLabel.ifBlank { currentSummary.activeQualityLabel }
            )
            syncDetailsItemWithAudioOptions(
                mediaKey = media.mediaKey,
                audioOptions = syncedAudio,
                isLiveVerified = true
            )
        }
    }

    fun loadSubtitlesForMedia(
        context: Context,
        media: MediaItem,
        seasonNumber: Int = 0,
        episodeNumber: Int = 0
    ) {
        viewModelScope.launch {
            val isVegaActive = vegaProviderRepository?.isVegaEffectivelyActiveOnce() == true
            val summarySubs = _preStreamTracks.value
                .takeIf { it.mediaKey == media.mediaKey }
                ?.resolvedSubtitles
                .orEmpty()
            // Strict engine exclusivity: never query Nxsha orchestrator while Vega is active
            val orchestratedSubs = if (!isVegaActive && summarySubs.isEmpty() && providerOrchestrator != null) {
                runCatching {
                    providerOrchestrator.resolvePlayback(
                        media = media,
                        seasonNumber = seasonNumber,
                        episodeNumber = episodeNumber,
                        preferredAudioLang = preferences.value.preferredAudioLanguage
                    ).getOrNull()?.subtitles.orEmpty()
                }.getOrDefault(emptyList())
            } else emptyList()
            val directSubs = (summarySubs + orchestratedSubs).distinctBy { it.fileId }

            runCatching {
                catalogRepository.loadSubtitlesForPlayback(
                    context = context,
                    media = media,
                    seasonNumber = seasonNumber,
                    episodeNumber = episodeNumber
                )
            }.onSuccess { (result, candidates) ->
                val merged = (directSubs + candidates).distinctBy { it.fileId }
                _subtitlesState.value = merged
                _subtitleStatusMessage.value = if (merged.isNotEmpty() && candidates.isEmpty()) {
                    "${merged.size} subtitle(s) ready"
                } else {
                    result.statusMessage
                }
            }.onFailure {
                _subtitlesState.value = directSubs
                _subtitleStatusMessage.value = if (directSubs.isNotEmpty()) {
                    "${directSubs.size} subtitle(s) ready"
                } else if (isVegaActive) {
                    "Using provider built-in subtitles"
                } else {
                    "Using Nxsha built-in subtitles"
                }
            }
        }
    }

    fun isInWatchlist(mediaKey: String): Boolean {
        val state = watchlistState.value
        return state is UiState.Success && state.data.any { it.id == mediaKey }
    }

    fun toggleWatchlist(item: MediaItem) {
        viewModelScope.launch {
            val currentlySaved = isInWatchlist(item.mediaKey)
            val result = if (currentlySaved) {
                libraryRepository.removeFromWatchlist(item.mediaKey)
            } else {
                libraryRepository.addToWatchlist(item)
            }
            result.onSuccess {
                _snackbarEvents.tryEmit(
                    if (currentlySaved) "Removed from My List" else "Added to My List"
                )
            }.onFailure { e ->
                _snackbarEvents.tryEmit(e.localizedMessage ?: "Could not update My List")
            }
        }
    }

    fun recordPlaybackProgress(
        item: MediaItem,
        seasonNumber: Int,
        episodeNumber: Int,
        episodeTitle: String,
        positionMs: Long,
        durationMs: Long,
        serverName: String
    ) {
        if (durationMs <= 0L && positionMs <= 0L) return
        val safePos = positionMs.coerceAtLeast(0L)
        val safeDur = durationMs.coerceAtLeast(safePos)
        val completed = safeDur >= 30_000L && safePos >= (safeDur * 0.94).toLong()
        viewModelScope.launch {
            kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                runCatching {
                    libraryRepository.upsertWatchHistory(
                        item = item,
                        seasonNumber = seasonNumber,
                        episodeNumber = episodeNumber,
                        episodeTitle = episodeTitle,
                        positionMs = safePos,
                        durationMs = safeDur,
                        completed = completed,
                        serverName = serverName
                    )
                }
                runCatching {
                    continueWatchingRepository?.saveProgress(
                        media = item,
                        positionMs = safePos,
                        durationMs = safeDur,
                        seasonNumber = seasonNumber.takeIf { it > 0 },
                        episodeNumber = episodeNumber.takeIf { it > 0 },
                        episodeTitle = episodeTitle.takeIf { it.isNotBlank() },
                        providerName = serverName.takeIf { it.isNotBlank() }
                    )
                }
            }
        }
    }

    fun removeFromWatchHistory(mediaKey: String) {
        viewModelScope.launch {
            continueWatchingRepository?.remove(mediaKey)
            libraryRepository.removeFromWatchHistory(mediaKey)
                .onSuccess { _snackbarEvents.tryEmit("Removed from history") }
                .onFailure { _snackbarEvents.tryEmit("Failed to remove item") }
        }
    }

    fun clearWatchHistory() {
        viewModelScope.launch {
            continueWatchingRepository?.clearAll()
            libraryRepository.clearWatchHistory()
                .onSuccess { _snackbarEvents.tryEmit("Watch history cleared") }
                .onFailure { _snackbarEvents.tryEmit("Failed to clear history") }
        }
    }

    fun getResumePosition(mediaKey: String): WatchHistoryItem? {
        val state = watchHistoryState.value
        val fromHistory = if (state is UiState.Success) state.data.firstOrNull { it.id == mediaKey } else null
        return fromHistory ?: episodeProgressMap.value[mediaKey]
    }

    fun getEpisodeResumePosition(
        mediaKey: String,
        seasonNumber: Int,
        episodeNumber: Int
    ): WatchHistoryItem? {
        if (seasonNumber > 0 && episodeNumber > 0) {
            val epKey = ContinueWatchingRepository.buildEpisodeKey(mediaKey, seasonNumber, episodeNumber)
            val epEntry = episodeProgressMap.value[epKey]
            if (epEntry != null) return epEntry
        }
        val parent = getResumePosition(mediaKey) ?: return null
        return if (seasonNumber > 0 && episodeNumber > 0) {
            parent.takeIf { it.seasonNumber == seasonNumber && it.episodeNumber == episodeNumber }
        } else {
            parent
        }
    }

    fun resolvePlaybackServers(
        media: MediaItem,
        seasonNumber: Int = 0,
        episodeNumber: Int = 0,
        preferredLang: String = preferences.value.preferredAudioLanguage,
        preferredSub: String = preferences.value.preferredSubtitleLanguage,
        preferredQuality: String? = null,
        serverPriority: String = preferences.value.preferredServerPriority
    ): List<PlaybackServer> {
        val localOfflineUrl = media.previewStreamUrl?.takeIf { it.startsWith("file://") }
        if (localOfflineUrl != null) {
            return listOf(
                PlaybackServer(
                    id = "offline_local",
                    name = "Offline Storage",
                    qualityBadge = "Local",
                    providerType = StreamProviderType.DIRECT_MP4,
                    streamUrl = localOfflineUrl,
                    isAuthorized = true,
                    isPrimaryMirror = true
                )
            )
        }
        val prefs = preferences.value
        val net = runCatching { networkSnapshotProvider() }.getOrDefault(NetworkSnapshot())
        val decision = NetworkQualityAdvisor.resolveDecision(
            requestedQuality = preferredQuality ?: prefs.preferredStreamQuality,
            dataSaverEnabled = prefs.dataSaverEnabled,
            preferredMaxQuality = prefs.preferredMaxQuality,
            network = net
        )
        val allCandidates = centralProviderManager.resolveCandidates(
            media = media,
            seasonNumber = seasonNumber,
            episodeNumber = episodeNumber,
            preferredAudioLang = preferredLang,
            preferredSub = preferredSub,
            effectiveResolutionCode = decision.effectiveResolutionCode,
            serverPriority = serverPriority,
            syncedHubs = apiHubs.value,
            preferredProviderId = NxshaProvider.PROVIDER_ID,
            preferredNxshaServer = prefs.preferredNxshaServer,
            nxshaOneServerOnly = prefs.nxshaOneServerOnly,
            nxshaDisableDownloadButton = prefs.nxshaDisableDownloadButton,
            nxshaDisableAppAd = prefs.nxshaDisableAppAd
        )
        return if (prefs.autoSourceSelection) {
            centralProviderManager.rankCompatibleSources(
                servers = allCandidates,
                probesById = _repoServerProbes.value,
                requestedAudioLang = preferredLang,
                targetResolutionCode = decision.effectiveResolutionCode
            )
        } else {
            allCandidates
        }
    }

    suspend fun resolvePlaybackServersAsync(
        media: MediaItem,
        seasonNumber: Int = 0,
        episodeNumber: Int = 0,
        preferredLang: String = preferences.value.preferredAudioLanguage,
        preferredSub: String = preferences.value.preferredSubtitleLanguage,
        preferredQuality: String? = null,
        serverPriority: String = preferences.value.preferredServerPriority,
        forceRefresh: Boolean = false
    ): List<PlaybackServer> {
        val localOfflineUrl = media.previewStreamUrl?.takeIf { it.startsWith("file://") }
        if (localOfflineUrl != null) {
            return listOf(
                PlaybackServer(
                    id = "offline_local",
                    name = "Offline Storage",
                    qualityBadge = "Local",
                    providerType = StreamProviderType.DIRECT_MP4,
                    streamUrl = localOfflineUrl,
                    isAuthorized = true,
                    isPrimaryMirror = true
                )
            )
        }
        val isRefresh = forceRefresh || serverPriority.startsWith("refresh:")
        val cleanPriority = serverPriority.removePrefix("refresh:").ifBlank {
            preferences.value.preferredServerPriority
        }
        val prefs = preferences.value
        val net = runCatching { networkSnapshotProvider() }.getOrDefault(NetworkSnapshot())
        val decision = NetworkQualityAdvisor.resolveDecision(
            requestedQuality = preferredQuality ?: prefs.preferredStreamQuality,
            dataSaverEnabled = prefs.dataSaverEnabled,
            preferredMaxQuality = prefs.preferredMaxQuality,
            network = net
        )
        val allCandidates = centralProviderManager.resolveCandidatesAsync(
            media = media,
            seasonNumber = seasonNumber,
            episodeNumber = episodeNumber,
            preferredAudioLang = preferredLang,
            preferredSub = preferredSub,
            effectiveResolutionCode = decision.effectiveResolutionCode,
            serverPriority = cleanPriority,
            syncedHubs = apiHubs.value,
            preferredProviderId = NxshaProvider.PROVIDER_ID,
            allowAutoFailover = prefs.autoProviderFallback,
            forceRefresh = isRefresh,
            preferredNxshaServer = prefs.preferredNxshaServer,
            nxshaOneServerOnly = prefs.nxshaOneServerOnly,
            nxshaDisableDownloadButton = prefs.nxshaDisableDownloadButton,
            nxshaDisableAppAd = prefs.nxshaDisableAppAd
        )
        return if (prefs.autoSourceSelection && !vegaEffectiveActive.value) {
            centralProviderManager.rankCompatibleSources(
                servers = allCandidates,
                probesById = _repoServerProbes.value,
                requestedAudioLang = preferredLang,
                targetResolutionCode = decision.effectiveResolutionCode
            )
        } else {
            allCandidates
        }
    }

    /**
     * Unified Auto runtime failover: fetches Nxsha streaming backup servers when Vega streams
     * fail during active playback so the user never hits a dead end on supported titles.
     */
    suspend fun resolveFailoverServersAsync(
        media: MediaItem,
        seasonNumber: Int = 0,
        episodeNumber: Int = 0,
        preferredLang: String = preferences.value.preferredAudioLanguage,
        preferredSub: String = preferences.value.preferredSubtitleLanguage,
        preferredQuality: String? = null,
        serverPriority: String = preferences.value.preferredServerPriority
    ): List<PlaybackServer> {
        if (media.previewStreamUrl?.startsWith("file://") == true) return emptyList()
        val prefs = preferences.value
        val net = runCatching { networkSnapshotProvider() }.getOrDefault(NetworkSnapshot())
        val decision = NetworkQualityAdvisor.resolveDecision(
            requestedQuality = preferredQuality ?: prefs.preferredStreamQuality,
            dataSaverEnabled = prefs.dataSaverEnabled,
            preferredMaxQuality = prefs.preferredMaxQuality,
            network = net
        )
        return centralProviderManager.resolveNxshaFailoverCandidatesAsync(
            media = media,
            seasonNumber = seasonNumber,
            episodeNumber = episodeNumber,
            preferredAudioLang = preferredLang,
            preferredSub = preferredSub,
            effectiveResolutionCode = decision.effectiveResolutionCode,
            serverPriority = serverPriority,
            syncedHubs = apiHubs.value,
            preferredNxshaServer = prefs.preferredNxshaServer,
            nxshaOneServerOnly = prefs.nxshaOneServerOnly,
            nxshaDisableDownloadButton = prefs.nxshaDisableDownloadButton,
            nxshaDisableAppAd = prefs.nxshaDisableAppAd
        )
    }

    fun reportServerHealth(serverId: String, succeeded: Boolean, httpCode: Int = 200) {
        centralProviderManager.recordProviderResult(
            providerKey = serverId,
            succeeded = succeeded,
            httpCode = httpCode
        )
        providerRegistry.recordServerPlaybackOutcome(serverId, succeeded, httpCode)
    }

    fun resolveDownloadOptions(
        media: MediaItem,
        seasonNumber: Int = 0,
        episodeNumber: Int = 0,
        preferredLang: String = preferences.value.preferredAudioLanguage,
        @Suppress("UNUSED_PARAMETER")
        preferredRepoId: String = NxshaProvider.PROVIDER_ID
    ): List<DownloadOption> {
        val summary = _preStreamTracks.value.takeIf { it.mediaKey == media.mediaKey }
        val cachedVega = vegaProviderRepository
            ?.getCachedDownloadsForMedia(media, seasonNumber, episodeNumber)
            .orEmpty()
        val summaryOpts = summary?.resolvedDownloadOptions.orEmpty()
        return filterDirectVegaDownloads(cachedVega + summaryOpts, preferredLang)
    }

    suspend fun resolveDownloadOptionsAsync(
        media: MediaItem,
        seasonNumber: Int = 0,
        episodeNumber: Int = 0,
        preferredLang: String = preferences.value.preferredAudioLanguage
    ): List<DownloadOption> {
        val prefs = preferences.value
        val vegaDownloads = runCatching {
            vegaProviderRepository?.resolveDownloadsForMedia(
                media = media,
                seasonNumber = seasonNumber,
                episodeNumber = episodeNumber,
                preferredAudioLang = preferredLang,
                preferredQuality = prefs.preferredStreamQuality
            ).orEmpty()
        }.getOrDefault(emptyList())
        return filterDirectVegaDownloads(vegaDownloads, preferredLang)
    }

    /**
     * Resolves and probes Vega download candidates with bounded concurrency (`Semaphore(3)`).
     * Separates genuinely reachable video/HLS sources from HTTP 403 / 429 / HTML / blocked sources
     * so broken entries are never shown as healthy download buttons.
     */
    suspend fun resolveVerifiedDownloadCandidates(
        media: MediaItem,
        seasonNumber: Int = 0,
        episodeNumber: Int = 0,
        preferredLang: String = preferences.value.preferredAudioLanguage
    ): Pair<List<DownloadOption>, List<UnavailableSourceEntry>> {
        val rawOptions = resolveDownloadOptionsAsync(media, seasonNumber, episodeNumber, preferredLang)
        val healthTracker = vegaProviderRepository?.healthTracker ?: VegaProviderHealthTracker.shared
        val unavailable = mutableListOf<UnavailableSourceEntry>()

        // Include enabled downloading providers currently in runtime cooldown
        unavailableVegaProviders.value.forEach { entry ->
            unavailable.add(entry)
        }

        if (rawOptions.isEmpty()) {
            return emptyList<DownloadOption>() to unavailable.distinctBy { it.id }
        }

        val probeSemaphore = Semaphore(3)
        val probedPairs = coroutineScope {
            rawOptions.take(12).map { opt ->
                async(kotlinx.coroutines.Dispatchers.IO) {
                    probeSemaphore.withPermit {
                        if (healthTracker.isUrlOrProviderUnavailable(opt.downloadUrl, opt.providerRepoId)) {
                            val st = healthTracker.getUrlStatus(opt.downloadUrl)
                                ?: healthTracker.getProviderStatus(opt.providerRepoId)
                            null to UnavailableSourceEntry(
                                id = "${opt.providerRepoId}_${opt.resolutionCode}_${opt.downloadUrl.hashCode()}",
                                providerId = com.example.vega.VegaProviderIds.extractVegaValue(opt.providerRepoId),
                                providerName = opt.providerRepoName.ifBlank { opt.providerServerName },
                                reason = st?.reason?.ifBlank { "Temporarily unavailable" } ?: "Temporarily unavailable",
                                httpStatusCode = st?.httpStatusCode,
                                url = opt.downloadUrl,
                                retryAfterSeconds = st?.remainingCooldownSeconds ?: 0L
                            )
                        } else {
                            val probe = downloadRepository.probeDownloadUrl(opt)
                            if (probe.isHealthy) {
                                val updatedSizeLabel = if (probe.contentLengthBytes >= 2L * 1024L * 1024L) {
                                    val mb = probe.contentLengthBytes / (1024.0 * 1024.0)
                                    if (mb >= 1024.0) {
                                        String.format(java.util.Locale.US, "%.2f GB", mb / 1024.0)
                                    } else {
                                        String.format(java.util.Locale.US, "%.0f MB", mb)
                                    }
                                } else {
                                    val hasExplicitSize = Regex("\\b\\d+(\\.\\d+)?\\s*(MB|GB)\\b", RegexOption.IGNORE_CASE)
                                        .containsMatchIn(opt.estimatedSizeLabel)
                                    if (hasExplicitSize) {
                                        opt.estimatedSizeLabel
                                    } else {
                                        val estMins = media.runtimeMinutes?.takeIf { it > 0 }
                                            ?: if (media.mediaType == MediaType.SERIES) 45 else 120
                                        PlaybackProvider.estimateMediaFileSizeLabel(opt.resolutionCode, estMins)
                                    }
                                }
                                val updatedOpt = opt.copy(
                                    downloadUrl = probe.resolvedUrl.ifBlank { opt.downloadUrl },
                                    estimatedSizeLabel = updatedSizeLabel
                                )
                                updatedOpt to null
                            } else {
                                null to UnavailableSourceEntry(
                                    id = "${opt.providerRepoId}_${opt.resolutionCode}_${opt.downloadUrl.hashCode()}",
                                    providerId = com.example.vega.VegaProviderIds.extractVegaValue(opt.providerRepoId),
                                    providerName = opt.providerRepoName.ifBlank { opt.providerServerName },
                                    reason = probe.errorReason.ifBlank { "Source unavailable" },
                                    httpStatusCode = probe.httpCode.takeIf { it > 0 },
                                    url = opt.downloadUrl,
                                    retryAfterSeconds = probe.retryAfterSeconds ?: 0L
                                )
                            }
                        }
                    }
                }
            }.awaitAll()
        }

        val healthy = probedPairs.mapNotNull { (opt, unavail) ->
            if (unavail == null) opt else null
        }
        probedPairs.mapNotNull { it.second }.forEach { unavailable.add(it) }

        return healthy to unavailable.distinctBy { "${it.providerId}|${it.url}|${it.reason}" }
    }

    fun activateVegaProviderForDownloads(
        providerId: String,
        media: MediaItem,
        seasonNumber: Int = 0,
        episodeNumber: Int = 0,
        preferredLang: String = preferences.value.preferredAudioLanguage,
        onResolved: (List<DownloadOption>, List<UnavailableSourceEntry>) -> Unit = { _, _ -> }
    ) {
        val repo = vegaProviderRepository ?: return
        viewModelScope.launch {
            runCatching {
                repo.activateProviderForDownloads(providerId)
                scheduleCloudProviderSettingsSave()
                refreshActiveDetailsAfterEngineSwitch()
                val (healthy, unavailable) = resolveVerifiedDownloadCandidates(
                    media = media,
                    seasonNumber = seasonNumber,
                    episodeNumber = episodeNumber,
                    preferredLang = preferredLang
                )
                onResolved(healthy, unavailable)
            }.onFailure { err ->
                _snackbarEvents.tryEmit(err.localizedMessage ?: "Unable to activate smart provider")
                onResolved(emptyList(), emptyList())
            }
        }
    }

    private fun filterDirectVegaDownloads(
        options: List<DownloadOption>,
        preferredLang: String,
        preferredQuality: String = preferences.value.preferredStreamQuality
    ): List<DownloadOption> {
        val targetCode = NxshaAudioPolicy.normalizeCode(preferredLang)
        val isAutoRes = preferredQuality.isBlank() || preferredQuality.equals("auto", ignoreCase = true)
        val targetResCode = com.example.vega.VegaEngineService.normalizeResolutionCode(preferredQuality)
        val targetHeight = com.example.data.playback.NxshaResolutionPolicy.parseHeight(targetResCode) ?: 480
        val healthTracker = vegaProviderRepository?.healthTracker ?: VegaProviderHealthTracker.shared
        // Nxsha is strictly streaming-only: never return Nxsha in-player or embed download options
        val valid = options.filter {
            it.isAuthorizedDirect &&
                it.isDirectFile &&
                !it.isNxshaInPlayerDownload &&
                !it.providerRepoId.equals(NxshaProvider.PROVIDER_ID, ignoreCase = true) &&
                !it.downloadUrl.contains("nxsha.space/embed/", ignoreCase = true) &&
                it.downloadUrl.isNotBlank() &&
                !healthTracker.isUrlOrProviderUnavailable(it.downloadUrl, it.providerRepoId)
        }
        if (valid.isEmpty()) return emptyList()

        return valid.sortedWith(
            compareBy<DownloadOption> { opt ->
                val optCode = NxshaAudioPolicy.normalizeCode(opt.audioLabel)
                when (targetCode) {
                    NxshaAudioPolicy.CODE_ENG -> when (optCode) {
                        NxshaAudioPolicy.CODE_ENG -> 0
                        NxshaAudioPolicy.CODE_HINDI -> 1
                        else -> 2
                    }
                    NxshaAudioPolicy.CODE_DEFAULT -> when (optCode) {
                        NxshaAudioPolicy.CODE_DEFAULT -> 0
                        NxshaAudioPolicy.CODE_HINDI -> 1
                        NxshaAudioPolicy.CODE_ENG -> 2
                        else -> 3
                    }
                    else -> when (optCode) {
                        NxshaAudioPolicy.CODE_HINDI -> 0
                        NxshaAudioPolicy.CODE_ENG -> 1
                        else -> 2
                    }
                }
            }.thenBy { opt ->
                val code = com.example.vega.VegaEngineService.normalizeResolutionCode(opt.resolutionCode)
                if (code == targetResCode) 0
                else if (!isAutoRes && targetResCode != "480p") {
                    val h = com.example.data.playback.NxshaResolutionPolicy.parseHeight(code) ?: 0
                    if (h > 0) kotlin.math.abs(h - targetHeight) + 10 else 2000
                } else {
                    com.example.data.playback.NxshaResolutionPolicy.rankNear480pOrMore(code) + 1
                }
            }
        ).distinctBy { "${it.providerRepoId.lowercase()}|${it.providerServerName.lowercase()}|${it.resolutionCode.lowercase()}|${it.audioLabel.lowercase()}" }
    }

    fun startDownload(
        media: MediaItem,
        option: DownloadOption,
        seasonNumber: Int = 0,
        episodeNumber: Int = 0,
        episodeTitle: String = "",
        onReady: (DownloadRecord) -> Unit = {}
    ) {
        viewModelScope.launch {
            runCatching {
                val prefs = preferences.value
                val audioCode = PlaybackProvider.SUPPORTED_LANGUAGES.firstOrNull {
                    it.second.equals(option.audioLabel, ignoreCase = true) ||
                        it.first.equals(option.audioLabel, ignoreCase = true)
                }?.first ?: prefs.preferredAudioLanguage

                // Strict Vega-only: gather backup Vega options (NEVER query Nxsha for downloads)
                val vegaFallbacks = resolveDownloadOptions(
                    media = media,
                    seasonNumber = seasonNumber,
                    episodeNumber = episodeNumber,
                    preferredLang = audioCode
                ).filter {
                    it.downloadUrl.trim() != option.downloadUrl.trim() &&
                        !it.providerRepoId.equals(NxshaProvider.PROVIDER_ID, ignoreCase = true)
                }

                downloadRepository.startOrSaveDownload(
                    media = media,
                    option = option,
                    seasonNumber = seasonNumber,
                    episodeNumber = episodeNumber,
                    episodeTitle = episodeTitle,
                    candidateServers = emptyList(),
                    preferredAudioLang = audioCode,
                    fallbackOptions = vegaFallbacks,
                    validateBeforeEnqueue = true
                )
            }.onSuccess { record ->
                val message = when (record.state) {
                    DownloadState.FAILED -> record.errorMessage ?: "Download unavailable from repository sources"
                    DownloadState.COMPLETED -> "Already downloaded (${record.resolution} · ${record.audioLabel})"
                    DownloadState.QUEUED, DownloadState.DOWNLOADING ->
                        "Downloading ${media.title} (${record.resolution} · ${record.audioLabel})"
                    DownloadState.PAUSED -> "Download paused (${record.resolution} · ${record.audioLabel})"
                    DownloadState.EXTERNAL_LINK -> "Direct download unavailable for this content. Try another Vega or CloudStream provider."
                }
                _snackbarEvents.tryEmit(message)
                refreshDownloadsStorageBytes()
                onReady(record)
            }.onFailure { e ->
                _snackbarEvents.tryEmit(e.localizedMessage ?: "Unable to start download")
            }
        }
    }

    fun retryUnavailableVegaProvider(providerId: String) {
        val repo = vegaProviderRepository ?: return
        viewModelScope.launch {
            repo.retryUnavailableProvider(providerId)
            repo.testProviderCompatibility(providerId)
            refreshActiveDetailsAfterEngineSwitch()
            _snackbarEvents.tryEmit("Retrying $providerId...")
        }
    }

    fun pauseDownload(recordId: String) {
        viewModelScope.launch {
            downloadRepository.pauseDownload(recordId)
            _snackbarEvents.tryEmit("Download paused")
        }
    }

    fun resumeDownload(recordId: String) {
        viewModelScope.launch {
            downloadRepository.resumeDownload(recordId)
            _snackbarEvents.tryEmit("Resuming download...")
        }
    }

    fun retryDownload(recordId: String) {
        viewModelScope.launch {
            downloadRepository.retryDownload(recordId)
            _snackbarEvents.tryEmit("Retrying download...")
        }
    }

    fun cancelDownload(recordId: String, downloadManagerId: Long = -1L) {
        viewModelScope.launch {
            downloadRepository.cancelDownload(recordId, downloadManagerId)
            _snackbarEvents.tryEmit("Download cancelled")
        }
    }

    fun removeDownload(recordId: String, downloadManagerId: Long = -1L) {
        viewModelScope.launch {
            downloadRepository.removeDownload(recordId, downloadManagerId)
            refreshDownloadsStorageBytes()
            _snackbarEvents.tryEmit("Removed from Downloads")
        }
    }

    fun clearAllDownloads() {
        viewModelScope.launch {
            downloadRepository.clearAllDownloads()
            refreshDownloadsStorageBytes()
            _snackbarEvents.tryEmit("Downloads cleared")
        }
    }

    fun refreshDownloadStatuses() {
        viewModelScope.launch {
            downloadRepository.refreshDownloadStatuses()
            refreshDownloadsStorageBytes()
        }
    }

    fun refreshDownloadsStorageBytes() {
        viewModelScope.launch {
            _downloadsStorageBytes.value = runCatching {
                downloadRepository.computeTotalDownloadsBytes()
            }.getOrDefault(0L)
            _availableStorageBytes.value = runCatching {
                downloadRepository.computeAvailableStorageBytes()
            }.getOrDefault(0L)
        }
    }

    suspend fun probeServersSimultaneously(servers: List<PlaybackServer>): List<ServerProbeResult> {
        return runCatching {
            centralProviderManager.probeCandidatesControlled(servers)
        }.getOrDefault(emptyList())
    }

    fun runLiveProviderHealthCheck(silent: Boolean = false) {
        viewModelScope.launch {
            if (_isProbingServers.value) return@launch
            _isProbingServers.value = true
            runCatching {
                val orchestrator = providerOrchestrator ?: return@runCatching
                val checks = orchestrator.checkAllProvidersHealth()
                _providerHealthChecks.value = checks
                providerRegistry.recordProviderHealthChecks(checks)
                if (!silent) {
                    val nxshaHealth = checks[NxshaProvider.PROVIDER_ID]
                    val msg = if (nxshaHealth?.status == ProviderHealthStatus.HEALTHY || nxshaHealth?.status == ProviderHealthStatus.SLOW) {
                        "Nxsha online (${nxshaHealth.latencyMs} ms)"
                    } else {
                        nxshaHealth?.message ?: "Nxsha health check complete"
                    }
                    _snackbarEvents.tryEmit(msg)
                }
            }.onFailure { err ->
                if (!silent) {
                    _snackbarEvents.tryEmit(err.localizedMessage ?: "Nxsha health check failed")
                }
            }
            _isProbingServers.value = false
        }
    }

    fun probeAllConfiguredHubs(silent: Boolean = false) {
        runLiveProviderHealthCheck(silent = silent)
    }

    private fun refreshActiveDetailsAfterEngineSwitch() {
        providerOrchestrator?.clearSessionCache()
        val activeItem = (_detailsState.value as? UiState.Success)?.data?.item ?: return
        refreshPreStreamTracks(activeItem)
    }

    private fun refreshCatalogAndSearchAfterProviderChange(removedOrDisabledProviderId: String? = null) {
        if (!removedOrDisabledProviderId.isNullOrBlank() &&
            _smartFilter.value.specificProviderId.equals(removedOrDisabledProviderId.trim(), ignoreCase = true)
        ) {
            _smartFilter.value = _smartFilter.value.copy(specificProviderId = "")
        }
        _searchHints.value = emptyList()
        _vegaExpandSections.value = emptyList()
        providerRefreshJob?.cancel()
        providerRefreshJob = viewModelScope.launch {
            delay(320L)
            refreshHome(silent = true)
            loadFilms(_filmsGenre.value)
            loadSeries(_seriesGenre.value)
            val activeQuery = _searchQuery.value.trim()
            if (activeQuery.length >= 2) {
                performSearch(activeQuery)
            }
        }
    }

    /**
     * Explicit engine selector for Nxsha Engine.
     * Turning Nxsha ON turns Vega Master OFF (remembering individual Vega provider switches).
     * Turning Nxsha OFF delegates to enabling Vega Master.
     */
    fun setNxshaEngineEnabled(enabled: Boolean) {
        if (!enabled) {
            setVegaMasterEnabled(true)
            return
        }
        viewModelScope.launch {
            vegaProviderRepository?.setVegaMasterEnabled(false)
            scheduleCloudProviderSettingsSave()
            refreshActiveDetailsAfterEngineSwitch()
            _snackbarEvents.tryEmit("Nxsha active · Custom repositories OFF")
        }
    }

    fun setVegaMasterEnabled(enabled: Boolean) {
        viewModelScope.launch {
            vegaProviderRepository?.setVegaMasterEnabled(enabled)
            scheduleCloudProviderSettingsSave()
            if (!enabled) {
                _vegaExpandSections.value = emptyList()
                _isVegaExpandSearching.value = false
            }
            refreshActiveDetailsAfterEngineSwitch()
            if (enabled) {
                viewModelScope.launch {
                    runCatching { vegaProviderRepository?.syncAllRepositories() }
                    testAllVegaProviders(onlyEnabled = true, skipRecentlyTestedHours = 6, silentStart = true)
                }
            }
            val nowVegaActive = vegaProviderRepository?.isVegaEffectivelyActiveOnce() == true
            val snackMsg = when {
                nowVegaActive -> "Repositories active · Ranking enabled providers..."
                enabled && installedRepositories.value.isEmpty() ->
                    "Add a Vega or CloudStream repository in Manage Providers first"
                else -> "Nxsha active · Custom repositories OFF"
            }
            _snackbarEvents.tryEmit(snackMsg)
            if (_searchQuery.value.trim().length >= 2) {
                performSearch(_searchQuery.value)
            }
        }
    }

    suspend fun refreshVegaServerLink(
        media: MediaItem,
        seasonNumber: Int,
        episodeNumber: Int,
        providerId: String,
        preferredLang: String,
        preferredQuality: String
    ): List<PlaybackServer> {
        val repo = vegaProviderRepository ?: return emptyList()
        return runCatching {
            repo.refreshStreamingForProvider(
                providerId = providerId,
                media = media,
                seasonNumber = seasonNumber,
                episodeNumber = episodeNumber,
                preferredAudioLang = preferredLang,
                preferredQuality = preferredQuality
            )
        }.getOrDefault(emptyList())
    }

    fun setVegaExpandEnabled(enabled: Boolean) {
        viewModelScope.launch {
            vegaProviderRepository?.setVegaExpandEnabled(enabled, autoActivateVegaIfNeeded = true)
            scheduleCloudProviderSettingsSave()
            if (!enabled) {
                _vegaExpandSections.value = emptyList()
                _isVegaExpandSearching.value = false
            }
            refreshActiveDetailsAfterEngineSwitch()
            _snackbarEvents.tryEmit(
                if (enabled) "Expand Search ON · Separate live sections per enabled provider"
                else "Expand Search OFF · Unified provider search active"
            )
            if (_searchQuery.value.trim().length >= 2) {
                performSearch(_searchQuery.value)
            }
        }
    }

    fun retryVegaExpandProvider(providerId: String) {
        val repo = vegaProviderRepository ?: return
        viewModelScope.launch {
            repo.retryUnavailableProvider(providerId)
            val currentQuery = _searchQuery.value.trim()
            if (currentQuery.length >= 2) {
                _snackbarEvents.tryEmit("Retrying $providerId for \"$currentQuery\"...")
                performSearch(currentQuery)
            } else {
                repo.testProviderCompatibility(providerId)
            }
        }
    }

    fun setVegaProviderEnabled(providerId: String, enabled: Boolean) {
        viewModelScope.launch {
            vegaProviderRepository?.setProviderEnabled(providerId, enabled)
            scheduleCloudProviderSettingsSave()
            refreshActiveDetailsAfterEngineSwitch()
            refreshCatalogAndSearchAfterProviderChange(if (!enabled) providerId else null)
            val name = vegaProviders.value.firstOrNull { it.manifest.value == providerId }?.manifest?.displayName ?: providerId
            val nowVegaActive = vegaProviderRepository?.isVegaEffectivelyActiveOnce() == true
            _snackbarEvents.tryEmit(
                when {
                    enabled -> "$name ON"
                    !nowVegaActive -> "$name OFF · Nxsha re-enabled"
                    else -> "$name disabled"
                }
            )
        }
    }

    fun enableAllVegaProviders() {
        viewModelScope.launch {
            if (vegaProviders.value.none { !it.manifest.disabled }) {
                _snackbarEvents.tryEmit("Add a Vega or CloudStream repository first")
                return@launch
            }
            vegaProviderRepository?.enableAllCompatibleProviders()
            scheduleCloudProviderSettingsSave()
            refreshActiveDetailsAfterEngineSwitch()
            refreshCatalogAndSearchAfterProviderChange()
            viewModelScope.launch {
                runCatching { vegaProviderRepository?.syncAllRepositories() }
                testAllVegaProviders(onlyEnabled = true, skipRecentlyTestedHours = 6, silentStart = true)
            }
            _snackbarEvents.tryEmit("All compatible providers ON · Verifying in background...")
        }
    }

    fun disableAllVegaProviders() {
        viewModelScope.launch {
            vegaProviderRepository?.disableAllProviders()
            scheduleCloudProviderSettingsSave()
            refreshActiveDetailsAfterEngineSwitch()
            _smartFilter.value = _smartFilter.value.copy(specificProviderId = "")
            refreshCatalogAndSearchAfterProviderChange()
            _snackbarEvents.tryEmit("All providers OFF · Nxsha active")
        }
    }

    fun enableRecommendedVegaProviders() {
        viewModelScope.launch {
            if (vegaProviders.value.none { !it.manifest.disabled }) {
                _snackbarEvents.tryEmit("Add a Vega or CloudStream repository first")
                return@launch
            }
            vegaProviderRepository?.enableRecommendedProviders()
            scheduleCloudProviderSettingsSave()
            refreshActiveDetailsAfterEngineSwitch()
            refreshCatalogAndSearchAfterProviderChange()
            viewModelScope.launch {
                runCatching { vegaProviderRepository?.syncAllRepositories() }
                testAllVegaProviders(onlyEnabled = true, skipRecentlyTestedHours = 6, silentStart = true)
            }
            _snackbarEvents.tryEmit("Recommended providers ON · Verifying...")
        }
    }

    fun clearRepositoryActionError() {
        _repositoryActionError.value = null
    }

    fun updateSmartFilter(transform: (SmartContentFilterState) -> SmartContentFilterState) {
        val prev = _smartFilter.value
        val updated = transform(prev)
        _smartFilter.value = updated
        val needsRemoteRefresh = prev.source != updated.source ||
            prev.specificProviderId != updated.specificProviderId
        if (needsRemoteRefresh && _searchQuery.value.trim().length >= 2) {
            viewModelScope.launch {
                fetchLiveHints(_searchQuery.value)
                performSearch(_searchQuery.value)
            }
        }
    }

    fun resetSmartFilter() {
        val prev = _smartFilter.value
        _smartFilter.value = SmartContentFilterState()
        val needsRemoteRefresh = prev.source != SmartSourceFilter.ALL || prev.specificProviderId.isNotBlank()
        if (needsRemoteRefresh && _searchQuery.value.trim().length >= 2) {
            viewModelScope.launch {
                fetchLiveHints(_searchQuery.value)
                performSearch(_searchQuery.value)
            }
        }
    }

    fun addRepository(
        url: String,
        customName: String = "",
        onComplete: (Boolean, String) -> Unit = { _, _ -> }
    ) {
        val repo = vegaProviderRepository ?: run {
            onComplete(false, "Repository engine unavailable")
            return
        }
        viewModelScope.launch {
            if (_isAddingRepository.value) return@launch
            _isAddingRepository.value = true
            _repositoryActionError.value = null
            repo.addRepositoryByUrl(url, customName)
                .onSuccess { bundle ->
                    scheduleCloudProviderSettingsSave()
                    refreshActiveDetailsAfterEngineSwitch()
                    refreshCatalogAndSearchAfterProviderChange()
                    val msg = "Added ${bundle.config.name} (${bundle.config.type.badgeLabel} · ${bundle.providers.size} providers)"
                    _snackbarEvents.tryEmit(msg)
                    onComplete(true, msg)
                }
                .onFailure { err ->
                    val msg = err.localizedMessage?.ifBlank { "Unable to import repository" }
                        ?: "Unable to import repository"
                    _repositoryActionError.value = msg
                    _snackbarEvents.tryEmit(msg)
                    onComplete(false, msg)
                }
            _isAddingRepository.value = false
        }
    }

    fun syncRepository(repoId: String) {
        val repo = vegaProviderRepository ?: return
        viewModelScope.launch {
            if (_isSyncingVegaManifest.value) return@launch
            _isSyncingVegaManifest.value = true
            repo.syncRepository(repoId)
                .onSuccess { bundle ->
                    scheduleCloudProviderSettingsSave()
                    refreshActiveDetailsAfterEngineSwitch()
                    refreshCatalogAndSearchAfterProviderChange()
                    _snackbarEvents.tryEmit("Synced ${bundle.config.name} (${bundle.providers.size} providers)")
                }
                .onFailure { err ->
                    _snackbarEvents.tryEmit(err.localizedMessage ?: "Repository sync failed")
                }
            _isSyncingVegaManifest.value = false
        }
    }

    fun removeRepository(repoId: String) {
        val repo = vegaProviderRepository ?: return
        viewModelScope.launch {
            repo.removeRepository(repoId)
            scheduleCloudProviderSettingsSave()
            refreshActiveDetailsAfterEngineSwitch()
            refreshCatalogAndSearchAfterProviderChange()
            _snackbarEvents.tryEmit("Repository removed")
        }
    }

    fun syncVegaManifest(silent: Boolean = false) {
        val repo = vegaProviderRepository ?: return
        viewModelScope.launch {
            if (_isSyncingVegaManifest.value) return@launch
            _isSyncingVegaManifest.value = true
            repo.syncAllRepositories()
                .onSuccess { total ->
                    if (!silent) {
                        val msg = if (total > 0) {
                            "Synced $total providers across installed repositories"
                        } else {
                            "No repositories installed yet — tap Add Repo to add Vega or CloudStream"
                        }
                        _snackbarEvents.tryEmit(msg)
                    }
                }
                .onFailure { err ->
                    if (!silent) {
                        _snackbarEvents.tryEmit(err.localizedMessage ?: "Repository sync failed")
                    }
                }
            _isSyncingVegaManifest.value = false
        }
    }

    fun testVegaProvider(providerId: String) {
        val repo = vegaProviderRepository ?: return
        viewModelScope.launch {
            if (_testingVegaProviderId.value != null) return@launch
            _testingVegaProviderId.value = providerId
            repo.testProviderCompatibility(providerId)
                .onSuccess { comp ->
                    _snackbarEvents.tryEmit("$providerId: ${comp.level.label} — ${comp.note}")
                }
                .onFailure { err ->
                    _snackbarEvents.tryEmit(err.localizedMessage ?: "Provider compatibility check failed")
                }
            _testingVegaProviderId.value = null
        }
    }

    fun testAllVegaProviders(
        onlyEnabled: Boolean = false,
        skipRecentlyTestedHours: Int = 0,
        silentStart: Boolean = false
    ) {
        val repo = vegaProviderRepository ?: return
        viewModelScope.launch {
            if (_isTestingAllVegaProviders.value) return@launch
            _isTestingAllVegaProviders.value = true
            if (!silentStart) {
                _snackbarEvents.tryEmit("Checking & ranking providers by speed, Hindi & Multi-Res...")
            }
            runCatching {
                repo.testAllProviders(
                    onlyEnabled = onlyEnabled,
                    skipRecentlyTestedHours = skipRecentlyTestedHours
                )
            }.onSuccess { results ->
                val working = results.values.count {
                    it.level == com.example.vega.VegaCompatibilityLevel.WORKING ||
                        it.level == com.example.vega.VegaCompatibilityLevel.STREAMING_ONLY
                }
                if (!silentStart || results.isNotEmpty()) {
                    _snackbarEvents.tryEmit("Auto-tested ${results.size} providers: $working working & ranked first")
                }
            }.onFailure { err ->
                _snackbarEvents.tryEmit(err.localizedMessage ?: "Batch provider check failed")
            }
            _isTestingAllVegaProviders.value = false
        }
    }

    fun updateAutoPlayNextEpisode(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setAutoPlayNextEpisode(enabled) }
    }

    fun updateAutoAudioSelectionEnabled(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setAutoAudioSelectionEnabled(enabled)
            providerOrchestrator?.clearSessionCache()
        }
    }

    fun updatePreferredStreamQuality(quality: String) {
        val cleanCode = if (playbackProvider.isAutoQuality(quality)) {
            "auto"
        } else {
            playbackProvider.resolveResolutionCode(quality)
        }
        viewModelScope.launch {
            preferencesRepository.setPreferredStreamQuality(cleanCode)
            if (cleanCode != "auto") {
                preferencesRepository.setPreferredMaxQuality(cleanCode)
            }
            providerOrchestrator?.clearSessionCache()
            scheduleCloudProviderSettingsSave()
        }
    }

    fun updatePreferredAudioLanguage(langCode: String) {
        val cleanCode = NxshaAudioPolicy.normalizeCode(langCode)
        viewModelScope.launch {
            preferencesRepository.setPreferredAudioLanguage(cleanCode)
            providerOrchestrator?.clearSessionCache()
            scheduleCloudProviderSettingsSave()
        }
    }

    fun updateDataSaverEnabled(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setDataSaverEnabled(enabled) }
    }

    fun updatePreferredMaxQuality(maxQuality: String) {
        viewModelScope.launch { preferencesRepository.setPreferredMaxQuality(maxQuality) }
    }

    fun updateAutoSourceSelection(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setAutoSourceSelection(enabled) }
    }

    fun updateAutoProviderFallback(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setAutoProviderFallback(enabled) }
    }

    fun updatePreferredServerPriority(priority: String) {
        viewModelScope.launch { preferencesRepository.setPreferredServerPriority(priority) }
    }

    fun updatePipEnabledByDefault(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setPipEnabledByDefault(enabled) }
    }

    fun updateDownloadStorageTarget(target: DownloadStorageTarget) {
        viewModelScope.launch { preferencesRepository.setDownloadStorageTarget(target) }
    }

    fun updateWatchmodeEnabled(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setWatchmodeEnabled(enabled)
            providerRegistry.setProviderEnabled("watchmode_ott", enabled)
        }
    }

    fun updateGuestAvatarId(avatarId: String) {
        viewModelScope.launch {
            preferencesRepository.setGuestAvatarId(avatarId)
            _snackbarEvents.tryEmit("Profile avatar updated")
        }
    }

    fun updatePreferredSubtitleLanguage(langCode: String) {
        viewModelScope.launch {
            preferencesRepository.setPreferredSubtitleLanguage(langCode)
            providerOrchestrator?.clearSessionCache()
        }
    }

    fun updatePreferredNxshaServer(serverName: String) {
        viewModelScope.launch {
            preferencesRepository.setPreferredNxshaServer(serverName)
            providerOrchestrator?.clearSessionCache()
            scheduleCloudProviderSettingsSave()
            val label = serverName.ifBlank { "Auto (Nxsha Smart Routing)" }
            _snackbarEvents.tryEmit("Nxsha server: $label")
        }
    }

    fun updateNxshaOneServerOnly(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setNxshaOneServerOnly(enabled)
            providerOrchestrator?.clearSessionCache()
        }
    }

    fun updateNxshaDisableDownloadButton(disabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setNxshaDisableDownloadButton(disabled)
            providerOrchestrator?.clearSessionCache()
        }
    }

    fun updateNxshaDisableAppAd(disabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setNxshaDisableAppAd(disabled)
            providerOrchestrator?.clearSessionCache()
        }
    }

    fun updatePreferredProvider(@Suppress("UNUSED_PARAMETER") providerId: String) {
        viewModelScope.launch {
            preferencesRepository.setPreferredProvider(NxshaProvider.PROVIDER_ID)
            providerOrchestrator?.clearSessionCache()
        }
    }

    fun updatePreferredPlaybackSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.5f, 2.0f)
        viewModelScope.launch {
            preferencesRepository.setPreferredPlaybackSpeed(clamped)
        }
    }

    fun updateMaxConcurrentDownloads(limit: Int) {
        val clamped = limit.coerceIn(1, 3)
        com.example.service.DownloadWorker.maxConcurrentDownloads = clamped
        viewModelScope.launch {
            preferencesRepository.setMaxConcurrentDownloads(clamped)
            _snackbarEvents.tryEmit("Simultaneous downloads limit set to $clamped")
        }
    }

    fun exportLibraryBackupJson(): String {
        val currentWatchlist = (watchlistState.value as? UiState.Success)?.data.orEmpty()
        val currentHistory = (watchHistoryState.value as? UiState.Success)?.data.orEmpty()
        return com.example.core.LumTvBackupManager.encodeBackupJson(
            preferences = preferences.value,
            watchlist = currentWatchlist,
            watchHistory = currentHistory
        )
    }

    fun importLibraryBackupJson(
        rawJson: String,
        onComplete: (Boolean, String) -> Unit = { _, _ -> }
    ) {
        val decoded = com.example.core.LumTvBackupManager.decodeBackupJson(rawJson)
        val payload = decoded.getOrElse { err ->
            val msg = err.localizedMessage ?: "Invalid backup JSON"
            _snackbarEvents.tryEmit(msg)
            onComplete(false, msg)
            return
        }
        viewModelScope.launch {
            runCatching {
                val p = payload.preferences
                preferencesRepository.setAutoPlayNextEpisode(p.autoPlayNextEpisode)
                preferencesRepository.setAutoAudioSelectionEnabled(p.autoAudioSelectionEnabled)
                preferencesRepository.setPreferredAudioLanguage(p.preferredAudioLanguage)
                preferencesRepository.setPreferredSubtitleLanguage(p.preferredSubtitleLanguage)
                preferencesRepository.setPreferredStreamQuality(p.preferredStreamQuality)
                preferencesRepository.setDataSaverEnabled(p.dataSaverEnabled)
                preferencesRepository.setPreferredMaxQuality(p.preferredMaxQuality)
                preferencesRepository.setAutoSourceSelection(p.autoSourceSelection)
                preferencesRepository.setAutoProviderFallback(p.autoProviderFallback)
                preferencesRepository.setPreferredServerPriority(p.preferredServerPriority)
                preferencesRepository.setPipEnabledByDefault(p.pipEnabledByDefault)
                preferencesRepository.setGuestAvatarId(p.guestAvatarId)
                preferencesRepository.setDownloadStorageTarget(p.downloadStorageTarget)
                preferencesRepository.setPreferredPlaybackSpeed(p.preferredPlaybackSpeed)
                preferencesRepository.setMaxConcurrentDownloads(p.maxConcurrentDownloads)
                com.example.service.DownloadWorker.maxConcurrentDownloads = p.maxConcurrentDownloads.coerceIn(1, 3)

                payload.watchlist.forEach { wItem ->
                    val mediaItem = com.example.core.LumTvBackupManager.watchlistItemToMediaItem(wItem)
                    libraryRepository.addToWatchlist(mediaItem)
                }

                payload.watchHistory.forEach { hItem ->
                    val mediaItem = hItem.toMediaItem()
                    libraryRepository.upsertWatchHistory(
                        item = mediaItem,
                        seasonNumber = hItem.seasonNumber,
                        episodeNumber = hItem.episodeNumber,
                        episodeTitle = hItem.episodeTitle,
                        positionMs = hItem.positionMs,
                        durationMs = hItem.durationMs,
                        completed = hItem.completed,
                        serverName = hItem.serverName
                    )
                    continueWatchingRepository?.saveProgress(
                        media = mediaItem,
                        positionMs = hItem.positionMs,
                        durationMs = hItem.durationMs,
                        seasonNumber = hItem.seasonNumber.takeIf { it > 0 },
                        episodeNumber = hItem.episodeNumber.takeIf { it > 0 },
                        episodeTitle = hItem.episodeTitle.takeIf { it.isNotBlank() },
                        providerName = hItem.serverName.takeIf { it.isNotBlank() }
                    )
                }
            }.onSuccess {
                val summary = "Restored ${payload.watchlist.size} saved title(s) & ${payload.watchHistory.size} watch history item(s)"
                _snackbarEvents.tryEmit(summary)
                onComplete(true, summary)
            }.onFailure { err ->
                val msg = err.localizedMessage ?: "Failed to restore library backup"
                _snackbarEvents.tryEmit(msg)
                onComplete(false, msg)
            }
        }
    }

    @OptIn(coil.annotation.ExperimentalCoilApi::class)
    fun clearAppCache(context: Context) {
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            runCatching {
                providerOrchestrator?.invalidateMediaCache()
                coil.Coil.imageLoader(context.applicationContext).memoryCache?.clear()
                coil.Coil.imageLoader(context.applicationContext).diskCache?.clear()
                context.applicationContext.cacheDir.listFiles()?.forEach { f ->
                    if (f.name != "lumtv_offline.db") {
                        f.deleteRecursively()
                    }
                }
            }
            _snackbarEvents.tryEmit("Temporary app cache cleared")
        }
    }

    fun getCachedItem(mediaKey: String): MediaItem? = catalogRepository.getCachedItem(mediaKey)

    fun getAllCatalogItems(): List<MediaItem> {
        val homeFeed = (_homeState.value as? UiState.Success)?.data
        val fromHome = if (homeFeed != null) {
            homeFeed.featured +
                homeFeed.providerDirectRows.flatMap { it.second } +
                homeFeed.recentlyReleased +
                homeFeed.newReleaseMovies +
                homeFeed.newReleaseSeries +
                homeFeed.popularMovies +
                homeFeed.seriesSpotlight +
                homeFeed.hindiIndianHits +
                homeFeed.animeSpotlight +
                homeFeed.trendingNow +
                homeFeed.highAdrenaline +
                homeFeed.horrorUnexplained +
                homeFeed.classicHits
        } else {
            emptyList()
        }
        val fromFilms = (_filmsState.value as? UiState.Success)?.data.orEmpty()
        val fromSeries = (_seriesState.value as? UiState.Success)?.data.orEmpty()
        val fromRepo = catalogRepository.getAllCachedItems()
        return (fromHome + fromFilms + fromSeries + fromRepo).distinctBy { it.mediaKey }
    }

    private companion object {
        const val TAG = "LumTvViewModel"
        const val HOME_FRESHNESS_TTL_MS = 15L * 60L * 1000L
    }
}
