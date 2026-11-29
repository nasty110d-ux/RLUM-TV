package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.model.MediaItem
import com.example.model.UiState
import com.example.ui.components.LumTvErrorCard
import com.example.ui.components.PosterCard
import com.example.ui.components.ShimmerBlock
import com.example.ui.components.ShimmerCatalogGridSkeleton
import com.example.ui.theme.CardSurface
import com.example.ui.theme.LumGold
import com.example.ui.theme.LumYellow
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.SubtleBorder
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

@Composable
fun CatalogGridScreen(
    screenTitle: String,
    screenSubtitle: String,
    sectionPrefix: String,
    selectedGenre: String,
    genres: List<String>,
    itemsState: UiState<List<MediaItem>>,
    onSelectGenre: (String) -> Unit,
    onRetry: () -> Unit,
    onItemClick: (MediaItem, String) -> Unit,
    gridState: LazyGridState = rememberLazyGridState(),
    modifier: Modifier = Modifier
) {
    var sortMode by remember { mutableStateOf("Popular") }
    var hindiAudioOnly by remember { mutableStateOf(false) }
    val sortOptions = listOf("Popular", "Top Rated", "Newest", "Classic")

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(ObsidianBlack)
            .statusBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = screenTitle,
                    style = MaterialTheme.typography.headlineLarge,
                    color = TextPrimary
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = screenSubtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
            }
            if (itemsState is UiState.Loading) {
                ShimmerBlock(
                    modifier = Modifier
                        .width(54.dp)
                        .height(14.dp),
                    shape = RoundedCornerShape(4.dp)
                )
            } else if (itemsState is UiState.Success && itemsState.data.isNotEmpty()) {
                val visibleCount = remember(itemsState.data, hindiAudioOnly) {
                    if (hindiAudioOnly) itemsState.data.count { it.isHindiDubbed } else itemsState.data.size
                }
                Text(
                    text = "$visibleCount titles",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary
                )
            }
        }

        // Genre Filter Chips
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(genres) { genre ->
                val selected = genre.equals(selectedGenre, ignoreCase = true)
                Surface(
                    onClick = { onSelectGenre(genre) },
                    shape = CircleShape,
                    color = if (selected) LumGold else CardSurface,
                    border = if (selected) null else BorderStroke(1.dp, SubtleBorder),
                    modifier = Modifier.testTag("genre_filter_${genre.lowercase()}")
                ) {
                    Text(
                        text = genre,
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                        ),
                        color = if (selected) ObsidianBlack else TextPrimary,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                    )
                }
            }
        }

        // Sort Row (Popular, Top Rated, Newest, Classic) + Compact Hindi Audio Toggle
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            items(sortOptions) { option ->
                val active = option == sortMode
                Surface(
                    onClick = { sortMode = option },
                    shape = RoundedCornerShape(10.dp),
                    color = if (active) LumGold.copy(alpha = 0.20f) else Color.Transparent,
                    border = BorderStroke(1.dp, if (active) LumGold else SubtleBorder),
                    modifier = Modifier.testTag("catalog_sort_${option.lowercase().replace(" ", "_")}")
                ) {
                    Text(
                        text = option,
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium
                        ),
                        color = if (active) LumYellow else TextSecondary,
                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp)
                    )
                }
            }

            item(key = "hindi_audio_toggle") {
                Surface(
                    onClick = { hindiAudioOnly = !hindiAudioOnly },
                    shape = RoundedCornerShape(10.dp),
                    color = if (hindiAudioOnly) LumGold else CardSurface,
                    border = BorderStroke(1.dp, if (hindiAudioOnly) LumGold else SubtleBorder),
                    modifier = Modifier.testTag("catalog_hindi_filter")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.GraphicEq,
                            contentDescription = null,
                            tint = if (hindiAudioOnly) ObsidianBlack else LumGold,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = "Hindi",
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = if (hindiAudioOnly) FontWeight.ExtraBold else FontWeight.Medium
                            ),
                            color = if (hindiAudioOnly) ObsidianBlack else TextPrimary
                        )
                    }
                }
            }
        }

        // Grid Body
        when (itemsState) {
            UiState.Loading -> {
                ShimmerCatalogGridSkeleton()
            }

            is UiState.Error -> {
                LumTvErrorCard(
                    message = itemsState.message,
                    onRetry = onRetry
                )
            }

            is UiState.Success -> {
                val sorted = remember(itemsState.data, sortMode, hindiAudioOnly) {
                    val base = if (hindiAudioOnly) {
                        itemsState.data.filter { it.isHindiDubbed }
                    } else {
                        itemsState.data
                    }
                    when (sortMode) {
                        "Top Rated" -> base.sortedByDescending { it.rating }
                        "Newest" -> base.sortedByDescending { it.releaseYear.toIntOrNull() ?: 0 }
                        "Classic" -> base.sortedBy { it.releaseYear.toIntOrNull() ?: Int.MAX_VALUE }
                        else -> base
                    }
                }
                if (sorted.isEmpty()) {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.padding(horizontal = 24.dp)
                        ) {
                            Text(
                                text = if (hindiAudioOnly) {
                                    "No Hindi-dubbed titles in $selectedGenre"
                                } else {
                                    "No titles found for $selectedGenre"
                                },
                                style = MaterialTheme.typography.titleMedium,
                                color = TextPrimary
                            )
                            Surface(
                                onClick = {
                                    hindiAudioOnly = false
                                    if (!selectedGenre.equals("All", ignoreCase = true)) {
                                        onSelectGenre("All")
                                    }
                                },
                                shape = CircleShape,
                                color = LumGold
                            ) {
                                Text(
                                    text = "Show All Titles",
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                    color = ObsidianBlack,
                                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 9.dp)
                                )
                            }
                        }
                    }
                } else {
                    val uniqueSorted = remember(sorted) { sorted.distinctBy { it.mediaKey } }
                    LazyVerticalGrid(
                        state = gridState,
                        columns = GridCells.Adaptive(minSize = 114.dp),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 28.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(18.dp),
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("catalog_grid")
                    ) {
                        items(uniqueSorted, key = { it.mediaKey }) { item ->
                            val transitionKey = "poster_${sectionPrefix}_${item.mediaKey}"
                            PosterCard(
                                media = item,
                                transitionKey = transitionKey,
                                onClick = { onItemClick(item, transitionKey) }
                            )
                        }
                    }
                }
            }
        }
    }
}
