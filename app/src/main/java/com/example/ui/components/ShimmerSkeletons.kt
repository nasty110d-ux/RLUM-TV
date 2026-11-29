package com.example.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.ui.theme.CardSurface
import com.example.ui.theme.ElevatedSurface
import com.example.ui.theme.LumGold
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.SubtleBorder

@Composable
fun rememberLumShimmerBrush(): Brush {
    val reducedMotion = rememberReducedMotion()
    if (reducedMotion) {
        return Brush.linearGradient(
            colors = listOf(
                CardSurface,
                ElevatedSurface.copy(alpha = 0.85f),
                CardSurface
            )
        )
    }

    val transition = rememberInfiniteTransition(label = "lum_shimmer_transition")
    val translateAnim by transition.animateFloat(
        initialValue = -320f,
        targetValue = 1360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1150, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "lum_shimmer_translate"
    )

    val shimmerColors = listOf(
        CardSurface.copy(alpha = 0.94f),
        ElevatedSurface.copy(alpha = 0.98f),
        LumGold.copy(alpha = 0.16f),
        ElevatedSurface.copy(alpha = 0.98f),
        CardSurface.copy(alpha = 0.94f)
    )

    return Brush.linearGradient(
        colors = shimmerColors,
        start = Offset(x = translateAnim - 420f, y = translateAnim - 420f),
        end = Offset(x = translateAnim, y = translateAnim)
    )
}

@Composable
fun ShimmerBlock(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(6.dp),
    brush: Brush = rememberLumShimmerBrush()
) {
    Box(
        modifier = modifier
            .clip(shape)
            .background(brush)
    )
}

@Composable
fun ShimmerPosterCardSkeleton(
    modifier: Modifier = Modifier,
    brush: Brush = rememberLumShimmerBrush()
) {
    val highlightBrush = Brush.linearGradient(
        colors = listOf(
            ObsidianBlack.copy(alpha = 0.55f),
            ElevatedSurface.copy(alpha = 0.65f)
        )
    )

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .testTag("shimmer_poster_card")
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .clip(RoundedCornerShape(16.dp))
                .background(brush)
                .border(1.dp, SubtleBorder.copy(alpha = 0.6f), RoundedCornerShape(16.dp))
        ) {
            // Top-left audio badge placeholder
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(7.dp)
                    .width(38.dp)
                    .height(17.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(highlightBrush)
            )
            // Top-right rating badge placeholder
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(7.dp)
                    .width(40.dp)
                    .height(16.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(highlightBrush)
            )
        }

        Spacer(modifier = Modifier.height(7.dp))

        ShimmerBlock(
            modifier = Modifier
                .fillMaxWidth(0.82f)
                .height(14.dp),
            shape = RoundedCornerShape(4.dp),
            brush = brush
        )

        Spacer(modifier = Modifier.height(4.dp))

        ShimmerBlock(
            modifier = Modifier
                .fillMaxWidth(0.54f)
                .height(11.dp),
            shape = RoundedCornerShape(4.dp),
            brush = brush
        )
    }
}

@Composable
fun ShimmerCatalogGridSkeleton(
    itemCount: Int = 12,
    modifier: Modifier = Modifier
) {
    val brush = rememberLumShimmerBrush()
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 114.dp),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 28.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
        userScrollEnabled = false,
        modifier = modifier
            .fillMaxSize()
            .testTag("shimmer_catalog_grid")
    ) {
        items(itemCount, key = { "shimmer_grid_item_$it" }) {
            ShimmerPosterCardSkeleton(brush = brush)
        }
    }
}

