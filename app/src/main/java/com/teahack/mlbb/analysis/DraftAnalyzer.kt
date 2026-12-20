package com.teahack.mlbb.analysis

import com.teahack.mlbb.models.Hero
import com.teahack.mlbb.models.HeroMatchup
import kotlin.math.roundToInt

/**
 * Measured head-to-head data: advantage(a, b) = how many win-rate points hero a gains (or loses)
 * against hero b, relative to its baseline. Combines a's published view and b's published view.
 */
class MatchupIndex(rows: List<HeroMatchup>, val bracket: String = "all") {
    private val map: Map<Pair<String, String>, Double> =
        rows.asSequence().filter { it.bracket == bracket }.associate { (it.heroId to it.opponentId) to it.advantage }
    val isEmpty get() = map.isEmpty()
    fun advantage(a: String, b: String): Double? {
        val direct = map[a to b]
        val reverse = map[b to a]?.let { -it }
        val values = listOfNotNull(direct, reverse)
        return if (values.isEmpty()) null else values.average()
    }
    companion object { val EMPTY = MatchupIndex(emptyList()) }
}

data class Recommendation(
    val hero: Hero,
    val score: Int,
    val counters: List<String>,
    val explanation: String,
    /** Sum of measured win-rate points vs the current enemy picks (null = no measured data). */
    val counterPoints: Double? = null,
    val compositionPoints: Int = 0,
    val metaPoints: Int = 0,
    val threats: List<String> = emptyList()
)

data class MatchupAnswer(val enemy: Hero, val answers: List<Pair<Hero, Double>>)

data class TeamReport(
    val coveredLanes: Map<String, Hero>,
    val missingLanes: List<String>,
    val magicCount: Int,
    val physicalCount: Int,
    val hasFrontline: Boolean,
    val hasHardEngage: Boolean,
    val warnings: List<String>
)

data class DraftAnalysis(
    val advantagePercent: Int,
    val recommendations: List<Recommendation>,
    val summary: String,
    val allyReport: TeamReport? = null,
    val enemyReport: TeamReport? = null,
    val matchupAnswers: List<MatchupAnswer> = emptyList(),
    /** Net measured win-rate points of ally picks vs enemy picks (null when no measured data). */
    val measuredEdge: Double? = null,
    val usedMeasuredData: Boolean = false
)

object DraftAnalyzer {
    val LANES = listOf("Gold", "Exp", "Mid", "Jungle", "Roam")

    fun analyze(
        ally: List<Hero>,
        enemy: List<Hero>,
        pool: List<Hero>,
        matchups: MatchupIndex = MatchupIndex.EMPTY,
        limit: Int = 5
    ): DraftAnalysis {
        val used = (ally + enemy).map { it.id }.toSet()
        val available = pool.filterNot { it.id in used }
        val allyReport = teamReport(ally)
        val enemyReport = teamReport(enemy)
        val teamFull = ally.size >= 5

        val scored = if (teamFull) emptyList() else available.map { candidate ->
            score(candidate, ally, enemy, allyReport, matchups)
        }.sortedWith(compareByDescending<Recommendation> { it.score }.thenBy { it.hero.name }).take(limit)

        val answers = enemy.map { foe ->
            MatchupAnswer(foe, available.mapNotNull { c -> matchups.advantage(c.id, foe.id)?.takeIf { it > 0 }?.let { c to it } }
                .sortedByDescending { it.second }.take(3))
        }.filter { it.answers.isNotEmpty() }

        val pairs = ally.flatMap { a -> enemy.mapNotNull { e -> matchups.advantage(a.id, e.id) } }
        val measuredEdge = if (pairs.isEmpty()) null else pairs.sum()
        val allyScore = teamScore(ally, enemy, allyReport)
        val enemyScore = teamScore(enemy, ally, enemyReport)
        val advantage = (50 + ((allyScore - enemyScore) * 1.2) + (measuredEdge ?: 0.0) * 1.5).roundToInt().coerceIn(5, 95)

        val summary = buildString {
            append("Heuristic draft estimate only; not a statistically validated match win probability.")
            if (measuredEdge != null) append(" Measured head-to-head edge: ${fmt(measuredEdge)} win-rate pts across ${pairs.size} pairings.")
        }
        return DraftAnalysis(advantage, scored, summary, allyReport, enemyReport, answers, measuredEdge, !matchups.isEmpty)
    }

