package cn.edu.sicnu.scnujw.ui.wsl.apps.libic

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import cn.edu.sicnu.scnujw.core.wsl.libic.LibicClient
import cn.edu.sicnu.scnujw.core.wsl.libic.LibicException
import cn.edu.sicnu.scnujw.core.wsl.libic.LibicSession
import cn.edu.sicnu.scnujw.core.wsl.libic.ReserveDevice
import cn.edu.sicnu.scnujw.ui.common.CANCEL
import cn.edu.sicnu.scnujw.ui.common.LIBIC_BOOK_CONFIRM
import cn.edu.sicnu.scnujw.ui.common.ScnuBadge
import cn.edu.sicnu.scnujw.ui.common.ScnuButtonVariant
import cn.edu.sicnu.scnujw.ui.common.ScnuChip
import cn.edu.sicnu.scnujw.ui.common.ScnuDialog
import cn.edu.sicnu.scnujw.ui.common.ScnuNotice
import cn.edu.sicnu.scnujw.ui.common.ScnuOption
import cn.edu.sicnu.scnujw.ui.common.ScnuOptionDialog
import cn.edu.sicnu.scnujw.ui.common.ScnuPage
import cn.edu.sicnu.scnujw.ui.common.scnuTopInset
import cn.edu.sicnu.scnujw.ui.common.ScnuPickerChip
import cn.edu.sicnu.scnujw.ui.common.ScnuPrimaryButton
import cn.edu.sicnu.scnujw.ui.common.ScnuStateView
import cn.edu.sicnu.scnujw.ui.common.ScnuTopTextAction
import cn.edu.sicnu.scnujw.ui.common.ScnuBadgeTone
import cn.edu.sicnu.scnujw.ui.common.ScnuNoticeTone
import cn.edu.sicnu.scnujw.ui.theme.ScnuGeometry
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpace
import cn.edu.sicnu.scnujw.ui.theme.ScnuType
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime

/** 待二次确认的预约：第一次弹窗只选时段，点「确认预约」后再弹确认框。 */
private data class SeatBooking(
    val device: ReserveDevice,
    val begin: String,
    val end: String,
)

/**
 * 图书馆座位预约页（libic）。
 *
 * 结构与交互：
 *  - 日期只给「今天 / 明天」（官方规则：每天 7:00 放次日号，只可约当日/次日）；
 *  - 楼层 / 房间来自 `seatMenu`（campus → floor → room），叶子 id 就是 `/reserve.roomIds`；
 *  - 座位网格按设备序号排列，状态只有空闲 / 已占 / 不可选（只读）；
 *  - 点空闲座位先弹「开始 / 结束」时段（30 分钟粒度），再弹一次确认框才真正提交——
 *    服务端没有幂等键，重复提交会真的产生多条预约。
 *
 * 所有请求由 [LibicClient] 串行限流（相邻请求 ≥2.5s），页面不自己 sleep。
 */
@Composable
fun LibicSeatScreen(
    onBack: () -> Unit,
    onNeedLogin: () -> Unit,
    onLoggedOut: () -> Unit,
    onOpenOrders: (() -> Unit)? = null,
) {
    val vm: LibicSeatViewModel = viewModel()
    LaunchedEffect(Unit) { vm.onEnter() }
    LaunchedEffect(vm.authRequired) { if (vm.authRequired) onNeedLogin() }
    LaunchedEffect(vm.signedOut) { if (vm.signedOut) onLoggedOut() }

    ScnuPage(
        title = "座位预约",
        subtitle = vm.remainLabel,
        onBack = onBack,
        largeTitle = false,
        actions = {
            ScnuTopTextAction(
                text = if (vm.loadingRooms || vm.loadingSeats) "刷新中" else "刷新",
                onClick = { vm.refresh() },
                enabled = !vm.loadingRooms && !vm.loadingSeats && !vm.actionBusy,
            )
            ScnuTopTextAction(
                text = "退出",
                onClick = { vm.logout() },
                enabled = !vm.actionBusy,
            )
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding).padding(top = scnuTopInset())) {
            when {
                vm.restoring -> ScnuStateView(
                    title = "正在恢复登录态",
                    loading = true,
                    modifier = Modifier.align(Alignment.Center),
                )

                vm.rooms.isEmpty() && vm.loadingRooms -> ScnuStateView(
                    title = "正在读取座位区域",
                    loading = true,
                    modifier = Modifier.align(Alignment.Center),
                )

                vm.rooms.isEmpty() && vm.error != null -> ScnuStateView(
                    title = "座位区域读取失败",
                    body = vm.error,
                    isError = true,
                    actionLabel = "重试",
                    onAction = { vm.loadRooms(force = true) },
                    modifier = Modifier.align(Alignment.Center),
                )

                else -> SeatPane(vm, onOpenOrders)
            }
        }
    }
}

