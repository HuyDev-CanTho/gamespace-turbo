package vn.gamespace.turbo

import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import java.util.Calendar

/**
 * Reads real-time device telemetry: playtime via UsageStatsManager,
 * battery temperature (°C) and level (%) via BatteryManager.
 */
object UsageTracker {

    fun getTodayPlaytimeMinutes(context: Context, packageName: String): Long {
        val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val stats = usm.queryUsageStats(
            UsageStatsManager.INTERVAL_DAILY,
            cal.timeInMillis,
            System.currentTimeMillis()
        )
        val totalMs = stats
            ?.filter { it.packageName == packageName }
            ?.sumOf { it.totalTimeInForeground } ?: 0L
        return totalMs / 60_000L
    }

    fun getBatteryTempCelsius(context: Context): Double {
        val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val tenths = intent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 360) ?: 360
        return tenths / 10.0
    }

    fun getBatteryLevelPct(context: Context): Int {
        val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        return intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, 80) ?: 80
    }
}
