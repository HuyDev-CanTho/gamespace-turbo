package vn.gamespace.turbo

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class PackageInstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action == Intent.ACTION_PACKAGE_ADDED || action == Intent.ACTION_PACKAGE_REMOVED) {
            context.sendBroadcast(Intent(TurboHelper.ACTION_GAMES_CHANGED).setPackage(context.packageName))
        }
    }
}
