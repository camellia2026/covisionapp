package cn.edu.sicnu.scnujw.core.cloud

import android.content.Context
import android.util.Log
import cn.edu.sicnu.scnujw.core.auth.AuthSystem
import cn.edu.sicnu.scnujw.core.auth.CasTicketClient
import cn.edu.sicnu.scnujw.core.auth.TicketResult

/**
 * 把一次教务登录换成「这个云账号已关联学号」（2.2.13）。
 *
 * ## 它做了什么
 *
 * 1. 向 CAS 换一张**学工（zhxg）**的一次性 service ticket；
 * 2. 把 ticket 交给服务端 `POST /api/auth/bind-student`；
 * 3. 服务端自己跟一遍 CAS 重定向取学号，写 `users.student_no`。
 *
 * App 从头到尾**不接触学号本身**，也不需要用户的教务密码 —— 密码只在 WebView
 * 里输给学校服务器，本地只存 Cookie（见 `SESSION_MODEL.md §1`）。
 *
 * ## 失败是常态，不是异常
 *
 * 票据过期、CAS 需要多因子、学号已被别的账号占用、服务器连不上……
 * 每一种都只记一行日志然后返回。**调用方不得因为这里的失败改变任何界面状态**：
 * 教务登录已经成功了，关联学号只是顺手把资料补齐。
 *
 * ## 票据为什么只用一次
 *
 * CAS 的 service ticket 是一次性的。所以这里先确认「确实需要绑」再去换票
 * （[AccountBindPolicy]），绝不「先换一张票握着，再看要不要用」——
 * 那样每登录一次都会白白废掉一张。
 */
object AccountBinder {

    private const val TAG = "AccountBinder"

    /** 绑定结果，仅供日志与调试；界面不读它。 */
    sealed interface Outcome {
        data class Bound(val user: CloudUser) : Outcome
        data class Skipped(val reason: String) : Outcome
        data class Failed(val reason: String) : Outcome
    }

    /**
     * 尽力关联。**永不抛异常。**
     *
     * @param justLoggedInSystem 刚完成登录的系统名（"ZHGX" 才会真的去换票）
     */
    suspend fun tryBind(
        ctx: Context,
        session: CloudSession,
        justLoggedInSystem: String,
        localAdminMode: Boolean,
        client: CloudClient = CloudClient(),
    ): Outcome {
        val already = !session.user.studentNo.isNullOrBlank()
        if (!AccountBindPolicy.shouldAttempt(
                cloudLoggedIn = true,
                cloudBaseUrl = session.baseUrl,
                cloudToken = session.token,
                alreadyLinked = already,
                localAdminMode = localAdminMode,
                justLoggedInSystem = justLoggedInSystem,
            )
        ) {
            return Outcome.Skipped("前置条件不满足")
        }

        // 1) 换票。只换学工系统的 —— 别的系统的票换不出学籍。
        val ticket = when (val r = CasTicketClient.requestTicket(AuthSystem.ZHGX)) {
            is TicketResult.Ticket -> extractTicket(r.location)
            is TicketResult.NeedMfa -> return Outcome.Skipped("学工需要多因子，本次跳过")
            is TicketResult.NeedPassword -> return Outcome.Skipped("没有可复用的 CAS 会话")
            is TicketResult.Transient -> return Outcome.Skipped("换票失败：${r.message}")
        }
        if (ticket.isNullOrBlank()) {
            return Outcome.Skipped("换票返回里没有 ST 参数")
        }

        // 2) 交给服务端。票据不写日志、不进任何持久化存储。
        return try {
            val fresh = client.bindStudent(session.baseUrl, session.token, ticket, auto = true)
            // 绑定成功要把新的用户资料写回本机，否则「我的」页仍显示未关联
            CloudSessionStore.save(ctx, session.copy(user = fresh))
            Log.i(TAG, "学号已关联（${fresh.studentNo?.take(4)}…）")
            Outcome.Bound(fresh)
        } catch (e: CloudException.Unauthorized) {
            // 云账号本身过期了：不在这里清态，交给正常的 401 处理路径
            Outcome.Failed("云账号登录已失效")
        } catch (e: CloudException.Server) {
            // 409 = 学号已被别的账号绑走，这是合法结果，不是故障
            if (e.code == 409) Outcome.Skipped("学号已被其它账号关联") else Outcome.Failed(e.message ?: "服务端拒绝")
        } catch (e: Exception) {
            Outcome.Failed(e.message ?: e.javaClass.simpleName)
        }
    }

    /**
     * 从 CAS 给的跳转地址里取出 `ticket=ST-…`。
     *
     * 不用正则做整体校验：参数可能被编码、可能带别的参数，
     * 只认第一个 `ticket=` 的值即可，真正的合法性由服务端的 `TICKET_RE` 把关。
     */
    internal fun extractTicket(location: String): String? {
        val marker = "ticket="
        val i = location.indexOf(marker, ignoreCase = true)
        if (i < 0) return null
        val rest = location.substring(i + marker.length)
        val end = rest.indexOfFirst { it == '&' || it == '#' }
        val raw = if (end < 0) rest else rest.substring(0, end)
        return java.net.URLDecoder.decode(raw, "UTF-8").takeIf { it.isNotBlank() }
    }
}
