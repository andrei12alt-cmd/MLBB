package com.teahack.mlbb.remote

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File

/** Parses the real bundled MLBBDex snapshot to guard against schema drift. */
class MlbbDexParserTest {
    private fun seed(name: String) = listOf("src/main/assets/seed/$name", "app/src/main/assets/seed/$name").map(::File).first { it.exists() }.readText()

    @Test fun parsesBundledHeroes() {
        val heroes = MlbbDexParser.parseHeroes(seed("heroes.json"))
        assertTrue("expected full roster, got ${heroes.size}", heroes.size >= 120)
        val khufra = heroes.first { it.id == "khufra" }
        assertEquals("Khufra", khufra.name)
        assertTrue(khufra.hasRole("Tank"))
        assertTrue("Roam" in khufra.laneList)
        assertNotNull(khufra.durabilityRating)
        assertTrue(khufra.iconUrl.startsWith("https://mlbbdex.com/"))
        assertEquals(heroes.size, heroes.map { it.id }.toSet().size)
    }

    @Test fun rankingsMergeWithoutInventingValues() {
        val heroes = MlbbDexParser.parseHeroes(seed("heroes.json"))
        val r = MlbbDexParser.parseRankings(seed("rankings.json"))
        assertNotNull(r.measuredAt)
        val merged = MlbbDexParser.applyRankings(heroes, r)
        val ranked = r.rows.map { it.slug }.toSet()
        merged.forEach { h ->
            if (h.id in ranked) assertNotNull(h.winRate) else assertNull("${h.id} must not get a fabricated win rate", h.winRate)
        }
        merged.mapNotNull { it.winRate }.forEach { assertTrue(it in 0.0..100.0) }
    }

    @Test fun parsesCounters() {
        val data = JSONObject(seed("counters.json")).getJSONObject("data")
        val snap = MlbbDexParser.parseCounters("argus", data.getJSONObject("argus"))
        assertTrue(snap.matchups.any { it.bracket == "all" && it.advantage > 0 })
        assertTrue(snap.matchups.any { it.bracket == "all" && it.advantage < 0 })
        assertTrue(snap.stats.any { it.bracket == "all" })
        assertTrue(snap.matchups.none { it.opponentId == "argus" })
    }

    @Test fun rejectsTinyResponses() {
        assertThrows(IllegalArgumentException::class.java) { MlbbDexParser.parseHeroes("""{"data":[{"name":"A"}]}""") }
    }

    @Test fun parsesDetailStatsVerbatim() {
        val body = """{"data":{"damageType":"Mixed","attackType":"Hybrid","resource":"Mana","stats":{"hp1":"2670","movement_spd":"255"},"skills":[{"name":"Spell Curse","description":"Desc"}]}}"""
        val d = MlbbDexParser.parseDetail("khufra", body, 1L)
        assertTrue(d.baseStats.contains("HP (Lv 1)=2670"))
        assertTrue(d.baseStats.contains("Movement Speed=255"))
        assertTrue(d.skills.startsWith("Spell Curse\u001F"))
    }

    @Test fun legacyGenericShapeStillParses() {
        val rows = (1..12).joinToString(",") { """{"hero_name":"Hero $it","role":"Mage/Support"}""" }
        val heroes = MlbbDexParser.parseHeroes("[$rows]")
        assertEquals(12, heroes.size)
        assertEquals("hero-1", heroes.first().id)
        assertEquals(listOf("Mage", "Support"), heroes.first().roleList)
    }
}
