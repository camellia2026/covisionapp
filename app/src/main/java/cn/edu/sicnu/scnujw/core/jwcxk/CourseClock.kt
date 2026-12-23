package cn.edu.sicnu.scnujw.core.jwcxk

/**
 * 课程时间的纯函数：节次/钟点文案 + 分钟换算。
 *
 * 课表页今日条、课程格子、首页今日卡、桌面小部件都读这套口径——
 * 只放「怎么算」，不放任何 Android / Compose 依赖，便于 JVM 单测。
 */

/** 节次文案：「第1节」/「第1-2节」。 */
fun periodLabelOf(session: CourseSession): String =
    if (session.spanPeriods > 1) {
        "第${session.startPeriod}-${session.startPeriod + session.spanPeriods - 1}节"
    } else {
        "第${session.startPeriod}节"
    }

/** 上课时间段：优先钟点（08:10-09:45），解析缺失时回退节次。 */
fun slotLabelOf(session: CourseSession): String {
    val start = session.startTime.trim()
    val end = session.endTime.trim()
    return if (start.isNotEmpty() && end.isNotEmpty()) {
        "${padClockOf(start)}-${padClockOf(end)}"
    } else {
        periodLabelOf(session)
    }
}

fun startMinutesOf(session: CourseSession): Int? =
    clockMinutesOf(session.startTime)
        ?: clockMinutesOf(UnitTimeTable.start(session.startPeriod))

fun endMinutesOf(session: CourseSession): Int? =
    clockMinutesOf(session.endTime)
        ?: clockMinutesOf(UnitTimeTable.end(session.startPeriod + session.spanPeriods - 1))

/** "08:10" / "8:10" → 490；空串或非法值 → null。 */
fun clockMinutesOf(raw: String): Int? {
    val parts = raw.trim().split(":")
    if (parts.size != 2) return null
    val hour = parts[0].toIntOrNull() ?: return null
    val minute = parts[1].toIntOrNull() ?: return null
    if (hour !in 0..23 || minute !in 0..59) return null
    return hour * 60 + minute
}

/** "8:10" → "08:10"；解析失败原样返回（宁可显示原文，不要吞掉）。 */
fun padClockOf(raw: String): String {
    val parts = raw.trim().split(":")
    if (parts.size != 2) return raw
    val hour = parts[0].toIntOrNull() ?: return raw
    val minute = parts[1].toIntOrNull() ?: return raw
    return "%02d:%02d".format(hour, minute)
}
