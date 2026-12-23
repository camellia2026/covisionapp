package cn.edu.sicnu.scnujw.ui.wallet

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import cn.edu.sicnu.scnujw.core.auth.AccountIdentityStore
import cn.edu.sicnu.scnujw.core.wsl.WslSessionStore
import cn.edu.sicnu.scnujw.core.wsl.vcard.EpayPortalApi
import cn.edu.sicnu.scnujw.core.wsl.vcard.EpayTrade
import cn.edu.sicnu.scnujw.core.wsl.vcard.VcardApi
import cn.edu.sicnu.scnujw.core.wsl.vcard.VcardEntry
import cn.edu.sicnu.scnujw.core.wsl.vcard.VcardRecords
import cn.edu.sicnu.scnujw.core.wsl.vcard.VcardSnapshot
import cn.edu.sicnu.scnujw.core.wsl.vcard.VcardWallet
import cn.edu.sicnu.scnujw.ui.common.RETRY
import cn.edu.sicnu.scnujw.ui.common.ScnuButtonVariant
import cn.edu.sicnu.scnujw.ui.common.ScnuDivider
import cn.edu.sicnu.scnujw.ui.common.ScnuGroup
import cn.edu.sicnu.scnujw.ui.common.ScnuInkPanel
import cn.edu.sicnu.scnujw.ui.common.ScnuNotice
import cn.edu.sicnu.scnujw.ui.common.ScnuNoticeTone
import cn.edu.sicnu.scnujw.ui.common.ScnuPage
import cn.edu.sicnu.scnujw.ui.common.ScnuPaneDivider
import cn.edu.sicnu.scnujw.ui.common.ScnuPrimaryButton
import cn.edu.sicnu.scnujw.ui.common.ScnuResizableSplit
import cn.edu.sicnu.scnujw.ui.common.ScnuResumeRefresh
import cn.edu.sicnu.scnujw.ui.common.ScnuRow
import cn.edu.sicnu.scnujw.ui.common.ScnuSectionTitle
import cn.edu.sicnu.scnujw.ui.common.ScnuStateView
import cn.edu.sicnu.scnujw.ui.common.ScnuTopBarAction
import cn.edu.sicnu.scnujw.ui.common.rememberTwoPane
import cn.edu.sicnu.scnujw.ui.common.scnuTopInset
import cn.edu.sicnu.scnujw.ui.theme.ScnuGeometry
import cn.edu.sicnu.scnujw.ui.theme.ScnuInk
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpace
import cn.edu.sicnu.scnujw.ui.theme.ScnuType
import java.time.DayOfWeek
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch


/**
 * 一卡通（route `wallet`）：电子钱包余额 + 当日消费流水 + 付款码入口。
 *
 * 取数只走 [VcardApi] 的只读接口。余额与流水都**不落盘**：每次进页重新读，
 * 离开页面即丢弃。未绑定微生活时不尝试联网，整页给绑定入口。
 */