/* ─────────────────────────── 座位页主体 ─────────────────────────── */

@Composable
private fun SeatPane(vm: LibicSeatViewModel, onOpenOrders: (() -> Unit)?) {
    var floorDialog by remember { mutableStateOf(false) }
    var roomDialog by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<ReserveDevice?>(null) }
    var pending by remember { mutableStateOf<SeatBooking?>(null) }

    Column(Modifier.fillMaxSize()) {
        Column(Modifier.padding(horizontal = ScnuGeometry.PageMargin)) {
            Spacer(Modifier.height(ScnuSpace.xs))
            Row(verticalAlignment = Alignment.CenterVertically) {
                ScnuChip(
                    selected = vm.isToday,
                    onClick = { vm.selectDate(LocalDate.now()) },
                    label = "今天",
                )
                Spacer(Modifier.width(ScnuSpace.xs))
                ScnuChip(
                    selected = !vm.isToday,
                    onClick = { vm.selectDate(LocalDate.now().plusDays(1)) },
                    label = "明天",
                )
                Spacer(Modifier.weight(1f))
                Text(
                    vm.date.format(MONTH_DAY),
                    style = ScnuType.Description,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(ScnuSpace.xs))
            Row(verticalAlignment = Alignment.CenterVertically) {
                ScnuPickerChip(
                    value = vm.floor?.name ?: "选择楼层",
                    onClick = { floorDialog = true },
                    modifier = Modifier.weight(1f),
                    label = "楼层",
                    enabled = vm.floors.isNotEmpty() && !vm.actionBusy,
                )
                Spacer(Modifier.width(ScnuSpace.xs))
                ScnuPickerChip(
                    value = vm.room?.name ?: "选择房间",
                    onClick = { roomDialog = true },
                    modifier = Modifier.weight(1f),
                    label = "房间",
                    enabled = (vm.floor?.rooms?.isNotEmpty() == true) && !vm.actionBusy,
                )
            }
            Spacer(Modifier.height(ScnuSpace.xs))
            SeatLegend(count = vm.devices.size)
        }

        Column(Modifier.padding(horizontal = ScnuGeometry.PageMargin)) {
            val successAction: (@Composable () -> Unit)? = if (onOpenOrders != null) {
                {
                    ScnuPrimaryButton(
                        text = "查看",
                        onClick = onOpenOrders,
                        variant = ScnuButtonVariant.Text,
                    )
                }
            } else {
                null
            }
            vm.actionMessage?.let { message ->
                ScnuNotice(
                    text = message,
                    tone = ScnuNoticeTone.Info,
                    action = successAction,
                )
                Spacer(Modifier.height(ScnuSpace.xs))
            }
            vm.actionError?.let { message ->
                ScnuNotice(text = message, tone = ScnuNoticeTone.Error)
                Spacer(Modifier.height(ScnuSpace.xs))
            }
            if (vm.devices.isNotEmpty()) {
                vm.error?.let { message ->
                    ScnuNotice(
                        text = message,
                        tone = ScnuNoticeTone.Error,
                    )
                    Spacer(Modifier.height(ScnuSpace.xs))
                }
                if (vm.loadingSeats) {
                    ScnuNotice(
                        text = "正在更新座位…",
                        tone = ScnuNoticeTone.Info,
                    )
                    Spacer(Modifier.height(ScnuSpace.xs))
                }
            }
        }

        when {
            vm.loadingSeats && vm.devices.isEmpty() -> ScnuStateView(
                title = "正在读取座位",
                loading = true,
                modifier = Modifier.weight(1f),
            )

            vm.error != null && vm.devices.isEmpty() -> ScnuStateView(
                title = "座位读取失败",
                body = vm.error,
                isError = true,
                actionLabel = "重试",
                onAction = { vm.loadSeats() },
                modifier = Modifier.weight(1f),
            )

            vm.devices.isEmpty() -> ScnuStateView(
                title = "这个房间当天没有座位",
                body = "换一天或换一个房间试试。",
                actionLabel = "重试",
                onAction = { vm.loadSeats() },
                modifier = Modifier.weight(1f),
            )

            else -> SeatGrid(
                devices = vm.devices,
                enabled = !vm.actionBusy,
                onSelect = { selected = it },
                modifier = Modifier.weight(1f),
            )
        }
    }

    // 楼层 / 房间选择走统一单选弹窗，保留「N 间」「余 N / N」副标题。
    if (floorDialog) {
        val options = vm.floors.mapIndexed { index, floor ->
            ScnuOption(
                id = index.toString(),
                label = floor.path.ifBlank { floor.name },
                subtitle = "${floor.rooms.size} 间",
            )
        }
        val selectedId = vm.floor?.let { current ->
            vm.floors.indexOfFirst { it == current }.takeIf { it >= 0 }?.toString()
        }
        ScnuOptionDialog(
            visible = true,
            title = "选择楼层",
            options = options,
            selected = selectedId,
            onSelect = { id ->
                id.toIntOrNull()?.let { index -> vm.floors.getOrNull(index) }?.let(vm::selectFloor)
            },
            onDismissRequest = { floorDialog = false },
        )
    }

    if (roomDialog) {
        val options = vm.floor?.rooms.orEmpty().map { room ->
            ScnuOption(
                id = room.id.toString(),
                label = room.name,
                subtitle = room.remain?.let { "余 $it / ${room.total ?: "—"}" },
            )
        }
        ScnuOptionDialog(
            visible = true,
            title = "选择房间",
            options = options,
            selected = vm.room?.id?.toString(),
            onSelect = { id ->
                vm.floor?.rooms
                    ?.firstOrNull { it.id.toString() == id }
                    ?.let(vm::selectRoom)
            },
            onDismissRequest = { roomDialog = false },
        )
    }

    selected?.let { device ->
        SeatSlotDialog(
            device = device,
            date = vm.date,
            busy = vm.actionBusy,
            onDismiss = { selected = null },
            onConfirm = { begin, end ->
                selected = null
                pending = SeatBooking(device, begin, end)
            },
        )
    }

    pending?.let { booking ->
        ConfirmReserveDialog(
            booking = booking,
            date = vm.date,
            busy = vm.actionBusy,
            onDismiss = { pending = null },
            onConfirm = {
                pending = null
                vm.reserve(booking.device, vm.date, booking.begin, booking.end)
            },
        )
    }
}

