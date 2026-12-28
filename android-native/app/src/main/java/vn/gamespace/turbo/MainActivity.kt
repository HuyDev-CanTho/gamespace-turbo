package vn.gamespace.turbo

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Color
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

class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private var activeSessionPkg: String = ""
    private var activeSessionTitle: String = ""
    private var activeSessionStartMs: Long = 0L
    private var lastPingMs: Int = -1

    private val gamesChangedReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (::webView.isInitialized) webView.evaluateJavascript("window.onGamesChanged && window.onGamesChanged();", null)
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        applySystemBars()

        webView = WebView(this).apply {
            setBackgroundColor(Color.parseColor("#0B0C0E"))
            webViewClient = WebViewClient()
            webChromeClient = WebChromeClient()
            settings.apply {
                javaScriptEnabled = true; domStorageEnabled = true; databaseEnabled = true
                allowFileAccess = true; cacheMode = WebSettings.LOAD_DEFAULT; textZoom = 100
            }
            isLongClickable = false
            setOnLongClickListener { true }
            isHapticFeedbackEnabled = false
            addJavascriptInterface(AndroidBridge(), "AndroidBridge")
        }
        setContentView(webView)
        webView.loadUrl("file:///android_asset/web/index.html")

        val filter = IntentFilter(TurboHelper.ACTION_GAMES_CHANGED)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) registerReceiver(gamesChangedReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        else registerReceiver(gamesChangedReceiver, filter)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() { if (webView.canGoBack()) webView.goBack() else finish() }
        })
    }

    private fun applySystemBars() {
        val cfg = try { JSONObject(TurboHelper.getSettingsJson(this)) } catch (_: Exception) { JSONObject() }
        val bg = Color.parseColor(if (cfg.optString("theme", "dark") == "light") "#F4F5F7" else "#0B0C0E")
        window.statusBarColor = bg; window.navigationBarColor = bg
    }

    override fun onResume() {
        super.onResume()
        if (activeSessionPkg.isNotBlank() && activeSessionStartMs > 0L) {
            UsageTracker.logSession(
                this, activeSessionPkg, activeSessionTitle, activeSessionStartMs,
                System.currentTimeMillis(), TurboOverlayService.sessionTempCurve.toList()
            )
            TurboOverlayService.sessionTempCurve.clear()
            activeSessionPkg = ""; activeSessionTitle = ""; activeSessionStartMs = 0L
        }
        TurboWidgetProvider.updateAll(this)
        if (::webView.isInitialized) webView.evaluateJavascript("window.onNativeResume && window.onNativeResume();", null)
    }

    override fun onDestroy() {
        try { unregisterReceiver(gamesChangedReceiver) } catch (_: Exception) {}
        VoiceChangerEngine.stop()
        super.onDestroy()
    }

    private fun extraPkgs(): Set<String> =
        TurboHelper.prefs(this).getStringSet("extra_game_pkgs", emptySet())?.toSet() ?: emptySet()

    inner class AndroidBridge {

        @JavascriptInterface
        fun getInstalledGamesJson(): String {
            val favs = TurboHelper.getFavorites(this@MainActivity)
            val arr = JSONArray()
            for (g in GameScanner.scanInstalledGames(this@MainActivity, extraPkgs())) {
                arr.put(JSONObject().apply {
                    put("packageName", g.packageName); put("title", g.title); put("genre", g.genre)
                    put("sizeMB", g.sizeMB); put("icon", g.iconBase64); put("favorite", favs.contains(g.packageName))
                    put("todayMin", UsageTracker.getTodayMinutes(this@MainActivity, g.packageName))
                    put("weekMin", UsageTracker.getWeekMinutes(this@MainActivity, g.packageName))
                    put("monthMin", UsageTracker.getMonthMinutes(this@MainActivity, g.packageName))
                })
            }
            return arr.toString()
        }

        @JavascriptInterface
        fun getAllUserAppsJson(): String {
            val ex = extraPkgs(); val arr = JSONArray()
            for (a in GameScanner.listLaunchableUserApps(this@MainActivity)) {
                arr.put(JSONObject().apply {
                    put("packageName", a.packageName); put("title", a.title); put("sizeMB", a.sizeMB)
                    put("icon", a.iconBase64); put("added", ex.contains(a.packageName))
                })
            }
            return arr.toString()
        }

        @JavascriptInterface fun addCustomGame(pkg: String) {
            val cur = extraPkgs().toMutableSet().apply { add(pkg) }
            TurboHelper.prefs(this@MainActivity).edit().putStringSet("extra_game_pkgs", cur).apply()
        }
        @JavascriptInterface fun removeCustomGame(pkg: String) {
            val cur = extraPkgs().toMutableSet().apply { remove(pkg) }
            TurboHelper.prefs(this@MainActivity).edit().putStringSet("extra_game_pkgs", cur).apply()
        }
        @JavascriptInterface fun toggleFavorite(pkg: String): Boolean = TurboHelper.toggleFavorite(this@MainActivity, pkg)
        @JavascriptInterface fun getGameProfileJson(pkg: String): String = TurboHelper.getGameProfileJson(this@MainActivity, pkg)
        @JavascriptInterface fun saveGameProfileJson(pkg: String, json: String) = TurboHelper.saveGameProfileJson(this@MainActivity, pkg, json)

        @JavascriptInterface
        fun getTelemetryJson(): String {
            val (usedMB, totalMB) = UsageTracker.getRamInfo(this@MainActivity)
            val tempC = UsageTracker.getBatteryTempC(this@MainActivity)
            val cpuMHz = UsageTracker.getCpuFreqMHz()
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            return JSONObject().apply {
                put("deviceName", "${Build.MANUFACTURER.uppercase()} ${Build.MODEL}")
                put("androidVersion", Build.VERSION.RELEASE); put("sdkInt", Build.VERSION.SDK_INT)
                put("abi", Build.SUPPORTED_ABIS.firstOrNull() ?: "unknown")
                put("cpuCores", UsageTracker.getCpuCores()); put("cpuFreqMHz", cpuMHz ?: JSONObject.NULL)
                put("ramUsedMB", usedMB); put("ramTotalMB", totalMB)
                put("ramPct", if (totalMB > 0) (usedMB * 100 / totalMB) else -1)
                put("batteryPct", UsageTracker.getBatteryPct(this@MainActivity))
                put("batteryTempC", tempC ?: JSONObject.NULL)
                put("charging", UsageTracker.isCharging(this@MainActivity))
                put("refreshRateHz", UsageTracker.getRefreshRateHz(this@MainActivity))
                put("volumePct", TurboHelper.getVolumePct(this@MainActivity))
                put("brightnessPct", TurboHelper.getBrightnessPct(this@MainActivity))
                put("autoRotate", TurboHelper.isAutoRotateOn(this@MainActivity))
                put("audioFxSupported", TurboHelper.supportsAudioFx())
                put("storage", DeviceTools.getStorageInfo())
                put("networkType", DeviceTools.getNetworkType(this@MainActivity))
                put("overlayGranted", Settings.canDrawOverlays(this@MainActivity))
                put("dndGranted", nm.isNotificationPolicyAccessGranted)
                put("usageGranted", TurboHelper.hasUsageStats(this@MainActivity))
                put("writeSettingsGranted", TurboHelper.canWriteSettings(this@MainActivity))
                put("micGranted", ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
                put("voiceActive", VoiceChangerEngine.isRunning())
                put("voiceMode", VoiceChangerEngine.getMode())
            }.toString()
        }

        @JavascriptInterface fun getAiAdviceJson(): String = DeviceTools.buildOfflineAdvice(this@MainActivity, lastPingMs).toString()
        @JavascriptInterface fun runBenchmarkJson(): String = DeviceTools.runBenchmark(this@MainActivity).toString()
        @JavascriptInterface fun getBenchmarksJson(): String = DeviceTools.getBenchmarksJson(this@MainActivity)

        @JavascriptInterface
        fun measurePingMs(host: String, port: Int): Int {
            val ms = DeviceTools.measurePingMs(host.trim().ifBlank { "1.1.1.1" }, if (port in 1..65535) port else 443)
            lastPingMs = ms; return ms
        }

        @JavascriptInterface
        fun cleanRamJson(): String {
            val r = TurboHelper.cleanRamReal(this@MainActivity)
            TurboHelper.haptic(this@MainActivity, 20L)
            TurboWidgetProvider.updateAll(this@MainActivity)
            return JSONObject().put("killed", r.killed).put("freedMB", r.freedMB).put("usedMB", r.usedMB).put("totalMB", r.totalMB).toString()
        }

        @JavascriptInterface
        fun toggleDnd(enable: Boolean): Boolean {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (!nm.isNotificationPolicyAccessGranted) { openDndPermission(); return false }
            nm.setInterruptionFilter(if (enable) NotificationManager.INTERRUPTION_FILTER_PRIORITY else NotificationManager.INTERRUPTION_FILTER_ALL)
            TurboHelper.haptic(this@MainActivity, 14L); return true
        }

        @JavascriptInterface fun setVolumePct(pct: Int): Boolean = TurboHelper.setVolumePct(this@MainActivity, pct)
        @JavascriptInterface fun setBrightnessPct(pct: Int): Boolean = TurboHelper.setBrightnessPct(this@MainActivity, pct)
        @JavascriptInterface fun setAutoRotate(enabled: Boolean): Boolean = TurboHelper.setAutoRotate(this@MainActivity, enabled)
        @JavascriptInterface fun getAudioProfilesJson(): String = TurboHelper.getAudioProfilesJson(this@MainActivity)
        @JavascriptInterface fun saveAudioProfilesJson(json: String) = TurboHelper.saveAudioProfilesJson(this@MainActivity, json)

        @JavascriptInterface
        fun getTimersJson(): String = TurboHelper.getTimersJson(this@MainActivity)
        @JavascriptInterface
        fun saveTimersJson(json: String) = TurboHelper.saveTimersJson(this@MainActivity, json)
        @JavascriptInterface
        fun notifyTimerDone(label: String) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val chId = "gamespace_timers"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                nm.createNotificationChannel(NotificationChannel(chId, "Hẹn giờ sự kiện", NotificationManager.IMPORTANCE_HIGH))
            }
            val b = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) android.app.Notification.Builder(this@MainActivity, chId)
            else @Suppress("DEPRECATION") android.app.Notification.Builder(this@MainActivity)
            try {
                nm.notify((System.currentTimeMillis() % 9999).toInt(),
                    b.setContentTitle("Hết giờ sự kiện game").setContentText(label).setSmallIcon(R.mipmap.ic_launcher).build())
            } catch (_: Exception) {}
            TurboHelper.haptic(this@MainActivity, 60L)
        }

        @JavascriptInterface fun setVoiceMode(mode: String) = VoiceChangerEngine.setMode(mode)
        @JavascriptInterface
        fun toggleVoiceChanger(enable: Boolean): String {
            if (!enable) { VoiceChangerEngine.stop(); return JSONObject().put("ok", true).put("active", false).toString() }
            if (ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                requestMicPermission()
                return JSONObject().put("ok", false).put("error", "Cần cấp quyền Micro để nghe thử DSP.").toString()
            }
            val ok = VoiceChangerEngine.start()
            return JSONObject().put("ok", ok).put("active", ok).put("error", if (ok) "" else "Không khởi tạo được Micro.").toString()
        }

        @JavascriptInterface
        fun startOverlay(pkg: String, openPanel: Boolean): Boolean {
            if (!Settings.canDrawOverlays(this@MainActivity)) { openOverlayPermission(); return false }
            runOnUiThread {
                val i = Intent(this@MainActivity, TurboOverlayService::class.java).putExtra("packageName", pkg).putExtra("openPanel", openPanel)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(i) else startService(i)
            }
            return true
        }

        @JavascriptInterface
        fun boostAndLaunchGame(pkg: String, title: String): String {
            val r = TurboHelper.cleanRamReal(this@MainActivity, pkg)
            val p = JSONObject(TurboHelper.getGameProfileJson(this@MainActivity, pkg))
            runOnUiThread {
                if (p.optBoolean("autoDnd", true)) {
                    val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                    if (nm.isNotificationPolicyAccessGranted) nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY)
                }
                val vol = p.optInt("volumePct", -1); if (vol in 0..100) TurboHelper.setVolumePct(this@MainActivity, vol)
                val br = p.optInt("brightnessPct", -1); if (br in 5..100) TurboHelper.setBrightnessPct(this@MainActivity, br)
                if (p.optBoolean("lockRotate", false)) TurboHelper.setAutoRotate(this@MainActivity, false)
                if (p.optBoolean("autoOverlay", true) && Settings.canDrawOverlays(this@MainActivity)) {
                    val i = Intent(this@MainActivity, TurboOverlayService::class.java).putExtra("packageName", pkg)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(i) else startService(i)
                }
                val launch = packageManager.getLaunchIntentForPackage(pkg)
                if (launch != null) {
                    activeSessionPkg = pkg; activeSessionTitle = title; activeSessionStartMs = System.currentTimeMillis()
                    TurboOverlayService.sessionTempCurve.clear()
                    startActivity(launch)
                } else Toast.makeText(this@MainActivity, "Không mở được game ($pkg)", Toast.LENGTH_SHORT).show()
            }
            TurboHelper.haptic(this@MainActivity, 24L); TurboWidgetProvider.updateAll(this@MainActivity)
            return JSONObject().put("killed", r.killed).put("freedMB", r.freedMB).toString()
        }

        @JavascriptInterface fun getSessionsJson(): String = UsageTracker.getSessionsJson(this@MainActivity)
        @JavascriptInterface fun shareReportText(title: String, content: String) = runOnUiThread {
            startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"; putExtra(Intent.EXTRA_SUBJECT, title); putExtra(Intent.EXTRA_TEXT, content)
            }, "Xuất báo cáo GameSpace Turbo"))
        }

        @JavascriptInterface fun getSettingsJson(): String = TurboHelper.getSettingsJson(this@MainActivity)
        @JavascriptInterface fun saveSettingsJson(json: String) { TurboHelper.saveSettingsJson(this@MainActivity, json); runOnUiThread { applySystemBars() } }
        @JavascriptInterface fun exportBackupJson(): String = TurboHelper.exportBackupJson(this@MainActivity)
        @JavascriptInterface fun importBackupJson(json: String): Boolean {
            val ok = TurboHelper.importBackupJson(this@MainActivity, json); if (ok) runOnUiThread { applySystemBars() }; return ok
        }

        @JavascriptInterface fun openOverlayPermission() = runOnUiThread { startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))) }
        @JavascriptInterface fun openDndPermission() = runOnUiThread { startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)) }
        @JavascriptInterface fun openUsagePermission() = runOnUiThread { startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }
        @JavascriptInterface fun openWriteSettingsPermission() = runOnUiThread { startActivity(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:$packageName"))) }
        @JavascriptInterface fun requestMicPermission() = runOnUiThread { ActivityCompat.requestPermissions(this@MainActivity, arrayOf(Manifest.permission.RECORD_AUDIO), 201) }
        @JavascriptInterface fun openSoundSettings() = runOnUiThread { startActivity(Intent(Settings.ACTION_SOUND_SETTINGS)) }
        @JavascriptInterface fun openStorageSettings() = runOnUiThread { startActivity(Intent(Settings.ACTION_INTERNAL_STORAGE_SETTINGS)) }
        @JavascriptInterface fun exitApp() = runOnUiThread { finishAffinity() }
        @JavascriptInterface fun openAppsSettings() = runOnUiThread { startActivity(Intent(Settings.ACTION_APPLICATION_SETTINGS)) }
    }
}
