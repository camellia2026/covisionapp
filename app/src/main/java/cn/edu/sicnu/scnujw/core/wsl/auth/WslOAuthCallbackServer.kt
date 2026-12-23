package cn.edu.sicnu.scnujw.core.wsl.auth

import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.net.URI
import java.net.URLDecoder
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 微生活微信 OAuth 的本机回调。
 *
 * 微信授权完成后，微生活后端会 302 到 `frontUrl`，并带上 `code` 与 `tenantCode`。
 * 调用方传入要绑定的本机地址（优先手机 Wi-Fi 局域网 IP；无 Wi-Fi 时 127.0.0.1），
 * 这里在该地址上监听一个随机端口，接收一次带 code 的 GET，然后把 code 交给 [onCode]。
 *
 * 安全约束：
 * - 只监听调用方指定的单个地址，不绑 0.0.0.0；
 * - 路径里带 128-bit 随机 token，同机/同网段其他应用猜不到；
 * - 只接受一次有效 code，随后立即关闭。
 *
 * [onCode] **同步执行**并返回是否绑定成功：调用方要在服务线程里立刻把 code 换成
 * openid 并落盘，不能丢给 UI 协程——App 在后台被冻结时 UI 协程可能根本不跑，
 * 等回到前台时微信 code 已经过期。返回 false 时浏览器显示「绑定未完成」。
 */
class WslOAuthCallbackServer(
    private val pathToken: String,
    private val onCode: (String) -> Boolean,
) {
    private val closed = AtomicBoolean(false)

    @Volatile private var socket: ServerSocket? = null

    @Volatile private var thread: Thread? = null

    /**
     * 在指定本机地址上启动监听并返回实际端口。
     *
     * [preferredPort] 用于进程/页面重建后复用旧的 `frontUrl`：旧端口仍空闲时就原样绑定，
     * 不会让已经发出去的授权链接失效。
     */
    fun start(bindHost: String = "127.0.0.1", preferredPort: Int = 0): Int {
        // 只绑调用方选中的那个接口：通常是手机 Wi-Fi 局域网 IP；无 Wi-Fi 时退回回环。
        // 路径里的随机 token + 一次性关闭保证同网段其他设备无法利用这个短命端口。
        val s = ServerSocket().apply {
            reuseAddress = true
            bind(InetSocketAddress(InetAddress.getByName(bindHost), preferredPort), 4)
        }
        socket = s
        thread = Thread({
            try {
                while (!closed.get()) {
                    val client = s.accept()
                    client.use { handle(it) }
                }
            } catch (_: SocketException) {
                // close() 会打断 accept，属于正常退出
            } catch (_: Exception) {
                // 回调失败不崩溃：调用方会超时并引导用户手动粘贴
            }
        }, "wsl-oauth-callback").apply {
            isDaemon = true
            start()
        }
        return s.localPort
    }

    fun close() {
        if (!closed.compareAndSet(false, true)) return
        runCatching { socket?.close() }
        socket = null
    }

    private fun handle(client: Socket) {
        val input = BufferedReader(InputStreamReader(client.getInputStream(), Charsets.UTF_8))
        val requestLine = input.readLine() ?: return
        // 把 headers 读完，避免客户端写阻塞；本服务不依赖任何 header
        while (true) {
            val line = input.readLine() ?: break
            if (line.isEmpty()) break
        }
        val target = requestLine.split(' ').getOrNull(1) ?: return
        val isGet = requestLine.startsWith("GET ")
        val uri = runCatching { URI.create(target) }.getOrNull() ?: return
        val code = parseCode(uri.rawQuery)
        val pathOk = isGet && uri.path == "/wsl/cb/$pathToken"
        if (!pathOk || code.isNullOrBlank()) {
            writeResponse(client.getOutputStream(), FAIL_HTML)
            return
        }
        // 先把 code 换完（服务线程同步执行），再回浏览器结果，最后关端口。
        // 这样即使 App 在后台，code 也不会因为 UI 协程没跑而放到过期。
        val bound = runCatching { onCode(code) }.getOrDefault(false)
        writeResponse(client.getOutputStream(), if (bound) RECEIVED_HTML else EXCHANGE_FAIL_HTML)
        close()
    }

    private fun parseCode(rawQuery: String?): String? {
        if (rawQuery.isNullOrBlank()) return null
        rawQuery.split('&').forEach { pair ->
            val i = pair.indexOf('=')
            if (i <= 0) return@forEach
            if (pair.substring(0, i) == "code") {
                return runCatching { URLDecoder.decode(pair.substring(i + 1), "UTF-8") }
                    .getOrNull()
                    ?.takeIf { it.isNotBlank() }
            }
        }
        return null
    }

    private fun writeResponse(out: OutputStream, body: String) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val head = "HTTP/1.1 200 OK\r\n" +
            "Content-Type: text/html; charset=utf-8\r\n" +
            "Content-Length: ${bytes.size}\r\n" +
            "Connection: close\r\n" +
            "Cache-Control: no-store\r\n\r\n"
        out.write(head.toByteArray(Charsets.UTF_8))
        out.write(bytes)
        out.flush()
    }

    private companion object {
        private const val RECEIVED_HTML =
            "<!doctype html><html lang=\"zh-CN\"><meta charset=\"utf-8\">" +
                "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">" +
                "<title>授权已收到</title><body style=\"font-family:sans-serif;text-align:center;padding:48px 24px\">" +
                "<h2>授权已收到</h2><p>请返回「四川师大」App 完成绑定。</p></body></html>"

        private const val FAIL_HTML =
            "<!doctype html><html lang=\"zh-CN\"><meta charset=\"utf-8\">" +
                "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">" +
                "<title>绑定未完成</title><body style=\"font-family:sans-serif;text-align:center;padding:48px 24px\">" +
                "<h2>绑定未完成</h2><p>没有收到微信授权码，请回到 App 重试。</p></body></html>"

        private const val EXCHANGE_FAIL_HTML =
            "<!doctype html><html lang=\"zh-CN\"><meta charset=\"utf-8\">" +
                "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">" +
                "<title>绑定未完成</title><body style=\"font-family:sans-serif;text-align:center;padding:48px 24px\">" +
                "<h2>绑定未完成</h2><p>授权码没有换成微生活身份，请回到 App 重新获取二维码。</p></body></html>"
    }
}
