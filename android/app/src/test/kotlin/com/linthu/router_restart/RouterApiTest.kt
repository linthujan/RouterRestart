package com.linthujan.router_restart

import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import kotlin.concurrent.thread

/** Runs RouterApi against a fake router on this computer. */
class RouterApiTest {
    private val requests = mutableListOf<String>()
    private var loginReply = """{"code":1,"token":"T","userId":"7","nick":"admin"}"""
    private val server = ServerSocket(0)

    init {
        thread(isDaemon = true) {
            while (!server.isClosed) {
                try {
                    server.accept().use { answer(it) }
                } catch (e: SocketException) {
                    break // closed by stop()
                }
            }
        }
    }

    private fun answer(socket: Socket) {
        val input = socket.getInputStream().bufferedReader()
        val path = input.readLine().split(" ")[1]
        val headers = generateSequence { input.readLine() }.takeWhile { it.isNotEmpty() }
            .associate { it.substringBefore(":").lowercase() to it.substringAfter(":").trim() }
        val body = CharArray(headers["content-length"]?.toInt() ?: 0)
        var read = 0
        while (read < body.size) read += input.read(body, read, body.size - read)
        requests += "$path ${String(body)} auth=${headers["authorization"]}"
        val reply = when {
            path.contains("system/fun") -> """{"code":1}"""
            path.contains("himiapi") && String(body).contains("rebootcmd") -> """{"reply":"ok"}"""
            else -> loginReply
        }
        socket.getOutputStream().write(
            "HTTP/1.1 200 OK\r\nContent-Length: ${reply.length}\r\nConnection: close\r\n\r\n$reply".toByteArray()
        )
    }

    private val api = RouterApi("http://127.0.0.1:${server.localPort}")

    @After
    fun stop() = server.close()

    @Test
    fun onlyLocalAddressesAreAccepted() {
        assertEquals(null, routerHost("  "))
        assertEquals("192.168.1.1", routerHost("http://192.168.1.1/"))
        assertEquals("10.0.0.1", routerHost("10.0.0.1"))
        assertEquals("172.16.0.1", routerHost("172.16.0.1"))
        listOf("8.8.8.8", "172.32.0.1", "192.168.1", "192.168.1.256", "router.example.com", "192.168.1.1:80@evil.com")
            .forEach { assertEquals(it, null, routerHost(it)) }
    }

    @Test
    fun signsInThenSendsRestartOnly() {
        api.restart(api.login("admin", "a&b c"))
        assertEquals(
            listOf(
                "/api/loginInfo/loginWithPwd2PC?locale=en account=admin&pwd=a%26b+c auth=null",
                "/api/system/fun?locale=en type=0 auth=T",
            ),
            requests,
        )
    }

    @Test
    fun successWithoutATokenStillRestarts() {
        loginReply = """{"code":1,"data":"","msg":"ok"}"""
        api.restart(api.login("admin", "x"))
        assertEquals("/api/system/fun?locale=en type=0 auth=undefined", requests.last())
    }

    @Test
    fun mifiSignsInThenSendsRebootOnly() {
        loginReply = """{"reply":"ok","session":"S1"}"""
        val mifi = RouterApi("http://127.0.0.1:${server.localPort}", ApiType.HIMI)
        mifi.restart(mifi.login("admin", "pw"))
        assertEquals(2, requests.size)
        assertEquals(listOf("/himiapi/json", "/himiapi/json"), requests.map { it.substringBefore(' ') })
        val sent = requests.map { JSONObject(it.substringAfter(' ').substringBeforeLast(" auth=")) }
        assertEquals("login", sent[0].getString("cmdid"))
        assertEquals("pw", sent[0].getString("password"))
        assertEquals("rebootcmd", sent[1].getString("cmdid"))
        assertEquals("reboot", sent[1].getString("params"))
        assertEquals("S1", sent[1].getString("sessionId"))
        assertEquals("S1", requests[1].substringAfterLast("auth="))
    }

    @Test
    fun mifiWrongPasswordNeverRestarts() {
        loginReply = """{"reply":"error"}"""
        val mifi = RouterApi("http://127.0.0.1:${server.localPort}", ApiType.HIMI)
        assertThrows(RouterException::class.java) { mifi.login("admin", "x") }
        assertEquals(1, requests.size)
    }

