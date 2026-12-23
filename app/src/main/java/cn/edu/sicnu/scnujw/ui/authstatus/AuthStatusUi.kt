package cn.edu.sicnu.scnujw.ui.authstatus

import cn.edu.sicnu.scnujw.core.auth.AuthOutcome
import cn.edu.sicnu.scnujw.core.auth.AuthStatusSnapshot
import cn.edu.sicnu.scnujw.core.auth.AuthSystem
import cn.edu.sicnu.scnujw.core.auth.SessionState
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** 摘要卡上的一个状态胶囊：短名 + 状态 + 文案。 */
data class AuthPill(val name: String, val state: SessionState, val label: String)

/**
 * 登录状态页的纯文案层（零 Android import，时间全部走显式入参）。
 *
 * 只有这里定义「状态怎么说」与「还剩多久怎么取整」：
 *  - 状态文字与「我的」登录状态卡同一口径（UNKNOWN 不是失败：有凭据是「检测中…」，没凭据才是「未验证」）；
 *  - 剩余/过期文案的向下（还剩）与向上（已超过）取整规则只此一份，页面只做字符串拼接。
 *
 * [clock] 的 [ZoneId] 参数是为了单测固定时区；界面调用一律用默认时区。
 */
object AuthStatusUi {    private const val MINUTE_MS = 60_000L
    private const val HOUR_MS = 60 * MINUTE_MS
    private const val DAY_MS = 24 * HOUR_MS

    /** 「11-08 14:30」：详情页所有时刻同一格式，省略年份。 */
    private val CLOCK_FORMAT: DateTimeFormatter =
        DateTimeFormatter.ofPattern("MM-dd HH:mm", Locale.CHINA)

    /** 系统名用用户词；core 的 label（教务（正方）/课表（树维））是工程名，只用于诊断。 */
    fun systemName(system: AuthSystem): String = when (system) {
        AuthSystem.ZF -> "教务系统"
        AuthSystem.JWCXK -> "课表系统"
        AuthSystem.ZHGX -> "智慧学工"
    }

    /**
     * 业务系统状态文案。UNKNOWN 的语义是「还没探过」，不是「验证失败」：
     * 有凭据时说明后台探活还没回来（检测中…），完全没有凭据才是「未验证」。
     */
    fun stateLabel(state: SessionState, hasCredential: Boolean): String = when (state) {
        SessionState.ALIVE -> "可用"
        SessionState.DEAD -> "已失效"
        SessionState.NEED_MFA -> "需二次验证"
        SessionState.NEED_PASSWORD -> "需登录"
        SessionState.INTERACTIVE -> "验证中"
        SessionState.UNKNOWN -> if (hasCredential) "检测中…" else "未验证"
    }

    /** 最近一次复检/验证的结论文字，接在「最近验证 11-08 14:35 · 」之后。 */
    fun outcomeLabel(outcome: AuthOutcome): String = when (outcome) {
        AuthOutcome.UNKNOWN -> "尚未验证"
        AuthOutcome.ALIVE -> "成功"
        AuthOutcome.DEAD -> "已失效"
        AuthOutcome.NEED_MFA -> "需二次验证"
        AuthOutcome.NEED_PASSWORD -> "需登录"
        AuthOutcome.INTERACTIVE -> "验证中"
        AuthOutcome.TRANSIENT -> "未完成"
    }

    /** 胶囊短名：卡面上放得下，详情页行仍用 [systemName]。 */
    fun shortName(system: AuthSystem): String = when (system) {
        AuthSystem.ZF -> "教务"
        AuthSystem.JWCXK -> "课表"
        AuthSystem.ZHGX -> "学工"
    }

    /** 摘要卡的 4 项：三个业务系统 + 图书馆空间（SESSION_MODEL §9 的口径）。 */
    fun pills(
        states: Map<AuthSystem, SessionState>,
        hasCredential: Boolean,
        libicState: SessionState,
        libicLabel: String,
    ): List<AuthPill> = AuthSystem.entries.map { system ->
        val state = states[system] ?: SessionState.UNKNOWN
        AuthPill(shortName(system), state, stateLabel(state, hasCredential))
    } + AuthPill("图书馆", libicState, libicLabel)

