package com.linthujan.router_restart

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle

/** Shows the confirmation for the widget and long-press shortcut. Not exported. */
class ConfirmActivity : Activity() {
    private var dialog: AlertDialog? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        dialog = restartDialog(this) { finish() }.also { it.show() }
    }

    override fun onDestroy() {
        dialog?.setOnDismissListener(null)
        dialog?.dismiss()
        super.onDestroy()
    }
}
