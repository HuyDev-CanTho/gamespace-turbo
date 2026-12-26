package vn.gamespace.turbo

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Automatically detects newly downloaded or uninstalled games on the phone
 * and immediately syncs the updated game library to the backend server.
 */
class PackageInstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val pkgName = intent.data?.schemeSpecificPart ?: return

        if (action == Intent.ACTION_PACKAGE_ADDED || action == Intent.ACTION_PACKAGE_REMOVED) {
            val shouldSync = if (action == Intent.ACTION_PACKAGE_ADDED) {
                try {
                    val info = context.packageManager.getApplicationInfo(pkgName, PackageManager.GET_META_DATA)
                    GameScanner.isGame(info)
                } catch (_: Exception) {
                    false
                }
            } else {
                true
            }

            if (shouldSync) {
                val games = GameScanner.scanInstalledGames(context)
                CoroutineScope(Dispatchers.IO).launch {
                    CloudSyncClient.pushGames(games)
                }
            }
        }
    }
}
