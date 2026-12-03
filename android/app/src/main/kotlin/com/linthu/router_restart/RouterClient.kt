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

    private fun api(context: Context) = RouterApi(open = { url ->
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

    /** [done] gets null on success, otherwise the error text. */
    fun testLogin(context: Context, account: String, password: String, done: (String?) -> Unit) {
        val app = context.applicationContext
        thread {
            val error = try {
                api(app).login(account, password)
                CredentialStore(app).save(account, password)
                null
            } catch (e: Exception) {
                message(e)
            }
            main.post { done(error) }
        }
    }

    /** [update] receives progress text; finished = true on the last call. */
    fun restart(context: Context, update: (text: String, finished: Boolean) -> Unit) {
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
                val store = CredentialStore(app)
                val password = store.password() ?: throw RouterException("Open the app and save the password first")
                val api = api(app)
                report("Signing in…")
                val session = api.login(store.account, password)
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
