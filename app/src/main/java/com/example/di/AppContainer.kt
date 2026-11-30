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

/**
 * Application-scoped dependency container for LUMTV.
 * Exclusively integrates Nxsha (`https://nxsha.space`) for streaming, live server discovery,
 * pre-play resolution/audio synchronization, and downloading.
 */
class AppContainer private constructor(context: Context) {

    private val appContext: Context = context.applicationContext

    val database: AppDatabase by lazy {
        AppDatabase.getInstance(appContext)
    }

    val userPreferencesRepository: UserPreferencesRepository by lazy {
        UserPreferencesRepository(appContext)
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

    val centralProviderManager: CentralProviderManager by lazy {
        CentralProviderManager(
            playbackProvider = playbackProvider,
            diagnosticsService = streamDiagnosticsService,
            providerOrchestrator = providerOrchestrator,
            nxshaLiveTrackStore = nxshaLiveTrackStore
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
