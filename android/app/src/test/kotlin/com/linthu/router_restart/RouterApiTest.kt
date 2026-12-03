package com.linthu.router_restart

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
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
        val reply = if (path.contains("system/fun")) """{"code":1}""" else loginReply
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
}
