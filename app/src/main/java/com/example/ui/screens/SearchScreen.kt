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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.NorthWest
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.model.MediaCategory
import com.example.model.MediaItem
import com.example.model.MediaType
import com.example.model.UiState
import com.example.ui.components.LumTvErrorCard
import com.example.ui.components.PosterCard
import com.example.ui.components.ShimmerCatalogGridSkeleton
import com.example.ui.components.ShimmerSearchHintsSkeleton
import com.example.ui.components.categoryIconFor
import com.example.ui.theme.CardSurface
import com.example.ui.theme.DeepSurface
import com.example.ui.theme.ElevatedSurface
import com.example.ui.theme.LumCopper
import com.example.ui.theme.LumGold
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.SubtleBorder
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

@Composable
fun SearchScreen(
    query: String,
    searchHints: List<MediaItem>,
    isHintsLoading: Boolean = false,
    popularHints: List<String>,
    searchState: UiState<List<MediaItem>>,
    recentSearches: List<String>,
    recentSearchedItems: List<MediaItem>,
    categories: List<MediaCategory>,
    onQueryChange: (String) -> Unit,
    onSubmitQuery: (String) -> Unit,
    onRemoveRecentSearch: (String) -> Unit,
    onRemoveRecentItem: (String) -> Unit,
    onClearRecentSearches: () -> Unit,
    onSelectCategory: (MediaCategory) -> Unit,
    onItemClick: (MediaItem, String) -> Unit,
    onRecentItemClick: (MediaItem, String) -> Unit,
    modifier: Modifier = Modifier
) {
    val focusManager = LocalFocusManager.current
    var showHints by remember { mutableStateOf(true) }
    var resultFilter by remember { mutableStateOf("All") }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(ObsidianBlack)
            .statusBarsPadding()
    ) {
        // Minimal Search Header
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            Text(
                text = "Search",
                style = MaterialTheme.typography.headlineLarge,
                color = TextPrimary
            )
            Spacer(modifier = Modifier.height(10.dp))
            OutlinedTextField(
                value = query,
                onValueChange = { next ->
                    showHints = true
                    onQueryChange(next)
                },
                placeholder = {
                    Text(
                        text = "Movies, series, genres...",
                        color = TextSecondary
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        tint = LumGold
                    )
                },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(
                            onClick = {
                                showHints = true
                                onQueryChange("")
                            },
                            modifier = Modifier.testTag("clear_search_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Clear search",
                                tint = TextSecondary
                            )
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = CardSurface,
                    unfocusedContainerColor = CardSurface,
                    focusedBorderColor = LumGold,
                    unfocusedBorderColor = SubtleBorder,
                    focusedTextColor = TextPrimary,
                    unfocusedTextColor = TextPrimary,
                    cursorColor = LumGold
                ),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(
                    onSearch = {
                        showHints = false
                        focusManager.clearFocus()
                        onSubmitQuery(query)
                    }
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("search_input_field")
            )
        }

        if (query.isBlank()) {
            val hasRecentHistory = recentSearchedItems.isNotEmpty() || recentSearches.isNotEmpty()

            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 154.dp),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 28.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                // Minimal, clean Recent Search History (only rendered when history exists)
                if (hasRecentHistory) {
                    item(span = { GridItemSpan(maxLineSpan) }, key = "recent_search_history_section") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 8.dp)
                                .testTag("recent_search_history_section")
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "Recent",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = TextPrimary
                                )
                                Text(
                                    text = "Clear",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = LumGold,
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .clickable(onClick = onClearRecentSearches)
                                        .padding(horizontal = 8.dp, vertical = 4.dp)
                                        .testTag("clear_recent_searches_button")
                                )
                            }

                            if (recentSearchedItems.isNotEmpty()) {
                                val uniqueRecentItems = remember(recentSearchedItems) {
                                    recentSearchedItems.distinctBy { it.mediaKey }
                                }
                                Spacer(modifier = Modifier.height(10.dp))
                                LazyRow(
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    modifier = Modifier.testTag("recent_searched_movies_row")
                                ) {
                                    items(
                                        items = uniqueRecentItems,
                                        key = { "recent_item_${it.mediaKey}" }
                                    ) { item ->
                                        MinimalRecentMediaTile(
                                            media = item,
                                            onClick = {
                                                onRecentItemClick(item, "poster_recent_${item.mediaKey}")
                                            },
                                            onRemove = { onRemoveRecentItem(item.mediaKey) }
                                        )
                                    }
                                }
                            }

                            if (recentSearches.isNotEmpty()) {
                                val uniqueRecentQueries = remember(recentSearches) {
                                    recentSearches.distinctBy { it.lowercase() }
                                }
                                Spacer(modifier = Modifier.height(10.dp))
                                LazyRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.testTag("recent_search_queries_row")
                                ) {
                                    items(
                                        items = uniqueRecentQueries,
                                        key = { "recent_query_${it.lowercase()}" }
                                    ) { recent ->
                                        MinimalRecentQueryChip(
                                            text = recent,
                                            onClick = {
                                                showHints = false
                                                onSubmitQuery(recent)
                                            },
                                            onRemove = { onRemoveRecentSearch(recent) }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Clean Trending / Popular Chips
                item(span = { GridItemSpan(maxLineSpan) }, key = "popular_searches_section") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 6.dp)
                    ) {
                        Text(
                            text = "Trending",
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(popularHints) { hint ->
                                Surface(
                                    onClick = {
                                        showHints = false
                                        onSubmitQuery(hint)
                                    },
                                    shape = CircleShape,
                                    color = CardSurface,
                                    border = BorderStroke(1.dp, SubtleBorder)
                                ) {
                                    Text(
                                        text = hint,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = TextPrimary,
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                item(span = { GridItemSpan(maxLineSpan) }, key = "genres_header") {
                    Text(
                        text = "Browse Genres",
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }

                items(categories, key = { it.id }) { cat ->
                    val gradientColors = when (cat.id) {
                        "action" -> listOf(Color(0xFF4A2506), Color(0xFF8C4A0A))
                        "horror" -> listOf(Color(0xFF450A14), Color(0xFF1C0A0E))
                        "thriller" -> listOf(Color(0xFF332606), Color(0xFF6B4C06))
                        "scifi" -> listOf(Color(0xFF0A332B), Color(0xFF1A5C48))
                        "comedy" -> listOf(Color(0xFF4D3405), Color(0xFF9C6908))
                        "drama" -> listOf(Color(0xFF3D1710), Color(0xFF7A3219))
                        "mystery" -> listOf(Color(0xFF212B16), Color(0xFF4A5C1F))
                        else -> listOf(LumGold.copy(alpha = 0.45f), LumCopper.copy(alpha = 0.45f))
                    }
                    Surface(
                        onClick = {
                            showHints = false
                            onSelectCategory(cat)
                        },
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(82.dp)
                            .testTag("search_category_${cat.id}")
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Brush.linearGradient(gradientColors))
                                .padding(14.dp)
                        ) {
                            Icon(
                                imageVector = categoryIconFor(cat.id),
                                contentDescription = null,
                                tint = Color.White.copy(alpha = 0.24f),
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .size(26.dp)
                            )
                            Column(modifier = Modifier.align(Alignment.BottomStart)) {
                                Text(
                                    text = cat.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = TextPrimary
                                )
                                Text(
                                    text = cat.subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextPrimary.copy(alpha = 0.72f),
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }
        } else {
            val showingLiveHints = showHints && (searchHints.isNotEmpty() || isHintsLoading)

            if (showingLiveHints) {
                // Focused, uncluttered Smart Search Hints with Posters while typing
                Surface(
                    color = DeepSurface,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, SubtleBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .testTag("search_hints_card")
                ) {
                    if (searchHints.isEmpty() && isHintsLoading) {
                        ShimmerSearchHintsSkeleton()
                    } else {
                        val uniqueHints = remember(searchHints) {
                            searchHints.distinctBy { it.mediaKey }.take(6)
                        }
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 380.dp)
                        ) {
                            itemsIndexed(
                                items = uniqueHints,
                                key = { _, item -> "smart_hint_${item.mediaKey}" }
                            ) { idx, hint ->
                                SmartSearchHintRow(
                                    hint = hint,
                                    query = query,
                                    onOpenHint = {
                                        focusManager.clearFocus()
                                        onItemClick(hint, "poster_hint_${hint.mediaKey}")
                                    },
                                    onFillQuery = {
                                        showHints = false
                                        focusManager.clearFocus()
                                        onSubmitQuery(hint.title)
                                    }
                                )
                                if (idx < uniqueHints.lastIndex) {
                                    HorizontalDivider(
                                        color = SubtleBorder.copy(alpha = 0.4f),
                                        modifier = Modifier.padding(horizontal = 12.dp)
                                    )
                                }
                            }
                            item(key = "see_all_results_row") {
                                HorizontalDivider(color = SubtleBorder.copy(alpha = 0.5f))
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            showHints = false
                                            focusManager.clearFocus()
                                            onSubmitQuery(query)
                                        }
                                        .padding(horizontal = 14.dp, vertical = 12.dp)
                                        .testTag("smart_hints_see_all"),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Search,
                                        contentDescription = null,
                                        tint = LumGold,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = "Search \"${query.trim()}\"",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = LumGold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            } else {
                when (searchState) {
                    UiState.Loading -> {
                        ShimmerCatalogGridSkeleton()
                    }

                    is UiState.Error -> {
                        LumTvErrorCard(
                            message = searchState.message,
                            onRetry = { onSubmitQuery(query) }
                        )
                    }

                    is UiState.Success -> {
                        val filteredResults = remember(searchState.data, resultFilter) {
                            when (resultFilter) {
                                "Films" -> searchState.data.filter { it.mediaType == MediaType.MOVIE }
                                "Series" -> searchState.data.filter { it.mediaType == MediaType.SERIES }
                                else -> searchState.data
                            }
                        }

                        if (searchState.data.isEmpty()) {
                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier.padding(horizontal = 24.dp)
                                ) {
                                    Text(
                                        text = "No results for \"$query\"",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = TextPrimary
                                    )
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Text(
                                        text = "Try another title or genre",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = TextSecondary
                                    )
                                }
                            }
                        } else {
                            // Minimal Type Filter + Result Count Row
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                listOf("All", "Films", "Series").forEach { filterOption ->
                                    val active = resultFilter == filterOption
                                    Surface(
                                        onClick = { resultFilter = filterOption },
                                        shape = CircleShape,
                                        color = if (active) LumGold else CardSurface,
                                        border = if (active) null else BorderStroke(1.dp, SubtleBorder)
                                    ) {
                                        Text(
                                            text = filterOption,
                                            style = MaterialTheme.typography.labelMedium.copy(
                                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium
                                            ),
                                            color = if (active) Color.White else TextPrimary,
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.weight(1f))
                                Text(
                                    text = "${filteredResults.size} found",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextSecondary
                                )
                            }

                            if (filteredResults.isEmpty()) {
                                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    Text(
                                        text = "No $resultFilter matching \"$query\"",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = TextSecondary
                                    )
                                }
                            } else {
                                val uniqueResults = remember(filteredResults) {
                                    filteredResults.distinctBy { it.mediaKey }
                                }
                                LazyVerticalGrid(
                                    columns = GridCells.Adaptive(minSize = 114.dp),
                                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 28.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(18.dp),
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .testTag("search_results_grid")
                                ) {
                                    items(uniqueResults, key = { it.mediaKey }) { item ->
                                        val transitionKey = "poster_search_${item.mediaKey}"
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
        }
    }
}

@Composable
private fun MinimalRecentMediaTile(
    media: MediaItem,
    onClick: () -> Unit,
    onRemove: () -> Unit
) {
    Column(
        modifier = Modifier
            .width(88.dp)
            .testTag("recent_media_card_${media.mediaKey}")
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .clip(RoundedCornerShape(12.dp))
                .background(CardSurface)
                .clickable(onClick = onClick)
        ) {
            AsyncImage(
                model = media.posterUrl.ifBlank { media.backdropUrl },
                contentDescription = media.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(5.dp)
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(ObsidianBlack.copy(alpha = 0.72f))
                    .clickable(onClick = onRemove)
                    .testTag("remove_recent_media_${media.mediaKey}"),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Remove ${media.title}",
                    tint = Color.White,
                    modifier = Modifier.size(13.dp)
                )
            }
        }
        Spacer(modifier = Modifier.height(5.dp))
        Text(
            text = media.title,
            style = MaterialTheme.typography.labelMedium,
            color = TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun MinimalRecentQueryChip(
    text: String,
    onClick: () -> Unit,
    onRemove: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = ElevatedSurface.copy(alpha = 0.55f),
        border = BorderStroke(1.dp, SubtleBorder.copy(alpha = 0.7f)),
        modifier = Modifier.testTag("recent_query_chip")
    ) {
        Row(
            modifier = Modifier.padding(start = 11.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.History,
                contentDescription = null,
                tint = TextSecondary,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = text,
                style = MaterialTheme.typography.labelLarge,
                color = TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Box(
                modifier = Modifier
                    .size(22.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onRemove),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Remove $text",
                    tint = TextSecondary,
                    modifier = Modifier.size(13.dp)
                )
            }
        }
    }
}

@Composable
private fun SmartSearchHintRow(
    hint: MediaItem,
    query: String,
    onOpenHint: () -> Unit,
    onFillQuery: () -> Unit
) {
    val cleanQuery = query.trim()
    val highlightedTitle = remember(hint.title, cleanQuery) {
        buildAnnotatedString {
            if (cleanQuery.isBlank()) {
                append(hint.title)
            } else {
                val matchIndex = hint.title.indexOf(cleanQuery, ignoreCase = true)
                if (matchIndex >= 0) {
                    val matchEnd = matchIndex + cleanQuery.length
                    append(hint.title.substring(0, matchIndex))
                    withStyle(SpanStyle(color = LumGold, fontWeight = FontWeight.Bold)) {
                        append(hint.title.substring(matchIndex, matchEnd))
                    }
                    append(hint.title.substring(matchEnd))
                } else {
                    append(hint.title)
                }
            }
        }
    }

    val metaLine = remember(hint) {
        buildList {
            if (hint.releaseYear.isNotBlank()) add(hint.releaseYear)
            add(if (hint.mediaType == MediaType.SERIES) "Series" else "Film")
            if (hint.isHindiDubbed) add("Hindi")
            add("★ ${hint.formattedRating}")
        }.joinToString(" · ")
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpenHint)
            .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp)
            .testTag("smart_hint_row_${hint.mediaKey}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        AsyncImage(
            model = hint.posterUrl.ifBlank { hint.backdropUrl },
            contentDescription = hint.title,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(width = 40.dp, height = 56.dp)
                .clip(RoundedCornerShape(7.dp))
                .background(ElevatedSurface)
        )

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = highlightedTitle,
                style = MaterialTheme.typography.titleSmall,
                color = TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = metaLine,
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        IconButton(
            onClick = onFillQuery,
            modifier = Modifier.testTag("smart_hint_fill_${hint.mediaKey}")
        ) {
            Icon(
                imageVector = Icons.Rounded.NorthWest,
                contentDescription = "Search ${hint.title}",
                tint = TextSecondary,
                modifier = Modifier.size(17.dp)
            )
        }
    }
}
