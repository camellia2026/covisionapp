package cn.edu.sicnu.scnujw.core.todo

import java.time.LocalDate
import java.util.UUID

/**
 * 长期任务：每天 / 每周几 / 每 N 天要做的事（健身、每周三交作业、每三天交一次周报）。
 *
 * 口径与桌面端 `recur.js` 一致：
 *  - [until] 默认从创建日起 90 天，到期后不再派生，可以「续期」；
 *  - [skips] 记录用户单独跳过的那几天（删掉派生出来的一次并不代表关掉长期任务）；
 *  - [lastSpawned] 记今天已经派生过：用户把当天那条删了，不应该又被派生回来。
 *
 * 全部是纯函数 —— 跨天推进是这套逻辑里最容易算错一天的环节，必须在 JVM 上锁住。
 */
data class TodoRoutine(
    val id: String,
    val text: String,
    val active: Boolean = true,
    val repeat: Repeat = Repeat.Daily,
    /** 生效起始日 `yyyy-MM-dd`。 */
    val start: String,
    /** 有效期最后一天 `yyyy-MM-dd`（含）。 */
    val until: String,
    val lastSpawned: String? = null,
    val skips: List<String> = emptyList(),
)

/** 重复规则。[days] 用 `DayOfWeek.value`（周一 = 1 … 周日 = 7），与 `java.time` 对齐。 */
sealed interface Repeat {
    data object Daily : Repeat
    data class Weekly(val days: List<Int>) : Repeat
    data class Interval(val every: Int) : Repeat
}

object TodoRoutines {

    /** 默认有效期：90 天（含起始日）。 */
    const val DEFAULT_DAYS = 89L

    /** 生效期至少保到明天，避免「一升级就过期」。 */
    private const val UPGRADE_FLOOR_DAYS = 1L

    /** 单条长期任务最多记 120 个跳过日，再多就没人能追溯了。 */
    private const val MAX_SKIPS = 120

    fun newId(): String = UUID.randomUUID().toString()

    /** 规范化重复规则：空白 / 非法值一律退回「每天」，周几去重升序。 */
    fun normRepeat(repeat: Repeat?): Repeat = when (repeat) {
        null, is Repeat.Daily -> Repeat.Daily
        is Repeat.Weekly -> {
            val days = repeat.days.filter { it in 1..7 }.distinct().sorted()
            if (days.isEmpty()) Repeat.Daily else Repeat.Weekly(days)
        }
        is Repeat.Interval -> Repeat.Interval(repeat.every.coerceIn(1, 365))
    }

    /** 「每天」「每周三」「每 3 天」—— 界面与卡片共用这一份。 */
    fun label(repeat: Repeat?): String = when (val r = normRepeat(repeat)) {
        is Repeat.Daily -> "每天"
        // 桌面端口径：只在第一个前面写「周」——「每周一、三、日」，
        // 不是「每周一、周三、周日」（后者读起来像三个独立任务）
        is Repeat.Weekly -> "每周" + r.days.joinToString("、") { "一二三四五六日"[it - 1].toString() }
        is Repeat.Interval -> "每 ${r.every} 天"
    }

    /**
     * 按文字猜重复规则：`每周三` / `每周三、五` / `每3天` / `每 3 天`；猜不出就返回 null，
     * 由调用方退回默认「每天」。只在「长期任务」新增行里用，不做花哨的自然语言解析。
     */
    fun parseRepeat(text: String): Repeat? {
        val t = text.trim()
        val weekly = Regex("每\\s*周\\s*([一二三四五六日、,，\\s]+)").find(t)
        if (weekly != null) {
            val days = weekly.groupValues[1].mapNotNull { ch ->
                val idx = "一二三四五六日".indexOf(ch)
                if (idx >= 0) idx + 1 else null
            }.distinct().sorted()
            if (days.isNotEmpty()) return Repeat.Weekly(days)
        }
        val interval = Regex("每\\s*(\\d+)\\s*天").find(t)
        if (interval != null) {
            val n = interval.groupValues[1].toIntOrNull() ?: return null
            if (n >= 1) return Repeat.Interval(n)
        }
        return null
    }

    /** 有效期最后一天；数据里没有 [TodoRoutine.until] 时按起始日 + 89 天，但不早于明天。 */
    fun untilOf(routine: TodoRoutine, today: LocalDate): LocalDate {
        val parsed = runCatching { LocalDate.parse(routine.until) }.getOrNull()
        if (parsed != null) return parsed
        val start = runCatching { LocalDate.parse(routine.start) }.getOrNull() ?: today
        val byStart = start.plusDays(DEFAULT_DAYS)
        val floor = today.plusDays(UPGRADE_FLOOR_DAYS)
        return if (byStart < floor) floor else byStart
    }

