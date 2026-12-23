package cn.edu.sicnu.scnujw.core.plan

import cn.edu.sicnu.scnujw.core.jw.CreditCategory
import cn.edu.sicnu.scnujw.core.jw.LearnCourse
import cn.edu.sicnu.scnujw.core.jw.LearnProgress
import cn.edu.sicnu.scnujw.core.jw.ScoreParser
import cn.edu.sicnu.scnujw.core.jw.ScoreRow
import cn.edu.sicnu.scnujw.core.jw.StudentInfo
import java.time.LocalDate
import kotlin.math.max

/**
 * 教务数据 → 培养计划的桥接层。
 *
 * 与桌面端同一条链条（`src/main/edu/systems/zfAcademics.ts`）：**学生信息卡**给出专业与年级，
 * **学习进度页**给出模块最低学分、已获学分与每门课的成绩，**成绩页**给出绩点。
 * 三者汇合后才谈得上「培养计划里的学分和成绩页是同一份数据」。
 *
 * 匹配口径：
 *  - 课程：优先用课程代码。培养方案里的 `CurriculumCourse.id` 就是教务课程代码
 *    （`assets/curriculum/xxjs_2025.json` 的 251700 / 251606 与学习进度页一致），
 *    代码缺失时才退回归一化课名。
 *  - 模块：按模块全名匹配；对不上就用方案自己的学分要求。
 *
 * 全部是纯函数，不依赖 Android，由 `JwPlanBridgeTest` 覆盖。
 */
object JwPlanBridge {

    /** 学习进度页里表示「尚未修读 / 未出成绩」的记号。 */
    private const val NOT_TAKEN = "×"

    /** 课名里的「（属性：选修中的必选课程）」标记，匹配时去掉。 */
    private val ATTR_SUFFIX = Regex("""[（(]属性[：:][^）)]*[）)]""")

    /** 五级制的文字成绩 → 百分制参考值（与 `ScoreParser` 的通过档同一套词）。 */
    private val GRADE_TEXT = listOf(
        "优秀" to 95.0, "优" to 95.0,
        "良好" to 85.0, "良" to 85.0,
        "中等" to 75.0, "中" to 75.0,
        "及格" to 65.0, "合格" to 65.0, "通过" to 65.0,
    )

    private val FAIL_TEXT = listOf("不及格", "不合格", "不通过", "未通过")

    /* ─────────────────────────── 结果模型 ─────────────────────────── */

    /**
     * 合并后的进度。
     *
     * [fromJw] 里的课程由教务决定状态与成绩，界面应设为只读 ——
     * 让用户把一门真实不及格的课点成「已通过」会让学分统计失真。
     */
    data class Progress(
        val courses: Map<String, CourseProgress>,
        val fromJw: Set<String>,
    )

    /* ─────────────────────────── 学期换算 ─────────────────────────── */

    /**
     * 入学学年 → 当前学期号（1..8）。
     *
     * 中国高校学年 9 月起点：2025 级在 2026-11 是大二上，即第 3 学期。
     * 超过四年的按第 8 学期算（延期毕业仍显示最后一学年），与桌面端 `gradeOf` 的夹取一致。
     */
    fun currentSemesterOf(enrollmentYear: Int?, today: LocalDate = LocalDate.now()): Int? {
        if (enrollmentYear == null || enrollmentYear !in 2000..2100) return null
        val academicYearStart = if (today.monthValue >= 9) today.year else today.year - 1
        val grade = (academicYearStart - enrollmentYear + 1).coerceIn(1, 4)
        return (grade - 1) * 2 + if (today.monthValue >= 9) 1 else 2
    }

    /** 学习进度页的「第二学年一」→ 第 3 学期；「小学期」与未知学期记 0（灵活安排）。 */
    fun semesterOfTerm(term: String?): Int {
        val t = term?.trim().orEmpty()
        if (t.isEmpty()) return 0
        val year = when {
            t.startsWith("第一学年") -> 1
            t.startsWith("第二学年") -> 2
            t.startsWith("第三学年") -> 3
            t.startsWith("第四学年") -> 4
            else -> return 0
        }
        val half = when {
            t.endsWith("一") -> 1
            t.endsWith("二") -> 2
            else -> return 0
        }
        return (year - 1) * 2 + half
    }

    /* ─────────────────────────── 课程匹配 ─────────────────────────── */

    /** 课名归一化：去掉「（属性：…）」与所有空白。只用于代码缺失时的兜底匹配。 */
    fun normalizeName(raw: String): String =
        raw.replace(ATTR_SUFFIX, "").replace(Regex("""\s+"""), "").trim()

    private fun keyOf(code: String, name: String): String {
        val c = code.trim()
        return if (c.isNotEmpty()) "code:$c" else "name:" + normalizeName(name)
    }

