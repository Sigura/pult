package com.tvcontrol

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Main lock-screen entry: opens the remote over the lock screen; active while [RemoteService] runs. */
class RemoteTileService : TileService() {
    private var listening: Job? = null

    override fun onStartListening() {
        listening = CoroutineScope(Dispatchers.Main.immediate).launch {
            RemoteService.running.collect { service ->
                val tile = qsTile ?: return@collect
                tile.state = if (service != null) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
                tile.updateTile()
            }
        }
    }

    override fun onStopListening() {
        listening?.cancel()
        listening = null
    }

    override fun onClick() {
        AppLog.info("tile clicked${if (isLocked) " on the lock screen" else ""}")
        startActivityAndCollapse(MainActivity.pendingIntent(this))
    }
}
