package com.linthu.router_restart

import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

class RouterException(message: String) : IOException(message)

data class Session(val token: String, val userId: String, val name: String)

/** The router's web API. Plain Java networking so it can be unit tested off-device. */
class RouterApi(
    private val baseUrl: String = "http://192.168.100.1",
    private val open: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection },
) {
    fun login(account: String, password: String): Session {
        val body = post("loginInfo/loginWithPwd2PC", mapOf("account" to account, "pwd" to password), null)
        val token = body.optString("token")
        if (body.optInt("code", 1) != 1 || token.isEmpty()) {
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
                c.setRequestProperty("authorization", session.token)
                c.setRequestProperty("uid", session.userId)
                if (session.name.isNotEmpty() && session.name.all { it.code in 32..126 }) {
                    c.setRequestProperty("name", session.name)
                }
            }
            val data = form.entries.joinToString("&") {
                "${URLEncoder.encode(it.key, "UTF-8")}=${URLEncoder.encode(it.value, "UTF-8")}"
            }
            c.outputStream.use { it.write(data.toByteArray()) }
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