    private fun score(c: Hero, ally: List<Hero>, enemy: List<Hero>, report: TeamReport, m: MatchupIndex): Recommendation {
        // 1. Measured counters (win-rate points vs each enemy), plus legacy explicit counter lists.
        val perEnemy = enemy.mapNotNull { e -> m.advantage(c.id, e.id)?.let { e to it } }
        val counterPts = if (perEnemy.isEmpty()) null else perEnemy.sumOf { it.second }
        val beaten = perEnemy.filter { it.second >= 1.0 }.map { it.first.name }
        val threats = perEnemy.filter { it.second <= -1.0 }.map { it.first.name }
        val legacyCounters = enemy.filter { c.tokens(c.counters).contains(it.name.lowercase()) }.map { it.name }
        val counterScore = ((counterPts ?: 0.0) * 5).roundToInt() + legacyCounters.size * 12

        // 2. Composition fit / synergy (rule-based heuristic, not measured).
        var comp = 0
        val reasons = mutableListOf<String>()
        val fillsLane = c.laneList.firstOrNull { it in report.missingLanes }
        if (ally.isNotEmpty() && report.missingLanes.isNotEmpty()) {
            if (fillsLane != null) { comp += 12; reasons += "Fills ${fillsLane} lane" }
            else if (c.laneList.isNotEmpty()) comp -= 8
        }
        val legacySynergy = ally.count { mate -> c.tokens(c.synergies).contains(mate.name.lowercase()) || mate.tokens(mate.synergies).contains(c.name.lowercase()) }
        if (legacySynergy > 0) { comp += legacySynergy * 8; reasons += "Listed synergy with your lineup" }
        if (ally.isNotEmpty() && !report.hasFrontline && isFrontline(c)) { comp += 10; reasons += "Adds needed frontline" }
        if (ally.isNotEmpty() && !report.hasHardEngage && isEngage(c)) { comp += 6; reasons += "Adds crowd control / engage" }
        if (c.damageType.equals("Magic", true) && report.physicalCount >= 3 && report.magicCount == 0) { comp += 8; reasons += "Balances damage with magic" }
        if (c.damageType.equals("Physical", true) && report.magicCount >= 3 && report.physicalCount == 0) { comp += 8; reasons += "Balances damage with physical" }
        // Legacy 0-3 attributes (only meaningful when a source provided them).
        if (c.abilityEffectsRating == null && ally.sumOf { it.crowdControl } < 5 && c.crowdControl > 1) comp += c.crowdControl * 3

        // 3. Current meta (ranked win rate). Skipped for low-sample heroes.
        val meta = c.winRate?.takeIf { !c.lowSample }?.let { ((it - 50.0) * 2).roundToInt().coerceIn(-8, 8) } ?: 0

        val score = (50 + counterScore + comp + meta).coerceIn(1, 99)
        val explanation = buildString {
            if (beaten.isNotEmpty()) append("Strong vs ${beaten.joinToString()}. ")
            if (legacyCounters.isNotEmpty()) append("Counters ${legacyCounters.joinToString()}. ")
            if (threats.isNotEmpty()) append("Weak vs ${threats.joinToString()}. ")
            reasons.forEach { append(it).append(". ") }
            if (meta >= 3) append("Strong current win rate. ")
            if (isEmpty()) append("Provides a flexible composition option.")
        }.trim()
        return Recommendation(c, score, beaten + legacyCounters, explanation, counterPts, comp, meta, threats)
    }

    fun teamReport(team: List<Hero>): TeamReport {
        val covered = assignLanes(team)
        val missing = LANES.filterNot { it in covered.keys }
        val magic = team.count { it.damageType.equals("Magic", true) }
        val physical = team.count { it.damageType.equals("Physical", true) }
        val frontline = team.any(::isFrontline)
        val engage = team.any(::isEngage)
        val warnings = buildList {
            if (team.size >= 3 && !frontline) add("No frontline yet")
            if (team.size >= 3 && magic == 0 && team.none { it.damageType.equals("Mixed", true) }) add("All physical damage — easy to itemize against")
            if (team.size >= 3 && physical == 0 && team.none { it.damageType.equals("Mixed", true) }) add("All magic damage — easy to itemize against")
            if (team.size >= 4 && !engage) add("Little crowd control")
            if (team.size == 5 && missing.isNotEmpty()) add("Uncovered lanes: ${missing.joinToString()}")
        }
        return TeamReport(covered, if (team.isEmpty()) LANES else missing, magic, physical, frontline, engage, warnings)
    }

    /** Greedy lane assignment: heroes with fewer lane options are placed first. */
    fun assignLanes(team: List<Hero>): Map<String, Hero> {
        val result = linkedMapOf<String, Hero>()
        team.sortedBy { h -> h.laneList.size.takeIf { it > 0 } ?: 99 }.forEach { h ->
            h.laneList.firstOrNull { it in LANES && it !in result.keys }?.let { result[it] = h }
        }
        return result
    }

    private fun isFrontline(h: Hero) = h.hasRole("Tank") || (h.durabilityRating ?: 0) >= 7 ||
        (h.durabilityRating == null && (h.tokens(h.roles).any { it == "tank" || it == "fighter" }))
    private fun isEngage(h: Hero) = (h.abilityEffectsRating ?: 0) >= 7 ||
        h.specializations.contains("Crowd Control", true) || h.specializations.contains("Initiator", true) || h.crowdControl >= 3

    private fun teamScore(team: List<Hero>, opponents: List<Hero>, report: TeamReport): Double {
        if (team.isEmpty()) return 0.0
        val legacyCounters = team.sumOf { h -> opponents.count { foe -> h.tokens(h.counters).contains(foe.name.lowercase()) } }
        val lanes = report.coveredLanes.size * 2
        val structure = (if (report.hasFrontline) 3 else 0) + (if (report.hasHardEngage) 2 else 0)
        val legacy = team.sumOf { it.crowdControl + it.durability + it.sustain } / 3.0
        val meta = team.mapNotNull { h -> h.winRate?.takeIf { !h.lowSample }?.let { it - 50.0 } }.sum() * 0.5
        return lanes + structure + legacy + legacyCounters * 3 + meta - report.warnings.size * 2
    }

    fun fmt(v: Double): String = (if (v >= 0) "+" else "") + String.format(java.util.Locale.ROOT, "%.1f", v)
}
