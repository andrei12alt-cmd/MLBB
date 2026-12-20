package com.teahack.mlbb.database

import androidx.room.*
import com.teahack.mlbb.models.HeroBracketStat
import com.teahack.mlbb.models.HeroMatchup
import kotlinx.coroutines.flow.Flow

@Dao
interface MatchupDao {
    @Query("SELECT * FROM matchups") fun observeAll(): Flow<List<HeroMatchup>>
    @Query("SELECT * FROM bracket_stats") fun observeBracketStats(): Flow<List<HeroBracketStat>>
    @Query("SELECT COUNT(DISTINCT heroId) FROM matchups") suspend fun heroesWithMatchups(): Int
    @Query("DELETE FROM matchups WHERE heroId = :heroId") suspend fun deleteMatchups(heroId: String)
    @Query("DELETE FROM bracket_stats WHERE heroId = :heroId") suspend fun deleteStats(heroId: String)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertMatchups(rows: List<HeroMatchup>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertStats(rows: List<HeroBracketStat>)

    /** Atomically replaces one hero's measured counters, so a failed fetch never leaves half data. */
    @Transaction
    suspend fun replaceForHero(heroId: String, matchups: List<HeroMatchup>, stats: List<HeroBracketStat>) {
        deleteMatchups(heroId); deleteStats(heroId)
        insertMatchups(matchups); insertStats(stats)
    }
}
