package com.printrev.app.system

import android.content.Context
import android.content.Intent
import com.printrev.app.ui.MainActivity

/**
 * Shortcuts into the app from outside it (quick-settings tiles, the home-screen widget, the print
 * service). Each is an intent action on [MainActivity]; the activity turns it into a pending action
 * that the UI carries out once it is on screen.
 */
object AppActions {
    const val PICK_FILES = "com.printrev.app.action.PICK_FILES"
    const val SCAN_DOC = "com.printrev.app.action.SCAN_DOC"
    const val OPEN_QUEUE = "com.printrev.app.action.OPEN_QUEUE"
    const val OPEN_DUPLEX = "com.printrev.app.action.OPEN_DUPLEX"
    const val NOZZLE_CHECK = "com.printrev.app.action.NOZZLE_CHECK"

    val ALL = setOf(PICK_FILES, SCAN_DOC, OPEN_QUEUE, OPEN_DUPLEX, NOZZLE_CHECK)

    fun intent(context: Context, action: String): Intent =
        Intent(context, MainActivity::class.java).setAction(action).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
}
