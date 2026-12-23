package cn.edu.sicnu.scnujw.core.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 清单解析：`ticketUrl` 是 2026-10-29 新增的可选字段（取票端点）。
 * 缺失时必须退回直接下载（兼容旧服务器/GitHub 人工镜像）；
 * 非 http(s) 的值必须按缺失处理，绝不能把奇怪协议带进下载器。
 */
class UpdateInfoTest {

    @Test
    fun `ticketUrl 正常解析`() {
        val json = """
            {
              "versionCode": 10,
              "versionName": "1.8",
              "url": "https://example.com/app-1.8.apk",
              "sha256": "abc",
              "size": 12345,
              "ticketUrl": "https://example.com/v1/update-ticket"
            }
        """.trimIndent()
        val info = UpdateInfo.parse(json)
        assertEquals("https://example.com/v1/update-ticket", info.ticketUrl)
        assertEquals(10L, info.versionCode)
    }

    @Test
    fun `没有 ticketUrl 时为 null，退回直接下载`() {
        val json = """
            {
              "versionCode": 10,
              "versionName": "1.8",
              "url": "https://example.com/app-1.8.apk"
            }
        """.trimIndent()
        assertNull(UpdateInfo.parse(json).ticketUrl)
    }

    @Test
    fun `非 http 的 ticketUrl 按缺失处理`() {
        val json = """
            {
              "versionCode": 10,
              "versionName": "1.8",
              "url": "https://example.com/app-1.8.apk",
              "ticketUrl": "file:///etc/passwd"
            }
        """.trimIndent()
        assertNull(UpdateInfo.parse(json).ticketUrl)
    }

    @Test
    fun `备用镜像只接受 https，url 永远排第一`() {
        val json = """
            {
              "versionCode": 10,
              "versionName": "1.8",
              "url": "https://example.com/app-1.8.apk",
              "urls": [
                "http://plain.example.com/app-1.8.apk",
                "https://cos.example.com/app-1.8.apk",
                "https://example.com/app-1.8.apk"
              ]
            }
        """.trimIndent()
        assertEquals(
            listOf(
                "https://example.com/app-1.8.apk",
                "https://cos.example.com/app-1.8.apk",
            ),
            UpdateInfo.parse(json).downloadUrls,
        )
    }

    @Test
    fun `manual 只认 page 与 github，网盘字段不再生效`() {
        // 2.2.22：蓝奏云 / 夸克 / Gitee 三个字段已从协议移除。
        // 旧清单里仍然带着它们也不会报错——未知字段被忽略，界面不再画那些按钮。
        val json = """
            {
              "versionCode": 10,
              "versionName": "1.8",
              "url": "https://example.com/app-1.8.apk",
              "manual": {
                "page": "http://plain.example.com/",
                "github": "https://github.com/example/app/releases",
                "lanzou": "https://example.com/legacy-netdisk",
                "lanzouPassword": "legacy",
                "quark": "https://example.com/legacy-drive",
                "gitee": "https://gitee.com/example/app/releases/download/v2.1/app-2.1.apk"
              }
            }
        """.trimIndent()
        val manual = UpdateInfo.parse(json).manual
        assertEquals("https://github.com/example/app/releases", manual?.github)
        // page 是 http，按不可用处理
        assertNull(manual?.page)
    }

    @Test
    fun `manual 全空按缺失处理`() {
        val json = """
            {
              "versionCode": 10,
              "versionName": "1.8",
              "url": "https://example.com/app-1.8.apk",
              "manual": {"page": "http://plain.example.com/"}
            }
        """.trimIndent()
        assertNull(UpdateInfo.parse(json).manual)
    }
}
