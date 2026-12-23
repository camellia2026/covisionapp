package cn.edu.sicnu.scnujw.core.update

import android.content.Context
import android.content.Intent
import android.net.Uri

/**
 * 更新检查/下载全部失败时的**人工兜底**：用系统浏览器打开一个下载页。
 *
 * 客户端**不内置任何兜底地址**：全部来自清单的 `manual` 字段。
 * 清单没给就不显示这个入口 —— 比给一个打开就 404 的链接更诚实。
 *
 * 沿革：
 *  - 2.2.15：删掉随上游仓库搬过来的蓝奏云/夸克默认值（链接与提取码早就失效）；
 *  - 2.2.22：网盘与 Gitee 字段从协议里一并移除，只留 `page` 与 `github`。
 */
object ManualFallback {
    /** 打开系统浏览器；返回是否成功拉起浏览器。 */
    fun open(ctx: Context, url: String): Boolean = runCatching {
        val app = ctx.applicationContext
        app.startActivity(
            Intent(Intent.ACTION_VIEW, Uri.parse(url))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }.isSuccess
}
