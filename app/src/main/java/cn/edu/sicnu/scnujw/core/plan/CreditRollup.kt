package cn.edu.sicnu.scnujw.core.plan

/**
 * 学分汇总与学期统计（直译自项目组桌面端 `src/shared/logic/credits.ts`）。
 *
 * 保持与桌面端逐条一致的口径：
 *  - 只有 [CourseStatus.COMPLETED] 计入 `earned`；`IN_PROGRESS` 单列，避免「在修」被当成「已修」；
 *  - 剩余学分按 `max(0, required - earned)` 截底，超额修不产生负剩余；
 *  - 模块短标签走四条固定替换（文化素质教育→文化、专业教育→专业、自主发展→自主、去掉尾部「课」字）；
 *  - 未知模块码按字符串哈希稳定落 6 档配色，同一方案每次渲染颜色一致。
 *
 * 全部纯函数，**不依赖 Android**，由 `CreditRollupTest` 直接覆盖。
 */
object CreditRollup {

    /** 6 档配色槽位；实际颜色由 UI 主题映射，这里只给稳定的索引。 */
    const val COLOR_SLOTS = 6

    /** 浮点比较与展示统一保留两位，与桌面端 `round2` 同口径。 */
    fun round2(value: Double): Double = kotlin.math.round(value * 100.0) / 100.0

    /**
     * 把「文化素质教育课程-必修课」压成「文化必修」这类短标签。
     *
     * 规则与桌面端一致：先按第一个 `-` 拆成主体与性质，再对主体做四条替换、对性质去掉尾部「课」。
     * 没有 `-` 的名字原样返回（例如目录里个别「-」缺失的旧条目）。
     */
    fun shortModuleLabel(name: String): String {
        val idx = name.indexOf('-')
        if (idx <= 0 || idx == name.length - 1) return name
        val subjectRaw = name.substring(0, idx)
        val natureRaw = name.substring(idx + 1)

        var subject = subjectRaw
            .replace("文化素质教育", "文化")
            .replace("专业教育", "专业")
            .replace("自主发展", "自主")
        if (subject.endsWith("课程")) subject = subject.removeSuffix("课程")

        val nature = if (natureRaw.endsWith("课")) natureRaw.removeSuffix("课") else natureRaw
        val label = (subject + nature).trim()
        return label.ifBlank { name }
    }

    /**
     * 模块码 → 配色槽位（0..[COLOR_SLOTS]-1）。
     *
     * 同一份方案每次渲染颜色必须一致，所以用稳定的字符串哈希（`hash * 31 + char`），
     * 不能用 `String.hashCode()`：它虽然也是稳定的，但负数取模在 Kotlin 里会得到负索引，
     * 这里显式用无符号右移与取模。
     */
    fun moduleColorIndex(code: String): Int {
        var hash = 0L
        for (ch in code) {
            hash = (hash * 31 + ch.code) and 0xFFFFFFFFL
        }
        return (hash % COLOR_SLOTS).toInt()
    }

    /** 某个模块下的课程。 */
    fun coursesOfModule(scheme: CurriculumScheme, moduleCode: String): List<CurriculumCourse> =
        scheme.courses.filter { it.categoryCode == moduleCode }

    fun rollupModules(
        scheme: CurriculumScheme,
        progress: Map<String, CourseProgress>,
    ): List<ModuleRollup> = scheme.modules.map { module ->
        val courses = coursesOfModule(scheme, module.code)
        var earned = 0.0
        var inProgress = 0.0
        var completedCount = 0
        for (course in courses) {
            when (progress[course.id]?.status ?: CourseStatus.PENDING) {
                CourseStatus.COMPLETED -> {
                    earned += course.credits
                    completedCount += 1
                }
                CourseStatus.IN_PROGRESS -> inProgress += course.credits
                CourseStatus.PENDING -> Unit
            }
        }
        ModuleRollup(
            code = module.code,
            name = module.name,
            shortLabel = shortModuleLabel(module.name),
            required = module.minCredits,
            earned = round2(earned),
            inProgress = round2(inProgress),
            remaining = round2(kotlin.math.max(0.0, module.minCredits - earned)),
            courseCount = courses.size,
            completedCount = completedCount,
            colorIndex = moduleColorIndex(module.code),
        )
    }

    /** 全局学分：`required` 取方案的毕业学分，而不是各模块之和（模块要求可能低于实际毕业线）。 */
    fun creditTotals(
        scheme: CurriculumScheme,
        progress: Map<String, CourseProgress>,
    ): CreditTotals {
        var earned = 0.0
        var inProgress = 0.0
        var completed = 0
        for (course in scheme.courses) {
            when (progress[course.id]?.status ?: CourseStatus.PENDING) {
                CourseStatus.COMPLETED -> {
                    earned += course.credits
                    completed += 1
                }
                CourseStatus.IN_PROGRESS -> inProgress += course.credits
                CourseStatus.PENDING -> Unit
            }
        }
        return CreditTotals(
            required = scheme.totalMinCredits,
            earned = round2(earned),
            inProgress = round2(inProgress),
            remaining = round2(kotlin.math.max(0.0, scheme.totalMinCredits - earned)),
            completedCount = completed,
            courseCount = scheme.courses.size,
        )
    }

    /**
     * 按建议学期分组：1..8 递增，**0（灵活安排）永远排在最后**。
     *
     * 用 LinkedHashMap 显式排序而不是 `toSortedMap()`：后者会把 0 排在最前，
     * 而「灵活安排」在培养方案里是收尾段（讲座、实习、毕业设计一类），放第一屏会误导。
     */
    fun coursesBySemester(scheme: CurriculumScheme): Map<Int, List<CurriculumCourse>> {
        val grouped = scheme.courses.groupBy { it.semester }
        if (grouped.isEmpty()) return grouped
        val out = LinkedHashMap<Int, List<CurriculumCourse>>()
        grouped.keys.filter { it != 0 }.sorted().forEach { out[it] = grouped.getValue(it) }
        grouped[0]?.let { out[0] = it }
        return out
    }

    /** 学期统计：从 [coursesBySemester] 派生，供学期 Tab 上的完成率与学分。 */
    fun semesterStats(
        scheme: CurriculumScheme,
        progress: Map<String, CourseProgress>,
    ): List<SemesterStats> = coursesBySemester(scheme).map { (semester, courses) ->
        var credits = 0.0
        var earned = 0.0
        var completed = 0
        for (course in courses) {
            credits += course.credits
            if ((progress[course.id]?.status ?: CourseStatus.PENDING) == CourseStatus.COMPLETED) {
                earned += course.credits
                completed += 1
            }
        }
        SemesterStats(
            semester = semester,
            courseCount = courses.size,
            completedCount = completed,
            credits = round2(credits),
            earnedCredits = round2(earned),
        )
    }
}
