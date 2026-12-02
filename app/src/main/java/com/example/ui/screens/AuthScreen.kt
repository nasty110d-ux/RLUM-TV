package com.example.ui.screens

import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.credentials.CredentialManager
import com.example.R
import com.example.data.firebase.onGoogleSignInClicked
import com.example.model.GuestAvatars
import com.example.ui.components.LumTvAppIconBadge
import com.example.ui.components.rememberReducedMotion
import com.example.ui.theme.CardSurface
import com.example.ui.theme.DeepSurface
import com.example.ui.theme.ErrorCrimson
import com.example.ui.theme.LumAmber
import com.example.ui.theme.LumCopper
import com.example.ui.theme.LumGold
import com.example.ui.theme.LumYellow
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.SubtleBorder
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import kotlinx.coroutines.delay
import kotlin.math.cos
import kotlin.math.sin

private data class AmbientParticle(
    val xFraction: Float,
    val yFraction: Float,
    val radiusDp: Float,
    val speed: Float,
    val phase: Float,
    val isWarmGold: Boolean
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AuthScreen(
    guestAvatarId: String = "cyber_fox",
    onGoogleAuthSuccess: () -> Unit,
    onContinueAsGuest: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }
    val reducedMotion = rememberReducedMotion()

    var isSigningIn by remember { mutableStateOf(false) }
    var isEnteringGuest by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var showLegalSheet by remember { mutableStateOf(false) }

    // Staggered Cinematic Opening Sequence
    var stageBackground by remember { mutableStateOf(reducedMotion) }
    var stagePosters by remember { mutableStateOf(reducedMotion) }
    var stageLogo by remember { mutableStateOf(reducedMotion) }
    var stageTagline by remember { mutableStateOf(reducedMotion) }
    var stageActions by remember { mutableStateOf(reducedMotion) }

    LaunchedEffect(reducedMotion) {
        if (reducedMotion) return@LaunchedEffect
        stageBackground = true
        delay(200L)
        stagePosters = true
        delay(240L)
        stageLogo = true
        delay(280L)
        stageTagline = true
        delay(260L)
        stageActions = true
    }

    // Continuous calm ambient motion (zero GPU strain; paused when reduced motion is enabled)
    val infinite = rememberInfiniteTransition(label = "lumtv_cinema_ambient")
    val auroraPhase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * Math.PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 12000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "aurora_phase"
    )
    val posterDrift by infinite.animateFloat(
        initialValue = -1f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 4600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "poster_drift"
    )
    val logoBreathScale by infinite.animateFloat(
        initialValue = 0.96f,
        targetValue = 1.09f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 3200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "logo_breath_scale"
    )
    val logoGlowAlpha by infinite.animateFloat(
        initialValue = 0.22f,
        targetValue = 0.48f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 3200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "logo_glow_alpha"
    )
    val shimmerSweep by infinite.animateFloat(
        initialValue = -0.35f,
        targetValue = 1.35f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2300, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "title_shimmer_sweep"
    )
    val sonarProgress by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "logo_sonar_pulse"
    )

    val bgAlpha by animateFloatAsState(
        targetValue = if (stageBackground) 1f else 0f,
        animationSpec = tween(durationMillis = if (reducedMotion) 0 else 700),
        label = "bg_fade"
    )

    val particles = remember {
        listOf(
            AmbientParticle(0.14f, 0.16f, 2.2f, 1.0f, 0.2f, true),
            AmbientParticle(0.84f, 0.12f, 2.8f, 0.8f, 1.4f, false),
            AmbientParticle(0.26f, 0.34f, 1.8f, 1.2f, 2.3f, true),
            AmbientParticle(0.76f, 0.30f, 2.0f, 0.9f, 3.1f, true),
            AmbientParticle(0.10f, 0.54f, 2.5f, 1.1f, 4.0f, false),
            AmbientParticle(0.90f, 0.48f, 1.9f, 0.7f, 0.9f, true),
            AmbientParticle(0.45f, 0.22f, 1.6f, 1.3f, 2.8f, false),
            AmbientParticle(0.62f, 0.44f, 2.1f, 0.95f, 5.1f, true),
            AmbientParticle(0.22f, 0.72f, 1.8f, 0.85f, 1.8f, true),
            AmbientParticle(0.80f, 0.68f, 2.3f, 1.05f, 3.7f, false),
            AmbientParticle(0.50f, 0.60f, 1.5f, 1.15f, 4.6f, true),
            AmbientParticle(0.35f, 0.10f, 2.4f, 0.75f, 5.8f, false)
        )
    }

    val guestPreset = remember(guestAvatarId) { GuestAvatars.byId(guestAvatarId) }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(ObsidianBlack)
    ) {
        val screenWidth = maxWidth
        val screenHeight = maxHeight
        val isCompactHeight = screenHeight < 700.dp

        // Layer 1: Warm Golden-Amber-Copper Aurora Gradient on Pure Obsidian Black
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .alpha(bgAlpha)
        ) {
            val w = size.width
            val h = size.height
            val phase = if (reducedMotion) 0f else auroraPhase

            // Deep velvet obsidian-burgundy base gradient
            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(
                        Color(0xFF1A0910),
                        ObsidianBlack,
                        Color(0xFF0E070A)
                    )
                )
            )

            // Primary orbiting Golden Spotlight Aurora (top-left to center)
            val goldCenter = Offset(
                x = w * (0.28f + 0.14f * cos(phase)),
                y = h * (0.20f + 0.05f * sin(phase))
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        LumGold.copy(alpha = 0.26f),
                        LumAmber.copy(alpha = 0.10f),
                        Color.Transparent
                    ),
                    center = goldCenter,
                    radius = w * 0.82f
                ),
                radius = w * 0.82f,
                center = goldCenter
            )

            // Secondary Sunset Copper / Warm Amber Aurora (top-right)
            val copperCenter = Offset(
                x = w * (0.80f - 0.12f * sin(phase)),
                y = h * (0.34f + 0.06f * cos(phase))
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        LumCopper.copy(alpha = 0.20f),
                        LumYellow.copy(alpha = 0.07f),
                        Color.Transparent
                    ),
                    center = copperCenter,
                    radius = w * 0.72f
                ),
                radius = w * 0.72f,
                center = copperCenter
            )

            // Subtle lower warm champagne rim light behind buttons
            val bottomGlow = Offset(
                x = w * (0.50f + 0.10f * cos(phase * 0.7f)),
                y = h * 0.88f
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        LumGold.copy(alpha = 0.12f),
                        Color.Transparent
                    ),
                    center = bottomGlow,
                    radius = w * 0.68f
                ),
                radius = w * 0.68f,
                center = bottomGlow
            )

            // Layer 2: Subtle Floating Cinema Light Dust Particles
            if (!reducedMotion) {
                particles.forEach { p ->
                    val driftX = sin(phase * p.speed + p.phase) * 14f
                    val driftY = cos(phase * p.speed + p.phase) * 18f
                    val px = (w * p.xFraction + driftX).coerceIn(0f, w)
                    val py = (h * p.yFraction + driftY).coerceIn(0f, h)
                    val twinkle = 0.30f + 0.45f * ((sin(phase * 2f + p.phase) + 1f) * 0.5f)
                    val color = if (p.isWarmGold) LumGold else LumYellow
                    drawCircle(
                        color = color.copy(alpha = twinkle * 0.55f),
                        radius = p.radiusDp.dp.toPx(),
                        center = Offset(px, py)
                    )
                }
            }
        }

        // Layer 3: Floating 3D Movie-Poster Collage with Parallax & Subtle Depth
        val posterWidth = (screenWidth * 0.30f).coerceIn(96.dp, 138.dp)
        val posterHeight = posterWidth * 1.38f
        val activeDrift = if (reducedMotion) 0f else posterDrift

        Box(modifier = Modifier.fillMaxSize()) {
            // Top-Left Epic Poster
            AnimatedVisibility(
                visible = stagePosters,
                enter = fadeIn(tween(if (reducedMotion) 0 else 750)) + slideInHorizontally(
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioLowBouncy,
                        stiffness = Spring.StiffnessLow
                    ),
                    initialOffsetX = { -it }
                ),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .offset(x = (-18).dp, y = 44.dp + (activeDrift * 6f).dp)
            ) {
                FloatingCinemaPoster(
                    drawableRes = R.drawable.img_poster_epic_1795777158412,
                    width = posterWidth,
                    height = posterHeight,
                    rotationZ = -12f,
                    alpha = 0.52f
                )
            }

            // Top-Right Sci-Fi Poster
            AnimatedVisibility(
                visible = stagePosters,
                enter = fadeIn(tween(if (reducedMotion) 0 else 800)) + slideInHorizontally(
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioLowBouncy,
                        stiffness = Spring.StiffnessLow
                    ),
                    initialOffsetX = { it }
                ),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = 18.dp, y = 26.dp - (activeDrift * 7f).dp)
            ) {
                FloatingCinemaPoster(
                    drawableRes = R.drawable.img_poster_scifi_1795777157111,
                    width = posterWidth * 1.04f,
                    height = posterHeight * 1.04f,
                    rotationZ = 11f,
                    alpha = 0.55f
                )
            }

            // Mid-Left Action Poster
            AnimatedVisibility(
                visible = stagePosters,
                enter = fadeIn(tween(if (reducedMotion) 0 else 850)) + slideInHorizontally(
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioLowBouncy,
                        stiffness = Spring.StiffnessLow
                    ),
                    initialOffsetX = { -it }
                ),
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .offset(x = (-32).dp, y = (-26).dp - (activeDrift * 5f).dp)
            ) {
                FloatingCinemaPoster(
                    drawableRes = R.drawable.img_poster_action_1795777157115,
                    width = posterWidth * 0.92f,
                    height = posterHeight * 0.92f,
                    rotationZ = 8f,
                    alpha = 0.36f
                )
            }

            // Mid-Right Noir Thriller Poster
            AnimatedVisibility(
                visible = stagePosters,
                enter = fadeIn(tween(if (reducedMotion) 0 else 900)) + slideInHorizontally(
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioLowBouncy,
                        stiffness = Spring.StiffnessLow
                    ),
                    initialOffsetX = { it }
                ),
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .offset(x = 30.dp, y = (-12).dp + (activeDrift * 6f).dp)
            ) {
                FloatingCinemaPoster(
                    drawableRes = R.drawable.img_poster_thriller_1795777162973,
                    width = posterWidth * 0.92f,
                    height = posterHeight * 0.92f,
                    rotationZ = -9f,
                    alpha = 0.36f
                )
            }
        }

        // Layer 4: Cinematic Vignette & Readability Gradient Scrim
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colorStops = arrayOf(
                            0.0f to ObsidianBlack.copy(alpha = 0.50f),
                            0.28f to ObsidianBlack.copy(alpha = 0.44f),
                            0.55f to ObsidianBlack.copy(alpha = 0.84f),
                            0.82f to ObsidianBlack.copy(alpha = 0.96f),
                            1.0f to ObsidianBlack
                        )
                    )
                )
        )

        // Layer 5: Foreground Content — Balanced, Full-Screen Intelligent Composition
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = if (isCompactHeight) 16.dp else 24.dp)
                .widthIn(max = 460.dp)
                .align(Alignment.Center),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Spacer(modifier = Modifier.height(if (isCompactHeight) 16.dp else 32.dp))

            // Centerpiece Glowing LUMTV App Icon Emblem & Editorial Hero Showcase
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                AnimatedVisibility(
                    visible = stageLogo,
                    enter = fadeIn(tween(if (reducedMotion) 0 else 550)) + scaleIn(
                        animationSpec = spring(
                            dampingRatio = Spring.DampingRatioMediumBouncy,
                            stiffness = Spring.StiffnessLow
                        ),
                        initialScale = 0.72f
                    )
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        // Expanding crimson-gold sonar ring
                        if (!reducedMotion) {
                            Box(
                                modifier = Modifier
                                    .size(100.dp)
                                    .scale(1f + sonarProgress * 0.58f)
                                    .alpha((1f - sonarProgress) * 0.42f)
                                    .clip(RoundedCornerShape(34.dp))
                                    .border(
                                        width = 1.5.dp,
                                        color = LumYellow,
                                        shape = RoundedCornerShape(34.dp)
                                    )
                            )
                        }
                        // Outer breathing crimson-gold glow halo
                        Box(
                            modifier = Modifier
                                .size(148.dp)
                                .scale(if (reducedMotion) 1f else logoBreathScale)
                                .clip(CircleShape)
                                .background(
                                    Brush.radialGradient(
                                        colors = listOf(
                                            LumYellow.copy(alpha = if (reducedMotion) 0.28f else logoGlowAlpha),
                                            LumGold.copy(alpha = 0.10f),
                                            Color.Transparent
                                        )
                                    )
                                )
                        )
                        // Subtle glassmorphic frame ring matching the 3D icon contour
                        Box(
                            modifier = Modifier
                                .size(120.dp)
                                .scale(if (reducedMotion) 1f else (0.98f + (logoBreathScale - 1f) * 0.5f))
                                .clip(RoundedCornerShape(34.dp))
                                .background(Color.White.copy(alpha = 0.03f))
                                .border(
                                    width = 1.2.dp,
                                    brush = Brush.linearGradient(
                                        listOf(
                                            LumYellow.copy(alpha = 0.65f),
                                            Color.White.copy(alpha = 0.22f),
                                            LumGold.copy(alpha = 0.48f)
                                        )
                                    ),
                                    shape = RoundedCornerShape(34.dp)
                                )
                        )
                        // Authentic 3D LUMTV App Icon Crest
                        LumTvAppIconBadge(
                            size = 98.dp,
                            cornerRadius = 28.dp,
                            borderWidth = 1.6.dp,
                            contentDescription = "LUMTV Logo",
                            modifier = Modifier.shadow(
                                elevation = 28.dp,
                                shape = RoundedCornerShape(28.dp),
                                ambientColor = LumYellow,
                                spotColor = LumGold
                            )
                        )
                    }
                }

                Spacer(modifier = Modifier.height(if (isCompactHeight) 16.dp else 22.dp))

                AnimatedVisibility(
                    visible = stageTagline,
                    enter = fadeIn(tween(if (reducedMotion) 0 else 500)) + slideInVertically(
                        animationSpec = spring(stiffness = Spring.StiffnessLow),
                        initialOffsetY = { 26 }
                    )
                ) {
                    val letters = remember { listOf("L", "U", "M", "T", "V") }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            letters.forEachIndexed { index, letter ->
                                val letterPos = index / 4f
                                val distFromSweep = kotlin.math.abs(shimmerSweep - letterPos)
                                val highlightFraction = (1f - (distFromSweep / 0.30f)).coerceIn(0f, 1f)
                                val letterScale = if (reducedMotion) 1f else (1f + highlightFraction * 0.08f)
                                val isTvAccent = index >= 3
                                Text(
                                    text = letter,
                                    style = MaterialTheme.typography.titleLarge.copy(
                                        fontWeight = FontWeight.Black,
                                        fontSize = 26.sp,
                                        brush = Brush.verticalGradient(
                                            colors = if (isTvAccent) {
                                                listOf(
                                                    LumYellow,
                                                    LumGold,
                                                    LumAmber
                                                )
                                            } else {
                                                listOf(
                                                    Color.White,
                                                    Color.White.copy(alpha = 0.86f)
                                                )
                                            }
                                        )
                                    ),
                                    modifier = Modifier.scale(letterScale)
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(8.dp))

                        Text(
                            text = "Cinema Without Limits",
                            style = MaterialTheme.typography.displayMedium.copy(
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = if (isCompactHeight) 27.sp else 31.sp
                            ),
                            color = TextPrimary,
                            textAlign = TextAlign.Center
                        )

                        Spacer(modifier = Modifier.height(8.dp))

                        Text(
                            text = "Stream and download movies & series in crystal clarity.",
                            style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 20.sp),
                            color = TextSecondary,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 12.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(if (isCompactHeight) 24.dp else 36.dp))

            // Premium Full-Width Action Buttons & Footer
            AnimatedVisibility(
                visible = stageActions,
                enter = fadeIn(tween(if (reducedMotion) 0 else 460)) + slideInVertically(
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioLowBouncy,
                        stiffness = Spring.StiffnessLow
                    ),
                    initialOffsetY = { 44 }
                )
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    if (errorMessage != null) {
                        Surface(
                            color = ErrorCrimson.copy(alpha = 0.14f),
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, ErrorCrimson.copy(alpha = 0.45f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 12.dp)
                        ) {
                            Text(
                                text = errorMessage.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = TextPrimary,
                                modifier = Modifier.padding(12.dp),
                                textAlign = TextAlign.Center
                            )
                        }
                    }

                    // Primary CTA: Sign in with Google (Press Scale + Glow + Authentic Google G Mark)
                    val googleInteraction = remember { MutableInteractionSource() }
                    val googlePressed by googleInteraction.collectIsPressedAsState()
                    val googleScale by animateFloatAsState(
                        targetValue = if (googlePressed && !reducedMotion) 0.97f else 1f,
                        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
                        label = "google_btn_scale"
                    )

                    Button(
                        onClick = {
                            errorMessage = null
                            isSigningIn = true
                            onGoogleSignInClicked(
                                context = context,
                                credentialManager = credentialManager,
                                onAuthSuccess = {
                                    isSigningIn = false
                                    onGoogleAuthSuccess()
                                },
                                onAuthError = { msg ->
                                    isSigningIn = false
                                    errorMessage = msg
                                },
                                scope = scope,
                                onAuthCancelled = {
                                    isSigningIn = false
                                }
                            )
                        },
                        enabled = !isSigningIn && !isEnteringGuest,
                        interactionSource = googleInteraction,
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color.White,
                            contentColor = ObsidianBlack,
                            disabledContainerColor = Color.White.copy(alpha = 0.65f),
                            disabledContentColor = ObsidianBlack
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(56.dp)
                            .scale(googleScale)
                            .shadow(
                                elevation = if (googlePressed) 18.dp else 10.dp,
                                shape = CircleShape,
                                ambientColor = LumGold.copy(alpha = 0.55f),
                                spotColor = LumGold.copy(alpha = 0.55f)
                            )
                            .testTag("google_sign_in_button")
                    ) {
                        if (isSigningIn) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(22.dp),
                                color = ObsidianBlack,
                                strokeWidth = 2.5.dp
                            )
                        } else {
                            GoogleBrandMark(modifier = Modifier.size(22.dp))
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(
                                text = "Sign in with Google",
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 0.2.sp
                                )
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    // Secondary CTA: Glassmorphic Continue as Guest (Press Scale + Golden Glass Rim)
                    val guestInteraction = remember { MutableInteractionSource() }
                    val guestPressed by guestInteraction.collectIsPressedAsState()
                    val guestScale by animateFloatAsState(
                        targetValue = if (guestPressed && !reducedMotion) 0.97f else 1f,
                        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
                        label = "guest_btn_scale"
                    )

                    Surface(
                        onClick = {
                            if (!isSigningIn && !isEnteringGuest) {
                                isEnteringGuest = true
                                onContinueAsGuest()
                            }
                        },
                        enabled = !isSigningIn && !isEnteringGuest,
                        interactionSource = guestInteraction,
                        shape = CircleShape,
                        color = Color.White.copy(alpha = if (guestPressed) 0.13f else 0.08f),
                        border = BorderStroke(
                            width = 1.dp,
                            brush = Brush.horizontalGradient(
                                listOf(
                                    LumGold.copy(alpha = 0.55f),
                                    Color.White.copy(alpha = 0.22f),
                                    LumAmber.copy(alpha = 0.45f)
                                )
                            )
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(56.dp)
                            .scale(guestScale)
                            .testTag("guest_mode_button")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            if (isEnteringGuest) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(22.dp),
                                    color = LumGold,
                                    strokeWidth = 2.5.dp
                                )
                            } else {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(28.dp)
                                            .clip(CircleShape)
                                            .background(
                                                Brush.linearGradient(
                                                    listOf(guestPreset.startColor, guestPreset.endColor)
                                                )
                                            )
                                            .border(1.dp, LumGold.copy(alpha = 0.6f), CircleShape),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = guestPreset.icon,
                                            contentDescription = null,
                                            tint = Color.White,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                    Text(
                                        text = "Continue as Guest",
                                        style = MaterialTheme.typography.titleMedium.copy(
                                            fontWeight = FontWeight.SemiBold
                                        ),
                                        color = TextPrimary
                                    )
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    // Elegant Privacy & Terms Footer (Opens real legal summary sheet)
                    Row(
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable { showLegalSheet = true }
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                            .testTag("privacy_terms_footer"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Text(
                            text = "By continuing, you agree to LUMTV's ",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextMuted
                        )
                        Text(
                            text = "Terms & Privacy",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = FontWeight.SemiBold,
                                textDecoration = TextDecoration.Underline
                            ),
                            color = LumYellow.copy(alpha = 0.9f)
                        )
                    }
                }
            }
        }
    }

    if (showLegalSheet) {
        ModalBottomSheet(
            onDismissRequest = { showLegalSheet = false },
            containerColor = DeepSurface,
            contentColor = TextPrimary
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 22.dp, vertical = 10.dp)
            ) {
                Text(
                    text = "Terms & Privacy",
                    style = MaterialTheme.typography.headlineMedium,
                    color = TextPrimary
                )
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "LUMTV respects your privacy. Signing in with Google securely syncs your Watchlist and Continue Watching progress privately to your personal cloud profile.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "In Guest Mode, your preferences and watchlist remain stored locally on your device. You can switch to Google Cloud Sync anytime from your Profile menu.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )
                Spacer(modifier = Modifier.height(20.dp))
                Button(
                    onClick = { showLegalSheet = false },
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = LumGold,
                        contentColor = Color.White
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                ) {
                    Text(
                        text = "Got It",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                    )
                }
                Spacer(modifier = Modifier.height(22.dp))
            }
        }
    }
}

