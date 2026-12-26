package vn.gamespace.turbo

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Syncs real Android phone games and real-time playtime sessions with the
 * GameSpace Turbo server so the Web Demo mirrors your actual device.
 */
object CloudSyncClient {
    // Change to your PC's LAN IP (e.g. http://192.168.1.10:8765) when testing over Wi-Fi
    var serverBaseUrl: String = "http://10.0.2.2:8765"

    fun pushGames(games: List<InstalledGame>): Boolean {
        return try {
            val arr = JSONArray()
            for (g in games) {
                arr.put(
                    JSONObject().apply {
                        put("packageName", g.packageName)
                        put("title", g.title)
                        put("genre", g.genre)
                        put("sizeMB", g.sizeMB)
                    }
                )
            }
            val body = JSONObject().apply {
                put("deviceName", "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}")
                put("games", arr)
            }
            postJson("$serverBaseUrl/api/device/sync-games", body.toString())
        } catch (_: Exception) {
            false
        }
    }

    fun pushLiveSession(packageName: String, durationSeconds: Long, tempC: Double, batteryPct: Int): Boolean {
        return try {
            val body = JSONObject().apply {
                put("packageName", packageName)
                put("durationSeconds", durationSeconds)
                put("maxBatteryTemp", tempC)
                put("batteryLevelPct", batteryPct)
            }
            postJson("$serverBaseUrl/api/device/sync-session", body.toString())
        } catch (_: Exception) {
            false
        }
    }

    private fun postJson(urlStr: String, json: String): Boolean {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            connectTimeout = 4000
            readTimeout = 4000
            doOutput = true
        }
        conn.outputStream.use { it.write(json.toByteArray(Charsets.UTF_8)) }
        val ok = conn.responseCode in 200..299
        conn.disconnect()
        return ok
    }
}
