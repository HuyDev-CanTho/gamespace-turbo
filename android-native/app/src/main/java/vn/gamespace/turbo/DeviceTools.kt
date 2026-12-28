package vn.gamespace.turbo

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Environment
import android.os.StatFs
import org.json.JSONArray
import org.json.JSONObject
import java.net.InetSocketAddress
import java.net.Socket
import kotlin.math.abs
import kotlin.math.sqrt

object DeviceTools {

    // ===== STORAGE (real StatFs) =====
    fun getStorageInfo(): JSONObject {
        return try {
            val stat = StatFs(Environment.getDataDirectory().path)
            val totalMB = (stat.blockCountLong * stat.blockSizeLong) / (1024 * 1024)
            val freeMB = (stat.availableBlocksLong * stat.blockSizeLong) / (1024 * 1024)
            val usedMB = maxOf(0L, totalMB - freeMB)
            val pct = if (totalMB > 0) ((usedMB * 100) / totalMB).toInt() else 0
            JSONObject().apply {
                put("ok", true)
                put("totalMB", totalMB)
                put("usedMB", usedMB)
                put("freeMB", freeMB)
                put("usedPct", pct)
                put("lowStorage", freeMB < 3072L || pct >= 90)
            }
        } catch (_: Exception) {
            JSONObject().put("ok", false)
        }
    }