    /**
     * 一条成绩的文字 → (是否通过, 百分制参考分)。
     *
     * 返回 null 表示「还没出成绩」（空白或 `×`），与「不及格」是两件事：
     * 前者是未修，后者是修了没过、要重修。
     */
    fun gradeOf(text: String?, gpa: Double? = null): Pair<Boolean, Double?>? {
        val t = text?.trim().orEmpty()
        // 「×」是明确未修；空白只是「这一列没写」，还可能从绩点判断
        if (t == NOT_TAKEN) return null
        if (t.isNotEmpty()) {
            t.toDoubleOrNull()?.let { n -> return (n >= 60.0) to n }
            if (FAIL_TEXT.any { t.contains(it) }) return false to null
            GRADE_TEXT.firstOrNull { t.contains(it.first) }?.let { return true to it.second }
        }
        // 只有绩点、没有文字成绩：绩点 > 0 即通过
        gpa?.let { return (it > 0.0) to null }
        return null
    }

    /**
     * 把学习进度与成绩两份记录并成一张索引。
     *
     * 同一门课可能同时出现在两处（学习进度页含全部课程，成绩页只含已出分的）。
     * 合并规则：**已通过优先**，都通过时取更高分；成绩页的绩点用来判定「挂了」这种文字看不出来的情况。
     */
    private fun buildIndex(learn: LearnProgress?, scores: List<ScoreRow>): Map<String, Pair<Boolean, Double?>> {
        val out = HashMap<String, Pair<Boolean, Double?>>()

        fun put(key: String, passed: Boolean, score: Double?) {
            val old = out[key]
            out[key] = when {
                old == null -> passed to score
                old.first && !passed -> old                    // 已经通过就别被一条失败记录盖掉
                !old.first && passed -> passed to score
                else -> passed to (maxOf(old.second ?: 0.0, score ?: 0.0).takeIf { it > 0.0 })
            }
        }

        for (cat in learn?.categories.orEmpty()) {
            for (c in cat.courses) {
                val g = gradeOf(c.score) ?: continue
                put(keyOf(c.code, c.name), g.first, g.second)
            }
        }
        for (r in scores) {
            val g = gradeOf(r.scoreText, r.gpa) ?: continue
            put(keyOf(r.code, r.name), g.first, g.second ?: r.scoreText.toDoubleOrNull())
        }
        return out
    }

    /* ─────────────────────────── 进度 ─────────────────────────── */

    /**
     * 合并出页面要显示的课程进度。
     *
     * @param manual 本机手录（`PlanProgressStore`）。**只在教务没有这门课记录时生效**。
     */
    fun progressFrom(
        scheme: CurriculumScheme,
        learn: LearnProgress?,
        scores: List<ScoreRow>,
        currentSemester: Int?,
        manual: Map<String, CourseProgress> = emptyMap(),
    ): Progress {
        val index = buildIndex(learn, scores)
        val courses = LinkedHashMap<String, CourseProgress>()
        val fromJw = LinkedHashSet<String>()

        for (course in scheme.courses) {
            val hit = index[keyOf(course.id, course.name)] ?: index["name:" + normalizeName(course.name)]
            if (hit != null) {
                fromJw += course.id
                courses[course.id] = if (hit.first) {
                    CourseProgress(status = CourseStatus.COMPLETED, grade = hit.second)
                } else {
                    // 修了没过：不计入已获学分，等重修；手录不允许改写这条。
                    // 分数留着 —— 页面要能说清「是没修，还是修了没过」。
                    CourseProgress(status = CourseStatus.PENDING, grade = hit.second)
                }
                continue
            }
            manual[course.id]?.let {
                courses[course.id] = it
                continue
            }
            courses[course.id] = CourseProgress(status = statusBySemester(course.semester, currentSemester))
        }
        return Progress(courses, fromJw)
    }

    /** 没有教务记录时的默认状态：本学期在修，更早的是待补修，更晚的是未修。 */
    private fun statusBySemester(semester: Int, currentSemester: Int?): CourseStatus {
        if (semester <= 0 || currentSemester == null) return CourseStatus.PENDING
        return if (semester == currentSemester) CourseStatus.IN_PROGRESS else CourseStatus.PENDING
    }

    /* ─────────────────────────── 模块与总览 ─────────────────────────── */

