package cn.edu.sicnu.scnujw.core.update

import org.junit.Assert.assertEquals
import org.junit.Test

/** 清单通道名只用于埋点与排障，映射错了会让「哪个通道坏了」看不出来。 */
class UpdateManagerChannelTest {

    @Test
    fun `按主机名映射通道`() {
        assertEquals(
            "gitee",
            UpdateManager.channelOf("https://gitee.com/example/app/raw/main/update/latest.json", 1),
        )
        assertEquals(
            "github",
            UpdateManager.channelOf("https://raw.githubusercontent.com/x/y/latest.json", 2),
        )
        assertEquals(
            "cloudbase",
            UpdateManager.channelOf("https://student-x.tcloudbaseapp.com/latest.json", 0),
        )
        assertEquals(
            "cloudbase",
            UpdateManager.channelOf("https://x.tcb.qcloud.la/latest.json", 1),
        )
        assertEquals(
            "azure",
            UpdateManager.channelOf("https://sicnujw-update.eastasia.cloudapp.azure.com:8443/latest.json", 1),
        )
    }

    @Test
    fun `未知主机按配置顺序回退到 primary 与 backupN`() {
        assertEquals("primary", UpdateManager.channelOf("https://example.com/latest.json", 0))
        assertEquals("backup2", UpdateManager.channelOf("https://example.com/latest.json", 2))
    }

    @Test
    fun `非法 URL 不抛异常`() {
        assertEquals("primary", UpdateManager.channelOf("not a url", 0))
        assertEquals("backup1", UpdateManager.channelOf("", 1))
    }
}
