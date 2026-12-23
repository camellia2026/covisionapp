package cn.edu.sicnu.scnujw.ui.wsl.apps

import android.content.Context
import android.util.Log
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import cn.edu.sicnu.scnujw.core.wsl.WslSession
import cn.edu.sicnu.scnujw.core.wsl.WslSessionStore
import cn.edu.sicnu.scnujw.core.wsl.electricity.ElectricityAccount
import cn.edu.sicnu.scnujw.core.wsl.electricity.ElectricityBalanceStore
import cn.edu.sicnu.scnujw.core.wsl.electricity.ElectricityBillEntry
import cn.edu.sicnu.scnujw.core.wsl.electricity.ElectricityCache
import cn.edu.sicnu.scnujw.core.wsl.electricity.PreviewBill
import cn.edu.sicnu.scnujw.core.wsl.electricity.ElectricityClient
import cn.edu.sicnu.scnujw.core.wsl.electricity.ElectricityException
import cn.edu.sicnu.scnujw.core.wsl.electricity.ElectricityMeter
import cn.edu.sicnu.scnujw.core.wsl.electricity.ElectricityUser
import cn.edu.sicnu.scnujw.ui.common.NETWORK_HINT
import cn.edu.sicnu.scnujw.ui.common.RETRY
import cn.edu.sicnu.scnujw.ui.common.ScnuButtonVariant
import cn.edu.sicnu.scnujw.ui.common.ScnuChip
import cn.edu.sicnu.scnujw.ui.common.ScnuDivider
import cn.edu.sicnu.scnujw.ui.common.ScnuGroup
import cn.edu.sicnu.scnujw.ui.common.ScnuInkPanel
import cn.edu.sicnu.scnujw.ui.common.ScnuNotice
import cn.edu.sicnu.scnujw.ui.common.ScnuNoticeTone
import cn.edu.sicnu.scnujw.ui.common.ScnuPage
import cn.edu.sicnu.scnujw.ui.common.scnuTopInset
import cn.edu.sicnu.scnujw.ui.common.ScnuPrimaryButton
import cn.edu.sicnu.scnujw.ui.common.ScnuRow
import cn.edu.sicnu.scnujw.ui.common.ScnuStateView
import cn.edu.sicnu.scnujw.ui.common.ScnuTopBarAction
import cn.edu.sicnu.scnujw.ui.theme.ScnuGeometry
import cn.edu.sicnu.scnujw.ui.theme.ScnuInk
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpace
import cn.edu.sicnu.scnujw.ui.theme.ScnuType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId

/** 金额显示：接口给的是字符串（`"55.19"` / `"0.000"`），空值统一「—」，不加猜测量级。 */
internal fun money(raw: String): String {
    val v = raw.trim()
    return if (v.isBlank()) "—" else if (v.startsWith("¥")) v else "¥$v"
}

/** 一条账单 + 它属于消费还是充值：首屏「最近 3 条」要混排两种，所以来源跟着条目走。 */

/** 首屏更新时间：只显示到分钟，避免露出秒造成「每帧都在变」的错觉。 */
private fun updateLabel(ts: Long): String {
    if (ts <= 0L) return ""
    val t = Instant.ofEpochMilli(ts).atZone(ZoneId.systemDefault())
    return "更新 %02d-%02d %02d:%02d".format(t.monthValue, t.dayOfMonth, t.hour, t.minute)
}

/**
 * 智能用电（原生页，route `wsl/electricity`）。
 *
 * 首屏顺序（设计文档 §7.9）：账户 chip → 余额墨面（余额/表数/更新时间）→
 * 用能设备 Group → 最近 3 条账单 Group（含「全部账单」行）。**没有充值入口**，余额与账单只读。
 *
 * 数据来自能慧通开放接口：`getUserInfo`（openid → userId/applyId）→ `getAccountInfo`
 * （一次给齐余额总计、设备数、每块表的房间/抄表时间/余额）；账单走 `getUseLog` +
 * `getRechargeLog`。逆向依据：工作区 `scnu-wsl/apps/electricity/API.md`。
 *
 * 缓存先上：磁盘快照按微生活 `userCode`（openid）隔离，换号即不串户。
 */
