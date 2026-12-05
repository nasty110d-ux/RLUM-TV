package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.defaultMinSize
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
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.NorthWest
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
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
import com.example.ui.theme.ErrorCrimson
import com.example.ui.theme.LumCopper
import com.example.ui.theme.LumGold
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.SubtleBorder
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.vega.SmartAudioFilter
import com.example.vega.SmartContentFilterEngine
import com.example.vega.SmartContentFilterState
import com.example.vega.SmartModeFilter
import com.example.vega.SmartQualityFilter
import com.example.vega.SmartSortOrder
import com.example.vega.SmartSourceFilter
import com.example.vega.VegaExpandProviderStatus
import com.example.vega.VegaExpandedProviderSection
import com.example.vega.VegaProviderIds

internal object SearchFilterOptions {
    val types = listOf("All", "Movies", "Web Series", "Anime")
    val languages = listOf("All", "Hindi", "English", "Korean", "Japanese", "Tamil", "Telugu", "Spanish")
    val genres = listOf("All", "Action", "Thriller", "Comedy", "Drama", "Sci-Fi", "Horror", "Mystery", "Anime")
    val years = listOf("All", "2025+", "2024", "2020-2023", "Classic")
    val sortOptions = listOf("Relevance", "Rating", "Newest", "Title A-Z")
}

