package com.example.data.firebase

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.R
import com.example.model.CloudProviderSettings
import com.example.model.MediaItem
import com.example.model.MediaType
import com.example.model.WatchHistoryItem
import com.example.model.WatchlistItem
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import org.json.JSONArray
import org.json.JSONObject
import java.util.Date

private val Context.guestLibraryStore by preferencesDataStore(name = "lumtv_guest_library")

interface UserLibraryRepository {
    val isCloudSynced: Boolean
    fun observeWatchlist(): Flow<List<WatchlistItem>>
    fun observeWatchHistory(): Flow<List<WatchHistoryItem>>
    suspend fun addToWatchlist(item: MediaItem): Result<Unit>
    suspend fun removeFromWatchlist(mediaKey: String): Result<Unit>
    suspend fun upsertWatchHistory(
        item: MediaItem,
        seasonNumber: Int,
        episodeNumber: Int,
        episodeTitle: String,
        positionMs: Long,
        durationMs: Long,
        completed: Boolean,
        serverName: String
    ): Result<Unit>
    suspend fun removeFromWatchHistory(mediaKey: String): Result<Unit>
    suspend fun clearWatchHistory(): Result<Unit>
    suspend fun loadProviderSettings(): CloudProviderSettings? = null
    suspend fun saveProviderSettings(settings: CloudProviderSettings): Result<Unit> = Result.success(Unit)
}

class FirestoreUserLibraryRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) : UserLibraryRepository {

    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    override val isCloudSynced: Boolean = true

    private fun requireUserId(): String {
        val uid = auth.currentUser?.uid
        if (uid.isNullOrBlank()) {
            throw IllegalStateException("User must be signed in with Google before accessing Firestore.")
        }
        return uid
    }

