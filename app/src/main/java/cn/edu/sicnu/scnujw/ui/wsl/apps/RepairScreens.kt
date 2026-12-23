package cn.edu.sicnu.scnujw.ui.wsl.apps

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import com.itos.coui.scroll.couiVerticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import cn.edu.sicnu.scnujw.core.diag.Diag
import cn.edu.sicnu.scnujw.core.wsl.WslSessionStore
import cn.edu.sicnu.scnujw.core.wsl.repair.RepairClient
import cn.edu.sicnu.scnujw.core.wsl.repair.RepairDetail
import cn.edu.sicnu.scnujw.core.wsl.repair.RepairException
import cn.edu.sicnu.scnujw.core.wsl.repair.RepairOrder
import cn.edu.sicnu.scnujw.core.wsl.repair.RepairStep
import cn.edu.sicnu.scnujw.ui.common.NETWORK_HINT
import cn.edu.sicnu.scnujw.ui.common.RETRY
import cn.edu.sicnu.scnujw.ui.common.ScnuBadge
import cn.edu.sicnu.scnujw.ui.common.ScnuBadgeTone
import cn.edu.sicnu.scnujw.ui.common.ScnuChip
import cn.edu.sicnu.scnujw.ui.common.ScnuDivider
import cn.edu.sicnu.scnujw.ui.common.ScnuGroup
import cn.edu.sicnu.scnujw.ui.common.ScnuNotice
import cn.edu.sicnu.scnujw.ui.common.ScnuNoticeTone
import cn.edu.sicnu.scnujw.ui.common.ScnuPage
import cn.edu.sicnu.scnujw.ui.common.scnuTopInset
import cn.edu.sicnu.scnujw.ui.common.ScnuSectionTitle
import cn.edu.sicnu.scnujw.ui.common.ScnuStateView
import cn.edu.sicnu.scnujw.ui.common.ScnuTopBarAction
import cn.edu.sicnu.scnujw.ui.common.ScnuTopTextAction
import cn.edu.sicnu.scnujw.ui.common.WSL_UNBOUND_HINT
import cn.edu.sicnu.scnujw.ui.theme.ScnuGeometry
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpace
import cn.edu.sicnu.scnujw.ui.theme.ScnuType
import kotlinx.coroutines.launch

/**
 * 报修服务（route `wsl/repair`）：我的报修单列表。
 *
 * 版式：状态 chip → 工单 Group（编号 / 类别 / 楼栋 / 状态 / 更新时间）。
 * 接口 `getstuservicelist` 一次返回全部历史工单（无分页、无筛选），所以状态筛选只能在本地做。
 *
 * 逆向依据：工作区 `scnu-wsl/apps/repair/API.md`。
 */
@Composable
fun RepairScreen(nav: NavController) {
    val ctx = LocalContext.current
    val vm: RepairListViewModel = viewModel()
    LaunchedEffect(Unit) { vm.load(ctx) }
    // 提交成功返回时刷新（新建页 popBackStack 前写 savedStateHandle）
    val refreshFlag by (nav.currentBackStackEntry?.savedStateHandle
        ?.getStateFlow("repair_refresh", false)?.collectAsState() ?: remember { mutableStateOf(false) })
    LaunchedEffect(refreshFlag) {
        if (refreshFlag) {
            nav.currentBackStackEntry?.savedStateHandle?.set("repair_refresh", false)
            // 刚提交的工单状态未知，回到列表时先取消状态筛选，免得新工单被筛掉
            vm.showAll()
            vm.load(ctx, force = true)
        }
    }

    ScnuPage(
        title = "报修",
        subtitle = "我的工单",
        onBack = { nav.navigateUp() },
        actions = {
            ScnuTopBarAction(
                icon = Icons.Filled.Refresh,
                contentDescription = "刷新工单",
                enabled = !vm.loading,
                onClick = { vm.load(ctx, force = true) },
            )
            ScnuTopTextAction(text = "新建", onClick = { nav.navigate("wsl/repair/new") })
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding).padding(top = scnuTopInset())) {
            when {
                vm.loading && vm.orders.isEmpty() -> ScnuStateView(
                    title = "正在读取报修单",
                    loading = true,
                )

                vm.error != null && vm.orders.isEmpty() -> ScnuStateView(
                    title = "报修单读取失败",
                    body = listOfNotNull(vm.error, vm.hint).joinToString("\n"),
                    isError = true,
                    actionLabel = RETRY,
                    onAction = { vm.load(ctx, force = true) },
                )

                vm.orders.isEmpty() -> ScnuStateView(
                    title = "还没有报修记录",
                    body = "提交后会在这里看到处理进度。",
                    actionLabel = "提交报修",
                    onAction = { nav.navigate("wsl/repair/new") },
                )

                else -> RepairList(vm, nav)
            }
        }
    }
}

