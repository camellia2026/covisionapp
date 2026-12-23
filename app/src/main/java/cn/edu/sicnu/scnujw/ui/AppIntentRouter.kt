package cn.edu.sicnu.scnujw.ui

import android.content.Intent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * 外部入口带进来的目标路由（目前只有桌面小部件的「点卡片进课表」）。
 *
 * 为什么不用 navDeepLink：MainActivity 只有 MAIN/LAUNCHER，没有 scheme；
 * 为一个内部跳转新增可被任意 App 唤起的 intent-filter 没必要。
 * 这里只保存「待处理的一次跳转」，由 AppScaffold 在登录态成立后消费。
 */
object AppIntentRouter {
    const val EXTRA_ROUTE = "cn.edu.sicnu.scnujw.extra.OPEN_ROUTE"

    var route by mutableStateOf<String?>(null)
        private set

    fun handle(intent: Intent?) {
        val value = intent?.getStringExtra(EXTRA_ROUTE)?.takeIf { it.isNotBlank() } ?: return
        route = value
    }

    /** 取走待处理路由；返回 null 表示没有待办。 */
    fun consume(): String? {
        val value = route
        route = null
        return value
    }

    /** 未登录时先把路由留着：登录成功后 AppScaffold 还会读到它。 */
    fun peek(): String? = route
}
