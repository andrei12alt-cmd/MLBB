package com.teahack.mlbb.scanner

import com.teahack.mlbb.models.Hero
import java.text.Normalizer
import java.util.Locale

data class NameMatch(val hero: Hero, val confidence: Float)

/** Matches noisy OCR text to hero names: exact, contained, or within a small edit distance. */
class HeroNameMatcher(heroes: List<Hero>) {
    private val entries = heroes.map { normalize(it.name) to it }.filter { it.first.length >= 2 }
        .sortedByDescending { it.first.length }

    fun match(raw: String): NameMatch? {
        val text = normalize(raw)
        if (text.length < 3) return null
        entries.firstOrNull { it.first == text }?.let { return NameMatch(it.second, 0.98f) }
        // Name inside a longer line (e.g. "Picking Khufra"); require word boundaries and length >= 4.
        entries.firstOrNull { (n, _) -> n.length >= 4 && Regex("(^| )${Regex.escape(n)}( |$)").containsMatchIn(text) }
            ?.let { return NameMatch(it.second, 0.85f) }
        // Fuzzy: whole line close to a name (OCR swaps like 0/O, l/I).
        var best: Pair<Hero, Int>? = null
        for ((n, h) in entries) {
            if (n.length < 4 || kotlin.math.abs(n.length - text.length) > 2) continue
            val d = levenshtein(n, text)
            if (d <= maxDistance(n) && (best == null || d < best.second)) best = h to d
        }
        return best?.let { (h, d) -> NameMatch(h, (0.9f - d * 0.12f).coerceAtLeast(0.6f)) }
    }

    private fun maxDistance(name: String) = when { name.length >= 8 -> 2; name.length >= 5 -> 1; else -> 0 }

    companion object {
        fun normalize(s: String): String = Normalizer.normalize(s, Normalizer.Form.NFD)
            .replace(Regex("\\p{M}+"), "")
            .lowercase(Locale.ROOT)
            .replace('0', 'o').replace('1', 'l').replace('|', 'l')
            .replace(Regex("[^a-z ]"), " ")
            .replace(Regex("\\s+"), " ").trim()

        fun levenshtein(a: String, b: String): Int {
            val dp = IntArray(b.length + 1) { it }
            for (i in 1..a.length) {
                var prev = dp[0]; dp[0] = i
                for (j in 1..b.length) {
                    val tmp = dp[j]
                    dp[j] = minOf(dp[j] + 1, dp[j - 1] + 1, prev + if (a[i - 1] == b[j - 1]) 0 else 1)
                    prev = tmp
                }
            }
            return dp[b.length]
        }
    }
}
