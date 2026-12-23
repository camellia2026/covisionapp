package cn.edu.sicnu.scnujw.core.remind

import cn.edu.sicnu.scnujw.core.jw.ExamRow
import cn.edu.sicnu.scnujw.core.wsl.libic.MyReservation
import cn.edu.sicnu.scnujw.core.wsl.libic.parseLibicDateTime

/**
 * 外部数据 → 提醒用的纯数据（2.2.9）。
 *
 * 三处输入各有各的坑，都在这里一次性处理掉，`ReminderPlanner` 不碰任何解析：
 *
 * | 来源 | 坑 | 处理 |
 * |---|---|---|
 * | 考试页 `ExamRow` | 日期/时间已经是解析过的 `LocalDate`/`LocalTime`，只缺学期码 | 直接搬，空科目丢 |
 * | 图书馆 `MyReservation` | `startTime`/`endTime` 是**字符串**，格式随接口变 | [parseLibicDateTime] 失败即丢弃，**不猜** |
 * | 课表 `CourseSession` | 已经带解析好的钟点 | 由 `ReminderPlanner` 直接消费，不经这里 |
 *
 * 「坏数据丢弃」而不是「当作今天/当作现在」：一条错时刻的提醒比没有提醒更糟 ——
 * 它会在学生正在上课的时候响，让人不敢相信后面的提醒。
 */
object ReminderSeeds {

    /** 考试：科目为空的行没有提醒价值，丢弃。 */
    fun exams(rows: List<ExamRow>): List<ExamSeed> = rows.mapNotNull { row ->
        val course = row.course.trim()
        if (course.isEmpty()) return@mapNotNull null
        if (!row.timeEnd.isAfter(row.timeStart)) return@mapNotNull null
        ExamSeed(
            date = row.date,
            timeStart = row.timeStart,
            timeEnd = row.timeEnd,
            course = course.take(60),
            room = row.room.trim().take(80),
            seat = row.seat.trim().take(24),
            term = row.term,
        )
    }

    /** 图书馆：时间串解析不出来就丢；结束不晚于开始的也丢。 */
    fun reservations(rows: List<MyReservation>): List<ReservationSeed> = rows.mapNotNull { row ->
        val start = parseLibicDateTime(row.startTime) ?: return@mapNotNull null
        val end = parseLibicDateTime(row.endTime) ?: return@mapNotNull null
        if (!end.isAfter(start)) return@mapNotNull null
        ReservationSeed(
            id = row.resvId.toString(),
            start = start,
            end = end,
            room = row.roomName.trim().take(60),
            seat = row.deviceName.trim().take(40),
        )
    }
}
