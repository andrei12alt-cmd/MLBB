package com.projectmei.meihub.analysis

import com.projectmei.meihub.models.Hero

data class Recommendation(val hero: Hero, val score: Int, val counters: List<String>, val explanation: String)
data class DraftAnalysis(val advantagePercent: Int, val recommendations: List<Recommendation>, val summary: String)

object DraftAnalyzer {
    fun analyze(ally: List<Hero>, enemy: List<Hero>, pool: List<Hero>, lane: String? = null): DraftAnalysis {
        val used = (ally + enemy).map { it.id }.toSet()
        val availablePool = pool.filterNot { it.id in used }
        val laneKey = lane?.lowercase()?.removeSuffix(" lane")
        val laneFiltered = if (laneKey.isNullOrBlank()) availablePool else availablePool.filter { hero ->
            val heroLanes = hero.tokens(hero.lanes)
            val roleTokens = hero.tokens(hero.roles)
            heroLanes.any { it.contains(laneKey) || laneKey.contains(it) } ||
                (heroLanes.isEmpty() && when (laneKey) {
                    "exp" -> roleTokens.any { it in listOf("fighter", "tank") }
                    "gold" -> roleTokens.any { it in listOf("marksman") }
                    "mid" -> roleTokens.any { it in listOf("mage") }
                    "jungle" -> roleTokens.any { it in listOf("assassin", "fighter") }
                    "roam" -> roleTokens.any { it in listOf("tank", "support") }
                    else -> false
                })
        }
        // If the catalog has no lane metadata for this lane, keep suggestions available
        // rather than showing an empty list.
        val available = laneFiltered.ifEmpty { availablePool }
        val scored = available.map { candidate ->
            val counterHits = enemy.filter { foe -> foe.tokens(foe.counters).contains(candidate.name.lowercase()) }
            val explicitCounter = enemy.count { foe -> candidate.tokens(candidate.counters).contains(foe.name.lowercase()) }
            val synergy = ally.count { mate -> candidate.tokens(candidate.synergies).contains(mate.name.lowercase()) || mate.tokens(mate.synergies).contains(candidate.name.lowercase()) }
            val roleNeed = if (ally.none { "tank" in it.tokens(it.roles) } && candidate.tokens(candidate.roles).any { it in listOf("tank","fighter") }) 15 else 0
            val ccNeed = if (ally.sumOf { it.crowdControl } < 5) candidate.crowdControl * 4 else 0
            val damageBalance = if (candidate.damageType.equals("Magic", true) && ally.count { it.damageType == "Physical" } >= 3) 10
                                else if (candidate.damageType == "Physical" && ally.count { it.damageType == "Magic" } >= 3) 10 else 0
            val score = (50 + explicitCounter * 12 + synergy * 8 + roleNeed + ccNeed + damageBalance).coerceIn(1,99)
            val counters = enemy.filter { candidate.tokens(candidate.counters).contains(it.name.lowercase()) }.map { it.name }
            Recommendation(candidate, score, counters, buildString {
                if (counters.isNotEmpty()) append("Counters ${counters.joinToString()}. ")
                if (synergy > 0) append("Synergizes with your current lineup. ")
                if (roleNeed > 0) append("Adds needed frontline. ")
                if (ccNeed > 0) append("Improves team crowd control. ")
                if (isEmpty()) append("Provides a flexible composition option.")
            })
        }.sortedByDescending { it.score }.take(3)
        val allyScore = teamScore(ally, enemy)
        val enemyScore = teamScore(enemy, ally)
        val advantage = (50 + ((allyScore - enemyScore) * 1.2).toInt()).coerceIn(5,95)
        return DraftAnalysis(advantage, scored, "Heuristic draft estimate only; not a statistically validated match win probability.")
    }

    private fun teamScore(team: List<Hero>, opponents: List<Hero>): Int {
        if (team.isEmpty()) return 0
        val roles = team.flatMap { it.tokens(it.roles) }.toSet()
        val counters = team.sumOf { h -> opponents.count { foe -> h.tokens(h.counters).contains(foe.name.lowercase()) } }
        return team.sumOf { it.crowdControl + it.durability + it.sustain } + roles.size * 2 + counters * 3
    }
}
