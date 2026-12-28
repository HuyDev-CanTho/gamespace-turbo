package vn.gamespace.turbo

import android.app.ActivityManager
import android.app.AppOpsManager
import android.content.Context
import android.media.AudioManager
import android.media.audiofx.AudioEffect
import android.os.Build
import android.os.Process
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import org.json.JSONArray
import org.json.JSONObject

object TurboHelper {
    const val PREFS = "gamespace_v1_prefs"
    const val ACTION_GAMES_CHANGED = "vn.gamespace.turbo.ACTION_GAMES_CHANGED"

    fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    data class RamResult(val killed: Int, val freedMB: Long, val usedMB: Long, val totalMB: Long)

    fun cleanRamReal(ctx: Context, excludePkg: String = ""): RamResult {
        val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val before = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        var killed = 0
        val apps = try { ctx.packageManager.getInstalledApplications(0) } catch (_: Exception) { emptyList() }
        for (a in apps) {
            if (a.packageName != ctx.packageName && a.packageName != excludePkg) {
                try { am.killBackgroundProcesses(a.packageName); killed++ } catch (_: Exception) {}
            }
        }
        val after = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        val freed = maxOf(0L, (after.availMem - before.availMem) / (1024 * 1024))
        val total = after.totalMem / (1024 * 1024)
        val used = maxOf(0L, total - after.availMem / (1024 * 1024))
        return RamResult(killed, freed, used, total)
    }

    fun canWriteSettings(ctx: Context): Boolean = Settings.System.canWrite(ctx)

