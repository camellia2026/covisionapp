package cn.edu.sicnu.scnujw.core.auth

import android.content.Context

/**
 * 管理员本地测试模式（2.1.x 起）。
 *
 * 用途：在校外/没有校园网时把 App 的界面与本地功能跑起来。它**不是登录**——
 *  - 不写 [SessionManager.sid]，不写 [CasSession] 票据，不碰 [AuthGuard] 的 `SessionRegistry`；
 *  - 不发任何网络请求，因此「登录状态」页里各系统仍是「未验证」；
 *  - 各业务页在无会话时照常显示自己的错误/空态，「去验证」仍走真实 CAS 登录。
 *
 * 门控点只有一处：[cn.edu.sicnu.scnujw.ui.AppScaffold] 的 `loggedIn` 判定。
 * 其余「算不算已登录」的地方（更新检查、会话探活、埋点）必须显式把它排除，
 * 否则会拿空 sid 去查更新/探活，制造假的失败日志。
 */
object LocalAdminMode {
    private const val PREFS = "scnu_prefs"
    private const val KEY = "admin_mode"

    fun isOn(ctx: Context): Boolean = runCatching {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY, false)
    }.getOrDefault(false)

    fun enable(ctx: Context) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY, true).apply()
    }

    /** 退出登录、切换账号都要清掉，避免把测试态带到下一个使用者。 */
    fun disable(ctx: Context) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(KEY).apply()
    }
}
