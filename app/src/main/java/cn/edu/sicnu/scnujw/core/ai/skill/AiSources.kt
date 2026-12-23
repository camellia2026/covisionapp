package cn.edu.sicnu.scnujw.core.ai.skill

import android.content.Context
import cn.edu.sicnu.scnujw.core.ai.ToolResult
import cn.edu.sicnu.scnujw.core.auth.AccountIdentityStore
import cn.edu.sicnu.scnujw.core.cache.DiskSnapshot
import cn.edu.sicnu.scnujw.core.calendar.AcademicCalendarRepository
import cn.edu.sicnu.scnujw.core.competition.NavCompetition
import cn.edu.sicnu.scnujw.core.competition.NavigatorRepository
import cn.edu.sicnu.scnujw.core.jw.ExamParser
import cn.edu.sicnu.scnujw.core.jw.LearnProgress
import cn.edu.sicnu.scnujw.core.jw.ProgressParser
import cn.edu.sicnu.scnujw.core.jw.ScoreCache
import cn.edu.sicnu.scnujw.core.jw.ScoreParser
import cn.edu.sicnu.scnujw.core.jw.ScoreRow
import cn.edu.sicnu.scnujw.core.jw.StudentInfoParser
import cn.edu.sicnu.scnujw.core.jwcxk.TeachingWeek
import cn.edu.sicnu.scnujw.core.plan.CurriculumRepository
import cn.edu.sicnu.scnujw.core.plan.CurriculumScheme
import cn.edu.sicnu.scnujw.core.plan.JwPlanBridge
import cn.edu.sicnu.scnujw.core.plan.ModuleRollup
import cn.edu.sicnu.scnujw.core.plan.PlanProgressStore
import cn.edu.sicnu.scnujw.core.schedule.LocalCourse
import cn.edu.sicnu.scnujw.core.schedule.LocalCourseStore
import cn.edu.sicnu.scnujw.core.schedule.LocalCourses
import cn.edu.sicnu.scnujw.core.todo.TodoDay
import cn.edu.sicnu.scnujw.core.todo.TodoStore
import cn.edu.sicnu.scnujw.core.wsl.ServiceSnapshots
import cn.edu.sicnu.scnujw.core.wsl.WslSessionStore
import cn.edu.sicnu.scnujw.core.wsl.electricity.ElectricityCache
import cn.edu.sicnu.scnujw.core.wsl.vcard.VcardSnapshot
import cn.edu.sicnu.scnujw.core.zhuli.ZhuliSessionStore
import cn.edu.sicnu.scnujw.feature.shower.ShowerRuntime
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

/**
 * 技能包的**只读数据层**（2.2.3）。
 *
 * 移植自桌面端 `skills/sources.ts`。三条纪律：
 *  1. **只读**。写操作一律在 `AiAction` 的审批闸门后面执行，技能包不允许自己改数据。
 *  2. **绝不抛**。每个函数自己 `runCatching`，失败回一段可读的「读不到」，
 *     让模型能把这句转述给学生，而不是整轮对话炸掉。
 *  3. **不联网的就不联网**。课表/成绩/待办/培养计划/竞赛/校历全读本机；
 *     只有图书馆座位与空闲教室是实时接口（用户明确允许 AI 主动刷新）。
 *
 * 上下文注入（2.2.2 的 `AiContext`）仍保留一小段摘要塞进系统提示词 ——
 * 让模型不用调工具就能回答最常见的「我绩点多少」；工具是补充，不是替代。
 */
object AiSources {

    /* ─────────────────────────── 课表 ─────────────────────────── */

    data class CourseRow(
        val id: String,
        val name: String,
        val teacher: String,
        val room: String,
        val weekday: Int,
        val startPeriod: Int,
        val endPeriod: Int,
        val weeks: String,
        val local: Boolean,
    )

    fun courses(ctx: Context): List<CourseRow> {
        val cached = runCatching { LocalCourses.merged(ctx) }.getOrNull()
        return cached?.sessions.orEmpty()
            .filter { it.name.isNotBlank() }
            .sortedWith(compareBy({ it.dayOfWeek }, { it.startPeriod }))
            .map { s ->
                CourseRow(
                    id = s.lessonId,
                    name = s.name,
                    teacher = s.teacher,
                    room = s.room.ifBlank { s.campus },
                    weekday = s.dayOfWeek,
                    startPeriod = s.startPeriod,
                    endPeriod = s.startPeriod + s.spanPeriods - 1,
                    weeks = s.weeksLabel.removeSuffix(" 周"),
                    local = s.local,
                )
            }
    }

