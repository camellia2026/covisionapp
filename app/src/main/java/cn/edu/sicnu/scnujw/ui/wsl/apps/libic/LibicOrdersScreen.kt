package cn.edu.sicnu.scnujw.ui.wsl.apps.libic

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import cn.edu.sicnu.scnujw.core.wsl.libic.LibicClient
import cn.edu.sicnu.scnujw.core.wsl.libic.LibicException
import cn.edu.sicnu.scnujw.core.wsl.libic.LibicSession
import cn.edu.sicnu.scnujw.core.wsl.libic.ResvStatus
import cn.edu.sicnu.scnujw.core.wsl.libic.resvStatusLabel
import cn.edu.sicnu.scnujw.ui.common.CANCEL
import cn.edu.sicnu.scnujw.ui.common.ScnuBadge
import cn.edu.sicnu.scnujw.ui.common.ScnuBadgeTone
import cn.edu.sicnu.scnujw.ui.common.ScnuButtonVariant
import cn.edu.sicnu.scnujw.ui.common.ScnuChip
import cn.edu.sicnu.scnujw.ui.common.ScnuDialog
import cn.edu.sicnu.scnujw.ui.common.ScnuDivider
import cn.edu.sicnu.scnujw.ui.common.ScnuFreshness
import cn.edu.sicnu.scnujw.ui.common.ScnuFreshnessPill
import cn.edu.sicnu.scnujw.ui.common.ScnuGroup
import cn.edu.sicnu.scnujw.ui.common.ScnuNotice
import cn.edu.sicnu.scnujw.ui.common.ScnuNoticeTone
import cn.edu.sicnu.scnujw.ui.common.ScnuPage
import cn.edu.sicnu.scnujw.ui.common.scnuTopInset
import cn.edu.sicnu.scnujw.ui.common.ScnuPrimaryButton
import cn.edu.sicnu.scnujw.ui.common.ScnuSectionTitle
import cn.edu.sicnu.scnujw.ui.common.ScnuStateView
import cn.edu.sicnu.scnujw.ui.common.ScnuTopTextAction
import cn.edu.sicnu.scnujw.ui.theme.ScnuGeometry
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpace
import cn.edu.sicnu.scnujw.ui.theme.ScnuType
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * 「我的预约」页（libic，route `libic` 内的二级页面）。
 *
 * 数据来源：`GET /reserve/resvInfo?needStatus=8454&unneedStatus=128&beginDate&endDate`
 * （服务端按登录态过滤，返回的只有本人记录，一请求拿全）。
 * 注意 `/reserve/resvInfo` 只吃这四个参数，加 `uuid`/`resvId` 会 500；
 * 单条详情没有独立接口，详情字段都在列表项里（`resvDevInfoList` 嵌套设备信息）。
 *
 * 首屏顺序按 `PAGE_LAYOUTS.md §6.3`：范围 chip → 短规则 +「详情」→ 违约卡 →
 * 进行中/历史分组 → 行内展开 → 取消。取消规则不再常驻三行；完整原文折在「详情」里，
 * 二次确认里仍原样展示 `LIBIC_CANCEL_RULE`。
 *
 * 取消是写操作且不可撤销：点「取消」先弹二次确认，确认文案带上官方取消规则。
 */
