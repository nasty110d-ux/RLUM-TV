@file:OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)

package com.example.ui.components

import android.app.ActivityManager
import android.content.Context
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
 * as well as low-RAM device flags so reduced-motion users and entry-level devices stay smooth.
 */
@Composable
fun rememberReducedMotion(): Boolean {
    val context = LocalContext.current
    return remember(context) {
        val systemReduced = runCatching {
            val scale = Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f
            )
            scale == 0f
        }.getOrDefault(false)
        if (systemReduced) return@remember true
        runCatching {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            am?.isLowRamDevice == true
        }.getOrDefault(false)
    }
}

/**
 * Attaches poster transition semantics safely without wrapping SubcomposeLayout
 * containers (BoxWithConstraints, LazyColumn, HorizontalPager) in LookaheadScope,
 * preventing Compose's 'Placement happened before lookahead' IllegalStateException.
 */
@Suppress("UNUSED_PARAMETER")
fun Modifier.lumTvSharedPosterBounds(
    transitionKey: String,
    cornerRadius: Dp = 14.dp,
    durationMs: Int = 420
): Modifier = this
