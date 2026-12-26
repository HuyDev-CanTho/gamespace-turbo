package vn.gamespace.turbo

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.util.Base64
import java.io.ByteArrayOutputStream
import java.io.File

data class InstalledGame(
    val packageName: String,
    val title: String,
    val genre: String,
    val sizeMB: Long,
    val iconBase64: String = ""
)

object GameScanner {

    private val KNOWN_GAME_PREFIXES = listOf(
        "com.garena.", "com.tencent.", "com.miHoYo.", "com.HoYoverse.",
        "com.riotgames.", "com.mobile.legends", "com.dts.freefire",
        "com.supercell.", "com.king.", "com.activision.", "com.ea.game",
        "com.mojang.", "com.roblox.", "com.pubg.", "com.vng.", "com.ea.",
        "com.gameloft.", "com.netease.", "com.kurogame.", "com.lilithgame.",
        "com.nianticlabs.", "com.epicgames.", "com.innersloth.", "com.kiloo."
    )

    fun scanInstalledGames(context: Context, extraPackages: Set<String> = emptySet()): List<InstalledGame> {
        val pm = context.packageManager
        val apps = pm.getInstalledApplications(PackageManager.GET_META_DATA)
        val result = mutableListOf<InstalledGame>()

        for (app in apps) {
            if (app.packageName == context.packageName) continue
            val isExplicit = extraPackages.contains(app.packageName)
            if (isExplicit || isGame(app)) {
                val launch = pm.getLaunchIntentForPackage(app.packageName) ?: continue
                val title = try {
                    pm.getApplicationLabel(app).toString()
                } catch (_: Exception) {
                    app.packageName
                }
                val sizeMB = try {
                    File(app.sourceDir).length() / (1024 * 1024)
                } catch (_: Exception) { 128L }
                val iconB64 = drawableToBase64(pm, app)
                result.add(
                    InstalledGame(
                        packageName = app.packageName,
                        title = title,
                        genre = inferGenre(app.packageName, title),
                        sizeMB = maxOf(sizeMB, 1L),
                        iconBase64 = iconB64
                    )
                )
            }
        }
        return result.sortedBy { it.title.lowercase() }
    }

    fun listLaunchableUserApps(context: Context): List<InstalledGame> {
        val pm = context.packageManager
        val apps = pm.getInstalledApplications(PackageManager.GET_META_DATA)
        val result = mutableListOf<InstalledGame>()
        for (app in apps) {
            if (app.packageName == context.packageName) continue
            val isSystem = (app.flags and ApplicationInfo.FLAG_SYSTEM) != 0 &&
                    (app.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0
            if (isSystem) continue
            if (pm.getLaunchIntentForPackage(app.packageName) == null) continue
            val title = try {
                pm.getApplicationLabel(app).toString()
            } catch (_: Exception) {
                app.packageName
            }
            val sizeMB = try {
                File(app.sourceDir).length() / (1024 * 1024)
            } catch (_: Exception) { 32L }
            result.add(
                InstalledGame(
                    packageName = app.packageName,
                    title = title,
                    genre = inferGenre(app.packageName, title),
                    sizeMB = maxOf(sizeMB, 1L),
                    iconBase64 = drawableToBase64(pm, app, 72)
                )
            )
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

    private fun drawableToBase64(pm: PackageManager, app: ApplicationInfo, targetSize: Int = 96): String {
        return try {
            val d: Drawable = pm.getApplicationIcon(app)
            val bmp = if (d is BitmapDrawable && d.bitmap != null) {
                Bitmap.createScaledBitmap(d.bitmap, targetSize, targetSize, true)
            } else {
                val created = Bitmap.createBitmap(targetSize, targetSize, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(created)
                d.setBounds(0, 0, targetSize, targetSize)
                d.draw(canvas)
                created
            }
            val out = ByteArrayOutputStream()
            bmp.compress(Bitmap.CompressFormat.PNG, 85, out)
            "data:image/png;base64," + Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
        } catch (_: Exception) {
            ""
        }
    }

    private fun inferGenre(pkg: String, title: String): String {
        val s = "$pkg $title".lowercase()
        return when {
            s.contains("kgvn") || s.contains("legends") || s.contains("wildrift") || s.contains("moba") || s.contains("arena") -> "MOBA"
            s.contains("pubg") || s.contains("freefire") || s.contains("free fire") || s.contains("cod") || s.contains("valorant") || s.contains("fps") || s.contains("delta") -> "FPS"
            s.contains("genshin") || s.contains("honkai") || s.contains("star rail") || s.contains("wuthering") || s.contains("rpg") || s.contains("roblox") -> "RPG"
            else -> "Khác"
        }
    }
}
