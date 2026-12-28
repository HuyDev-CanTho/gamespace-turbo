package vn.gamespace.turbo

import android.app.ActivityManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Calendar

object UsageTracker {

    private fun queryPlaytimeMinutes(ctx: Context, pkg: String, startMs: Long): Long {
        if (!TurboHelper.hasUsageStats(ctx)) return -1L
        return try {
            val usm = ctx.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
            val stats = usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, startMs, System.currentTimeMillis())
            val ms = stats?.filter { it.packageName == pkg }?.sumOf { it.totalTimeInForeground } ?: 0L
            ms / 60_000L
        } catch (_: Exception) { -1L }
    }

    fun getTodayMinutes(ctx: Context, pkg: String): Long {
        val c = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        return queryPlaytimeMinutes(ctx, pkg, c.timeInMillis)
    }

    fun getWeekMinutes(ctx: Context, pkg: String): Long {
        val c = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -6) }
        return queryPlaytimeMinutes(ctx, pkg, c.timeInMillis)
    }

    fun getMonthMinutes(ctx: Context, pkg: String): Long {
        val c = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -29) }
        return queryPlaytimeMinutes(ctx, pkg, c.timeInMillis)
    }

    fun logSession(ctx: Context, pkg: String, title: String, startMs: Long, endMs: Long, tempCurve: List<Double> = emptyList()) {
        val durSec = (endMs - startMs) / 1000L
        if (durSec < 5L) return
        val p = TurboHelper.prefs(ctx)
        val arr = try { JSONArray(p.getString("sessions", "[]") ?: "[]") } catch (_: Exception) { JSONArray() }
        val temps = JSONArray()
        for (t in tempCurve.takeLast(24)) temps.put(t)
        arr.put(JSONObject().apply {
            put("pkg", pkg); put("title", title); put("startMs", startMs); put("endMs", endMs)
            put("durationSec", durSec); put("temps", temps)
        })
        val trimmed = JSONArray()
        val from = maxOf(0, arr.length() - 120)
        for (i in from until arr.length()) trimmed.put(arr.get(i))
        p.edit().putString("sessions", trimmed.toString()).apply()
    }

    fun getSessionsJson(ctx: Context): String =
        TurboHelper.prefs(ctx).getString("sessions", "[]") ?: "[]"

    private fun batteryIntent(ctx: Context) = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))

    fun getBatteryTempC(ctx: Context): Double? {
        val raw = batteryIntent(ctx)?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE) ?: Int.MIN_VALUE
        return if (raw == Int.MIN_VALUE || raw <= 0) null else raw / 10.0
    }

    fun getBatteryPct(ctx: Context): Int {
        val i = batteryIntent(ctx)
        val lv = i?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val sc = i?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        return if (lv >= 0 && sc > 0) (lv * 100) / sc else -1
    }

    fun isCharging(ctx: Context): Boolean {
        val s = batteryIntent(ctx)?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        return s == BatteryManager.BATTERY_STATUS_CHARGING || s == BatteryManager.BATTERY_STATUS_FULL
    }

    fun getRamInfo(ctx: Context): Pair<Long, Long> {
        val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val mi = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        val totalMB = mi.totalMem / (1024 * 1024)
        val availMB = mi.availMem / (1024 * 1024)
        return Pair(maxOf(0L, totalMB - availMB), totalMB)
    }

    fun getRefreshRateHz(ctx: Context): Int = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) ctx.display?.refreshRate?.toInt() ?: 60 else 60
    } catch (_: Exception) { 60 }

    fun getCpuFreqMHz(): Int? {
        return try {
            val f = File("/sys/devices/system/cpu/cpu0/cpufreq/scaling_cur_freq")
            if (f.exists() && f.canRead()) {
                val khz = f.readText().trim().toLongOrNull() ?: return null
                (khz / 1000L).toInt()
            } else null
        } catch (_: Exception) { null }
    }

    fun getCpuCores(): Int = Runtime.getRuntime().availableProcessors()
}
