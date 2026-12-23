package cn.edu.sicnu.scnujw.core.wsl

import org.json.JSONObject
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 注入脚本最容易翻车的地方是转义：`userInfo` 本身就是一段 JSON 字符串，
 * 里面全是引号与可能的换行；拼错一个字符整个 SPA 启动即报错，而界面只会白屏。
 * 这里不执行 JS，只钉住「值必须以 JSON 字面量形式出现」。
 */
class WslInjectorTest {

    private fun session(
        userInfo: String = """{"real_name":"张三","status":3,"phone":""}""",
        accountType: String = "1",
    ) = WslSession(
        tenantCode = "S10113",
        userCode = "oTEST-openid-000",
        userInfo = userInfo,
        accountType = accountType,
        ding = "2",
    )

    @Test
    fun `五个 key 全部写入且顺序稳定`() {
        val script = WslInjector.script(session())
        listOf("tenantCode", "userCode", "userInfo", "account_type", "ding").forEach { key ->
            assertTrue("缺少 $key", script.contains("localStorage.setItem('$key',"))
        }
        // 顺序：tenantCode 在 userCode 之前（前端读 userCode 时 tenantCode 已就位）
        assertTrue(script.indexOf("'tenantCode'") < script.indexOf("'userCode'"))
    }

    @Test
    fun `值带引号时按 JSON 字面量转义`() {
        val info = """{"real_name":"张\"三","status":3}"""
        val script = WslInjector.script(session(userInfo = info))
        assertTrue(script.contains(JSONObject.quote(info)))
        // 未转义的内嵌 JSON 会破坏脚本：出现裸的 「"real_name"」 即为失败
        assertFalse(script.contains("""'userInfo',{"real_name""""))
    }

    @Test
    fun `换行与反斜杠不落到脚本里`() {
        val script = WslInjector.script(session(userInfo = "{\"a\":\"x\ny\\\\z\"}"))
        assertFalse("脚本里不能有裸换行", script.contains('\n'))
        // JSONObject.quote 把换行写成转义序列 \n（两个字符），脚本才不会被截断
        assertTrue(script.contains("\\n"))
    }

    @Test
    fun `成功路径返回 ok，异常路径返回 err 前缀`() {
        val script = WslInjector.script(session())
        assertTrue(script.contains("return 'ok';"))
        assertTrue(script.contains("return 'err:'"))
        assertTrue(script.startsWith("(function(){"))
        assertTrue(script.endsWith("})()"))
    }
}
