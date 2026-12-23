package cn.edu.sicnu.scnujw.core.remind

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/**
 * 超级岛 payload 与投影编解码（2.2.9）。
 *
 * payload 是纯字符串，出错时最多「岛不显示」，不影响通知本身 —— 但键名与结构一旦写歪，
 * 排查只能靠真机，所以这里把两条最要紧的结构约束钉住。
 */
class XiaomiIslandPayloadTest {

    private val now = 1_766_000_000_000L

    private fun parse(json: String): JSONObject = JSONObject(json).getJSONObject("param_v2")

    @Test
    fun `有倒计时时不放标题，压过的 deadline 整段不出现`() {
        val live = parse(
            XiaomiIslandPayload.build(
                business = "course",
                title = "数据结构",
                content = "A101",
                subContent = "08:10 开始",
                deadlineMs = now + 60_000,
                nowMs = now,
                progress = null,
                accentColor = "#19865C",
            ),
        )
        val area = live.getJSONObject("param_island").getJSONObject("bigIslandArea")
        val leftTop = area.getJSONObject("imageTextInfoLeft")
        assertFalse("有倒计时时让位给数字", leftTop.has("textInfo"))
        // 倒计时数字与进度条都在 bigIslandArea 这一层，与 imageTextInfoLeft 平级
        assertTrue(area.has("sameWidthDigitInfo"))
        assertEquals(now + 60_000, area.getJSONObject("sameWidthDigitInfo").getJSONObject("timerInfo").getLong("timerWhen"))

        val expired = parse(
            XiaomiIslandPayload.build(
                business = "course",
                title = "数据结构",
                content = "",
                subContent = "",
                deadlineMs = now - 1,
                nowMs = now,
                progress = 40,
                accentColor = "#19865C",
            ),
        )
        val expiredArea = expired.getJSONObject("param_island").getJSONObject("bigIslandArea")
        assertFalse("过期的倒计时会显示成负号", expiredArea.has("sameWidthDigitInfo"))
        assertTrue("无倒计时时标题要回来", expiredArea.getJSONObject("imageTextInfoLeft").has("textInfo"))
    }

    @Test
    fun `business 三种提醒各不相同`() {
        val names = ReminderKind.entries.map { XiaomiIslandPayload.businessOf(it) }
        assertEquals(names.size, names.distinct().size)
        assertEquals("library_reservation", XiaomiIslandPayload.businessOf(ReminderKind.LIBRARY))
    }
}

/** 投影编解码（2.2.9）：往返无损、坏数据整份丢弃。 */
class ReminderProjectionTest {

    private val exams = listOf(
        ExamSeed(
            date = LocalDate.of(2026, 12, 20),
            timeStart = LocalTime.of(9, 0),
            timeEnd = LocalTime.of(11, 0),
            course = "高等数学",
            room = "B213",
            seat = "27",
            term = "2026-2027-1",
        ),
    )

    private val reservations = listOf(
        ReservationSeed(
            id = "42",
            start = LocalDateTime.of(2026, 12, 18, 14, 0),
            end = LocalDateTime.of(2026, 12, 18, 16, 0),
            room = "3 楼",
            seat = "A-12",
        ),
    )

    @Test
    fun `编码解码往返一致`() {
        val snapshot = ReminderProjection.Snapshot("20230001", 1_700_000_000_000, exams, reservations)
        val decoded = ReminderProjection.decode(ReminderProjection.encode(snapshot))
        assertNotNull(decoded)
        assertEquals(snapshot, decoded)
    }

    @Test
    fun `缺字段或格式坏掉时整份返回 null`() {
        assertNull(ReminderProjection.decode(null))
        assertNull(ReminderProjection.decode(""))
        assertNull(ReminderProjection.decode("不是 JSON"))
        val noStudent = JSONObject()
            .put("v", 1)
            .put("student", "")
            .put("exams", org.json.JSONArray())
            .put("reservations", org.json.JSONArray())
            .toString()
        assertNull(ReminderProjection.decode(noStudent))
    }

    @Test
    fun `剪枝只留还没结束的条目`() {
        val snapshot = ReminderProjection.Snapshot("20230001", 0L, exams, reservations)
        val pruned = ReminderProjection.prune(snapshot, LocalDateTime.of(2026, 12, 19, 0, 0))
        assertTrue("12-20 的考试还在", pruned.exams.isNotEmpty())
        assertTrue("12-18 的预约已经结束", pruned.reservations.isEmpty())
    }
}

/** 文案（2.2.9）：胶囊短文本不超过 7 个字，正文不留「· ·」。 */
class ReminderCopyTest {

    private fun course(title: String, place: String = "1-B202", detail: String = "") = ReminderCandidate(
        kind = ReminderKind.COURSE,
        key = "k",
        at = LocalDateTime.of(2026, 10, 21, 8, 10),
        fireAt = LocalDateTime.of(2026, 10, 21, 7, 55),
        title = title,
        place = place,
        detail = detail,
        fingerprint = "f",
    )

    @Test
    fun `短文本不超过七个字`() {
        assertEquals("数据结构", ReminderCopy.short(course("数据结构")))
        assertEquals(7, ReminderCopy.short(course("马克思主义基本原理概论")).length)
        assertTrue(ReminderCopy.short(course("")).isNotBlank())
    }

    @Test
    fun `正文缺项时不留分隔符`() {
        assertEquals("08:10 开始", ReminderCopy.body(course("课", place = ""), "08:10 开始"))
        assertEquals(
            "1-B202 · 08:10 开始 · 张老师",
            ReminderCopy.body(course("课", detail = "张老师"), "08:10 开始"),
        )
    }

    @Test
    fun `三种提醒的标题各自带前缀`() {
        val exam = course("高等数学").copy(kind = ReminderKind.EXAM)
        val lib = course("A-12").copy(kind = ReminderKind.LIBRARY)
        assertTrue(ReminderCopy.title(exam).startsWith("考试"))
        assertTrue(ReminderCopy.title(lib).startsWith("图书馆预约"))
        assertEquals("数据结构", ReminderCopy.title(course("数据结构")))
    }
}
