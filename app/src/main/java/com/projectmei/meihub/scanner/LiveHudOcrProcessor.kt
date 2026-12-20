package com.projectmei.meihub.scanner

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.util.concurrent.atomic.AtomicBoolean

/**
 * In-match HUD processor used by CaptureService. Each HUD region has its own
 * scan cadence and is OCR'd only when its sampled pixel fingerprint changes.
 * Minimap image interpretation is deliberately a separate CV step; this class
 * records minimap changes but does not pretend OCR can identify enemy dots.
 *
 * The caller transfers ownership of each frame to process(). The processor
 * releases that frame and invokes onComplete exactly once on every exit path.
 */
class LiveHudOcrProcessor(
    private val engine: GameScanEngine = GameScanEngine(),
    private val onReadings: (ScanUpdate) -> Unit,
    private val onMinimapChanged: (Bitmap) -> Unit = {}
) {
    private val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    private val lifecycleLock = Any()
    @Volatile private var closed = false
    private var pendingTasks = 0
    private var recognizerClosed = false

    fun shouldProcessFrame(nowMs: Long = android.os.SystemClock.elapsedRealtime()): Boolean =
        !closed && engine.dueRegions(nowMs).isNotEmpty()

    fun process(
        frame: Bitmap,
        nowMs: Long = android.os.SystemClock.elapsedRealtime(),
        onComplete: () -> Unit = {}
    ) {
        val completed = AtomicBoolean(false)
        val finish = {
            if (completed.compareAndSet(false, true)) {
                if (!frame.isRecycled) runCatching { frame.recycle() }
                runCatching { onComplete() }
            }
        }
        if (closed) {
            finish()
            return
        }
        try {
            val due = engine.dueRegions(nowMs).toList()
            processNext(frame, due, 0, nowMs, finish)
        } catch (_: Exception) {
            finish()
        }
    }

    private fun processNext(
        frame: Bitmap,
        regions: List<ScanRegion>,
        index: Int,
        nowMs: Long,
        finish: () -> Unit
    ) {
        if (closed || index >= regions.size) {
            finish()
            return
        }

        val region = regions[index]
        val crop = try {
            MlbbHudRegions.crop(frame, region)
        } catch (_: Exception) {
            processNext(frame, regions, index + 1, nowMs, finish)
            return
        }

        val fingerprint = try {
            RegionFingerprint.of(crop)
        } catch (_: Exception) {
            runCatching { crop.recycle() }
            processNext(frame, regions, index + 1, nowMs, finish)
            return
        }

        if (!engine.shouldAnalyze(region, fingerprint, nowMs)) {
            runCatching { crop.recycle() }
            processNext(frame, regions, index + 1, nowMs, finish)
            return
        }

        if (region == ScanRegion.MINIMAP) {
            try {
                val minimapCopy = Bitmap.createBitmap(crop)
                try {
                    onMinimapChanged(minimapCopy)
                } catch (_: Exception) {
                    if (!minimapCopy.isRecycled) runCatching { minimapCopy.recycle() }
                    engine.invalidateFingerprint(region)
                }
            } catch (_: Exception) {
                engine.invalidateFingerprint(region)
            } finally {
                runCatching { crop.recycle() }
                processNext(frame, regions, index + 1, nowMs, finish)
            }
            return
        }

        if (!beginTask()) {
            runCatching { crop.recycle() }
            finish()
            return
        }

        val taskFinished = AtomicBoolean(false)
        fun finishTask() {
            if (taskFinished.compareAndSet(false, true)) {
                runCatching { crop.recycle() }
                endTask()
                processNext(frame, regions, index + 1, nowMs, finish)
            }
        }

        try {
            recognizer.process(InputImage.fromBitmap(crop, 0))
                .addOnSuccessListener { result ->
                    runCatching {
                        val readings = when (region) {
                            ScanRegion.MATCH_TIMER -> MatchReadings(
                                timerSeconds = HudTextParser.timerSeconds(result.text)
                            )
                            ScanRegion.KDA_AND_GOLD -> {
                                val kda = HudTextParser.kda(result.text)
                                MatchReadings(
                                    kills = kda?.first,
                                    deaths = kda?.second,
                                    assists = kda?.third,
                                    gold = HudTextParser.goldAmount(result.text)
                                )
                            }
                            ScanRegion.MINIMAP -> MatchReadings()
                        }
                        onReadings(engine.accept(readings))
                    }
                }
                .addOnFailureListener {
                    engine.invalidateFingerprint(region)
                }
                .addOnCompleteListener {
                    finishTask()
                }
        } catch (_: Exception) {
            engine.invalidateFingerprint(region)
            finishTask()
        }
    }

    private fun beginTask(): Boolean = synchronized(lifecycleLock) {
        if (closed || recognizerClosed) {
            false
        } else {
            pendingTasks += 1
            true
        }
    }

    private fun endTask() {
        val shouldClose = synchronized(lifecycleLock) {
            pendingTasks = (pendingTasks - 1).coerceAtLeast(0)
            if (closed && pendingTasks == 0 && !recognizerClosed) {
                recognizerClosed = true
                true
            } else false
        }
        if (shouldClose) runCatching { recognizer.close() }
    }

    fun close() {
        val shouldClose = synchronized(lifecycleLock) {
            closed = true
            if (pendingTasks == 0 && !recognizerClosed) {
                recognizerClosed = true
                true
            } else false
        }
        if (shouldClose) runCatching { recognizer.close() }
    }
}
