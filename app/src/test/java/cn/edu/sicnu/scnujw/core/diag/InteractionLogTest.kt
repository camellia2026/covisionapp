package cn.edu.sicnu.scnujw.core.diag

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

/**
 * 交互日志的纯函数部分（2.2.4）。
 *
 * 最重要的一条是 [InteractionLog.nodeOf]：`webauth?url=…&sid=…` 这类路由把会话参数放在
 * query 里，原样落盘等于把 sid 写进日志文件。这一条一旦坏了，整个功能的信任前提就没了。
 */
class InteractionLogTest {

    init {
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Shanghai"))
    }

    @Test
    fun `路由剥掉 query，只留节点名`() {
        assertEquals("home", InteractionLog.nodeOf("home"))
        assertEquals("webauth", InteractionLog.nodeOf("webauth?url=https%3A%2F%2Fx&sid=ABC123"))
        assertEquals("libic/cas", InteractionLog.nodeOf("libic/cas?url=https://a"))
        assertEquals("", InteractionLog.nodeOf(null))
        assertEquals("", InteractionLog.nodeOf(""))
        assertFalse(InteractionLog.nodeOf("devbrowse?url=https://x").contains("url"))
    }

    @Test
    fun `行格式稳定，含时间 类型 节点 操作 目标`() {
        val at = java.time.LocalDateTime.of(2026, 12, 10, 9, 12, 11)
            .atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        val line = InteractionLog.renderEntry(
            InteractionLog.Entry(
                at = at,
                kind = InteractionLog.Kind.ACTION,
                node = "home.card.swipe",
                op = "",
                target = "TOMORROW",
            ),
            withDay = false,
        )
        assertEquals("- 09:12:11 action  home.card.swipe  target=TOMORROW", line)
    }

    @Test
    fun `带 op 与 result 的行`() {
        val at = java.time.LocalDateTime.of(2026, 12, 10, 23, 5, 1)
            .atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        val line = InteractionLog.renderEntry(
            InteractionLog.Entry(
                at = at,
                kind = InteractionLog.Kind.WRITE,
                node = "local_courses",
                op = "delete",
                target = "local:aa01",
                result = "ok",
            ),
        )
        assertTrue(line.startsWith("- 23:05:01 write "))
        assertTrue(line.contains("op=delete"))
        assertTrue(line.contains("target=local:aa01"))
        assertTrue(line.contains("result=ok"))
        assertTrue(line.contains("2026-12-10"))
    }

    @Test
    fun `日期分节按本地日`() {
        val at = java.time.LocalDateTime.of(2026, 12, 10, 0, 0, 1)
            .atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        assertEquals("2026-12-10", InteractionLog.dayOf(at))
    }

    @Test
    fun `体积文案分档`() {
        assertEquals("512 B", InteractionLog.sizeLabel(512))
        assertEquals("2 KB", InteractionLog.sizeLabel(2048))
        assertEquals("1.5 MB", InteractionLog.sizeLabel((1.5 * 1024 * 1024).toLong()))
    }
}
