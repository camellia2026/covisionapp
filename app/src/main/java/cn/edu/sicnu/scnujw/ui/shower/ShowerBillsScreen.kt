package cn.edu.sicnu.scnujw.ui.shower

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import androidx.compose.ui.unit.dp
import cn.edu.sicnu.scnujw.feature.shower.ShowerRuntime
import cn.edu.sicnu.scnujw.feature.shower.data.BillDateParser
import cn.edu.sicnu.scnujw.feature.shower.model.BillItem
import cn.edu.sicnu.scnujw.feature.shower.utils.MoneyFormat
import cn.edu.sicnu.scnujw.feature.shower.utils.UserFeedback
import cn.edu.sicnu.scnujw.ui.common.RETRY
import cn.edu.sicnu.scnujw.ui.common.ScnuButtonVariant
import cn.edu.sicnu.scnujw.ui.common.ScnuDivider
import cn.edu.sicnu.scnujw.ui.common.ScnuGroup
import cn.edu.sicnu.scnujw.ui.common.ScnuInkPanel
import cn.edu.sicnu.scnujw.ui.common.ScnuNotice
import cn.edu.sicnu.scnujw.ui.common.ScnuNoticeTone
import cn.edu.sicnu.scnujw.ui.common.ScnuOption
import cn.edu.sicnu.scnujw.ui.common.ScnuOptionDialog
import cn.edu.sicnu.scnujw.ui.common.ScnuPage
import cn.edu.sicnu.scnujw.ui.common.ScnuPickerChip
import cn.edu.sicnu.scnujw.ui.common.ScnuPrimaryButton
import cn.edu.sicnu.scnujw.ui.common.ScnuRow
import cn.edu.sicnu.scnujw.ui.common.ScnuStateView
import cn.edu.sicnu.scnujw.ui.common.ScnuTopBarAction
import cn.edu.sicnu.scnujw.ui.common.scnuTopInset
import cn.edu.sicnu.scnujw.ui.theme.ScnuGeometry
import cn.edu.sicnu.scnujw.ui.theme.ScnuInk
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpace
import cn.edu.sicnu.scnujw.ui.theme.ScnuType
import kotlinx.coroutines.launch
import java.time.YearMonth

/**
 * 淋浴历史账单（route `shower/bills`）。
 *
 * 月份选择 → 合计墨面 → 账单 Group；数据来自 `getBillList`（`month=YYYY-MM`）。
 * 缓存由 [ShowerRuntime] 按「账号 + 月份」隔离：切账号、切月份都不会看到别人的 / 上个月的数据。
 * 只做只读展示，账单不可编辑。
 */
