package com.example.di

import android.content.Context
import com.example.core.NetworkMonitor
import com.example.data.contentapi.ContentApiProvider
import com.example.data.contentapi.ContentApiRepository
import com.example.data.local.AppDatabase
import com.example.data.local.ContinueWatchingRepository
import com.example.data.local.OfflineLibraryRepository
import com.example.data.playback.CentralProviderManager
import com.example.data.playback.NxshaLiveTrackStore
import com.example.data.playback.PlaybackProvider
import com.example.data.playback.StreamDiagnosticsService
import com.example.data.prefs.UserPreferencesRepository
import com.example.domain.provider.NxshaProvider
import com.example.domain.provider.ProviderOrchestrator

/**
 * Typed constructor-injected dependency container for LUMTV.
 * Coordinates Content API direct streaming/downloading alongside Nxsha backup
 * with real-time track synchronization via [NxshaLiveTrackStore] and Room/WorkManager offline storage.
 */
class AppContainer(context: Context) {

    val appContext: Context = context.applicationContext

    val networkMonitor: NetworkMonitor by lazy {
        NetworkMonitor(appContext)
    }

    val appDatabase: AppDatabase by lazy {
        AppDatabase.getInstance(appContext)
    }

    val continueWatchingRepository: ContinueWatchingRepository by lazy {
        ContinueWatchingRepository(appDatabase.continueWatchingDao())
    }

    val offlineLibraryRepository: OfflineLibraryRepository by lazy {
        OfflineLibraryRepository(appDatabase.offlineDownloadDao())
    }

    val userPreferencesRepository: UserPreferencesRepository by lazy {
        UserPreferencesRepository(appContext)
    }

    val nxshaLiveTrackStore: NxshaLiveTrackStore by lazy {
        NxshaLiveTrackStore(appContext)
    }

    val playbackProvider: PlaybackProvider by lazy {
        PlaybackProvider()
    }

    val contentApiRepository: ContentApiRepository by lazy {
        ContentApiRepository()
    }

    val contentApiProvider: ContentApiProvider by lazy {
        ContentApiProvider(
            repository = contentApiRepository,
            playbackProvider = playbackProvider
        )
    }

    val nxshaProvider: NxshaProvider by lazy {
        NxshaProvider(playbackProvider = playbackProvider)
    }

    val providerOrchestrator: ProviderOrchestrator by lazy {
        ProviderOrchestrator(
            contentApiProvider = contentApiProvider
        )
    }

    val centralProviderManager: CentralProviderManager by lazy {
        CentralProviderManager(
            playbackProvider = playbackProvider,
            diagnosticsService = StreamDiagnosticsService(),
            providerOrchestrator = providerOrchestrator,
            nxshaLiveTrackStore = nxshaLiveTrackStore
        )
    }

    companion object {
        @Volatile
        private var instance: AppContainer? = null

        fun getInstance(context: Context): AppContainer {
            return instance ?: synchronized(this) {
                instance ?: AppContainer(context).also { instance = it }
            }
        }
    }
}