@Composable
private fun RepairList(vm: RepairListViewModel, nav: NavController) {
    Column(
        Modifier
            .fillMaxSize()
            .couiVerticalScroll(rememberScrollState())
            .padding(horizontal = ScnuGeometry.PageMargin),
    ) {
        Spacer(Modifier.height(ScnuSpace.xs))
        // 刷新失败时保留已上屏的工单，只压一条行内提示
        ScnuNotice(
            text = vm.error?.let { "刷新失败，下面是上次读到的报修单。" },
            tone = ScnuNoticeTone.Warning,
        )
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(ScnuSpace.xs),
        ) {
            vm.statusOptions.forEach { label ->
                ScnuChip(
                    selected = vm.isStatusSelected(label),
                    onClick = { vm.pickStatus(label) },
                    label = label,
                )
            }
        }

        val visible = vm.visibleOrders
        ScnuSectionTitle(title = "工单", count = "${visible.size} 条")
        Spacer(Modifier.height(ScnuSpace.xs))
        if (visible.isEmpty()) {
            ScnuStateView(
                title = "这个状态没有工单",
                body = "切到「全部」看看。",
                actionLabel = "查看全部",
                onAction = { vm.showAll() },
            )
        } else {
            ScnuGroup {
                visible.forEachIndexed { index, order ->
                    if (index > 0) ScnuDivider(startIndent = ScnuGeometry.CardInset)
                    RepairOrderRow(order) {
                        nav.navigate(
                            "wsl/repair/${order.id}?number=${android.net.Uri.encode(order.number)}" +
                                "&status=${android.net.Uri.encode(order.statusLabel)}"
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(ScnuSpace.l))
    }
}

/** 工单行：编号 + 状态徽章 → 类别（+ 维修费）→ 楼栋 / 房间 → 内容一行 → 更新时间 */
@Composable
private fun RepairOrderRow(order: RepairOrder, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Column(
        Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = ScnuGeometry.CardInset, vertical = ScnuSpace.s),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                order.number.ifBlank { "工单 #${order.id}" },
                style = ScnuType.Caption,
                color = cs.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(ScnuSpace.xs))
            ScnuBadge(order.statusLabel, tone = order.badgeTone)
        }
        Spacer(Modifier.height(ScnuSpace.xxs))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                order.typeName.ifBlank { "报修" },
                style = ScnuType.RowTitle,
                color = cs.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (order.fee > 0) {
                Text(
                    "维修费 ¥${fmtMoney(order.fee)}",
                    style = ScnuType.Caption,
                    color = cs.error,
                    maxLines = 1,
                )
            }
        }
        val place = listOf(order.areaName, order.address)
            .filter { it.isNotBlank() }
            .joinToString("  ")
        if (place.isNotBlank()) {
            Spacer(Modifier.height(ScnuSpace.xxs))
            Text(
                place,
                style = ScnuType.RowSummary,
                color = cs.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (order.content.isNotBlank()) {
            Text(
                order.content,
                style = ScnuType.RowSummary,
                color = cs.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (order.updateTime.isNotBlank()) {
            Spacer(Modifier.height(ScnuSpace.xxs))
            Text(
                "更新于 ${order.updateTime}",
                style = ScnuType.Caption,
                color = cs.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}

/* ─────────────────────── 详情 ─────────────────────── */

/**
 * 详情：基本信息 → 现场照片 → 处理进度时间线。
 * 报修内容并入「基本信息」卡底部，避免在照片与时间线之间再插一段长文本。
 */
@Composable
fun RepairDetailScreen(id: Int, number: String, status: String, nav: NavController) {
    val ctx = LocalContext.current
    val vm: RepairDetailViewModel = viewModel()
    LaunchedEffect(id) { vm.load(ctx, id) }

    ScnuPage(
        title = "报修详情",
        subtitle = number.ifBlank { "工单 #$id" },
        onBack = { nav.navigateUp() },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding).padding(top = scnuTopInset())) {
            when {
                vm.loading && vm.detail == null -> ScnuStateView(
                    title = "正在读取详情",
                    loading = true,
                )

                vm.error != null && vm.detail == null -> ScnuStateView(
                    title = "详情读取失败",
                    body = vm.error,
                    isError = true,
                    actionLabel = RETRY,
                    onAction = { vm.load(ctx, id, force = true) },
                )

                vm.detail == null -> ScnuStateView(title = "没有详情数据")

                else -> RepairDetailContent(
                    detail = vm.detail!!,
                    status = status,
                    notice = vm.error?.let { "刷新失败，下面是上次读到的详情。" },
                )
            }
        }
    }
}

@Composable
private fun RepairDetailContent(detail: RepairDetail, status: String, notice: String?) {
    val cs = MaterialTheme.colorScheme
    Column(
        Modifier
            .fillMaxSize()
            .couiVerticalScroll(rememberScrollState())
            .padding(horizontal = ScnuGeometry.PageMargin),
    ) {
        Spacer(Modifier.height(ScnuSpace.xs))
        ScnuNotice(text = notice, tone = ScnuNoticeTone.Warning)

        Spacer(Modifier.height(ScnuSpace.m))
        ScnuGroup(
            title = "基本信息",
            headerAction = {
                ScnuBadge(
                    text = if (detail.closed) "已关闭" else status.ifBlank { "处理中" },
                    tone = if (detail.closed) ScnuBadgeTone.Neutral else ScnuBadgeTone.Accent,
                )
            },
        ) {
            InfoRow("类别", detail.typeName)
            ScnuDivider(startIndent = ScnuGeometry.CardInset)
            InfoRow(
                "位置",
                listOf(detail.areaName, detail.address).filter { it.isNotBlank() }.joinToString("  "),
            )
            ScnuDivider(startIndent = ScnuGeometry.CardInset)
            InfoRow("报修人", detail.reporter)
            ScnuDivider(startIndent = ScnuGeometry.CardInset)
            InfoRow("提交时间", detail.createTime)
            if (detail.fee > 0) {
                ScnuDivider(startIndent = ScnuGeometry.CardInset)
                InfoRow("维修费", "¥${fmtMoney(detail.fee)}")
            }
            if (detail.content.isNotBlank()) {
                ScnuDivider(startIndent = ScnuGeometry.CardInset)
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = ScnuGeometry.CardInset, vertical = ScnuSpace.s),
                ) {
                    Text(
                        "报修内容",
                        style = ScnuType.Caption,
                        color = cs.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(ScnuSpace.xxs))
                    Text(
                        detail.content,
                        style = ScnuType.Body,
                        color = cs.onSurface,
                    )
                }
            }
        }

        if (detail.images.isNotEmpty()) {
            Spacer(Modifier.height(ScnuSpace.m))
            ScnuSectionTitle(title = "现场照片", count = "${detail.images.size} 张")
            Spacer(Modifier.height(ScnuSpace.xs))
            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(ScnuSpace.xs),
            ) {
                detail.images.forEach { img -> RemoteThumb(img.url, size = 72.dp) }
            }
        }

        if (detail.steps.isNotEmpty()) {
            Spacer(Modifier.height(ScnuSpace.m))
            ScnuSectionTitle(title = "处理进度", count = "${detail.steps.size} 条")
            Spacer(Modifier.height(ScnuSpace.xs))
            ScnuGroup {
                detail.steps.forEachIndexed { index, step ->
                    StepTimelineRow(
                        step = step,
                        isFirst = index == 0,
                        isLast = index == detail.steps.lastIndex,
                    )
                }
            }
        }

        if (detail.rated) {
            Spacer(Modifier.height(ScnuSpace.xs))
            Text(
                "已评价",
                style = ScnuType.Caption,
                color = cs.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(ScnuSpace.l))
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = ScnuGeometry.CardInset, vertical = ScnuSpace.s),
    ) {
        Text(
            label,
            style = ScnuType.Caption,
            color = cs.onSurfaceVariant,
            modifier = Modifier.width(76.dp),
        )
        Text(
            value.ifBlank { "—" },
            style = ScnuType.Body,
            color = cs.onSurface,
            modifier = Modifier.weight(1f),
        )
    }
}

/**
 * 时间线：左侧圆点 + 竖线（首节点用主色实心点），右侧节点名 / 时间 / 说明 / 处理人。
 * Row 取 IntrinsicSize.Min，竖线才能跟着右侧文本高度伸缩。
 */
@Composable
private fun StepTimelineRow(step: RepairStep, isFirst: Boolean, isLast: Boolean) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .padding(horizontal = ScnuGeometry.CardInset),
    ) {
        Column(
            Modifier
                .width(16.dp)
                .fillMaxHeight(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(ScnuSpace.m))
            Box(
                Modifier
                    .size(if (isFirst) 10.dp else 8.dp)
                    .clip(CircleShape)
                    .background(if (isFirst) cs.primary else cs.outline),
            )
            if (!isLast) {
                Spacer(Modifier.height(ScnuSpace.xs))
                Box(
                    Modifier
                        .width(1.dp)
                        .weight(1f)
                        .background(cs.outline),
                )
            }
        }
        Column(
            Modifier
                .weight(1f)
                .padding(
                    start = ScnuSpace.s,
                    top = ScnuSpace.m,
                    bottom = ScnuSpace.m,
                ),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    step.name.ifBlank { "处理节点" },
                    style = ScnuType.RowTitle,
                    color = cs.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (step.time.isNotBlank()) {
                    Spacer(Modifier.width(ScnuSpace.xs))
                    Text(
                        step.time,
                        style = ScnuType.Caption,
                        color = cs.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
            if (step.content.isNotBlank()) {
                Spacer(Modifier.height(ScnuSpace.xxs))
                Text(
                    step.content,
                    style = ScnuType.RowSummary,
                    color = cs.onSurfaceVariant,
                )
            }
            if (step.operator.isNotBlank()) {
                Spacer(Modifier.height(ScnuSpace.xxs))
                Text(
                    step.operator,
                    style = ScnuType.Caption,
                    color = cs.onSurfaceVariant,
                )
            }
        }
    }
}

/* ─────────────────────── 共用小工具 ─────────────────────── */

/** 列表与详情共用的状态文案：已关闭优先，其次服务端描述 */
private val RepairOrder.statusLabel: String
    get() = if (closed) "已关闭" else statusDesc.ifBlank { "处理中" }

private val RepairOrder.badgeTone: ScnuBadgeTone
    get() = if (closed) ScnuBadgeTone.Neutral else ScnuBadgeTone.Accent

/** 金额：整数不带小数（¥30），有零头保留两位（¥12.50） */
internal fun fmtMoney(v: Double): String =
    if (v % 1.0 == 0.0) "%.0f".format(v) else "%.2f".format(v)

/* ─────────────────────── VM ─────────────────────── */

class RepairListViewModel : ViewModel() {
    var orders by mutableStateOf<List<RepairOrder>>(emptyList())
        private set
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var hint by mutableStateOf<String?>(null)
        private set

    /** "" = 全部；其余是 [RepairOrder.statusLabel] 的精确值 */
    var statusFilter by mutableStateOf("")
        private set

    private var started = false

    /** 状态 chip：全部 + 当前数据里出现过的状态（服务端不支持筛选，只能本地过滤） */
    val statusOptions: List<String>
        get() = buildList {
            add(ALL_STATUS)
            orders.forEach { order ->
                val label = order.statusLabel
                if (label !in this) add(label)
            }
        }

    val visibleOrders: List<RepairOrder>
        get() = if (statusFilter.isBlank() || statusFilter == ALL_STATUS) {
            orders
        } else {
            orders.filter { it.statusLabel == statusFilter }
        }

    fun isStatusSelected(label: String): Boolean =
        if (label == ALL_STATUS) statusFilter.isBlank() || statusFilter == ALL_STATUS
        else statusFilter == label

    fun pickStatus(label: String) {
        statusFilter = if (label == ALL_STATUS) "" else label
    }

    /** 取消状态筛选（提交成功返回时用，避免新工单落在被筛掉的状态里） */
    fun showAll() {
        statusFilter = ""
    }

    fun load(ctx: Context, force: Boolean = false) {
        if (loading) return
        if (started && !force) return
        started = true
        val session = WslSessionStore.load(ctx)
        if (session == null) {
            error = WSL_UNBOUND_HINT
            hint = "回到「川师微生活」页点「重新检测」。"
            return
        }
        loading = true
        error = null
        hint = null
        viewModelScope.launch {
            runCatching {
                val user = RepairClient.login(session.tenantCode, session.userCode)
                RepairClient.orders(session.userCode, user.userId)
            }.onSuccess { orders = it }
                .onFailure { e ->
                    error = when (e) {
                        is RepairException -> e.message
                        else -> "读取失败，请重试"
                    }
                    // 诊断：异常类名不再进用户文案，改写本地诊断记录，随「发送诊断」导出
                    if (e !is RepairException) {
                        Diag.recordEvent("net", "报修列表读取失败：${e.javaClass.simpleName}: ${e.message}")
                    }
                    hint = if (e is RepairException && e.needReauth) {
                        "需要在微信里打开一次「川师微生活 → 报修服务」完成注册/认证。"
                    } else {
                        NETWORK_HINT
                    }
                }
            loading = false
        }
    }

    private companion object {
        const val ALL_STATUS = "全部"
    }
}

class RepairDetailViewModel : ViewModel() {
    var detail by mutableStateOf<RepairDetail?>(null)
        private set
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    private var started = false

    fun load(ctx: Context, id: Int, force: Boolean = false) {
        if (loading) return
        if (started && !force) return
        started = true
        val session = WslSessionStore.load(ctx)
        if (session == null) {
            error = WSL_UNBOUND_HINT
            return
        }
        loading = true
        error = null
        viewModelScope.launch {
            runCatching {
                val user = RepairClient.login(session.tenantCode, session.userCode)
                RepairClient.detail(session.userCode, user.userId, id)
            }.onSuccess { detail = it }
                .onFailure { e ->
                    error = "读取失败，请重试"
                    // 诊断：原始异常信息不再进用户文案，改写本地诊断记录，随「发送诊断」导出
                    Diag.recordEvent("net", "报修详情读取失败：${e.javaClass.simpleName}: ${e.message}")
                }
            loading = false
        }
    }
}
