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

enum class DraftPhase {
    UNKNOWN,
    BAN,
    PICK
}

/**
 * Accepts hero names only during the pick phase and when OCR places them inside
 * a draft-team pick area. Roster tiles and the large center preview are excluded.
 * A candidate must remain in the same team slot for 450 ms before confirmation.
 */
class DraftPickDetector {
    private data class Pending(val heroId: String, val firstSeenAt: Long, val lastSeenAt: Long)
    private val pending = mutableMapOf<String, Pending>()
    private val confirmed = mutableSetOf<String>()

    fun detectPhase(lines: List<DraftOcrLine>): DraftPhase {
        val labels = lines.map { normalize(it.text) }
        return when {
            labels.any(::isBanPhaseLabel) -> DraftPhase.BAN
            labels.any(::isPickPhaseLabel) -> DraftPhase.PICK
            else -> DraftPhase.UNKNOWN
        }
    }

    @Synchronized
    fun observe(
        lines: List<DraftOcrLine>,
        heroes: List<Hero>,
        frameWidth: Int,
        frameHeight: Int,
        nowMs: Long
    ): List<ConfirmedDraftPick> {
        if (frameWidth <= 0 || frameHeight <= 0 || detectPhase(lines) != DraftPhase.PICK) {
            pending.clear()
            return emptyList()
        }

        val byName = heroes.associateBy { normalize(it.name) }
        val candidates = mutableMapOf<String, MutableMap<String, Hero>>()

        for (line in lines) {
            val hero = byName[normalize(line.text)] ?: continue
            if (line.right <= line.left || line.bottom <= line.top) continue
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
            candidates.getOrPut(key) { linkedMapOf() }[hero.id] = hero
        }

        pending.keys.retainAll(candidates.keys)
        val output = mutableListOf<ConfirmedDraftPick>()
        for ((key, heroesInSlot) in candidates) {
            if (heroesInSlot.size != 1) {
                pending.remove(key)
                continue
            }
            val hero = heroesInSlot.values.single()
            val previous = pending[key]
            if (previous == null || previous.heroId != hero.id ||
                nowMs < previous.lastSeenAt || nowMs - previous.lastSeenAt > MAX_OBSERVATION_GAP_MS
            ) {
                pending[key] = Pending(hero.id, nowMs, nowMs)
                continue
            }
            pending[key] = previous.copy(lastSeenAt = nowMs)
            if (nowMs - previous.firstSeenAt < CONFIRMATION_DELAY_MS) continue

            confirmed += key
            val (side, slot) = key.split("-", limit = 2)
            output += ConfirmedDraftPick(hero, side, slot.toInt())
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

    private fun isBanPhaseLabel(label: String): Boolean =
        label == "ban" || label == "ban phase" || label == "banning phase" ||
            label == "ban time" || label == "ban a hero" || label == "ban hero"

    private fun isPickPhaseLabel(label: String): Boolean =
        label == "pick" || label == "pick phase" || label == "picking phase" ||
            label == "pick time" || label == "pick a hero" || label == "pick your hero" ||
            label == "select hero" || label == "select a hero" ||
            label == "choose hero" || label == "choose a hero"

    private companion object {
        const val CONFIRMATION_DELAY_MS = 450L
        const val MAX_OBSERVATION_GAP_MS = 2_000L
    }
}
