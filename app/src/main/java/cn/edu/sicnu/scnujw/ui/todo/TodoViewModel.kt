package cn.edu.sicnu.scnujw.ui.todo

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cn.edu.sicnu.scnujw.core.jw.ScoreCache
import cn.edu.sicnu.scnujw.core.todo.DayView
import cn.edu.sicnu.scnujw.core.todo.TodoDay
import cn.edu.sicnu.scnujw.core.todo.TodoDoc
import cn.edu.sicnu.scnujw.core.todo.TodoItem
import cn.edu.sicnu.scnujw.core.todo.TodoProject
import cn.edu.sicnu.scnujw.core.todo.TodoProjects
import cn.edu.sicnu.scnujw.core.todo.TodoRoutine
import cn.edu.sicnu.scnujw.core.todo.TodoRoutines
import cn.edu.sicnu.scnujw.core.todo.TodoRules
import cn.edu.sicnu.scnujw.core.todo.TodoStats
import cn.edu.sicnu.scnujw.core.todo.TodoStatsCalc
import cn.edu.sicnu.scnujw.core.todo.TodoStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

/**
 * 待办的状态（2.1.9 起由整个应用共用一份）。
 *
 * 为什么是 Activity 级：首页卡片、待办全功能页、平板右栏的「待办」tab 是三个不同的
 * 组合点，但操作的是同一份数据。2.1.8 里 viewModel() 挂在 home 的 NavBackStackEntry 上，
 * 开了新页面就会拿到另一个实例，两边内存各说各话（改完回首页看不到）。
 * 现在由 AppScaffold 用 Activity 级 viewModel() 创建，三个入口都传同一个实例。
 *
 * 唯一事实源仍是磁盘：[doc] 是内存镜像，每次改动立刻落盘（IO 线程）。
 */
class TodoViewModel : ViewModel() {

    /** 全量文档。界面只读，改动一律走下面的方法。 */
    var doc by mutableStateOf(TodoDoc())
        private set

    /** 新增输入框的即时文本（今日 / 待办集共用）。 */
    var draft by mutableStateOf("")

    /** 长期任务输入框。 */
    var routineDraft by mutableStateOf("")

    /**
     * 是否已经从磁盘读过一次（2.2.6）。
     *
     * 没有这个信号时，[doc] 的初值是空文档，界面在第一帧会先画「今天还没有待办」这句
     * **假空态**，读到盘之后再换成真内容 —— 冷启动看起来就是「闪一句错的话」。
     * 首页卡片据此在 [loaded] 为假时渲染骨架。
     */
    var loaded by mutableStateOf(false)
        private set

    /** 「今天」；跨零点回前台时由 [refreshDay] 推进。 */
    var today by mutableStateOf(LocalDate.now())
        private set

    /** 待办集里正在看的那一天（默认今天）。 */
    var browsing by mutableStateOf(LocalDate.now())
        private set

    private var owner: String? = null

    /** 一次性入口是否已经跑过（[loaded] 是「结果到没到」，这个是「有没有发起过」）。 */
    private var startedLoad = false

    /** 幂等加载：首次进任意待办界面读盘，顺带做一次跨天推进。 */
    fun load(ctx: Context) {
        if (startedLoad) return
        startedLoad = true
        viewModelScope.launch {
            val snapshot = withContext(Dispatchers.IO) {
                runCatching {
                    val owner = ScoreCache.profileCode(ctx)
                    val raw = TodoStore.load(ctx, owner)
                    val rolled = TodoDay.rollover(raw, LocalDate.now())
                    if (rolled != raw) TodoStore.save(ctx, rolled, owner)
                    owner to rolled
                }.getOrNull()
            }
            if (snapshot != null) {
                owner = snapshot.first
                doc = snapshot.second
            }
            // 读失败也要置真：否则骨架会一直转，「读不出来」和「还在读」就被混成一种表现了。
            loaded = true
        }
    }

