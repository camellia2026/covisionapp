package cn.edu.sicnu.scnujw.core.competition

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 学院导航数据（`assets/competition/navigator.json`）的回归。
 *
 * 断言的是**数据的完整性而非实现细节**：学院数、赛事数、推荐关系的可解析性、
 * 每条推荐都能解析到真实赛事（不允许悬空 id）。数据是人工整理的，最怕的就是
 * 引用失效 —— 那种坏法在界面上只表现为「某条推荐不见了」，很难被肉眼发现。
 */
class NavigatorRepositoryTest {

    private val catalog: NavigatorCatalog by lazy {
        NavigatorRepository.parse(NAVIGATOR_JSON.readText())
    }

    @Test
    fun `数据规模符合预期`() {
        // 2.2.19：目录换成教务处 2026-11-09 的附件 1（275 行）。命中的 177 条原地升级、
        // 9 条是改名后的同一条赛事、80 条新收录；另有 9 条 2026 未收录（保留 2025 的内容）
        // 和 3 条本来就在目录外的（NECCS / 韩素音 / 全国口译）。
        assertEquals(28, catalog.colleges.size)
        assertEquals(286, catalog.competitions.size)
        assertEquals(88, catalog.majorFocus.size)
    }

    @Test
    fun `2026 目录已落地，未收录的老条目仍可解析`() {
        assertEquals(2026, catalog.meta.catalogYear)
        val current = catalog.competitions.count { it.catalogYear == 2026 }
        assertTrue("2026 条目只有 $current 条", current >= 270)
        // 2026 未收录的那几条不能凭空消失 —— 学院与专业的推荐还引着它们。
        val legacy = catalog.competitions.filter { it.catalogYear != 2026 && it.level != "目录外" }
        assertTrue("2025 未收录条目应当是少数", legacy.size <= 12)
        assertTrue("未收录条目要带说明", legacy.all { it.catalogNote.isNotBlank() })
    }

    @Test
    fun `学校目录链接指向 2026 年那一份`() {
        val school = catalog.competitions
            .filter { it.catalogYear == 2026 }
            .flatMap { c -> c.links.filter { it.type == "school" } }
        assertTrue(school.isNotEmpty())
        assertTrue(
            "仍有指向 2025 年 PDF 的学校链接",
            school.none { it.url.contains("639178482216325709") },
        )
        assertTrue(
            "学校目录链接的文案要写明年份",
            school.all { it.label.contains("2026") },
        )
    }

    @Test
    fun `每条学院推荐都能解析到真实赛事`() {
        val ids = catalog.competitions.map { it.id }.toSet()
        for (c in catalog.colleges) {
            for (rec in c.primary) {
                assertTrue("${c.name} 的主推 ${rec.id} 不存在", rec.id in ids)
            }
            for (id in c.secondary) {
                assertTrue("${c.name} 的次级推荐 $id 不存在", id in ids)
            }
        }
    }

    @Test
    fun `每条专业推荐都能解析到真实赛事`() {
        val ids = catalog.competitions.map { it.id }.toSet()
        for ((key, focus) in catalog.majorFocus) {
            for (pick in focus.top) {
                assertTrue("专业 $key 的推荐 ${pick.id} 不存在", pick.id in ids)
            }
            for (id in focus.also) {
                assertTrue("专业 $key 的附带推荐 $id 不存在", id in ids)
            }
        }
    }

    @Test
    fun `专业推荐的 majorId 与其键一致`() {
        for ((key, focus) in catalog.majorFocus) {
            assertEquals(key, focus.majorId)
        }
    }

    @Test
    fun `学院与专业的 id 都不为空且唯一`() {
        val collegeIds = catalog.colleges.map { it.id }
        assertEquals(collegeIds.size, collegeIds.distinct().size)
        assertTrue(collegeIds.none { it.isBlank() })

        val majorIds = catalog.colleges.flatMap { c -> c.majors.map { it.id } }
        assertEquals(majorIds.size, majorIds.distinct().size)
    }

    @Test
    fun `按 id 查赛事可用，未知 id 返回 null`() {
        assertNotNull(catalog.competition("sicnu-2025-001"))
        assertNull(catalog.competition("sicnu-9999-999"))
    }

    @Test
    fun `获奖认定条款被正确标记`() {
        val clauses = catalog.competitions.filter { it.isClause }
        assertTrue("应当存在获奖认定条款", clauses.isNotEmpty())
        // 条款本身不设赛程阶段，这是数据口径，不是实现约定。
        assertTrue(clauses.all { it.stages.isEmpty() })
    }

    @Test
    fun `绝大多数赛事带报名窗口与官网链接`() {
        // 2026 新收录的条目没有报名窗口（目录只给了名称与等级，赛程要等各家通知），
        // 所以这里的下限按「原有人工整理的 206 条」算。
        val withReg = catalog.competitions.count { it.registration != null }
        val withLinks = catalog.competitions.count { it.links.isNotEmpty() }
        assertTrue("报名窗口 $withReg 条偏少", withReg >= 200)
        assertEquals(catalog.competitions.size, withLinks)
    }

    @Test
    fun `赛程时间可解析为 ISO 日期`() {
        val bad = ArrayList<String>()
        for (c in catalog.competitions) {
            for (s in c.stages) {
                for (d in listOf(s.start, s.end)) {
                    if (d.isBlank()) continue
                    if (!runCatching { java.time.LocalDate.parse(d) }.isSuccess) {
                        bad += "${c.id}:$d"
                    }
                }
            }
        }
        assertTrue("无法解析的日期：$bad", bad.isEmpty())
    }

    @Test
    fun `坏 JSON 会抛异常，缺字段不会`() {
        assertFalse(runCatching { NavigatorRepository.parse("{") }.isSuccess)
        // 只有 meta、没有 colleges / competitions：不应当抛，而是给空集合。
        val empty = NavigatorRepository.parse("""{"meta":{}}""")
        assertTrue(empty.colleges.isEmpty())
        assertTrue(empty.competitions.isEmpty())
        assertTrue(empty.majorFocus.isEmpty())
    }

    @Test
    fun `适配度排序把核心排在拓展之前`() {
        assertTrue(fitRank("核心") < fitRank("重点"))
        assertTrue(fitRank("重点") < fitRank("拓展"))
        assertTrue(fitRank("拓展") < fitRank("未知档位"))
    }

    private companion object {
        val NAVIGATOR_JSON: File by lazy {
            // JVM 单测的工作目录是 :app 模块根，直接读源目录里的资产。
            File("src/main/assets/competition/navigator.json")
        }
    }
}
