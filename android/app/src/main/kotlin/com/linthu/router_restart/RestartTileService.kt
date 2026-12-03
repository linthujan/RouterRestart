package com.linthujan.router_restart

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

class RestartTileService : TileService() {
    override fun onStartListening() {
        qsTile?.apply {
            state = Tile.STATE_INACTIVE
            updateTile()
        }
    }

    // One confirmation over Quick Settings, without opening the app.
    override fun onClick() {
        if (isLocked) unlockAndRun { showDialog(restartDialog(this)) } else showDialog(restartDialog(this))
    }
}
