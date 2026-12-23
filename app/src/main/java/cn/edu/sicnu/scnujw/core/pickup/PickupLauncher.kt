package cn.edu.sicnu.scnujw.core.pickup

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri

/**
 * 用系统打开外部页面或 App 深链（`https://` / `openapp.jdmobile://` / `pinduoduo://` …）。
 *
 * 没有能接住的应用时返回 false，由调用方决定提示文案；这里不弹 Toast、不改页面状态。
 * 带上 `FLAG_ACTIVITY_NEW_TASK`：调用方可能来自没有 Activity 上下文的场景（小部件回调等）。
 */
internal fun openExternalUrl(ctx: Context, url: String): Boolean = try {
    ctx.startActivity(
        Intent(Intent.ACTION_VIEW, Uri.parse(url))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
    )
    true
} catch (_: ActivityNotFoundException) {
    false
}
