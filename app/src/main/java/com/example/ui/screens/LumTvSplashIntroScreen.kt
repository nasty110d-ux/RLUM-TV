package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.components.LumTvAppIconBadge
import com.example.ui.components.rememberReducedMotion
import com.example.ui.theme.LumGold
import com.example.ui.theme.LumYellow
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.RatingGold
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import kotlinx.coroutines.delay

/**
 * Luxury-Cinema OTT Opening Splash Screen:
 * - Features the authentic LUMTV 3D geometric crimson-and-white app icon
 * - Seamless Obsidian-Black (#0B0B0F) continuity from Android's splash window
 * - Soft ambient crimson & cinema-gold spotlight + architectural LUMTV wordmark
 * - Crisp hairline divider, tagline, and silky progress sweep
 */
@Composable
fun LumTvSplashIntroScreen(
    modifier: Modifier = Modifier
) {
    val reducedMotion = rememberReducedMotion()
    var revealEmblem by remember { mutableStateOf(reducedMotion) }
    var revealWordmark by remember { mutableStateOf(reducedMotion) }
    var revealTagline by remember { mutableStateOf(reducedMotion) }

    LaunchedEffect(reducedMotion) {
        if (reducedMotion) return@LaunchedEffect
        delay(35L)
        revealEmblem = true
        delay(150L)
        revealWordmark = true
        delay(160L)
        revealTagline = true
    }

    val emblemAlpha by animateFloatAsState(
        targetValue = if (revealEmblem) 1f else 0f,
        animationSpec = tween(durationMillis = if (reducedMotion) 0 else 460, easing = FastOutSlowInEasing),
        label = "ott_emblem_alpha"
    )
    val emblemScale by animateFloatAsState(
        targetValue = if (revealEmblem) 1f else 0.92f,
        animationSpec = tween(durationMillis = if (reducedMotion) 0 else 500, easing = FastOutSlowInEasing),
        label = "ott_emblem_scale"
    )
    val hairlineFraction by animateFloatAsState(
        targetValue = if (revealTagline) 1f else 0f,
        animationSpec = tween(durationMillis = if (reducedMotion) 0 else 500, easing = FastOutSlowInEasing),
        label = "ott_hairline_fraction"
    )

    val shimmerTransition = rememberInfiniteTransition(label = "ott_shimmer_line")
    val lineSweep by shimmerTransition.animateFloat(
        initialValue = -0.35f,
        targetValue = 1.35f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1500, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "ott_line_sweep"
    )

    val crimsonAccent = LumYellow
    val cinemaGold = RatingGold
    val warmIvory = TextPrimary

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(ObsidianBlack)
            .testTag("lumtv_splash_intro_screen"),
        contentAlignment = Alignment.Center
    ) {
        // Ambient theatre spotlight matched to the 3D crimson & white app icon
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(
                        Color(0xFF140C10),
                        ObsidianBlack,
                        Color(0xFF07070A)
                    )
                )
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        crimsonAccent.copy(alpha = 0.16f),
                        LumGold.copy(alpha = 0.06f),
                        Color.Transparent
                    ),
                    center = Offset(w * 0.5f, h * 0.38f),
                    radius = w * 0.74f
                ),
                center = Offset(w * 0.5f, h * 0.38f),
                radius = w * 0.74f
            )
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 32.dp)
        ) {
            // Centerpiece current LUMTV App Icon Crest with soft halo ring
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .graphicsLayer {
                        alpha = emblemAlpha
                        scaleX = emblemScale
                        scaleY = emblemScale
                    }
            ) {
                Box(
                    modifier = Modifier
                        .size(116.dp)
                        .clip(RoundedCornerShape(34.dp))
                        .background(
                            Brush.radialGradient(
                                colors = listOf(
                                    crimsonAccent.copy(alpha = 0.22f),
                                    Color.Transparent
                                )
                            )
                        )
                        .border(
                            width = 1.dp,
                            brush = Brush.linearGradient(
                                colors = listOf(
                                    crimsonAccent.copy(alpha = 0.45f),
                                    Color.White.copy(alpha = 0.14f),
                                    cinemaGold.copy(alpha = 0.28f)
                                )
                            ),
                            shape = RoundedCornerShape(34.dp)
                        )
                )

                LumTvAppIconBadge(
                    size = 92.dp,
                    cornerRadius = 26.dp,
                    borderWidth = 1.5.dp,
                    contentDescription = "LUMTV Logo",
                    modifier = Modifier.shadow(
                        elevation = 24.dp,
                        shape = RoundedCornerShape(26.dp),
                        ambientColor = crimsonAccent,
                        spotColor = crimsonAccent
                    )
                )
            }

            Spacer(modifier = Modifier.height(26.dp))

            // Architectural OTT Wordmark
            AnimatedVisibility(
                visible = revealWordmark,
                enter = fadeIn(tween(if (reducedMotion) 0 else 420)) +
                    slideInVertically(
                        animationSpec = tween(if (reducedMotion) 0 else 420, easing = FastOutSlowInEasing),
                        initialOffsetY = { 14 }
                    )
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "LUM",
                        style = MaterialTheme.typography.displayLarge.copy(
                            fontSize = 38.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 6.sp
                        ),
                        color = warmIvory
                    )
                    Text(
                        text = "TV",
                        style = MaterialTheme.typography.displayLarge.copy(
                            fontSize = 38.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 6.sp
                        ),
                        color = crimsonAccent
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Expanding hairline divider
            Box(
                modifier = Modifier
                    .width((168f * hairlineFraction).dp)
                    .height(1.dp)
                    .background(
                        Brush.horizontalGradient(
                            colors = listOf(
                                Color.Transparent,
                                crimsonAccent.copy(alpha = 0.65f),
                                cinemaGold.copy(alpha = 0.45f),
                                Color.Transparent
                            )
                        )
                    )
            )

            Spacer(modifier = Modifier.height(14.dp))

            // Subtitle tagline
            AnimatedVisibility(
                visible = revealTagline,
                enter = fadeIn(tween(if (reducedMotion) 0 else 400))
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "CINEMA WITHOUT LIMITS",
                        style = MaterialTheme.typography.labelLarge.copy(
                            letterSpacing = 3.2.sp,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 11.sp
                        ),
                        color = TextSecondary,
                        textAlign = TextAlign.Center
                    )

                    Spacer(modifier = Modifier.height(28.dp))

                    // Silky minimalist 2dp studio loading rail
                    Box(
                        modifier = Modifier
                            .width(126.dp)
                            .height(2.5.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.08f))
                    ) {
                        val sweepOffset = if (reducedMotion) 0.35f else lineSweep
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .alpha(0.95f)
                                .background(
                                    Brush.horizontalGradient(
                                        colorStops = arrayOf(
                                            (sweepOffset - 0.25f).coerceIn(0f, 1f) to Color.Transparent,
                                            sweepOffset.coerceIn(0f, 1f) to crimsonAccent.copy(alpha = 0.92f),
                                            (sweepOffset + 0.25f).coerceIn(0f, 1f) to Color.Transparent
                                        )
                                    )
                                )
                        )
                    }
                }
            }
        }
    }
}
