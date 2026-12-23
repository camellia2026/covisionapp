package cn.edu.sicnu.scnujw.core.plan

/**
 * 培养计划数据模型（移植自项目组桌面端 `src/shared/domain/curriculum.ts`）。
 *
 * 字段与桌面端逐项对齐，只删掉 Android 端本版用不到的 `teacher` 一类展示字段。
 * 全部是纯 Kotlin（不引 Android），[CreditRollup] 等逻辑可被 JVM 单测直接覆盖。
 */
data class CurriculumScheme(
    val id: String,
    val college: String,
    val major: String,
    /** 年级（2025）；与 [id] 里的年份一致。 */
    val grade: Int,
    /** 毕业最低学分（信计 2025 版是 158.5）。 */
    val totalMinCredits: Double,
    val modules: List<ModuleRequirement>,
    val courses: List<CurriculumCourse>,
    val meta: SchemeMeta,
)

data class SchemeMeta(
    val source: String,
    val sourceFile: String,
    val verified: Boolean,
)

/** 课程模块（培养方案的「课程性质」分组）。 */
data class ModuleRequirement(
    val code: String,
    val name: String,
    /** 该模块的最低学分要求。 */
    val minCredits: Double,
    val isElective: Boolean,
)

/** 一门课程。 */
data class CurriculumCourse(
    val id: String,
    val name: String,
    /** 所属模块码（[ModuleRequirement.code]）。 */
    val categoryCode: String,
    val credits: Double,
    /** 建议学期：0 = 灵活安排，1..8 = 第 N 学期。 */
    val semester: Int,
    val theoryHours: Int,
    val labHours: Int,
    val totalHours: Int,
    val isExam: Boolean,
    val isCore: Boolean,
) {
    val isFlexible: Boolean get() = semester == 0
}

/** 一门课的学习进度（用户在本机维护，不联网）。 */
data class CourseProgress(
    val status: CourseStatus = CourseStatus.PENDING,
    /** 成绩（百分制）。空 = 未录。 */
    val grade: Double? = null,
    val notes: String = "",
)

enum class CourseStatus {
    /** 未修。 */
    PENDING,

    /** 在修（已选未结课）。 */
    IN_PROGRESS,

    /** 已通过。只有这个状态计入已获学分。 */
    COMPLETED,
}

/**
 * 模块学分的汇总结果（[CreditRollup.rollupModules] 的输出）。
 *
 * [required] 是模块要求，[earned] 是已完成课程学分之和，[remaining] = max(0, required - earned)。
 */
data class ModuleRollup(
    val code: String,
    val name: String,
    /** 短标签，如「专业必修」「文化选修」。 */
    val shortLabel: String,
    val required: Double,
    val earned: Double,
    val inProgress: Double,
    val remaining: Double,
    val courseCount: Int,
    val completedCount: Int,
    /** 配色档位 0..5（稳定哈希），由 UI 映射成实际颜色。 */
    val colorIndex: Int,
)

/** 全局学分汇总。 */
data class CreditTotals(
    val required: Double,
    val earned: Double,
    val inProgress: Double,
    val remaining: Double,
    /** 已通过课程数 / 总课程数。 */
    val completedCount: Int,
    val courseCount: Int,
)

/** 一个学期的汇总（学期 Tab 上的完成率）。 */
data class SemesterStats(
    val semester: Int,
    val courseCount: Int,
    val completedCount: Int,
    val credits: Double,
    val earnedCredits: Double,
) {
    /**
     * 完成率（按门数）。
     *
     * 用门数而不是学分：学分里大课（8 学分的外语）会一口气把进度拉满，
     * 与「这学期还剩几门没修」的直觉不一致。学期卡头部的「N/M 门」用它。
     */
    val ratio: Float
        get() = if (courseCount == 0) 0f else completedCount.toFloat() / courseCount

    /**
     * 完成率（按学分）。学期卡里那根进度条用它 —— 与紧挨着的「已获 X / Y 学分」同一个口径。
     *
     * 2.2.4 之前条按门数算、文字按学分算，于是「学分已经修满」时条还差一截：培养方案里有
     * 一批**零学分**课程（大学英语普通类、数学分析习题课一类），它们各自算 1 门、算 0 学分，
     * 只进分母不进分子。零学分课对学分进度没有贡献，所以按学分算时修满即满格。
     *
     * 整学期全是零学分课（[credits] == 0，极端情况下会出现）时分母为 0，回落门数口径，
     * 免得条永远是空的。
     */
    val creditRatio: Float
        get() = if (credits > 0) {
            (earnedCredits / credits).toFloat().coerceIn(0f, 1f)
        } else {
            ratio
        }
}
