package cn.edu.sicnu.scnujw.ui.home

import android.content.Context
import android.widget.Toast
import androidx.annotation.DrawableRes
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.LocalDrink
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Shower
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import cn.edu.sicnu.scnujw.R
import cn.edu.sicnu.scnujw.core.pickup.PickupStatus
import cn.edu.sicnu.scnujw.core.pickup.PickupStatusRepository
import cn.edu.sicnu.scnujw.core.wsl.ServiceSnapshots
import cn.edu.sicnu.scnujw.core.wsl.WslSessionStore
import cn.edu.sicnu.scnujw.core.wsl.electricity.ElectricityBalanceStore
import cn.edu.sicnu.scnujw.core.wsl.electricity.ElectricityClient
import cn.edu.sicnu.scnujw.core.wsl.electricity.ElectricityException
import cn.edu.sicnu.scnujw.core.wsl.electricity.latestReadDate
import cn.edu.sicnu.scnujw.core.wsl.electricity.yesterdaySpend
import cn.edu.sicnu.scnujw.core.wsl.vcard.EpayPortalApi
import cn.edu.sicnu.scnujw.core.wsl.vcard.VcardApi
import cn.edu.sicnu.scnujw.core.zhuli.ZhuliActive
import cn.edu.sicnu.scnujw.core.zhuli.ZhuliBillStore
import cn.edu.sicnu.scnujw.core.zhuli.ZhuliDeviceStore
import cn.edu.sicnu.scnujw.core.zhuli.ZhuliLastBill
import cn.edu.sicnu.scnujw.core.zhuli.ZhuliOrderStore
import cn.edu.sicnu.scnujw.core.zhuli.ZhuliSavedDevice
import cn.edu.sicnu.scnujw.core.zhuli.ZhuliSessionStore
import cn.edu.sicnu.scnujw.core.zhuli.ZhuliWaterRepository
import cn.edu.sicnu.scnujw.feature.shower.ShowerRuntime
import cn.edu.sicnu.scnujw.feature.shower.model.BoundDevice
import cn.edu.sicnu.scnujw.feature.shower.utils.MoneyFormat
import cn.edu.sicnu.scnujw.ui.common.LOADING_INLINE
import cn.edu.sicnu.scnujw.ui.common.RETRY
import cn.edu.sicnu.scnujw.ui.common.ScnuAnchorMenu
import cn.edu.sicnu.scnujw.ui.common.ScnuButtonVariant
import cn.edu.sicnu.scnujw.ui.common.ScnuCouiSwitch
import cn.edu.sicnu.scnujw.ui.common.ScnuDialog
import cn.edu.sicnu.scnujw.ui.common.ScnuDivider
import cn.edu.sicnu.scnujw.ui.common.ScnuGroup
import cn.edu.sicnu.scnujw.ui.common.ScnuMenuEntry
import cn.edu.sicnu.scnujw.ui.common.ScnuNotice
import cn.edu.sicnu.scnujw.ui.common.ScnuNoticeTone
import cn.edu.sicnu.scnujw.ui.common.ScnuPrimaryButton
import cn.edu.sicnu.scnujw.ui.common.ScnuRow
import cn.edu.sicnu.scnujw.ui.common.ScnuSectionTitle
import cn.edu.sicnu.scnujw.ui.common.rememberScnuMenuAnchor
import cn.edu.sicnu.scnujw.ui.common.scnuMenuAnchor
import cn.edu.sicnu.scnujw.ui.pickup.PickupBrand
import cn.edu.sicnu.scnujw.ui.pickup.PickupTab
import cn.edu.sicnu.scnujw.ui.theme.ScnuGeometry
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpace
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext



/*
 * 首页生活服务（COUI 砚光 §5.1 / §7.2）。
 *
 * 六张卡各占一张独立 Group：淋浴、身份码（长卡）、一卡通、图书馆、电费、饮水。顺序完全由
 * `home_cards_v1` 的六项顺序决定，六张卡都能单独拖拽、单独隐藏（不再是「淋浴 / 身份码 / 其余」
 * 三组渲染，见 2026-11-11 交接 §4.2）。
 * 数据与交互全部保留：
 *  - 淋浴：本地运行态 + 钱包；开关直接开/关阀（开阀先确认），多设备可切换；
 *  - 身份码：上半状态（待取件概况），下半「品牌图标 + 文字」入口（京东 / 淘宝 / 顺丰 / 拼多多）；
 *  - 一卡通：电子钱包余额；尾部付款码图标 +「明细」，未绑定微生活去绑定；
 *  - 图书馆：全馆空位 + 我的预约；尾部「预约 / 查看」；
 *  - 电费：余额 + 昨日消费（昨日余额 − 今日余额，本地按读表日存快照）；尾部「账单」。
 *
 * 每项独立 `HomeQuickCardState`、独立请求；失败保留旧值 + 行内 `ScnuNotice`。
 * 编辑态仍由 `home_cards_v1` 的 shower / pickup / vcard / wsl/electricity / water 五项驱动：
 * 长按进入编辑，可拖拽排序、可隐藏（至少保留 1 项可见）。
 */

/**
 * 单卡状态机（PAGE_LAYOUTS §8.1）。`Error` 只用于「从未读到过」；有旧值时降级成 Data + notice。
 * 名字不叫 `CardState`：同包的 `HomeViewModel` 已有顶层 `CardState`，同名会撞 JVM 类名。
 */
internal sealed interface HomeQuickCardState<out T> {
    data object Loading : HomeQuickCardState<Nothing>
    data class Data<T>(
        val value: T,
        val fetchedAt: Long = 0L,
        val stale: Boolean = false,
        val notice: String? = null,
    ) : HomeQuickCardState<T>

    data object LoggedOut : HomeQuickCardState<Nothing>
    data object NotBound : HomeQuickCardState<Nothing>
    data class Error(val message: String) : HomeQuickCardState<Nothing>
}

internal val HomeQuickCardState<*>.dataState: HomeQuickCardState.Data<*>?
    get() = this as? HomeQuickCardState.Data<*>

/** 淋浴：运行态来自本地 [ShowerRuntime]，钱包是网络值。 */
private data class HomeQuickShowerValue(
    val device: BoundDevice,
    /** 全部已绑定设备：多台时行内可直接切换。 */
    val devices: List<BoundDevice>,
    val wallet: Double?,
    val walletAt: Long,
    val walletUnavailable: Boolean,
)

/** 电费：账户余额 + 昨日消费（昨日余额与今日余额的本地差值）。 */
private data class HomeQuickElectricityValue(
    val accountName: String,
    val balance: String,
    val usageLabel: String?,
    val usageAmount: String?,
    val fetchedAt: Long,
)

private data class HomeQuickActionNotice(val text: String, val tone: ScnuNoticeTone)

/** 一卡通：电子钱包余额（实体卡未绑定时 total_balance 恒为 0，只展示 balance）。 */
private data class HomeQuickVcardValue(val balance: String)

/** 住理饮水：余额 + 是否在出水；开关直接复用同一套订单状态机。 */
private data class HomeQuickWaterValue(
    val balance: String?,
    val running: Boolean = false,
    val deviceName: String = "",
)

/** 生活服务行最小高度（§5.1：每行 64dp）。 */
private val ServiceRowMinHeight = 64.dp

/** 有图标列的分隔线缩进 = 卡内距 16 + 图标 24 + 间距 16。 */
private val ServiceDividerIndent = 56.dp

// 2.2.2：Library 去掉了 —— 图书馆整族收进「图书馆服务」子页，首页不再占卡
private enum class HomeQuickCardKind { Shower, Pickup, Vcard, Electricity, Water }

private fun kindOf(id: String): HomeQuickCardKind? = when (id.trim().lowercase()) {
    "shower" -> HomeQuickCardKind.Shower
    "pickup" -> HomeQuickCardKind.Pickup
    "vcard", "wallet" -> HomeQuickCardKind.Vcard
    "wsl/electricity", "electricity" -> HomeQuickCardKind.Electricity
    "water", "zhuli" -> HomeQuickCardKind.Water
    else -> null
}

/** 对外回调统一用首页合同的公共 id（HomeViewModel.quickOrder 的取值）。 */
private fun publicId(kind: HomeQuickCardKind): String = when (kind) {
    HomeQuickCardKind.Shower -> "shower"
    HomeQuickCardKind.Pickup -> "pickup"
    HomeQuickCardKind.Vcard -> "vcard"
    HomeQuickCardKind.Electricity -> "electricity"
    HomeQuickCardKind.Water -> "water"
}

