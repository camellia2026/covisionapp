package cn.edu.sicnu.scnujw.core.wsl.vcard

import android.content.Context
import cn.edu.sicnu.scnujw.core.cache.DiskSnapshot
import org.json.JSONArray
import org.json.JSONObject

/**
 * 一卡通首屏快照（2.2.5）。
 *
 * 为什么需要：门户余额本身几十毫秒，但**交易记录要 17–20 秒**（门户内部要等卡系统），
 * 而且换设备 / 杀进程之后连余额都得重新换一次 CAS 票。学生点开一卡通，看到的第一屏
 * 应该是上次的数字，而不是一个转圈半分钟的页面。
 *
 * 与内存 TTL 的分工（两个 TTL 只有一个真相，写在这里）：
 *  - **盘缓存只管首屏**：进页先摆上来，随后无条件联网；
 *  - **刷新频率仍由 [EpayPortalApi] 的内存 TTL 决定**（余额 60 秒、交易 5 分钟）；
 *  - 盘缓存自己的 TTL 只决定「这个数字还值不值得显示」，不参与要不要请求。
 *
 * 按学号隔离（`owner` 文件名后缀），换号即失效；退出登录**不清** —— 同号再登录应当还是热的。
 */
object VcardSnapshot {
    private const val PREFS = "scnu_vcard_snapshot"

    /**
     * 余额展示 TTL：10 分钟内的数字直接当首屏；再久就只显示「上次 X 元」的灰字。
     *
     * 2.2.18 起这个值除了文义之外**真的有消费方**：`AiSources.wallets` 用它算「这个余额
     * 还算不算新鲜」并写进工具返回的 `stale` 字段。之前它只是注释里的约定，全仓无人读。
     */
    const val BALANCE_TTL = DiskSnapshot.TTL_10_MIN

    /** 交易记录展示 TTL：30 分钟。 */
    const val TRADES_TTL = DiskSnapshot.TTL_30_MIN

    data class Snapshot(
        val balance: String?,
        val trades: List<EpayTrade>,
        val savedAt: Long,
    )

    fun load(ctx: Context, owner: String): Snapshot? {
        if (owner.isBlank()) return null
        val e = DiskSnapshot.read(ctx, PREFS, key(owner)) ?: return null
        return runCatching {
            val o = JSONObject(e.json)
            val balance = if (o.isNull("balance")) null else o.optString("balance").takeIf { it.isNotBlank() }
            val arr = o.optJSONArray("trades") ?: JSONArray()
            val trades = ArrayList<EpayTrade>(arr.length())
            for (i in 0 until arr.length()) {
                val t = arr.optJSONObject(i) ?: continue
                trades += EpayTrade(
                    date = t.optString("date"),
                    time = t.optString("time"),
                    name = t.optString("name"),
                    amount = t.optString("amount"),
                )
            }
            if (balance == null && trades.isEmpty()) return null
            Snapshot(balance, trades, e.savedAt)
        }.getOrNull()
    }

    fun save(ctx: Context, owner: String, balance: String?, trades: List<EpayTrade>) {
        if (owner.isBlank()) return
        if (balance.isNullOrBlank() && trades.isEmpty()) return
        val o = JSONObject()
        if (!balance.isNullOrBlank()) o.put("balance", balance) else o.put("balance", JSONObject.NULL)
        o.put("trades", JSONArray().apply {
            trades.forEach {
                put(
                    JSONObject()
                        .put("date", it.date)
                        .put("time", it.time)
                        .put("name", it.name)
                        .put("amount", it.amount),
                )
            }
        })
        DiskSnapshot.write(ctx, PREFS, key(owner), o.toString())
    }

    fun clear(ctx: Context, owner: String) {
        if (owner.isBlank()) return
        DiskSnapshot.clear(ctx, PREFS, key(owner))
    }

    private fun key(owner: String) = "vcard_" + owner
}
