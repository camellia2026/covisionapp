package cn.edu.sicnu.scnujw.core.jwcxk

/**
 * `scheduleText.dateTimePlaceText.text` 的纯 Kotlin 解析器（无 Android 依赖）。
 *
 * 单行语法（`design/class_table_plan.md` §5.1）：
 *
 * ```
 * [#k ]<weeks>周 星期<X> <u1>[~u2]节 [<campus> ]<room>
 * ```
 *
 * - 行之间用 `;` / `；` / 换行分隔；**不按逗号拆行**（逗号既可能是周次分隔，
 *   也可能是教室/描述的一部分）。
 * - `(单)` / `(双)` 只作用于它所在的那一段：`6~8(双),9~12` = `{6,8,9,10,11,12}`。
 * - `#k` 是并行分组，不是顺序课。
 * - 多教室仅在「2 段、第二段纯数字、第一段以数字结尾」时展开
 *   （`第一实验楼北412，414` → `…412` + `…414`）；"线上上课，线上资源，线上学习"
 *   这类描述不拆。
 *
 * 解析失败只计数，不抛异常；调用方（[ClassTimetableBuilder] / [RoomOccupancyBuilder]）
 * 决定如何展示 partial 结果。
 */
data class TimetableEntry(
    val weeks: Set<Int>,
    val day: Int,
    val startUnit: Int,
    val endUnit: Int,
    val campus: String,
    val room: String,
    val group: Int?,
    val raw: String,
) {
    val span: Int get() = endUnit - startUnit + 1
}

data class ScheduleTextParseResult(
    val entries: List<TimetableEntry>,
    val errors: Int,
)

object ScheduleTextParser {

    private val LINE_SPLIT = Regex("[;；\\r\\n]+")

    /** 周次段：数字、区间符号、逗号、单双周括号；到「周」结束（容忍「第5~18周」） */
    private val WEEK_SPEC = Regex("^第?([0-9\\s,，、~～\\-—–()（）单双]+?)周")

    private val WEEKDAY = Regex("^星期([一二三四五六日天])")

    /** `10~11节` / `2~2节` / `1节`（容忍「第10~11节」） */
    private val UNIT = Regex("^第?(\\d+)\\s*(?:[~～\\-—–]\\s*(\\d+))?\\s*节")

    /** `5~18` / `7~9(单)` / `12` */
    private val WEEK_PART = Regex("^(\\d+)\\s*(?:[~～\\-—–]\\s*(\\d+))?$")

    /** `(单)` / `（双）` / `(单周)`；只影响所在段 */
    private val PARITY = Regex("[（(]\\s*([单双])(?:周)?\\s*[）)]")

    private val ROOM_DIGITS = Regex("\\d+$")

    private val WHOLE_NUMBER = Regex("\\d+")

    /** 长词优先，避免 `狮子山校区` 被 `狮子山` 截断 */
    private val CAMPUS_TOKENS: List<Pair<String, String>> = listOf(
        "狮子山校区" to "狮子山校区",
        "成龙校区" to "成龙校区",
        "遂宁校区" to "遂宁校区",
        "狮子山" to "狮子山校区",
        "成龙" to "成龙校区",
        "遂宁" to "遂宁校区",
    ).sortedByDescending { it.first.length }

    fun parse(text: String?): ScheduleTextParseResult {
        if (text.isNullOrBlank()) return ScheduleTextParseResult(emptyList(), 0)
        val entries = ArrayList<TimetableEntry>()
        var errors = 0
        for (rawLine in LINE_SPLIT.split(text)) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue
            val parsed = parseLine(line)
            if (parsed.isNullOrEmpty()) {
                errors++
            } else {
                entries += parsed
            }
        }
        return ScheduleTextParseResult(entries, errors)
    }

    /** 返回 1..n 条（多教室展开）；语法不合法返回 null */
    private fun parseLine(line: String): List<TimetableEntry>? {
        var rest = line
        var group: Int? = null
        Regex("^#(\\d+)\\s*").find(rest)?.let {
            group = it.groupValues[1].toIntOrNull()
            rest = rest.substring(it.range.last + 1).trim()
        }

        val weekMatch = WEEK_SPEC.find(rest) ?: return null
        val weeks = parseWeeks(weekMatch.groupValues[1])
        if (weeks.isEmpty()) return null
        rest = rest.substring(weekMatch.range.last + 1).trim()

        val dayMatch = WEEKDAY.find(rest) ?: return null
        val day = dayOf(dayMatch.groupValues[1]) ?: return null
        rest = rest.substring(dayMatch.range.last + 1).trim()

        val unitMatch = UNIT.find(rest) ?: return null
        val start = unitMatch.groupValues[1].toIntOrNull() ?: return null
        val end = unitMatch.groupValues[2].toIntOrNull() ?: start
        if (start !in 1..30 || end !in start..30) return null
        rest = rest.substring(unitMatch.range.last + 1).trim()

        var campus = ""
        var roomText = rest
        for ((token, normalized) in CAMPUS_TOKENS) {
            if (!roomText.startsWith(token)) continue
            val after = roomText.substring(token.length)
            // 语法是 `[<campus> ]<room>`：校区 token 后必须是空白或行尾，
            // 否则可能是教室名的一部分（例如「成龙路教学点」）。
            if (after.isEmpty() || after.first().isWhitespace()) {
                campus = normalized
                roomText = after.trim()
                break
            }
        }

        return expandRooms(roomText).map { room ->
            TimetableEntry(weeks, day, start, end, campus, room, group, line)
        }
    }

    private fun dayOf(c: String): Int? = when (c) {
        "一" -> 1
        "二" -> 2
        "三" -> 3
        "四" -> 4
        "五" -> 5
        "六" -> 6
        "日", "天" -> 7
        else -> null
    }

    /**
     * 解析周次段。逗号分段，每段独立处理 `(单)` / `(双)`；
     * 单段也可以是单周次 `12`。
     */
    internal fun parseWeeks(spec: String): Set<Int> {
        if (spec.isBlank()) return emptySet()
        val out = java.util.TreeSet<Int>()
        spec.split(',', '，', '、').forEach { raw ->
            val part = raw.trim()
            if (part.isEmpty()) return@forEach
            val parity = PARITY.find(part)?.groupValues?.get(1)
            val clean = PARITY.replace(part, "").trim()
            val m = WEEK_PART.find(clean) ?: return@forEach
            val a = m.groupValues[1].toIntOrNull() ?: return@forEach
            val b = m.groupValues[2].toIntOrNull() ?: a
            if (a !in 1..40 || b !in 1..40 || a > b) return@forEach
            for (w in a..b) {
                if (parity == "单" && w % 2 == 0) continue
                if (parity == "双" && w % 2 == 1) continue
                out += w
            }
        }
        return out
    }

    /**
     * 多教室展开：仅当恰好 2 段、第二段纯数字、第一段以数字结尾。
     * 其余含逗号的文本原样保留（线上描述不拆）。
     */
    internal fun expandRooms(room: String): List<String> {
        val trimmed = room.trim()
        if (trimmed.isEmpty()) return listOf("")
        val parts = trimmed.split('，', ',').map { it.trim() }
        if (parts.size == 2) {
            val first = parts[0]
            val second = parts[1]
            if (first.isNotEmpty() && WHOLE_NUMBER.matches(second) &&
                ROOM_DIGITS.containsMatchIn(first)
            ) {
                val prefix = first.replace(ROOM_DIGITS, "")
                if (prefix.isNotEmpty()) return listOf(first, prefix + second)
            }
        }
        return listOf(trimmed)
    }
}