@Composable
fun ShowerBillsScreen(nav: NavController) {
    val ctx = LocalContext.current
    val vm: ShowerBillsViewModel = viewModel()
    LaunchedEffect(Unit) { vm.load(ctx) }
    var monthDialog by remember { mutableStateOf(false) }

    ScnuPage(
        title = "淋浴账单",
        wideMaxWidth = 900.dp,
        onBack = { nav.navigateUp() },
        actions = {
            if (vm.loggedIn) {
                ScnuTopBarAction(
                    icon = Icons.Filled.Refresh,
                    contentDescription = "刷新",
                    onClick = { vm.refresh() },
                )
            }
        },
    ) { padding ->
        when {
            !vm.ready -> Box(
                Modifier.fillMaxSize().padding(padding),
                contentAlignment = Alignment.Center,
            ) { ScnuStateView(title = "正在读取账号", loading = true) }

            !vm.loggedIn -> Box(
                Modifier.fillMaxSize().padding(padding),
                contentAlignment = Alignment.Center,
            ) {
                ScnuStateView(
                    title = "还没有登录趣智校园",
                    body = "先在淋浴页登录。",
                    actionLabel = "去淋浴",
                    onAction = { nav.navigate("shower") },
                )
            }

            else -> Column(Modifier.fillMaxSize().padding(padding).padding(top = scnuTopInset())) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = ScnuGeometry.PageMargin, vertical = ScnuSpace.xs),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ScnuPickerChip(
                        value = monthLabel(vm.selectedMonth),
                        label = "月份",
                        onClick = { monthDialog = true },
                    )
                }

                when {
                    vm.loading && vm.bills.isEmpty() -> Box(
                        Modifier.fillMaxWidth().weight(1f),
                        contentAlignment = Alignment.Center,
                    ) { ScnuStateView(title = "正在读取账单", loading = true) }

                    vm.error != null && vm.bills.isEmpty() -> Box(
                        Modifier.fillMaxWidth().weight(1f),
                        contentAlignment = Alignment.Center,
                    ) {
                        ScnuStateView(
                            title = "账单读取失败",
                            body = vm.error,
                            isError = true,
                            actionLabel = RETRY,
                            onAction = { vm.refresh() },
                        )
                    }

                    vm.bills.isEmpty() -> Box(
                        Modifier.fillMaxWidth().weight(1f),
                        contentAlignment = Alignment.Center,
                    ) {
                        ScnuStateView(
                            title = "这个月没有消费记录",
                            body = "换个月份看看。",
                        )
                    }

                    else -> LazyColumn(
                        Modifier.fillMaxWidth().weight(1f),
                        contentPadding = PaddingValues(
                            start = ScnuGeometry.PageMargin,
                            end = ScnuGeometry.PageMargin,
                            top = ScnuSpace.xs,
                            bottom = ScnuSpace.xl,
                        ),
                    ) {
                        if (vm.loading) {
                            item(key = "refreshing") {
                                ScnuNotice(text = "正在刷新账单", tone = ScnuNoticeTone.Info)
                                Spacer(Modifier.height(ScnuSpace.xs))
                            }
                        }
                        if (vm.error != null) {
                            item(key = "error") {
                                ScnuNotice(
                                    text = "刷新失败，显示上次结果",
                                    tone = ScnuNoticeTone.Warning,
                                    action = {
                                        ScnuPrimaryButton(
                                            text = RETRY,
                                            onClick = { vm.refresh() },
                                            variant = ScnuButtonVariant.Text,
                                        )
                                    },
                                )
                                Spacer(Modifier.height(ScnuSpace.xs))
                            }
                        }
                        item(key = "total") {
                            MonthTotalPanel(total = vm.total, count = vm.bills.size)
                            Spacer(Modifier.height(ScnuSpace.m))
                        }
                        item(key = "bills") {
                            ScnuGroup {
                                vm.bills.forEachIndexed { index, bill ->
                                    if (index > 0) ScnuDivider(startIndent = ScnuGeometry.CardInset)
                                    BillRow(bill)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (monthDialog) {
        ScnuOptionDialog(
            visible = true,
            title = "选择月份",
            options = vm.months.map { ScnuOption(id = it.toString(), label = monthLabel(it)) },
            selected = vm.selectedMonth.toString(),
            onSelect = { vm.selectMonth(vm.months.first { month -> month.toString() == it }) },
            onDismissRequest = { monthDialog = false },
        )
    }
}

/** 月份选择与合计墨面：金额只来自服务端账单列表。 */
@Composable
private fun MonthTotalPanel(total: Double, count: Int) {
    ScnuInkPanel {
        Text("消费合计", style = ScnuType.Description, color = ScnuInk.Panel.Secondary)
        Spacer(Modifier.height(ScnuSpace.xxs))
        Text(
            MoneyFormat.withSymbol(total),
            style = ScnuType.DataMetric,
            color = ScnuInk.Panel.Text,
            maxLines = 1,
        )
        Spacer(Modifier.height(ScnuSpace.xxs))
        Text(
            "$count 条记录",
            style = ScnuType.RowSummary,
            color = ScnuInk.Panel.Secondary,
        )
    }
}

@Composable
private fun BillRow(bill: BillItem) {
    val dto = bill.consumeBillDTO
    ScnuRow(
        title = dto.displayDesc.ifBlank { "淋浴消费" },
        summary = billDateTime(dto.consumeDate),
        trailing = {
            Text(
                dto.consumeMoney.toDoubleOrNull()?.let { MoneyFormat.withSymbol(it) } ?: "—",
                style = ScnuType.RowValue,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
            )
        },
    )
}

/** `2026-11` 在当前年份只写月份，跨年补年份。 */
private fun monthLabel(month: YearMonth): String =
    if (month.year == YearMonth.now().year) {
        "${month.monthValue}月"
    } else {
        "${month.year}年${month.monthValue}月"
    }

/** 账单时间：解析失败就原样显示，不猜。 */
private fun billDateTime(raw: String): String {
    val dt = BillDateParser.parseLocalDateTime(raw) ?: return raw
    return "%04d-%02d-%02d %02d:%02d".format(
        dt.year, dt.monthValue, dt.dayOfMonth, dt.hour, dt.minute
    )
}

class ShowerBillsViewModel : ViewModel() {

    val months: List<YearMonth> = (0 until 12).map { YearMonth.now().minusMonths(it.toLong()) }

    var loggedIn by mutableStateOf(false)
        private set
    var ready by mutableStateOf(false)
        private set
    var selectedMonth by mutableStateOf(months.first())
        private set
    var bills by mutableStateOf<List<BillItem>>(emptyList())
        private set
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    private var requestId = 0

    val total: Double
        get() = bills.sumOf { it.consumeBillDTO.consumeMoney.toDoubleOrNull() ?: 0.0 }

    fun load(ctx: Context) {
        ShowerRuntime.init(ctx)
        loggedIn = ShowerRuntime.isLoggedIn()
        ready = true
        if (!loggedIn) return
        bills = sortBills(ShowerRuntime.cachedBills(selectedMonth.toString()))
        fetch()
    }

    fun selectMonth(month: YearMonth) {
        if (month == selectedMonth) return
        selectedMonth = month
        // 先上该月缓存（缓存键带账号 + 月份），再联网
        bills = sortBills(ShowerRuntime.cachedBills(month.toString()))
        error = null
        fetch()
    }

    fun refresh() {
        if (!loggedIn) return
        fetch()
    }

    private fun fetch() {
        val month = selectedMonth.toString()
        // 切月不必等上一个月请求回来：自增 token 让过期响应直接丢弃。
        val token = ++requestId
        loading = true
        error = null
        viewModelScope.launch {
            val result = runCatching { ShowerRuntime.bills(month) }
                .getOrElse { Result.failure(it) }
            if (token != requestId) return@launch
            result
                .onSuccess { list ->
                    // 请求期间用户可能已切月：只写回当前选中的月份
                    if (month == selectedMonth.toString()) bills = sortBills(list)
                }
                .onFailure {
                    error = UserFeedback.message(it.message, "账单读取失败，请重试")
                }
            loading = false
        }
    }

    private fun sortBills(list: List<BillItem>): List<BillItem> =
        list.sortedByDescending {
            BillDateParser.toEpochMillis(it.consumeBillDTO.consumeDate)
        }
}
