package cn.edu.sicnu.scnujw.core.cloud

import android.content.Context
import cn.edu.sicnu.scnujw.core.plan.CurriculumRepository
import cn.edu.sicnu.scnujw.core.plan.PlanProgressStore
import cn.edu.sicnu.scnujw.core.schedule.LocalCourse
import cn.edu.sicnu.scnujw.core.schedule.LocalCourseStore
import cn.edu.sicnu.scnujw.core.todo.TodoDoc
import cn.edu.sicnu.scnujw.core.todo.TodoStore
import org.json.JSONArray
import org.json.JSONObject

/**
 * AFP 本地数据 ↔ 服务端 `records` 的翻译层。
 *
 * ## 为什么需要这一层
 *
 * 服务端**不理解 payload**，只按 `(kind, id)` 存 JSON、按 `updatedAt` 做 LWW。
 * 桌面端已经在用的 kind 是 `timetable` / `courses.meta` / `todo.task` / `todo.routine` /
 * `todo.collection` / `todo.log`，而 AFP 的模型**不同构**：
 *  - 桌面端一条课 = 一条 `timetable` 记录；AFP 的本地课也是按条存，但字段名不同；
 *  - 桌面端待办拆成四种 kind；AFP 是**一个 `TodoDoc` 文档**。
 *
 * 如果 AFP 直接复用 `timetable` / `todo.*`，两边会写进同一批 `(kind, id)` 却语义不同 ——
 * 服务端不会报错，结果是「手机改的课表把电脑上的覆盖了，而且字段全对不上」。
 *
 * 所以 AFP **一律使用 `covision.` 前缀**：与桌面端物理隔离，互不覆盖。
 * 哪天要做「手机改的课表电脑上也能看见」，那是有意的合并工作，不是顺手就能来的。
 *
 * ## 切分粒度
 *
 * 服务端单条 payload ≤ 64 KB、单次 push ≤ 500 条。AFP 的 `TodoDoc` 上限约 79 KB
 * （120 条 item + 800 条 log），**塞不进一条记录**，所以按条目切：
 *  - `covision.course:<本地课程 id>` — 一门本地课
 *  - `covision.todo.item:<item id>` — 一条待办
 *  - `covision.todo.routine:<routine id>` — 一个长期任务
 *  - `covision.todo.project:<project id>` — 一个待办项目
 *  - `covision.todo.log:<at>-<hash>` — 一条完成记录（只增不减，用于跨设备统计）
 *  - `covision.plan.progress:<课程 id>` — 培养计划里的一门手录进度
 *
 * 「按条切」还有个直接好处：LWW 冲突只影响**真正被两边同时改过的那一条**，
 * 而不是整份文档二选一。
 */
object CloudRecords {

    // ── kind 常量（服务端正则 ^[a-z][a-z0-9.]{0,39}$，点号合法）──────

    const val KIND_COURSE = "covision.course"
    const val KIND_TODO_ITEM = "covision.todo.item"
    const val KIND_TODO_ROUTINE = "covision.todo.routine"
    const val KIND_TODO_PROJECT = "covision.todo.project"
    const val KIND_TODO_LOG = "covision.todo.log"
    const val KIND_PLAN = "covision.plan.progress"

    /** 本模块负责的全部 kind。`pull` 回来的其它 kind 直接忽略。 */
    val kinds: Set<String> = setOf(
        KIND_COURSE, KIND_TODO_ITEM, KIND_TODO_ROUTINE,
        KIND_TODO_PROJECT, KIND_TODO_LOG, KIND_PLAN,
    )

    // ── 导出 ────────────────────────────────────────────────

