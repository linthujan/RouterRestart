package com.linthujan.router_restart

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.TextView

/** Small dialog used by the tile, widget and long-press shortcut. Not exported. */
class ConfirmActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val store = ProfileStore(this)
        store.follow(RouterClient.currentWifi(this))
        val profile = store.active()
        if (profile == null || !store.ready(profile)) {
            startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            finish()
            return
        }
        setContentView(R.layout.confirm)
        setFinishOnTouchOutside(false)
        val status = findViewById<TextView>(R.id.status)
        status.text = "Restart ${profile.name} (${profile.host})? Your internet will drop for a minute or two."
        val ok = findViewById<Button>(R.id.ok)
        val cancel = findViewById<Button>(R.id.cancel)
        cancel.setOnClickListener { finish() }
        ok.setOnClickListener {
            ok.visibility = View.GONE
            cancel.text = "Close"
            RouterClient.restart(this, profile.id) { text, _ -> status.text = text }
        }
    }
}
