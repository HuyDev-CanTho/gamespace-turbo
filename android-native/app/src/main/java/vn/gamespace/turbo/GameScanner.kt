package vn.gamespace.turbo

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import java.io.File

data class InstalledGame(
    val packageName: String,
    val title: String,
    val genre: String,
    val sizeMB: Long
)

/**
 * Scans real installed games on the Android device using PackageManager.
 * Detects games via ApplicationInfo.CATEGORY_GAME (Android 8+) plus common
 * game publisher package prefixes as fallback.
 */
object GameScanner {

    private val KNOWN_GAME_PREFIXES = listOf(
        "com.garena.", "com.tencent.", "com.miHoYo.", "com.HoYoverse.",
        "com.riotgames.", "com.mobile.legends", "com.dts.freefire",
        "com.supercell.", "com.king.", "com.activision.", "com.ea.game",
        "com.mojang.", "com.roblox.", "com.pubg.", "com.vng."
    )

    fun scanInstalledGames(context: Context): List<InstalledGame> {
        val pm = context.packageManager
        val apps = pm.getInstalledApplications(PackageManager.GET_META_DATA)
        val result = mutableListOf<InstalledGame>()

        for (app in apps) {
            if (isGame(app)) {
                val title = pm.getApplicationLabel(app).toString()
                val sizeMB = try {
                    File(app.sourceDir).length() / (1024 * 1024)
                } catch (_: Exception) { 256L }
                result.add(
                    InstalledGame(
                        packageName = app.packageName,
                        title = title,
                        genre = inferGenre(app.packageName, title),
                        sizeMB = maxOf(sizeMB, 1L)
                    )
                )
            }
        }
        return result.sortedBy { it.title.lowercase() }
    }

    fun isGame(app: ApplicationInfo): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            app.category == ApplicationInfo.CATEGORY_GAME
        ) {
            return true
        }
        @Suppress("DEPRECATION")
        if ((app.flags and ApplicationInfo.FLAG_IS_GAME) != 0) {
            return true
        }
        return KNOWN_GAME_PREFIXES.any { app.packageName.startsWith(it, ignoreCase = true) }
    }

    private fun inferGenre(pkg: String, title: String): String {
        val s = "$pkg $title".lowercase()
        return when {
            s.contains("kgvn") || s.contains("legends") || s.contains("wildrift") || s.contains("moba") -> "MOBA"
            s.contains("pubg") || s.contains("freefire") || s.contains("cod") || s.contains("valorant") || s.contains("fps") -> "FPS"
            s.contains("genshin") || s.contains("honkai") || s.contains("rpg") -> "RPG"
            else -> "Casual"
        }
    }
}