    /**
     * 把本机数据摊成记录。
     *
     * [stamp] 是本次导出的 ISO 时间戳，只用于**新出现**的条目 ——
     * 已有条目沿用本机记的 `at` / `createdAt`，否则每次同步都把自己的东西判成「刚改过」，
     * 反过来覆盖别的设备。
     */
    fun export(ctx: Context, owner: String?, stamp: String): List<CloudRecord> {
        val out = ArrayList<CloudRecord>()

        LocalCourseStore.read(ctx).forEach { c ->
            out += record(KIND_COURSE, c.id, courseJson(c), c.createdAt, stamp)
        }

        val doc = TodoStore.load(ctx, owner)
        doc.items.filterNot { it.id.startsWith("vr_") }.forEach { t ->
            out += record(KIND_TODO_ITEM, t.id, todoItemJson(t), t.doneAt ?: t.createdAt, stamp)
        }
        doc.routines.forEach { r ->
            out += record(KIND_TODO_ROUTINE, r.id, JSONObject()
                .put("id", r.id).put("text", r.text).put("active", r.active)
                .put("start", r.start).put("until", r.until)
                .put("lastSpawned", r.lastSpawned)
                .put("skips", JSONArray(r.skips))
                .put("repeat", repeatJson(r.repeat)), 0L, stamp)
        }
        doc.projects.forEach { p ->
            out += record(KIND_TODO_PROJECT, p.id, projectJson(p), 0L, stamp)
        }
        doc.log.forEach { e ->
            val id = logId(e.at, e.text)
            out += record(KIND_TODO_LOG, id, JSONObject()
                .put("text", e.text).put("at", e.at).put("source", e.source), e.at, stamp)
        }

        PlanProgressStore.load(ctx, owner).forEach { (courseId, p) ->
            out += record(KIND_PLAN, courseId, JSONObject()
                .put("id", courseId)
                .put("status", p.status.name)
                .put("grade", p.grade)
                .put("notes", p.notes), 0L, stamp)
        }

        return out
    }

    // ── 应用（pull 回来的记录写回本机）──────────────────────

    /**
     * 把远端记录合并进本机。
     *
     * 冲突口径：**服务端已经做过 LWW**，到达这里的就是「服务端的最终版本」，
     * 所以直接覆盖本地同名条目。不做第二次比较 —— 两端各自判一次
     * 只会让「到底谁赢」变得不可解释。
     *
     * 返回各部分是否真的变了，调用方据此决定要不要通知界面重读。
     */
    fun apply(ctx: Context, owner: String?, records: List<CloudRecord>): Applied {
        val byKind = records.filter { it.kind in kinds }.groupBy { it.kind }

        var courseChanged = false
        var todoChanged = false
        var planChanged = false

        // 本地课程：整表重写
        val remoteCourses = byKind[KIND_COURSE].orEmpty()
        if (remoteCourses.isNotEmpty()) {
            val local = LocalCourseStore.read(ctx).associateBy { it.id }.toMutableMap()
            remoteCourses.forEach { r ->
                if (r.deleted) {
                    if (local.remove(r.id) != null) courseChanged = true
                } else {
                    courseFromJson(r.id, r.payloadJson)?.let { c ->
                        if (local[c.id] != c) { local[c.id] = c; courseChanged = true }
                    }
                }
            }
            if (courseChanged) LocalCourseStore.write(ctx, local.values.toList())
        }

        // 待办：doc 是整体，按 kind 分别合并后再写一次
        val itemChanges = byKind[KIND_TODO_ITEM].orEmpty()
        val routineChanges = byKind[KIND_TODO_ROUTINE].orEmpty()
        val projectChanges = byKind[KIND_TODO_PROJECT].orEmpty()
        val logChanges = byKind[KIND_TODO_LOG].orEmpty()
        if (itemChanges.isNotEmpty() || routineChanges.isNotEmpty() ||
            projectChanges.isNotEmpty() || logChanges.isNotEmpty()
        ) {
            val doc = TodoStore.load(ctx, owner)
            val items = doc.items.associateBy { it.id }.toMutableMap()
            itemChanges.forEach { r ->
                if (r.deleted) items.remove(r.id)?.let { todoChanged = true }
                else todoItemFromJson(r.id, r.payloadJson)?.let { t ->
                    if (items[t.id] != t) { items[t.id] = t; todoChanged = true }
                }
            }
            val routines = doc.routines.associateBy { it.id }.toMutableMap()
            routineChanges.forEach { r ->
                if (r.deleted) routines.remove(r.id)?.let { todoChanged = true }
                else routineFromJson(r.id, r.payloadJson)?.let { v ->
                    if (routines[v.id] != v) { routines[v.id] = v; todoChanged = true }
                }
            }
            val projects = doc.projects.associateBy { it.id }.toMutableMap()
            projectChanges.forEach { r ->
                if (r.deleted) projects.remove(r.id)?.let { todoChanged = true }
                else projectFromJson(r.id, r.payloadJson)?.let { v ->
                    if (projects[v.id] != v) { projects[v.id] = v; todoChanged = true }
                }
            }
            val logs = doc.log.associateBy { logId(it.at, it.text) }.toMutableMap()
            logChanges.forEach { r ->
                val id = r.id
                if (r.deleted) logs.remove(id)?.let { todoChanged = true }
                else logFromJson(r.payloadJson)?.let { e ->
                    val key = logId(e.at, e.text)
                    if (logs[key] != e) { logs[key] = e; todoChanged = true }
                }
            }
            if (todoChanged) {
                TodoStore.save(
                    ctx,
                    doc.copy(
                        items = items.values.toList(),
                        routines = routines.values.toList(),
                        projects = projects.values.toList(),
                        log = logs.values.toList(),
                    ),
                    owner,
                )
                TodoStore.notifyChanged()
            }
        }

        // 培养计划进度：整表重写
        val planChanges = byKind[KIND_PLAN].orEmpty()
        if (planChanges.isNotEmpty()) {
            val progress = PlanProgressStore.load(ctx, owner).toMutableMap()
            planChanges.forEach { r ->
                if (r.deleted) {
                    if (progress.remove(r.id) != null) planChanged = true
                } else {
                    planFromJson(r.payloadJson)?.let { (id, p) ->
                        if (progress[id] != p) { progress[id] = p; planChanged = true }
                    }
                }
            }
            if (planChanged) PlanProgressStore.save(ctx, progress, owner)
        }

        return Applied(courseChanged, todoChanged, planChanged)
    }