/** `order` 未知项丢弃、同一种卡去重；空 / 全未知时回默认六张（顺序同 HomeCardPrefs）。 */
internal fun normalizeOrder(order: List<String>): List<String> {
    val result = mutableListOf<String>()
    order.forEach { raw ->
        val kind = kindOf(raw) ?: return@forEach
        if (result.none { kindOf(it) == kind }) result += publicId(kind)
    }
    if (result.isNotEmpty()) return result
    return listOf("shower", "pickup", "vcard", "electricity", "water")
}

/**
 * 拖拽落位判定（纯函数，单测直接覆盖）：按原始中心 + 位移取最近的卡片中心。
 *
 * [heightPx] 只返回卡高（不含间距），间距统一按 [gapPx] 累加；未测量的卡由调用方兜底。
 * 各卡高度不同（取件是长卡），所以不能用「固定半高」或「统一 64dp 步长」。
 */
internal fun dragTargetIndex(
    order: List<String>,
    from: Int,
    dragOffsetPx: Float,
    gapPx: Float,
    heightPx: (String) -> Float,
): Int {
    if (from !in order.indices) return from
    val tops = FloatArray(order.size)
    var top = 0f
    order.indices.forEach { index ->
        tops[index] = top
        top += heightPx(order[index]) + gapPx
    }
    fun center(index: Int): Float = tops[index] + heightPx(order[index]) / 2f
    val dragged = center(from) + dragOffsetPx
    var target = from
    var best = Float.MAX_VALUE
    order.indices.forEach { index ->
        val distance = kotlin.math.abs(center(index) - dragged)
        if (distance < best) {
            best = distance
            target = index
        }
    }
    return target
}

