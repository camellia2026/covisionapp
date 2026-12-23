package cn.edu.sicnu.scnujw.core.todo

import java.util.UUID

/**
 * 项目：把一个目标拆成任务，任务还能再拆子任务（桌面端「待办集 → 项目」视图）。
 *
 * 项目里的任务**不自动出现在今天** —— 只有用户点「加入今天」才复制成一条当天待办
 * （`source = 项目名`）。这样今天该做什么仍然由「今天」决定，项目只是一个仓库。
 */
data class TodoProject(
    val id: String,
    val name: String,
    /** 色点：取 `core/todo/TodoProjectPalette` 的下标，渲染时再换成具体颜色。 */
    val color: Int = 0,
    val tasks: List<TodoProjectTask> = emptyList(),
) {
    val doneCount: Int get() = tasks.count { it.done }
    val total: Int get() = tasks.size
}

data class TodoProjectTask(
    val id: String,
    val text: String,
    val done: Boolean = false,
    val subtasks: List<TodoSubtask> = emptyList(),
) {
    val subtaskDone: Int get() = subtasks.count { it.done }
    /** 有子任务时，父任务的完成度按子任务算；没有子任务时看自己。 */
    val doneRatio: Float
        get() = when {
            subtasks.isNotEmpty() -> subtaskDone.toFloat() / subtasks.size
            done -> 1f
            else -> 0f
        }
}

data class TodoSubtask(
    val id: String,
    val text: String,
    val done: Boolean = false,
)

object TodoProjects {

    const val MAX_NAME = 24

    fun newId(): String = UUID.randomUUID().toString()

    fun new(name: String, color: Int = 0, id: String = newId()): TodoProject? {
        val trimmed = TodoRules.normalize(name).take(MAX_NAME)
        if (trimmed.isEmpty()) return null
        return TodoProject(id = id, name = trimmed, color = color.coerceAtLeast(0))
    }

    fun rename(project: TodoProject, name: String): TodoProject {
        val trimmed = TodoRules.normalize(name).take(MAX_NAME)
        return if (trimmed.isEmpty()) project else project.copy(name = trimmed)
    }

    fun addTask(project: TodoProject, text: String, id: String = newId()): TodoProject {
        val trimmed = TodoRules.normalize(text)
        if (trimmed.isEmpty()) return project
        return project.copy(tasks = project.tasks + TodoProjectTask(id = id, text = trimmed))
    }

    fun toggleTask(project: TodoProject, taskId: String): TodoProject =
        project.copy(
            tasks = project.tasks.map {
                if (it.id == taskId) it.copy(done = !it.done) else it
            },
        )

    fun removeTask(project: TodoProject, taskId: String): TodoProject =
        project.copy(tasks = project.tasks.filterNot { it.id == taskId })

    fun addSubtask(project: TodoProject, taskId: String, text: String, id: String = newId()): TodoProject {
        val trimmed = TodoRules.normalize(text)
        if (trimmed.isEmpty()) return project
        return project.copy(
            tasks = project.tasks.map {
                if (it.id == taskId) it.copy(subtasks = it.subtasks + TodoSubtask(id = id, text = trimmed)) else it
            },
        )
    }

    fun toggleSubtask(project: TodoProject, taskId: String, subtaskId: String): TodoProject =
        project.copy(
            tasks = project.tasks.map { task ->
                if (task.id != taskId) return@map task
                task.copy(
                    subtasks = task.subtasks.map {
                        if (it.id == subtaskId) it.copy(done = !it.done) else it
                    },
                )
            },
        )

    fun removeSubtask(project: TodoProject, taskId: String, subtaskId: String): TodoProject =
        project.copy(
            tasks = project.tasks.map { task ->
                if (task.id != taskId) return@map task
                task.copy(subtasks = task.subtasks.filterNot { it.id == subtaskId })
            },
        )

    /**
     * 把项目里的若干任务复制进某一天。
     *
     * 已经复制过的任务不重复复制（同一天、同项目名、同文字视为已加入）——
     * 否则反复点「加入今天」会堆出一串一模一样的条目。
     */
    fun pushToDay(
        project: TodoProject,
        taskIds: Set<String>?,
        items: List<TodoItem>,
        date: java.time.LocalDate,
        now: Long,
    ): List<TodoItem> {
        val iso = date.toString()
        val selected = project.tasks.filter { taskIds == null || it.id in taskIds }
        if (selected.isEmpty()) return items
        val existing = items
            .filter { it.date == iso && it.source == project.name }
            .map { it.text }
            .toSet()
        val additions = selected
            .filter { it.doneRatio < 1f && it.text !in existing }
            .take((TodoRules.MAX_PER_DAY - items.count { it.date == iso }).coerceAtLeast(0))
            .mapIndexed { index, task ->
                TodoItem(
                    id = newId(),
                    text = task.text,
                    done = false,
                    date = iso,
                    createdAt = now + index,
                    source = project.name,
                )
            }
        return if (additions.isEmpty()) items else items + additions
    }

    /** 项目色板：与桌面端的六色一致；下标越界回落到第一个。 */
    val PALETTE: List<Long> = listOf(
        0xFF66C79EL, // 青
        0xFFFF9A76L, // 橙
        0xFFE8B24CL, // 金
        0xFF7FB3E8L, // 蓝
        0xFFC49BE0L, // 紫
        0xFFE88FA8L, // 粉
    )

    fun colorOf(index: Int): Long = PALETTE[Math.floorMod(index, PALETTE.size)]
}
