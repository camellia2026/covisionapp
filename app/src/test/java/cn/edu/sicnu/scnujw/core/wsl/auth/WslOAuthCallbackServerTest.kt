package cn.edu.sicnu.scnujw.core.wsl.auth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.Socket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

class WslOAuthCallbackServerTest {

    @Test
    fun receivesCodeAndRespondsSuccess() {
        val code = AtomicReference<String?>(null)
        val latch = CountDownLatch(1)
        val server = WslOAuthCallbackServer("token123") {
            code.set(it)
            latch.countDown()
            true
        }
        val port = server.start()
        try {
            val response = request(
                port,
                "GET /wsl/cb/token123?code=CODE-abc_123&tenantCode=S10113 HTTP/1.1\r\n" +
                    "Host: 127.0.0.1\r\nConnection: close\r\n\r\n",
            )
            assertTrue("response should be received page: $response", response.contains("授权已收到"))
            assertTrue("callback should fire", latch.await(3, TimeUnit.SECONDS))
            assertEquals("CODE-abc_123", code.get())
        } finally {
            server.close()
        }
    }

    @Test
    fun wrongPathDoesNotFireCallback() {
        val fired = AtomicReference<String?>(null)
        val server = WslOAuthCallbackServer("token123") {
            fired.set(it)
            true
        }
        val port = server.start()
        try {
            val response = request(
                port,
                "GET /wsl/cb/wrong?code=CODE-abc_123 HTTP/1.1\r\n" +
                    "Host: 127.0.0.1\r\nConnection: close\r\n\r\n",
            )
            assertTrue("response should be failure page: $response", response.contains("绑定未完成"))
            Thread.sleep(150)
            assertEquals(null, fired.get())
        } finally {
            server.close()
        }
    }

    @Test
    fun exchangeFailureShowsFailurePage() {
        val server = WslOAuthCallbackServer("token123") { false }
        val port = server.start()
        try {
            val response = request(
                port,
                "GET /wsl/cb/token123?code=CODE-abc_123 HTTP/1.1\r\n" +
                    "Host: 127.0.0.1\r\nConnection: close\r\n\r\n",
            )
            assertTrue(
                "failed exchange should not claim success: $response",
                response.contains("绑定未完成"),
            )
        } finally {
            server.close()
        }
    }

    private fun request(port: Int, raw: String): String {
        Socket("127.0.0.1", port).use { socket ->
            socket.soTimeout = 3000
            socket.getOutputStream().write(raw.toByteArray(Charsets.UTF_8))
            socket.getOutputStream().flush()
            val bytes = socket.getInputStream().readBytes()
            return String(bytes, Charsets.UTF_8)
        }
    }
}
