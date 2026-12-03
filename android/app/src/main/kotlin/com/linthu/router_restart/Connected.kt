package com.linthujan.router_restart

/** The router of the connected Wi-Fi, and the profile saved for it. */
data class Connected(val host: String?, val model: String?, val profile: Profile?)

/**
 * The saved profile for the connected router: same address and model, on this Wi-Fi.
 * A known access point or Wi-Fi name wins; [selectedId] settles a tie.
 */
fun pickProfile(
    profiles: List<Profile>, host: String, model: String, current: Wifi, selectedId: String?,
): Profile? = profiles
    .filter {
        it.host == host && (it.model.isEmpty() || it.model == model) &&
            wifiMismatch(it.ssid, it.bssids, current) == null
    }
    .maxByOrNull {
        val wifi = when {
            current.bssid.isNotEmpty() && current.bssid in it.bssids -> 4
            current.ssid.isNotEmpty() && it.ssid == current.ssid -> 2
            else -> 0
        }
        wifi + if (it.id == selectedId) 1 else 0
    }

/** Why the connected router can't be restarted, or null when it can. */
fun connectedProblem(found: Connected, ready: Boolean): String? = when {
    found.host == null -> "Connect to your router's Wi-Fi first."
    found.model == null -> "Can't read the router at ${found.host}."
    !isSupported(found.model) -> "${found.model} isn't supported yet."
    found.profile == null || !ready -> "${found.model} isn't saved yet. Add it in the app."
    else -> null
}
