package cn.edu.sicnu.scnujw.core.wsl.auth

/**
 * 微信 OAuth code 失效的判定。
 *
 * 服务端对过期/重复使用的 code 会回 `微信code不存在` 或
 * `你的网络不太好哦~请刷新页面重新授权！`（见工作区 `scnu-wsl/API.md §错误语义`）。
 * 这两类不是网络错误，继续用同一个 code 重试没有意义，必须换新的授权链接。
 */
object WslBindErrors {
    fun isExpiredCode(message: String?): Boolean {
        val text = message.orEmpty()
        if (text.isBlank()) return false
        return text.contains("code不存在", ignoreCase = true) ||
            text.contains("网络不太好") ||
            text.contains("重新授权") ||
            text.contains("无效的code", ignoreCase = true)
    }
}