    /**
     * 模块学分改用教务口径。
     *
     * 教务的「获得学分」是服务端合计，含培养方案里没列的课（形势与政策各学期、讲座等），
     * 逐课累加会永远差一截 —— 这正是之前「学分明明拉到了却不互通」的观感来源。
     */
    fun modulesFrom(
        scheme: CurriculumScheme,
        learn: LearnProgress?,
        progress: Map<String, CourseProgress>,
    ): List<ModuleRollup> {
        val base = CreditRollup.rollupModules(scheme, progress)
        val cats = learn?.categories.orEmpty()
        if (cats.isEmpty()) return base
        return base.map { m ->
            val cat = matchCategory(cats, m.name) ?: return@map m
            val required = cat.required ?: m.required
            m.copy(
                required = required,
                earned = CreditRollup.round2(cat.earned),
                remaining = CreditRollup.round2(max(0.0, required - cat.earned)),
            )
        }
    }

    /** 总览数字：教务有合计就用教务合计，没有就退回方案口径。 */
    fun totalsFrom(
        scheme: CurriculumScheme,
        progress: Map<String, CourseProgress>,
        learn: LearnProgress?,
    ): CreditTotals {
        val base = CreditRollup.creditTotals(scheme, progress)
        val earned = learn?.categories?.takeIf { it.isNotEmpty() }?.sumOf { it.earned } ?: return base
        val required = learn.totalRequired.takeIf { it > 0.0 } ?: base.required
        return base.copy(
            required = CreditRollup.round2(required),
            earned = CreditRollup.round2(earned),
            remaining = CreditRollup.round2(max(0.0, required - earned)),
        )
    }

    /** 教务绩点（`ScoreParser.summary` 的加权口径）；没有成绩记录时返回 null，由 `GpaCalc` 兜底。 */
    fun gpaFrom(scores: List<ScoreRow>): Double? =
        scores.takeIf { it.isNotEmpty() }?.let { ScoreParser.summary(it).gpa }?.takeIf { it > 0.0 }

    internal fun matchCategory(cats: List<CreditCategory>, moduleName: String): CreditCategory? =
        cats.firstOrNull { squash(it.name) == squash(moduleName) }
            ?: cats.firstOrNull { CreditRollup.shortModuleLabel(it.name) == CreditRollup.shortModuleLabel(moduleName) }

    private fun squash(s: String): String = s.replace(Regex("""\s+"""), "").trim()

    /* ─────────────────────────── 从学习进度合成方案 ─────────────────────────── */

    /**
     * 把学习进度页直接读成一份培养方案。
     *
     * 内置方案库只有信息与计算科学 2025 级；别的专业登录后不能拿它冒充自己的方案。
     * 学习进度页本身就有模块、最低学分与全部课程，足以拼出一份「属于这个账号」的方案：
     * 缺的只是学时、考核方式这些展示字段，以及未修课程的学期（页面上没有）。
     */
    fun schemeFrom(
        schemeId: String,
        learn: LearnProgress,
        info: StudentInfo?,
    ): CurriculumScheme? {
        if (learn.categories.isEmpty()) return null
        val modules = ArrayList<ModuleRequirement>(learn.categories.size)
        val courses = ArrayList<CurriculumCourse>()
        val seen = HashSet<String>()

        learn.categories.forEachIndexed { index, cat ->
            val code = "jw-%02d".format(index + 1)
            modules += ModuleRequirement(
                code = code,
                name = cat.name,
                minCredits = cat.required ?: 0.0,
                isElective = cat.name.contains("选修"),
            )
            for (c in cat.courses) {
                val id = c.code.trim().ifBlank { "name:" + normalizeName(c.name) }
                if (!seen.add(id)) continue
                courses += CurriculumCourse(
                    id = id,
                    name = c.name,
                    categoryCode = code,
                    credits = c.credit ?: 0.0,
                    semester = semesterOfTerm(c.term),
                    theoryHours = 0,
                    labHours = 0,
                    totalHours = 0,
                    isExam = false,
                    isCore = false,
                )
            }
        }
        if (courses.isEmpty()) return null

        val grade = info?.grade?.let { gradeYearOf(it) } ?: 0
        return CurriculumScheme(
            id = schemeId,
            college = info?.college.orEmpty(),
            major = info?.major.orEmpty().ifBlank { "我的专业" },
            grade = grade,
            totalMinCredits = CreditRollup.round2(modules.sumOf { it.minCredits }),
            modules = modules,
            courses = courses,
            meta = SchemeMeta(source = "jw", sourceFile = "", verified = true),
        )
    }

