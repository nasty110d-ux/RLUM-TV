package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.Mood
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.NightsStay
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RocketLaunch
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.TheaterComedy
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.R
import com.example.model.AudioLanguageResolver
import com.example.model.AuthSession
import com.example.model.GuestAvatars
import com.example.model.MediaItem
import com.example.model.MediaType
import com.example.model.WatchHistoryItem
import com.example.ui.theme.CardSurface
import com.example.ui.theme.DeepBurgundy
import com.example.ui.theme.DeepSurface
import com.example.ui.theme.ElevatedSurface
import com.example.ui.theme.LumAmber
import com.example.ui.theme.LumGold
import com.example.ui.theme.LumYellow
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.PearlWhite
import com.example.ui.theme.PearlescentSilver
import com.example.ui.theme.RatingGold
import com.example.ui.theme.RichMaroon
import com.example.ui.theme.RubyCrimson
import com.example.ui.theme.SubtleBorder
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import kotlinx.coroutines.delay
import kotlin.math.absoluteValue

fun categoryIconFor(categoryId: String): ImageVector = when (categoryId.lowercase()) {
    "hindi" -> Icons.Rounded.GraphicEq
    "anime" -> Icons.Rounded.AutoAwesome
    "classics" -> Icons.Rounded.Star
    "action" -> Icons.Rounded.LocalFireDepartment
    "horror" -> Icons.Rounded.NightsStay
    "thriller" -> Icons.Rounded.Bolt
    "scifi" -> Icons.Rounded.RocketLaunch
    "comedy" -> Icons.Rounded.Mood
    "drama" -> Icons.Rounded.TheaterComedy
    "mystery" -> Icons.Rounded.Visibility
    "animation" -> Icons.Rounded.AutoAwesome
    else -> Icons.Rounded.Movie
}

@Composable
fun LumTvAppIconBadge(
    size: Dp = 36.dp,
    cornerRadius: Dp = 11.dp,
    borderWidth: Dp = 1.dp,
    contentDescription: String? = "LUMTV logo",
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(cornerRadius))
            .background(Color(0xFF0E1014))
            .border(
                width = borderWidth,
                brush = Brush.linearGradient(
                    colors = listOf(
                        LumYellow.copy(alpha = 0.72f),
                        Color.White.copy(alpha = 0.28f),
                        LumGold.copy(alpha = 0.52f)
                    )
                ),
                shape = RoundedCornerShape(cornerRadius)
            ),
        contentAlignment = Alignment.Center
    ) {
        Image(
            painter = painterResource(id = R.drawable.img_lumtv_launcher_fg_1795946219977),
            contentDescription = contentDescription,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxSize()
                .scale(1.08f)
        )
    }
}

@Composable
fun LumTvBrandMark(modifier: Modifier = Modifier) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        LumTvAppIconBadge(
            size = 36.dp,
            cornerRadius = 11.dp,
            contentDescription = "LUMTV logo"
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(1.dp)
        ) {
            Text(
                text = "LUM",
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 2.6.sp,
                    fontSize = 16.sp
                ),
                color = TextPrimary
            )
            Text(
                text = "TV",
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 2.6.sp,
                    fontSize = 16.sp
                ),
                color = LumYellow
            )
        }
    }
}

