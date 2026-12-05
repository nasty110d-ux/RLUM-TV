package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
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
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.NewReleases
import androidx.compose.material.icons.rounded.NightsStay
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Recommend
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Whatshot
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.random.Random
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
import com.example.ui.theme.DeepBurgundy
import com.example.ui.theme.DeepSurface
import com.example.ui.theme.LumGold
import com.example.ui.theme.LumYellow
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.PearlWhite
import com.example.ui.theme.PearlescentSilver
import com.example.ui.theme.RichMaroon
import com.example.ui.theme.RubyCrimson
import com.example.ui.theme.SubtleBorder
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

enum class HomeFeedFilter(val label: String) {
    ALL("All"),
    FILMS("Movies"),
    SERIES("Series"),
    ANIME("Anime")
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
    isOnline: Boolean = true,
    onOpenDownloads: () -> Unit = {},
    listState: LazyListState = rememberLazyListState(),
    modifier: Modifier = Modifier
) {
    var isRefreshing by remember { mutableStateOf(false) }
    var activeFilter by remember { mutableStateOf(HomeFeedFilter.ALL) }
    var hindiOnly by remember { mutableStateOf(false) }
    var multiResOnly by remember { mutableStateOf(false) }
    var downloadReadyOnly by remember { mutableStateOf(false) }
    var rotationSeed by remember { mutableLongStateOf(System.currentTimeMillis() / 1000L) }
    var seeAllSection by remember { mutableStateOf<Pair<String, List<MediaItem>>?>(null) }
    val hasQuickFilter = hindiOnly || multiResOnly || downloadReadyOnly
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
                rotationSeed += 1L
                onRetry()
                if (activeFilter == HomeFeedFilter.FILMS) onRetryFilms()
                if (activeFilter == HomeFeedFilter.SERIES || activeFilter == HomeFeedFilter.ANIME) onRetrySeries()
            },
            modifier = Modifier.fillMaxSize()
        ) {
            when (homeState) {
                UiState.Loading -> {
                    ShimmerHomeSkeleton()
                }

                is UiState.Error -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(ObsidianBlack)
                    ) {
                        LumTvTopBar(
                            authSession = authSession,
                            guestAvatarId = guestAvatarId,
                            onSearchClick = onNavigateSearch,
                            onProfileClick = onOpenSettings
                        )
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 24.dp),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            LumTvErrorCard(
                                message = if (!isOnline) {
                                    "You appear to be offline. Connect to browse the catalog or play your saved downloads."
                                } else {
                                    homeState.message.ifBlank { "Unable to load the catalog right now. Please try again." }
                                },
                                onRetry = onRetry,
                                modifier = Modifier.testTag("home_error_recovery_card")
                            )
                            Spacer(modifier = Modifier.height(14.dp))
                            OutlinedButton(
                                onClick = onOpenDownloads,
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(1.dp, LumGold.copy(alpha = 0.55f)),
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("home_offline_downloads_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.DownloadDone,
                                    contentDescription = null,
                                    tint = LumGold,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "Open Offline Downloads",
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                    color = PearlWhite
                                )
                            }
                        }
                    }
                }

                is UiState.Success -> {
                    val feed = homeState.data
                    val animeCatalog = remember(feed, filmsState, seriesState) {
                        val combined = buildList {
                            addAll(feed.animeSpotlight)
                            addAll(feed.featured.filter { isAnimeItem(it) })
                            addAll(feed.trendingNow.filter { isAnimeItem(it) })
                            addAll(feed.hindiIndianHits.filter { isAnimeItem(it) })
                            if (seriesState is UiState.Success) {
                                addAll(seriesState.data.filter { isAnimeItem(it) })
                            }
                            if (filmsState is UiState.Success) {
                                addAll(filmsState.data.filter { isAnimeItem(it) })
                            }
                        }
                        combined.distinctBy { it.mediaKey }
                    }
                    val filteredHeroItems = remember(
                        feed,
                        animeCatalog,
                        activeFilter,
                        hindiOnly,
                        multiResOnly,
                        downloadReadyOnly,
                        rotationSeed
                    ) {
                        val basePool = when (activeFilter) {
                            HomeFeedFilter.ALL -> {
                                (feed.featured + feed.hindiIndianHits.take(4) + feed.newReleaseMovies.take(3) + feed.newReleaseSeries.take(3) + feed.animeSpotlight.take(3))
                                    .distinctBy { it.mediaKey }
                            }
                            HomeFeedFilter.FILMS -> {
                                (feed.newReleaseMovies + feed.featured.filter { it.mediaType == MediaType.MOVIE } + feed.hindiIndianHits.filter { it.mediaType == MediaType.MOVIE } + feed.popularMovies)
                                    .distinctBy { it.mediaKey }
                            }
                            HomeFeedFilter.SERIES -> {
                                (feed.newReleaseSeries + feed.featured.filter { it.mediaType == MediaType.SERIES } + feed.seriesSpotlight)
                                    .distinctBy { it.mediaKey }
                            }
                            HomeFeedFilter.ANIME -> {
                                animeCatalog.ifEmpty { feed.animeSpotlight }
                            }
                        }
                        val validArtworkPool = basePool.filter { hasVerifiedArtwork(it) }.ifEmpty { basePool }
                        val capabilityPool = validArtworkPool.filter {
                            matchesSmartQuickFilters(
                                item = it,
                                hindiOnly = hindiOnly,
                                multiResOnly = multiResOnly,
                                downloadReadyOnly = downloadReadyOnly
                            )
                        }.ifEmpty { validArtworkPool }
                        rotateVerifiedPosters(
                            items = capabilityPool,
                            seed = rotationSeed,
                            salt = activeFilter.ordinal * 17 + 3
                        ).take(8).ifEmpty { feed.featured }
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
                                HeroFeaturedCarousel(
                                    items = filteredHeroItems,
                                    isSaved = isSaved,
                                    onWatchNow = onWatchNow,
                                    onMoreDetails = onOpenDetails,
                                    onToggleWatchlist = onToggleWatchlist,
                                    heroHeight = adaptiveHeroHeight
                                )
                                LumTvTopBar(
                                    authSession = authSession,
                                    guestAvatarId = guestAvatarId,
                                    onSearchClick = onNavigateSearch,
                                    onProfileClick = onOpenSettings
                                )
                            }
                        }

                        if (!isOnline) {
                            item(key = "home_offline_banner") {
                                Surface(
                                    color = DeepSurface,
                                    shape = RoundedCornerShape(14.dp),
                                    border = BorderStroke(1.dp, LumGold.copy(alpha = 0.4f)),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 10.dp)
                                        .testTag("home_offline_banner")
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 14.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.CloudOff,
                                                contentDescription = "Offline mode",
                                                tint = LumGold,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Column {
                                                Text(
                                                    text = "Offline mode",
                                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                                    color = PearlWhite
                                                )
                                                Text(
                                                    text = "Showing cached catalog · Saved titles play offline",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = TextSecondary
                                                )
                                            }
                                        }
                                        Button(
                                            onClick = onOpenDownloads,
                                            shape = RoundedCornerShape(10.dp),
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = LumGold,
                                                contentColor = Color.White
                                            ),
                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                            modifier = Modifier
                                                .defaultMinSize(minHeight = 36.dp)
                                                .testTag("home_offline_banner_downloads")
                                        ) {
                                            Text(
                                                text = "Downloads",
                                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold)
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // 2. Dynamic Filter Bar: All | Movies | Series | Anime + Refresh Action
                        item(key = "dynamic_filter_bar") {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 10.dp, bottom = 6.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Surface(
                                        shape = CircleShape,
                                        color = CardSurface.copy(alpha = 0.88f),
                                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f)),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        LazyRow(
                                            modifier = Modifier.padding(4.dp),
                                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            items(HomeFeedFilter.entries, key = { it.name }) { filter ->
                                                val selected = activeFilter == filter
                                                val pillBg by animateColorAsState(
                                                    targetValue = if (selected) RubyCrimson else Color.Transparent,
                                                    animationSpec = tween(durationMillis = 220),
                                                    label = "home_filter_pill_bg"
                                                )
                                                val pillText by animateColorAsState(
                                                    targetValue = if (selected) Color.White else PearlescentSilver,
                                                    animationSpec = tween(durationMillis = 220),
                                                    label = "home_filter_pill_text"
                                                )
                                                Surface(
                                                    onClick = { activeFilter = filter },
                                                    shape = CircleShape,
                                                    color = pillBg,
                                                    border = if (selected) BorderStroke(0.75.dp, PearlWhite.copy(alpha = 0.25f)) else null,
                                                    modifier = Modifier
                                                        .defaultMinSize(minHeight = 40.dp)
                                                        .testTag("home_filter_${filter.name.lowercase()}")
                                                ) {
                                                    Box(contentAlignment = Alignment.Center) {
                                                        Text(
                                                            text = filter.label,
                                                            style = MaterialTheme.typography.labelLarge.copy(
                                                                fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.SemiBold,
                                                                fontSize = 12.5.sp
                                                            ),
                                                            color = pillText,
                                                            modifier = Modifier.padding(horizontal = 13.dp, vertical = 9.dp)
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }

                                    val refreshSpinTransition = rememberInfiniteTransition(label = "home_refresh_spin")
                                    val refreshAngle by refreshSpinTransition.animateFloat(
                                        initialValue = 0f,
                                        targetValue = 360f,
                                        animationSpec = infiniteRepeatable(
                                            animation = tween(durationMillis = 850, easing = LinearEasing),
                                            repeatMode = RepeatMode.Restart
                                        ),
                                        label = "home_refresh_angle"
                                    )
                                    Surface(
                                        onClick = {
                                            isRefreshing = true
                                            rotationSeed += 1L
                                            onRetry()
                                        },
                                        shape = CircleShape,
                                        color = if (isRefreshing) DeepBurgundy else CardSurface.copy(alpha = 0.88f),
                                        border = BorderStroke(
                                            1.dp,
                                            if (isRefreshing) RubyCrimson.copy(alpha = 0.7f) else PearlWhite.copy(alpha = 0.12f)
                                        ),
                                        modifier = Modifier
                                            .size(48.dp)
                                            .testTag("home_refresh_releases_button")
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(
                                                imageVector = Icons.Rounded.Refresh,
                                                contentDescription = "Refresh and rotate catalog posters",
                                                tint = if (isRefreshing) PearlWhite else PearlescentSilver,
                                                modifier = Modifier
                                                    .size(19.dp)
                                                    .rotate(if (isRefreshing) refreshAngle else 0f)
                                            )
                                        }
                                    }
                                }

                                // Smart capability quick filters: Hindi Audio | Multi-Res HD+ | Download Ready | Shuffle
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = 16.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("home_quick_filters_row")
                                ) {
                                    item(key = "qf_hindi") {
                                        SmartQuickFilterChip(
                                            label = "Hindi Audio",
                                            icon = Icons.Rounded.GraphicEq,
                                            selected = hindiOnly,
                                            accentColor = LumGold,
                                            testTag = "home_quick_filter_hindi",
                                            onClick = { hindiOnly = !hindiOnly }
                                        )
                                    }
                                    item(key = "qf_multires") {
                                        SmartQuickFilterChip(
                                            label = "Multi-Res HD+",
                                            icon = Icons.Rounded.HighQuality,
                                            selected = multiResOnly,
                                            accentColor = RubyCrimson,
                                            testTag = "home_quick_filter_multires",
                                            onClick = { multiResOnly = !multiResOnly }
                                        )
                                    }
                                    item(key = "qf_download") {
                                        SmartQuickFilterChip(
                                            label = "Download Ready",
                                            icon = Icons.Rounded.DownloadDone,
                                            selected = downloadReadyOnly,
                                            accentColor = PearlescentSilver,
                                            testTag = "home_quick_filter_downloads",
                                            onClick = { downloadReadyOnly = !downloadReadyOnly }
                                        )
                                    }
                                    item(key = "qf_shuffle") {
                                        SmartQuickFilterChip(
                                            label = "Fresh Posters",
                                            icon = Icons.Rounded.Shuffle,
                                            selected = false,
                                            accentColor = LumYellow,
                                            testTag = "home_shuffle_posters_button",
                                            onClick = { rotationSeed += 1L }
                                        )
                                    }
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
                                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .width(3.5.dp)
                                                        .height(18.dp)
                                                        .clip(CircleShape)
                                                        .background(
                                                            Brush.verticalGradient(
                                                                colors = listOf(LumYellow, LumGold)
                                                            )
                                                        )
                                                )
                                                Text(
                                                    text = "Continue Watching",
                                                    style = MaterialTheme.typography.titleLarge.copy(
                                                        fontWeight = FontWeight.ExtraBold
                                                    ),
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

                                // Sleek Modern Single-Row Browse Genres Carousel
                                item(key = "category_pills") {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(top = 4.dp, bottom = 20.dp)
                                            .testTag("home_browse_genres_section")
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 16.dp, vertical = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .width(3.5.dp)
                                                    .height(18.dp)
                                                    .clip(CircleShape)
                                                    .background(
                                                        Brush.verticalGradient(
                                                            colors = listOf(LumYellow, LumGold)
                                                        )
                                                    )
                                            )
                                            Text(
                                                text = "Browse Genres",
                                                style = MaterialTheme.typography.titleLarge.copy(
                                                    fontWeight = FontWeight.ExtraBold
                                                ),
                                                color = TextPrimary
                                            )
                                        }

                                        Spacer(modifier = Modifier.height(8.dp))

                                        LazyRow(
                                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 2.dp),
                                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            items(categories, key = { it.id }) { category ->
                                                val accentColor = remember(category.id) {
                                                    genreAccentColor(category.id)
                                                }
                                                Surface(
                                                    onClick = {
                                                        if (category.id == "anime") {
                                                            activeFilter = HomeFeedFilter.ANIME
                                                        } else if (category.id == "hindi") {
                                                            hindiOnly = true
                                                            activeFilter = HomeFeedFilter.ALL
                                                        } else {
                                                            onSelectFilmsGenre(category.title)
                                                            activeFilter = HomeFeedFilter.FILMS
                                                        }
                                                    },
                                                    shape = CircleShape,
                                                    color = Color(0xFF12141C),
                                                    border = BorderStroke(
                                                        1.dp,
                                                        Brush.horizontalGradient(
                                                            listOf(
                                                                accentColor.copy(alpha = 0.55f),
                                                                Color.White.copy(alpha = 0.10f)
                                                            )
                                                        )
                                                    ),
                                                    modifier = Modifier
                                                        .defaultMinSize(minHeight = 44.dp)
                                                        .testTag("category_chip_${category.id}")
                                                ) {
                                                    Box(
                                                        modifier = Modifier
                                                            .background(
                                                                Brush.horizontalGradient(
                                                                    listOf(
                                                                        accentColor.copy(alpha = 0.22f),
                                                                        Color(0xFF141720).copy(alpha = 0.95f)
                                                                    )
                                                                )
                                                            )
                                                            .padding(start = 10.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
                                                        contentAlignment = Alignment.Center
                                                    ) {
                                                        Row(
                                                            verticalAlignment = Alignment.CenterVertically,
                                                            horizontalArrangement = Arrangement.spacedBy(9.dp)
                                                        ) {
                                                            Box(
                                                                modifier = Modifier
                                                                    .size(28.dp)
                                                                    .clip(CircleShape)
                                                                    .background(accentColor.copy(alpha = 0.20f)),
                                                                contentAlignment = Alignment.Center
                                                            ) {
                                                                Icon(
                                                                    imageVector = categoryIconFor(category.id),
                                                                    contentDescription = null,
                                                                    tint = accentColor,
                                                                    modifier = Modifier.size(15.dp)
                                                                )
                                                            }
                                                            Text(
                                                                text = category.title,
                                                                style = MaterialTheme.typography.labelLarge.copy(
                                                                    fontWeight = FontWeight.Bold,
                                                                    fontSize = 13.5.sp
                                                                ),
                                                                color = TextPrimary,
                                                                maxLines = 1
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }

                                fun curateShelf(source: List<MediaItem>, salt: Int): List<MediaItem> {
                                    val verified = source.filter { hasVerifiedArtwork(it) }.ifEmpty { source }
                                    val filtered = verified.filter {
                                        matchesSmartQuickFilters(
                                            item = it,
                                            hindiOnly = hindiOnly,
                                            multiResOnly = multiResOnly,
                                            downloadReadyOnly = downloadReadyOnly
                                        )
                                    }
                                    return rotateVerifiedPosters(filtered, rotationSeed, salt)
                                }

                                // 1. New Releases
                                val newReleasesList = curateShelf(
                                    dynamicSuggestions.freshNewReleases.ifEmpty { feed.recentlyReleased },
                                    salt = 11
                                )
                                // 2. Popular Movies
                                val popularMoviesList = curateShelf(
                                    feed.popularMovies.ifEmpty { dynamicSuggestions.suggestedMovies },
                                    salt = 23
                                )
                                // 3. Web Series
                                val webSeriesList = curateShelf(
                                    feed.seriesSpotlight.ifEmpty { dynamicSuggestions.suggestedSeries },
                                    salt = 37
                                )
                                val becauseYouWatchedList = curateShelf(
                                    dynamicSuggestions.becauseYouWatchedItems,
                                    salt = 41
                                )
                                val suggestedMoviesList = curateShelf(
                                    dynamicSuggestions.suggestedMovies,
                                    salt = 53
                                )
                                val hindiHitsList = curateShelf(feed.hindiIndianHits, salt = 67)
                                val topAnimeList = curateShelf(animeCatalog.ifEmpty { feed.animeSpotlight }, salt = 79)
                                val trendingNowList = curateShelf(feed.trendingNow, salt = 83)
                                val actionHitsList = curateShelf(feed.highAdrenaline, salt = 97)
                                val horrorList = curateShelf(feed.horrorUnexplained, salt = 109)
                                val classicsList = curateShelf(feed.classicHits, salt = 127)

                                val providerDirectShelves = if (!feed.isProviderDirectSynced) {
                                    emptyList()
                                } else {
                                    feed.providerDirectRows.mapIndexedNotNull { idx, (label, rawItems) ->
                                        val curated = curateShelf(rawItems, salt = 200 + idx * 13)
                                        if (curated.isEmpty()) null else label to curated
                                    }
                                }

                                val allShelvesEmpty = hasQuickFilter &&
                                    providerDirectShelves.isEmpty() &&
                                    newReleasesList.isEmpty() &&
                                    popularMoviesList.isEmpty() &&
                                    webSeriesList.isEmpty() &&
                                    hindiHitsList.isEmpty() &&
                                    topAnimeList.isEmpty() &&
                                    trendingNowList.isEmpty()

                                if (allShelvesEmpty) {
                                    item(key = "home_empty_quick_filter") {
                                        SmartFilterEmptyCard(
                                            onClearFilters = {
                                                hindiOnly = false
                                                multiResOnly = false
                                                downloadReadyOnly = false
                                            }
                                        )
                                    }
                                }

                                providerDirectShelves.forEachIndexed { idx, (shelfTitle, shelfItems) ->
                                    item(key = "provider_direct_shelf_$idx") {
                                        MediaSectionRow(
                                            title = shelfTitle,
                                            sectionKey = "provider_direct_$idx",
                                            icon = Icons.Rounded.AutoAwesome,
                                            items = shelfItems,
                                            onItemClick = onOpenDetails,
                                            onSeeAllClick = { seeAllSection = shelfTitle to shelfItems }
                                        )
                                        Spacer(modifier = Modifier.height(24.dp))
                                    }
                                }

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
                                if (!anchorTitle.isNullOrBlank() && becauseYouWatchedList.isNotEmpty()) {
                                    item(key = "because_you_watched") {
                                        MediaSectionRow(
                                            title = "Because You Watched $anchorTitle",
                                            sectionKey = "because_you_watched",
                                            icon = Icons.Rounded.Recommend,
                                            items = becauseYouWatchedList,
                                            onItemClick = onOpenDetails,
                                            onSeeAllClick = {
                                                seeAllSection = "Because You Watched $anchorTitle" to becauseYouWatchedList
                                            }
                                        )
                                        Spacer(modifier = Modifier.height(24.dp))
                                    }
                                }

                                // Dynamic Movie Suggestions
                                if (suggestedMoviesList.isNotEmpty()) {
                                    item(key = "dynamic_suggested_movies") {
                                        MediaSectionRow(
                                            title = "Suggested Movies",
                                            sectionKey = "suggested_movies",
                                            icon = Icons.Rounded.Movie,
                                            items = suggestedMoviesList,
                                            onItemClick = onOpenDetails,
                                            onSeeAllClick = { seeAllSection = "Suggested Movies" to suggestedMoviesList }
                                        )
                                        Spacer(modifier = Modifier.height(24.dp))
                                    }
                                }

                                // Hindi & Indian Hits
                                if (hindiHitsList.isNotEmpty()) {
                                    item(key = "hindi_indian_hits") {
                                        MediaSectionRow(
                                            title = "Hindi & Indian Hits",
                                            sectionKey = "hindi_hits",
                                            icon = Icons.Rounded.GraphicEq,
                                            items = hindiHitsList,
                                            onItemClick = onOpenDetails,
                                            onSeeAllClick = { seeAllSection = "Hindi & Indian Hits" to hindiHitsList }
                                        )
                                        Spacer(modifier = Modifier.height(24.dp))
                                    }
                                }

                                // Top Anime
                                if (topAnimeList.isNotEmpty()) {
                                    item(key = "anime_spotlight") {
                                        MediaSectionRow(
                                            title = "Top Anime",
                                            sectionKey = "anime",
                                            icon = Icons.Rounded.AutoAwesome,
                                            items = topAnimeList,
                                            onItemClick = onOpenDetails,
                                            onSeeAllClick = { seeAllSection = "Top Anime" to topAnimeList }
                                        )
                                        Spacer(modifier = Modifier.height(24.dp))
                                    }
                                }

                                // Trending Now
                                if (trendingNowList.isNotEmpty()) {
                                    item(key = "trending_now") {
                                        MediaSectionRow(
                                            title = "Trending Now",
                                            sectionKey = "trending",
                                            icon = Icons.Rounded.Whatshot,
                                            items = trendingNowList,
                                            onItemClick = onOpenDetails,
                                            onSeeAllClick = { seeAllSection = "Trending Now" to trendingNowList }
                                        )
                                        Spacer(modifier = Modifier.height(24.dp))
                                    }
                                }

                                // Action Hits
                                if (actionHitsList.isNotEmpty()) {
                                    item(key = "high_adrenaline") {
                                        MediaSectionRow(
                                            title = "Action Hits",
                                            sectionKey = "action",
                                            icon = Icons.Rounded.Bolt,
                                            items = actionHitsList,
                                            onItemClick = onOpenDetails,
                                            onSeeAllClick = { seeAllSection = "Action Hits" to actionHitsList }
                                        )
                                        Spacer(modifier = Modifier.height(24.dp))
                                    }
                                }

                                // Horror & Mystery
                                if (horrorList.isNotEmpty()) {
                                    item(key = "horror_unexplained") {
                                        MediaSectionRow(
                                            title = "Horror & Mystery",
                                            sectionKey = "horror",
                                            icon = Icons.Rounded.NightsStay,
                                            items = horrorList,
                                            onItemClick = onOpenDetails,
                                            onSeeAllClick = { seeAllSection = "Horror & Mystery" to horrorList }
                                        )
                                        Spacer(modifier = Modifier.height(24.dp))
                                    }
                                }

                                // Timeless Classics
                                if (classicsList.isNotEmpty()) {
                                    item(key = "timeless_classics") {
                                        MediaSectionRow(
                                            title = "Timeless Classics",
                                            sectionKey = "classics",
                                            icon = Icons.Rounded.Star,
                                            items = classicsList,
                                            onItemClick = onOpenDetails,
                                            onSeeAllClick = { seeAllSection = "Timeless Classics" to classicsList }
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
                                        val curatedFilms = rotateVerifiedPosters(
                                            items = filmsState.data
                                                .distinctBy { it.mediaKey }
                                                .filter { hasVerifiedArtwork(it) }
                                                .ifEmpty { filmsState.data.distinctBy { it.mediaKey } }
                                                .filter {
                                                    matchesSmartQuickFilters(
                                                        item = it,
                                                        hindiOnly = hindiOnly,
                                                        multiResOnly = multiResOnly,
                                                        downloadReadyOnly = downloadReadyOnly
                                                    )
                                                },
                                            seed = rotationSeed,
                                            salt = 149
                                        )
                                        val rows = curatedFilms.chunked(gridColumns)
                                        item(key = "films_grid_header") {
                                            Text(
                                                text = if (filmsGenre == "All") "All Movies" else "$filmsGenre Movies",
                                                style = MaterialTheme.typography.headlineMedium,
                                                color = TextPrimary,
                                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                                            )
                                        }
                                        if (rows.isEmpty() && hasQuickFilter) {
                                            item(key = "films_empty_quick_filter") {
                                                SmartFilterEmptyCard(
                                                    onClearFilters = {
                                                        hindiOnly = false
                                                        multiResOnly = false
                                                        downloadReadyOnly = false
                                                    }
                                                )
                                            }
                                        } else {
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
                                        val curatedSeries = rotateVerifiedPosters(
                                            items = seriesState.data
                                                .distinctBy { it.mediaKey }
                                                .filter { hasVerifiedArtwork(it) }
                                                .ifEmpty { seriesState.data.distinctBy { it.mediaKey } }
                                                .filter {
                                                    matchesSmartQuickFilters(
                                                        item = it,
                                                        hindiOnly = hindiOnly,
                                                        multiResOnly = multiResOnly,
                                                        downloadReadyOnly = downloadReadyOnly
                                                    )
                                                },
                                            seed = rotationSeed,
                                            salt = 163
                                        )
                                        val rows = curatedSeries.chunked(gridColumns)
                                        item(key = "series_grid_header") {
                                            Text(
                                                text = if (seriesGenre == "All") "All Web Series & New Seasons" else "$seriesGenre Series",
                                                style = MaterialTheme.typography.headlineMedium,
                                                color = TextPrimary,
                                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                                            )
                                        }
                                        if (rows.isEmpty() && hasQuickFilter) {
                                            item(key = "series_empty_quick_filter") {
                                                SmartFilterEmptyCard(
                                                    onClearFilters = {
                                                        hindiOnly = false
                                                        multiResOnly = false
                                                        downloadReadyOnly = false
                                                    }
                                                )
                                            }
                                        } else {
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

                            HomeFeedFilter.ANIME -> {
                                val curatedAnime = rotateVerifiedPosters(
                                    items = animeCatalog
                                        .filter { hasVerifiedArtwork(it) }
                                        .ifEmpty { animeCatalog }
                                        .filter {
                                            matchesSmartQuickFilters(
                                                item = it,
                                                hindiOnly = hindiOnly,
                                                multiResOnly = multiResOnly,
                                                downloadReadyOnly = downloadReadyOnly
                                            )
                                        },
                                    seed = rotationSeed,
                                    salt = 181
                                )
                                if (curatedAnime.isNotEmpty()) {
                                    item(key = "anime_spotlight_row") {
                                        MediaSectionRow(
                                            title = "Anime Spotlight",
                                            sectionKey = "home_anime_spotlight",
                                            icon = Icons.Rounded.AutoAwesome,
                                            items = curatedAnime.take(12),
                                            onItemClick = onOpenDetails,
                                            onSeeAllClick = { seeAllSection = "Top Anime" to curatedAnime }
                                        )
                                        Spacer(modifier = Modifier.height(20.dp))
                                    }
                                }
                                item(key = "anime_grid_header") {
                                    Text(
                                        text = if (hindiOnly) "Hindi & Multi-Audio Anime" else "All Anime Series & Films",
                                        style = MaterialTheme.typography.headlineMedium,
                                        color = TextPrimary,
                                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                                    )
                                }
                                if (curatedAnime.isEmpty() && hasQuickFilter) {
                                    item(key = "anime_empty_quick_filter") {
                                        SmartFilterEmptyCard(
                                            onClearFilters = {
                                                hindiOnly = false
                                                multiResOnly = false
                                                downloadReadyOnly = false
                                            }
                                        )
                                    }
                                } else {
                                    val animeRows = curatedAnime.chunked(gridColumns)
                                    items(animeRows.size, key = { "anime_row_$it" }) { rowIdx ->
                                        PosterGridRow(
                                            rowItems = animeRows[rowIdx],
                                            columns = gridColumns,
                                            sectionKey = "home_anime_grid",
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

@Composable
private fun InlineGenreFilterRow(
    genres: List<String>,
    selectedGenre: String,
    testTagPrefix: String,
    onSelectGenre: (String) -> Unit
) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(genres, key = { it }) { genre ->
            val selected = genre.equals(selectedGenre, ignoreCase = true)
            Surface(
                onClick = { onSelectGenre(genre) },
                shape = CircleShape,
                color = if (selected) LumGold else CardSurface,
                border = if (selected) null else BorderStroke(1.dp, SubtleBorder),
                modifier = Modifier
                    .defaultMinSize(minHeight = 40.dp)
                    .testTag("${testTagPrefix}_${genre.lowercase().replace(" ", "_")}")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (!genre.equals("All", ignoreCase = true)) {
                        Icon(
                            imageVector = categoryIconFor(genre.lowercase()),
                            contentDescription = null,
                            tint = if (selected) Color.White else genreAccentColor(genre.lowercase()),
                            modifier = Modifier.size(14.dp)
                        )
                    }
                    Text(
                        text = genre,
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.SemiBold
                        ),
                        color = if (selected) Color.White else TextPrimary
                    )
                }
            }
        }
    }
}

private fun genreAccentColor(categoryId: String): Color = when (categoryId.lowercase()) {
    "action" -> RubyCrimson
    "horror" -> RichMaroon
    "thriller" -> RubyCrimson
    "scifi", "sci-fi" -> PearlescentSilver
    "comedy" -> PearlWhite
    "drama" -> RichMaroon
    "mystery" -> PearlescentSilver
    "anime" -> PearlWhite
    "hindi" -> RubyCrimson
    else -> PearlWhite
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

@Composable
private fun SmartQuickFilterChip(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    accentColor: Color,
    testTag: String,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = if (selected) accentColor.copy(alpha = 0.22f) else CardSurface.copy(alpha = 0.85f),
        border = BorderStroke(
            width = if (selected) 1.25.dp else 1.dp,
            color = if (selected) accentColor.copy(alpha = 0.85f) else Color.White.copy(alpha = 0.10f)
        ),
        modifier = Modifier
            .defaultMinSize(minHeight = 40.dp)
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 13.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = if (selected) Icons.Rounded.Check else icon,
                contentDescription = label,
                tint = if (selected) PearlWhite else accentColor,
                modifier = Modifier.size(15.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.SemiBold
                ),
                color = if (selected) PearlWhite else PearlescentSilver
            )
        }
    }
}

@Composable
private fun SmartFilterEmptyCard(
    onClearFilters: () -> Unit
) {
    Surface(
        color = DeepSurface,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, SubtleBorder),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 18.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "No titles match these quick filters",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = TextPrimary
            )
            Text(
                text = "Clear one or more filters to browse all Movies, Web Series, Hindi Hits, and Anime.",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )
            Button(
                onClick = onClearFilters,
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = RubyCrimson,
                    contentColor = Color.White
                ),
                modifier = Modifier
                    .defaultMinSize(minHeight = 48.dp)
                    .testTag("home_clear_quick_filters_button")
            ) {
                Text(
                    text = "Clear Smart Filters",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold)
                )
            }
        }
    }
}

private fun hasVerifiedArtwork(item: MediaItem): Boolean =
    item.posterUrl.startsWith("http", ignoreCase = true) ||
        item.backdropUrl.startsWith("http", ignoreCase = true)

private fun isAnimeItem(item: MediaItem): Boolean =
    !item.aniListId.isNullOrBlank() ||
        item.genres.any { it.contains("anime", ignoreCase = true) || it.contains("animation", ignoreCase = true) } ||
        item.originalLanguage.equals("ja", ignoreCase = true)

private fun matchesSmartQuickFilters(
    item: MediaItem,
    hindiOnly: Boolean,
    multiResOnly: Boolean,
    downloadReadyOnly: Boolean
): Boolean {
    if (hindiOnly) {
        val hasHindi = item.isHindiDubbed ||
            item.originalLanguage.equals("hi", ignoreCase = true) ||
            item.audioBadge.contains("Hindi", ignoreCase = true) ||
            item.audioBadge.contains("Dual", ignoreCase = true) ||
            item.spokenLanguages.any { it.equals("hi", ignoreCase = true) || it.contains("Hindi", ignoreCase = true) } ||
            item.genres.any {
                it.contains("Hindi", ignoreCase = true) ||
                    it.contains("Bollywood", ignoreCase = true) ||
                    it.contains("Indian", ignoreCase = true)
            }
        if (!hasHindi) return false
    }
    if (multiResOnly) {
        val year = item.releaseYear.take(4).toIntOrNull() ?: 0
        val supportsMultiRes = item.hasNxshaPlayableId || item.isFromVegaProvider || item.rating >= 6.5 || year >= 2018
        if (!supportsMultiRes) return false
    }
    if (downloadReadyOnly) {
        val downloadable = item.isFromVegaProvider ||
            item.hasNxshaPlayableId ||
            !item.tmdbId.isNullOrBlank() ||
            !item.imdbId.isNullOrBlank() ||
            !item.aniListId.isNullOrBlank() ||
            !item.archiveId.isNullOrBlank()
        if (!downloadable) return false
    }
    return true
}

/**
 * Deterministically rotates and shuffles verified posters per launch / refresh seed
 * so the home feed stays fresh and visually varied without jittering during scroll.
 */
private fun rotateVerifiedPosters(
    items: List<MediaItem>,
    seed: Long,
    salt: Int
): List<MediaItem> {
    val distinct = items.distinctBy { it.mediaKey }
    if (distinct.size <= 2) return distinct
    val rng = Random(seed * 31L + salt * 997L)
    val spotlightCap = (distinct.size / 2).coerceIn(3, 8)
    val head = distinct.take(spotlightCap).shuffled(rng)
    val tail = distinct.drop(spotlightCap).shuffled(rng)
    return head + tail
}

