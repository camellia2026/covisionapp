package cn.edu.sicnu.scnujw.ui.login

import cn.edu.sicnu.scnujw.core.auth.LocalAdminMode
import cn.edu.sicnu.scnujw.core.cloud.CloudSessionStore
import cn.edu.sicnu.scnujw.core.cloud.AccountBinder
import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.Message
import android.webkit.CookieManager
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.navigation.NavController
import cn.edu.sicnu.scnujw.core.auth.AccountIdentity
import cn.edu.sicnu.scnujw.core.auth.AccountIdentityStore
import cn.edu.sicnu.scnujw.core.auth.AuthGuard
import cn.edu.sicnu.scnujw.core.auth.AuthSystem
import cn.edu.sicnu.scnujw.core.auth.CasTicketClient
import cn.edu.sicnu.scnujw.core.jw.ScoreCache
import cn.edu.sicnu.scnujw.core.net.SessionManager
import cn.edu.sicnu.scnujw.core.net.WebViewCookieBridge
import cn.edu.sicnu.scnujw.ui.common.FeedbackGroupPrompt
import cn.edu.sicnu.scnujw.ui.common.LocalScnuTopBarInset
import cn.edu.sicnu.scnujw.ui.common.ScnuButtonVariant
import cn.edu.sicnu.scnujw.ui.common.ScnuNotice
import cn.edu.sicnu.scnujw.ui.common.ScnuNoticeTone
import cn.edu.sicnu.scnujw.ui.common.ScnuPage
import cn.edu.sicnu.scnujw.ui.common.ScnuPrimaryButton
import cn.edu.sicnu.scnujw.ui.common.ScnuStateView
import cn.edu.sicnu.scnujw.ui.common.ScnuTopBarAction
import cn.edu.sicnu.scnujw.ui.common.ScnuTopTextAction
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpace
import cn.edu.sicnu.scnujw.ui.update.UpdateCenter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 内嵌浏览器式统一认证页。
 *
 * 设计取舍（结合本项目必须拿到 CASTGC 才能做静默换票）：
 *  - 不能用 Chrome Custom Tabs / 系统浏览器：Cookie 在浏览器进程里，应用读不到；
 *  - 因此用应用内 WebView，但补齐成熟浏览器的基本能力：地址/标题、进度、回退、
 *    刷新、加载失败面板、桌面模式、超时；不再用 `loadData` 覆盖错误页。
 *  - 不再改写任何 URL（旧实现把 http 升级成 https 会丢掉 POST/一次性 ticket）；
 *    明文由 network_security_config 逐域放行。
 *  - CAS 移动主题的布局塌陷用一段幂等的 CSSOM 修补 + MutationObserver 兜住，
 *    只在页面确实空白时提示，不把修补当成登录前提。
 */
private const val TIMEOUT_MS = 90_000L
private const val MOBILE_UA_FALLBACK =
    "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) " +
        "Chrome/120.0 Mobile Safari/537.36"
private const val DESKTOP_UA =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) " +
        "Chrome/120.0.0.0 Safari/537.36"

/**
 * 加载失败的两种来源：页面没打开（网络/服务器）与验证后没建立登录。
 * 后者不是「页面错误」，标题与文案要分开，重试都叫「重新验证」。
 */
private enum class PageErrorKind { Load, Verify }

