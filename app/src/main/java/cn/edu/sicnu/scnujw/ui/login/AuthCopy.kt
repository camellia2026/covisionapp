package cn.edu.sicnu.scnujw.ui.login

import cn.edu.sicnu.scnujw.core.auth.AuthSystem

/**
 * 认证页的界面文案（PAGE_LAYOUTS §7.1 / UI_DESIGN §5）。
 *
 * 只用用户词：「教务系统 / 课表系统 / 智慧学工」，
 * 不把 core 的 `AuthSystem.label`（教务（正方）、课表（树维））当页面标题，
 * 也不把 `net::ERR_*`、HTTP 状态码原样上屏。
 */
internal fun authPageTitle(system: AuthSystem, mode: String): String = when {
    mode == "reauth" -> "重新验证"
    system == AuthSystem.JWCXK -> "登录课表系统"
    system == AuthSystem.ZHGX -> "登录智慧学工"
    else -> "登录教务系统"
}

/**
 * 加载失败转人话：发生了什么 → 最可能的原因 → 下一步。
 * `message` 是 WebView 的英文错误描述，只在内部判断用途，不进界面。
 */
internal fun loadErrorCopy(message: String, code: Int): String {
    val m = message.lowercase()
    return when {
        m.contains("ssl") || m.contains("证书") -> "连接不安全，已停止加载。"
        code == -8 || m.contains("timed_out") || m.contains("timeout") ->
            "网络超时，连上校园网后再试。"
        m.contains("host_lookup") || m.contains("internet_disconnected") ||
            m.contains("no_network") || m.contains("network_changed") ->
            "网络不可用，连上后再试。"
        code in 500..599 -> "服务器暂时不可用，稍后再试。"
        code in 400..499 -> "登录页面暂时打不开，稍后再试。"
        else -> "页面没有加载出来，请检查网络后重试。"
    }
}
