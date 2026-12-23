package cn.edu.sicnu.scnujw.ui.wsl.apps

import android.Manifest
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import cn.edu.sicnu.scnujw.core.wsl.WslSessionStore
import cn.edu.sicnu.scnujw.core.wsl.seat.Seat
import cn.edu.sicnu.scnujw.core.wsl.seat.SeatBuilding
import cn.edu.sicnu.scnujw.core.wsl.seat.SeatClient
import cn.edu.sicnu.scnujw.core.wsl.seat.SeatException
import cn.edu.sicnu.scnujw.core.wsl.seat.SeatOrder
import cn.edu.sicnu.scnujw.core.wsl.seat.SeatRoom
import cn.edu.sicnu.scnujw.core.wsl.seat.SeatRow
import cn.edu.sicnu.scnujw.core.wsl.seat.SeatSetting
import cn.edu.sicnu.scnujw.core.wsl.seat.SeatSlots
import cn.edu.sicnu.scnujw.ui.common.CANCEL
import cn.edu.sicnu.scnujw.ui.common.NETWORK_HINT
import cn.edu.sicnu.scnujw.ui.common.RETRY
import cn.edu.sicnu.scnujw.ui.common.ScnuAnchorMenu
import cn.edu.sicnu.scnujw.ui.common.ScnuBadge
import cn.edu.sicnu.scnujw.ui.common.ScnuBadgeTone
import cn.edu.sicnu.scnujw.ui.common.ScnuButtonVariant
import cn.edu.sicnu.scnujw.ui.common.ScnuChip
import cn.edu.sicnu.scnujw.ui.common.ScnuDialog
import cn.edu.sicnu.scnujw.ui.common.ScnuDivider
import cn.edu.sicnu.scnujw.ui.common.ScnuGroup
import cn.edu.sicnu.scnujw.ui.common.ScnuMenuEntry
import cn.edu.sicnu.scnujw.ui.common.ScnuNotice
import cn.edu.sicnu.scnujw.ui.common.ScnuNoticeTone
import cn.edu.sicnu.scnujw.ui.common.ScnuPage
import cn.edu.sicnu.scnujw.ui.common.scnuTopInset
import cn.edu.sicnu.scnujw.ui.common.ScnuPickerChip
import cn.edu.sicnu.scnujw.ui.common.ScnuPrimaryButton
import cn.edu.sicnu.scnujw.ui.common.ScnuSectionTitle
import cn.edu.sicnu.scnujw.ui.common.ScnuStateView
import cn.edu.sicnu.scnujw.ui.common.ScnuTopBarAction
import cn.edu.sicnu.scnujw.ui.common.ScnuTopTextAction
import cn.edu.sicnu.scnujw.ui.common.WSL_UNBOUND_HINT
import cn.edu.sicnu.scnujw.ui.common.rememberScnuMenuAnchor
import cn.edu.sicnu.scnujw.ui.common.scnuMenuAnchor
import cn.edu.sicnu.scnujw.ui.theme.ScnuGeometry
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpace
import cn.edu.sicnu.scnujw.ui.theme.ScnuType
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.math.roundToInt

private fun dateLabel(offset: Int): String = when (offset) {
    0 -> "今天"
    1 -> "明天"
    2 -> "后天"
    else -> "第${offset + 1}天"
}

private fun isoDate(offset: Int): String = LocalDate.now().plusDays(offset.toLong()).toString()

/** `yyyy-MM-dd` → `MM-dd`；解析失败原样返回，不吞日期。 */
private fun prettyDate(iso: String): String =
    runCatching {
        LocalDate.parse(iso).format(java.time.format.DateTimeFormatter.ofPattern("MM-dd"))
    }.getOrDefault(iso)

/** 预约接口的时间可能是 `2026-11-07T14:00:00` 或带空格；统一成 `MM-dd HH:mm`。 */
private fun prettyDateTime(raw: String): String =
    raw.replace('T', ' ').trim().take(16)

/** 只取时刻 `HH:mm`；没有日期就直接返回前 5 个字符。 */
private fun clockText(raw: String): String {
    val text = raw.replace('T', ' ').trim()
    val space = text.indexOf(' ')
    return if (space >= 0) text.substring(space + 1).trim().take(5) else text.take(5)
}

/**
 * 微生活·青橄榄座位预约（原生页，route `wsl/seat`）。
 *
 * 首屏顺序：日期 chip → 校区/苑区/楼栋三级 chip → 自习室 Group。
 * 写操作：预约 / 取消 / 签到 / 签退，一律先过二次确认；签到与签退共用同一接口，
 * 客户端如实上报人↔座位距离（需定位权限，超 200 米本地拦下）。
 *
 * 逆向依据：工作区 `scnu-wsl/apps/seat/API.md`（TransCode 网关 + `userToken`）。
 */
@Composable
fun SeatScreen(nav: NavController) {
    val ctx = LocalContext.current
    val vm: SeatViewModel = viewModel()
    LaunchedEffect(Unit) { vm.load(ctx) }

    ScnuPage(
        title = "微生活座位",
        subtitle = "青橄榄自习室",
        onBack = { nav.navigateUp() },
        largeTitle = false,
        actions = {
            ScnuTopTextAction(text = "我的预约", onClick = { nav.navigate("wsl/seat/orders") })
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding).padding(top = scnuTopInset())) {
            when {
                vm.loading && vm.campuses.isEmpty() -> ScnuStateView(
                    title = "正在读取自习室",
                    loading = true,
                )

                vm.error != null && vm.campuses.isEmpty() -> ScnuStateView(
                    title = "座位服务读取失败",
                    body = listOfNotNull(vm.error, vm.hint).joinToString("\n"),
                    isError = true,
                    actionLabel = RETRY,
                    onAction = { vm.load(ctx, force = true) },
                )

                else -> SeatBrowse(vm, nav)
            }
        }
    }
}

