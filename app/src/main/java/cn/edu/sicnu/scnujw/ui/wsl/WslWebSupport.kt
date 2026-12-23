package cn.edu.sicnu.scnujw.ui.wsl

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import cn.edu.sicnu.scnujw.core.wsl.WslInjector
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpacing

/** 允许交给系统处理的 scheme：支付/分享回微信，打电话走拨号盘。其余一律拦下。 */
private val EXTERNAL_SCHEMES =
    setOf("weixin", "weixin51", "alipays", "alipay", "dingtalk", "mqqapi", "tel", "mailto")

/**
 * 判定失效前先等页面落定：注入前 SPA 必然先跑一轮「没有 userCode → 去 /author」，
 * 那条历史回调常常晚于注入到达。只认这段时间之后仍然停在失效路由的情况。
 */
internal const val REBIND_SETTLE_MS = 1_200L

private val AUTH_PATHS = setOf("/author", "/error")

/** 微生活自己的授权/错误页：只有这两条路由说明「服务端认不出这个身份」 */
internal fun isSaasAuthRoute(uri: Uri): Boolean =
    WslInjector.HOME_HOST.equals(uri.host, ignoreCase = true) &&
        AUTH_PATHS.any { uri.path?.startsWith(it) == true }

/**
 * 把 `weixin://` / `alipays://` 这类跳转交给系统；没有对应应用时给一句人话，不静默失败。
 * 微生活与它的一堆子应用都会在「支付/分享/拨号」处发这种 intent。
 */
internal fun openExternal(ctx: Context, raw: String) {
    val scheme = runCatching { Uri.parse(raw).scheme?.lowercase() }.getOrNull()
    if (scheme == null || scheme !in EXTERNAL_SCHEMES) {
        Toast.makeText(ctx, "该链接需要在微信中打开", Toast.LENGTH_SHORT).show()
        return
    }
    val ok = runCatching {
        val intent = Intent.parseUri(raw, Intent.URI_INTENT_SCHEME)
            .addCategory(Intent.CATEGORY_BROWSABLE)
            .apply { flags = Intent.FLAG_ACTIVITY_NEW_TASK }
        ctx.startActivity(intent)
        true
    }.getOrDefault(false)
    if (!ok) Toast.makeText(ctx, "未找到可打开该链接的应用", Toast.LENGTH_SHORT).show()
}

/**
 * 页内提示条：**不用 Dialog**——Compose 弹窗画在 WebView 之上时触摸会被 WebView 吃掉
 * （`UI_DESIGN.md §9` 已记的坑）。横幅放在 WebView 上方，不遮内容。
 */
@Composable
internal fun InlineBanner(text: String, actionLabel: String, onAction: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceVariant) {
        Row(
            Modifier.fillMaxWidth().padding(start = ScnuSpacing.m, end = ScnuSpacing.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f).padding(vertical = ScnuSpacing.s),
            )
            TextButton(onClick = onAction) { Text(actionLabel) }
        }
    }
}
