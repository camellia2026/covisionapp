package cn.edu.sicnu.scnujw.core.jwcxk

import java.text.Normalizer
import java.util.Locale

/**
 * `lesson-search` 行 + 该楼教室字典 → 教室占用（纯 Kotlin）。
 *
 * 契约（`design/class_table_plan.md` §5.3）：
 *  - 教室名归一化：NFKC 全半角 → 去所有空白 → 大写 → 剥校区前缀（长词优先）。
 *    **不剥楼名、不剥括号**（去括号会把唯一命中 768 降到 761、多义 12 升到 21）。
 *  - 只保留归一化名能在该楼字典中命中的 entry；未命中的计入 `unmatchedEntries`，
 *    交给页脚如实显示，不静默吞掉。
 *  - entry 在 `start..end` 每个 unit 落一格（索引由 UI 在选中周过滤时建）。
 *  - 不输出任何行政班字段；行政班名只能来自调用方选中的 [AdminClass]。
 */
object RoomOccupancyBuilder {

    private val CAMPUS_PREFIXES = listOf(
        "狮子山校区",
        "成龙校区",
        "遂宁校区",
        "狮子山",
        "成龙",
        "遂宁",
    ).sortedByDescending { it.length }

    private val ONLINE_HINTS = listOf("线上", "线下", "校外", "自主")

    /** 纯本地归一化，与 `/student/ws/room/` 下的接口无关。 */
    fun normalizeRoom(raw: String): String {
        if (raw.isBlank()) return ""
        val nfkc = Normalizer.normalize(raw, Normalizer.Form.NFKC)
        val compact = nfkc.filterNot { it.isWhitespace() || it == '\u3000' }
        var upper = compact.uppercase(Locale.ROOT)
        for (prefix in CAMPUS_PREFIXES) {
            if (upper.startsWith(prefix)) {
                upper = upper.removePrefix(prefix)
                break
            }
        }
        return upper
    }

    fun build(
        rows: List<LessonRow>,
        rooms: List<RoomInfo>,
        buildingId: Long = 0,
        buildingName: String = "",
    ): RoomOccupancy {
        // 归一化名 → 字典行；同楼重复名称取第一条（详情保留该条原始名）
        val byNormalized = LinkedHashMap<String, RoomInfo>(rooms.size)
        for (room in rooms) {
            val key = normalizeRoom(room.name)
            if (key.isEmpty()) continue
            byNormalized.putIfAbsent(key, room)
        }

        val merged = LinkedHashMap<String, EntryDraft>()
        var parseErrors = 0
        var matchedEntries = 0
        var unmatchedEntries = 0
        var onlineOrOther = 0

        for (row in rows) {
            val text = row.scheduleText?.trim().orEmpty()
            if (text.isEmpty()) continue
            val parsed = ScheduleTextParser.parse(text)
            parseErrors += parsed.errors
            val lessonId = row.id.toString()
            val name = row.courseName.ifBlank { row.teachingClassName }
            val teachers = row.teachers.joinToString("、")
            for (entry in parsed.entries) {
                val rawRoom = entry.room.trim()
                if (rawRoom.isEmpty() || ONLINE_HINTS.any { rawRoom.contains(it) }) {
                    onlineOrOther++
                    continue
                }
                val info = byNormalized[normalizeRoom(rawRoom)]
                if (info == null) {
                    unmatchedEntries++
                    continue
                }
                matchedEntries++
                val key = "$lessonId|${entry.day}|${entry.startUnit}|${entry.endUnit}|" +
                    "${info.name}|${entry.group ?: -1}"
                val draft = merged[key]
                if (draft == null) {
                    merged[key] = EntryDraft(
                        room = info.name,
                        day = entry.day,
                        start = entry.startUnit,
                        end = entry.endUnit,
                        weeks = java.util.TreeSet<Int>().apply { addAll(entry.weeks) },
                        lessonId = lessonId,
                        courseName = name,
                        teachers = teachers,
                        teachingClassName = row.teachingClassName,
                        group = entry.group,
                    )
                } else {
                    draft.weeks.addAll(entry.weeks)
                }
            }
        }

        val entries = merged.values.map { d ->
            RoomEntry(
                room = d.room,
                day = d.day,
                start = d.start,
                end = d.end,
                weeks = d.weeks,
                lessonId = d.lessonId,
                courseName = d.courseName,
                teachers = d.teachers,
                teachingClassName = d.teachingClassName,
                group = d.group,
            )
        }.sortedWith(
            compareBy<RoomEntry>(
                { it.room },
                { it.day },
                { it.start },
                { it.courseName },
            )
        )

        val maxPeriod = entries.maxOfOrNull { it.end }?.coerceIn(1, 15) ?: 15

        return RoomOccupancy(
            buildingId = buildingId,
            buildingName = buildingName,
            rooms = rooms.sortedWith(compareBy({ it.name }, { it.id })),
            entries = entries,
            rowCount = rows.size,
            entryCount = matchedEntries,
            unmatchedEntries = unmatchedEntries,
            parseErrors = parseErrors,
            onlineOrOtherCount = onlineOrOther,
            maxPeriod = maxPeriod,
        )
    }

    private class EntryDraft(
        val room: String,
        val day: Int,
        val start: Int,
        val end: Int,
        val weeks: java.util.TreeSet<Int>,
        val lessonId: String,
        val courseName: String,
        val teachers: String,
        val teachingClassName: String,
        val group: Int?,
    )
}
