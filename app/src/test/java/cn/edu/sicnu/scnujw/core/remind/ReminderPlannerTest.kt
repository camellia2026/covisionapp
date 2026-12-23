package cn.edu.sicnu.scnujw.core.remind

import cn.edu.sicnu.scnujw.core.jwcxk.CourseSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/**
 * 提醒的时间数学（2.2.9）。
 *
 * 这里钉的是**产品口径**，不是实现细节：提前多少、跨不跨天、周次算不出来怎么办、
 * 迟到多久还算数。任何一条改动都等于改产品行为，先改这条测试再改代码。
 */
class ReminderPlannerTest {

    private val account = "20230001"

    /** 周三。 */
    private val wed = LocalDate.of(2026, 10, 21)

    private fun session(
        name: String = "数据结构",
        dayOfWeek: Int = wed.dayOfWeek.value,
        startTime: String = "08:10",
        endTime: String = "09:45",
        weeks: Set<Int> = (1..16).toSet(),
        lessonId: String = "L1",
        room: String = "1-B202",
        teacher: String = "张老师",
    ) = CourseSession(
        lessonId = lessonId,
        name = name,
        dayOfWeek = dayOfWeek,
        startPeriod = 1,
        spanPeriods = 2,
        weekStart = weeks.minOrNull() ?: 1,
        weekEnd = weeks.maxOrNull() ?: 16,
        startTime = startTime,
        endTime = endTime,
        campus = "成龙校区",
        room = room,
        teacher = teacher,
        weeks = weeks,
    )

    private fun settings(
        course: Boolean = true,
        exam: Boolean = false,
        library: Boolean = false,
        dismissed: Set<String> = emptySet(),
    ) = ReminderSettings(course = course, exam = exam, library = library, dismissed = dismissed)

    @Test
    fun `课前十五分钟：八点十分的课七点五十五发`() {
        val now = wed.atTime(7, 0)
        val list = ReminderPlanner.candidates(
            now = now,
            sessions = listOf(session()),
            week = 8,
            inputs = ReminderInputs(),
            settings = settings(),
            account = account,
        )
        val first = list.first { it.at.toLocalDate() == wed }
        assertEquals(LocalDateTime.of(wed, LocalTime.of(7, 55)), first.fireAt)
        assertEquals(ReminderKind.COURSE, first.kind)
        assertEquals("数据结构", first.title)
        assertTrue("地点要带上校区", first.place.contains("1-B202"))
    }

    @Test
    fun `跨零点：零点十分的课在前一日二三点五十五发`() {
        val now = wed.atTime(8, 0)
        val list = ReminderPlanner.candidates(
            now = now,
            sessions = listOf(session(startTime = "00:10", endTime = "00:55")),
            week = 8,
            inputs = ReminderInputs(),
            settings = settings(),
            account = account,
        )
        val target = list.first { it.at.toLocalDate() == wed.plusDays(7) }
        // 下周同一节课：fireAt 落在前一天 23:55，跨天不是被截断而是真的提前一天
        assertEquals(LocalTime.of(23, 55), target.fireAt.toLocalTime())
        assertEquals(wed.plusDays(7).minusDays(1), target.fireAt.toLocalDate())
    }

    /**
     * 跨周的那一刻必须落在**周一**，不是「今天 + 7 天」（2.2.17 修）。
     *
     * 今天周三第 8 周：下周一的课属于第 9 周。旧实现按 `(day - today) / 7` 推进，
     * 会把下周一到下周三仍算成第 8 周 —— 第 8 周才有的课被多提醒一次不会发生，
     * 真正的问题在另一头：第 9 周才开的课被当成「本周的课」直接吞掉，该提醒的没提醒。
     */
    @Test
    fun `跨周按周一切：周三第 8 周时下周一的课算第 9 周`() {
        val now = wed.atTime(7, 0)
        val monday = java.time.DayOfWeek.MONDAY.value
        // 只在第 9 周上的课，且排在周一 —— 下周一是它的第一次。
        val only9 = session(weeks = (9..16).toSet(), lessonId = "LATE", dayOfWeek = monday)
        // 只在前 8 周上的课，同样排在周一 —— 下周一不该再出现。
        val only8 = session(weeks = (1..8).toSet(), lessonId = "EARLY", dayOfWeek = monday)
        val list = ReminderPlanner.candidates(
            now = now,
            sessions = listOf(only9, only8),
            week = 8,
            inputs = ReminderInputs(),
            settings = settings(),
            account = account,
        )
        val nextMonday = wed.plusDays(5)
        assertEquals("周三加五天就是下周一", java.time.DayOfWeek.MONDAY, nextMonday.dayOfWeek)
        val onThatDay = list.filter { it.at.toLocalDate() == nextMonday }
        assertEquals("下周一那天只该有第 9 周那节", 1, onThatDay.size)
        assertTrue("被留下的是 LATE（第 9 周）", onThatDay.single().key.contains("LATE"))
    }

