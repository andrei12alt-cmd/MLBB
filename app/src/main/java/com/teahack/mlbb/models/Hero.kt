package com.teahack.mlbb.models

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * A hero in the local catalog. Values come from the online source (MLBBDex / Mobile Legends Wiki /
 * ranked statistics). Nullable numeric fields mean "not provided by the source"; they are never guessed.
 */
@Entity(tableName = "heroes")
data class Hero(
    @PrimaryKey val id: String,
    val name: String,
    val roles: String,
    val specializations: String = "",
    val damageType: String = "Mixed",
    val crowdControl: Int = 1,
    val mobility: Int = 1,
    val durability: Int = 1,
    val sustain: Int = 1,
    val lanes: String = "",
    val counters: String = "",
    val synergies: String = "",
    val portraitUrl: String = "",
    val title: String = "",
    val iconUrl: String = "",
    // Wiki ratings, 0-10 scale. Null when the source omits them.
    val offenseRating: Int? = null,
    val durabilityRating: Int? = null,
    val abilityEffectsRating: Int? = null,
    val difficultyRating: Int? = null,
    // Ranked statistics (percent). Null when the source has no measurement.
    val winRate: Double? = null,
    val pickRate: Double? = null,
    val banRate: Double? = null,
    val tier: String? = null,
    val lowSample: Boolean = false
) {
    fun tokens(value: String) = value.split(",").map { it.trim().lowercase() }.filter { it.isNotBlank() }
    val roleList: List<String> get() = roles.split(",").map { it.trim() }.filter { it.isNotBlank() }
    val laneList: List<String> get() = lanes.split(",").map { it.trim() }.filter { it.isNotBlank() }
    fun hasRole(role: String) = roleList.any { it.equals(role, true) }
}
