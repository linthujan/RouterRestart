package com.linthujan.router_restart

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.view.ContextThemeWrapper
import android.view.View

/**
 * The one confirmation used by the tile, widget and shortcut. It finds the connected
 * router itself, so there is nothing to choose.
 */
fun restartDialog(context: Context, onClose: () -> Unit = {}): AlertDialog {
    val themed = ContextThemeWrapper(context, android.R.style.Theme_DeviceDefault_Dialog_Alert)
    val dialog = AlertDialog.Builder(themed)
        .setTitle("Restart router")
        .setMessage("Checking the connected router…")
        // Listeners are set once shown, so a tap doesn't close the dialog by itself.
        .setPositiveButton("Restart", null)
        .setNegativeButton("Cancel", null)
        .create()
    dialog.setCanceledOnTouchOutside(false)
    dialog.setOnDismissListener { onClose() }
    dialog.setOnShowListener {
        val ok = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
        val cancel = dialog.getButton(AlertDialog.BUTTON_NEGATIVE)
        ok.isEnabled = false

        fun open(intent: Intent) {
            runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            dialog.dismiss()
        }

        RouterClient.connected(context) { found ->
            if (!dialog.isShowing) return@connected
            val profile = found.profile
            val ready = profile != null && ProfileStore(context).ready(profile)
            val problem = connectedProblem(found, ready)
            ok.isEnabled = true
            if (problem == null) {
                val place = RouterClient.currentWifi(context).ssid.ifEmpty { profile!!.host }
                dialog.setTitle("Restart ${profile!!.name}?")
                dialog.setMessage("${found.model} · $place\nYour internet will drop for a minute or two.")
                ok.setOnClickListener {
                    ok.visibility = View.GONE
                    cancel.text = "Close"
                    RouterClient.restart(context, profile.id) { text, _ -> dialog.setMessage(text) }
                }
                return@connected
            }
            dialog.setMessage(problem)
            cancel.text = "Close"
            val host = found.host
            when {
                host == null || found.model == null -> ok.visibility = View.GONE
                !isSupported(found.model) -> {
                    ok.text = "Open router page"
                    ok.setOnClickListener { open(Intent(Intent.ACTION_VIEW, Uri.parse("http://$host/"))) }
                }
                else -> {
                    ok.text = "Open app"
                    ok.setOnClickListener { open(Intent(context, MainActivity::class.java)) }
                }
            }
        }
    }
    return dialog
}
