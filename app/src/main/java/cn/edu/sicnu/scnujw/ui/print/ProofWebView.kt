package cn.edu.sicnu.scnujw.ui.print

import android.view.View
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 离线证明预览。HTML 由 [cn.edu.sicnu.scnujw.core.jw.SelfPrintParser.renderOffline] 生成：
 * 脚本已清洗、图片全部内联成 data:，因此这里把 WebView 收紧到「只画静态文档」。
 *
 * 几条不可回退的规则：
 *  - 软件层：PDF 导出走 `capturePicture()`，硬件加速层拿不到 Picture；
 *  - 关 JS / DOM Storage / 数据库 / 文件与内容访问 / 网络加载：离线页不需要，
 *    也避免清洗遗漏时执行任何脚本或外链；不用 baseUrl 去解析相对地址；
 *  - textZoom 固定 100：文书版式按 A4 排版，不能跟着系统字号缩放；
 *  - ready 回调只能通过 postVisualStateCallback 触发，且要过 disposed/attached 护栏：
 *    该 API 要求 WebView 已 attached，返回上一页时 onPageFinished 与销毁存在竞态。
 *
 * 不调 [cn.edu.sicnu.scnujw.core.diag.Diag.captureWebView]：它依赖 JS 且只认 http 的
 * `view.url`；原始 HTML 已由 JwClient 的 HTTP 记录进 Diag。
 */
@Composable
fun ProofWebView(
    html: String,
    baseUrl: String,
    renderToken: Int,
    modifier: Modifier = Modifier,
    onPageReady: (WebView) -> Unit,
    onWebViewChanged: (WebView?) -> Unit,
) {
    // 组合外的残留回调（onPageFinished / 视觉状态 / postDelayed）都先看这个标志
    val disposed = remember { AtomicBoolean(false) }
    var webView by remember { mutableStateOf<WebView?>(null) }
    // 回调随重组更新，但 WebViewClient 只装一次，必须读到最新 lambda
    val ready = rememberUpdatedState(onPageReady)
    val changed = rememberUpdatedState(onWebViewChanged)

    DisposableEffect(Unit) {
        onDispose {
            disposed.set(true)
            webView?.apply {
                // 先换 client 再 destroy：迟到的 onPageFinished 不能再打到已销毁的视图上
                webViewClient = WebViewClient()
                stopLoading()
                destroy()
            }
            webView = null
            changed.value(null)
        }
    }

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            WebView(ctx).apply {
                setLayerType(View.LAYER_TYPE_SOFTWARE, null)
                // WebView 是框架视图，白底不随主题（Compose 侧由宿主的 Surface 负责）
                setBackgroundColor(android.graphics.Color.WHITE)
                settings.apply {
                    javaScriptEnabled = false
                    domStorageEnabled = false
                    databaseEnabled = false
                    allowFileAccess = false
                    allowContentAccess = false
                    allowFileAccessFromFileURLs = false
                    allowUniversalAccessFromFileURLs = false
                    blockNetworkLoads = true
                    cacheMode = WebSettings.LOAD_NO_CACHE
                    mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                    useWideViewPort = true
                    loadWithOverviewMode = true
                    builtInZoomControls = true
                    displayZoomControls = false
                    textZoom = 100
                    setSupportZoom(true)
                    defaultTextEncodingName = "UTF-8"
                }
                webViewClient = object : WebViewClient() {
                    override fun onPageFinished(view: WebView, url: String) {
                        super.onPageFinished(view, url)
                        if (disposed.get() || !view.isAttachedToWindow) return
                        // 这里不截图：只等视觉状态提交后把预览交给上层，导出时机由上层决定。
                        // VisualStateCallback 是抽象类，不能用 lambda，只能写对象表达式。
                        try {
                            view.postVisualStateCallback(
                                0L,
                                object : WebView.VisualStateCallback() {
                                    override fun onComplete(requestId: Long) {
                                        if (!disposed.get() && view.isAttachedToWindow) ready.value(view)
                                    }
                                },
                            )
                        } catch (_: Throwable) {
                            // 个别 ROM 上 postVisualStateCallback 会拒绝 detached 视图，忽略
                        }
                    }
                }
                // 三元组含 renderToken：同 html 重试（token 递增）也要重新触发 ready
                tag = Triple(baseUrl, html, renderToken)
                loadDataWithBaseURL(baseUrl, html, "text/html", "UTF-8", null)
                webView = this
                changed.value(this)
            }
        },
        update = { view ->
            if (view.tag != Triple(baseUrl, html, renderToken)) {
                view.tag = Triple(baseUrl, html, renderToken)
                view.loadDataWithBaseURL(baseUrl, html, "text/html", "UTF-8", null)
            }
        },
    )
}
