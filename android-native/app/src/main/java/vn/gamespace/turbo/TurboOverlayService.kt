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
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Real Foreground Service displaying the floating Game Turbo side handle & drawer
 * over any launched game on Android (requires SYSTEM_ALERT_WINDOW).
 * Supports real RAM cleanup, real DND toggle, real battery temp monitoring,
 * real crosshair overlay, and real-time playtime sync to the server.
 */
class TurboOverlayService : Service() {

    private lateinit var wm: WindowManager
    private var handleView: View? = null
    private var panelView: View? = null
    private var crosshairView: View? = null
    private var activePackage: String = ""
    private var startTimeMs: Long = 0L
    private var dndOn: Boolean = false
    private val handler = Handler(Looper.getMainLooper())

    private val syncTick = object : Runnable {
        override fun run() {
            val elapsedSec = (System.currentTimeMillis() - startTimeMs) / 1000L
            val tempC = UsageTracker.getBatteryTempCelsius(this@TurboOverlayService)
            val battPct = UsageTracker.getBatteryLevelPct(this@TurboOverlayService)
            if (activePackage.isNotEmpty()) {
                CoroutineScope(Dispatchers.IO).launch {
                    CloudSyncClient.pushLiveSession(activePackage, elapsedSec, tempC, battPct)
                }
            }
            handler.postDelayed(this, 10_000L) // real-time sync every 10s
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        startForeground(101, buildNotification())
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        activePackage = intent?.getStringExtra("packageName") ?: ""
        startTimeMs = System.currentTimeMillis()
        showEdgeHandle()
        handler.removeCallbacks(syncTick)
        handler.postDelayed(syncTick, 10_000L)
        return START_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacks(syncTick)
        removeViewSafe(handleView)
        removeViewSafe(panelView)
        removeViewSafe(crosshairView)
        super.onDestroy()
    }

    private fun overlayType(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE

    private fun showEdgeHandle() {
        if (handleView != null || !Settings.canDrawOverlays(this)) return
        val handle = TextView(this).apply {
            text = "›"
            textSize = 22f
            setTextColor(Color.parseColor("#041016"))
            setBackgroundColor(Color.parseColor("#22D3EE"))
            gravity = Gravity.CENTER
            setPadding(12, 36, 12, 36)
            setOnClickListener { togglePanel() }
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
        }
        wm.addView(handle, params)
        handleView = handle
    }

    private fun togglePanel() {
        if (panelView != null) {
            removeViewSafe(panelView)
            panelView = null
            return
        }
        val tempC = UsageTracker.getBatteryTempCelsius(this)
        val elapsedMin = (System.currentTimeMillis() - startTimeMs) / 60_000L

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#EE0B1120"))
            setPadding(36, 36, 36, 36)
            addView(TextView(context).apply {
                text = "⚡ GAME TURBO  •  ${tempC}°C  •  ${elapsedMin}m"
                setTextColor(Color.parseColor("#22D3EE"))
                textSize = 15f
            })
            addView(Button(context).apply {
                text = "🧹 Dọn RAM nền (Real)"
                setOnClickListener { cleanBackgroundRam() }
            })
            addView(Button(context).apply {
                text = "🔕 Bật / Tắt Không làm phiền (DND)"
                setOnClickListener { toggleRealDnd() }
            })
            addView(Button(context).apply {
                text = "🎯 Bật / Tắt Tâm ngắm (Crosshair)"
                setOnClickListener { toggleCrosshair() }
            })
            addView(Button(context).apply {
                text = "✕ Đóng thanh bên"
                setOnClickListener {
                    removeViewSafe(panelView)
                    panelView = null
                }
            })
            addView(Button(context).apply {
                text = "■ Dừng Game Turbo Overlay"
                setOnClickListener { stopSelf() }
            })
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
    }

    private fun cleanBackgroundRam() {
        val am = getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val pm = packageManager
        var killed = 0
        for (app in pm.getInstalledApplications(0)) {
            if (app.packageName != packageName && app.packageName != activePackage) {
                try {
                    am.killBackgroundProcesses(app.packageName)
                    killed++
                } catch (_: Exception) {}
            }
        }
        Toast.makeText(this, "Đã yêu cầu dọn $killed tiến trình nền!", Toast.LENGTH_SHORT).show()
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
            text = "＋"
            textSize = 24f
            setTextColor(Color.parseColor("#22D3EE"))
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.CENTER
        }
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
            .setContentText("Thanh nổi Game Turbo & đồng bộ thời gian chơi trực tiếp")
            .setSmallIcon(android.R.drawable.ic_media_play)
            .build()
    }
}
