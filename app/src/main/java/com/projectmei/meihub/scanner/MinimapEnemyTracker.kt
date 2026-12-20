package com.projectmei.meihub.scanner

import android.graphics.Bitmap
import android.graphics.Color
import kotlin.math.abs
import kotlin.math.max

data class MinimapPoint(val x: Float, val y: Float)

data class MinimapAnalysis(
    val visibleEnemyCount: Int,
    /** Enemies detected in the current minimap frame only. */
    val visibleSightings: List<EnemySighting>,
    /** Current and recent last-seen intel, including enemies no longer visible. */
    val sightings: List<EnemySighting>
)

/**
 * Initial red-marker detector for the standard MLBB minimap. This is a
 * heuristic, not a trained detector: visual calibration is required because
 * map pings, effects and alternate UI themes can also contain red pixels.
 */
object MinimapEnemyDetector {
    fun detect(bitmap: Bitmap): List<MinimapPoint> {
        if (bitmap.width < 4 || bitmap.height < 4) return emptyList()
        val stride = max(1, max(bitmap.width / 160, bitmap.height / 160))
        val gridWidth = (bitmap.width + stride - 1) / stride
        val gridHeight = (bitmap.height + stride - 1) / stride
        val active = BooleanArray(gridWidth * gridHeight)

        for (gy in 0 until gridHeight) {
            for (gx in 0 until gridWidth) {
                val color = bitmap.getPixel(
                    (gx * stride).coerceAtMost(bitmap.width - 1),
                    (gy * stride).coerceAtMost(bitmap.height - 1)
                )
                val red = Color.red(color)
                val green = Color.green(color)
                val blue = Color.blue(color)
                active[gy * gridWidth + gx] =
                    red > 155 && red > green * 1.45f && red > blue * 1.25f
            }
        }

        val visited = BooleanArray(active.size)
        val queue = ArrayDeque<Int>()
        val points = mutableListOf<MinimapPoint>()
        for (start in active.indices) {
            if (!active[start] || visited[start]) continue
            queue.clear()
            queue.addLast(start)
            visited[start] = true
            var count = 0
            var sumX = 0f
            var sumY = 0f
            var minX = gridWidth
            var maxX = 0
            var minY = gridHeight
            var maxY = 0

            while (queue.isNotEmpty()) {
                val index = queue.removeFirst()
                val x = index % gridWidth
                val y = index / gridWidth
                count++
                sumX += x
                sumY += y
                minX = minOf(minX, x)
                maxX = maxOf(maxX, x)
                minY = minOf(minY, y)
                maxY = maxOf(maxY, y)

                for (ny in (y - 1).coerceAtLeast(0)..(y + 1).coerceAtMost(gridHeight - 1)) {
                    for (nx in (x - 1).coerceAtLeast(0)..(x + 1).coerceAtMost(gridWidth - 1)) {
                        val next = ny * gridWidth + nx
                        if (active[next] && !visited[next]) {
                            visited[next] = true
                            queue.addLast(next)
                        }
                    }
                }
            }

            val componentWidth = maxX - minX + 1
            val componentHeight = maxY - minY + 1
            if (count in 2..80 && componentWidth <= 12 && componentHeight <= 12) {
                points += MinimapPoint(
                    (sumX / count / gridWidth).coerceIn(0f, 1f),
                    (sumY / count / gridHeight).coerceIn(0f, 1f)
                )
            }
        }
        return points
    }
}

/** Assigns detections to stable IDs using nearest last-seen positions. */
class MinimapEnemyTracker(
    private val engine: GameScanEngine = GameScanEngine(),
    private val matchRadius: Float = 0.10f,
    private val maxMatchAgeMs: Long = 5_000L,
    private val retainLastSeenMs: Long = 60_000L
) {
    private var nextId = 1

    @Synchronized
    fun update(points: List<MinimapPoint>, nowMs: Long): MinimapAnalysis {
        // Only nearby, recent detections may retain an identity. A marker that
        // disappears for a long time must not steal an unrelated enemy's ID.
        engine.pruneEnemySightings(nowMs, retainLastSeenMs)
        val previous = engine.enemySnapshot().filter {
            nowMs >= it.lastSeenAtMs && nowMs - it.lastSeenAtMs <= maxMatchAgeMs
        }
        val usedIds = mutableSetOf<String>()

        val visibleIds = linkedSetOf<String>()
        points.forEach { point ->
            val nearest = previous
                .filter { it.id !in usedIds }
                .map { sighting ->
                    val dx = sighting.x - point.x
                    val dy = sighting.y - point.y
                    sighting to (dx * dx + dy * dy)
                }
                .minByOrNull { it.second }
                ?.takeIf { it.second <= matchRadius * matchRadius }
                ?.first

            val id = nearest?.id ?: "enemy-" + nextId++
            usedIds += id
            visibleIds += id
            engine.recordEnemySighting(id, point.x, point.y, nowMs)
        }

        val allSightings = engine.enemySnapshot()
        val visibleSightings = allSightings.filter { it.id in visibleIds }
        return MinimapAnalysis(
            visibleEnemyCount = visibleSightings.size,
            visibleSightings = visibleSightings,
            sightings = allSightings
        )
    }
}
