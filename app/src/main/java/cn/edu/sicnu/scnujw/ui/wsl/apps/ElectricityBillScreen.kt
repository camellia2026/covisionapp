package cn.edu.sicnu.scnujw.ui.wsl.apps

import android.content.Context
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import cn.edu.sicnu.scnujw.core.wsl.WslSession
import cn.edu.sicnu.scnujw.core.wsl.WslSessionStore
import cn.edu.sicnu.scnujw.core.wsl.electricity.ElectricityBillEntry
import cn.edu.sicnu.scnujw.core.wsl.electricity.ElectricityClient
import cn.edu.sicnu.scnujw.core.wsl.electricity.ElectricityCache
import cn.edu.sicnu.scnujw.core.wsl.electricity.PreviewBill
import cn.edu.sicnu.scnujw.ui.common.RETRY
import cn.edu.sicnu.scnujw.ui.common.ScnuButtonVariant
import cn.edu.sicnu.scnujw.ui.common.ScnuDivider
import cn.edu.sicnu.scnujw.ui.common.ScnuGroup
import cn.edu.sicnu.scnujw.ui.common.ScnuInkPanel
import cn.edu.sicnu.scnujw.ui.common.ScnuNotice
import cn.edu.sicnu.scnujw.ui.common.ScnuNoticeTone
import cn.edu.sicnu.scnujw.ui.common.ScnuPage
import cn.edu.sicnu.scnujw.ui.common.scnuTopInset
import cn.edu.sicnu.scnujw.ui.common.ScnuPrimaryButton
import cn.edu.sicnu.scnujw.ui.common.ScnuRow
import cn.edu.sicnu.scnujw.ui.common.ScnuSegmented
import cn.edu.sicnu.scnujw.ui.common.ScnuStateView
import cn.edu.sicnu.scnujw.ui.theme.ScnuGeometry
import cn.edu.sicnu.scnujw.ui.theme.ScnuInk
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpace
import cn.edu.sicnu.scnujw.ui.theme.ScnuType
import kotlinx.coroutines.launch

private const val PAGE_SIZE = 20

/**
 * 账户账单（route `wsl/electricity/bill/{accountId}`）。
 *
 * 首屏（设计文档 §7.9）：页头「账户账单 / 账户名」→ 消费/充值分段 → 合计墨面 →
 * 账单 Group → 加载更多。本页只读，没有充值入口。
 *
 * 消费 / 充值 两个 tab 是同一套分页协议（`page` 从 1 起，`data.total` 是**金额合计**不是
 * 条数，终止靠 `list.size < limit`），所以列表永远不用 total 算页数。
 * 缓存先上：第一页快照按 userCode + 账户 + tab 隔离；加载更多不写快照。
 */
@Composable
fun ElectricityBillScreen(accountId: Int, accountName: String, nav: NavController) {
    val ctx = LocalContext.current
    val vm: BillViewModel = viewModel()
    LaunchedEffect(accountId) { vm.load(ctx, accountId) }

    ScnuPage(
        title = "账户账单",
        wideMaxWidth = 900.dp,
        subtitle = accountName.ifBlank { "用电账户" },
        onBack = { nav.navigateUp() },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            ScnuSegmented(
                options = listOf(false, true),
                selected = vm.recharge,
                onSelect = { vm.switchTab(ctx, accountId, recharge = it) },
                label = { if (it) "充值" else "消费" },
                modifier = Modifier.padding(
                    start = ScnuGeometry.PageMargin,
                    end = ScnuGeometry.PageMargin,
                    top = scnuTopInset() + ScnuSpace.xs,
                    bottom = ScnuSpace.xs,
                ),
            )
            when {
                (!vm.started || vm.loading) && vm.entries.isEmpty() -> Box(
                    Modifier.fillMaxWidth().weight(1f),
                    contentAlignment = Alignment.Center,
                ) { ScnuStateView(title = "正在读取账单", loading = true) }

                vm.error != null && vm.entries.isEmpty() -> Box(
                    Modifier.fillMaxWidth().weight(1f),
                    contentAlignment = Alignment.Center,
                ) {
                    ScnuStateView(
                        title = "账单读取失败",
                        body = vm.error,
                        isError = true,
                        actionLabel = RETRY,
                        onAction = { vm.load(ctx, accountId, force = true) },
                    )
                }

                vm.entries.isEmpty() -> Box(
                    Modifier.fillMaxWidth().weight(1f),
                    contentAlignment = Alignment.Center,
                ) {
                    ScnuStateView(
                        title = if (vm.recharge) "没有充值记录" else "没有用电记录",
                        body = "只显示绑定电表后的记录",
                    )
                }

                else -> BillList(ctx, accountId, vm, Modifier.fillMaxWidth().weight(1f))
            }
        }
    }
}

