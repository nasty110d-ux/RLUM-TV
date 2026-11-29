package com.example.ui.player

import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Rect
import android.graphics.drawable.Icon
import android.os.Build
import android.util.Rational
import androidx.annotation.RequiresApi
import kotlin.math.roundToInt

/**
 * Pure Android Picture-in-Picture (PiP) helper supporting MX Player-style automatic
 * and manual PiP across Android 8.0+ (API 26–30 onUserLeaveHint fallback) and
 * Android 12+ (API 31+ seamless setAutoEnterEnabled + sourceRectHint).
 */
object PipHelper {

    const val ACTION_PIP_REWIND_10 = "com.example.lumtv.ACTION_PIP_REWIND_10"
    const val ACTION_PIP_PLAY_PAUSE = "com.example.lumtv.ACTION_PIP_PLAY_PAUSE"
    const val ACTION_PIP_FORWARD_10 = "com.example.lumtv.ACTION_PIP_FORWARD_10"

    // Android framework enforces PiP aspect ratio within [1 / 2.39, 2.39]
    private const val MIN_ASPECT_RATIO = 0.42f
    private const val MAX_ASPECT_RATIO = 2.38f

    fun isPipSupported(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false
        return runCatching {
            context.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
        }.getOrDefault(false)
    }

    /**
     * Automatic PiP is eligible strictly when:
     * - User enabled Auto PiP in settings (default: enabled)
     * - Video is actively playing (not paused or ended)
     * - Player is not closing and has no fatal playback/DRM error
     */
    fun shouldAutoEnterPip(
        autoPipEnabled: Boolean,
        isPlaying: Boolean,
        hasPlaybackError: Boolean,
        isClosing: Boolean,
        isProtectedContentBlocked: Boolean = false
    ): Boolean {
        return autoPipEnabled && isPlaying && !hasPlaybackError && !isClosing && !isProtectedContentBlocked
    }

    /**
     * Computes a legal Android PiP [Rational] preserving 16:9, 21:9, 4:3, and portrait (9:16)
     * video aspect ratios while safely clamping extreme ratios inside Android's permitted bounds.
     */
    fun computeClampedAspectRatio(
        videoWidth: Int,
        videoHeight: Int,
        pixelWidthHeightRatio: Float = 1f
    ): Rational {
        if (videoWidth <= 0 || videoHeight <= 0) {
            return Rational(16, 9)
        }
        val safePixelRatio = if (pixelWidthHeightRatio.isFinite() && pixelWidthHeightRatio > 0f) {
            pixelWidthHeightRatio
        } else {
            1f
        }
        val rawRatio = (videoWidth.toFloat() * safePixelRatio) / videoHeight.toFloat()
        if (!rawRatio.isFinite() || rawRatio <= 0f) {
            return Rational(16, 9)
        }
        val clamped = rawRatio.coerceIn(MIN_ASPECT_RATIO, MAX_ASPECT_RATIO)
        val denominator = 1000
        val numerator = (clamped * denominator).roundToInt().coerceAtLeast(1)
        return Rational(numerator, denominator)
    }

    @RequiresApi(Build.VERSION_CODES.O)
    fun buildPipParams(
        context: Context,
        isPlaying: Boolean,
        autoEnterEnabled: Boolean,
        videoWidth: Int,
        videoHeight: Int,
        pixelWidthHeightRatio: Float = 1f,
        sourceRectHint: Rect? = null
    ): PictureInPictureParams {
        val aspectRatio = computeClampedAspectRatio(videoWidth, videoHeight, pixelWidthHeightRatio)
        val actions = buildRemoteActions(context = context, isPlaying = isPlaying)

        val builder = PictureInPictureParams.Builder()
            .setAspectRatio(aspectRatio)
            .setActions(actions)

        if (sourceRectHint != null && sourceRectHint.width() > 0 && sourceRectHint.height() > 0) {
            builder.setSourceRectHint(sourceRectHint)
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setAutoEnterEnabled(autoEnterEnabled)
            builder.setSeamlessResizeEnabled(true)
        }

        return builder.build()
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private fun buildRemoteActions(context: Context, isPlaying: Boolean): List<RemoteAction> {
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE

        val rewindIntent = PendingIntent.getBroadcast(
            context,
            201,
            Intent(ACTION_PIP_REWIND_10).setPackage(context.packageName),
            flags
        )
        val playPauseIntent = PendingIntent.getBroadcast(
            context,
            202,
            Intent(ACTION_PIP_PLAY_PAUSE).setPackage(context.packageName),
            flags
        )
        val forwardIntent = PendingIntent.getBroadcast(
            context,
            203,
            Intent(ACTION_PIP_FORWARD_10).setPackage(context.packageName),
            flags
        )

        val rewindAction = RemoteAction(
            Icon.createWithResource(context, android.R.drawable.ic_media_rew),
            "Rewind 10s",
            "Rewind 10 seconds",
            rewindIntent
        )

        val playPauseIconRes = if (isPlaying) {
            android.R.drawable.ic_media_pause
        } else {
            android.R.drawable.ic_media_play
        }
        val playPauseLabel = if (isPlaying) "Pause" else "Play"
        val playPauseAction = RemoteAction(
            Icon.createWithResource(context, playPauseIconRes),
            playPauseLabel,
            if (isPlaying) "Pause video playback" else "Resume video playback",
            playPauseIntent
        )

        val forwardAction = RemoteAction(
            Icon.createWithResource(context, android.R.drawable.ic_media_ff),
            "Forward 10s",
            "Forward 10 seconds",
            forwardIntent
        )

        return listOf(rewindAction, playPauseAction, forwardAction)
    }
}
