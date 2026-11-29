package com.example.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.data.local.OfflineDownloadEntity
import java.util.Locale

/**
 * Grouped NotificationCompat manager for "Lum-TV Downloads" with interactive
 * Pause, Resume, Retry, and Cancel notification actions.
 */
object DownloadNotificationHelper {

    const val CHANNEL_ID = "lumtv_downloads_channel"
    const val CHANNEL_NAME = "Lum-TV Downloads"
    const val GROUP_KEY_DOWNLOADS = "com.example.lumtv.DOWNLOADS_GROUP"
    private const val SUMMARY_NOTIFICATION_ID = 9000

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val existing = manager.getNotificationChannel(CHANNEL_ID)
        if (existing != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            CHANNEL_NAME,
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Offline video download progress and completion alerts"
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    fun notificationIdFor(downloadKey: String): Int =
        10_000 + (downloadKey.hashCode() and 0x7FFF)

    fun buildProgressNotification(
        context: Context,
        entity: OfflineDownloadEntity
    ): Notification {
        ensureChannel(context)
        val openAppIntent = PendingIntent.getActivity(
            context,
            notificationIdFor(entity.downloadKey),
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra("open_tab", "downloads")
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val percent = entity.progressPercent
        val speedText = if (entity.speedBytesPerSec > 0L) formatSpeed(entity.speedBytesPerSec) else ""
        val etaText = if (entity.etaSeconds > 0L) formatEta(entity.etaSeconds) else ""
        val subtitle = buildString {
            append("${entity.qualityLabel} · $percent%")
            if (speedText.isNotBlank()) append(" · $speedText")
            if (etaText.isNotBlank()) append(" · $etaText left")
        }

        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_lumtv_download)
            .setContentTitle(displayTitle(entity))
            .setContentText(subtitle)
            .setContentIntent(openAppIntent)
            .setGroup(GROUP_KEY_DOWNLOADS)
            .setOnlyAlertOnce(true)
            .setOngoing(entity.status == OfflineDownloadEntity.STATUS_DOWNLOADING)
            .setProgress(100, percent, entity.totalBytes <= 0L)

        when (entity.status) {
            OfflineDownloadEntity.STATUS_DOWNLOADING, OfflineDownloadEntity.STATUS_QUEUED -> {
                builder.addAction(
                    0,
                    "Pause",
                    actionPendingIntent(context, DownloadActionReceiver.ACTION_PAUSE, entity.downloadKey, 1)
                )
                builder.addAction(
                    0,
                    "Cancel",
                    actionPendingIntent(context, DownloadActionReceiver.ACTION_CANCEL, entity.downloadKey, 2)
                )
            }
            OfflineDownloadEntity.STATUS_PAUSED -> {
                builder.setContentText("${entity.qualityLabel} · Paused ($percent%)")
                builder.setOngoing(false)
                builder.addAction(
                    0,
                    "Resume",
                    actionPendingIntent(context, DownloadActionReceiver.ACTION_RESUME, entity.downloadKey, 3)
                )
                builder.addAction(
                    0,
                    "Cancel",
                    actionPendingIntent(context, DownloadActionReceiver.ACTION_CANCEL, entity.downloadKey, 4)
                )
            }
            OfflineDownloadEntity.STATUS_COMPLETED -> {
                builder.setContentText("${entity.qualityLabel} · Ready to watch offline")
                builder.setOngoing(false)
                builder.setAutoCancel(true)
                builder.setProgress(0, 0, false)
            }
            OfflineDownloadEntity.STATUS_FAILED -> {
                builder.setContentText(entity.errorMessage ?: "Download failed")
                builder.setOngoing(false)
                builder.setProgress(0, 0, false)
                builder.addAction(
                    0,
                    "Retry",
                    actionPendingIntent(context, DownloadActionReceiver.ACTION_RETRY, entity.downloadKey, 5)
                )
                builder.addAction(
                    0,
                    "Cancel",
                    actionPendingIntent(context, DownloadActionReceiver.ACTION_CANCEL, entity.downloadKey, 6)
                )
            }
        }

        return builder.build()
    }

    fun notifyStatus(context: Context, entity: OfflineDownloadEntity) {
        if (!canPostNotifications(context)) return
        ensureChannel(context)
        val manager = NotificationManagerCompat.from(context)
        runCatching {
            manager.notify(notificationIdFor(entity.downloadKey), buildProgressNotification(context, entity))
            val summary = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_lumtv_download)
                .setContentTitle(CHANNEL_NAME)
                .setContentText("Offline media downloads")
                .setGroup(GROUP_KEY_DOWNLOADS)
                .setGroupSummary(true)
                .setAutoCancel(true)
                .build()
            manager.notify(SUMMARY_NOTIFICATION_ID, summary)
        }
    }

    fun cancelNotification(context: Context, downloadKey: String) {
        runCatching {
            NotificationManagerCompat.from(context).cancel(notificationIdFor(downloadKey))
        }
    }

    private fun canPostNotifications(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    private fun actionPendingIntent(
        context: Context,
        action: String,
        downloadKey: String,
        salt: Int
    ): PendingIntent {
        val intent = Intent(context, DownloadActionReceiver::class.java).apply {
            this.action = action
            putExtra(DownloadActionReceiver.EXTRA_DOWNLOAD_KEY, downloadKey)
        }
        val reqCode = (downloadKey.hashCode() * 31 + salt) and 0x7FFFFFFF
        return PendingIntent.getBroadcast(
            context,
            reqCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun displayTitle(entity: OfflineDownloadEntity): String {
        val s = entity.seasonNumber
        val e = entity.episodeNumber
        return if (s != null && e != null && s > 0 && e > 0) {
            "${entity.title} · S${s}E${e}"
        } else {
            entity.title
        }
    }

    private fun formatSpeed(bytesPerSec: Long): String {
        val mb = bytesPerSec / (1024.0 * 1024.0)
        return if (mb >= 1.0) {
            String.format(Locale.US, "%.1f MB/s", mb)
        } else {
            "${(bytesPerSec / 1024L).coerceAtLeast(1L)} KB/s"
        }
    }

    private fun formatEta(seconds: Long): String {
        val mins = seconds / 60L
        val secs = seconds % 60L
        return if (mins > 0L) "${mins}m ${secs}s" else "${secs}s"
    }
}
