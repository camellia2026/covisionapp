package cn.edu.sicnu.scnujw.ui.authstatus

import cn.edu.sicnu.scnujw.core.auth.AuthOutcome
import cn.edu.sicnu.scnujw.core.auth.AuthStatusSnapshot
import cn.edu.sicnu.scnujw.core.auth.AuthSystem
import cn.edu.sicnu.scnujw.core.auth.CasTicketState
import cn.edu.sicnu.scnujw.core.auth.CasTicketStatus
import cn.edu.sicnu.scnujw.core.auth.LibicAuthStatus
import cn.edu.sicnu.scnujw.core.auth.SessionState
import cn.edu.sicnu.scnujw.core.auth.SystemAuthStatus
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

/**
 * 登录状态页文案层的纯 JVM 单测（不依赖 Android / Compose）。
 *
 * 覆盖四类口径：
 *  - 系统名、业务状态、复检结果三张文案表；
 *  - [AuthStatusUi.clock] 的固定时区格式（不读设备时区）；
 *  - [AuthStatusUi.remainingLabel] 的「还剩」向下取整与「已超过」向上取整；
 *  - 0 / 负值 / 整点 / 跨天等边界。
 */
class AuthStatusUiTest {

    private val shanghai: ZoneId = ZoneId.of("Asia/Shanghai")

    /** 2026-11-08 14:30（上海） */
    private val now: Long = Instant.parse("2026-11-08T06:30:00Z").toEpochMilli()

    private val hourMs = 60L * 60 * 1000
    private val dayMs = 24 * hourMs

    @Test
    fun `系统名用用户词而不是工程名`() {
        assertEquals("教务系统", AuthStatusUi.systemName(AuthSystem.ZF))
        assertEquals("课表系统", AuthStatusUi.systemName(AuthSystem.JWCXK))
        assertEquals("智慧学工", AuthStatusUi.systemName(AuthSystem.ZHGX))
    }

    @Test
    fun `业务状态文案区分检测中与未验证`() {
        assertEquals("可用", AuthStatusUi.stateLabel(SessionState.ALIVE, false))
        assertEquals("已失效", AuthStatusUi.stateLabel(SessionState.DEAD, false))
        assertEquals("需二次验证", AuthStatusUi.stateLabel(SessionState.NEED_MFA, false))
        assertEquals("需登录", AuthStatusUi.stateLabel(SessionState.NEED_PASSWORD, false))
        assertEquals("验证中", AuthStatusUi.stateLabel(SessionState.INTERACTIVE, false))
        // UNKNOWN 不是失败：有凭据 = 后台探活还没回来；无凭据 = 从未验证
        assertEquals("检测中…", AuthStatusUi.stateLabel(SessionState.UNKNOWN, true))
        assertEquals("未验证", AuthStatusUi.stateLabel(SessionState.UNKNOWN, false))
    }

    @Test
    fun `复检结果文案`() {
        assertEquals("尚未验证", AuthStatusUi.outcomeLabel(AuthOutcome.UNKNOWN))
        assertEquals("成功", AuthStatusUi.outcomeLabel(AuthOutcome.ALIVE))
        assertEquals("已失效", AuthStatusUi.outcomeLabel(AuthOutcome.DEAD))
        assertEquals("需二次验证", AuthStatusUi.outcomeLabel(AuthOutcome.NEED_MFA))
        assertEquals("需登录", AuthStatusUi.outcomeLabel(AuthOutcome.NEED_PASSWORD))
        assertEquals("验证中", AuthStatusUi.outcomeLabel(AuthOutcome.INTERACTIVE))
        assertEquals("未完成", AuthStatusUi.outcomeLabel(AuthOutcome.TRANSIENT))
    }

    @Test
    fun `固定时区的时刻文案`() {
        assertEquals("11-08 14:30", AuthStatusUi.clock(now, shanghai))
        assertEquals(
            "11-22 14:30",
            AuthStatusUi.clock(Instant.parse("2026-11-22T06:30:00Z").toEpochMilli(), shanghai),
        )
        // 同一毫秒换时区：纽约仍在前一天
        assertEquals(
            "11-08 01:30",
            AuthStatusUi.clock(now, ZoneId.of("America/New_York")),
        )
        // 没有记录时不显示 1970
        assertEquals("—", AuthStatusUi.clock(0L, shanghai))
        assertEquals("—", AuthStatusUi.clock(-1L, shanghai))
    }

    @Test
    fun `还剩多久向下取整`() {
        assertEquals("不足 1 小时", AuthStatusUi.remainingLabel(now, now + 59 * 60 * 1000))
        assertEquals("还剩 1 小时", AuthStatusUi.remainingLabel(now, now + hourMs))
        assertEquals("还剩 3 小时", AuthStatusUi.remainingLabel(now, now + 3 * hourMs + 59 * 60 * 1000))
        assertEquals("还剩 23 小时", AuthStatusUi.remainingLabel(now, now + 23 * hourMs + hourMs - 1))
        assertEquals("还剩 1 天", AuthStatusUi.remainingLabel(now, now + dayMs))
        assertEquals("还剩 13 天", AuthStatusUi.remainingLabel(now, now + 13 * dayMs))
        // 47 小时 = 1 天 23 小时 → 向下取整为 1 天
        assertEquals("还剩 1 天", AuthStatusUi.remainingLabel(now, now + 47 * hourMs))
    }