@Composable
fun ShimmerHomeSkeleton(modifier: Modifier = Modifier) {
    val brush = rememberLumShimmerBrush()

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(ObsidianBlack)
            .testTag("shimmer_home_skeleton")
    ) {
        // 1. Featured Hero Carousel Skeleton
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(440.dp)
                .background(brush)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                ObsidianBlack.copy(alpha = 0.35f),
                                Color.Transparent,
                                ObsidianBlack.copy(alpha = 0.85f),
                                ObsidianBlack
                            )
                        )
                    )
            )

            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 22.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ShimmerBlock(
                        modifier = Modifier
                            .width(68.dp)
                            .height(20.dp),
                        shape = RoundedCornerShape(6.dp),
                        brush = brush
                    )
                    ShimmerBlock(
                        modifier = Modifier
                            .width(52.dp)
                            .height(20.dp),
                        shape = RoundedCornerShape(6.dp),
                        brush = brush
                    )
                    ShimmerBlock(
                        modifier = Modifier
                            .width(46.dp)
                            .height(20.dp),
                        shape = RoundedCornerShape(6.dp),
                        brush = brush
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                ShimmerBlock(
                    modifier = Modifier
                        .fillMaxWidth(0.72f)
                        .height(30.dp),
                    shape = RoundedCornerShape(8.dp),
                    brush = brush
                )

                Spacer(modifier = Modifier.height(8.dp))

                ShimmerBlock(
                    modifier = Modifier
                        .fillMaxWidth(0.88f)
                        .height(13.dp),
                    shape = RoundedCornerShape(4.dp),
                    brush = brush
                )
                Spacer(modifier = Modifier.height(5.dp))
                ShimmerBlock(
                    modifier = Modifier
                        .fillMaxWidth(0.62f)
                        .height(13.dp),
                    shape = RoundedCornerShape(4.dp),
                    brush = brush
                )

                Spacer(modifier = Modifier.height(16.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    ShimmerBlock(
                        modifier = Modifier
                            .width(146.dp)
                            .height(48.dp)
                            .border(1.dp, LumGold.copy(alpha = 0.25f), CircleShape),
                        shape = CircleShape,
                        brush = brush
                    )
                    ShimmerBlock(
                        modifier = Modifier
                            .width(114.dp)
                            .height(48.dp),
                        shape = CircleShape,
                        brush = brush
                    )
                    Spacer(modifier = Modifier.weight(1f))
                    ShimmerBlock(
                        modifier = Modifier.size(48.dp),
                        shape = CircleShape,
                        brush = brush
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    ShimmerBlock(
                        modifier = Modifier
                            .width(28.dp)
                            .height(3.dp),
                        shape = CircleShape,
                        brush = brush
                    )
                    repeat(4) {
                        ShimmerBlock(
                            modifier = Modifier
                                .width(12.dp)
                                .height(3.dp),
                            shape = CircleShape,
                            brush = brush
                        )
                    }
                }
            }
        }

        // 2. Category Quick Pills Skeleton
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf(92.dp, 84.dp, 96.dp, 78.dp, 88.dp).forEach { pillWidth ->
                ShimmerBlock(
                    modifier = Modifier
                        .width(pillWidth)
                        .height(34.dp),
                    shape = CircleShape,
                    brush = brush
                )
            }
        }

        // 3. Discovery Rails Skeleton (Movies & Series horizontal carousels)
        repeat(2) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ShimmerBlock(
                        modifier = Modifier.size(20.dp),
                        shape = CircleShape,
                        brush = brush
                    )
                    ShimmerBlock(
                        modifier = Modifier
                            .width(156.dp)
                            .height(20.dp),
                        shape = RoundedCornerShape(6.dp),
                        brush = brush
                    )
                }
                ShimmerBlock(
                    modifier = Modifier
                        .width(48.dp)
                        .height(14.dp),
                    shape = RoundedCornerShape(4.dp),
                    brush = brush
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier.padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                repeat(4) {
                    ShimmerPosterCardSkeleton(
                        modifier = Modifier.width(136.dp),
                        brush = brush
                    )
                }
            }

            Spacer(modifier = Modifier.height(22.dp))
        }
    }
}