    fun currentWeek(ctx: Context, today: LocalDate = LocalDate.now()): Int? {
        val cached = runCatching { LocalCourses.merged(ctx) }.getOrNull() ?: return null
        return TeachingWeek.weekOf(cached.termStart, cached.weekIndex, today)
            ?: cached.weekIndex.takeIf { it in 1..TeachingWeek.MAX_WEEK }
    }

    /* ─────────────────────────── 待办 ─────────────────────────── */

    data class TodoRow(val id: String, val text: String, val date: String, val done: Boolean)

    fun todos(ctx: Context, today: LocalDate = LocalDate.now(), horizonDays: Long = 14): List<TodoRow> {
        val owner = runCatching { ScoreCache.profileCode(ctx) }.getOrNull()
        val doc = runCatching { TodoStore.load(ctx, owner) }.getOrNull() ?: return emptyList()
        val out = ArrayList<TodoRow>()
        var day = today
        val horizon = today.plusDays(horizonDays)
        while (!day.isAfter(horizon) && out.size < 80) {
            val view = runCatching { TodoDay.view(doc, day, today) }.getOrNull() ?: break
            view.items.filter { !it.done }.forEach {
                out += TodoRow(it.id, it.text, it.date, it.done)
            }
            day = day.plusDays(1)
        }
        return out
    }

    /* ─────────────────────────── 成绩 ─────────────────────────── */

    data class Academics(
        val gpa: Double?,
        val scoredCourses: Int,
        val earnedCredits: Double?,
        val requiredCredits: Double?,
        val rows: List<ScoreRow>,
        val learn: LearnProgress?,
    )

    fun academics(ctx: Context): Academics? {
        val scores = runCatching { ScoreCache.readElectScores(ctx)?.data }.getOrNull().orEmpty()
        val learn = runCatching {
            ScoreCache.readPage(ctx, ScoreCache.Keys.PROGRESS)
                ?.let { ProgressParser.parse(it.html) }
                ?.takeIf { it.categories.isNotEmpty() }
        }.getOrNull()
        if (scores.isEmpty() && learn == null) return null
        val summary = scores.takeIf { it.isNotEmpty() }?.let { runCatching { ScoreParser.summary(it) }.getOrNull() }
        return Academics(
            gpa = summary?.gpa?.takeIf { it > 0.0 },
            scoredCourses = summary?.count ?: 0,
            earnedCredits = learn?.totalEarned?.takeIf { it > 0.0 } ?: summary?.credits?.takeIf { it > 0.0 },
            requiredCredits = learn?.totalRequired?.takeIf { it > 0.0 },
            rows = scores,
            learn = learn,
        )
    }

    fun exams(ctx: Context, today: LocalDate = LocalDate.now()): List<String> {
        val page = runCatching { ScoreCache.readPage(ctx, ScoreCache.Keys.EXAMS) }.getOrNull() ?: return emptyList()
        val rows = runCatching {
            ExamParser.parse(page.html, page.meta1.orEmpty(), page.meta2.orEmpty())
        }.getOrNull().orEmpty()
        return rows.filter { !it.date.isBefore(today) }
            .sortedBy { it.startAt }
            .take(10)
            .map { e ->
                val clock = "%02d:%02d".format(e.timeStart.hour, e.timeStart.minute)
                val where = e.room.takeIf { it.isNotBlank() }?.let { " $it" }.orEmpty()
                "${e.course}（${e.date.monthValue}/${e.date.dayOfMonth} $clock$where）"
            }
    }

    /* ─────────────────────────── 培养计划 ─────────────────────────── */

    data class Plan(
        val scheme: CurriculumScheme,
        val modules: List<ModuleRollup>,
        /** 这份数字从哪来：`教务` / `本机手录` / `仅内置方案`。工具输出要如实报给模型。 */
        val source: String,
    )

