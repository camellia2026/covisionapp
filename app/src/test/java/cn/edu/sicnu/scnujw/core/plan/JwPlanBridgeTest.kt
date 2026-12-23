package cn.edu.sicnu.scnujw.core.plan

import cn.edu.sicnu.scnujw.core.jw.CreditCategory
import cn.edu.sicnu.scnujw.core.jw.LearnCourse
import cn.edu.sicnu.scnujw.core.jw.LearnProgress
import cn.edu.sicnu.scnujw.core.jw.ScoreRow
import cn.edu.sicnu.scnujw.core.jw.StudentInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * 教务数据 → 培养计划的换算。
 *
 * 这里锁的是**口径**，不是实现：成绩怎么算已修、模块学分听谁的、绩点用哪套、
 * 合成方案的课程代码怎么来。这些一旦错了，页面上的数字看着都对，却和成绩页对不上 ——
 * 那是最难发现的一类错。
 */
class JwPlanBridgeTest {

    /* ─────────────────────────── 夹具 ─────────────────────────── */

    private fun course(
        code: String,
        credit: Double = 4.0,
        semester: Int = 1,
        name: String = "课程$code",
        moduleCode: String = "M1",
    ) = CurriculumCourse(
        id = code,
        name = name,
        categoryCode = moduleCode,
        credits = credit,
        semester = semester,
        theoryHours = 0,
        labHours = 0,
        totalHours = 0,
        isExam = false,
        isCore = false,
    )

    private fun scheme(
        total: Double = 20.0,
        courses: List<CurriculumCourse> = listOf(
            course("A1", credit = 4.0, semester = 1),
            course("A2", credit = 4.0, semester = 1),
            course("B1", credit = 6.0, semester = 3),
            course("B2", credit = 6.0, semester = 5),
        ),
    ) = CurriculumScheme(
        id = "test",
        college = "数学科学学院",
        major = "信息与计算科学",
        grade = 2025,
        totalMinCredits = total,
        modules = listOf(
            ModuleRequirement(code = "M1", name = "文化素质教育课程-必修课", minCredits = 8.0, isElective = false),
            ModuleRequirement(code = "M2", name = "专业教育课程-必修课", minCredits = 12.0, isElective = false),
        ),
        courses = courses,
        meta = SchemeMeta(source = "builtin", sourceFile = "", verified = true),
    )

    private fun learned(
        modules: List<CreditCategory>,
    ) = LearnProgress(modules)

    private fun module(
        name: String,
        earned: Double,
        required: Double?,
        courses: List<LearnCourse> = emptyList(),
    ) = CreditCategory(name = name, earned = earned, required = required, courses = courses)

    private fun lc(code: String, name: String, score: String?, credit: Double? = 4.0, term: String? = null) =
        LearnCourse(code = code, name = name, category = null, credit = credit, score = score, term = term)

    private fun scoreRow(code: String, name: String, text: String, gpa: Double?, credit: Double = 4.0) =
        ScoreRow(
            term = "25262",
            termLabel = "2025-2026学年度第二学期",
            source = "教学计划",
            college = "数学科学学院",
            category = "",
            code = code,
            name = name,
            teacher = "",
            credit = credit,
            scoreText = text,
            gpa = gpa,
        )

    /* ─────────────────────────── 成绩解析 ─────────────────────────── */

    @Test
    fun `成绩文字按通过档换算，不合格不能被当成合格`() {
        assertEquals(true to 95.0, JwPlanBridge.gradeOf("优秀"))
        assertEquals(true to 85.0, JwPlanBridge.gradeOf("良好"))
        assertEquals(true to 65.0, JwPlanBridge.gradeOf("合格"))
        assertEquals(false to null, JwPlanBridge.gradeOf("不合格"))
        assertEquals(false to null, JwPlanBridge.gradeOf("不及格"))
        // 不及格但仍是数字成绩：保留分数（显示「55 分」），只是不计已获学分
        assertEquals(false to 55.0, JwPlanBridge.gradeOf("55"))
        assertEquals(true to 88.0, JwPlanBridge.gradeOf("88"))
        assertNull(JwPlanBridge.gradeOf("×"))
        assertNull(JwPlanBridge.gradeOf(""))
        assertNull(JwPlanBridge.gradeOf(null))
    }

    @Test
    fun `只有绩点没有文字时按绩点判通过`() {
        assertEquals(true to null, JwPlanBridge.gradeOf("", 2.5))
        assertEquals(false to null, JwPlanBridge.gradeOf("", 0.0))
    }

