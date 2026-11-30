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
import com.example.model.MediaCategory
import com.example.model.MediaDetails
import com.example.model.MediaItem
import com.example.model.MediaType
import com.example.model.PlaybackServer
import com.example.model.PreStreamTrackSummary
import com.example.model.ProviderHubState
import com.example.model.ServerProbeResult
import com.example.model.SubtitleCandidate
import com.example.model.UiState
import com.example.model.UserPreferences
import com.example.model.WatchHistoryItem
import com.example.model.WatchlistItem
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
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
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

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
    @Suppress("UNUSED_PARAMETER")
    private val networkMonitor: NetworkMonitor? = null
) : ViewModel() {

    val isCloudSynced: Boolean get() = libraryRepository.isCloudSynced
    val apiHubs: StateFlow<List<ProviderHubState>> = apiHubManager.hubs
    val managedProviders: StateFlow<List<ManagedProviderState>> = providerRegistry.providers
    val isSyncingHubs: StateFlow<Boolean> = apiHubManager.isSyncingAll
    val categories: List<MediaCategory> get() = catalogRepository.categories
    val popularSearchHints: List<String> get() = catalogRepository.popularSearchHints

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
            offlineLibraryRepository?.recoverInterruptedDownloads()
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
            runCatching { catalogRepository.loadHomeFeed() }
                .onSuccess {
                    lastHomeRefreshMs = System.currentTimeMillis()
                    _homeState.value = UiState.Success(it)
                }
                .onFailure { e ->
                    if (!silent || _homeState.value !is UiState.Success) {
                        _homeState.value = UiState.Error(e.localizedMessage ?: "Failed to load LUMTV catalog")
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
            runCatching { catalogRepository.loadFilms(genre.takeUnless { it == "All" }) }
                .onSuccess { _filmsState.value = UiState.Success(it) }
                .onFailure { e ->
                    _filmsState.value = UiState.Error(e.localizedMessage ?: "Failed to load films")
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
            runCatching { catalogRepository.loadSeries(genre.takeUnless { it == "All" }) }
                .onSuccess { _seriesState.value = UiState.Success(it) }
                .onFailure { e ->
                    _seriesState.value = UiState.Error(e.localizedMessage ?: "Failed to load series")
                }
        }
    }

    fun setSearchQuery(query: String) {
        _searchQuery.value = query
        if (query.isBlank()) {
            _isHintsLoading.value = false
            _searchHints.value = emptyList()
            _searchState.value = UiState.Success(emptyList())
        } else {
            _searchHints.value = catalogRepository.getLocalHints(query, limit = 6)
            if (query.trim().length >= 2) {
                _isHintsLoading.value = true
            }
        }
    }

    fun submitSearchQuery(query: String) {
        val clean = query.trim()
        _searchQuery.value = clean
        if (clean.isNotEmpty()) {
            _searchHints.value = catalogRepository.getLocalHints(clean, limit = 6)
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
        if (clean.isEmpty()) {
            _isHintsLoading.value = false
            _searchHints.value = emptyList()
            return
        }
        if (clean.length < 2) {
            _isHintsLoading.value = false
            _searchHints.value = catalogRepository.getLocalHints(clean, limit = 6)
            return
        }
        _isHintsLoading.value = true
        runCatching { catalogRepository.fetchSmartHints(clean, limit = 6) }
            .onSuccess { hints ->
                if (_searchQuery.value.trim().equals(clean, ignoreCase = true) && hints.isNotEmpty()) {
                    _searchHints.value = hints
                }
            }
        _isHintsLoading.value = false
    }

    private suspend fun performSearch(query: String) {
        val clean = query.trim()
        if (clean.isEmpty()) {
            _isHintsLoading.value = false
            _searchHints.value = emptyList()
            _searchState.value = UiState.Success(emptyList())
            return
        }
        _searchState.value = UiState.Loading
        runCatching { catalogRepository.search(clean) }
            .onSuccess { results ->
                if (results.isNotEmpty()) {
                    _searchHints.value = results.take(6)
                }
                _searchState.value = UiState.Success(results)
            }
            .onFailure { e ->
                _searchState.value = UiState.Error(e.localizedMessage ?: "Search failed")
            }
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

            runCatching { catalogRepository.loadDetails(hydratedMedia, watchmodeEnabled = watchmodeActive) }
                .onSuccess { initialDetails ->
                    _detailsState.value = UiState.Success(initialDetails)
                    refreshPreStreamTracks(initialDetails.item)
                    val needsPhotos = initialDetails.cast.isEmpty() ||
                        initialDetails.cast.any { it.photoUrl.isNullOrBlank() }
                    if (needsPhotos) {
                        runCatching { catalogRepository.enrichDetailsCastPhotos(initialDetails) }
                            .onSuccess { enriched ->
                                if (_detailsState.value is UiState.Success &&
                                    (_detailsState.value as UiState.Success).data.item.mediaKey == enriched.item.mediaKey
                                ) {
                                    _detailsState.value = UiState.Success(enriched)
                                }
                            }
                    }
                }
                .onFailure { e ->
                    _detailsState.value = UiState.Error(e.localizedMessage ?: "Could not load details")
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
        val initialAudio = playbackProvider.resolveTruthfulAudioOptionsForMedia(hydratedMedia)
        _preStreamTracks.value = PreStreamTrackSummary(
            mediaKey = hydratedMedia.mediaKey,
            isInspecting = true,
            availableAudioOptions = initialAudio,
            availableQualityOptions = emptyList(),
            sourceNote = "Checking available tracks..."
        )
        preStreamInspectJob = viewModelScope.launch {
            val inspected = runCatching {
                centralProviderManager.inspectPreStreamTracks(
                    media = hydratedMedia,
                    seasonNumber = seasonNumber,
                    episodeNumber = episodeNumber,
                    syncedHubs = apiHubs.value
                )
            }.getOrElse {
                PreStreamTrackSummary(
                    mediaKey = hydratedMedia.mediaKey,
                    isInspecting = false,
                    availableAudioOptions = initialAudio,
                    availableQualityOptions = com.example.data.playback.NxshaResolutionPolicy.defaultQualityOptions(),
                    sourceNote = "Nxsha ready"
                )
            }
            if (_preStreamTracks.value.mediaKey == hydratedMedia.mediaKey) {
                _preStreamTracks.value = inspected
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
            val syncedAudio = playbackProvider.resolveTruthfulAudioOptionsForMedia(
                media = media,
                detectedAudioLabels = snapshot.audioTracks.map { it.second }
            )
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
            val strictActiveLabel = syncedAudio.firstOrNull()?.second ?: NxshaAudioPolicy.LABEL_HINDI
            _preStreamTracks.value = currentSummary.copy(
                mediaKey = media.mediaKey,
                isInspecting = false,
                availableAudioOptions = syncedAudio,
                availableQualityOptions = syncedQuality,
                sourceNote = "Synced with Nxsha Live Tracks",
                isVerifiedManifest = true,
                isLiveSynced = true,
                activeAudioLabel = strictActiveLabel,
                activeQualityLabel = snapshot.activeQualityLabel.ifBlank { currentSummary.activeQualityLabel.ifBlank { "480p" } }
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
            val summarySubs = _preStreamTracks.value
                .takeIf { it.mediaKey == media.mediaKey }
                ?.resolvedSubtitles
                .orEmpty()
            val orchestratedSubs = if (summarySubs.isEmpty() && providerOrchestrator != null) {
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
        val completed = durationMs > 0L && positionMs >= (durationMs * 0.92).toLong()
        viewModelScope.launch {
            libraryRepository.upsertWatchHistory(
                item = item,
                seasonNumber = seasonNumber,
                episodeNumber = episodeNumber,
                episodeTitle = episodeTitle,
                positionMs = positionMs,
                durationMs = durationMs,
                completed = completed,
                serverName = serverName
            )
            continueWatchingRepository?.saveProgress(
                media = item,
                positionMs = positionMs,
                durationMs = durationMs,
                seasonNumber = seasonNumber.takeIf { it > 0 },
                episodeNumber = episodeNumber.takeIf { it > 0 },
                episodeTitle = episodeTitle.takeIf { it.isNotBlank() },
                providerName = serverName.takeIf { it.isNotBlank() }
            )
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
        return if (state is UiState.Success) state.data.firstOrNull { it.id == mediaKey } else null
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
        val cachedOrchestrated = providerOrchestrator?.getCachedPlayback(
            mediaKey = media.mediaKey,
            seasonNumber = seasonNumber,
            episodeNumber = episodeNumber,
            preferredAudioLang = preferredLang
        )
        val directOpts = playbackProvider.resolveDownloadOptions(
            media = media,
            seasonNumber = seasonNumber,
            episodeNumber = episodeNumber,
            preferredLang = preferredLang,
            directFileSizeBytes = summary?.directFileSizeBytes ?: -1L
        )
        val orchestratedOpts = when {
            cachedOrchestrated != null && cachedOrchestrated.downloadOptions.isNotEmpty() ->
                cachedOrchestrated.downloadOptions
            seasonNumber == 0 && episodeNumber == 0 ->
                summary?.resolvedDownloadOptions.orEmpty()
            else -> emptyList()
        }
        return filterNxshaDownloads(directOpts + orchestratedOpts, preferredLang)
    }

    suspend fun resolveDownloadOptionsAsync(
        media: MediaItem,
        seasonNumber: Int = 0,
        episodeNumber: Int = 0,
        preferredLang: String = preferences.value.preferredAudioLanguage
    ): List<DownloadOption> {
        val prefs = preferences.value
        val directOpts = playbackProvider.resolveDownloadOptions(
            media = media,
            seasonNumber = seasonNumber,
            episodeNumber = episodeNumber,
            preferredLang = preferredLang
        )
        val orchestrated = runCatching {
            providerOrchestrator?.resolveDownloads(
                media = media,
                seasonNumber = seasonNumber,
                episodeNumber = episodeNumber,
                preferredAudioLang = preferredLang,
                preferredSubtitleLang = prefs.preferredSubtitleLanguage,
                preferredServer = prefs.preferredNxshaServer
            )?.getOrNull().orEmpty()
        }.getOrDefault(emptyList())

        return filterNxshaDownloads(directOpts + orchestrated, preferredLang)
    }

    private fun filterNxshaDownloads(
        options: List<DownloadOption>,
        preferredLang: String
    ): List<DownloadOption> {
        val targetLabel = playbackProvider.resolveAudioTrackLabel(preferredLang)
        val valid = options.filter {
            (it.isAuthorizedDirect || it.isNxshaInPlayerDownload) && it.downloadUrl.isNotBlank()
        }
        if (valid.isEmpty()) return emptyList()

        val matchingAudio = valid.filter {
            it.audioLabel.equals(targetLabel, ignoreCase = true) ||
                it.audioLabel.contains(targetLabel, ignoreCase = true)
        }
        val prioritized = matchingAudio.ifEmpty { valid }
        return prioritized
            .distinctBy { "${it.providerServerName.lowercase()}|${it.resolutionCode.lowercase()}|${it.audioLabel.lowercase()}" }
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

                val candidateServers = resolvePlaybackServersAsync(
                    media = media,
                    seasonNumber = seasonNumber,
                    episodeNumber = episodeNumber,
                    preferredLang = audioCode,
                    preferredSub = prefs.preferredSubtitleLanguage,
                    preferredQuality = option.resolutionCode,
                    serverPriority = prefs.preferredServerPriority,
                    forceRefresh = false
                )

                downloadRepository.startOrSaveDownload(
                    media = media,
                    option = option,
                    seasonNumber = seasonNumber,
                    episodeNumber = episodeNumber,
                    episodeTitle = episodeTitle,
                    candidateServers = candidateServers,
                    preferredAudioLang = audioCode
                )
            }.onSuccess { record ->
                val message = when (record.state) {
                    DownloadState.FAILED -> record.errorMessage ?: "Download failed"
                    DownloadState.COMPLETED -> "Already downloaded (${record.resolution} · ${record.audioLabel})"
                    DownloadState.QUEUED, DownloadState.DOWNLOADING ->
                        "Downloading ${media.title} (${record.resolution} · ${record.audioLabel})"
                    DownloadState.PAUSED -> "Download paused (${record.resolution} · ${record.audioLabel})"
                    DownloadState.EXTERNAL_LINK -> "Use Nxsha's in-player download button inside the player"
                }
                _snackbarEvents.tryEmit(message)
                refreshDownloadsStorageBytes()
                onReady(record)
            }.onFailure { e ->
                _snackbarEvents.tryEmit(e.localizedMessage ?: "Unable to start download")
            }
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

    fun syncAllApiHubs() {
        viewModelScope.launch {
            val synced = apiHubManager.syncAllHubs()
            providerRegistry.reconcileWithSyncedHubs(synced)
            probeAllConfiguredHubs(silent = true)
            _snackbarEvents.tryEmit("Nxsha server hubs synced")
        }
    }

    fun syncApiHub(hubId: String) {
        viewModelScope.launch {
            apiHubManager.syncHub(hubId)
            providerRegistry.reconcileWithSyncedHubs(apiHubManager.hubs.value)
        }
    }

    fun toggleApiHub(hubId: String, enabled: Boolean) {
        viewModelScope.launch {
            apiHubManager.setHubEnabled(hubId, enabled)
            providerRegistry.reconcileWithSyncedHubs(apiHubManager.hubs.value)
        }
    }

    fun toggleManagedProvider(providerId: String, enabled: Boolean) {
        viewModelScope.launch {
            providerRegistry.setProviderEnabled(providerId, enabled)
        }
    }

    fun addCustomHub(name: String, url: String) {
        viewModelScope.launch {
            apiHubManager.addCustomHub(name, url)
                .onSuccess { hub ->
                    providerRegistry.reconcileWithSyncedHubs(apiHubManager.hubs.value)
                    _snackbarEvents.tryEmit("Added ${hub.displayName} (${hub.totalProviders} indexed)")
                }
                .onFailure { err ->
                    _snackbarEvents.tryEmit(err.localizedMessage ?: "Invalid API Hub URL")
                }
        }
    }

    fun removeCustomHub(hubId: String) {
        viewModelScope.launch {
            apiHubManager.removeCustomHub(hubId)
            providerRegistry.reconcileWithSyncedHubs(apiHubManager.hubs.value)
            _snackbarEvents.tryEmit("API Hub removed")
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
        }
    }

    fun updatePreferredAudioLanguage(langCode: String) {
        val cleanCode = NxshaAudioPolicy.normalizeCode(langCode)
        viewModelScope.launch {
            preferencesRepository.setPreferredAudioLanguage(cleanCode)
            providerOrchestrator?.clearSessionCache()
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
