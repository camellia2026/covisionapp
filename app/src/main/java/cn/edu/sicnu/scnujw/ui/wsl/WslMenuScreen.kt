package cn.edu.sicnu.scnujw.ui.wsl

import android.content.Context
import androidx.compose.foundation.ScrollState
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
import androidx.compose.foundation.rememberScrollState
import com.itos.coui.scroll.couiVerticalScroll
import com.itos.coui.theme.CouiTheme
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.DirectionsBus
import androidx.compose.material.icons.filled.EventSeat
import androidx.compose.material.icons.filled.FactCheck
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LocalHospital
import androidx.compose.material.icons.filled.LocalLaundryService
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.ShoppingBag
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.Icon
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
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import cn.edu.sicnu.scnujw.core.wsl.WslMenuCategory
import cn.edu.sicnu.scnujw.core.wsl.WslMenuItem
import cn.edu.sicnu.scnujw.core.wsl.WslMenuParser
import cn.edu.sicnu.scnujw.core.wsl.WslMenuRepository
import cn.edu.sicnu.scnujw.core.wsl.WslSessionStore
import cn.edu.sicnu.scnujw.core.wsl.seat.SeatClient
import cn.edu.sicnu.scnujw.core.wsl.seat.SeatOrder
import cn.edu.sicnu.scnujw.ui.common.AdminGate
import cn.edu.sicnu.scnujw.ui.common.LocalScnuTopBarInset
import cn.edu.sicnu.scnujw.ui.common.LocalScnuNavBarInset
import cn.edu.sicnu.scnujw.ui.common.LOADING_INLINE
import cn.edu.sicnu.scnujw.ui.common.withoutBottom
import cn.edu.sicnu.scnujw.ui.common.RETRY
import cn.edu.sicnu.scnujw.ui.common.ScnuBadge
import cn.edu.sicnu.scnujw.ui.common.ScnuBadgeTone
import cn.edu.sicnu.scnujw.ui.common.ScnuButtonVariant
import cn.edu.sicnu.scnujw.ui.common.ScnuDataCard
import cn.edu.sicnu.scnujw.ui.common.ScnuDivider
import cn.edu.sicnu.scnujw.ui.common.ScnuGroup
import cn.edu.sicnu.scnujw.ui.common.ScnuNotice
import cn.edu.sicnu.scnujw.ui.common.ScnuNoticeTone
import cn.edu.sicnu.scnujw.ui.common.ScnuPage
import cn.edu.sicnu.scnujw.ui.common.ScnuPrimaryButton
import cn.edu.sicnu.scnujw.ui.common.ScnuResumeRefresh
import cn.edu.sicnu.scnujw.ui.common.ScnuRow
import cn.edu.sicnu.scnujw.ui.common.ScnuStateView
import cn.edu.sicnu.scnujw.ui.common.ScnuTopBarAction
import cn.edu.sicnu.scnujw.ui.common.ScnuTopTextAction
import cn.edu.sicnu.scnujw.ui.common.WSL_UNBOUND_BADGE
import cn.edu.sicnu.scnujw.ui.common.WSL_UNBOUND_HINT
import cn.edu.sicnu.scnujw.ui.theme.ScnuGeometry
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpace
import cn.edu.sicnu.scnujw.ui.theme.ScnuType
import cn.edu.sicnu.scnujw.ui.wsl.apps.SeatOrderStatusLabel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * 川师微生活 · 服务大厅（原生列表）。
 *
 * 目录来自 `wap/vcard/menu/list`（公开 JSON），**不再整页塞一个 WebView**：每个入口是一条
 * 独立路由，点进去才是 H5，页头标题就是入口名，返回即回本页。布局按设计文档 §7.9：
 * 我的座位预约 Card → 分类 Group → 网页版文字动作。
 *
 * 三条「智慧教室」入口在接口里都指向 jwcxk 的 federation 回调，APP 已有同名原生页，
 * 因此直接跳原生路由，不重复开 WebView。
 *
 * 首屏顶部是「我的座位预约」摘要卡：只读**微生活青橄榄**座位（`library-reservation` 的
 * `/weixin/`），和图书馆 libic 的座位不是同一套系统。卡里只取一次「当前/最近预约」，
 * 其余服务行保持纯目录，不逐行预取状态；摘要卡失败只隐藏这张卡，不影响目录。
 */
