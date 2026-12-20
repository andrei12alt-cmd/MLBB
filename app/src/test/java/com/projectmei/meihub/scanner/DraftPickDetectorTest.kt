package com.projectmei.meihub.scanner

import com.projectmei.meihub.models.Hero
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DraftPickDetectorTest {
    private val hero = Hero(id = "tigreal", name = "Tigreal", roles = "Tank")

    @Test
    fun rejectsRosterAndCenterPreviewText() {
        val detector = DraftPickDetector()
        val result = detector.observe(
            listOf(DraftOcrLine("Tigreal", 430, 650, 570, 690)),
            listOf(hero), 1000, 1000, 1_000L
        )
        assertTrue(result.isEmpty())
    }

    @Test
    fun requiresStableExactHeroNameInsideTeamPickArea() {
        val detector = DraftPickDetector()
        val line = DraftOcrLine("Tigreal", 20, 380, 180, 420)
        assertTrue(detector.observe(listOf(line), listOf(hero), 1000, 1000, 1_000L).isEmpty())
        val confirmed = detector.observe(listOf(line), listOf(hero), 1000, 1000, 1_500L)
        assertEquals(1, confirmed.size)
        assertEquals("ALLY", confirmed.single().side)
        assertEquals("tigreal", confirmed.single().hero.id)
    }

    @Test
    fun doesNotAcceptHeroNameEmbeddedInOtherText() {
        val detector = DraftPickDetector()
        val line = DraftOcrLine("Tigreal selected", 20, 380, 180, 420)
        detector.observe(listOf(line), listOf(hero), 1000, 1000, 1_000L)
        assertTrue(detector.observe(listOf(line), listOf(hero), 1000, 1000, 2_000L).isEmpty())
    }

    @Test
    fun confirmsEnemyTopStripPickAndEmitsOnlyOnce() {
        val detector = DraftPickDetector()
        val line = DraftOcrLine("Tigreal", 820, 100, 950, 140)
        detector.observe(listOf(line), listOf(hero), 1000, 1000, 1_000L)
        val confirmed = detector.observe(listOf(line), listOf(hero), 1000, 1000, 1_500L)
        assertEquals("ENEMY", confirmed.single().side)
        assertTrue(detector.observe(listOf(line), listOf(hero), 1000, 1000, 2_000L).isEmpty())
    }
}
