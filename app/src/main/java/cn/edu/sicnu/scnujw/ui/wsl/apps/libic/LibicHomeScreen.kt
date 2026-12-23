package cn.edu.sicnu.scnujw.ui.wsl.apps.libic

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import com.itos.coui.scroll.couiVerticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import androidx.navigation.compose.currentBackStackEntryAsState
import cn.edu.sicnu.scnujw.core.wsl.libic.CampusAvailability
import cn.edu.sicnu.scnujw.core.wsl.libic.LibicAutoLogin
import cn.edu.sicnu.scnujw.core.wsl.libic.LibicAutoLoginResult
import cn.edu.sicnu.scnujw.core.wsl.libic.LibicClient
import cn.edu.sicnu.scnujw.core.wsl.libic.LibicException
import cn.edu.sicnu.scnujw.core.wsl.libic.LibicSession
import cn.edu.sicnu.scnujw.core.wsl.libic.LibicStatusRepository
import cn.edu.sicnu.scnujw.core.wsl.libic.LibicStatusSnapshot
import cn.edu.sicnu.scnujw.core.wsl.libic.MyReservation
import cn.edu.sicnu.scnujw.core.wsl.libic.Notice
import cn.edu.sicnu.scnujw.core.wsl.libic.ResvStatus
import cn.edu.sicnu.scnujw.core.wsl.libic.resvStatusLabel
import cn.edu.sicnu.scnujw.ui.common.CANCEL
import cn.edu.sicnu.scnujw.ui.common.ScnuBadge
import cn.edu.sicnu.scnujw.ui.common.ScnuBadgeTone
import cn.edu.sicnu.scnujw.ui.common.ScnuButtonVariant
import cn.edu.sicnu.scnujw.ui.common.ScnuDataCard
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
import cn.edu.sicnu.scnujw.ui.common.ScnuRow
import cn.edu.sicnu.scnujw.ui.common.ScnuTopTextAction
import cn.edu.sicnu.scnujw.ui.theme.ScnuGeometry
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpace
import cn.edu.sicnu.scnujw.ui.theme.ScnuType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** libic 两个免登录接口之间的最小间隔：服务端限流阈值实测约 2.5 秒（API.md §2.2.1）。 */
internal const val LIBIC_CALL_GAP_MS = 2_500L

/** libic 移动端（`mobile.html` 是 SPA 外壳，`#/ic/reserveList` 是座位列表页）。 */
private const val LIBIC_MOBILE_URL = "https://libic.sicnu.edu.cn/mobile.html#/ic/reserveList"

/** 座位页路由：roomId=0 表示不指定房间，由座位页自己选；name 走路由默认值。 */
private const val LIBIC_SEAT_ROUTE = "libic/seat/0"

private const val LIBIC_LOGIN_ROUTE = "libic/login"
private const val LIBIC_ORDERS_ROUTE = "libic/orders"

/** 首页通知默认只露 3 条，再点「查看全部」原地展开（PAGE_LAYOUTS §6.1）。 */
private const val NOTICE_PREVIEW_COUNT = 3

/** 「我的预约」卡：最近一条置顶 + 最多再列 2 条仍存在的预约（§6.1）。 */
private const val UPCOMING_EXTRA_COUNT = 2

/** 「最近预约历史」卡最多露 3 条，其余进 `libic/orders`（§6.1）。 */
private const val HISTORY_PREVIEW_COUNT = 3

/** 预约卡空态的最小高度：没有预约 / 没有历史 / 还在读取时也占住一张行的高度。 */
private val RESERVATION_EMPTY_MIN_HEIGHT = 64.dp

private val NOTICE_TIME_FMT: DateTimeFormatter =
    DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.CHINA)

/** 通知时间：epoch 毫秒 → 本地 `yyyy-MM-dd HH:mm`；缺失（0）返回空串，由调用方决定是否显示。 */
internal fun noticeTime(epochMs: Long): String =
    if (epochMs <= 0L) "" else Instant.ofEpochMilli(epochMs)
        .atZone(ZoneId.systemDefault())
        .format(NOTICE_TIME_FMT)

/**
 * 首页与详情页共享的通知缓存：列表页拿到 15 条后，详情页直接用，避免再打一次限流接口。
 * 仅存进程内（不做持久化），也刻意不落盘——正文里可能包含联系方式等个人数据。
 */
internal object LibicNoticeCache {
    var notices: List<Notice> = emptyList()

    /**
     * 最近一次**成功**刷新通知的本地日期（进程内）。
     *
     * null = 本进程还没成功刷新过（详情页命中缓存不算）：首页据此保证「同一天只自动联网一次」，
     * 跨天进入时重新拉取；失败不写这个值，下次进入仍会重试。
     */
    @Volatile
    var lastSuccessDate: LocalDate? = null

    fun find(uuid: String): Notice? = notices.firstOrNull { it.uuid == uuid }
}

/**
 * 限流重试：`code=1 请求频繁` 时按 API.md §2.2.1 的阈值等一轮再试一次；
 * 其它业务错误（300/302/500…）原样抛出，让页面显示服务端给的中文原因。
 */
