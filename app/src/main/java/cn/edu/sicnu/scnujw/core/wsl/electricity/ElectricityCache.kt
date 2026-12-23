package cn.edu.sicnu.scnujw.core.wsl.electricity

import android.content.Context
import cn.edu.sicnu.scnujw.core.cache.DiskSnapshot
import org.json.JSONArray
import org.json.JSONObject

/** 账单快照里的一条：原始条目 + 它是充值还是用电。 */
internal data class PreviewBill(val entry: ElectricityBillEntry, val recharge: Boolean)

/**
 * 智能用电磁盘快照（`SharedPreferences`，JSON 手写序列化，不引依赖）。
 *
 * 三类键都带微生活 `userCode`（openid）：openid 是这套接口的唯一身份，换号后旧快照
 * 不可达，不会把上一个人的余额/账单带给新账号。
 * 空结果不覆盖已有快照——服务端偶发空页时，旧快照比没有更接近事实。
 */
internal object ElectricityCache {
    private const val PREFS = "wsl_electricity_cache_v1"

    /**
     * 2.2.5 才加的 TTL。之前这个盘缓存**没有过期**：一学期前读到的账户列表会一直被当成首屏数据，
     * 余额早就不是那个数了。账户与账单分开给：账户一天、第一页账单六小时。
     *
     * **过期 = 这几个 `read*` 返回 null**（2.2.18 更正：原来的注释写着「过期只是不再当首屏，
     * 文件不删、旧值仍能摆出来」，与实现不符 —— 文件确实不删，但读入口直接给 null，
     * 「旧值仍能摆出来」靠的是 ViewModel 的内存态，不是这个缓存）。
     *
     * 需要「过期了也读一下」的调用方（AI 的余额工具要报「这是几号的数」）用
     * [readAccountsAnyAge] / [readBillsAnyAge]，它们跳过新鲜度判定，把 `fetchedAt`
     * 原样交出去，由调用方自己决定怎么说。
     */
    private const val TTL_ACCOUNTS = DiskSnapshot.TTL_DAY
    private const val TTL_BILLS = DiskSnapshot.TTL_6_HOUR

    data class AccountsSnapshot(val accounts: List<ElectricityAccount>, val fetchedAt: Long)

    data class BillsSnapshot(
        val bills: List<PreviewBill>,
        val totalAmount: String,
        val fetchedAt: Long,
    )

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** 未来时间戳（用户改过系统时间）按不新鲜处理，与 `JwcxkPublicCache.isFresh` 同一口径。 */
    private fun isFresh(at: Long, ttl: Long, now: Long = System.currentTimeMillis()): Boolean {
        if (at <= 0L) return false
        val age = now - at
        return age >= 0 && age < ttl
    }

    private fun accountsKey(userCode: String) = "accounts_$userCode"

    private fun previewKey(userCode: String, accountId: Int) = "preview_${userCode}_$accountId"

    private fun billsKey(userCode: String, accountId: Int, recharge: Boolean) =
        "bills_${userCode}_${accountId}_" + if (recharge) "rec" else "use"

    fun readAccounts(ctx: Context, userCode: String): AccountsSnapshot? {
        val snap = readAccountsAnyAge(ctx, userCode) ?: return null
        return if (isFresh(snap.fetchedAt, TTL_ACCOUNTS)) snap else null
    }

    /**
     * 不判新鲜度地读账户快照（2.2.18）。
     *
     * 给 AI 的余额工具用：问「我电费还剩多少」时，一天前的余额仍然是最有用的答案，
     * 只要如实带上「这是几号的读数」。判不判断新鲜度留给调用方。
     */
    fun readAccountsAnyAge(ctx: Context, userCode: String): AccountsSnapshot? {
        if (userCode.isBlank()) return null
        val raw = prefs(ctx).getString(accountsKey(userCode), null) ?: return null
        return runCatching {
            val o = JSONObject(raw)
            val arr = o.optJSONArray("list") ?: JSONArray()
            val list = ArrayList<ElectricityAccount>(arr.length())
            for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { list.add(accountFromJson(it)) }
            val fetchedAt = o.optLong("fetchedAt")
            if (list.isEmpty()) null else AccountsSnapshot(list, fetchedAt)
        }.getOrNull()
    }

    fun writeAccounts(ctx: Context, userCode: String, accounts: List<ElectricityAccount>) {
        if (accounts.isEmpty()) return
        runCatching {
            val o = JSONObject()
                .put("fetchedAt", System.currentTimeMillis())
                .put("list", JSONArray().apply { accounts.forEach { put(accountToJson(it)) } })
            prefs(ctx).edit().putString(accountsKey(userCode), o.toString()).apply()
        }
    }

