package cn.edu.sicnu.scnujw.core.schedule

import android.content.Context
import cn.edu.sicnu.scnujw.core.ai.aiString
import cn.edu.sicnu.scnujw.core.ai.aiText
import cn.edu.sicnu.scnujw.core.jw.ScoreCache
import cn.edu.sicnu.scnujw.core.jwcxk.CourseSession
import cn.edu.sicnu.scnujw.core.jwcxk.UnitTimeTable
import cn.edu.sicnu.scnujw.core.net.CachedSchedule
import cn.edu.sicnu.scnujw.core.net.ScheduleCache
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.util.UUID

/**
 * 本地自定义课程（2.2.3）。
 *
 * 为什么要有这一层：教务课表是**只读**的 —— 学生自己加的课（实验补课、旁听、
 * 考研辅导班、社团排练）没地方放。AI 又要「改课表」的能力，能改的只能是这一层。
 * 桌面端同一件事叫「本地课表」，AI 的 `add_course/update_course/delete_course`
 * 也只动它。
 *
 * 三条硬约束：
 *  1. **不写进教务缓存**。`ScheduleCache` 是「教务说了什么」的快照，
 *     本地课混进去之后，下次「从教务刷新」会把它当旧数据覆盖掉，或者被当成教务数据展示。
 *     所以本地课单独存在 `scnu_local_courses`，读取时叠加。
 *  2. **只在当前学期显示**。历史学期（`readSemester`）是往届回顾，本地课没有学期归属。
 *  3. **id 带 `local:` 前缀**。AI 的写工具、详情页、删除入口都靠这个前缀区分
 *     「能改的」和「不能改的」，比另建一张映射表牢靠。
 */
data class LocalCourse(
    val id: String,
    val name: String,
    val teacher: String = "",
    val room: String = "",
    val campus: String = "",
    /** 1=周一 … 7=周日；0 = 单次课程（见 [date]）。 */
    val dayOfWeek: Int,
    val startPeriod: Int,
    val spanPeriods: Int,
    /** 周次集合；单次课程为空集。 */
    val weeks: Set<Int> = emptySet(),
    /** 单次课程的具体日期（`yyyy-MM-dd`）；周次型为空串。 */
    val date: String = "",
    val createdAt: Long = 0L,
) {
    val isSingle: Boolean get() = date.isNotBlank()
}

object LocalCourseStore {

    const val PREFS = "scnu_local_courses"

    private const val ID_PREFIX = "local:"

    fun newId(): String = ID_PREFIX + UUID.randomUUID().toString().take(8)

    fun isLocalId(id: String): Boolean = id.startsWith(ID_PREFIX)

    private fun key(ctx: Context): String =
        "courses_v1:" + (ScoreCache.profileCode(ctx) ?: "local")

    fun read(ctx: Context): List<LocalCourse> {
        val raw = runCatching {
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(key(ctx), null)
        }.getOrNull()
        return decode(raw)
    }

    fun write(ctx: Context, list: List<LocalCourse>) {
        runCatching {
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putString(key(ctx), encode(list))
                .apply()
        }
        LocalCourses.notifyChanged()
    }

    fun upsert(ctx: Context, course: LocalCourse) {
        val list = read(ctx)
        val next = if (list.any { it.id == course.id }) {
            list.map { if (it.id == course.id) course else it }
        } else {
            list + course
        }
        write(ctx, next)
    }

    fun remove(ctx: Context, id: String) {
        write(ctx, read(ctx).filterNot { it.id == id })
    }

    internal fun encode(list: List<LocalCourse>): String = JSONArray().also { arr ->
        list.forEach { c ->
            arr.put(
                JSONObject()
                    .put("id", c.id)
                    .put("name", c.name)
                    .put("teacher", c.teacher)
                    .put("room", c.room)
                    .put("campus", c.campus)
                    .put("day", c.dayOfWeek)
                    .put("start", c.startPeriod)
                    .put("span", c.spanPeriods)
                    .put("weeks", JSONArray().also { w -> c.weeks.sorted().forEach { w.put(it) } })
                    .put("date", c.date)
                    .put("at", c.createdAt),
            )
        }
    }.toString()

    internal fun decode(raw: String?): List<LocalCourse> {
        if (raw.isNullOrBlank()) return emptyList()
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val id = o.aiText("id") ?: return@mapNotNull null
            val name = o.aiText("name") ?: return@mapNotNull null
            val weeks = runCatching {
                val w = o.optJSONArray("weeks") ?: return@runCatching emptySet<Int>()
                (0 until w.length()).map { w.optInt(it) }.filter { it > 0 }.toSet()
            }.getOrDefault(emptySet())
            LocalCourse(
                id = id,
                name = name,
                teacher = o.aiString("teacher").orEmpty(),
                room = o.aiString("room").orEmpty(),
                campus = o.aiString("campus").orEmpty(),
                dayOfWeek = o.optInt("day", 1).coerceIn(0, 7),
                startPeriod = o.optInt("start", 1).coerceIn(1, 15),
                spanPeriods = o.optInt("span", 1).coerceIn(1, 15),
                weeks = weeks,
                date = o.aiString("date").orEmpty(),
                createdAt = o.optLong("at"),
            )
        }
    }
}