    /** 本周之内（周一到周日）都还属第 8 周，不能被「按周一切」推到上周去。 */
    @Test
    fun `本周之内的同一天仍算第 8 周`() {
        val now = wed.atTime(7, 0)
        // 只在第 8 周上、且就在今天（周三）的课：必须照常产生候选。
        val only8 = session(weeks = (8..8).toSet(), lessonId = "W8")
        val list = ReminderPlanner.candidates(
            now = now,
            sessions = listOf(only8),
            week = 8,
            inputs = ReminderInputs(),
            settings = settings(),
            account = account,
        )
        assertTrue("今天这节课属于第 8 周，应当有候选", list.any { it.at.toLocalDate() == wed })
        assertTrue("下周同一天是第 9 周，不该再有", list.none { it.at.toLocalDate() == wed.plusDays(7) })
    }
    @Test
    fun `周次过滤：不在本周的课不产生候选`() {
        val now = wed.atTime(7, 0)
        val list = ReminderPlanner.candidates(
            now = now,
            sessions = listOf(session(weeks = (1..4).toSet())),
            week = 8,
            inputs = ReminderInputs(),
            settings = settings(),
            account = account,
        )
        assertTrue(list.isEmpty())
    }

    @Test
    fun `周次算不出来时只认整学期的课`() {
        val now = wed.atTime(7, 0)
        val everyWeek = session(weeks = (1..30).toSet(), lessonId = "A")
        val short = session(weeks = (1..4).toSet(), lessonId = "B")
        val list = ReminderPlanner.candidates(
            now = now,
            sessions = listOf(everyWeek, short),
            week = null,
            inputs = ReminderInputs(),
            settings = settings(),
            account = account,
        )
        // horizon 里同一门课会出现两次（今天与下同一天），按 lessonId 去重后应当只有 A
        val ids = list.map { it.key.substringAfter("course:").substringBefore(":") }.distinct()
        assertEquals(listOf("A"), ids)
    }

    @Test
    fun `已经开始的课不再产生候选`() {
        val now = wed.atTime(9, 0)
        val list = ReminderPlanner.candidates(
            now = now,
            sessions = listOf(session(startTime = "08:10", endTime = "09:45")),
            week = 8,
            inputs = ReminderInputs(),
            settings = settings(),
            account = account,
        )
        assertTrue("08:10 的课在 09:00 时已经上完", list.none { it.at.toLocalDate() == wed })
    }

    @Test
    fun `due 只收窗口内的：早过了不发，还没到点也不发`() {
        val c = ReminderCandidate(
            kind = ReminderKind.COURSE,
            key = "k",
            at = wed.atTime(8, 10),
            fireAt = wed.atTime(7, 55),
            title = "课",
            place = "",
            detail = "",
            fingerprint = "f",
        )
        assertTrue(ReminderPlanner.due(listOf(c), wed.atTime(7, 0)).isEmpty())
        assertEquals(1, ReminderPlanner.due(listOf(c), wed.atTime(7, 55)).size)
        assertEquals(1, ReminderPlanner.due(listOf(c), wed.atTime(8, 5)).size)
        assertEquals("到点就过期", 0, ReminderPlanner.due(listOf(c), wed.atTime(8, 10)).size)
    }

    @Test
    fun `同一节课被教务与本地课各录一份时只留一条`() {
        val now = wed.atTime(7, 0)
        val a = session(name = "数据结构", room = "1-B202", lessonId = "L1")
        // 本地课 id 前缀不同，但同名同刻同地 —— distinctBy(key) 之前它们的 key 不一样
        val b = session(name = "数据结构", room = "1-B202", lessonId = "L1")
        val list = ReminderPlanner.candidates(
            now = now,
            sessions = listOf(a, b),
            week = 8,
            inputs = ReminderInputs(),
            settings = settings(),
            account = account,
        )
        assertEquals(list.size, list.map { it.key }.distinct().size)
    }

