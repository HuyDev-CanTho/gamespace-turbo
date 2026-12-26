package vn.gamespace.turbo

import android.Manifest
import android.annotation.SuppressLint
import android.app.ActivityManager
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private val prefs by lazy { getSharedPreferences("gamespace_secure_prefs", Context.MODE_PRIVATE) }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window.statusBarColor = Color.parseColor("#060A12")
        window.navigationBarColor = Color.parseColor("#060A12")

        webView = WebView(this).apply {
            setBackgroundColor(Color.parseColor("#060A12"))
            webViewClient = WebViewClient()
            webChromeClient = WebChromeClient()
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                databaseEnabled = true
                allowFileAccess = true
                @Suppress("DEPRECATION")
                allowFileAccessFromFileURLs = true
                @Suppress("DEPRECATION")
                allowUniversalAccessFromFileURLs = true
                mediaPlaybackRequiresUserGesture = false
                cacheMode = WebSettings.LOAD_DEFAULT
                textZoom = 100
            }
            addJavascriptInterface(AndroidBridge(), "AndroidBridge")
        }

        setContentView(webView)
        webView.loadUrl("file:///android_asset/web/index.html")

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (webView.canGoBack()) webView.goBack() else finish()
            }
        })
    }

    override fun onResume() {
        super.onResume()
        if (::webView.isInitialized) {
            webView.evaluateJavascript("window.onNativeResume && window.onNativeResume();", null)
        }
    }

    override fun onDestroy() {
        VoiceChangerEngine.stop()
        super.onDestroy()
    }

    private fun sha256(input: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }

    private fun getExtraPackages(): Set<String> {
        return prefs.getStringSet("extra_game_pkgs", emptySet())?.toSet() ?: emptySet()
    }

    inner class AndroidBridge {

        // ===== AUTH (NO DEMO ACCOUNTS) =====
        @JavascriptInterface
        fun getCurrentUserJson(): String {
            return prefs.getString("current_user", "") ?: ""
        }

        @JavascriptInterface
        fun registerEmail(name: String, email: String, password: String): String {
            val cleanEmail = email.trim().lowercase()
            val cleanName = name.trim()
            if (cleanName.length < 2) {
                return JSONObject().put("ok", false).put("error", "Tên hiển thị tối thiểu 2 ký tự.").toString()
            }
            if (!android.util.Patterns.EMAIL_ADDRESS.matcher(cleanEmail).matches()) {
                return JSONObject().put("ok", false).put("error", "Địa chỉ email không hợp lệ.").toString()
            }
            if (password.length < 6) {
                return JSONObject().put("ok", false).put("error", "Mật khẩu tối thiểu 6 ký tự.").toString()
            }
            val accountsJson = prefs.getString("accounts_map", "{}") ?: "{}"
            val accounts = JSONObject(accountsJson)
            if (accounts.has(cleanEmail)) {
                return JSONObject().put("ok", false).put("error", "Email này đã được đăng ký.").toString()
            }
            val userObj = JSONObject().apply {
                put("name", cleanName)
                put("email", cleanEmail)
                put("provider", "email")
                put("passwordHash", sha256("$cleanEmail:$password"))
            }
            accounts.put(cleanEmail, userObj)
            prefs.edit()
                .putString("accounts_map", accounts.toString())
                .putString("current_user", JSONObject().apply {
                    put("name", cleanName)
                    put("email", cleanEmail)
                    put("provider", "email")
                }.toString())
                .apply()
            return JSONObject().put("ok", true).put("user", JSONObject().put("name", cleanName).put("email", cleanEmail)).toString()
        }

        @JavascriptInterface
        fun loginEmail(email: String, password: String): String {
            val cleanEmail = email.trim().lowercase()
            if (!android.util.Patterns.EMAIL_ADDRESS.matcher(cleanEmail).matches()) {
                return JSONObject().put("ok", false).put("error", "Email không hợp lệ.").toString()
            }
            val accounts = JSONObject(prefs.getString("accounts_map", "{}") ?: "{}")
            if (!accounts.has(cleanEmail)) {
                return JSONObject().put("ok", false).put("error", "Email chưa đăng ký. Hãy chọn tab Đăng ký.").toString()
            }
            val saved = accounts.getJSONObject(cleanEmail)
            if (saved.optString("passwordHash") != sha256("$cleanEmail:$password")) {
                return JSONObject().put("ok", false).put("error", "Mật khẩu không chính xác.").toString()
            }
            val pubUser = JSONObject().apply {
                put("name", saved.optString("name"))
                put("email", cleanEmail)
                put("provider", "email")
            }
            prefs.edit().putString("current_user", pubUser.toString()).apply()
            return JSONObject().put("ok", true).put("user", pubUser).toString()
        }

        @JavascriptInterface
        fun startGoogleSignIn(): String {
            // Honest check: real Google OAuth requires Firebase google-services.json + SHA-1 fingerprint.
            return JSONObject().apply {
                put("ok", false)
                put("error", "Google Sign-In thật cần gắn file google-services.json (Firebase) và mã SHA-1 của repo. Hiện bạn hãy đăng ký & đăng nhập bằng Email thật.")
            }.toString()
        }

        @JavascriptInterface
        fun logout() {
            prefs.edit().remove("current_user").apply()
        }

        // ===== REAL GAMES + ICONS (NO DEMO) =====
        @JavascriptInterface
        fun getInstalledGamesJson(): String {
            val games = GameScanner.scanInstalledGames(this@MainActivity, getExtraPackages())
            val arr = JSONArray()
            for (g in games) {
                arr.put(JSONObject().apply {
                    put("packageName", g.packageName)
                    put("title", g.title)
                    put("genre", g.genre)
                    put("sizeMB", g.sizeMB)
                    put("icon", g.iconBase64)
                    put("playMinutes", UsageTracker.getTodayPlaytimeMinutes(this@MainActivity, g.packageName))
                })
            }
            return arr.toString()
        }

        @JavascriptInterface
        fun getAllUserAppsJson(): String {
            val apps = GameScanner.listLaunchableUserApps(this@MainActivity)
            val extras = getExtraPackages()
            val arr = JSONArray()
            for (a in apps) {
                arr.put(JSONObject().apply {
                    put("packageName", a.packageName)
                    put("title", a.title)
                    put("sizeMB", a.sizeMB)
                    put("icon", a.iconBase64)
                    put("added", extras.contains(a.packageName))
                })
            }
            return arr.toString()
        }

        @JavascriptInterface
        fun addCustomGamePackage(pkgName: String) {
            val cur = getExtraPackages().toMutableSet()
            cur.add(pkgName)
            prefs.edit().putStringSet("extra_game_pkgs", cur).apply()
        }

        @JavascriptInterface
        fun removeCustomGamePackage(pkgName: String) {
            val cur = getExtraPackages().toMutableSet()
            cur.remove(pkgName)
            prefs.edit().putStringSet("extra_game_pkgs", cur).apply()
        }

        // ===== REAL TELEMETRY =====
        @JavascriptInterface
        fun getTelemetryJson(): String {
            val (usedMB, totalMB) = UsageTracker.getRamInfo(this@MainActivity)
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val volPct = try {
                val cur = am.getStreamVolume(AudioManager.STREAM_MUSIC)
                val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                (cur * 100) / max
            } catch (_: Exception) { 70 }

            return JSONObject().apply {
                put("deviceName", "${Build.MANUFACTURER.uppercase()} ${Build.MODEL}")
                put("androidVersion", Build.VERSION.RELEASE)
                put("batteryTempC", UsageTracker.getBatteryTempCelsius(this@MainActivity))
                put("batteryPct", UsageTracker.getBatteryLevelPct(this@MainActivity))
                put("charging", UsageTracker.isCharging(this@MainActivity))
                put("ramUsedMB", usedMB)
                put("ramTotalMB", totalMB)
                put("ramPct", if (totalMB > 0) (usedMB * 100 / totalMB) else 0)
                put("refreshRateHz", UsageTracker.getRefreshRateHz(this@MainActivity))
                put("volumePct", volPct)
                put("overlayGranted", Settings.canDrawOverlays(this@MainActivity))
                put("dndGranted", nm.isNotificationPolicyAccessGranted)
                put("micGranted", ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
                put("voiceActive", VoiceChangerEngine.isRunning())
                put("voiceMode", VoiceChangerEngine.getMode())
            }.toString()
        }

        // ===== REAL BOOSTER / OVERLAY / LAUNCH =====
        @JavascriptInterface
        fun cleanRam(): Int {
            val am = getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            var killed = 0
            for (app in packageManager.getInstalledApplications(0)) {
                if (app.packageName != packageName) {
                    try {
                        am.killBackgroundProcesses(app.packageName)
                        killed++
                    } catch (_: Exception) {}
                }
            }
            return killed
        }

        @JavascriptInterface
        fun toggleDnd(enable: Boolean): Boolean {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (!nm.isNotificationPolicyAccessGranted) {
                runOnUiThread {
                    startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
                }
                return false
            }
            nm.setInterruptionFilter(
                if (enable) NotificationManager.INTERRUPTION_FILTER_PRIORITY
                else NotificationManager.INTERRUPTION_FILTER_ALL
            )
            return true
        }

        @JavascriptInterface
        fun setVolumePct(pct: Int) {
            try {
                val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
                val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                val target = (max * pct.coerceIn(0, 100)) / 100
                am.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0)
            } catch (_: Exception) {}
        }

        @JavascriptInterface
        fun startOverlay(pkgName: String, crosshairColor: String, openPanel: Boolean): Boolean {
            if (!Settings.canDrawOverlays(this@MainActivity)) {
                runOnUiThread {
                    startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
                }
                return false
            }
            runOnUiThread {
                val i = Intent(this@MainActivity, TurboOverlayService::class.java).apply {
                    putExtra("packageName", pkgName)
                    putExtra("crosshairColor", crosshairColor)
                    putExtra("openPanel", openPanel)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(i) else startService(i)
            }
            return true
        }

        @JavascriptInterface
        fun boostAndLaunchGame(pkgName: String, enableDnd: Boolean, showOverlay: Boolean, crosshairColor: String): Int {
            val killed = cleanRam()
            runOnUiThread {
                if (enableDnd) {
                    val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                    if (nm.isNotificationPolicyAccessGranted) {
                        nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY)
                    }
                }
                if (showOverlay && Settings.canDrawOverlays(this@MainActivity)) {
                    val i = Intent(this@MainActivity, TurboOverlayService::class.java).apply {
                        putExtra("packageName", pkgName)
                        putExtra("crosshairColor", crosshairColor)
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(i) else startService(i)
                }
                val launch = packageManager.getLaunchIntentForPackage(pkgName)
                if (launch != null) {
                    startActivity(launch)
                } else {
                    Toast.makeText(this@MainActivity, "Không mở được game ($pkgName)", Toast.LENGTH_SHORT).show()
                }
            }
            return killed
        }

        @JavascriptInterface
        fun openOverlayPermission() {
            runOnUiThread {
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            }
        }

        @JavascriptInterface
        fun openDndPermission() {
            runOnUiThread {
                startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
            }
        }

        @JavascriptInterface
        fun requestMicPermission() {
            runOnUiThread {
                ActivityCompat.requestPermissions(this@MainActivity, arrayOf(Manifest.permission.RECORD_AUDIO), 201)
            }
        }

        // ===== REAL VOICE CHANGER =====
        @JavascriptInterface
        fun setVoiceMode(mode: String) {
            VoiceChangerEngine.setMode(mode)
        }

        @JavascriptInterface
        fun toggleVoiceChanger(enable: Boolean): String {
            if (!enable) {
                VoiceChangerEngine.stop()
                return JSONObject().put("ok", true).put("active", false).toString()
            }
            if (ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                requestMicPermission()
                return JSONObject().put("ok", false).put("error", "Hãy cấp quyền Micro trước khi bật Đổi giọng!").toString()
            }
            val started = VoiceChangerEngine.start()
            return JSONObject().put("ok", started).put("active", started).put("error", if (started) "" else "Không khởi tạo được Micro.").toString()
        }
    }
}
