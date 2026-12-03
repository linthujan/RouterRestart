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
    fun signsInThenSendsRestartOnly() {
        api.restart(api.login("useradmin", "a&b c"))
        assertEquals(
            listOf(
                "/api/loginInfo/loginWithPwd2PC?locale=en account=useradmin&pwd=a%26b+c auth=null",
                "/api/system/fun?locale=en type=0 auth=T",
            ),
            requests,
        )
    }

    @Test
    fun wrongPasswordShowsTheRoutersMessage() {
        loginReply = """{"code":0,"msg":"Wrong password"}"""
        val error = assertThrows(RouterException::class.java) { api.login("useradmin", "x") }
        assertEquals("Wrong password", error.message)
        assertEquals(1, requests.size)
    }
}