@Composable
fun ShimmerSearchHintsSkeleton(
    rowCount: Int = 4,
    modifier: Modifier = Modifier
) {
    val brush = rememberLumShimmerBrush()
    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("shimmer_search_hints")
    ) {
        repeat(rowCount) { idx ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                ShimmerBlock(
                    modifier = Modifier.size(width = 40.dp, height = 56.dp),
                    shape = RoundedCornerShape(7.dp),
                    brush = brush
                )
                Column(modifier = Modifier.weight(1f)) {
                    ShimmerBlock(
                        modifier = Modifier
                            .fillMaxWidth(0.68f)
                            .height(14.dp),
                        shape = RoundedCornerShape(4.dp),
                        brush = brush
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    ShimmerBlock(
                        modifier = Modifier
                            .fillMaxWidth(0.45f)
                            .height(11.dp),
                        shape = RoundedCornerShape(4.dp),
                        brush = brush
                    )
                }
                ShimmerBlock(
                    modifier = Modifier.size(20.dp),
                    shape = CircleShape,
                    brush = brush
                )
            }
            if (idx < rowCount - 1) {
                HorizontalDivider(
                    color = SubtleBorder.copy(alpha = 0.4f),
                    modifier = Modifier.padding(horizontal = 12.dp)
                )
            }
        }
    }
}

@Composable
fun ShimmerHistoryListSkeleton(
    rowCount: Int = 5,
    modifier: Modifier = Modifier
) {
    val brush = rememberLumShimmerBrush()
    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        userScrollEnabled = false,
        modifier = modifier
            .fillMaxSize()
            .testTag("shimmer_history_list")
    ) {
        items(rowCount, key = { "shimmer_history_$it" }) {
            Surface(
                color = CardSurface,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, SubtleBorder)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    ShimmerBlock(
                        modifier = Modifier
                            .width(120.dp)
                            .aspectRatio(16f / 9f),
                        shape = RoundedCornerShape(10.dp),
                        brush = brush
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        ShimmerBlock(
                            modifier = Modifier
                                .fillMaxWidth(0.75f)
                                .height(15.dp),
                            shape = RoundedCornerShape(4.dp),
                            brush = brush
                        )
                        Spacer(modifier = Modifier.height(7.dp))
                        ShimmerBlock(
                            modifier = Modifier
                                .fillMaxWidth(0.48f)
                                .height(12.dp),
                            shape = RoundedCornerShape(4.dp),
                            brush = brush
                        )
                    }
                    ShimmerBlock(
                        modifier = Modifier.size(30.dp),
                        shape = CircleShape,
                        brush = brush
                    )
                }
            }
        }
    }
}

