package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Local Room database strictly scoped to Offline Library downloads and Continue Watching resume state.
 * Preserves user downloads and watch history across upgrades via explicit schema migrations.
 */
@Database(
    entities = [
        OfflineDownloadEntity::class,
        ContinueWatchingEntity::class
    ],
    version = 3,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {

    abstract fun offlineDownloadDao(): OfflineDownloadDao
    abstract fun continueWatchingDao(): ContinueWatchingDao

    companion object {
        private const val DATABASE_NAME = "lumtv_offline.db"

        /**
         * Adds `providerId` to `offline_downloads` so expired URLs are refreshed exclusively
         * through the provider that originally supplied the download, without losing user data.
         */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE offline_downloads ADD COLUMN providerId TEXT NOT NULL DEFAULT 'nxsha'"
                )
            }
        }

        /**
         * Adds persisted `audioLabel`, `fallbackCandidatesJson`, `retryAfterEpochMs`, and
         * `failureCount` to `offline_downloads` for Vega failover and accurate metadata recovery.
         */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE offline_downloads ADD COLUMN audioLabel TEXT NOT NULL DEFAULT ''"
                )
                db.execSQL(
                    "ALTER TABLE offline_downloads ADD COLUMN fallbackCandidatesJson TEXT NOT NULL DEFAULT '[]'"
                )
                db.execSQL(
                    "ALTER TABLE offline_downloads ADD COLUMN retryAfterEpochMs INTEGER NOT NULL DEFAULT 0"
                )
                db.execSQL(
                    "ALTER TABLE offline_downloads ADD COLUMN failureCount INTEGER NOT NULL DEFAULT 0"
                )
            }
        }

        @Volatile
        private var instance: AppDatabase? = null

        fun getInstance(context: Context): AppDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    DATABASE_NAME
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                    .build()
                    .also { instance = it }
            }
        }
    }
}
