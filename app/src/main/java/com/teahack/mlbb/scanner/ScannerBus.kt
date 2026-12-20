package com.teahack.mlbb.scanner

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

data class ScanState(
    val running: Boolean = false,
    /** Frames delivered by ImageReader, including frames intentionally skipped. */
    val framesCaptured: Long = 0,
    /** Frames that completed an OCR pass. */
    val framesProcessed: Long = 0,
    /** Frames skipped because of throttling, an active OCR pass, or unavailable catalog. */
    val framesSkipped: Long = 0,
    val detections: List<DetectedHero> = emptyList(),
    val lastFrameMillis: Long = 0,
    val lastScanMillis: Long = 0,
    val catalogReady: Boolean = false,
    val message: String = "Scanner idle"
)

/** Process-wide channel between [CaptureService] and the UI. */
object ScannerBus {
    private val _state = MutableStateFlow(ScanState())
    val state: StateFlow<ScanState> = _state
    fun update(block: (ScanState) -> ScanState) = _state.update(block)
}