private data class PageError(
    val url: String,
    // WebView 的英文错误描述：只给 loadErrorCopy 做关键词匹配，不上屏。
    // 验证类失败（Verify）不填——标题由 kind 决定，正文是固定句，不再重复一份「登录没有完成」。
    val message: String = "",
    val code: Int = 0,
    val kind: PageErrorKind = PageErrorKind.Load,
)

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun AuthWebViewScreen(
    nav: NavController,
    systemName: String,
    mode: String,
    ret: String,
) {
    val ctx = LocalContext.current
    val system = remember(systemName) { AuthSystem.of(systemName) }
    val startUrl = remember(system) { CasTicketClient.loginUrl(system) }

    var webView by remember { mutableStateOf<WebView?>(null) }
    var currentUrl by remember { mutableStateOf(startUrl) }
    var desktopMode by remember { mutableStateOf(false) }
    var progress by remember { mutableIntStateOf(100) }
    var error by remember { mutableStateOf<PageError?>(null) }
    var blank by remember { mutableStateOf(false) }
    var timedOut by remember { mutableStateOf(false) }
    var done by remember { mutableStateOf(false) }
    var timeoutTick by remember { mutableIntStateOf(0) }
    // 页面加载中标志：超时只衡量「页面加载」，不衡量用户在页面上的操作时长。
    // MFA/短信验证码页天然要等短信、输验证码（常超过 90 秒），
    // 旧实现按整段登录计时并在超时后弹全屏 Dialog，把页面盖住导致点不到「登录」。
    var pageLoading by remember { mutableStateOf(false) }

    val scope = rememberCoroutineScope()
    // WebView 底色跟随主题，避免深色主题下工具栏与白色内容区之间闪白块
    val pageBackground = MaterialTheme.colorScheme.surface.toArgb()
    val mobileUa = remember {
        android.webkit.WebSettings.getDefaultUserAgent(ctx)
            .replace("; wv", "").replace(" Version/4.0", "")
            .ifBlank { MOBILE_UA_FALLBACK }
    }

    fun ua(): String = if (desktopMode) DESKTOP_UA else mobileUa

    fun reloadWithMode(desktop: Boolean) {
        desktopMode = desktop
        webView?.let {
            it.settings.userAgentString = ua()
            it.reload()
        }
        // 重载后要允许重新走「落地 → 复验」
        done = false
        error = null
        blank = false
        timeoutTick++
    }

    /** 落地：导出 Cookie → 复验 → 回目标页 */
    fun handleLanding(url: String) {
        if (done || !landed(system, url)) return
        done = true
        timedOut = false
        if (system == AuthSystem.ZF) {
            SID_PAT.find(url)?.let { SessionManager.onLoginSuccess(it.groupValues[1]) }
        }
        scope.launch {
            val export = withContext(Dispatchers.IO) { WebViewCookieBridge.exportAfterLogin(ctx) }
            android.util.Log.i(
                "ScnuJwAuth",
                "落地 ${system.name}；回灌 ${export.imported} 条 CASTGC=${export.castgcFound} FP=${export.fingerprintFound}",
            )
            val ok = withContext(Dispatchers.IO) { AuthGuard.verifyAfterLogin(system) }
            if (ok) {
                // 落地后回发起页（2.2.2 的栈语义 + 2.2.18 的顺序修正）。
                //
                // 目标：从「我的 → 全部功能 → 空闲教室」点「去验证」时，验证完要回到那一串，
                // 而不是被压平成 [home, ret]。所以栈里有 home 就不清栈，只把认证页弹掉。
                //
                // 2.2.18 修：**先判、再动**。原来这里是「若没有 home 就先 navigate 进来，
                // 然后无条件 popBackStack()」——冷启动时那一下弹掉的正是刚进来的 home，
                // 留下空返回栈：整页白屏、底栏消失、按返回直接退出应用。
                // 判据与四分支见 `LandingNav.kt`（那里有完整的事故说明，单测也锁在那边）。
                val hasHome = nav.currentBackStack.value.any {
                    it.destination.route?.startsWith("home") == true
                }
                when (val plan = landingDestination(hasHome, ret) { target ->
                    nav.currentBackStack.value.any {
                        it.destination.route?.startsWith(target) == true
                    }
                }) {
                    Landing.SeedHome -> nav.navigate("home") {
                        popUpTo(nav.graph.id) { inclusive = false }
                        launchSingleTop = true
                    }
                    Landing.PopAuth -> nav.popBackStack()
                    is Landing.PopTo -> nav.popBackStack(plan.route, inclusive = false)
                    is Landing.Navigate -> nav.navigate(plan.route) { launchSingleTop = true }
                }
                // 更新检查限定已登录设备：首次登录完成时补一次（启动时因未登录被跳过）。
                // 直接在主线程调用：网络在 UpdateManager 内部切 IO，弹窗状态也在主线程写。
                UpdateCenter.checkNow(ctx)
                // 2.2.13：把这次教务登录换成「云账号已关联学号」。
                //
                // 放在导航之后、且完全独立于上面的分支 —— 它失败不该影响任何界面状态。
                // 内部会先判断「值不值得换票」，所以没登录云账号、已关联过、
                // 或者是管理员本地模式时，这里连一次网络请求都不会发。
                bindStudentQuietly(ctx, system)
                // 首次安装：登录落地后延迟片刻再拉起反馈群，避免和页面跳转抢前台；
                // 升级用户已在 UpdateHost 启动时标记为已处理，这里不会触发。
                delay(1_500)
                FeedbackGroupPrompt.maybeOpenAfterLogin(ctx)
            } else {
                error = PageError(
                    url = url,
                    kind = PageErrorKind.Verify,
                )
            }
        }
    }

    DisposableEffect(system) {
        AuthGuard.onInteractiveStarted(system)
        // 把已保存的 CAS 票据推给 WebView：有 TGT+指纹时可免账密直接换票
        WebViewCookieBridge.pushCasCookies()
        onDispose {
            AuthGuard.onInteractiveFinished(system)
            webView?.stopLoading()
            webView?.loadUrl("about:blank")
            webView?.destroy()
            webView = null
        }
    }

    LaunchedEffect(timeoutTick) {
        timedOut = false
        // 页面已加载完成时不计时：MFA 等页面需要用户慢慢操作
        if (!pageLoading) return@LaunchedEffect
        delay(TIMEOUT_MS)
        if (pageLoading && !done) timedOut = true
    }

    BackHandler {
        when {
            webView?.canGoBack() == true -> webView?.goBack()
            else -> nav.navigateUp()
        }
    }

    ScnuPage(
        title = authPageTitle(system, mode),
        onBack = {
            if (webView?.canGoBack() == true) webView?.goBack() else nav.navigateUp()
        },
        largeTitle = false,
        actions = {
            ScnuTopTextAction(
                text = if (desktopMode) "手机版" else "电脑版",
                onClick = { reloadWithMode(!desktopMode) },
            )
            ScnuTopBarAction(
                icon = Icons.Filled.Refresh,
                contentDescription = "刷新",
                onClick = { webView?.reload() },
            )
        },
    ) { padding ->
        // ScnuPage 的顶栏是浮层且 contentPadding.top=0；这里必须自己让出顶栏高度，
        // 否则 WebView 的首屏（语言切换/登录卡顶部）会被顶栏盖住。
        Column(
            Modifier
                .fillMaxSize()
                .padding(top = LocalScnuTopBarInset.current)
                .padding(padding),
        ) {
            // 进度：真实加载进度，确定式 2dp 细条（Accent），不写百分比文字
            if (progress in 1..99) {
                LinearProgressIndicator(
                    progress = { progress / 100f },
                    modifier = Modifier.fillMaxWidth().height(2.dp),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                )
            }

            // 非阻塞提示条：只在「页面加载慢/空白」时提示，绝不盖住 WebView。
            // MFA 页需要用户等短信、输验证码，全屏 Dialog 会让人点不到页内按钮。
            if (timedOut || blank) {
                ScnuNotice(
                    text = if (blank) {
                        "页面内容没有显示出来。"
                    } else {
                        "页面加载超时，请检查网络后重试。"
                    },
                    tone = ScnuNoticeTone.Warning,
                    modifier = Modifier.padding(
                        start = ScnuSpace.m,
                        end = ScnuSpace.s,
                        top = ScnuSpace.xs,
                    ),
                    action = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            ScnuPrimaryButton(
                                text = "重试",
                                onClick = {
                                    timedOut = false
                                    blank = false
                                    timeoutTick++
                                    webView?.reload()
                                },
                                variant = ScnuButtonVariant.Text,
                            )
                            IconButton(
                                onClick = { timedOut = false; blank = false },
                                modifier = Modifier.size(32.dp),
                            ) {
                                Icon(
                                    Icons.Filled.Close,
                                    contentDescription = "忽略提示",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    },
                )
            }

            // 进度条只在加载中出现，出现时会把 WebView 推出屏幕底部。
            Box(Modifier.weight(1f).fillMaxWidth()) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { c ->
                        WebView(c).apply {
                            if (cn.edu.sicnu.scnujw.BuildConfig.DEBUG)
                                WebView.setWebContentsDebuggingEnabled(true)
                            with(settings) {
                                userAgentString = ua()
                                javaScriptEnabled = true
                                domStorageEnabled = true
                                databaseEnabled = true
                                mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                                useWideViewPort = true
                                loadWithOverviewMode = true
                                builtInZoomControls = false
                                displayZoomControls = false
                                setSupportMultipleWindows(false)
                            }
                            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                            setBackgroundColor(pageBackground)

                            webChromeClient = object : WebChromeClient() {
                                override fun onProgressChanged(v: WebView, newProgress: Int) {
                                    progress = newProgress
                                }

                                override fun onCreateWindow(
                                    v: WebView,
                                    isDialog: Boolean,
                                    isUserGesture: Boolean,
                                    resultMsg: Message,
                                ): Boolean {
                                    // 同窗口打开，避免弹窗被吞或产生多个 WebView
                                    (resultMsg.obj as? WebView.WebViewTransport)?.let { transport ->
                                        transport.webView = v
                                        resultMsg.sendToTarget()
                                    }
                                    return true
                                }

                                override fun onConsoleMessage(m: android.webkit.ConsoleMessage): Boolean {
                                    android.util.Log.d("ScnuJwAuth", "[${m.messageLevel()}] ${m.message()}")
                                    return true
                                }
                            }

                            webViewClient = object : WebViewClient() {
                                private var retriedUrl: String? = null

                                override fun onPageStarted(
                                    v: WebView,
                                    url: String,
                                    favicon: android.graphics.Bitmap?,
                                ) {
                                    super.onPageStarted(v, url, favicon)
                                    currentUrl = url
                                    if (url.startsWith("http")) {
                                        error = null
                                        blank = false
                                        pageLoading = true
                                        timeoutTick++
                                    }
                                }

                                override fun onPageFinished(v: WebView, url: String) {
                                    super.onPageFinished(v, url)
                                    cn.edu.sicnu.scnujw.core.diag.Diag.captureWebView(v, url)
                                    currentUrl = url
                                    pageLoading = false
                                    captureAccount(ctx, url)
                                    if (url.startsWith("http")) {
                                        applyLayoutFix(v)
                                        // 空白看门狗：DOM 有文字或有可见表单才算渲染成功
                                        v.postDelayed({
                                            v.evaluateJavascript(BLANK_PROBE) { raw ->
                                                val json = raw?.trim()?.removeSurrounding("\"")
                                                    ?.replace("\\\"", "\"") ?: ""
                                                val textLen = Regex("\"textLen\":(\\d+)")
                                                    .find(json)?.groupValues?.get(1)?.toIntOrNull() ?: 99
                                                val visible = json.contains("\"visible\":true")
                                                blank = textLen < 10 && !visible
                                            }
                                        }, 1800)
                                    }
                                    if (url.startsWith("http")) handleLanding(url)
                                }

                                override fun onReceivedError(
                                    v: WebView,
                                    request: WebResourceRequest,
                                    err: WebResourceError,
                                ) {
                                    super.onReceivedError(v, request, err)
                                    if (!request.isForMainFrame) return
                                    val url = request.url.toString()
                                    val desc = err.description?.toString() ?: "网络错误"
                                    android.util.Log.w(
                                        "ScnuJwAuth",
                                        "加载失败 ${hostOf(url)}: $desc (${err.errorCode})",
                                    )
                                    // 一次性 ticket 不重放；只对入口页自动重试一次
                                    val isTicket = url.contains("ticket=", ignoreCase = true)
                                    if (!isTicket && retriedUrl != url && url.startsWith("http")) {
                                        retriedUrl = url
                                        v.postDelayed({ v.loadUrl(url) }, 1200)
                                        return
                                    }
                                    error = PageError(url, desc, err.errorCode)
                                    pageLoading = false
                                    progress = 100
                                }

                                override fun onReceivedHttpError(
                                    v: WebView,
                                    request: WebResourceRequest,
                                    resp: WebResourceResponse,
                                ) {
                                    super.onReceivedHttpError(v, request, resp)
                                    if (!request.isForMainFrame) return
                                    if (resp.statusCode >= 400) {
                                        error = PageError(
                                            request.url.toString(),
                                            "服务器返回 HTTP ${resp.statusCode}",
                                            resp.statusCode,
                                        )
                                    }
                                }

                                override fun onReceivedSslError(
                                    v: WebView,
                                    handler: SslErrorHandler,
                                    e: android.net.http.SslError,
                                ) {
                                    handler.cancel()
                                    error = PageError(e.url ?: currentUrl, "证书校验失败：${e.primaryError}")
                                }

                                override fun doUpdateVisitedHistory(
                                    v: WebView,
                                    url: String?,
                                    isReload: Boolean,
                                ) {
                                    super.doUpdateVisitedHistory(v, url, isReload)
                                    if (!url.isNullOrBlank()) currentUrl = url
                                    if (!url.isNullOrBlank()) captureAccount(ctx, url)
                                }

                                override fun shouldOverrideUrlLoading(
                                    v: WebView,
                                    request: WebResourceRequest,
                                ): Boolean {
                                    // 不改写 URL：http→https 的改写会丢 POST / 一次性 ticket
                                    val url = request.url
                                    return when (url.scheme) {
                                        "http", "https" -> false
                                        else -> {
                                            runCatching {
                                                ctx.startActivity(Intent(Intent.ACTION_VIEW, url))
                                            }
                                            true
                                        }
                                    }
                                }
                            }
                            loadUrl(startUrl)
                            webView = this
                        }
                    },
                    update = { wv ->
                        if (wv.settings.userAgentString != ua()) wv.settings.userAgentString = ua()
                    },
                )

                // 失败用 Dialog：Compose 覆盖层画在 AndroidView 之上时触摸仍会被 WebView 吃掉
                error?.let { e ->
                    ErrorPanel(
                        error = e,
                        onRetry = {
                            error = null
                            blank = false
                            // 关键：复位 done，否则「登录后复验失败」的重试只会重载页面、
                            // 不会重跑 verifyAfterLogin，按钮形同失效
                            done = false
                            // ticket 已一次性：重试要回入口页重新换新票
                            val target = if (e.url.contains("ticket=", true)) startUrl else e.url
                            webView?.loadUrl(target)
                            timeoutTick++
                        },
                        onClose = { nav.navigateUp() },
                    )
                }
            }
        }
    }
}