    @Test
    fun modelComesFromTheTitleOrTheProductName() {
        assertEquals("4G MIFI", modelFrom("<title>4G MIFI</title>"))
        assertEquals(
            "HG8245H5",
            modelFrom("<title></title>\nvar ProductName = 'HG8245H5';\nProductName = \"Other\";"),
        )
        assertEquals(null, modelFrom("<html></html>"))
        assertEquals(false, isSupported("HG8245H5"))
        assertEquals(true, isSupported("4G MIFI"))
    }

    @Test
    fun aRouterIsOnlyUsedOnItsOwnWifiAndAccessPoint() {
        val ap = listOf("aa:aa")
        assertEquals(null, wifiMismatch("Home", ap, Wifi("Home", "aa:aa")))
        assertEquals(null, wifiMismatch("Home", ap, Wifi()))
        assertEquals(null, wifiMismatch("", emptyList(), Wifi("Cafe", "bb:bb")))
        assertNotNull(wifiMismatch("Home", ap, Wifi("Cafe", "aa:aa")))
        assertNotNull(wifiMismatch("Home", ap, Wifi("Home", "bb:bb")))
    }

    @Test
    fun onlyListedModelsSkipSignIn() {
        assertEquals(false, needsSignIn("UFI-JZ_V3.0.0"))
        assertEquals(true, needsSignIn("Another router"))
        assertEquals(true, needsSignIn(null))
    }

    @Test
    fun restartWithoutSignInSendsOneRequest() {
        api.restart(NO_SIGN_IN)
        assertEquals(listOf("/api/system/fun?locale=en type=0 auth=undefined"), requests)
    }

    @Test
    fun replyWithoutCodeOrTokenIsAFailure() {
        loginReply = "{}"
        assertThrows(RouterException::class.java) { api.login("admin", "x") }
    }

    @Test
    fun wrongPasswordShowsTheRoutersMessage() {
        loginReply = """{"code":0,"msg":"Wrong password"}"""
        val error = assertThrows(RouterException::class.java) { api.login("admin", "x") }
        assertEquals("Wrong password", error.message)
        assertEquals(1, requests.size)
    }

    @Test
    fun knowsThe4gUfiAsAHimiRouter() {
        assertTrue(isSupported("4G UFI"))
        assertEquals(ApiType.HIMI, apiType("4G UFI"))
        assertTrue(needsSignIn("4G UFI"))
    }

    @Test
    fun picksTheProfileOfTheConnectedRouter() {
        fun saved(id: String, ssid: String, bssid: String, model: String = "4G MIFI") =
            Profile(id, id, "192.168.0.1", "admin", "", model = model, ssid = ssid, bssids = listOf(bssid))
        val all = listOf(saved("a", "Home", "aa"), saved("b", "Office", "bb"), saved("c", "Home", "cc"))
        fun pick(wifi: Wifi, selected: String? = "a", model: String = "4G MIFI") =
            pickProfile(all, "192.168.0.1", model, wifi, selected)?.id

        assertEquals("b", pick(Wifi("Office", "bb")))
        assertEquals("c", pick(Wifi("Home", "cc")))
        assertEquals(null, pick(Wifi("Cafe", "dd")))
        assertEquals(null, pick(Wifi("Home", "aa"), model = "UFI-JZ_V3.0.0"))
        // Without location permission the Wi-Fi is unknown, so the selected profile is used.
        assertEquals("b", pick(Wifi(), selected = "b"))
    }

    @Test
    fun saysWhyTheConnectedRouterCannotRestart() {
        assertEquals("HG8245H5 isn't supported yet.", connectedProblem(Connected("192.168.1.1", "HG8245H5", null), false))
        assertEquals("Connect to your router's Wi-Fi first.", connectedProblem(Connected(null, null, null), false))
    }

    @Test
    fun findsNewerReleasesFromThisProjectOnly() {
        assertTrue(isNewer("v1.1.0", "1.0.0"))
        assertTrue(isNewer("1.10", "1.9.3"))
        assertFalse(isNewer("v1.0.0", "1.0.0"))
        val repo = "https://github.com/linthujan/RouterRestart"
        val reply = """{"tag_name":"v1.1.0","html_url":"$repo/releases/tag/v1.1.0",
            "assets":[{"browser_download_url":"$repo/releases/download/v1.1.0/app-release.apk"}]}"""
        assertEquals(Release("1.1.0", "$repo/releases/download/v1.1.0/app-release.apk"), releaseFrom(reply))
        assertEquals(null, releaseFrom("""{"tag_name":"v9","html_url":"https://example.com/x.apk"}"""))
    }
}