/** 图例：三种状态各一枚徽章，文案与网格里的 cell 一一对应。 */
@Composable
private fun SeatLegend(count: Int) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        ScnuBadge("空闲", tone = ScnuBadgeTone.Accent)
        Spacer(Modifier.width(ScnuSpace.xs))
        ScnuBadge("已占", tone = ScnuBadgeTone.Neutral)
        Spacer(Modifier.width(ScnuSpace.xs))
        ScnuBadge("不可选", tone = ScnuBadgeTone.Muted)
        Spacer(Modifier.weight(1f))
        if (count > 0) {
            Text(
                "共 $count 个",
                style = ScnuType.Caption,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SeatGrid(
    devices: List<ReserveDevice>,
    enabled: Boolean,
    onSelect: (ReserveDevice) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 76.dp),
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(
            start = ScnuGeometry.PageMargin,
            end = ScnuGeometry.PageMargin,
            top = ScnuSpace.xs,
            bottom = ScnuSpace.xl,
        ),
        horizontalArrangement = Arrangement.spacedBy(ScnuSpace.xs),
        verticalArrangement = Arrangement.spacedBy(ScnuSpace.xs),
    ) {
        items(devices, key = { it.devId }) { device ->
            SeatCell(device, enabled = enabled, onClick = { onSelect(device) })
        }
    }
}

