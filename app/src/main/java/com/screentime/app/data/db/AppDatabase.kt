package com.screentime.app.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        AppEntity::class,
        UsageEventEntity::class,
        SessionEntity::class,
        SyncStateEntity::class,
        LegacyDailyUsageEntity::class,
        PrefEntity::class
    ],
    version = 2,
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

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("DROP TABLE IF EXISTS `sessions`")
                db.execSQL("CREATE TABLE IF NOT EXISTS `sessions` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `packageName` TEXT NOT NULL, `startMs` INTEGER NOT NULL, `endMs` INTEGER NOT NULL, `durationMs` INTEGER NOT NULL, `dateLocal` TEXT NOT NULL, `isEstimated` INTEGER NOT NULL)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_sessions_packageName_startMs` ON `sessions` (`packageName`, `startMs`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_sessions_startMs` ON `sessions` (`startMs`)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_sessions_packageName_dateLocal_isEstimated` ON `sessions` (`packageName`, `dateLocal`, `isEstimated`)")
            }
        }

        fun get(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "screen_time.db"
                )
                    .addMigrations(MIGRATION_1_2)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
