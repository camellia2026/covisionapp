package cn.edu.sicnu.scnujw.core.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 更新提示语（2.2.13）。
 *
 * 关键约束是**同一版本每次显示同一句**：用户关掉再打开若看到不同文案，
 * 会觉得这个 App 在耍他。所以取法是 versionCode 取模，不是随机。
 */
class UpdatePromptsTest {

    @Test
    fun `至少十句`() {
        assertTrue("提示语应该够多，避免同一个人反复看到同一句", UpdatePrompts.all.size >= 10)
    }

    @Test
    fun `同一版本永远取到同一句`() {
        val first = UpdatePrompts.lineFor(20214)
        repeat(20) {
            assertEquals(first, UpdatePrompts.lineFor(20214))
        }
    }

    @Test
    fun `不同版本会走到不同句子`() {
        // 不要求两两不同（取模必然有碰撞），但相邻版本应该分散开
        val sample = (20210L..20225L).map { UpdatePrompts.lineFor(it) }.toSet()
        assertTrue("16 个版本只命中 ${sample.size} 句，分散度过低", sample.size >= 8)
    }

    @Test
    fun `取到的句子都非空`() {
        UpdatePrompts.all.forEach { assertTrue(it.isNotBlank()) }
    }

    @Test
    fun `强制更新用一句独立的、不卖萌的话`() {
        // 强制时用户没得选，说清原因比营造气氛重要
        assertTrue(UpdatePrompts.requiredLine().isNotBlank())
        assertTrue(UpdatePrompts.requiredLine() !in UpdatePrompts.all)
    }

    @Test
    fun `负版本号与极大版本号不会越界`() {
        UpdatePrompts.lineFor(-1)
        UpdatePrompts.lineFor(Long.MAX_VALUE)
    }
}