@Composable
private fun FloatingCinemaPoster(
    @DrawableRes drawableRes: Int,
    width: Dp,
    height: Dp,
    rotationZ: Float,
    alpha: Float
) {
    Box(
        modifier = Modifier
            .size(width = width, height = height)
            .graphicsLayer {
                this.rotationZ = rotationZ
                this.alpha = alpha
                cameraDistance = 12f * density
            }
            .shadow(
                elevation = 16.dp,
                shape = RoundedCornerShape(18.dp),
                ambientColor = LumGold.copy(alpha = 0.25f),
                spotColor = Color.Black
            )
            .clip(RoundedCornerShape(18.dp))
            .background(CardSurface)
            .border(
                width = 1.dp,
                brush = Brush.verticalGradient(
                    listOf(
                        LumGold.copy(alpha = 0.45f),
                        Color.White.copy(alpha = 0.08f)
                    )
                ),
                shape = RoundedCornerShape(18.dp)
            )
    ) {
        Image(
            painter = painterResource(id = drawableRes),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )
        // Soft glossy sheen overlay
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.linearGradient(
                        colors = listOf(
                            Color.White.copy(alpha = 0.10f),
                            Color.Transparent,
                            ObsidianBlack.copy(alpha = 0.45f)
                        )
                    )
                )
        )
    }
}

