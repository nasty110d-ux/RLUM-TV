package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

/**
 * Local Room database strictly scoped to Offline Library downloads and Continue Watching resume state.
 */
@Database(
    entities = [
        OfflineDownloadEntity::class,
        ContinueWatchingEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {

    abstract fun offlineDownloadDao(): OfflineDownloadDao
    abstract fun continueWatchingDao(): ContinueWatchingDao

    companion object {
        private const val DATABASE_NAME = "lumtv_offline.db"

        @Volatile
        private var instance: AppDatabase? = null

        fun getInstance(context: Context): AppDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    DATABASE_NAME
                )
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { instance = it }
            }
        }
    }
}