@Composable
private fun BillList(
    ctx: Context,
    accountId: Int,
    vm: BillViewModel,
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = ScnuGeometry.PageMargin,
            end = ScnuGeometry.PageMargin,
            top = ScnuSpace.xs,
            bottom = ScnuSpace.xl,
        ),
    ) {
        // 刷新失败但旧列表还在：只在顶部提示，不整页替换。
        if (vm.error != null) {
            item(key = "error") {
                ScnuNotice(
                    text = vm.error,
                    tone = ScnuNoticeTone.Error,
                    action = {
                        ScnuPrimaryButton(
                            text = RETRY,
                            onClick = { vm.load(ctx, accountId, force = true) },
                            variant = ScnuButtonVariant.Text,
                        )
                    },
                )
                Spacer(Modifier.height(ScnuSpace.xs))
            }
        }
        item(key = "total") {
            TotalPanel(recharge = vm.recharge, totalAmount = vm.totalAmount, count = vm.entries.size)
            Spacer(Modifier.height(ScnuSpace.m))
        }
        item(key = "bills") {
            ScnuGroup {
                vm.entries.forEachIndexed { index, entry ->
                    if (index > 0) ScnuDivider(startIndent = ScnuGeometry.CardInset)
                    BillRow(entry, vm.recharge)
                }
            }
        }
        item(key = "more") {
            Spacer(Modifier.height(ScnuSpace.m))
            when {
                vm.loadingMore -> Row(
                    Modifier.fillMaxWidth().padding(ScnuSpace.m),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Spacer(Modifier.width(ScnuSpace.xs))
                    Text(
                        "正在加载更多",
                        style = ScnuType.RowSummary,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                // 加载更多失败只在底部提示，已加载的行保持不动。
                vm.moreError != null -> Column {
                    ScnuNotice(text = vm.moreError, tone = ScnuNoticeTone.Error)
                    Spacer(Modifier.height(ScnuSpace.xs))
                    ScnuPrimaryButton(
                        text = "重试加载",
                        onClick = { vm.loadMore(ctx, accountId) },
                        variant = ScnuButtonVariant.Secondary,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                vm.canLoadMore -> ScnuPrimaryButton(
                    text = "加载更多",
                    onClick = { vm.loadMore(ctx, accountId) },
                    variant = ScnuButtonVariant.Secondary,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

/** 合计墨面：金额来自服务端 `data.total`（整段合计，不是当前已加载页之和）。 */
@Composable
private fun TotalPanel(recharge: Boolean, totalAmount: String, count: Int) {
    ScnuInkPanel {
        Text(
            if (recharge) "充值合计" else "消费合计",
            style = ScnuType.Description,
            color = ScnuInk.Panel.Secondary,
        )
        Spacer(Modifier.height(ScnuSpace.xxs))
        Text(
            money(totalAmount),
            style = ScnuType.DataMetric,
            color = ScnuInk.Panel.Text,
            maxLines = 1,
        )
        Spacer(Modifier.height(ScnuSpace.xxs))
        Text(
            "已列出 $count 条",
            style = ScnuType.RowSummary,
            color = ScnuInk.Panel.Secondary,
        )
    }
}

/** 账单行 = 日期 · 标题/副标题 · 金额；消费/充值用文字区分。 */
@Composable
private fun BillRow(entry: ElectricityBillEntry, recharge: Boolean) {
    ScnuRow(
        title = entry.title.ifBlank { if (recharge) "充值" else "用电" },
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
                    if (recharge) "充值" else "消费",
                    style = ScnuType.Caption,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        },
    )
}

class BillViewModel : ViewModel() {
    var entries by mutableStateOf<List<ElectricityBillEntry>>(emptyList())
        private set
    var totalAmount by mutableStateOf("0.00")
        private set
    var recharge by mutableStateOf(false)
        private set
    var loading by mutableStateOf(false)
        private set
    var loadingMore by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    /** 「加载更多」失败的提示只挂在列表底部，不覆盖已加载内容。 */
    var moreError by mutableStateOf<String?>(null)
        private set

    private var page = 1
    var started by mutableStateOf(false)
        private set
    private var wsl: WslSession? = null

    /** 每次重新拉第一页就 +1：切 tab / 刷新后，旧请求回来直接丢弃，不串页不串 tab。 */
    private var generation = 0

    /** 终止条件只能靠「本页不满」——`total` 是金额合计 */
    val canLoadMore: Boolean get() = entries.isNotEmpty() && entries.size % PAGE_SIZE == 0

    fun load(ctx: Context, accountId: Int, force: Boolean = false) {
        if (loading) return
        if (started && !force) return
        started = true
        val session = WslSessionStore.load(ctx)
        if (session == null) {
            error = "还没有绑定川师微生活。"
            return
        }
        wsl = session
        // 缓存先上：只在列表为空时读盘，强制刷新不拿旧快照盖住新数据。
        if (entries.isEmpty()) restoreCache(ctx, session.userCode, accountId)
        page = 1
        fetch(ctx, session, accountId, append = false)
    }

    fun switchTab(ctx: Context, accountId: Int, recharge: Boolean) {
        if (this.recharge == recharge) return
        this.recharge = recharge
        page = 1
        entries = emptyList()
        totalAmount = "0.00"
        error = null
        moreError = null
        loadingMore = false
        val session = wsl ?: WslSessionStore.load(ctx)?.also { wsl = it }
        if (session == null) {
            error = "还没有绑定川师微生活。"
            return
        }
        restoreCache(ctx, session.userCode, accountId)
        fetch(ctx, session, accountId, append = false)
    }

    fun loadMore(ctx: Context, accountId: Int) {
        if (loadingMore || loading || !canLoadMore) return
        val session = wsl ?: WslSessionStore.load(ctx)?.also { wsl = it } ?: return
        page += 1
        fetch(ctx, session, accountId, append = true)
    }

    private fun restoreCache(ctx: Context, userCode: String, accountId: Int) {
        ElectricityCache.readBills(ctx, userCode, accountId, recharge)?.let {
            entries = it.bills.map { b -> b.entry }
            totalAmount = it.totalAmount
        }
    }

    private fun fetch(ctx: Context, session: WslSession, accountId: Int, append: Boolean) {
        val gen = ++generation
        val tabRecharge = recharge
        val reqPage = if (append) page else 1
        if (append) {
            loadingMore = true
            moreError = null
        } else {
            loading = true
            loadingMore = false
            error = null
        }
        viewModelScope.launch {
            runCatching {
                val user = ElectricityClient.open(session.tenantCode, session.userCode)
                ElectricityClient.bills(user, accountId, tabRecharge, reqPage, PAGE_SIZE)
            }.onSuccess { result ->
                if (gen != generation) return@onSuccess
                entries = if (append) entries + result.entries else result.entries
                totalAmount = result.totalAmount
                error = null
                moreError = null
                if (!append) {
                    ElectricityCache.writeBills(
                        ctx = ctx,
                        userCode = session.userCode,
                        accountId = accountId,
                        recharge = tabRecharge,
                        bills = result.entries.map { PreviewBill(it, tabRecharge) },
                        totalAmount = result.totalAmount,
                    )
                }
            }.onFailure { e ->
                if (gen != generation) return@onFailure
                if (append) {
                    page = (page - 1).coerceAtLeast(1)
                    moreError = "加载更多失败：${readError(e)}"
                } else {
                    error = readError(e)
                }
            }
            if (gen != generation) return@launch
            loading = false
            loadingMore = false
        }
    }
}