/**
 * 生活服务 Group：各行数据各自在独立的 `LaunchedEffect` 里加载。
 *
 * 浏览态整行可点（淋浴/电费进对应服务页，取件按行进应用内对应页签；
 * 只有身份码品牌磁贴才允许拉起外部 App），长按进编辑态；编辑态行内给出上移 / 下移 / 显隐，
 * 长按任意项可拖拽排序。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HomeQuickCards(
    order: List<String>,
    hidden: Set<String>,
    editing: Boolean,
    onBeginEdit: () -> Unit,
    onOrderChange: (List<String>) -> Unit,
    onToggleHidden: (String) -> Unit,
    onOpenShower: () -> Unit,
    onOpenElectricity: () -> Unit,
    onOpenVcard: () -> Unit,
    onOpenVcardCode: () -> Unit,
    onOpenWater: () -> Unit,
    /** 身份码卡头：始终进应用内身份码页，按目标切到对应页签。 */
    onOpenPickup: (String) -> Unit,
    /** 身份码品牌磁贴：京东 / 淘宝 / 顺丰可直接拉起外部 App。 */
    onOpenPickupJd: () -> Unit,
    onOpenPickupCainiao: () -> Unit,
    onOpenPickupSf: () -> Unit,
    /** 返回 false = 设备上没有拼多多，由卡片内提示。 */
    onOpenPickupPdd: () -> Boolean,
    /** 电费卡未绑定微生活身份时直接去微信绑定页，而不是先跳进「智能用电」再显示未绑定。 */
    onWslBind: () -> Unit,
    /**
     * 是否由本组件画「生活服务」小节标题。
     *
     * 首页时代它需要这个标题（首页没有页头），但搬到独立页 `services` 后
     * 顶栏已经写着「生活服务」，再画一遍就是重复标题（模拟器实拍确认过）。
     */
    showSectionTitle: Boolean = true,
) {
    val ctx = LocalContext.current
    val ids = remember(order) { normalizeOrder(order) }
    val hiddenKinds = remember(hidden) { hidden.mapNotNull(::kindOf).toSet() }
    val isHidden: (String) -> Boolean = { id -> kindOf(id)?.let { it in hiddenKinds } == true }

    var showerState by remember {
        mutableStateOf<HomeQuickCardState<HomeQuickShowerValue>>(HomeQuickCardState.Loading)
    }
    var electricityState by remember {
        mutableStateOf<HomeQuickCardState<HomeQuickElectricityValue>>(HomeQuickCardState.Loading)
    }
    var vcardState by remember {
        mutableStateOf<HomeQuickCardState<HomeQuickVcardValue>>(HomeQuickCardState.Loading)
    }
    var waterState by remember {
        mutableStateOf<HomeQuickCardState<HomeQuickWaterValue>>(HomeQuickCardState.Loading)
    }
    var waterBusy by remember { mutableStateOf(false) }
    var waterPending by remember { mutableStateOf<ZhuliSavedDevice?>(null) }
    val waterScope = rememberCoroutineScope()
    // 取件页每次读到结果都会写这份进程内快照；首页只负责显示与分流点击。
    val pickupStatus by PickupStatusRepository.status.collectAsState()

    var showerReload by remember { mutableIntStateOf(0) }
    var electricityReload by remember { mutableIntStateOf(0) }
    var vcardReload by remember { mutableIntStateOf(0) }
    var showerActionNotice by remember { mutableStateOf<HomeQuickActionNotice?>(null) }

    // 饮水卡：读会话余额 + 进行中订单；开关直接开始/结束，结束时 Toast 本次消费。
    LaunchedEffect(Unit) {
        val session = ZhuliSessionStore.load(ctx)
        if (session == null) {
            waterState = HomeQuickCardState.LoggedOut
        } else {
            val order = ZhuliOrderStore.load(ctx)?.takeIf { it.userId == session.userId }
            val device = ZhuliDeviceStore.load(ctx, session.userId).firstOrNull()
            waterState = HomeQuickCardState.Data(
                HomeQuickWaterValue(
                    balance = session.balance,
                    running = order != null,
                    deviceName = order?.deviceName ?: device?.name.orEmpty(),
                ),
            )
        }
    }

    fun waterToast(message: String) {
        Toast.makeText(ctx, message, Toast.LENGTH_LONG).show()
    }

    fun updateWater(value: HomeQuickWaterValue) {
        waterState = HomeQuickCardState.Data(value)
    }

    fun startWaterFromHome(device: ZhuliSavedDevice) {
        val session = ZhuliSessionStore.load(ctx) ?: run {
            onOpenWater()
            return
        }
        waterScope.launch {
            waterBusy = true
            try {
                val prepared = ZhuliWaterRepository.prepare(session, device.id)
                val active = ZhuliWaterRepository.start(ctx, session, prepared)
                updateWater(
                    HomeQuickWaterValue(
                        balance = session.balance,
                        running = true,
                        deviceName = active.deviceName,
                    ),
                )
                waterToast("开始出水")
            } catch (e: Exception) {
                waterToast("开始失败：${e.message ?: "未知错误"}")
            } finally {
                waterBusy = false
            }
        }
    }

    fun stopWaterFromHome() {
        val session = ZhuliSessionStore.load(ctx) ?: return
        val current = waterState.dataState?.value as? HomeQuickWaterValue
        val order = ZhuliOrderStore.load(ctx)?.takeIf { it.userId == session.userId }
        if (order == null || order.orderId.isBlank()) {
            waterToast("订单号还未确认，请进入饮水页刷新")
            if (current != null) updateWater(current.copy(running = false))
            return
        }
        waterScope.launch {
            waterBusy = true
            try {
                val active = ZhuliActive(
                    orderId = order.orderId,
                    deviceId = order.deviceId,
                    deviceName = order.deviceName,
                    startedAt = order.startedAt,
                    phase = order.phase,
                )
                val bill = ZhuliWaterRepository.stop(ctx, session, active)
                if (!bill.finished) {
                    waterToast("结束请求已提交，请稍后在饮水页查看账单")
                    return@launch
                }
                ZhuliBillStore.save(
                    ctx,
                    ZhuliLastBill(
                        orderId = bill.orderId,
                        deviceName = order.deviceName,
                        amount = bill.amount ?: "—",
                        status = bill.status,
                        finishedAt = System.currentTimeMillis(),
                        userId = session.userId,
                    ),
                )
                waterToast("本次消费 ¥${bill.amount ?: "—"}")
                val fresh = ZhuliWaterRepository.refreshBalance(session) ?: session.balance
                if (fresh != null) ZhuliSessionStore.updateBalance(ctx, fresh)
                updateWater(
                    HomeQuickWaterValue(
                        balance = fresh,
                        running = false,
                        deviceName = order.deviceName,
                    ),
                )
            } catch (e: Exception) {
                waterToast("结束失败：${e.message ?: "未知错误"}")
            } finally {
                waterBusy = false
            }
        }
    }

    fun toggleWater(on: Boolean) {
        if (waterBusy) return
        val session = ZhuliSessionStore.load(ctx)
        if (session == null) {
            onOpenWater()
            return
        }
        val value = waterState.dataState?.value as? HomeQuickWaterValue
        if (on) {
            if (value?.running == true) return
            val device = ZhuliDeviceStore.load(ctx, session.userId).firstOrNull()
            if (device == null) {
                onOpenWater()
                return
            }
            waterPending = device
        } else {
            if (value?.running != true) return
            stopWaterFromHome()
        }
    }

    LaunchedEffect(showerReload) {
        try {
            loadShower(ctx) { showerState = it }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Throwable) {
            showerState = HomeQuickCardState.Error("淋浴卡读取失败，请重试")
        }
    }
    LaunchedEffect(electricityReload) {
        try {
            loadElectricity(ctx) { electricityState = it }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Throwable) {
            electricityState = HomeQuickCardState.Error("电费卡读取失败，请重试")
        }
    }
    LaunchedEffect(vcardReload) {
        try {
            loadVcard(ctx) { vcardState = it }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Throwable) {
            vcardState = HomeQuickCardState.Error("一卡通读取失败，请重试")
        }
    }

    /* ─────────────── 拖拽排序（编辑态） ─────────────── */

    val heights = remember { mutableStateMapOf<String, Int>() }
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    // 卡间距也计入拖拽步长：六张卡等高公式不成立（取件卡是长卡），必须逐卡按实测高度累加。
    val gapPx = with(density) { ScnuSpace.s.toPx() }
    var draggingId by remember { mutableStateOf<String?>(null) }
    var dragOffset by remember { mutableFloatStateOf(0f) }
    var dragOrder by remember { mutableStateOf<List<String>>(emptyList()) }
    val latestIds by rememberUpdatedState(ids)
    val latestMove by rememberUpdatedState(onOrderChange)
    val latestBeginEdit by rememberUpdatedState(onBeginEdit)

    /** 一张卡的完整步长：实测高度 + 卡间距；未测量时按类型兜底（长卡 / 行卡）。 */
    fun stepPx(id: String): Float {
        val measured = heights[id]?.toFloat() ?: 0f
        val height = if (measured > 0f) {
            measured
        } else {
            with(density) { fallbackCardHeight(kindOf(id)).toPx() }
        }
        return height + gapPx
    }

    /**
     * 松手落位：按「拖动后卡片中心与哪一张原卡中心最近」判定目标位。
     *
     * 逐卡累加步长算原始中心，不同高度 / 间距都自然进公式；比固定半高阈值更稳，
     * 长卡与短卡相邻时也不会出现「拖过半张还没换位」。
     */
    fun finishDrag() {
        val id = draggingId
        if (id != null) {
            val current = dragOrder
            val from = current.indexOf(id)
            if (from >= 0) {
                val target = dragTargetIndex(
                    order = current,
                    from = from,
                    dragOffsetPx = dragOffset,
                    gapPx = gapPx,
                ) { cardId -> stepPx(cardId) - gapPx }
                if (target != from) latestMove(current.moveItem(from, target))
            }
        }
        draggingId = null
        dragOffset = 0f
        dragOrder = emptyList()
    }

    fun dragModifier(id: String): Modifier = Modifier.pointerInput(id) {
        detectDragGesturesAfterLongPress(
            onDragStart = {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                // 浏览态长按即进编辑态，同一次手势继续拖：不用「先长按、松手、再长按」。
                latestBeginEdit()
                dragOrder = latestIds
                draggingId = id
                dragOffset = 0f
            },
            onDrag = { change, amount ->
                change.consume()
                if (draggingId == id) dragOffset += amount.y
            },
            onDragEnd = { finishDrag() },
            onDragCancel = { finishDrag() },
        )
    }

    val visibleCount = ids.count { !isHidden(it) }
    val notices: List<Pair<String, ScnuNoticeTone>> = buildList {
        fun collect(state: HomeQuickCardState<*>) {
            when (state) {
                is HomeQuickCardState.Error -> add(state.message to ScnuNoticeTone.Error)
                is HomeQuickCardState.Data<*> ->
                    state.notice?.let { add(it to ScnuNoticeTone.Warning) }
                else -> Unit
            }
        }
        collect(showerState)
        showerActionNotice?.let { add(it.text to it.tone) }
        collect(electricityState)
        collect(vcardState)
    }

    Column(Modifier.fillMaxWidth()) {
        if (showSectionTitle) {
            ScnuSectionTitle("生活服务")
            Spacer(Modifier.height(ScnuSpace.xs))
        }
        // 每张卡各占一张 Group：顺序完全按 ids，不再有「淋浴 / 身份码 / 其余」三组。
        // 浏览态过滤隐藏项，编辑态全渲染（隐藏项留在原位并标「已隐藏」）。
        val shownIds = ids.filter { editing || !isHidden(it) }
        shownIds.forEachIndexed { position, id ->
            if (position > 0) Spacer(Modifier.height(ScnuSpace.s))
            val kind = kindOf(id) ?: return@forEachIndexed
            // 上下移按完整 ids 顺序算，隐藏项不会让位次错乱。
            val index = ids.indexOf(id)
            val dragging = draggingId == id
            val hiddenNow = isHidden(id)
            val open: () -> Unit = when (kind) {
                HomeQuickCardKind.Shower -> onOpenShower
                HomeQuickCardKind.Vcard -> onOpenVcard
                HomeQuickCardKind.Water -> onOpenWater
                HomeQuickCardKind.Electricity ->
                    if (electricityState is HomeQuickCardState.LoggedOut) onWslBind else onOpenElectricity
                // 取件卡头部：始终进应用内身份码页，只按“有件先看件”切页签；
                // 不能复用品牌磁贴的外部 App 拉起回调。
                HomeQuickCardKind.Pickup -> {
                    { onOpenPickup(pickupHeadTarget(pickupStatus).tabId()) }
                }
            }
            Box(
                Modifier
                    .fillMaxWidth()
                    .zIndex(if (dragging) 2f else 0f)
                    .graphicsLayer { translationY = if (dragging) dragOffset else 0f }
                    .then(
                        if (dragging) {
                            // 拖拽层用卡片外形（24dp）而不是 InnerShape：长卡被小圆角裁切会露边。
                            Modifier
                                .shadow(8.dp, ScnuGeometry.CardShape)
                                .clip(ScnuGeometry.CardShape)
                                .background(MaterialTheme.colorScheme.surface)
                        } else {
                            Modifier
                        },
                    )
                    .onGloballyPositioned { heights[id] = it.size.height }
                    // 拖拽手势常驻：浏览态长按先切编辑态，同一次手势继续拖；
                    // 点击 / 长按仍由 combinedClickable 负责，编辑态下它关掉，避免和按钮抢事件。
                    .combinedClickable(
                        enabled = !editing,
                        role = Role.Button,
                        onLongClickLabel = "编辑生活服务",
                        onLongClick = onBeginEdit,
                        onClick = open,
                    )
                    .then(dragModifier(id)),
            ) {
                when (kind) {
                    HomeQuickCardKind.Shower -> ScnuGroup {
                        ShowerServiceRow(
                            state = showerState,
                            hidden = hiddenNow,
                            editing = editing,
                            index = index,
                            lastIndex = ids.lastIndex,
                            canHide = visibleCount > 1,
                            onOpen = onOpenShower,
                            onBeginEdit = onBeginEdit,
                            onRetry = {
                                showerActionNotice = null
                                showerReload++
                            },
                            onChanged = {
                                // 保留本次开/关阀的结果提示；下一次动作开始时会自行清空。
                                showerReload++
                            },
                            onActionNotice = { showerActionNotice = it },
                            onMoveUp = {
                                if (index > 0) onOrderChange(ids.moveItem(index, index - 1))
                            },
                            onMoveDown = {
                                if (index < ids.lastIndex) onOrderChange(ids.moveItem(index, index + 1))
                            },
                            onToggleHidden = { onToggleHidden(id) },
                        )
                    }

                    HomeQuickCardKind.Water -> ScnuGroup {
                        WaterServiceRow(
                            state = waterState,
                            hidden = hiddenNow,
                            editing = editing,
                            index = index,
                            lastIndex = ids.lastIndex,
                            canHide = visibleCount > 1,
                            busy = waterBusy,
                            onOpen = onOpenWater,
                            onToggle = { toggleWater(it) },
                            onMoveUp = {
                                if (index > 0) onOrderChange(ids.moveItem(index, index - 1))
                            },
                            onMoveDown = {
                                if (index < ids.lastIndex) onOrderChange(ids.moveItem(index, index + 1))
                            },
                            onToggleHidden = { onToggleHidden(id) },
                        )
                    }

                    HomeQuickCardKind.Vcard -> ScnuGroup {
                        VcardServiceRow(
                            state = vcardState,
                            hidden = hiddenNow,
                            editing = editing,
                            index = index,
                            lastIndex = ids.lastIndex,
                            canHide = visibleCount > 1,
                            onOpen = onOpenVcard,
                            onOpenCode = onOpenVcardCode,
                            onBind = onWslBind,
                            onRetry = { vcardReload++ },
                            onMoveUp = {
                                if (index > 0) onOrderChange(ids.moveItem(index, index - 1))
                            },
                            onMoveDown = {
                                if (index < ids.lastIndex) onOrderChange(ids.moveItem(index, index + 1))
                            },
                            onToggleHidden = { onToggleHidden(id) },
                        )
                    }

                    HomeQuickCardKind.Electricity -> ScnuGroup {
                        ElectricityServiceRow(
                            state = electricityState,
                            hidden = hiddenNow,
                            editing = editing,
                            index = index,
                            lastIndex = ids.lastIndex,
                            canHide = visibleCount > 1,
                            onOpen = onOpenElectricity,
                            onBind = onWslBind,
                            onRetry = { electricityReload++ },
                            onMoveUp = {
                                if (index > 0) onOrderChange(ids.moveItem(index, index - 1))
                            },
                            onMoveDown = {
                                if (index < ids.lastIndex) onOrderChange(ids.moveItem(index, index + 1))
                            },
                            onToggleHidden = { onToggleHidden(id) },
                        )
                    }

                    HomeQuickCardKind.Pickup -> PickupCard(
                        status = pickupStatus,
                        hidden = hiddenNow,
                        editing = editing,
                        index = index,
                        lastIndex = ids.lastIndex,
                        canHide = visibleCount > 1,
                        onOpenPickup = onOpenPickup,
                        onOpenJd = onOpenPickupJd,
                        onOpenCainiao = onOpenPickupCainiao,
                        onOpenSf = onOpenPickupSf,
                        onOpenPdd = onOpenPickupPdd,
                        onBeginEdit = onBeginEdit,
                        onMoveUp = {
                            if (index > 0) onOrderChange(ids.moveItem(index, index - 1))
                        },
                        onMoveDown = {
                            if (index < ids.lastIndex) onOrderChange(ids.moveItem(index, index + 1))
                        },
                        onToggleHidden = { onToggleHidden(id) },
                    )
                }
            }
        }
        notices.forEach { (text, tone) ->
            Spacer(Modifier.height(ScnuSpace.xs))
            ScnuNotice(text = text, tone = tone)
        }
    }

    waterPending?.let { device ->
        AlertDialog(
            onDismissRequest = { if (!waterBusy) waterPending = null },
            title = { Text("确认开始出水？") },
            text = {
                Text(
                    "设备：${device.name.ifBlank { device.id }}" +
                        (if (device.location.isNotBlank()) "\n${device.location}" else "") +
                        "\n\n将按设备费率计费，结束后可在饮水页查看本次消费。",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        waterPending = null
                        startWaterFromHome(device)
                    },
                    enabled = !waterBusy,
                ) { Text("确认开始") }
            },
            dismissButton = {
                TextButton(
                    onClick = { waterPending = null },
                    enabled = !waterBusy,
                ) { Text("取消") }
            },
        )
    }
}