@Composable
fun VcardScreen(nav: NavController) {
    val ctx = LocalContext.current
    val vm: VcardViewModel = viewModel()
    LaunchedEffect(Unit) { vm.load(ctx) }
    // 从「去绑定」回来时身份可能刚就位：未绑 / 无余额时自动重试一次
    ScnuResumeRefresh {
        if (vm.needsBind || (vm.wallet == null && vm.epayBalance == null)) vm.load(ctx, force = true)
    }

    ScnuPage(
        title = "一卡通",
        wideMaxWidth = 900.dp,
        onBack = { nav.navigateUp() },
        actions = {
            ScnuTopBarAction(
                icon = Icons.Filled.Refresh,
                contentDescription = "刷新",
                onClick = { vm.refresh(ctx) },
                enabled = !vm.loading,
            )
        },
        bottomAction = if (!vm.needsBind && (vm.epayBalance != null || vm.wallet != null)) {
            {
                ScnuPrimaryButton(
                    text = "付款码",
                    onClick = { nav.navigate("wallet/code") },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        } else {
            null
        },
    ) { padding ->
        when {
            vm.needsBind -> PageState(padding) {
                ScnuStateView(
                    title = "未绑定微生活",
                    body = "绑定后可查看余额与流水",
                    actionLabel = "去绑定",
                    onAction = { nav.navigate("wsl/bind") },
                )
            }

            vm.wallet == null && vm.epayBalance == null && vm.balanceError != null -> PageState(padding) {
                ScnuStateView(
                    title = "余额读取失败",
                    body = vm.balanceError,
                    isError = true,
                    actionLabel = RETRY,
                    onAction = { vm.load(ctx, force = true) },
                )
            }

            vm.wallet == null && vm.epayBalance == null -> PageState(padding) {
                ScnuStateView(title = "正在读取一卡通", loading = true)
            }

            else -> WalletContent(
                vm = vm,
                modifier = Modifier.fillMaxSize().padding(padding),
            )
        }
    }
}

@Composable
private fun PageState(padding: PaddingValues, content: @Composable () -> Unit) {
    Box(
        Modifier.fillMaxSize().padding(padding).padding(top = scnuTopInset()),
        contentAlignment = Alignment.Center,
    ) { content() }
}

/* ─────────────────────────── 正文 ─────────────────────────── */

@Composable
private fun WalletContent(vm: VcardViewModel, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val epayBalance = vm.epayBalance
    val wallet = vm.wallet
    // 余额优先门户口径，读不到才用微生活电子钱包兜底。
    val balance = epayBalance?.takeIf { it.isNotBlank() }
        ?: wallet?.balance?.takeIf { it.isNotBlank() }
        ?: return
    val records = vm.records

    // 平板：余额常驻左栏，流水在右栏 —— 翻流水时余额不会跟着滚走。
    if (rememberTwoPane()) {
        ScnuResizableSplit(
            id = "wallet",
            defaultFraction = 0.38f,
            minFraction = 0.26f,
            maxFraction = 0.60f,
            modifier = modifier,
            left = {
            Column(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    // 左右页边距由 BalanceCard 自己加；这里再加一层会变成 32dp，
                    // 左栏变窄时余额数字会被挤到换行。
                    .padding(top = scnuTopInset() + ScnuSpace.xs),
            ) {
                BalanceCard(
                    balance = balance,
                    title = if (epayBalance != null) "一卡通余额" else "电子钱包",
                    showUnbound = epayBalance == null && wallet?.oneCardStatus != 1,
                    notice = vm.balanceError,
                    cachedAt = vm.cachedAt,
                )
            }
            },
            right = {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(ScnuSpace.m),
                // 底部让开固定在安全区上方的「付款码」按钮（与手机同一口径）：
                // 这按钮是浮层，不给够底距会把最后一笔流水压在按钮下面。
                contentPadding = PaddingValues(
                    top = scnuTopInset() + ScnuSpace.xs,
                    bottom = 104.dp,
                ),
            ) {
                recordsItems(vm, ctx, epayBalance)
            }
            },
        )
        return
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(ScnuSpace.m),
        // 底部让开固定在安全区上方的「付款码」按钮
        contentPadding = PaddingValues(top = scnuTopInset() + ScnuSpace.xs, bottom = 104.dp),
    ) {
        item(key = "balance") {
            BalanceCard(
                balance = balance,
                title = if (epayBalance != null) "一卡通余额" else "电子钱包",
                // 门户口径不区分实体卡绑定，只有微生活兜底时才提示未绑卡
                showUnbound = epayBalance == null && wallet?.oneCardStatus != 1,
                notice = vm.balanceError,
                cachedAt = vm.cachedAt,
            )
        }

        if (epayBalance != null) {
            item(key = "epay-records-header") {
                ScnuSectionTitle(
                    title = "最近消费",
                    modifier = Modifier.padding(horizontal = ScnuGeometry.PageMargin),
                )
            }
            item(key = "epay-records") {
                EpayTradesBody(
                    trades = vm.epayTrades,
                    loading = vm.tradesLoading,
                    error = vm.tradesError,
                    onRetry = { vm.retryRecords(ctx) },
                    modifier = Modifier.padding(horizontal = ScnuGeometry.PageMargin),
                )
            }
        } else {
            item(key = "records-header") {
                RecordsHeader(
                    date = vm.date,
                    onShift = { vm.shiftDate(ctx, it) },
                )
            }
            item(key = "records") {
                RecordsBody(
                    records = records,
                    error = vm.recordsError,
                    onRetry = { vm.retryRecords(ctx) },
                )
            }
        }
    }
}

/** 流水段（手机列表与平板右栏共用）：门户「最近消费」或微生活「当日流水」。 */
private fun LazyListScope.recordsItems(
    vm: VcardViewModel,
    ctx: Context,
    epayBalance: String?,
) {
    if (epayBalance != null) {
        item(key = "epay-records-header") {
            ScnuSectionTitle(
                title = "最近消费",
                modifier = Modifier.padding(horizontal = ScnuGeometry.PageMargin),
            )
        }
        item(key = "epay-records") {
            EpayTradesBody(
                trades = vm.epayTrades,
                loading = vm.tradesLoading,
                error = vm.tradesError,
                onRetry = { vm.retryRecords(ctx) },
                modifier = Modifier.padding(horizontal = ScnuGeometry.PageMargin),
            )
        }
    } else {
        item(key = "records-header") {
            RecordsHeader(
                date = vm.date,
                onShift = { vm.shiftDate(ctx, it) },
            )
        }
        item(key = "records") {
            RecordsBody(
                records = vm.records,
                error = vm.recordsError,
                onRetry = { vm.retryRecords(ctx) },
            )
        }
    }
}

/**
 * 门户「最近交易记录」：首次要 17–20 秒，余额已经先上屏，这里单独给加载态。
 * 只有 3 条左右，不设分页；空列表与读取失败分开表达。
 */
@Composable
private fun EpayTradesBody(
    trades: List<EpayTrade>?,
    loading: Boolean,
    error: String?,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    when {
        trades == null && error != null -> ScnuNotice(
            text = error,
            tone = ScnuNoticeTone.Error,
            modifier = modifier,
            action = {
                ScnuPrimaryButton(
                    text = RETRY,
                    onClick = onRetry,
                    variant = ScnuButtonVariant.Text,
                )
            },
        )

        trades == null -> Box(
            Modifier.fillMaxWidth().padding(vertical = ScnuSpace.xl),
            contentAlignment = Alignment.Center,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    "正在读取交易记录",
                    style = ScnuType.Description,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = ScnuSpace.xs),
                )
            }
        }

        trades.isNullOrEmpty() -> ScnuStateView(
            title = "暂无交易记录",
            modifier = modifier,
        )

        else -> ScnuGroup(
            modifier = modifier,
            footer = "仅显示门户「最近交易记录」",
        ) {
            trades.forEachIndexed { index, trade ->
                if (index > 0) ScnuDivider()
                ScnuRow(
                    title = trade.name.ifBlank { "交易" },
                    summary = epayTradeTime(trade.date, trade.time).ifBlank { null },
                    trailing = {
                        Text(
                            text = "¥${trade.amount}",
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

/** `2026.11.10` + `122012` → `11-10 12:20`；取不到的段直接省略。 */
internal fun epayTradeTime(date: String, time: String): String {
    val day = date.split('.').takeIf { it.size == 3 }?.let { "${it[1]}-${it[2]}" }.orEmpty()
    val clock = if (time.length >= 4) "${time.substring(0, 2)}:${time.substring(2, 4)}" else ""
    return listOf(day, clock).filter { it.isNotBlank() }.joinToString(" ")
}

@Composable
private fun BalanceCard(
    balance: String,
    title: String,
    showUnbound: Boolean,
    notice: String?,
    /** 非空 = 这个数字来自盘缓存（还没联网刷新成功），标题右边标「缓存 HH:mm」。 */
    cachedAt: Long? = null,
) {
    Column(Modifier.padding(horizontal = ScnuGeometry.PageMargin)) {
        ScnuInkPanel {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = ScnuType.Description, color = ScnuInk.Panel.Secondary, modifier = Modifier.weight(1f))
                if (cachedAt != null) {
                    Text(
                        "缓存 " + android.text.format.DateFormat.format("HH:mm", cachedAt),
                        style = ScnuType.Caption,
                        color = ScnuInk.Panel.Secondary,
                    )
                }
            }
            Spacer(Modifier.height(ScnuSpace.xxs))
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    "¥",
                    style = ScnuType.RowTitle,
                    color = ScnuInk.Panel.Accent,
                    modifier = Modifier.padding(end = 2.dp, bottom = 6.dp),
                )
                Text(
                    text = balance.ifBlank { "—" },
                    style = ScnuType.DataMetric,
                    color = ScnuInk.Panel.Accent,
                )
            }
        }
        // 未绑定实体卡时 total_balance 恒为 0，只能把 balance 口径说清楚
        if (showUnbound) {
            Spacer(Modifier.height(ScnuSpace.xs))
            ScnuNotice(text = "未绑定一卡通实体卡", tone = ScnuNoticeTone.Warning)
        }
        if (notice != null) {
            Spacer(Modifier.height(ScnuSpace.xs))
            ScnuNotice(text = notice, tone = ScnuNoticeTone.Warning)
        }
    }
}

@Composable
private fun RecordsHeader(date: LocalDate, onShift: (Int) -> Unit) {
    val today = LocalDate.now()
    val earliest = today.minusDays(VcardViewModel.MAX_LOOKBACK_DAYS)
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = ScnuGeometry.PageMargin),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ScnuSectionTitle(title = "消费流水", modifier = Modifier.weight(1f))
        IconButton(
            onClick = { onShift(-1) },
            enabled = date.isAfter(earliest),
        ) {
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                contentDescription = "前一天",
            )
        }
        Text(
            text = dateLabel(date, today),
            style = ScnuType.Label,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
            maxLines = 1,
            modifier = Modifier.widthIn(min = 80.dp),
        )
        IconButton(
            onClick = { onShift(1) },
            enabled = date.isBefore(today),
        ) {
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = "后一天",
            )
        }
    }
}

