package com.teahack.mlbb.ui

import com.teahack.mlbb.models.Hero
import com.teahack.mlbb.ui.screens.HeroSort
import com.teahack.mlbb.ui.screens.filterHeroes
import com.teahack.mlbb.ui.screens.sortHeroes
import org.junit.Assert.assertEquals
import org.junit.Test

class FilterSortTest {
    private val list = listOf(
        Hero("a", "Alice", "Tank,Mage", lanes = "Exp,Jungle", winRate = 49.0),
        Hero("b", "Bruno", "Marksman", lanes = "Gold", winRate = 52.0),
        Hero("c", "Chou", "Fighter", lanes = "Exp,Roam")
    )
    @Test fun roleFilterMatchesSecondaryRole() = assertEquals(listOf("a"), filterHeroes(list, "", "Mage", "Any lane").map { it.id })
    @Test fun laneFilter() = assertEquals(listOf("a", "c"), filterHeroes(list, "", "All", "Exp").map { it.id })
    @Test fun search() = assertEquals(listOf("b"), filterHeroes(list, " bru ", "All", "Any lane").map { it.id })
    @Test fun unmeasuredSortsLast() = assertEquals(listOf("b", "a", "c"), sortHeroes(list, HeroSort.WIN).map { it.id })
}