    fun hasUsageStats(ctx: Context): Boolean {
        return try {
            val ops = ctx.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
            val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
            } else {
                @Suppress("DEPRECATION")
                ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
            }
            mode == AppOpsManager.MODE_ALLOWED
        } catch (_: Exception) { false }
    }

    fun getVolumePct(ctx: Context): Int = try {
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        (am.getStreamVolume(AudioManager.STREAM_MUSIC) * 100) / max
    } catch (_: Exception) { -1 }

    fun setVolumePct(ctx: Context, pct: Int): Boolean = try {
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        am.setStreamVolume(AudioManager.STREAM_MUSIC, (max * pct.coerceIn(0, 100)) / 100, 0); true
    } catch (_: Exception) { false }

    fun supportsAudioFx(): Boolean = try { AudioEffect.queryEffects()?.isNotEmpty() == true } catch (_: Exception) { false }

    fun getBrightnessPct(ctx: Context): Int = try {
        val raw = Settings.System.getInt(ctx.contentResolver, Settings.System.SCREEN_BRIGHTNESS, -1)
        if (raw < 0) -1 else ((raw * 100) / 255).coerceIn(1, 100)
    } catch (_: Exception) { -1 }

    fun setBrightnessPct(ctx: Context, pct: Int): Boolean {
        if (!canWriteSettings(ctx)) return false
        return try {
            val v = ((pct.coerceIn(5, 100) * 255) / 100).coerceIn(10, 255)
            Settings.System.putInt(ctx.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
            Settings.System.putInt(ctx.contentResolver, Settings.System.SCREEN_BRIGHTNESS, v); true
        } catch (_: Exception) { false }
    }

    fun isAutoRotateOn(ctx: Context): Boolean = try {
        Settings.System.getInt(ctx.contentResolver, Settings.System.ACCELEROMETER_ROTATION, 1) == 1
    } catch (_: Exception) { true }

    fun setAutoRotate(ctx: Context, enabled: Boolean): Boolean {
        if (!canWriteSettings(ctx)) return false
        return try { Settings.System.putInt(ctx.contentResolver, Settings.System.ACCELEROMETER_ROTATION, if (enabled) 1 else 0); true }
        catch (_: Exception) { false }
    }

    fun haptic(ctx: Context, ms: Long = 20L) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (ctx.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager)
                    .defaultVibrator.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                @Suppress("DEPRECATION")
                val v = ctx.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) v.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE))
                else @Suppress("DEPRECATION") v.vibrate(ms)
            }
        } catch (_: Exception) {}
    }

    fun getFavorites(ctx: Context): Set<String> =
        prefs(ctx).getStringSet("favorite_pkgs", emptySet())?.toSet() ?: emptySet()

    fun toggleFavorite(ctx: Context, pkg: String): Boolean {
        val cur = getFavorites(ctx).toMutableSet()
        val added = if (cur.contains(pkg)) { cur.remove(pkg); false } else { cur.add(pkg); true }
        prefs(ctx).edit().putStringSet("favorite_pkgs", cur).apply()
        return added
    }

    fun defaultSettings() = JSONObject().apply {
        put("activeProfile", "gaming")
        put("theme", "dark")
        put("accent", "#FF5722")
        put("autoOverlay", true)
        put("autoDnd", true)
        put("keepScreenOn", true)
        put("hudSide", "left")
        put("hudSize", "md")
        put("hudShowHz", true)
        put("hudShowRam", true)
        put("hudShowTemp", true)
        put("hudShowBatt", true)
        put("hudShowTime", true)
        put("crosshairStyle", "cross")
        put("crosshairColor", "#FF5722")
        put("crosshairSize", 24)
        put("crosshairOpacity", 88)
        put("dailyLimitMin", 180)
        put("breakEveryMin", 45)
        put("pingHost", "1.1.1.1")
        put("pingPort", 443)
    }

    fun getSettingsJson(ctx: Context): String {
        val raw = prefs(ctx).getString("app_settings", null) ?: return defaultSettings().toString()
        return try {
            val base = defaultSettings(); val saved = JSONObject(raw)
            val ks = saved.keys(); while (ks.hasNext()) { val k = ks.next(); base.put(k, saved.get(k)) }
            base.toString()
        } catch (_: Exception) { defaultSettings().toString() }
    }

    fun saveSettingsJson(ctx: Context, jsonStr: String) {
        try {
            val base = JSONObject(getSettingsJson(ctx)); val inc = JSONObject(jsonStr)
            val ks = inc.keys(); while (ks.hasNext()) { val k = ks.next(); base.put(k, inc.get(k)) }
            prefs(ctx).edit().putString("app_settings", base.toString()).apply()
        } catch (_: Exception) {}
    }

    fun getGameProfileJson(ctx: Context, pkg: String): String {
        val raw = prefs(ctx).getString("gp_$pkg", null)
        if (!raw.isNullOrBlank()) return raw
        val s = JSONObject(getSettingsJson(ctx))
        return JSONObject().apply {
            put("autoOverlay", s.optBoolean("autoOverlay", true))
            put("autoDnd", s.optBoolean("autoDnd", true))
            put("volumePct", -1); put("brightnessPct", -1)
            put("lockRotate", false); put("dailyLimitMin", 0)
            put("profileMode", s.optString("activeProfile", "gaming"))
        }.toString()
    }

    fun saveGameProfileJson(ctx: Context, pkg: String, jsonStr: String) {
        if (pkg.isBlank()) return
        try { prefs(ctx).edit().putString("gp_$pkg", JSONObject(jsonStr).toString()).apply() } catch (_: Exception) {}
    }

    fun getAudioProfilesJson(ctx: Context): String = prefs(ctx).getString("audio_profiles", "[]") ?: "[]"
    fun saveAudioProfilesJson(ctx: Context, jsonStr: String) {
        try { prefs(ctx).edit().putString("audio_profiles", JSONArray(jsonStr).toString()).apply() } catch (_: Exception) {}
    }

    fun getTimersJson(ctx: Context): String = prefs(ctx).getString("event_timers", "[]") ?: "[]"
    fun saveTimersJson(ctx: Context, jsonStr: String) {
        try { prefs(ctx).edit().putString("event_timers", JSONArray(jsonStr).toString()).apply() } catch (_: Exception) {}
    }

    fun exportBackupJson(ctx: Context): String {
        val p = prefs(ctx)
        return JSONObject().apply {
            put("version", "1.0.0"); put("exportedAt", System.currentTimeMillis())
            put("app_settings", JSONObject(getSettingsJson(ctx)))
            put("favorite_pkgs", JSONArray(getFavorites(ctx).toList()))
            put("extra_game_pkgs", JSONArray((p.getStringSet("extra_game_pkgs", emptySet()) ?: emptySet()).toList()))
            put("audio_profiles", JSONArray(getAudioProfilesJson(ctx)))
            put("event_timers", JSONArray(getTimersJson(ctx)))
            put("benchmarks", JSONArray(p.getString("benchmarks", "[]") ?: "[]"))
            put("sessions", JSONArray(p.getString("sessions", "[]") ?: "[]"))
            val gp = JSONObject()
            for ((k, v) in p.all) if (k.startsWith("gp_") && v is String) gp.put(k, JSONObject(v))
            put("game_profiles", gp)
        }.toString()
    }

    fun importBackupJson(ctx: Context, jsonStr: String): Boolean = try {
        val o = JSONObject(jsonStr); val ed = prefs(ctx).edit()
        o.optJSONObject("app_settings")?.let { ed.putString("app_settings", it.toString()) }
        o.optJSONArray("favorite_pkgs")?.let { a -> ed.putStringSet("favorite_pkgs", (0 until a.length()).map { a.getString(it) }.toSet()) }
        o.optJSONArray("extra_game_pkgs")?.let { a -> ed.putStringSet("extra_game_pkgs", (0 until a.length()).map { a.getString(it) }.toSet()) }
        o.optJSONArray("audio_profiles")?.let { ed.putString("audio_profiles", it.toString()) }
        o.optJSONArray("event_timers")?.let { ed.putString("event_timers", it.toString()) }
        o.optJSONArray("benchmarks")?.let { ed.putString("benchmarks", it.toString()) }
        o.optJSONArray("sessions")?.let { ed.putString("sessions", it.toString()) }
        o.optJSONObject("game_profiles")?.let { gp ->
            val ks = gp.keys(); while (ks.hasNext()) { val k = ks.next(); ed.putString(k, gp.getJSONObject(k).toString()) }
        }
        ed.apply(); true
    } catch (_: Exception) { false }
}
