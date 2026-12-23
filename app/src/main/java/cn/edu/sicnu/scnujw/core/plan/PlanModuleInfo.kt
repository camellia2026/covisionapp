package cn.edu.sicnu.scnujw.core.plan

import cn.edu.sicnu.scnujw.core.jw.CreditCategory

/**
 * 模块介绍子页要用的纯逻辑（2.2.4）。
 *
 * 为什么单独抽出来：模块学分原本是一块死板，升级成可点子页后需要三样东西 ——
 * 这个模块下的课程、模块的教务说明原文、以及模块要求的学分口径。三项都能做成纯函数，
 * 就能在 JVM 上一次锁死，不用为了看一句说明去装模拟器。
 *
 * **不编造介绍**：方案 JSON 里没有模块简介字段，教务页也只有「最低学分要求：N」之后那段
 * 备注（[CreditCategory.note]）。没有就返回 null，界面退化成客观数字，不写一段听起来像真的文案。
 */
object PlanModuleInfo {

    /** 模块下的课程：口径与 `CreditRollup.coursesOfModule` 一致，排序走学业列表同一套。 */
    fun coursesOf(scheme: CurriculumScheme, code: String): List<CurriculumCourse> =
        sortCourses(CreditRollup.coursesOfModule(scheme, code))

    /**
     * 模块的教务说明原文。
     *
     * 对齐方式与 [JwPlanBridge.modulesFrom] 完全相同（先全名、再短标签），不复制第二套匹配规则 ——
     * 两处规则一旦分叉，界面会出现「学分来自教务 A 模块、说明来自 B 模块」这种对不上的情况。
     */
    fun noteOf(
        modules: List<ModuleRequirement>,
        categories: List<CreditCategory>,
        code: String,
    ): String? {
        if (categories.isEmpty()) return null
        val module = modules.firstOrNull { it.code == code } ?: return null
        val cat = JwPlanBridge.matchCategory(categories, module.name) ?: return null
        return cat.note.takeIf { it.isNotBlank() }
    }
}
