package com.example.ui.screens

import androidx.activity.compose.BackHandler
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.data.download.DownloadRepository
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

private enum class DownloadStatusFilter(val label: String) {
    ALL("All"),
    DOWNLOADING("Downloading"),
    COMPLETED("Completed"),
    FAILED("Failed")
}

@Composable
fun MyListScreen(
    selectedTab: LibraryTab,
    isCloudSynced: Boolean,
    watchlistState: UiState<List<WatchlistItem>>,
    watchHistoryState: UiState<List<WatchHistoryItem>>,
    continueWatching: List<WatchHistoryItem>,
    downloads: List<DownloadRecord> = emptyList(),
    availableStorageBytes: Long = 0L,
    showLibraryTabs: Boolean = true,
    onSelectTab: (LibraryTab) -> Unit,
    onExploreContent: () -> Unit = {},
    onOpenDetails: (MediaItem, String) -> Unit,
    onRemoveWatchlist: (MediaItem) -> Unit = {},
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
    var pendingDeleteDownload by remember { mutableStateOf<DownloadRecord?>(null) }
    var showClearDownloadsConfirm by remember { mutableStateOf(false) }
    var selectedDownloadFilter by remember { mutableStateOf(DownloadStatusFilter.ALL) }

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
                text = if (!showLibraryTabs && selectedTab == LibraryTab.DOWNLOADS) {
                    stringResource(R.string.downloads_title)
                } else {
                    stringResource(R.string.nav_my_list)
                },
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

        if (showLibraryTabs) {
            val visibleTabs = remember {
                listOf(LibraryTab.WATCHLIST, LibraryTab.CONTINUE, LibraryTab.HISTORY)
            }
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(visibleTabs) { tab ->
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
                                subtitle = "Bookmark films or series to watch later.",
                                actionLabel = "Explore Content",
                                onActionClick = onExploreContent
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
                                    Box {
                                        PosterCard(
                                            media = media,
                                            transitionKey = transitionKey,
                                            onClick = { onOpenDetails(media, transitionKey) }
                                        )
                                        IconButton(
                                            onClick = { onRemoveWatchlist(media) },
                                            modifier = Modifier
                                                .align(Alignment.TopEnd)
                                                .size(48.dp)
                                                .testTag("remove_watchlist_${media.mediaKey}")
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(26.dp)
                                                    .clip(CircleShape)
                                                    .background(ObsidianBlack.copy(alpha = 0.80f)),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Close,
                                                    contentDescription = "Remove ${media.title} from Watchlist",
                                                    tint = TextPrimary,
                                                    modifier = Modifier.size(14.dp)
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

            LibraryTab.DOWNLOADS -> {
                val groupedDownloads = remember(downloads) {
                    DownloadRepository.groupDuplicateFailedRecords(downloads)
                }
                if (groupedDownloads.isEmpty()) {
                    EmptyLibraryState(
                        icon = Icons.Rounded.DownloadDone,
                        title = "No Downloads Yet",
                        subtitle = if (availableStorageBytes > 0L) {
                            "Offline repository downloads appear here · Free space: ${DownloadRecord.formatBytes(availableStorageBytes)}"
                        } else {
                            "Offline repository downloads appear here."
                        },
                        actionLabel = "Explore Content",
                        onActionClick = onExploreContent
                    )
                } else {
                    val filteredDownloads = remember(groupedDownloads, selectedDownloadFilter) {
                        when (selectedDownloadFilter) {
                            DownloadStatusFilter.ALL -> groupedDownloads
                            DownloadStatusFilter.DOWNLOADING -> groupedDownloads.filter {
                                it.state == DownloadState.DOWNLOADING ||
                                    it.state == DownloadState.QUEUED ||
                                    it.state == DownloadState.PAUSED
                            }
                            DownloadStatusFilter.COMPLETED -> groupedDownloads.filter { it.state == DownloadState.COMPLETED }
                            DownloadStatusFilter.FAILED -> groupedDownloads.filter {
                                it.state == DownloadState.FAILED || it.state == DownloadState.EXTERNAL_LINK
                            }
                        }
                    }
                    val downloadingTransfers = remember(filteredDownloads) {
                        filteredDownloads.filter { rec ->
                            rec.state == DownloadState.DOWNLOADING ||
                                rec.state == DownloadState.QUEUED ||
                                rec.state == DownloadState.PAUSED
                        }
                    }
                    val failedTransfers = remember(filteredDownloads) {
                        filteredDownloads.filter { rec ->
                            rec.state == DownloadState.FAILED || rec.state == DownloadState.EXTERNAL_LINK
                        }
                    }
                    val completedSeriesGroups = remember(filteredDownloads) {
                        filteredDownloads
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
                    val completedMovies = remember(filteredDownloads) {
                        filteredDownloads.filter { rec ->
                            rec.state == DownloadState.COMPLETED &&
                                rec.seasonNumber <= 0 &&
                                rec.episodeNumber <= 0 &&
                                !rec.mediaType.equals("series", ignoreCase = true)
                        }
                    }
                    val totalSpeedBps = remember(downloads) {
                        downloads.filter { it.state == DownloadState.DOWNLOADING }.sumOf { it.speedBytesPerSec }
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
                            LazyRow(
                                modifier = Modifier.weight(1f),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                item {
                                    Surface(
                                        color = CardSurface,
                                        shape = CircleShape,
                                        border = BorderStroke(1.dp, SubtleBorder)
                                    ) {
                                        Text(
                                            text = buildString {
                                                append("${downloads.size} item${if (downloads.size == 1) "" else "s"}")
                                                if (totalSavedBytes > 0L) {
                                                    append(" · ${DownloadRecord.formatBytes(totalSavedBytes)}")
                                                }
                                            },
                                            style = MaterialTheme.typography.labelMedium,
                                            color = TextSecondary,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                        )
                                    }
                                }
                                if (availableStorageBytes > 0L) {
                                    item {
                                        Surface(
                                            color = CardSurface,
                                            shape = CircleShape,
                                            border = BorderStroke(1.dp, SubtleBorder),
                                            modifier = Modifier.testTag("downloads_available_storage_badge")
                                        ) {
                                            Text(
                                                text = "Free: ${DownloadRecord.formatBytes(availableStorageBytes)}",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = TextPrimary,
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                            )
                                        }
                                    }
                                }
                                if (totalSpeedBps > 0L) {
                                    val speedChip = when {
                                        totalSpeedBps >= 1_048_576L -> String.format(java.util.Locale.US, "%.1f MB/s", totalSpeedBps / 1_048_576.0)
                                        totalSpeedBps >= 1_024L -> "${totalSpeedBps / 1_024L} KB/s"
                                        else -> "${totalSpeedBps} B/s"
                                    }
                                    item {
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
                            }
                            TextButton(
                                onClick = { showClearDownloadsConfirm = true },
                                modifier = Modifier.testTag("clear_downloads_button")
                            ) {
                                Text("Clear All", color = LumGold)
                            }
                        }

                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(DownloadStatusFilter.entries) { filter ->
                                val active = filter == selectedDownloadFilter
                                val filterCount = when (filter) {
                                    DownloadStatusFilter.ALL -> groupedDownloads.size
                                    DownloadStatusFilter.DOWNLOADING -> groupedDownloads.count {
                                        it.state == DownloadState.DOWNLOADING ||
                                            it.state == DownloadState.QUEUED ||
                                            it.state == DownloadState.PAUSED
                                    }
                                    DownloadStatusFilter.COMPLETED -> groupedDownloads.count { it.state == DownloadState.COMPLETED }
                                    DownloadStatusFilter.FAILED -> groupedDownloads.count {
                                        it.state == DownloadState.FAILED || it.state == DownloadState.EXTERNAL_LINK
                                    }
                                }
                                Surface(
                                    onClick = { selectedDownloadFilter = filter },
                                    shape = CircleShape,
                                    color = if (active) LumGold else CardSurface,
                                    border = if (active) null else BorderStroke(1.dp, SubtleBorder),
                                    modifier = Modifier.testTag("download_filter_${filter.name.lowercase()}")
                                ) {
                                    Text(
                                        text = if (filterCount > 0) "${filter.label} ($filterCount)" else filter.label,
                                        style = MaterialTheme.typography.labelMedium.copy(
                                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium
                                        ),
                                        color = if (active) Color.White else TextPrimary,
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
                                    )
                                }
                            }
                        }

                        if (filteredDownloads.isEmpty()) {
                            EmptyLibraryState(
                                icon = Icons.Rounded.DownloadDone,
                                title = "No ${selectedDownloadFilter.label} Downloads",
                                subtitle = "Switch filter above to view your other saved or active downloads."
                            )
                        } else {
                            LazyColumn(
                                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 28.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier.fillMaxSize()
                            ) {
                                if (downloadingTransfers.isNotEmpty()) {
                                    item(key = "header_downloading_section") {
                                        Text(
                                            text = "Downloading (${downloadingTransfers.size})",
                                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                            color = LumYellow,
                                            modifier = Modifier
                                                .padding(top = 4.dp, bottom = 2.dp)
                                                .testTag("downloads_section_downloading")
                                        )
                                    }
                                    items(downloadingTransfers, key = { it.id }) { item ->
                                        DownloadRowCard(
                                            record = item,
                                            onOpenClick = { onOpenDownload(item) },
                                            onCopyClick = { onCopyDownloadLink(item) },
                                            onPauseClick = { onPauseDownload(item) },
                                            onResumeClick = { onResumeDownload(item) },
                                            onRetryClick = { onRetryDownload(item) },
                                            onCancelClick = { onCancelDownload(item) },
                                            onDeleteClick = { pendingDeleteDownload = item }
                                        )
                                    }
                                }

                                val totalCompletedCount = completedMovies.size + completedSeriesGroups.sumOf { it.second.size }
                                if (totalCompletedCount > 0) {
                                    item(key = "header_completed_section") {
                                        Text(
                                            text = "Completed ($totalCompletedCount)",
                                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                            color = SuccessGreen,
                                            modifier = Modifier
                                                .padding(top = 6.dp, bottom = 2.dp)
                                                .testTag("downloads_section_completed")
                                        )
                                    }
                                }

                                if (completedSeriesGroups.isNotEmpty()) {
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
                                                    onDeleteClick = { pendingDeleteDownload = epRecord }
                                                )
                                            }
                                        }
                                    }
                                }

                                if (completedMovies.isNotEmpty()) {
                                    items(completedMovies, key = { it.id }) { item ->
                                        DownloadRowCard(
                                            record = item,
                                            onOpenClick = { onOpenDownload(item) },
                                            onCopyClick = { onCopyDownloadLink(item) },
                                            onPauseClick = { onPauseDownload(item) },
                                            onResumeClick = { onResumeDownload(item) },
                                            onRetryClick = { onRetryDownload(item) },
                                            onCancelClick = { onCancelDownload(item) },
                                            onDeleteClick = { pendingDeleteDownload = item }
                                        )
                                    }
                                }

                                if (failedTransfers.isNotEmpty()) {
                                    item(key = "header_failed_section") {
                                        Text(
                                            text = "Failed (${failedTransfers.size})",
                                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                            color = ErrorCrimson,
                                            modifier = Modifier
                                                .padding(top = 6.dp, bottom = 2.dp)
                                                .testTag("downloads_section_failed")
                                        )
                                    }
                                    items(failedTransfers, key = { it.id }) { item ->
                                        DownloadRowCard(
                                            record = item,
                                            onOpenClick = { onOpenDownload(item) },
                                            onCopyClick = { onCopyDownloadLink(item) },
                                            onPauseClick = { onPauseDownload(item) },
                                            onResumeClick = { onResumeDownload(item) },
                                            onRetryClick = { onRetryDownload(item) },
                                            onCancelClick = { onCancelDownload(item) },
                                            onDeleteClick = { pendingDeleteDownload = item }
                                        )
                                    }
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
                        subtitle = "Paused movies and episodes appear here.",
                        actionLabel = "Explore Content",
                        onActionClick = onExploreContent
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
                                subtitle = "Recently watched titles show up here.",
                                actionLabel = "Explore Content",
                                onActionClick = onExploreContent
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
                                        Text(stringResource(R.string.settings_clear_history), color = LumGold)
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

    val recordToDelete = pendingDeleteDownload
    if (recordToDelete != null) {
        AlertDialog(
            onDismissRequest = { pendingDeleteDownload = null },
            containerColor = CardSurface,
            title = {
                Text("Delete downloaded file?", color = TextPrimary)
            },
            text = {
                Text(
                    text = "Remove \"${recordToDelete.title}\" (${recordToDelete.resolution}) and delete its saved media file from device storage?",
                    color = TextSecondary
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onRemoveDownload(recordToDelete)
                        pendingDeleteDownload = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ErrorCrimson, contentColor = Color.White),
                    modifier = Modifier.testTag("confirm_delete_download_button")
                ) {
                    Text("Delete File")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteDownload = null }) {
                    Text("Keep", color = TextSecondary)
                }
            }
        )
    }

    if (showClearDownloadsConfirm) {
        AlertDialog(
            onDismissRequest = { showClearDownloadsConfirm = false },
            containerColor = CardSurface,
            title = {
                Text("Clear all downloads?", color = TextPrimary)
            },
            text = {
                Text(
                    text = "Cancel active transfers and delete all offline files stored by LUMTV?",
                    color = TextSecondary
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onClearDownloads()
                        showClearDownloadsConfirm = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ErrorCrimson, contentColor = Color.White),
                    modifier = Modifier.testTag("confirm_clear_downloads_button")
                ) {
                    Text("Clear All")
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearDownloadsConfirm = false }) {
                    Text("Cancel", color = TextSecondary)
                }
            }
        )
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
                        .height(4.dp),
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
                val pct = (item.progressFraction * 100f).toInt().coerceIn(0, 100)
                val detail = buildString {
                    if (item.seasonNumber > 0 && item.episodeNumber > 0) {
                        append("S${item.seasonNumber} E${item.episodeNumber}")
                        if (item.episodeTitle.isNotBlank()) append(" · ${item.episodeTitle}")
                        if (!item.completed && pct > 0) append(" · $pct% watched")
                    } else if (item.completed) {
                        append("Completed")
                    } else {
                        if (pct > 0) append("$pct% watched")
                        if (item.remainingMinutes > 0) {
                            if (isNotEmpty()) append(" · ")
                            append("${item.remainingMinutes}m left")
                        } else if (isEmpty()) {
                            append("Resume")
                        }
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
                            if (record.providerName.isNotBlank()) {
                                Surface(
                                    color = ElevatedSurface,
                                    shape = RoundedCornerShape(6.dp),
                                    border = BorderStroke(0.5.dp, SubtleBorder)
                                ) {
                                    Text(
                                        text = record.providerName,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = LumYellow,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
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
    subtitle: String,
    actionLabel: String? = null,
    onActionClick: (() -> Unit)? = null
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
            if (!actionLabel.isNullOrBlank() && onActionClick != null) {
                Spacer(modifier = Modifier.height(18.dp))
                Button(
                    onClick = onActionClick,
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = LumGold,
                        contentColor = Color.White
                    ),
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("empty_explore_button")
                ) {
                    Text(
                        text = actionLabel,
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold)
                    )
                }
            }
        }
    }
}
