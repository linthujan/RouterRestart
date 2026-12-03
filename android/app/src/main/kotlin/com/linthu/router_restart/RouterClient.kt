package com.linthu.router_restart

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import java.io.IOException
import java.net.HttpURLConnection
import kotlin.concurrent.thread

/** Runs router calls off the main thread, always over Wi-Fi. */
object RouterClient {
    private val main = Handler(Looper.getMainLooper())

    @Volatile
    private var restarting = false

    private fun api(context: Context, host: String) = RouterApi("http://$host", open = { url ->
        // Without internet on the router, Android would otherwise send this over mobile data.
        val manager = context.getSystemService(ConnectivityManager::class.java)
        @Suppress("DEPRECATION")
        val wifi = manager.allNetworks.firstOrNull {
            val caps = manager.getNetworkCapabilities(it)
            caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
                !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
        } ?: throw RouterException("Connect to the router's Wi-Fi first")
        wifi.openConnection(url) as HttpURLConnection
    })

    private fun message(e: Exception) =
        if (e is RouterException) e.message!! else "Can't reach the router. Are you on its Wi-Fi?"

    /** Signs in, then saves the profile. [done] gets null on success, otherwise the error text. */
    fun save(
        context: Context, id: String?, name: String, address: String, account: String,
        password: String, done: (String?) -> Unit,
    ) {
        val app = context.applicationContext
        thread {
            val error = try {
                val store = ProfileStore(app)
                val old = store.get(id)
                val host = routerHost(address)
                    ?: throw RouterException("Enter a local address such as $DEFAULT_HOST")
                val unchanged = old != null && old.host == host && old.account == account
                val secret = if (password.isEmpty()) {
                    // A saved password is never sent to a different address or account.
                    if (!unchanged) throw RouterException("Enter the password")
                    old!!.secret
                } else {
                    api(app, host).login(account, password)
                    store.encrypt(password)
                }
                val profile = Profile(
                    old?.id ?: store.newId(), name.ifBlank { host }, host, account, secret,
                    old?.restartOnOpen ?: true,
                )
                store.put(profile)
                store.select(profile.id)
                null
            } catch (e: Exception) {
                message(e)
            }
            main.post { done(error) }
        }
    }

    /** [update] receives progress text; finished = true on the last call. */
    fun restart(context: Context, profileId: String?, update: (text: String, finished: Boolean) -> Unit) {
        val app = context.applicationContext
        fun report(text: String, finished: Boolean = false) {
            main.post { update(text, finished) }
        }
        synchronized(this) {
            if (restarting) return report("A restart is already running", true)
            restarting = true
        }
        thread {
            var result = "Restart failed"
            try {
                val store = ProfileStore(app)
                val profile = store.get(profileId)
                val password = profile?.let(store::password)
                    ?: throw RouterException("Open the app and save the password first")
                val api = api(app, profile.host)
                report("Signing in…")
                val session = api.login(profile.account, password)
                report("Restarting…")
                api.restart(session)
                report("Restart sent. Waiting for the router…")
                result = waitForReboot(api)
            } catch (e: IOException) {
                result = message(e)
            } catch (e: Exception) {
                result = "Restart failed: ${e.javaClass.simpleName}"
            } finally {
                restarting = false
                report(result, true)
            }
        }
    }

    private fun waitForReboot(api: RouterApi): String {
        val deadline = System.currentTimeMillis() + 180_000
        val offlineBy = System.currentTimeMillis() + 45_000
        var wentOffline = false
        while (System.currentTimeMillis() < deadline) {
            Thread.sleep(2000)
            val up = api.isReachable()
            if (!up) wentOffline = true
            if (up && wentOffline) return "Router is back online"
            if (!wentOffline && System.currentTimeMillis() > offlineBy) {
                return "Restart sent, but the router never went offline"
            }
        }
        return "Restart sent. Not back yet: check the router and your Wi-Fi"
    }
}