    // ===== NETWORK (real ConnectivityManager + TCP ping) =====
    fun getNetworkType(ctx: Context): String {
        return try {
            val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val net = cm.activeNetwork ?: return "offline"
            val caps = cm.getNetworkCapabilities(net) ?: return "offline"
            when {
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "wifi"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "cellular"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "ethernet"
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) -> "online"
                else -> "offline"
            }
        } catch (_: Exception) { "unknown" }
    }

    fun measurePingMs(host: String = "1.1.1.1", port: Int = 443, timeoutMs: Int = 1500): Int {
        return try {
            val start = System.nanoTime()
            Socket().use { s -> s.connect(InetSocketAddress(host, port), timeoutMs) }
            ((System.nanoTime() - start) / 1_000_000L).toInt().coerceAtLeast(1)
        } catch (_: Exception) { -1 }
    }

    // ===== REAL ON-DEVICE BENCHMARK (CPU + Memory + Stability, NO fake GPU score) =====
    fun runBenchmark(ctx: Context): JSONObject {
        // 1. CPU Multi-round real workload (primes + floating trig)
        val roundMs = mutableListOf<Long>()
        var checkSum = 0L
        repeat(3) {
            val t0 = System.nanoTime()
            var count = 0L
            for (n in 2..90_000) {
                var prime = true
                val lim = sqrt(n.toDouble()).toInt()
                var d = 2
                while (d <= lim) {
                    if (n % d == 0) { prime = false; break }
                    d++
                }
                if (prime) count++
            }
            checkSum += count
            roundMs.add(((System.nanoTime() - t0) / 1_000_000L).coerceAtLeast(1L))
        }
        val avgCpuMs = roundMs.average()
        val cpuScore = ((1_000_000.0 / avgCpuMs) * (UsageTracker.getCpuCores().coerceAtLeast(1) / 4.0)).toInt().coerceAtLeast(1)
        val minR = roundMs.minOrNull() ?: 1L
        val maxR = roundMs.maxOrNull() ?: 1L
        val stabilityPct = (100 - (((maxR - minR) * 100) / maxR)).toInt().coerceIn(1, 100)

        // 2. Real Memory Throughput test (MB/s on 16 MB buffer x 8 passes)
        val sizeBytes = 16 * 1024 * 1024
        val memMBs = try {
            val src = ByteArray(sizeBytes) { (it and 0x7F).toByte() }
            val dst = ByteArray(sizeBytes)
            val m0 = System.nanoTime()
            repeat(6) { System.arraycopy(src, 0, dst, 0, sizeBytes) }
            val elapsedSec = ((System.nanoTime() - m0) / 1_000_000_000.0).coerceAtLeast(0.001)
            ((sizeBytes * 6.0 / (1024 * 1024)) / elapsedSec).toInt()
        } catch (_: OutOfMemoryError) { -1 }

        val memScore = if (memMBs > 0) (memMBs / 2).coerceAtLeast(1) else 0
        val totalScore = (cpuScore * 0.65 + memScore * 0.35).toInt()

        val result = JSONObject().apply {
            put("timestamp", System.currentTimeMillis())
            put("cpuScore", cpuScore)
            put("cpuAvgMs", avgCpuMs.toInt())
            put("memMBs", memMBs)
            put("memScore", memScore)
            put("gpuSupported", false)
            put("gpuNote", "Không đo GPU giả — Android không root/WebView chưa hỗ trợ GPU shader benchmark chuẩn hóa.")
            put("stabilityPct", stabilityPct)
            put("totalScore", totalScore)
            put("checkSum", checkSum)
            put("tempAtEnd", UsageTracker.getBatteryTempC(ctx) ?: JSONObject.NULL)
            put("cores", UsageTracker.getCpuCores())
        }

        // Save latest 20 benchmark records
        val p = TurboHelper.prefs(ctx)
        val hist = try { JSONArray(p.getString("benchmarks", "[]") ?: "[]") } catch (_: Exception) { JSONArray() }
        hist.put(result)
        val trimmed = JSONArray()
        val from = maxOf(0, hist.length() - 20)
        for (i in from until hist.length()) trimmed.put(hist.get(i))
        p.edit().putString("benchmarks", trimmed.toString()).apply()

        return result
    }

    fun getBenchmarksJson(ctx: Context): String =
        TurboHelper.prefs(ctx).getString("benchmarks", "[]") ?: "[]"

    // ===== OFFLINE RULE-BASED AI ADVISOR (no API key, grounded on real metrics) =====
    fun buildOfflineAdvice(ctx: Context, lastPingMs: Int): JSONObject {
        val (usedMB, totalMB) = UsageTracker.getRamInfo(ctx)
        val ramPct = if (totalMB > 0) ((usedMB * 100) / totalMB).toInt() else 0
        val tempC = UsageTracker.getBatteryTempC(ctx)
        val batt = UsageTracker.getBatteryPct(ctx)
        val hz = UsageTracker.getRefreshRateHz(ctx)
        val cores = UsageTracker.getCpuCores()
        val st = getStorageInfo()
        val freeMB = st.optLong("freeMB", -1L)
        val net = getNetworkType(ctx)

        val tips = JSONArray()
        val tier = when {
            totalMB >= 8000 && cores >= 8 -> "Cao cấp (phù hợp đồ họa Cao)"
            totalMB >= 5500 && cores >= 6 -> "Tầm trung (phù hợp đồ họa Trung bình - Cao)"
            else -> "Phổ thông (khuyên dùng đồ họa Thấp - Trung bình để ổn định)"
        }

        if (ramPct >= 82) tips.put("RAM đang cao ($ramPct%). Hãy nhấn Dọn RAM và đóng app nặng (mạng xã hội, trình duyệt) trước khi vào game.")
        else if (ramPct >= 65) tips.put("RAM ở mức khá ($ramPct%). Nên dọn nền nhẹ trước khi chơi game nặng.")
        else tips.put("RAM thoáng ($ramPct%). Sẵn sàng chạy game ổn định.")

        if (tempC != null) {
            if (tempC >= 42.0) tips.put("Cảnh báo quá nhiệt ($tempC°C). Nên tạm nghỉ 5-10 phút, tháo ốp lưng và không vừa sạc vừa chơi.")
            else if (tempC >= 39.0) tips.put("Nhiệt độ hơi ấm ($tempC°C). Giảm độ sáng hoặc hạ đồ họa game 1 bậc để giữ FPS ổn định.")
            else tips.put("Nhiệt độ pin ổn định ($tempC°C).")
        } else {
            tips.put("Thiết bị không cung cấp dữ liệu nhiệt độ pin qua BatteryManager.")
        }

        if (batt in 1..20) tips.put("Pin yếu ($batt%). Nên chuyển hồ sơ Tiết kiệm pin để tránh sập nguồn giữa trận.")
        if (freeMB in 0..3072) tips.put("Bộ nhớ trong sắp đầy (còn ${freeMB / 1024} GB). Nên xóa tệp tải về không cần thiết để giảm khựng game.")

        if (net == "offline") tips.put("Không có kết nối Internet. Game ngoại tuyến hoạt động bình thường.")
        else if (lastPingMs > 120) tips.put("Độ trễ mạng cao (${lastPingMs}ms). Nên lại gần router Wi-Fi hoặc tắt ứng dụng đang tải nền.")
        else if (lastPingMs in 1..60) tips.put("Đường truyền tốt (${lastPingMs}ms).")

        if (hz >= 90) tips.put("Màn hình hỗ trợ ${hz}Hz — nếu game cho phép, có thể bật chế độ khung hình cao khi nhiệt độ mát.")

        return JSONObject().apply {
            put("tier", tier)
            put("ramPct", ramPct)
            put("deviceSummary", "${Build.MANUFACTURER.uppercase()} ${Build.MODEL} • ${cores} nhân • ${totalMB}MB RAM • ${hz}Hz")
            put("tips", tips)
            put("offlineReady", true)
        }
    }
}
