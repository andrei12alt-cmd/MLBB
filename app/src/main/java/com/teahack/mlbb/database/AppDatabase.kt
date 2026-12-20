package com.teahack.mlbb.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import com.teahack.mlbb.models.*

@Database(
    entities = [Hero::class, HeroMatchup::class, HeroBracketStat::class, SyncInfo::class, HeroDetail::class],
    version = 2,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun heroDao(): HeroDao
    abstract fun matchupDao(): MatchupDao
    companion object {
        @Volatile private var INSTANCE: AppDatabase? = null
        fun get(context: Context): AppDatabase = INSTANCE ?: synchronized(this) {
            INSTANCE ?: Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, "teahack_mlbb.db")
                // The database is a re-downloadable cache of public data; it is re-seeded after an upgrade.
                .fallbackToDestructiveMigration(true)
                .build().also { INSTANCE = it }
        }
    }
}
