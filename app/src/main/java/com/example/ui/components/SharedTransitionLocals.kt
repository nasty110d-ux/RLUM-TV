@file:OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)

package com.example.ui.components

import android.provider.Settings
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Provides the active SharedTransitionScope and AnimatedVisibilityScope across screens
 * for LUMTV's signature cinematic Poster-to-Details expansion and reverse-on-Back transition.
 */
val LocalSharedTransitionScope = compositionLocalOf<SharedTransitionScope?> { null }
val LocalAnimatedVisibilityScope = compositionLocalOf<AnimatedVisibilityScope?> { null }

/**
 * Respects Android's system-wide "Remove animations" / Animator Duration Scale setting
 * so reduced-motion users and low-end devices get instant, comfortable transitions.
 */
@Composable
fun rememberReducedMotion(): Boolean {
    val context = LocalContext.current
    return remember(context) {
        runCatching {
            val scale = Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f
            )
            scale == 0f
        }.getOrDefault(false)
    }
}

/**
 * Attaches LUMTV's signature shared-bounds cinematic transition when rendered inside
 * a SharedTransitionLayout + AnimatedContent scope. Safe no-op outside shared scope.
 */
fun Modifier.lumTvSharedPosterBounds(
    transitionKey: String,
    cornerRadius: Dp = 14.dp,
    durationMs: Int = 420
): Modifier = composed {
    val sharedScope = LocalSharedTransitionScope.current
    val animatedScope = LocalAnimatedVisibilityScope.current
    val reducedMotion = rememberReducedMotion()
    if (sharedScope == null || animatedScope == null || transitionKey.isBlank()) {
        this
    } else {
        with(sharedScope) {
            this@composed.sharedBounds(
                sharedContentState = rememberSharedContentState(key = transitionKey),
                animatedVisibilityScope = animatedScope,
                boundsTransform = { _, _ ->
                    tween(
                        durationMillis = if (reducedMotion) 0 else durationMs,
                        easing = FastOutSlowInEasing
                    )
                },
                clipInOverlayDuringTransition = OverlayClip(RoundedCornerShape(cornerRadius))
            )
        }
    }
}
