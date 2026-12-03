package com.linthujan.router_restart

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.Handler
import android.os.Looper
import java.io.IOException
import java.net.HttpURLConnection
import java.net.Inet4Address
import kotlin.concurrent.thread

/** Runs router calls off the main thread, always over Wi-Fi. */
object RouterClient {
    private val main = Handler(Looper.getMainLooper())

    @Volatile
    private var restarting = false

    private fun wifi(context: Context): Network? {
        val manager = context.getSystemService(ConnectivityManager::class.java)
        @Suppress("DEPRECATION")
        return manager.allNetworks.firstOrNull {
            val caps = manager.getNetworkCapabilities(it)
            caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
                !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
        }
    }

    /** The connected network's name and access point; empty without location permission. */
    @Suppress("DEPRECATION")
    fun currentWifi(context: Context): Wifi {
        if (context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            return Wifi()
        }
        val info = context.applicationContext.getSystemService(WifiManager::class.java).connectionInfo
        return Wifi(
            info.ssid.orEmpty().removeSurrounding("\"").takeIf { it != "<unknown ssid>" }.orEmpty(),
            info.bssid.orEmpty().takeIf { it != "02:00:00:00:00:00" }.orEmpty(),
        )
    }

    /** The router of the connected Wi-Fi, or null when there is none. */
    fun gateway(context: Context): String? {
        val network = wifi(context) ?: return null
        val manager = context.getSystemService(ConnectivityManager::class.java)
        val address = manager.getLinkProperties(network)?.routes
            ?.firstOrNull { it.isDefaultRoute && it.gateway is Inet4Address }
            ?.gateway?.hostAddress
        return address?.let(::routerHost)
    }

    private fun api(context: Context, host: String, model: String? = null) = RouterApi("http://$host", apiType(model), open = { url ->
        // Without internet on the router, Android would otherwise send this over mobile data.
        val network = wifi(context) ?: throw RouterException("Connect to the router's Wi-Fi first")
        network.openConnection(url) as HttpURLConnection
    })

    /** [done] gets the connected router's address and model (page title); either may be null. */
    fun detect(context: Context, done: (host: String?, model: String?) -> Unit) {
        val app = context.applicationContext
        thread {
            var host: String? = null
            var model: String? = null
            try {
                host = gateway(app)
                model = host?.let { api(app, it).model() }
            } catch (e: Exception) {
                // Detection only pre-fills the form, so the user can still type the values.
            }
            main.post { done(host, model) }
        }
    }

    /** Reads the connected router and finds its saved profile. */
    fun connected(context: Context, done: (Connected) -> Unit) {
        val app = context.applicationContext
        thread {
            var host: String? = null
            var model: String? = null
            var profile: Profile? = null
            try {
                host = gateway(app)
                model = host?.let { api(app, it).model() }
                if (host != null && model != null && isSupported(model)) {
                    val store = ProfileStore(app)
                    profile = pickProfile(store.all(), host, model, currentWifi(app), store.active()?.id)
                }
            } catch (e: Exception) {
                // What stayed unknown is reported as such.
            }
            val found = Connected(host, model, profile)
            main.post { done(found) }
        }
    }

    /** [done] gets the newest release, and false when GitHub couldn't be asked. */
    fun checkUpdate(done: (Release?, Boolean) -> Unit) {
        thread {
            val result = runCatching { latestRelease() }
            main.post { done(result.getOrNull(), result.isSuccess) }
        }
    }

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
                val host = if (address.isBlank()) {
                    gateway(app) ?: throw RouterException("Connect to the router's Wi-Fi, or enter its IP address")
                } else {
                    routerHost(address) ?: throw RouterException("Enter the router's local IP address")
                }
                val model = api(app, host).model()
                // Never send a password to a router the app doesn't know.
                if (model == null) throw RouterException("Can't read the router at $host. Are you on its Wi-Fi?")
                if (!isSupported(model)) throw RouterException("$model isn't supported yet")
                // Remember the Wi-Fi only when saving the router the phone is connected through.
                val wifi = if (host == gateway(app)) currentWifi(app) else Wifi()
                val sameWifi = old != null && (old.ssid.isEmpty() || wifi.ssid.isEmpty() || old.ssid == wifi.ssid)
                val unchanged = old != null && sameWifi && !old.noLogin && old.host == host && old.account == account &&
                    (old.model.isEmpty() || old.model == model)
                val secret = if (!needsSignIn(model)) {
                    // Nothing to test without restarting; reading the model showed the router answers.
                    ""
                } else if (password.isEmpty()) {
                    // A saved password is never sent to a different address or account.
                    if (!unchanged) throw RouterException("Enter the password")
                    old!!.secret
                } else {
                    api(app, host, model).login(account, password)
                    store.encrypt(password)
                }
                val profile = Profile(
                    old?.id ?: store.newId(), name.ifBlank { host }, host, account, secret,
                    old?.restartOnOpen ?: true, model,
                    wifi.ssid.ifEmpty { old?.ssid.orEmpty() },
                    // One router can have several access points (2.4 and 5 GHz).
                    when {
                        wifi.bssid.isEmpty() -> old?.bssids.orEmpty()
                        old != null && old.ssid == wifi.ssid && old.model == model ->
                            (old.bssids + wifi.bssid).distinct()
                        else -> listOf(wifi.bssid)
                    },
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
                if (profile == null || !store.ready(profile)) {
                    throw RouterException("Open the app and save the router first")
                }
                wifiMismatch(profile.ssid, profile.bssids, currentWifi(app))?.let { throw RouterException(it) }
                val api = api(app, profile.host, profile.model)
                // Two routers can share an address: never send a password or restart to the wrong one.
                if (profile.model.isNotEmpty() && api.model() != profile.model) {
                    throw RouterException("Can't find ${profile.model} at ${profile.host}. Are you on its Wi-Fi?")
                }
                val session = if (profile.noLogin) {
                    NO_SIGN_IN
                } else {
                    report("Signing in…")
                    api.login(profile.account, store.password(profile)!!)
                }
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
