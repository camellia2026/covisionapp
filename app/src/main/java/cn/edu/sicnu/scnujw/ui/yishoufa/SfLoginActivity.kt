package cn.edu.sicnu.scnujw.ui.yishoufa

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.util.TypedValue
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceError
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import cn.edu.sicnu.scnujw.BuildConfig
import cn.edu.sicnu.scnujw.core.yishoufa.YishoufaProtocol

/**
 * 顺丰 MIMP 官方登录页（独立 Activity）。
 *
 * 不在 Compose `ModalBottomSheet` 里放 WebView：该组合在本机 WebView 白屏，
 * 改成独立 Activity 后官方登录页能正常渲染。登录成功后读 MIMP 会话 Cookie 回传。
 */
class SfLoginActivity : Activity() {

    companion object {
        const val EXTRA_COOKIE = "yishoufa_cookie"
        private const val TAG = "SfLoginActivity"
    }

    private lateinit var webView: WebView
    private val handler = Handler(Looper.getMainLooper())
    private var delivered = false

    private val pollCookie = object : Runnable {
        override fun run() {
            checkCookie()
            if (!delivered) handler.postDelayed(this, 1_000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = true
            isAppearanceLightNavigationBars = true
        }
        val cookieManager = CookieManager.getInstance().apply { setAcceptCookie(true) }
        clearMimpCookies(cookieManager)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.WHITE)
        }
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(16), dp(10), dp(8), dp(10))
            setBackgroundColor(Color.WHITE)
        }
        val title = TextView(this).apply {
            text = "顺丰登录"
            setTextColor(Color.BLACK)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
        }
        val close = Button(this).apply {
            text = "关闭"
            setOnClickListener { finish() }
        }
        bar.addView(title, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        bar.addView(close, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        webView = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.databaseEnabled = true
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            settings.setSupportMultipleWindows(false)
            settings.userAgentString = WebSettings.getDefaultUserAgent(this@SfLoginActivity)
            cookieManager.setAcceptThirdPartyCookies(this, true)
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView, url: String) {
                    if (BuildConfig.DEBUG) Log.i(TAG, "finished $url")
                    checkCookie()
                }

                override fun onReceivedError(
                    view: WebView,
                    request: WebResourceRequest,
                    error: WebResourceError,
                ) {
                    if (request.isForMainFrame && BuildConfig.DEBUG) {
                        Log.w(TAG, "load error ${error.description}")
                    }
                }
            }
            webChromeClient = object : WebChromeClient() {
                override fun onConsoleMessage(message: android.webkit.ConsoleMessage): Boolean {
                    if (BuildConfig.DEBUG) Log.d(TAG, "console: ${message.message()}")
                    return true
                }
            }
            loadUrl("${YishoufaProtocol.MIMP_BASE}/login")
        }

        root.addView(bar)
        root.addView(webView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(0, bars.top, 0, bars.bottom)
            insets
        }
        setContentView(root)
        handler.post(pollCookie)
    }

    private fun checkCookie() {
        if (delivered) return
        val cookie = CookieManager.getInstance().getCookie(YishoufaProtocol.MIMP_BASE) ?: return
        if (!YishoufaProtocol.hasSessionCookie(cookie)) return
        delivered = true
        CookieManager.getInstance().flush()
        if (BuildConfig.DEBUG) Log.i(TAG, "MIMP session cookie captured")
        setResult(
            RESULT_OK,
            Intent().putExtra(EXTRA_COOKIE, cookie),
        )
        finish()
    }

    /**
     * 进登录页前清掉旧 MIMP Cookie。
     *
     * 否则 WebView 里残留的 sessionId 会让 [checkCookie] 立刻判定「已登录」并 finish，
     * 但服务端会话已失效（100111），用户会被卡在登录页/身份码页之间反复弹。
     */
    private fun clearMimpCookies(cookieManager: CookieManager) {
        val base = YishoufaProtocol.MIMP_BASE
        val urls = listOf(base, "$base/login")
        var cleared = false
        for (url in urls) {
            val existing = cookieManager.getCookie(url).orEmpty()
            if (existing.isBlank()) continue
            for (part in existing.split(';')) {
                val name = part.substringBefore('=').trim()
                if (name.isEmpty()) continue
                cookieManager.setCookie(url, "$name=; Max-Age=0; Path=/")
                cookieManager.setCookie(url, "$name=; Max-Age=0; Path=/; Domain=.sf-express.com")
                cleared = true
            }
        }
        if (cleared) {
            cookieManager.flush()
            if (BuildConfig.DEBUG) Log.i(TAG, "cleared stale MIMP cookies")
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (::webView.isInitialized && webView.canGoBack()) {
            webView.goBack()
        } else {
            super.onBackPressed()
        }
    }

    override fun onDestroy() {
        handler.removeCallbacks(pollCookie)
        if (::webView.isInitialized) {
            webView.stopLoading()
            webView.destroy()
        }
        super.onDestroy()
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()
}
