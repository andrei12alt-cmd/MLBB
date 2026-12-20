package com.projectmei.meihub.scanner

import com.projectmei.meihub.models.Hero

data class DraftOcrLine(
    val text: String,
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int
)

data class ConfirmedDraftPick(
    val hero: Hero,
    val side: String,
    val slot: Int
)

/**
 * Accepts hero names only when OCR places them inside a draft-team pick area.
 * Roster tiles and the large center preview are deliberately excluded.
 * A candidate must remain in the same team slot for 450 ms before confirmation.
 */
class DraftPickDetector {
    private data class Pending(val heroId: String, val firstSeenAt: Long)
    private val pending = mutableMapOf<String, Pending>()
    private val confirmed = mutableSetOf<String>()

    @Synchronized
    fun observe(
        lines: List<DraftOcrLine>,
        heroes: List<Hero>,
        frameWidth: Int,
        frameHeight: Int,
        nowMs: Long
    ): List<ConfirmedDraftPick> {
        if (frameWidth <= 0 || frameHeight <= 0) return emptyList()
        val byName = heroes.associateBy { normalize(it.name) }
        val output = mutableListOf<ConfirmedDraftPick>()

        for (line in lines) {
            val hero = byName[normalize(line.text)] ?: continue
            val centerX = (line.left + line.right) / 2f / frameWidth
            val centerY = (line.top + line.bottom) / 2f / frameHeight
            val topPickStrip = centerY in 0.07f..0.25f && (centerX < 0.40f || centerX > 0.60f)
            val sidePickColumn = (centerX <= 0.20f || centerX >= 0.80f) && centerY in 0.18f..0.90f
            if (!topPickStrip && !sidePickColumn) continue

            val side = if (centerX < 0.5f) "ALLY" else "ENEMY"
            val slot = if (topPickStrip) {
                val localX = if (side == "ALLY") centerX / 0.40f else (centerX - 0.60f) / 0.40f
                (localX.coerceIn(0f, 0.999f) * 5).toInt()
            } else {
                (((centerY - 0.18f) / 0.72f).coerceIn(0f, 0.999f) * 5).toInt()
            }
            val key = "$side-$slot"
            if (key in confirmed) continue

            val previous = pending[key]
            if (previous == null || previous.heroId != hero.id) {
                pending[key] = Pending(hero.id, nowMs)
                continue
            }
            if (nowMs - previous.firstSeenAt < 450L) continue

            confirmed += key
            output += ConfirmedDraftPick(hero, side, slot)
        }
        return output
    }

    @Synchronized
    fun reset() {
        pending.clear()
        confirmed.clear()
    }

    private fun normalize(value: String): String =
        value.lowercase().trim()
            .replace(Regex("[^a-z0-9 ]"), " ")
            .replace(Regex("\\s+"), " ")
}
