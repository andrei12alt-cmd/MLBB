package com.teahack.mlbb.analysis

import com.teahack.mlbb.models.Hero

enum class Side { ALLY, ENEMY }

sealed interface PickResult {
    data class Placed(val state: DraftState, val side: Side, val slot: Int) : PickResult
    data class Duplicate(val hero: Hero, val takenBy: Side) : PickResult
    data object TeamFull : PickResult
}

/** Immutable 5v5 draft. Every hero can appear at most once across both teams. */
data class DraftState(
    val ally: List<Hero?> = List(TEAM_SIZE) { null },
    val enemy: List<Hero?> = List(TEAM_SIZE) { null }
) {
    fun team(side: Side) = if (side == Side.ALLY) ally else enemy
    val allyPicks get() = ally.filterNotNull()
    val enemyPicks get() = enemy.filterNotNull()
    val usedIds: Set<String> get() = (ally + enemy).mapNotNull { it?.id }.toSet()
    fun sideOf(heroId: String): Side? = when {
        ally.any { it?.id == heroId } -> Side.ALLY
        enemy.any { it?.id == heroId } -> Side.ENEMY
        else -> null
    }
    fun nextEmptySlot(side: Side): Int? = team(side).indexOfFirst { it == null }.takeIf { it >= 0 }
    fun isFull(side: Side) = nextEmptySlot(side) == null

    /**
     * Places [hero] on [side]. With a [slot], replaces whatever is there; otherwise uses the next
     * empty slot. A hero already used anywhere in the draft is rejected, except re-placing the same
     * hero into its own slot.
     */
    fun pick(side: Side, hero: Hero, slot: Int? = null): PickResult {
        val takenBy = sideOf(hero.id)
        val target = slot ?: nextEmptySlot(side) ?: return PickResult.TeamFull
        require(target in 0 until TEAM_SIZE) { "slot $target out of range" }
        if (takenBy != null && !(takenBy == side && team(side)[target]?.id == hero.id)) return PickResult.Duplicate(hero, takenBy)
        val updated = team(side).toMutableList().also { it[target] = hero }
        return PickResult.Placed(if (side == Side.ALLY) copy(ally = updated) else copy(enemy = updated), side, target)
    }

    fun clear(side: Side, slot: Int): DraftState {
        val updated = team(side).toMutableList().also { it[slot] = null }
        return if (side == Side.ALLY) copy(ally = updated) else copy(enemy = updated)
    }

    companion object { const val TEAM_SIZE = 5 }
}
