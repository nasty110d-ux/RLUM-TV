package com.example.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.work.WorkManager
import com.example.data.local.AppDatabase
import com.example.data.local.OfflineDownloadEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File

/**
 * Handles interactive notification buttons (Pause, Resume, Retry, Cancel)
 * from grouped "Lum-TV Downloads" notifications.
 */
class DownloadActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val downloadKey = intent.getStringExtra(EXTRA_DOWNLOAD_KEY)?.takeIf { it.isNotBlank() } ?: return
        val appContext = context.applicationContext
        val pendingResult = goAsync()

        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val dao = AppDatabase.getInstance(appContext).offlineDownloadDao()
                val workManager = WorkManager.getInstance(appContext)
                when (action) {
                    ACTION_PAUSE -> {
                        workManager.cancelUniqueWork(DownloadWorker.uniqueWorkName(downloadKey))
                        dao.updateStatus(downloadKey, OfflineDownloadEntity.STATUS_PAUSED)
                        dao.getByKey(downloadKey)?.let {
                            DownloadNotificationHelper.notifyStatus(appContext, it)
                        }
                        DownloadWorker.pumpQueue(appContext)
                    }
                    ACTION_RESUME, ACTION_RETRY -> {
                        dao.updateStatus(downloadKey, OfflineDownloadEntity.STATUS_QUEUED, null)
                        DownloadWorker.enqueueOrQueue(appContext, downloadKey)
                    }
                    ACTION_CANCEL -> {
                        workManager.cancelUniqueWork(DownloadWorker.uniqueWorkName(downloadKey))
                        val entity = dao.getByKey(downloadKey)
                        if (entity != null && entity.localFilePath.isNotBlank()) {
                            deleteLocalDownloadArtifacts(entity.localFilePath)
                        }
                        dao.deleteByKey(downloadKey)
                        DownloadNotificationHelper.cancelNotification(appContext, downloadKey)
                        DownloadWorker.pumpQueue(appContext)
                    }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        const val ACTION_PAUSE = "com.example.lumtv.DOWNLOAD_PAUSE"
        const val ACTION_RESUME = "com.example.lumtv.DOWNLOAD_RESUME"
        const val ACTION_RETRY = "com.example.lumtv.DOWNLOAD_RETRY"
        const val ACTION_CANCEL = "com.example.lumtv.DOWNLOAD_CANCEL"
        const val EXTRA_DOWNLOAD_KEY = "extra_download_key"

        fun deleteLocalDownloadArtifacts(localFilePath: String) {
            val file = File(localFilePath)
            if (file.name.equals("index.m3u8", ignoreCase = true) && file.parentFile != null) {
                file.parentFile?.deleteRecursively()
            } else {
                if (file.exists()) file.delete()
                val part = File("${localFilePath}.part")
                if (part.exists()) part.delete()
            }
        }
    }
}
