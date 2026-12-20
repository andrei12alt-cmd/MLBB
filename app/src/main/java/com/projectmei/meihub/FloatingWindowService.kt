package com.projectmei.meihub

import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.projectmei.meihub.scanner.CaptureService

class FloatingWindowService : Service() {
    private var windowManager: WindowManager? = null
    private var panel: LinearLayout? = null
    private var details: TextView? = null
    private var params: WindowManager.LayoutParams? = null
    private val updateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val title = intent?.getStringExtra(EXTRA_TITLE) ?: "MEIHUB • LIVE DRAFT"
            val body = intent?.getStringExtra(EXTRA_BODY) ?: "Open MeiHub to load draft suggestions."
            showOrUpdate(title, body)
        }
    }

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        ContextCompat.registerReceiver(
            this,
            updateReceiver,
            IntentFilter(ACTION_UPDATE),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopPanel()
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_UPDATE, null -> {
                val title = intent?.getStringExtra(EXTRA_TITLE) ?: "MEIHUB • LIVE DRAFT"
                val body = intent?.getStringExtra(EXTRA_BODY) ?: "Open MeiHub to load draft suggestions."
                showOrUpdate(title, body)
            }
        }
        return START_NOT_STICKY
    }

    private fun showOrUpdate(title: String, body: String) {
        if (panel == null) {
            if (!Settings.canDrawOverlays(this)) {
                sendBroadcast(
                    Intent(CaptureService.ACTION_SCAN_STATUS)
                        .setPackage(packageName)
                        .putExtra("status", "FLOATING WINDOW PERMISSION REVOKED")
                )
                stopSelf()
                return
            }
            val root = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(14, 12, 14, 12)
                background = GradientDrawable().apply {
                    setColor(0xEE101A14.toInt())
                    cornerRadius = 24f
                    setStroke(2, 0xFF39FF83.toInt())
                }
            }
            val heading = TextView(this).apply {
                textSize = 13f
                setTextColor(0xFF39FF83.toInt())
                typeface = android.graphics.Typeface.DEFAULT_BOLD
                setPadding(0, 0, 0, 8)
            }
            val content = TextView(this).apply {
                textSize = 12f
                setTextColor(0xFFFFFFFF.toInt())
                maxLines = 9
                setLineSpacing(2f, 1f)
            }
            val close = TextView(this).apply {
                text = "CLOSE  ×"
                textSize = 11f
                setTextColor(0xFFFFD36A.toInt())
                gravity = Gravity.END
                setPadding(0, 10, 0, 0)
                setOnClickListener {
                    stopPanel()
                    stopSelf()
                }
            }
            root.addView(heading)
            root.addView(content)
            root.addView(close)
            val windowType = if (Build.VERSION.SDK_INT >= 26)
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else WindowManager.LayoutParams.TYPE_PHONE
            val layout = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                windowType,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                x = 16
                y = 180
            }
            root.setOnTouchListener(object : View.OnTouchListener {
                private var startX = 0
                private var startY = 0
                private var touchX = 0f
                private var touchY = 0f
                override fun onTouch(view: View, event: MotionEvent): Boolean {
                    when (event.action) {
                        MotionEvent.ACTION_DOWN -> {
                            startX = layout.x
                            startY = layout.y
                            touchX = event.rawX
                            touchY = event.rawY
                            return true
                        }
                        MotionEvent.ACTION_MOVE -> {
                            layout.x = startX + (event.rawX - touchX).toInt()
                            layout.y = startY + (event.rawY - touchY).toInt()
                            windowManager?.updateViewLayout(root, layout)
                            return true
                        }
                    }
                    return false
                }
            })
            try {
                windowManager?.addView(root, layout)
            } catch (error: SecurityException) {
                sendBroadcast(
                    Intent(CaptureService.ACTION_SCAN_STATUS)
                        .setPackage(packageName)
                        .putExtra("status", "FLOATING WINDOW ERROR • " + (error.message ?: "OVERLAY PERMISSION REQUIRED"))
                )
                stopSelf()
                return
            }
            panel = root
            details = content
            params = layout
            root.tag = heading
        }
        (panel?.tag as? TextView)?.text = title
        details?.text = body
    }

    private fun stopPanel() {
        panel?.let { view ->
            runCatching { windowManager?.removeView(view) }
        }
        panel = null
        details = null
        params = null
    }

    override fun onDestroy() {
        stopPanel()
        unregisterReceiver(updateReceiver)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_UPDATE = "com.projectmei.meihub.FLOATING_UPDATE"
        const val ACTION_STOP = "com.projectmei.meihub.FLOATING_STOP"
        const val EXTRA_TITLE = "floating_title"
        const val EXTRA_BODY = "floating_body"
    }
}
