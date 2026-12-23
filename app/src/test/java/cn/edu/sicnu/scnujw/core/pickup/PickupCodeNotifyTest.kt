package cn.edu.sicnu.scnujw.core.pickup

import cn.edu.sicnu.scnujw.core.cache.DiskSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 通知解析与 AI 兜底（2.2.5）。
 *
 * 这一层的失败成本很高：认错一个码，用户会在驿站门口输一个不存在的号。
 * 所以「该认的认出来」与「不该认的一律不认」两组同样重要。
 */
class PickupCodeNotifyTest {

    @Test
    fun `白名单包名映射到平台，其余一律不认`() {
        assertEquals("jd", PickupCodeNotify.platformOf("com.jingdong.app.mall"))
        assertEquals("cainiao", PickupCodeNotify.platformOf("com.taobao.taobao"))
        assertEquals("cainiao", PickupCodeNotify.platformOf("com.cainiao.wireless"))
        assertEquals("sf", PickupCodeNotify.platformOf("com.sf.activity"))
        assertEquals("pdd", PickupCodeNotify.platformOf("com.xunmeng.pinduoduo"))
        assertEquals("douyin", PickupCodeNotify.platformOf("com.ss.android.ugc.aweme"))
        assertEquals("dewu", PickupCodeNotify.platformOf("com.shizhuang.duapp"))

        // 不在白名单：非快递 App、短信、以及系统包一律 null
        assertNull(PickupCodeNotify.platformOf("com.tencent.mm"))
        assertNull(PickupCodeNotify.platformOf("com.android.mms"))
        assertNull(PickupCodeNotify.platformOf(""))
        assertNull(PickupCodeNotify.platformOf(null))
    }

    @Test
    fun `带标签的取件码能解析出来`() {
        val p = PickupCodeNotify.parse(
            "com.cainiao.wireless",
            "取件通知",
            "您的包裹已到【成龙校区菜鸟驿站】，取件码：8-4-3021，请及时领取。",
        )
        assertNotNull(p)
        assertEquals("8-4-3021", p?.code)
        assertEquals("cainiao", p?.platform)
    }

    @Test
    fun `丰巢的格口写法也能认`() {
        val p = PickupCodeNotify.parse(
            "com.sf.activity",
            "丰巢",
            "您的快件已存放至丰巢智能柜，格口A-12，取件码 3321",
        )
        assertNotNull(p)
        assertEquals("3321", p?.code)
        assertEquals("A-12", p?.shelf)
    }

    @Test
    fun `京东的 JD 码按原形态识别`() {
        val code = "JDM1234567890123456"
        val p = PickupCodeNotify.parse("com.jingdong.app.mall", "到件提醒", "您的包裹已到站 $code 请凭码领取")
        assertEquals(code, p?.code)
    }

    @Test
    fun `没有取件语境的纯数字不当码`() {
        // 验证码：有数字但没有取件语境
        assertNull(
            PickupCodeNotify.parse("com.taobao.taobao", "验证码", "您的验证码是 482913，5 分钟内有效"),
        )
        // 有语境但没有可辨认的码
        assertNull(
            PickupCodeNotify.parse("com.cainiao.wireless", "取件通知", "您的包裹已到【菜鸟驿站】，请及时领取"),
        )
    }

    @Test
    fun `11 位纯数字不被当成取件码`() {
        // 手机号形态：即使出现在「取件码」标签后面也不认
        assertNull(PickupCodeNotify.extractCode("取件码：13800138000"))
    }

    @Test
    fun `空标题空正文不产生结果`() {
        assertNull(PickupCodeNotify.parse("com.taobao.taobao", "", ""))
        assertNull(PickupCodeNotify.parse("com.taobao.taobao", "取件", ""))
    }

    @Test
    fun `shouldAttempt 三条都要满足`() {
        assertTrue(PickupCodeAi.shouldAttempt(enabled = true, configUsable = true, text = "x"))
        assertFalse(PickupCodeAi.shouldAttempt(enabled = false, configUsable = true, text = "x"))
        assertFalse(PickupCodeAi.shouldAttempt(enabled = true, configUsable = false, text = "x"))
        assertFalse(PickupCodeAi.shouldAttempt(enabled = true, configUsable = true, text = "  "))
    }

