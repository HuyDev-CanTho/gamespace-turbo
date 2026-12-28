package vn.gamespace.turbo

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import android.widget.Toast

/**
 * Home Screen Widget showing real RAM %, battery temp, and 1-tap Clean RAM / Open App.
 */
class TurboWidgetProvider : AppWidgetProvider() {

    companion object {
        const val ACTION_CLEAN_RAM = "vn.gamespace.turbo.WIDGET_CLEAN_RAM"

        fun updateAll(ctx: Context) {
            val mgr = AppWidgetManager.getInstance(ctx)
            val ids = mgr.getAppWidgetIds(ComponentName(ctx, TurboWidgetProvider::class.java))
            for (id in ids) updateWidget(ctx, mgr, id)
        }

        private fun updateWidget(ctx: Context, mgr: AppWidgetManager, id: Int) {
            val (usedMB, totalMB) = UsageTracker.getRamInfo(ctx)
            val ramPct = if (totalMB > 0) ((usedMB * 100) / totalMB).toInt() else -1
            val tempC = UsageTracker.getBatteryTempC(ctx)
            val ramText = if (ramPct >= 0) "RAM $ramPct%" else "RAM N/A"
            val tempText = if (tempC != null) "$tempC°C" else "N/A"

            val views = RemoteViews(ctx.packageName, R.layout.widget_turbo).apply {
                setTextViewText(R.id.wStats, "$ramText  •  $tempText")

                val openIntent = Intent(ctx, MainActivity::class.java)
                val openPi = PendingIntent.getActivity(
                    ctx, 0, openIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                setOnClickPendingIntent(R.id.wRoot, openPi)

                val cleanIntent = Intent(ctx, TurboWidgetProvider::class.java).setAction(ACTION_CLEAN_RAM)
                val cleanPi = PendingIntent.getBroadcast(
                    ctx, 1, cleanIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                setOnClickPendingIntent(R.id.wCleanBtn, cleanPi)
            }
            mgr.updateAppWidget(id, views)
        }
    }

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        for (id in appWidgetIds) updateWidget(context, appWidgetManager, id)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_CLEAN_RAM) {
            val r = TurboHelper.cleanRamReal(context)
            Toast.makeText(context, "Giải phóng ${r.freedMB} MB RAM", Toast.LENGTH_SHORT).show()
            updateAll(context)
        }
    }
}