    /** 主句：计数全部来自真实 states；[refreshing] 是本地刷新态，优先于快照。 */
    fun headline(states: List<SessionState>, hasCredential: Boolean, refreshing: Boolean): String {
        if (refreshing) return "正在重新检测"
        val total = states.size
        var alive = 0
        var needVerify = 0
        var checking = 0
        var unverified = 0
        states.forEach { state ->
            when (state) {
                SessionState.ALIVE -> alive++
                SessionState.DEAD, SessionState.NEED_MFA, SessionState.NEED_PASSWORD -> needVerify++
                SessionState.INTERACTIVE -> checking++
                SessionState.UNKNOWN -> if (hasCredential) checking++ else unverified++
            }
        }
        return when {
            needVerify == 0 && checking == 0 && unverified == 0 -> "$total 个系统都可用"
            unverified == total -> "$total 个系统未验证"
            checking == total -> "$total 个系统检测中"
            else -> buildList {
                if (needVerify > 0) add("$needVerify 个需验证")
                if (checking > 0) add("$checking 个检测中")
                if (unverified > 0) add("$unverified 个未验证")
                if (alive > 0) add("$alive 个可用")
            }.joinToString("，")
        }
    }

    /** 图书馆登录态 → 通用状态：已登录算可用；确认失效算已失效；其余不提前报绿/红。 */
    fun libicState(loggedIn: Boolean, outcome: AuthOutcome): SessionState = when {
        loggedIn -> SessionState.ALIVE
        outcome == AuthOutcome.DEAD -> SessionState.DEAD
        outcome == AuthOutcome.NEED_MFA -> SessionState.NEED_MFA
        outcome == AuthOutcome.NEED_PASSWORD -> SessionState.NEED_PASSWORD
        else -> SessionState.UNKNOWN
    }

    /** 图书馆行文案：补上「检测未完成」这种临时失败，与系统行同口径。 */
    fun libicLabel(loggedIn: Boolean, hasSessionCookie: Boolean, outcome: AuthOutcome): String = when {
        loggedIn -> "已登录"
        outcome == AuthOutcome.DEAD -> "已过期"
        outcome == AuthOutcome.NEED_MFA -> "需二次验证"
        outcome == AuthOutcome.NEED_PASSWORD -> "需登录"
        outcome == AuthOutcome.TRANSIENT -> "检测未完成"
        hasSessionCookie -> "检测中…"
        else -> "未验证"
    }

    /** 最近一次有记录的时间（三系统 + 图书馆 + CAS 复检），0 表示没有记录。 */
    fun lastVerifiedAt(snapshot: AuthStatusSnapshot): Long = maxOf(
        snapshot.cas.lastValidatedAt,
        snapshot.systems.values.maxOfOrNull { it.lastVerifiedAt } ?: 0L,
        snapshot.libic.lastCheckedAt,
    )

    fun lastVerifiedText(
        snapshot: AuthStatusSnapshot,
        zone: ZoneId = ZoneId.systemDefault(),
    ): String? {
        val at = lastVerifiedAt(snapshot)
        return if (at <= 0L) null else "最近验证 · ${clock(at, zone)}"
    }

    /** CAS 票根一句话：无票 / 预计剩余 / 最近复检。 */
    fun casTicketText(
        hasTgt: Boolean,
        assumedExpiresAt: Long,
        lastValidatedAt: Long,
        now: Long,
        zone: ZoneId = ZoneId.systemDefault(),
    ): String {
        if (!hasTgt) return "无票据，需要手动统一认证"
        val remaining = remainingLabel(now, assumedExpiresAt)
        val validated = if (lastValidatedAt <= 0L) "" else " · 最近复检 ${clock(lastValidatedAt, zone)}"
        return "预计 $remaining$validated"
    }

    /**
     * 固定格式的时刻文案。
     * [ms] <= 0 表示「没有记录」，调用方应改用「获取时间未知」等兜底句；这里返回横线避免显示 1970。
     */
    fun clock(ms: Long, zone: ZoneId = ZoneId.systemDefault()): String {
        if (ms <= 0L) return "—"
        return CLOCK_FORMAT.format(Instant.ofEpochMilli(ms).atZone(zone))
    }

    /**
     * 剩余/过期文案（取整规则唯一实现）：
     *  - remainingMs > 0：<1h「不足 1 小时」；<24h「还剩 N 小时」（向下取整）；否则「还剩 N 天」（向下取整）；
     *  - remainingMs <= 0 且 expiresAt > 0：「已超过预计有效期 N 天」（向上取整，<1 天为「不足 1 天」）；
     *  - expiresAt <= 0：「未记录」。
     */
    fun remainingLabel(now: Long, expiresAt: Long): String {
        if (expiresAt <= 0L) return "未记录"
        val remaining = expiresAt - now
        if (remaining > 0L) {
            return when {
                remaining < HOUR_MS -> "不足 1 小时"
                remaining < DAY_MS -> "还剩 ${remaining / HOUR_MS} 小时"
                else -> "还剩 ${remaining / DAY_MS} 天"
            }
        }
        val elapsed = -remaining
        if (elapsed < DAY_MS) return "已超过预计有效期 不足 1 天"
        // 向上取整：多出 1 毫秒也算新的一天
        return "已超过预计有效期 ${(elapsed + DAY_MS - 1) / DAY_MS} 天"
    }
}
