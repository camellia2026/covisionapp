package cn.edu.sicnu.scnujw.core.zhuli

import android.content.Context
import android.util.Log
import cn.edu.sicnu.scnujw.core.auth.SecureStore
import org.json.JSONObject

/**
 * 进行中/待确认的住理订单。
 *
 * 出水是计费写操作：**发起请求前先落盘**，进程被杀后还能恢复；
 * 结果未知时只提示刷新，绝不自动重发。订单信息按用户隔离，换账号自动作废。
 */
data class ZhuliOrder(
    val orderId: String,
    val deviceId: String,
    val deviceName: String,
    val userId: String,
    val startedAt: Long,
    val phase: String,
)

object ZhuliOrderStore {
    private const val TAG = "ZhuliOrderStore"
    private const val PREFS = "scnu_zhuli_order"
    private const val KEY = "active_order"

    fun load(ctx: Context): ZhuliOrder? {
        val blob = runCatching {
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)
        }.getOrNull() ?: return null
        val plain = SecureStore.decrypt(blob) ?: return null
        return runCatching {
            val o = JSONObject(plain)
            ZhuliOrder(
                orderId = o.optString("orderId"),
                deviceId = o.optString("deviceId"),
                deviceName = o.optString("deviceName"),
                userId = o.optString("userId"),
                startedAt = o.optLong("startedAt"),
                phase = o.optString("phase", "unknown"),
            )
        }.getOrNull()
    }

    fun save(ctx: Context, order: ZhuliOrder) {
        val json = JSONObject()
            .put("orderId", order.orderId)
            .put("deviceId", order.deviceId)
            .put("deviceName", order.deviceName)
            .put("userId", order.userId)
            .put("startedAt", order.startedAt)
            .put("phase", order.phase)
        val blob = SecureStore.encrypt(json.toString()) ?: run {
            Log.w(TAG, "Keystore 不可用，订单未落盘")
            return
        }
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY, blob).apply()
    }

    fun clear(ctx: Context) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()
    }
}