/* ─────────────────────────── 淋浴行 ─────────────────────────── */

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ShowerServiceRow(
    state: HomeQuickCardState<HomeQuickShowerValue>,
    hidden: Boolean,
    editing: Boolean,
    index: Int,
    lastIndex: Int,
    canHide: Boolean,
    onOpen: () -> Unit,
    onBeginEdit: () -> Unit,
    onRetry: () -> Unit,
    onChanged: () -> Unit,
    onActionNotice: (HomeQuickActionNotice?) -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onToggleHidden: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    var busy by remember { mutableStateOf(false) }
    var showConfirm by remember { mutableStateOf(false) }
    // 设备切换改成贴行的锚定菜单：行本身就是触发器，锚点必须挂在同一节点上。
    val menuAnchor = rememberScnuMenuAnchor()
    var menuOpen by remember { mutableStateOf(false) }
    // 时钟放在行内：每秒只重组这一行，不把整条首页信息流一起拉起来。
    // 时钟只用于「正在用水」的计时：运行中 1s，空闲降到 10s。
    // 空闲仍保留慢轮询，别处开阀后这一行要能自己切到运行态，但不必每秒重组。
    var tick by remember { mutableIntStateOf(0) }
    val data = state.dataState
    val value = data?.value as? HomeQuickShowerValue
    val device = value?.device
    val running = device != null && ShowerRuntime.isRunning(device.snCode)
    val runningNow by rememberUpdatedState(running)
    LaunchedEffect(Unit) {
        while (true) {
            delay(if (runningNow) 1_000L else 10_000L)
            tick++
        }
    }

    val nowMs = remember(tick) { System.currentTimeMillis() }
    val elapsed = if (running) {
        val started = ShowerRuntime.startedAt(device.snCode)
        if (started > 0L) ((nowMs - started) / 1_000L).toInt().coerceAtLeast(0) else 0
    } else {
        0
    }

    fun startNow() {
        val dev = device ?: return
        if (busy) return
        busy = true
        onActionNotice(null)
        scope.launch {
            val result = try {
                ShowerRuntime.start(dev)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Throwable) {
                onActionNotice(HomeQuickActionNotice("开启失败，请重试", ScnuNoticeTone.Error))
                busy = false
                return@launch
            }
            when (result) {
                is ShowerRuntime.StartResult.Started -> {
                    onActionNotice(
                        HomeQuickActionNotice(
                            if (result.resumed) "已恢复用水" else "已开启淋浴",
                            ScnuNoticeTone.Info,
                        ),
                    )
                    onChanged()
                }

                is ShowerRuntime.StartResult.InUseByOthers ->
                    onActionNotice(HomeQuickActionNotice(result.message, ScnuNoticeTone.Error))

                is ShowerRuntime.StartResult.NeedsBle ->
                    onActionNotice(
                        HomeQuickActionNotice(
                            "设备不在线，请到淋浴页用蓝牙连接",
                            ScnuNoticeTone.Warning,
                        ),
                    )

                is ShowerRuntime.StartResult.Unconfirmed ->
                    onActionNotice(HomeQuickActionNotice(result.message, ScnuNoticeTone.Warning))

                is ShowerRuntime.StartResult.Failed ->
                    onActionNotice(HomeQuickActionNotice(result.message, ScnuNoticeTone.Error))
            }
            busy = false
        }
    }

    fun stopNow() {
        val dev = device ?: return
        if (busy) return
        busy = true
        onActionNotice(null)
        scope.launch {
            val result = try {
                ShowerRuntime.stop(dev)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Throwable) {
                onActionNotice(HomeQuickActionNotice("结束失败，请重试", ScnuNoticeTone.Error))
                busy = false
                return@launch
            }
            when (result) {
                is ShowerRuntime.StopResult.Settled -> {
                    val money = result.money
                    onActionNotice(
                        HomeQuickActionNotice(
                            if (money != null) {
                                "已结束用水，本次消费 ${MoneyFormat.withSymbol(money)}"
                            } else {
                                "已结束用水"
                            },
                            ScnuNoticeTone.Info,
                        ),
                    )
                    onChanged()
                }

                is ShowerRuntime.StopResult.Unconfirmed ->
                    onActionNotice(HomeQuickActionNotice(result.message, ScnuNoticeTone.Warning))

                is ShowerRuntime.StopResult.Failed ->
                    onActionNotice(HomeQuickActionNotice(result.message, ScnuNoticeTone.Error))
            }
            busy = false
        }
    }

    val status = if (value == null) {
        when (state) {
            HomeQuickCardState.Loading -> LOADING_INLINE
            HomeQuickCardState.LoggedOut -> "未登录"
            HomeQuickCardState.NotBound -> "未绑定"
            is HomeQuickCardState.Error -> "读取失败"
            else -> "—"
        }
    } else if (busy) {
        "处理中"
    } else if (running) {
        "使用中 ${formatDuration(elapsed)}"
    } else if (value.walletUnavailable) {
        "无法读取余额"
    } else if (value.wallet == null) {
        "余额读取中"
    } else {
        "余额 ${moneyOrDash(value.wallet)}"
    }
    val summary = if (value != null && value.devices.size > 1 && device != null) {
        "$status，${device.displayLabelAmong(value.devices)}"
    } else {
        status
    }
    val actionLabel = if (value == null) {
        when (state) {
            HomeQuickCardState.LoggedOut -> "去登录"
            HomeQuickCardState.NotBound -> "去绑定"
            is HomeQuickCardState.Error -> RETRY
            else -> null
        }
    } else {
        null
    }
    val action: (() -> Unit)? = when {
        value != null -> null
        state is HomeQuickCardState.LoggedOut -> onOpen
        state is HomeQuickCardState.NotBound -> onOpen
        state is HomeQuickCardState.Error -> onRetry
        else -> null
    }
    // 只有多设备且空闲时整行才是菜单入口；单设备 / 运行中 / busy 保持原有跳转。
    val menuEnabled = !editing && value != null && value.devices.size > 1 && !running && !busy
    // 开始开/关阀后菜单失去意义，顺手收起，避免在运行态换设备。
    LaunchedEffect(menuEnabled) { if (!menuEnabled) menuOpen = false }
    // 内层点击会吞掉外层的长按，所以菜单态把长按一起接过来，编辑入口不从这一行消失。
    val menuModifier = if (menuEnabled) {
        Modifier
            .scnuMenuAnchor(menuAnchor)
            .combinedClickable(
                role = Role.Button,
                onLongClickLabel = "编辑生活服务",
                onLongClick = onBeginEdit,
                onClick = { menuOpen = true },
            )
    } else {
        Modifier
    }

    QuickServiceRow(
        title = "淋浴",
        icon = Icons.Filled.Shower,
        summary = summary,
        hidden = hidden,
        editing = editing,
        index = index,
        lastIndex = lastIndex,
        canHide = canHide,
        onMoveUp = onMoveUp,
        onMoveDown = onMoveDown,
        onToggleHidden = onToggleHidden,
        modifier = menuModifier,
        trailing = {
            if (value == null) {
                val label = actionLabel
                val act = action
                if (label != null && act != null) {
                    ScnuPrimaryButton(
                        text = label,
                        onClick = act,
                        variant = ScnuButtonVariant.Text,
                    )
                }
            } else {
                ScnuCouiSwitch(
                    checked = running,
                    onCheckedChange = { want ->
                        if (want) showConfirm = true else stopNow()
                    },
                    loading = busy,
                    loadingDescription = if (running) "正在关阀" else "正在开阀",
                    enabled = !busy,
                )
            }
        },
    )

    if (!editing && showConfirm && device != null) {
        ScnuDialog(
            visible = true,
            onDismissRequest = { showConfirm = false },
            title = "开始用水？",
            message = "将为「${device.displayLabel()}」开阀，确认后立即出水。",
            confirmText = "开始用水",
            onConfirm = {
                showConfirm = false
                startNow()
            },
            dismissText = "取消",
        )
    }

    if (!editing && value != null && device != null) {
        val all = value.devices
        // 单层：点开就是设备清单，点一台即选中。
        // 不走 COUI 的两级子菜单 —— 父项展开在手机上是「同面板就地展开」，
        // 需要点两次才选得到，比直接列设备更繁琐。
        val menuItems = remember(all, device.snCode) {
            all.map { item ->
                ScnuMenuEntry(
                    id = item.snCode,
                    label = item.displayLabelAmong(all),
                    // 备注已设时不再回显绑定名（含宿舍号），只留类型与 MAC 方便区分。
                    subtitle = listOfNotNull(
                        item.typeLabel?.takeIf { it.isNotBlank() },
                        item.mac.takeIf { it.isNotBlank() },
                    ).joinToString("｜").ifBlank { null },
                    checked = item.snCode == device.snCode,
                )
            }
        }
        ScnuAnchorMenu(
            expanded = menuEnabled && menuOpen,
            onDismissRequest = { menuOpen = false },
            anchor = menuAnchor,
            headerText = "淋浴设备",
            items = menuItems,
            onSelect = { id ->
                ShowerRuntime.selectDevice(id)
                // 换设备后上一条「已开启/已结束」提示属于旧设备，先清掉。
                onActionNotice(null)
                onChanged()
            },
        )
    }
}

