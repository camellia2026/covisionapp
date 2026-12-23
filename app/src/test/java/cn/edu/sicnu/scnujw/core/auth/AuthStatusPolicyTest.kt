package cn.edu.sicnu.scnujw.core.auth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 鉴权状态层纯函数单测（JVM，不加载 Android）。
 *
 * 覆盖：CAS 结论记录的「TRANSIENT 不覆盖 / 乱序丢弃」、TicketResult→CasTicketState、
 * SessionState→AuthOutcome、票据过期/剩余时间、libic 四分类。
 */
class AuthStatusPolicyTest {

    private fun cas(
        hasTgt: Boolean = true,
        capturedAt: Long = 100L,
        assumedExpiresAt: Long = 1_000L,
        lastValidatedAt: Long = 100L,
        confirmed: CasTicketState = CasTicketState.VALID,
        lastAttemptAt: Long = 100L,
        lastAttempt: CasTicketState = CasTicketState.VALID,
    ) = CasTicketStatus(
        hasTgt = hasTgt,
        capturedAt = capturedAt,
        assumedExpiresAt = assumedExpiresAt,
        lastValidatedAt = lastValidatedAt,
        confirmed = confirmed,
        lastAttemptAt = lastAttemptAt,
        lastAttempt = lastAttempt,
    )

    @Test
    fun `TRANSIENT only updates last attempt and keeps confirmed`() {
        val before = cas(confirmed = CasTicketState.VALID, lastValidatedAt = 100L)
        val after = before.recordAttempt(CasTicketState.TRANSIENT, 200L)

        assertEquals(CasTicketState.VALID, after.confirmed)
        assertEquals(100L, after.lastValidatedAt)
        assertEquals(CasTicketState.TRANSIENT, after.lastAttempt)
        assertEquals(200L, after.lastAttemptAt)
    }

    @Test
    fun `older attempt is ignored so a late result cannot overwrite a newer one`() {
        val newer = cas(confirmed = CasTicketState.NEED_MFA, lastAttemptAt = 200L)
        val stale = newer.recordAttempt(CasTicketState.VALID, 150L)

        assertSame(newer, stale)
    }

    @Test
    fun `equal timestamp is not treated as out of order`() {
        val before = cas(confirmed = CasTicketState.VALID, lastAttemptAt = 200L)
        val after = before.recordAttempt(CasTicketState.NEED_PASSWORD, 200L)

        assertEquals(CasTicketState.NEED_PASSWORD, after.confirmed)
        assertEquals(200L, after.lastValidatedAt)
    }

    @Test
    fun `non transient attempt updates confirmed and last attempt together`() {
        val before = cas()
        val after = before.recordAttempt(CasTicketState.NEED_MFA, 300L)

        assertEquals(CasTicketState.NEED_MFA, after.confirmed)
        assertEquals(300L, after.lastValidatedAt)
        assertEquals(CasTicketState.NEED_MFA, after.lastAttempt)
        assertEquals(300L, after.lastAttemptAt)
        // 票据事实不被记录动作改写
        assertEquals(before.hasTgt, after.hasTgt)
        assertEquals(before.capturedAt, after.capturedAt)
        assertEquals(before.assumedExpiresAt, after.assumedExpiresAt)
    }

    @Test
    fun `casStateOf maps all four ticket results`() {
        assertEquals(CasTicketState.VALID, AuthStatusPolicy.casStateOf(TicketResult.Ticket("x")))
        assertEquals(CasTicketState.NEED_MFA, AuthStatusPolicy.casStateOf(TicketResult.NeedMfa("x")))
        assertEquals(CasTicketState.NEED_PASSWORD, AuthStatusPolicy.casStateOf(TicketResult.NeedPassword("x")))
        assertEquals(CasTicketState.TRANSIENT, AuthStatusPolicy.casStateOf(TicketResult.Transient("x")))
    }

    @Test
    fun `outcomeOf maps all session states`() {
        assertEquals(AuthOutcome.UNKNOWN, AuthStatusPolicy.outcomeOf(SessionState.UNKNOWN))
        assertEquals(AuthOutcome.ALIVE, AuthStatusPolicy.outcomeOf(SessionState.ALIVE))
        assertEquals(AuthOutcome.DEAD, AuthStatusPolicy.outcomeOf(SessionState.DEAD))
        assertEquals(AuthOutcome.NEED_MFA, AuthStatusPolicy.outcomeOf(SessionState.NEED_MFA))
        assertEquals(AuthOutcome.NEED_PASSWORD, AuthStatusPolicy.outcomeOf(SessionState.NEED_PASSWORD))
        assertEquals(AuthOutcome.INTERACTIVE, AuthStatusPolicy.outcomeOf(SessionState.INTERACTIVE))
    }

    @Test
    fun `isTgtExpired treats missing expiry as not expired`() {
        assertFalse(AuthStatusPolicy.isTgtExpired(0L, Long.MAX_VALUE))
        assertFalse(AuthStatusPolicy.isTgtExpired(1_000L, 999L))
        // 恰好到点仍不算过期（与 CasSession.isExpired 的 > 口径一致）
        assertFalse(AuthStatusPolicy.isTgtExpired(1_000L, 1_000L))
        assertTrue(AuthStatusPolicy.isTgtExpired(1_000L, 1_001L))
    }

    @Test
    fun `remainingMs returns zero when unrecorded and negative when expired`() {
        assertEquals(0L, AuthStatusPolicy.remainingMs(0L, 500L))
        assertEquals(600L, AuthStatusPolicy.remainingMs(1_000L, 400L))
        assertEquals(-200L, AuthStatusPolicy.remainingMs(1_000L, 1_200L))
    }

    @Test
    fun `libicStatusOf covers the four classifications`() {
        val alive = AuthStatusPolicy.libicStatusOf(
            loggedIn = true,
            hasSessionCookie = true,
            outcome = AuthOutcome.ALIVE,
            at = 10L,
        )
        assertEquals(true, alive.loggedIn)
        assertEquals(true, alive.hasSessionCookie)
        assertEquals(10L, alive.lastCheckedAt)
        assertEquals(AuthOutcome.ALIVE, alive.lastOutcome)

        val neverLoggedIn = AuthStatusPolicy.libicStatusOf(
            loggedIn = false,
            hasSessionCookie = false,
            outcome = AuthOutcome.UNKNOWN,
            at = 20L,
        )
        assertEquals(false, neverLoggedIn.loggedIn)
        assertEquals(false, neverLoggedIn.hasSessionCookie)
        assertEquals(AuthOutcome.UNKNOWN, neverLoggedIn.lastOutcome)

        val dead = AuthStatusPolicy.libicStatusOf(
            loggedIn = false,
            hasSessionCookie = true,
            outcome = AuthOutcome.DEAD,
            at = 30L,
        )
        assertEquals(false, dead.loggedIn)
        assertEquals(true, dead.hasSessionCookie)
        assertEquals(AuthOutcome.DEAD, dead.lastOutcome)

        val transient = AuthStatusPolicy.libicStatusOf(
            loggedIn = true,
            hasSessionCookie = true,
            outcome = AuthOutcome.TRANSIENT,
            at = 40L,
        )
        assertEquals(true, transient.loggedIn)
        assertEquals(AuthOutcome.TRANSIENT, transient.lastOutcome)
    }
}
