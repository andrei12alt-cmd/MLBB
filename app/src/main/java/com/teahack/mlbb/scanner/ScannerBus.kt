package com.teahack.mlbb.scanner

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

data class ScanState(
    val running: Boolean = false,
    val framesProcessed: Int = 0,
    val detections: List<DetectedHero> = emptyList(),
    val lastScanMillis: Long = 0,
    val message: String = "Scanner idle"
)

/** Process-wide channel between [CaptureService] and the UI. */
object ScannerBus {
    private val _state = MutableStateFlow(ScanState())
    val state: StateFlow<ScanState> = _state
    fun update(block: (ScanState) -> ScanState) = _state.update(block)
}
