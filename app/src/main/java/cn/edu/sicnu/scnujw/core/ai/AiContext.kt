package cn.edu.sicnu.scnujw.core.ai

import android.content.Context
import cn.edu.sicnu.scnujw.core.calendar.AcademicCalendarRepository
import cn.edu.sicnu.scnujw.core.jw.ExamParser
import cn.edu.sicnu.scnujw.core.jw.LearnProgress
import cn.edu.sicnu.scnujw.core.jw.ProgressParser
import cn.edu.sicnu.scnujw.core.jw.ScoreCache
import cn.edu.sicnu.scnujw.core.jw.ScoreParser
import cn.edu.sicnu.scnujw.core.jw.ScoreRow
import cn.edu.sicnu.scnujw.core.jw.StudentInfoParser
import cn.edu.sicnu.scnujw.core.jwcxk.TeachingWeek
import cn.edu.sicnu.scnujw.core.net.ScheduleCache
import cn.edu.sicnu.scnujw.core.plan.CurriculumRepository
import cn.edu.sicnu.scnujw.core.plan.CurriculumScheme
import cn.edu.sicnu.scnujw.core.plan.JwPlanBridge
import cn.edu.sicnu.scnujw.core.plan.PlanProgressStore
import cn.edu.sicnu.scnujw.core.todo.TodoDay
import cn.edu.sicnu.scnujw.core.todo.TodoStore
import java.time.LocalDate

/**
 * 拼进系统提示词的「当前学业上下文」（2.2.2 起）。
 *
 * 为什么要有它：2.1.9 的内置提示词里明写了「你不能查看学生的真实课表与成绩」，
 * 而端上又没有工具调用 —— 于是学生问「我绩点多少」，模型只能让他自己报数。
 * 桌面端解决这件事的办法是把学业摘要拼进 `systemContext`（`store.ts` 的 `parts.push`），
 * 这一份就是它的 Android 版本。
 *
 * 三条纪律：
 *  1. **只用本机已有的缓存**。这里不发任何网络请求：一次对话不该偷偷触发五六个教务请求，
 *     也不该把「登录失效」变成一句莫名其妙的回答。缓存为空就老实不写那一段。
 *  2. **一段失败不拖累整段**。每段各自 runCatching，缺的只是那一段。
 *  3. **纯函数可测**。[render] 只吃 [Loader] 里填好的字符串，JVM 单测直接喂假数据。
 *
 * 隐私边界：拼进去的都是学生自己的数据，随消息发给**他自己配置的**模型服务商
 * （配置页已说明）。不写学号、不写身份证、不写任何 Cookie。
 */
object AiContext {

    /** 整段上限：再长会把真正的问题挤到上下文后面，也白烧 token。 */
    const val MAX_CHARS = 1200

    /** 课表里最多列几门课（去重后）。 */
    const val MAX_COURSES = 30

    /** 近期待办最多列几条。 */
    const val MAX_TODOS = 10

    /** 近期考试最多列几场。 */
    const val MAX_EXAMS = 5

    /** 待办往前看几天。 */
    const val TODO_HORIZON_DAYS = 14L

    /** 一段上下文。空字符串代表「本机没有这一段数据」。 */
    data class Loader(
        val profile: String = "",
        val credits: String = "",
        val modules: String = "",
        val timetable: String = "",
        val todos: String = "",
        val exams: String = "",
        val calendar: String = "",
    )

    /**
     * 把各段拼成最终文本。
     *
     * 顺序按「模型最容易用得上的在前」：身份 → 学分/GPA → 模块缺口 → 课表 → 待办 → 考试 → 校历。
     * 超 [MAX_CHARS] 时**从后往前**丢整段（校历最先丢、身份最后丢），而不是把中间截成半句 ——
     * 半句数据比没有数据更容易被模型误读。
     */
    fun render(parts: Loader): String {
        val ordered = listOf(
            parts.profile,
            parts.credits,
            parts.modules,
            parts.timetable,
            parts.todos,
            parts.exams,
            parts.calendar,
        ).map { it.trim() }.filter { it.isNotEmpty() }
        if (ordered.isEmpty()) return ""

        val kept = ArrayList<String>(ordered.size)
        var length = 0
        for (line in ordered) {
            val next = if (kept.isEmpty()) line.length else length + 1 + line.length
            if (next > MAX_CHARS) break
            kept += line
            length = next
        }
        return kept.joinToString("\n")
    }

    /** 读本机快照拼上下文。调用方负责切到 IO 线程。 */
    fun read(ctx: Context, today: LocalDate = LocalDate.now()): String = render(load(ctx, today))

    internal fun load(ctx: Context, today: LocalDate): Loader {
        val owner = runCatching { ScoreCache.profileCode(ctx) }.getOrNull()
        val scheme = runCatching { CurriculumRepository.load(ctx) }.getOrNull()
        val info = runCatching {
            ScoreCache.readPage(ctx, ScoreCache.Keys.STUDENT_INFO)?.let { StudentInfoParser.parse(it.html) }
        }.getOrNull()
        val learn = runCatching {
            ScoreCache.readPage(ctx, ScoreCache.Keys.PROGRESS)
                ?.let { ProgressParser.parse(it.html) }
                ?.takeIf { it.categories.isNotEmpty() }
        }.getOrNull()
        val scores = runCatching { ScoreCache.readElectScores(ctx)?.data }.getOrNull().orEmpty()

        return Loader(
            profile = profileLine(scheme, info?.grade),
            credits = creditsLine(scores, learn),
            modules = modulesLine(ctx, scheme, learn, owner),
            timetable = timetableLine(ctx, today),
            todos = todosLine(ctx, owner, today),
            exams = examsLine(ctx, today),
            calendar = calendarLine(ctx, today),
        )
    }

