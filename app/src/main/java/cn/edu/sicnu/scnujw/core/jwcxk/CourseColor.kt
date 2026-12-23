package cn.edu.sicnu.scnujw.core.jwcxk

/**
 * 课程配色落点：同一门课（lessonId）在课表格子、今日条、桌面小部件里必须是同一个颜色。
 * 规则本身没有业务含义，只是「稳定散列到 8 个槽位」；槽位色板见 ui/theme/ScnuInk.Course。
 */
object CourseColor {
    const val COUNT = 8

    fun indexOf(lessonId: String): Int = lessonId.hashCode().ushr(1) % COUNT
}