/**
 * 尽力把学号关联到云账号（2.2.13）。
 *
 * 刻意不返回任何东西、不写 UI 状态：关联失败是常态（没登云账号、已关联、
 * 学号被别人绑走、学工要二次验证……），任何一种都不该让用户看到报错。
 * 唯一可见的结果是「我的 → 账号」里那行从「未关联」变成「已关联 · 学号」。
 */
private suspend fun bindStudentQuietly(
    ctx: android.content.Context,
    system: AuthSystem,
) {
    val snap = runCatching { CloudSessionStore.load(ctx) }.getOrNull() ?: return
    val session = snap.session ?: return
    runCatching {
        AccountBinder.tryBind(
            ctx = ctx,
            session = session,
            justLoggedInSystem = system.name,
            localAdminMode = LocalAdminMode.isOn(ctx),
        )
    }.onFailure { android.util.Log.i("ScnuJwAuth", "学号关联跳过：${it.javaClass.simpleName}") }
}

@Composable
private fun ErrorPanel(
    error: PageError,
    onRetry: () -> Unit,
    onClose: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val verifyFailed = error.kind == PageErrorKind.Verify
    // 必须用 Dialog：Compose 覆盖层画在 AndroidView 之上时，触摸仍会被 WebView 吃掉。
    // 点遮罩不关闭，避免误触退出登录页；只能点「返回」。
    Dialog(
        onDismissRequest = { },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            Modifier.fillMaxSize().background(cs.surface.copy(alpha = 0.97f)),
            contentAlignment = Alignment.Center,
        ) {
            ScnuStateView(
                title = if (verifyFailed) "登录没有完成" else "页面没有打开",
                body = if (verifyFailed) {
                    "验证后没能进入系统，请重新验证一次。"
                } else {
                    loadErrorCopy(error.message, error.code)
                },
                isError = true,
                actionLabel = "重新验证",
                onAction = onRetry,
                secondaryLabel = "返回",
                onSecondaryAction = onClose,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

private fun landed(system: AuthSystem, url: String): Boolean {
    val u = Uri.parse(url)
    return when (system) {
        AuthSystem.ZF -> SID_PAT.containsMatchIn(url)
        AuthSystem.JWCXK -> u.host == "jwcxk.sicnu.edu.cn" && u.path == "/student/home"
        AuthSystem.ZHGX -> u.host == "zhxg.sicnu.edu.cn" &&
            u.path?.startsWith("/edu/") == true && u.path?.startsWith("/edu/api/") != true
    }
}

private fun hostOf(url: String): String =
    runCatching { Uri.parse(url).host ?: url }.getOrDefault(url)

private val SID_PAT = Regex("[Ii]ndex\\.aspx\\?sid=([0-9A-Fa-f]+)")
private val XID_PAT = Regex("[?&]xid=(\\d+)")

/**
 * 正方落地链经过 `/pjtj.ashx?...&xid=学号`，在这里捕获学号。
 * 数据缓存按学号归属（单账号单配置）：同学号复用，换号才清空。
 */
private fun captureAccount(ctx: android.content.Context, url: String) {
    XID_PAT.find(url)?.let { m ->
        val code = m.groupValues[1]
        AccountIdentityStore.save(ctx, AccountIdentity(code, "", "zf", System.currentTimeMillis()))
        ScoreCache.onAccountKnown(ctx, code)
    }
}

/**
 * 幂等布局修补：只解裁剪，不重排页面。
 * CAS 移动主题实测：容器高度 0 / overflow:auto 把表单卡片裁出视口；
 * 信任设备弹窗也会被同样裁剪。MutationObserver 兜住异步弹出的节点。
 */
private const val LAYOUT_FIX_JS = """
(function(){
  if (window.__scnuUnclip) { try { window.__scnuUnclip(); } catch(e){} return 'again'; }
  function unclip(el){
    if(!el || !el.style) return;
    el.style.setProperty('overflow','visible','important');
    el.style.setProperty('height','auto','important');
    el.style.setProperty('max-height','none','important');
  }
  function apply(){
    document.querySelectorAll('.mobile-page-center-box,.mobile-page-content-box,.common-mobile-page-content-box')
      .forEach(unclip);
    var wb=document.querySelector('.mobile-page-white-box');
    if(wb){
      var s=wb.style;
      s.setProperty('position','fixed','important');
      s.setProperty('top','64px','important');
      s.setProperty('left','50%','important');
      s.setProperty('transform','translateX(-50%)','important');
      s.setProperty('width','calc(100% - 24px)','important');
      s.setProperty('max-height','calc(100% - 80px)','important');
      s.setProperty('overflow-y','auto','important');
      s.setProperty('z-index','50','important');
      s.setProperty('background','#ffffff','important');
    }
    // 可信设备弹窗：页面样式用 height:100vh；实测本 WebView 里 innerHeight=789 而 100vh 解析为 0，
    // 弹窗会塌成 0 高度（MFA 验证码通过后弹不出来，用户以为「点登录没反应」）。
    // 用 inset:0 钉满视口并放开 PC 端 min-width，内容交给页面自己的 flex 居中。
    document.querySelectorAll('.trust-device-modal').forEach(function(el){
      var m=el.style;
      m.setProperty('position','fixed','important');
      m.setProperty('top','0','important');
      m.setProperty('left','0','important');
      m.setProperty('right','0','important');
      m.setProperty('bottom','0','important');
      m.setProperty('width','auto','important');
      m.setProperty('height','auto','important');
      m.setProperty('min-width','0','important');
      m.setProperty('max-height','none','important');
      m.setProperty('overflow','visible','important');
      m.setProperty('z-index','9999','important');
      var mc=el.querySelector('.trust-device-content');
      if(mc){
        mc.style.setProperty('width','calc(100% - 32px)','important');
        mc.style.setProperty('max-width','428px','important');
      }
    });
    // Bootstrap 弹窗：只解除 PC 端宽度限制，位置仍由页面自己的布局决定
    document.querySelectorAll('.modal.show').forEach(function(el){
      el.style.setProperty('min-width','0','important');
    });
  }
  window.__scnuUnclip=apply;
  apply();
  try{
    new MutationObserver(function(){ apply(); }).observe(document.documentElement,{
      childList:true, subtree:true, attributes:true, attributeFilter:['style','class']
    });
  }catch(e){}
  return 'installed';
})()
"""

private const val BLANK_PROBE = """
(function(){
  var t = document.body ? document.body.innerText.trim() : '';
  var visible = false;
  var nodes = document.querySelectorAll('form,input,button,select,textarea,.mobile-page-white-box');
  for (var i=0;i<nodes.length;i++){
    var r = nodes[i].getBoundingClientRect();
    if (r.width > 10 && r.height > 10 && r.bottom > 0 && r.top < window.innerHeight) { visible = true; break; }
  }
  return JSON.stringify({textLen:t.length, visible:visible});
})()
"""

private fun applyLayoutFix(view: WebView) {
    view.evaluateJavascript(LAYOUT_FIX_JS) { r ->
        android.util.Log.i("ScnuJwAuth", "布局修补 $r")
    }
}
