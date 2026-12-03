package com.linthujan.router_restart

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** [url] downloads the APK, or opens the release page when it has none. */
data class Release(val version: String, val url: String)

private const val REPO = "linthujan/RouterRestart"

/** True when [latest] (such as "v1.2.0") is a higher version than [installed]. */
fun isNewer(latest: String, installed: String): Boolean {
    fun parts(version: String) =
        version.trim().removePrefix("v").takeWhile { it.isDigit() || it == '.' }
            .split(".").map { it.toIntOrNull() ?: 0 }
    val a = parts(latest)
    val b = parts(installed)
    for (i in 0 until maxOf(a.size, b.size)) {
        val difference = a.getOrElse(i) { 0 } - b.getOrElse(i) { 0 }
        if (difference != 0) return difference > 0
    }
    return false
}

/** Reads GitHub's "latest release" reply. Links outside this project are ignored. */
fun releaseFrom(reply: String): Release? {
    val json = JSONObject(reply)
    val ours = "https://github.com/$REPO/"
    val assets = json.optJSONArray("assets")
    val apk = (0 until (assets?.length() ?: 0))
        .map { assets!!.getJSONObject(it).optString("browser_download_url") }
        .firstOrNull { it.startsWith(ours) && it.endsWith(".apk") }
    val url = apk ?: json.optString("html_url").takeIf { it.startsWith(ours) } ?: return null
    val version = json.optString("tag_name").removePrefix("v")
    return if (version.isEmpty()) null else Release(version, url)
}

/** The newest published release. Throws when GitHub can't be reached. */
fun latestRelease(): Release? {
    val c = URL("https://api.github.com/repos/$REPO/releases/latest").openConnection() as HttpURLConnection
    try {
        c.connectTimeout = 5000
        c.readTimeout = 5000
        c.setRequestProperty("Accept", "application/vnd.github+json")
        // 404 means nothing has been released yet.
        if (c.responseCode == 404) return null
        return releaseFrom(c.inputStream.bufferedReader().use { it.readText() })
    } finally {
        c.disconnect()
    }
}
