package com.projectmei.meihub.database

import androidx.room.*
import com.projectmei.meihub.models.Hero
import kotlinx.coroutines.flow.Flow

@Dao
interface HeroDao {
    @Query("SELECT * FROM heroes ORDER BY name") fun observeAll(): Flow<List<Hero>>
    @Query("SELECT * FROM heroes WHERE name LIKE '%' || :query || '%' ORDER BY name")
    suspend fun search(query: String): List<Hero>
    @Query("SELECT * FROM heroes WHERE id = :id LIMIT 1") suspend fun get(id: String): Hero?
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertAll(heroes: List<Hero>)
    @Query("DELETE FROM heroes") suspend fun deleteAll()
    @Transaction
    suspend fun replaceAll(heroes: List<Hero>) {
        deleteAll()
        upsertAll(heroes)
    }
    @Query("SELECT COUNT(*) FROM heroes") suspend fun count(): Int
}
