package com.teahack.mlbb.analysis

import com.teahack.mlbb.models.Hero
import org.junit.Assert.*
import org.junit.Test

class DraftStateTest {
    private val a = Hero("atlas", "Atlas", "Tank")
    private val b = Hero("aurora", "Aurora", "Mage")

    @Test fun pickUsesNextEmptySlot() {
        val r = DraftState().pick(Side.ALLY, a) as PickResult.Placed
        assertEquals(0, r.slot)
        val r2 = r.state.pick(Side.ALLY, b) as PickResult.Placed
        assertEquals(1, r2.slot)
    }

    @Test fun duplicateAcrossTeamsIsRejected() {
        val s = (DraftState().pick(Side.ALLY, a) as PickResult.Placed).state
        val dup = s.pick(Side.ENEMY, a)
        assertTrue(dup is PickResult.Duplicate)
        assertEquals(Side.ALLY, (dup as PickResult.Duplicate).takenBy)
        assertTrue(s.pick(Side.ALLY, a) is PickResult.Duplicate)
    }

    @Test fun samHeroIntoOwnSlotIsAllowed() {
        val s = (DraftState().pick(Side.ALLY, a, 2) as PickResult.Placed).state
        assertTrue(s.pick(Side.ALLY, a, 2) is PickResult.Placed)
    }

    @Test fun fullTeamIsReported() {
        var s = DraftState()
        repeat(5) { i -> s = (s.pick(Side.ENEMY, Hero("h$i", "H$i", "Tank")) as PickResult.Placed).state }
        assertTrue(s.isFull(Side.ENEMY))
        assertEquals(PickResult.TeamFull, s.pick(Side.ENEMY, a))
    }

    @Test fun clearFreesHero() {
        val s = (DraftState().pick(Side.ALLY, a) as PickResult.Placed).state.clear(Side.ALLY, 0)
        assertNull(s.sideOf("atlas"))
        assertTrue(s.pick(Side.ENEMY, a) is PickResult.Placed)
    }
}
