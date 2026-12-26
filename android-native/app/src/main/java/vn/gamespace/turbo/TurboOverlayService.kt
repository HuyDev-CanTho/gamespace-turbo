package vn.gamespace.turbo

import android.app.ActivityManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

class TurboOverlayService : Service() {

    private lateinit var wm: WindowManager
    private var handleView: View? = null
    private var panelView: View? = null
    private var crosshairView: View? = null
    private var statsText: TextView? = null
    private var activePackage: String = ""
    private var crosshairColor: Int = Color.parseColor("#22D3EE")
    private var startTimeMs: Long = 0L
    private var dndOn: Boolean = false
    private val handler = Handler(Looper.getMainLooper())

    private val updateTick = object : Runnable {
        override fun run() {
            statsText?.let { tv ->
                val tempC = UsageTracker.getBatteryTempCelsius(this@TurboOverlayService)
                val batt = UsageTracker.getBatteryLevelPct(this@TurboOverlayService)
                val (usedMB, totalMB) = UsageTracker.getRamInfo(this@TurboOverlayService)
                val ramPct = if (totalMB > 0) (usedMB * 100 / totalMB) else 0
                val elapsedMin = (System.currentTimeMillis() - startTimeMs) / 60_000L
                tv.text = "${tempC}°C  •  🔋 ${batt}%  •  RAM ${ramPct}%  •  ${elapsedMin}p"
            }
            handler.postDelayed(this, 3000L)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        startForeground(101, buildNotification())
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        activePackage = intent?.getStringExtra("packageName") ?: activePackage
        val colorHex = intent?.getStringExtra("crosshairColor")
        if (!colorHex.isNullOrBlank()) {
            try { crosshairColor = Color.parseColor(colorHex) } catch (_: Exception) {}
        }
        if (startTimeMs == 0L) startTimeMs = System.currentTimeMillis()
        showEdgeHandle()
        if (intent?.getBooleanExtra("openPanel", false) == true) {
            togglePanel(forceOpen = true)
        }
        handler.removeCallbacks(updateTick)
        handler.post(updateTick)
        return START_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacks(updateTick)
        removeViewSafe(handleView)
        removeViewSafe(panelView)
        removeViewSafe(crosshairView)
        super.onDestroy()
    }

    private fun overlayType(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE

    private fun pillBg(fillHex: String, strokeHex: String, radiusPx: Float): GradientDrawable =
        GradientDrawable().apply {
            setColor(Color.parseColor(fillHex))
            setStroke(2, Color.parseColor(strokeHex))
            cornerRadius = radiusPx
        }

    private fun showEdgeHandle() {
        if (handleView != null || !Settings.canDrawOverlays(this)) return
        val handle = TextView(this).apply {
            text = "⚡"
            textSize = 18f
            setTextColor(Color.parseColor("#22D3EE"))
            background = pillBg("#E6060A12", "#22D3EE", 28f)
            gravity = Gravity.CENTER
            setPadding(16, 34, 18, 34)
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            y = -120
        }

        var initialY = 0
        var initialTouchY = 0f
        var moved = false
        handle.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialY = params.y
                    initialTouchY = event.rawY
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dy = (event.rawY - initialTouchY).toInt()
                    if (kotlin.math.abs(dy) > 10) moved = true
                    params.y = initialY + dy
                    try { wm.updateViewLayout(handle, params) } catch (_: Exception) {}
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) togglePanel()
                    true
                }
                else -> false
            }
        }
        wm.addView(handle, params)
        handleView = handle
    }

    private fun styledActionButton(label: String, strokeHex: String, onClick: () -> Unit): Button {
        return Button(this).apply {
            text = label
            textSize = 13f
            isAllCaps = false
            setTextColor(Color.parseColor("#F8FAFC"))
            background = pillBg("#CC111A2E", strokeHex, 20f)
            setPadding(24, 14, 24, 14)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = 10 }
            setOnClickListener { onClick() }
        }
    }

    private fun togglePanel(forceOpen: Boolean = false) {
        if (panelView != null && !forceOpen) {
            removeViewSafe(panelView)
            panelView = null
            statsText = null
            return
        }
        if (panelView != null) return

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = pillBg("#F2070C17", "#22D3EE", 32f)
            setPadding(30, 26, 30, 26)
            minimumWidth = 520

            addView(TextView(context).apply {
                text = "⚡ GAME TURBO HUD"
                setTextColor(Color.parseColor("#22D3EE"))
                textSize = 15f
                setPadding(0, 0, 0, 6)
            })

            statsText = TextView(context).apply {
                setTextColor(Color.parseColor("#94A3B8"))
                textSize = 12f
                setPadding(0, 0, 0, 18)
            }
            addView(statsText)

            addView(styledActionButton("🧹 Dọn RAM nền ngay", "#06B6D4") { cleanBackgroundRam() })
            addView(styledActionButton("🔕 Bật / Tắt Không làm phiền (DND)", "#8B5CF6") { toggleRealDnd() })
            addView(styledActionButton("🎯 Bật / Tắt Tâm ngắm (Crosshair)", "#10B981") { toggleCrosshair() })
            addView(styledActionButton("🎙️ Đổi giọng: Chuyển chế độ (${VoiceChangerEngine.getMode()})", "#F59E0B") {
                val modes = listOf("normal", "deep", "girl", "chipmunk", "robot", "echo")
                val next = modes[(modes.indexOf(VoiceChangerEngine.getMode()) + 1) % modes.size]
                VoiceChangerEngine.setMode(next)
                Toast.makeText(this@TurboOverlayService, "Chế độ giọng: $next", Toast.LENGTH_SHORT).show()
            })
            addView(styledActionButton("✕ Thu gọn thanh bên", "#475569") {
                removeViewSafe(panelView)
                panelView = null
                statsText = null
            })
            addView(styledActionButton("■ Tắt Game Turbo Overlay", "#EF4444") { stopSelf() })
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            x = 24
        }
        wm.addView(box, params)
        panelView = box
        handler.post(updateTick)
    }

    private fun cleanBackgroundRam() {
        val am = getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        var killed = 0
        for (app in packageManager.getInstalledApplications(0)) {
            if (app.packageName != packageName && app.packageName != activePackage) {
                try {
                    am.killBackgroundProcesses(app.packageName)
                    killed++
                } catch (_: Exception) {}
            }
        }
        Toast.makeText(this, "Đã dọn $killed tiến trình chạy nền!", Toast.LENGTH_SHORT).show()
    }

    private fun toggleRealDnd() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (!nm.isNotificationPolicyAccessGranted) {
            Toast.makeText(this, "Vui lòng cấp quyền DND trong Cài đặt!", Toast.LENGTH_LONG).show()
            startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        }
        dndOn = !dndOn
        nm.setInterruptionFilter(
            if (dndOn) NotificationManager.INTERRUPTION_FILTER_PRIORITY
            else NotificationManager.INTERRUPTION_FILTER_ALL
        )
        Toast.makeText(this, if (dndOn) "DND: BẬT" else "DND: TẮT", Toast.LENGTH_SHORT).show()
    }

    private fun toggleCrosshair() {
        if (crosshairView != null) {
            removeViewSafe(crosshairView)
            crosshairView = null
            return
        }
        val dot = TextView(this).apply {
            text = "✛"
            textSize = 26f
            setTextColor(crosshairColor)
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.CENTER }
        wm.addView(dot, params)
        crosshairView = dot
    }

    private fun removeViewSafe(v: View?) {
        if (v != null) {
            try { wm.removeView(v) } catch (_: Exception) {}
        }
    }

    private fun buildNotification(): Notification {
        val channelId = "gamespace_turbo_overlay"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(channelId, "GameSpace Turbo", NotificationManager.IMPORTANCE_LOW)
            (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).createNotificationChannel(ch)
        }
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            Notification.Builder(this, channelId) else @Suppress("DEPRECATION") Notification.Builder(this)
        return builder
            .setContentTitle("GameSpace Turbo đang hoạt động")
            .setContentText("Thanh nổi cạnh màn hình • Nhiệt độ & RAM thời gian thực")
            .setSmallIcon(android.R.drawable.ic_media_play)
            .build()
    }
}