    fun readPreview(ctx: Context, userCode: String, accountId: Int): BillsSnapshot? =
        readSnapshot(ctx, previewKey(userCode, accountId))

    fun writePreview(ctx: Context, userCode: String, accountId: Int, bills: List<PreviewBill>) {
        writeSnapshot(ctx, previewKey(userCode, accountId), bills, "0.00")
    }

    fun readBills(ctx: Context, userCode: String, accountId: Int, recharge: Boolean): BillsSnapshot? =
        readSnapshot(ctx, billsKey(userCode, accountId, recharge))

    /** 只缓存第一页；「加载更多」的结果不回写，避免快照体积随翻页无限长。 */
    fun writeBills(
        ctx: Context,
        userCode: String,
        accountId: Int,
        recharge: Boolean,
        bills: List<PreviewBill>,
        totalAmount: String,
    ) {
        writeSnapshot(ctx, billsKey(userCode, accountId, recharge), bills, totalAmount)
    }

    private fun readSnapshot(ctx: Context, key: String): BillsSnapshot? {
        val snap = readSnapshotAnyAge(ctx, key) ?: return null
        return if (isFresh(snap.fetchedAt, TTL_BILLS)) snap else null
    }

    /** 不判新鲜度地读账单快照（2.2.18，与 [readAccountsAnyAge] 同一用途）。 */
    fun readBillsAnyAge(ctx: Context, userCode: String, accountId: Int, recharge: Boolean): BillsSnapshot? =
        readSnapshotAnyAge(ctx, billsKey(userCode, accountId, recharge))

    private fun readSnapshotAnyAge(ctx: Context, key: String): BillsSnapshot? {
        val raw = prefs(ctx).getString(key, null) ?: return null
        return runCatching {
            val o = JSONObject(raw)
            val arr = o.optJSONArray("list") ?: JSONArray()
            val list = ArrayList<PreviewBill>(arr.length())
            for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { list.add(billFromJson(it)) }
            if (list.isEmpty()) return null
            BillsSnapshot(list, o.optString("total", "0.00"), o.optLong("fetchedAt"))
        }.getOrNull()
    }

    private fun writeSnapshot(ctx: Context, key: String, bills: List<PreviewBill>, totalAmount: String) {
        if (bills.isEmpty()) return
        runCatching {
            val o = JSONObject()
                .put("fetchedAt", System.currentTimeMillis())
                .put("total", totalAmount)
                .put("list", JSONArray().apply { bills.forEach { put(billToJson(it)) } })
            prefs(ctx).edit().putString(key, o.toString()).apply()
        }
    }

    private fun accountToJson(a: ElectricityAccount) = JSONObject().apply {
        put("id", a.id)
        put("name", a.name)
        put("balance", a.balance)
        put("totalScale", a.totalScale)
        put("meterCount", a.meterCount)
        put("username", a.username)
        put("meters", JSONArray().apply {
            a.meters.forEach { m ->
                put(JSONObject().apply {
                    put("id", m.id)
                    put("type", m.type)
                    put("typeName", m.typeName)
                    put("address", m.address)
                    put("balance", m.balance)
                    put("readTime", m.readTime)
                    put("totalPower", m.totalPower)
                })
            }
        })
    }

    private fun accountFromJson(o: JSONObject): ElectricityAccount {
        val meters = ArrayList<ElectricityMeter>()
        o.optJSONArray("meters")?.let { arr ->
            for (i in 0 until arr.length()) {
                val m = arr.optJSONObject(i) ?: continue
                meters.add(
                    ElectricityMeter(
                        id = m.optInt("id"),
                        type = m.optInt("type"),
                        typeName = m.optString("typeName"),
                        address = m.optString("address"),
                        balance = m.optString("balance"),
                        readTime = m.optString("readTime"),
                        totalPower = m.optString("totalPower"),
                    )
                )
            }
        }
        return ElectricityAccount(
            id = o.optInt("id"),
            name = o.optString("name"),
            balance = o.optString("balance"),
            totalScale = o.optString("totalScale"),
            meterCount = o.optInt("meterCount"),
            username = o.optString("username"),
            meters = meters,
        )
    }

    private fun billToJson(b: PreviewBill) = JSONObject().apply {
        put("id", b.entry.id)
        put("date", b.entry.date)
        put("title", b.entry.title)
        put("subtitle", b.entry.subtitle)
        put("amount", b.entry.amount)
        put("recharge", b.recharge)
    }

    private fun billFromJson(o: JSONObject) = PreviewBill(
        entry = ElectricityBillEntry(
            id = o.optString("id"),
            date = o.optString("date"),
            title = o.optString("title"),
            subtitle = o.optString("subtitle"),
            amount = o.optString("amount"),
        ),
        recharge = o.optBoolean("recharge"),
    )
}