    data class Applied(val courses: Boolean, val todo: Boolean, val plan: Boolean) {
        val any: Boolean get() = courses || todo || plan
    }

    // ── 序列化 ──────────────────────────────────────────────

    private fun record(kind: String, id: String, payload: JSONObject, epochMs: Long, stamp: String): CloudRecord =
        CloudRecord(
            kind = kind,
            id = id,
            payloadJson = payload.toString(),
            // 服务端按**字符串**比 LWW，所以必须是 ISO；本机 0 表示「没有时间信息」，用本次戳兜底。
            updatedAt = if (epochMs > 0) isoOf(epochMs) else stamp,
        )

    internal fun isoOf(epochMs: Long): String =
        java.time.Instant.ofEpochMilli(epochMs).toString()

    internal fun epochOf(iso: String): Long =
        runCatching { java.time.Instant.parse(iso).toEpochMilli() }.getOrDefault(0L)

    /** 日志的主键：同一毫秒可能记两条，所以带上文本的短哈希。 */
    internal fun logId(at: Long, text: String): String =
        "$at-" + Integer.toHexString(text.hashCode())

    private fun courseJson(c: LocalCourse): JSONObject = JSONObject()
        .put("id", c.id).put("name", c.name).put("teacher", c.teacher)
        .put("room", c.room).put("campus", c.campus)
        .put("day", c.dayOfWeek).put("start", c.startPeriod).put("span", c.spanPeriods)
        .put("weeks", JSONArray(c.weeks.sorted()))
        .put("date", c.date).put("at", c.createdAt)

