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
import cn.edu.sicnu.scnujw.core.wsl.WslMenuParser
import cn.edu.sicnu.scnujw.core.wsl.WslMenuRepository
import cn.edu.sicnu.scnujw.core.wsl.WslSessionStore
import cn.edu.sicnu.scnujw.ui.common.AdminGate
import cn.edu.sicnu.scnujw.ui.common.RETRY
import cn.edu.sicnu.scnujw.ui.common.ScnuButtonVariant
import cn.edu.sicnu.scnujw.ui.common.ScnuNotice
import cn.edu.sicnu.scnujw.ui.common.ScnuNoticeTone
import cn.edu.sicnu.scnujw.ui.common.ScnuPage
import cn.edu.sicnu.scnujw.ui.common.scnuTopInset
import cn.edu.sicnu.scnujw.ui.common.ScnuPrimaryButton
import cn.edu.sicnu.scnujw.ui.common.ScnuStateView
import cn.edu.sicnu.scnujw.ui.common.WSL_UNBOUND_BIND

private const val TAG = "ScnuJwWsl"

private class Holder {
    var view: WebView? = null
}

/**
 * 服务大厅里的**单个功能入口**（route `wsl/app/{id}`）。
 *
 * 与「网页版大厅」的区别：不注入 localStorage——子应用的身份走 URL query
 * （`tenantCode/userCode/point_url`，它自己会写进自己 origin 的 storage），
 * 所以这里只负责把地址拼对、把 UA 伪装好、把外部 scheme 交出去。
 *
 * 唯一要监听的异常：子应用发现身份不可用会把主框架重定向回 `saas-wap` 的 `/author`，
 * 那条路只能在微信里跑完 —— 此时给页内横幅并让用户回大厅，而不是把授权页摊在脸上。
 *
 * 返回语义：系统返回先 `WebView.goBack()`，到栈底才 `navigateUp()`；页头箭头始终直接退出本页。
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun WslAppScreen(itemId: Int, nav: NavController) {
    val ctx = LocalContext.current
    val rawItem = remember(itemId) { WslMenuRepository.findItem(ctx, itemId) }
    // 2.2.18：分类级门控。`wsl/app/{id}` 是按 id 直开的路由（旧深链、收藏、通知点进来），
    // 列表过滤挡不住它，所以落地时再判一次。判断放在这里而不是路由注册处，
    // 是因为这里拿得到 item 的 categoryName（路由层只有一个 id）。
    val admin = remember(ctx) { runCatching { AdminGate.visible(ctx) }.getOrDefault(false) }
    val blocked = rawItem != null && !WslMenuParser.canOpen(rawItem.categoryName, admin)
    val item = if (blocked) null else rawItem
    var session by remember { mutableStateOf(WslSessionStore.load(ctx)) }
    val target = remember(item, session) {
        val userCode = session?.userCode
        if (item == null || userCode.isNullOrBlank()) null
        else WslMenuParser.launchUrl(item, userCode)
    }
    val holder = remember { Holder() }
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
        }
    }

    ScnuPage(
        title = item?.name ?: "川师微生活",
        subtitle = item?.categoryName,
        onBack = { nav.navigateUp() },
        largeTitle = false,
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(top = scnuTopInset())) {
            when {
                blocked -> CenterState {
                    // 与「已下线」分开说：这一条确实还在，只是还没对普通用户开放。
                    ScnuStateView(
                        title = "这个入口暂未开放",
                        body = "该服务还在完善中，暂时只有测试账号可以用。",
                        actionLabel = "返回服务大厅",
                        onAction = { nav.navigateUp() },
                    )
                }
                item == null -> CenterState {
                    ScnuStateView(
                        title = "该功能已下线",
                        body = "目录里找不到这个入口。",
                        actionLabel = "返回",
                        onAction = { nav.navigateUp() },
                    )
                }

                session == null -> CenterState {
                    ScnuStateView(
                        title = "尚未绑定川师微生活",
                        // 绑定说明与 WslH5Screen 同一段（COPY_TRIM_PLAN A7）：整句引用共享常量
                        body = WSL_UNBOUND_BIND,
                        actionLabel = "微信绑定",
                        onAction = { nav.navigate("wsl/bind") },
                        secondaryLabel = RETRY,
                        onSecondaryAction = { session = WslSessionStore.load(ctx) },
                    )
                }

                target == null -> CenterState {
                    ScnuStateView(
                        title = "入口地址不完整",
                        body = "先回大厅换个入口。",
                        actionLabel = "返回",
                        onAction = { nav.navigateUp() },
                    )
                }

                else -> Column(Modifier.fillMaxSize()) {
                    if (loading) {
                        LinearProgressIndicator(
                            modifier = Modifier.fillMaxWidth().height(2.dp),
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    if (needsRebind) {
                        ScnuNotice(
                            text = "需要重新微信授权",
                            tone = ScnuNoticeTone.Warning,
                            action = {
                                ScnuPrimaryButton(
                                    text = "返回",
                                    onClick = { nav.navigateUp() },
                                    variant = ScnuButtonVariant.Text,
                                )
                            },
                        )
                    }
                    failure?.let {
                        ScnuNotice(
                            text = it,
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
                                    domStorageEnabled = true
                                    databaseEnabled = true
                                    mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                                    setSupportMultipleWindows(false)
                                    userAgentString = WslInjector.WECHAT_UA
                                }
                                CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                                webViewClient = WslAppClient(
                                    onLoading = { loading = it },
                                    onRebind = { needsRebind = true },
                                    onFatal = { failure = it },
                                    onExternal = { url -> openExternal(ctx, url) },
                                )
                                holder.view = this
                                Log.i(TAG, "打开子应用: ${WslMenuParser.hostOf(target) ?: "(unknown)"}")
                                loadUrl(target)
                            }
                        },
                    )
                    }
                }
            }
        }
    }
}

@Composable
private fun CenterState(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { content() }
}

private class WslAppClient(
    private val onLoading: (Boolean) -> Unit,
    private val onRebind: () -> Unit,
    private val onFatal: (String) -> Unit,
    private val onExternal: (String) -> Unit,
) : WebViewClient() {

    override fun shouldOverrideUrlLoading(
        view: WebView,
        request: WebResourceRequest,
    ): Boolean {
        if (!request.isForMainFrame) return false
        return when (request.url.scheme?.lowercase()) {
            "http", "https" -> false
            "javascript", "about", "data", "file" -> true
            else -> {
                onExternal(request.url.toString())
                true
            }
        }
    }

    override fun onPageStarted(view: WebView, url: String, favicon: android.graphics.Bitmap?) {
        super.onPageStarted(view, url, favicon)
        onLoading(true)
    }

    override fun onPageFinished(view: WebView, url: String) {
        super.onPageFinished(view, url)
        onLoading(false)
        // saas-wap / saas-api 已在 Diag.isBlocked 里整域禁抓；其它子应用照常记（已脱敏）
        cn.edu.sicnu.scnujw.core.diag.Diag.captureWebView(view, url)
        if (isSaasAuthRoute(Uri.parse(url))) scheduleRebindCheck(view)
    }

    override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
        super.doUpdateVisitedHistory(view, url, isReload)
        if (isSaasAuthRoute(Uri.parse(url))) scheduleRebindCheck(view)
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

    /** 落定后再判定：此刻仍停在授权/错误页才算真的失效（跳转过程中会短暂经过） */
    private fun scheduleRebindCheck(view: WebView) {
        view.postDelayed({
            val current = view.url ?: return@postDelayed
            if (isSaasAuthRoute(Uri.parse(current))) onRebind()
        }, REBIND_SETTLE_MS)
    }
}