internal fun filterSearchCatalog(
    items: List<MediaItem>,
    typeFilter: String = "All",
    languageFilter: String = "All",
    genreFilter: String = "All",
    yearFilter: String = "All",
    sortBy: String = "Relevance",
    query: String = ""
): List<MediaItem> {
    val filtered = items.filter { item ->
        val isAnime = item.aniListId != null ||
            item.genres.any { it.contains("anim", ignoreCase = true) } ||
            item.originalLanguage.equals("ja", ignoreCase = true) ||
            item.title.contains("anime", ignoreCase = true)
        val matchesType = when (typeFilter) {
            "Movies" -> item.mediaType == MediaType.MOVIE
            "Web Series" -> item.mediaType == MediaType.SERIES
            "Anime" -> isAnime
            else -> true
        }
        val matchesLang = when {
            languageFilter == "All" -> true
            languageFilter.equals("Hindi", ignoreCase = true) ->
                item.isHindiDubbed ||
                    item.audioBadge.contains("Hindi", ignoreCase = true) ||
                    item.originalLanguage.equals("hi", ignoreCase = true) ||
                    item.originalLanguage.equals("hindi", ignoreCase = true) ||
                    item.spokenLanguages.any { it.contains("Hindi", ignoreCase = true) }
            else -> {
                val codePrefix = languageFilter.take(2)
                item.originalLanguage.equals(languageFilter, ignoreCase = true) ||
                    item.originalLanguage.equals(codePrefix, ignoreCase = true) ||
                    item.audioBadge.contains(languageFilter, ignoreCase = true) ||
                    item.spokenLanguages.any { it.contains(languageFilter, ignoreCase = true) }
            }
        }
        val matchesGenre = when {
            genreFilter == "All" -> true
            genreFilter.equals("Anime", ignoreCase = true) ->
                item.genres.any { it.contains("Anim", ignoreCase = true) } ||
                    item.originalLanguage.equals("ja", ignoreCase = true)
            genreFilter.equals("Sci-Fi", ignoreCase = true) ->
                item.genres.any { it.contains("Sci-Fi", ignoreCase = true) || it.contains("Science", ignoreCase = true) }
            else -> item.genres.any { it.contains(genreFilter, ignoreCase = true) }
        }
        val yearNum = item.releaseYear.take(4).toIntOrNull() ?: 0
        val matchesYear = when (yearFilter) {
            "2025+" -> yearNum >= 2025
            "2024" -> yearNum == 2024
            "2020-2023" -> yearNum in 2020..2023
            "Classic" -> yearNum in 1900..2019
            else -> true
        }
        matchesType && matchesLang && matchesGenre && matchesYear
    }
    return when (sortBy) {
        "Rating" -> filtered.sortedWith(
            compareByDescending<MediaItem> { it.rating }
                .thenByDescending { it.releaseYear.take(4).toIntOrNull() ?: 0 }
        )
        "Newest" -> filtered.sortedWith(
            compareByDescending<MediaItem> { it.releaseYear.take(4).toIntOrNull() ?: 0 }
                .thenByDescending { it.rating }
        )
        "Title A-Z" -> filtered.sortedBy { it.title.lowercase() }
        else -> {
            if (query.isBlank()) {
                filtered
            } else {
                filtered.sortedWith(
                    compareByDescending<MediaItem> {
                        com.example.core.ContentIdentityMatcher.scoreFuzzySearchMatch(it, query)
                    }.thenByDescending { it.rating }
                )
            }
        }
    }
}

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
    catalogPool: List<MediaItem> = emptyList(),
    onQueryChange: (String) -> Unit,
    onSubmitQuery: (String) -> Unit,
    onRemoveRecentSearch: (String) -> Unit,
    onRemoveRecentItem: (String) -> Unit,
    onClearRecentSearches: () -> Unit,
    onSelectCategory: (MediaCategory) -> Unit,
    onItemClick: (MediaItem, String) -> Unit,
    onRecentItemClick: (MediaItem, String) -> Unit,
    vegaActive: Boolean = false,
    activeVegaCount: Int = 0,
    enabledVegaProviders: List<Pair<String, String>> = emptyList(),
    vegaExpandEnabled: Boolean = false,
    vegaExpandSections: List<VegaExpandedProviderSection> = emptyList(),
    isVegaExpandSearching: Boolean = false,
    onToggleVegaExpand: (Boolean) -> Unit = {},
    onRetryVegaExpandProvider: (String) -> Unit = {},
    smartFilter: SmartContentFilterState = SmartContentFilterState(),
    onUpdateSmartFilter: ((SmartContentFilterState) -> SmartContentFilterState) -> Unit = {},
    onResetSmartFilter: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val focusManager = LocalFocusManager.current
    var showHints by remember { mutableStateOf(true) }
    var typeFilter by remember { mutableStateOf("All") }
    var languageFilter by remember { mutableStateOf("All") }
    var genreFilter by remember { mutableStateOf("All") }
    var yearFilter by remember { mutableStateOf("All") }
    var sortOption by remember { mutableStateOf("Relevance") }
    var filtersExpanded by remember { mutableStateOf(false) }

    val activeFilterCount = remember(typeFilter, languageFilter, genreFilter, yearFilter, sortOption, smartFilter) {
        listOf(typeFilter, languageFilter, genreFilter, yearFilter).count { it != "All" } +
            (if (sortOption != "Relevance") 1 else 0) +
            smartFilter.activeFilterCount
    }
    val resetAllFilters = {
        typeFilter = "All"
        languageFilter = "All"
        genreFilter = "All"
        yearFilter = "All"
        sortOption = "Relevance"
        onResetSmartFilter()
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(ObsidianBlack)
            .statusBarsPadding()
    ) {
        // Clean Minimal Search Header
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = stringResource(R.string.nav_search),
                    style = MaterialTheme.typography.headlineLarge.copy(
                        fontWeight = FontWeight.Bold
                    ),
                    color = TextPrimary
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (activeFilterCount > 0) {
                        TextButton(
                            onClick = resetAllFilters,
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("search_clear_filters_button")
                        ) {
                            Text("Reset ($activeFilterCount)", color = LumGold, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                    val expandActiveUi = vegaExpandEnabled && vegaActive
                    Surface(
                        onClick = { onToggleVegaExpand(!vegaExpandEnabled) },
                        shape = CircleShape,
                        color = if (expandActiveUi) {
                            LumGold.copy(alpha = 0.18f)
                        } else if (vegaExpandEnabled) {
                            LumGold.copy(alpha = 0.12f)
                        } else {
                            DeepSurface
                        },
                        border = BorderStroke(
                            width = 1.dp,
                            color = if (expandActiveUi || vegaExpandEnabled) {
                                LumGold.copy(alpha = 0.7f)
                            } else {
                                Color.White.copy(alpha = 0.08f)
                            }
                        ),
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("search_vega_expand_toggle")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 13.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AutoAwesome,
                                contentDescription = "Toggle Expand Provider Search",
                                tint = if (expandActiveUi || vegaExpandEnabled) LumGold else TextSecondary,
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = if (expandActiveUi && activeVegaCount > 0) {
                                    "Expand · $activeVegaCount"
                                } else {
                                    "Expand"
                                },
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontWeight = if (expandActiveUi || vegaExpandEnabled) FontWeight.Bold else FontWeight.Medium
                                ),
                                color = if (expandActiveUi || vegaExpandEnabled) Color.White else TextPrimary
                            )
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(
                                        when {
                                            expandActiveUi -> SuccessGreen
                                            vegaExpandEnabled -> LumGold
                                            else -> TextSecondary.copy(alpha = 0.45f)
                                        }
                                    )
                            )
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
            OutlinedTextField(
                value = query,
                onValueChange = { next ->
                    showHints = true
                    onQueryChange(next)
                },
                placeholder = {
                    Text(
                        text = stringResource(R.string.search_placeholder),
                        color = TextSecondary.copy(alpha = 0.75f)
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        tint = TextSecondary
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
                shape = RoundedCornerShape(16.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = CardSurface,
                    unfocusedContainerColor = DeepSurface,
                    focusedBorderColor = LumGold.copy(alpha = 0.7f),
                    unfocusedBorderColor = Color.White.copy(alpha = 0.08f),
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

            Spacer(modifier = Modifier.height(10.dp))

            // Unified Segmented Type Bar + Filters Toggle
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Surface(
                    shape = CircleShape,
                    color = Color(0xFF12141C),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f))
                ) {
                    Row(
                        modifier = Modifier.padding(3.5.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        SearchFilterOptions.types.forEach { option ->
                            val active = typeFilter == option
                            Surface(
                                onClick = { typeFilter = option },
                                shape = CircleShape,
                                color = if (active) LumGold else Color.Transparent,
                                modifier = Modifier.testTag("search_type_${option.lowercase().replace(" ", "_")}")
                            ) {
                                Text(
                                    text = option,
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontWeight = if (active) FontWeight.ExtraBold else FontWeight.SemiBold
                                    ),
                                    color = if (active) Color.White else TextSecondary,
                                    modifier = Modifier.padding(horizontal = 13.dp, vertical = 7.dp)
                                )
                            }
                        }
                    }
                }

                val moreCount = listOf(languageFilter, genreFilter, yearFilter).count { it != "All" } +
                    (if (sortOption != "Relevance") 1 else 0) +
                    smartFilter.activeFilterCount
                Surface(
                    onClick = { filtersExpanded = !filtersExpanded },
                    shape = CircleShape,
                    color = if (filtersExpanded || moreCount > 0) LumGold.copy(alpha = 0.18f) else Color(0xFF12141C),
                    border = BorderStroke(
                        1.dp,
                        if (filtersExpanded || moreCount > 0) LumGold else Color.White.copy(alpha = 0.10f)
                    ),
                    modifier = Modifier.testTag("search_filters_toggle")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 13.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Tune,
                            contentDescription = "Toggle filters",
                            tint = if (filtersExpanded || moreCount > 0) LumGold else TextSecondary,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = if (moreCount > 0) "Filters ($moreCount)" else "Filters",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            color = if (filtersExpanded || moreCount > 0) LumGold else TextPrimary
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Sleek Search-Bar Quick Genre Strip (no duplicate "All" chip clutter when All is already default)
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.testTag("search_quick_genre_strip")
            ) {
                items(SearchFilterOptions.genres) { genre ->
                    val active = genreFilter == genre
                    val gAccent = when (genre.lowercase()) {
                        "action" -> Color(0xFFFF8C24)
                        "horror" -> Color(0xFFE53955)
                        "thriller" -> LumGold
                        "sci-fi" -> Color(0xFF2CC5A8)
                        "comedy" -> Color(0xFFF5B841)
                        "drama" -> LumCopper
                        "mystery" -> Color(0xFF7FD16C)
                        "anime" -> Color(0xFFA77BFF)
                        else -> LumGold
                    }
                    Surface(
                        onClick = { genreFilter = if (active && genre != "All") "All" else genre },
                        shape = CircleShape,
                        color = if (active) gAccent.copy(alpha = 0.22f) else Color(0xFF11131A),
                        border = BorderStroke(
                            1.dp,
                            if (active) gAccent else Color.White.copy(alpha = 0.08f)
                        ),
                        modifier = Modifier.testTag("search_bar_genre_${genre.lowercase().replace(" ", "_")}")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            if (genre != "All") {
                                Icon(
                                    imageVector = categoryIconFor(genre.lowercase()),
                                    contentDescription = null,
                                    tint = if (active) gAccent else gAccent.copy(alpha = 0.78f),
                                    modifier = Modifier.size(13.dp)
                                )
                            }
                            Text(
                                text = genre,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = if (active) FontWeight.ExtraBold else FontWeight.Medium
                                ),
                                color = if (active) Color.White else TextSecondary
                            )
                        }
                    }
                }
            }

            if (vegaActive && enabledVegaProviders.isNotEmpty()) {
                Spacer(modifier = Modifier.height(8.dp))
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.testTag("search_provider_scope_strip")
                ) {
                    val allActiveSelected = smartFilter.specificProviderId.isBlank()
                    item(key = "provider_scope_all") {
                        Surface(
                            onClick = { onUpdateSmartFilter { it.copy(specificProviderId = "") } },
                            shape = CircleShape,
                            color = if (allActiveSelected) SuccessGreen.copy(alpha = 0.22f) else Color(0xFF11131A),
                            border = BorderStroke(
                                1.dp,
                                if (allActiveSelected) SuccessGreen else Color.White.copy(alpha = 0.08f)
                            ),
                            modifier = Modifier.testTag("search_provider_scope_all")
                        ) {
                            Text(
                                text = "All Active (${enabledVegaProviders.size})",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = if (allActiveSelected) FontWeight.ExtraBold else FontWeight.Medium
                                ),
                                color = if (allActiveSelected) SuccessGreen else TextSecondary,
                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp)
                            )
                        }
                    }
                    items(enabledVegaProviders, key = { "scope_${it.first}" }) { (provId, provName) ->
                        val selected = smartFilter.specificProviderId.equals(provId, ignoreCase = true)
                        Surface(
                            onClick = {
                                onUpdateSmartFilter {
                                    it.copy(specificProviderId = if (selected) "" else provId)
                                }
                            },
                            shape = CircleShape,
                            color = if (selected) LumGold else Color(0xFF11131A),
                            border = BorderStroke(
                                1.dp,
                                if (selected) LumGold else Color.White.copy(alpha = 0.08f)
                            ),
                            modifier = Modifier.testTag("search_provider_scope_$provId")
                        ) {
                            Text(
                                text = provName,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.Medium
                                ),
                                color = if (selected) Color.White else TextPrimary,
                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
            }

            AnimatedVisibility(visible = filtersExpanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // 1-Tap Smart Quality, Audio & Capability Presets
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.testTag("search_smart_quick_pills")
                    ) {
                        item(key = "quick_hindi") {
                            val active = smartFilter.audio == SmartAudioFilter.HINDI
                            Surface(
                                onClick = {
                                    onUpdateSmartFilter {
                                        it.copy(audio = if (active) SmartAudioFilter.PREFERRED else SmartAudioFilter.HINDI)
                                    }
                                },
                                shape = CircleShape,
                                color = if (active) LumGold else Color(0xFF11131A),
                                border = BorderStroke(1.dp, if (active) LumGold else Color.White.copy(alpha = 0.08f)),
                                modifier = Modifier.testTag("search_quick_hindi")
                            ) {
                                Text(
                                    text = "Hindi / Dual",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = if (active) FontWeight.Bold else FontWeight.Medium),
                                    color = if (active) Color.White else TextPrimary,
                                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp)
                                )
                            }
                        }
                        item(key = "quick_1080p") {
                            val active = smartFilter.quality == SmartQualityFilter.FHD_1080
                            Surface(
                                onClick = {
                                    onUpdateSmartFilter {
                                        it.copy(quality = if (active) SmartQualityFilter.PREFERRED else SmartQualityFilter.FHD_1080)
                                    }
                                },
                                shape = CircleShape,
                                color = if (active) LumGold else Color(0xFF11131A),
                                border = BorderStroke(1.dp, if (active) LumGold else Color.White.copy(alpha = 0.08f)),
                                modifier = Modifier.testTag("search_quick_1080p")
                            ) {
                                Text(
                                    text = "1080p+",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = if (active) FontWeight.Bold else FontWeight.Medium),
                                    color = if (active) Color.White else TextPrimary,
                                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp)
                                )
                            }
                        }
                        item(key = "quick_4k") {
                            val active = smartFilter.quality == SmartQualityFilter.UHD_4K
                            Surface(
                                onClick = {
                                    onUpdateSmartFilter {
                                        it.copy(quality = if (active) SmartQualityFilter.PREFERRED else SmartQualityFilter.UHD_4K)
                                    }
                                },
                                shape = CircleShape,
                                color = if (active) LumGold else Color(0xFF11131A),
                                border = BorderStroke(1.dp, if (active) LumGold else Color.White.copy(alpha = 0.08f)),
                                modifier = Modifier.testTag("search_quick_4k")
                            ) {
                                Text(
                                    text = "4K UHD",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = if (active) FontWeight.Bold else FontWeight.Medium),
                                    color = if (active) Color.White else TextPrimary,
                                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp)
                                )
                            }
                        }
                        item(key = "quick_stream") {
                            val active = smartFilter.mode == SmartModeFilter.STREAM_READY
                            Surface(
                                onClick = {
                                    onUpdateSmartFilter {
                                        it.copy(mode = if (active) SmartModeFilter.ALL else SmartModeFilter.STREAM_READY)
                                    }
                                },
                                shape = CircleShape,
                                color = if (active) SuccessGreen.copy(alpha = 0.2f) else Color(0xFF11131A),
                                border = BorderStroke(1.dp, if (active) SuccessGreen else Color.White.copy(alpha = 0.08f)),
                                modifier = Modifier.testTag("search_quick_stream")
                            ) {
                                Text(
                                    text = "Stream Ready",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = if (active) FontWeight.Bold else FontWeight.Medium),
                                    color = if (active) SuccessGreen else TextPrimary,
                                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp)
                                )
                            }
                        }
                        item(key = "quick_download") {
                            val active = smartFilter.mode == SmartModeFilter.DOWNLOAD_READY
                            Surface(
                                onClick = {
                                    onUpdateSmartFilter {
                                        it.copy(mode = if (active) SmartModeFilter.ALL else SmartModeFilter.DOWNLOAD_READY)
                                    }
                                },
                                shape = CircleShape,
                                color = if (active) LumGold else Color(0xFF11131A),
                                border = BorderStroke(1.dp, if (active) LumGold else Color.White.copy(alpha = 0.08f)),
                                modifier = Modifier.testTag("search_quick_download")
                            ) {
                                Text(
                                    text = "Download Ready",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = if (active) FontWeight.Bold else FontWeight.Medium),
                                    color = if (active) Color.White else TextPrimary,
                                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                    SearchFilterChipStrip(
                        label = stringResource(R.string.player_audio),
                        options = SmartAudioFilter.entries.map { it.label },
                        selected = smartFilter.audio.label,
                        testTagPrefix = "search_audio",
                        onSelect = { chosen ->
                            val target = SmartAudioFilter.entries.firstOrNull { it.label == chosen } ?: SmartAudioFilter.PREFERRED
                            onUpdateSmartFilter { it.copy(audio = target) }
                        }
                    )
                    SearchFilterChipStrip(
                        label = stringResource(R.string.player_quality),
                        options = SmartQualityFilter.entries.map { it.label },
                        selected = smartFilter.quality.label,
                        testTagPrefix = "search_quality",
                        onSelect = { chosen ->
                            val target = SmartQualityFilter.entries.firstOrNull { it.label == chosen } ?: SmartQualityFilter.PREFERRED
                            onUpdateSmartFilter { it.copy(quality = target) }
                        }
                    )
                    SearchFilterChipStrip(
                        label = stringResource(R.string.player_source),
                        options = SmartSourceFilter.entries.map { it.label },
                        selected = smartFilter.source.label,
                        testTagPrefix = "search_source",
                        onSelect = { chosen ->
                            val target = SmartSourceFilter.entries.firstOrNull { it.label == chosen } ?: SmartSourceFilter.ALL
                            onUpdateSmartFilter { it.copy(source = target) }
                        }
                    )
                    SearchFilterChipStrip(
                        label = "Mode",
                        options = SmartModeFilter.entries.map { it.label },
                        selected = smartFilter.mode.label,
                        testTagPrefix = "search_mode",
                        onSelect = { chosen ->
                            val target = SmartModeFilter.entries.firstOrNull { it.label == chosen } ?: SmartModeFilter.ALL
                            onUpdateSmartFilter { it.copy(mode = target) }
                        }
                    )
                    SearchFilterChipStrip(
                        label = "Language",
                        options = SearchFilterOptions.languages,
                        selected = languageFilter,
                        testTagPrefix = "search_lang",
                        onSelect = { languageFilter = it }
                    )
                    SearchFilterChipStrip(
                        label = "Genre",
                        options = SearchFilterOptions.genres,
                        selected = genreFilter,
                        testTagPrefix = "search_genre",
                        onSelect = { genreFilter = it }
                    )
                    SearchFilterChipStrip(
                        label = "Year",
                        options = SearchFilterOptions.years,
                        selected = yearFilter,
                        testTagPrefix = "search_year",
                        onSelect = { yearFilter = it }
                    )
                    SearchFilterChipStrip(
                        label = "Priority",
                        options = SmartSortOrder.entries.map { it.label },
                        selected = smartFilter.sortOrder.label,
                        testTagPrefix = "search_smart_sort",
                        onSelect = { chosen ->
                            val target = SmartSortOrder.entries.firstOrNull { it.label == chosen } ?: SmartSortOrder.SMART_BEST
                            onUpdateSmartFilter { it.copy(sortOrder = target) }
                        }
                    )
                    val sortRelLabel = stringResource(R.string.search_sort_relevance)
                    val sortRatLabel = stringResource(R.string.search_sort_rating)
                    val sortNewLabel = stringResource(R.string.search_sort_newest)
                    val sortAzLabel = stringResource(R.string.search_sort_title_az)
                    SearchFilterChipStrip(
                        label = stringResource(R.string.search_sort_by),
                        options = SearchFilterOptions.sortOptions,
                        selected = sortOption,
                        testTagPrefix = "search_sort",
                        displayLabel = { opt ->
                            when (opt) {
                                "Relevance" -> sortRelLabel
                                "Rating" -> sortRatLabel
                                "Newest" -> sortNewLabel
                                "Title A-Z" -> sortAzLabel
                                else -> opt
                            }
                        },
                        onSelect = { sortOption = it }
                    )
                }
            }
        }

        if (query.isBlank() && activeFilterCount > 0) {
            val filteredCatalog = remember(
                catalogPool,
                typeFilter,
                languageFilter,
                genreFilter,
                yearFilter,
                sortOption,
                smartFilter
            ) {
                val baseFiltered = filterSearchCatalog(
                    items = catalogPool,
                    typeFilter = typeFilter,
                    languageFilter = languageFilter,
                    genreFilter = genreFilter,
                    yearFilter = yearFilter,
                    sortBy = sortOption
                ).distinctBy { it.mediaKey }
                if (smartFilter.isDefault) baseFiltered
                else SmartContentFilterEngine.filterAndSortMediaItems(baseFiltered, smartFilter)
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "${filteredCatalog.size} matching title${if (filteredCatalog.size == 1) "" else "s"}",
                    style = MaterialTheme.typography.labelMedium,
                    color = TextSecondary
                )
                TextButton(onClick = resetAllFilters) {
                    Text("Clear Filters", color = LumGold)
                }
            }
            if (filteredCatalog.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(24.dp)
                    ) {
                        Text(
                            text = "No matching titles",
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Try adjusting language, genre, or year filters.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                        Spacer(modifier = Modifier.height(14.dp))
                        Button(
                            onClick = resetAllFilters,
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(containerColor = LumGold, contentColor = Color.White)
                        ) {
                            Text("Reset Filters", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 114.dp),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 28.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("search_filtered_catalog_grid")
                ) {
                    items(filteredCatalog, key = { it.mediaKey }) { item ->
                        val transitionKey = "poster_search_filter_${item.mediaKey}"
                        PosterCard(
                            media = item,
                            transitionKey = transitionKey,
                            onClick = { onItemClick(item, transitionKey) }
                        )
                    }
                }
            }
        } else if (query.isBlank()) {
            val hasRecentHistory = recentSearchedItems.isNotEmpty() || recentSearches.isNotEmpty()

            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 152.dp),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 28.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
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
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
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
                            .padding(bottom = 4.dp)
                    ) {
                        Text(
                            text = "Trending Searches",
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontWeight = FontWeight.Bold
                            ),
                            color = TextSecondary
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
                                    color = Color(0xFF131620),
                                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f))
                                ) {
                                    Text(
                                        text = hint,
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                        color = TextPrimary,
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                item(span = { GridItemSpan(maxLineSpan) }, key = "genres_header") {
                    Row(
                        modifier = Modifier.padding(top = 6.dp, bottom = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .width(3.dp)
                                .height(16.dp)
                                .clip(CircleShape)
                                .background(
                                    Brush.verticalGradient(
                                        colors = listOf(Color(0xFFFFD166), LumGold)
                                    )
                                )
                        )
                        Text(
                            text = "Browse Genres",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold),
                            color = TextPrimary
                        )
                    }
                }

                items(categories, key = { it.id }) { cat ->
                    val accentColor = when (cat.id) {
                        "hindi" -> Color(0xFFF59E0B)
                        "anime" -> Color(0xFFA77BFF)
                        "classics" -> Color(0xFFF5B841)
                        "action" -> Color(0xFFFF8C24)
                        "horror" -> Color(0xFFE53955)
                        "thriller" -> LumGold
                        "scifi" -> Color(0xFF2CC5A8)
                        "comedy" -> Color(0xFFFFC145)
                        "drama" -> LumCopper
                        "mystery" -> Color(0xFF7FD16C)
                        else -> Color(0xFFA77BFF)
                    }
                    Surface(
                        onClick = {
                            showHints = false
                            onSelectCategory(cat)
                        },
                        shape = RoundedCornerShape(16.dp),
                        color = Color(0xFF11131B),
                        border = BorderStroke(
                            1.dp,
                            Brush.horizontalGradient(
                                listOf(
                                    accentColor.copy(alpha = 0.42f),
                                    Color.White.copy(alpha = 0.06f)
                                )
                            )
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 64.dp)
                            .testTag("search_category_${cat.id}")
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.horizontalGradient(
                                        listOf(
                                            accentColor.copy(alpha = 0.20f),
                                            Color(0xFF12151E).copy(alpha = 0.96f)
                                        )
                                    )
                                )
                                .padding(horizontal = 13.dp, vertical = 11.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(11.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(36.dp)
                                        .clip(RoundedCornerShape(11.dp))
                                        .background(accentColor.copy(alpha = 0.18f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = categoryIconFor(cat.id),
                                        contentDescription = null,
                                        tint = accentColor,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(
                                        text = cat.title,
                                        style = MaterialTheme.typography.titleSmall.copy(
                                            fontWeight = FontWeight.ExtraBold
                                        ),
                                        color = TextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = cat.subtitle,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TextSecondary.copy(alpha = 0.82f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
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
            } else if (vegaExpandEnabled && vegaActive) {
                VegaExpandedSearchResultsView(
                    query = query,
                    sections = vegaExpandSections,
                    isSearching = isVegaExpandSearching,
                    typeFilter = typeFilter,
                    languageFilter = languageFilter,
                    genreFilter = genreFilter,
                    yearFilter = yearFilter,
                    smartFilter = smartFilter,
                    fallbackState = searchState,
                    activeFilterCount = activeFilterCount,
                    onResetFilters = resetAllFilters,
                    onRetryAll = { onSubmitQuery(query) },
                    onRetryProvider = onRetryVegaExpandProvider,
                    onItemClick = onItemClick
                )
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
                        val filteredResults = remember(
                            searchState.data,
                            typeFilter,
                            languageFilter,
                            genreFilter,
                            yearFilter,
                            sortOption,
                            query,
                            smartFilter
                        ) {
                            val baseFiltered = filterSearchCatalog(
                                items = searchState.data,
                                typeFilter = typeFilter,
                                languageFilter = languageFilter,
                                genreFilter = genreFilter,
                                yearFilter = yearFilter,
                                sortBy = sortOption,
                                query = query
                            ).distinctBy { it.mediaKey }
                            if (smartFilter.isDefault) baseFiltered
                            else SmartContentFilterEngine.filterAndSortMediaItems(baseFiltered, smartFilter)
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
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "${filteredResults.size} found",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextSecondary
                                )
                                if (activeFilterCount > 0) {
                                    TextButton(onClick = resetAllFilters) {
                                        Text("Clear Filters", color = LumGold)
                                    }
                                }
                            }

                            if (filteredResults.isEmpty()) {
                                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Text(
                                            text = "No results matching selected filters",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = TextSecondary
                                        )
                                        if (activeFilterCount > 0) {
                                            Spacer(modifier = Modifier.height(10.dp))
                                            TextButton(onClick = resetAllFilters) {
                                                Text("Reset Filters", color = LumGold)
                                            }
                                        }
                                    }
                                }
                            } else {
                                LazyVerticalGrid(
                                    columns = GridCells.Adaptive(minSize = 114.dp),
                                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 28.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(18.dp),
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .testTag("search_results_grid")
                                ) {
                                    items(filteredResults, key = { it.mediaKey }) { item ->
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
            if (hint.sourceProviderName.isNotBlank()) add(hint.sourceProviderName)
            if (hint.isHindiDubbed) add("Hindi")
            if (hint.rating > 0.0) add("★ ${hint.formattedRating}")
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

@Composable
private fun SearchFilterChipStrip(
    label: String,
    options: List<String>,
    selected: String,
    testTagPrefix: String,
    displayLabel: (String) -> String = { it },
    onSelect: (String) -> Unit
) {
    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        item {
            Text(
                text = "$label:",
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                color = TextSecondary,
                modifier = Modifier.padding(end = 4.dp)
            )
        }
        items(options) { option ->
            val active = option == selected
            Surface(
                onClick = { onSelect(option) },
                shape = CircleShape,
                color = if (active) LumGold else CardSurface,
                border = if (active) null else BorderStroke(1.dp, SubtleBorder),
                modifier = Modifier.testTag("${testTagPrefix}_${option.lowercase().replace(" ", "_")}")
            ) {
                Text(
                    text = displayLabel(option),
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium
                    ),
                    color = if (active) Color.White else TextPrimary,
                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp)
                )
            }
        }
    }
}

@Composable
private fun VegaExpandedSearchResultsView(
    query: String,
    sections: List<VegaExpandedProviderSection>,
    isSearching: Boolean,
    typeFilter: String,
    languageFilter: String,
    genreFilter: String,
    yearFilter: String,
    smartFilter: SmartContentFilterState,
    fallbackState: UiState<List<MediaItem>>,
    activeFilterCount: Int,
    onResetFilters: () -> Unit,
    onRetryAll: () -> Unit,
    onRetryProvider: (String) -> Unit,
    onItemClick: (MediaItem, String) -> Unit
) {
    val scopedSections = remember(sections, smartFilter.specificProviderId) {
        val cleanSpec = VegaProviderIds.extractVegaValue(smartFilter.specificProviderId)
        if (cleanSpec.isBlank()) {
            sections
        } else {
            sections.filter { sec ->
                sec.providerId.equals(cleanSpec, ignoreCase = true) ||
                    sec.providerId.removePrefix("cs_").equals(cleanSpec.removePrefix("cs_"), ignoreCase = true)
            }
        }
    }

    if (scopedSections.isEmpty()) {
        if (isSearching || fallbackState is UiState.Loading) {
            ShimmerCatalogGridSkeleton()
            return
        }
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.padding(horizontal = 24.dp)
            ) {
                Text(
                    text = "No results for \"${query.trim()}\"",
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Check enabled providers in Manage Providers or try another title",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedButton(
                    onClick = onRetryAll,
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                ) {
                    Text("Retry Search", color = LumGold)
                }
            }
        }
        return
    }

    fun applyExpandedFilters(items: List<MediaItem>): List<MediaItem> {
        val base = filterSearchCatalog(
            items = items,
            typeFilter = typeFilter,
            languageFilter = languageFilter,
            genreFilter = genreFilter,
            yearFilter = yearFilter,
            query = query
        ).distinctBy { it.mediaKey }
        return if (smartFilter.isDefault) {
            base
        } else {
            SmartContentFilterEngine.filterAndSortMediaItems(base, smartFilter)
        }
    }

    val totalMatches = remember(scopedSections, typeFilter, languageFilter, genreFilter, yearFilter, smartFilter) {
        scopedSections.sumOf { section -> applyExpandedFilters(section.items).size }
    }

    val visibleSections = remember(scopedSections, typeFilter, languageFilter, genreFilter, yearFilter, smartFilter) {
        scopedSections.filter { section ->
            val filtered = applyExpandedFilters(section.items)
            when (section.status) {
                VegaExpandProviderStatus.LOADING -> true
                VegaExpandProviderStatus.READY -> filtered.isNotEmpty()
                VegaExpandProviderStatus.ERROR -> true
                VegaExpandProviderStatus.EMPTY -> true
            }
        }
    }

    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier
            .fillMaxSize()
            .testTag("search_expanded_provider_list")
    ) {
        item(key = "expand_summary_header") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (isSearching) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            strokeWidth = 2.dp,
                            color = LumGold
                        )
                    }
                    Text(
                        text = "${visibleSections.size} providers · $totalMatches results",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = TextSecondary
                    )
                }
                if (activeFilterCount > 0) {
                    TextButton(
                        onClick = onResetFilters,
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                    ) {
                        Text("Clear Filters", color = LumGold)
                    }
                }
            }
        }

        items(
            items = visibleSections,
            key = { "expand_section_${it.providerId}" }
        ) { section ->
            val filteredItems = remember(
                section.items,
                typeFilter,
                languageFilter,
                genreFilter,
                yearFilter,
                smartFilter
            ) {
                applyExpandedFilters(section.items)
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(DeepSurface.copy(alpha = 0.72f))
                    .padding(vertical = 12.dp)
                    .testTag("expand_provider_section_${section.providerId}")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(LumGold.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = section.providerName.take(1).uppercase(),
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.ExtraBold),
                                color = LumGold
                            )
                        }
                        Column {
                            Text(
                                text = section.providerName,
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val capSummary = buildList {
                                if (section.supportsStreaming) add("Stream")
                                if (section.supportsDownloading) add("Download")
                            }.joinToString(" · ")
                            if (capSummary.isNotBlank()) {
                                Text(
                                    text = capSummary,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextSecondary
                                )
                            }
                        }
                    }

                    when (section.status) {
                        VegaExpandProviderStatus.LOADING -> {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(14.dp),
                                    strokeWidth = 2.dp,
                                    color = LumGold
                                )
                                Text(
                                    text = "Searching",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = LumGold
                                )
                            }
                        }

                        VegaExpandProviderStatus.READY -> {
                            Surface(
                                shape = CircleShape,
                                color = SuccessGreen.copy(alpha = 0.16f),
                                border = BorderStroke(1.dp, SuccessGreen.copy(alpha = 0.45f))
                            ) {
                                Text(
                                    text = "${filteredItems.size} found",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = SuccessGreen,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        }

                        VegaExpandProviderStatus.EMPTY -> {
                            Text(
                                text = "0 results",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary
                            )
                        }

                        VegaExpandProviderStatus.ERROR -> {
                            Surface(
                                shape = CircleShape,
                                color = ErrorCrimson.copy(alpha = 0.16f),
                                border = BorderStroke(1.dp, ErrorCrimson.copy(alpha = 0.45f))
                            ) {
                                Text(
                                    text = "Offline",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = ErrorCrimson,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                when (section.status) {
                    VegaExpandProviderStatus.LOADING -> {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = LumGold
                            )
                            Text(
                                text = "Fetching real-time matches from ${section.providerName}...",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                        }
                    }

                    VegaExpandProviderStatus.ERROR -> {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = section.errorMessage?.ifBlank { "Unable to reach ${section.providerName}" }
                                    ?: "Unable to reach ${section.providerName}",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary,
                                modifier = Modifier.weight(1f),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            OutlinedButton(
                                onClick = { onRetryProvider(section.providerId) },
                                border = BorderStroke(1.dp, LumGold),
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("retry_expand_provider_${section.providerId}")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Refresh,
                                    contentDescription = "Retry ${section.providerName}",
                                    tint = LumGold,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Retry", color = LumGold, style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }

                    VegaExpandProviderStatus.EMPTY -> {
                        Text(
                            text = "No matching titles on ${section.providerName}",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                        )
                    }

                    VegaExpandProviderStatus.READY -> {
                        if (filteredItems.isEmpty()) {
                            Text(
                                text = "Matches hidden by active filters",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                            )
                        } else {
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 14.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("expand_provider_row_${section.providerId}")
                            ) {
                                items(
                                    items = filteredItems,
                                    key = { item -> "expand_${section.providerId}_${item.mediaKey}" }
                                ) { item ->
                                    val transitionKey = "poster_expand_${section.providerId}_${item.mediaKey}"
                                    PosterCard(
                                        media = item,
                                        transitionKey = transitionKey,
                                        showProviderBadge = false,
                                        modifier = Modifier.width(116.dp),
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