    /* ─────────────────────────── 课程状态 ─────────────────────────── */

    @Test
    fun `按课程代码匹配，已通过计入学分`() {
        val s = scheme()
        val learn = learned(
            listOf(module("文化素质教育课程-必修课", earned = 8.0, required = 8.0, courses = listOf(
                lc("A1", "课程A1", "92", term = "第一学年一"),
            ))),
        )
        val r = JwPlanBridge.progressFrom(s, learn, emptyList(), currentSemester = 3)
        assertEquals(CourseStatus.COMPLETED, r.courses.getValue("A1").status)
        assertEquals(92.0, r.courses.getValue("A1").grade!!, 0.001)
        assertTrue("A1" in r.fromJw)
        // 没出成绩的课：早于当前学期 → 待补修（不是已完成）
        assertEquals(CourseStatus.PENDING, r.courses.getValue("A2").status)
        assertFalse("A2" in r.fromJw)
    }

    @Test
    fun `不及格不算已修，且不允许手录改写成已通过`() {
        val s = scheme()
        val learn = learned(
            listOf(module("文化素质教育课程-必修课", earned = 0.0, required = 8.0, courses = listOf(
                lc("A1", "课程A1", "48", term = "第一学年一"),
            ))),
        )
        val manual = mapOf("A1" to CourseProgress(status = CourseStatus.COMPLETED, grade = 90.0))
        val r = JwPlanBridge.progressFrom(s, learn, emptyList(), currentSemester = 3, manual = manual)
        assertEquals(CourseStatus.PENDING, r.courses.getValue("A1").status)
        assertTrue("A1" in r.fromJw)
    }

    @Test
    fun `当期学期为在修，更晚的为未修`() {
        val s = scheme()
        val r = JwPlanBridge.progressFrom(s, learn = null, scores = emptyList(), currentSemester = 3)
        assertEquals(CourseStatus.PENDING, r.courses.getValue("A1").status)   // 第 1 学期，早已过去
        assertEquals(CourseStatus.IN_PROGRESS, r.courses.getValue("B1").status) // 第 3 学期 = 当期
        assertEquals(CourseStatus.PENDING, r.courses.getValue("B2").status)   // 第 5 学期，还没到
    }

    @Test
    fun `不知道当前学期时一律未修，不猜`() {
        val s = scheme()
        val r = JwPlanBridge.progressFrom(s, learn = null, scores = emptyList(), currentSemester = null)
        assertTrue(r.courses.values.all { it.status == CourseStatus.PENDING })
    }

    @Test
    fun `手录只在教务没有这门课记录时生效`() {
        val s = scheme()
        val manual = mapOf(
            "A1" to CourseProgress(status = CourseStatus.COMPLETED, grade = 77.0),
            "B2" to CourseProgress(status = CourseStatus.IN_PROGRESS),
        )
        // A1 在教务里只有「未出成绩」的记录 → 不算教务记录，手录照用
        val learn = learned(
            listOf(module("文化素质教育课程-必修课", earned = 0.0, required = 8.0, courses = listOf(
                lc("A1", "课程A1", "×"),
            ))),
        )
        val r = JwPlanBridge.progressFrom(s, learn, emptyList(), currentSemester = 3, manual = manual)
        assertEquals(CourseStatus.COMPLETED, r.courses.getValue("A1").status)
        assertEquals(CourseStatus.IN_PROGRESS, r.courses.getValue("B2").status)
        assertFalse("B2" in r.fromJw)
    }

    @Test
    fun `代码缺失时退回课名匹配，属性标记被忽略`() {
        val s = scheme(courses = listOf(course("", credit = 2.0, name = "大学生心理健康教育")))
        val learn = learned(
            listOf(module("文化素质教育课程-必修课", earned = 2.0, required = 2.0, courses = listOf(
                lc("", "大学生心理健康教育（属性：必修）", "优", credit = 2.0, term = "第一学年一"),
            ))),
        )
        val r = JwPlanBridge.progressFrom(s, learn, emptyList(), currentSemester = 3)
        assertEquals(CourseStatus.COMPLETED, r.courses.getValue("").status)
        assertEquals(95.0, r.courses.getValue("").grade!!, 0.001)
    }

    @Test
    fun `成绩页的绩点能识别出挂了`() {
        val s = scheme()
        val r = JwPlanBridge.progressFrom(
            s,
            learn = null,
            scores = listOf(scoreRow("A1", "课程A1", "58", gpa = 0.0)),
            currentSemester = 3,
        )
        assertEquals(CourseStatus.PENDING, r.courses.getValue("A1").status)
        assertTrue("A1" in r.fromJw)
    }

