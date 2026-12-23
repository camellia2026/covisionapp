package cn.edu.sicnu.scnujw.ui.common

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 管理员门控的真值表（2.2.4 起，2.2.13 改为角色驱动）。
 *
 * 2.2.13 之前只有「构建期常量 && 运行期模式」两个维度，等于**任何人**拿到
 * `ADMIN_TOOLS=true` 的包就能进调试页。接入统一账号后，管理员是个账号属性：
 * 云端 role == admin 才是主路径，服务端 `guards.ts` 还会再查一次。
 *
 * 这里守三条底线性事实：
 *  1. release 构建**永远**不认设备白名单（白名单字符串在 release 里是空串，
 *     但即便有人手工塞进去，判定也必须否认）；
 *  2. 三者皆假时必须不可见（不能因为某处默认值写错就漏出来）；
 *  3. 任一为真即可见（管理员被降权、或本地调试，都不该被其它条件连坐）。
 */
class AdminGateTest {

    @Test
    fun `三者皆假时不可见`() {
        assertFalse(
            AdminGate.visible(
                buildDebug = false,
                cloudAdmin = false,
                deviceWhitelisted = false,
                legacyAdminMode = false,
            ),
        )
    }

    @Test
    fun `云端管理员在 release 构建里也可见`() {
        // 主路径：管理员是账号属性，与包的类型无关
        assertTrue(
            AdminGate.visible(
                buildDebug = false,
                cloudAdmin = true,
                deviceWhitelisted = false,
                legacyAdminMode = false,
            ),
        )
    }

    @Test
    fun `release 构建不认设备白名单`() {
        // 白名单只在 debug 包里注入；即便有人绕过 Gradle 手工塞进release包，
        // 判定也必须否认 —— 否则「拿到包的人改个字符串就是管理员」
        assertFalse(
            AdminGate.visible(
                buildDebug = false,
                cloudAdmin = false,
                deviceWhitelisted = true,
                legacyAdminMode = false,
            ),
        )
    }

    @Test
    fun `debug 构建下设备白名单生效`() {
        assertTrue(
            AdminGate.visible(
                buildDebug = true,
                cloudAdmin = false,
                deviceWhitelisted = true,
                legacyAdminMode = false,
            ),
        )
    }

    @Test
    fun `管理员测试构建单独就够 —— 不再叠一层默认关着的本地模式`() {
        // 2.2.13–2.2.21 这里是 `ADMIN_TOOLS && LocalAdminMode.isOn`，而 LocalAdminMode 的入口
        // 本身还有个默认关着的开关。两层一叠，本地测试包里一个管理员入口都不显示：
        // 功能写了、路由注册了，屏幕上什么都没有（用户实测「根本看不到」）。
        // 现在只看构建期常量 —— 包是管理员测试包，功能就该在。
        assertTrue(
            AdminGate.visible(
                buildDebug = false,
                cloudAdmin = false,
                deviceWhitelisted = false,
                legacyAdminMode = true,
            ),
        )
    }

    @Test
    fun `发行版构建永远不可见 —— 保留 2_2_4 起的底线`() {
        // 这一条与上面「release 不认白名单」呼应：诊断日志能导出页面原文，
        // 项目仓库指向私有地址，两者出现在公开包里是产品事故。
        assertFalse(
            AdminGate.visible(
                buildDebug = false,
                cloudAdmin = false,
                deviceWhitelisted = false,
                legacyAdminMode = false,
            ),
        )
        // 但云端管理员例外 —— 这正是 2.2.13 想要的行为
        assertTrue(
            AdminGate.visible(
                buildDebug = false,
                cloudAdmin = true,
                deviceWhitelisted = false,
                legacyAdminMode = false,
            ),
        )
    }
}
