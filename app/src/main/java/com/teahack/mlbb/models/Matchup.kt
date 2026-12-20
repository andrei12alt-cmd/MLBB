package com.teahack.mlbb.models

import androidx.room.Entity

/** Rank brackets published by the counters source. */
enum class RankBracket(val key: String, val label: String) {
    ALL("all", "All ranks"), EPIC("epic", "Epic"), LEGEND("legend", "Legend"),
    MYTHIC("mythic", "Mythic"), HONOR("honor", "Mythical Honor"), GLORY("glory", "Mythical Glory");
    companion object { fun fromKey(key: String) = entries.firstOrNull { it.key == key } ?: ALL }
}

/**
 * Measured matchup: in [bracket], [heroId]'s win rate against [opponentId] differs from its
 * baseline by [advantage] percentage points (positive = heroId does better).
 */
@Entity(tableName = "matchups", primaryKeys = ["heroId", "opponentId", "bracket"])
data class HeroMatchup(val heroId: String, val opponentId: String, val bracket: String, val advantage: Double)

/** A hero's baseline win rate in a bracket, as published with its counters. */
@Entity(tableName = "bracket_stats", primaryKeys = ["heroId", "bracket"])
data class HeroBracketStat(val heroId: String, val bracket: String, val winRate: Double)

/** Key/value sync metadata (last sync time, source measurement date, ...). */
@Entity(tableName = "sync_info", primaryKeys = ["key"])
data class SyncInfo(val key: String, val value: String)

/** On-demand cached hero profile details (base stats, skills). */
@Entity(tableName = "hero_details", primaryKeys = ["heroId"])
data class HeroDetail(
    val heroId: String,
    val attackType: String,
    val resource: String,
    val damageType: String,
    /** "label=value" lines, exactly as published. */
    val baseStats: String,
    /** "name\u001Fdescription" lines. */
    val skills: String,
    val fetchedAt: Long
)
