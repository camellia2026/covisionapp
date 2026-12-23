package cn.edu.sicnu.scnujw.ui.wsl.apps.libic

import android.annotation.SuppressLint
import android.net.Uri
import android.util.Log
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.navigation.NavController
import cn.edu.sicnu.scnujw.core.diag.Diag
import cn.edu.sicnu.scnujw.core.net.SessionManager
import cn.edu.sicnu.scnujw.core.net.WebViewCookieBridge
import cn.edu.sicnu.scnujw.core.wsl.libic.LibicClient
import cn.edu.sicnu.scnujw.core.wsl.libic.LibicRestoreResult
import cn.edu.sicnu.scnujw.ui.common.ScnuButtonVariant
import cn.edu.sicnu.scnujw.ui.common.ScnuNotice
import cn.edu.sicnu.scnujw.ui.common.ScnuNoticeTone
import cn.edu.sicnu.scnujw.ui.common.ScnuPage
import cn.edu.sicnu.scnujw.ui.common.ScnuPrimaryButton
import cn.edu.sicnu.scnujw.ui.common.scnuTopInset
import cn.edu.sicnu.scnujw.ui.theme.ScnuGeometry
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpace
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 图书馆「统一身份认证」登录（走 authserver）。
 *
 * libic 网页端只提供 CAS 一条路（`loginMode: 2`），而我们 App 已经有 CAS 会话
 * （`CASTGC` + `MULTIFACTOR_BROWSER_FINGERPRINT`）。[LibicClient.casLogin]
 * 会先用这对凭据静默换票；只有服务端 302 到 `reAuthCheck` 时才会进到这个页面，
 * 让用户完成一次多因子（勾「信任此设备」后，之后这台设备就不用再做）。
 *
 * 落地判据（2026-11-07 真机实测）：WebView 落到下面任一形态即认为 CAS 完成——
 *  - 站点根 `https://libic.sicnu.edu.cn`（路径为空或 `/`）：新流程只靠这一跳的
 *    `Set-Cookie: ic-cookie` 建会话，不会经过 mobile.html；
 *  - `mobile.html`；
 *  - `/auth/token`。
 *
 * 完成后把 WebView 的 Cookie 回灌 CookieStore，并在 IO 线程用 `/auth/userInfo`
 * （[LibicClient.restoreSessionResult]）复核：只有 `Alive` 才回图书馆首页；
 * 拿不到会话就留在本页给出可重试提示，不静默返回登录页。
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun LibicCasScreen(
    nav: NavController,
    startUrl: String,
    onDone: () -> Unit,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    // 上一次触发恢复的落地 URL：同一页面只在第一次落地时自动复核，失败后等用户点「重试」；
    // 若 WebView 继续跳到下一个落地形态（站点根 → mobile.html），允许再复核一次。
    var lastLandingUrl by remember { mutableStateOf<String?>(null) }
    var restoring by remember { mutableStateOf(false) }
    var completed by remember { mutableStateOf(false) }
    var restoreError by remember { mutableStateOf<String?>(null) }
    var progress by remember { mutableIntStateOf(0) }
    /** 未命中的落地 URL 只记一次，避免每个子资源都刷一条诊断。 */
    val loggedLandingMiss = remember { mutableSetOf<String>() }

    /** 导出 WebView cookie，切 IO 复核登录态；成功回首页，失败留在本页可重试。 */
    fun restoreAndFinish() {
        if (restoring || completed) return
        restoring = true
        restoreError = null
        scope.launch {
            try {
                // 先把 WebView 的 cookie 刷到磁盘并回灌 OkHttp；否则刚建立的 ic-cookie
                // 可能在导出前还没落盘，恢复请求就会扑空。
                val export = withContext(Dispatchers.IO) {
                    runCatching { CookieManager.getInstance().flush() }
                    val ex = runCatching { WebViewCookieBridge.exportAfterLogin(ctx) }.getOrNull()
                    runCatching { SessionManager.persistNow() }
                    ex
                }
                Diag.recordEvent(
                    "libic",
                    "CAS 回灌：imported=${export?.imported ?: -1} " +
                        "ic-cookie=${export?.names?.contains("ic-cookie") == true} " +
                        "castgc=${export?.castgcFound == true} fp=${export?.fingerprintFound == true}",
                )
                val result = try {
                    withContext(Dispatchers.IO) { LibicClient.restoreSessionResult() }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    LibicRestoreResult.Transient(e.message ?: e.javaClass.simpleName)
                }
                if (result is LibicRestoreResult.Alive) {
                    // restoreSessionResult 成功时已写回 LibicSession，这里只落状态与持久化。
                    runCatching { SessionManager.persistNow() }
                    completed = true
                    Log.i(TAG, "CAS 落地：登录态恢复成功")
                    Diag.recordEvent("libic", "CAS 落地恢复成功")
                    onDone()
                } else {
                    // 只记状态，不记 cookie / token / uuid。
                    val state = when (result) {
                        LibicRestoreResult.NoCookie -> "no-cookie"
                        LibicRestoreResult.Dead -> "dead"
                        is LibicRestoreResult.Transient -> "transient"
                        is LibicRestoreResult.Alive -> "alive"
                    }
                    Log.w(TAG, "CAS 落地：登录态恢复失败（$state）")
                    Diag.recordEvent("libic", "CAS 落地恢复失败：$state")
                    restoreError = when (result) {
                        LibicRestoreResult.NoCookie -> "登录未完成，请重试"
                        LibicRestoreResult.Dead -> "登录状态已失效，请重试"
                        else -> "确认登录失败，请重试"
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "CAS 落地：恢复流程异常（${e.javaClass.simpleName}）")
                Diag.recordEvent("libic", "CAS 落地恢复异常：${e.javaClass.simpleName}")
                restoreError = "确认登录失败，请重试"
            } finally {
                restoring = false
            }
        }
    }

    /** 命中落地判据：同一 URL 只自动复核一次。 */
    fun onLanded(url: String) {
        if (completed || restoring || lastLandingUrl == url) return
        lastLandingUrl = url
        restoreAndFinish()
    }

    ScnuPage(
        title = "统一身份认证",
        subtitle = "完成一次多因子验证",
        onBack = { nav.navigateUp() },
        largeTitle = false,
    ) { padding ->
        // 顶栏是浮层：内容自己让位，否则进度条与页头会钻到顶栏下面（2.2.18 补齐）。
        Column(Modifier.fillMaxSize().padding(padding).padding(top = scnuTopInset())) {
            // 顶部细进度条：真实加载进度，Accent；不写百分比文字（§7.11）
            if (progress in 1..99) {
                LinearProgressIndicator(
                    progress = { progress / 100f },
                    modifier = Modifier.fillMaxWidth().height(2.dp),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                )
            }
            if (restoring) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = ScnuGeometry.PageMargin, vertical = ScnuSpace.xs),
                ) {
                    ScnuNotice(text = "正在确认登录状态…", tone = ScnuNoticeTone.Info)
                }
            }
            restoreError?.let { message ->
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = ScnuGeometry.PageMargin, vertical = ScnuSpace.xs),
                ) {
                    ScnuNotice(
                        text = message,
                        tone = ScnuNoticeTone.Error,
                        action = {
                            ScnuPrimaryButton(
                                text = "重试",
                                onClick = { restoreAndFinish() },
                                variant = ScnuButtonVariant.Text,
                                enabled = !restoring,
                            )
                        },
                    )
                }
            }
            Box(Modifier.fillMaxWidth().weight(1f)) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { context ->
                        WebView(context).apply {
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.userAgentString = LIBIC_UA
                            CookieManager.getInstance().setAcceptCookie(true)
                            // 把 App 已有的 CAS 会话推进 WebView，避免重复输密码
                            runCatching { WebViewCookieBridge.pushCasCookies() }
                            webChromeClient = object : WebChromeClient() {
                                override fun onProgressChanged(view: WebView, newProgress: Int) {
                                    progress = newProgress
                                }
                            }
                            webViewClient = object : WebViewClient() {
                                override fun onPageFinished(view: WebView?, url: String?) {
                                    super.onPageFinished(view, url)
                                    val u = url.orEmpty()
                                    // 任一 libic 页面落地都回灌一次：ic-cookie 可能在中间跳转才建立，
                                    // 等到站点根才导会漏掉这一步。
                                    if (isLibicUrl(u)) {
                                        runCatching { CookieManager.getInstance().flush() }
                                        runCatching { WebViewCookieBridge.exportAfterLogin(ctx) }
                                    }
                                    if (isLibicLanding(u)) {
                                        onLanded(u)
                                    } else if (isLibicUrl(u) && loggedLandingMiss.add(u)) {
                                        // 落地判据未命中：只记 host+path，不记 query（可能带 ticket）
                                        Diag.recordEvent(
                                            "libic",
                                            "CAS 落地判据未命中：${landingShape(u)}",
                                        )
                                    }
                                }
                            }
                            loadUrl(startUrl)
                        }
                    },
                    onRelease = { it.destroy() },
                )
            }
        }
    }
}

