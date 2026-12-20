package com.teahack.mlbb.repository

import com.teahack.mlbb.database.HeroDao
import com.teahack.mlbb.database.MatchupDao
import com.teahack.mlbb.models.*
import com.teahack.mlbb.remote.MlbbDexParser
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONObject

/** Reads bundled seed files (a dated MLBBDex snapshot shipped in assets/seed). */
fun interface SeedSource { fun read(name: String): String? }

data class SyncResult(val heroes: Int, val countersUpdated: Int, val countersFailed: Int, val rankingsMeasuredAt: String?)
data class SyncProgress(val stage: String, val done: Int, val total: Int)
data class CatalogInfo(val lastSyncMillis: Long?, val rankingsMeasuredAt: String?, val dataOrigin: String?)

class HeroRepository(
    private val dao: HeroDao,
    private val matchupDao: MatchupDao? = null,
    private val onlineSync: OnlineHeroSync = OnlineHeroSync(),
    private val seed: SeedSource? = null
) {
    val heroes: Flow<List<Hero>> = dao.observeAll()
    val matchups: Flow<List<HeroMatchup>>? = matchupDao?.observeAll()
    val bracketStats: Flow<List<HeroBracketStat>>? = matchupDao?.observeBracketStats()
    val info: Flow<CatalogInfo> = dao.observeInfo().map { rows ->
        val m = rows.associate { it.key to it.value }
        CatalogInfo(m[KEY_LAST_SYNC]?.toLongOrNull(), m[KEY_MEASURED_AT], m[KEY_ORIGIN])
    }

    suspend fun search(query: String) = dao.search(query)

    /** First launch: load the bundled snapshot so the app works offline; fall back to online sync. */
    suspend fun seedIfEmpty() {
        if (dao.count() > 0) return
        if (!loadSeed()) syncOnline()
    }

    suspend fun updateCatalog(heroes: List<Hero>) = dao.upsertAll(heroes)

    private suspend fun loadSeed(): Boolean {
        val src = seed ?: return false
        val heroesJson = src.read("seed/heroes.json") ?: return false
        val heroes = runCatching { MlbbDexParser.parseHeroes(heroesJson) }.getOrNull() ?: return false
        val rankings = src.read("seed/rankings.json")?.let { runCatching { MlbbDexParser.parseRankings(it) }.getOrNull() }
        dao.replaceAll(MlbbDexParser.applyRankings(heroes, rankings))
        rankings?.measuredAt?.let { dao.putInfo(SyncInfo(KEY_MEASURED_AT, it)) }
        dao.putInfo(SyncInfo(KEY_ORIGIN, "Bundled snapshot"))
        val counters = src.read("seed/counters.json")
        val mDao = matchupDao
        if (counters != null && mDao != null) runCatching {
            val data = JSONObject(counters).getJSONObject("data")
            for (slug in data.keys()) {
                val snap = MlbbDexParser.parseCounters(slug, data.getJSONObject(slug))
                mDao.replaceForHero(slug, snap.matchups, snap.stats)
            }
        }
        return true
    }

    /**
     * Sync from the online source. Heroes + rankings are fetched first and atomically replace the
     * roster; measured counters are then refreshed hero by hero at a polite rate. Any hero whose
     * counters fail keeps its previously cached counters.
     */
    suspend fun syncOnline(includeCounters: Boolean = true, onProgress: (SyncProgress) -> Unit = {}): Int =
        syncFull(includeCounters, onProgress).heroes

    suspend fun syncFull(includeCounters: Boolean = true, onProgress: (SyncProgress) -> Unit = {}): SyncResult {
        onProgress(SyncProgress("Downloading roster", 0, 1))
        val latest = onlineSync.fetchHeroes()
        val rankings = runCatching { onlineSync.fetchRankings() }.getOrNull()
        val merged = MlbbDexParser.applyRankings(latest, rankings)
        dao.replaceAll(merged)
        rankings?.measuredAt?.let { dao.putInfo(SyncInfo(KEY_MEASURED_AT, it)) }
        dao.putInfo(SyncInfo(KEY_LAST_SYNC, System.currentTimeMillis().toString()))
        dao.putInfo(SyncInfo(KEY_ORIGIN, if (rankings != null) "Online sync" else "Online sync (rankings unavailable)"))
        var ok = 0; var failed = 0
        val mDao = matchupDao
        if (includeCounters && mDao != null) {
            merged.forEachIndexed { i, hero ->
                onProgress(SyncProgress("Measured counters", i, merged.size))
                runCatching { onlineSync.fetchCounters(hero.id) }
                    .onSuccess { mDao.replaceForHero(hero.id, it.matchups, it.stats); ok++ }
                    .onFailure { failed++ }
                delay(COUNTER_REQUEST_SPACING_MS)
            }
            onProgress(SyncProgress("Done", merged.size, merged.size))
        }
        return SyncResult(merged.size, ok, failed, rankings?.measuredAt)
    }

    /** Hero profile details (base stats, skills): cached after first online fetch. */
    suspend fun detail(heroId: String, refresh: Boolean = false): Result<HeroDetail> {
        val cached = dao.detail(heroId)
        if (cached != null && !refresh) return Result.success(cached)
        return runCatching { onlineSync.fetchDetail(heroId).also { dao.putDetail(it) } }
            .recoverCatching { e -> cached ?: throw e }
    }

    companion object {
        const val KEY_LAST_SYNC = "last_sync"
        const val KEY_MEASURED_AT = "rankings_measured_at"
        const val KEY_ORIGIN = "data_origin"
        /** The source answers HTTP 429 to bursts; ~3 requests/s stays under its limit. */
        const val COUNTER_REQUEST_SPACING_MS = 350L
    }
}