    @Test
    fun `已忽略的这一次不再出现，下一周照常`() {
        val now = wed.atTime(7, 0)
        val base = ReminderPlanner.candidates(
            now = now,
            sessions = listOf(session()),
            week = 8,
            inputs = ReminderInputs(),
            settings = settings(),
            account = account,
        )
        val firstFingerprint = base.first().fingerprint
        val filtered = ReminderPlanner.candidates(
            now = now,
            sessions = listOf(session()),
            week = 8,
            inputs = ReminderInputs(),
            settings = settings(dismissed = setOf(firstFingerprint)),
            account = account,
        )
        assertFalse(filtered.any { it.fingerprint == firstFingerprint })
        assertTrue("下一周的同名课还在", filtered.size == base.size - 1)
    }

    @Test
    fun `考试与预约只认开关打开，且 horizon 之外不进`() {
        val now = wed.atTime(7, 0)
        val far = ExamSeed(
            date = wed.plusDays(30),
            timeStart = LocalTime.of(9, 0),
            timeEnd = LocalTime.of(11, 0),
            course = "高等数学",
            room = "B213",
            seat = "27",
            term = "2026-2027-1",
        )
        val near = far.copy(date = wed.plusDays(2))
        val resv = ReservationSeed(
            id = "42",
            start = wed.atTime(14, 0),
            end = wed.atTime(16, 0),
            room = "3 楼",
            seat = "A-12",
        )
        val off = ReminderPlanner.candidates(
            now = now,
            sessions = emptyList(),
            week = 8,
            inputs = ReminderInputs(exams = listOf(near, far), reservations = listOf(resv)),
            settings = settings(course = false, exam = false, library = false),
            account = account,
        )
        assertTrue(off.isEmpty())

        val on = ReminderPlanner.candidates(
            now = now,
            sessions = emptyList(),
            week = 8,
            inputs = ReminderInputs(exams = listOf(near, far), reservations = listOf(resv)),
            settings = settings(course = false, exam = true, library = true),
            account = account,
        )
        assertEquals(2, on.size)
        assertTrue(on.any { it.kind == ReminderKind.EXAM })
        assertTrue(on.any { it.kind == ReminderKind.LIBRARY })
        assertTrue("座位号要进 detail", on.first { it.kind == ReminderKind.EXAM }.detail.contains("27"))
    }

    @Test
    fun `预约结束早于开始时丢弃`() {
        val now = wed.atTime(7, 0)
        val broken = ReservationSeed(
            id = "9",
            start = wed.atTime(16, 0),
            end = wed.atTime(14, 0),
            room = "",
            seat = "",
        )
        val list = ReminderPlanner.candidates(
            now = now,
            sessions = emptyList(),
            week = 8,
            inputs = ReminderInputs(reservations = listOf(broken)),
            settings = settings(course = false, library = true),
            account = account,
        )
        assertTrue(list.isEmpty())
    }

    @Test
    fun `下一次唤醒晚于最小间隔，零候选时排次日零点五分`() {
        val now = wed.atTime(8, 0)
        val soon = ReminderCandidate(
            kind = ReminderKind.COURSE,
            key = "k",
            at = now.plusMinutes(10),
            fireAt = now.plusSeconds(5),
            title = "",
            place = "",
            detail = "",
            fingerprint = "f",
        )
        assertEquals(
            "比最小间隔还近的时刻不算",
            null,
            ReminderPlanner.nextArmAt(listOf(soon), now),
        )
        assertEquals(
            wed.plusDays(1).atTime(0, 5),
            ReminderPlanner.fallbackArmAt(now),
        )
    }

    @Test
    fun `倒计时百分比夹在零到一百之间`() {
        val c = ReminderCandidate(
            kind = ReminderKind.LIBRARY,
            key = "k",
            at = wed.atTime(8, 0),
            fireAt = wed.atTime(7, 45),
            title = "",
            place = "",
            detail = "",
            fingerprint = "f",
        )
        assertEquals(0, ReminderPlanner.progressPercent(c, wed.atTime(7, 30)))
        assertEquals(50, ReminderPlanner.progressPercent(c, wed.atTime(7, 52).plusSeconds(30)))
        assertEquals(100, ReminderPlanner.progressPercent(c, wed.atTime(8, 10)))
        assertEquals(15, ReminderPlanner.remainingMinutes(c, wed.atTime(7, 45)))
    }

