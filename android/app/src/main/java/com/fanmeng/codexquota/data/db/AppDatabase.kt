package com.fanmeng.codexquota.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        SettingsEntity::class,
        CredentialRecordEntity::class,
        RateLimitSnapshotEntity::class,
        TriggerAttemptEntity::class,
        ScheduleStateEntity::class
    ],
    version = 1,
    exportSchema = true
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun settingsDao(): SettingsDao
    abstract fun credentialDao(): CredentialDao
    abstract fun snapshotDao(): SnapshotDao
    abstract fun attemptDao(): AttemptDao
    abstract fun scheduleStateDao(): ScheduleStateDao

    companion object {
        private const val NAME = "codex_quota.db"

        @Volatile
        private var instance: AppDatabase? = null

        fun get(context: Context): AppDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    NAME
                ).build().also { instance = it }
            }
    }
}
