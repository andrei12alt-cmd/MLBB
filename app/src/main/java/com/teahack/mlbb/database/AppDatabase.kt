package com.projectmei.meihub.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import com.projectmei.meihub.models.Hero

@Database(entities = [Hero::class], version = 1, exportSchema = true)
abstract class AppDatabase : RoomDatabase() {
    abstract fun heroDao(): HeroDao
    companion object {
        @Volatile private var INSTANCE: AppDatabase? = null
        fun get(context: Context): AppDatabase = INSTANCE ?: synchronized(this) {
            INSTANCE ?: Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, "project_mei.db").build().also { INSTANCE = it }
        }
    }
}