    /**
     * 外部（AI 的写工具）改了磁盘之后重读一次（2.2.3）。
     *
     * [load] 的入口是一次性的，正常路径下不会重读；这里显式绕过它。
     * 不做跨天推进 —— 那是 [refreshDay] 的职责，两个动作混在一起会让
     * 「AI 加了条待办」顺带把昨天的未完成项搬走，学生看不出发生过什么。
     */
    fun reload(ctx: Context) {
        val app = ctx.applicationContext
        viewModelScope.launch {
            val snapshot = withContext(Dispatchers.IO) {
                runCatching {
                    val owner = ScoreCache.profileCode(app)
                    owner to TodoStore.load(app, owner)
                }.getOrNull()
            } ?: return@launch
            owner = snapshot.first
            doc = TodoDay.rollover(snapshot.second, today)
            loaded = true
        }
    }

    /** 回到前台：跨过零点时把「今天」推进一天，并按开关处理昨天的未完成项。 */
    fun refreshDay(ctx: Context) {
        val now = LocalDate.now()
        if (now == today) return
        today = now
        browsing = now
        val rolled = TodoDay.rollover(doc, now)
        if (rolled != doc) {
            doc = rolled
            persist(ctx)
        }
    }

    /* ─────────────────────────── 读 ─────────────────────────── */

    fun todayView(): DayView = TodoDay.view(doc, today, today)

    fun viewOf(date: LocalDate): DayView = TodoDay.view(doc, date, today)

    fun history(): List<TodoItem> = TodoDay.history(doc, today)

    fun stats(): TodoStats = TodoStatsCalc.compute(doc, today)

    fun routines(): List<TodoRoutine> = doc.routines

    fun projects(): List<TodoProject> = doc.projects

    /* ─────────────────────────── 写：条目 ─────────────────────────── */

    /** 「今日」段用：往今天加一条。待办集的日视图自己带日期走 [addAt]。 */
    fun add(ctx: Context) {
        val text = draft
        if (TodoRules.normalize(text).isEmpty()) return
        draft = ""
        appendItem(ctx, text, today)
    }

    /** 今日段 / 待办集用：往指定日期加一条。 */
    fun addAt(ctx: Context, text: String, date: LocalDate) = appendItem(ctx, text, date)

    private fun appendItem(ctx: Context, text: String, date: LocalDate) {
        // 2.2.7：还没读到盘就不许写。
        //
        // 界面这一层已经把输入框禁用了，但那是「看得见的防线」。这里再挡一次，
        // 是因为后果不只是「点了没反应」——`doc` 为空时写盘会用 `owner = null`
        // 落到 `todo_v1:local`，而真数据在 `todo_v1:<学号>`；随后 [load] 一覆盖，
        // 学生刚敲的那条静默消失。任何将来新增的入口都不会绕过这一行。
        if (!loaded) return
        val items = TodoRules.add(doc.items, text, date, System.currentTimeMillis())
        if (items === doc.items) return
        doc = doc.copy(items = items)
        persist(ctx)
    }

    fun toggle(ctx: Context, id: String) {
        val item = doc.items.firstOrNull { it.id == id } ?: return
        toggleItem(ctx, item)
    }

    /** 勾选一条：真实条目翻转；长期任务的派生条目先落盘再翻转。 */
    fun toggleItem(ctx: Context, item: TodoItem) {
        val now = System.currentTimeMillis()
        if (item.virtual) {
            val routine = doc.routines.firstOrNull {
                TodoItem.virtualId(it.id, item.date) == item.id
            } ?: return
            val before = doc.items.map { it.id }.toSet()
            val items = TodoRoutines.materialize(
                doc.items, routine.id, LocalDate.parse(item.date), now, routine.text,
            )
            val routines = doc.routines.map {
                if (it.id == routine.id) it.copy(lastSpawned = item.date) else it
            }
            var next = doc.copy(items = items, routines = routines)
            val created = items.firstOrNull { it.id !in before }
            if (created != null) {
                next = TodoStatsCalc.logDone(next, created, now)
            }
            doc = next
            persist(ctx)
            return
        }
        val items = TodoRules.toggle(doc.items, item.id, now)
        if (items == doc.items) return
        var next = doc.copy(items = items)
        // 由未完成 → 完成：补一条日志（统计用）；反向不删日志，历史完成事实仍然成立
        val updated = items.firstOrNull { it.id == item.id }
        if (updated != null && updated.done && !item.done) {
            next = TodoStatsCalc.logDone(next, updated, now)
        }
        doc = next
        persist(ctx)
    }

