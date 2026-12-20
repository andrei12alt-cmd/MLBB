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
import java.util.concurrent.atomic.AtomicBoolean

class CaptureService : Service() {
    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var worker: HandlerThread? = null
    private var handler: Handler? = null
    private val recognizer by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }
    private val minimapTracker = MinimapEnemyTracker()
    private val hudProcessor by lazy {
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
    private val processing = AtomicBoolean(false)
    private val detected = mutableSetOf<String>()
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
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(42, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else startForeground(42, notification)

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
            projection?.registerCallback(object : MediaProjection.Callback() {
                override fun onStop() {
                    releaseCapture()
                    stopSelf()
                }
            }, handler)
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
            image.close()
            return
        }
        if (!processing.compareAndSet(false, true)) {
            image.close()
            return
        }
        try {
            val plane = image.planes[0]
            val buffer = plane.buffer
            val pixelStride = plane.pixelStride
            val rowStride = plane.rowStride
            val paddedWidth = rowStride / pixelStride
            val padded = Bitmap.createBitmap(paddedWidth, image.height, Bitmap.Config.ARGB_8888)
            buffer.rewind()
            padded.copyPixelsFromBuffer(buffer)
            val bitmap = Bitmap.createBitmap(padded, 0, 0, image.width, image.height)
            padded.recycle()
            image.close()

            if (scanMode == "HUD") {
                hudProcessor.process(bitmap) {
                    if (!bitmap.isRecycled) bitmap.recycle()
                    processing.set(false)
                }
                return
            }

            recognizer.process(InputImage.fromBitmap(bitmap, 0))
                .addOnSuccessListener { result ->
                    result.textBlocks.forEach { block ->
                        block.lines.forEach { line ->
                            val normalized = line.text.trim().lowercase()
                            val index = heroNames.indexOfFirst { name ->
                                normalized == name.lowercase() || normalized.contains(name.lowercase())
                            }
                            if (index >= 0 && index < heroIds.size && detected.add(heroIds[index])) {
                                val centerX = line.boundingBox?.centerX() ?: bitmap.width / 2
                                val side = if (centerX < bitmap.width / 2) "ALLY" else "ENEMY"
                                val event = Intent(ACTION_HERO_DETECTED).setPackage(packageName)
                                    .putExtra("hero_id", heroIds[index])
                                    .putExtra("hero_name", heroNames[index])
                                    .putExtra("side", side)
                                sendBroadcast(event)
                            }
                        }
                    }
                }
                .addOnFailureListener { broadcastStatus("SCAN OCR ERROR • " + (it.message ?: "TRY AGAIN")) }
                .addOnCompleteListener {
                    bitmap.recycle()
                    processing.set(false)
                }
        } catch (error: Exception) {
            image.close()
            processing.set(false)
            broadcastStatus("FRAME ERROR • " + (error.message ?: "UNKNOWN"))
        }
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
        runCatching { activeProjection?.stop() }
    }

    override fun onDestroy() {
        releaseCapture()
        if (scanMode == "DRAFT") recognizer.close()
        if (scanMode == "HUD") hudProcessor.close()
        worker?.quitSafely()
        worker = null
        handler = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_HERO_DETECTED = "com.projectmei.meihub.HERO_DETECTED"
        const val ACTION_SCAN_STATUS = "com.projectmei.meihub.SCAN_STATUS"
    }
}