object LocalCourses {

    /**
     * 「本地课程变了几次」的计数。
     *
     * 用 Compose state 而不是回调：课表页、首页课程卡、平板右栏各有一份 `ScheduleViewModel`，
     * 逐个注册回调容易漏；让它们 `LaunchedEffect(revision)` 观察同一个数就够，
     * 谁在组合里谁就会重读。非 Compose 的消费者（小部件）走 [setListener]。
     */
    private val revisionState = androidx.compose.runtime.mutableIntStateOf(0)

    /** 读这个数即可让 Compose 在它变化时重组。 */
    val revision: Int get() = revisionState.intValue

    /** 本进程内「本地课程变了」的通知：小部件这类非 Compose 的消费者用。 */
    private var listener: (() -> Unit)? = null

    fun setListener(block: (() -> Unit)?) {
        listener = block
    }

    internal fun notifyChanged() {
        revisionState.intValue += 1
        listener?.invoke()
    }

    /**
     * 周次表达式 → 周次集合。空串返回空集（调用方回退成「整学期」）。
     *
     * 支持：
     *  - `"1-16"` / `"1~16"` / `"1-8,10-16"`
     *  - 单双周：`"1-16(单)"` / `"2-16(双)"` / `"1-16 单"`
     *  - 枚举：`"1,3,5,7"`
     *  - 单次：`"2026-12-15"` 会由 [weeksOfDate] 换算（见 [AiAction]），这里不收日期
     */
    fun parseWeeks(raw: String?, maxWeek: Int = MAX_WEEK): Set<Int> {
        val s = raw?.trim().orEmpty()
        if (s.isEmpty()) return emptySet()
        val odd = s.contains("单")
        val even = s.contains("双")
        val body = s.replace("单", " ").replace("双", " ").replace("(", " ").replace("）", " ")
            .replace(")", " ")
        val out = LinkedHashSet<Int>()
        body.split(',', '，', '、', ';', '；', ' ').forEach { part ->
            val t = part.trim()
            if (t.isEmpty()) return@forEach
            val range = Regex("(\\d+)\\s*[~～\\-—]\\s*(\\d+)").find(t)
            if (range != null) {
                val a = range.groupValues[1].toIntOrNull() ?: return@forEach
                val b = range.groupValues[2].toIntOrNull() ?: return@forEach
                if (a <= b && b - a <= MAX_WEEK) for (w in a..b) if (w in 1..maxWeek) out += w
                return@forEach
            }
            val single = t.toIntOrNull() ?: return@forEach
            if (single in 1..maxWeek) out += single
        }
        if (!odd && !even) return out
        return out.filter { if (odd) it % 2 == 1 else it % 2 == 0 }.toSet()
    }

    /** 某一天落在学期第几周（1 起）；`termStart` 缺失或早于开学返回 null。 */
    fun weekOfDate(termStart: String?, date: LocalDate): Int? {
        val start = termStart?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: return null
        if (date.isBefore(start)) return null
        val week = (java.time.temporal.ChronoUnit.DAYS.between(start, date) / 7).toInt() + 1
        return week.takeIf { it in 1..MAX_WEEK }
    }

    fun toSession(c: LocalCourse): CourseSession {
        val periods = c.spanPeriods.coerceAtLeast(1)
        return CourseSession(
            lessonId = c.id,
            name = c.name,
            dayOfWeek = c.dayOfWeek,
            startPeriod = c.startPeriod,
            spanPeriods = periods,
            weekStart = c.weeks.minOrNull() ?: 1,
            weekEnd = c.weeks.maxOrNull() ?: MAX_WEEK,
            startTime = UnitTimeTable.start(c.startPeriod),
            endTime = UnitTimeTable.end(c.startPeriod + periods - 1),
            campus = c.campus,
            room = c.room,
            teacher = c.teacher,
            weeks = c.weeks.ifEmpty { (1..MAX_WEEK).toSet() },
            local = true,
        )
    }

    /**
     * 教务快照 + 本地课程。没有快照但有本地课时也给一份最小快照
     * （学期名留空，周次靠调用方回退）—— 不然没登录就看自己的本地课都看不到。
     */
    fun merged(ctx: Context, cached: CachedSchedule? = ScheduleCache.read(ctx)): CachedSchedule? {
        val local = runCatching { LocalCourseStore.read(ctx) }.getOrDefault(emptyList())
        if (local.isEmpty()) return cached
        val sessions = (cached?.sessions.orEmpty() + local.map(::toSession))
        return if (cached == null) {
            CachedSchedule(
                studentCode = "",
                fetchedAt = 0L,
                semesterLabel = "",
                semesterId = null,
                termStart = null,
                weekIndex = 0,
                sessions = sessions,
            )
        } else {
            cached.copy(sessions = sessions)
        }
    }

    const val MAX_WEEK = 30
}
