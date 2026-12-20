package com.teahack.mlbb.scanner

import com.teahack.mlbb.models.Hero
import org.junit.Assert.*
import org.junit.Test

class HeroNameMatcherTest {
    private val heroes = listOf("Khufra", "Lunox", "Yi Sun-shin", "Lapu-Lapu", "Chang'e", "Zilong", "Ling", "Lylia").map { Hero(it.lowercase(), it, "Tank") }
    private val m = HeroNameMatcher(heroes)

    @Test fun exact() = assertEquals("Khufra", m.match("KHUFRA")!!.hero.name)
    @Test fun punctuation() { assertEquals("Yi Sun-shin", m.match("Yi Sun shin")!!.hero.name); assertEquals("Chang'e", m.match("Change")?.hero?.name ?: m.match("Chang e")!!.hero.name) }
    @Test fun ocrDigitSwap() = assertEquals("Zilong", m.match("Zil0ng")!!.hero.name)
    @Test fun oneTypo() = assertEquals("Khufra", m.match("Khufta")!!.hero.name)
    @Test fun insideLine() = assertEquals("Lunox", m.match("Picking Lunox")!!.hero.name)
    @Test fun rejectsNoise() { assertNull(m.match("OK")); assertNull(m.match("Confirm")); assertNull(m.match("Ban phase")) }
    @Test fun shortNameNeedsExact() { assertEquals("Ling", m.match("ling")!!.hero.name); assertNull(m.match("Lint")) }
    @Test fun levenshtein() = assertEquals(3, HeroNameMatcher.levenshtein("kitten", "sitting"))
}