@Composable
fun ShimmerDetailsDiscoverySkeleton(
    isSeries: Boolean = false,
    modifier: Modifier = Modifier
) {
    val brush = rememberLumShimmerBrush()
    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("shimmer_details_discovery")
    ) {
        Spacer(modifier = Modifier.height(18.dp))

        // Cast & Crew Header Skeleton
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ShimmerBlock(
                    modifier = Modifier.size(22.dp),
                    shape = CircleShape,
                    brush = brush
                )
                ShimmerBlock(
                    modifier = Modifier
                        .width(128.dp)
                        .height(20.dp),
                    shape = RoundedCornerShape(6.dp),
                    brush = brush
                )
            }
            ShimmerBlock(
                modifier = Modifier
                    .width(56.dp)
                    .height(14.dp),
                shape = RoundedCornerShape(4.dp),
                brush = brush
            )
        }

        Spacer(modifier = Modifier.height(12.dp))

        // Cast Portraits Row Skeleton
        LazyRow(
            contentPadding = PaddingValues(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            userScrollEnabled = false
        ) {
            items(5) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = CardSurface,
                    border = BorderStroke(1.dp, SubtleBorder),
                    modifier = Modifier.width(104.dp)
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp)
                    ) {
                        ShimmerBlock(
                            modifier = Modifier.size(76.dp),
                            shape = CircleShape,
                            brush = brush
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        ShimmerBlock(
                            modifier = Modifier
                                .width(72.dp)
                                .height(12.dp),
                            shape = RoundedCornerShape(4.dp),
                            brush = brush
                        )
                        Spacer(modifier = Modifier.height(5.dp))
                        ShimmerBlock(
                            modifier = Modifier
                                .width(50.dp)
                                .height(10.dp),
                            shape = RoundedCornerShape(4.dp),
                            brush = brush
                        )
                    }
                }
            }
        }

        // Episodes List Skeleton for Series
        if (isSeries) {
            Spacer(modifier = Modifier.height(24.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                ShimmerBlock(
                    modifier = Modifier
                        .width(120.dp)
                        .height(20.dp),
                    shape = RoundedCornerShape(6.dp),
                    brush = brush
                )
                ShimmerBlock(
                    modifier = Modifier
                        .width(68.dp)
                        .height(14.dp),
                    shape = RoundedCornerShape(4.dp),
                    brush = brush
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                repeat(3) {
                    ShimmerBlock(
                        modifier = Modifier
                            .width(86.dp)
                            .height(34.dp),
                        shape = CircleShape,
                        brush = brush
                    )
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
            repeat(3) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = CardSurface,
                    border = BorderStroke(1.dp, SubtleBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 5.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        ShimmerBlock(
                            modifier = Modifier
                                .width(124.dp)
                                .aspectRatio(16f / 9f),
                            shape = RoundedCornerShape(10.dp),
                            brush = brush
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            ShimmerBlock(
                                modifier = Modifier
                                    .fillMaxWidth(0.75f)
                                    .height(14.dp),
                                shape = RoundedCornerShape(4.dp),
                                brush = brush
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            ShimmerBlock(
                                modifier = Modifier
                                    .fillMaxWidth(0.92f)
                                    .height(11.dp),
                                shape = RoundedCornerShape(4.dp),
                                brush = brush
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            ShimmerBlock(
                                modifier = Modifier
                                    .fillMaxWidth(0.55f)
                                    .height(11.dp),
                                shape = RoundedCornerShape(4.dp),
                                brush = brush
                            )
                        }
                    }
                }
            }
        }

        // "More Like This" Movie / Series Discovery Rail Skeleton
        Spacer(modifier = Modifier.height(26.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ShimmerBlock(
                modifier = Modifier.size(20.dp),
                shape = CircleShape,
                brush = brush
            )
            ShimmerBlock(
                modifier = Modifier
                    .width(148.dp)
                    .height(20.dp),
                shape = RoundedCornerShape(6.dp),
                brush = brush
            )
        }
        Spacer(modifier = Modifier.height(12.dp))
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            userScrollEnabled = false
        ) {
            items(4) {
                ShimmerPosterCardSkeleton(
                    modifier = Modifier.width(136.dp),
                    brush = brush
                )
            }
        }
    }
}

@Composable
fun ShimmerDownloadListSkeleton(
    rowCount: Int = 4,
    modifier: Modifier = Modifier
) {
    val brush = rememberLumShimmerBrush()
    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        userScrollEnabled = false,
        modifier = modifier
            .fillMaxSize()
            .testTag("shimmer_download_list")
    ) {
        items(rowCount, key = { "shimmer_dl_$it" }) {
            Surface(
                color = CardSurface,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, SubtleBorder)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    ShimmerBlock(
                        modifier = Modifier
                            .width(64.dp)
                            .aspectRatio(2f / 3f),
                        shape = RoundedCornerShape(10.dp),
                        brush = brush
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        ShimmerBlock(
                            modifier = Modifier
                                .fillMaxWidth(0.72f)
                                .height(15.dp),
                            shape = RoundedCornerShape(4.dp),
                            brush = brush
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            ShimmerBlock(
                                modifier = Modifier
                                    .width(44.dp)
                                    .height(18.dp),
                                shape = RoundedCornerShape(6.dp),
                                brush = brush
                            )
                            ShimmerBlock(
                                modifier = Modifier
                                    .width(56.dp)
                                    .height(18.dp),
                                shape = RoundedCornerShape(6.dp),
                                brush = brush
                            )
                        }
                        ShimmerBlock(
                            modifier = Modifier
                                .fillMaxWidth(0.45f)
                                .height(11.dp),
                            shape = RoundedCornerShape(4.dp),
                            brush = brush
                        )
                    }
                    ShimmerBlock(
                        modifier = Modifier.size(32.dp),
                        shape = CircleShape,
                        brush = brush
                    )
                }
            }
        }
    }
}