internal suspend fun <T> libicWithRateRetry(block: suspend () -> T): T {
    return try {
        block()
    } catch (e: LibicException) {
        if (!e.rateLimited) throw e
        delay(LIBIC_CALL_GAP_MS)
        block()
    }
}

/** 页面上的错误文案：服务端 message 本身是中文，直接拼进固定前缀，不吞掉原因。 */
internal fun libicErrorText(e: Throwable): String = when (e) {
    is LibicException -> when {
        // 本地校验（时间格式、缺参数）不是服务端返回，别写成「图书馆服务返回」
        e.local -> e.message.orEmpty()
        e.rateLimited -> "图书馆服务提示请求过于频繁。"
        e.needReauth -> "图书馆服务认不出当前登录态（${e.message}）。"
        else -> "图书馆服务返回：${e.message}"
    }
    is IOException -> "网络连接失败（${e.message ?: e.javaClass.simpleName}）。"
    else -> "读取失败（${e.javaClass.simpleName}）。"
}

/** 出错后的下一步：限流就等，其它情况先查网络。 */
internal fun libicErrorHint(e: Throwable): String =
    if (e is LibicException && e.rateLimited) {
        "图书馆接口限制请求频率（约 2.5 秒一次），稍等片刻再点「刷新」。"
    } else {
        "检查网络后重试；校园网或移动数据都可以。"
    }

/**
 * 图书馆空间（原生页，route `libic`）——**任务优先**的首屏（PAGE_LAYOUTS §6.1）。
 *
 * 首屏顺序（已登录）：
 *  - 我的预约卡**置顶**：最近一条（日期 / 时间 / 房间 / 座位 / 状态）+ 最多再列 2 条仍存在的预约，
 *    无预约时只写「暂无预约」并保留固定高度；「预约座位」主按钮在这张卡里，空态也显示；
 *  - 全馆实时空位条（compact）：一行「全馆 空 N / 用 M」+ 新鲜度，下面按校区列余位
 *    （`seatMenu` 失败只隐藏校区行，不影响全馆 / 预约）；
 *  - 最近预约历史：已结束 / 已签退 / 违约等，按开始时间倒序最多 3 条，空态「暂无历史预约」；
 *  - 通知 3 条 +「查看全部」原地展开 → 网页版文字链接（唯一网页版入口，固定在底部）。
 *
 * 未登录：空位条置顶（公开数据），登录提示并入条内；登录过期：错误行 +「重新登录」也在条内。
 * 每次进入 / 返回本页先静默自动登录（[LibicAutoLogin]）：有 `ic-cookie` 就恢复，有 CAS 票据才换票；
 * 失败不弹错、不跳转，直接回落到上面的登录入口。
 *
 * 数据：空位 / 我的预约 / 校区余位都实时，和首页图书馆卡共用 [LibicStatusRepository]
 * （请求合并、≥2.5 秒串行、先上空位后补预约与校区、失败保留旧值）。本页传 `includeCampus = true`，
 * 首页图书馆卡仍是 `includeCampus = false`。通知是第四个接口，排在后面读，只存进程内存
 * （[LibicNoticeCache]），**正文不落盘**。
 *
 * 刷新失败不整页退回加载态：读数留着，错误降级成条内 / 列表上方的一行提示。
 */