/* ─────────────────────────── 一卡通行 ─────────────────────────── */

/**
 * 一卡通：电子钱包余额。未绑定微生活是状态而不是错误，右侧直接给「去绑定」；
 * 实体卡未绑定时余额口径仍是电子钱包（total_balance 恒 0，不参与展示）。
 */
@Composable
private fun VcardServiceRow(
    state: HomeQuickCardState<HomeQuickVcardValue>,
    hidden: Boolean,
    editing: Boolean,
    index: Int,
    lastIndex: Int,
    canHide: Boolean,
    onOpen: () -> Unit,
    onOpenCode: () -> Unit,
    onBind: () -> Unit,
    onRetry: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onToggleHidden: () -> Unit,
) {
    val value = state.dataState?.value as? HomeQuickVcardValue
    val summary: String
    val actionLabel: String?
    val action: (() -> Unit)?
    if (value == null) {
        summary = when (state) {
            HomeQuickCardState.Loading -> LOADING_INLINE
            HomeQuickCardState.LoggedOut -> "未绑定微生活"
            HomeQuickCardState.NotBound -> "未绑定微生活"
            is HomeQuickCardState.Error -> "读取失败"
            else -> "—"
        }
        actionLabel = when (state) {
            HomeQuickCardState.Loading -> null
            is HomeQuickCardState.Error -> RETRY
            else -> "去绑定"
        }
        action = when (state) {
            HomeQuickCardState.Loading -> null
            is HomeQuickCardState.Error -> onRetry
            else -> onBind
        }
    } else {
        val balance = value.balance.trim()
        // 余额口径是门户「一卡通服务平台」，不再写「电子钱包」（那是微生活侧的名字）。
        summary = if (balance.isEmpty()) "余额 —" else "余额 ¥$balance"
        actionLabel = "明细"
        action = onOpen
    }

    QuickServiceRow(
        title = "一卡通",
        icon = Icons.Filled.CreditCard,
        summary = summary,
        hidden = hidden,
        editing = editing,
        index = index,
        lastIndex = lastIndex,
        canHide = canHide,
        onMoveUp = onMoveUp,
        onMoveDown = onMoveDown,
        onToggleHidden = onToggleHidden,
        trailing = {
            val label = actionLabel
            val act = action
            if (label != null && act != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // 余额旁直接给付款码入口：图标进付款码页，文字按钮仍进一卡通明细
                    if (value != null) {
                        IconButton(onClick = onOpenCode) {
                            Icon(Icons.Filled.QrCode2, contentDescription = "付款码")
                        }
                    }
                    ScnuPrimaryButton(
                        text = label,
                        onClick = act,
                        variant = ScnuButtonVariant.Text,
                    )
                }
            }
        },
    )
}

/* ─────────────────────────── 饮水行 ─────────────────────────── */

@Composable
private fun WaterServiceRow(
    state: HomeQuickCardState<HomeQuickWaterValue>,
    hidden: Boolean,
    editing: Boolean,
    index: Int,
    lastIndex: Int,
    canHide: Boolean,
    busy: Boolean,
    onOpen: () -> Unit,
    onToggle: (Boolean) -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onToggleHidden: () -> Unit,
) {
    val value = state.dataState?.value as? HomeQuickWaterValue
    val running = value?.running == true
    val summary = when {
        value != null && running ->
            "使用中" + value.deviceName.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()
        value != null ->
            value.balance?.takeIf { it.isNotBlank() }?.let { "余额 ¥$it" } ?: "已登录"
        state == HomeQuickCardState.Loading -> LOADING_INLINE
        state == HomeQuickCardState.LoggedOut -> "未登录"
        state is HomeQuickCardState.Error -> "读取失败"
        else -> "—"
    }
    QuickServiceRow(
        title = "饮水",
        icon = Icons.Filled.LocalDrink,
        summary = summary,
        hidden = hidden,
        editing = editing,
        index = index,
        lastIndex = lastIndex,
        canHide = canHide,
        onMoveUp = onMoveUp,
        onMoveDown = onMoveDown,
        onToggleHidden = onToggleHidden,
        trailing = {
            if (value == null) {
                ScnuPrimaryButton(
                    text = "去登录",
                    onClick = onOpen,
                    variant = ScnuButtonVariant.Text,
                )
            } else {
                Switch(
                    checked = running,
                    onCheckedChange = onToggle,
                    enabled = !busy,
                )
            }
        },
    )
}