@Composable
private fun RecordsBody(
    records: VcardRecords?,
    error: String?,
    onRetry: () -> Unit,
) {
    val modifier = Modifier.padding(horizontal = ScnuGeometry.PageMargin)
    when {
        records == null && error != null -> ScnuNotice(
            text = error,
            tone = ScnuNoticeTone.Error,
            modifier = modifier,
            action = {
                ScnuPrimaryButton(
                    text = RETRY,
                    onClick = onRetry,
                    variant = ScnuButtonVariant.Text,
                )
            },
        )

        records == null -> Box(
            Modifier.fillMaxWidth().padding(vertical = ScnuSpace.xl),
            contentAlignment = Alignment.Center,
        ) {
            CircularProgressIndicator(
                modifier = Modifier.size(20.dp),
                strokeWidth = 2.dp,
                color = MaterialTheme.colorScheme.primary,
            )
        }

        records.list.isEmpty() -> ScnuStateView(
            title = "当日暂无记录",
            modifier = modifier,
        )

        else -> ScnuGroup(modifier = modifier) {
            records.list.forEachIndexed { index, entry ->
                if (index > 0) ScnuDivider()
                EntryRow(entry)
            }
        }
    }
}

@Composable
private fun EntryRow(entry: VcardEntry) {
    ScnuRow(
        title = entry.desc.ifBlank { entry.raw.take(60) },
        summary = timeText(entry.createdAt).ifBlank { null },
        trailing = {
            Text(
                text = amountText(entry.money),
                style = ScnuType.RowValue,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
            )
        },
    )
}