@Composable
fun ElectricityScreen(nav: NavController) {
    val ctx = LocalContext.current
    val vm: ElectricityViewModel = viewModel()
    LaunchedEffect(Unit) { vm.load(ctx) }
    LaunchedEffect(vm.selected?.id) { vm.selected?.let { vm.ensurePreview(ctx, it.id) } }

    ScnuPage(
        title = "智能用电",
        wideMaxWidth = 1100.dp,
        onBack = { nav.navigateUp() },
        actions = {
            if (vm.accounts.isNotEmpty()) {
                ScnuTopBarAction(
                    icon = Icons.Filled.Refresh,
                    contentDescription = "刷新",
                    onClick = { vm.load(ctx, force = true) },
                )
            }
        },
    ) { padding ->
        when {
            (!vm.started || vm.loading) && vm.accounts.isEmpty() ->
                CenterState(padding) { ScnuStateView(title = "正在读取账户", loading = true) }

            vm.error != null && vm.accounts.isEmpty() ->
                CenterState(padding) {
                    ScnuStateView(
                        title = if (vm.needsBind) "尚未绑定川师微生活" else "用电账户读取失败",
                        body = vm.error,
                        isError = true,
                        actionLabel = if (vm.needsBind) "微信绑定" else RETRY,
                        onAction = {
                            if (vm.needsBind) nav.navigate("wsl/bind") else vm.load(ctx, force = true)
                        },
                    )
                }

            vm.accounts.isEmpty() ->
                CenterState(padding) {
                    ScnuStateView(
                        title = "还没有绑定用电账户",
                        body = "绑定房间请到网页版办理",
                        actionLabel = "网页版",
                        onAction = { nav.navigate("wsl/hall") },
                    )
                }

            else -> Content(nav, vm, Modifier.padding(padding))
        }
    }
}

@Composable
private fun CenterState(padding: PaddingValues, content: @Composable () -> Unit) {
    Box(
        Modifier.fillMaxSize().padding(padding),
        contentAlignment = Alignment.Center,
    ) { content() }
}

@Composable
private fun Content(nav: NavController, vm: ElectricityViewModel, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val account = vm.selected ?: return
    val preview = vm.preview

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(ScnuSpace.m),
        contentPadding = PaddingValues(top = scnuTopInset() + ScnuSpace.xs, bottom = ScnuSpace.xl),
    ) {
        // 多账户才需要选择器；单账户直接用默认账户，省一行控件。
        if (vm.accounts.size > 1) {
            item(key = "accounts") {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = ScnuGeometry.PageMargin),
                    horizontalArrangement = Arrangement.spacedBy(ScnuSpace.xs),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    vm.accounts.forEach { acct ->
                        ScnuChip(
                            selected = acct.id == account.id,
                            onClick = { vm.selectAccount(ctx, acct.id) },
                            label = acct.name.ifBlank { "用电账户" },
                        )
                    }
                }
            }
        }

        item(key = "balance") {
            BalancePanel(
                account = account,
                fetchedAt = vm.fetchedAt,
                cached = vm.cached,
                modifier = Modifier.padding(horizontal = ScnuGeometry.PageMargin),
            )
        }

        if (vm.error != null) {
            item(key = "error") {
                ScnuNotice(
                    text = vm.error,
                    tone = ScnuNoticeTone.Error,
                    modifier = Modifier.padding(horizontal = ScnuGeometry.PageMargin),
                    action = {
                        ScnuPrimaryButton(
                            text = RETRY,
                            onClick = { vm.load(ctx, force = true) },
                            variant = ScnuButtonVariant.Text,
                        )
                    },
                )
            }
        }

        if (preview.error != null && preview.bills.isNotEmpty()) {
            item(key = "preview-error") {
                ScnuNotice(
                    text = preview.error,
                    tone = ScnuNoticeTone.Warning,
                    modifier = Modifier.padding(horizontal = ScnuGeometry.PageMargin),
                    action = {
                        ScnuPrimaryButton(
                            text = RETRY,
                            onClick = { vm.ensurePreview(ctx, account.id, force = true) },
                            variant = ScnuButtonVariant.Text,
                        )
                    },
                )
            }
        } else if (preview.loading && preview.bills.isNotEmpty()) {
            item(key = "preview-loading") {
                ScnuNotice(
                    text = "正在刷新账单",
                    tone = ScnuNoticeTone.Info,
                    modifier = Modifier.padding(horizontal = ScnuGeometry.PageMargin),
                )
            }
        }

        item(key = "meters") {
            MeterGroup(
                account = account,
                modifier = Modifier.padding(horizontal = ScnuGeometry.PageMargin),
            )
        }

        item(key = "bills") {
            BillPreviewGroup(
                preview = preview,
                loaded = vm.previewLoaded,
                onRetry = { vm.ensurePreview(ctx, account.id, force = true) },
                onAllBills = { nav.navigate(billRoute(account)) },
                modifier = Modifier.padding(horizontal = ScnuGeometry.PageMargin),
            )
        }
    }
}