/* ─────────────────────────── 电费行 ─────────────────────────── */

@Composable
private fun ElectricityServiceRow(
    state: HomeQuickCardState<HomeQuickElectricityValue>,
    hidden: Boolean,
    editing: Boolean,
    index: Int,
    lastIndex: Int,
    canHide: Boolean,
    onOpen: () -> Unit,
    onBind: () -> Unit,
    onRetry: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onToggleHidden: () -> Unit,
) {
    val value = state.dataState?.value as? HomeQuickElectricityValue
    val summary: String
    val actionLabel: String?
    val action: (() -> Unit)?
    if (value == null) {
        summary = when (state) {
            HomeQuickCardState.Loading -> LOADING_INLINE
            HomeQuickCardState.LoggedOut -> "未绑定微生活"
            HomeQuickCardState.NotBound -> "未绑定电表"
            is HomeQuickCardState.Error -> "读取失败"
            else -> "—"
        }
        actionLabel = when (state) {
            HomeQuickCardState.Loading -> null
            is HomeQuickCardState.Error -> RETRY
            else -> "去绑定"
        }
        action = when (state) {
            HomeQuickCardState.Loading -> null
            is HomeQuickCardState.Error -> onRetry
            HomeQuickCardState.LoggedOut -> onBind
            else -> onOpen
        }
    } else {
        // 余额右侧固定一条「昨日消费」：本地两日余额差，缺昨日快照显示「—」。
        val usage = value.usageLabel?.let { label ->
            val amount = value.usageAmount?.takeIf { it.isNotBlank() }
            "$label ${amount?.let { "¥$it" } ?: "—"}"
        }
        summary = buildString {
            append("余额 ")
            append(yuanText(value.balance))
            if (usage != null) {
                append(" · ")
                append(usage)
            }
        }
        actionLabel = "账单"
        action = onOpen
    }

    QuickServiceRow(
        title = "电费",
        icon = Icons.Filled.Bolt,
        summary = summary,
        hidden = hidden,
        editing = editing,
        index = index,
        lastIndex = lastIndex,
        canHide = canHide,
        onMoveUp = onMoveUp,
        onMoveDown = onMoveDown,
        onToggleHidden = onToggleHidden,
        trailing = {
            val label = actionLabel
            val act = action
            if (label != null && act != null) {
                ScnuPrimaryButton(
                    text = label,
                    onClick = act,
                    variant = ScnuButtonVariant.Text,
                )
            }
        },
    )
}

/* ─────────────────────────── 身份码卡 ─────────────────────────── */

/**
 * 取件卡头副文案：只读取件页写穿的快照，不在首页联网。
 *
 *  - 两个源都有待取件：「京东 2，淘宝 1」，分开计数、不相加；
 *  - 只有一个源有待取件：「待取件 2」；
 *  - 登录过但没有待取件：「暂无取件」；
 *  - 从没在取件页登录过：「去登录」。
 *
 * 还没读到过的源不参与；0 件的源不单独占一个字。
 */
internal fun pickupSummary(status: PickupStatus): String {
    val jd = if (status.jdLoggedIn == true) status.jdPending ?: 0 else null
    val cainiao = if (status.cainiaoReady == true) status.cainiaoPending ?: 0 else null
    val sf = if (status.sfLoggedIn == true) status.sfPending ?: 0 else null
    val known = listOfNotNull(jd, cainiao, sf)
    val named = listOfNotNull(
        jd?.takeIf { it > 0 }?.let { "京东 $it" },
        cainiao?.takeIf { it > 0 }?.let { "淘宝 $it" },
        sf?.takeIf { it > 0 }?.let { "顺丰 $it" },
    )
    return when {
        // 两个以上源都有件时分开计数，不相加成一锅。
        named.size >= 2 -> named.joinToString("，")
        named.size == 1 -> "待取件 ${known.filter { it > 0 }.sum()}"
        known.isNotEmpty() -> "暂无取件"
        else -> "去登录"
    }
}

/** 卡头点击去哪个页签：先去看得见件的一边；都无件时去缺登录的源，默认京东。 */
internal enum class PickupHeadTarget { JD, CAINIAO, SF }

internal fun pickupHeadTarget(status: PickupStatus): PickupHeadTarget {
    val jdPending = if (status.jdLoggedIn == true) status.jdPending ?: 0 else 0
    val cainiaoPending = if (status.cainiaoReady == true) status.cainiaoPending ?: 0 else 0
    val sfPending = if (status.sfLoggedIn == true) status.sfPending ?: 0 else 0
    return when {
        jdPending > 0 -> PickupHeadTarget.JD
        cainiaoPending > 0 -> PickupHeadTarget.CAINIAO
        sfPending > 0 -> PickupHeadTarget.SF
        status.jdLoggedIn != true -> PickupHeadTarget.JD
        status.cainiaoReady != true -> PickupHeadTarget.CAINIAO
        // 顺丰不做兜底默认页：没登录时保持原有的京东/淘宝分流。
        else -> PickupHeadTarget.JD
    }
}

/** 卡头点击目标 → 应用内身份码页的页签参数。 */
internal fun PickupHeadTarget.tabId(): String = when (this) {
    PickupHeadTarget.JD -> "jd"
    PickupHeadTarget.CAINIAO -> "cainiao"
    PickupHeadTarget.SF -> "sf"
}

/** 兼容既有测试与调用：卡头是否落在京东。 */
internal fun pickupOpensJd(status: PickupStatus): Boolean =
    pickupHeadTarget(status) == PickupHeadTarget.JD

/** 取件卡长卡最小高度（状态行 64 + 入口区），也是拖拽步长测量前的兜底值。 */
private val PickupCardMinHeight = 156.dp

/**
 * 入口磁贴的品牌色与图标（2.2.5 起收口到 [PickupBrand]）。
 *
 * 之前这四个颜色与四枚 drawable 只写在这里，平台网格那边一枚图标都没有 —— 两处各存一份必然漂。
 * 现在两个入口都读同一份映射。
 */

/** 拖拽步长兜底：长卡与普通行卡不是一个量级，统一 64dp 会让长卡判位偏早。 */
private fun fallbackCardHeight(kind: HomeQuickCardKind?): Dp = when (kind) {
    HomeQuickCardKind.Pickup -> PickupCardMinHeight
    else -> ServiceRowMinHeight
}

