package cn.edu.sicnu.scnujw.core.wsl.electricity

import android.content.Context
import org.json.JSONObject
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate

/**
 * 电费每日余额快照（`wsl_electricity_balance_v1`）。
 *
 * 接口只有当前余额（`getAccountInfo.totalScale` / `meter_info[].balance`）与读表时间
 * （`meter_info[].read_time`），**没有历史余额/每日余额接口**。首页「昨日消费」需要
 * 「昨日余额 − 今日余额」，所以按读表日把余额存在本机。
 *
 * 键含微生活 `userCode` + 账户 id，换号后旧键不可达；只留最近 8 天，避免无限增长。
 */
internal object ElectricityBalanceStore {
    private const val PREFS = "wsl_electricity_balance_v1"
    private const val KEEP_DAYS = 8L

    /**
     * 记录一次读表日余额。
     *
     * 同一读表日只保留**更低**的余额：读表后余额下降，充值导致的升高不应覆盖；
     * 也兼容「先读到旧余额、后读到读表后余额」的刷新顺序。
     */
    @Synchronized
    fun record(ctx: Context, userCode: String, accountId: Int, readDate: String, balance: String) {
        if (userCode.isBlank() || accountId <= 0) return
        val date = runCatching { LocalDate.parse(readDate.trim()) }.getOrNull() ?: return
        val value = parseMoney(balance) ?: return

        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val key = keyOf(userCode, accountId)
        val map = runCatching { JSONObject(prefs.getString(key, null) ?: "{}") }
            .getOrElse { JSONObject() }

        val old = parseMoney(map.optString(date.toString()))
        if (old == null || value < old) map.put(date.toString(), value.toPlainString())

        val cutoff = date.minusDays(KEEP_DAYS - 1)
        val stale = mutableListOf<String>()
        val keys = map.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val d = runCatching { LocalDate.parse(k) }.getOrNull() ?: continue
            if (d < cutoff) stale += k
        }
        stale.forEach { map.remove(it) }

        prefs.edit().putString(key, map.toString()).apply()
    }

    /** 指定读表日的余额；没有快照返回 null。 */
    @Synchronized
    fun balanceOn(ctx: Context, userCode: String, accountId: Int, date: String): String? {
        if (userCode.isBlank() || accountId <= 0) return null
        val raw = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(keyOf(userCode, accountId), null) ?: return null
        return runCatching {
            JSONObject(raw).optString(date).trim().takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    /** 账户列表成功后统一记账（电费页用；首页卡只记第一个账户）。 */
    fun recordAccounts(ctx: Context, userCode: String, accounts: List<ElectricityAccount>) {
        accounts.forEach { account ->
            val date = latestReadDate(account.meters) ?: return@forEach
            record(ctx, userCode, account.id, date, account.totalScale.ifBlank { account.balance })
        }
    }

    private fun keyOf(userCode: String, accountId: Int) = "balances_${userCode}_$accountId"
}

/** `read_time` → 读表日；只接受 `yyyy-MM-dd` 前缀，形状不对返回 null。 */
internal fun readDateOf(readTime: String): String? {
    val date = readTime.trim().take(10)
    return date.takeIf { runCatching { LocalDate.parse(it) }.isSuccess }
}

/** 账户有多块表时取最新读表日；每块表的 `read_time` 都是 `yyyy-MM-dd HH:mm:ss`。 */
internal fun latestReadDate(meters: List<ElectricityMeter>): String? =
    meters.mapNotNull { readDateOf(it.readTime) }.maxOrNull()

/**
 * 昨日消费 = 昨日余额 − 今日余额。
 *
 * 只在「今天已经读表（`readDate == today`）」时成立：今日余额是今天读表后的余额，
 * 昨日余额是昨天读表后的余额，两者相减才是昨天的消费。
 * 没有昨日快照、日期不是今天、余额上涨（充值/异常）都返回 null，UI 显示「—」。
 */
internal fun yesterdaySpend(
    today: LocalDate,
    readDate: String?,
    todayBalance: String,
    yesterdayBalance: String?,
): String? {
    if (readDate != today.toString()) return null
    val now = parseMoney(todayBalance) ?: return null
    val prev = parseMoney(yesterdayBalance ?: return null) ?: return null
    val diff = prev - now
    if (diff < BigDecimal.ZERO) return null
    return diff.setScale(2, RoundingMode.HALF_UP).toPlainString()
}

private fun parseMoney(raw: String?): BigDecimal? {
    val text = raw?.trim().orEmpty()
    if (text.isEmpty()) return null
    return runCatching { BigDecimal(text) }.getOrNull()
}
