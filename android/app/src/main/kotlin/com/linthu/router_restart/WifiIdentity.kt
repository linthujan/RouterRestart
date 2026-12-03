package com.linthujan.router_restart

/** The connected network; a value is empty when the phone won't tell (no location permission). */
data class Wifi(val ssid: String = "", val bssid: String = "")

/**
 * Why a router saved on [ssid] with access points [bssids] must not be used on [current], or null.
 * Values that are unknown on either side are not held against it.
 */
fun wifiMismatch(ssid: String, bssids: List<String>, current: Wifi): String? = when {
    ssid.isEmpty() || current.ssid.isEmpty() -> null
    current.ssid != ssid -> "Connect to the Wi-Fi \"$ssid\" first"
    current.bssid.isNotEmpty() && bssids.isNotEmpty() && current.bssid !in bssids ->
        "This is a different access point on \"$ssid\". Add it as a router, or if it's the same one (2.4/5 GHz), edit and save it"
    else -> null
}
