package cn.edu.sicnu.scnujw.core.remind

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * 通知 id 的取法（2.2.10）。
 *
 * 2.2.9 用的是「按顺序占 0/1/2 号槽 + 清理时只清 0 号」：同一候选重算可能换槽
 * （「原地更新」退化成「新开一条」），而占在 1、2 号位的通知永远清不掉。
 * 改成按指纹取模之后，这三条性质必须同时成立，缺一条都会退回旧毛病。
 *
 * 这个类的测试跑在纯 JVM 上：`ReminderNotificationBuilder` 本身是 Android 侧的 object，
 * 但 `notificationId` 只依赖指纹字符串与 kind，可以在 JVM 单测里直接调。
 */
class ReminderNotificationIdTest {

    private val now = LocalDate.of(2026, 10, 21)

    private fun candidate(
        kind: ReminderKind = ReminderKind.COURSE,
        key: String = "course:L1:490:2026-10-21",
        at: java.time.LocalDateTime = now.atTime(8, 10),
    ) = ReminderCandidate(
        kind = kind,
        key = key,
        at = at,
        fireAt = at.minusMinutes(15),
        title = "数据结构",
        place = "1-B202",
        detail = "",
        fingerprint = ReminderFingerprint.of("20230001", kind, key, at),
    )

    @Test
    fun `同一候选任何时候都是同一个 id`() {
        val c = candidate()
        val first = cn.edu.sicnu.scnujw.ui.remind.ReminderNotificationBuilder.notificationId(c)
        // 用等价的新对象再算一次（模拟「引擎再次醒来」）
        val again = candidate()
        val second = cn.edu.sicnu.scnujw.ui.remind.ReminderNotificationBuilder.notificationId(again)
        assertEquals("必须幂等，否则每次都新开一条", first, second)
    }

    @Test
    fun `不同候选落不同 id`() {
        val a = candidate(key = "course:L1:490:2026-10-21")
        val b = candidate(key = "course:L2:490:2026-10-21")
        val idA = cn.edu.sicnu.scnujw.ui.remind.ReminderNotificationBuilder.notificationId(a)
        val idB = cn.edu.sicnu.scnujw.ui.remind.ReminderNotificationBuilder.notificationId(b)
        assertNotEquals(idA, idB)
    }

    @Test
    fun `三种 kind 的 id 段互不重叠`() {
        val course = cn.edu.sicnu.scnujw.ui.remind.ReminderNotificationBuilder.allIds(ReminderKind.COURSE)
        val exam = cn.edu.sicnu.scnujw.ui.remind.ReminderNotificationBuilder.allIds(ReminderKind.EXAM)
        val library = cn.edu.sicnu.scnujw.ui.remind.ReminderNotificationBuilder.allIds(ReminderKind.LIBRARY)
        assertTrue("课程段与考试段不能相交", course.intersect(exam.toSet()).isEmpty())
        assertTrue("考试段与图书馆段不能相交", exam.intersect(library.toSet()).isEmpty())
        assertTrue("课程段与图书馆段不能相交", course.intersect(library.toSet()).isEmpty())
        // 避开已用的 4201（WslBind）与 1001–1005
        assertEquals(4301, course.first)
        assertTrue("不能撞上 4201", course.none { it == 4201 })
        assertTrue("不能落进 1001–1005", (course + exam + library).none { it in 1001..1005 })
    }

    @Test
    fun `任何候选的 id 都落在自己那一类的区间里`() {
        ReminderKind.entries.forEach { kind ->
            val range = cn.edu.sicnu.scnujw.ui.remind.ReminderNotificationBuilder.allIds(kind)
            repeat(200) { i ->
                val c = candidate(kind = kind, key = "k-$i")
                val id = cn.edu.sicnu.scnujw.ui.remind.ReminderNotificationBuilder.notificationId(c)
                assertTrue("$kind #$i 的 id $id 不在 $range 内", id in range)
            }
        }
    }
}
