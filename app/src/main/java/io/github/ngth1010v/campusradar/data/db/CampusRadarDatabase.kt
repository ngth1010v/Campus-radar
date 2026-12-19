package io.github.ngth1010v.campusradar.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        SourceEntity::class, SeenItemEntity::class, ExtractionJobEntity::class, EventEntity::class, EventFts::class,
        EventRevisionEntity::class, LlmUsageEntity::class, SettingEntity::class,
    ],
    version = CampusRadarDatabase.SCHEMA_VERSION,
    exportSchema = true,
)
abstract class CampusRadarDatabase : RoomDatabase() {
    abstract fun sourceDao(): SourceDao
    abstract fun itemDao(): ItemDao
    abstract fun eventDao(): EventDao
    abstract fun usageDao(): UsageDao
    abstract fun settingDao(): SettingDao

    companion object {
        const val NAME = "campusradar.db"
        const val SCHEMA_VERSION = 1

        /** Stamped in the file header ("CRAD"), so a restore can tell a Campus Radar backup from any other SQLite file. */
        const val APPLICATION_ID = 0x43524144

        fun build(context: Context): CampusRadarDatabase =
            Room.databaseBuilder(context, CampusRadarDatabase::class.java, NAME)
                .addCallback(object : Callback() {
                    // On open too: databases created before the stamp existed get it on their next start.
                    override fun onOpen(db: SupportSQLiteDatabase) = db.execSQL("PRAGMA application_id = $APPLICATION_ID")
                })
                .build()
    }
}
