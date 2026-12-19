package com.quillandcell.ps1.data.db

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [LibraryFolderEntity::class, GameEntity::class, DiscEntity::class,
        SaveStateEntity::class, GameSettingsEntity::class, BiosEntity::class, CheatEntity::class],
    version = 4,
    exportSchema = true,   // JSON in app/schemas/ — migrations are generated/tested against it
    autoMigrations = [
        AutoMigration(from = 1, to = 2),   // + discs.relative_path, + games.playlist_path
        AutoMigration(from = 2, to = 3),   // + cheats table, + game_settings.multitap
        AutoMigration(from = 3, to = 4),   // + game_settings.cpu_boost, + game_settings.turbo_cd
    ],
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun library(): LibraryDao
    abstract fun saveStates(): SaveStateDao
    abstract fun settings(): SettingsDao
    abstract fun bios(): BiosDao
    abstract fun cheats(): CheatDao

    companion object {
        @Volatile private var instance: AppDatabase? = null
        fun get(context: Context): AppDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, "library.db")
                .build().also { instance = it }
        }
    }
}