/**
 * 身份码长卡：上半是状态（待取件概况），下半是四个等宽入口（京东 / 淘宝 / 顺丰 / 拼多多）。
 *
 * 整卡在编辑态作为一个排序项（拖动与显隐由外层 Box 负责）；编辑态收起入口区，只留状态行
 * 与上移 / 下移 / 隐藏，避免入口按钮与长按拖拽抢手势。
 * 浏览态头部点击先看有件的一边，都无件时去缺登录的源，始终进应用内身份码页；
 * 京东 / 淘宝 / 拼多多磁贴直接拉起对应 App（京东/淘宝失败回退应用内页签），
 * 顺丰没有实测外部深链，磁贴仍进应用内顺丰页；拼多多没装时只在卡内提示。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PickupCard(
    status: PickupStatus,
    hidden: Boolean,
    editing: Boolean,
    index: Int,
    lastIndex: Int,
    canHide: Boolean,
    onOpenPickup: (String) -> Unit,
    onOpenJd: () -> Unit,
    onOpenCainiao: () -> Unit,
    onOpenSf: () -> Unit,
    onOpenPdd: () -> Boolean,
    onBeginEdit: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onToggleHidden: () -> Unit,
) {
    var pddMissing by remember { mutableStateOf(false) }

    ScnuGroup {
        ScnuRow(
            title = "身份码",
            summary = when {
                editing && hidden -> "已隐藏"
                else -> pickupSummary(status)
            },
            icon = Icons.Filled.Inventory2,
            // 和其他生活服务卡一致：正常态用主题色，编辑态隐藏项保持灰色。
            iconTint = if (editing && hidden) {
                MaterialTheme.colorScheme.onSurfaceVariant
            } else {
                MaterialTheme.colorScheme.primary
            },
            modifier = Modifier.heightIn(min = ServiceRowMinHeight),
            onClick = if (editing) {
                null
            } else {
                { onOpenPickup(pickupHeadTarget(status).tabId()) }
            },
            trailing = if (editing) {
                {
                    QuickEditActions(
                        index = index,
                        lastIndex = lastIndex,
                        hidden = hidden,
                        canHide = canHide,
                        onMoveUp = onMoveUp,
                        onMoveDown = onMoveDown,
                        onToggleHidden = onToggleHidden,
                    )
                }
            } else {
                {
                    Icon(
                        Icons.Filled.ChevronRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }
            },
        )
        if (!editing) {
            ScnuDivider(startIndent = ServiceDividerIndent)
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = ScnuSpace.s, vertical = ScnuSpace.xs),
                horizontalArrangement = Arrangement.spacedBy(ScnuSpace.xs),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PickupEntry(
                    label = "京东快递",
                    icon = PickupBrand.iconOf(PickupTab.JD),
                    brand = PickupBrand.colorOf(PickupTab.JD),
                    onBeginEdit = onBeginEdit,
                    onClick = {
                        pddMissing = false
                        onOpenJd()
                    },
                )
                PickupEntry(
                    label = "淘宝",
                    icon = PickupBrand.iconOf(PickupTab.TAOBAO),
                    brand = PickupBrand.colorOf(PickupTab.TAOBAO),
                    onBeginEdit = onBeginEdit,
                    onClick = {
                        pddMissing = false
                        onOpenCainiao()
                    },
                )
                PickupEntry(
                    label = "顺丰",
                    icon = PickupBrand.iconOf(PickupTab.SF),
                    brand = PickupBrand.colorOf(PickupTab.SF),
                    onBeginEdit = onBeginEdit,
                    onClick = {
                        pddMissing = false
                        onOpenSf()
                    },
                )
                PickupEntry(
                    label = "拼多多",
                    icon = PickupBrand.iconOf(PickupTab.PDD),
                    brand = PickupBrand.colorOf(PickupTab.PDD),
                    onBeginEdit = onBeginEdit,
                    onClick = { pddMissing = !onOpenPdd() },
                )
            }
            if (pddMissing) {
                ScnuDivider(startIndent = ServiceDividerIndent)
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = ScnuSpace.m, vertical = ScnuSpace.xs),
                ) {
                    ScnuNotice(text = "未找到拼多多 App", tone = ScnuNoticeTone.Error)
                }
            }
        }
    }
}

/** 取件入口磁贴：40dp 品牌色浅底 + 24dp 品牌图标 + 12sp 文字；编辑态不渲染（由卡头负责排序）。 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RowScope.PickupEntry(
    label: String,
    @DrawableRes icon: Int,
    brand: Color,
    onBeginEdit: () -> Unit,
    onClick: () -> Unit,
) {
    Column(
        Modifier
            .weight(1f)
            .clip(ScnuGeometry.InnerShape)
            .combinedClickable(
                role = Role.Button,
                onLongClickLabel = "编辑生活服务",
                onLongClick = onBeginEdit,
                onClick = onClick,
            )
            .padding(vertical = ScnuSpace.xs),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .size(ScnuGeometry.IconTile)
                .clip(ScnuGeometry.InnerShape)
                .background(brand.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(icon),
                contentDescription = null,
                tint = brand,
                modifier = Modifier.size(ScnuGeometry.IconSize),
            )
        }
        Spacer(Modifier.height(ScnuSpace.xxs))
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
        )
    }
}


/* ─────────────────────────── 通用行 / 编辑控件 ─────────────────────────── */

@Composable
private fun QuickServiceRow(
    title: String,
    icon: ImageVector,
    summary: String,
    hidden: Boolean,
    editing: Boolean,
    index: Int,
    lastIndex: Int,
    canHide: Boolean,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onToggleHidden: () -> Unit,
    modifier: Modifier = Modifier,
    trailing: @Composable () -> Unit,
) {
    ScnuRow(
        title = title,
        summary = if (editing && hidden) "已隐藏，$summary" else summary,
        icon = icon,
        // 功能图标默认用系统主题色；编辑态里被隐藏的项保持灰色，和「全部功能」页一致。
        iconTint = if (editing && hidden) {
            MaterialTheme.colorScheme.onSurfaceVariant
        } else {
            MaterialTheme.colorScheme.primary
        },
        modifier = modifier.heightIn(min = ServiceRowMinHeight),
        onClick = null,
        trailing = {
            if (editing) {
                QuickEditActions(
                    index = index,
                    lastIndex = lastIndex,
                    hidden = hidden,
                    canHide = canHide,
                    onMoveUp = onMoveUp,
                    onMoveDown = onMoveDown,
                    onToggleHidden = onToggleHidden,
                )
            } else {
                trailing()
            }
        },
    )
}