    @Test
    fun `已超过多久向上取整`() {
        // 恰好到期：算「不足 1 天」
        assertEquals("已超过预计有效期 不足 1 天", AuthStatusUi.remainingLabel(now, now))
        assertEquals("已超过预计有效期 不足 1 天", AuthStatusUi.remainingLabel(now, now - 1))
        assertEquals(
            "已超过预计有效期 不足 1 天",
            AuthStatusUi.remainingLabel(now, now - dayMs + 1),
        )
        assertEquals("已超过预计有效期 1 天", AuthStatusUi.remainingLabel(now, now - dayMs))
        // 多出 1 毫秒即进入第 2 天
        assertEquals("已超过预计有效期 2 天", AuthStatusUi.remainingLabel(now, now - dayMs - 1))
        assertEquals("已超过预计有效期 2 天", AuthStatusUi.remainingLabel(now, now - 2 * dayMs))
    }

    @Test
    fun `没有预计有效期时显示未记录`() {
        assertEquals("未记录", AuthStatusUi.remainingLabel(now, 0L))
        assertEquals("未记录", AuthStatusUi.remainingLabel(now, -1L))
    }

    // ── 摘要卡（4 项含图书馆） ──

    @Test
    fun `摘要卡固定四项且图书馆排在最后`() {
        val pills = AuthStatusUi.pills(
            states = mapOf(
                AuthSystem.ZF to SessionState.ALIVE,
                AuthSystem.JWCXK to SessionState.DEAD,
                AuthSystem.ZHGX to SessionState.UNKNOWN,
            ),
            hasCredential = true,
            libicState = SessionState.UNKNOWN,
            libicLabel = "未验证",
        )
        assertEquals(listOf("教务", "课表", "学工", "图书馆"), pills.map { it.name })
        assertEquals(
            listOf("可用", "已失效", "检测中…", "未验证"),
            pills.map { it.label },
        )
    }

    @Test
    fun `主句把图书馆算进总数`() {
        val all = listOf(
            SessionState.ALIVE,
            SessionState.ALIVE,
            SessionState.ALIVE,
            SessionState.ALIVE,
        )
        assertEquals("4 个系统都可用", AuthStatusUi.headline(all, true, refreshing = false))
        assertEquals(
            "3 个需验证，1 个可用",
            AuthStatusUi.headline(
                listOf(SessionState.DEAD, SessionState.NEED_MFA, SessionState.NEED_PASSWORD, SessionState.ALIVE),
                true,
                refreshing = false,
            ),
        )
        assertEquals("正在重新检测", AuthStatusUi.headline(all, true, refreshing = true))
    }

    @Test
    fun `图书馆状态只按已确认结论报绿报红`() {
        assertEquals(SessionState.ALIVE, AuthStatusUi.libicState(true, AuthOutcome.TRANSIENT))
        assertEquals(SessionState.DEAD, AuthStatusUi.libicState(false, AuthOutcome.DEAD))
        assertEquals(SessionState.NEED_MFA, AuthStatusUi.libicState(false, AuthOutcome.NEED_MFA))
        assertEquals(SessionState.UNKNOWN, AuthStatusUi.libicState(false, AuthOutcome.TRANSIENT))
        assertEquals("检测中…", AuthStatusUi.libicLabel(false, hasSessionCookie = true, AuthOutcome.UNKNOWN))
        assertEquals("未验证", AuthStatusUi.libicLabel(false, hasSessionCookie = false, AuthOutcome.UNKNOWN))
    }

    @Test
    fun `最近验证取三系统与图书馆的最大值`() {
        val snapshot = AuthStatusSnapshot(
            cas = CasTicketStatus(
                hasTgt = true,
                capturedAt = now - dayMs,
                assumedExpiresAt = now + 3 * dayMs,
                lastValidatedAt = now - hourMs,
                confirmed = CasTicketState.VALID,
                lastAttemptAt = now - hourMs,
                lastAttempt = CasTicketState.VALID,
            ),
            systems = mapOf(
                AuthSystem.ZF to SystemAuthStatus(AuthSystem.ZF, lastVerifiedAt = now - 2 * hourMs),
            ),
            libic = LibicAuthStatus(
                loggedIn = true,
                hasSessionCookie = true,
                lastCheckedAt = now - 3 * hourMs,
                lastOutcome = AuthOutcome.ALIVE,
            ),
        )
        assertEquals("最近验证 · 11-08 13:30", AuthStatusUi.lastVerifiedText(snapshot, shanghai))

        val empty = snapshot.copy(
            cas = snapshot.cas.copy(lastValidatedAt = 0L),
            systems = emptyMap(),
            libic = snapshot.libic.copy(lastCheckedAt = 0L),
        )
        assertEquals(null, AuthStatusUi.lastVerifiedText(empty, shanghai))
    }

    @Test
    fun `票据文案区分无票与预计有效期`() {
        assertEquals(
            "无票据，需要手动统一认证",
            AuthStatusUi.casTicketText(hasTgt = false, assumedExpiresAt = 0L, lastValidatedAt = 0L, now = now),
        )
        assertEquals(
            "预计 还剩 3 天 · 最近复检 11-08 13:30",
            AuthStatusUi.casTicketText(
                hasTgt = true,
                assumedExpiresAt = now + 3 * dayMs,
                lastValidatedAt = now - hourMs,
                now = now,
                zone = shanghai,
            ),
        )
    }
}