    fun isExpired(routine: TodoRoutine, today: LocalDate): Boolean = untilOf(routine, today).isBefore(today)

    fun daysLeft(routine: TodoRoutine, today: LocalDate): Long =
        java.time.temporal.ChronoUnit.DAYS.between(today, untilOf(routine, today))

    /** 这一天该不该出现。跳过日、有效期外、未启用、周几不符都返回 false。 */
    fun isDue(routine: TodoRoutine, date: LocalDate, today: LocalDate = LocalDate.now()): Boolean {
        if (!routine.active) return false
        val iso = date.toString()
        if (iso in routine.skips) return false
        if (date.isAfter(untilOf(routine, today))) return false
        return when (val repeat = normRepeat(routine.repeat)) {
            is Repeat.Daily -> true
            is Repeat.Weekly -> date.dayOfWeek.value in repeat.days
            is Repeat.Interval -> {
                val start = runCatching { LocalDate.parse(routine.start) }.getOrNull() ?: return true
                val diff = java.time.temporal.ChronoUnit.DAYS.between(start, date)
                diff >= 0 && diff % repeat.every == 0L
            }
        }
    }

    /** 从 [from] 起往后数 [count] 次该出现的日期（最长扫一年）。 */
    fun nextDates(
        routine: TodoRoutine,
        from: LocalDate,
        count: Int = 3,
        today: LocalDate = LocalDate.now(),
    ): List<LocalDate> {
        val end = untilOf(routine, today)
        val out = ArrayList<LocalDate>(count)
        var cursor = from
        var guard = 0
        while (out.size < count && guard < 366) {
            if (cursor.isAfter(end)) break
            if (isDue(routine, cursor, today)) out += cursor
            cursor = cursor.plusDays(1)
            guard++
        }
        return out
    }

    /** 跳过某一天：只影响这一天，不改 [TodoRoutine.active]。 */
    fun skip(routine: TodoRoutine, date: LocalDate): TodoRoutine {
        val iso = date.toString()
        if (iso in routine.skips) return routine
        val skips = (routine.skips + iso).sorted().takeLast(MAX_SKIPS)
        return routine.copy(skips = skips, lastSpawned = iso)
    }

    /** 续期：有效期推到今天 + 89 天，并重新启用。 */
    fun renew(routine: TodoRoutine, today: LocalDate): TodoRoutine =
        routine.copy(
            until = today.plusDays(DEFAULT_DAYS).toString(),
            active = true,
            lastSpawned = null,
        )

    /**
     * 某一天该出现的长期任务（派生、不落盘）。
     *
     * 已经真实存在于当天的条目（`source == 长期任务` 且文字相同）不再重复派生 ——
     * 用户勾过之后，派生条目会变成真实条目，重复派生会出现两条一样的。
     */
    fun occurrencesFor(
        routines: List<TodoRoutine>,
        date: LocalDate,
        existing: List<TodoItem>,
        today: LocalDate,
    ): List<TodoItem> {
        if (date.isBefore(today)) return emptyList()
        val iso = date.toString()
        val already = existing
            .filter { it.date == iso && it.source == SOURCE_LABEL && !it.virtual }
            .map { it.text }
            .toSet()
        return routines.mapNotNull { routine ->
            if (routine.text in already) return@mapNotNull null
            if (date == today && routine.lastSpawned == iso) return@mapNotNull null
            if (!isDue(routine, date, today)) return@mapNotNull null
            TodoItem(
                id = TodoItem.virtualId(routine.id, iso),
                text = routine.text,
                done = false,
                date = iso,
                createdAt = 0L,
                source = SOURCE_LABEL,
            )
        }
    }

    /** 派生条目勾选：把它写成真实条目并标记完成。 */
    fun materialize(
        items: List<TodoItem>,
        routineId: String,
        date: LocalDate,
        now: Long,
        routineText: String,
    ): List<TodoItem> {
        val iso = date.toString()
        if (items.any { it.date == iso && it.source == SOURCE_LABEL && it.text == routineText && !it.virtual }) {
            return items
        }
        return items + TodoItem(
            id = TodoRules.newId(),
            text = routineText,
            done = true,
            date = iso,
            createdAt = now,
            doneAt = now,
            source = SOURCE_LABEL,
        )
    }

    /** 派生条目在界面上的标识：`TodoItem.source` 用的固定字符串。 */
    const val SOURCE_LABEL = "长期任务"
}
