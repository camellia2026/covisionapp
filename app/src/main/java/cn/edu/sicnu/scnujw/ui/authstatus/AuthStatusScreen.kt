package cn.edu.sicnu.scnujw.ui.authstatus

import android.util.Log
import android.widget.Toast
import cn.edu.sicnu.scnujw.BuildConfig
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import com.itos.coui.scroll.couiVerticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import cn.edu.sicnu.scnujw.core.auth.AuthGuard
import cn.edu.sicnu.scnujw.core.auth.AuthOutcome
import cn.edu.sicnu.scnujw.core.auth.AuthSessionManager
import cn.edu.sicnu.scnujw.core.auth.AuthStatusRepository
import cn.edu.sicnu.scnujw.core.auth.AuthSystem
import cn.edu.sicnu.scnujw.core.auth.CasSession
import cn.edu.sicnu.scnujw.core.auth.SessionProbe
import cn.edu.sicnu.scnujw.core.auth.SessionRegistry
import cn.edu.sicnu.scnujw.core.auth.SessionState
import cn.edu.sicnu.scnujw.core.auth.SystemAuthStatus
import cn.edu.sicnu.scnujw.core.wsl.libic.LibicClient
import cn.edu.sicnu.scnujw.core.wsl.libic.LibicLoginDiagnostics
import cn.edu.sicnu.scnujw.core.wsl.libic.LibicSession
import cn.edu.sicnu.scnujw.ui.common.ScnuButtonVariant
import cn.edu.sicnu.scnujw.ui.common.ScnuDataCard
import cn.edu.sicnu.scnujw.ui.common.ScnuDivider
import cn.edu.sicnu.scnujw.ui.common.ScnuGroup
import cn.edu.sicnu.scnujw.ui.common.ScnuNotice
import cn.edu.sicnu.scnujw.ui.common.ScnuNoticeTone
import cn.edu.sicnu.scnujw.ui.common.ScnuPage
import cn.edu.sicnu.scnujw.ui.common.ScnuPrimaryButton
import cn.edu.sicnu.scnujw.ui.common.ScnuRow
import cn.edu.sicnu.scnujw.ui.common.scnuTopInset
import cn.edu.sicnu.scnujw.ui.theme.ScnuGeometry
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpace
import cn.edu.sicnu.scnujw.ui.theme.ScnuType
import cn.edu.sicnu.scnujw.ui.theme.scnuOk
import com.itos.coui.effect.couiButtonFeedback
import com.itos.coui.theme.CouiTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 系统行状态圆点直径：组件几何常量，不是间距档位。 */
private val SystemDotSize = 6.dp

/**
 * 登录状态详情页（route `auth_status`）：从「我的 → 登录状态」进入。
 *
 * 页面只回答三件事：
 *  ① 整体是否健康（主句 + 健康条）；
 *  ② 三个业务系统各自的状态，以及需要时去哪里验证；
 *  ③ 如何整体刷新与退出登录。
 *
 * 数据只有一处来源：[AuthStatusRepository.snapshot] 与 [SessionRegistry.statesFlow]；
 * 本页不自己写状态、不落盘、不做后台轮询：进入页面只在 CAS 从未复检过时补一次，
 * 其余全部由用户点按触发。
 */