@Composable
fun WslMenuScreen(nav: NavController) {
    val ctx = LocalContext.current
    val vm: WslMenuViewModel = viewModel()
    // 滚动状态提到页面壳这一层：大标题折叠需要它判断「还有没有可滚的内容」，
    // 身体仍用同一个 ScrollState 手动滚，不能换回 verticalScroll（否则壳拿不到滚动量）。
    val scroll = rememberScrollState()
    val dark = CouiTheme.isDark

    /*
     * 微生活必须先绑定：未绑定时进「川师微生活」不能先落到服务大厅再显示「未绑定」，
     * 而是直接去微信授权页。用 popUpTo 把空的大厅从栈里换掉，避免按返回又回到这里
     * 再次触发跳转（来回打转）。
     */
    var sessionChecked by remember { mutableStateOf(false) }
    var hasWslSession by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        val bound = withContext(Dispatchers.IO) { WslSessionStore.load(ctx) != null }
        hasWslSession = bound
        sessionChecked = true
        if (!bound) {
            nav.navigate("wsl/bind") {
                popUpTo("wsl") { inclusive = true }
                launchSingleTop = true
            }
        }
    }

    if (!sessionChecked || !hasWslSession) {
        ScnuPage(
            title = "川师微生活",
            wideMaxWidth = 1100.dp,
            subtitle = "后勤服务大厅",
            onBack = { nav.navigateUp() },
        ) { padding ->
            Box(
                Modifier.fillMaxSize().padding(padding),
                contentAlignment = Alignment.Center,
            ) {
                ScnuStateView(
                    title = if (sessionChecked) "正在前往微信绑定" else "正在检查绑定",
                    loading = true,
                )
            }
        }
        return
    }

    LaunchedEffect(Unit) {
        vm.load(ctx)
        vm.loadSeat(ctx)
    }
    // 从座位页/我的预约返回时复检一次摘要（app 从后台回来也会走到这里）；目录不跟着重拉
    ScnuResumeRefresh { vm.loadSeat(ctx, force = true) }

    ScnuPage(
        title = "川师微生活",
        subtitle = "后勤服务大厅",
        onBack = { nav.navigateUp() },
        canScroll = { scroll.maxValue > 0 },
        // 目录是密排卡片，滚过大标题时要盖住：浅色 0.86 / 深色 0.90，避免文字与卡片互相干扰
        topBarMaskAlpha = 0.98f,
        actions = {
            // 未绑定/换绑入口常驻：座位摘要卡失败时也能进绑定页
            ScnuTopTextAction(text = "绑定", onClick = { nav.navigate("wsl/bind") })
            ScnuTopBarAction(
                icon = Icons.Filled.Refresh,
                contentDescription = "刷新服务列表",
                onClick = {
                    vm.load(ctx, force = true)
                    vm.loadSeat(ctx, force = true)
                },
            )
        },
    ) { padding ->
        when {
            // 2.2.2：首帧必须按「正在读」画。加载是在 `LaunchedEffect` 里发起的，晚于首帧，
            // 所以以前第一次进这一页会先闪一下红色的「服务目录读取失败」再变成转圈 ——
            // 用户看到的就是「初次打开有 bug」。判据与智能用电页一致：还没 started 就是加载。
            (!vm.started || vm.loading) && vm.categories.isEmpty() -> Box(
                Modifier.fillMaxSize().padding(padding),
                contentAlignment = Alignment.Center,
            ) { ScnuStateView(title = "正在读取服务列表", loading = true) }

            vm.categories.isEmpty() -> Box(
                Modifier.fillMaxSize().padding(padding),
                contentAlignment = Alignment.Center,
            ) {
                ScnuStateView(
                    title = "服务目录读取失败",
                    body = vm.error ?: "暂时拿不到服务目录。",
                    isError = true,
                    actionLabel = RETRY,
                    onAction = { vm.load(ctx, force = true) },
                )
            }

            else -> MenuList(
                categories = vm.categories,
                seatSummary = vm.seatSummary,
                seatStale = vm.seatStale,
                refreshing = vm.loading,
                scroll = scroll,
                padding = padding,
                onOpen = { item -> openItem(nav, item) },
                onSeatView = { nav.navigate("wsl/seat/orders") },
                onSeatBook = { nav.navigate("wsl/seat") },
                onSeatRetry = { vm.loadSeat(ctx, force = true) },
                onSeatBind = { nav.navigate("wsl/bind") },
                onWebHall = { nav.navigate("wsl/hall") },
            )
        }
    }
}