private const val TAG = "LibicCas"

private const val LIBIC_HOST = "libic.sicnu.edu.cn"

/** 只保留 scheme/host/path，去掉 query/fragment（可能带 ticket）。 */
private fun landingShape(url: String): String =
    url.substringBefore('?').substringBefore('#').take(120)

/** 是否 libic 站点（只用于决定要不要回灌 cookie）。 */
private fun isLibicUrl(url: String): Boolean =
    url.contains("$LIBIC_HOST/", ignoreCase = true) ||
        url.contains("://$LIBIC_HOST", ignoreCase = true)

/**
 * CAS 落地判据：libic 站点根（路径为空或 `/`）、mobile.html、`/auth/token`。
 *
 * 站点根必须按 scheme + host + 路径判定，不能只做字符串包含：
 * `libic.sicnu.edu.cn/auth/token` 与根是两种不同的落地形态。
 */
private fun isLibicLanding(url: String): Boolean {
    if (url.isBlank()) return false
    val uri = runCatching { Uri.parse(url) }.getOrNull() ?: return false
    if (!uri.host.equals(LIBIC_HOST, ignoreCase = true)) return false
    val scheme = uri.scheme.orEmpty()
    if (!scheme.equals("https", ignoreCase = true) && !scheme.equals("http", ignoreCase = true)) {
        return false
    }
    val path = uri.path.orEmpty()
    val root = path.isEmpty() || path == "/"
    return root ||
        path.contains("mobile.html", ignoreCase = true) ||
        path.contains("/auth/token", ignoreCase = true)
}

private const val LIBIC_UA =
    "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36"