    override fun observeWatchlist(): Flow<List<WatchlistItem>> = flow {
        val uid = requireUserId()
        val path = "users/$uid/watchlist"
        emitAll(
            db.collection("users").document(uid).collection("watchlist")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        WatchlistItem::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.updatedAt ?: it.createdAt ?: Timestamp(0, 0) }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    override fun observeWatchHistory(): Flow<List<WatchHistoryItem>> = flow {
        val uid = requireUserId()
        val path = "users/$uid/watch_history"
        emitAll(
            db.collection("users").document(uid).collection("watch_history")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        WatchHistoryItem::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.updatedAt ?: it.createdAt ?: Timestamp(0, 0) }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    override suspend fun addToWatchlist(item: MediaItem): Result<Unit> {
        val key = item.mediaKey
        var path = "users/${auth.currentUser?.uid ?: "unauthenticated"}/watchlist/$key"
        return try {
            val uid = requireUserId()
            require(key.matches(ID_REGEX)) { "Invalid mediaKey format" }
            val docRef = db.collection("users").document(uid).collection("watchlist").document(key)
            path = docRef.path
            val existing = docRef.get().await()
            val safeGenres = item.genres.filter { it.isNotBlank() }.take(10)
            if (existing.exists()) {
                docRef.update(
                    mapOf(
                        "title" to item.title.ifBlank { "Untitled" }.take(200),
                        "posterUrl" to item.posterUrl.take(500),
                        "backdropUrl" to item.backdropUrl.take(500),
                        "rating" to item.rating.coerceIn(0.0, 10.0),
                        "releaseYear" to item.releaseYear.take(16),
                        "genres" to safeGenres,
                        "overview" to item.overview.take(2000),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                docRef.set(
                    mapOf(
                        "userId" to uid,
                        "mediaId" to item.id.ifBlank { key }.take(64),
                        "mediaType" to item.mediaType.wireValue,
                        "title" to item.title.ifBlank { "Untitled" }.take(200),
                        "posterUrl" to item.posterUrl.take(500),
                        "backdropUrl" to item.backdropUrl.take(500),
                        "rating" to item.rating.coerceIn(0.0, 10.0),
                        "releaseYear" to item.releaseYear.take(16),
                        "genres" to safeGenres,
                        "overview" to item.overview.take(2000),
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    override suspend fun removeFromWatchlist(mediaKey: String): Result<Unit> {
        var path = "users/${auth.currentUser?.uid ?: "unauthenticated"}/watchlist/$mediaKey"
        return try {
            val uid = requireUserId()
            require(mediaKey.matches(ID_REGEX)) { "Invalid mediaKey format" }
            val docRef = db.collection("users").document(uid).collection("watchlist").document(mediaKey)
            path = docRef.path
            docRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    override suspend fun upsertWatchHistory(
        item: MediaItem,
        seasonNumber: Int,
        episodeNumber: Int,
        episodeTitle: String,
        positionMs: Long,
        durationMs: Long,
        completed: Boolean,
        serverName: String
    ): Result<Unit> {
        val key = item.mediaKey
        var path = "users/${auth.currentUser?.uid ?: "unauthenticated"}/watch_history/$key"
        return try {
            val uid = requireUserId()
            require(key.matches(ID_REGEX)) { "Invalid mediaKey format" }
            val docRef = db.collection("users").document(uid).collection("watch_history").document(key)
            path = docRef.path
            val safeSeason = seasonNumber.coerceIn(0, 1000)
            val safeEpisode = episodeNumber.coerceIn(0, 10000)
            val safePos = positionMs.coerceIn(0L, 86_400_000L)
            val safeDur = durationMs.coerceIn(0L, 86_400_000L)
            val existing = docRef.get().await()
            if (existing.exists()) {
                docRef.update(
                    mapOf(
                        "title" to item.title.ifBlank { "Untitled" }.take(200),
                        "posterUrl" to item.posterUrl.take(500),
                        "backdropUrl" to item.backdropUrl.take(500),
                        "releaseYear" to item.releaseYear.take(16),
                        "rating" to item.rating.coerceIn(0.0, 10.0),
                        "seasonNumber" to safeSeason,
                        "episodeNumber" to safeEpisode,
                        "episodeTitle" to episodeTitle.take(200),
                        "positionMs" to safePos,
                        "durationMs" to safeDur,
                        "completed" to completed,
                        "serverName" to serverName.take(100),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                docRef.set(
                    mapOf(
                        "userId" to uid,
                        "mediaId" to item.id.ifBlank { key }.take(64),
                        "mediaType" to item.mediaType.wireValue,
                        "title" to item.title.ifBlank { "Untitled" }.take(200),
                        "posterUrl" to item.posterUrl.take(500),
                        "backdropUrl" to item.backdropUrl.take(500),
                        "releaseYear" to item.releaseYear.take(16),
                        "rating" to item.rating.coerceIn(0.0, 10.0),
                        "seasonNumber" to safeSeason,
                        "episodeNumber" to safeEpisode,
                        "episodeTitle" to episodeTitle.take(200),
                        "positionMs" to safePos,
                        "durationMs" to safeDur,
                        "completed" to completed,
                        "serverName" to serverName.take(100),
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    override suspend fun removeFromWatchHistory(mediaKey: String): Result<Unit> {
        var path = "users/${auth.currentUser?.uid ?: "unauthenticated"}/watch_history/$mediaKey"
        return try {
            val uid = requireUserId()
            require(mediaKey.matches(ID_REGEX)) { "Invalid mediaKey format" }
            val docRef = db.collection("users").document(uid).collection("watch_history").document(mediaKey)
            path = docRef.path
            docRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    override suspend fun clearWatchHistory(): Result<Unit> {
        var path = "users/${auth.currentUser?.uid ?: "unauthenticated"}/watch_history"
        return try {
            val uid = requireUserId()
            val colRef = db.collection("users").document(uid).collection("watch_history")
            path = colRef.path
            val docs = colRef.get().await().documents
            if (docs.isNotEmpty()) {
                val batch = db.batch()
                docs.forEach { batch.delete(it.reference) }
                batch.commit().await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    override suspend fun loadProviderSettings(): CloudProviderSettings? {
        val uid = auth.currentUser?.uid ?: return null
        if (uid.isBlank()) return null
        val docRef = db.collection("users").document(uid).collection("provider_settings").document("default")
        return try {
            val snapshot = docRef.get().await()
            if (!snapshot.exists()) return null
            snapshot.toObject(
                CloudProviderSettings::class.java,
                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, docRef.path)
            null
        }
    }

    override suspend fun saveProviderSettings(settings: CloudProviderSettings): Result<Unit> {
        var path = "users/${auth.currentUser?.uid ?: "unauthenticated"}/provider_settings/default"
        return try {
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid).collection("provider_settings").document("default")
            path = docRef.path
            val safeStreamingIds = settings.enabledStreamingIds
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .distinct()
                .take(100)
            val safeDownloadingIds = settings.enabledDownloadingIds
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .distinct()
                .take(100)
            val safeUrlsJson = settings.customBaseUrlsJson.take(8000)
            val safeReposJson = settings.repositoriesJson.take(8000)
            val safeNxshaServer = settings.preferredNxshaServer.take(100)
            val safeAudioLang = settings.preferredAudioLanguage.ifBlank { "hi" }.take(20)
            val safeQuality = settings.preferredStreamQuality.ifBlank { "480p" }.take(20)

            val existing = docRef.get().await()
            if (existing.exists()) {
                docRef.update(
                    mapOf(
                        "vegaMasterEnabled" to settings.vegaMasterEnabled,
                        "vegaExpandEnabled" to settings.vegaExpandEnabled,
                        "enabledStreamingIds" to safeStreamingIds,
                        "enabledDownloadingIds" to safeDownloadingIds,
                        "customBaseUrlsJson" to safeUrlsJson,
                        "repositoriesJson" to safeReposJson,
                        "preferredNxshaServer" to safeNxshaServer,
                        "preferredAudioLanguage" to safeAudioLang,
                        "preferredStreamQuality" to safeQuality,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                docRef.set(
                    mapOf(
                        "userId" to uid,
                        "vegaMasterEnabled" to settings.vegaMasterEnabled,
                        "vegaExpandEnabled" to settings.vegaExpandEnabled,
                        "enabledStreamingIds" to safeStreamingIds,
                        "enabledDownloadingIds" to safeDownloadingIds,
                        "customBaseUrlsJson" to safeUrlsJson,
                        "repositoriesJson" to safeReposJson,
                        "preferredNxshaServer" to safeNxshaServer,
                        "preferredAudioLanguage" to safeAudioLang,
                        "preferredStreamQuality" to safeQuality,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    private companion object {
        val ID_REGEX = Regex("^[a-zA-Z0-9_\\-]{1,128}$")
    }
}

class GuestUserLibraryRepository(
    context: Context
) : UserLibraryRepository {

    private val appContext = context.applicationContext
    override val isCloudSynced: Boolean = false

    private val watchlistKey = stringPreferencesKey("guest_watchlist_json")
    private val historyKey = stringPreferencesKey("guest_history_json")

    override fun observeWatchlist(): Flow<List<WatchlistItem>> =
        appContext.guestLibraryStore.data.map { prefs ->
            parseWatchlist(prefs[watchlistKey])
        }

    override fun observeWatchHistory(): Flow<List<WatchHistoryItem>> =
        appContext.guestLibraryStore.data.map { prefs ->
            parseHistory(prefs[historyKey])
        }

    override suspend fun addToWatchlist(item: MediaItem): Result<Unit> = runCatching {
        appContext.guestLibraryStore.edit { prefs ->
            val current = parseWatchlist(prefs[watchlistKey]).toMutableList()
            current.removeAll { it.id == item.mediaKey }
            val now = Timestamp(Date())
            current.add(
                0,
                WatchlistItem(
                    id = item.mediaKey,
                    userId = "guest",
                    mediaId = item.id,
                    mediaType = item.mediaType.wireValue,
                    title = item.title,
                    posterUrl = item.posterUrl,
                    backdropUrl = item.backdropUrl,
                    rating = item.rating,
                    releaseYear = item.releaseYear,
                    genres = item.genres,
                    overview = item.overview,
                    createdAt = now,
                    updatedAt = now
                )
            )
            prefs[watchlistKey] = serializeWatchlist(current)
        }
    }

    override suspend fun removeFromWatchlist(mediaKey: String): Result<Unit> = runCatching {
        appContext.guestLibraryStore.edit { prefs ->
            val current = parseWatchlist(prefs[watchlistKey]).filterNot { it.id == mediaKey }
            prefs[watchlistKey] = serializeWatchlist(current)
        }
    }

    override suspend fun upsertWatchHistory(
        item: MediaItem,
        seasonNumber: Int,
        episodeNumber: Int,
        episodeTitle: String,
        positionMs: Long,
        durationMs: Long,
        completed: Boolean,
        serverName: String
    ): Result<Unit> = runCatching {
        appContext.guestLibraryStore.edit { prefs ->
            val current = parseHistory(prefs[historyKey]).toMutableList()
            val prev = current.firstOrNull { it.id == item.mediaKey }
            current.removeAll { it.id == item.mediaKey }
            val now = Timestamp(Date())
            current.add(
                0,
                WatchHistoryItem(
                    id = item.mediaKey,
                    userId = "guest",
                    mediaId = item.id,
                    mediaType = item.mediaType.wireValue,
                    title = item.title,
                    posterUrl = item.posterUrl,
                    backdropUrl = item.backdropUrl,
                    releaseYear = item.releaseYear,
                    rating = item.rating,
                    seasonNumber = seasonNumber,
                    episodeNumber = episodeNumber,
                    episodeTitle = episodeTitle,
                    positionMs = positionMs,
                    durationMs = durationMs,
                    completed = completed,
                    serverName = serverName,
                    createdAt = prev?.createdAt ?: now,
                    updatedAt = now
                )
            )
            prefs[historyKey] = serializeHistory(current.take(60))
        }
    }

    override suspend fun removeFromWatchHistory(mediaKey: String): Result<Unit> = runCatching {
        appContext.guestLibraryStore.edit { prefs ->
            val current = parseHistory(prefs[historyKey]).filterNot { it.id == mediaKey }
            prefs[historyKey] = serializeHistory(current)
        }
    }

    override suspend fun clearWatchHistory(): Result<Unit> = runCatching {
        appContext.guestLibraryStore.edit { prefs ->
            prefs[historyKey] = "[]"
        }
    }

    private fun parseWatchlist(raw: String?): List<WatchlistItem> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val genresArr = obj.optJSONArray("genres")
                    val genres = buildList {
                        if (genresArr != null) {
                            for (g in 0 until genresArr.length()) add(genresArr.optString(g))
                        }
                    }
                    val ts = Timestamp(Date(obj.optLong("updatedAtMs", System.currentTimeMillis())))
                    add(
                        WatchlistItem(
                            id = obj.optString("id"),
                            userId = "guest",
                            mediaId = obj.optString("mediaId"),
                            mediaType = obj.optString("mediaType", MediaType.MOVIE.wireValue),
                            title = obj.optString("title"),
                            posterUrl = obj.optString("posterUrl"),
                            backdropUrl = obj.optString("backdropUrl"),
                            rating = obj.optDouble("rating", 0.0),
                            releaseYear = obj.optString("releaseYear"),
                            genres = genres,
                            overview = obj.optString("overview"),
                            createdAt = ts,
                            updatedAt = ts
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun serializeWatchlist(items: List<WatchlistItem>): String {
        val arr = JSONArray()
        items.forEach { item ->
            arr.put(
                JSONObject().apply {
                    put("id", item.id)
                    put("mediaId", item.mediaId)
                    put("mediaType", item.mediaType)
                    put("title", item.title)
                    put("posterUrl", item.posterUrl)
                    put("backdropUrl", item.backdropUrl)
                    put("rating", item.rating)
                    put("releaseYear", item.releaseYear)
                    put("genres", JSONArray(item.genres))
                    put("overview", item.overview)
                    put("updatedAtMs", item.updatedAt?.toDate()?.time ?: System.currentTimeMillis())
                }
            )
        }
        return arr.toString()
    }

    private fun parseHistory(raw: String?): List<WatchHistoryItem> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val ts = Timestamp(Date(obj.optLong("updatedAtMs", System.currentTimeMillis())))
                    add(
                        WatchHistoryItem(
                            id = obj.optString("id"),
                            userId = "guest",
                            mediaId = obj.optString("mediaId"),
                            mediaType = obj.optString("mediaType", MediaType.MOVIE.wireValue),
                            title = obj.optString("title"),
                            posterUrl = obj.optString("posterUrl"),
                            backdropUrl = obj.optString("backdropUrl"),
                            releaseYear = obj.optString("releaseYear"),
                            rating = obj.optDouble("rating", 0.0),
                            seasonNumber = obj.optInt("seasonNumber", 0),
                            episodeNumber = obj.optInt("episodeNumber", 0),
                            episodeTitle = obj.optString("episodeTitle"),
                            positionMs = obj.optLong("positionMs", 0L),
                            durationMs = obj.optLong("durationMs", 0L),
                            completed = obj.optBoolean("completed", false),
                            serverName = obj.optString("serverName"),
                            createdAt = ts,
                            updatedAt = ts
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun serializeHistory(items: List<WatchHistoryItem>): String {
        val arr = JSONArray()
        items.forEach { item ->
            arr.put(
                JSONObject().apply {
                    put("id", item.id)
                    put("mediaId", item.mediaId)
                    put("mediaType", item.mediaType)
                    put("title", item.title)
                    put("posterUrl", item.posterUrl)
                    put("backdropUrl", item.backdropUrl)
                    put("releaseYear", item.releaseYear)
                    put("rating", item.rating)
                    put("seasonNumber", item.seasonNumber)
                    put("episodeNumber", item.episodeNumber)
                    put("episodeTitle", item.episodeTitle)
                    put("positionMs", item.positionMs)
                    put("durationMs", item.durationMs)
                    put("completed", item.completed)
                    put("serverName", item.serverName)
                    put("updatedAtMs", item.updatedAt?.toDate()?.time ?: System.currentTimeMillis())
                }
            )
        }
        return arr.toString()
    }
}