@Composable
private fun SeatCell(device: ReserveDevice, enabled: Boolean, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val state = seatStateOf(device)
    val shape = ScnuGeometry.CourseShape
    val (background, labelColor) = when (state) {
        LibicSeatState.Free -> cs.primaryContainer to cs.primary
        LibicSeatState.Occupied -> cs.surfaceVariant to cs.onSurfaceVariant
        LibicSeatState.Unavailable -> Color.Transparent to cs.onSurfaceVariant
    }
    val label = when (state) {
        LibicSeatState.Free -> "空闲"
        LibicSeatState.Occupied -> "已占"
        LibicSeatState.Unavailable -> "不可选"
    }
    Column(
        Modifier
            .aspectRatio(1f)
            .clip(shape)
            .background(background)
            .then(
                // 不可选：透明底 + Hairline 斜线；状态文字同时存在，颜色不是唯一信息
                if (state == LibicSeatState.Unavailable) {
                    Modifier.drawBehind {
                        drawLine(
                            color = cs.outline,
                            start = Offset(size.width, 0f),
                            end = Offset(0f, size.height),
                            strokeWidth = 1.dp.toPx(),
                        )
                    }
                } else {
                    Modifier
                },
            )
            .border(
                width = if (state == LibicSeatState.Free) 0.dp else ScnuGeometry.Hairline,
                color = if (state == LibicSeatState.Free) Color.Transparent else cs.outline,
                shape = shape,
            )
            .clickable(
                enabled = enabled && state == LibicSeatState.Free,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(ScnuSpace.xxs),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            device.devName.ifBlank { device.devSn.toString() },
            style = ScnuType.Label,
            color = labelColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            label,
            style = ScnuType.Caption,
            color = labelColor,
        )
    }
}

/* ─────────────────────────── 时段与确认弹窗 ─────────────────────────── */

/**
 * 第一次弹窗：只选开始 / 结束时间（30 分钟粒度）。
 * 点「确认预约」不提交，而是交给外层弹第二次确认框。
 */
