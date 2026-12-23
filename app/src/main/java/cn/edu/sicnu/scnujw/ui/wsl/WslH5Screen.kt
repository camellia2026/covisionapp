package cn.edu.sicnu.scnujw.ui.wsl

import android.annotation.SuppressLint
import android.net.Uri
import android.util.Log
import android.webkit.CookieManager
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.navigation.NavController
import cn.edu.sicnu.scnujw.core.wsl.WslInjector
import cn.edu.sicnu.scnujw.core.wsl.WslSession
import cn.edu.sicnu.scnujw.core.wsl.WslSessionStore
import cn.edu.sicnu.scnujw.ui.common.RETRY
import cn.edu.sicnu.scnujw.ui.common.ScnuButtonVariant
import cn.edu.sicnu.scnujw.ui.common.ScnuNotice
import cn.edu.sicnu.scnujw.ui.common.ScnuNoticeTone
import cn.edu.sicnu.scnujw.ui.common.ScnuPage
import cn.edu.sicnu.scnujw.ui.common.ScnuPrimaryButton
import cn.edu.sicnu.scnujw.ui.common.ScnuStateView
import cn.edu.sicnu.scnujw.ui.common.scnuTopInset
import cn.edu.sicnu.scnujw.ui.common.WSL_UNBOUND_BIND

private const val TAG = "ScnuJwWsl"

private fun isHome(uri: Uri): Boolean =
    WslInjector.HOME_HOST.equals(uri.host, ignoreCase = true)

/** WebView 在 Compose 里的存活期由 [DisposableEffect] 管，跨重组只留一份引用 */
private class WvHolder {
    var view: WebView? = null
    var client: WslClient? = null
}

