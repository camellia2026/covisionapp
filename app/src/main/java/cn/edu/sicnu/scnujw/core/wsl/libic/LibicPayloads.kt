package cn.edu.sicnu.scnujw.core.wsl.libic

import org.json.JSONArray
import org.json.JSONObject

/**
 * libic 写操作的请求体。
 *
 * 唯一确证的形状是预约（`API.md` §5，来自前端 chunk 的组包逻辑）；取消 / 提前结束只有
 * `{resvId}` 一个键（§4.2），暂离的载荷文档只写了 `{...}`，这里按最可能的 `{resvId}` 发。
 *
 * 单独抽成纯函数是为了能在 JVM 单测里断言键名与类型——服务端对键名极其敏感
 * （`kindId` vs `kindIds` 那种错法会静默返回空数组），网络层不做任何字段改名。
 */
internal object LibicPayloads {
    private val DATE_TIME = Regex("""\d{4}-\d{2}-\d{2} \d{2}:\d{2}:\d{2}""")

    /**
     * `POST /ic-web/reserve`（`sysKind=8` 座位）。
     *
     * - `appAccNo` 与 `resvMember[0]` 都是 `/auth/userInfo.accNo`；
     * - `resvDev` 是设备 id 数组（`/reserve.devId`），不是房间 id；
     * - `captcha` 只在站点的 `resvCode != 0` 时才需要（当前 `resvCode=0`），空值必须**不带这个键**。
     */
    fun reserve(
        appAccNo: Int,
        devId: Int,
        beginTime: String,
        endTime: String,
        sysKind: Int = 8,
        memberKind: Int = 1,
        resvProperty: Int = 0,
        memo: String = "",
        captcha: String? = null,
    ): JSONObject {
        requireDateTime("resvBeginTime", beginTime)
        requireDateTime("resvEndTime", endTime)
        if (beginTime >= endTime) {
            throw LibicException(LibicCode.LOCAL, "预约结束时间必须晚于开始时间")
        }
        return JSONObject().apply {
            put("appAccNo", appAccNo)
            put("memberKind", memberKind)
            put("resvDev", JSONArray().put(devId))
            put("resvMember", JSONArray().put(appAccNo))
            put("resvProperty", resvProperty)
            put("sysKind", sysKind)
            put("resvBeginTime", beginTime)
            put("resvEndTime", endTime)
            put("memo", memo)
            if (!captcha.isNullOrBlank()) put("captcha", captcha)
        }
    }

    /**
     * 取消 / 提前结束 / 暂离的请求体。
     *
     * **`uuid` 必须带**：只发 `{resvId}` 服务端认不出记录，回
     * `1 请选择相应的数据`（2026-11-06 实测，真 id 也一样）；带上 uuid 后才会命中，
     * 并可能继续被业务限制拦截（例如 `1 删除限制,1天内只能删除1条`）。
     */
    fun resvId(resvId: Long, uuid: String? = null): JSONObject {
        if (resvId <= 0L) throw LibicException(LibicCode.LOCAL, "resvId 无效（必须大于 0）")
        val body = JSONObject().put("resvId", resvId)
        if (!uuid.isNullOrBlank()) body.put("uuid", uuid)
        return body
    }

    private fun requireDateTime(field: String, value: String) {
        if (!DATE_TIME.matches(value)) {
            throw LibicException(
                LibicCode.LOCAL,
                "$field 必须是 yyyy-MM-dd HH:mm:ss，当前为「$value」",
            )
        }
    }
}