@Composable
private fun QuickEditActions(
    index: Int,
    lastIndex: Int,
    hidden: Boolean,
    canHide: Boolean,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onToggleHidden: () -> Unit,
) {
    val tint = MaterialTheme.colorScheme.onSurfaceVariant
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(
            onClick = onMoveUp,
            enabled = index > 0,
            modifier = Modifier.size(40.dp),
        ) {
            Icon(
                Icons.Filled.KeyboardArrowUp,
                contentDescription = "上移",
                tint = tint,
                modifier = Modifier.size(18.dp),
            )
        }
        IconButton(
            onClick = onMoveDown,
            enabled = index < lastIndex,
            modifier = Modifier.size(40.dp),
        ) {
            Icon(
                Icons.Filled.KeyboardArrowDown,
                contentDescription = "下移",
                tint = tint,
                modifier = Modifier.size(18.dp),
            )
        }
        IconButton(
            onClick = onToggleHidden,
            // 已隐藏项随时可恢复；至少保留 1 行可见。
            enabled = hidden || canHide,
            modifier = Modifier.size(40.dp),
        ) {
            Icon(
                if (hidden) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                contentDescription = if (hidden) "显示" else "隐藏",
                tint = tint,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

/** 顺序内的单次移动；越界由调用方先判定。 */
private fun List<String>.moveItem(from: Int, to: Int): List<String> {
    if (from == to) return this
    val next = toMutableList()
    val item = next.removeAt(from)
    next.add(to, item)
    return next
}

/* ─────────────────────────── 数据加载 ─────────────────────────── */

/**
 * 淋浴：运行态来自本地 runtime，钱包走网络。
 *
 * 先上进程内上次余额（按手机号隔离），再刷新；刷新失败保留上次余额 + 行内提示。
 * 未登录 / 未绑定是状态，不是错误。
 */
private suspend fun loadShower(
    ctx: Context,
    emit: (HomeQuickCardState<HomeQuickShowerValue>) -> Unit,
) {
    ShowerRuntime.init(ctx)
    if (!ShowerRuntime.isLoggedIn()) {
        emit(HomeQuickCardState.LoggedOut)
        return
    }
    val devices = ShowerRuntime.boundDevices()
    // 与淋浴页同一套优先级：正在用水 → 用户选定 → 最近使用。
    val device = ShowerRuntime.preferredDevice()
    if (device == null) {
        emit(HomeQuickCardState.NotBound)
        return
    }
    val phone = ShowerRuntime.phone()
    val cached = HomeQuickCache.showerWallet(phone)

    // 2.2.5：内存没有就走盘快照 —— 淋浴钱包本来完全没有盘缓存，杀进程后进首页必然转圈。
    val snapshot = if (phone.isNullOrBlank()) null else ServiceSnapshots.loadShower(ctx, phone)
    if (cached != null || snapshot != null) {
        // 盘快照存的是原样字符串（`WalletData.money`），这里要和内存值一样收敛成 Double
        val amount = cached?.first ?: snapshot?.value?.trim()?.toDoubleOrNull()
        val at = cached?.second ?: snapshot?.savedAt ?: 0L
        emit(
            HomeQuickCardState.Data(
                HomeQuickShowerValue(
                    device,
                    devices,
                    amount,
                    at,
                    walletUnavailable = false,
                ),
                fetchedAt = at,
                stale = true,
            ),
        )
    } else {
        // 运行态是本地实时数据：先上设备与开/关状态，钱包在后台补。
        emit(
            HomeQuickCardState.Data(
                HomeQuickShowerValue(device, devices, null, 0L, walletUnavailable = false),
                stale = true,
            ),
        )
    }

    val wallet = try {
        ShowerRuntime.wallet()
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (_: Throwable) {
        null
    }
    val amount = wallet?.money?.trim()?.toDoubleOrNull()
    // 2.2.5：成功读到就落盘，下次冷启动首屏直接用（盘缓存只负责首屏，刷新频率不因此改变）
    val moneyText = wallet?.money?.trim()
    if (!phone.isNullOrBlank() && !moneyText.isNullOrBlank()) {
        ServiceSnapshots.saveShower(ctx, phone, moneyText)
    }
    val latestDevices = ShowerRuntime.boundDevices()
    val latestDevice = latestDevices.firstOrNull { it.snCode == device.snCode }
        ?: ShowerRuntime.preferredDevice()
        ?: device

    if (amount != null) {
        val at = System.currentTimeMillis()
        HomeQuickCache.putShowerWallet(phone, amount, at)
        emit(
            HomeQuickCardState.Data(
                HomeQuickShowerValue(latestDevice, latestDevices, amount, at, walletUnavailable = false),
                fetchedAt = at,
                stale = false,
            ),
        )
    } else if (cached != null || snapshot != null) {
        val lastAmount = cached?.first ?: snapshot?.value?.trim()?.toDoubleOrNull()
        val lastAt = cached?.second ?: snapshot?.savedAt ?: 0L
        emit(
            HomeQuickCardState.Data(
                HomeQuickShowerValue(
                    latestDevice,
                    latestDevices,
                    lastAmount,
                    lastAt,
                    walletUnavailable = false,
                ),
                fetchedAt = lastAt,
                stale = true,
                notice = "余额刷新失败，显示上次余额",
            ),
        )
    } else {
        emit(
            HomeQuickCardState.Data(
                HomeQuickShowerValue(latestDevice, latestDevices, null, 0L, walletUnavailable = true),
                stale = true,
                notice = "无法读取余额",
            ),
        )
    }
}


/**
 * 一卡通：微生活身份 → 电子钱包余额。余额不落盘，每次进首页 / 下拉刷新都重新读；
 * 无绑定是状态（去绑定），不是错误。
 */
private suspend fun loadVcard(
    ctx: Context,
    emit: (HomeQuickCardState<HomeQuickVcardValue>) -> Unit,
) {
    // 一卡通门户口径优先（CAS 会话，60 秒缓存）；拿不到再回退微生活电子钱包。
    val portalBalance = try {
        EpayPortalApi.balance()
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (_: Throwable) {
        null
    }
    if (!portalBalance.isNullOrBlank()) {
        emit(
            HomeQuickCardState.Data(
                HomeQuickVcardValue(balance = portalBalance),
                fetchedAt = System.currentTimeMillis(),
                stale = false,
            )
        )
        return
    }

    // 微生活电子钱包兜底。epay 的 JSON 接口（/api/infor、miniprogram/*）在 App 端不可用，
    // 门户只提供余额与最近 3 条交易，详见 `scnu-wsl/apps/onecard/API.md`。
    val session = try {
        withContext(Dispatchers.IO) { WslSessionStore.load(ctx) }
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (_: Throwable) {
        emit(HomeQuickCardState.Error("登录信息已失效，请重新绑定"))
        return
    }
    if (session == null) {
        emit(HomeQuickCardState.LoggedOut)
        return
    }
    try {
        val wallet = VcardApi.wallet(session)
        if (wallet == null) {
            emit(HomeQuickCardState.Error("余额读取失败，请重试"))
        } else {
            emit(
                HomeQuickCardState.Data(
                    HomeQuickVcardValue(balance = wallet.balance),
                    fetchedAt = System.currentTimeMillis(),
                    stale = false,
                )
            )
        }
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (_: Throwable) {
        emit(HomeQuickCardState.Error("一卡通读取失败，请重试"))
    }
}

/**
 * 电费：微生活身份 → 账户 → 余额 + 最近一笔用能账单。
 * 先上进程内缓存（按 userCode 隔离），失败保留旧值 + 行内提示；无绑定是状态，不是错误。
 */
private suspend fun loadElectricity(
    ctx: Context,
    emit: (HomeQuickCardState<HomeQuickElectricityValue>) -> Unit,
) {
    val session = try {
        withContext(Dispatchers.IO) { WslSessionStore.load(ctx) }
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (_: Throwable) {
        emit(HomeQuickCardState.Error("登录信息已失效，请重新绑定"))
        return
    }
    if (session == null) {
        HomeQuickCache.clearElectricity()
        // 与「已绑定身份但没电表」区分：前者直接去微信绑定，后者才进智能用电页。
        emit(HomeQuickCardState.LoggedOut)
        return
    }

    val cached = HomeQuickCache.electricity(session.userCode)
    if (cached != null) {
        emit(HomeQuickCardState.Data(cached, fetchedAt = cached.fetchedAt, stale = true))
    } else {
        emit(HomeQuickCardState.Loading)
    }

    try {
        val user = ElectricityClient.open(session.tenantCode, session.userCode)
        val accounts = ElectricityClient.accounts(user)
        val account = accounts.firstOrNull()
        if (account == null) {
            HomeQuickCache.clearElectricity()
            emit(HomeQuickCardState.NotBound)
            return
        }
        val balance = account.totalScale.ifBlank { account.balance }
        val readDate = latestReadDate(account.meters)
        val yesterdayBalance = withContext(Dispatchers.IO) {
            runCatching {
                readDate?.let { date ->
                    val prev = runCatching { LocalDate.parse(date).minusDays(1).toString() }.getOrNull()
                    prev?.let { ElectricityBalanceStore.balanceOn(ctx, session.userCode, account.id, it) }
                }
            }.getOrNull()
        }
        withContext(Dispatchers.IO) {
            // 本地快照失败不应把已经拿到的余额打回错误态。
            runCatching {
                readDate?.let {
                    ElectricityBalanceStore.record(ctx, session.userCode, account.id, it, balance)
                }
            }
        }
        val spend = yesterdaySpend(LocalDate.now(), readDate, balance, yesterdayBalance)
        val value = HomeQuickElectricityValue(
            accountName = account.name.ifBlank { "用电账户" },
            balance = balance,
            usageLabel = "昨日消费",
            usageAmount = spend,
            fetchedAt = System.currentTimeMillis(),
        )
        HomeQuickCache.putElectricity(session.userCode, value)
        emit(HomeQuickCardState.Data(value, fetchedAt = value.fetchedAt, stale = false))
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Throwable) {
        val message = electricityMessage(e)
        if (cached != null) {
            emit(
                HomeQuickCardState.Data(
                    cached,
                    fetchedAt = cached.fetchedAt,
                    stale = true,
                    notice = message,
                ),
            )
        } else {
            emit(HomeQuickCardState.Error(message))
        }
    }
}



private fun electricityMessage(error: Throwable): String = when {
    error is ElectricityException && error.needReauth ->
        "用电身份已失效，请回川师微生活重绑"
    error is ElectricityException ->
        error.message?.takeIf { it.isNotBlank() } ?: "用电服务暂时不可用"
    else -> "用电服务连接失败，请检查网络"
}

/* ─────────────────────────── 进程内缓存 ─────────────────────────── */

/** 首页行的进程内旧值；不落盘，换账号 / 换手机号自动失效。 */
private object HomeQuickCache {
    private var showerPhone: String = ""
    private var showerAmount: Double? = null
    private var showerAt: Long = 0L
    private var electricityOwner: String = ""
    private var electricityValue: HomeQuickElectricityValue? = null

    @Synchronized
    fun showerWallet(phone: String): Pair<Double, Long>? {
        if (phone.isBlank() || phone != showerPhone) return null
        return showerAmount?.let { it to showerAt }
    }

    @Synchronized
    fun putShowerWallet(phone: String, amount: Double, at: Long) {
        showerPhone = phone
        showerAmount = amount
        showerAt = at
    }

    @Synchronized
    fun electricity(userCode: String): HomeQuickElectricityValue? =
        electricityValue?.takeIf { userCode.isNotBlank() && userCode == electricityOwner }

    @Synchronized
    fun putElectricity(userCode: String, value: HomeQuickElectricityValue) {
        electricityOwner = userCode
        electricityValue = value
    }

    @Synchronized
    fun clearElectricity() {
        electricityOwner = ""
        electricityValue = null
    }
}

/* ─────────────────────────── 小工具 ─────────────────────────── */

private fun formatDuration(seconds: Int): String = "%d:%02d".format(seconds / 60, seconds % 60)

private fun moneyOrDash(value: Double?): String =
    value?.let { MoneyFormat.withSymbol(it) } ?: "—"

/** 接口金额是字符串（`"55.19"` / `"0.000"`），空值统一「—」，不猜单位。 */
private fun yuanText(raw: String): String {
    val v = raw.trim()
    return when {
        v.isBlank() -> "—"
        v.startsWith("¥") -> v
        else -> "¥$v"
    }
}

/** 「选择设备」父项 id：只用来展开子项，不会被当成设备选中。 */
private const val MenuParentDevices = "devices"
