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
            listOf(
                DraftOcrLine("Pick Phase", 450, 20, 550, 50),
                DraftOcrLine("Tigreal", 430, 650, 570, 690)
            ),
            listOf(hero), 1000, 1000, 1_000L
        )
        assertTrue(result.isEmpty())
    }

    @Test
    fun requiresStableExactHeroNameInsideTeamPickArea() {
        val detector = DraftPickDetector()
        val line = DraftOcrLine("Tigreal", 20, 380, 180, 420)
        val frame = listOf(DraftOcrLine("Pick Phase", 450, 20, 550, 50), line)
        assertTrue(detector.observe(frame, listOf(hero), 1000, 1000, 1_000L).isEmpty())
        val confirmed = detector.observe(frame, listOf(hero), 1000, 1000, 1_500L)
        assertEquals(1, confirmed.size)
        assertEquals("ALLY", confirmed.single().side)
        assertEquals("tigreal", confirmed.single().hero.id)
        assertEquals(1, confirmed.single().slot)
    }

    @Test
    fun doesNotAcceptHeroNameEmbeddedInOtherText() {
        val detector = DraftPickDetector()
        val frame = listOf(
            DraftOcrLine("Pick Phase", 450, 20, 550, 50),
            DraftOcrLine("Tigreal selected", 20, 380, 180, 420)
        )
        detector.observe(frame, listOf(hero), 1000, 1000, 1_000L)
        assertTrue(detector.observe(frame, listOf(hero), 1000, 1000, 2_000L).isEmpty())
    }

    @Test
    fun confirmsEnemyTopStripPickAndEmitsOnlyOnce() {
        val detector = DraftPickDetector()
        val line = DraftOcrLine("Tigreal", 820, 100, 950, 140)
        val frame = listOf(DraftOcrLine("Pick Phase", 450, 20, 550, 50), line)
        detector.observe(frame, listOf(hero), 1000, 1000, 1_000L)
        val confirmed = detector.observe(frame, listOf(hero), 1000, 1000, 1_500L)
        assertEquals("ENEMY", confirmed.single().side)
        assertEquals(3, confirmed.single().slot)
        assertTrue(detector.observe(frame, listOf(hero), 1000, 1000, 2_000L).isEmpty())
    }

    @Test
    fun neverRegistersHeroNamesDuringBanOrUnknownPhase() {
        val detector = DraftPickDetector()
        val heroLine = DraftOcrLine("Tigreal", 20, 380, 180, 420)
        val banFrame = listOf(DraftOcrLine("Ban Phase", 450, 20, 550, 50), heroLine)

        assertEquals(DraftPhase.BAN, detector.detectPhase(banFrame))
        assertTrue(detector.observe(banFrame, listOf(hero), 1000, 1000, 1_000L).isEmpty())
        assertEquals(DraftPhase.UNKNOWN, detector.detectPhase(listOf(heroLine)))
        assertTrue(detector.observe(listOf(heroLine), listOf(hero), 1000, 1000, 2_000L).isEmpty())
    }

    @Test
    fun missingCandidateOrPhaseChangeResetsTemporalConfirmation() {
        val detector = DraftPickDetector()
        val phase = DraftOcrLine("Pick Phase", 450, 20, 550, 50)
        val heroLine = DraftOcrLine("Tigreal", 20, 380, 180, 420)
        val visible = listOf(phase, heroLine)

        assertTrue(detector.observe(visible, listOf(hero), 1000, 1000, 1_000L).isEmpty())
        assertTrue(detector.observe(listOf(phase), listOf(hero), 1000, 1000, 1_500L).isEmpty())
        assertTrue(detector.observe(visible, listOf(hero), 1000, 1000, 2_000L).isEmpty())
        assertTrue(detector.observe(visible, listOf(hero), 1000, 1000, 2_449L).isEmpty())
        assertEquals(1, detector.observe(visible, listOf(hero), 1000, 1000, 2_450L).size)
    }

    @Test
    fun longOcrGapRestartsCandidateConfirmation() {
        val detector = DraftPickDetector()
        val frame = listOf(
            DraftOcrLine("Pick Phase", 450, 20, 550, 50),
            DraftOcrLine("Tigreal", 20, 380, 180, 420)
        )

        assertTrue(detector.observe(frame, listOf(hero), 1000, 1000, 1_000L).isEmpty())
        assertTrue(detector.observe(frame, listOf(hero), 1000, 1000, 4_000L).isEmpty())
        assertTrue(detector.observe(frame, listOf(hero), 1000, 1000, 4_449L).isEmpty())
        assertEquals(1, detector.observe(frame, listOf(hero), 1000, 1000, 4_450L).size)
    }

    @Test
    fun banPhaseTakesPrecedenceWhenPhaseLabelsConflict() {
        val detector = DraftPickDetector()
        assertEquals(
            DraftPhase.BAN,
            detector.detectPhase(
                listOf(
                    DraftOcrLine("Pick Phase", 450, 20, 550, 50),
                    DraftOcrLine("Ban Phase", 450, 60, 550, 90)
                )
            )
        )
    }
}
