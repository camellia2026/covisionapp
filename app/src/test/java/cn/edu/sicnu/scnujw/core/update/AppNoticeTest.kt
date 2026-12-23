package cn.edu.sicnu.scnujw.core.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 通知过滤是「只对 2.0 测试 / 以后对所有版本」的唯一开关，必须用纯函数兜住。 */
class AppNoticeTest {
    @Test
    fun targetVersionCodesLimitDelivery() {
        val notices = AppNotice.parseList(
            """
            {"notices":[
              {"id":"only-20","title":"2.0 测试","body":"只给 2.0","targetVersionCodes":[20]},
              {"id":"all","title":"全体","body":"所有版本"}
            ]}
            """.trimIndent(),
        )
        val for20 = AppNotice.activeFor(notices, versionCode = 20, nowSeconds = 1000L)
        val for19 = AppNotice.activeFor(notices, versionCode = 19, nowSeconds = 1000L)
        assertEquals(setOf("all", "only-20"), for20.map { it.id }.toSet())
        assertEquals(listOf("all"), for19.map { it.id })
    }

    @Test
    fun expiredNoticesAreDropped() {
        val notices = AppNotice.parseList(
            """
            {"notices":[
              {"id":"expired","title":"过期","body":"x","expiresAt":999},
              {"id":"live","title":"有效","body":"x","expiresAt":1001}
            ]}
            """.trimIndent(),
        )
        val active = AppNotice.activeFor(notices, versionCode = 20, nowSeconds = 1000L)
        assertEquals(listOf("live"), active.map { it.id })
    }

    @Test
    fun newestNoticeComesFirstAndBadEntriesAreSkipped() {
        val notices = AppNotice.parseList(
            """
            {"notices":[
              {"id":"old","title":"旧","body":"x","publishedAt":10},
              {"id":"","title":"缺 id","body":"x","publishedAt":99},
              {"id":"new","title":"新","body":"x","publishedAt":20}
            ]}
            """.trimIndent(),
        )
        val active = AppNotice.activeFor(notices, versionCode = 20, nowSeconds = 1000L)
        assertEquals(listOf("new", "old"), active.map { it.id })
    }

    @Test
    fun onlyHttpsActionUrlsAreAccepted() {
        val notices = AppNotice.parseList(
            """
            {"notices":[
              {"id":"a","title":"A","body":"x","actionLabel":"去反馈","actionUrl":"https://example.com/x"},
              {"id":"b","title":"B","body":"x","actionUrl":"http://example.com/x"}
            ]}
            """.trimIndent(),
        )
        assertEquals("https://example.com/x", notices.first { it.id == "a" }.actionUrl)
        assertEquals("去反馈", notices.first { it.id == "a" }.actionLabel)
        assertEquals(null, notices.first { it.id == "b" }.actionUrl)
        assertTrue(notices.first { it.id == "b" }.actionLabel == null)
    }
}