@Composable
fun LumTvTopBar(
    authSession: AuthSession,
    guestAvatarId: String,
    onSearchClick: () -> Unit,
    onProfileClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        LumTvBrandMark()

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            IconButton(
                onClick = onSearchClick,
                modifier = Modifier.testTag("top_search_button")
            ) {
                Surface(
                    shape = CircleShape,
                    color = ObsidianBlack.copy(alpha = 0.66f),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
                    modifier = Modifier.size(40.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = "Search",
                            tint = TextPrimary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
            Box(
                modifier = Modifier.size(48.dp),
                contentAlignment = Alignment.Center
            ) {
                UserAvatarBadge(
                    authSession = authSession,
                    guestAvatarId = guestAvatarId,
                    size = 38.dp,
                    onClick = onProfileClick
                )
            }
        }
    }
}

@Composable
fun UserAvatarBadge(
    authSession: AuthSession,
    guestAvatarId: String = "cyber_fox",
    size: Dp = 40.dp,
    onClick: () -> Unit
) {
    val photoUrl = (authSession as? AuthSession.GoogleUser)?.photoUrl
    val preset = remember(guestAvatarId) { GuestAvatars.byId(guestAvatarId) }

    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(
                Brush.linearGradient(
                    colors = listOf(preset.startColor, preset.endColor)
                )
            )
            .border(1.5.dp, LumGold.copy(alpha = 0.72f), CircleShape)
            .clickable(onClick = onClick)
            .testTag("profile_avatar_button"),
        contentAlignment = Alignment.Center
    ) {
        if (!photoUrl.isNullOrBlank()) {
            AsyncImage(
                model = photoUrl,
                contentDescription = "Account profile",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Icon(
                imageVector = preset.icon,
                contentDescription = preset.name,
                tint = Color.White,
                modifier = Modifier.size(size * 0.56f)
            )
        }
    }
}

@Composable
fun HeroFeaturedCarousel(
    items: List<MediaItem>,
    isSaved: (String) -> Boolean,
    onWatchNow: (MediaItem) -> Unit,
    onMoreDetails: (MediaItem, String) -> Unit,
    onToggleWatchlist: (MediaItem) -> Unit,
    heroHeight: Dp = 500.dp,
    modifier: Modifier = Modifier
) {
    if (items.isEmpty()) return

    val pagerState = rememberPagerState(pageCount = { items.size })

    LaunchedEffect(items.size) {
        if (items.size > 1) {
            while (true) {
                delay(6500L)
                val next = (pagerState.currentPage + 1) % items.size
                pagerState.animateScrollToPage(next)
            }
        }
    }

    val currentHero = items.getOrNull(pagerState.currentPage.coerceIn(0, items.lastIndex)) ?: items.first()
    val targetMoodColor = remember(currentHero.mediaKey, currentHero.genres, currentHero.mediaType) {
        val g = currentHero.genres.joinToString(" ").lowercase()
        when {
            "horror" in g || "thriller" in g -> RubyCrimson
            "action" in g || "adventure" in g -> RichMaroon
            "drama" in g || "romance" in g -> DeepBurgundy
            "sci-fi" in g || "science" in g || "animation" in g || "anime" in g -> PearlescentSilver
            currentHero.mediaType == MediaType.SERIES -> RichMaroon
            else -> RubyCrimson
        }
    }
    val ambientMoodColor by animateColorAsState(
        targetValue = targetMoodColor,
        animationSpec = tween(durationMillis = 650),
        label = "hero_dynamic_mood_glow"
    )

    val safeHeroHeight = if (heroHeight < 485.dp) 485.dp else heroHeight

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(safeHeroHeight)
    ) {
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize()
        ) { page ->
            val media = items[page]
            val heroTransitionKey = "poster_hero_${media.mediaKey}"
            val saved = isSaved(media.mediaKey)
            val pageOffset = ((pagerState.currentPage - page) + pagerState.currentPageOffsetFraction).absoluteValue.coerceIn(0f, 1f)
            val bookmarkScale by animateFloatAsState(
                targetValue = if (saved) 1.08f else 1f,
                animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
                label = "hero_bookmark_scale"
            )

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val depthScale = 1f - (pageOffset * 0.045f)
                        scaleX = depthScale
                        scaleY = depthScale
                        alpha = 1f - (pageOffset * 0.25f)
                    }
                    .clickable { onMoreDetails(media, heroTransitionKey) }
            ) {
                AsyncImage(
                    model = media.backdropUrl.ifBlank { media.posterUrl },
                    contentDescription = media.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            translationX = pageOffset * 28f
                        }
                        .lumTvSharedPosterBounds(
                            transitionKey = heroTransitionKey,
                            cornerRadius = 0.dp
                        )
                )

                // Top scrim for brand header & status bar legibility
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(148.dp)
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    ObsidianBlack.copy(alpha = 0.92f),
                                    ObsidianBlack.copy(alpha = 0.48f),
                                    Color.Transparent
                                )
                            )
                        )
                )

                // Dynamic ambient genre mood tint blended cleanly into OLED scrim
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colorStops = arrayOf(
                                    0.0f to Color.Transparent,
                                    0.28f to ambientMoodColor.copy(alpha = 0.12f),
                                    0.58f to ObsidianBlack.copy(alpha = 0.84f),
                                    1.0f to ObsidianBlack
                                )
                            )
                        )
                )

                val releaseYearNum = remember(media.releaseYear) {
                    media.releaseYear.take(4).toIntOrNull() ?: 0
                }
                val dynamicBadgeLabel = remember(releaseYearNum, media.mediaType, media.rating) {
                    when {
                        releaseYearNum >= 2025 && media.mediaType == MediaType.SERIES -> "NEW SERIES · $releaseYearNum"
                        releaseYearNum >= 2025 -> "NEW RELEASE · $releaseYearNum"
                        media.rating >= 8.2 -> "TOP RATED"
                        media.mediaType == MediaType.SERIES -> "TRENDING SERIES"
                        else -> "FEATURED FILM"
                    }
                }

                Column(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(top = 84.dp, start = 20.dp, end = 20.dp, bottom = 18.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Surface(
                            color = ObsidianBlack.copy(alpha = 0.72f),
                            shape = CircleShape,
                            border = BorderStroke(1.dp, ambientMoodColor.copy(alpha = 0.65f))
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 4.5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(ambientMoodColor)
                                )
                                Text(
                                    text = dynamicBadgeLabel,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        letterSpacing = 1.1.sp,
                                        fontWeight = FontWeight.ExtraBold
                                    ),
                                    color = Color.White
                                )
                            }
                        }

                        val strictAudioBadge = remember(media.audioBadge, media.originalLanguage, media.isHindiDubbed) {
                            AudioLanguageResolver.normalizeStrictAudioBadge(
                                rawBadge = media.audioBadge,
                                originalLanguage = media.originalLanguage,
                                isHindiDubbed = media.isHindiDubbed
                            )
                        }
                        val isHindiBadge = strictAudioBadge.contains("Hindi", ignoreCase = true)
                        val showHeroAudioBadge = isHindiBadge ||
                            strictAudioBadge.equals("English", ignoreCase = true) ||
                            strictAudioBadge.contains("Dual", ignoreCase = true)
                        if (showHeroAudioBadge) {
                            Surface(
                                color = if (isHindiBadge) LumGold else ObsidianBlack.copy(alpha = 0.76f),
                                shape = CircleShape,
                                border = if (isHindiBadge) null else BorderStroke(1.dp, Color.White.copy(alpha = 0.22f))
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.GraphicEq,
                                        contentDescription = "Audio track",
                                        tint = if (isHindiBadge) Color.White else LumYellow,
                                        modifier = Modifier.size(11.dp)
                                    )
                                    Text(
                                        text = if (isHindiBadge) "HINDI" else strictAudioBadge.uppercase(),
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontWeight = FontWeight.ExtraBold,
                                            letterSpacing = 0.7.sp
                                        ),
                                        color = Color.White
                                    )
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    Text(
                        text = media.title,
                        style = MaterialTheme.typography.displayMedium.copy(
                            fontSize = 26.sp,
                            lineHeight = 32.sp,
                            fontWeight = FontWeight.ExtraBold
                        ),
                        color = TextPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )

                    Spacer(modifier = Modifier.height(6.dp))

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (media.rating > 0.0) {
                            Icon(
                                imageVector = Icons.Rounded.Star,
                                contentDescription = null,
                                tint = RatingGold,
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = media.formattedRating,
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                color = TextPrimary
                            )
                        }
                        if (media.releaseYear.isNotBlank()) {
                            Text(
                                text = if (media.rating > 0.0) "·  ${media.releaseYear}" else media.releaseYear,
                                style = MaterialTheme.typography.labelLarge,
                                color = TextPrimary.copy(alpha = 0.88f)
                            )
                        }
                        if (media.genres.isNotEmpty()) {
                            Text(
                                text = "·  ${media.genres.take(2).joinToString(", ")}",
                                style = MaterialTheme.typography.labelLarge,
                                color = TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    if (media.overview.isNotBlank()) {
                        Spacer(modifier = Modifier.height(6.dp))

                        Text(
                            text = media.overview,
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary.copy(alpha = 0.9f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Button(
                            onClick = { onWatchNow(media) },
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = LumGold,
                                contentColor = Color.White
                            ),
                            contentPadding = PaddingValues(horizontal = 24.dp, vertical = 12.dp),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("hero_watch_now_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PlayArrow,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Watch Now",
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.ExtraBold)
                            )
                        }

                        Surface(
                            onClick = { onMoreDetails(media, heroTransitionKey) },
                            shape = CircleShape,
                            color = Color.White.copy(alpha = 0.11f),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.18f)),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("hero_more_details_button")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 18.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Info,
                                    contentDescription = null,
                                    tint = TextPrimary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "Details",
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                    color = TextPrimary
                                )
                            }
                        }

                        Spacer(modifier = Modifier.weight(1f))

                        Surface(
                            onClick = { onToggleWatchlist(media) },
                            shape = CircleShape,
                            color = if (saved) LumGold.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.11f),
                            border = BorderStroke(
                                1.dp,
                                if (saved) LumGold else Color.White.copy(alpha = 0.18f)
                            ),
                            modifier = Modifier
                                .size(48.dp)
                                .scale(bookmarkScale)
                                .testTag("hero_watchlist_button")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = if (saved) Icons.Rounded.Bookmark else Icons.Outlined.BookmarkAdd,
                                    contentDescription = if (saved) "Remove from My List" else "Add to My List",
                                    tint = if (saved) LumGold else TextPrimary
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    // Animated accent pager bars
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        repeat(items.size) { index ->
                            val isActive = index == pagerState.currentPage
                            val barWidth by animateDpAsState(
                                targetValue = if (isActive) 26.dp else 10.dp,
                                animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
                                label = "indicator_width"
                            )
                            val barColor by animateColorAsState(
                                targetValue = if (isActive) LumGold else Color.White.copy(alpha = 0.26f),
                                label = "indicator_color"
                            )
                            Box(
                                modifier = Modifier
                                    .height(3.dp)
                                    .width(barWidth)
                                    .clip(CircleShape)
                                    .background(barColor)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun GlassMetaPill(content: @Composable () -> Unit) {
    Surface(
        color = Color.White.copy(alpha = 0.08f),
        shape = CircleShape,
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f))
    ) {
        Box(modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)) {
            content()
        }
    }
}