@Composable
fun AuthStatusScreen(nav: NavController) {
    val cs = MaterialTheme.colorScheme
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    val snapshot by AuthStatusRepository.snapshot.collectAsState()
    val states by SessionRegistry.statesFlow.collectAsState()

    val systems = AuthSystem.entries.toList()
    val hasCredential = SessionProbe.hasCredential()
    val allStates = systems.map { states[it] ?: SessionState.UNKNOWN }

    var refreshing by remember { mutableStateOf(false) }
    var loggingOut by remember { mutableStateOf(false) }
    var libicVerifying by remember { mutableStateOf(false) }

    // 只在「从未复检过」时补一次 CAS 探活；不自动 refreshSystem / refreshLibic。
    LaunchedEffect(Unit) {
        if (AuthStatusRepository.snapshot.value.cas.lastAttemptAt == 0L) {
            refreshing = true
            refreshQuietly { AuthStatusRepository.refreshCas() }
            refreshing = false
        }
    }

    // 有凭据但还没探过 → 触发一次后台探活；SessionProbe 只在冷却内去重。
    val needProbe = hasCredential && allStates.any { it == SessionState.UNKNOWN }
    LaunchedEffect(needProbe) { if (needProbe) SessionProbe.kick(ctx) }

    val libicStatus = snapshot.libic
    val libicLoggedIn = LibicSession.isLoggedIn
    val libicHasCookie = LibicClient.hasSessionCookie()
    val libicState = AuthStatusUi.libicState(libicLoggedIn, libicStatus.lastOutcome)
    // 有 cookie 但从没验证过：补一次静默复检（与三个系统的自动探活同口径，不弹窗）
    val needLibicProbe = !libicLoggedIn && libicHasCookie && libicStatus.lastCheckedAt == 0L
    LaunchedEffect(needLibicProbe) {
        if (needLibicProbe) refreshQuietly { AuthStatusRepository.refreshLibic() }
    }

    val onRefreshAll: () -> Unit = {
        if (!refreshing) {
            refreshing = true
            scope.launch {
                // 刷新 = CAS 复检 → 三个业务系统 → 图书馆空间；结论全部由仓库写回
                refreshQuietly { AuthStatusRepository.refreshAll() }
                refreshing = false
            }
        }
    }
    val onVerifySystem: (AuthSystem) -> Unit = { system ->
        val state = states[system] ?: SessionState.UNKNOWN
        nav.navigate(
            AuthStatusRepository.loginRoute(system, viaMfa = state == SessionState.NEED_MFA)
        )
    }
    val onVerifyLibic: () -> Unit = {
        if (!libicVerifying) {
            libicVerifying = true
            scope.launch {
                refreshQuietly { AuthStatusRepository.refreshLibic() }
                libicVerifying = false
            }
        }
    }
    val onLogout: () -> Unit = {
        if (!loggingOut) {
            loggingOut = true
            scope.launch {
                // 退出必须走完本地清理：切页/返回会取消 scope，半途而废会留下
                // 「界面已退出、磁盘上仍有会话」的残留，所以整段不可取消。
                withContext(NonCancellable) {
                    AuthGuard.onSessionCleared()
                    AuthSessionManager.logout(ctx)
                    loggingOut = false
                    // 清到图根，销毁 schedule/profile 的 NavBackStackEntry 及其 ViewModel
                    nav.navigate("login") {
                        popUpTo(nav.graph.id) { inclusive = false }
                    }
                }
            }
        }
    }

    ScnuPage(
        title = "登录状态",
        wideMaxWidth = 900.dp,
        largeTitle = false,
        onBack = { nav.popBackStack() },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .couiVerticalScroll(rememberScrollState())
                .padding(horizontal = ScnuGeometry.PageMargin)
                // 顶栏是浮层：栏高并进滚动内容上内边距，滚动时内容从栏下穿过。
                .padding(top = scnuTopInset() + ScnuSpace.m, bottom = ScnuSpace.xl),
            verticalArrangement = Arrangement.spacedBy(ScnuSpace.m),
        ) {
            // 主句卡：整体健康先于明细，是整页唯一的视觉锚点
            AuthStatusSummaryCard(
                pills = AuthStatusUi.pills(
                    states = states,
                    hasCredential = hasCredential,
                    libicState = libicState,
                    libicLabel = AuthStatusUi.libicLabel(
                        libicLoggedIn,
                        libicHasCookie,
                        libicStatus.lastOutcome,
                    ),
                ),
                headline = AuthStatusUi.headline(
                    states = allStates + libicState,
                    hasCredential = hasCredential,
                    refreshing = refreshing,
                ),
                lastVerifiedText = AuthStatusUi.lastVerifiedText(snapshot),
            )

            ScnuGroup(title = "统一认证票据") {
                ScnuRow(
                    title = "票根",
                    summary = AuthStatusUi.casTicketText(
                        hasTgt = snapshot.cas.hasTgt,
                        assumedExpiresAt = snapshot.cas.assumedExpiresAt,
                        lastValidatedAt = snapshot.cas.lastValidatedAt,
                        now = System.currentTimeMillis(),
                    ),
                )
            }

            ScnuGroup(title = "业务系统") {
                systems.forEachIndexed { index, system ->
                    if (index > 0) ScnuDivider()
                    val status = snapshot.systems[system] ?: SystemAuthStatus(system)
                    val state = status.state
                    StatusRow(
                        name = AuthStatusUi.systemName(system),
                        stateLabel = AuthStatusUi.stateLabel(state, hasCredential),
                        statusColor = stateColor(state),
                        actionLabel = "验证",
                        actionDescription = "验证${AuthStatusUi.systemName(system)}",
                        onAction = { onVerifySystem(system) },
                    )
                }
            }

            // 图书馆空间是独立 ic-cookie 会话，但与三个业务系统同一节奏展示
            ScnuGroup(title = "图书馆空间") {
                val canVerify = !libicLoggedIn && libicHasCookie &&
                    libicStatus.lastOutcome != AuthOutcome.DEAD
                val actionLabel: String
                val actionDescription: String
                val onAction: () -> Unit
                when {
                    libicLoggedIn -> {
                        actionLabel = "打开"
                        actionDescription = "打开图书馆空间"
                        onAction = { nav.navigate("libic") }
                    }

                    canVerify -> {
                        actionLabel = if (libicVerifying) "验证中…" else "验证"
                        actionDescription = "验证图书馆空间"
                        onAction = onVerifyLibic
                    }

                    else -> {
                        actionLabel = "去登录"
                        actionDescription = "去登录图书馆空间"
                        onAction = { nav.navigate("libic/login") }
                    }
                }
                StatusRow(
                    name = "图书馆空间",
                    stateLabel = AuthStatusUi.libicLabel(
                        libicLoggedIn,
                        libicHasCookie,
                        libicStatus.lastOutcome,
                    ),
                    statusColor = stateColor(libicState),
                    actionLabel = actionLabel,
                    actionDescription = actionDescription,
                    onAction = onAction,
                    actionEnabled = !(libicVerifying && canVerify),
                )
            }

            if (!CasSession.isPersistentAvailable()) {
                ScnuNotice(
                    "设备安全存储不可用，重启后需重新登录",
                    tone = ScnuNoticeTone.Error,
                )
            }

            Text(
                "二次验证在应用内完成，不保存密码。",
                style = ScnuType.Description,
                color = cs.onSurfaceVariant,
            )

            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ScnuPrimaryButton(
                    text = "刷新状态",
                    onClick = onRefreshAll,
                    enabled = !refreshing,
                    variant = ScnuButtonVariant.Secondary,
                )
                TextAction(
                    text = "登录诊断",
                    onClick = {
                        val report = LibicLoginDiagnostics.build(ctx)
                        clipboard.setText(AnnotatedString(report))
                        // 真机验收用 logcat 取：只读诊断文本同时打一条日志
                        if (BuildConfig.DEBUG) Log.i("LibicDiag", report)
                        Toast.makeText(ctx, "诊断已复制", Toast.LENGTH_SHORT).show()
                    },
                    color = cs.onSurfaceVariant,
                )
                TextAction(
                    text = if (loggingOut) "退出中…" else "退出登录",
                    onClick = onLogout,
                    color = cs.error,
                    enabled = !loggingOut,
                )
            }
        }
    }
}

