package cn.edu.sicnu.scnujw.ui.login

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 认证落地后的导航判定（2.2.18）。
 *
 * 这段判定曾经造成过一次真事故：冷启动首次登录后**整页白屏**。原因是
 * 「先 navigate("home") 再无条件 popBackStack()」—— 后者弹的是**当前**目的，
 * 也就是刚补进来的 home，于是留下空返回栈（NavHost 无可画 entry、底栏消失、
 * 按返回直接退出应用）。
 *
 * `NavController` 在 JVM 单测里拿不到（项目没有 robolectric），所以把判定抽成纯函数锁在这里。
 */
class LandingNavTest {

    private fun plan(hasHome: Boolean, ret: String, onStack: Set<String> = emptySet()) =
        landingDestination(hasHome, ret) { it in onStack }

    @Test
    fun `冷启动没有 home 时只补一次栈底`() {
        // 首次登录：栈里只有 login。必须一次导航进 home，且之后**不再弹**。
        assertEquals(Landing.SeedHome, plan(hasHome = false, ret = "home"))
        // ret 指向别处时也一样先补 home，再由调用方跳过去（不会弹掉 home）。
        assertEquals(Landing.SeedHome, plan(hasHome = false, ret = "roomoccupancy"))
    }

    @Test
    fun `有 home 且目标就是 home 时只弹认证页`() {
        assertEquals(Landing.PopAuth, plan(hasHome = true, ret = "home"))
    }

    @Test
    fun `有 home 且目标在栈上时弹到它`() {
        assertEquals(
            Landing.PopTo("roomoccupancy"),
            plan(hasHome = true, ret = "roomoccupancy", onStack = setOf("home", "roomoccupancy")),
        )
    }

    @Test
    fun `有 home 但目标已不在栈上时普通跳转`() {
        assertEquals(
            Landing.Navigate("progress"),
            plan(hasHome = true, ret = "progress", onStack = setOf("home")),
        )
    }

    @Test
    fun `没有 home 时 ret 是否在栈上不影响结论`() {
        // 这一条是事故的回归锁：只要没有 home，就一定是 SeedHome，
        // 绝不允许走到任何带 popBackStack 的分支。
        listOf("home", "progress", "roomoccupancy").forEach { ret ->
            assertEquals(Landing.SeedHome, plan(hasHome = false, ret = ret))
            assertEquals(Landing.SeedHome, plan(hasHome = false, ret = ret, onStack = setOf(ret)))
        }
    }

    @Test
    fun `四个分支互斥且覆盖全部组合`() {
        val results = mutableListOf<Landing>()
        for (hasHome in listOf(false, true)) {
            for (ret in listOf("home", "other")) {
                for (onStack in listOf(false, true)) {
                    results += landingDestination(hasHome, ret, onStack)
                }
            }
        }
        // 只允许出现这四种，不允许有第五种「顺带弹掉刚建的 home」的路径
        results.forEach {
            when (it) {
                Landing.SeedHome, Landing.PopAuth,
                is Landing.PopTo, is Landing.Navigate -> Unit
            }
        }
        assertEquals(8, results.size)
    }
}
