package cn.edu.sicnu.scnujw.core.pickup

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * 取件列表的本地缓存：官方页最近一次成功读到的待取/已取列表。
 *
 * 只存展示字段（公司/取件码/驿站/货架/运单号/到站描述），**不存页面原文**，
 * 避免把收件人姓名、手机号等写进本地。按平台隔离；App 登出或京东退出登录时清空；
 * 超过 7 天视为过期。
 */
object PickupParcelCache {
    private const val PREFS = "scnu_pickup_cache"
    private const val TTL_MS = 7L * 24 * 60 * 60 * 1000

    data class Snapshot(
        val pending: List<ParcelItem>,
        val picked: List<ParcelItem>,
        val savedAt: Long,
    )

    fun load(ctx: Context, platform: String): Snapshot? {
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val savedAt = prefs.getLong("${platform}_at", 0L)
        if (savedAt <= 0L || System.currentTimeMillis() - savedAt > TTL_MS) return null
        val pending = decode(prefs.getString("${platform}_pending", null))
        val picked = decode(prefs.getString("${platform}_picked", null))
        if (pending.isEmpty() && picked.isEmpty()) return null
        return Snapshot(pending, picked, savedAt)
    }

    fun save(ctx: Context, platform: String, pending: List<ParcelItem>, picked: List<ParcelItem>) {
        val pendingItems = pending.distinctBy { it.displayKey }
        val pickedItems = picked.distinctBy { it.displayKey }
        if (pendingItems.isEmpty() && pickedItems.isEmpty()) return
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("${platform}_pending", encode(pendingItems).toString())
            .putString("${platform}_picked", encode(pickedItems).toString())
            .putLong("${platform}_at", System.currentTimeMillis())
            .apply()
    }

    fun clear(ctx: Context, platform: String) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .remove("${platform}_pending")
            .remove("${platform}_picked")
            .remove("${platform}_at")
            .apply()
    }

    fun clearAll(ctx: Context) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()
    }

    private fun encode(items: List<ParcelItem>): JSONArray = JSONArray().apply {
        items.forEach { item ->
            put(
                JSONObject()
                    .put("company", item.company)
                    .put("code", item.code)
                    .put("station", item.station)
                    .put("shelf", item.shelf)
                    .put("waybill", item.waybill)
                    .put("arrival", item.arrival),
            )
        }
    }

    private fun decode(raw: String?): List<ParcelItem> {
        if (raw.isNullOrBlank()) return emptyList()
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            ParcelItem(
                company = o.optString("company"),
                code = o.optString("code"),
                station = o.optString("station"),
                shelf = o.optString("shelf"),
                raw = "",
                waybill = o.optString("waybill"),
                arrival = o.optString("arrival"),
            )
        }.distinctBy { it.displayKey }
    }
}