    fun remove(ctx: Context, id: String) {
        val items = TodoRules.remove(doc.items, id)
        if (items.size == doc.items.size) return
        doc = doc.copy(items = items)
        persist(ctx)
    }

    fun setText(ctx: Context, id: String, text: String) {
        val items = TodoRules.setText(doc.items, id, text)
        if (items == doc.items) return
        doc = doc.copy(items = items)
        persist(ctx)
    }

    fun clearDone(ctx: Context, date: LocalDate) {
        val items = TodoRules.clearDone(doc.items, date)
        if (items.size == doc.items.size) return
        doc = doc.copy(items = items)
        persist(ctx)
    }

    /** 历史任务：放回今天（保留原计划日，界面上仍标「原计划 x 月 x 日」）。 */
    fun restore(ctx: Context, id: String) {
        if (doc.items.none { it.id == id }) return
        doc = doc.copy(items = doc.items.map { if (it.id == id) TodoDay.restore(it, today) else it })
        persist(ctx)
    }

    fun clearHistory(ctx: Context) {
        val day = today.toString()
        val items = doc.items.filterNot { !it.done && it.date < day }
        if (items.size == doc.items.size) return
        doc = doc.copy(items = items)
        persist(ctx)
    }

    /* ─────────────────────────── 写：长期任务 ─────────────────────────── */

    fun addRoutine(ctx: Context) {
        // 与 [appendItem] 同一条理由：读盘前写会落到另一把键上，随后被覆盖。
        if (!loaded) return
        val text = TodoRules.normalize(routineDraft)
        if (text.isEmpty()) return
        routineDraft = ""
        val repeat = TodoRoutines.parseRepeat(text) ?: TodoRoutines.normRepeat(null)
        val routine = TodoRoutine(
            id = TodoRoutines.newId(),
            text = text,
            repeat = repeat,
            start = today.toString(),
            until = today.plusDays(TodoRoutines.DEFAULT_DAYS).toString(),
        )
        doc = doc.copy(routines = doc.routines + routine)
        persist(ctx)
    }

    fun toggleRoutine(ctx: Context, id: String) {
        doc = doc.copy(
            routines = doc.routines.map { if (it.id == id) it.copy(active = !it.active) else it },
        )
        persist(ctx)
    }

    fun removeRoutine(ctx: Context, id: String) {
        doc = doc.copy(routines = doc.routines.filterNot { it.id == id })
        persist(ctx)
    }

    fun renewRoutine(ctx: Context, id: String) {
        doc = doc.copy(
            routines = doc.routines.map { if (it.id == id) TodoRoutines.renew(it, today) else it },
        )
        persist(ctx)
    }

    /* ─────────────────────────── 写：项目 ─────────────────────────── */

    fun addProject(ctx: Context, name: String) {
        if (!loaded) return
        val project = TodoProjects.new(name, doc.projects.size) ?: return
        doc = doc.copy(projects = doc.projects + project)
        persist(ctx)
    }

    fun removeProject(ctx: Context, id: String) {
        doc = doc.copy(projects = doc.projects.filterNot { it.id == id })
        persist(ctx)
    }

    fun updateProject(ctx: Context, project: TodoProject) {
        doc = doc.copy(projects = doc.projects.map { if (it.id == project.id) project else it })
        persist(ctx)
    }

    fun pushProjectToDay(ctx: Context, project: TodoProject, taskIds: Set<String>?, date: LocalDate) {
        val items = TodoProjects.pushToDay(project, taskIds, doc.items, date, System.currentTimeMillis())
        if (items.size == doc.items.size) return
        doc = doc.copy(items = items)
        persist(ctx)
    }

    /* ─────────────────────────── 写：偏好 ─────────────────────────── */

    fun setCarryOver(ctx: Context, enabled: Boolean) {
        if (doc.carryOver == enabled) return
        doc = doc.copy(carryOver = enabled)
        persist(ctx)
    }

    fun browseTo(date: LocalDate) {
        browsing = date
    }

    private fun persist(ctx: Context) {
        val snapshot = doc
        val owner = owner
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { TodoStore.save(ctx.applicationContext, snapshot, owner) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // 落盘失败不撤内存：用户这一下操作照样看得见，下次读写会再试。
            }
        }
    }
}