    /* ─────────────────────────── 模块与总览 ─────────────────────────── */

    @Test
    fun `模块学分取教务合计，含方案外课程`() {
        val s = scheme()
        val progress = JwPlanBridge.progressFrom(s, null, emptyList(), 3).courses
        val learn = learned(
            listOf(
                module("文化素质教育课程-必修课", earned = 10.5, required = 8.0),  // 比方案多：含讲座
                module("专业教育课程-必修课", earned = 0.0, required = 12.0),
            ),
        )
        val modules = JwPlanBridge.modulesFrom(s, learn, progress)
        val culture = modules.first { it.code == "M1" }
        assertEquals(10.5, culture.earned, 0.001)
        assertEquals(8.0, culture.required, 0.001)
        // 已超额：剩余截到 0，不出现负数
        assertEquals(0.0, culture.remaining, 0.001)
    }

    @Test
    fun `教务没有该模块时退回逐课累加`() {
        val s = scheme()
        val progress = mapOf(
            "A1" to CourseProgress(status = CourseStatus.COMPLETED, grade = 90.0),
        )
        val modules = JwPlanBridge.modulesFrom(s, learn = null, progress = progress)
        assertEquals(4.0, modules.first { it.code == "M1" }.earned, 0.001)
    }

    @Test
    fun `总览用教务合计，应修取教务要求之和`() {
        val s = scheme(total = 20.0)
        val progress = JwPlanBridge.progressFrom(s, null, emptyList(), 3).courses
        val learn = learned(
            listOf(
                module("文化素质教育课程-必修课", earned = 9.0, required = 8.0),
                module("专业教育课程-必修课", earned = 3.0, required = 12.0),
            ),
        )
        val totals = JwPlanBridge.totalsFrom(s, progress, learn)
        assertEquals(12.0, totals.earned, 0.001)
        assertEquals(20.0, totals.required, 0.001)
        assertEquals(8.0, totals.remaining, 0.001)
    }

    @Test
    fun `没有教务数据时总览退回方案口径`() {
        val s = scheme(total = 20.0)
        val progress = mapOf("A1" to CourseProgress(status = CourseStatus.COMPLETED, grade = 90.0))
        val totals = JwPlanBridge.totalsFrom(s, progress, learn = null)
        assertEquals(4.0, totals.earned, 0.001)
        assertEquals(20.0, totals.required, 0.001)
        assertEquals(16.0, totals.remaining, 0.001)
    }

    @Test
    fun `绩点教务优先，没有成绩时为 null`() {
        assertNull(JwPlanBridge.gpaFrom(emptyList()))
        val gpa = JwPlanBridge.gpaFrom(
            listOf(
                scoreRow("A1", "课程A1", "90", gpa = 4.0, credit = 4.0),
                scoreRow("A2", "课程A2", "80", gpa = 3.0, credit = 4.0),
            ),
        )
        assertNotNull(gpa)
        assertEquals(3.5, gpa!!, 0.001)
    }

    /* ─────────────────────────── 学期换算 ─────────────────────────── */

    @Test
    fun `入学年 + 日期换算当前学期`() {
        // 2025 级：2026-11 是大二上（第 3 学期）；2026-03 是大一下（第 2 学期）
        assertEquals(3, JwPlanBridge.currentSemesterOf(2025, LocalDate.of(2026, 11, 30)))
        assertEquals(2, JwPlanBridge.currentSemesterOf(2025, LocalDate.of(2026, 3, 1)))
        assertEquals(1, JwPlanBridge.currentSemesterOf(2025, LocalDate.of(2025, 9, 10)))
        // 超过四年按大四上（第 7 学期）夹取
        assertEquals(7, JwPlanBridge.currentSemesterOf(2018, LocalDate.of(2026, 11, 30)))
        assertNull(JwPlanBridge.currentSemesterOf(null, LocalDate.of(2026, 11, 30)))
    }

    @Test
    fun `学习进度的学期标签换算`() {
        assertEquals(1, JwPlanBridge.semesterOfTerm("第一学年一"))
        assertEquals(4, JwPlanBridge.semesterOfTerm("第二学年二"))
        assertEquals(7, JwPlanBridge.semesterOfTerm("第四学年一"))
        assertEquals(0, JwPlanBridge.semesterOfTerm("小学期"))
        assertEquals(0, JwPlanBridge.semesterOfTerm(null))
    }

