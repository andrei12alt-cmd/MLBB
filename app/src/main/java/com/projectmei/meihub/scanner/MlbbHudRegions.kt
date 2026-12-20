package com.projectmei.meihub.scanner

import android.graphics.Bitmap
import android.graphics.Rect

/**
 * Maps MLBB HUD regions from normalized coordinates, so the scanner works across
 * phone resolutions and aspect ratios. Coordinates are calibrated against the
 * supplied 2364x1080 landscape gameplay recording and still need device validation.
 */
data class NormalizedScanRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
) {
    fun toRect(width: Int, height: Int): Rect = Rect(
        (left * width).toInt().coerceIn(0, width - 1),
        (top * height).toInt().coerceIn(0, height - 1),
        (right * width).toInt().coerceIn(1, width),
        (bottom * height).toInt().coerceIn(1, height)
    ).also {
        if (it.right <= it.left) it.right = (it.left + 1).coerceAtMost(width)
        if (it.bottom <= it.top) it.bottom = (it.top + 1).coerceAtMost(height)
    }
}

object MlbbHudRegions {
    // Tight landscape HUD bounds calibrated from the supplied gameplay recording.
    // Keep these isolated so alternate HUD layouts can be tuned without changing OCR.
    val bounds = mapOf(
        ScanRegion.MINIMAP to NormalizedScanRect(0.00f, 0.00f, 0.15f, 0.31f),
        ScanRegion.MATCH_TIMER to NormalizedScanRect(0.43f, 0.00f, 0.57f, 0.09f),
        ScanRegion.KDA_AND_GOLD to NormalizedScanRect(0.82f, 0.00f, 1.00f, 0.10f)
    )

    fun crop(frame: Bitmap, region: ScanRegion): Bitmap {
        val rect = (bounds[region] ?: error("Missing HUD bounds for $region"))
            .toRect(frame.width, frame.height)
        return Bitmap.createBitmap(frame, rect.left, rect.top, rect.width(), rect.height())
    }
}

/** Stable, inexpensive pixel fingerprint for deciding whether a HUD crop changed. */
object RegionFingerprint {
    fun of(bitmap: Bitmap, samplesPerAxis: Int = 16): Int {
        require(samplesPerAxis > 1)
        var hash = 1
        val xStep = (bitmap.width - 1).coerceAtLeast(1).toFloat() / (samplesPerAxis - 1)
        val yStep = (bitmap.height - 1).coerceAtLeast(1).toFloat() / (samplesPerAxis - 1)
        for (y in 0 until samplesPerAxis) {
            for (x in 0 until samplesPerAxis) {
                val px = (x * xStep).toInt().coerceIn(0, bitmap.width - 1)
                val py = (y * yStep).toInt().coerceIn(0, bitmap.height - 1)
                hash = 31 * hash + bitmap.getPixel(px, py)
            }
        }
        return hash
    }
}

/** Parses common numeric HUD text while leaving uncertain values unchanged. */
object HudTextParser {
    private val clock = Regex("""(?<!\d)(\d{1,2}):([0-5]\d)(?!\d)""")
    private val kda = Regex("""(?<!\d)(\d{1,2})\s*/\s*(\d{1,2})\s*/\s*(\d{1,2})(?!\d)""")
    private val compactGold = Regex("""(?i)(\d+(?:\.\d+)?)\s*k\b""")
    private val wholeGold = Regex("""(?i)(?:gold\s*)?((?:\d{1,3}(?:,\d{3})+)|\d{3,})\s*(?:g|gold)?\b""")

    fun timerSeconds(text: String): Int? = clock.find(text)?.let {
        it.groupValues[1].toInt() * 60 + it.groupValues[2].toInt()
    }

    fun kda(text: String): Triple<Int, Int, Int>? = kda.find(text)?.let {
        Triple(it.groupValues[1].toInt(), it.groupValues[2].toInt(), it.groupValues[3].toInt())
    }

    fun goldAmount(text: String): Int? {
        val normalized = text.replace(" ", "").replace("O", "0").replace("o", "0")
        compactGold.find(normalized)?.let { match ->
            val amount = match.groupValues[1].toDoubleOrNull() ?: return null
            return (amount * 1_000.0).toInt()
        }
        return wholeGold.find(normalized)?.groupValues?.get(1)
            ?.replace(",", "")?.toIntOrNull()
    }
}
