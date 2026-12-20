package com.teahack.mlbb.scanner.experimental

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ExperimentalSkillScannerTest {
    private fun candidate(
        type: SkillCueType = SkillCueType.ULTIMATE,
        confidence: Float = 0.95f,
        observedAt: Long = 10_000L
    ) = SkillCueCandidate(
        enemyKey = "enemy-1",
        enemyLabel = "Enemy mage",
        abilityLabel = "Ultimate",
        type = type,
        confidence = confidence,
        evidence = "visible ability icon changed",
        observedAtMillis = observedAt
    )

    @Test fun disabledByDefaultAndDoesNotEmitAlerts() {
        val scanner = ExperimentalSkillScanner()
        assertTrue(scanner.process(listOf(candidate()), 10_000L).isEmpty())
    }

    @Test fun emitsHighConfidenceVisualCandidateWhenEnabled() {
        val scanner = ExperimentalSkillScanner(enabled = true)
        val alerts = scanner.process(listOf(candidate()), 10_000L)
        assertEquals(1, alerts.size)
        assertTrue(alerts.single().experimental)
    }

    @Test fun rejectsLowConfidenceAndMissingEvidence() {
        val scanner = ExperimentalSkillScanner(enabled = true)
        val weak = candidate(confidence = 0.6f)
        val noEvidence = candidate().copy(evidence = " ")
        assertTrue(scanner.process(listOf(weak, noEvidence), 10_000L).isEmpty())
    }

    @Test fun appliesPerCueCooldown() {
        val scanner = ExperimentalSkillScanner(enabled = true)
        assertEquals(1, scanner.process(listOf(candidate()), 10_000L).size)
        assertTrue(scanner.process(listOf(candidate(observedAt = 20_000L)), 20_000L).isEmpty())
        assertEquals(1, scanner.process(listOf(candidate(observedAt = 56_000L)), 56_000L).size)
    }

    @Test fun rejectsStaleCandidates() {
        val scanner = ExperimentalSkillScanner(enabled = true)
        assertTrue(scanner.process(listOf(candidate(observedAt = 1_000L)), 10_000L).isEmpty())
    }
}