@Composable
private fun SeatSlotDialog(
    device: ReserveDevice,
    date: LocalDate,
    busy: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (begin: String, end: String) -> Unit,
) {
    val today = date == LocalDate.now()
    val now = remember(device.devId) { LocalTime.now().format(HOUR_MINUTE) }
    val windowStart = remember(device.devId) {
        device.openStart.ifBlank { device.openTimes.firstOrNull()?.openStartTime.orEmpty() }
    }
    val windowEnd = remember(device.devId) {
        device.openEnd.ifBlank { device.openTimes.lastOrNull()?.openEndTime.orEmpty() }
    }

    // 服务端规则：openTimes[0].openLimit 的第 2 位（2）为 1 时，**禁止自由选择时间**，
    // 只能整段预约（前端 isNotFreelySelectTime 的判定，chunk-04df921b）。
    // 实测狮子山一楼自习室 openLimit=2，属于这种房间。
    val notFreeTime = remember(device.devId) {
        device.openTimes.isNotEmpty() && ((device.openTimes.firstOrNull()?.openLimit ?: 0) and 2) != 0
    }

    // 禁止自由选择时的可选整段：今天从「现在」起算，其余按 openTimes 原样。
    val segments = remember(device.devId, today, now) {
        if (!notFreeTime) {
            emptyList()
        } else {
            device.openTimes.mapNotNull { t ->
                val openStart = t.openStartTime
                val openEnd = t.openEndTime
                when {
                    openStart.isBlank() || openEnd.isBlank() -> null
                    !today -> openStart to openEnd
                    now >= openEnd -> null
                    now > openStart -> now to openEnd
                    else -> openStart to openEnd
                }
            }
        }
    }
    var pickedSegment by remember(device.devId) { mutableStateOf(segments.firstOrNull()) }

    val starts = remember(device.devId, today, windowStart, windowEnd) {
        val all = timeSlots(windowStart, windowEnd)
        if (today) all.filter { it > now } else all
    }
    var start by remember(device.devId) { mutableStateOf(starts.firstOrNull().orEmpty()) }
    val minMinutes = device.resvRule?.minResvTime?.takeIf { it > 0 } ?: LIBIC_SLOT_STEP_MINUTES
    val maxMinutes = device.resvRule?.maxResvTime?.takeIf { it > 0 } ?: 240
    val ends = remember(start, minMinutes, maxMinutes, windowEnd) {
        endSlots(start, windowEnd, minMinutes, maxMinutes)
    }
    var pickedEnd by remember(device.devId, start) { mutableStateOf<String?>(null) }
    val freeEnd = pickedEnd?.takeIf { it in ends } ?: ends.firstOrNull()

    // 统一成最终提交的两个时间点
    val begin = if (notFreeTime) pickedSegment?.first.orEmpty() else start
    val end = if (notFreeTime) pickedSegment?.second else freeEnd

    var startDialog by remember { mutableStateOf(false) }
    var endDialog by remember { mutableStateOf(false) }
    var segmentDialog by remember { mutableStateOf(false) }

    ScnuDialog(
        visible = true,
        onDismissRequest = onDismiss,
        title = device.devName.ifBlank { "座位 ${device.devId}" },
        message = null,
        confirmText = "确认预约",
        onConfirm = { if (end != null) onConfirm(begin, end) },
        confirmEnabled = !busy && end != null && begin.isNotBlank() && !device.onlyView,
        dismissText = CANCEL,
        content = {
            Column {
                Text(
                    "${device.roomName} · $windowStart-$windowEnd · ${date.format(MONTH_DAY)}",
                    style = ScnuType.Description,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (!notFreeTime) {
                    device.resvRule?.let {
                        Text(
                            "单次 ${minMinutes}–${maxMinutes} 分钟，${it.timeInterval} 分钟粒度；本页按 30 分钟取整。",
                            style = ScnuType.Description,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Spacer(Modifier.height(ScnuSpace.m))
                when {
                    device.onlyView -> Text(
                        "这个座位当前只读，不能预约。",
                        color = MaterialTheme.colorScheme.error,
                        style = ScnuType.Body,
                    )

                    notFreeTime -> {
                        Text(
                            "该房间只能按开放时段整段预约。",
                            style = ScnuType.Description,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(ScnuSpace.xs))
                        if (segments.isEmpty()) {
                            Text(
                                if (today) "今天已无可预约时段（闭馆或已过开放时间）。" else "当天没有可预约时段。",
                                color = MaterialTheme.colorScheme.error,
                                style = ScnuType.Body,
                            )
                        } else {
                            ScnuPickerChip(
                                value = pickedSegment?.let { "${it.first} - ${it.second}" } ?: "选择时段",
                                onClick = { segmentDialog = true },
                                label = "预约时段",
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Spacer(Modifier.height(ScnuSpace.xs))
                            Text(
                                pickedSegment?.let { "${date.format(MONTH_DAY)} ${it.first} - ${it.second}" }
                                    ?: "请选择时段",
                                style = ScnuType.Body,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }

                    starts.isEmpty() -> Text(
                        if (today) "今天已无可预约时段（闭馆或已过开放时间）。" else "当天没有可预约时段。",
                        color = MaterialTheme.colorScheme.error,
                        style = ScnuType.Body,
                    )

                    else -> {
                        ScnuPickerChip(
                            value = start,
                            onClick = { startDialog = true },
                            label = "开始",
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(ScnuSpace.xs))
                        ScnuPickerChip(
                            value = freeEnd ?: "选择结束时间",
                            onClick = { endDialog = true },
                            label = "结束",
                            modifier = Modifier.fillMaxWidth(),
                            enabled = ends.isNotEmpty(),
                        )
                        Spacer(Modifier.height(ScnuSpace.xs))
                        Text(
                            if (freeEnd != null) {
                                "${date.format(MONTH_DAY)} $start - $freeEnd"
                            } else {
                                "剩余时间不足最短预约时长。"
                            },
                            style = ScnuType.Body,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
        },
    )

    if (segmentDialog) {
        ScnuOptionDialog(
            visible = true,
            title = "选择时段",
            options = segments.map { ScnuOption(id = "${it.first}|${it.second}", label = "${it.first} - ${it.second}") },
            selected = pickedSegment?.let { "${it.first}|${it.second}" },
            onSelect = { id ->
                pickedSegment = segments.firstOrNull { "${it.first}|${it.second}" == id }
            },
            onDismissRequest = { segmentDialog = false },
        )
    }

    if (startDialog) {
        ScnuOptionDialog(
            visible = true,
            title = "选择开始时间",
            options = starts.map { ScnuOption(id = it, label = it) },
            selected = start,
            onSelect = { start = it },
            onDismissRequest = { startDialog = false },
        )
    }

    if (endDialog) {
        ScnuOptionDialog(
            visible = true,
            title = "选择结束时间",
            options = ends.map { ScnuOption(id = it, label = it) },
            selected = freeEnd,
            onSelect = { pickedEnd = it },
            onDismissRequest = { endDialog = false },
        )
    }
}

/** 第二次确认：明确座位、日期、时段，并提示取消规则；确认后才调用写接口。 */
@Composable
private fun ConfirmReserveDialog(
    booking: SeatBooking,
    date: LocalDate,
    busy: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    ScnuDialog(
        visible = true,
        onDismissRequest = onDismiss,
        title = "确认预约",
        message = null,
        confirmText = if (busy) "提交中…" else "确认提交",
        onConfirm = onConfirm,
        confirmEnabled = !busy,
        dismissText = CANCEL,
        content = {
            Text(
                booking.device.devName.ifBlank { "座位 ${booking.device.devId}" },
                style = ScnuType.RowTitle,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                booking.device.roomName,
                style = ScnuType.Description,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(ScnuSpace.m))
            Text(
                "${date.format(MONTH_DAY)} ${booking.begin} - ${booking.end}",
                style = ScnuType.Body,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(ScnuSpace.m))
            Text(
                LIBIC_BOOK_CONFIRM,
                style = ScnuType.Description,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        },
    )
}

/* ─────────────────────────── 状态 ─────────────────────────── */

class LibicSeatViewModel : ViewModel() {
    var restoring by mutableStateOf(true)
        private set

    /** 登录态失效：页面应跳到登录页（由宿主切页）。 */
    var authRequired by mutableStateOf(false)
        private set
    var signedOut by mutableStateOf(false)
        private set

    // 区域
    var rooms by mutableStateOf<List<LibicRoomLeaf>>(emptyList())
        private set
    var floors by mutableStateOf<List<LibicFloor>>(emptyList())
        private set
    var floor by mutableStateOf<LibicFloor?>(null)
        private set
    var room by mutableStateOf<LibicRoomLeaf?>(null)
        private set
    var date by mutableStateOf(LocalDate.now())
        private set

    // 座位
    var devices by mutableStateOf<List<ReserveDevice>>(emptyList())
        private set
    var loadingRooms by mutableStateOf(false)
        private set
    var loadingSeats by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    // 写操作
    var actionBusy by mutableStateOf(false)
        private set
    var actionMessage by mutableStateOf<String?>(null)
        private set
    var actionError by mutableStateOf<String?>(null)
        private set

    val isToday: Boolean
        get() = date == LocalDate.now()

    /**
     * 页头副标题的「余 N / N」。
     * 座位已上屏时按当前状态实时统计空闲数（与网格、图例同一口径）；
     * 座位还没回来时退回 `seatMenu` 的房间余量，但那只代表今天，换到明天就不再套用。
     */
    val remainLabel: String?
        get() {
            val list = devices
            if (list.isNotEmpty()) {
                val free = list.count { seatStateOf(it) == LibicSeatState.Free }
                return "余 $free / ${list.size}"
            }
            if (!isToday) return null
            val remain = room?.remain ?: return null
            val total = room?.total ?: return null
            return "余 $remain / $total"
        }

    private var bootstrapped = false
    private var roomsLoaded = false

    /** 座位请求序号：快速切日期/房间时只让最后一次结果上屏。 */
    private var seatsSeq = 0

    /**
     * 每次页面进入都调用：首次恢复登录态并加载；从登录页回来后清掉 [authRequired]
     * 并强制重载（token 已经换新）。
     */
    fun onEnter() {
        if (!bootstrapped) {
            bootstrap()
            return
        }
        signedOut = false
        if (!LibicSession.isLoggedIn) {
            authRequired = true
            return
        }
        if (!roomsLoaded) {
            // 退出登录后换账号：上一账号的区域/座位必须清掉再重拉
            loadRooms(force = true)
            return
        }
        if (authRequired) {
            authRequired = false
            loadRooms(force = true)
        }
    }

    private fun bootstrap() {
        bootstrapped = true
        viewModelScope.launch {
            if (!LibicSession.isLoggedIn) {
                runCatching { LibicClient.restoreSession() }
            }
            restoring = false
            if (!LibicSession.isLoggedIn) {
                authRequired = true
                return@launch
            }
            loadRooms()
        }
    }

    fun refresh() {
        if (loadingRooms || loadingSeats) return
        loadRooms(force = true)
    }

    fun loadRooms(force: Boolean = false) {
        if (loadingRooms) return
        if (roomsLoaded && !force) return
        loadingRooms = true
        error = null
        viewModelScope.launch {
            runCatching { LibicClient.seatMenu() }
                .onSuccess { tree ->
                    val flat = flattenRooms(tree)
                    rooms = flat
                    floors = groupFloors(flat)
                    val keptFloor = floors.firstOrNull { it.path == floor?.path } ?: floors.firstOrNull()
                    floor = keptFloor
                    val keptRoom = keptFloor?.rooms?.firstOrNull { it.id == room?.id }
                        ?: keptFloor?.rooms?.firstOrNull()
                    room = keptRoom
                    roomsLoaded = true
                    if (flat.isEmpty()) {
                        devices = emptyList()
                        error = "图书馆没有返回可预约的座位区域（seatMenu 为空）。"
                    } else {
                        loadSeats()
                    }
                }
                .onFailure {
                    roomsLoaded = false
                    error = handleFailure(it)
                }
            loadingRooms = false
        }
    }

    fun selectDate(value: LocalDate) {
        if (value == date) return
        date = value
        devices = emptyList()
        loadSeats()
    }

    fun selectFloor(value: LibicFloor) {
        if (value.path == floor?.path) return
        floor = value
        room = value.rooms.firstOrNull()
        devices = emptyList()
        if (room == null) {
            error = "这个楼层没有可选房间。"
        } else {
            loadSeats()
        }
    }

    fun selectRoom(value: LibicRoomLeaf) {
        if (value.id == room?.id) return
        room = value
        devices = emptyList()
        loadSeats()
    }

    fun loadSeats() {
        val current = room ?: return
        val requestedDate = date
        val seq = ++seatsSeq
        loadingSeats = true
        error = null
        viewModelScope.launch {
            runCatching {
                LibicClient.reserves(
                    resvDates = requestedDate.format(COMPACT_DATE),
                    roomIds = current.id.toString(),
                )
            }
                .onSuccess { if (seq == seatsSeq) devices = sortedSeats(it) }
                .onFailure {
                    if (seq == seatsSeq) {
                        devices = emptyList()
                        error = handleFailure(it)
                    }
                }
            if (seq == seatsSeq) loadingSeats = false
        }
    }

    fun reserve(device: ReserveDevice, date: LocalDate, begin: String, end: String) {
        val day = date.format(LONG_DATE)
        mutate("预约") {
            LibicClient.reserve(
                devId = device.devId,
                beginTime = "$day $begin:00",
                endTime = "$day $end:00",
            )
            "${device.devName.ifBlank { "座位" }} 已提交预约：$begin-$end，请到「我的预约」核对"
        }
    }

    fun logout() {
        if (actionBusy) return
        actionBusy = true
        viewModelScope.launch {
            // 服务端失败也继续本地登出：设备上的凭据必须清掉
            runCatching { LibicClient.signOut() }
            seatsSeq++
            rooms = emptyList()
            floors = emptyList()
            floor = null
            room = null
            devices = emptyList()
            roomsLoaded = false
            error = null
            actionMessage = null
            actionError = null
            signedOut = true
            actionBusy = false
        }
    }

    /**
     * 写操作的公共外壳：串行执行、成功后刷新当天座位。
     * 服务端没有幂等键，用 [actionBusy] 防重复点击——同一请求重复提交会真的产生多条预约。
     */
    private fun mutate(label: String, block: suspend () -> String) {
        if (actionBusy) return
        actionBusy = true
        actionError = null
        actionMessage = null
        viewModelScope.launch {
            runCatching { block() }
                .onSuccess {
                    actionMessage = it
                    loadSeats()
                }
                .onFailure { actionError = "$label 失败：${handleFailure(it)}" }
            actionBusy = false
        }
    }

    /**
     * 统一失败处理：300/301（会话失效）时要求宿主回登录页；
     * 其它错误原样返回给页面展示服务端的中文原因。
     */
    private fun handleFailure(e: Throwable): String {
        if (e is LibicException && e.needReauth) {
            // 会话失效：先清掉上一账号的数据，登录回来后从 seatMenu 重新拉
            authRequired = true
            seatsSeq++
            rooms = emptyList()
            floors = emptyList()
            floor = null
            room = null
            devices = emptyList()
            roomsLoaded = false
        }
        return libicErrorText(e)
    }
}