    /**
     * 培养方案 + 模块进度。
     *
     * ## 2.2.18：与「培养计划」页走同一条管线
     *
     * 之前这里只把手录记录喂给 [JwPlanBridge.modulesFrom]，**没读成绩**。
     * 于是只要学习进度页缺失或解析为空，AI 就会把所有课程当成「未修」，
     * 逐模块报 `remaining = minCredits` —— 与培养计划页上的数字直接冲突。
     * 「读不到」至少是诚实的，报一个错数字不是。
     *
     * 现在按 `PlanViewModel.applySnapshot` 的同一顺序：
     * 手录 → `progressFrom(scheme, learn, 成绩, 当前学期, 手录)` → `modulesFrom(...)`。
     * 那几个函数都在 `core/plan/JwPlanBridge.kt` 里、都是纯函数、都有单测。
     */
    fun plan(ctx: Context): Plan? {
        val scheme = runCatching { CurriculumRepository.load(ctx) }.getOrNull() ?: return null
        val owner = runCatching { ScoreCache.profileCode(ctx) }.getOrNull()
        val learn = runCatching {
            ScoreCache.readPage(ctx, ScoreCache.Keys.PROGRESS)
                ?.let { ProgressParser.parse(it.html) }
                ?.takeIf { it.categories.isNotEmpty() }
        }.getOrNull()
        val scores = runCatching { ScoreCache.readElectScores(ctx)?.data }.getOrNull().orEmpty()
        val manual = runCatching {
            PlanProgressStore.load(ctx, owner = owner, knownIds = scheme.courses.map { it.id }.toSet())
        }.getOrDefault(emptyMap())
        val current = runCatching {
            JwPlanBridge.currentSemesterOf(ScoreCache.enrollmentYear(ctx))
        }.getOrNull()
        val modules = runCatching {
            val merged = JwPlanBridge.progressFrom(scheme, learn, scores, current, manual)
            JwPlanBridge.modulesFrom(scheme, learn, merged.courses)
        }.getOrDefault(emptyList())

        val source = when {
            learn != null -> "教务"
            scores.isNotEmpty() || manual.isNotEmpty() -> "本机手录"
            else -> "仅内置方案"
        }
        return Plan(scheme, modules, source)
    }

    /* ─────────────────────────── 竞赛 ─────────────────────────── */

    fun competitions(
        ctx: Context,
        query: String? = null,
        level: String? = null,
        subject: String? = null,
        limit: Int = 8,
    ): List<NavCompetition> {
        val catalog = runCatching { NavigatorRepository.load(ctx) }.getOrNull() ?: return emptyList()
        val q = query?.trim().orEmpty()
        val lvl = level?.trim()?.uppercase().orEmpty()
        val subj = subject?.trim().orEmpty()
        return catalog.competitions.asSequence()
            .filter { !it.isClause }
            .filter { c ->
                q.isEmpty() || c.name.contains(q, true) || c.shortName.contains(q, true) ||
                    c.summary.contains(q, true) || c.organizer.contains(q, true)
            }
            .filter { c -> lvl.isEmpty() || c.level.equals(lvl, true) }
            .filter { c -> subj.isEmpty() || c.subjects.any { it.contains(subj, true) } }
            .take(limit.coerceIn(1, 30))
            .toList()
    }

    /* ─────────────────────────── 校历 / 学校信息 ─────────────────────────── */

    data class CalendarInfo(val semester: String, val week: Int, val phase: String)

    fun calendar(ctx: Context, today: LocalDate = LocalDate.now()): CalendarInfo? {
        val cal = runCatching { AcademicCalendarRepository.load(ctx) }.getOrNull() ?: return null
        val semester = cal.semesters.firstOrNull { it.weekOf(today) != null } ?: return null
        val week = semester.weekOf(today) ?: return null
        val phase = semester.phaseOf(week).takeIf { it.isNotBlank() } ?: return CalendarInfo(semester.name, week, "")
        return CalendarInfo(semester.name, week, phase)
    }

    data class SchoolProfile(val major: String, val college: String, val grade: Int)

    /* ─────────────────────────── 全校课表快照（2.2.15） ─────────────────────────── */

    /**
     * 全校公共课表的**本机缓存**。
     *
     * 服务端每月由管理员上传一份全校快照（`GET /api/timetables/school`），
     * App 在登录后拉一次、存到这里；AI 的工具从这里读，**不在对话里联网**——
     * 每次问答都发一次几 MB 的课表请求既慢又没意义。
     *
     * 存在 `scnu_prefs/ai_school_tt_v1`，按账号分桶（与记忆同一口径）。
     * 未登录时没有快照，工具会直说读不到。
     */
    object SchoolTimetable {
        private const val PREFS = "scnu_prefs"
        private const val KEY = "ai_school_tt_v1"

