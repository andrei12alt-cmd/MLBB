package com.teahack.mlbb.database

import androidx.room.*
import com.teahack.mlbb.models.Hero
import com.teahack.mlbb.models.HeroDetail
import com.teahack.mlbb.models.SyncInfo
import kotlinx.coroutines.flow.Flow

@Dao
interface HeroDao {
    @Query("SELECT * FROM heroes ORDER BY name") fun observeAll(): Flow<List<Hero>>
    @Query("SELECT * FROM heroes ORDER BY name") suspend fun all(): List<Hero>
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

    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putInfo(info: SyncInfo)
    @Query("SELECT * FROM sync_info") fun observeInfo(): Flow<List<SyncInfo>>

    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putDetail(detail: HeroDetail)
    @Query("SELECT * FROM hero_details WHERE heroId = :id LIMIT 1") suspend fun detail(id: String): HeroDetail?
}