    /* ─────────────────────────── 合成方案 ─────────────────────────── */

    @Test
    fun `学习进度能合成一份属于这个账号的方案`() {
        val info = StudentInfo(
            sno = "2025123456", name = "某同学", gender = "", grade = "2025级",
            college = "数学科学学院", major = "统计学", clazz = "", eduLength = "4",
            type = "普通类", photoUrl = "", extra = emptyMap(),
        )
        val learn = learned(
            listOf(
                module("文化素质教育课程-必修课", earned = 4.0, required = 43.0, courses = listOf(
                    lc("251606", "大学英语（普通类）1", "88", credit = 0.0, term = "第一学年一"),
                )),
                module("专业教育课程-必修课", earned = 5.0, required = 60.5, courses = listOf(
                    lc("253001", "数学分析1", "75", credit = 4.0, term = "第一学年一"),
                    lc("253002", "高等代数1", "×", credit = 4.0, term = null),
                )),
            ),
        )
        val s = JwPlanBridge.schemeFrom("jw-test", learn, info)
        assertNotNull(s)
        assertEquals(2, s!!.modules.size)
        assertEquals(103.5, s.totalMinCredits, 0.001)
        assertEquals(3, s.courses.size)
        // 课程 id 就是教务课程代码：成绩页、学习进度页用的是同一套键
        assertTrue(s.courses.any { it.id == "253001" })
        assertEquals(1, s.courses.first { it.id == "253001" }.semester)
        assertEquals(0, s.courses.first { it.id == "253002" }.semester)
        assertEquals("统计学", s.major)
        assertEquals(2025, s.grade)
        assertEquals("jw", s.meta.source)
    }

    @Test
    fun `空学习进度合成不出方案`() {
        assertNull(JwPlanBridge.schemeFrom("jw-x", learned(emptyList()), null))
    }

    /* ─────────────────────────── 覆盖率 ─────────────────────────── */

    @Test
    fun `覆盖率用来判断内置方案是不是这个账号的`() {
        val s = scheme(courses = listOf(course("A1"), course("A2")))
        val mine = learned(listOf(module("M", 0.0, 0.0, listOf(
            lc("A1", "课程A1", "90"),
            lc("A2", "课程A2", "90"),
        ))))
        val other = learned(listOf(module("M", 0.0, 0.0, listOf(
            lc("Z1", "别人的课1", "90"),
            lc("Z2", "别人的课2", "90"),
        ))))
        assertEquals(1.0, JwPlanBridge.coverage(s, mine), 0.001)
        assertEquals(0.0, JwPlanBridge.coverage(s, other), 0.001)
    }

    @Test
    fun `内置方案覆盖时仍补入方案外的教务课程`() {
        val builtin = scheme(courses = listOf(course("A1", name = "课程A1", moduleCode = "M1")))
        val learn = learned(
            listOf(
                module("文化素质教育课程-必修课", 4.0, 8.0, listOf(
                    lc("A1", "课程A1", "90"),
                    lc("EXTRA1", "方案外课程", "88", credit = 2.0, term = "第三学年一"),
                )),
                module("新模块名称", 0.0, 6.0, listOf(
                    lc("EXTRA2", "另一门方案外课程", "75", credit = 3.0, term = "第四学年二"),
                )),
            ),
        )

        val merged = JwPlanBridge.includeUnmatchedProgressCourses(builtin, learn)
        assertEquals(builtin.totalMinCredits, merged.totalMinCredits, 0.001)
        assertEquals(3, merged.courses.size)
        assertTrue(merged.courses.any { it.id == "EXTRA1" && it.categoryCode == "M1" })
        assertTrue(merged.courses.any { it.id == "EXTRA2" && it.semester == 8 })
        assertEquals(3, merged.modules.size)

        val progress = JwPlanBridge.progressFrom(merged, learn, emptyList(), currentSemester = 3)
        assertTrue("EXTRA1" in progress.fromJw)
        assertTrue("EXTRA2" in progress.fromJw)
    }

    @Test
    fun `已覆盖的教务课程不会生成重复方案模块`() {
        val builtin = scheme(courses = listOf(course("A1", name = "课程A1", moduleCode = "M1")))
        val learn = learned(listOf(module("文化素质教育课程-必修课", 4.0, 8.0, listOf(
            lc("A1", "课程A1", "90"),
        ))))

        val merged = JwPlanBridge.includeUnmatchedProgressCourses(builtin, learn)
        assertEquals(builtin.courses, merged.courses)
        assertEquals(builtin.modules, merged.modules)
    }
}