    /**
     * 内置方案作为骨架时，把学习进度中方案未收录的真实课程附加到对应模块。
     * 已有课程仍以课程代码优先匹配；补入项不会改变原方案的毕业最低学分。
     */
    fun includeUnmatchedProgressCourses(
        scheme: CurriculumScheme,
        learn: LearnProgress,
    ): CurriculumScheme {
        if (learn.categories.isEmpty()) return scheme
        val modules = scheme.modules.toMutableList()
        val courses = scheme.courses.toMutableList()
        val knownCodes = courses.mapNotNull { it.id.trim().takeIf(String::isNotEmpty) }.toMutableSet()
        val knownNames = courses.map { normalizeName(it.name) }.toMutableSet()
        var nextExtraModule = 1

        learn.categories.forEach categoryLoop@{ category ->
            val unmatched = buildList {
                val candidateCodes = knownCodes.toMutableSet()
                val candidateNames = knownNames.toMutableSet()
                category.courses.forEach { course ->
                    val code = course.code.trim()
                    val nameKey = normalizeName(course.name)
                    if ((code.isNotEmpty() && code in candidateCodes) || nameKey in candidateNames) return@forEach
                    add(course)
                    if (code.isNotEmpty()) candidateCodes += code
                    candidateNames += nameKey
                }
            }
            if (unmatched.isEmpty()) return@categoryLoop

            val module = modules.firstOrNull {
                squash(it.name) == squash(category.name) ||
                    CreditRollup.shortModuleLabel(it.name) == CreditRollup.shortModuleLabel(category.name)
            } ?: run {
                var code: String
                do {
                    code = "jw-extra-%02d".format(nextExtraModule++)
                } while (modules.any { it.code == code })
                ModuleRequirement(
                    code = code,
                    name = category.name,
                    minCredits = category.required ?: 0.0,
                    isElective = category.name.contains("选修"),
                ).also(modules::add)
            }

            unmatched.forEach { course ->
                val code = course.code.trim()
                val nameKey = normalizeName(course.name)
                val id = code.ifBlank { "name:$nameKey" }
                courses += CurriculumCourse(
                    id = id,
                    name = course.name,
                    categoryCode = module.code,
                    credits = course.credit ?: 0.0,
                    semester = semesterOfTerm(course.term),
                    theoryHours = 0,
                    labHours = 0,
                    totalHours = 0,
                    isExam = false,
                    isCore = false,
                )
                if (code.isNotEmpty()) knownCodes += code
                knownNames += nameKey
            }
        }
        return scheme.copy(modules = modules, courses = courses)
    }

    /** 「2025级」/「2025」→ 2025。认不出来给 0（页面按未知处理，不猜）。 */
    fun gradeYearOf(raw: String): Int? =
        Regex("""(20\d{2})""").find(raw)?.groupValues?.get(1)?.toIntOrNull()

    /**
     * 方案课程在学习进度里的覆盖率（0..1）。
     *
     * 用来判断「内置方案是不是这个账号的」：信计学生的课程代码能对上六成以上，
     * 别的专业对不上 —— 那时候不能拿信计的方案冒充他的培养计划。
     */
    fun coverage(scheme: CurriculumScheme, learn: LearnProgress): Double {
        val schemeIds = scheme.courses.map { it.id.trim() }.filter { it.isNotEmpty() }.toSet()
        val learnIds = learn.categories
            .flatMap { c -> c.courses.map { it.code.trim() } }
            .filter { it.isNotEmpty() }
            .toSet()
        if (schemeIds.isEmpty() || learnIds.isEmpty()) return 0.0
        return learnIds.count { it in schemeIds }.toDouble() / learnIds.size
    }

    /** 判断某个专业/年级是否与方案对得上（用于内置方案的选择）。 */
    fun matches(scheme: CurriculumScheme, info: StudentInfo?): Boolean {
        if (info == null) return false
        val major = info.major.trim()
        if (major.isEmpty() || scheme.major.trim() != major) return false
        val year = gradeYearOf(info.grade)
        return year == null || scheme.grade == 0 || scheme.grade == year
    }

    /**
     * 一门方案课程与一条成绩记录是否是同一门课。
     *
     * 与 [progressFrom] 的内部索引同一口径：课程代码优先（合成方案的 id 可能是 `name:xxx`），
     * 代码缺失或对不上时用归一化课名兜底。详情页的「修读记录」必须用它，
     * 否则合成方案会显示「教务暂无修读记录」。
     */
    fun matches(course: CurriculumCourse, row: ScoreRow): Boolean {
        val id = course.id.trim()
        val code = row.code.trim()
        if (id.isNotEmpty() && !id.startsWith("name:") && code.isNotEmpty()) {
            if (id == code) return true
        }
        return normalizeName(course.name) == normalizeName(row.name)
    }

    /** 仅供测试与诊断：把一门课的教务命中键暴露出来。 */
    internal fun keyFor(course: CurriculumCourse): String = keyOf(course.id, course.name)

    /** 学习进度页里的课程是否带成绩（`×` 与空都算未出分）。 */
    internal fun taken(course: LearnCourse): Boolean = gradeOf(course.score) != null
}