@Composable
private fun SeatBrowse(vm: SeatViewModel, nav: NavController) {
    Column(
        Modifier
            .fillMaxSize()
            .couiVerticalScroll(rememberScrollState())
            .padding(horizontal = ScnuGeometry.PageMargin),
    ) {
        Spacer(Modifier.height(ScnuSpace.xs))
        ScnuNotice(
            text = "到馆后 $SIGN_RANGE_METERS 米内签到",
            tone = ScnuNoticeTone.Info,
        )
        Spacer(Modifier.height(ScnuSpace.xs))
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(ScnuSpace.xs),
        ) {
            (0 until vm.setting.dayNum).forEach { offset ->
                ScnuChip(
                    selected = vm.dateOffset == offset,
                    onClick = { vm.pickDate(offset) },
                    label = dateLabel(offset),
                )
            }
        }
        if (vm.error != null) {
            Spacer(Modifier.height(ScnuSpace.xs))
            ScnuNotice(vm.error, tone = ScnuNoticeTone.Error)
        }
        if (vm.campuses.isNotEmpty()) {
            LevelChipRow(
                label = "校区",
                nodes = vm.campuses,
                selected = vm.campusIndex,
                onPick = vm::pickCampus,
            )
        }
        // 苑区 / 楼栋合并成一个两级菜单：COUI 菜单最多两级，校区仍单独一行 chip
        if (vm.areas.isNotEmpty()) {
            BuildingMenuRow(vm)
        }

        Spacer(Modifier.height(ScnuSpace.m))
        ScnuSectionTitle(title = "自习室", count = "${vm.rooms.size} 间")
        Spacer(Modifier.height(ScnuSpace.xs))
        when {
            vm.roomsLoading && vm.rooms.isEmpty() -> ScnuStateView(
                title = "正在读取自习室",
                loading = true,
            )

            vm.rooms.isEmpty() -> ScnuStateView(
                title = "这天没有自习室",
                body = "换个日期或楼栋看看。",
            )

            else -> ScnuGroup {
                if (vm.roomsLoading) {
                    Text(
                        "正在更新…",
                        style = ScnuType.Description,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = ScnuGeometry.CardInset, vertical = ScnuSpace.xs),
                    )
                    ScnuDivider(startIndent = ScnuGeometry.CardInset)
                }
                vm.rooms.forEachIndexed { index, room ->
                    if (index > 0) ScnuDivider(startIndent = ScnuGeometry.CardInset)
                    RoomRow(room) {
                        nav.navigate(
                            "wsl/seat/room/${room.id}?name=${android.net.Uri.encode(room.code)}&date=${vm.dateIso}"
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(ScnuSpace.l))
    }
}

@Composable
private fun RoomRow(room: SeatRoom, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = ScnuGeometry.RowMinHeight)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = ScnuGeometry.CardInset, vertical = ScnuSpace.s),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                room.code,
                style = ScnuType.RowTitle,
                color = cs.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                buildString {
                    if (room.openTime.isNotBlank()) append(room.openTime).append("–").append(room.closeTime)
                    if (room.seatNum > 0) {
                        if (isNotEmpty()) append("  ")
                        append("共 ").append(room.seatNum).append(" 座")
                    }
                    if (room.orderedSeats > 0) append("  已约 ").append(room.orderedSeats)
                },
                style = ScnuType.RowSummary,
                color = cs.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Icon(
            Icons.Filled.ChevronRight,
            contentDescription = null,
            tint = cs.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
    }
}

/**
 * chip 行：左侧类别名 + 可横滑的选项。
 * 类别名不单独占一行——同形胶囊只有「名字」时，用户分不清哪行是校区、哪行是楼栋。
 */
@Composable
private fun LevelChipRow(
    label: String,
    nodes: List<SeatBuilding>,
    selected: Int,
    onPick: (Int) -> Unit,
) {
    if (nodes.isEmpty()) return
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(ScnuSpace.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            style = ScnuType.GroupTitle,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        nodes.forEachIndexed { index, node ->
            ScnuChip(
                selected = selected == index,
                onClick = { onPick(index) },
                label = node.name,
            )
        }
    }
}

/**
 * 苑区 + 楼栋合并成一个菜单入口：COUI 菜单只有两级，正好把苑区当一级、楼栋当二级。
 *
 * items 在每次组合时按当前 `vm.areas` 现算，不在 remember 里缓存：
 * 切校区后列表会重排，缓存的旧楼栋表会让点击落到别的楼。
 */
@Composable
private fun BuildingMenuRow(vm: SeatViewModel) {
    val area = vm.areas.getOrNull(vm.areaIndex) ?: return
    val leaf = vm.leaves.getOrNull(vm.buildingIndex)
    // 没有苑区层的校区：叶子就是苑区本身，不要重复显示两遍同名
    val currentValue = if (leaf != null && leaf.name != area.name) {
        "${area.name} · ${leaf.name}"
    } else {
        area.name
    }
    val anchor = rememberScnuMenuAnchor()
    var expanded by remember { mutableStateOf(false) }

    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(ScnuSpace.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "楼栋",
            style = ScnuType.GroupTitle,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        ScnuPickerChip(
            value = currentValue,
            onClick = { expanded = true },
            modifier = Modifier
                .heightIn(min = ScnuGeometry.TouchTarget)
                .scnuMenuAnchor(anchor)
                // chip 不带类别名前缀，读屏要能听出这是楼栋入口与当前值
                .semantics { contentDescription = "选择楼栋，当前 $currentValue" },
        )
    }
    // 单层：苑区 + 楼栋直接铺平成一行一项（「东苑 · 3 栋」），点一次即选中。
    // COUI 的两级子菜单在手机上要再点一次父项才展开，对「选楼栋」这种单值选择不划算。
    val items = remember(vm.areas, vm.areaIndex, vm.buildingIndex) {
        vm.areas.flatMapIndexed { areaIndex, areaNode ->
            if (areaNode.children.isEmpty()) {
                listOf(
                    ScnuMenuEntry(
                        id = "area:$areaIndex",
                        label = areaNode.name,
                        checked = areaIndex == vm.areaIndex,
                    ),
                )
            } else {
                areaNode.children.mapIndexed { childIndex, child ->
                    ScnuMenuEntry(
                        id = "area:$areaIndex|leaf:$childIndex",
                        label = "${areaNode.name} · ${child.name}",
                        checked = areaIndex == vm.areaIndex && childIndex == vm.buildingIndex,
                    )
                }
            }
        }
    }
    ScnuAnchorMenu(
        expanded = expanded,
        onDismissRequest = { expanded = false },
        anchor = anchor,
        headerText = "选择楼栋",
        items = items,
        onSelect = { id ->
            val target = parseSeatMenuId(id) ?: return@ScnuAnchorMenu
            // 先切苑区再切楼栋：pickBuilding 依赖 pickArea 刚算出的 leaves
            vm.pickArea(target.first)
            target.second?.let(vm::pickBuilding)
        },
    )
}

/** 菜单 id 形如 `area:0|leaf:2`；没有楼栋层时只有 `area:0`，第二段为 null。 */
private fun parseSeatMenuId(id: String): Pair<Int, Int?>? {
    if (!id.startsWith("area:")) return null
    val parts = id.removePrefix("area:").split("|leaf:", limit = 2)
    val areaIndex = parts.getOrNull(0)?.toIntOrNull() ?: return null
    return areaIndex to parts.getOrNull(1)?.toIntOrNull()
}

