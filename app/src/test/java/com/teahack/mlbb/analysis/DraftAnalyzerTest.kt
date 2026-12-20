package com.projectmei.meihub.analysis

import com.projectmei.meihub.models.Hero
import org.junit.Assert.assertTrue
import org.junit.Test

class DraftAnalyzerTest {
    @Test fun recommendationsExcludeAlreadyPickedHeroes() {
        val picked = Hero("a","Atlas","Tank",crowdControl=3)
        val pool = listOf(picked, Hero("b","Aurora","Mage",crowdControl=3), Hero("c","Layla","Marksman"))
        val result = DraftAnalyzer.analyze(listOf(picked), emptyList(), pool)
        assertTrue(result.recommendations.none { it.hero.id == "a" })
    }
    @Test fun advantageRemainsBounded() {
        val hero = Hero("a","Atlas","Tank",crowdControl=3)
        val result = DraftAnalyzer.analyze(listOf(hero), emptyList(), listOf(hero))
        assertTrue(result.advantagePercent in 5..95)
    }
}