@Composable
fun MediaSectionRow(
    title: String,
    sectionKey: String = title.lowercase().replace(" ", "_"),
    subtitle: String = "",
    icon: ImageVector? = null,
    items: List<MediaItem>,
    onItemClick: (MediaItem, String) -> Unit,
    onSeeAllClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    if (items.isEmpty()) return

    val reducedMotion = rememberReducedMotion()
    var revealed by remember(sectionKey) { mutableStateOf(reducedMotion) }
    LaunchedEffect(sectionKey, reducedMotion) {
        if (!reducedMotion) revealed = true
    }
    val revealAlpha by animateFloatAsState(
        targetValue = if (revealed) 1f else 0f,
        animationSpec = tween(durationMillis = if (reducedMotion) 0 else 280),
        label = "section_reveal_alpha"
    )
    val revealOffsetY by animateFloatAsState(
        targetValue = if (revealed) 0f else 16f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioLowBouncy, stiffness = Spring.StiffnessMediumLow),
        label = "section_reveal_offset"
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer {
                alpha = revealAlpha
                translationY = revealOffsetY
            }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .width(3.5.dp)
                        .height(20.dp)
                        .clip(CircleShape)
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(PearlWhite, RubyCrimson, DeepBurgundy)
                            )
                        )
                )
                Column {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = (-0.3).sp
                        ),
                        color = PearlWhite
                    )
                    if (subtitle.isNotBlank()) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = PearlescentSilver.copy(alpha = 0.85f)
                        )
                    }
                }
            }
            if (onSeeAllClick != null) {
                Surface(
                    onClick = onSeeAllClick,
                    shape = CircleShape,
                    color = Color.White.copy(alpha = 0.06f),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.10f))
                ) {
                    Row(
                        modifier = Modifier.padding(start = 12.dp, end = 8.dp, top = 5.dp, bottom = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = "See all",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = TextPrimary.copy(alpha = 0.88f)
                        )
                        Icon(
                            imageVector = Icons.Rounded.ChevronRight,
                            contentDescription = null,
                            tint = LumGold,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        val uniqueItems = remember(items) { items.distinctBy { it.mediaKey } }
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(uniqueItems, key = { it.mediaKey }) { media ->
                val transitionKey = "poster_${sectionKey}_${media.mediaKey}"
                PosterCard(
                    media = media,
                    transitionKey = transitionKey,
                    onClick = { onItemClick(media, transitionKey) },
                    modifier = Modifier.width(140.dp)
                )
            }
        }
    }
}

