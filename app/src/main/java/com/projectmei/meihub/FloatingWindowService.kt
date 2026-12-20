package com.projectmei.meihub

import android.app.Service
import android.content.Intent
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView

class FloatingWindowService : Service() {
    private var windowManager: WindowManager? = null
    private var panel: LinearLayout? = null
    private var details: TextView? = null
    private var params: WindowManager.LayoutParams? = null

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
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
            val root = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(14, 12, 14, 12)
                background = GradientDrawable().apply {
                    setColor(0xEE080A0F.toInt())
                    cornerRadius = 24f
                    setStroke(2, 0xFFD6B15E.toInt())
                }
            }
            val heading = TextView(this).apply {
                textSize = 13f
                setTextColor(0xFFD6B15E.toInt())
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
                setTextColor(0xFFD6B15E.toInt())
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
            windowManager?.addView(root, layout)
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