/**
 * Clean 4-color Google "G" emblem rendered natively in Compose Canvas for crisp vector scaling.
 */
@Composable
private fun GoogleBrandMark(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val strokeWidth = size.minDimension * 0.20f
        val inset = strokeWidth / 2f
        val arcSize = Size(size.width - strokeWidth, size.height - strokeWidth)
        val topLeft = Offset(inset, inset)

        // Red top-left arc
        drawArc(
            color = Color(0xFFEA4335),
            startAngle = -145f,
            sweepAngle = 105f,
            useCenter = false,
            topLeft = topLeft,
            size = arcSize,
            style = Stroke(width = strokeWidth, cap = StrokeCap.Butt)
        )
        // Yellow left arc
        drawArc(
            color = Color(0xFFFBBC05),
            startAngle = 145f,
            sweepAngle = 70f,
            useCenter = false,
            topLeft = topLeft,
            size = arcSize,
            style = Stroke(width = strokeWidth, cap = StrokeCap.Butt)
        )
        // Green bottom arc
        drawArc(
            color = Color(0xFF34A853),
            startAngle = 40f,
            sweepAngle = 108f,
            useCenter = false,
            topLeft = topLeft,
            size = arcSize,
            style = Stroke(width = strokeWidth, cap = StrokeCap.Butt)
        )
        // Blue right arc
        drawArc(
            color = Color(0xFF4285F4),
            startAngle = -10f,
            sweepAngle = 55f,
            useCenter = false,
            topLeft = topLeft,
            size = arcSize,
            style = Stroke(width = strokeWidth, cap = StrokeCap.Butt)
        )
        // Horizontal blue bar
        val barY = size.height * 0.50f
        drawLine(
            color = Color(0xFF4285F4),
            start = Offset(size.width * 0.52f, barY),
            end = Offset(size.width - inset * 0.4f, barY),
            strokeWidth = strokeWidth,
            cap = StrokeCap.Butt
        )
    }
}
