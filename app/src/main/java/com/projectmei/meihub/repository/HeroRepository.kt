package com.projectmei.meihub.repository

import com.projectmei.meihub.database.HeroDao
import com.projectmei.meihub.models.Hero
import kotlinx.coroutines.flow.Flow

class HeroRepository(
    private val dao: HeroDao,
    private val onlineSync: OnlineHeroSync = OnlineHeroSync()
) {
    val heroes: Flow<List<Hero>> = dao.observeAll()
    suspend fun search(query: String) = dao.search(query)
    suspend fun seedIfEmpty() {
        if (dao.count() == 0) syncOnline()
    }
    suspend fun updateCatalog(heroes: List<Hero>) = dao.upsertAll(heroes)

    /** Sync from the online source, then atomically replace the local offline cache. */
    suspend fun syncOnline(): Int {
        val latest = onlineSync.fetchHeroes()
        dao.replaceAll(latest)
        return latest.size
    }
}
