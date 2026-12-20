package com.teahack.mlbb.scanner

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RegionChangeDetectorTest {
    @Test fun firstFrameIsAccepted() {
        val detector = RegionChangeDetector()
        assertTrue(detector.hasMeaningfulChange("minimap", frame(0xff000000.toInt())))
    }

    @Test fun identicalFrameIsSkipped() {
        val detector = RegionChangeDetector()
        val pixels = frame(0xff000000.toInt())
        assertTrue(detector.hasMeaningfulChange("timer", pixels))
        assertFalse(detector.hasMeaningfulChange("timer", pixels))
    }

    @Test fun broadVisualChangeIsDetected() {
        val detector = RegionChangeDetector()
        assertTrue(detector.hasMeaningfulChange("kda", frame(0xff000000.toInt())))
        assertTrue(detector.hasMeaningfulChange("kda", frame(0xffffffff.toInt())))
    }

    @Test fun regionsKeepIndependentBaselines() {
        val detector = RegionChangeDetector()
        val dark = frame(0xff000000.toInt())
        assertTrue(detector.hasMeaningfulChange("minimap", dark))
        assertTrue(detector.hasMeaningfulChange("timer", dark))
        assertFalse(detector.hasMeaningfulChange("minimap", dark))
        assertFalse(detector.hasMeaningfulChange("timer", dark))
        assertTrue(detector.hasMeaningfulChange("minimap", frame(0xffffffff.toInt())))
        assertFalse(detector.hasMeaningfulChange("timer", dark))
    }

    @Test fun dimensionChangeForcesNewBaseline() {
        val detector = RegionChangeDetector()
        assertTrue(detector.hasMeaningfulChange("gold", frame(0xff000000.toInt())))
        assertTrue(detector.hasMeaningfulChange("gold", RegionPixels(8, 8, IntArray(64) { 0xff000000.toInt() })))
    }

    private fun frame(color: Int) = RegionPixels(4, 4, IntArray(16) { color })
}
