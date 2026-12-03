package com.linthujan.router-restart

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

/** The page title, or else the ProductName some pages (Huawei) put into the title by script. */
fun modelFrom(page: String): String? =
    listOf("<title[^>]*>([^<]*)</title>", "\\bProductName\\s*=\\s*['\"]([^'\"]*)['\"]").firstNotNullOfOrNull {
        Regex(it, RegexOption.IGNORE_CASE).find(page)?.groupValues?.get(1)?.trim()?.take(40)?.ifEmpty { null }
    }

/** The router's web API. Plain Java networking so it can be unit tested off-device. */
class RouterApi(
    private val baseUrl: String,
    private val type: ApiType = ApiType.UFI,
    private val open: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection },
) {
    fun login(account: String, password: String): Session {
        if (type == ApiType.HIMI) {
            val reply = himi(JSONObject().put("cmdid", "login").put("username", account).put("password", password), null)
            val session = reply.optString("session")
            if (reply.optString("reply") != "ok" || session.isEmpty()) {
                throw RouterException("Sign-in failed. Check the account and password.")
            }
            return Session(session, "", "")
        }
        val body = post("loginInfo/loginWithPwd2PC", mapOf("account" to account, "pwd" to password), null)
        val token = body.optString("token")
        // Some accounts (admin) get code 1 and no token. The router's own web page accepts that.
        if (body.optInt("code", if (token.isEmpty()) 0 else 1) != 1) {
            throw RouterException(body.optString("msg").ifEmpty { "Sign-in failed. Check the password." })
        }
        return Session(token, body.optString("userId"), body.optString("nick"))
    }

    fun restart(session: Session) {
        if (type == ApiType.HIMI) {
            // "reboot" restarts. "freset" is factory reset: never make this a parameter.
            val reply = himi(JSONObject().put("cmdid", "rebootcmd").put("params", "reboot"), session.token)
            if (reply.optString("reply") != "ok") throw RouterException("The router refused to restart.")
            return
        }
        // type 0 = restart. type 1 is factory reset: never make this a parameter.
        val body = post("system/fun", mapOf("type" to "0"), session)
        if (body.optInt("code") != 1) {
            throw RouterException(body.optString("msg").ifEmpty { "The router refused to restart." })
        }
    }

    /** The router's model, read from its home page without signing in. */
    fun model(): String? = try {
        val c = open(URL("$baseUrl/"))
        c.connectTimeout = 3000
        c.readTimeout = 3000
        try {
            val page = c.inputStream.bufferedReader().use { it.readText() }
            modelFrom(page)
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
        val headers = mutableMapOf("Content-Type" to "application/x-www-form-urlencoded;charset=UTF-8")
        if (session != null) {
            // "undefined" is what the router's web page sends when it has no value.
            headers["authorization"] = session.token.ifEmpty { "undefined" }
            headers["uid"] = session.userId.ifEmpty { "undefined" }
            if (session.name.all { it.code in 32..126 }) headers["name"] = session.name.ifEmpty { "undefined" }
        }
        val data = form.entries.joinToString("&") {
            "${URLEncoder.encode(it.key, "UTF-8")}=${URLEncoder.encode(it.value, "UTF-8")}"
        }
        return send("api/$path?locale=en", headers, data)
    }

    private fun himi(command: JSONObject, session: String?): JSONObject {
        command.put("sessionId", session ?: JSONObject.NULL)
        val headers = mapOf(
            "Content-Type" to "application/json;charset=UTF-8",
            "Authorization" to (session ?: "null"),
        )
        return send("himiapi/json", headers, command.toString())
    }

    private fun send(path: String, headers: Map<String, String>, data: String): JSONObject {
        val c = open(URL("$baseUrl/$path"))
        try {
            c.requestMethod = "POST"
            c.connectTimeout = 5000
            c.readTimeout = 8000
            c.doOutput = true
            c.instanceFollowRedirects = false
            headers.forEach { (name, value) -> c.setRequestProperty(name, value) }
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
