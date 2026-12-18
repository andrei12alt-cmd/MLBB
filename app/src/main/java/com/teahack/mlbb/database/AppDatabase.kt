package com.teahack.mlbb.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import com.teahack.mlbb.models.Hero

@Database(entities = [Hero::class], version = 1, exportSchema = true)
abstract class AppDatabase : RoomDatabase() {
    abstract fun heroDao(): HeroDao
    companion object {
        @Volatile private var INSTANCE: AppDatabase? = null
        fun get(context: Context): AppDatabase = INSTANCE ?: synchronized(this) {
            INSTANCE ?: Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, "teahack_mlbb.db").build().also { INSTANCE = it }
        }
    }
}
