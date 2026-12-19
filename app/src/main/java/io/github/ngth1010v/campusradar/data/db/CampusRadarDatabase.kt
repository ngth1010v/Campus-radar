package io.github.ngth1010v.campusradar.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        SourceEntity::class, SeenItemEntity::class, ExtractionJobEntity::class, EventEntity::class, EventFts::class,
        EventRevisionEntity::class, LlmUsageEntity::class, SettingEntity::class,
    ],
    version = 1,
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

        fun build(context: Context): CampusRadarDatabase =
            Room.databaseBuilder(context, CampusRadarDatabase::class.java, NAME).build()
    }
}