/* ─────────────────────────── 系统行 ─────────────────────────── */

/**
 * 系统行：6dp 状态圆点 + 系统名 16sp + 状态文字 13sp + 尾部文字动作。
 * 圆点只是颜色的快捷通道，可读结论始终由状态文字承担；行高 56dp。
 */
@Composable
private fun StatusRow(
    name: String,
    stateLabel: String,
    statusColor: Color,
    actionLabel: String,
    actionDescription: String,
    onAction: () -> Unit,
    actionEnabled: Boolean = true,
) {
    val cs = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = ScnuGeometry.RowMinHeight)
            // end 只留 8dp：文字动作自带 8dp 内距，文字右缘落在 16dp 栅格上
            .padding(start = ScnuGeometry.CardInset, end = ScnuSpace.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(SystemDotSize)
                .clip(CircleShape)
                .background(statusColor),
        )
        Spacer(Modifier.width(ScnuSpace.s))
        Text(
            name,
            style = ScnuType.RowTitle,
            color = cs.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(ScnuSpace.xs))
        Text(
            stateLabel,
            style = ScnuType.RowSummary,
            color = statusColor,
            maxLines = 1,
        )
        TextAction(
            text = actionLabel,
            onClick = onAction,
            contentDescription = actionDescription,
            enabled = actionEnabled,
        )
    }
}


/* ─────────────────────────── 文字动作 ─────────────────────────── */

/** 无容器文字动作：48dp 触控区，颜色由调用方决定（Accent / Error）。 */
@Composable
private fun TextAction(
    text: String,
    onClick: () -> Unit,
    color: Color = MaterialTheme.colorScheme.primary,
    contentDescription: String? = null,
    enabled: Boolean = true,
) {
    val dark = CouiTheme.isDark
    val source = remember { MutableInteractionSource() }
    val descModifier = if (contentDescription == null) {
        Modifier
    } else {
        Modifier.semantics { this.contentDescription = contentDescription }
    }
    Box(
        modifier = Modifier
            .heightIn(min = ScnuGeometry.TouchTarget)
            .clip(ScnuGeometry.CapsuleShape)
            .couiButtonFeedback(dark, source, enabled)
            .clickable(
                interactionSource = source,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(horizontal = ScnuSpace.xs)
            .then(descModifier),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            style = ScnuType.RowValue,
            color = if (enabled) color else color.copy(alpha = 0.45f),
            maxLines = 1,
        )
    }
}

/**
 * 复检/探活包一层：CancellationException 必须原样抛出（切页销毁 scope）；
 * 其余异常只记日志——状态由 core 的上报点决定，界面不补写、不猜结论。
 */
private suspend fun refreshQuietly(block: suspend () -> Unit) {
    try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w("AuthStatus", "复检失败: ${e.javaClass.simpleName}: ${e.message}")
    }
}