private fun billRoute(account: ElectricityAccount): String =
    "wsl/electricity/bill/${account.id}?name=${android.net.Uri.encode(account.name)}"

/** 余额墨面：余额 DataMetric，辅助行是表数与更新时间。 */
@Composable
private fun BalancePanel(
    account: ElectricityAccount,
    fetchedAt: Long,
    cached: Boolean,
    modifier: Modifier = Modifier,
) {
    ScnuInkPanel(modifier) {
        Text(
            account.name.ifBlank { "用电账户" },
            style = ScnuType.Description,
            color = ScnuInk.Panel.Secondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(ScnuSpace.xxs))
        Text(
            money(account.totalScale.ifBlank { account.balance }),
            style = ScnuType.DataMetric,
            color = ScnuInk.Panel.Text,
            maxLines = 1,
        )
        Spacer(Modifier.height(ScnuSpace.xxs))
        val stamp = updateLabel(fetchedAt)
        Text(
            buildString {
                append(account.meterCount.takeIf { it > 0 } ?: account.meters.size)
                append(" 块表")
                if (stamp.isNotEmpty()) append(" · ").append(stamp)
                if (cached) append(" · 缓存")
            },
            style = ScnuType.RowSummary,
            color = ScnuInk.Panel.Secondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 用能设备：房间（标题）/ 类型 + 读表时间（副标题）/ 余额。 */
@Composable
private fun MeterGroup(account: ElectricityAccount, modifier: Modifier = Modifier) {
    ScnuGroup(
        modifier = modifier,
        title = "用能设备",
        headerAction = {
            Text(
                "${account.meters.size} 块",
                style = ScnuType.Caption,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
    ) {
        if (account.meters.isEmpty()) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = ScnuGeometry.CardInset, vertical = ScnuSpace.s),
            ) {
                Text(
                    "绑定房间请到网页版办理",
                    style = ScnuType.RowSummary,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            account.meters.forEachIndexed { index, meter ->
                if (index > 0) ScnuDivider(startIndent = 56.dp)
                ScnuRow(
                    title = meter.address,
                    summary = buildString {
                        append(meter.typeName)
                        if (meter.readTime.isNotBlank()) {
                            append(" · 读表 ").append(meter.readTime.take(16))
                        }
                    },
                    icon = Icons.Filled.Bolt,
                    iconTint = MaterialTheme.colorScheme.primary,
                    trailing = {
                        Text(
                            money(meter.balance),
                            style = ScnuType.RowValue,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                        )
                    },
                )
            }
        }
    }
}

/** 最近账单 + 「全部账单」行；读取失败只留页内提示，不覆盖已上屏数据。 */
@Composable
private fun BillPreviewGroup(
    preview: PreviewState,
    loaded: Boolean,
    onRetry: () -> Unit,
    onAllBills: () -> Unit,
    modifier: Modifier = Modifier,
) {
    ScnuGroup(modifier = modifier, title = "最近账单") {
        when {
            preview.bills.isNotEmpty() -> preview.bills.forEachIndexed { index, bill ->
                if (index > 0) ScnuDivider(startIndent = ScnuGeometry.CardInset)
                PreviewBillRow(bill)
            }

            !loaded || preview.loading -> GroupPlaceholder("正在读取…")

            preview.error != null -> Column(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = ScnuGeometry.CardInset, vertical = ScnuSpace.s),
            ) {
                Text(
                    preview.error,
                    style = ScnuType.RowSummary,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(ScnuSpace.xs))
                ScnuPrimaryButton(
                    text = RETRY,
                    onClick = onRetry,
                    variant = ScnuButtonVariant.Secondary,
                )
            }

            else -> GroupPlaceholder("这个账户还没有账单记录")
        }
        if (preview.bills.isNotEmpty()) {
            ScnuDivider(startIndent = ScnuGeometry.CardInset)
        }
        ScnuRow(
            title = "全部账单",
            trailing = {
                Icon(
                    Icons.Filled.ChevronRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            },
            onClick = onAllBills,
        )
    }
}

@Composable
private fun GroupPlaceholder(text: String) {
    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = ScnuGeometry.CardInset, vertical = ScnuSpace.s),
    ) {
        Text(
            text,
            style = ScnuType.RowSummary,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** 账单行 = 日期 · 标题/副标题 · 金额；消费/充值用文字区分，不用颜色表达收支。 */
@Composable
private fun PreviewBillRow(bill: PreviewBill) {
    val entry = bill.entry
    ScnuRow(
        title = entry.title.ifBlank { if (bill.recharge) "充值" else "用电" },
        summary = listOf(entry.date, entry.subtitle).filter { it.isNotBlank() }.joinToString(" · "),
        trailing = {
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    money(entry.amount),
                    style = ScnuType.RowValue,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                )
                Text(
                    if (bill.recharge) "充值" else "消费",
                    style = ScnuType.Caption,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        },
    )
}

/** 首屏 VM：账户快照 + 当前账户的最近账单。 */
class ElectricityViewModel : ViewModel() {
    var accounts by mutableStateOf<List<ElectricityAccount>>(emptyList())
        private set
    var selectedId by mutableStateOf<Int?>(null)
        private set
    var fetchedAt by mutableStateOf(0L)
        private set

    /** 当前账户数据来自磁盘缓存、还没拿到网络结果 */
    var cached by mutableStateOf(false)
        private set
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var hint by mutableStateOf<String?>(null)
        private set

    /** 失败原因是“完全没绑微生活身份”，而不是“有身份但没电表”。 */
    var needsBind by mutableStateOf(false)
        private set

    var started by mutableStateOf(false)
        private set
    private var wsl: WslSession? = null
    private var user: ElectricityUser? = null
    private val previews = mutableStateMapOf<Int, PreviewState>()

    val selected: ElectricityAccount?
        get() = accounts.firstOrNull { it.id == selectedId } ?: accounts.firstOrNull()

    internal val preview: PreviewState
        get() = selected?.let { previews[it.id] } ?: PreviewState()

    /** 当前账户是否已经有过一次账单状态（缓存或网络），避免首帧闪「没有账单」。 */
    val previewLoaded: Boolean
        get() = selected?.let { previews.containsKey(it.id) } == true

    fun selectAccount(ctx: Context, id: Int) {
        if (selectedId == id) return
        selectedId = id
        ensurePreview(ctx, id)
    }

    fun load(ctx: Context, force: Boolean = false) {
        if (loading) return
        if (started && !force) return
        started = true
        val session = WslSessionStore.load(ctx)
        if (session == null) {
            needsBind = true
            error = "还没有绑定川师微生活。"
            hint = "先完成微信授权绑定，再回来看电表余额。"
            return
        }
        needsBind = false
        wsl = session

        // 缓存先上：只在还没有任何账户时读盘，强制刷新不拿旧快照盖住新数据。
        if (accounts.isEmpty()) {
            ElectricityCache.readAccounts(ctx, session.userCode)?.let {
                accounts = it.accounts
                fetchedAt = it.fetchedAt
                cached = true
                if (selectedId == null || it.accounts.none { a -> a.id == selectedId }) {
                    selectedId = it.accounts.firstOrNull()?.id
                }
            }
        }

        loading = true
        error = null
        hint = null
        viewModelScope.launch {
            runCatching {
                val u = ElectricityClient.open(session.tenantCode, session.userCode)
                u to ElectricityClient.accounts(u)
            }.onSuccess { (u, list) ->
                user = u
                accounts = list
                fetchedAt = System.currentTimeMillis()
                cached = false
                if (selectedId == null || list.none { it.id == selectedId }) {
                    selectedId = list.firstOrNull()?.id
                }
                if (list.isNotEmpty()) {
                    ElectricityCache.writeAccounts(ctx, session.userCode, list)
                    // 首页「昨日消费」靠本地每日余额快照；从电费页进入也要记账。
                    // 快照失败不影响账户列表上屏。
                    withContext(Dispatchers.IO) {
                        runCatching {
                            ElectricityBalanceStore.recordAccounts(ctx, session.userCode, list)
                        }
                    }
                }
            }.onFailure {
                error = readError(it)
                hint = if (it is ElectricityException && it.needReauth) {
                    "请在微信里打开「川师微生活 → 服务大厅」完成绑定。"
                } else {
                    NETWORK_HINT
                }
            }
            loading = false
            selectedId?.let { ensurePreview(ctx, it, force = force) }
        }
    }

    /** 最近账单：有缓存先上屏，随后联网；同一账户不会并发重复拉。 */
    fun ensurePreview(ctx: Context, accountId: Int, force: Boolean = false) {
        val session = wsl ?: return
        val current = previews[accountId]
        if (current?.loading == true) return
        if (!force && current != null && current.bills.isNotEmpty() && !current.cached) return

        if (current == null || current.bills.isEmpty()) {
            ElectricityCache.readPreview(ctx, session.userCode, accountId)?.let {
                previews[accountId] = PreviewState(bills = it.bills, fetchedAt = it.fetchedAt, cached = true)
            }
        }
        previews[accountId] = (previews[accountId] ?: PreviewState()).copy(loading = true, error = null)
        viewModelScope.launch {
            runCatching {
                val u = user ?: ElectricityClient.open(session.tenantCode, session.userCode).also { user = it }
                fetchPreviewBills(u, accountId)
            }.onSuccess { bills ->
                previews[accountId] = PreviewState(
                    bills = bills,
                    fetchedAt = System.currentTimeMillis(),
                    cached = false,
                )
                ElectricityCache.writePreview(ctx, session.userCode, accountId, bills)
            }.onFailure { e ->
                val old = previews[accountId] ?: PreviewState()
                previews[accountId] = old.copy(
                    loading = false,
                    cached = old.bills.isNotEmpty(),
                    error = "账单读取失败：${readError(e)}",
                )
            }
            val done = previews[accountId]
            if (done != null && done.loading) previews[accountId] = done.copy(loading = false)
        }
    }

    /** 消费 + 充值各取 3 条，按日期倒序混排后取前 3；单边失败不拖垮另一边。 */
    private suspend fun fetchPreviewBills(u: ElectricityUser, accountId: Int): List<PreviewBill> {
        val useRun = runCatching {
            ElectricityClient.bills(u, accountId, recharge = false, page = 1, limit = 3).entries
        }
        val recRun = runCatching {
            ElectricityClient.bills(u, accountId, recharge = true, page = 1, limit = 3).entries
        }
        val use = useRun.getOrDefault(emptyList()).map { PreviewBill(it, false) }
        val rec = recRun.getOrDefault(emptyList()).map { PreviewBill(it, true) }
        val failure = useRun.exceptionOrNull() ?: recRun.exceptionOrNull()
        if (use.isEmpty() && rec.isEmpty() && failure != null) throw failure
        return (use + rec).sortedByDescending { it.entry.date.trim() }.take(3)
    }
}

internal data class PreviewState(
    val bills: List<PreviewBill> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
    val fetchedAt: Long = 0L,
    val cached: Boolean = false,
)

/** 用电模块日志 TAG；与 WSL 系页面（WslH5Screen/WslAppScreen）同标签 */
private const val TAG = "ScnuJwWsl"

/**
 * 用电读取失败的用户文案。用户面只给固定提示「读取失败，请重试」，
 * 异常类名等细节只进日志（Log.w），不再拼进 UI 文案。
 */
internal fun readError(e: Throwable): String = when (e) {
    is ElectricityException -> if (e.needReauth) {
        "用电服务认不出当前身份（${e.message}）。"
    } else {
        "用电服务返回：${e.message}"
    }

    else -> {
        Log.w(TAG, "用电读取失败: ${e.javaClass.simpleName}: ${e.message}")
        "读取失败，请重试"
    }
}


