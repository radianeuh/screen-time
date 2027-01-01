package com.screentime.app.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        AppEntity::class,
        UsageEventEntity::class,
        SessionEntity::class,
        SyncStateEntity::class,
        LegacyDailyUsageEntity::class,
        PrefEntity::class
    ],
    version = 1,
    exportSchema = true
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun appDao(): AppDao
    abstract fun eventDao(): EventDao
    abstract fun sessionDao(): SessionDao
    abstract fun syncStateDao(): SyncStateDao
    abstract fun legacyDao(): LegacyDao
    abstract fun prefDao(): PrefDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        fun get(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "screen_time.db"
                )
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