/**
 * 川师微生活（青橄榄 SaaS）内嵌页。
 *
 * 与会话无关的普通 WebView 打不开它：该前端没有 cookie / Bearer，身份全靠 localStorage 的
 * `tenantCode/userCode/userInfo/account_type/ding`，且 UA 必须含 `MicroMessenger`。
 * 因此这里做三件事：伪装微信 UA → 在同源文档里写入这 5 个 key → 回首页。
 * 注入时机是首页 `onPageFinished`（此时 SPA 已跑完一轮，可能已被踢去授权页）；
 * 注入前拦住任何把主框架带离 `saas-wap` 的跳转，避免 WebView 掉进只能在微信里完成的 OAuth。
 *
 * 逆向依据与接口清单见工作区 `scnu-wsl/HANDOFF.md`、`scnu-wsl/API.md`。
 *
 * 返回语义：系统返回先 `WebView.goBack()`，到栈底才 `navigateUp()`；页头箭头始终直接退出本页。
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun WslH5Screen(nav: NavController) {
    val ctx = LocalContext.current
    var session by remember { mutableStateOf(WslSessionStore.load(ctx)) }
    val holder = remember { WvHolder() }
    var loading by remember { mutableStateOf(true) }
    var needsRebind by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<String?>(null) }
    val pageBackground = MaterialTheme.colorScheme.surface.toArgb()

    BackHandler {
        val wv = holder.view
        if (wv != null && wv.canGoBack()) wv.goBack() else nav.navigateUp()
    }

    DisposableEffect(Unit) {
        onDispose {
            holder.view?.apply {
                stopLoading()
                destroy()
            }
            holder.view = null
            holder.client = null
        }
    }

    ScnuPage(
        title = "川师微生活",
        subtitle = "后勤服务大厅",
        onBack = { nav.navigateUp() },
        largeTitle = false,
    ) { padding ->
        // 顶栏是浮层（landing 页 `largeTitle = false` 也是浮层），内容要自己让位。
        // 少了这一句，WebView 从 y=0 开始，页头被顶栏的渐隐/模糊压住 ——
        // 同一天写成的 `WslAppScreen.kt` 有这个 padding，这里漏了（2.2.18 补齐）。
        Column(Modifier.fillMaxSize().padding(padding).padding(top = scnuTopInset())) {
            val s = session
            if (s == null) {
                // 凭据不在手边时不放 WebView：裸 WebView 会把用户扔到只能在微信里完成的授权页
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    ScnuStateView(
                        title = "尚未绑定川师微生活",
                        // 绑定说明与 WslAppScreen 同段（COPY_TRIM_PLAN A7）：整句走共享常量
                        body = WSL_UNBOUND_BIND,
                        actionLabel = "微信绑定",
                        onAction = { nav.navigate("wsl/bind") },
                        secondaryLabel = RETRY,
                        onSecondaryAction = { session = WslSessionStore.load(ctx) },
                    )
                }
            } else {
                Column(Modifier.fillMaxSize()) {
                    if (loading) {
                        LinearProgressIndicator(
                            modifier = Modifier.fillMaxWidth().height(2.dp),
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    if (needsRebind) {
                        ScnuNotice(
                            text = "微生活登录已失效",
                            tone = ScnuNoticeTone.Warning,
                            action = {
                                ScnuPrimaryButton(
                                    text = RETRY,
                                    onClick = {
                                        needsRebind = false
                                        holder.client?.reinject(holder.view)
                                    },
                                    variant = ScnuButtonVariant.Text,
                                )
                            },
                        )
                    }
                    if (failure != null) {
                        ScnuNotice(
                            text = failure.orEmpty(),
                            tone = ScnuNoticeTone.Error,
                            action = {
                                ScnuPrimaryButton(
                                    text = RETRY,
                                    onClick = {
                                        failure = null
                                        holder.view?.reload()
                                    },
                                    variant = ScnuButtonVariant.Text,
                                )
                            },
                        )
                    }
                    // 上面可能有进度条 / 重绑提示 / 失败提示：WebView 必须吃掉剩余高度，
                    // fillMaxSize 会把这些兄弟节点的高度再叠一遍，内容顶出屏幕底部。
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        AndroidView(
                            modifier = Modifier.fillMaxSize(),
                        factory = { viewCtx ->
                            WebView(viewCtx).apply {
                                setBackgroundColor(pageBackground)
                                if (cn.edu.sicnu.scnujw.BuildConfig.DEBUG) {
                                    WebView.setWebContentsDebuggingEnabled(true)
                                }
                                settings.apply {
                                    javaScriptEnabled = true
                                    domStorageEnabled = true      // localStorage 是唯一会话载体
                                    databaseEnabled = true
                                    // 子应用里仍有 http 资源与 http 子站，与认证页同策略
                                    mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                                    // 微信 H5 常用 target=_blank：同窗打开，免得弹出一堆空窗口
                                    setSupportMultipleWindows(false)
                                    userAgentString = WslInjector.WECHAT_UA
                                }
                                CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                                val client = WslClient(
                                    session = s,
                                    onLoading = { loading = it },
                                    onRebind = { needsRebind = true },
                                    onFatal = { failure = it },
                                    onExternal = { url -> openExternal(ctx, url) },
                                )
                                webViewClient = client
                                holder.view = this
                                holder.client = client
                                loadUrl(WslInjector.HOME_URL)
                            }
                        },
                    )
                    }
                }
            }
        }
    }
}

private class WslClient(
    private val session: WslSession,
    private val onLoading: (Boolean) -> Unit,
    private val onRebind: () -> Unit,
    private val onFatal: (String) -> Unit,
    private val onExternal: (String) -> Unit,
) : WebViewClient() {

    /** 只注入一次；页面被 SPA 重写 URL 不会重置它（重写不产生新的 WebViewClient） */
    private var injected = false

    /** 「重试」：把凭据重新写一遍再回首页（失效时前端可能已经自己删掉了 userCode） */
    fun reinject(view: WebView?) {
        injected = false
        view?.loadUrl(WslInjector.HOME_URL)
    }

    override fun shouldOverrideUrlLoading(
        view: WebView,
        request: WebResourceRequest,
    ): Boolean {
        if (!request.isForMainFrame) return false
        val uri = request.url
        when (uri.scheme?.lowercase()) {
            "http", "https" -> Unit
            // 页内脚本/数据页不是导航，直接吞掉
            "javascript", "about", "data", "file" -> return true
            else -> {
                onExternal(uri.toString())
                return true
            }
        }
        // 注入前：任何把主框架带离 saas-wap 的跳转都是授权/错误分支（本 WebView 走不通），
        // 就地注入再回首页。
        if (!injected && !isHome(uri)) {
            Log.i(TAG, "注入前拦截外部导航: ${uri.scheme}://${uri.host}${uri.path}")
            inject(view)
            return true
        }
        return false
    }

    override fun onPageStarted(view: WebView, url: String, favicon: android.graphics.Bitmap?) {
        super.onPageStarted(view, url, favicon)
        onLoading(true)
    }

    override fun onPageFinished(view: WebView, url: String) {
        super.onPageFinished(view, url)
        onLoading(false)
        cn.edu.sicnu.scnujw.core.diag.Diag.captureWebView(view, url)
        val uri = Uri.parse(url)
        if (!injected && isHome(uri)) {
            inject(view)
            return
        }
        if (injected && isSaasAuthRoute(uri)) scheduleRebindCheck(view)
    }

    override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
        super.doUpdateVisitedHistory(view, url, isReload)
        // SPA 是 history 路由：被踢回 /author 不触发 onPageFinished，只改历史
        if (injected && isSaasAuthRoute(Uri.parse(url))) scheduleRebindCheck(view)
    }

    /** 落定后再判定：此刻仍停在 /author 或 /error 才算真的失效 */
    private fun scheduleRebindCheck(view: WebView) {
        view.postDelayed({
            val current = view.url ?: return@postDelayed
            if (isSaasAuthRoute(Uri.parse(current))) onRebind()
        }, REBIND_SETTLE_MS)
    }

    override fun onReceivedError(
        view: WebView,
        request: WebResourceRequest,
        error: WebResourceError,
    ) {
        super.onReceivedError(view, request, error)
        if (request.isForMainFrame) {
            onLoading(false)
            onFatal("加载失败：${error.description}")
        }
    }

    private fun inject(view: WebView) {
        if (injected) return
        injected = true
        // 不打印脚本内容（含 openid 与真实姓名）
        Log.i(TAG, "向 ${WslInjector.HOME_HOST} 注入微生活会话")
        view.evaluateJavascript(WslInjector.script(session)) { result ->
            if (result != null && result.contains("ok")) {
                view.evaluateJavascript("location.replace('/')", null)
            } else {
                Log.w(TAG, "注入失败: ${result?.take(80)}")
                onFatal("本地凭据写入失败，可能是内核禁用了 localStorage")
            }
        }
    }
}
