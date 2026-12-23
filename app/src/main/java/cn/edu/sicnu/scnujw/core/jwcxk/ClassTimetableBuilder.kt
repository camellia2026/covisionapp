package cn.edu.sicnu.scnujw.core.jwcxk

/**
 * `lesson-search` 行 → 单班周课表（纯 Kotlin，不 import Android/org.json）。
 *
 * 契约（`design/class_table_plan.md` §5.2）：
 *  - 去重键 `(lessonId, day, start, end, room)`——**必须含 room**，否则 999901 的
 *    `人工智能素养` 周二 8~9 节两个实验教室（测试楼A301/A304）会丢一块。
 *  - 同键的周次取并集（print-data 会把不连续周次拆成多行）。
 *  - 不同 lessonId 即使课程名相同也不合并。
 *  - `scheduleText` 为空的行进 `unscheduled`，不画格子。
 *  - 排序 `day, startPeriod, room, name`，保证网格叠放稳定。
 */
object ClassTimetableBuilder {

    fun build(rows: List<LessonRow>, adminClass: AdminClass): ClassTimetable {
        if (rows.isEmpty()) {
            return ClassTimetable.EMPTY.copy(
                classId = adminClass.id,
                classCode = adminClass.code,
                className = adminClass.nameZh,
            )
        }

        val lessonInfo = LinkedHashMap<String, LessonInfo>(rows.size)
        val unscheduled = ArrayList<UnscheduledLesson>()
        // key -> 可合并的 session 草稿
        val merged = LinkedHashMap<String, Draft>()
        var parseErrors = 0
        var entryCount = 0

        for (row in rows) {
            val lessonId = row.id.toString()
            val name = row.courseName.ifBlank { row.teachingClassName }
            lessonInfo[lessonId] = LessonInfo(
                courseCode = row.courseCode,
                teachingClassName = row.teachingClassName,
                credits = row.credits,
            )

            val text = row.scheduleText?.trim().orEmpty()
            if (text.isEmpty()) {
                unscheduled += UnscheduledLesson(
                    lessonId = lessonId,
                    name = name,
                    teachingClassName = row.teachingClassName,
                    teachers = row.teachers.joinToString("、"),
                )
                continue
            }

            val parsed = ScheduleTextParser.parse(text)
            parseErrors += parsed.errors
            entryCount += parsed.entries.size
            for (entry in parsed.entries) {
                val key = "$lessonId|${entry.day}|${entry.startUnit}|${entry.endUnit}|${entry.room}"
                val draft = merged[key]
                if (draft == null) {
                    merged[key] = Draft(
                        lessonId = lessonId,
                        name = name,
                        entry = entry,
                        teacher = row.teachers.joinToString("、"),
                    )
                } else {
                    draft.weeks.addAll(entry.weeks)
                }
            }
        }

        val sessions = merged.values.map { d ->
            val weeks = d.weeks.toSortedSet()
            CourseSession(
                lessonId = d.lessonId,
                name = d.name,
                dayOfWeek = d.entry.day,
                startPeriod = d.entry.startUnit,
                spanPeriods = d.entry.span,
                weekStart = weeks.first(),
                weekEnd = weeks.last(),
                startTime = UnitTimeTable.start(d.entry.startUnit),
                endTime = UnitTimeTable.end(d.entry.startUnit + d.entry.span - 1),
                campus = d.entry.campus,
                room = d.entry.room,
                teacher = d.teacher,
                weeks = weeks,
            )
        }.sortedWith(
            compareBy<CourseSession>(
                { it.dayOfWeek },
                { it.startPeriod },
                { it.room },
                { it.name },
            )
        )

        val maxPeriod = sessions
            .maxOfOrNull { it.startPeriod + it.spanPeriods - 1 }
            ?.coerceIn(1, 15) ?: 15

        return ClassTimetable(
            classId = adminClass.id,
            classCode = adminClass.code,
            className = adminClass.nameZh,
            sessions = sessions,
            unscheduled = unscheduled.sortedBy { it.name },
            lessonInfo = lessonInfo,
            rowCount = rows.size,
            entryCount = entryCount,
            parseErrors = parseErrors,
            maxPeriod = maxPeriod,
        )
    }

    private class Draft(
        val lessonId: String,
        val name: String,
        val entry: TimetableEntry,
        val teacher: String,
    ) {
        val weeks: java.util.TreeSet<Int> = java.util.TreeSet<Int>().apply { addAll(entry.weeks) }
    }
}
