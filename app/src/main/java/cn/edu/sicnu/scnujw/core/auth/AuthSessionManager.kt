package cn.edu.sicnu.scnujw.core.auth

import android.content.Context
import android.util.Log
import android.webkit.CookieManager
import android.webkit.WebStorage
import cn.edu.sicnu.scnujw.core.jw.UsualPrefetch
import cn.edu.sicnu.scnujw.core.net.SessionManager
import cn.edu.sicnu.scnujw.core.wsl.WslSessionStore
import cn.edu.sicnu.scnujw.core.zhxg.ZhxgClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.Request
import kotlin.coroutines.resume

/**
 * 统一登出（`LOGIN_SSO_PLAN.md` Step 16）。
 *
 * 顺序：先请求 CAS logout 销毁 TGT，再清 WebView（await 回调），最后清本地票据与缓存。
 * 注意：CAS 登出不会立即废止已建立的下游会话；正方/jwcxk/zhxg 各自在自己的超时前仍可能有效。
 */
object AuthSessionManager {
    private const val CAS_LOGOUT = "https://authserver.sicnu.edu.cn/authserver/logout"

    /** WebView 清 Cookie 的等待上限：回调不来（主线程无 Looper / 系统挂起）也不能卡住登出 */
    private const val COOKIE_CLEAR_TIMEOUT_MS = 3_000L

    suspend fun logout(context: Context) {
        // 1) 尽力销毁 TGT；失败不阻塞
        withContext(Dispatchers.IO) {
            runCatching {
                SessionManager.client.newCall(
                    Request.Builder().url(CAS_LOGOUT).build()
                ).execute().use { }
            }
        }
        // 2) WebView 侧清 Cookie（异步 API，必须等回调；超时或异常都只记录，不能跳过后续本地清理）
        try {
            withTimeout(COOKIE_CLEAR_TIMEOUT_MS) { clearWebViewCookies() }
        } catch (_: TimeoutCancellationException) {
            Log.w("AuthSessionManager", "WebView 清 Cookie 超时（${COOKIE_CLEAR_TIMEOUT_MS}ms），继续本地登出")
        } catch (e: Exception) {
            // 保留真正的取消：只忽略非取消类异常
            if (e is kotlinx.coroutines.CancellationException) throw e
            Log.w("AuthSessionManager", "WebView 清 Cookie 失败: ${e.javaClass.simpleName}: ${e.message}")
        }
        // 3) 本地票据/缓存：每步独立，任何一步失败都不能让 TGT 留在盘上
        //    先作废在途的平时成绩全量预取，避免登出后旧账号结果落到下一账号的缓存里
        UsualPrefetch.invalidate()
        // 管理员本地测试模式不是会话，但它是「已进门」的状态：登出必须一起清，
        // 否则点「退出登录」后会立刻被门禁放行回首页，看起来像没退出去。
        runCatching { LocalAdminMode.disable(context) }
        runCatching { SessionManager.clear() }
            .onFailure { Log.w("AuthSessionManager", "本地会话清理失败: ${it.javaClass.simpleName}") }
        runCatching { AccountIdentityStore.clear(context) }
        // 第三方 H5（川师微生活）的身份在 localStorage 与加密凭据里，与 CAS 无关，登出必须一起清：
        // 否则换号后微生活页仍显示上一个人的姓名/余额。
        runCatching { WebStorage.getInstance().deleteAllData() }
        runCatching { WslSessionStore.clear(context) }
        // 一卡通门户（epay）的 jsessionid 与余额/交易缓存也在内存：换号后必须一起清。
        runCatching { cn.edu.sicnu.scnujw.core.wsl.vcard.EpayPortalApi.clear() }
        // 住理饮水是独立账号：会话与未完成订单都按账号隔离，登出必须一起清。
        runCatching { cn.edu.sicnu.scnujw.core.zhuli.ZhuliSessionStore.clear(context) }
        runCatching { cn.edu.sicnu.scnujw.core.zhuli.ZhuliOrderStore.clear(context) }
        runCatching { cn.edu.sicnu.scnujw.core.zhuli.ZhuliDeviceStore.clear(context) }
        runCatching { cn.edu.sicnu.scnujw.core.zhuli.ZhuliBillStore.clear(context) }
        runCatching { cn.edu.sicnu.scnujw.core.zhuli.ZhuliApi.clearCookies() }
        // 顺丰 MIMP 是独立手机号登录：Cookie 与身份码静态段都按账号隔离，登出必须一起清。
        runCatching { cn.edu.sicnu.scnujw.core.yishoufa.YishoufaSessionStore.clear(context) }
        // 取件列表缓存含驿站/取件码：登出后不能把上一个账号的数据带给下一个账号。
        runCatching { cn.edu.sicnu.scnujw.core.pickup.PickupParcelCache.clearAll(context) }
        // 图书馆空间（libic）是独立账号，会话在内存 + ic-cookie（SessionManager.clear 已清 cookie）：
        // 内存这半必须一起清，否则登出后首页还会显示「我的预约」。
        runCatching { cn.edu.sicnu.scnujw.core.wsl.libic.LibicSession.clear() }
        // 课前 / 考试 / 图书馆提醒是按学号算出来的（2.2.17）：登出时若只清会话，
        // 上一个账号已经 post 出去的那几条会一直挂在通知栏里，直到各自到点自动消失。
        // 换号的学生会看到别人课表的提醒，也会误以为「退出登录没生效」。
        runCatching { cn.edu.sicnu.scnujw.ui.remind.ReminderNotifier.cancelAll(context) }
        runCatching { cn.edu.sicnu.scnujw.ui.remind.ReminderScheduler.cancel(context) }
        SessionRegistry.reset()
        ZhxgClient.reset()
    }

    private suspend fun clearWebViewCookies() = suspendCancellableCoroutine { cont ->
        val cm = CookieManager.getInstance()
        cm.removeAllCookies {
            cm.flush()
            if (cont.isActive) cont.resume(Unit)
        }
    }
}