    /* ─────────────────────────── 各段 ─────────────────────────── */

    private fun profileLine(scheme: CurriculumScheme?, infoGrade: String?): String {
        if (scheme == null) return ""
        val parts = buildList {
            scheme.major.takeIf { it.isNotBlank() }?.let { add(it) }
            scheme.college.takeIf { it.isNotBlank() }?.let { add(it) }
            (scheme.grade.takeIf { it > 0 }?.toString() ?: infoGrade?.takeIf { it.isNotBlank() })
                ?.let { add("$it 级") }
        }
        return if (parts.isEmpty()) "" else "专业：" + parts.joinToString(" ")
    }

    private fun creditsLine(scores: List<ScoreRow>, learn: LearnProgress?): String {
        val summary = scores.takeIf { it.isNotEmpty() }?.let { runCatching { ScoreParser.summary(it) }.getOrNull() }
        val parts = buildList {
            if (summary != null && summary.gpa > 0.0) {
                add("加权绩点 ${fmt2(summary.gpa)}（4.0 制，已出成绩 ${summary.count} 门）")
            }
            if (learn != null && learn.totalRequired > 0.0) {
                add("已获学分 ${fmt1(learn.totalEarned)}/${fmt1(learn.totalRequired)}")
            } else if (summary != null && summary.credits > 0.0) {
                add("已获学分 ${fmt1(summary.credits)}")
            }
        }
        return if (parts.isEmpty()) "" else "学业：" + parts.joinToString("；")
    }

    private fun modulesLine(
        ctx: Context,
        scheme: CurriculumScheme?,
        learn: LearnProgress?,
        owner: String?,
    ): String {
        if (scheme == null) return ""
        val progress = runCatching {
            PlanProgressStore.load(ctx, owner = owner, knownIds = scheme.courses.map { it.id }.toSet())
        }.getOrNull().orEmpty()
        val modules = runCatching { JwPlanBridge.modulesFrom(scheme, learn, progress) }.getOrNull().orEmpty()
        val gaps = modules.filter { it.remaining > 0.0 }
        if (gaps.isEmpty()) return ""
        return "模块剩余：" + gaps.joinToString("；") { m ->
            "${m.shortLabel} 还差 ${fmt1(m.remaining)}（已修 ${fmt1(m.earned)}/${fmt1(m.required)}）"
        }
    }

    private fun timetableLine(ctx: Context, today: LocalDate): String {
        val cached = runCatching { ScheduleCache.read(ctx) }.getOrNull() ?: return ""
        if (cached.sessions.isEmpty()) return ""
        val week = TeachingWeek.weekOf(cached.termStart, cached.weekIndex, today) ?: cached.weekIndex
        val names = cached.sessions.map { it.name.trim() }.filter { it.isNotEmpty() }.distinct()
        if (names.isEmpty()) return ""
        val shown = names.take(MAX_COURSES)
        val suffix = if (names.size > shown.size) "（共 ${names.size} 门，以下按开课顺序）" else ""
        return "当前第 $week 教学周$suffix：" + shown.joinToString("、")
    }

    private fun todosLine(ctx: Context, owner: String?, today: LocalDate): String {
        val doc = runCatching { TodoStore.load(ctx, owner = owner) }.getOrNull() ?: return ""
        val horizon = today.plusDays(TODO_HORIZON_DAYS)
        val open = ArrayList<Pair<LocalDate, String>>()
        var day = today
        while (!day.isAfter(horizon) && open.size < MAX_TODOS) {
            val view = runCatching { TodoDay.view(doc, day, today) }.getOrNull() ?: break
            view.items.filter { !it.done }.forEach { open += day to it.text }
            day = day.plusDays(1)
        }
        if (open.isEmpty()) return ""
        return "近 $TODO_HORIZON_DAYS 天待办：" + open.take(MAX_TODOS).joinToString("；") { (d, text) ->
            "$text（${d.monthValue}/${d.dayOfMonth}）"
        }
    }

    private fun examsLine(ctx: Context, today: LocalDate): String {
        val page = runCatching { ScoreCache.readPage(ctx, ScoreCache.Keys.EXAMS) }.getOrNull() ?: return ""
        val rows = runCatching {
            ExamParser.parse(page.html, page.meta1.orEmpty(), page.meta2.orEmpty())
        }.getOrNull().orEmpty()
        if (rows.isEmpty()) return ""
        val upcoming = rows.filter { !it.date.isBefore(today) }.sortedBy { it.startAt }.take(MAX_EXAMS)
        if (upcoming.isEmpty()) return ""
        return "近期考试：" + upcoming.joinToString("；") { e ->
            val clock = "%02d:%02d".format(e.timeStart.hour, e.timeStart.minute)
            val where = e.room.takeIf { it.isNotBlank() }?.let { " $it" }.orEmpty()
            "${e.course}（${e.date.monthValue}/${e.date.dayOfMonth} $clock$where）"
        }
    }

    private fun calendarLine(ctx: Context, today: LocalDate): String {
        val cal = runCatching { AcademicCalendarRepository.load(ctx) }.getOrNull() ?: return ""
        val semester = cal.semesters.firstOrNull { it.weekOf(today) != null } ?: return ""
        val week = semester.weekOf(today) ?: return ""
        val phase = semester.phaseOf(week).takeIf { it.isNotBlank() } ?: return ""
        return "校历：${semester.name} 第 $week 周（$phase）"
    }

    private fun fmt1(value: Double): String = "%.1f".format(value)

    private fun fmt2(value: Double): String = "%.2f".format(value)
}
