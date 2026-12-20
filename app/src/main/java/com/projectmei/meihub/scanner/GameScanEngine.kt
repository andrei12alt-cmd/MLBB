package com.projectmei.meihub.scanner

/**
 * Scheduling and sanity-checking core for live MLBB screen analysis.
 *
 * The capture service supplies normalized OCR results and minimap detections.
 * Keeping this class free of Android APIs makes its rules straightforward to test.
 */
enum class ScanRegion(val intervalMs: Long) {
    MINIMAP(500L),
    MATCH_TIMER(1_000L),
    KDA_AND_GOLD(2_000L)
}

data class EnemySighting(
    val id: String,
    val x: Float,
    val y: Float,
    val lastSeenAtMs: Long
)

data class MatchReadings(
    val timerSeconds: Int? = null,
    val kills: Int? = null,
    val deaths: Int? = null,
    val assists: Int? = null,
    val gold: Int? = null
)

data class ScanUpdate(
    val accepted: MatchReadings,
    val rejectedFields: Set<String>
)

class GameScanEngine {
    private val lastScannedAt = mutableMapOf<ScanRegion, Long>()
    private val lastFingerprints = mutableMapOf<ScanRegion, Int>()
    private val enemySightings = linkedMapOf<String, EnemySighting>()
    private var lastValid = MatchReadings()

    /** Returns only regions whose independent scan interval has elapsed. */
    @Synchronized
    fun dueRegions(nowMs: Long): Set<ScanRegion> =
        ScanRegion.values().filterTo(linkedSetOf()) { region ->
            nowMs - (lastScannedAt[region] ?: Long.MIN_VALUE / 2) >= region.intervalMs
        }

    /**
     * Records a scan attempt. A stable fingerprint means OCR can be skipped for
     * that region; a changed fingerprint is allowed through immediately.
     */
    @Synchronized
    fun shouldAnalyze(region: ScanRegion, fingerprint: Int, nowMs: Long): Boolean {
        val previous = lastFingerprints[region]
        lastScannedAt[region] = nowMs
        if (previous != null && previous == fingerprint) return false
        lastFingerprints[region] = fingerprint
        return true
    }

    /**
     * Clears the cached image fingerprint after a processing failure. The next
     * scheduled scan retries OCR even if the screen pixels have not changed.
     */
    @Synchronized
    fun invalidateFingerprint(region: ScanRegion) {
        lastFingerprints.remove(region)
    }

    /**
     * Applies only plausible cumulative readings. Timer and K/D/A must not move
     * backwards. Gold is allowed to decrease because purchases are legitimate.
     * Large gold jumps are rejected as likely OCR glitches.
     */
    @Synchronized
    fun accept(candidate: MatchReadings): ScanUpdate {
        val rejected = linkedSetOf<String>()
        fun validNonDecreasing(name: String, next: Int?, previous: Int?): Int? {
            if (next == null) return previous
            if (next < 0 || (previous != null && next < previous)) {
                rejected += name
                return previous
            }
            return next
        }

        val timer = validNonDecreasing("timer", candidate.timerSeconds, lastValid.timerSeconds)
        val kills = validNonDecreasing("kills", candidate.kills, lastValid.kills)
        val deaths = validNonDecreasing("deaths", candidate.deaths, lastValid.deaths)
        val assists = validNonDecreasing("assists", candidate.assists, lastValid.assists)

        val gold = candidate.gold?.let { next ->
            val previous = lastValid.gold
            if (next < 0 || (previous != null && kotlin.math.abs(next - previous) > 15_000)) {
                rejected += "gold"
                previous
            } else next
        } ?: lastValid.gold

        lastValid = MatchReadings(timer, kills, deaths, assists, gold)
        return ScanUpdate(lastValid, rejected)
    }

    /** Stores the latest normalized minimap position for a detected enemy. */
    @Synchronized
    fun recordEnemySighting(id: String, x: Float, y: Float, nowMs: Long) {
        if (id.isBlank() || !x.isFinite() || !y.isFinite()) return
        if (x !in 0f..1f || y !in 0f..1f) return
        enemySightings[id] = EnemySighting(id, x, y, nowMs)
    }

    /** Remove expired last-seen intel so stale markers cannot grow without bound. */
    @Synchronized
    fun pruneEnemySightings(nowMs: Long, maxAgeMs: Long = 60_000L) {
        val iterator = enemySightings.iterator()
        while (iterator.hasNext()) {
            val sighting = iterator.next().value
            if (nowMs < sighting.lastSeenAtMs || nowMs - sighting.lastSeenAtMs > maxAgeMs) {
                iterator.remove()
            }
        }
    }

    /** Snapshot ordered by most recently seen; entries remain as last-seen intel. */
    @Synchronized
    fun enemySnapshot(): List<EnemySighting> =
        enemySightings.values.sortedByDescending { it.lastSeenAtMs }

    @Synchronized
    fun currentReadings(): MatchReadings = lastValid
}