@Composable
private fun MenuList(
    categories: List<WslMenuCategory>,
    seatSummary: SeatSummaryUi,
    seatStale: Boolean,
    refreshing: Boolean,
    scroll: ScrollState,
    padding: PaddingValues,
    onOpen: (WslMenuItem) -> Unit,
    onSeatView: () -> Unit,
    onSeatBook: () -> Unit,
    onSeatRetry: () -> Unit,
    onSeatBind: () -> Unit,
    onWebHall: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Column(
        Modifier
            .fillMaxSize()
            // 底栏是浮层：底部让位不裁视口，改成滚动内容末尾的空白（见下面的 Spacer）。
            .padding(padding.withoutBottom(LocalLayoutDirection.current))
            .couiVerticalScroll(scroll)
            .padding(horizontal = ScnuGeometry.PageMargin)
            .padding(top = ScnuSpace.xs, bottom = ScnuSpace.xl),
    ) {
        // 顶栏是浮层：首项前补栏高，滚动时内容从栏下穿过（模糊才有东西可糊）。
        Spacer(Modifier.height(LocalScnuTopBarInset.current))
        if (refreshing) {
            ScnuNotice(text = "正在刷新目录", tone = ScnuNoticeTone.Info)
            Spacer(Modifier.height(ScnuSpace.s))
        }
        // 只有「读取中 / 未绑定 / 有预约」才占位：无预约与读取失败都整卡隐藏，不留空壳
        val showSeatCard = when (val state = seatSummary) {
            SeatSummaryUi.Loading, SeatSummaryUi.Unbound -> true
            is SeatSummaryUi.Ready -> state.order != null
            SeatSummaryUi.Failed -> false
        }
        if (showSeatCard) {
            SeatSummaryCard(
                state = seatSummary,
                stale = seatStale,
                onView = onSeatView,
                onBook = onSeatBook,
                onRetry = onSeatRetry,
                onBind = onSeatBind,
            )
            Spacer(Modifier.height(ScnuSpace.m))
        }
        categories.forEach { category ->
            ScnuGroup(
                title = category.name,
                headerAction = {
                    Text(
                        "${category.items.size} 项",
                        style = ScnuType.Caption,
                        color = cs.onSurfaceVariant,
                        maxLines = 1,
                    )
                },
            ) {
                category.items.forEachIndexed { index, item ->
                    if (index > 0) ScnuDivider(startIndent = 56.dp)
                    ScnuRow(
                        title = item.name,
                        icon = iconOf(item),
                        iconTint = cs.primary,
                        trailing = {
                            Icon(
                                Icons.Filled.ChevronRight,
                                contentDescription = null,
                                tint = cs.onSurfaceVariant,
                                modifier = Modifier.size(20.dp),
                            )
                        },
                        onClick = { onOpen(item) },
                    )
                }
            }
            Spacer(Modifier.height(ScnuSpace.m))
        }
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            ScnuPrimaryButton(
                text = "网页版",
                onClick = onWebHall,
                variant = ScnuButtonVariant.Text,
            )
        }
            // 底栏是浮层：末尾补一段栏高，最后一项才不会停在栏下面。
            Spacer(Modifier.height(LocalScnuNavBarInset.current))
    }
}

/**
 * 摘要卡的四种显示态。列表层只渲染 `Loading` / `Unbound` / `Ready(order != null)`；
 * `Failed` 与「无预约」都整卡隐藏、不占位。
 */
