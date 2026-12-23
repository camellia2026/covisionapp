package cn.edu.sicnu.scnujw.core.todo

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * 待办的本机存储。
 *
 * 键按**学号**隔离（`todo_v1:<学号>`，无学号时 `todo_v1:local`），与
 * `PlanProgressStore` 同一套口径：换号不能把上一个人的待办带过去。
 *
 * 键名沿用 2.1.8 的 `todo_v1`（不改，否则升级即丢数据），文档里带 `version`：
 *  - 读到 JSON **数组** = 2.1.8 的格式 → 当成 `TodoDoc(items = 数组)`；
 *  - 读到 JSON **对象** = 2.1.9 的格式。
 *
 * 读写全部容错：单条坏掉只跳过该条，不整表清空。
 */
object TodoStore {
    private const val PREFS = "scnu_prefs"

    /** `文件结构.md §11` 的键名前缀。 */
    const val KEY = "todo_v1"

    internal fun keyOf(owner: String?): String =
        "$KEY:" + (owner?.trim()?.takeIf { it.isNotEmpty() } ?: "local")

    /**
     * 进程内的变更通知（2.2.3）。
     *
     * 为什么需要：`TodoViewModel` 的 `load` 是幂等的 one-shot，没有 reload 路径；
     * AI 在后台把待办写进磁盘后，界面上的 `doc` 还是旧的，学生切回待办页会看到「没变化」。
     * 写入方调 [notifyChanged]，`AppScaffold` 上挂的监听再让 ViewModel 重读。
     */
    private var listener: (() -> Unit)? = null

    fun setListener(block: (() -> Unit)?) {
        listener = block
    }

    fun notifyChanged() {
        listener?.invoke()
    }

    fun load(ctx: Context, owner: String? = null): TodoDoc {
        val prefs = runCatching { ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }.getOrNull()
            ?: return TodoDoc()
        val raw = runCatching { prefs.getString(keyOf(owner), null) }.getOrNull()
        return decode(raw)
    }

    fun save(ctx: Context, doc: TodoDoc, owner: String? = null) {
        runCatching {
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString(keyOf(owner), encode(doc))
                .apply()
        }
    }

    internal fun encode(doc: TodoDoc): String = JSONObject()
        .put("version", TodoDoc.VERSION)
        .put("items", itemsToJson(doc.items))
        .put("routines", JSONArray().also { arr -> doc.routines.forEach { arr.put(routineToJson(it)) } })
        .put("projects", JSONArray().also { arr -> doc.projects.forEach { arr.put(projectToJson(it)) } })
        .put("log", JSONArray().also { arr ->
            doc.log.forEach { event ->
                arr.put(
                    JSONObject()
                        .put("text", event.text)
                        .put("at", event.at)
                        .put("source", event.source),
                )
            }
        })
        .put("archived", doc.archived)
        .put("carryOver", doc.carryOver)
        .toString()

    internal fun decode(raw: String?): TodoDoc {
        if (raw.isNullOrBlank()) return TodoDoc()
        val parsed = runCatching { org.json.JSONTokener(raw).nextValue() }.getOrNull() ?: return TodoDoc()
        // 2.1.8：裸数组
        if (parsed is JSONArray) return TodoDoc(items = itemsFromJson(parsed))
        if (parsed !is JSONObject) return TodoDoc()
        return TodoDoc(
            items = itemsFromJson(parsed.optJSONArray("items")),
            routines = listFrom(parsed.optJSONArray("routines")).mapNotNull(::routineFromJson),
            projects = listFrom(parsed.optJSONArray("projects")).mapNotNull(::projectFromJson),
            log = listFrom(parsed.optJSONArray("log")).mapNotNull { o ->
                val text = o.optString("text").takeIf { it.isNotBlank() } ?: return@mapNotNull null
                DoneEvent(
                    text = text,
                    at = o.optLong("at"),
                    source = o.optString("source").takeIf { it.isNotBlank() && it != "null" },
                )
            },
            archived = parsed.optInt("archived").coerceAtLeast(0),
            carryOver = parsed.optBoolean("carryOver"),
        )
    }

    /* ─────────────────────────── 条目 ─────────────────────────── */

    private fun itemsToJson(items: List<TodoItem>): JSONArray = JSONArray().also { arr ->
        items.forEach { t ->
            arr.put(
                JSONObject()
                    .put("id", t.id)
                    .put("text", t.text)
                    .put("done", t.done)
                    .put("date", t.date)
                    .put("at", t.createdAt)
                    .put("doneAt", t.doneAt ?: JSONObject.NULL)
                    .put("source", t.source ?: JSONObject.NULL)
                    .put("origin", t.originDate ?: JSONObject.NULL),
            )
        }
    }

    private fun itemsFromJson(arr: JSONArray?): List<TodoItem> = listFrom(arr).mapNotNull { o ->
        val id = o.optString("id").takeIf { it.isNotBlank() } ?: return@mapNotNull null
        val text = o.optString("text").takeIf { it.isNotBlank() } ?: return@mapNotNull null
        val date = o.optString("date").takeIf { it.length >= 10 } ?: return@mapNotNull null
        TodoItem(
            id = id,
            text = text,
            done = o.optBoolean("done"),
            date = date,
            createdAt = o.optLong("at"),
            doneAt = if (o.has("doneAt") && !o.isNull("doneAt")) o.optLong("doneAt") else null,
            source = o.optString("source").takeIf { !o.isNull("source") && it.isNotBlank() && it != "null" },
            originDate = o.optString("origin").takeIf { !o.isNull("origin") && it.length >= 10 && it != "null" },
        )
    }

