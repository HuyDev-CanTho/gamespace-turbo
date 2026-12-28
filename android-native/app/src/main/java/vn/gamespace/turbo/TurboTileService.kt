package vn.gamespace.turbo

import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.Toast

/**
 * Quick Settings Tile (1-tap toggle for GameSpace Turbo HUD from Android notification shade).
 * Pure Android API — no root, no Shizuku, no third-party app required.
 */
class TurboTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        qsTile?.apply {
            state = if (TurboOverlayService.isRunning) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            label = "GameSpace HUD"
            updateTile()
        }
    }

    override fun onClick() {
        super.onClick()
        if (TurboOverlayService.isRunning) {
            stopService(Intent(this, TurboOverlayService::class.java))
            qsTile?.apply { state = Tile.STATE_INACTIVE; updateTile() }
            return
        }
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Mở GameSpace Turbo để cấp quyền HUD nổi", Toast.LENGTH_SHORT).show()
            val launch = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivityAndCollapse(launch)
            return
        }
        val i = Intent(this, TurboOverlayService::class.java).putExtra("openPanel", false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(i) else startService(i)
        qsTile?.apply { state = Tile.STATE_ACTIVE; updateTile() }
    }
}