        /** 一份快照：学期名 + 原始 JSON 文本（结构由服务端决定，客户端只做浅查询）。 */
        data class Snapshot(
            val semester: String,
            val title: String,
            val updatedAt: String,
            val payload: String,
        )

        fun save(ctx: Context, owner: String, snap: Snapshot) {
            runCatching {
                ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .edit()
                    .putString("$KEY/$owner", encode(snap))
                    .apply()
            }
        }

        fun load(ctx: Context, owner: String): Snapshot? = runCatching {
            val raw = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString("$KEY/$owner", null) ?: return null
            decode(raw)
        }.getOrNull()

        private fun encode(snap: Snapshot): String = buildString {
            append("{\"semester\":").append(org.json.JSONObject.quote(snap.semester))
            append(",\"title\":").append(org.json.JSONObject.quote(snap.title))
            append(",\"updatedAt\":").append(org.json.JSONObject.quote(snap.updatedAt))
            append(",\"payload\":").append(org.json.JSONObject.quote(snap.payload))
            append("}")
        }

        private fun decode(raw: String): Snapshot? = runCatching {
            val o = org.json.JSONObject(raw)
            Snapshot(
                semester = o.optString("semester"),
                title = o.optString("title"),
                updatedAt = o.optString("updatedAt"),
                payload = o.optString("payload"),
            ).takeIf { it.payload.isNotBlank() }
        }.getOrNull()
    }

    fun schoolProfile(ctx: Context): SchoolProfile? {
        val scheme = runCatching { CurriculumRepository.load(ctx) }.getOrNull() ?: return null
        val gradeFromInfo = runCatching {
            ScoreCache.readPage(ctx, ScoreCache.Keys.STUDENT_INFO)?.let { StudentInfoParser.parse(it.html)?.grade }
        }.getOrNull()
        return SchoolProfile(
            major = scheme.major,
            college = scheme.college,
            grade = scheme.grade.takeIf { it > 0 } ?: gradeFromInfo?.filter { it.isDigit() }?.toIntOrNull() ?: 0,
        )
    }

    /* ─────────────────────────── 钱包余额（2.2.18） ─────────────────────────── */

    /**
     * 一笔钱包余额。四个来源的表结构不同，收敛成同一个形状给模型看。
     *
     * @param savedAt 这份数字是什么时候读到的（毫秒）。**不是**「什么时候展示过」。
     * @param stale 按各自 TTL 判定的「可能已过时」。为真时模型必须在回答里说明时间。
     */
    data class WalletItem(
        val kind: String,
        val label: String,
        val balance: String,
        val savedAt: Long,
        val stale: Boolean,
        /** 补充说明（读表日、账户名之类）；没有就空串。 */
        val note: String = "",
    )

    data class Wallets(
        val vcard: WalletItem? = null,
        val electricity: List<WalletItem> = emptyList(),
        val shower: WalletItem? = null,
        val water: WalletItem? = null,
    ) {
        val isEmpty: Boolean
            get() = vcard == null && electricity.isEmpty() && shower == null && water == null
    }

