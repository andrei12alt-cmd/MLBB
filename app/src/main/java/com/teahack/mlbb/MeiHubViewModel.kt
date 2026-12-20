package com.teahack.mlbb

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.teahack.mlbb.analysis.*
import com.teahack.mlbb.database.AppDatabase
import com.teahack.mlbb.models.*
import com.teahack.mlbb.repository.CatalogInfo
import com.teahack.mlbb.repository.HeroRepository
import com.teahack.mlbb.repository.SeedSource
import com.teahack.mlbb.repository.SyncProgress
import com.teahack.mlbb.scanner.ScanState
import com.teahack.mlbb.scanner.ScannerBus
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

class MeiHubViewModel(app: Application) : AndroidViewModel(app) {
    private val db = AppDatabase.get(app)
    val repository = HeroRepository(
        db.heroDao(), db.matchupDao(),
        seed = SeedSource { name -> runCatching { app.assets.open(name).bufferedReader().use { it.readText() } }.getOrNull() }
    )

    val heroes: StateFlow<List<Hero>> = repository.heroes.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val matchupRows: StateFlow<List<HeroMatchup>> = (repository.matchups ?: flowOf(emptyList())).stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val bracketStats: StateFlow<List<HeroBracketStat>> = (repository.bracketStats ?: flowOf(emptyList())).stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val info: StateFlow<CatalogInfo> = repository.info.stateIn(viewModelScope, SharingStarted.Eagerly, CatalogInfo(null, null, null))
    val scan: StateFlow<ScanState> = ScannerBus.state

    val draft = MutableStateFlow(DraftState())
    private val history = ArrayDeque<DraftState>()
    val bracket = MutableStateFlow(RankBracket.ALL)
    val status = MutableStateFlow("Loading hero catalog…")
    val syncProgress = MutableStateFlow<SyncProgress?>(null)
    val autoApplyScan = MutableStateFlow(true)

    val matchupIndex: StateFlow<MatchupIndex> = combine(matchupRows, bracket) { rows, b -> MatchupIndex(rows, b.key) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, MatchupIndex.EMPTY)

    val analysis: StateFlow<DraftAnalysis> = combine(draft, heroes, matchupIndex) { d, pool, idx ->
        DraftAnalyzer.analyze(d.allyPicks, d.enemyPicks, pool, idx)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, DraftAnalyzer.analyze(emptyList(), emptyList(), emptyList()))

    init {
        viewModelScope.launch {
            runCatching { repository.seedIfEmpty() }
                .onSuccess { status.value = "Offline catalog ready" }
                .onFailure { status.value = "No cached catalog — connect and tap Sync (${it.message})" }
        }
        // Automatic scanner: place newly detected heroes into the draft.
        viewModelScope.launch {
            ScannerBus.state.map { it.detections }.distinctUntilChanged().collect { found ->
                if (autoApplyScan.value && found.isNotEmpty()) applyDetections()
            }
        }
    }

    fun pick(side: Side, hero: Hero, slot: Int? = null): PickResult {
        val result = draft.value.pick(side, hero, slot)
        when (result) {
            is PickResult.Placed -> { push(); draft.value = result.state; status.value = "${hero.name} → ${side.label()} P${result.slot + 1}" }
            is PickResult.Duplicate -> status.value = "${hero.name} is already on the ${result.takenBy.label()} team"
            PickResult.TeamFull -> status.value = "${side.label()} team is full"
        }
        return result
    }

    fun clearSlot(side: Side, slot: Int) { if (draft.value.team(side)[slot] != null) { push(); draft.value = draft.value.clear(side, slot) } }
    fun undo() { history.removeLastOrNull()?.let { draft.value = it; status.value = "Undone" } }
    fun reset() { push(); draft.value = DraftState(); status.value = "Draft reset" }
    private fun push() { history.addLast(draft.value); while (history.size > 30) history.removeFirst() }

    fun applyDetections(): Int {
        var placed = 0
        var state = draft.value
        for (d in ScannerBus.state.value.detections.sortedBy { it.yFraction }) {
            val side = d.side ?: continue
            if (state.sideOf(d.hero.id) != null) continue
            val r = state.pick(side, d.hero)
            if (r is PickResult.Placed) { state = r.state; placed++ }
        }
        if (placed > 0) { push(); draft.value = state; status.value = "Scanner placed $placed hero(es)" }
        return placed
    }

    fun sync() {
        if (syncProgress.value != null) return
        viewModelScope.launch {
            status.value = "Connecting to online hero database…"
            syncProgress.value = SyncProgress("Starting", 0, 1)
            runCatching { repository.syncFull { syncProgress.value = it } }
                .onSuccess { r ->
                    status.value = "Synced ${r.heroes} heroes • counters ${r.countersUpdated} updated" +
                        (if (r.countersFailed > 0) ", ${r.countersFailed} kept from cache" else "")
                }
                .onFailure { e -> status.value = "Sync failed • ${e.message ?: "network error"} • using offline cache" }
            syncProgress.value = null
        }
    }

    suspend fun detail(heroId: String, refresh: Boolean = false) = repository.detail(heroId, refresh)
}

fun Side.label() = if (this == Side.ALLY) "your" else "enemy"
