package cn.edu.sicnu.scnujw.core.wsl.libic

import android.content.Context
import cn.edu.sicnu.scnujw.BuildConfig
import cn.edu.sicnu.scnujw.core.auth.SecureStore
import cn.edu.sicnu.scnujw.core.diag.Diag
import cn.edu.sicnu.scnujw.core.net.SessionManager
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 图书馆静默登录的一次性只读自检。
 *
 * 只输出「存在性 / 长度 / 时间」，绝不包含 CASTGC、指纹、Cookie 值、token 或学号。
 * 用户在「登录状态」页点「登录诊断」后复制这段文本，与 `capture.jsonl` 一起用于定位。
 */
object LibicLoginDiagnostics {

    private val timeFmt = SimpleDateFormat("MM-dd HH:mm:ss", Locale.getDefault())

    fun build(context: Context): String = buildList {
        add("玩转川狮 ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
        add("时间 ${clock(System.currentTimeMillis())}")
        add("Keystore 往返 ${keystoreRoundTrip()}")
        addAll(SessionManager.signInDiagnostics())
        add("libic 内存会话 loggedIn=${LibicSession.isLoggedIn}")
        add("libic ic-cookie=${LibicClient.hasSessionCookie()}")
        val last = LibicAutoLogin.lastResultForDiagnostics()
        if (last == null) {
            add("最近自动登录 无记录（本次进程未尝试）")
        } else {
            add("最近自动登录 ${describe(last.first)} @ ${clock(last.second)}")
        }
        add("诊断抓取开关=${Diag.isEnabled(context)}")
    }.joinToString("\n")

    private fun describe(result: LibicAutoLoginResult): String = when (result) {
        is LibicAutoLoginResult.LoggedIn ->
            "LoggedIn(user=${if (result.user == null) "无" else "有"})"
        is LibicAutoLoginResult.NeedManual ->
            "NeedManual(mfa=${result.url != null}) reason=${result.reason}"
        is LibicAutoLoginResult.Failed ->
            "Failed(transient=${result.transient}) ${result.message.take(120)}"
    }

    /** 加解密一个固定探针串：能证明「新数据可落盘」，比只看 key 是否存在更接近真实。 */
    private fun keystoreRoundTrip(): String {
        if (!SecureStore.available()) return "不可用（key 生成/读取失败）"
        val probe = "scnujw-probe-v1"
        val blob = SecureStore.encrypt(probe) ?: return "加密失败"
        val back = SecureStore.decrypt(blob) ?: return "解密失败（已有 blob 可能也解不开）"
        return if (back == probe) "通过" else "结果不匹配"
    }

    private fun clock(at: Long): String =
        if (at <= 0L) "—" else timeFmt.format(Date(at))
}
