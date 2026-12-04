package com.example.di

import android.content.Context
import com.example.core.NetworkMonitor
import com.example.data.local.AppDatabase
import com.example.data.local.ContinueWatchingRepository
import com.example.data.local.OfflineLibraryRepository
import com.example.data.playback.CentralProviderManager
import com.example.data.playback.NxshaLiveTrackStore
import com.example.data.playback.NxshaProvider
import com.example.data.playback.PlaybackProvider
import com.example.data.playback.StreamDiagnosticsService
import com.example.data.prefs.UserPreferencesRepository
import com.example.domain.provider.ProviderOrchestrator
import com.example.vega.VegaProviderPreferences
import com.example.vega.VegaProviderRepository

/**
 * Application-scoped dependency container for LUMTV.
 * Integrates:
 * 1. Nxsha (`https://nxsha.space`) as the primary built-in streaming engine.
 * 2. Zenda-Cross Vega (`vega-providers`) as an isolated dual-switch streaming and downloading engine.
 */
class AppContainer private constructor(context: Context) {

    private val appContext: Context = context.applicationContext

    val database: AppDatabase by lazy {
        AppDatabase.getInstance(appContext)
    }

    val userPreferencesRepository: UserPreferencesRepository by lazy {
        UserPreferencesRepository(appContext)
    }

    val vegaProviderPreferences: VegaProviderPreferences by lazy {
        VegaProviderPreferences(appContext)
    }

    val vegaProviderRepository: VegaProviderRepository by lazy {
        VegaProviderRepository(
            context = appContext,
            preferences = vegaProviderPreferences
        )
    }

    val continueWatchingRepository: ContinueWatchingRepository by lazy {
        ContinueWatchingRepository(database.continueWatchingDao())
    }

    val offlineLibraryRepository: OfflineLibraryRepository by lazy {
        OfflineLibraryRepository(database.offlineDownloadDao())
    }

    val nxshaLiveTrackStore: NxshaLiveTrackStore by lazy {
        NxshaLiveTrackStore(appContext)
    }

    val networkMonitor: NetworkMonitor by lazy {
        NetworkMonitor(appContext)
    }

    val playbackProvider: PlaybackProvider by lazy {
        PlaybackProvider()
    }

    val streamDiagnosticsService: StreamDiagnosticsService by lazy {
        StreamDiagnosticsService()
    }

    val nxshaProvider: NxshaProvider by lazy {
        NxshaProvider()
    }

    val providerOrchestrator: ProviderOrchestrator by lazy {
        ProviderOrchestrator(
            nxshaProvider = nxshaProvider
        )
    }

    val catalogRepository: com.example.data.catalog.CatalogRepository by lazy {
        com.example.data.catalog.CatalogRepository(nxshaLiveTrackStore = nxshaLiveTrackStore)
    }

    val centralProviderManager: CentralProviderManager by lazy {
        CentralProviderManager(
            playbackProvider = playbackProvider,
            diagnosticsService = streamDiagnosticsService,
            providerOrchestrator = providerOrchestrator,
            nxshaLiveTrackStore = nxshaLiveTrackStore,
            vegaProviderRepository = vegaProviderRepository,
            externalIdResolver = { item -> catalogRepository.ensurePlayableExternalIds(item) }
        )
    }

    companion object {
        @Volatile
        private var instance: AppContainer? = null

        fun getInstance(context: Context): AppContainer {
            return instance ?: synchronized(this) {
                instance ?: AppContainer(context.applicationContext).also { instance = it }
            }
        }
    }
}