/* ─────────────────────────── 格式化 ─────────────────────────── */

private fun dateLabel(date: LocalDate, today: LocalDate): String {
    if (date == today) return "今天"
    val week = when (date.dayOfWeek) {
        DayOfWeek.MONDAY -> "周一"
        DayOfWeek.TUESDAY -> "周二"
        DayOfWeek.WEDNESDAY -> "周三"
        DayOfWeek.THURSDAY -> "周四"
        DayOfWeek.FRIDAY -> "周五"
        DayOfWeek.SATURDAY -> "周六"
        DayOfWeek.SUNDAY -> "周日"
    }
    return "%02d-%02d %s".format(date.monthValue, date.dayOfMonth, week)
}

/** 流水时间：`yyyy-MM-dd HH:mm:ss` / ISO 串都只取 `HH:mm`，取不到就留空。 */
internal fun timeText(raw: String): String {
    val text = raw.trim().replace('T', ' ')
    if (text.isEmpty()) return ""
    val time = text.substringAfter(' ', "").trim().ifEmpty { text }
    return if (time.length >= 5 && time[2] == ':') time.take(5) else ""
}

/** 金额显示：保留接口原值，只补 `¥`；负号放在货币符号前。 */
internal fun amountText(raw: String): String {
    val value = raw.trim()
    if (value.isEmpty()) return "—"
    if (value.startsWith("¥")) return value
    return if (value.startsWith("-")) "-¥${value.substring(1)}" else "¥$value"
}

