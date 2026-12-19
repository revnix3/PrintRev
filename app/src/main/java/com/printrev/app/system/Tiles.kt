package com.printrev.app.system

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/** Quick-settings tile base: tapping it opens PrintRev at [action] and closes the shade. */
abstract class ActionTile(private val action: String) : TileService() {
    override fun onStartListening() {
        qsTile?.apply { state = Tile.STATE_INACTIVE; updateTile() }
    }

    override fun onClick() {
        val intent = AppActions.intent(this, action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= 34) {
            val pi = PendingIntent.getActivity(this, action.hashCode(), intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            startActivityAndCollapse(pi)
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }
}

/** "Print files": opens the file picker straight away. */
class PrintFilesTile : ActionTile(AppActions.PICK_FILES)

/** "Scan document": opens the camera for a document scan. */
class ScanDocTile : ActionTile(AppActions.SCAN_DOC)