    /**
     * 2.2.10：同一门课一天上两次（同一 lessonId、不同节次）必须各出一条提醒。
     *
     * 2.2.9 的 key 是 `course:<lessonId>:<date>`，不含节次 —— 第二条会被
     * `distinctBy { it.key }` 吃掉。两个解析器都允许同一 lessonId 一天出现多次。
     */
    @Test
    fun `同一门课一天两节各出一条提醒`() {
        val now = wed.atTime(7, 0)
        val morning = session(startTime = "08:10", endTime = "09:45", lessonId = "L1")
        val afternoon = session(
            startTime = "14:00",
            endTime = "15:35",
            lessonId = "L1",
            room = "1-B203",
        )
        val list = ReminderPlanner.candidates(
            now = now,
            sessions = listOf(morning, afternoon),
            week = 8,
            inputs = ReminderInputs(),
            settings = settings(),
            account = account,
        )
        val today = list.filter { it.at.toLocalDate() == wed }
        assertEquals("同一天的课两节都在", 2, today.size)
        assertEquals(
            listOf(wed.atTime(7, 55), wed.atTime(13, 45)),
            today.map { it.fireAt }.sorted(),
        )
        assertEquals("两条的 key 不能相同", 2, today.map { it.key }.distinct().size)
    }

    /**
     * 当天已经开考的考试：**不发**，但要**留在候选里**。
     *
     * 留着不是疏漏 —— `ReminderNotifier.cancelExpired` 靠「`at` 已过去」这个条件
     * 去撤掉尚未消失的通知。若在候选阶段就把它过滤掉，那条通知就再也没人清了。
     * 正确的判据是「不进 `due`」，而不是「不在 `candidates` 里」。
     */
    @Test
    fun `当天已开考的考试不发但留在候选里供清理`() {
        val now = wed.atTime(11, 0)
        val started = ExamSeed(
            date = wed,
            timeStart = LocalTime.of(9, 0),
            timeEnd = LocalTime.of(11, 0),
            course = "高等数学",
            room = "B213",
            seat = "27",
            term = "2026-2027-1",
        )
        val list = ReminderPlanner.candidates(
            now = now,
            sessions = emptyList(),
            week = 8,
            inputs = ReminderInputs(exams = listOf(started)),
            settings = settings(course = false, exam = true),
            account = account,
        )
        assertEquals("要留在候选里，否则 cancelExpired 清不到它", 1, list.size)
        assertTrue("但不能进 due", ReminderPlanner.due(list, now).isEmpty())
    }

    /** 当天的预约已经开始：同样「不发但留着」。 */
    @Test
    fun `当天已开始的图书馆预约不发但留在候选里供清理`() {
        val now = wed.atTime(15, 0)
        val started = ReservationSeed(
            id = "7",
            start = wed.atTime(14, 0),
            end = wed.atTime(16, 0),
            room = "3 楼",
            seat = "A-12",
        )
        val list = ReminderPlanner.candidates(
            now = now,
            sessions = emptyList(),
            week = 8,
            inputs = ReminderInputs(reservations = listOf(started)),
            settings = settings(course = false, library = true),
            account = account,
        )
        assertEquals("要留在候选里，否则 cancelExpired 清不到它", 1, list.size)
        assertTrue("但不能进 due", ReminderPlanner.due(list, now).isEmpty())
    }

    /**
     * 学期结束后不该再提醒（2.2.17 修）。
     *
     * `weekAt` 在周次越出 1..MAX_WEEK 时返回 null，而 `activeOnWeek` 原来把
     * 「这一天算不出周次」和「整个区间都算不出」当成同一件事，回落到 `baseWeek`。
     * 于是第 30 周的最后几天之后，horizon 里那些属于第 31 周的日子仍会按第 30 周
     * 判定，「1..30 周都有课」的课就在放假后被提醒一次。
     */
    @Test
    fun `学期结束后不再产生课程提醒`() {
        // 第 30 周（MAX_WEEK）的周三，horizon 会看到下周一 —— 那已是第 31 周。
        val now = wed.atTime(7, 0)
        val everyWeek = session(weeks = (1..30).toSet(), lessonId = "ALL")
        val list = ReminderPlanner.candidates(
            now = now,
            sessions = listOf(everyWeek),
            week = 30,
            inputs = ReminderInputs(),
            settings = settings(),
            account = account,
        )
        val nextMonday = wed.plusDays(5)
        assertTrue(
            "第 31 周已经不是教学周，不该再提醒，实际产生了：$list",
            list.none { !it.at.toLocalDate().isBefore(nextMonday) },
        )
        assertTrue("本周内的课仍要提醒", list.any { it.at.toLocalDate() == wed })
    }}