    /**
     * 汇总本机能读到的钱包余额（**只读本机快照，绝不联网**）。
     *
     * 四个源各自按账号隔离，键不同，所以必须各算各的：
     *  - 一卡通：学号（`AccountIdentityStore.studentCode`，与 `VcardScreen` 同源）；
     *  - 电费：微生活 `userCode`（openid）；
     *  - 淋浴热水：`ShowerRuntime.phone()` 手机号；
     *  - 饮水：住理 `userId`。
     *
     * **这四个快照只有在用户打开过对应页面时才有**（写入点分别在 `VcardScreen`、
     * `ElectricityScreen`、首页淋浴卡、`ZhuliWaterScreen`）。所以「部分字段为 null」
     * 是常态，不是错误 —— 调用方要把「没打开过」如实告诉用户，而不是编一个数字。
     */
    fun wallets(ctx: Context): Wallets {
        val now = System.currentTimeMillis()

        val vcard = runCatching {
            val owner = AccountIdentityStore.load(ctx)?.studentCode?.takeIf { it.isNotBlank() }
            if (owner == null) return@runCatching null
            val snap = VcardSnapshot.load(ctx, owner) ?: return@runCatching null
            val balance = snap.balance?.takeIf { it.isNotBlank() } ?: return@runCatching null
            WalletItem(
                kind = "vcard",
                label = "一卡通",
                balance = balance,
                savedAt = snap.savedAt,
                stale = now - snap.savedAt > VcardSnapshot.BALANCE_TTL,
            )
        }.getOrNull()

        val electricity = runCatching {
            val userCode = WslSessionStore.load(ctx)?.userCode?.takeIf { it.isNotBlank() }
                ?: return@runCatching emptyList()
            val snap = ElectricityCache.readAccountsAnyAge(ctx, userCode) ?: return@runCatching emptyList()
            // 账户快照本身的 TTL 是一天（见 ElectricityCache）：超过就标 stale。
            val stale = now - snap.fetchedAt > DiskSnapshot.TTL_DAY
            snap.accounts.map { account ->
                val latestRead = account.meters.mapNotNull { it.readTime.trim().take(10).takeIf { d -> d.isNotEmpty() } }
                    .maxOrNull().orEmpty()
                WalletItem(
                    kind = "electric",
                    label = "电费" + if (account.name.isNotBlank()) "（${account.name}）" else "",
                    balance = account.totalScale.ifBlank { account.balance },
                    savedAt = snap.fetchedAt,
                    stale = stale,
                    note = if (latestRead.isNotEmpty()) "读表日 $latestRead" else "",
                )
            }
        }.getOrDefault(emptyList())

        val shower = runCatching {
            // `ShowerRuntime.init` 是幂等的，但三个 UI 点之外没人调过 —— 不 init 的话
            // `phone()` 恒返回空串，这里会静默读不到。所以先 init 一次。
            ShowerRuntime.init(ctx)
            val phone = ShowerRuntime.phone().takeIf { it.isNotBlank() } ?: return@runCatching null
            val amount = ServiceSnapshots.loadShower(ctx, phone) ?: return@runCatching null
            val value = amount.value.trim()
            if (value.isEmpty()) return@runCatching null
            WalletItem(
                kind = "shower",
                label = "淋浴热水钱包",
                balance = value,
                savedAt = amount.savedAt,
                // 淋浴没有 TTL：它是预存余额，不会自己变，只会被消费/充值改变。
                stale = false,
            )
        }.getOrNull()

        val water = runCatching {
            val userId = ZhuliSessionStore.load(ctx)?.userId?.takeIf { it.isNotBlank() }
                ?: return@runCatching null
            val amount = ServiceSnapshots.loadWater(ctx, userId) ?: return@runCatching null
            val value = amount.value.trim()
            if (value.isEmpty()) return@runCatching null
            WalletItem(
                kind = "water",
                label = "饮水账户",
                balance = value,
                savedAt = amount.savedAt,
                stale = false,
            )
        }.getOrNull()

        return Wallets(vcard = vcard, electricity = electricity, shower = shower, water = water)
    }

    /** 把 [Wallets] 序列化成工具返回的 JSON。字段名对模型友好，不用缩写。 */
    fun walletsJson(w: Wallets): String {
        val arr = JSONArray()
        fun put(item: WalletItem) {
            arr.put(
                JSONObject()
                    .put("kind", item.kind)
                    .put("label", item.label)
                    .put("balance", item.balance)
                    .put("ageHours", if (item.savedAt > 0L) (System.currentTimeMillis() - item.savedAt) / 3_600_000.0 else -1.0)
                    .put("stale", item.stale)
                    .put("note", item.note),
            )
        }
        w.vcard?.let { put(it) }
        w.electricity.forEach { put(it) }
        w.shower?.let { put(it) }
        w.water?.let { put(it) }
        return JSONObject()
            .put("ok", true)
            .put("count", arr.length())
            .put("wallets", arr)
            .put(
                "note",
                "这些都是本机缓存的值，只在你打开过对应页面之后才会有；" +
                    "ageHours 是「几小时前读到的」，stale=true 表示可能已经不准。",
            )
            .toString()
    }

    /* ─────────────────────────── 序列化 ─────────────────────────── */

    fun todoJson(rows: List<TodoRow>): String {
        val arr = JSONArray()
        rows.forEach { r ->
            arr.put(JSONObject().put("id", r.id).put("title", r.text).put("date", r.date))
        }
        return JSONObject().put("count", rows.size).put("todos", arr).toString()
    }

    /** 工具清单里的通用「读不到」回复。 */
    fun miss(what: String, hint: String): ToolResult = ToolResult.fail(
        JSONObject().put("ok", false).put("error", "本机还没有 $what 的数据。")
            .put("hint", hint).toString(),
    )

}