@Composable
fun LibicOrdersScreen(
    onBack: () -> Unit,
    onNeedLogin: () -> Unit,
) {
    val vm: LibicOrdersViewModel = viewModel()
    LaunchedEffect(Unit) { vm.onEnter() }
    LaunchedEffect(vm.authRequired) { if (vm.authRequired) onNeedLogin() }

    // 规则折叠态跟着页面走：用户展开看一次后，同一页面内保持展开
    var ruleExpanded by rememberSaveable { mutableStateOf(false) }
    var pendingCancel by remember { mutableStateOf<LibicMyReservation?>(null) }

    ScnuPage(
        title = "我的预约",
        wideMaxWidth = 1000.dp,
        subtitle = "预约与违约记录",
        onBack = onBack,
        actions = {
            ScnuTopTextAction(
                text = if (vm.loading) "刷新中" else "刷新",
                onClick = { vm.load(force = true) },
                enabled = !vm.loading && !vm.actionBusy,
            )
        },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(
                start = ScnuGeometry.PageMargin,
                end = ScnuGeometry.PageMargin,
                top = scnuTopInset() + ScnuSpace.xs,
                bottom = ScnuSpace.xl,
            ),
            verticalArrangement = Arrangement.spacedBy(ScnuSpace.m),
        ) {
            // 查询范围：历史记录走同一个 /reserve/resvInfo，只是把 beginDate 往前挪
            item(key = "range") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ScnuChip(
                        selected = vm.rangeDays == 1,
                        onClick = { vm.setRange(1) },
                        label = "今天",
                        enabled = !vm.loading,
                    )
                    Spacer(Modifier.width(ScnuSpace.xs))
                    ScnuChip(
                        selected = vm.rangeDays == 7,
                        onClick = { vm.setRange(7) },
                        label = "近 7 天",
                        enabled = !vm.loading,
                    )
                    Spacer(Modifier.width(ScnuSpace.xs))
                    ScnuChip(
                        selected = vm.rangeDays == 30,
                        onClick = { vm.setRange(30) },
                        label = "近 30 天",
                        enabled = !vm.loading,
                    )
                    if (vm.loading && vm.orders.isNotEmpty()) {
                        Spacer(Modifier.weight(1f))
                        ScnuFreshnessPill(
                            freshness = ScnuFreshness.Live,
                            refreshing = true,
                        )
                    }
                }
            }

            // 短规则 +「详情」：一句话讲清取消口径，完整原文按需展开
            item(key = "cancel-rule") {
                CancelRuleNotice(
                    expanded = ruleExpanded,
                    onToggle = { ruleExpanded = !ruleExpanded },
                )
            }

            vm.actionMessage?.let { message ->
                item(key = "action-message") { ScnuNotice(message, tone = ScnuNoticeTone.Info) }
            }
            vm.actionError?.let { message ->
                item(key = "action-error") { ScnuNotice(message, tone = ScnuNoticeTone.Error) }
            }
            // 刷新失败但已有上屏数据：保留列表 + 行内提示，不整页退回错误面板
            val inlineError = vm.error
            if (inlineError != null && vm.orders.isNotEmpty()) {
                item(key = "load-error") { ScnuNotice(inlineError, tone = ScnuNoticeTone.Error) }
            }

            // 违约卡：读取失败时 vm.credits 为空，整卡隐藏，不影响预约列表
            if (vm.credits.isNotEmpty()) {
                item(key = "credits") { CreditCard(vm.credits) }
            }

            when {
                vm.loading && vm.orders.isEmpty() -> item(key = "state") {
                    ScnuStateView(
                        title = "正在读取我的预约",
                        loading = true,
                    )
                }

                vm.error != null && vm.orders.isEmpty() -> item(key = "state") {
                    ScnuStateView(
                        title = "预约读取失败",
                        body = vm.error,
                        isError = true,
                        actionLabel = "重试",
                        onAction = { vm.load(force = true) },
                    )
                }

                vm.orders.isEmpty() -> item(key = "state") {
                    ScnuStateView(
                        title = if (vm.rangeDays <= 1) "今天没有查到预约" else "近 ${vm.rangeDays} 天没有查到预约",
                        body = "更早的记录可在网页版查看。",
                        actionLabel = "刷新",
                        onAction = { vm.load(force = true) },
                    )
                }

                else -> {
                    val (ongoing, history) = splitOrders(vm.orders)
                    if (ongoing.isNotEmpty()) {
                        item(key = "ongoing") {
                            Column {
                                ScnuSectionTitle("进行中", count = "${ongoing.size} 条")
                                Spacer(Modifier.height(ScnuSpace.xs))
                                ScnuGroup {
                                    ongoing.forEachIndexed { index, item ->
                                        if (index > 0) ScnuDivider()
                                        OrderRow(
                                            item = item,
                                            enabled = !vm.actionBusy,
                                            vm = vm,
                                            onCancel = { pendingCancel = item },
                                        )
                                    }
                                }
                            }
                        }
                    }
                    if (history.isNotEmpty()) {
                        item(key = "history") {
                            Column {
                                ScnuSectionTitle("历史", count = "${history.size} 条")
                                Spacer(Modifier.height(ScnuSpace.xs))
                                ScnuGroup {
                                    history.forEachIndexed { index, item ->
                                        if (index > 0) ScnuDivider()
                                        OrderRow(
                                            item = item,
                                            enabled = !vm.actionBusy,
                                            vm = vm,
                                            onCancel = { pendingCancel = item },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    pendingCancel?.let { item ->
        ScnuDialog(
            visible = true,
            onDismissRequest = { pendingCancel = null },
            title = "取消预约",
            message = null,
            confirmText = "确认取消",
            onConfirm = {
                pendingCancel = null
                vm.cancel(item)
            },
            destructive = true,
            dismissText = CANCEL,
            content = {
                Text(
                    item.deviceName.ifBlank { "座位 ${item.resvId}" },
                    style = ScnuType.RowTitle,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    buildString {
                        append(item.roomName)
                        append(" · ")
                        append(shortDateTime(item.startTime))
                        append("-")
                        append(shortTime(item.endTime))
                    },
                    style = ScnuType.Description,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(ScnuSpace.m))
                Text(
                    LIBIC_CANCEL_RULE,
                    style = ScnuType.Body,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            },
        )
    }
}

/** 折叠态的短规则：一行讲清能不能退。完整原文（[LIBIC_CANCEL_RULE]）点「详情」展开。 */
internal const val LIBIC_CANCEL_RULE_SHORT = "当天预约需签到后才能取消，次日 8:00 前可在线取消。"

/** 展开后的补充口径：服务端对「删除限制」的实际含义（§3.22）。 */
private const val LIBIC_CANCEL_LIMIT_NOTE = "同一账号 1 天内只能在线取消 1 条；被拒绝时以服务端返回的原因为准。"

/**
 * 取消规则折叠行：短规则单行省略 +「详情 / 收起」。
 *
 * 视觉沿用 Warning 提示的底色；这里不是异常，只是常驻规则；展开后显示官方原文，
 * 避免用户在点「取消」之前不知道限制。
 */
@Composable
private fun CancelRuleNotice(expanded: Boolean, onToggle: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Column {
        ScnuNotice(
            text = LIBIC_CANCEL_RULE_SHORT,
            tone = ScnuNoticeTone.Warning,
            action = {
                ScnuPrimaryButton(
                    text = if (expanded) "收起" else "详情",
                    onClick = onToggle,
                    variant = ScnuButtonVariant.Text,
                )
            },
        )
        if (expanded) {
            Spacer(Modifier.height(ScnuSpace.xs))
            Text(
                LIBIC_CANCEL_RULE,
                style = ScnuType.Description,
                color = cs.onSurface,
            )
            Spacer(Modifier.height(ScnuSpace.xxs))
            Text(
                LIBIC_CANCEL_LIMIT_NOTE,
                style = ScnuType.Description,
                color = cs.onSurfaceVariant,
            )
        }
    }
}

/**
 * 拆成「进行中 / 历史」两组。
 *
 * 已结束 / 已签退 / 违约 / 被举报，或结束时间已过，都算历史；其余（含今天尚未开始的预约）
 * 算进行中。历史按时间倒序（最近的在上面），进行中按开始时间正序。
 */
private fun splitOrders(
    orders: List<LibicMyReservation>,
): Pair<List<LibicMyReservation>, List<LibicMyReservation>> {
    val now = LocalDateTime.now()
    val ongoing = ArrayList<LibicMyReservation>(orders.size)
    val history = ArrayList<LibicMyReservation>(orders.size)
    orders.forEach { if (isHistory(it, now)) history += it else ongoing += it }
    return ongoing.sortedBy { it.startTime } to history.sortedByDescending { it.startTime }
}

private val RESV_TIME_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.CHINA)

private fun isHistory(item: LibicMyReservation, now: LocalDateTime): Boolean {
    val closedBits = ResvStatus.FINISHED or ResvStatus.CHECKED_OUT or
        ResvStatus.VIOLATION or ResvStatus.REPORTED
    if (item.resvStatus and closedBits != 0) return true
    // 服务端时间是 `yyyy-MM-dd HH:mm:ss`；只取到分钟解析，失败就当还没结束（不是历史）
    val end = parseResvTime(item.endTime) ?: return false
    return end.isBefore(now)
}

private fun parseResvTime(value: String): LocalDateTime? {
    val text = value.trim()
    if (text.length < 16) return null
    return runCatching { LocalDateTime.parse(text.substring(0, 16), RESV_TIME_FORMAT) }.getOrNull()
}

@Composable
private fun OrderRow(
    item: LibicMyReservation,
    enabled: Boolean,
    vm: LibicOrdersViewModel,
    onCancel: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val status = item.resvStatus
    var expanded by rememberSaveable(item.resvId) { mutableStateOf(false) }
    val operate = vm.operates[item.resvId]
    LaunchedEffect(expanded, item.resvId) { if (expanded) vm.loadOperates(item.resvId) }
    val title = listOf(item.deviceName, item.roomName)
        .filter { it.isNotBlank() }
        .joinToString(" · ")
        .ifBlank { "座位 ${item.resvId}" }
    val time = buildString {
        append(shortDateTime(item.startTime))
        append(" - ")
        append(shortTime(item.endTime))
    }

    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(role = Role.Button) { expanded = !expanded }
                .padding(horizontal = ScnuGeometry.CardInset, vertical = ScnuSpace.s),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    title,
                    style = ScnuType.RowTitle,
                    color = cs.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (item.labName.isNotBlank()) {
                    Text(
                        item.labName,
                        style = ScnuType.Description,
                        color = cs.onSurfaceVariant,
                    )
                }
                Text(
                    time,
                    style = ScnuType.RowSummary,
                    color = cs.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(ScnuSpace.xs))
            ScnuBadge(
                text = status.resvStatusLabel().ifBlank { "未知状态" },
                tone = statusTone(status),
            )
            Spacer(Modifier.width(ScnuSpace.xxs))
            Icon(
                if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                contentDescription = if (expanded) "收起" else "展开",
                tint = cs.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        }

        if (expanded) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(
                        start = ScnuGeometry.CardInset,
                        end = ScnuGeometry.CardInset,
                        bottom = ScnuSpace.s,
                    ),
            ) {
                ScnuDivider(startIndent = 0.dp)
                Spacer(Modifier.height(ScnuSpace.xs))
                DetailLine("预约号", item.resvId.toString())
                if (item.kindName.isNotBlank()) DetailLine("座位类型", item.kindName)
                if (item.roomName.isNotBlank()) {
                    DetailLine(
                        "房间",
                        listOfNotNull(item.labName.takeIf { it.isNotBlank() }, item.roomName).joinToString(" / "),
                    )
                }
                DetailLine("开始", item.startTime.ifBlank { "-" })
                DetailLine("结束", item.endTime.ifBlank { "-" })
                DetailLine("状态码", "${status} · ${status.resvStatusLabel().ifBlank { "未知" }}")
                item.checkTime?.let { DetailLine("下单时间", it) }
                item.latestCheckInTime?.let { DetailLine("最晚签到", it) }
                item.tempLeaveEndTime?.let { DetailLine("暂离截止", it) }
                if (item.memo.isNotBlank()) DetailLine("备注", item.memo)

                Spacer(Modifier.height(ScnuSpace.xs))
                ScnuDivider(startIndent = 0.dp)
                Text(
                    "操作流水",
                    style = ScnuType.Description,
                    color = cs.onSurfaceVariant,
                    modifier = Modifier.padding(top = ScnuSpace.xs, bottom = ScnuSpace.xxs),
                )
                when {
                    operate == null -> Text(
                        "正在读取…",
                        style = ScnuType.Description,
                        color = cs.onSurfaceVariant,
                    )
                    operate.isEmpty() -> Text(
                        "没有操作记录",
                        style = ScnuType.Description,
                        color = cs.onSurfaceVariant,
                    )
                    else -> operate.forEach { op ->
                        DetailLine(operateKindLabel(op.kind), formatEpochMillis(op.createdAt))
                    }
                }

                if (canCancelReservation(status)) {
                    Spacer(Modifier.height(ScnuSpace.xs))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        ScnuPrimaryButton(
                            text = "取消预约",
                            onClick = onCancel,
                            enabled = enabled,
                            variant = ScnuButtonVariant.Destructive,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CreditCard(records: List<cn.edu.sicnu.scnujw.core.wsl.libic.CreditRecord>) {
    val cs = MaterialTheme.colorScheme
    Column(
        Modifier
            .fillMaxWidth()
            .clip(ScnuGeometry.CardShape)
            .background(cs.errorContainer)
            .padding(ScnuGeometry.CardInset),
    ) {
        Text(
            "违约记录 ${records.size} 条",
            style = ScnuType.RowTitle,
            color = cs.error,
        )
        Spacer(Modifier.height(ScnuSpace.xs))
        records.take(5).forEach { r ->
            Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(
                        listOf(r.deviceName.ifBlank { "座位" }, r.kindName.ifBlank { "扣分" }).joinToString(" · "),
                        style = ScnuType.RowSummary,
                        color = cs.onSurface,
                    )
                    Text(
                        formatEpochMillis(r.createdAt),
                        style = ScnuType.Description,
                        color = cs.onSurfaceVariant,
                    )
                }
                Text(
                    if (r.score <= 0) "${r.score}" else "-${r.score}",
                    style = ScnuType.RowSummary,
                    color = cs.error,
                )
            }
        }
    }
}

/** `/reserve/operate/rec.kind` 的语义（实测 1/2/32/128）。 */
private fun operateKindLabel(kind: Int): String = when (kind) {
    1 -> "提交预约"
    2 -> "预约生效"
    32 -> "迟到签到"
    128 -> "结束"
    else -> "操作 $kind"
}

private fun formatEpochMillis(millis: Long): String =
    if (millis <= 0L) "-"
    else java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.CHINA).format(java.util.Date(millis))

@Composable
private fun DetailLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Text(
            label,
            style = ScnuType.Description,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(80.dp),
        )
        Text(
            value,
            style = ScnuType.RowSummary,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

/** 状态徽章配色：违约红、已结束弱化、进行中的预约用强调色。 */
private fun statusTone(status: Int): ScnuBadgeTone = when {
    status and ResvStatus.VIOLATION != 0 -> ScnuBadgeTone.Error
    status and (ResvStatus.FINISHED or ResvStatus.CHECKED_OUT) != 0 -> ScnuBadgeTone.Muted
    else -> ScnuBadgeTone.Accent
}

class LibicOrdersViewModel : ViewModel() {
    var orders by mutableStateOf<List<LibicMyReservation>>(emptyList())
        private set

    /** 查询范围：1=今天，7=近 7 天，30=近 30 天（服务端 resvInfo 支持任意历史区间）。 */
    var rangeDays by mutableStateOf(7)
        private set

    /** 每条预约的操作流水（`/reserve/operate/rec`），展开时按需拉。 */
    var operates by mutableStateOf<Map<Long, List<cn.edu.sicnu.scnujw.core.wsl.libic.OperateRecord>>>(emptyMap())
        private set

    /** 违约/扣分记录（`/creditRec/getOwn`）。 */
    var credits by mutableStateOf<List<cn.edu.sicnu.scnujw.core.wsl.libic.CreditRecord>>(emptyList())
        private set
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    var actionBusy by mutableStateOf(false)
        private set
    var actionMessage by mutableStateOf<String?>(null)
        private set
    var actionError by mutableStateOf<String?>(null)
        private set

    /** 登录态失效：宿主切到登录页。 */
    var authRequired by mutableStateOf(false)
        private set

    private var started = false

    /** 每次进入页面：未登录先恢复；从登录页回来则强制重拉。 */
    fun onEnter() {
        if (!LibicSession.isLoggedIn) {
            authRequired = true
            return
        }
        authRequired = false
        load(force = started)
    }

    fun load(force: Boolean = false) {
        if (loading) return
        if (started && !force) return
        started = true
        loading = true
        error = null
        viewModelScope.launch {
            if (!LibicSession.isLoggedIn) {
                runCatching { LibicClient.restoreSession() }
            }
            if (!LibicSession.isLoggedIn) {
                authRequired = true
                loading = false
                return@launch
            }
            runCatching { loadOrders() }
                .onSuccess { orders = it }
                .onFailure { error = handleFailure(it) }
            runCatching { LibicClient.creditRecords() }
                .onSuccess { credits = it }
                .onFailure { /* 违约记录失败不影响预约列表 */ }
            loading = false
        }
    }

    /**
     * 直接查「我的预约」：`/reserve/resvInfo`（服务端按登录态过滤，一请求拿全）。
     *
     * 旧实现是把全部房间 id 逗号拼接后查 `/reserve`，服务端对多 id 直接回
     * `1 请求参数错误`（实测 2 个 id 就报），与"预约次数超限"无关。
     * 时间窗由 [rangeDays] 决定（1/7/30 天），历史区间也能查。
     */
    private suspend fun loadOrders(): List<LibicMyReservation> {
        val today = LocalDate.now()
        return LibicClient.myReservations(
            beginDate = today.minusDays((rangeDays - 1).toLong()).toString(),
            endDate = today.toString(),
        ).map { r ->
            LibicMyReservation(
                resvId = r.resvId,
                uuid = r.uuid,
                deviceName = r.deviceName,
                roomName = r.roomName,
                labName = r.labName,
                kindName = r.kindName,
                startTime = r.startTime,
                endTime = r.endTime,
                resvStatus = r.resvStatus,
                checkTime = r.checkTime,
                latestCheckInTime = r.latestCheckInTime,
                tempLeaveEndTime = r.tempLeaveEndTime,
                memo = r.memo,
            )
        }.sortedBy { it.startTime }
    }

    fun loadOperates(resvId: Long) {
        if (operates.containsKey(resvId)) return
        viewModelScope.launch {
            runCatching { LibicClient.operateRecords(resvId = resvId) }
                .onSuccess { operates = operates + (resvId to it) }
                .onFailure { operates = operates + (resvId to emptyList()) }
        }
    }

    fun setRange(days: Int) {
        if (days == rangeDays || loading) return
        rangeDays = days
        load(force = true)
    }

    fun cancel(item: LibicMyReservation) {
        if (actionBusy) return
        actionBusy = true
        actionError = null
        actionMessage = null
        viewModelScope.launch {
            runCatching { LibicClient.cancelReserve(item.resvId, item.uuid) }
                .onSuccess {
                    orders = orders.filterNot { it.resvId == item.resvId }
                    actionMessage = "已取消：${item.deviceName}"
                }
                .onFailure {
                    val detail = handleFailure(it)
                    actionError = if (detail.contains("删除限制")) {
                        "取消失败：$detail（服务端限制 1 天内只能取消 1 条；可到馆刷卡/扫码签到后再取消，或联系图书馆）"
                    } else {
                        "取消失败：$detail"
                    }
                }
            actionBusy = false
        }
    }

    private fun handleFailure(e: Throwable): String {
        if (e is LibicException && e.needReauth) {
            // 会话失效：清掉旧账号的列表，登录回来后重新拉
            authRequired = true
            orders = emptyList()
        }
        return libicErrorText(e)
    }
}
