package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.model.DownloadRecord
import com.example.model.DownloadState
import com.example.model.MediaItem
import com.example.model.UiState
import com.example.model.WatchHistoryItem
import com.example.model.WatchlistItem
import com.example.ui.components.LumTvErrorCard
import com.example.ui.components.PosterCard
import com.example.ui.components.ShimmerCatalogGridSkeleton
import com.example.ui.components.ShimmerHistoryListSkeleton
import com.example.ui.theme.CardSurface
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

enum class LibraryTab(val label: String) {
    WATCHLIST("My List"),
    DOWNLOADS("Downloads"),
    CONTINUE("Continue"),
    HISTORY("History")
}

@Composable
fun MyListScreen(
    selectedTab: LibraryTab,
    isCloudSynced: Boolean,
    watchlistState: UiState<List<WatchlistItem>>,
    watchHistoryState: UiState<List<WatchHistoryItem>>,
    continueWatching: List<WatchHistoryItem>,
    downloads: List<DownloadRecord> = emptyList(),
    onSelectTab: (LibraryTab) -> Unit,
    onOpenDetails: (MediaItem, String) -> Unit,
    onResumeHistory: (WatchHistoryItem) -> Unit,
    onRemoveHistory: (String) -> Unit,
    onClearHistory: () -> Unit,
    onOpenDownload: (DownloadRecord) -> Unit = {},
    onCopyDownloadLink: (DownloadRecord) -> Unit = {},
    onPauseDownload: (DownloadRecord) -> Unit = {},
    onResumeDownload: (DownloadRecord) -> Unit = {},
    onRetryDownload: (DownloadRecord) -> Unit = {},
    onCancelDownload: (DownloadRecord) -> Unit = {},
    onRemoveDownload: (DownloadRecord) -> Unit = {},
    onClearDownloads: () -> Unit = {},
    onOpenProfileForSync: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(ObsidianBlack)
            .statusBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "My Library",
                style = MaterialTheme.typography.headlineLarge,
                color = TextPrimary
            )
            Surface(
                onClick = onOpenProfileForSync,
                shape = CircleShape,
                color = if (isCloudSynced) SuccessGreen.copy(alpha = 0.14f) else CardSurface,
                border = BorderStroke(
                    1.dp,
                    if (isCloudSynced) SuccessGreen.copy(alpha = 0.45f) else SubtleBorder
                )
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CloudDone,
                        contentDescription = null,
                        tint = if (isCloudSynced) SuccessGreen else LumGold,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = if (isCloudSynced) "Synced" else "On device",
                        style = MaterialTheme.typography.labelMedium,
                        color = TextPrimary
                    )
                }
            }
        }

        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(LibraryTab.entries) { tab ->
                val active = tab == selectedTab
                val countBadge = when (tab) {
                    LibraryTab.WATCHLIST -> (watchlistState as? UiState.Success)?.data?.size ?: 0
                    LibraryTab.DOWNLOADS -> downloads.size
                    LibraryTab.CONTINUE -> continueWatching.size
                    LibraryTab.HISTORY -> (watchHistoryState as? UiState.Success)?.data?.size ?: 0
                }
                Surface(
                    onClick = { onSelectTab(tab) },
                    shape = CircleShape,
                    color = if (active) LumGold else CardSurface,
                    border = if (active) null else BorderStroke(1.dp, SubtleBorder),
                    modifier = Modifier.testTag("library_tab_${tab.name.lowercase()}")
                ) {
                    Text(
                        text = if (countBadge > 0) "${tab.label} ($countBadge)" else tab.label,
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium
                        ),
                        color = if (active) Color.White else TextPrimary,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        when (selectedTab) {
            LibraryTab.WATCHLIST -> {
                when (watchlistState) {
                    UiState.Loading -> ShimmerCatalogGridSkeleton()
                    is UiState.Error -> LumTvErrorCard(
                        message = watchlistState.message,
                        onRetry = null
                    )
                    is UiState.Success -> {
                        if (watchlistState.data.isEmpty()) {
                            EmptyLibraryState(
                                icon = Icons.Rounded.BookmarkBorder,
                                title = "My List is Empty",
                                subtitle = "Bookmark films or series to watch later."
                            )
                        } else {
                            val uniqueWatchlist = remember(watchlistState.data) {
                                watchlistState.data.distinctBy { it.id }
                            }
                            LazyVerticalGrid(
                                columns = GridCells.Adaptive(minSize = 114.dp),
                                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 28.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalArrangement = Arrangement.spacedBy(18.dp),
                                modifier = Modifier.fillMaxSize()
                            ) {
                                items(uniqueWatchlist, key = { it.id }) { saved ->
                                    val media = saved.toMediaItem()
                                    val transitionKey = "poster_watchlist_${media.mediaKey}"
                                    PosterCard(
                                        media = media,
                                        transitionKey = transitionKey,
                                        onClick = { onOpenDetails(media, transitionKey) }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            LibraryTab.DOWNLOADS -> {
                if (downloads.isEmpty()) {
                    EmptyLibraryState(
                        icon = Icons.Rounded.DownloadDone,
                        title = "No Downloads Yet",
                        subtitle = "Save any movie, web series, or anime in 360p–4K with your preferred audio."
                    )
                } else {
                    val activeTransfers = remember(downloads) {
                        downloads.filter { rec ->
                            rec.state in setOf(
                                DownloadState.DOWNLOADING,
                                DownloadState.QUEUED,
                                DownloadState.PAUSED,
                                DownloadState.FAILED
                            )
                        }
                    }
                    val completedSeriesGroups = remember(downloads) {
                        downloads
                            .filter { rec ->
                                rec.state == DownloadState.COMPLETED &&
                                    (rec.seasonNumber > 0 || rec.episodeNumber > 0 || rec.mediaType.equals("series", ignoreCase = true))
                            }
                            .groupBy { rec -> rec.mediaKey.ifBlank { rec.title.trim().lowercase() } }
                            .entries
                            .map { (groupKey, items) ->
                                val sortedEpisodes = items.sortedWith(
                                    compareBy<DownloadRecord> { it.seasonNumber.coerceAtLeast(1) }
                                        .thenBy { it.episodeNumber.coerceAtLeast(1) }
                                )
                                groupKey to sortedEpisodes
                            }
                    }
                    val completedMovies = remember(downloads) {
                        downloads.filter { rec ->
                            rec.state == DownloadState.COMPLETED &&
                                rec.seasonNumber <= 0 &&
                                rec.episodeNumber <= 0 &&
                                !rec.mediaType.equals("series", ignoreCase = true)
                        }
                    }
                    val totalSpeedBps = remember(activeTransfers) {
                        activeTransfers.filter { it.state == DownloadState.DOWNLOADING }.sumOf { it.speedBytesPerSec }
                    }
                    val totalSavedBytes = remember(downloads) {
                        downloads.sumOf { rec ->
                            if (rec.downloadedBytes > 0L) rec.downloadedBytes else rec.totalBytes.coerceAtLeast(0L)
                        }
                    }

                    Column(modifier = Modifier.fillMaxSize()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Surface(
                                    color = CardSurface,
                                    shape = CircleShape,
                                    border = BorderStroke(1.dp, SubtleBorder)
                                ) {
                                    Text(
                                        text = buildString {
                                            append("${downloads.size} item${if (downloads.size == 1) "" else "s"}")
                                            if (totalSavedBytes >= 1_048_576L) {
                                                val mb = totalSavedBytes / 1_048_576.0
                                                if (mb >= 1024.0) {
                                                    append(String.format(java.util.Locale.US, " · %.2f GB", mb / 1024.0))
                                                } else {
                                                    append(String.format(java.util.Locale.US, " · %.0f MB", mb))
                                                }
                                            }
                                        },
                                        style = MaterialTheme.typography.labelMedium,
                                        color = TextSecondary,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                    )
                                }
                                if (totalSpeedBps > 0L) {
                                    val speedChip = when {
                                        totalSpeedBps >= 1_048_576L -> String.format(java.util.Locale.US, "%.1f MB/s", totalSpeedBps / 1_048_576.0)
                                        totalSpeedBps >= 1_024L -> "${totalSpeedBps / 1_024L} KB/s"
                                        else -> "${totalSpeedBps} B/s"
                                    }
                                    Surface(
                                        color = LumGold.copy(alpha = 0.16f),
                                        shape = CircleShape,
                                        border = BorderStroke(1.dp, LumGold.copy(alpha = 0.45f))
                                    ) {
                                        Text(
                                            text = speedChip,
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                            color = LumYellow,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                        )
                                    }
                                }
                            }
                            TextButton(
                                onClick = onClearDownloads,
                                modifier = Modifier.testTag("clear_downloads_button")
                            ) {
                                Text("Clear Downloads", color = LumGold)
                            }
                        }

                        LazyColumn(
                            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 28.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            if (activeTransfers.isNotEmpty()) {
                                item(key = "header_active_transfers") {
                                    Text(
                                        text = "Active Transfers (${activeTransfers.size})",
                                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                        color = LumYellow,
                                        modifier = Modifier.padding(top = 4.dp, bottom = 2.dp)
                                    )
                                }
                                items(activeTransfers, key = { it.id }) { item ->
                                    DownloadRowCard(
                                        record = item,
                                        onOpenClick = { onOpenDownload(item) },
                                        onCopyClick = { onCopyDownloadLink(item) },
                                        onPauseClick = { onPauseDownload(item) },
                                        onResumeClick = { onResumeDownload(item) },
                                        onRetryClick = { onRetryDownload(item) },
                                        onCancelClick = { onCancelDownload(item) },
                                        onDeleteClick = { onRemoveDownload(item) }
                                    )
                                }
                            }

                            if (completedSeriesGroups.isNotEmpty()) {
                                item(key = "header_series_downloads") {
                                    Text(
                                        text = "Series (${completedSeriesGroups.size})",
                                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                        color = TextSecondary,
                                        modifier = Modifier.padding(top = 6.dp, bottom = 2.dp)
                                    )
                                }
                                completedSeriesGroups.forEach { (groupKey, episodes) ->
                                    val firstEp = episodes.first()
                                    val seasonsMap = episodes.groupBy { it.seasonNumber.coerceAtLeast(1) }.toSortedMap()
                                    item(key = "series_header_$groupKey") {
                                        Surface(
                                            color = ElevatedSurface.copy(alpha = 0.65f),
                                            shape = RoundedCornerShape(14.dp),
                                            border = BorderStroke(1.dp, SubtleBorder),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .testTag("download_series_group_$groupKey")
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.SpaceBetween
                                            ) {
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(
                                                        text = firstEp.title,
                                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                                        color = TextPrimary,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                    Text(
                                                        text = "${seasonsMap.size} Season${if (seasonsMap.size == 1) "" else "s"} · ${episodes.size} Episode${if (episodes.size == 1) "" else "s"}",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = LumYellow
                                                    )
                                                }
                                                Surface(
                                                    color = SuccessGreen.copy(alpha = 0.16f),
                                                    shape = CircleShape
                                                ) {
                                                    Text(
                                                        text = "Ready Offline",
                                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                                        color = SuccessGreen,
                                                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    seasonsMap.forEach { (seasonNum, seasonEps) ->
                                        if (seasonsMap.size > 1) {
                                            item(key = "series_${groupKey}_season_$seasonNum") {
                                                Text(
                                                    text = "Season $seasonNum",
                                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                                    color = LumYellow,
                                                    modifier = Modifier.padding(start = 6.dp, top = 2.dp)
                                                )
                                            }
                                        }
                                        items(seasonEps, key = { it.id }) { epRecord ->
                                            DownloadRowCard(
                                                record = epRecord,
                                                onOpenClick = { onOpenDownload(epRecord) },
                                                onCopyClick = { onCopyDownloadLink(epRecord) },
                                                onPauseClick = { onPauseDownload(epRecord) },
                                                onResumeClick = { onResumeDownload(epRecord) },
                                                onRetryClick = { onRetryDownload(epRecord) },
                                                onCancelClick = { onCancelDownload(epRecord) },
                                                onDeleteClick = { onRemoveDownload(epRecord) }
                                            )
                                        }
                                    }
                                }
                            }

                            if (completedMovies.isNotEmpty()) {
                                if (activeTransfers.isNotEmpty() || completedSeriesGroups.isNotEmpty()) {
                                    item(key = "header_movies_downloads") {
                                        Text(
                                            text = "Movies (${completedMovies.size})",
                                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                            color = TextSecondary,
                                            modifier = Modifier.padding(top = 6.dp, bottom = 2.dp)
                                        )
                                    }
                                }
                                items(completedMovies, key = { it.id }) { item ->
                                    DownloadRowCard(
                                        record = item,
                                        onOpenClick = { onOpenDownload(item) },
                                        onCopyClick = { onCopyDownloadLink(item) },
                                        onPauseClick = { onPauseDownload(item) },
                                        onResumeClick = { onResumeDownload(item) },
                                        onRetryClick = { onRetryDownload(item) },
                                        onCancelClick = { onCancelDownload(item) },
                                        onDeleteClick = { onRemoveDownload(item) }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            LibraryTab.CONTINUE -> {
                if (continueWatching.isEmpty()) {
                    EmptyLibraryState(
                        icon = Icons.Rounded.PlayArrow,
                        title = "Nothing in Progress",
                        subtitle = "Paused movies and episodes appear here."
                    )
                } else {
                    val uniqueContinue = remember(continueWatching) {
                        continueWatching.distinctBy { it.id }
                    }
                    LazyColumn(
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 28.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(uniqueContinue, key = { it.id }) { historyItem ->
                            HistoryRowCard(
                                item = historyItem,
                                onPlayClick = { onResumeHistory(historyItem) },
                                onDeleteClick = { onRemoveHistory(historyItem.id) }
                            )
                        }
                    }
                }
            }

            LibraryTab.HISTORY -> {
                when (watchHistoryState) {
                    UiState.Loading -> ShimmerHistoryListSkeleton()
                    is UiState.Error -> LumTvErrorCard(
                        message = watchHistoryState.message,
                        onRetry = null
                    )
                    is UiState.Success -> {
                        if (watchHistoryState.data.isEmpty()) {
                            EmptyLibraryState(
                                icon = Icons.Rounded.History,
                                title = "No Watch History",
                                subtitle = "Recently watched titles show up here."
                            )
                        } else {
                            Column(modifier = Modifier.fillMaxSize()) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp),
                                    horizontalArrangement = Arrangement.End
                                ) {
                                    TextButton(
                                        onClick = onClearHistory,
                                        modifier = Modifier.testTag("clear_history_button")
                                    ) {
                                        Text("Clear History", color = LumGold)
                                    }
                                }
                                val uniqueHistory = remember(watchHistoryState.data) {
                                    watchHistoryState.data.distinctBy { it.id }
                                }
                                LazyColumn(
                                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 28.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp),
                                    modifier = Modifier.fillMaxSize()
                                ) {
                                    items(uniqueHistory, key = { it.id }) { historyItem ->
                                        HistoryRowCard(
                                            item = historyItem,
                                            onPlayClick = { onResumeHistory(historyItem) },
                                            onDeleteClick = { onRemoveHistory(historyItem.id) }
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

@Composable
private fun HistoryRowCard(
    item: WatchHistoryItem,
    onPlayClick: () -> Unit,
    onDeleteClick: () -> Unit
) {
    Surface(
        color = CardSurface,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, SubtleBorder),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onPlayClick)
    ) {
        Row(
            modifier = Modifier.padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .width(120.dp)
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(ElevatedSurface)
            ) {
                AsyncImage(
                    model = item.backdropUrl.ifBlank { item.posterUrl },
                    contentDescription = item.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                LinearProgressIndicator(
                    progress = { item.progressFraction.coerceAtLeast(0.05f) },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(3.dp),
                    color = LumGold,
                    trackColor = Color.White.copy(alpha = 0.25f)
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(3.dp))
                val detail = buildString {
                    if (item.seasonNumber > 0 && item.episodeNumber > 0) {
                        append("S${item.seasonNumber} E${item.episodeNumber}")
                        if (item.episodeTitle.isNotBlank()) append(" · ${item.episodeTitle}")
                    } else if (item.completed) {
                        append("Watched")
                    } else if (item.remainingMinutes > 0) {
                        append("${item.remainingMinutes}m left")
                    } else {
                        append("Resume")
                    }
                }
                Text(
                    text = detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            IconButton(onClick = onPlayClick) {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = "Play ${item.title}",
                    tint = Color.White
                )
            }
            IconButton(onClick = onDeleteClick) {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = "Remove",
                    tint = TextSecondary
                )
            }
        }
    }
}

@Composable
private fun DownloadRowCard(
    record: DownloadRecord,
    onOpenClick: () -> Unit,
    onCopyClick: () -> Unit,
    onPauseClick: () -> Unit,
    onResumeClick: () -> Unit,
    onRetryClick: () -> Unit,
    onCancelClick: () -> Unit,
    onDeleteClick: () -> Unit
) {
    val isActiveProgress = record.state == DownloadState.DOWNLOADING ||
        record.state == DownloadState.QUEUED ||
        record.state == DownloadState.PAUSED

    Surface(
        color = CardSurface,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(
            1.dp,
            when (record.state) {
                DownloadState.FAILED -> ErrorCrimson.copy(alpha = 0.45f)
                DownloadState.COMPLETED -> SuccessGreen.copy(alpha = 0.45f)
                else -> SubtleBorder
            }
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpenClick)
            .testTag("download_card_${record.id}")
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .width(62.dp)
                        .aspectRatio(2f / 3f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(ElevatedSurface)
                ) {
                    AsyncImage(
                        model = record.posterUrl.ifBlank { record.backdropUrl },
                        contentDescription = record.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = record.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (record.seasonNumber > 0 && record.episodeNumber > 0) {
                        Text(
                            text = buildString {
                                append("S${record.seasonNumber} E${record.episodeNumber}")
                                if (record.episodeTitle.isNotBlank()) append(" · ${record.episodeTitle}")
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = LumYellow,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            color = LumGold,
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Text(
                                text = record.resolution,
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.ExtraBold),
                                color = Color.White,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                        Surface(
                            color = ElevatedSurface,
                            shape = RoundedCornerShape(6.dp),
                            border = BorderStroke(0.5.dp, SubtleBorder)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.GraphicEq,
                                    contentDescription = null,
                                    tint = LumYellow,
                                    modifier = Modifier.size(11.dp)
                                )
                                Text(
                                    text = record.audioLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextPrimary,
                                    maxLines = 1
                                )
                            }
                        }
                        if (record.formattedFileSize.isNotBlank()) {
                            Text(
                                text = record.formattedFileSize,
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    val showStoragePill = record.storageTarget != com.example.model.DownloadStorageTarget.APP_PRIVATE
                    val showYieldingPill = record.isThrottledForPlayback && record.state == DownloadState.DOWNLOADING
                    if (showStoragePill || showYieldingPill) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (showStoragePill) {
                                Surface(
                                    color = ElevatedSurface,
                                    shape = RoundedCornerShape(6.dp),
                                    border = BorderStroke(0.5.dp, SubtleBorder)
                                ) {
                                    Text(
                                        text = record.storageTarget.label,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TextSecondary,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                        maxLines = 1
                                    )
                                }
                            }
                            if (showYieldingPill) {
                                Surface(
                                    color = LumAmber.copy(alpha = 0.16f),
                                    shape = RoundedCornerShape(6.dp),
                                    border = BorderStroke(0.5.dp, LumAmber.copy(alpha = 0.5f))
                                ) {
                                    Text(
                                        text = "Yielding to Player",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = LumAmber,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(5.dp))
                    val statusDetail = buildString {
                        append(record.errorMessage ?: record.statusLabel)
                        if (record.state == DownloadState.DOWNLOADING) {
                            if (record.formattedSpeed.isNotBlank()) append(" · ${record.formattedSpeed}")
                            if (record.formattedEta.isNotBlank()) append(" · ${record.formattedEta}")
                        }
                    }
                    Text(
                        text = statusDetail,
                        style = MaterialTheme.typography.labelSmall,
                        color = when (record.state) {
                            DownloadState.FAILED -> ErrorCrimson
                            DownloadState.COMPLETED -> SuccessGreen
                            else -> TextSecondary
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                // State-aware primary action button
                when (record.state) {
                    DownloadState.DOWNLOADING, DownloadState.QUEUED -> {
                        IconButton(
                            onClick = onPauseClick,
                            modifier = Modifier.testTag("download_pause_${record.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Pause,
                                contentDescription = "Pause download",
                                tint = LumGold
                            )
                        }
                    }
                    DownloadState.PAUSED -> {
                        IconButton(
                            onClick = onResumeClick,
                            modifier = Modifier.testTag("download_resume_${record.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PlayArrow,
                                contentDescription = "Resume download",
                                tint = LumGold
                            )
                        }
                    }
                    DownloadState.FAILED -> {
                        IconButton(
                            onClick = onRetryClick,
                            modifier = Modifier.testTag("download_retry_${record.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = "Retry download",
                                tint = LumGold
                            )
                        }
                    }
                    DownloadState.COMPLETED -> {
                        IconButton(
                            onClick = onOpenClick,
                            modifier = Modifier.testTag("download_play_${record.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PlayArrow,
                                contentDescription = "Play downloaded video",
                                tint = SuccessGreen
                            )
                        }
                    }
                    DownloadState.EXTERNAL_LINK -> {
                        IconButton(
                            onClick = onRetryClick,
                            modifier = Modifier.testTag("download_start_inapp_${record.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Download,
                                contentDescription = "Download ${record.title} in app",
                                tint = LumGold
                            )
                        }
                    }
                }

                if (isActiveProgress) {
                    IconButton(
                        onClick = onCancelClick,
                        modifier = Modifier.testTag("download_cancel_${record.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Cancel download",
                            tint = ErrorCrimson
                        )
                    }
                } else {
                    IconButton(
                        onClick = onDeleteClick,
                        modifier = Modifier.testTag("download_delete_${record.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = "Remove download",
                            tint = TextSecondary
                        )
                    }
                }
            }

            if (isActiveProgress) {
                Spacer(modifier = Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = { (record.progressPercent / 100f).coerceIn(0.02f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(CircleShape),
                    color = if (record.state == DownloadState.PAUSED) TextSecondary else LumGold,
                    trackColor = ElevatedSurface
                )
            }
        }
    }
}

@Composable
private fun EmptyLibraryState(
    icon: ImageVector,
    title: String,
    subtitle: String
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Surface(
                color = CardSurface,
                shape = CircleShape,
                border = BorderStroke(1.dp, SubtleBorder),
                modifier = Modifier.size(64.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = LumGold,
                        modifier = Modifier.size(30.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.height(14.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                color = TextPrimary
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary
            )
        }
    }
}
