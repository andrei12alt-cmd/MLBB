package com.teahack.mlbb.analysis

import com.teahack.mlbb.models.Hero
import com.teahack.mlbb.models.HeroMatchup
import org.junit.Assert.*
import org.junit.Test

class SmartAnalyzerTest {
    private fun h(id: String, roles: String, lanes: String, dmg: String = "Physical", dur: Int? = 5, cc: Int? = 5, wr: Double? = null) =
        Hero(id, id.replaceFirstChar { it.uppercase() }, roles, lanes = lanes, damageType = dmg, durabilityRating = dur, abilityEffectsRating = cc, winRate = wr)

    private val enemyMm = h("layla", "Marksman", "Gold")
    private val counter = h("saber", "Assassin", "Jungle")
    private val neutral = h("zilong", "Fighter", "Jungle")

    @Test fun measuredCounterRanksHigher() {
        val idx = MatchupIndex(listOf(HeroMatchup("saber", "layla", "all", 4.0)))
        val r = DraftAnalyzer.analyze(emptyList(), listOf(enemyMm), listOf(enemyMm, counter, neutral), idx)
        assertEquals("saber", r.recommendations.first().hero.id)
        assertEquals(4.0, r.recommendations.first().counterPoints!!, 0.001)
        assertTrue(r.recommendations.first().explanation.contains("Layla"))
    }

    @Test fun reverseViewIsUsedAndNegated() {
        // Layla's published "weak" entry against Saber implies Saber is strong vs Layla.
        val idx = MatchupIndex(listOf(HeroMatchup("layla", "saber", "all", -3.0)))
        assertEquals(3.0, idx.advantage("saber", "layla")!!, 0.001)
        assertNull(idx.advantage("zilong", "layla"))
    }

    @Test fun bracketFilterApplies() {
        val idx = MatchupIndex(listOf(HeroMatchup("saber", "layla", "glory", 4.0)), "all")
        assertNull(idx.advantage("saber", "layla"))
    }

    @Test fun missingLaneIsPreferred() {
        val ally = listOf(h("tigreal", "Tank", "Roam", dur = 9, cc = 9), h("lancelot", "Assassin", "Jungle"))
        val gold = h("miya", "Marksman", "Gold")
        val roam = h("franco", "Tank", "Roam", dur = 9, cc = 9)
        val r = DraftAnalyzer.analyze(ally, emptyList(), ally + gold + roam)
        assertTrue(r.recommendations.indexOfFirst { it.hero.id == "miya" } < r.recommendations.indexOfFirst { it.hero.id == "franco" })
        assertFalse("Gold" in r.allyReport!!.coveredLanes)
    }

    @Test fun noRecommendationsWhenTeamFull() {
        val ally = (1..5).map { h("a$it", "Fighter", "Exp") }
        val r = DraftAnalyzer.analyze(ally, emptyList(), ally + h("x", "Mage", "Mid"))
        assertTrue(r.recommendations.isEmpty())
    }

    @Test fun matchupAnswersListPositiveCountersOnly() {
        val idx = MatchupIndex(listOf(HeroMatchup("saber", "layla", "all", 2.5), HeroMatchup("zilong", "layla", "all", -1.0)))
        val r = DraftAnalyzer.analyze(emptyList(), listOf(enemyMm), listOf(enemyMm, counter, neutral), idx)
        assertEquals(listOf("saber"), r.matchupAnswers.single().answers.map { it.first.id })
    }

    @Test fun measuredEdgeSumsPairs() {
        val idx = MatchupIndex(listOf(HeroMatchup("saber", "layla", "all", 2.0)))
        val r = DraftAnalyzer.analyze(listOf(counter), listOf(enemyMm), listOf(counter, enemyMm), idx)
        assertEquals(2.0, r.measuredEdge!!, 0.001)
        assertTrue(r.advantagePercent in 5..95)
    }

    @Test fun noMeasuredDataMeansNullEdge() {
        val r = DraftAnalyzer.analyze(listOf(counter), listOf(enemyMm), listOf(counter, enemyMm, neutral))
        assertNull(r.measuredEdge)
        assertNull(r.recommendations.first().counterPoints)
    }

    @Test fun laneAssignmentPrefersSingleLaneHeroes() {
        val flex = h("flex", "Fighter", "Exp,Jungle")
        val jg = h("jg", "Assassin", "Jungle")
        val lanes = DraftAnalyzer.assignLanes(listOf(flex, jg))
        assertEquals("jg", lanes["Jungle"]!!.id)
        assertEquals("flex", lanes["Exp"]!!.id)
    }
}
