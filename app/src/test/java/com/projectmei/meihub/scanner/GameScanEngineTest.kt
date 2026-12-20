package com.projectmei.meihub.scanner

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GameScanEngineTest {
    @Test
    fun scanRegionsUseIndependentIntervals() {
        val engine = GameScanEngine()
        assertEquals(
            setOf(ScanRegion.MINIMAP, ScanRegion.MATCH_TIMER, ScanRegion.KDA_AND_GOLD),
            engine.dueRegions(1_000L)
        )
        engine.shouldAnalyze(ScanRegion.MINIMAP, 10, 1_000L)
        engine.shouldAnalyze(ScanRegion.MATCH_TIMER, 20, 1_000L)
        engine.shouldAnalyze(ScanRegion.KDA_AND_GOLD, 30, 1_000L)

        assertEquals(setOf(ScanRegion.MINIMAP), engine.dueRegions(1_500L))
        assertEquals(setOf(ScanRegion.MINIMAP, ScanRegion.MATCH_TIMER), engine.dueRegions(2_000L))
        assertEquals(
            setOf(ScanRegion.MINIMAP, ScanRegion.MATCH_TIMER, ScanRegion.KDA_AND_GOLD),
            engine.dueRegions(3_000L)
        )
    }

    @Test
    fun unchangedRegionFingerprintSkipsAnalysis() {
        val engine = GameScanEngine()
        assertTrue(engine.shouldAnalyze(ScanRegion.MATCH_TIMER, 123, 1_000L))
        assertFalse(engine.shouldAnalyze(ScanRegion.MATCH_TIMER, 123, 2_000L))
        assertTrue(engine.shouldAnalyze(ScanRegion.MATCH_TIMER, 124, 3_000L))
    }

    @Test
    fun failedRegionCanRetryEvenWhenFingerprintIsUnchanged() {
        val engine = GameScanEngine()
        assertTrue(engine.shouldAnalyze(ScanRegion.MATCH_TIMER, 123, 1_000L))
        engine.invalidateFingerprint(ScanRegion.MATCH_TIMER)
        assertTrue(engine.shouldAnalyze(ScanRegion.MATCH_TIMER, 123, 2_000L))
    }

    @Test
    fun cumulativeReadingsRejectBackwardsGlitchesAndKeepLastValid() {
        val engine = GameScanEngine()
        engine.accept(MatchReadings(timerSeconds = 120, kills = 3, deaths = 1, assists = 4, gold = 5_000))

        val update = engine.accept(
            MatchReadings(timerSeconds = 118, kills = 2, deaths = 1, assists = 5, gold = 4_200)
        )

        assertEquals(setOf("timer", "kills"), update.rejectedFields)
        assertEquals(120, update.accepted.timerSeconds)
        assertEquals(3, update.accepted.kills)
        assertEquals(4_200, update.accepted.gold)
        assertEquals(5, update.accepted.assists)
    }

    @Test
    fun minimapTrackerKeepsEnemyIdsAcrossNearbySightings() {
        val tracker = MinimapEnemyTracker(matchRadius = .15f)
        val first = tracker.update(listOf(MinimapPoint(.2f, .3f), MinimapPoint(.8f, .7f)), 1_000L)
        val second = tracker.update(listOf(MinimapPoint(.21f, .31f), MinimapPoint(.79f, .69f)), 1_500L)

        assertEquals(2, first.visibleEnemyCount)
        assertEquals(2, second.visibleEnemyCount)
        assertEquals(first.sightings.map { it.id }.toSet(), second.sightings.map { it.id }.toSet())
    }

    @Test
    fun staleMinimapSightingsDoNotReuseEnemyIdentity() {
        val tracker = MinimapEnemyTracker(matchRadius = .15f, maxMatchAgeMs = 1_000L)
        val first = tracker.update(listOf(MinimapPoint(.2f, .3f)), 1_000L)
        val later = tracker.update(listOf(MinimapPoint(.21f, .31f)), 3_000L)

        assertTrue(first.sightings.isNotEmpty())
        assertEquals(1, later.visibleEnemyCount)
        assertFalse(first.sightings.first().id == later.sightings.first().id)
    }


    @Test
    fun minimapSeparatesVisibleEnemiesFromLastSeenIntel() {
        val tracker = MinimapEnemyTracker(matchRadius = .15f)
        val first = tracker.update(listOf(MinimapPoint(.2f, .3f)), 1_000L)
        val second = tracker.update(emptyList(), 1_500L)

        assertEquals(1, first.visibleEnemyCount)
        assertEquals(1, first.visibleSightings.size)
        assertEquals(0, second.visibleEnemyCount)
        assertTrue(second.visibleSightings.isEmpty())
        assertEquals(1, second.sightings.size)
        assertEquals(first.visibleSightings.first().id, second.sightings.first().id)
    }

    @Test
    fun hudParserReadsTimerKdaAndGold() {
        assertEquals(754, HudTextParser.timerSeconds("12:34"))
        assertEquals(Triple(7, 2, 9), HudTextParser.kda("7 / 2 / 9"))
        assertEquals(12_450, HudTextParser.goldAmount("12,450"))
        assertEquals(12_400, HudTextParser.goldAmount("12.4K"))
        assertEquals(8_000, HudTextParser.goldAmount("8k"))
    }

    @Test
    fun enemyTrackerKeepsMostRecentNormalizedSightings() {
        val engine = GameScanEngine()
        engine.recordEnemySighting("enemy-a", .2f, .4f, 1_000L)
        engine.recordEnemySighting("enemy-b", .8f, .7f, 1_500L)
        engine.recordEnemySighting("invalid", 1.2f, .5f, 2_000L)

        assertEquals(listOf("enemy-b", "enemy-a"), engine.enemySnapshot().map { it.id })
        assertEquals(.2f, engine.enemySnapshot().last().x)
    }
}