class SeatViewModel : ViewModel() {
    var setting by mutableStateOf(SeatSetting("11:00", "14:00", 240, 3, false))
        private set
    var campuses by mutableStateOf<List<SeatBuilding>>(emptyList())
        private set
    var areas by mutableStateOf<List<SeatBuilding>>(emptyList())
        private set
    var leaves by mutableStateOf<List<SeatBuilding>>(emptyList())
        private set
    var rooms by mutableStateOf<List<SeatRoom>>(emptyList())
        private set
    var loading by mutableStateOf(false)
        private set
    var roomsLoading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var hint by mutableStateOf<String?>(null)
        private set

    var dateOffset by mutableStateOf(0)
        private set
    var campusIndex by mutableStateOf(0)
        private set
    var areaIndex by mutableStateOf(0)
        private set
    var buildingIndex by mutableStateOf(0)
        private set

    val dateIso: String get() = isoDate(dateOffset)

    private var token: String? = null
    /** 只存 applicationContext：选楼栋时要落盘，但不持有 Activity */
    private var appCtx: Context? = null
    private var started = false

    /** 自习室请求序号：连续切日期/楼栋时只让最后一次结果上屏 */
    private var roomSeq = 0

    fun load(ctx: Context, force: Boolean = false) {
        if (loading) return
        if (started && !force) return
        started = true
        appCtx = ctx.applicationContext
        val session = WslSessionStore.load(ctx)
        if (session == null) {
            error = WSL_UNBOUND_HINT
            hint = "回到「川师微生活」页点「重新检测」。"
            return
        }
        loading = true
        error = null
        viewModelScope.launch {
            runCatching {
                val user = SeatClient.auth(session.userCode)
                token = user.token
                val cfg = SeatClient.setting(user.token)
                val tree = SeatClient.buildings(user.token)
                Triple(cfg, tree, user)
            }.onSuccess { (cfg, tree, _) ->
                setting = cfg
                campuses = tree
                hint = null
                // 先按上次路径还原；任一段对不上再退回默认的第一个校区
                if (!restoreLastSelection()) selectCampus(0)
            }.onFailure {
                error = describe(it)
                hint = hintFor(it)
            }
            loading = false
        }
    }

    fun pickDate(offset: Int) {
        dateOffset = offset
        reloadRooms()
    }

    fun pickCampus(index: Int) {
        campusIndex = index
        selectCampus(index)
        persistSelection()
    }

    private fun selectCampus(index: Int) {
        val campus = campuses.getOrNull(index) ?: return
        areas = campus.children
        areaIndex = 0
        selectArea(0)
    }

    fun pickArea(index: Int) {
        areaIndex = index
        selectArea(index)
        persistSelection()
    }

    private fun selectArea(index: Int) {
        val area = areas.getOrNull(index)
        // 有的校区没有「苑区」这一层：此时苑区本身就是叶子
        leaves = area?.children.orEmpty()
        buildingIndex = 0
        reloadRooms()
    }

    fun pickBuilding(index: Int) {
        buildingIndex = index
        reloadRooms()
        persistSelection()
    }

    /**
     * 按上次保存的「校区/苑区/楼栋」名称还原（名称跨配置稳定，下标会错位）。
     * 任一段找不到就整体放弃，静默走默认第一个校区。
     */
    private fun restoreLastSelection(): Boolean {
        val target = appCtx?.let { SeatPrefs.load(it) } ?: return false
        val ci = campuses.indexOfFirst { it.name == target.campus }
        if (ci < 0) return false
        val campus = campuses[ci]
        val ai = campus.children.indexOfFirst { it.name == target.area }
        if (ai < 0) return false
        val area = campus.children[ai]
        val bi = if (area.children.isEmpty()) {
            // 没有苑区层的校区：叶子就是苑区本身
            if (area.name != target.building) return false
            0
        } else {
            area.children.indexOfFirst { it.name == target.building }.takeIf { it >= 0 } ?: return false
        }
        campusIndex = ci
        areas = campus.children
        areaIndex = ai
        leaves = area.children
        buildingIndex = bi
        reloadRooms()
        return true
    }

    /** 只记录用户改选后的三元组；还原过程不写，避免中间态覆盖上次记录。 */
    private fun persistSelection() {
        val ctx = appCtx ?: return
        val campus = campuses.getOrNull(campusIndex) ?: return
        val area = areas.getOrNull(areaIndex) ?: return
        val leaf = leaves.getOrNull(buildingIndex)
            ?: area.takeIf { it.children.isEmpty() }
            ?: return
        SeatPrefs.save(ctx, campus.name, area.name, leaf.name)
    }

    private fun currentLeaf(): SeatBuilding? =
        leaves.getOrNull(buildingIndex) ?: areas.getOrNull(areaIndex)

    fun reloadRooms() {
        val t = token ?: return
        val leaf = currentLeaf()
        if (leaf == null) {
            rooms = emptyList()
            return
        }
        val seq = ++roomSeq
        roomsLoading = true
        viewModelScope.launch {
            runCatching { SeatClient.rooms(t, leaf.level, dateIso) }
                .onSuccess {
                    if (seq == roomSeq) {
                        rooms = it
                        error = null
                    }
                }
                .onFailure {
                    // 失败保留上一次的列表，只补一条行内提示（不要整页退化成错误态）
                    if (seq == roomSeq) error = describe(it)
                }
            if (seq == roomSeq) roomsLoading = false
        }
    }

    private fun describe(e: Throwable): String = when (e) {
        // A14：不拼异常类名；服务端 Msg 非空才原样带出，空/缺省一律走统一兜底
        is SeatException -> e.message?.takeIf { it.isNotBlank() }
            ?.let { "座位服务返回：$it" }
            ?: "读取失败，请重试。"
        else -> "读取失败，请重试。"
    }

    private fun hintFor(e: Throwable): String? = when {
        e is SeatException && e.needReauth -> "登录令牌失效，退出重进本页即可重新认证。"
        e is SeatException && e.status == 3010 -> "当前微信身份不在座位系统里，需要在微信里重开一次服务大厅。"
        else -> NETWORK_HINT
    }
}

