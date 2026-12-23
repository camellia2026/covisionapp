package cn.edu.sicnu.scnujw.core.wsl.libic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 写操作请求体的键名/类型断言。
 *
 * 服务端对键名极其敏感（`kindId` vs `kindIds`、`roomSn` vs `roomId` 都会静默失败），
 * 这里把 API.md §5 唯一确证的预约载荷逐键钉死，防止后续重构手滑改名。
 */
class LibicPayloadsTest {

    @Test
    fun `reserve body matches the confirmed contract from api doc section 5`() {
        val body = LibicPayloads.reserve(
            appAccNo = 1001,
            devId = 2002,
            beginTime = "2026-11-07 09:00:00",
            endTime = "2026-11-07 11:00:00",
        )
        assertEquals(1001, body.getInt("appAccNo"))
        assertEquals(1, body.getInt("memberKind"))
        assertEquals(2002, body.getJSONArray("resvDev").getInt(0))
        assertEquals(1, body.getJSONArray("resvDev").length())
        assertEquals(1001, body.getJSONArray("resvMember").getInt(0))
        assertEquals(1, body.getJSONArray("resvMember").length())
        assertEquals(0, body.getInt("resvProperty"))
        assertEquals(8, body.getInt("sysKind"))
        assertEquals("2026-11-07 09:00:00", body.getString("resvBeginTime"))
        assertEquals("2026-11-07 11:00:00", body.getString("resvEndTime"))
        assertEquals("", body.getString("memo"))
        assertFalse(body.has("captcha"))
    }

    @Test
    fun `captcha key is only present when a non blank code is supplied`() {
        val withCaptcha = LibicPayloads.reserve(
            appAccNo = 1,
            devId = 2,
            beginTime = "2026-11-07 09:00:00",
            endTime = "2026-11-07 10:00:00",
            captcha = " ab12 ",
        )
        assertEquals(" ab12 ", withCaptcha.getString("captcha"))
        val blank = LibicPayloads.reserve(
            appAccNo = 1,
            devId = 2,
            beginTime = "2026-11-07 09:00:00",
            endTime = "2026-11-07 10:00:00",
            captcha = "   ",
        )
        assertFalse(blank.has("captcha"))
    }

    @Test
    fun `malformed time is rejected locally with chinese message`() {
        val error = assertThrows(LibicException::class.java) {
            LibicPayloads.reserve(1, 2, "2026/11/07 09:00:00", "2026-11-07 10:00:00")
        }
        assertEquals(LibicCode.LOCAL, error.code)
        assertTrue(error.message.orEmpty().contains("resvBeginTime"))
        assertTrue(error.local)
    }

    @Test
    fun `end time must be later than begin time`() {
        val error = assertThrows(LibicException::class.java) {
            LibicPayloads.reserve(1, 2, "2026-11-07 10:00:00", "2026-11-07 10:00:00")
        }
        assertEquals(LibicCode.LOCAL, error.code)
    }

    @Test
    fun `resvId body keeps long type and rejects non positive ids`() {
        val body = LibicPayloads.resvId(9_000_000_001L)
        assertEquals(9_000_000_001L, body.getLong("resvId"))
        assertEquals(
            LibicCode.LOCAL,
            assertThrows(LibicException::class.java) { LibicPayloads.resvId(0L) }.code,
        )
    }
}