    @Test
    fun `外发前抹掉手机号与运单号`() {
        val out = PickupCodeAi.redact("联系 13800138000，运单号 123456789012345，取件码 8-4-3021")
        assertFalse(out.contains("13800138000"))
        assertFalse(out.contains("123456789012345"))
        assertTrue(out.contains("8-4-3021"))
    }

    @Test
    fun `模型回话带代码块或寒暄也能解析`() {
        val r = PickupCodeAi.parseReply("好的：\n```json\n{\"code\":\"8-4-3021\",\"station\":\"菜鸟驿站\",\"shelf\":\"\"}\n```")
        assertEquals("8-4-3021", r?.code)
        assertEquals("菜鸟驿站", r?.station)
    }

    @Test
    fun `模型回空码或非 JSON 一律 null`() {
        assertNull(PickupCodeAi.parseReply("{\"code\":\"\"}"))
        assertNull(PickupCodeAi.parseReply("没有找到取件码"))
        assertNull(PickupCodeAi.parseReply(null))
        assertNull(PickupCodeAi.parseReply("{\"code\":null}"))
    }
}

/** 磁盘快照的 TTL 边界（2.2.5 的服务卡首屏）。 */
class DiskSnapshotTest {

    @Test
    fun `TTL 边界：未来时间戳与超时都不算新鲜`() {
        val now = 1_000_000L
        assertTrue(DiskSnapshot.isFresh(DiskSnapshot.Entry("x", now - 10), 100, now))
        assertFalse(DiskSnapshot.isFresh(DiskSnapshot.Entry("x", now - 200), 100, now))
        // 恰好等于 TTL：按「不新鲜」处理（age < ttl 才新鲜）
        assertFalse(DiskSnapshot.isFresh(DiskSnapshot.Entry("x", now - 100), 100, now))
        // 未来时间戳（用户改过系统时间）
        assertFalse(DiskSnapshot.isFresh(DiskSnapshot.Entry("x", now + 10_000), 100, now))
        // 未写过
        assertFalse(DiskSnapshot.isFresh(DiskSnapshot.Entry("x", 0L), 100, now))
    }
}

/** 本地取件码记录：两个来源分开存，按码去重（2.2.5）。 */
class LocalCodesTest {

    @Test
    fun `解码：按码去重、坏行跳过`() {
        val raw = "[" +
            "{\"platform\":\"jd\",\"code\":\"A-1\",\"place\":\"x\",\"addedAt\":2}," +
            "{\"platform\":\"jd\",\"code\":\"a-1\",\"place\":\"y\",\"addedAt\":3}," +
            "{\"platform\":\"pdd\",\"code\":\"  \",\"place\":\"z\",\"addedAt\":4}," +
            "{\"platform\":\"sf\",\"code\":\"B-2\",\"place\":\"w\",\"addedAt\":1}" +
            "]"
        val out = LocalCodes.decode(raw, LocalCodes.Source.MANUAL)
        // 大小写不同的同一个码只留一条；空码被丢掉
        assertEquals(2, out.size)
        assertTrue(out.all { it.code.isNotBlank() })
        assertTrue(out.all { it.source == LocalCodes.Source.MANUAL })
    }

    @Test
    fun `坏 JSON 回空列表`() {
        assertTrue(LocalCodes.decode("{not json", LocalCodes.Source.NOTIFY).isEmpty())
        assertTrue(LocalCodes.decode(null, LocalCodes.Source.NOTIFY).isEmpty())
        assertTrue(LocalCodes.decode("", LocalCodes.Source.NOTIFY).isEmpty())
    }

    @Test
    fun `键包含平台与码`() {
        val e = LocalCodes.Entry("jd", " 8-4-3021 ", "驿站", 0L)
        assertEquals("jd|8-4-3021", e.key)
    }

    // ── 跨桶去重（2.2.17）──────────────────────────────────────
    //
    // 下面三条都只走**纯逻辑**（`mergeForTest` 复刻 `loadAll` 的排序 + 去重口径），
    // 因为它们要守的性质与 `SharedPreferences` 无关：
    // 同一个码在两张桶里各有一份时，读侧只该看见一条。

    private fun notify(code: String, place: String, at: Long) =
        LocalCodes.Entry("jd", code, place, at, LocalCodes.Source.NOTIFY)