@Composable
fun LibicHomeScreen(nav: NavController) {
    val ctx = LocalContext.current
    val vm: LibicHomeViewModel = viewModel()
    val entry by nav.currentBackStackEntryAsState()
    var noticesExpanded by rememberSaveable { mutableStateOf(false) }
    var pendingCancel by remember { mutableStateOf<MyReservation?>(null) }

    // 进入 / 返回本页：ViewModel 先静默自动登录（ic-cookie 恢复 → 有 CAS 票据才换票），
    // 结束后只读一轮数据。自动登录失败不弹错、不跳转，未登录时仍显示「去登录」入口。
    LaunchedEffect(entry) {
        vm.onEnter()
    }

    LaunchedEffect(vm.toast) {
        val message = vm.toast ?: return@LaunchedEffect
        Toast.makeText(ctx, message, Toast.LENGTH_SHORT).show()
        vm.consumeToast()
    }

    // 共享仓库的当前快照：首页 / 图书馆卡 / 本页读的是同一份，先上旧值再更新
    val status by LibicStatusRepository.state.collectAsState()
    // 登录态以会话为准（登录 / 退出 / 过期后下次组合就能反映）；预约数据还要求快照属于同一账号
    val loggedIn = LibicSession.isLoggedIn
    val expired = vm.sessionExpired || status?.expired == true
    val myStatus = status?.takeIf {
        // 过期后这份预约不可信：条内已经给「重新登录」，不再把旧预约摆到首屏
        loggedIn && !expired && it.loggedIn && it.accountNo == LibicSession.accNo
    }
    val upcomingReservations = myStatus?.upcomingReservations.orEmpty()
    val historyReservations = myStatus?.historyReservations.orEmpty()
    val campusAvailability = myStatus?.campusAvailability.orEmpty()
    val campusesLoaded = myStatus?.campusesLoaded == true
    // seatMenu 失败只隐藏校区行（§6.1），不把错误摆到条里；全馆空位与预约不受影响。
    val campusUnavailable = myStatus?.campusError != null
    // 自动登录要求多因子：只给一个入口，点「去验证」才把地址交给 CAS 页，不自动打开 WebView。
    val mfaUrl = (vm.autoLoginResult as? LibicAutoLoginResult.NeedManual)
        ?.url?.takeIf { it.isNotBlank() }
    val seatError = status?.seatError?.let(::libicErrorText)
    // 登录过期已经在条内用「重新登录」表达，不再重复显示一条错误行
    val reservationError = status?.reservationError?.takeUnless { expired }?.let(::libicErrorText)
    val reservationsLoading = loggedIn && !expired &&
        myStatus?.reservationsLoaded != true && reservationError == null

    ScnuPage(
        title = "图书馆",
        wideMaxWidth = 1200.dp,
        onBack = { nav.navigateUp() },
        actions = {
            ScnuTopTextAction(
                text = if (vm.refreshing) "刷新中" else "刷新",
                onClick = { vm.load(force = true) },
                enabled = !vm.refreshing,
            )
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .couiVerticalScroll(rememberScrollState())
                .padding(horizontal = ScnuGeometry.PageMargin),
            verticalArrangement = Arrangement.spacedBy(ScnuSpace.l),
        ) {
            Spacer(Modifier.height(scnuTopInset() + ScnuSpace.xxs))

            // ① 我的预约卡置顶：最近一条 + 最多再列 2 条仍存在的预约 +「预约座位」主按钮。
            // 读取中/失败时保留卡片给反馈；读取完成且没有预约时整卡隐藏（不再显示「暂无预约」）。
            if (loggedIn && !expired) {
                val reservationsLoaded = myStatus?.reservationsLoaded == true
                val showCard = upcomingReservations.isNotEmpty() ||
                    (reservationsLoading && !reservationsLoaded) ||
                    (reservationError != null && !reservationsLoaded)
                if (showCard) {
                    MyReservationsCard(
                        items = upcomingReservations,
                        loaded = reservationsLoaded,
                        loading = reservationsLoading,
                        error = reservationError,
                        onView = { nav.navigate(LIBIC_ORDERS_ROUTE) },
                        onBook = { nav.navigate(LIBIC_SEAT_ROUTE) },
                        onCancel = { pendingCancel = it },
                        onRetry = { vm.load(force = true) },
                    )
                } else if (reservationsLoaded && upcomingReservations.isEmpty()) {
                    // 无预约不显示卡片，但「预约座位」入口不能一起消失
                    ScnuPrimaryButton(
                        text = "预约座位",
                        onClick = { nav.navigate(LIBIC_SEAT_ROUTE) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            // ② 全馆实时空位（公开数据，未登录也读）；一行余位 + 按校区 compact 行
            SeatBar(
                status = status,
                seatError = seatError,
                refreshing = vm.refreshing,
                loggedIn = loggedIn,
                expired = expired,
                campus = campusAvailability,
                campusesLoaded = campusesLoaded,
                campusUnavailable = campusUnavailable,
                mfaUrl = mfaUrl,
                onRetry = { vm.load(force = true) },
                onLogin = { nav.navigate(LIBIC_LOGIN_ROUTE) },
                onVerify = { url -> nav.navigate("libic/cas?url=" + Uri.encode(url)) },
            )

            // ③ 最近预约历史：已结束 / 已签退 / 违约等，最多 3 条
            if (loggedIn && !expired) {
                ReservationHistoryGroup(
                    items = historyReservations,
                    loaded = myStatus?.reservationsLoaded == true,
                    loading = reservationsLoading,
                    error = reservationError,
                    onView = { nav.navigate(LIBIC_ORDERS_ROUTE) },
                )
            }

            // ④ 通知：默认 3 条，「查看全部」原地展开，不新增页面
            NoticesGroup(
                notices = vm.notices,
                loaded = vm.newsLoaded,
                // 空位 / 预约还在排队时通知也还没开始读：这一段算「读取中」，不能显示「读取不到」
                loading = vm.newsLoading || (vm.refreshing && !vm.newsLoaded),
                error = vm.newsError,
                expanded = noticesExpanded,
                onToggle = { noticesExpanded = !noticesExpanded },
                onOpen = { nav.navigate("libic/notice/${Uri.encode(it.uuid)}") },
                onRetry = { vm.retryNotices() },
            )

            // ⑤ 网页版文字链接：写操作失败时的兜底
            Box(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = ScnuGeometry.TouchTarget)
                    .clip(ScnuGeometry.CapsuleShape)
                    .clickable(role = Role.Button) { openLibicWeb(ctx) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "在浏览器打开网页版",
                    style = ScnuType.RowValue,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Spacer(Modifier.height(ScnuSpace.xs))
        }
    }

    pendingCancel?.let { item ->
        CancelReservationDialog(
            item = item,
            onDismiss = { pendingCancel = null },
            onConfirm = {
                pendingCancel = null
                vm.cancel(item)
            },
        )
    }
}

/* ─────────────────────────── ① 我的预约卡 ─────────────────────────── */

@Composable
private fun MyReservationsCard(
    items: List<MyReservation>,
    loaded: Boolean,
    loading: Boolean,
    error: String?,
    onView: () -> Unit,
    onBook: () -> Unit,
    onCancel: (MyReservation) -> Unit,
    onRetry: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    ScnuDataCard(
        header = {
            Text("我的预约", style = ScnuType.RowTitle, color = cs.onSurface)
            Spacer(Modifier.width(ScnuSpace.xs))
            if (items.isNotEmpty()) {
                ScnuBadge("${items.size} 条", tone = ScnuBadgeTone.Accent)
            }
        },
        footer = {
            ScnuPrimaryButton(
                text = "预约座位",
                onClick = onBook,
                modifier = Modifier.fillMaxWidth(),
            )
        },
    ) {
        Spacer(Modifier.height(ScnuSpace.xxs))
        when {
            loading && !loaded -> ReservationHint("正在读取我的预约…", RESERVATION_EMPTY_MIN_HEIGHT)

            error != null && !loaded -> Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = RESERVATION_EMPTY_MIN_HEIGHT),
                verticalArrangement = Arrangement.Center,
            ) {
                ScnuNotice(
                    text = "预约读取失败：$error",
                    tone = ScnuNoticeTone.Error,
                    action = {
                        ScnuPrimaryButton(
                            text = "重试",
                            onClick = onRetry,
                            variant = ScnuButtonVariant.Text,
                        )
                    },
                )
            }

            // 读取完成且没有预约：调用方已整卡隐藏，这里不再保留「暂无预约」空态
            else -> {
                items.first().let { item ->
                    ReservationRow(
                        item = item,
                        onClick = onView,
                        onCancel = { onCancel(item) },
                    )
                }
                items.drop(1).take(UPCOMING_EXTRA_COUNT).forEach { item ->
                    ScnuDivider(startIndent = 0.dp)
                    ReservationRow(
                        item = item,
                        onClick = onView,
                        onCancel = null,
                    )
                }
                if (items.size > 1 + UPCOMING_EXTRA_COUNT) {
                    ScnuDivider(startIndent = 0.dp)
                    ScnuPrimaryButton(
                        text = "查看全部 ${items.size} 条",
                        onClick = onView,
                        modifier = Modifier.fillMaxWidth(),
                        variant = ScnuButtonVariant.Text,
                    )
                }
                if (error != null) {
                    Spacer(Modifier.height(ScnuSpace.xs))
                    ScnuNotice(
                        text = "预约更新失败：$error",
                        tone = ScnuNoticeTone.Error,
                        action = {
                            ScnuPrimaryButton(
                                text = "重试",
                                onClick = onRetry,
                                variant = ScnuButtonVariant.Text,
                            )
                        },
                    )
                }
            }
        }
    }
}

/** Group 内的空态 / 加载态：补齐与行一致的左右内距（ScnuGroup 自身不带内距）。 */
@Composable
private fun GroupHint(text: String, minHeight: Dp) {
    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = ScnuGeometry.CardInset),
    ) {
        ReservationHint(text, minHeight)
    }
}

/** 空态 / 错误态共用：固定最小高度，卡片不因没有内容塌陷。 */
@Composable
private fun ReservationHint(text: String, minHeight: Dp) {
    Box(
        Modifier
            .fillMaxWidth()
            .heightIn(min = minHeight)
            .padding(vertical = ScnuSpace.s),
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(
            text,
            style = ScnuType.RowSummary,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ReservationRow(
    item: MyReservation,
    onClick: () -> Unit,
    onCancel: (() -> Unit)?,
) {
    val cs = MaterialTheme.colorScheme
    val canCancel = onCancel != null && canCancelReservation(item.resvStatus)
    val place = listOf(item.roomName, item.deviceName)
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .joinToString(" · ")
    val timeRange = buildString {
        append(shortDateTime(item.startTime))
        val end = shortTime(item.endTime)
        if (end.isNotBlank()) {
            append("-")
            append(end)
        }
    }
    val statusLabel = item.statusText?.takeIf { it.isNotBlank() }
        ?: item.resvStatus.resvStatusLabel()
    val statusTone = reservationTone(item)

    Column(
        Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = ScnuSpace.s),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                place.ifBlank { "座位 ${item.resvId}" },
                style = ScnuType.RowTitle,
                color = cs.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(ScnuSpace.xs))
            ScnuBadge(statusLabel, tone = statusTone)
        }
        if (timeRange.isNotBlank()) {
            Spacer(Modifier.height(ScnuSpace.xxs))
            Text(
                timeRange,
                style = ScnuType.RowSummary,
                color = cs.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (canCancel) {
            Row(
                Modifier.fillMaxWidth().padding(top = ScnuSpace.xxs),
                horizontalArrangement = Arrangement.End,
            ) {
                ScnuPrimaryButton(
                    text = "取消预约",
                    onClick = { onCancel() },
                    variant = ScnuButtonVariant.Destructive,
                )
            }
        }
    }
}

@Composable
private fun CancelReservationDialog(
    item: MyReservation,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    ScnuDialog(
        visible = true,
        onDismissRequest = onDismiss,
        title = "取消预约",
        message = null,
        confirmText = "确认取消",
        onConfirm = onConfirm,
        destructive = true,
        dismissText = CANCEL,
        content = {
            Text(
                item.deviceName.ifBlank { "座位 ${item.resvId}" },
                style = ScnuType.RowTitle,
                color = cs.onSurface,
            )
            Text(
                buildString {
                    if (item.roomName.isNotBlank()) {
                        append(item.roomName)
                        append(" · ")
                    }
                    append(shortDateTime(item.startTime))
                    append("-")
                    append(shortTime(item.endTime))
                },
                style = ScnuType.Description,
                color = cs.onSurfaceVariant,
            )
            Spacer(Modifier.height(ScnuSpace.m))
            // 规则原文只引用 LibicSeatModels.kt 的 LIBIC_CANCEL_RULE（§C 唯一来源），
            // 长正文最多 2 行 + ellipsis，不撑破确认弹窗。
            Text(
                LIBIC_CANCEL_RULE,
                style = ScnuType.Body,
                color = cs.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        },
    )
}

/* ─────────────────────────── ② 全馆实时空位条 ─────────────────────────── */

/**
 * 全馆实时空位（compact）：一行「全馆 空 N / 用 M」+ 新鲜度，下面按校区展示余位行。
 *
 * 不再用大数字 Hero：首屏主任务是预约，空位只作背景信息。
 * 校区行来自 `seatMenu` 聚合：没有数据时写「按校区读取中…」或直接隐藏，**不伪造**；
 * `seatMenu` 失败也只隐藏这一行，不影响全馆空位与预约。校区刷新失败但仓库里还留着旧校区数字时，
 * 这些旧值不能当实时数据展示：校区行整段隐藏，角标改「校区未更新」而不是「实时」；
 * 全馆总数仍按 `seatError` / `fetchedAt` 的逻辑展示。
 */
@Composable
private fun SeatBar(
    status: LibicStatusSnapshot?,
    seatError: String?,
    refreshing: Boolean,
    loggedIn: Boolean,
    expired: Boolean,
    campus: List<CampusAvailability>,
    campusesLoaded: Boolean,
    campusUnavailable: Boolean,
    mfaUrl: String?,
    onRetry: () -> Unit,
    onLogin: () -> Unit,
    onVerify: (String) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val available = status?.available
    val used = status?.used
    val fetchedAt = status?.fetchedAtMs ?: 0L
    // 校区行只在登录后才有意义（seatMenu 要登录态）；失败 / 无数据都不占位。
    val showCampusLoading = loggedIn && !expired && !campusUnavailable &&
        !campusesLoaded && campus.isEmpty()
    // 校区刷新失败（campusUnavailable）时旧校区数字已不是实时值：整段隐藏，不给旧数字配「实时」。
    val showCampus = loggedIn && !expired && !campusUnavailable && campus.isNotEmpty()
    val showFreshness = fetchedAt > 0L || refreshing

    Column(
        Modifier
            .fillMaxWidth()
            .clip(ScnuGeometry.InnerShape)
            .background(cs.surfaceVariant)
            .padding(horizontal = ScnuGeometry.CardInset, vertical = ScnuSpace.s),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "全馆 空 ${available ?: "—"} / 用 ${used ?: "—"}",
                style = ScnuType.Body,
                color = cs.onSurface,
                modifier = Modifier.weight(1f),
            )
            if (loggedIn && !expired && campusUnavailable) {
                ScnuBadge("校区未更新", tone = ScnuBadgeTone.Muted)
                Spacer(Modifier.width(ScnuSpace.xxs))
            }
            if (showFreshness) {
                ScnuFreshnessPill(
                    freshness = when {
                        refreshing -> ScnuFreshness.Live
                        seatError != null -> ScnuFreshness.Cached
                        else -> ScnuFreshness.Live
                    },
                    atMillis = fetchedAt.takeIf { it > 0L },
                    onRefresh = onRetry,
                    refreshing = refreshing,
                )
            }
        }

        // 首次读取还没回来时补一句人话，避免只有两个破折号
        if (status == null && refreshing) {
            Spacer(Modifier.height(ScnuSpace.xxs))
            Text(
                "正在读取全馆空位…",
                style = ScnuType.Description,
                color = cs.onSurfaceVariant,
            )
        }

        if (showCampus) {
            Spacer(Modifier.height(ScnuSpace.xs))
            campus.forEach { item ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 24.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        item.name,
                        style = ScnuType.Description,
                        color = cs.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(ScnuSpace.s))
                    Text(
                        "空 ${item.available} / ${item.total}",
                        style = ScnuType.Description,
                        color = if (item.available > 0) cs.primary else cs.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
        } else if (showCampusLoading) {
            Spacer(Modifier.height(ScnuSpace.xxs))
            Text(
                "按校区读取中…",
                style = ScnuType.Description,
                color = cs.onSurfaceVariant,
            )
        }

        // 刷新失败：旧值继续上屏，错误只占这一行
        if (seatError != null) {
            Spacer(Modifier.height(ScnuSpace.xs))
            ScnuNotice(
                text = "空位读取失败：$seatError",
                tone = ScnuNoticeTone.Error,
                action = {
                    ScnuPrimaryButton(
                        text = "重试",
                        onClick = onRetry,
                        variant = ScnuButtonVariant.Text,
                    )
                },
            )
        }

        when {
            // CAS 要求多因子：先给验证入口，比「登录已过期」更接近真实下一步（只在点击时进 WebView）
            mfaUrl != null -> {
                Spacer(Modifier.height(ScnuSpace.xs))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "需二次验证",
                        style = ScnuType.RowSummary,
                        color = cs.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    ScnuPrimaryButton(
                        text = "去验证",
                        onClick = { onVerify(mfaUrl) },
                        variant = ScnuButtonVariant.Text,
                    )
                }
            }
            // 登录过期：错误行 +「重新登录」，不单独占一行（PAGE_LAYOUTS §6.1）
            expired -> {
                Spacer(Modifier.height(ScnuSpace.xs))
                ScnuNotice(
                    text = "图书馆登录已过期",
                    tone = ScnuNoticeTone.Error,
                    action = {
                        ScnuPrimaryButton(
                            text = "重新登录",
                            onClick = onLogin,
                            variant = ScnuButtonVariant.Text,
                        )
                    },
                )
            }
            // 未登录：登录提示并入条内；「预约座位」主按钮在登录后的预约卡里
            !loggedIn -> {
                Spacer(Modifier.height(ScnuSpace.xs))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "登录后可预约座位",
                        style = ScnuType.RowSummary,
                        color = cs.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    ScnuPrimaryButton(
                        text = "去登录",
                        onClick = onLogin,
                        variant = ScnuButtonVariant.Text,
                    )
                }
            }
        }
    }
}

/* ─────────────────────────── ③ 最近预约历史 ─────────────────────────── */

/**
 * 已结束 / 已签退 / 违约等历史预约，按开始时间倒序，最多 [HISTORY_PREVIEW_COUNT] 条。
 *
 * 与「我的预约」互斥（[LibicStatusSnapshot.historyReservations]）；空态保留与列表行同高的空间，
 * 「查看全部」进 `libic/orders` 看完整范围。预约读取失败的重试入口只放在上方「我的预约」卡里，
 * 这里不重复一条错误行（同一份请求，不摆两遍）。
 */
@Composable
private fun ReservationHistoryGroup(
    items: List<MyReservation>,
    loaded: Boolean,
    loading: Boolean,
    error: String?,
    onView: () -> Unit,
) {
    ScnuGroup(title = "最近预约历史") {
        when {
            loading && !loaded -> GroupHint("正在读取预约历史…", RESERVATION_EMPTY_MIN_HEIGHT)

            // 同一份预约请求失败：重试入口在「我的预约」卡，这里只说历史没读到，不冒充「没有」
            error != null && !loaded ->
                GroupHint("预约历史暂时读取不到", RESERVATION_EMPTY_MIN_HEIGHT)

            items.isEmpty() -> GroupHint("暂无历史预约", RESERVATION_EMPTY_MIN_HEIGHT)

            else -> {
                items.take(HISTORY_PREVIEW_COUNT).forEachIndexed { index, item ->
                    if (index > 0) ScnuDivider()
                    HistoryRow(item = item, onClick = onView)
                }
                ScnuDivider()
                ScnuPrimaryButton(
                    text = "查看全部",
                    onClick = onView,
                    modifier = Modifier.fillMaxWidth(),
                    variant = ScnuButtonVariant.Text,
                )
            }
        }
    }
}

@Composable
private fun HistoryRow(item: MyReservation, onClick: () -> Unit) {
    val place = listOf(item.roomName, item.deviceName)
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .joinToString(" · ")
    val timeRange = buildString {
        append(shortDateTime(item.startTime))
        val end = shortTime(item.endTime)
        if (end.isNotBlank()) {
            append("-")
            append(end)
        }
    }
    val statusLabel = item.statusText?.takeIf { it.isNotBlank() }
        ?: item.resvStatus.resvStatusLabel()
    ScnuRow(
        title = place.ifBlank { "座位 ${item.resvId}" },
        summary = timeRange,
        onClick = onClick,
        trailing = {
            ScnuBadge(statusLabel, tone = reservationTone(item))
            Spacer(Modifier.width(ScnuSpace.xxs))
            Icon(
                Icons.Filled.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        },
    )
}

/* ─────────────────────────── ④ 通知 ─────────────────────────── */

@Composable
private fun NoticesGroup(
    notices: List<Notice>,
    loaded: Boolean,
    loading: Boolean,
    error: String?,
    expanded: Boolean,
    onToggle: () -> Unit,
    onOpen: (Notice) -> Unit,
    onRetry: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    ScnuGroup(
        title = "图书馆通知",
        headerAction = {
            if (notices.isNotEmpty()) ScnuBadge("${notices.size} 条", tone = ScnuBadgeTone.Muted)
        },
    ) {
        when {
            notices.isNotEmpty() -> {
                if (error != null) {
                    // 刷新失败保留已上屏的列表，只在上面给一行提示
                    Box(Modifier.padding(horizontal = ScnuGeometry.CardInset, vertical = ScnuSpace.xs)) {
                        ScnuNotice(text = "通知更新失败：$error", tone = ScnuNoticeTone.Error)
                    }
                }
                val visible = if (expanded) notices else notices.take(NOTICE_PREVIEW_COUNT)
                visible.forEachIndexed { index, notice ->
                    if (index > 0) ScnuDivider()
                    NoticeRow(notice) { onOpen(notice) }
                }
                if (notices.size > NOTICE_PREVIEW_COUNT) {
                    ScnuDivider()
                    ScnuPrimaryButton(
                        text = if (expanded) "收起" else "查看全部",
                        onClick = onToggle,
                        modifier = Modifier.fillMaxWidth(),
                        variant = ScnuButtonVariant.Text,
                    )
                }
            }
            // 「真的没有」和「这次没读到」分开说：没读到不能显示「暂无通知」
            loading -> GroupHint("正在读取图书馆通知…", RESERVATION_EMPTY_MIN_HEIGHT)
            !loaded -> Box(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = ScnuGeometry.CardInset, vertical = ScnuSpace.s),
            ) {
                ScnuNotice(
                    text = error ?: "通知读取失败",
                    tone = ScnuNoticeTone.Error,
                    action = {
                        ScnuPrimaryButton(
                            text = "重试",
                            onClick = onRetry,
                            variant = ScnuButtonVariant.Text,
                        )
                    },
                )
            }
            else -> GroupHint("暂无图书馆通知", RESERVATION_EMPTY_MIN_HEIGHT)
        }
    }
}

@Composable
private fun NoticeRow(notice: Notice, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val time = noticeTime(notice.gmtCreate)
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = ScnuGeometry.CardInset, vertical = ScnuSpace.s),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                notice.title.ifBlank { "无标题通知" },
                style = ScnuType.RowTitle,
                color = cs.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (notice.top || time.isNotBlank()) {
                Spacer(Modifier.height(ScnuSpace.xxs))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (notice.top) {
                        ScnuBadge("置顶", tone = ScnuBadgeTone.Accent)
                        if (time.isNotBlank()) Spacer(Modifier.width(ScnuSpace.xs))
                    }
                    if (time.isNotBlank()) {
                        Text(
                            time,
                            style = ScnuType.Description,
                            color = cs.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        Spacer(Modifier.width(ScnuSpace.xs))
        Icon(
            Icons.Filled.ChevronRight,
            contentDescription = null,
            tint = cs.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
    }
}

private fun reservationTone(item: MyReservation): ScnuBadgeTone = when {
    item.resvStatus and ResvStatus.VIOLATION != 0 -> ScnuBadgeTone.Error
    item.resvStatus and (ResvStatus.FINISHED or ResvStatus.CHECKED_OUT) != 0 -> ScnuBadgeTone.Muted
    else -> ScnuBadgeTone.Accent
}

/* ─────────────────────────── 网页版 ─────────────────────────── */

/**
 * libic 与微生活是两套独立系统（libic 用图书馆本地账号 + ic-cookie），交给系统浏览器打开移动端。
 */
private fun openLibicWeb(ctx: Context) {
    val ok = runCatching {
        ctx.startActivity(
            Intent(Intent.ACTION_VIEW, Uri.parse(LIBIC_MOBILE_URL))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        true
    }.getOrDefault(false)
    if (!ok) Toast.makeText(ctx, "没有找到可打开网页的浏览器", Toast.LENGTH_SHORT).show()
}

/* ─────────────────────────── 状态 ─────────────────────────── */

/**
 * 首页状态：
 *  - 进入页面先静默自动登录（[LibicAutoLogin]），结束后再读数据；登录期间按骨架 / 旧快照展示，
 *    失败不打扰用户，页面保留「去登录」入口。
 *  - 空位 / 我的预约 / 校区余位：**不自己发请求**，统一走 [LibicStatusRepository]（与首页图书馆卡共享、
 *    合并、先空位后预约与校区）；页面直接订阅 `LibicStatusRepository.state`。
 *  - 通知：第四个接口，排在空位 / 预约 / 校区之后读，同一天只自动联网一次（[LibicNoticeCache]），
 *    只留在内存里（不落盘）。
 *  - 取消：写操作，二次确认后执行；结果用 Toast，成功后强制重读预约。
 */
class LibicHomeViewModel : ViewModel() {
    var notices by mutableStateOf(LibicNoticeCache.notices)
        private set

    /** 通知列表是否成功拿到过：用来区分「真的没有通知」和「这次读取失败」。 */
    var newsLoaded by mutableStateOf(LibicNoticeCache.notices.isNotEmpty())
        private set
    var newsLoading by mutableStateOf(false)
        private set
    var newsError by mutableStateOf<String?>(null)
        private set

    /** 空位 / 预约 / 通知的任意一轮读取正在进行（含进入页面时的静默自动登录）。 */
    var refreshing by mutableStateOf(false)
        private set

    /** 本次进入页面的自动登录结论；null = 自动登录还在跑（页面显示骨架 / 旧快照）。 */
    var autoLoginResult by mutableStateOf<LibicAutoLoginResult?>(null)
        private set

    /**
     * 有 ic-cookie 却恢复不出登录态 = 服务端会话过期（实测几小时后失效）。
     *
     * 自动登录还没结束（[autoLoginResult] 为 null）时先不判定，避免进入页面的一瞬闪现「重新登录」。
     */
    val sessionExpired: Boolean
        get() = autoLoginResult != null &&
            autoLoginResult !is LibicAutoLoginResult.LoggedIn &&
            !LibicSession.isLoggedIn &&
            LibicClient.hasSessionCookie()

    /** 写操作结果：一次性 Toast，由页面消费。 */
    var toast by mutableStateOf<String?>(null)
        private set

    /** 取消进行中：防止连点两次提交两条删除请求。 */
    private var cancelBusy = false

    /**
     * 进入 / 返回本页：先静默自动登录（[LibicAutoLogin.ensureLoggedIn]），结束后只读一轮数据。
     *
     * 自动登录期间 `refreshing = true`，页面仍按骨架 / 旧快照展示，不阻塞首屏；登录结果不弹错、
     * 不跳转。登录成功也不再额外重载——紧接着的这一次读取已经带上会话，全程只有一轮请求。
     * 自动登录自身有并发合并与 60 秒失败节流，返回本页不会反复打 CAS。
     */
    fun onEnter() {
        if (refreshing) return
        autoLoginResult = null
        refreshing = true
        viewModelScope.launch {
            autoLoginResult = try {
                LibicAutoLogin.ensureLoggedIn()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                LibicAutoLoginResult.Failed(libicErrorText(e))
            }
            runLoad(force = false)
        }
    }

    fun load(force: Boolean) {
        if (refreshing) return
        refreshing = true
        viewModelScope.launch { runLoad(force) }
    }

    private suspend fun runLoad(force: Boolean) {
        try {
            // 不能在入口用 LibicSession.isLoggedIn 决定：冷启动时 token 已丢、cookie 还在，
            // 仓库会在 load 内部先用 cookie 恢复登录态。这里要始终请求预约；未登录时
            // 仓库自己会跳过预约 / 校区请求，不会多打接口。校区余位只有本页要（首页卡不传）。
            try {
                LibicStatusRepository.load(
                    force = force,
                    includeReservations = true,
                    includeCampus = true,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // 行内提示由快照里的 seatError / reservationError 承担；这里只保证不崩
            }
            loadNotices(force)
        } finally {
            refreshing = false
        }
    }

    fun retryNotices() {
        if (refreshing) return
        refreshing = true
        viewModelScope.launch {
            try {
                loadNotices(force = true)
            } finally {
                refreshing = false
            }
        }
    }

    fun consumeToast() {
        toast = null
    }

    /**
     * 取消预约（首页卡片上的写操作）。
     *
     * 服务端按规则裁决（当日未签到会被拒绝），失败原因原样给到 Toast；成功后强制重读预约，
     * 让卡片立刻消失而不是等窗口过期。
     */
    fun cancel(item: MyReservation) {
        if (cancelBusy) return
        cancelBusy = true
        viewModelScope.launch {
            try {
                LibicClient.cancelReserve(item.resvId, item.uuid)
                toast = "已取消：${item.deviceName.ifBlank { "座位 ${item.resvId}" }}"
                try {
                    LibicStatusRepository.load(
                        force = true,
                        includeReservations = true,
                        includeCampus = true,
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    // 取消成功但重读失败：Toast 已给出结果，下次进入页面会再读
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                val detail = libicErrorText(e)
                toast = if (detail.contains("删除限制")) {
                    "取消失败：$detail（服务端限制 1 天内只能取消 1 条；可到馆签到后再取消）"
                } else {
                    "取消失败：$detail"
                }
            } finally {
                cancelBusy = false
            }
        }
    }

    private suspend fun loadNotices(force: Boolean) {
        // 通知每天只自动更新一次：同一天成功过就复用缓存（详情页的 find 不动）；
        // 跨天进入、手动重试（retryNotices / force = true）仍会真正联网。
        if (!force && newsLoaded && LibicNoticeCache.lastSuccessDate == LocalDate.now()) return
        newsLoading = true
        newsError = null
        try {
            val list = libicWithRateRetry { LibicClient.news() }
            notices = list
            LibicNoticeCache.notices = list
            // 只在成功后盖当天的章；失败不写，下次进入仍会重试。
            LibicNoticeCache.lastSuccessDate = LocalDate.now()
            newsLoaded = true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            // 失败不清空已上屏的通知；newsLoaded 保持原值，空列表时由页面区分「没读到」
            newsError = libicErrorText(e)
        } finally {
            newsLoading = false
        }
    }
}
