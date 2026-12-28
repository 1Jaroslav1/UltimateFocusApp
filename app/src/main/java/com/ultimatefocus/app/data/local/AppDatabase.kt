/**
 * Room database definition. Declares all entities and exposes DAOs.
 * Version timeline: v2 added blocked_apps (ULT-20). v3 added
 * blocking_schedules + blocking_schedule_apps (ULT-24). v4 added tags +
 * app_tags (ULT-72/73). v5 added blocked_tags (ULT-75). v6 adds
 * session_timer_apps (ULT-77). v7 adds the category-break columns on tags
 * plus quick_check_passes + quick_check_excluded_apps. v8 adds
 * timed_sessions. From v7 on, bumps ship
 * a real migration so tags, schedules and active blocks survive the update;
 * older versions still hit the destructive fallback in AppModule.
 * Covers: ULT-6, ULT-20, ULT-24, ULT-72, ULT-73, ULT-75, ULT-77
 */
package com.ultimatefocus.app.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.ultimatefocus.app.data.local.dao.AppTagDao
import com.ultimatefocus.app.data.local.dao.BlockedAppDao
import com.ultimatefocus.app.data.local.dao.BlockedTagDao
import com.ultimatefocus.app.data.local.dao.BlockingScheduleDao
import com.ultimatefocus.app.data.local.dao.FavoriteDao
import com.ultimatefocus.app.data.local.dao.QuickCheckDao
import com.ultimatefocus.app.data.local.dao.SessionTimerAppDao
import com.ultimatefocus.app.data.local.dao.TagDao
import com.ultimatefocus.app.data.local.dao.TimedSessionDao
import com.ultimatefocus.app.data.local.entity.AppTagCrossRef
import com.ultimatefocus.app.data.local.entity.BlockedAppEntity
import com.ultimatefocus.app.data.local.entity.BlockedTagEntity
import com.ultimatefocus.app.data.local.entity.BlockingScheduleAppEntity
import com.ultimatefocus.app.data.local.entity.BlockingScheduleEntity
import com.ultimatefocus.app.data.local.entity.FavoriteEntity
import com.ultimatefocus.app.data.local.entity.QuickCheckExcludedAppEntity
import com.ultimatefocus.app.data.local.entity.QuickCheckPassEntity
import com.ultimatefocus.app.data.local.entity.SessionTimerAppEntity
import com.ultimatefocus.app.data.local.entity.TagEntity
import com.ultimatefocus.app.data.local.entity.TimedSessionEntity

@Database(
    entities = [
        FavoriteEntity::class,
        BlockedAppEntity::class,
        BlockingScheduleEntity::class,
        BlockingScheduleAppEntity::class,
        TagEntity::class,
        AppTagCrossRef::class,
        BlockedTagEntity::class,
        SessionTimerAppEntity::class,
        QuickCheckPassEntity::class,
        QuickCheckExcludedAppEntity::class,
        TimedSessionEntity::class,
    ],
    version = 8,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun favoriteDao(): FavoriteDao
    abstract fun blockedAppDao(): BlockedAppDao
    abstract fun blockingScheduleDao(): BlockingScheduleDao
    abstract fun tagDao(): TagDao
    abstract fun appTagDao(): AppTagDao
    abstract fun blockedTagDao(): BlockedTagDao
    abstract fun sessionTimerAppDao(): SessionTimerAppDao
    abstract fun quickCheckDao(): QuickCheckDao
    abstract fun timedSessionDao(): TimedSessionDao

    companion object {
        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE tags ADD COLUMN blockTogether INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE tags ADD COLUMN breakLevel INTEGER NOT NULL DEFAULT 0")
                db.execSQL(
                    "ALTER TABLE tags ADD COLUMN lastBreakEndEpochMs INTEGER NOT NULL DEFAULT 0",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS quick_check_passes (" +
                        "id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "packageName TEXT NOT NULL, " +
                        "startedEpochMs INTEGER NOT NULL, " +
                        "endsEpochMs INTEGER NOT NULL)",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS quick_check_excluded_apps (" +
                        "packageName TEXT NOT NULL, PRIMARY KEY(packageName))",
                )
            }
        }

        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS timed_sessions (" +
                        "packageName TEXT NOT NULL, " +
                        "appLabel TEXT NOT NULL, " +
                        "startedEpochMs INTEGER NOT NULL, " +
                        "durationMinutes INTEGER NOT NULL, " +
                        "expiryMode TEXT NOT NULL, " +
                        "usedMs INTEGER NOT NULL, " +
                        "pausedSinceEpochMs INTEGER NOT NULL, " +
                        "PRIMARY KEY(packageName))",
                )
            }
        }
    }
}
