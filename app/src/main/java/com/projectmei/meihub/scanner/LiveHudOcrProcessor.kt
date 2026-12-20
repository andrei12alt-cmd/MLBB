package com.projectmei.meihub.scanner

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions

/**
 * In-match HUD processor used by CaptureService. Each HUD region has its own
 * scan cadence and is OCR'd only when its sampled pixel fingerprint changes.
 * Minimap image interpretation is deliberately a separate CV step; this class
 * records minimap changes but does not pretend OCR can identify enemy dots.
 */
class LiveHudOcrProcessor(
    private val engine: GameScanEngine = GameScanEngine(),
    private val onReadings: (ScanUpdate) -> Unit,
    private val onMinimapChanged: (Bitmap) -> Unit = {}
) {
    private val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    private var closed = false

    fun shouldProcessFrame(nowMs: Long = android.os.SystemClock.elapsedRealtime()): Boolean =
        !closed && engine.dueRegions(nowMs).isNotEmpty()

    fun process(frame: Bitmap, nowMs: Long = android.os.SystemClock.elapsedRealtime(), onComplete: () -> Unit = {}) {
        if (closed) { onComplete(); return }
        // The caller transfers frame ownership and recycles it in onComplete.
        val ownedFrame = frame
        val due = engine.dueRegions(nowMs)
        val regions = due.toList()
        processNext(ownedFrame, regions, 0, nowMs, onComplete)
    }

    private fun processNext(frame: Bitmap, regions: List<ScanRegion>, index: Int, nowMs: Long, onComplete: () -> Unit) {
        if (closed || index >= regions.size) { frame.recycle(); onComplete(); return }
        val region = regions[index]
        val crop = try {
            MlbbHudRegions.crop(frame, region)
        } catch (_: Exception) {
            processNext(frame, regions, index + 1, nowMs, onComplete)
            return
        }
        val fingerprint = try {
            RegionFingerprint.of(crop)
        } catch (_: Exception) {
            crop.recycle()
            processNext(frame, regions, index + 1, nowMs, onComplete)
            return
        }

        if (!engine.shouldAnalyze(region, fingerprint, nowMs)) {
            crop.recycle()
            processNext(frame, regions, index + 1, nowMs, onComplete)
            return
        }

        if (region == ScanRegion.MINIMAP) {
            // The callback owns its copy; always recycle it even if CV fails.
            val minimapCopy = Bitmap.createBitmap(crop)
            crop.recycle()
            try {
                onMinimapChanged(minimapCopy)
            } catch (_: Exception) {
                if (!minimapCopy.isRecycled) minimapCopy.recycle()
            } finally {
                processNext(frame, regions, index + 1, nowMs, onComplete)
            }
            return
        }

        try {
            recognizer.process(InputImage.fromBitmap(crop, 0))
            .addOnSuccessListener { result ->
                val text = result.text
                val readings = when (region) {
                    ScanRegion.MATCH_TIMER -> MatchReadings(
                        timerSeconds = HudTextParser.timerSeconds(text)
                    )
                    ScanRegion.KDA_AND_GOLD -> {
                        val kda = HudTextParser.kda(text)
                        MatchReadings(
                            kills = kda?.first,
                            deaths = kda?.second,
                            assists = kda?.third,
                            gold = HudTextParser.goldAmount(text)
                        )
                    }
                    ScanRegion.MINIMAP -> MatchReadings()
                }
                runCatching { onReadings(engine.accept(readings)) }
            }
            .addOnCompleteListener {
                crop.recycle()
                processNext(frame, regions, index + 1, nowMs, onComplete)
            }
        } catch (_: Exception) {
            crop.recycle()
            processNext(frame, regions, index + 1, nowMs, onComplete)
        }
    }

    fun close() {
        closed = true
        recognizer.close()
    }
}