    private fun courseFromJson(id: String, json: String): LocalCourse? {
        val o = runCatching { JSONObject(json) }.getOrNull() ?: return null
        val name = o.optString("name").takeIf { it.isNotBlank() } ?: return null
        val weeks = runCatching {
            val a = o.optJSONArray("weeks") ?: return@runCatching emptySet<Int>()
            (0 until a.length()).map { a.optInt(it) }.filter { it > 0 }.toSet()
        }.getOrDefault(emptySet())
        return LocalCourse(
            id = id,
            name = name,
            teacher = o.optString("teacher"),
            room = o.optString("room"),
            campus = o.optString("campus"),
            dayOfWeek = o.optInt("day", 1).coerceIn(0, 7),
            startPeriod = o.optInt("start", 1).coerceIn(1, 15),
            spanPeriods = o.optInt("span", 1).coerceIn(1, 15),
            weeks = weeks,
            date = o.optString("date"),
            createdAt = o.optLong("at"),
        )
    }

    private fun todoItemJson(t: cn.edu.sicnu.scnujw.core.todo.TodoItem): JSONObject = JSONObject()
        .put("id", t.id).put("text", t.text).put("done", t.done).put("date", t.date)
        .put("at", t.createdAt).put("doneAt", t.doneAt)
        .put("source", t.source).put("origin", t.originDate)

    private fun todoItemFromJson(id: String, json: String): cn.edu.sicnu.scnujw.core.todo.TodoItem? {
        val o = runCatching { JSONObject(json) }.getOrNull() ?: return null
        val text = o.optString("text").takeIf { it.isNotBlank() } ?: return null
        val date = o.optString("date").takeIf { it.length >= 10 } ?: return null
        return cn.edu.sicnu.scnujw.core.todo.TodoItem(
            id = id,
            text = text,
            done = o.optBoolean("done"),
            date = date,
            createdAt = o.optLong("at"),
            doneAt = if (o.isNull("doneAt")) null else o.optLong("doneAt"),
            source = o.optString("source").takeIf { it.isNotBlank() && it != "null" },
            originDate = o.optString("origin").takeIf { it.isNotBlank() && it != "null" },
        )
    }

    private fun repeatJson(r: cn.edu.sicnu.scnujw.core.todo.Repeat): JSONObject = when (r) {
        is cn.edu.sicnu.scnujw.core.todo.Repeat.Daily -> JSONObject().put("type", "daily")
        is cn.edu.sicnu.scnujw.core.todo.Repeat.Weekly -> JSONObject()
            .put("type", "weekly").put("days", JSONArray(r.days))
        is cn.edu.sicnu.scnujw.core.todo.Repeat.Interval -> JSONObject()
            .put("type", "interval").put("every", r.every)
    }

    private fun routineFromJson(id: String, json: String): cn.edu.sicnu.scnujw.core.todo.TodoRoutine? {
        val o = runCatching { JSONObject(json) }.getOrNull() ?: return null
        val text = o.optString("text").takeIf { it.isNotBlank() } ?: return null
        val rep = o.optJSONObject("repeat")
        val repeat = when (rep?.optString("type")) {
            "weekly" -> {
                val days = runCatching {
                    val a = rep.optJSONArray("days") ?: JSONArray()
                    (0 until a.length()).map { a.optInt(it) }.filter { it in 1..7 }
                }.getOrDefault(emptyList())
                cn.edu.sicnu.scnujw.core.todo.Repeat.Weekly(days)
            }
            "interval" -> cn.edu.sicnu.scnujw.core.todo.Repeat.Interval(
                rep.optInt("every", 1).coerceAtLeast(1),
            )
            else -> cn.edu.sicnu.scnujw.core.todo.Repeat.Daily
        }
        val skips = runCatching {
            val a = o.optJSONArray("skips") ?: JSONArray()
            (0 until a.length()).mapNotNull { a.optString(it).takeIf { s -> s.isNotBlank() } }
        }.getOrDefault(emptyList())
        return cn.edu.sicnu.scnujw.core.todo.TodoRoutine(
            id = id,
            text = text,
            active = o.optBoolean("active", true),
            repeat = repeat,
            start = o.optString("start"),
            until = o.optString("until"),
            lastSpawned = o.optString("lastSpawned").takeIf { it.isNotBlank() && it != "null" },
            skips = skips,
        )
    }

