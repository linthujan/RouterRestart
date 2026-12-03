package com.linthu.router_restart

import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

class RouterException(message: String) : IOException(message)

data class Session(val token: String, val userId: String, val name: String)

/** For routers that restart without a sign-in. */
val NO_SIGN_IN = Session("", "", "")

/**
 * Returns null for anything that is not a private network
 * address, so a password can never be sent in plain text across the internet.
 */
fun routerHost(input: String): String? {
    val text = input.trim().removePrefix("http://").trimEnd('/')
    val parts = text.split(".").map { part ->
        part.takeIf { it.length in 1..3 && it.all { c -> c in '0'..'9' } }?.toInt()?.takeIf { it <= 255 }
            ?: return null
    }
    if (parts.size != 4) return null
    val (a, b) = parts
    val private = a == 10 || (a == 192 && b == 168) || (a == 172 && b in 16..31)
    return if (private) parts.joinToString(".") else null
}

/** The router's web API. Plain Java networking so it can be unit tested off-device. */
class RouterApi(
    private val baseUrl: String,
    private val open: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection },
) {
    fun login(account: String, password: String): Session {
        val body = post("loginInfo/loginWithPwd2PC", mapOf("account" to account, "pwd" to password), null)
        val token = body.optString("token")
        // Some accounts (admin) get code 1 and no token. The router's own web page accepts that.
        if (body.optInt("code", if (token.isEmpty()) 0 else 1) != 1) {
            throw RouterException(body.optString("msg").ifEmpty { "Sign-in failed. Check the password." })
        }
        return Session(token, body.optString("userId"), body.optString("nick"))
    }

    fun restart(session: Session) {
        // type 0 = restart. type 1 is factory reset: never make this a parameter.
        val body = post("system/fun", mapOf("type" to "0"), session)
        if (body.optInt("code") != 1) {
            throw RouterException(body.optString("msg").ifEmpty { "The router refused to restart." })
        }
    }

    /** The title of the router's web page, used to name its profile. */
    fun pageTitle(): String? = try {
        val c = open(URL("$baseUrl/"))
        c.connectTimeout = 3000
        c.readTimeout = 3000
        try {
            val page = c.inputStream.bufferedReader().use { it.readText() }
            Regex("<title[^>]*>([^<]*)</title>", RegexOption.IGNORE_CASE).find(page)
                ?.groupValues?.get(1)?.trim()?.take(40)?.ifEmpty { null }
        } finally {
            c.disconnect()
        }
    } catch (e: IOException) {
        null
    }

    fun isReachable(): Boolean = try {
        val c = open(URL("$baseUrl/"))
        c.connectTimeout = 2000
        c.readTimeout = 2000
        try {
            c.responseCode == 200
        } finally {
            c.disconnect()
        }
    } catch (e: IOException) {
        false
    }

    private fun post(path: String, form: Map<String, String>, session: Session?): JSONObject {
        val c = open(URL("$baseUrl/api/$path?locale=en"))
        try {
            c.requestMethod = "POST"
            c.connectTimeout = 5000
            c.readTimeout = 8000
            c.doOutput = true
            c.instanceFollowRedirects = false
            c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded;charset=UTF-8")
            if (session != null) {
                // "undefined" is what the router's web page sends when it has no value.
                c.setRequestProperty("authorization", session.token.ifEmpty { "undefined" })
                c.setRequestProperty("uid", session.userId.ifEmpty { "undefined" })
                if (session.name.all { it.code in 32..126 }) {
                    c.setRequestProperty("name", session.name.ifEmpty { "undefined" })
                }
            }
            val data = form.entries.joinToString("&") {
                "${URLEncoder.encode(it.key, "UTF-8")}=${URLEncoder.encode(it.value, "UTF-8")}"
            }
            c.outputStream.use { it.write(data.toByteArray()) }
            if (c.responseCode == 404) {
                throw RouterException("This router isn't supported: it has no sign-in page the app knows (HTTP 404)")
            }
            if (c.responseCode != 200) throw RouterException("Router answered HTTP ${c.responseCode}")
            val text = c.inputStream.bufferedReader().use { it.readText() }
            return try {
                JSONObject(text)
            } catch (e: org.json.JSONException) {
                throw RouterException("Unexpected reply from the router")
            }
        } finally {
            c.disconnect()
        }
    }
}
