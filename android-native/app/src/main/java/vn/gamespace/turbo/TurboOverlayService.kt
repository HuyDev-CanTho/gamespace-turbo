package vn.gamespace.turbo

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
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
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import org.json.JSONObject
import kotlin.math.abs

/**
 * Passive floating HUD overlay (100% anti-ban safe):
 * NEVER reads game memory, injects code, modifies files, or simulates touches.
 */
class TurboOverlayService : Service() {

    companion object {
        @Volatile var isRunning = false
        val sessionTempCurve = mutableListOf<Double>()
    }

    private lateinit var wm: WindowManager
    private var handleView: View? = null
    private var panelView: View? = null
    private var crosshairView: View? = null
    private var afkLockView: View? = null
    private var statsView: TextView? = null
    private var dndBtn: Button? = null
    private var rotBtn: Button? = null
    private var chBtn: Button? = null
    private var voiceBtn: Button? = null

    private var activePackage: String = ""
    private var startTimeMs: Long = 0L
    private var dndOn: Boolean = false
    private var thermalWarned: Boolean = false
    private var breakWarnedMin: Long = 0L
    private var cfg: JSONObject = JSONObject()
    private val handler = Handler(Looper.getMainLooper())

    private val tick = object : Runnable {
        override fun run() {
            val parts = mutableListOf<String>()
            val elapsedMin = (System.currentTimeMillis() - startTimeMs) / 60_000L
            val tempC = UsageTracker.getBatteryTempC(this@TurboOverlayService)
            val batt = UsageTracker.getBatteryPct(this@TurboOverlayService)
            val (usedMB, totalMB) = UsageTracker.getRamInfo(this@TurboOverlayService)
            val ramPct = if (totalMB > 0) ((usedMB * 100) / totalMB).toInt() else -1
            val hz = UsageTracker.getRefreshRateHz(this@TurboOverlayService)

            if (tempC != null && sessionTempCurve.size < 40) {
                sessionTempCurve.add(tempC)
            }

            if (cfg.optBoolean("hudShowHz", true)) parts.add("${hz}Hz")
            if (cfg.optBoolean("hudShowRam", true) && ramPct >= 0) parts.add("RAM ${ramPct}%")
            if (cfg.optBoolean("hudShowTemp", true)) parts.add(if (tempC != null) "${tempC}°C" else "Nhiệt: N/A")
            if (cfg.optBoolean("hudShowBatt", true) && batt >= 0) parts.add("PIN ${batt}%")
            if (cfg.optBoolean("hudShowTime", true)) parts.add("${elapsedMin}p")

            statsView?.let { tv ->
                tv.text = if (parts.isEmpty()) "Không bật thông số" else parts.joinToString("  •  ")
                tv.setTextColor(when {
                    tempC != null && tempC >= 42.0 -> Color.parseColor("#EF4444")
                    tempC != null && tempC >= 39.0 -> Color.parseColor("#F59E0B")
                    else -> Color.parseColor("#D1D5DB")
                })
            }

            if (tempC != null && tempC >= 42.0 && !thermalWarned) {
                thermalWarned = true
                TurboHelper.haptic(this@TurboOverlayService, 60L)
                Toast.makeText(this@TurboOverlayService, "Cảnh báo quá nhiệt: ${tempC}°C", Toast.LENGTH_LONG).show()
            } else if (tempC != null && tempC < 39.0) thermalWarned = false

            val breakEvery = cfg.optInt("breakEveryMin", 45).toLong()
            if (breakEvery > 0 && elapsedMin > 0 && elapsedMin % breakEvery == 0L && elapsedMin != breakWarnedMin) {
                breakWarnedMin = elapsedMin
                TurboHelper.haptic(this@TurboOverlayService, 45L)
                Toast.makeText(this@TurboOverlayService, "Đã chơi ${elapsedMin} phút — nên nghỉ mắt!", Toast.LENGTH_LONG).show()
            }

            handler.postDelayed(this, 3000L)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        sessionTempCurve.clear()
        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        startForeground(101, buildNotif())
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        cfg = try { JSONObject(TurboHelper.getSettingsJson(this)) } catch (_: Exception) { JSONObject() }
        intent?.getStringExtra("packageName")?.takeIf { it.isNotBlank() }?.let { activePackage = it }
        if (startTimeMs == 0L) startTimeMs = System.currentTimeMillis()
        removeViewSafe(handleView); handleView = null
        showHandle()
        if (intent?.getBooleanExtra("openPanel", false) == true) togglePanel(forceOpen = true)
        handler.removeCallbacks(tick); handler.post(tick)
        return START_STICKY
    }

    override fun onDestroy() {
        isRunning = false
        handler.removeCallbacks(tick)
        removeViewSafe(handleView)
        removeViewSafe(panelView)
        removeViewSafe(crosshairView)
        removeViewSafe(afkLockView)
        super.onDestroy()
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun overlayType() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE
    private fun accentColor(): Int = try { Color.parseColor(cfg.optString("accent", "#FF5722")) } catch (_: Exception) { Color.parseColor("#FF5722") }
    private fun boxBg(fill: String, stroke: Int, radius: Float) = GradientDrawable().apply {
        setColor(Color.parseColor(fill)); setStroke(2, stroke); cornerRadius = radius
    }
    private fun hudGravitySide() = if (cfg.optString("hudSide", "left") == "right") Gravity.END else Gravity.START
    private fun hudWidthDp() = when (cfg.optString("hudSize", "md")) { "sm" -> 220; "lg" -> 290; else -> 256 }
    private fun hudTextSp() = when (cfg.optString("hudSize", "md")) { "sm" -> 10.5f; "lg" -> 12.5f; else -> 11.5f }

    private fun showHandle() {
        if (!Settings.canDrawOverlays(this)) return
        val accent = accentColor()
        val handle = TextView(this).apply {
            text = "GT"; textSize = hudTextSp(); typeface = Typeface.DEFAULT_BOLD
            setTextColor(accent); background = boxBg("#EE0B0C0E", accent, dp(8).toFloat())
            gravity = Gravity.CENTER; setPadding(dp(8), dp(14), dp(8), dp(14))
        }
        val keepOn = if (cfg.optBoolean("keepScreenOn", true)) WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON else 0
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType(), WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or keepOn, PixelFormat.TRANSLUCENT
        ).apply { gravity = hudGravitySide() or Gravity.CENTER_VERTICAL; y = -dp(50) }

        var iy = 0; var ty = 0f; var moved = false
        handle.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> { iy = params.y; ty = e.rawY; moved = false; true }
                MotionEvent.ACTION_MOVE -> {
                    val dy = (e.rawY - ty).toInt(); if (abs(dy) > 10) moved = true
                    params.y = iy + dy; try { wm.updateViewLayout(handle, params) } catch (_: Exception) {}; true
                }
                MotionEvent.ACTION_UP -> { if (!moved) togglePanel(); true }
                else -> false
            }
        }
        wm.addView(handle, params); handleView = handle
    }

    private fun actBtn(label: String, stroke: Int, onClick: () -> Unit) = Button(this).apply {
        text = label; textSize = hudTextSp(); isAllCaps = false; typeface = Typeface.DEFAULT_BOLD
        setTextColor(Color.parseColor("#F3F4F6")); background = boxBg("#FF14171C", stroke, dp(9).toFloat())
        setPadding(dp(10), dp(7), dp(10), dp(7)); minimumHeight = 0; minHeight = 0
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(5) }
        setOnClickListener { TurboHelper.haptic(context, 14L); onClick() }
    }

    private fun togglePanel(forceOpen: Boolean = false) {
        if (panelView != null && !forceOpen) { removeViewSafe(panelView); panelView = null; statsView = null; return }
        if (panelView != null) return
        val accent = accentColor()
        val neutral = Color.parseColor("#2C313A")

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = boxBg("#F50B0C0E", neutral, dp(13).toFloat())
            setPadding(dp(12), dp(12), dp(12), dp(10))
            minimumWidth = dp(hudWidthDp())

            addView(TextView(context).apply {
                text = "GAMESPACE TURBO HUD"; typeface = Typeface.DEFAULT_BOLD; setTextColor(accent)
                textSize = hudTextSp(); letterSpacing = 0.06f; setPadding(0, 0, 0, dp(3))
            })
            statsView = TextView(context).apply { textSize = hudTextSp() - 0.5f; setTextColor(Color.parseColor("#D1D5DB")); setPadding(0, 0, 0, dp(4)) }
            addView(statsView)
            addView(TextView(context).apply {
                text = "Chỉ dùng API Android gốc — an toàn, không can thiệp file game."
                textSize = 9.5f; setTextColor(Color.parseColor("#6B7280")); setPadding(0, 0, 0, dp(7))
            })

            addView(actBtn("Dọn RAM nền", accent) {
                val r = TurboHelper.cleanRamReal(this@TurboOverlayService, activePackage)
                TurboWidgetProvider.updateAll(this@TurboOverlayService)
                Toast.makeText(this@TurboOverlayService, "Giải phóng ${r.freedMB} MB (${r.killed} app)", Toast.LENGTH_SHORT).show()
                handler.post(tick)
            })
            dndBtn = actBtn(dndLabel(), neutral) { toggleDnd() }; addView(dndBtn)
            chBtn = actBtn(chLabel(), neutral) { toggleCrosshair() }; addView(chBtn)
            addView(actBtn("Khóa cảm ứng (Treo AFK)", neutral) { showAfkLock() })
            rotBtn = actBtn(rotLabel(), neutral) {
                if (!TurboHelper.canWriteSettings(this@TurboOverlayService)) {
                    Toast.makeText(this@TurboOverlayService, "Cần quyền Sửa cài đặt hệ thống", Toast.LENGTH_SHORT).show()
                    startActivity(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:$packageName")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                } else {
                    TurboHelper.setAutoRotate(this@TurboOverlayService, !TurboHelper.isAutoRotateOn(this@TurboOverlayService))
                    rotBtn?.text = rotLabel()
                }
            }; addView(rotBtn)
            voiceBtn = actBtn("Giọng DSP: ${VoiceChangerEngine.getMode().uppercase()}", neutral) {
                val next = VoiceChangerEngine.cycleMode()
                voiceBtn?.text = "Giọng DSP: ${next.uppercase()}"
            }; addView(voiceBtn)

            addView(TextView(context).apply { text = "Âm lượng"; textSize = 10f; setTextColor(Color.parseColor("#9CA3AF")); setPadding(0, dp(2), 0, 0) })
            addView(SeekBar(context).apply {
                max = 100; progress = TurboHelper.getVolumePct(this@TurboOverlayService).coerceAtLeast(0)
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) { if (fromUser) TurboHelper.setVolumePct(this@TurboOverlayService, p) }
                    override fun onStartTrackingTouch(sb: SeekBar?) {}
                    override fun onStopTrackingTouch(sb: SeekBar?) {}
                })
            })

            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(6), 0, 0)
                addView(Button(context).apply {
                    text = "Thu gọn"; textSize = 10.5f; isAllCaps = false; setTextColor(Color.parseColor("#D1D5DB"))
                    background = boxBg("#FF181B21", neutral, dp(8).toFloat())
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(5) }
                    setOnClickListener { removeViewSafe(panelView); panelView = null; statsView = null }
                })
                addView(Button(context).apply {
                    text = "Tắt HUD"; textSize = 10.5f; isAllCaps = false; setTextColor(Color.parseColor("#FCA5A5"))
                    background = boxBg("#FF1F1215", Color.parseColor("#7F1D1D"), dp(8).toFloat())
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    setOnClickListener { stopSelf() }
                })
            }
            addView(row)
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType(), WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL, PixelFormat.TRANSLUCENT
        ).apply { gravity = hudGravitySide() or Gravity.CENTER_VERTICAL; x = dp(10) }
        wm.addView(box, params); panelView = box; handler.post(tick)
    }

    private fun dndLabel() = "Không làm phiền: ${if (dndOn) "BẬT" else "TẮT"}"
    private fun chLabel() = "Tâm ngắm nổi: ${if (crosshairView != null) "BẬT" else "TẮT"}"
    private fun rotLabel() = "Khóa xoay: ${if (TurboHelper.isAutoRotateOn(this)) "TẮT" else "BẬT"}"

    private fun toggleDnd() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (!nm.isNotificationPolicyAccessGranted) {
            Toast.makeText(this, "Vui lòng cấp quyền DND", Toast.LENGTH_SHORT).show()
            startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        }
        dndOn = !dndOn
        nm.setInterruptionFilter(if (dndOn) NotificationManager.INTERRUPTION_FILTER_PRIORITY else NotificationManager.INTERRUPTION_FILTER_ALL)
        dndBtn?.text = dndLabel()
    }

    private fun toggleCrosshair() {
        if (crosshairView != null) { removeViewSafe(crosshairView); crosshairView = null; chBtn?.text = chLabel(); return }
        val color = try { Color.parseColor(cfg.optString("crosshairColor", "#FF5722")) } catch (_: Exception) { Color.parseColor("#FF5722") }
        val style = cfg.optString("crosshairStyle", "cross")
        val sizePx = dp(cfg.optInt("crosshairSize", 24).coerceIn(14, 52))
        val alpha = (cfg.optInt("crosshairOpacity", 88).coerceIn(25, 100) * 255) / 100
        val ch = CrosshairView(this, color, style, alpha)
        val lp = WindowManager.LayoutParams(
            sizePx, sizePx, overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.CENTER }
        wm.addView(ch, lp); crosshairView = ch; chBtn?.text = chLabel()
    }

    private fun showAfkLock() {
        if (afkLockView != null) return
        removeViewSafe(panelView); panelView = null; statsView = null
        val lock = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
            setBackgroundColor(Color.parseColor("#EC000000"))
            setPadding(dp(24), dp(24), dp(24), dp(24))
            addView(TextView(context).apply {
                text = "ĐÃ KHÓA CẢM ỨNG (AFK)"; textSize = 15f; typeface = Typeface.DEFAULT_BOLD
                setTextColor(accentColor()); gravity = Gravity.CENTER
            })
            addView(TextView(context).apply {
                text = "Game vẫn tiếp tục chạy bên dưới.\nNhấn giữ nút bên dưới để mở khóa."
                textSize = 12f; setTextColor(Color.parseColor("#9CA3AF")); gravity = Gravity.CENTER
                setPadding(0, dp(8), 0, dp(22))
            })
            addView(Button(context).apply {
                text = "NHẤN GIỮ ĐỂ MỞ KHÓA"; isAllCaps = false; typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.parseColor("#F3F4F6"))
                background = boxBg("#FF181B21", accentColor(), dp(12).toFloat())
                setPadding(dp(24), dp(14), dp(24), dp(14))
                setOnLongClickListener {
                    TurboHelper.haptic(context, 30L)
                    removeViewSafe(afkLockView); afkLockView = null
                    true
                }
                setOnClickListener {
                    Toast.makeText(context, "Hãy nhấn giữ để mở khóa màn hình", Toast.LENGTH_SHORT).show()
                }
            })
        }
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
            overlayType(), WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON, PixelFormat.TRANSLUCENT
        )
        wm.addView(lock, lp); afkLockView = lock
    }

    private fun removeViewSafe(v: View?) {
        if (v != null) try { wm.removeView(v) } catch (_: Exception) {}
    }

    private fun buildNotif(): Notification {
        val chId = "gamespace_hud_v1"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
                .createNotificationChannel(NotificationChannel(chId, "GameSpace Turbo", NotificationManager.IMPORTANCE_LOW))
        }
        val b = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) Notification.Builder(this, chId)
        else @Suppress("DEPRECATION") Notification.Builder(this)
        return b.setContentTitle("GameSpace Turbo HUD")
            .setContentText("HUD an toàn • Giám sát phần cứng & khóa AFK")
            .setSmallIcon(R.mipmap.ic_launcher).build()
    }

    private class CrosshairView(ctx: Context, color: Int, private val style: String, alpha: Int) : View(ctx) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; this.alpha = alpha; strokeWidth = 4f; this.style = Paint.Style.STROKE }
        private val fp = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; this.alpha = alpha; this.style = Paint.Style.FILL }
        override fun onDraw(c: Canvas) {
            val cx = width / 2f; val cy = height / 2f; val r = minOf(cx, cy) * 0.72f
            when (style) {
                "dot" -> c.drawCircle(cx, cy, maxOf(4f, r * 0.28f), fp)
                "circle" -> { c.drawCircle(cx, cy, r, p); c.drawCircle(cx, cy, 3f, fp) }
                else -> {
                    val g = r * 0.3f
                    c.drawLine(cx - r, cy, cx - g, cy, p); c.drawLine(cx + g, cy, cx + r, cy, p)
                    c.drawLine(cx, cy - r, cx, cy - g, p); c.drawLine(cx, cy + g, cx, cy + r, p)
                    c.drawCircle(cx, cy, 2.5f, fp)
                }
            }
        }
    }
}
