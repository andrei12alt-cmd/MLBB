package com.projectmei.meihub.scanner

import android.app.Activity
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean

class CaptureService : Service() {
    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var worker: HandlerThread? = null
    private var handler: Handler? = null
    private val recognizerDelegate = lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }
    private val recognizer by recognizerDelegate
    private val draftLifecycleLock = Any()
    private var pendingDraftTasks = 0
    private var draftRecognizerCloseRequested = false
    private var draftRecognizerClosed = false
    private var projectionCallback: MediaProjection.Callback? = null
    private val minimapTracker = MinimapEnemyTracker()
    private val hudProcessorDelegate = lazy {
        LiveHudOcrProcessor(
            onReadings = { update ->
                val value = update.accepted
                val timer = value.timerSeconds?.toString() ?: "--"
                val kills = value.kills?.toString() ?: "-"
                val deaths = value.deaths?.toString() ?: "-"
                val assists = value.assists?.toString() ?: "-"
                val gold = value.gold?.toString() ?: "--"
                broadcastStatus("HUD • " + timer + "s • " + kills + "/" + deaths + "/" + assists + " • " + gold + " gold")
            },
            onMinimapChanged = { crop ->
                try {
                    val points = MinimapEnemyDetector.detect(crop)
                    val analysis = minimapTracker.update(points, android.os.SystemClock.elapsedRealtime())
                    broadcastStatus("MINIMAP • " + analysis.visibleEnemyCount + " visible now • " + analysis.sightings.size + " last-seen tracked")
                } finally {
                    crop.recycle()
                }
            }
        )
    }
    private val hudProcessor by hudProcessorDelegate
    private val processing = AtomicBoolean(false)
    private val draftPickDetector = DraftPickDetector()
    private var lastDraftPhase: DraftPhase? = null
    private var heroIds: List<String> = emptyList()
    private var heroNames: List<String> = emptyList()
    private var scanMode: String = "DRAFT"

    override fun onCreate() {
        super.onCreate()
        val channel = NotificationChannel("capture", "MeiHub screen scanner", NotificationManager.IMPORTANCE_LOW)
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        worker = HandlerThread("MeiHubScreenCapture").also { it.start() }
        handler = Handler(worker!!.looper)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val notification = NotificationCompat.Builder(this, "capture")
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setContentTitle("MeiHub screen scanner active")
            .setContentText("Reading the shared game screen on this device.")
            .setOngoing(true).build()
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(42, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
            } else startForeground(42, notification)
        } catch (error: Exception) {
            broadcastStatus("SCANNER START ERROR • " + (error.message ?: "FOREGROUND PERMISSION REQUIRED"))
            stopSelf()
            return START_NOT_STICKY
        }

        if (projection != null) {
            val requestedMode = intent?.getStringExtra("scan_mode") ?: "DRAFT"
            val message = if (requestedMode == scanMode) {
                "SCANNER ALREADY ACTIVE • STOP IT BEFORE STARTING A NEW SESSION"
            } else {
                "SCAN MODE CHANGE BLOCKED • STOP THE CURRENT SCANNER FIRST"
            }
            broadcastStatus(message)
            return START_NOT_STICKY
        }
        scanMode = intent?.getStringExtra("scan_mode") ?: "DRAFT"
        if (scanMode == "DRAFT") {
            draftPickDetector.reset()
            lastDraftPhase = null
        }
        heroIds = if (scanMode == "DRAFT") intent?.getStringArrayListExtra("hero_ids") ?: emptyList() else emptyList()
        heroNames = if (scanMode == "DRAFT") intent?.getStringArrayListExtra("hero_names") ?: emptyList() else emptyList()
        val resultCode = intent?.getIntExtra("resultCode", Activity.RESULT_CANCELED) ?: Activity.RESULT_CANCELED
        val data = readCaptureIntent(intent)
        if (resultCode != Activity.RESULT_OK || data == null) {
            stopSelf()
            return START_NOT_STICKY
        }

        try {
            val manager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            projection = manager.getMediaProjection(resultCode, data)
            val metrics = resources.displayMetrics
            val width = metrics.widthPixels
            val height = metrics.heightPixels
            val density = metrics.densityDpi
            imageReader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
            imageReader?.setOnImageAvailableListener({ reader ->
                val image = reader.acquireLatestImage() ?: return@setOnImageAvailableListener
                processFrame(image)
            }, handler)
            val callback = object : MediaProjection.Callback() {
                override fun onStop() {
                    releaseCapture()
                    stopSelf()
                }
            }
            projectionCallback = callback
            projection?.registerCallback(callback, handler)
            virtualDisplay = projection?.createVirtualDisplay(
                "MeiHubDraftCapture", width, height, density,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                imageReader?.surface, null, handler
            )
            broadcastStatus("SCANNER ACTIVE • ANALYZING GAME SCREEN")
        } catch (error: Exception) {
            broadcastStatus("SCANNER ERROR • " + (error.message ?: "CAPTURE FAILED"))
            stopSelf()
        }
        return START_NOT_STICKY
    }

    @Suppress("DEPRECATION")
    private fun readCaptureIntent(intent: Intent?): Intent? =
        if (Build.VERSION.SDK_INT >= 33) intent?.getParcelableExtra("data", Intent::class.java)
        else intent?.getParcelableExtra("data")

    private fun processFrame(image: Image) {
        if (scanMode == "HUD" && !hudProcessor.shouldProcessFrame()) {
            runCatching { image.close() }
            return
        }
        if (!processing.compareAndSet(false, true)) {
            runCatching { image.close() }
            return
        }

        var padded: Bitmap? = null
        var bitmap: Bitmap? = null
        var asyncOwnsBitmap = false
        var hudOwnsBitmap = false
        var draftTaskStarted = false
        val draftTaskReleased = AtomicBoolean(false)
        try {
            val plane = image.planes[0]
            val buffer = plane.buffer
            val pixelStride = plane.pixelStride
            val rowStride = plane.rowStride
            require(pixelStride == 4 && rowStride >= image.width * pixelStride &&
                rowStride % pixelStride == 0
            ) { "UNSUPPORTED IMAGE STRIDE" }
            val paddedWidth = rowStride / pixelStride
            padded = Bitmap.createBitmap(paddedWidth, image.height, Bitmap.Config.ARGB_8888)
            // ImageReader may omit unused padding bytes after the final row.
            // Copy row-by-row into a zero-padded buffer to avoid BufferUnderflow.
            val paddedBytes = ByteArray(rowStride * image.height)
            buffer.rewind()
            val rowBytes = image.width * pixelStride
            for (row in 0 until image.height) {
                val available = buffer.remaining().coerceAtMost(rowBytes)
                if (available <= 0) break
                buffer.get(paddedBytes, row * rowStride, available)
                val rowPadding = (rowStride - rowBytes).coerceAtLeast(0)
                if (rowPadding > 0 && buffer.remaining() >= rowPadding) {
                    buffer.position(buffer.position() + rowPadding)
                }
            }
            padded.copyPixelsFromBuffer(ByteBuffer.wrap(paddedBytes))
            bitmap = Bitmap.createBitmap(padded, 0, 0, image.width, image.height)
            padded.recycle()
            padded = null

            if (scanMode == "HUD") {
                val frame = requireNotNull(bitmap)
                bitmap = null
                hudProcessor.process(frame) {
                    processing.set(false)
                }
                // Transfer ownership only after process() accepts the frame.
                // If it throws synchronously, the finally block still recycles it.
                hudOwnsBitmap = true
                return
            }

            val draftBitmap = requireNotNull(bitmap)
            if (!beginDraftTask()) {
                throw IllegalStateException("DRAFT SCANNER IS STOPPING")
            }
            draftTaskStarted = true
            recognizer.process(InputImage.fromBitmap(draftBitmap, 0))
                .addOnSuccessListener { result ->
                    val ocrLines = result.textBlocks.flatMap { block ->
                        block.lines.mapNotNull { line ->
                            val bounds = line.boundingBox ?: return@mapNotNull null
                            DraftOcrLine(line.text, bounds.left, bounds.top, bounds.right, bounds.bottom)
                        }
                    }
                    val phase = draftPickDetector.detectPhase(ocrLines)
                    if (phase != lastDraftPhase) {
                        lastDraftPhase = phase
                        broadcastStatus(
                            when (phase) {
                                DraftPhase.BAN -> "DRAFT BAN PHASE • HERO PICKS PAUSED"
                                DraftPhase.PICK -> "DRAFT PICK PHASE • CONFIRMING TEAM SLOTS"
                                DraftPhase.UNKNOWN -> "DRAFT PHASE UNKNOWN • HERO PICKS PAUSED"
                            }
                        )
                    }
                    val heroes = heroIds.indices.mapNotNull { index ->
                        val id = heroIds.getOrNull(index) ?: return@mapNotNull null
                        val name = heroNames.getOrNull(index) ?: return@mapNotNull null
                        com.projectmei.meihub.models.Hero(
                            id = id,
                            name = name,
                            roles = "",
                            portraitUrl = ""
                        )
                    }
                    draftPickDetector.observe(
                        ocrLines, heroes, draftBitmap.width, draftBitmap.height,
                        android.os.SystemClock.elapsedRealtime()
                    ).forEach { pick ->
                        val event = Intent(ACTION_HERO_DETECTED).setPackage(packageName)
                            .putExtra("hero_id", pick.hero.id)
                            .putExtra("hero_name", pick.hero.name)
                            .putExtra("side", pick.side)
                            .putExtra("slot", pick.slot)
                        sendBroadcast(event)
                    }
                }
                .addOnFailureListener { broadcastStatus("SCAN OCR ERROR • " + (it.message ?: "TRY AGAIN")) }
                .addOnCompleteListener {
                    if (!draftBitmap.isRecycled) runCatching { draftBitmap.recycle() }
                    if (draftTaskReleased.compareAndSet(false, true)) endDraftTask()
                    processing.set(false)
                }
            asyncOwnsBitmap = true
            bitmap = null
        } catch (error: Exception) {
            broadcastStatus("FRAME ERROR • " + (error.message ?: "UNKNOWN"))
        } finally {
            runCatching { image.close() }
            padded?.let { if (!it.isRecycled) runCatching { it.recycle() } }
            bitmap?.let { if (!it.isRecycled) runCatching { it.recycle() } }
            if (draftTaskStarted && draftTaskReleased.compareAndSet(false, true)) endDraftTask()
            if (!asyncOwnsBitmap && !hudOwnsBitmap) processing.set(false)
        }
    }

    private fun beginDraftTask(): Boolean = synchronized(draftLifecycleLock) {
        if (draftRecognizerCloseRequested || draftRecognizerClosed) false
        else {
            pendingDraftTasks += 1
            true
        }
    }

    private fun endDraftTask() {
        val shouldClose = synchronized(draftLifecycleLock) {
            pendingDraftTasks = (pendingDraftTasks - 1).coerceAtLeast(0)
            if (draftRecognizerCloseRequested && pendingDraftTasks == 0 && !draftRecognizerClosed) {
                draftRecognizerClosed = true
                true
            } else false
        }
        if (shouldClose) runCatching { recognizer.close() }
    }

    private fun closeDraftRecognizer() {
        val shouldClose = synchronized(draftLifecycleLock) {
            draftRecognizerCloseRequested = true
            if (pendingDraftTasks == 0 && !draftRecognizerClosed && recognizerDelegate.isInitialized()) {
                draftRecognizerClosed = true
                true
            } else false
        }
        if (shouldClose) runCatching { recognizer.close() }
    }

    private fun broadcastStatus(message: String) {
        sendBroadcast(Intent(ACTION_SCAN_STATUS).setPackage(packageName).putExtra("status", message))
    }

    private fun releaseCapture() {
        virtualDisplay?.release()
        virtualDisplay = null
        imageReader?.setOnImageAvailableListener(null, null)
        imageReader?.close()
        imageReader = null
        val activeProjection = projection
        projection = null
        projectionCallback?.let { callback ->
            runCatching { activeProjection?.unregisterCallback(callback) }
        }
        projectionCallback = null
        runCatching { activeProjection?.stop() }
    }

    override fun onDestroy() {
        releaseCapture()
        closeDraftRecognizer()
        if (hudProcessorDelegate.isInitialized()) hudProcessor.close()
        worker?.quitSafely()
        worker = null
        handler = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_HERO_DETECTED = "com.projectmei.meihub.HERO_DETECTED"
        const val ACTION_SCAN_STATUS = "com.projectmei.meihub.SCAN_STATUS"
    }
}