    private fun projectJson(p: cn.edu.sicnu.scnujw.core.todo.TodoProject): JSONObject = JSONObject()
        .put("id", p.id).put("name", p.name).put("color", p.color)
        .put("tasks", JSONArray().also { arr ->
            p.tasks.forEach { t ->
                arr.put(
                    JSONObject()
                        .put("id", t.id).put("text", t.text).put("done", t.done)
                        .put("subtasks", JSONArray().also { sub ->
                            t.subtasks.forEach { s ->
                                sub.put(JSONObject().put("id", s.id).put("text", s.text).put("done", s.done))
                            }
                        }),
                )
            }
        })

    private fun projectFromJson(id: String, json: String): cn.edu.sicnu.scnujw.core.todo.TodoProject? {
        val o = runCatching { JSONObject(json) }.getOrNull() ?: return null
        val name = o.optString("name").takeIf { it.isNotBlank() } ?: return null
        val tasks = runCatching {
            val arr = o.optJSONArray("tasks") ?: return@runCatching emptyList()
            (0 until arr.length()).mapNotNull { i ->
                val t = arr.optJSONObject(i) ?: return@mapNotNull null
                val text = t.optString("text").takeIf { s -> s.isNotBlank() } ?: return@mapNotNull null
                val subtasks = runCatching {
                    val sa = t.optJSONArray("subtasks") ?: return@runCatching emptyList()
                    (0 until sa.length()).mapNotNull { j ->
                        val s = sa.optJSONObject(j) ?: return@mapNotNull null
                        val st = s.optString("text").takeIf { v -> v.isNotBlank() } ?: return@mapNotNull null
                        cn.edu.sicnu.scnujw.core.todo.TodoSubtask(
                            id = s.optString("id"),
                            text = st,
                            done = s.optBoolean("done"),
                        )
                    }
                }.getOrDefault(emptyList())
                cn.edu.sicnu.scnujw.core.todo.TodoProjectTask(
                    id = t.optString("id"),
                    text = text,
                    done = t.optBoolean("done"),
                    subtasks = subtasks,
                )
            }
        }.getOrDefault(emptyList())
        return cn.edu.sicnu.scnujw.core.todo.TodoProject(
            id = id,
            name = name,
            color = o.optInt("color", 0),
            tasks = tasks,
        )
    }

    private fun logFromJson(json: String): cn.edu.sicnu.scnujw.core.todo.DoneEvent? {
        val o = runCatching { JSONObject(json) }.getOrNull() ?: return null
        val text = o.optString("text").takeIf { it.isNotBlank() } ?: return null
        return cn.edu.sicnu.scnujw.core.todo.DoneEvent(
            text = text,
            at = o.optLong("at"),
            source = o.optString("source").takeIf { it.isNotBlank() && it != "null" },
        )
    }

    private fun planFromJson(json: String): Pair<String, cn.edu.sicnu.scnujw.core.plan.CourseProgress>? {
        val o = runCatching { JSONObject(json) }.getOrNull() ?: return null
        val id = o.optString("id").takeIf { it.isNotBlank() } ?: return null
        val status = runCatching {
            cn.edu.sicnu.scnujw.core.plan.CourseStatus.valueOf(o.optString("status"))
        }.getOrDefault(cn.edu.sicnu.scnujw.core.plan.CourseStatus.PENDING)
        val grade = if (o.has("grade") && !o.isNull("grade")) {
            o.optDouble("grade").takeIf { !it.isNaN() }?.coerceIn(0.0, 100.0)
        } else null
        return id to cn.edu.sicnu.scnujw.core.plan.CourseProgress(
            status = status,
            grade = grade,
            notes = o.optString("notes"),
        )
    }

    /** 给上层打日志用：一条记录的体积，超过服务端 64 KB 会被拒。 */
    fun payloadBytes(r: CloudRecord): Int = r.payloadJson.length
}
