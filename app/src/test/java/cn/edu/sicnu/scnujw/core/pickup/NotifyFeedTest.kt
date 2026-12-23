package cn.edu.sicnu.scnujw.core.pickup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「消息集成」的环形缓冲规则（2.2.20）。
 *
 * 只测不碰 Context 的那一半（[NotifyFeed.withNewEntry]）：这个项目没有 Robolectric，
 * 而 `record` 要 SharedPreferences。真正会出问题的也正是这几条规则 ——
 * 上限、旧记录被丢、序号唯一、脱敏。
 *
 * 序号那一条不是洁癖：界面拿它做 LazyColumn 的 key，撞了会**整页崩**
 * （`Key ... was already used`），而同一毫秒来两条同包名同判定的通知是真实存在的
 * （调试包里刷屏的系统通知）。
 */
class NotifyFeedTest {

    private fun entry(
        pkg: String = "com.taobao.taobao",
        verdict: Verdict = Verdict.RegexHit,
        at: Long = 1_000L,
    ) = FeedEntry(
        at = at,
        pkg = pkg,
        platform = "淘宝",
        title = "取件码 8-2-3021",
        body = "请凭取件码到菜鸟驿站取件",
        verdict = verdict,
    )

    @Test
    fun `新记录排在最前，序号比已有的都大`() {
        val old = listOf(entry().copy(seq = 7L), entry().copy(seq = 3L))
        val next = NotifyFeed.withNewEntry(old, entry(pkg = "新的"))
        assertEquals(3, next.size)
        assertEquals("新的", next[0].pkg)
        // 取「当前最大 + 1」：不是 4（那会跟已有的 7 撞），也不是从头数
        assertEquals(8L, next[0].seq)
    }

    @Test
    fun `空缓冲里第一条的序号是 1`() {
        assertEquals(1L, NotifyFeed.withNewEntry(emptyList(), entry())[0].seq)
    }

    @Test
    fun `同一毫秒同包名同判定的两条也拿到不同序号`() {
        var list = emptyList<FeedEntry>()
        repeat(5) { list = NotifyFeed.withNewEntry(list, entry(at = 1_000L)) }
        assertEquals(5, list.size)
        // 这就是当初要加的：光靠 at + verdict + pkg 这五条会完全一样
        assertEquals(5, list.map { it.seq }.toSet().size)
    }

    @Test
    fun `超过上限丢最旧的，不是丢最新的`() {
        var list = emptyList<FeedEntry>()
        repeat(NotifyFeed.MAX + 10) { i ->
            list = NotifyFeed.withNewEntry(list, entry(pkg = "p$i", at = i.toLong()))
        }
        assertEquals(NotifyFeed.MAX, list.size)
        // 最新的那条还在第一位，最早的一条被挤掉了
        assertEquals("p109", list.first().pkg)
        assertEquals("p10", list.last().pkg)
        assertTrue(list.none { it.pkg == "p0" })
    }

    @Test
    fun `写入前会再脱敏一次`() {
        val raw = entry().copy(
            title = "取件码 13800138000",
            body = "运单号 123456789012345678 已到站",
        )
        val stored = NotifyFeed.withNewEntry(emptyList(), raw).first()
        assertTrue("手机号应当被替换掉", "13800138000" !in stored.title)
        assertTrue("长单号应当被替换掉", "123456789012345678" !in stored.body)
    }

    @Test
    fun `命中判定决定 onlyCodes 过滤看到什么`() {
        assertEquals(
            listOf(true, true, true, false, false),
            listOf(
                Verdict.RegexHit,
                Verdict.AiHit,
                Verdict.Stored,
                Verdict.AiMiss,
                Verdict.NotWhitelisted,
            ).map { entry(verdict = it).hasCode },
        )
    }
}
