package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.NewReleases
import androidx.compose.material.icons.rounded.NightsStay
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Recommend
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.Whatshot
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.catalog.DynamicSuggestionRows
import com.example.data.catalog.HomeFeedData
import com.example.model.AuthSession
import com.example.model.MediaCategory
import com.example.model.MediaItem
import com.example.model.MediaType
import com.example.model.UiState
import com.example.model.WatchHistoryItem
import com.example.ui.components.ContinueWatchingCard
import com.example.ui.components.HeroFeaturedCarousel
import com.example.ui.components.LumTvErrorCard
import com.example.ui.components.LumTvPullRefresh
import com.example.ui.components.LumTvTopBar
import com.example.ui.components.MediaSectionRow
import com.example.ui.components.PosterCard
import com.example.ui.components.ShimmerHomeSkeleton
import com.example.ui.components.categoryIconFor
import com.example.ui.theme.CardSurface
import com.example.ui.theme.LumGold
import com.example.ui.theme.LumYellow
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.SubtleBorder
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

enum class HomeFeedFilter(val label: String) {
    ALL("All"),
    FILMS("Films"),
    SERIES("Web Series")
}

@Composable
fun HomeScreen(
    homeState: UiState<HomeFeedData>,
    dynamicSuggestions: DynamicSuggestionRows,
    filmsState: UiState<List<MediaItem>>,
    filmsGenre: String,
    seriesState: UiState<List<MediaItem>>,
    seriesGenre: String,
    authSession: AuthSession,
    guestAvatarId: String,
    categories: List<MediaCategory>,
    continueWatching: List<WatchHistoryItem>,
    isSaved: (String) -> Boolean,
    onRetry: () -> Unit,
    onRetryFilms: () -> Unit,
    onRetrySeries: () -> Unit,
    onSelectFilmsGenre: (String) -> Unit,
    onSelectSeriesGenre: (String) -> Unit,
    onWatchNow: (MediaItem) -> Unit,
    onResumeHistory: (WatchHistoryItem) -> Unit,
    onRemoveContinueWatching: (String) -> Unit,
    onOpenDetails: (MediaItem, String) -> Unit,
    onToggleWatchlist: (MediaItem) -> Unit,
    onNavigateSearch: () -> Unit,
    onOpenSettings: () -> Unit,
    listState: LazyListState = rememberLazyListState(),
    modifier: Modifier = Modifier
) {
    var isRefreshing by remember { mutableStateOf(false) }
    var activeFilter by remember { mutableStateOf(HomeFeedFilter.ALL) }
    var seeAllSection by remember { mutableStateOf<Pair<String, List<MediaItem>>?>(null) }
    val genreList = remember(categories) { listOf("All") + categories.map { it.title } }

    BackHandler(enabled = seeAllSection != null) {
        seeAllSection = null
    }

    LaunchedEffect(homeState) {
        if (homeState is UiState.Success || homeState is UiState.Error) {
            isRefreshing = false
        }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(ObsidianBlack)
    ) {
        val adaptiveHeroHeight = (maxHeight * 0.56f).coerceIn(420.dp, 530.dp)
        val gridColumns = if (maxWidth >= 600.dp) 4 else 3

        val activeSeeAll = seeAllSection
        if (activeSeeAll != null) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(ObsidianBlack)
                    .statusBarsPadding()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    IconButton(
                        onClick = { seeAllSection = null },
                        modifier = Modifier.testTag("see_all_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back to Home",
                            tint = TextPrimary
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = activeSeeAll.first,
                            style = MaterialTheme.typography.headlineMedium,
                            color = TextPrimary
                        )
                        Text(
                            text = "${activeSeeAll.second.distinctBy { it.mediaKey }.size} titles",
                            style = MaterialTheme.typography.labelMedium,
                            color = TextSecondary
                        )
                    }
                }

                val uniqueSeeAll = remember(activeSeeAll.second) {
                    activeSeeAll.second.distinctBy { it.mediaKey }
                }
                LazyVerticalGrid(
                    columns = GridCells.Fixed(gridColumns),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 28.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("home_see_all_grid")
                ) {
                    items(uniqueSeeAll, key = { it.mediaKey }) { item ->
                        val transitionKey = "poster_seeall_${item.mediaKey}"
                        PosterCard(
                            media = item,
                            transitionKey = transitionKey,
                            onClick = { onOpenDetails(item, transitionKey) }
                        )
                    }
                }
            }
            return@BoxWithConstraints
        }

        LumTvPullRefresh(
            isRefreshing = isRefreshing,
            onRefresh = {
                isRefreshing = true
                onRetry()
                if (activeFilter == HomeFeedFilter.FILMS) onRetryFilms()
                if (activeFilter == HomeFeedFilter.SERIES) onRetrySeries()
            },
            modifier = Modifier.fillMaxSize()
        ) {
            when (homeState) {
                UiState.Loading -> {
                    ShimmerHomeSkeleton()
                }

                is UiState.Error -> {
                    Column(modifier = Modifier.fillMaxSize()) {
                        LumTvTopBar(
                            authSession = authSession,
                            guestAvatarId = guestAvatarId,
                            onSearchClick = onNavigateSearch,
                            onProfileClick = onOpenSettings
                        )
                        Spacer(modifier = Modifier.height(48.dp))
                        LumTvErrorCard(
                            message = homeState.message,
                            onRetry = onRetry
                        )
                    }
                }

                is UiState.Success -> {
                    val feed = homeState.data
                    val filteredHeroItems = remember(feed, activeFilter) {
                        when (activeFilter) {
                            HomeFeedFilter.ALL -> feed.featured
                            HomeFeedFilter.FILMS -> {
                                (feed.newReleaseMovies + feed.featured.filter { it.mediaType == MediaType.MOVIE } + feed.popularMovies)
                                    .distinctBy { it.mediaKey }
                                    .take(7)
                            }
                            HomeFeedFilter.SERIES -> {
                                (feed.newReleaseSeries + feed.featured.filter { it.mediaType == MediaType.SERIES } + feed.seriesSpotlight)
                                    .distinctBy { it.mediaKey }
                                    .take(7)
                            }
                        }.ifEmpty { feed.featured }
                    }

                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("home_feed_list"),
                        contentPadding = PaddingValues(bottom = 32.dp)
                    ) {
                        // 1. Dynamic Hero Spotlight with animated genre mood glow & freshness badge
                        item(key = "hero_banner") {
                            Box(modifier = Modifier.fillMaxWidth()) {
                                AnimatedContent(
                                    targetState = filteredHeroItems,
                                    transitionSpec = { fadeIn(tween(320)) togetherWith fadeOut(tween(220)) },
                                    label = "dynamic_hero_filter_transition"
                                ) { heroList ->
                                    HeroFeaturedCarousel(
                                        items = heroList,
                                        isSaved = isSaved,
                                        onWatchNow = onWatchNow,
                                        onMoreDetails = onOpenDetails,
                                        onToggleWatchlist = onToggleWatchlist,
                                        heroHeight = adaptiveHeroHeight
                                    )
                                }
                                LumTvTopBar(
                                    authSession = authSession,
                                    guestAvatarId = guestAvatarId,
                                    onSearchClick = onNavigateSearch,
                                    onProfileClick = onOpenSettings
                                )
                            }
                        }

                        // 2. Dynamic Filter Bar: All | Films | Web Series + Live Freshness Indicator
                        item(key = "dynamic_filter_bar") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    HomeFeedFilter.entries.forEach { filter ->
                                        val selected = activeFilter == filter
                                        Surface(
                                            onClick = { activeFilter = filter },
                                            shape = CircleShape,
                                            color = if (selected) LumGold else CardSurface,
                                            border = if (selected) null else BorderStroke(1.dp, SubtleBorder),
                                            modifier = Modifier.testTag("home_filter_${filter.name.lowercase()}")
                                        ) {
                                            Text(
                                                text = filter.label,
                                                style = MaterialTheme.typography.labelLarge.copy(
                                                    fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.Medium
                                                ),
                                                color = if (selected) Color.White else TextPrimary,
                                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp)
                                            )
                                        }
                                    }
                                }

                                IconButton(
                                    onClick = {
                                        isRefreshing = true
                                        onRetry()
                                    },
                                    modifier = Modifier.testTag("home_refresh_releases_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Refresh,
                                        contentDescription = "Refresh new releases",
                                        tint = TextSecondary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }

                        // Mode-specific dynamic content
                        when (activeFilter) {
                            HomeFeedFilter.ALL -> {
                                // Continue Watching Rail placed right near the top under featured banner
                                if (continueWatching.isNotEmpty()) {
                                    item(key = "continue_watching") {
                                        Column(modifier = Modifier.fillMaxWidth()) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 16.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.PlayCircle,
                                                    contentDescription = null,
                                                    tint = LumGold,
                                                    modifier = Modifier.size(20.dp)
                                                )
                                                Text(
                                                    text = "Continue Watching",
                                                    style = MaterialTheme.typography.headlineMedium,
                                                    color = TextPrimary
                                                )
                                            }
                                            Spacer(modifier = Modifier.height(12.dp))
                                            LazyRow(
                                                contentPadding = PaddingValues(horizontal = 16.dp),
                                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                                            ) {
                                                items(continueWatching, key = { it.id }) { historyItem ->
                                                    ContinueWatchingCard(
                                                        item = historyItem,
                                                        onResumeClick = { onResumeHistory(historyItem) },
                                                        onRemoveClick = { onRemoveContinueWatching(historyItem.id) }
                                                    )
                                                }
                                            }
                                            Spacer(modifier = Modifier.height(20.dp))
                                        }
                                    }
                                }

                                // Quick Genre Discovery Pills
                                item(key = "category_pills") {
                                    LazyRow(
                                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        items(categories, key = { it.id }) { category ->
                                            Surface(
                                                onClick = {
                                                    if (category.id == "anime") {
                                                        onSelectSeriesGenre(category.title)
                                                        activeFilter = HomeFeedFilter.SERIES
                                                    } else {
                                                        onSelectFilmsGenre(category.title)
                                                        activeFilter = HomeFeedFilter.FILMS
                                                    }
                                                },
                                                shape = CircleShape,
                                                color = CardSurface,
                                                border = BorderStroke(1.dp, SubtleBorder),
                                                modifier = Modifier.testTag("category_chip_${category.id}")
                                            ) {
                                                Row(
                                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                                ) {
                                                    Icon(
                                                        imageVector = categoryIconFor(category.id),
                                                        contentDescription = null,
                                                        tint = LumGold,
                                                        modifier = Modifier.size(15.dp)
                                                    )
                                                    Text(
                                                        text = category.title,
                                                        style = MaterialTheme.typography.labelLarge,
                                                        color = TextPrimary
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    Spacer(modifier = Modifier.height(14.dp))
                                }

                                // 1. New Releases
                                val newReleasesList = dynamicSuggestions.freshNewReleases.ifEmpty { feed.recentlyReleased }
                                if (newReleasesList.isNotEmpty()) {
                                    item(key = "dynamic_new_releases") {
                                        MediaSectionRow(
                                            title = "New Releases",
                                            sectionKey = "new_releases_spotlight",
                                            icon = Icons.Rounded.NewReleases,
                                            items = newReleasesList,
                                            onItemClick = onOpenDetails,
                                            onSeeAllClick = { seeAllSection = "New Releases" to newReleasesList }
                                        )
                                        Spacer(modifier = Modifier.height(24.dp))
                                    }
                                }

                                // 2. Popular Movies
                                val popularMoviesList = feed.popularMovies.ifEmpty { dynamicSuggestions.suggestedMovies }
                                if (popularMoviesList.isNotEmpty()) {
                                    item(key = "popular_movies") {
                                        MediaSectionRow(
                                            title = "Popular Movies",
                                            sectionKey = "popular_movies",
                                            icon = Icons.Rounded.LocalFireDepartment,
                                            items = popularMoviesList,
                                            onItemClick = onOpenDetails,
                                            onSeeAllClick = { seeAllSection = "Popular Movies" to popularMoviesList }
                                        )
                                        Spacer(modifier = Modifier.height(24.dp))
                                    }
                                }

                                // 3. Web Series
                                val webSeriesList = feed.seriesSpotlight.ifEmpty { dynamicSuggestions.suggestedSeries }
                                if (webSeriesList.isNotEmpty()) {
                                    item(key = "web_series_spotlight") {
                                        MediaSectionRow(
                                            title = "Web Series",
                                            sectionKey = "web_series",
                                            icon = Icons.Rounded.Tv,
                                            items = webSeriesList,
                                            onItemClick = onOpenDetails,
                                            onSeeAllClick = { seeAllSection = "Web Series" to webSeriesList }
                                        )
                                        Spacer(modifier = Modifier.height(24.dp))
                                    }
                                }

                                // Dynamic "Because You Watched <Title>" Carousel
                                val anchorTitle = dynamicSuggestions.becauseYouWatchedTitle
                                if (!anchorTitle.isNullOrBlank() && dynamicSuggestions.becauseYouWatchedItems.isNotEmpty()) {
                                    item(key = "because_you_watched") {
                                        MediaSectionRow(
                                            title = "Because You Watched $anchorTitle",
                                            sectionKey = "because_you_watched",
                                            icon = Icons.Rounded.Recommend,
                                            items = dynamicSuggestions.becauseYouWatchedItems,
                                            onItemClick = onOpenDetails,
                                            onSeeAllClick = {
                                                seeAllSection = "Because You Watched $anchorTitle" to dynamicSuggestions.becauseYouWatchedItems
                                            }
                                        )
                                        Spacer(modifier = Modifier.height(24.dp))
                                    }
                                }

                                // Dynamic Movie Suggestions
                                if (dynamicSuggestions.suggestedMovies.isNotEmpty()) {
                                    item(key = "dynamic_suggested_movies") {
                                        MediaSectionRow(
                                            title = "Suggested Movies",
                                            sectionKey = "suggested_movies",
                                            icon = Icons.Rounded.Movie,
                                            items = dynamicSuggestions.suggestedMovies,
                                            onItemClick = onOpenDetails,
                                            onSeeAllClick = { seeAllSection = "Suggested Movies" to dynamicSuggestions.suggestedMovies }
                                        )
                                        Spacer(modifier = Modifier.height(24.dp))
                                    }
                                }

                                // Hindi & Indian Hits
                                if (feed.hindiIndianHits.isNotEmpty()) {
                                    item(key = "hindi_indian_hits") {
                                        MediaSectionRow(
                                            title = "Hindi & Indian Hits",
                                            sectionKey = "hindi_hits",
                                            icon = Icons.Rounded.GraphicEq,
                                            items = feed.hindiIndianHits,
                                            onItemClick = onOpenDetails,
                                            onSeeAllClick = { seeAllSection = "Hindi & Indian Hits" to feed.hindiIndianHits }
                                        )
                                        Spacer(modifier = Modifier.height(24.dp))
                                    }
                                }

                                // Top Anime
                                if (feed.animeSpotlight.isNotEmpty()) {
                                    item(key = "anime_spotlight") {
                                        MediaSectionRow(
                                            title = "Top Anime",
                                            sectionKey = "anime",
                                            icon = Icons.Rounded.AutoAwesome,
                                            items = feed.animeSpotlight,
                                            onItemClick = onOpenDetails,
                                            onSeeAllClick = { seeAllSection = "Top Anime" to feed.animeSpotlight }
                                        )
                                        Spacer(modifier = Modifier.height(24.dp))
                                    }
                                }

                                // Trending Now
                                item(key = "trending_now") {
                                    MediaSectionRow(
                                        title = "Trending Now",
                                        sectionKey = "trending",
                                        icon = Icons.Rounded.Whatshot,
                                        items = feed.trendingNow,
                                        onItemClick = onOpenDetails,
                                        onSeeAllClick = { seeAllSection = "Trending Now" to feed.trendingNow }
                                    )
                                    Spacer(modifier = Modifier.height(24.dp))
                                }

                                // Action Hits
                                item(key = "high_adrenaline") {
                                    MediaSectionRow(
                                        title = "Action Hits",
                                        sectionKey = "action",
                                        icon = Icons.Rounded.Bolt,
                                        items = feed.highAdrenaline,
                                        onItemClick = onOpenDetails,
                                        onSeeAllClick = { seeAllSection = "Action Hits" to feed.highAdrenaline }
                                    )
                                    Spacer(modifier = Modifier.height(24.dp))
                                }

                                // Horror & Mystery
                                item(key = "horror_unexplained") {
                                    MediaSectionRow(
                                        title = "Horror & Mystery",
                                        sectionKey = "horror",
                                        icon = Icons.Rounded.NightsStay,
                                        items = feed.horrorUnexplained,
                                        onItemClick = onOpenDetails,
                                        onSeeAllClick = { seeAllSection = "Horror & Mystery" to feed.horrorUnexplained }
                                    )
                                    Spacer(modifier = Modifier.height(24.dp))
                                }

                                // Timeless Classics
                                if (feed.classicHits.isNotEmpty()) {
                                    item(key = "timeless_classics") {
                                        MediaSectionRow(
                                            title = "Timeless Classics",
                                            sectionKey = "classics",
                                            icon = Icons.Rounded.Star,
                                            items = feed.classicHits,
                                            onItemClick = onOpenDetails,
                                            onSeeAllClick = { seeAllSection = "Timeless Classics" to feed.classicHits }
                                        )
                                    }
                                }
                            }

                            HomeFeedFilter.FILMS -> {
                                item(key = "films_genre_chips") {
                                    InlineGenreFilterRow(
                                        genres = genreList,
                                        selectedGenre = filmsGenre,
                                        testTagPrefix = "home_films_genre",
                                        onSelectGenre = onSelectFilmsGenre
                                    )
                                    Spacer(modifier = Modifier.height(14.dp))
                                }

                                if (dynamicSuggestions.suggestedMovies.isNotEmpty()) {
                                    item(key = "films_dynamic_suggestions") {
                                        MediaSectionRow(
                                            title = "Suggested Movies",
                                            sectionKey = "films_suggested",
                                            icon = Icons.Rounded.Recommend,
                                            items = dynamicSuggestions.suggestedMovies,
                                            onItemClick = onOpenDetails
                                        )
                                        Spacer(modifier = Modifier.height(22.dp))
                                    }
                                }

                                when (filmsState) {
                                    UiState.Loading -> {
                                        item(key = "films_loading") {
                                            Text(
                                                text = "Loading films...",
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = TextSecondary,
                                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 18.dp)
                                            )
                                        }
                                    }
                                    is UiState.Error -> {
                                        item(key = "films_error") {
                                            LumTvErrorCard(
                                                message = filmsState.message,
                                                onRetry = onRetryFilms
                                            )
                                        }
                                    }
                                    is UiState.Success -> {
                                        val rows = filmsState.data.distinctBy { it.mediaKey }.chunked(gridColumns)
                                        item(key = "films_grid_header") {
                                            Text(
                                                text = if (filmsGenre == "All") "All Films" else "$filmsGenre Films",
                                                style = MaterialTheme.typography.headlineMedium,
                                                color = TextPrimary,
                                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                                            )
                                        }
                                        items(rows.size, key = { "film_row_$it" }) { rowIdx ->
                                            PosterGridRow(
                                                rowItems = rows[rowIdx],
                                                columns = gridColumns,
                                                sectionKey = "home_films_grid",
                                                onOpenDetails = onOpenDetails
                                            )
                                        }
                                    }
                                }
                            }

                            HomeFeedFilter.SERIES -> {
                                item(key = "series_genre_chips") {
                                    InlineGenreFilterRow(
                                        genres = genreList,
                                        selectedGenre = seriesGenre,
                                        testTagPrefix = "home_series_genre",
                                        onSelectGenre = onSelectSeriesGenre
                                    )
                                    Spacer(modifier = Modifier.height(14.dp))
                                }

                                if (dynamicSuggestions.suggestedSeries.isNotEmpty()) {
                                    item(key = "series_dynamic_suggestions") {
                                        MediaSectionRow(
                                            title = "Web Series Picks",
                                            sectionKey = "series_suggested",
                                            icon = Icons.Rounded.Tv,
                                            items = dynamicSuggestions.suggestedSeries,
                                            onItemClick = onOpenDetails
                                        )
                                        Spacer(modifier = Modifier.height(22.dp))
                                    }
                                }

                                when (seriesState) {
                                    UiState.Loading -> {
                                        item(key = "series_loading") {
                                            Text(
                                                text = "Loading web series...",
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = TextSecondary,
                                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 18.dp)
                                            )
                                        }
                                    }
                                    is UiState.Error -> {
                                        item(key = "series_error") {
                                            LumTvErrorCard(
                                                message = seriesState.message,
                                                onRetry = onRetrySeries
                                            )
                                        }
                                    }
                                    is UiState.Success -> {
                                        val rows = seriesState.data.distinctBy { it.mediaKey }.chunked(gridColumns)
                                        item(key = "series_grid_header") {
                                            Text(
                                                text = if (seriesGenre == "All") "All Web Series & New Seasons" else "$seriesGenre Series",
                                                style = MaterialTheme.typography.headlineMedium,
                                                color = TextPrimary,
                                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                                            )
                                        }
                                        items(rows.size, key = { "series_row_$it" }) { rowIdx ->
                                            PosterGridRow(
                                                rowItems = rows[rowIdx],
                                                columns = gridColumns,
                                                sectionKey = "home_series_grid",
                                                onOpenDetails = onOpenDetails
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
}

@Composable
private fun InlineGenreFilterRow(
    genres: List<String>,
    selectedGenre: String,
    testTagPrefix: String,
    onSelectGenre: (String) -> Unit
) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(genres, key = { it }) { genre ->
            val selected = genre.equals(selectedGenre, ignoreCase = true)
            Surface(
                onClick = { onSelectGenre(genre) },
                shape = CircleShape,
                color = if (selected) LumGold else CardSurface,
                border = if (selected) null else BorderStroke(1.dp, SubtleBorder),
                modifier = Modifier.testTag("${testTagPrefix}_${genre.lowercase().replace(" ", "_")}")
            ) {
                Text(
                    text = genre,
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.Medium
                    ),
                    color = if (selected) Color.White else TextPrimary,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                )
            }
        }
    }
}

@Composable
private fun PosterGridRow(
    rowItems: List<MediaItem>,
    columns: Int,
    sectionKey: String,
    onOpenDetails: (MediaItem, String) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        rowItems.forEach { item ->
            val transitionKey = "poster_${sectionKey}_${item.mediaKey}"
            PosterCard(
                media = item,
                transitionKey = transitionKey,
                onClick = { onOpenDetails(item, transitionKey) },
                modifier = Modifier.weight(1f)
            )
        }
        repeat((columns - rowItems.size).coerceAtLeast(0)) {
            Spacer(modifier = Modifier.weight(1f))
        }
    }
}
