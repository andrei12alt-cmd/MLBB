package com.teahack.mlbb.scanner

/**
 * Normalized crop bounds (0..1) so scan regions survive resolution changes.
 * Bounds are half-open: right and bottom are excluded.
 */
data class NormalizedScanRegion(
    val id: String,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
) {
    init {
        require(id.isNotBlank())
        require(left >= 0f && top >= 0f && right <= 1f && bottom <= 1f)
        require(right > left && bottom > top)
    }
}

/** Immutable pixel sample for one cropped region. Pixels are ARGB ints in row-major order. */
data class RegionPixels(
    val width: Int,
    val height: Int,
    val pixels: IntArray
) {
    init {
        require(width > 0 && height > 0)
        require(pixels.size == width * height)
    }
}

/**
 * Compares a region against the last frame that was accepted for processing.
 * Small changes accumulate against that baseline instead of being lost frame-to-frame.
 */
class RegionChangeDetector(
    private val colorThreshold: Int = 18,
    private val changedSampleFraction: Float = 0.04f,
    private val maxSamplesPerAxis: Int = 32
) {
    private val acceptedFrames = mutableMapOf<String, RegionPixels>()

    init {
        require(colorThreshold in 1..255)
        require(changedSampleFraction in 0f..1f)
        require(maxSamplesPerAxis >= 2)
    }

    /** Returns true for a first frame, dimension change, or a visually meaningful change. */
    fun hasMeaningfulChange(regionId: String, current: RegionPixels): Boolean {
        require(regionId.isNotBlank())
        val previous = acceptedFrames[regionId]
        if (previous == null || previous.width != current.width || previous.height != current.height) {
            acceptedFrames[regionId] = current.copy(pixels = current.pixels.copyOf())
            return true
        }

        val xStep = (current.width / maxSamplesPerAxis).coerceAtLeast(1)
        val yStep = (current.height / maxSamplesPerAxis).coerceAtLeast(1)
        var sampled = 0
        var changed = 0
        var totalDelta = 0L
        var y = 0
        while (y < current.height) {
            var x = 0
            while (x < current.width) {
                val index = y * current.width + x
                val delta = colorDistance(previous.pixels[index], current.pixels[index])
                sampled++
                totalDelta += delta
                if (delta >= colorThreshold) changed++
                x += xStep
            }
            y += yStep
        }

        val changedFraction = changed.toFloat() / sampled.coerceAtLeast(1)
        val averageDelta = totalDelta.toFloat() / sampled.coerceAtLeast(1)
        val meaningful = changedFraction >= changedSampleFraction && averageDelta >= colorThreshold / 2f
        if (meaningful) acceptedFrames[regionId] = current.copy(pixels = current.pixels.copyOf())
        return meaningful
    }

    fun reset(regionId: String? = null) {
        if (regionId == null) acceptedFrames.clear() else acceptedFrames.remove(regionId)
    }

    private fun colorDistance(a: Int, b: Int): Int {
        val red = kotlin.math.abs(((a shr 16) and 0xff) - ((b shr 16) and 0xff))
        val green = kotlin.math.abs(((a shr 8) and 0xff) - ((b shr 8) and 0xff))
        val blue = kotlin.math.abs((a and 0xff) - (b and 0xff))
        return (red + green + blue) / 3
    }
}


/** Integer crop bounds derived from a normalized region for a concrete frame size. */
data class ScanPixelBounds(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width: Int get() = right - left
    val height: Int get() = bottom - top
}

fun NormalizedScanRegion.toPixelBounds(frameWidth: Int, frameHeight: Int): ScanPixelBounds {
    require(frameWidth > 0 && frameHeight > 0)
    val l = (left * frameWidth).toInt().coerceIn(0, frameWidth - 1)
    val t = (top * frameHeight).toInt().coerceIn(0, frameHeight - 1)
    val r = kotlin.math.ceil(right * frameWidth).toInt().coerceIn(l + 1, frameWidth)
    val b = kotlin.math.ceil(bottom * frameHeight).toInt().coerceIn(t + 1, frameHeight)
    return ScanPixelBounds(l, t, r, b)
}