/* ─────────────────────────── 状态 ─────────────────────────── */

/**
 * 一卡通页状态：余额与流水各自一个请求代号，晚回来的旧请求不覆盖新结果。
 * 余额 / 流水都只在内存，离页即随 ViewModel 丢弃（不写缓存、不落盘）。
 */
class VcardViewModel : ViewModel() {

    var wallet by mutableStateOf<VcardWallet?>(null)
        private set

    /** 门户（epay）余额；非空时余额区与交易记录都走门户，不再读微生活。 */
    var epayBalance by mutableStateOf<String?>(null)
        private set

    /** 门户「最近交易记录」，null = 还没读到。 */
    var epayTrades by mutableStateOf<List<EpayTrade>?>(null)
        private set

    var tradesLoading by mutableStateOf(false)
        private set

    var tradesError by mutableStateOf<String?>(null)
        private set

    var balanceError by mutableStateOf<String?>(null)
        private set

    /** 微生活身份未绑定：整页给绑定入口，不显示余额区。 */
    var needsBind by mutableStateOf(false)
        private set

    var loading by mutableStateOf(false)
        private set

    var date by mutableStateOf(LocalDate.now())
        private set

    var records by mutableStateOf<VcardRecords?>(null)
        private set

    var recordsError by mutableStateOf<String?>(null)
        private set

    private var started = false
    private var walletGen = 0
    private var recordsGen = 0

    /** 首屏来自盘缓存时的写入时刻；联网成功即清空。界面据此标注「缓存 HH:mm」。 */
    var cachedAt by mutableStateOf<Long?>(null)
        private set

    /** 首次进页；[force] 用于失败重试 / 顶部刷新。 */
    fun load(ctx: Context, force: Boolean = false) {
        if (started && !force) return
        started = true
        // 2.2.5：先把上次的余额/交易摆上来再联网。门户交易记录要 17–20 秒，
        // 不给首屏兜底的话，这一页每次进来都是半分钟空白。
        primeFromSnapshot(ctx)
        loadWallet(ctx, force)
    }

    /**
     * 用盘缓存垫首屏。不覆盖已有的内存值（内存更新鲜），也不改 [started] ——
     * 后续联网路径与没有快照时完全一致。
     */
    private fun primeFromSnapshot(ctx: Context) {
        val owner = snapshotOwner(ctx) ?: return
        val snap = VcardSnapshot.load(ctx, owner) ?: return
        if (epayBalance == null && wallet == null && !snap.balance.isNullOrBlank()) {
            epayBalance = snap.balance
            needsBind = false
        }
        if (epayTrades == null && snap.trades.isNotEmpty()) epayTrades = snap.trades
        if (tradesError == null && balanceError == null) cachedAt = snap.savedAt
    }

    private fun snapshotOwner(ctx: Context): String? =
        AccountIdentityStore.load(ctx)
            ?.studentCode?.takeIf { it.isNotBlank() }

    fun refresh(ctx: Context) {
        started = true
        loadWallet(ctx, force = true)
    }

