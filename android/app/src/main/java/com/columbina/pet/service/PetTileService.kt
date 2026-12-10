package com.columbina.pet.service

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.columbina.pet.R
import com.columbina.pet.ui.MainActivity

/**
 * Quick Settings Tile to toggle Columbina visibility or launch the pet service.
 */
class PetTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        syncTile()
    }

    override fun onClick() {
        super.onClick()
        val state = PetForegroundService.state.value
        if (state.isRunning) {
            PetForegroundService.sendAction(this, PetForegroundService.ACTION_TOGGLE_VISIBILITY)
        } else if (Settings.canDrawOverlays(this)) {
            PetForegroundService.start(this)
        } else {
            openControlPanel()
        }
        syncTile()
    }

    private fun syncTile() {
        val tile = qsTile ?: return
        val state = PetForegroundService.state.value
        tile.state = when {
            !state.isRunning -> Tile.STATE_INACTIVE
            state.isVisible -> Tile.STATE_ACTIVE
            else -> Tile.STATE_INACTIVE
        }
        tile.label = getString(
            when {
                !state.isRunning -> R.string.tile_label_start
                state.isVisible -> R.string.tile_label_visible
                else -> R.string.tile_label_hidden
            }
        )
        tile.updateTile()
    }

    private fun openControlPanel() {
        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val pi = PendingIntent.getActivity(
                this,
                10,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            startActivityAndCollapse(pi)
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }
}
