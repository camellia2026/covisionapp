package cn.edu.sicnu.scnujw.core.competition

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 「我属于哪个学院」的名称匹配（2.2.19）。
 *
 * 这段逻辑不做网络、不碰 Context 的那部分（[HomeCollege.matchCollege] /
 * [HomeCollege.matchMajor]）是纯函数，可以直接喂目录数据。
 *
 * 为什么这里值得单独测：竞赛目录的 28 个学院名是人工整理的，而学院/专业名
 * 来自云账号（教务写进来的）与培养方案（教研室的写法）—— **三套字符串**。
 * 匹配错了的后果不是「差一点」，是把一个文学院的学生锁进计算机学院的推荐里，
 * 而他可能不会意识到这一点。
 *
 * 所以这里的口径是：**宁可匹配不上（返回 null，界面保持今天的不预选），也不要匹配错**。
 */
class HomeCollegeTest {

    private val catalog: NavigatorCatalog by lazy {
        NavigatorRepository.parse(NAVIGATOR_FILE.readText())
    }

    private fun college(name: String): NavCollege =
        catalog.colleges.first { it.name == name }

    @Test
    fun `精确名称直接命中`() {
        assertEquals("c18", HomeCollege.matchCollege("计算机科学学院", catalog.colleges)?.id)
        assertEquals("c05", HomeCollege.matchCollege("数学科学学院", catalog.colleges)?.id)
    }

    @Test
    fun `空白与全角括号不影响匹配`() {
        assertEquals(
            "c23",
            HomeCollege.matchCollege(" 美术学院·书法学院 ", catalog.colleges)?.id,
        )
    }

    @Test
    fun `已知异名走别名表`() {
        // 别名表里的每一条都对应一个「教务真的这么写过」的名字。
        assertEquals("c18", HomeCollege.matchCollege("计算机学院", catalog.colleges)?.id)
        assertEquals("c05", HomeCollege.matchCollege("数学学院", catalog.colleges)?.id)
        assertEquals("c23", HomeCollege.matchCollege("美术学院", catalog.colleges)?.id)
    }

    @Test
    fun `对不上就返回 null，不猜`() {
        assertNull(HomeCollege.matchCollege("", catalog.colleges))
        assertNull(HomeCollege.matchCollege("宇宙学院", catalog.colleges))
        // 「学院」两个字单独出现时包含关系会命中一堆，必须唯一才算 —— 这里命中数为 28，
        // 所以拒绝。
        assertNull(HomeCollege.matchCollege("学院", catalog.colleges))
    }

    @Test
    fun `专业按精确、去括号、包含三级匹配`() {
        val c05 = college("数学科学学院")
        assertEquals("信息与计算科学", HomeCollege.matchMajor("信息与计算科学", c05)?.name)
        // 去掉括号后缀：目录里写的是「数学与应用数学（中高计划3+2）」
        assertEquals("数学与应用数学", HomeCollege.matchMajor("数学与应用数学", c05)?.name)
        // 不属于这个学院的专业：不跨学院乱配
        assertNull(HomeCollege.matchMajor("汉语言文学", c05))
    }

    @Test
    fun `空专业名返回 null 而不是第一个`() {
        val c05 = college("数学科学学院")
        assertNull(HomeCollege.matchMajor("", c05))
        assertNull(HomeCollege.matchMajor("   ", c05))
    }

    @Test
    fun `没有专业的学院不会崩`() {
        // 中华传统文化学院在目录里 majors 为空
        val c11 = college("中华传统文化学院")
        assertNull(HomeCollege.matchMajor("汉语言文学", c11))
    }

    /**
     * 内置培养方案不能当作「我是谁」的证据（2.2.20 回归）。
     *
     * 2.2.19 的 [HomeCollege.candidates] 把 `CurriculumRepository.load(ctx)` 的
     * college/major 也当成候选，而库里只带一份内置方案
     * （`xxjs_2025`，写死是数学科学学院）。于是每个拿不到云账号与学生信息的人
     * 都被锁进数学院。
     *
     * 这里从**数据侧**钉住前提：那份方案确实指向数学院。
     * 一旦有人把它加回候选，这条测试会提醒他代价是什么。
     */
    @Test
    fun `内置培养方案的学院是数学院，不能当用户身份`() {
        val raw = java.io.File("src/main/assets/curriculum/xxjs_2025.json").readText()
        val scheme = cn.edu.sicnu.scnujw.core.plan.CurriculumRepository.parse(raw)
        assertEquals("数学科学学院", scheme.college)
        // 它能在目录里精确命中 —— 所以「只有名字对得上才用」这条守卫提供不了任何保护。
        assertEquals("c05", HomeCollege.matchCollege(scheme.college, catalog.colleges)?.id)
    }

    private companion object {
        val NAVIGATOR_FILE = java.io.File("src/main/assets/competition/navigator.json")
    }
}
