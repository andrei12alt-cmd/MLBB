package com.teahack.mlbb.scanner

import android.app.*
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.util.DisplayMetrics
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import androidx.core.content.IntentCompat
import com.teahack.mlbb.database.AppDatabase
import com.teahack.mlbb.models.Hero
import kotlinx.coroutines.*

/**
 * Foreground service for user-approved MediaProjection screen scanning.
 * Frames are captured through a VirtualDisplay + ImageReader, throttled to one OCR pass every
 * [SCAN_INTERVAL_MS], and processed on-device with ML Kit. Nothing is stored or uploaded.
 */
class CaptureService : Service() {
    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var thread: HandlerThread? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val recognizer = HeroTextRecognizer()
    @Volatile private var heroes: List<Hero> = emptyList()
    @Volatile private var busy = false
    @Volatile private var lastScan = 0L

    override fun onCreate() {
        super.onCreate()
        val channel = NotificationChannel(CHANNEL, "Draft screen scanner", NotificationManager.IMPORTANCE_LOW)
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) { stopSelf(); return START_NOT_STICKY }
        val stopIntent = PendingIntent.getService(this, 1, Intent(this, CaptureService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE)
        val notification = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setContentTitle("MeiHub draft scanner active")
            .setContentText("Screen text is read on this device only.")
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Stop", stopIntent)
            .setOngoing(true).build()
        // Must be in the foreground with the mediaProjection type before obtaining the projection.
        startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED) ?: Activity.RESULT_CANCELED
        val data = intent?.let { IntentCompat.getParcelableExtra(it, EXTRA_DATA, Intent::class.java) }
        if (resultCode != Activity.RESULT_OK || data == null || projection != null) {
            if (projection == null) stopSelf()
            return START_NOT_STICKY
        }
        runCatching { startCapture(resultCode, data) }.onFailure { e ->
            ScannerBus.update { it.copy(running = false, message = "Scanner failed to start: ${e.message}") }
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun startCapture(resultCode: Int, data: Intent) {
        val manager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val proj = manager.getMediaProjection(resultCode, data) ?: error("projection unavailable")
        projection = proj
        val t = HandlerThread("meihub-capture").also { it.start() }; thread = t
        val handler = Handler(t.looper)
        // Android 14+ requires a callback registered before createVirtualDisplay.
        proj.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() { stopSelf() }
        }, handler)

        val (width, height, dpi) = screenSize()
        // Half resolution keeps OCR fast while names stay legible.
        val w = (width / 2).coerceAtLeast(360); val h = (height / 2).coerceAtLeast(360)
        val reader = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2).also { imageReader = it }
        reader.setOnImageAvailableListener({ r -> onFrame(r) }, handler)
        virtualDisplay = proj.createVirtualDisplay("meihub-scan", w, h, dpi / 2,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader.surface, null, handler)

        scope.launch { AppDatabase.get(this@CaptureService).heroDao().observeAll().collect { heroes = it } }
        ScannerBus.update { it.copy(running = true, framesProcessed = 0, message = "Scanning… open the MLBB draft screen") }
    }

    private fun onFrame(reader: ImageReader) {
        val image = runCatching { reader.acquireLatestImage() }.getOrNull() ?: return
        val now = System.currentTimeMillis()
        if (busy || now - lastScan < SCAN_INTERVAL_MS || heroes.isEmpty()) { image.close(); return }
        val bitmap = try {
            val plane = image.planes[0]
            val rowPadding = plane.rowStride - plane.pixelStride * image.width
            val padded = Bitmap.createBitmap(image.width + rowPadding / plane.pixelStride, image.height, Bitmap.Config.ARGB_8888)
            padded.copyPixelsFromBuffer(plane.buffer)
            if (rowPadding == 0) padded else Bitmap.createBitmap(padded, 0, 0, image.width, image.height).also { padded.recycle() }
        } catch (e: Exception) { null } finally { image.close() }
        bitmap ?: return
        busy = true; lastScan = now
        val pool = heroes
        scope.launch {
            try {
                val found = recognizer.recognize(bitmap, pool)
                ScannerBus.update { s ->
                    s.copy(framesProcessed = s.framesProcessed + 1, lastScanMillis = now,
                        detections = if (found.isNotEmpty()) found else s.detections,
                        message = if (found.isEmpty()) "Scanning… no hero names visible" else "Detected ${found.size} hero name(s)")
                }
            } catch (e: Exception) {
                ScannerBus.update { it.copy(message = "OCR error: ${e.message}") }
            } finally { bitmap.recycle(); busy = false }
        }
    }

    @Suppress("DEPRECATION")
    private fun screenSize(): Triple<Int, Int, Int> {
        val wm = getSystemService(WindowManager::class.java)
        val dpi = resources.displayMetrics.densityDpi
        return if (Build.VERSION.SDK_INT >= 30) {
            val b = wm.maximumWindowMetrics.bounds; Triple(b.width(), b.height(), dpi)
        } else {
            val m = DisplayMetrics(); wm.defaultDisplay.getRealMetrics(m); Triple(m.widthPixels, m.heightPixels, dpi)
        }
    }

    override fun onDestroy() {
        virtualDisplay?.release(); virtualDisplay = null
        imageReader?.close(); imageReader = null
        projection?.stop(); projection = null
        thread?.quitSafely(); thread = null
        scope.cancel()
        recognizer.close()
        ScannerBus.update { it.copy(running = false, message = "Scanner stopped") }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val EXTRA_RESULT_CODE = "resultCode"
        const val EXTRA_DATA = "data"
        const val ACTION_STOP = "com.teahack.mlbb.STOP_SCAN"
        private const val CHANNEL = "capture"
        private const val NOTIFICATION_ID = 42
        const val SCAN_INTERVAL_MS = 1500L
    }
}
