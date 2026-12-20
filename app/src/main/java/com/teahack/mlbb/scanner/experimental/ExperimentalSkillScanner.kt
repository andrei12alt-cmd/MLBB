package com.teahack.mlbb.scanner.experimental

import android.graphics.Bitmap

/**
 * EXPERIMENTAL ONLY.
 *
 * This pipeline is deliberately separate from the production draft scanner. A future
 * visual analyzer can inspect user-approved screen frames and return evidence-backed
 * candidates. It must not infer usage from game memory, private APIs, or network traffic.
 */
enum class SkillCueType(val cooldownMillis: Long) {
    HERO_SKILL(25_000L),
    ULTIMATE(45_000L),
    BATTLE_SPELL(90_000L)
}

/** A visual cue proposed by an experimental image analyzer, not a confirmed game event. */
data class SkillCueCandidate(
    val enemyKey: String,
    val enemyLabel: String,
    val abilityLabel: String,
    val type: SkillCueType,
    val confidence: Float,
    val evidence: String,
    val observedAtMillis: Long
)

/** A cautious coach notification produced only after validation and cooldown checks. */
data class SkillUsageAlert(
    val enemyLabel: String,
    val abilityLabel: String,
    val type: SkillCueType,
    val confidence: Float,
    val evidence: String,
    val observedAtMillis: Long,
    val experimental: Boolean = true
}

/**
 * Adapter contract for a future visual model / icon-state recognizer.
 * Implementations should return candidates only when a visible animation, icon state
 * transition, or other on-screen cue supports the observation.
 */
fun interface SkillCueAnalyzer {
    suspend fun analyze(frame: Bitmap): List<SkillCueCandidate>
}

/**
 * Standalone alert gate. It does not capture frames and is not connected to CaptureService.
 * Disabled by default; enable explicitly when testing an analyzer implementation.
 */
class ExperimentalSkillScanner(
    var enabled: Boolean = false,
    private val minimumConfidence: Float = 0.82f
) {
    private val lastAlertAt = mutableMapOf<String, Long>()

    fun process(
        candidates: List<SkillCueCandidate>,
        nowMillis: Long = System.currentTimeMillis()
    ): List<SkillUsageAlert> {
        if (!enabled) return emptyList()

        return candidates.mapNotNull { candidate ->
            if (candidate.enemyKey.isBlank() ||
                candidate.enemyLabel.isBlank() ||
                candidate.abilityLabel.isBlank() ||
                candidate.evidence.isBlank() ||
                candidate.confidence < minimumConfidence ||
                candidate.confidence > 1f ||
                candidate.observedAtMillis > nowMillis + MAX_FUTURE_SKEW_MS ||
                nowMillis - candidate.observedAtMillis > MAX_CANDIDATE_AGE_MS
            ) return@mapNotNull null

            val key = listOf(candidate.enemyKey, candidate.type.name, candidate.abilityLabel)
                .joinToString("|")
            val previous = lastAlertAt[key]
            if (previous != null && nowMillis - previous < candidate.type.cooldownMillis) {
                return@mapNotNull null
            }

            lastAlertAt[key] = nowMillis
            SkillUsageAlert(
                enemyLabel = candidate.enemyLabel,
                abilityLabel = candidate.abilityLabel,
                type = candidate.type,
                confidence = candidate.confidence,
                evidence = candidate.evidence,
                observedAtMillis = candidate.observedAtMillis
            )
        }
    }

    fun resetCooldowns() = lastAlertAt.clear()

    companion object {
        const val MIN_CONFIDENCE = 0.82f
        const val MAX_CANDIDATE_AGE_MS = 5_000L
        const val MAX_FUTURE_SKEW_MS = 1_000L
    }
}