    /* ─────────────────────────── 长期任务 ─────────────────────────── */

    private fun routineToJson(r: TodoRoutine): JSONObject = JSONObject()
        .put("id", r.id)
        .put("text", r.text)
        .put("active", r.active)
        .put("repeat", repeatToJson(r.repeat))
        .put("start", r.start)
        .put("until", r.until)
        .put("lastSpawned", r.lastSpawned ?: JSONObject.NULL)
        .put("skips", JSONArray().also { arr -> r.skips.forEach { arr.put(it) } })

    private fun repeatToJson(repeat: Repeat): JSONObject = when (repeat) {
        is Repeat.Daily -> JSONObject().put("type", "daily")
        is Repeat.Weekly -> JSONObject()
            .put("type", "weekly")
            .put("days", JSONArray().also { arr -> repeat.days.forEach { arr.put(it) } })
        is Repeat.Interval -> JSONObject().put("type", "interval").put("every", repeat.every)
    }

    private fun repeatFromJson(o: JSONObject?): Repeat {
        if (o == null) return Repeat.Daily
        return when (o.optString("type")) {
            "weekly" -> Repeat.Weekly(
                intList(o.optJSONArray("days")).filter { it in 1..7 },
            )
            "interval" -> Repeat.Interval(o.optInt("every", 1).coerceIn(1, 365))
            else -> Repeat.Daily
        }
    }

    private fun routineFromJson(o: JSONObject): TodoRoutine? {
        val id = o.optString("id").takeIf { it.isNotBlank() } ?: return null
        val text = o.optString("text").takeIf { it.isNotBlank() } ?: return null
        val start = o.optString("start").takeIf { it.length >= 10 } ?: return null
        val until = o.optString("until")
        return TodoRoutine(
            id = id,
            text = text,
            active = o.optBoolean("active", true),
            repeat = TodoRoutines.normRepeat(repeatFromJson(o.optJSONObject("repeat"))),
            start = start,
            until = if (until.length >= 10) until else start,
            lastSpawned = if (o.isNull("lastSpawned")) null
            else o.optString("lastSpawned").takeIf { it.length >= 10 },
            skips = stringList(o.optJSONArray("skips")).filter { it.length >= 10 },
        )
    }

    /* ─────────────────────────── 项目 ─────────────────────────── */

    private fun projectToJson(p: TodoProject): JSONObject = JSONObject()
        .put("id", p.id)
        .put("name", p.name)
        .put("color", p.color)
        .put("tasks", JSONArray().also { arr ->
            p.tasks.forEach { task ->
                arr.put(
                    JSONObject()
                        .put("id", task.id)
                        .put("text", task.text)
                        .put("done", task.done)
                        .put("subtasks", JSONArray().also { sub ->
                            task.subtasks.forEach { s ->
                                sub.put(JSONObject().put("id", s.id).put("text", s.text).put("done", s.done))
                            }
                        }),
                )
            }
        })

    private fun projectFromJson(o: JSONObject): TodoProject? {
        val id = o.optString("id").takeIf { it.isNotBlank() } ?: return null
        val name = o.optString("name").takeIf { it.isNotBlank() } ?: return null
        return TodoProject(
            id = id,
            name = name,
            color = o.optInt("color").coerceAtLeast(0),
            tasks = listFrom(o.optJSONArray("tasks")).mapNotNull { t ->
                val tid = t.optString("id").takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val text = t.optString("text").takeIf { it.isNotBlank() } ?: return@mapNotNull null
                TodoProjectTask(
                    id = tid,
                    text = text,
                    done = t.optBoolean("done"),
                    subtasks = listFrom(t.optJSONArray("subtasks")).mapNotNull { s ->
                        val sid = s.optString("id").takeIf { it.isNotBlank() } ?: return@mapNotNull null
                        val stext = s.optString("text").takeIf { it.isNotBlank() } ?: return@mapNotNull null
                        TodoSubtask(id = sid, text = stext, done = s.optBoolean("done"))
                    },
                )
            },
        )
    }

    /* ─────────────────────────── 工具 ─────────────────────────── */

    private fun listFrom(arr: JSONArray?): List<JSONObject> {
        if (arr == null) return emptyList()
        val out = ArrayList<JSONObject>(arr.length())
        for (i in 0 until arr.length()) {
            arr.optJSONObject(i)?.let { out += it }
        }
        return out
    }

    /** 原始值数组（周几、跳过日）：`optJSONObject` 对这些项返回 null，不能复用 [listFrom]。 */
    private fun intList(arr: JSONArray?): List<Int> {
        if (arr == null) return emptyList()
        val out = ArrayList<Int>(arr.length())
        for (i in 0 until arr.length()) {
            val n = arr.optInt(i, Int.MIN_VALUE)
            if (n != Int.MIN_VALUE) out += n
        }
        return out
    }

    private fun stringList(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        val out = ArrayList<String>(arr.length())
        for (i in 0 until arr.length()) {
            val text = arr.optString(i, "")
            if (text.isNotEmpty() && text != "null") out += text
        }
        return out
    }
}