/* ─────────────────────── 座位图 + 时段矩阵 ─────────────────────── */

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SeatRoomScreen(roomId: Int, roomName: String, date: String, nav: NavController) {
    val ctx = LocalContext.current
    val vm: SeatRoomViewModel = viewModel()
    LaunchedEffect(roomId, date) { vm.load(ctx, roomId, date) }
    var picked by remember { mutableStateOf<Seat?>(null) }
    var confirm by remember { mutableStateOf<Triple<Seat, String, String>?>(null) }
    val total = vm.rows.sumOf { it.seats.size }
    val busy = vm.rows.sumOf { row -> row.seats.count { it.busy } }

    ScnuPage(
        title = roomName.ifBlank { "自习室" },
        subtitle = "${prettyDate(date)} 座位图",
        onBack = { nav.navigateUp() },
        largeTitle = false,
        actions = {
            ScnuTopBarAction(
                icon = Icons.Filled.Refresh,
                contentDescription = "刷新座位",
                onClick = { vm.load(ctx, roomId, date, force = true) },
            )
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding).padding(top = scnuTopInset())) {
            when {
                vm.loading && vm.rows.isEmpty() -> ScnuStateView(
                    title = "正在读取座位",
                    loading = true,
                )

                vm.error != null && vm.rows.isEmpty() -> ScnuStateView(
                    title = "座位图读取失败",
                    body = vm.error,
                    isError = true,
                    actionLabel = RETRY,
                    onAction = { vm.load(ctx, roomId, date, force = true) },
                )

                vm.rows.isEmpty() -> ScnuStateView(
                    title = "这天没有座位数据",
                    body = "换个日期或自习室看看。",
                )

                else -> Column(
                    Modifier
                        .fillMaxSize()
                        .couiVerticalScroll(rememberScrollState())
                        .padding(horizontal = ScnuGeometry.PageMargin),
                ) {
                    if (vm.loading) {
                        ScnuNotice("正在刷新座位", tone = ScnuNoticeTone.Info)
                        Spacer(Modifier.height(ScnuSpace.xs))
                    }
                    ScnuNotice(vm.error, tone = ScnuNoticeTone.Error)
                    Spacer(Modifier.height(ScnuSpace.xs))
                    SeatLegend(total = total, busy = busy)
                    Spacer(Modifier.height(ScnuSpace.s))
                    vm.rows.forEachIndexed { index, row ->
                        if (index > 0) Spacer(Modifier.height(ScnuSpace.xs))
                        FlowRow(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(ScnuSpace.xs),
                            verticalArrangement = Arrangement.spacedBy(ScnuSpace.xs),
                        ) {
                            row.seats.forEach { seat ->
                                SeatCell(seat) {
                                    picked = seat
                                    vm.pick(seat.id)
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(ScnuSpace.m))
                    Text(
                        "点可约座位查看时段；提交前会再确认一次。",
                        style = ScnuType.Description,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(ScnuSpace.l))
                }
            }
        }
    }

    val seat = picked
    if (seat != null) {
        SeatSlotDialog(
            seat = seat,
            dateText = prettyDate(date),
            slots = vm.slots,
            loading = vm.slotLoading,
            slotError = vm.slotError,
            onDismiss = { picked = null },
            onBook = { start, end ->
                picked = null
                confirm = Triple(seat, start, end)
            },
        )
    }
    confirm?.let { (target, start, end) ->
        ScnuDialog(
            visible = true,
            onDismissRequest = { confirm = null },
            title = "确认预约",
            message = "${roomName.ifBlank { "自习室" }} 座位 ${target.no}\n" +
                "${prettyDate(date)} $start–$end\n\n" +
                "提交后生成预约；未按时签到会按规则影响后续预约。",
            confirmText = "确认预约",
            onConfirm = {
                confirm = null
                vm.reserve(target.id, start, end) { err ->
                    if (err == null) {
                        Toast.makeText(ctx, "预约成功", Toast.LENGTH_SHORT).show()
                        // 成功后回查当天座位图，别让「已约」停在旧状态
                        vm.load(ctx, roomId, date, force = true)
                    } else {
                        Toast.makeText(ctx, err, Toast.LENGTH_LONG).show()
                    }
                }
            },
            dismissText = CANCEL,
            onDismiss = { confirm = null },
        )
    }
}

/** 图例：两色各给文字，不只靠颜色区分。 */
@Composable
private fun SeatLegend(total: Int, busy: Int) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ScnuBadge("可约 ${total - busy}", tone = ScnuBadgeTone.Accent)
        Spacer(Modifier.width(ScnuSpace.xs))
        ScnuBadge("已占 $busy", tone = ScnuBadgeTone.Neutral)
        Spacer(Modifier.weight(1f))
        Text(
            "共 $total 座",
            style = ScnuType.Caption,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun SeatCell(seat: Seat, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val free = !seat.busy
    val bg = if (free) cs.primaryContainer else cs.surfaceVariant
    val labelColor = if (free) cs.primary else cs.onSurfaceVariant
    Column(
        Modifier
            .size(54.dp)
            .clip(ScnuGeometry.CourseShape)
            .background(bg)
            .clickable(enabled = free, role = Role.Button, onClick = onClick)
            .semantics {
                contentDescription = "座位 ${seat.no} ${if (free) "可约" else "已占"}"
            },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            seat.no.ifBlank { "?" },
            style = ScnuType.RowSummary,
            color = if (free) cs.onSurface else cs.onSurfaceVariant,
            maxLines = 1,
        )
        Text(
            if (free) "可约" else "已占",
            style = ScnuType.Caption,
            color = labelColor,
            maxLines = 1,
        )
    }
}

/* ── 时段矩阵：行 = 开始时间，列 = 可约时长（分钟） ── */

private val CLOCK = Regex("""(\d{1,2}):(\d{2})""")

private fun parseClock(raw: String): Int? {
    val m = CLOCK.find(raw) ?: return null
    return m.groupValues[1].toInt() * 60 + m.groupValues[2].toInt()
}

private data class SlotMatrixData(
    /** 可约时长（分钟），升序 */
    val columns: List<Int>,
    /** 开始时间 → 该开始时间允许的时长集合 */
    val byStart: Map<String, Set<Int>>,
)

private fun slotMatrixData(slots: SeatSlots): SlotMatrixData {
    val byStart = mutableMapOf<String, Set<Int>>()
    for (start in slots.starts) {
        val base = parseClock(start) ?: continue
        val durations = slots.endsByStart[start].orEmpty().mapNotNull { end ->
            parseClock(end)?.let { it - base }
        }.filter { it > 0 }.toSet()
        if (durations.isNotEmpty()) byStart[start] = durations
    }
    return SlotMatrixData(
        columns = byStart.values.flatten().distinct().sorted(),
        byStart = byStart,
    )
}

/** 时长 → 服务端原始结束时间字符串（原样回传，不做格式化） */
private fun endForDuration(slots: SeatSlots, start: String, minutes: Int): String? {
    val base = parseClock(start) ?: return null
    return slots.endsByStart[start].orEmpty().firstOrNull { parseClock(it)?.minus(base) == minutes }
}

/**
 * 时段选择：矩阵本身就是一次选择，选中后点「确认预约」再进入后果确认。
 * 两个弹层都走 [ScnuDialog]，不用 M3 底部弹层。
 */
@Composable
private fun SeatSlotDialog(
    seat: Seat,
    dateText: String,
    slots: SeatSlots?,
    loading: Boolean,
    slotError: String?,
    onDismiss: () -> Unit,
    onBook: (start: String, end: String) -> Unit,
) {
    var pickedStart by remember(seat.id) { mutableStateOf<String?>(null) }
    var pickedDuration by remember(seat.id) { mutableStateOf<Int?>(null) }
    val matrix = remember(slots) { slots?.let { slotMatrixData(it) } }
    val s0 = pickedStart
    val d0 = pickedDuration
    val end = if (slots != null && s0 != null && d0 != null) endForDuration(slots, s0, d0) else null
    val cs = MaterialTheme.colorScheme

    ScnuDialog(
        visible = true,
        onDismissRequest = onDismiss,
        title = "座位 ${seat.no}",
        message = dateText,
        confirmText = "确认预约",
        onConfirm = { if (s0 != null && end != null) onBook(s0, end) },
        confirmEnabled = end != null,
        dismissText = CANCEL,
        onDismiss = onDismiss,
    ) {
        Column(Modifier.fillMaxWidth()) {
            when {
                loading -> Text(
                    "正在读取可约时段…",
                    style = ScnuType.Description,
                    color = cs.onSurfaceVariant,
                )

                slots == null -> Text(
                    slotError ?: "暂时读不到时段。",
                    style = ScnuType.Description,
                    color = if (slotError != null) cs.error else cs.onSurfaceVariant,
                )

                slots.blacklistDate.isNotBlank() -> Text(
                    "你在 ${slots.blacklistDate} 有未签到记录，当天不可预约。",
                    style = ScnuType.Description,
                    color = cs.error,
                )

                slots.starts.isEmpty() -> Text(
                    "当天已无整段可约时间。",
                    style = ScnuType.Description,
                    color = cs.onSurfaceVariant,
                )

                matrix == null || matrix.columns.isEmpty() -> Text(
                    "暂时读不到可约时段，换个座位试试。",
                    style = ScnuType.Description,
                    color = cs.onSurfaceVariant,
                )

                else -> {
                    val columns = matrix.columns
                    val byStart = matrix.byStart
                    Text(
                        "行是开始时间，列是可约分钟数。",
                        style = ScnuType.Caption,
                        color = cs.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(ScnuSpace.xs))
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "开始",
                            style = ScnuType.Caption,
                            color = cs.onSurfaceVariant,
                            modifier = Modifier.width(52.dp),
                        )
                        columns.forEach { minutes ->
                            Text(
                                "$minutes",
                                style = ScnuType.Caption,
                                color = cs.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(max = 280.dp)
                            .couiVerticalScroll(rememberScrollState()),
                    ) {
                        slots.starts.forEach { start ->
                            Row(
                                Modifier.fillMaxWidth().padding(vertical = 1.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    start,
                                    style = ScnuType.Caption,
                                    color = cs.onSurfaceVariant,
                                    modifier = Modifier.width(52.dp),
                                )
                                columns.forEach { minutes ->
                                    val enabled = byStart[start]?.contains(minutes) == true
                                    SlotCell(
                                        start = start,
                                        minutes = minutes,
                                        enabled = enabled,
                                        selected = enabled && s0 == start && d0 == minutes,
                                        modifier = Modifier.weight(1f),
                                        onClick = {
                                            pickedStart = start
                                            pickedDuration = minutes
                                        },
                                    )
                                }
                            }
                        }
                    }
                    if (slots.notice.isNotBlank()) {
                        Spacer(Modifier.height(ScnuSpace.xs))
                        Text(
                            slots.notice,
                            style = ScnuType.Caption,
                            color = cs.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.height(ScnuSpace.xs))
                    Text(
                        if (end != null) "已选 $s0–$end" else "点一格选时段",
                        style = ScnuType.Description,
                        color = if (end != null) cs.onSurface else cs.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun SlotCell(
    start: String,
    minutes: Int,
    enabled: Boolean,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val bg = when {
        selected -> cs.primaryContainer
        enabled -> cs.surfaceVariant
        else -> Color.Transparent
    }
    val borderColor = when {
        selected -> cs.primary
        enabled -> cs.outline
        else -> cs.outlineVariant
    }
    val hairline = cs.outlineVariant
    Box(
        modifier
            .padding(horizontal = 1.dp)
            .height(34.dp)
            .clip(ScnuGeometry.FieldShape)
            .background(bg)
            .border(if (selected) 2.dp else 1.dp, borderColor, ScnuGeometry.FieldShape)
            .then(
                // 不可选：透明底 + 细斜线，形状本身也能说明不可点
                if (!enabled) {
                    Modifier.drawBehind {
                        drawLine(
                            color = hairline,
                            start = Offset(0f, size.height),
                            end = Offset(size.width, 0f),
                            strokeWidth = 1.dp.toPx(),
                        )
                    }
                } else {
                    Modifier
                },
            )
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics {
                contentDescription =
                    "$start 开始 ${minutes} 分钟${if (enabled) "可约" else "不可选"}"
            },
        contentAlignment = Alignment.Center,
    ) {
        when {
            selected -> Icon(
                Icons.Filled.Check,
                contentDescription = null,
                tint = cs.primary,
                modifier = Modifier.size(14.dp),
            )

            enabled -> Box(
                Modifier
                    .size(6.dp)
                    .clip(ScnuGeometry.CapsuleShape)
                    .background(cs.onSurfaceVariant),
            )
        }
    }
}

class SeatRoomViewModel : ViewModel() {
    var rows by mutableStateOf<List<SeatRow>>(emptyList())
        private set
    var loading by mutableStateOf(false)
        private set
    var slotLoading by mutableStateOf(false)
        private set

    /** 当前弹层座位对应的可约时段；换座位就清空重取 */
    var slots by mutableStateOf<SeatSlots?>(null)
        private set

    /** 时段读取失败——座位图已经上屏时只做行内提示，不整页报错 */
    var slotError by mutableStateOf<String?>(null)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var writing by mutableStateOf(false)
        private set

    private var token: String? = null
    private var roomId: Int = 0
    private var date: String = ""
    private var started = false
    private var pickedSeatId: String? = null
    private val slotCache = mutableMapOf<String, SeatSlots>()

    fun load(ctx: Context, roomId: Int, date: String, force: Boolean = false) {
        if (loading) return
        if (started && !force) return
        started = true
        this.roomId = roomId
        this.date = date
        val session = WslSessionStore.load(ctx)
        if (session == null) {
            error = WSL_UNBOUND_HINT
            return
        }
        loading = true
        error = null
        viewModelScope.launch {
            runCatching {
                val user = SeatClient.auth(session.userCode)
                token = user.token
                SeatClient.seats(user.token, roomId, date)
            }.onSuccess {
                rows = it
                error = null
            }.onFailure {
                // 刷新失败保留旧座位图；服务端 Msg 原样带出，兜底不再拼异常类名（A14）
                error = it.message?.takeIf { m -> m.isNotBlank() }
                    ?.let { m -> "座位服务返回：$m" }
                    ?: "读取失败，请重试。"
            }
            loading = false
        }
    }

    /** 预约：成功后由页面关弹层并提示（原 H5 是 reLaunch 回首页，这里刷新列表更轻） */
    fun reserve(seatId: String, start: String, end: String, onResult: (String?) -> Unit) {
        val t = token
        if (t == null) {
            onResult("登录状态丢失，请退出重进本页")
            return
        }
        if (writing) return
        writing = true
        viewModelScope.launch {
            runCatching { SeatClient.reserve(t, date, seatId, start, end) }
                .onSuccess {
                    // 这个座位的可约时段已经变了，别让缓存继续谎报
                    slotCache.remove(seatId)
                    if (pickedSeatId == seatId) {
                        slots = null
                        pickedSeatId = null
                    }
                    onResult(null)
                }
                .onFailure { onResult(describeWrite(it)) }
            writing = false
        }
    }

    /** 写操作的错误文案：服务端给了 Msg 就原样展示，否则给动作名兜底 */
    private fun describeWrite(e: Throwable): String = when (e) {
        // 5011 实测含义：这天超出服务端可约窗口（界面按 DayNum 显示了 3 天，实际只放开到明天）
        is SeatException -> when (e.status) {
            5011 -> "这天还不能约（服务端可约窗口比显示的天数短），换今天或明天试试"
            else -> e.message?.takeIf { it.isNotBlank() } ?: "预约失败"
        }
        else -> "预约失败"
    }

    /** 点座位：缓存命中直接出，否则拉一次（一个座位一次请求，与原 H5 一致） */
    fun pick(seatId: String) {
        pickedSeatId = seatId
        slotCache[seatId]?.let {
            slots = it
            slotError = null
            slotLoading = false
            return
        }
        val t = token ?: run {
            slotError = "登录状态丢失，请退出重进本页"
            return
        }
        slots = null
        slotError = null
        slotLoading = true
        viewModelScope.launch {
            runCatching { SeatClient.slots(t, roomId, seatId, date) }
                .onSuccess {
                    slotCache[seatId] = it
                    // 连点不同座位时，只让当前选中的座位响应上屏
                    if (pickedSeatId == seatId) {
                        slots = it
                        slotError = null
                    }
                }
                .onFailure {
                    if (pickedSeatId == seatId) {
                        slotError = it.message?.takeIf { m -> m.isNotBlank() }
                            ?.let { m -> "时段读取失败：$m" }
                            ?: "时段读取失败，请重试。"
                    }
                }
            if (pickedSeatId == seatId) slotLoading = false
        }
    }
}

/* ─────────────────────── 我的预约（范围 / 违约卡 / 分组 / 取消 / 签到 / 签退） ─────────────────────── */

private enum class OrderAction { CANCEL, SIGN_IN, SIGN_OUT }

/** 签到半径（米）：服务端 `ResBaseSetting_info.Range` 实测 200，超了服务端也拒 */
private const val SIGN_RANGE_METERS = 200

/** 进行中 = 待签到/未签退；其余（完成、取消、过期未签到）进历史。 */
private fun isActiveOrder(order: SeatOrder): Boolean = when (order.status) {
    0, 1 -> true
    2, -1, -2 -> false
    else -> runCatching { LocalDateTime.parse(order.end) }
        .getOrNull()?.isAfter(LocalDateTime.now()) ?: true
}

/**
 * 我的预约：范围 chip → 违约卡（如有）→ 进行中/历史分组 → 取消。
 * 取消规则只放在取消确认里，不在首屏常驻长文。
 *
 * 写操作口径见 `apps/seat/API.md §3.7`：
 * - 取消：`Status==0` 且还没到开始时间（`ResOrder_cancel {ID}`）；
 * - 签到/签退：同一个 `ResOrder_check {OrderID, Range}`，服务端按状态机判断，客户端不分动作；
 * - `Range` 是**如实计算**的人↔座位距离，超过 200 米不发请求（官方 H5 首页写死 10，这里不跟）。
 *
 * 违约卡说明：微生活座位接口没有独立的违约/扣分流水，这里按「过期未签到」（`Status=-2`）的预约
 * 汇总，不编造扣分或黑名单日；卡内文案也如实说明。
 */
@Composable
fun SeatOrdersScreen(nav: NavController) {
    val ctx = LocalContext.current
    val vm: SeatOrdersViewModel = viewModel()
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { vm.load(ctx) }

    var pending by remember { mutableStateOf<Pair<SeatOrder, OrderAction>?>(null) }
    var awaitingPermission by remember { mutableStateOf<Pair<SeatOrder, OrderAction>?>(null) }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        val target = awaitingPermission
        awaitingPermission = null
        if (target == null) return@rememberLauncherForActivityResult
        if (granted) pending = target
        else Toast.makeText(ctx, "没有定位权限，无法计算签到距离", Toast.LENGTH_LONG).show()
    }

    fun startAction(order: SeatOrder, action: OrderAction) {
        if (action != OrderAction.CANCEL && order.positionSign && !hasLocationPermission(ctx)) {
            awaitingPermission = order to action
            permissionLauncher.launch(Manifest.permission.ACCESS_FINE_LOCATION)
            return
        }
        pending = order to action
    }

    fun execute(order: SeatOrder, action: OrderAction) {
        when (action) {
            OrderAction.CANCEL -> vm.cancel(order.id) { err ->
                Toast.makeText(ctx, err ?: "已取消", Toast.LENGTH_SHORT).show()
            }
            OrderAction.SIGN_IN, OrderAction.SIGN_OUT -> scope.launch {
                val range = if (order.positionSign) {
                    if (!hasLocationPermission(ctx)) {
                        Toast.makeText(ctx, "需要定位权限才能签到", Toast.LENGTH_LONG).show()
                        return@launch
                    }
                    if (order.lat == 0.0 || order.lng == 0.0) {
                        Toast.makeText(ctx, "这条预约没有座位坐标，请到网页版签到", Toast.LENGTH_LONG).show()
                        return@launch
                    }
                    val here = currentLocation(ctx)
                    if (here == null) {
                        Toast.makeText(ctx, "拿不到当前位置，请确认已开启定位", Toast.LENGTH_LONG).show()
                        return@launch
                    }
                    val meters = distanceMeters(here.latitude, here.longitude, order.lat, order.lng)
                    if (meters > SIGN_RANGE_METERS) {
                        Toast.makeText(
                            ctx,
                            "距座位约 ${meters.roundToInt()} 米，超出 ${SIGN_RANGE_METERS} 米签到范围",
                            Toast.LENGTH_LONG,
                        ).show()
                        return@launch
                    }
                    meters.roundToInt()
                } else 0
                vm.check(order.id, range) { err ->
                    Toast.makeText(ctx, err ?: "已提交", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    ScnuPage(
        title = "我的预约",
        subtitle = "微生活座位",
        onBack = { nav.navigateUp() },
        actions = {
            if (vm.hasToken) {
                ScnuTopBarAction(
                    icon = Icons.Filled.Refresh,
                    contentDescription = "刷新预约",
                    enabled = !vm.loading && !vm.writing,
                    onClick = { vm.load(ctx, force = true) },
                )
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(top = scnuTopInset())) {
            // 范围 chip：默认近 7 天；切范围即重拉（空态文案跟着变）
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = ScnuGeometry.PageMargin),
                horizontalArrangement = Arrangement.spacedBy(ScnuSpace.xs),
            ) {
                listOf(1 to "今天", 7 to "近 7 天", 30 to "近 30 天").forEach { (days, label) ->
                    ScnuChip(
                        selected = vm.rangeDays == days,
                        onClick = { vm.setRange(ctx, days) },
                        label = label,
                    )
                }
            }

            Box(Modifier.weight(1f).fillMaxWidth()) {
                when {
                    vm.loading && vm.orders.isEmpty() -> ScnuStateView(
                        title = "正在读取预约记录",
                        loading = true,
                    )

                    vm.error != null && vm.orders.isEmpty() -> ScnuStateView(
                        title = "预约记录读取失败",
                        body = vm.error,
                        isError = true,
                        actionLabel = RETRY,
                        onAction = { vm.load(ctx, force = true) },
                    )

                    vm.orders.isEmpty() -> ScnuStateView(
                        title = vm.emptyTitle,
                        body = vm.scopeHint,
                        actionLabel = "重新读取",
                        onAction = { vm.load(ctx, force = true) },
                    )

                    else -> OrderList(
                        vm = vm,
                        onRetry = { vm.load(ctx, force = true) },
                    ) { order, action -> startAction(order, action) }
                }
            }
        }
    }

    pending?.let { (order, action) ->
        val label = when (action) {
            OrderAction.CANCEL -> "取消预约"
            OrderAction.SIGN_IN -> "签到"
            OrderAction.SIGN_OUT -> "签退"
        }
        ScnuDialog(
            visible = true,
            onDismissRequest = { pending = null },
            title = label,
            message = "${order.room} ${order.seatNo} 号座\n" +
                "${prettyDateTime(order.start)}–${clockText(order.end)}\n\n" +
                when (action) {
                    // 官方规则只在这里讲，不常驻首屏
                    OrderAction.CANCEL ->
                        "取消后这段时间会被释放，不能恢复；临近开始的预约可能被服务端拒绝。"
                    else ->
                        "签到/签退会校验你与座位的距离（$SIGN_RANGE_METERS 米内）。"
                },
            confirmText = label,
            onConfirm = {
                pending = null
                execute(order, action)
            },
            confirmEnabled = !vm.writing,
            dismissText = CANCEL,
            onDismiss = { pending = null },
            destructive = action == OrderAction.CANCEL,
        )
    }
}

@Composable
private fun OrderList(
    vm: SeatOrdersViewModel,
    onRetry: () -> Unit,
    onPick: (SeatOrder, OrderAction) -> Unit,
) {
    // 已取消(-1) 不再展示：取消后这张单已经和用户无关，留在列表里容易被当成还能签到/签退。
    val visible = remember(vm.orders) { vm.orders.filter { it.status != -1 } }
    val active = remember(visible) {
        visible.filter(::isActiveOrder).sortedBy { it.start }
    }
    val history = remember(visible) {
        visible.filterNot(::isActiveOrder).sortedByDescending { it.start }
    }
    // 接口没有独立违约流水：用「过期未签到」的预约当违约记录，且只展示状态本身
    val violations = remember(visible) { visible.filter { it.status == -2 } }

    Column(
        Modifier
            .fillMaxSize()
            .couiVerticalScroll(rememberScrollState())
            .padding(horizontal = ScnuGeometry.PageMargin),
    ) {
        if (vm.loading) {
            Spacer(Modifier.height(ScnuSpace.xs))
            ScnuNotice("正在更新预约", tone = ScnuNoticeTone.Info)
        }
        if (vm.error != null) {
            Spacer(Modifier.height(ScnuSpace.xs))
            ScnuNotice(
                text = "刷新失败，下面是上次读到的记录。",
                tone = ScnuNoticeTone.Warning,
                action = {
                    ScnuPrimaryButton(
                        text = RETRY,
                        onClick = onRetry,
                        variant = ScnuButtonVariant.Text,
                    )
                },
            )
        }
        if (violations.isNotEmpty()) {
            Spacer(Modifier.height(ScnuSpace.xs))
            ScnuGroup(
                title = "违约记录",
                footer = "按过期未签到统计；当天能否可约以服务端为准。",
                headerAction = { ScnuBadge("${violations.size} 条", tone = ScnuBadgeTone.Error) },
            ) {
                violations.take(5).forEachIndexed { index, order ->
                    if (index > 0) ScnuDivider(startIndent = ScnuGeometry.CardInset)
                    ViolationRow(order)
                }
            }
        }
        if (active.isNotEmpty()) {
            Spacer(Modifier.height(ScnuSpace.m))
            ScnuSectionTitle(title = "进行中", count = "${active.size} 条")
            Spacer(Modifier.height(ScnuSpace.xs))
            ScnuGroup {
                active.forEachIndexed { index, order ->
                    if (index > 0) ScnuDivider(startIndent = ScnuGeometry.CardInset)
                    OrderItem(order, writing = vm.writing) { action -> onPick(order, action) }
                }
            }
        }
        if (history.isNotEmpty()) {
            Spacer(Modifier.height(ScnuSpace.m))
            ScnuSectionTitle(title = "历史", count = "${history.size} 条")
            Spacer(Modifier.height(ScnuSpace.xs))
            ScnuGroup {
                history.forEachIndexed { index, order ->
                    if (index > 0) ScnuDivider(startIndent = ScnuGeometry.CardInset)
                    OrderItem(order, writing = vm.writing) { action -> onPick(order, action) }
                }
            }
        }
        Spacer(Modifier.height(ScnuSpace.l))
    }
}

@Composable
private fun ViolationRow(order: SeatOrder) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = ScnuGeometry.CardInset, vertical = ScnuSpace.s),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                "${order.room} ${order.seatNo} 号座",
                style = ScnuType.RowSummary,
                color = cs.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                prettyDateTime(order.start),
                style = ScnuType.Caption,
                color = cs.onSurfaceVariant,
                maxLines = 1,
            )
        }
        ScnuBadge("未签到", tone = ScnuBadgeTone.Error)
    }
}

/** 预约还没开始（用于取消按钮与「未到签到时间」文案） */
private fun startsInFuture(order: SeatOrder): Boolean =
    runCatching { LocalDateTime.parse(order.start) }.getOrNull()?.isAfter(LocalDateTime.now()) == true

@Composable
private fun OrderItem(order: SeatOrder, writing: Boolean, onAction: (OrderAction) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val startInFuture = startsInFuture(order)
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = ScnuGeometry.CardInset, vertical = ScnuSpace.s),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "${order.room} ${order.seatNo} 号座",
                style = ScnuType.RowTitle,
                color = cs.onSurface,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.width(ScnuSpace.xs))
            ScnuBadge(statusLabel(order), tone = statusTone(order))
        }
        Spacer(Modifier.height(ScnuSpace.xxs))
        Text(
            listOf(
                order.building,
                prettyDateTime(order.start),
                clockText(order.end),
            ).filter { it.isNotBlank() }.joinToString("  "),
            style = ScnuType.RowSummary,
            color = cs.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        val actions = buildList {
            if (order.status == 0 && startInFuture) add(OrderAction.CANCEL)
            if (order.status == 0 && order.canSignIn) add(OrderAction.SIGN_IN)
            if (order.status == 1 && order.canSignOut) add(OrderAction.SIGN_OUT)
        }
        if (actions.isNotEmpty()) {
            Row {
                actions.forEach { action ->
                    ScnuPrimaryButton(
                        text = when (action) {
                            OrderAction.CANCEL -> "取消"
                            OrderAction.SIGN_IN -> "签到"
                            OrderAction.SIGN_OUT -> "签退"
                        },
                        onClick = { onAction(action) },
                        enabled = !writing,
                        variant = ScnuButtonVariant.Text,
                    )
                }
            }
        }
    }
}

/**
 * 座位预约状态（`SeatOrder.status`）的五枚举文案：0 待签到 / 1 待签退 / 2 已完成 /
 * -1 已取消 / -2 过期未签到。原先 SeatScreens 与 WslMenuScreen 各写一份字面量，
 * 统一从这里取（COPY_TRIM_PLAN A8）。
 */
internal enum class SeatOrderStatusLabel(val text: String) {
    WAIT_SIGN_IN("待签到"),
    WAIT_SIGN_OUT("待签退"),
    DONE("已完成"),
    CANCELED("已取消"),
    EXPIRED("过期未签到"),
}

/** 状态文案：沿用服务端 `Status` + 签到/签退窗口的组合口径 */
private fun statusLabel(order: SeatOrder): String = when (order.status) {
    0 -> when {
        order.canSignIn -> SeatOrderStatusLabel.WAIT_SIGN_IN.text
        startsInFuture(order) -> "未到签到时间"
        else -> "不在签到时间内"
    }
    1 -> if (order.canSignOut) SeatOrderStatusLabel.WAIT_SIGN_OUT.text else "不在签退时间内"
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

/** 徽章配色：违约红、已结束/取消弱化、进行中强调 */
private fun statusTone(order: SeatOrder): ScnuBadgeTone = when {
    order.status == -2 -> ScnuBadgeTone.Error
    order.status == 2 || order.status == -1 -> ScnuBadgeTone.Neutral
    else -> ScnuBadgeTone.Accent
}

class SeatOrdersViewModel : ViewModel() {
    var orders by mutableStateOf<List<SeatOrder>>(emptyList())
        private set
    var loading by mutableStateOf(false)
        private set
    var writing by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    /** 查询范围（天）：1 / 7 / 30，默认近 7 天 */
    var rangeDays by mutableStateOf(7)
        private set

    val hasToken: Boolean get() = token != null

    val emptyTitle: String
        get() = if (rangeDays <= 1) "今天没有查到预约" else "近 $rangeDays 天没有查到预约"

    val scopeHint: String
        get() = if (rangeDays <= 1) {
            "今天的预约汇总；更早记录请在网页版查看"
        } else {
            "近 $rangeDays 天的预约汇总；更早记录请在网页版查看"
        }

    private var token: String? = null
    private var started = false
    /** 首次加载途中切了范围：等这次回来再补拉一次，别让 chip 与列表不一致 */
    private var reloadAfterLoad = false

    fun setRange(ctx: Context, days: Int) {
        if (days == rangeDays) return
        rangeDays = days
        load(ctx, force = true)
    }

    fun load(ctx: Context, force: Boolean = false) {
        if (loading) {
            if (force) reloadAfterLoad = true
            return
        }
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
                val user = SeatClient.auth(session.userCode)
                token = user.token
                fetch(user.token)
            }.onSuccess { orders = it }
                .onFailure { error = describeLoad(it) }
            loading = false
            if (reloadAfterLoad) {
                reloadAfterLoad = false
                load(ctx, force = true)
            }
        }
    }

    /** 前端固定 20/页；近 30 天最多取 5 页，近 7 天 3 页（与原 H5 的浏览范围一致） */
    private suspend fun fetch(token: String): List<SeatOrder> {
        val end = LocalDate.now().plusDays(1).toString()
        val start = LocalDate.now().minusDays((rangeDays - 1).toLong()).toString()
        val pages = if (rangeDays > 7) 5 else 3
        return (1..pages).flatMap { page -> SeatClient.myOrders(token, start, end, page) }
    }

    private fun describeLoad(e: Throwable): String = when (e) {
        // A14：同上，服务端 Msg 为空时不留「座位服务返回：null」这类残句
        is SeatException -> e.message?.takeIf { it.isNotBlank() }
            ?.let { "座位服务返回：$it" }
            ?: "读取失败，请重试。"
        else -> "读取失败，请重试。"
    }

    fun cancel(orderId: String, onResult: (String?) -> Unit) {
        val t = token ?: return onResult("登录状态丢失，请重进本页")
        if (writing) return
        writing = true
        viewModelScope.launch {
            runCatching { SeatClient.cancel(t, orderId) }
                .onSuccess { refreshAfterWrite(onResult) }
                .onFailure {
                    onResult(it.message?.takeIf { m -> m.isNotBlank() } ?: "取消失败")
                    writing = false
                }
        }
    }

    fun check(orderId: String, rangeMeters: Int, onResult: (String?) -> Unit) {
        val t = token ?: return onResult("登录状态丢失，请重进本页")
        if (writing) return
        writing = true
        viewModelScope.launch {
            runCatching { SeatClient.check(t, orderId, rangeMeters) }
                .onSuccess { refreshAfterWrite(onResult) }
                .onFailure {
                    onResult(it.message?.takeIf { m -> m.isNotBlank() } ?: "签到失败")
                    writing = false
                }
        }
    }

    /** 写成功后就地刷新列表（原 H5 是整页 reLaunch，这里只重取数据） */
    private fun refreshAfterWrite(onResult: (String?) -> Unit) {
        val t = token ?: run {
            writing = false
            onResult("登录状态丢失，请重进本页")
            return
        }
        onResult(null)
        viewModelScope.launch {
            runCatching { fetch(t) }
                .onSuccess {
                    orders = it
                    error = null
                }
                .onFailure { error = describeLoad(it) }
            writing = false
        }
    }
}