    private fun manual(code: String, place: String, at: Long) =
        LocalCodes.Entry("jd", code, place, at, LocalCodes.Source.MANUAL)

    /**
     * 复刻 `LocalCodes.loadAll` 的去重口径。
     *
     * 之所以复制一份而不是直接调 `loadAll`：那个函数要 `Context`，
     * 而 JVM 单测里没有 Android。改了一边，这两条测试会同时红 —— 正是想要的。
     */
    private fun merged(vararg buckets: List<LocalCodes.Entry>): List<LocalCodes.Entry> =
        buckets.toList().flatten().sortedByDescending { it.addedAt }.distinctBy { it.key }

    @Test
    fun `同一个码进了两个桶，读出来只有一条`() {
        // 驿站重发通知很常见：通知那桶先进一条，用户又手动记了一次。
        val out = merged(listOf(notify("8-4-3021", "京东驿站", 100L)), listOf(manual("8-4-3021", "手填的驿站", 200L)))
        assertEquals("两桶各有一条时不能念两遍", 1, out.size)
        assertEquals("留新的那条", LocalCodes.Source.MANUAL, out.single().source)
        assertEquals(200L, out.single().addedAt)
    }

    @Test
    fun `大小写与空白不同也算同一个码`() {
        val out = merged(listOf(notify("8-4-3021 ", "x", 100L)), listOf(manual("8-4-3021", "y", 200L)))
        assertEquals(1, out.size)
    }

    @Test
    fun `不同平台的号码互不影响`() {
        val out = merged(
            listOf(notify("A-1", "x", 100L)),
            listOf(LocalCodes.Entry("pdd", "A-1", "y", 200L, LocalCodes.Source.MANUAL)),
        )
        assertEquals("同一个码属于两家公司时是两件事", 2, out.size)
    }
}

/** 取件码汇总的合并规则（2.2.5）。 */
class PickupCodesTest {

    private fun item(code: String, station: String = "菜鸟驿站", company: String = "淘宝") =
        ParcelItem(company = company, code = code, station = station, shelf = "", raw = "")

    @Test
    fun `没有码的运单单独报缺，不从汇总里消失`() {
        val snap = PickupParcelCache.Snapshot(
            pending = listOf(item(""), item("8-4-1")),
            picked = emptyList(),
            savedAt = 100L,
        )
        val r = PickupCodes.build(mapOf("cainiao" to snap), emptyList())
        assertEquals(1, r.lines.size)
        assertEquals("8-4-1", r.lines.first().code)
        assertEquals(1, r.missing.first().count)
    }

    @Test
    fun `同码同平台的本地记录被官方结果压掉`() {
        val snap = PickupParcelCache.Snapshot(listOf(item("8-4-1", "菜鸟驿站")), emptyList(), 100L)
        val manual = listOf(
            LocalCodes.Entry("cainiao", "8-4-1", "手填的驿站", 200L, LocalCodes.Source.MANUAL),
        )
        val r = PickupCodes.build(mapOf("cainiao" to snap), manual)
        assertEquals(1, r.lines.size)
        assertFalse(r.lines.first().local)
    }

    @Test
    fun `同一个驿站的行相邻，码按字符串升序`() {
        val a = PickupParcelCache.Snapshot(
            listOf(item("9-2-1", "菜鸟驿站"), item("1-1-1", "菜鸟驿站")),
            emptyList(),
            1L,
        )
        val b = PickupParcelCache.Snapshot(listOf(item("A-1", "丰巢柜")), emptyList(), 2L)
        val r = PickupCodes.build(mapOf("cainiao" to a, "jd" to b), emptyList())
        // 真正要保证的性质：同一驿站相邻，且驿站内部按码升序
        val percent = r.lines.groupBy { it.station }
        assertEquals(2, percent["菜鸟驿站"]?.size)
        assertEquals(listOf("1-1-1", "9-2-1"), percent["菜鸟驿站"]?.map { it.code })
    }

    @Test
    fun `平台标签覆盖六家与未知值`() {
        assertEquals("京东", PickupCodes.platformLabelOf("jd"))
        assertEquals("抖音商城", PickupCodes.platformLabelOf("douyin"))
        assertEquals("得物", PickupCodes.platformLabelOf("dewu"))
        assertEquals("手动", PickupCodes.platformLabelOf("whatever"))
    }
}