internal sealed interface SeatSummaryUi {
    data object Loading : SeatSummaryUi
    data object Unbound : SeatSummaryUi
    data object Failed : SeatSummaryUi
    data class Ready(val order: SeatOrder?) : SeatSummaryUi
}

/**
 * 「我的座位预约」摘要卡。
 *
 * 数据只有一份（当前/最近一条），入口两个：「查看」去我的预约，「去预约」去选座。
 * 图标用本地 `EventSeat`，语义上是微生活青橄榄座位，**不是**图书馆 libic 的空间座位。
 */
@Composable
private fun SeatSummaryCard(
    state: SeatSummaryUi,
    stale: Boolean,
    onView: () -> Unit,
    onBook: () -> Unit,
    onRetry: () -> Unit,
    onBind: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val badge: String? = when (state) {
        SeatSummaryUi.Unbound -> WSL_UNBOUND_BADGE
        SeatSummaryUi.Loading -> LOADING_INLINE
        SeatSummaryUi.Failed -> null
        is SeatSummaryUi.Ready -> state.order?.let { seatStatusText(it) }
    }
    val actions: (@Composable () -> Unit)? = if (state is SeatSummaryUi.Ready || state is SeatSummaryUi.Unbound) {
        {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (state is SeatSummaryUi.Unbound) {
                    ScnuPrimaryButton(
                        text = "微信绑定",
                        onClick = onBind,
                        variant = ScnuButtonVariant.Text,
                    )
                    ScnuPrimaryButton(
                        text = RETRY,
                        onClick = onRetry,
                        variant = ScnuButtonVariant.Text,
                    )
                }
                val hasOrder = (state as? SeatSummaryUi.Ready)?.order != null
                if (hasOrder) {
                    ScnuPrimaryButton(
                        text = "查看",
                        onClick = onView,
                        variant = ScnuButtonVariant.Text,
                    )
                }
                if (state is SeatSummaryUi.Ready) {
                    ScnuPrimaryButton(
                        text = "去预约",
                        onClick = onBook,
                        variant = ScnuButtonVariant.Text,
                    )
                }
            }
        }
    } else {
        null
    }

    ScnuDataCard(
        header = {
            Icon(
                Icons.Filled.EventSeat,
                contentDescription = null,
                tint = cs.primary,
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(ScnuSpace.xs))
            Text(
                "我的座位预约",
                style = ScnuType.RowTitle,
                color = cs.onSurface,
                maxLines = 1,
                modifier = Modifier.weight(1f),
            )
            if (badge != null) ScnuBadge(text = badge, tone = seatBadgeTone(state))
        },
        footer = actions,
    ) {
        when (state) {
            SeatSummaryUi.Loading -> Text(
                "正在读取你的座位预约…",
                style = ScnuType.RowSummary,
                color = cs.onSurfaceVariant,
            )

            SeatSummaryUi.Unbound -> {
                Text(
                    WSL_UNBOUND_HINT,
                    style = ScnuType.RowSummary,
                    color = cs.onSurfaceVariant,
                )
                Spacer(Modifier.height(ScnuSpace.xxs))
                Text(
                    "微信授权后自动完成",
                    style = ScnuType.RowSummary,
                    color = cs.onSurfaceVariant,
                )
            }

            SeatSummaryUi.Failed -> Unit

            // 卡片只在有预约时出现（无预约已整卡隐藏），这里 order 必不为空
            is SeatSummaryUi.Ready -> state.order?.let { order ->
                Text(
                    listOf(order.building, order.room, "${order.seatNo} 号座")
                        .filter { it.isNotBlank() }
                        .joinToString(" · "),
                    style = ScnuType.RowTitle,
                    color = cs.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(ScnuSpace.xxs))
                Text(
                    seatTimeText(order),
                    style = ScnuType.RowSummary,
                    color = cs.onSurfaceVariant,
                )
                if (stale) {
                    Spacer(Modifier.height(ScnuSpace.xxs))
                    Text(
                        "刷新失败，显示上次结果",
                        style = ScnuType.Caption,
                        color = cs.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

private fun seatBadgeTone(state: SeatSummaryUi): ScnuBadgeTone = when (state) {
    SeatSummaryUi.Loading, SeatSummaryUi.Unbound -> ScnuBadgeTone.Muted
    SeatSummaryUi.Failed -> ScnuBadgeTone.Muted
    is SeatSummaryUi.Ready -> state.order?.let { seatStatusTone(it) } ?: ScnuBadgeTone.Neutral
}

/** 状态文案的五枚举取共享常量（COPY_TRIM_PLAN A8，与 SeatScreens 同一份来源）。 */
private fun seatStatusText(order: SeatOrder): String = when (order.status) {
    0 -> if (order.canSignIn) SeatOrderStatusLabel.WAIT_SIGN_IN.text else "未到签到时间"
    1 -> if (order.canSignOut) SeatOrderStatusLabel.WAIT_SIGN_OUT.text else "使用中"
    2 -> SeatOrderStatusLabel.DONE.text
    -1 -> SeatOrderStatusLabel.CANCELED.text
    -2 -> SeatOrderStatusLabel.EXPIRED.text
    else -> when {
        order.signedIn && order.signedOut -> SeatOrderStatusLabel.DONE.text
        order.canSignOut -> SeatOrderStatusLabel.WAIT_SIGN_OUT.text
        order.canSignIn -> SeatOrderStatusLabel.WAIT_SIGN_IN.text
        else -> "未开始"
    }
}

/** 状态徽标配色与我的预约页一致：进行中 Accent、过期 Error、结束/取消 Muted。 */
private fun seatStatusTone(order: SeatOrder): ScnuBadgeTone = when (order.status) {
    0, 1 -> ScnuBadgeTone.Accent
    -2 -> ScnuBadgeTone.Error
    2, -1 -> ScnuBadgeTone.Muted
    else -> ScnuBadgeTone.Neutral
}

/** `2026-11-07T14:00:00` → `11-07 14:00 – 16:00`（跨天时两端都带日期）。 */
private fun seatTimeText(order: SeatOrder): String {
    val start = order.start.replace('T', ' ')
    val end = order.end.replace('T', ' ')
    if (start.length < 16 || end.length < 16) return "$start – $end"
    val startText = start.substring(5, 16)
    val endText = if (start.take(10) == end.take(10)) end.substring(11, 16) else end.substring(5, 16)
    return "$startText – $endText"
}

private fun parseSeatTime(value: String): LocalDateTime? =
    runCatching { LocalDateTime.parse(value) }.getOrNull()

/**
 * 「当前/最近」一条，只认**还没走完**的预约：
 * 1. 进行中（已在时间窗内、状态 0/1）里选开始最晚的一条；
 * 2. 否则取最近一条还没结束的待签到；
 * 3. 都没有就取状态 0/1 里开始最晚的一条。
 *
 * **已取消(-1)、已完成(2)、过期未签到(-2) 一律不参与**：它们不是「待办预约」，
 * 展示在微生活首页只会让人误以为还有一条要处理。没有任何活跃预约时返回 null，
 * 摘要卡整张隐藏（不显示「暂无预约」，目录直接往上顶）。
 * 纯本地排序，不为此多发请求。
 */
private fun focusSeatOrder(orders: List<SeatOrder>): SeatOrder? {
    if (orders.isEmpty()) return null
    val now = LocalDateTime.now()
    // 0 待签到 / 1 未签退；-1 已取消、2 已完成、-2 过期都不显示。
    val live = orders.filter { it.status == 0 || it.status == 1 }
    if (live.isEmpty()) return null
    val started = live
        .filter { order ->
            val start = parseSeatTime(order.start)
            val end = parseSeatTime(order.end)
            start != null && end != null && !start.isAfter(now) && end.isAfter(now)
        }
        .maxByOrNull { parseSeatTime(it.start) ?: LocalDateTime.MIN }
    if (started != null) return started
    val upcoming = live
        .filter { order -> parseSeatTime(order.start)?.isAfter(now) == true }
        .minByOrNull { parseSeatTime(it.start) ?: LocalDateTime.MAX }
    if (upcoming != null) return upcoming
    return live.maxByOrNull { parseSeatTime(it.start) ?: LocalDateTime.MIN }
}

/**
 * 入口图标按名字映射到本地图标库——接口里的 `logo` 是 OSS 上的 png（还是 http），
 * 拉远程图既要额外依赖又会在暗色/离线时露馅；本地图标才和 APP 其它页统一。
 */
private fun iconOf(item: WslMenuItem): ImageVector = when {
    item.name.contains("报修") -> Icons.Filled.Build
    item.name.contains("用电") -> Icons.Filled.Bolt
    item.name.contains("公车") -> Icons.Filled.DirectionsBus
    item.name.contains("监督") -> Icons.Filled.Visibility
    item.name.contains("座位") -> Icons.Filled.EventSeat
    item.name.contains("公寓管理") -> Icons.Filled.Home
    item.name.contains("公寓") -> Icons.Filled.Home
    item.name.contains("门禁") -> Icons.Filled.Lock
    item.name.contains("巡检") -> Icons.Filled.FactCheck
    item.name.contains("智小狮") -> Icons.Filled.SmartToy
    item.name.contains("医院") -> Icons.Filled.LocalHospital
    item.name.contains("云印") -> Icons.Filled.Print
    item.name.contains("一卡通") -> Icons.Filled.CreditCard
    item.name.contains("洗衣") -> Icons.Filled.LocalLaundryService
    item.name.contains("云餐") -> Icons.Filled.Restaurant
    item.name.contains("跳蚤") -> Icons.Filled.Storefront
    item.name.contains("易趣") -> Icons.Filled.ShoppingBag
    item.name.contains("教室") -> Icons.Filled.Schedule
    item.name.contains("课表") -> Icons.Filled.CalendarMonth
    item.name.contains("校历") -> Icons.Filled.DateRange
    else -> Icons.Filled.Apps
}

/**
 * 点一条入口：
 * 1. 指向 jwcxk federation 的（智慧教室三条）→ 原生路由，标题与能力都在 APP 内；
 * 2. 其余 → `wsl/app/{id}`，由该页拼上 `tenantCode/userCode/point_url` 再加载。
 */
private fun openItem(nav: NavController, item: WslMenuItem) {
    val native = nativeRoute(item)
    if (native != null) {
        if (native == "schedule") {
            // 课表 2.1.0 起并入首页：按 tab 语义切回首页，不要在大厅上再压一层
            nav.navigate("home") {
                popUpTo("home") { inclusive = false }
                launchSingleTop = true
            }
        } else {
            nav.navigate(native)
        }
        return
    }
    nav.navigate("wsl/app/${item.id}")
}

/**
 * 已经做成原生页的入口。判据是「域名 + 名字」，不按菜单 id——id 是租户配置里的自增主键，
 * 换租户/重配就会变。新增原生化入口时只加这里一行。
 */
private fun nativeRoute(item: WslMenuItem): String? {
    // 用清洗后的地址：rawUrl 里可能带 BOM（实测「智能用电」尾部就有），会把 host 判断搞错
    val url = item.launchUrl ?: return null
    val host = WslMenuParser.hostOf(url) ?: return null
    // 智慧教室三条：url 完全相同（jwcxk 联邦回调），只能按名字区分
    if (host == "jwcxk.sicnu.edu.cn") {
        return when {
            item.name.contains("空闲教室") -> "roomfree"
            item.name.contains("课表") -> "schedule"
            item.name.contains("校历") -> "calendar"
            else -> null
        }
    }
    // 智能用电（能慧通）：electricity-api 的 /v1/wap/* 已逆向，见 scnu-wsl/apps/electricity/API.md
    if (host == "electricity-wap.sicnu.edu.cn") return "wsl/electricity"
    // 报修服务（智能报修）：/api/wechat/* 已逆向，见 scnu-wsl/apps/repair/API.md
    if (host == "intelligent-maintenance.sicnu.edu.cn") return "wsl/repair"
    // 服务监督（后勤投诉建议信息流，域名是历史遗留）：见 scnu-wsl/apps/supervision/API.md
    if (host == "bus-appointment-wap.sicnu.edu.cn") return "wsl/supervision"
    // 图书馆座位预约：同域还有「老一卡通」，靠路径区分（座位走 /weixin/）
    if (host == "library-reservation.sicnu.edu.cn" &&
        url.contains("/weixin/") && !url.contains("lounge")
    ) {
        return "wsl/seat"
    }
    return null
}

internal class WslMenuViewModel : ViewModel() {
    var categories by mutableStateOf<List<WslMenuCategory>>(emptyList())
        private set
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    /** 摘要卡状态；读取失败或无预约时由页面整张隐藏，不影响目录 */
    var seatSummary by mutableStateOf<SeatSummaryUi>(SeatSummaryUi.Loading)
        private set

    /** 刷新失败但手里还有上次结果时为真（旧值继续上屏 + 卡片内一行提示） */
    var seatStale by mutableStateOf(false)
        private set

    /** 是否已经发起过一次目录加载。首帧靠它区分「还没开始」与「真的失败了」。 */
    var started by mutableStateOf(false)
        private set
    private var seatStarted = false
    private var seatLoading = false

    /**
     * 目录是否对管理员展示（2.2.18）。
     *
     * 非管理员看不到「智慧生活」那一类（见 `WslMenuParser.ADMIN_ONLY_CATEGORIES`）。
     * 判据在 [load] 里算一次并缓存 —— `AdminGate.visible` 会读 Keystore 里的云端 role，
     * 不该每帧重算；身份变动时页面会重建 VM（换账号会重建整棵树），不需要实时跟随。
     */
    private var admin = true

    private fun applyRaw(list: List<WslMenuCategory>) {
        categories = WslMenuParser.visibleCategories(list, admin)
    }

    fun load(ctx: Context, force: Boolean = false) {
        if (loading) return
        if (started && !force && categories.isNotEmpty()) return
        started = true
        admin = runCatching { AdminGate.visible(ctx) }.getOrDefault(false)
        // 有缓存先上屏，再决定要不要联网（与其它页「先缓存后刷新」一致）
        if (categories.isEmpty()) applyRaw(WslMenuRepository.cached(ctx).orEmpty())
        loading = true
        error = null
        viewModelScope.launch {
            WslMenuRepository.load(ctx, force)
                .onSuccess { applyRaw(it); error = null }
                .onFailure {
                    error = "读取失败，请重试"
                }
            loading = false
        }
    }


    /**
     * 摘要卡取数：微生活青橄榄座位（`SeatClient`），不走 libic。
     *
     * 只读一次「我的预约」并挑出当前/最近一条；目录的其它行不预取任何状态。
     * 未绑定 → 显示「未绑定」引导；读失败且手里没有旧值 → 整卡隐藏。
     */
    fun loadSeat(ctx: Context, force: Boolean = false) {
        if (seatLoading) return
        if (seatStarted && !force && seatSummary is SeatSummaryUi.Ready) return
        seatStarted = true
        seatLoading = true
        if (seatSummary !is SeatSummaryUi.Ready) seatSummary = SeatSummaryUi.Loading
        viewModelScope.launch {
            val session = withContext(Dispatchers.IO) { WslSessionStore.load(ctx) }
            if (session == null) {
                seatSummary = SeatSummaryUi.Unbound
                seatStale = false
                seatLoading = false
                return@launch
            }
            val today = LocalDate.now()
            runCatching {
                val user = SeatClient.auth(session.userCode)
                // 近 7 天 + 明天：够覆盖「进行中 / 最近一次」，不为此翻页
                SeatClient.myOrders(
                    token = user.token,
                    startDate = today.minusDays(7).toString(),
                    endDate = today.plusDays(1).toString(),
                    page = 1,
                )
            }.onSuccess { orders ->
                seatSummary = SeatSummaryUi.Ready(focusSeatOrder(orders))
                seatStale = false
            }.onFailure {
                // 有旧值就留着（与「缓存先上、刷新失败保留」一致），没有就隐藏整卡
                seatStale = seatSummary is SeatSummaryUi.Ready
                if (seatSummary !is SeatSummaryUi.Ready) seatSummary = SeatSummaryUi.Failed
            }
            seatLoading = false
        }
    }
}