@Composable
fun PosterCard(
    media: MediaItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    transitionKey: String = "poster_${media.mediaKey}",
    showProviderBadge: Boolean = true
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val reducedMotion = rememberReducedMotion()
    val scale by animateFloatAsState(
        targetValue = if (pressed && !reducedMotion) 0.955f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "poster_press_scale"
    )
    val posterBorderColor by animateColorAsState(
        targetValue = if (pressed) RubyCrimson.copy(alpha = 0.82f) else PearlWhite.copy(alpha = 0.14f),
        animationSpec = tween(durationMillis = 160),
        label = "poster_press_border"
    )

    Column(
        modifier = modifier
            .scale(scale)
            .clip(RoundedCornerShape(16.dp))
            .clickable(
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                onClick = onClick
            )
            .testTag("poster_card_${media.mediaKey}")
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .lumTvSharedPosterBounds(
                    transitionKey = transitionKey,
                    cornerRadius = 16.dp
                )
                .clip(RoundedCornerShape(16.dp))
                .background(CardSurface)
                .border(1.dp, posterBorderColor, RoundedCornerShape(16.dp))
        ) {
            val primaryPosterUrl = remember(media.posterUrl, media.backdropUrl, media.imdbId, media.id) {
                val imdbCandidate = media.imdbId?.takeIf { it.startsWith("tt") }
                    ?: media.id.takeIf { it.startsWith("tt") }
                when {
                    media.posterUrl.isNotBlank() -> media.posterUrl
                    media.backdropUrl.isNotBlank() -> media.backdropUrl
                    !imdbCandidate.isNullOrBlank() -> "https://images.metahub.space/poster/medium/$imdbCandidate/img"
                    else -> ""
                }
            }
            var useSecondaryPoster by remember(primaryPosterUrl) { mutableStateOf(false) }
            val secondaryPosterUrl = remember(media.backdropUrl, media.imdbId, media.id, primaryPosterUrl) {
                val imdbCandidate = media.imdbId?.takeIf { it.startsWith("tt") }
                    ?: media.id.takeIf { it.startsWith("tt") }
                val metahubUrl = imdbCandidate?.let { "https://images.metahub.space/poster/medium/$it/img" }.orEmpty()
                when {
                    metahubUrl.isNotBlank() && metahubUrl != primaryPosterUrl -> metahubUrl
                    media.backdropUrl.isNotBlank() && media.backdropUrl != primaryPosterUrl -> media.backdropUrl
                    else -> primaryPosterUrl
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                ElevatedSurface,
                                DeepSurface,
                                ObsidianBlack
                            )
                        )
                    ),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(horizontal = 12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Movie,
                        contentDescription = null,
                        tint = LumGold.copy(alpha = 0.35f),
                        modifier = Modifier.size(30.dp)
                    )
                    Text(
                        text = media.title,
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = TextSecondary.copy(alpha = 0.55f),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            AsyncImage(
                model = ImageRequest.Builder(LocalContext.current)
                    .data(if (useSecondaryPoster) secondaryPosterUrl else primaryPosterUrl)
                    .size(360, 540)
                    .precision(coil.size.Precision.INEXACT)
                    .allowRgb565(true)
                    .crossfade(180)
                    .build(),
                onError = {
                    if (!useSecondaryPoster && secondaryPosterUrl != primaryPosterUrl) {
                        useSecondaryPoster = true
                    }
                },
                contentDescription = media.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )

            // Clean cinema depth vignette
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colorStops = arrayOf(
                                0.0f to ObsidianBlack.copy(alpha = 0.18f),
                                0.25f to Color.Transparent,
                                0.72f to Color.Transparent,
                                1.0f to ObsidianBlack.copy(alpha = 0.48f)
                            )
                        )
                    )
            )

            // Only show a top-left audio badge when it is a meaningful highlight (e.g. HINDI / DUAL),
            // never spam "Original Audio" across every single poster card.
            val strictPosterBadge = remember(media.audioBadge, media.originalLanguage, media.isHindiDubbed) {
                AudioLanguageResolver.normalizeStrictAudioBadge(
                    rawBadge = media.audioBadge,
                    originalLanguage = media.originalLanguage,
                    isHindiDubbed = media.isHindiDubbed
                )
            }
            val isHindiPosterBadge = strictPosterBadge.contains("Hindi", ignoreCase = true)
            val isDualPosterBadge = strictPosterBadge.contains("Dual", ignoreCase = true)
            if (isHindiPosterBadge || isDualPosterBadge) {
                Surface(
                    color = LumGold.copy(alpha = 0.92f),
                    shape = RoundedCornerShape(7.dp),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(8.dp)
                ) {
                    Text(
                        text = if (isDualPosterBadge) "DUAL" else "HINDI",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 9.sp,
                            letterSpacing = 0.6.sp
                        ),
                        color = Color.White,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.5.dp)
                    )
                }
            }

            if (media.rating > 0.0) {
                Surface(
                    color = ObsidianBlack.copy(alpha = 0.78f),
                    shape = RoundedCornerShape(7.dp),
                    border = BorderStroke(0.5.dp, Color.White.copy(alpha = 0.16f)),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Star,
                            contentDescription = null,
                            tint = RatingGold,
                            modifier = Modifier.size(10.5.dp)
                        )
                        Text(
                            text = media.formattedRating,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = FontWeight.Bold,
                                fontSize = 10.sp
                            ),
                            color = TextPrimary
                        )
                    }
                }
            }

            if (showProviderBadge && media.sourceProviderName.isNotBlank()) {
                Surface(
                    color = ObsidianBlack.copy(alpha = 0.82f),
                    shape = RoundedCornerShape(7.dp),
                    border = BorderStroke(0.5.dp, Color.White.copy(alpha = 0.18f)),
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(8.dp)
                ) {
                    Text(
                        text = media.sourceProviderName,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.Bold,
                            fontSize = 9.sp
                        ),
                        color = LumYellow,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }

            // Available resolution badge (480p | 720p | 1080p)
            Surface(
                color = ObsidianBlack.copy(alpha = 0.85f),
                shape = RoundedCornerShape(7.dp),
                border = BorderStroke(0.5.dp, LumGold.copy(alpha = 0.4f)),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(8.dp)
            ) {
                Text(
                    text = "480p | 720p | 1080p",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = FontWeight.Bold,
                        fontSize = 8.5.sp
                    ),
                    color = LumGold,
                    maxLines = 1,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = media.title,
            style = MaterialTheme.typography.titleSmall.copy(
                fontWeight = FontWeight.Bold,
                fontSize = 13.5.sp,
                letterSpacing = (-0.15).sp
            ),
            color = PearlWhite,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )

        Spacer(modifier = Modifier.height(2.dp))

        Text(
            text = media.subtitleMeta,
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp),
            color = PearlescentSilver.copy(alpha = 0.80f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun ContinueWatchingCard(
    item: WatchHistoryItem,
    onResumeClick: () -> Unit,
    onRemoveClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val reducedMotion = rememberReducedMotion()
    val scale by animateFloatAsState(
        targetValue = if (pressed && !reducedMotion) 0.96f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "continue_press_scale"
    )

    Column(
        modifier = modifier
            .width(232.dp)
            .scale(scale)
            .clip(RoundedCornerShape(14.dp))
            .background(CardSurface)
            .border(1.dp, SubtleBorder.copy(alpha = 0.7f), RoundedCornerShape(14.dp))
            .clickable(
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                onClick = onResumeClick
            )
            .testTag("continue_card_${item.id}")
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .background(ElevatedSurface)
        ) {
            AsyncImage(
                model = item.backdropUrl.ifBlank { item.posterUrl },
                contentDescription = item.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(ObsidianBlack.copy(alpha = 0.34f))
            )

            Surface(
                color = LumGold,
                shape = CircleShape,
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(44.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = "Resume ${item.title}",
                        tint = Color.White,
                        modifier = Modifier.size(26.dp)
                    )
                }
            }

            IconButton(
                onClick = onRemoveClick,
                modifier = Modifier.align(Alignment.TopEnd)
            ) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(ObsidianBlack.copy(alpha = 0.68f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Remove ${item.title}",
                        tint = Color.White,
                        modifier = Modifier.size(15.dp)
                    )
                }
            }

            LinearProgressIndicator(
                progress = { item.progressFraction.coerceAtLeast(0.04f) },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(3.5.dp),
                color = LumGold,
                trackColor = Color.White.copy(alpha = 0.2f)
            )
        }

        Column(modifier = Modifier.padding(10.dp)) {
            Text(
                text = item.title,
                style = MaterialTheme.typography.titleSmall,
                color = TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            val subtitle = buildString {
                if (item.seasonNumber > 0 && item.episodeNumber > 0) {
                    append("S${item.seasonNumber} E${item.episodeNumber}")
                    if (item.remainingMinutes > 0) append(" · ")
                }
                if (item.remainingMinutes > 0) {
                    append("${item.remainingMinutes}m left")
                } else {
                    append("Resume")
                }
            }
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}


fun formatFriendlyErrorMessage(raw: String?): String {
    val msg = raw?.trim().orEmpty()
    if (msg.isBlank()) return "Content or server is temporarily unavailable. Please try again."
    val lower = msg.lowercase()
    return when {
        "unknownhost" in lower || "unable to resolve host" in lower || "no address associated" in lower ->
            "No internet connection. Check your network and try again."
        "timeout" in lower || "timed out" in lower ->
            "Server took too long to respond. Please retry in a moment."
        "connectexception" in lower || "failed to connect" in lower || "connection refused" in lower ->
            "Could not reach the streaming server right now."
        "ssl" in lower || "cert" in lower ->
            "Secure connection interrupted. Please check your network and retry."
        "http 404" in lower || "not found" in lower ->
            "This content is currently unavailable."
        "http 5" in lower || "502" in lower || "503" in lower || "500" in lower ->
            "Streaming server is temporarily busy. Please try again shortly."
        else -> msg
    }
}

@Composable
fun LumTvErrorCard(
    message: String,
    onRetry: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val displayMessage = remember(message) { formatFriendlyErrorMessage(message) }
    Surface(
        color = CardSurface,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, SubtleBorder),
        modifier = modifier
            .fillMaxWidth()
            .padding(20.dp)
    ) {
        Column(
            modifier = Modifier.padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                imageVector = Icons.Rounded.ErrorOutline,
                contentDescription = null,
                tint = LumGold,
                modifier = Modifier.size(38.dp)
            )
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = "Something Went Wrong",
                style = MaterialTheme.typography.titleLarge,
                color = TextPrimary
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = displayMessage,
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary
            )
            if (onRetry != null) {
                Spacer(modifier = Modifier.height(16.dp))
                Button(
                    onClick = onRetry,
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = LumGold,
                        contentColor = Color.White
                    ),
                    modifier = Modifier.testTag("error_retry_button")
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Retry", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

