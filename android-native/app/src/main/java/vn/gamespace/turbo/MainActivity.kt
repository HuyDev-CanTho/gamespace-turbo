package vn.gamespace.turbo

import android.annotation.SuppressLint
import android.app.ActivityManager
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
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
import org.json.JSONArray
import org.json.JSONObject

/**
 * GameSpace Turbo Android App (Offline Full UI + Real Native Engine).
 * Renders the exact Cyber Gaming UI from assets/web/index.html inside a
 * full-screen dark WebView while bridging real Android APIs:
 * PackageManager game scanning, real RAM cleanup, BatteryManager telemetry,
 * DND toggle, floating Game Turbo overlay service, and real game launching.
 */
class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window.statusBarColor = Color.parseColor("#090D16")
        window.navigationBarColor = Color.parseColor("#090D16")

        webView = WebView(this).apply {
            setBackgroundColor(Color.parseColor("#090D16"))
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
                if (webView.canGoBack()) {
                    webView.goBack()
                } else {
                    finish()
                }
            }
        })
    }

    inner class AndroidBridge {

        @JavascriptInterface
        fun getInstalledGamesJson(): String {
            return try {
                val games = GameScanner.scanInstalledGames(this@MainActivity)
                val arr = JSONArray()
                for (g in games) {
                    val obj = JSONObject().apply {
                        put("packageName", g.packageName)
                        put("title", g.title)
                        put("genre", g.genre)
                        put("sizeMB", g.sizeMB)
                        put("playMinutes", 0)
                    }
                    arr.put(obj)
                }
                arr.toString()
            } catch (_: Exception) {
                "[]"
            }
        }

        @JavascriptInterface
        fun getDeviceTelemetryJson(): String {
            val am = getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val memInfo = ActivityManager.MemoryInfo()
            am.getMemoryInfo(memInfo)
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

            return JSONObject().apply {
                put("deviceName", "${Build.MANUFACTURER} ${Build.MODEL}")
                put("batteryTempC", UsageTracker.getBatteryTempCelsius(this@MainActivity))
                put("batteryPct", UsageTracker.getBatteryLevelPct(this@MainActivity))
                put("ramTotalMB", memInfo.totalMem / (1024 * 1024))
                put("ramAvailMB", memInfo.availMem / (1024 * 1024))
                put("overlayGranted", Settings.canDrawOverlays(this@MainActivity))
                put("dndGranted", nm.isNotificationPolicyAccessGranted)
            }.toString()
        }

        @JavascriptInterface
        fun cleanBackgroundRam(): Int {
            val am = getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val pm = packageManager
            var killed = 0
            for (app in pm.getInstalledApplications(0)) {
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
        fun boostAndLaunchGame(pkgName: String, enableDnd: Boolean): Int {
            val killed = cleanBackgroundRam()
            runOnUiThread {
                try {
                    if (enableDnd) {
                        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                        if (nm.isNotificationPolicyAccessGranted) {
                            nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY)
                        }
                    }

                    // Launch floating Game Turbo overlay if permission granted
                    if (Settings.canDrawOverlays(this@MainActivity)) {
                        val overlayIntent = Intent(this@MainActivity, TurboOverlayService::class.java).apply {
                            putExtra("packageName", pkgName)
                        }
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                            startForegroundService(overlayIntent)
                        } else {
                            startService(overlayIntent)
                        }
                    }

                    // Actually launch the real installed game if it exists on the device
                    val launchIntent = packageManager.getLaunchIntentForPackage(pkgName)
                    if (launchIntent != null) {
                        startActivity(launchIntent)
                    } else {
                        Toast.makeText(
                            this@MainActivity,
                            "Đã tối ưu RAM ($killed tiến trình). Game chưa cài trên máy!",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                } catch (_: Exception) {}
            }
            return killed
        }

        @JavascriptInterface
        fun openOverlayPermission() {
            runOnUiThread {
                if (!Settings.canDrawOverlays(this@MainActivity)) {
                    startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
                } else {
                    Toast.makeText(this@MainActivity, "Đã cấp quyền Thanh nổi!", Toast.LENGTH_SHORT).show()
                }
            }
        }

        @JavascriptInterface
        fun openDndPermission() {
            runOnUiThread {
                val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                if (!nm.isNotificationPolicyAccessGranted) {
                    startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
                } else {
                    Toast.makeText(this@MainActivity, "Đã cấp quyền Không làm phiền (DND)!", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }
}
