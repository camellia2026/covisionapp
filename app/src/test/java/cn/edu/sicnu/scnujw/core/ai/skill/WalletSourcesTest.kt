package cn.edu.sicnu.scnujw.core.ai.skill

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 钱包余额的序列化与空态（2.2.18）。
 *
 * 读盘部分要 `Context`，靠真机走查；这里锁的是「模型看到的那份 JSON 长什么样」——
 * 那层一旦错了，模型就会拿错字段、或者把「没有数据」当成「余额是 0」。
 */
class WalletSourcesTest {

    private fun item(
        kind: String,
        label: String,
        balance: String,
        savedAt: Long,
        stale: Boolean = false,
        note: String = "",
    ) = AiSources.WalletItem(kind, label, balance, savedAt, stale, note)

    @Test
    fun `全空时按空处理，不抛`() {
        val w = AiSources.Wallets()
        assertTrue(w.isEmpty)
        // 空集合序列化出来仍然是合法 JSON —— 调用方靠 count 判断，
        // 不靠「字段存不存在」（模型容易把 null 念成 0）。
        val json = JSONObject(AiSources.walletsJson(w))
        assertEquals(0, json.getInt("count"))
        assertEquals(0, json.getJSONArray("wallets").length())
        assertTrue(json.getBoolean("ok"))
    }

    @Test
    fun `逐项展开且顺序稳定：一卡通 → 电费 → 淋浴 → 饮水`() {
        val w = AiSources.Wallets(
            vcard = item("vcard", "一卡通", "23.50", 0L),
            electricity = listOf(
                item("electric", "电费（宿舍）", "12.00", 0L),
                item("electric", "电费（门面）", "8.00", 0L),
            ),
            shower = item("shower", "淋浴热水钱包", "5.20", 0L),
            water = item("water", "饮水账户", "1.00", 0L),
        )
        val arr = JSONObject(AiSources.walletsJson(w)).getJSONArray("wallets")
        assertEquals(5, arr.length())
        assertEquals("vcard", arr.getJSONObject(0).getString("kind"))
        assertEquals("electric", arr.getJSONObject(1).getString("kind"))
        assertEquals("electric", arr.getJSONObject(2).getString("kind"))
        assertEquals("shower", arr.getJSONObject(3).getString("kind"))
        assertEquals("water", arr.getJSONObject(4).getString("kind"))
        // 两个电费账户必须分开念，不能被合并成一条
        assertEquals("电费（宿舍）", arr.getJSONObject(1).getString("label"))
        assertEquals("电费（门面）", arr.getJSONObject(2).getString("label"))
    }

    @Test
    fun `ageHours 用毫秒差换算，没有时间戳时给 -1`() {
        val now = System.currentTimeMillis()
        val fresh = item("shower", "淋浴热水钱包", "5.20", now - 2 * 3_600_000L)
        val unknown = item("vcard", "一卡通", "1.00", 0L)
        val arr = JSONObject(
            AiSources.walletsJson(AiSources.Wallets(vcard = unknown, shower = fresh)),
        ).getJSONArray("wallets")
        // 顺序：vcard 在前
        assertEquals(-1.0, arr.getJSONObject(0).getDouble("ageHours"), 0.001)
        assertEquals(2.0, arr.getJSONObject(1).getDouble("ageHours"), 0.5)
    }

    @Test
    fun `stale 原样透传，不由序列化层改判`() {
        val w = AiSources.Wallets(
            vcard = item("vcard", "一卡通", "1.00", 0L, stale = false),
            electricity = listOf(item("electric", "电费", "2.00", 0L, stale = true, note = "读表日 2026-12-01")),
        )
        val arr = JSONObject(AiSources.walletsJson(w)).getJSONArray("wallets")
        assertFalse(arr.getJSONObject(0).getBoolean("stale"))
        assertTrue(arr.getJSONObject(1).getBoolean("stale"))
        assertEquals("读表日 2026-12-01", arr.getJSONObject(1).getString("note"))
    }

    @Test
    fun `只填一类时其余字段仍为空，isEmpty 判据正确`() {
        assertTrue(AiSources.Wallets(vcard = item("vcard", "一卡通", "1", 0L)).isEmpty.not())
        assertTrue(AiSources.Wallets(electricity = listOf(item("electric", "电费", "1", 0L))).isEmpty.not())
        assertTrue(AiSources.Wallets(shower = item("shower", "淋浴", "1", 0L)).isEmpty.not())
        assertTrue(AiSources.Wallets(water = item("water", "饮水", "1", 0L)).isEmpty.not())
    }
}