    /** 前/后一天；最早只能回看 [MAX_LOOKBACK_DAYS] 天，不能选未来。仅微生活流水使用。 */
    fun shiftDate(ctx: Context, delta: Int) {
        val today = LocalDate.now()
        val earliest = today.minusDays(MAX_LOOKBACK_DAYS)
        val target = date.plusDays(delta.toLong()).coerceIn(earliest, today)
        if (target == date) return
        date = target
        // 先清空：切换日期后不能把上一天的条目挂在新日期下面
        records = null
        recordsError = null
        loadRecords(ctx)
    }

    fun retryRecords(ctx: Context) {
        if (epayBalance != null) loadTrades(ctx, force = true) else loadRecords(ctx)
    }

    /**
     * 余额：先问门户（CAS 会话，~0.3s），拿不到才回退微生活电子钱包。
     * 余额落地后再决定流水走门户交易记录还是微生活按日流水，避免两条路同时打。
     */
    private fun loadWallet(ctx: Context, force: Boolean) {
        val gen = ++walletGen
        viewModelScope.launch(Dispatchers.IO) {
            if (wallet == null && epayBalance == null) loading = true
            try {
                val portal = EpayPortalApi.balance(force)
                if (gen != walletGen) return@launch
                if (portal != null) {
                    epayBalance = portal
                    wallet = null
                    needsBind = false
                    balanceError = null
                    // 余额到了先落盘一次（交易记录可能还要 20 秒，别让下次首屏也没有余额）
                    snapshotOwner(ctx)?.let { owner ->
                        VcardSnapshot.save(ctx, owner, portal, epayTrades.orEmpty())
                    }
                    cachedAt = null
                    loadTrades(ctx, force)
                    return@launch
                }

                epayBalance = null
                val session = WslSessionStore.load(ctx)
                if (gen != walletGen) return@launch
                if (session == null) {
                    needsBind = true
                    wallet = null
                    balanceError = null
                    return@launch
                }
                needsBind = false
                val fresh = VcardApi.wallet(session)
                if (gen != walletGen) return@launch
                if (fresh == null) {
                    balanceError = "余额读取失败，稍后再试"
                } else {
                    wallet = fresh
                    balanceError = null
                }
                loadRecords(ctx)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (gen == walletGen) balanceError = "网络不可用，连上后再试"
            } finally {
                if (gen == walletGen) loading = false
            }
        }
    }

    /** 门户交易记录：首次要 17–20s（门户内部等卡系统），页面先出余额、这里单独转圈。 */
    private fun loadTrades(ctx: Context, force: Boolean) {
        val gen = ++recordsGen
        viewModelScope.launch(Dispatchers.IO) {
            tradesLoading = true
            tradesError = null
            try {
                val list = EpayPortalApi.trades(force)
                if (gen != recordsGen) return@launch
                if (list == null) {
                    tradesError = "交易记录读取失败，稍后再试"
                } else {
                    epayTrades = list
                    snapshotOwner(ctx)?.let { owner ->
                        VcardSnapshot.save(ctx, owner, epayBalance, list)
                    }
                    cachedAt = null
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (gen == recordsGen) tradesError = "交易记录读取失败，稍后再试"
            } finally {
                if (gen == recordsGen) tradesLoading = false
            }
        }
    }

    private fun loadRecords(ctx: Context) {
        val gen = ++recordsGen
        val target = date
        viewModelScope.launch(Dispatchers.IO) {
            recordsError = null
            try {
                val session = WslSessionStore.load(ctx)
                if (gen != recordsGen) return@launch
                if (session == null) {
                    needsBind = true
                    records = null
                    return@launch
                }
                val fresh = VcardApi.records(session, target)
                if (gen != recordsGen) return@launch
                records = fresh
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (gen == recordsGen) {
                    records = null
                    recordsError = "流水读取失败，稍后再试"
                }
            }
        }
    }

    companion object {
        /** 最多回看 7 天（今天之前的 7 个自然日）。 */
        const val MAX_LOOKBACK_DAYS = 7L
    }
}
