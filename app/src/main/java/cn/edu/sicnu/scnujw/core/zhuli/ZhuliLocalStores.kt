package cn.edu.sicnu.scnujw.core.zhuli

import android.content.Context
import android.util.Log
import cn.edu.sicnu.scnujw.core.auth.SecureStore
import org.json.JSONArray
import org.json.JSONObject

/**
 * 常用设备：本地记住查询成功过的设备，按账号隔离。
 *
 * 住理没有稳定的「我的收藏设备」公开接口；官方客户端也是本地记忆最近使用。
 * 这里与其它凭据共用 Keystore AES/GCM，不落明文。
 */
object ZhuliDeviceStore {
    private const val TAG = "ZhuliDeviceStore"
    private const val PREFS = "scnu_zhuli_devices"
    private const val KEY = "devices"
    private const val MAX_PER_USER = 8

    fun load(ctx: Context, userId: String): List<ZhuliSavedDevice> =
        readAll(ctx).filter { it.userId == userId }.sortedByDescending { it.lastUsed }

    fun remember(ctx: Context, userId: String, device: ZhuliDevice) {
        val now = System.currentTimeMillis()
        val current = readAll(ctx)
        val fresh = ZhuliSavedDevice(
            id = device.id,
            name = device.name.ifBlank { device.id },
            location = device.location,
            userId = userId,
            lastUsed = now,
        )
        val others = current.filterNot { it.userId == userId && it.id == device.id }
        val mine = (listOf(fresh) + others.filter { it.userId == userId })
            .distinctBy { it.id }
            .take(MAX_PER_USER)
        writeAll(ctx, mine + others.filter { it.userId != userId })
    }

    fun clear(ctx: Context) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()
    }

    private fun readAll(ctx: Context): List<ZhuliSavedDevice> {
        val blob = runCatching {
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)
        }.getOrNull() ?: return emptyList()
        val plain = SecureStore.decrypt(blob) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(plain)
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                ZhuliSavedDevice(
                    id = o.optString("id"),
                    name = o.optString("name"),
                    location = o.optString("location"),
                    userId = o.optString("userId"),
                    lastUsed = o.optLong("lastUsed"),
                )
            }
        }.getOrDefault(emptyList())
    }

    private fun writeAll(ctx: Context, devices: List<ZhuliSavedDevice>) {
        val arr = JSONArray()
        devices.forEach {
            arr.put(
                JSONObject()
                    .put("id", it.id)
                    .put("name", it.name)
                    .put("location", it.location)
                    .put("userId", it.userId)
                    .put("lastUsed", it.lastUsed),
            )
        }
        val blob = SecureStore.encrypt(arr.toString()) ?: run {
            Log.w(TAG, "Keystore 不可用，常用设备未落盘")
            return
        }
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY, blob).apply()
    }
}

/** 最近一次结算的饮水消费；页面上的「本次消费」跨进程保留。 */
object ZhuliBillStore {
    private const val TAG = "ZhuliBillStore"
    private const val PREFS = "scnu_zhuli_last_bill"
    private const val KEY = "last"

    fun load(ctx: Context, userId: String): ZhuliLastBill? {
        val blob = runCatching {
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)
        }.getOrNull() ?: return null
        val plain = SecureStore.decrypt(blob) ?: return null
        return runCatching {
            val o = JSONObject(plain)
            if (o.optString("userId") != userId) return@runCatching null
            ZhuliLastBill(
                orderId = o.optString("orderId"),
                deviceName = o.optString("deviceName"),
                amount = o.optString("amount"),
                status = o.optString("status"),
                finishedAt = o.optLong("finishedAt"),
                userId = o.optString("userId"),
            )
        }.getOrNull()
    }

    fun save(ctx: Context, bill: ZhuliLastBill) {
        val json = JSONObject()
            .put("orderId", bill.orderId)
            .put("deviceName", bill.deviceName)
            .put("amount", bill.amount)
            .put("status", bill.status)
            .put("finishedAt", bill.finishedAt)
            .put("userId", bill.userId)
        val blob = SecureStore.encrypt(json.toString()) ?: run {
            Log.w(TAG, "Keystore 不可用，最近消费未落盘")
            return
        }
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY, blob).apply()
    }

    fun clear(ctx: Context) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()
    }
}
