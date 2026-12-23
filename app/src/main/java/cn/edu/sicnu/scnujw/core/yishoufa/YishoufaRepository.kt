package cn.edu.sicnu.scnujw.core.yishoufa

import android.content.Context

/**
 * 顺丰取件：MIMP 短信登录 → 身份码静态段 → 本地出码 + 待取件列表。
 *
 * 只用只读接口；Cookie 与静态段都由 [YishoufaSessionStore] 加密落盘。
 * 静态段一旦拿到就永久有效，之后身份码每秒本地生成，不再发网络请求。
 */
class YishoufaRepository(
    private val context: Context,
    private val api: YishoufaApi = YishoufaApi(),
) {

    fun session(): YishoufaSession? = YishoufaSessionStore.load(context)

    /**
     * 官方登录页拿到 MIMP Cookie 后落盘，并尽量补一次身份码静态段。
     *
     * 身份码接口失败不阻断登录（返回的 [YishoufaSession.staticSeg] 为空，
     * 调用方可稍后 [refreshIdentity] 重试），避免一次短信验证码被白费。
     */
    suspend fun loginWithCookie(cookie: String): YishoufaSession {
        val base = YishoufaSession(
            cookie = cookie,
            mobile = YishoufaProtocol.mobileFromCookie(cookie).orEmpty(),
            staticSeg = "",
            createdAt = System.currentTimeMillis(),
        )
        YishoufaSessionStore.save(context, base)
        val identity = runCatching { api.createIdentityCode(cookie) }.getOrNull()
        val seg = identity?.let(YishoufaProtocol::staticSegment).orEmpty()
        val full = base.copy(staticSeg = seg)
        YishoufaSessionStore.save(context, full)
        return full
    }

    /** 补取/刷新身份码静态段；Cookie 失效抛 100111，调用方应回登录页。 */
    suspend fun refreshIdentity(session: YishoufaSession): YishoufaSession {
        val code = api.createIdentityCode(session.cookie)
        val seg = YishoufaProtocol.staticSegment(code)
            ?: throw YishoufaException(null, "身份码结构异常：缺少 10 位静态段")
        val updated = session.copy(staticSeg = seg)
        YishoufaSessionStore.save(context, updated)
        return updated
    }

    /** 拉取校园待取件；100111 由调用方决定是否保留身份码静态段，这里不清会话。 */
    suspend fun refreshParcels(session: YishoufaSession): List<SfParcel> =
        api.queryWaitingParcels(session.cookie)

    fun currentIdentityCode(session: YishoufaSession, timeSec: Long = System.currentTimeMillis() / 1000): String? {
        if (session.staticSeg.length != 10) return null
        return YishoufaProtocol.buildIdentityCode(timeSec, session.staticSeg)
    }

    fun logout() {
        YishoufaSessionStore.clear(context)
    }
}
