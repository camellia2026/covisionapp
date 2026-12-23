package cn.edu.sicnu.scnujw.ui.shower

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import com.itos.coui.scroll.couiVerticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Shower
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import cn.edu.sicnu.scnujw.feature.shower.data.BillDateParser
import cn.edu.sicnu.scnujw.feature.shower.model.BoundDevice
import cn.edu.sicnu.scnujw.feature.shower.model.NearbyDevice
import cn.edu.sicnu.scnujw.feature.shower.utils.MoneyFormat
import cn.edu.sicnu.scnujw.ui.common.RETRY
import cn.edu.sicnu.scnujw.ui.common.ScnuActionRow
import cn.edu.sicnu.scnujw.ui.common.ScnuBadge
import cn.edu.sicnu.scnujw.ui.common.ScnuBadgeTone
import cn.edu.sicnu.scnujw.ui.common.ScnuButtonVariant
import cn.edu.sicnu.scnujw.ui.common.ScnuDialog
import cn.edu.sicnu.scnujw.ui.common.ScnuDivider
import cn.edu.sicnu.scnujw.ui.common.ScnuGroup
import cn.edu.sicnu.scnujw.ui.common.ScnuInkPanel
import cn.edu.sicnu.scnujw.ui.common.ScnuInputDialog
import cn.edu.sicnu.scnujw.ui.common.ScnuNotice
import cn.edu.sicnu.scnujw.ui.common.ScnuNoticeTone
import cn.edu.sicnu.scnujw.ui.common.ScnuOption
import cn.edu.sicnu.scnujw.ui.common.ScnuOptionDialog
import cn.edu.sicnu.scnujw.ui.common.ScnuPage
import cn.edu.sicnu.scnujw.ui.common.ScnuPrimaryButton
import cn.edu.sicnu.scnujw.ui.common.ScnuRow
import cn.edu.sicnu.scnujw.ui.common.ScnuStateView
import cn.edu.sicnu.scnujw.ui.common.ScnuTextField
import cn.edu.sicnu.scnujw.ui.common.ScnuTopBarAction
import cn.edu.sicnu.scnujw.ui.common.ScnuTopTextAction
import cn.edu.sicnu.scnujw.ui.common.scnuTopInset
import cn.edu.sicnu.scnujw.ui.theme.ScnuGeometry
import cn.edu.sicnu.scnujw.ui.theme.ScnuInk
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpace
import cn.edu.sicnu.scnujw.ui.theme.ScnuType
import kotlinx.coroutines.delay

/** 充值入口只做提示：不打开 App、不发支付请求。 */
private const val RECHARGE_PROMPT = "充值暂未开放，请到趣智校园小程序充值"

/**
 * 淋浴（趣智校园 / 凯路水控）。
 *
 * 首屏顺序按设计文档 §7.9：钱包与运行态共用一块墨面 → 开始用水 → 最近 3 条消费 →
 * 全部账单 → 设备列表。运行态只来自本地 [cn.edu.sicnu.scnujw.feature.shower.ShowerRuntime]：
 * 开阀失败不写「使用中」，关阀失败也**不**把设备改回空闲。
 * 充值没有公开通道，点击只提示去趣智校园小程序充值，绝不伪造支付成功。
 */
@Composable
fun ShowerScreen(nav: NavController) {
    val ctx = LocalContext.current
    val vm: ShowerViewModel = viewModel()
    LaunchedEffect(Unit) { vm.load(ctx) }

    var showScan by remember { mutableStateOf(false) }
    var removeTarget by remember { mutableStateOf<BoundDevice?>(null) }
    // 设备单选放在页面层：弹层不挂在 LazyColumn 条目里，滚动不会把它回收
    var deviceSheet by remember { mutableStateOf(false) }
    var actionTarget by remember { mutableStateOf<BoundDevice?>(null) }
    var tick by remember { mutableIntStateOf(0) }
    // 有设备在用水时 1s 刷新计时；空闲时降到 5s，避免整页每秒重组
    val runningNow by rememberUpdatedState(vm.runningDevice != null)
    LaunchedEffect(Unit) {
        while (true) {
            delay(if (runningNow) 1_000L else 5_000L)
            tick++
        }
    }

    val scanLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { granted ->
        if (granted.values.all { it }) {
            showScan = true
            vm.scan(ctx)
        } else {
            Toast.makeText(ctx, "需要蓝牙权限才能扫描水控设备", Toast.LENGTH_SHORT).show()
        }
    }
    val notificationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }
    val qrLauncher = rememberLauncherForActivityResult(StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val sn = result.data?.getStringExtra(QrScanActivity.EXTRA_SN_CODE)
            if (!sn.isNullOrBlank()) vm.bindBySn(sn)
        } else {
            val err = result.data?.getStringExtra(QrScanActivity.EXTRA_ERROR)
            if (!err.isNullOrBlank()) Toast.makeText(ctx, err, Toast.LENGTH_SHORT).show()
        }
    }
    val cameraLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            qrLauncher.launch(Intent(ctx, QrScanActivity::class.java))
        } else {
            Toast.makeText(ctx, "需要相机权限才能扫码", Toast.LENGTH_SHORT).show()
        }
    }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    fun requestScan() {
        val needed = buildList {
            if (Build.VERSION.SDK_INT >= 31) {
                add(Manifest.permission.BLUETOOTH_SCAN)
                add(Manifest.permission.BLUETOOTH_CONNECT)
            } else {
                add(Manifest.permission.ACCESS_FINE_LOCATION)
            }
        }
        if (needed.all { ContextCompat.checkSelfPermission(ctx, it) == PackageManager.PERMISSION_GRANTED }) {
            showScan = true
            vm.scan(ctx)
        } else {
            scanLauncher.launch(needed.toTypedArray())
        }
    }

    fun requestQr() {
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            qrLauncher.launch(Intent(ctx, QrScanActivity::class.java))
        } else {
            cameraLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    LaunchedEffect(vm.message) {
        vm.message?.let {
            Toast.makeText(ctx, it, Toast.LENGTH_SHORT).show()
            vm.clearMessage()
        }
    }

    ScnuPage(
        title = "淋浴",
        wideMaxWidth = 1100.dp,
        onBack = { nav.navigateUp() },
        actions = {
            if (vm.loggedIn) {
                ScnuTopBarAction(
                    icon = Icons.Filled.Refresh,
                    contentDescription = "刷新",
                    onClick = { vm.refresh() },
                )
                ScnuTopTextAction(text = "退出", onClick = { vm.logout() })
            }
        },
    ) { padding ->
        when {
            vm.loading -> Box(
                Modifier.fillMaxSize().padding(padding).padding(top = scnuTopInset()),
                contentAlignment = Alignment.Center,
            ) { ScnuStateView(title = "正在读取账号", loading = true) }

            !vm.loggedIn -> LoginContent(vm = vm, modifier = Modifier.padding(padding))

            else -> HotWaterContent(
                vm = vm,
                tick = tick,
                modifier = Modifier.padding(padding),
                onPickDevice = { deviceSheet = true },
                onRecharge = {
                    Toast.makeText(ctx, RECHARGE_PROMPT, Toast.LENGTH_SHORT).show()
                },
                onDeviceActions = { actionTarget = it },
                onAddByQr = { requestQr() },
                onAddByScan = { requestScan() },
                onAllBills = { nav.navigate("shower/bills") },
            )
        }
    }

    if (deviceSheet) {
        val picked = vm.selectedDevice
        val all = vm.devices
        ScnuOptionDialog(
            visible = true,
            title = "选择设备",
            options = all.map { device ->
                ScnuOption(
                    id = device.snCode,
                    label = device.displayLabelAmong(all),
                    // 备注已设时不再回显绑定名（含宿舍号），只留类型与 MAC 方便区分。
                    subtitle = listOfNotNull(
                        device.typeLabel?.takeIf { it.isNotBlank() },
                        device.mac.takeIf { it.isNotBlank() },
                    ).joinToString("｜").ifBlank { null },
                )
            },
            selected = picked?.snCode,
            onSelect = { vm.selectDevice(it) },
            onDismissRequest = { deviceSheet = false },
            emptyText = "没有匹配的设备",
        )
    }

    // ── 备注 / 重命名：绑定成功后自动弹出，也可从设备行的「更多」进入 ──
    vm.aliasTarget?.let { device ->
        var aliasDraft by remember(device.snCode, device.alias) {
            mutableStateOf(device.alias.orEmpty())
        }
        // 输入型弹窗自带自动聚焦 / 键盘避让 / 计数排版，不再自己拼输入框。
        ScnuInputDialog(
            visible = true,
            onDismissRequest = { vm.dismissAlias() },
            title = if (device.alias.isNullOrBlank()) "给设备起名" else "重命名设备",
            value = aliasDraft,
            // 库没有校验器，16 字上限仍在这里过滤。
            onValueChange = { if (it.length <= 16) aliasDraft = it },
            confirmText = "保存",
            onConfirm = { vm.saveAlias(device, aliasDraft) },
            message = "留空使用默认名称",
            placeholder = "例如：淋浴",
            counter = "${aliasDraft.length}/16",
            counterIsError = false,
            dismissText = "跳过",
            onDismiss = { vm.dismissAlias() },
            clearDescription = "清除",
            autoFocus = true,
        )
    }

    // ── 开阀确认：确认前不调用 runtime ──
    vm.startConfirmDevice?.let { device ->
        ScnuDialog(
            visible = true,
            onDismissRequest = { vm.dismissStartConfirm() },
            title = "开始用水",
            message = null,
            confirmText = "开始",
            onConfirm = { vm.confirmStart() },
            dismissText = "取消",
            content = {
                Text(
                    device.displayLabelAmong(vm.devices),
                    style = ScnuType.RowTitle,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(ScnuSpace.xs))
                Text(
                    "余额 ${vm.wallet?.let { MoneyFormat.withSymbol(it) } ?: "暂未读到"}",
                    style = ScnuType.RowSummary,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(ScnuSpace.xxs))
                Text(
                    "按实际用量扣费，离开前请点「结束用水」。",
                    style = ScnuType.RowSummary,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
        )
    }

    // ── 设备行的「更多」：重命名 / 移除，不用追加菜单层级 ──
    actionTarget?.let { device ->
        ScnuDialog(
            visible = true,
            onDismissRequest = { actionTarget = null },
            title = device.displayLabelAmong(vm.devices),
            message = null,
            confirmText = "关闭",
            onConfirm = { actionTarget = null },
            // 动作行自带 16dp 内距，这里不再叠一层，免得缩进成 40dp。
            contentHorizontalPadding = 0.dp,
            content = {
                ScnuActionRow(
                    text = if (device.alias.isNullOrBlank()) "设置备注名" else "重命名",
                    onClick = {
                        actionTarget = null
                        vm.requestAlias(device)
                    },
                )
                ScnuActionRow(
                    text = "移除设备",
                    destructive = true,
                    onClick = {
                        actionTarget = null
                        removeTarget = device
                    },
                )
            },
        )
    }

    removeTarget?.let { device ->
        val running = vm.isRunning(device)
        ScnuDialog(
            visible = true,
            onDismissRequest = { removeTarget = null },
            title = "移除设备",
            message = if (running) {
                "「${device.displayLabel()}」正在用水，结束后才能移除。"
            } else {
                "移除后需要重新扫码或扫描添加，设备本身不会解绑。"
            },
            confirmText = "移除",
            onConfirm = {
                vm.unbind(device)
                removeTarget = null
            },
            confirmEnabled = !running,
            destructive = true,
            dismissText = "取消",
        )
    }

    if (showScan) {
        ScanDialog(
            vm = vm,
            onRescan = { vm.scan(ctx) },
            onBind = {
                vm.bind(it)
                showScan = false
            },
            onDismiss = {
                vm.stopScan()
                showScan = false
            },
        )
    }

    vm.needsBleConfirm?.let { device ->
        ScnuDialog(
            visible = true,
            onDismissRequest = { vm.dismissBleConfirm() },
            title = "设备不在线",
            message = "云端提示「${device.displayLabel()}」不在线，可能是一块蓝牙水表。是否改用手机蓝牙直连？",
            confirmText = "蓝牙连接",
            onConfirm = { vm.confirmBle(device) },
            dismissText = "取消",
        )
    }
}

@Composable
private fun HotWaterContent(
    vm: ShowerViewModel,
    tick: Int,
    modifier: Modifier = Modifier,
    onPickDevice: () -> Unit,
    onRecharge: () -> Unit,
    onDeviceActions: (BoundDevice) -> Unit,
    onAddByQr: () -> Unit,
    onAddByScan: () -> Unit,
    onAllBills: () -> Unit,
) {
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = ScnuGeometry.PageMargin,
            end = ScnuGeometry.PageMargin,
            // 顶栏是浮层：栏高并进滚动内容上内边距，首项仍露出、滚动时从栏下穿过。
            top = scnuTopInset() + ScnuSpace.xs,
            bottom = ScnuSpace.xl,
        ),
        verticalArrangement = Arrangement.spacedBy(ScnuSpace.m),
    ) {
        if (vm.error != null) {
            item(key = "error") {
                ScnuNotice(
                    text = vm.error,
                    tone = ScnuNoticeTone.Error,
                    action = {
                        ScnuPrimaryButton(
                            text = "知道了",
                            onClick = { vm.clearError() },
                            variant = ScnuButtonVariant.Text,
                        )
                    },
                )
            }
        }

        // 账号没绑学校时先给一条可执行的说明，再画剩下的卡 —— 否则用户看到的是
        // 「钱包 —、没有设备、扫码也绑不上」，完全不知道问题出在趣智校园那边。
        if (!vm.schoolBound) {
            item(key = "school") {
                ScnuNotice(
                    text = "这个账号在趣智校园里还没有绑定学校，所以读不到水控设备。" +
                        "请先在趣智校园官方 App 里绑定学校后再回来登录。",
                    tone = ScnuNoticeTone.Warning,
                )
            }
        }

        item(key = "wallet") {
            WalletPanel(vm = vm, tick = tick, onRecharge = onRecharge, school = vm.schoolName)
        }

        item(key = "start") {
            StartWaterGroup(vm = vm, onPickDevice = onPickDevice)
        }

        item(key = "bills") {
            RecentBillsGroup(vm = vm, onAllBills = onAllBills)
        }

        item(key = "devices") {
            DeviceGroup(
                vm = vm,
                tick = tick,
                onAddByQr = onAddByQr,
                onAddByScan = onAddByScan,
                onDeviceActions = onDeviceActions,
            )
        }

        item(key = "enough") {
            Text(
                "仅适配凯路水控。",
                style = ScnuType.Description,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * 钱包与运行态共用的一块墨面：未用水显示余额，用水时同一块面板切换为已用时长。
 * 不并排两个 40sp 数字；余额在运行态降为 13sp 辅助行。
 */
@Composable
private fun WalletPanel(
    vm: ShowerViewModel,
    tick: Int,
    onRecharge: () -> Unit,
    /** 服务端返回的学校名；为空时不显示这一行，不写「未知学校」这种假信息。 */
    school: String = "",
) {
    val running = vm.runningDevice
    ScnuInkPanel {
        if (running == null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = if (school.isNotBlank()) "$school · 趣智校园余额" else "趣智校园余额",
                    style = ScnuType.Description,
                    color = ScnuInk.Panel.Secondary,
                    modifier = Modifier.weight(1f),
                )
                ScnuPrimaryButton(
                    text = "充值",
                    onClick = onRecharge,
                    variant = ScnuButtonVariant.Text,
                )
            }
            Spacer(Modifier.height(ScnuSpace.xxs))
            Text(
                vm.wallet?.let { MoneyFormat.withSymbol(it) } ?: "¥ —",
                style = ScnuType.DataMetric,
                color = ScnuInk.Panel.Text,
                maxLines = 1,
            )
            Spacer(Modifier.height(ScnuSpace.xxs))
            Text(
                vm.walletError ?: "充值请到趣智校园小程序",
                style = ScnuType.RowSummary,
                color = ScnuInk.Panel.Secondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            return@ScnuInkPanel
        }

        val elapsed = remember(tick, running.snCode) { vm.elapsedSec(running) }
        val autoDiscon = remember(tick, running.snCode) { vm.autoDisconRemain(running) }
        val busy = vm.busySn == running.snCode

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                running.displayLabelAmong(vm.devices),
                style = ScnuType.Description,
                color = ScnuInk.Panel.Secondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text("使用中", style = ScnuType.Label, color = ScnuInk.Panel.Accent, maxLines = 1)
        }
        Spacer(Modifier.height(ScnuSpace.xxs))
        Text(
            formatDuration(elapsed),
            style = ScnuType.DataMetric,
            color = ScnuInk.Panel.Text,
            maxLines = 1,
        )
        Spacer(Modifier.height(ScnuSpace.xxs))
        Text(
            buildString {
                append("余额 ")
                append(vm.wallet?.let { MoneyFormat.withSymbol(it) } ?: "—")
                if (autoDiscon > 0) {
                    append(" · 自动关阀 ").append(autoDiscon).append(" 秒")
                } else {
                    append(" · 未设自动关阀")
                }
            },
            style = ScnuType.RowSummary,
            color = ScnuInk.Panel.Secondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(ScnuSpace.m))
        ScnuPrimaryButton(
            text = if (busy) "结束中" else "结束用水",
            onClick = { vm.stop(running) },
            enabled = !busy,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(ScnuSpace.xs))
        Text(
            "关阀失败会保持使用中，请重试。",
            style = ScnuType.Description,
            color = ScnuInk.Panel.Secondary,
        )
    }
}

/** 开始用水：设备行 + 计费提示 + 主按钮；开阀前弹确认。 */
@Composable
private fun StartWaterGroup(vm: ShowerViewModel, onPickDevice: () -> Unit) {
    val selected = vm.selectedDevice
    val running = selected != null && vm.isRunning(selected)
    val busy = selected != null && vm.busySn == selected.snCode
    val canSwitch = vm.devices.size > 1
    val switchAction: (@Composable () -> Unit)? = if (canSwitch) {
        {
            ScnuPrimaryButton(
                text = "切换",
                onClick = onPickDevice,
                variant = ScnuButtonVariant.Text,
            )
        }
    } else {
        null
    }
    ScnuGroup(title = "开始用水") {
        if (selected == null) {
            Column(Modifier.fillMaxWidth().padding(ScnuGeometry.CardInset)) {
                Text(
                    "还没有绑定设备",
                    style = ScnuType.RowTitle,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(ScnuSpace.xxs))
                Text(
                    "先扫码或扫描添加水控",
                    style = ScnuType.RowSummary,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            ScnuRow(
                title = selected.displayLabelAmong(vm.devices),
                icon = Icons.Filled.Shower,
                iconTint = MaterialTheme.colorScheme.primary,
                summary = selected.typeLabel?.takeIf { it.isNotBlank() } ?: "蓝牙水控",
                trailing = switchAction,
                onClick = if (canSwitch) onPickDevice else null,
            )
        }
        Column(
            Modifier
                .fillMaxWidth()
                .padding(start = ScnuGeometry.CardInset, end = ScnuGeometry.CardInset)
                .padding(bottom = ScnuGeometry.CardInset),
        ) {
            Text(
                "按实际用量计费",
                style = ScnuType.Description,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(ScnuSpace.xs))
            ScnuPrimaryButton(
                text = when {
                    selected == null -> "开始用水"
                    running -> "使用中"
                    busy -> "开阀中"
                    else -> "开始用水"
                },
                onClick = { selected?.let { vm.requestStart(it) } },
                enabled = selected != null && !running && !busy,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/** 最近 3 条消费 + 「全部账单」行；读取失败只留行内提示。 */
@Composable
private fun RecentBillsGroup(vm: ShowerViewModel, onAllBills: () -> Unit) {
    val billCount: (@Composable () -> Unit)? = if (vm.bills.isNotEmpty()) {
        {
            Text(
                "本月 ${vm.bills.size} 条",
                style = ScnuType.Caption,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    } else {
        null
    }
    Column {
        ScnuGroup(
            title = "最近消费",
            headerAction = billCount,
        ) {
            when {
                vm.recentBills.isNotEmpty() -> vm.recentBills.forEachIndexed { index, bill ->
                    if (index > 0) ScnuDivider(startIndent = ScnuGeometry.CardInset)
                    ScnuRow(
                        title = bill.consumeBillDTO.displayDesc.ifBlank { "淋浴消费" },
                        summary = formatBillTime(bill.consumeBillDTO.consumeDate),
                        trailing = {
                            Text(
                                bill.consumeBillDTO.consumeMoney.toDoubleOrNull()
                                    ?.let { MoneyFormat.withSymbol(it) } ?: "—",
                                style = ScnuType.RowValue,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                            )
                        },
                    )
                }

                vm.billsLoading -> BillPlaceholder("正在读取…")

                else -> BillPlaceholder("本月还没有消费记录")
            }
            if (vm.recentBills.isNotEmpty()) {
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
        if (vm.billsError != null) {
            Spacer(Modifier.height(ScnuSpace.xs))
            ScnuNotice(
                text = vm.billsError,
                tone = ScnuNoticeTone.Warning,
                action = {
                    ScnuPrimaryButton(
                        text = RETRY,
                        onClick = { vm.loadBills(force = true) },
                        variant = ScnuButtonVariant.Text,
                    )
                },
            )
        }
    }
}

@Composable
private fun BillPlaceholder(text: String) {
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

/** 设备列表：行内开/关，行尾「更多」提供重命名与移除。 */
@Composable
private fun DeviceGroup(
    vm: ShowerViewModel,
    tick: Int,
    onAddByQr: () -> Unit,
    onAddByScan: () -> Unit,
    onDeviceActions: (BoundDevice) -> Unit,
) {
    ScnuGroup(
        title = "设备",
        headerAction = {
            if (vm.binding) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.primary,
                )
            } else {
                Row {
                    ScnuTopTextAction(text = "扫码", onClick = onAddByQr)
                    ScnuTopTextAction(text = "扫描", onClick = onAddByScan)
                }
            }
        },
    ) {
        if (vm.devices.isEmpty()) {
            BillPlaceholder("还没有绑定设备，先扫描附近水控")
        } else {
            vm.devices.forEachIndexed { index, device ->
                if (index > 0) ScnuDivider(startIndent = 56.dp)
                DeviceRow(
                    vm = vm,
                    device = device,
                    tick = tick,
                    onMore = { onDeviceActions(device) },
                )
            }
        }
    }
}

@Composable
private fun DeviceRow(
    vm: ShowerViewModel,
    device: BoundDevice,
    tick: Int,
    onMore: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val running = vm.isRunning(device)
    val busy = vm.busySn == device.snCode
    val elapsed = remember(tick, device.snCode) { if (running) vm.elapsedSec(device) else 0 }
    val autoDiscon = remember(tick, device.snCode) { if (running) vm.autoDisconRemain(device) else 0 }

    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = ScnuGeometry.RowMinHeight)
            .padding(
                start = ScnuGeometry.CardInset,
                end = ScnuSpace.xxs,
                top = ScnuSpace.xs,
                bottom = ScnuSpace.xs,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            Icons.Filled.Shower,
            contentDescription = null,
            tint = if (running) cs.primary else cs.onSurfaceVariant,
            modifier = Modifier.size(ScnuGeometry.IconSize),
        )
        Spacer(Modifier.width(ScnuSpace.m))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    device.displayLabelAmong(vm.devices),
                    style = ScnuType.RowTitle,
                    color = cs.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Spacer(Modifier.width(ScnuSpace.xs))
                ScnuBadge(
                    text = if (running) "使用中" else "空闲",
                    tone = if (running) ScnuBadgeTone.Accent else ScnuBadgeTone.Muted,
                )
            }
            Spacer(Modifier.height(2.dp))
            Text(
                if (running) {
                    buildString {
                        append("已用 ").append(formatDuration(elapsed))
                        if (autoDiscon > 0) {
                            append(" · ").append(autoDiscon).append(" 秒后自动关阀")
                        }
                    }
                } else if (!device.alias.isNullOrBlank() && !device.typeLabel.isNullOrBlank()) {
                    device.typeLabel.orEmpty()
                } else {
                    "蓝牙直连开阀"
                },
                style = ScnuType.RowSummary,
                color = cs.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (busy) {
            Box(Modifier.size(ScnuGeometry.TouchTarget), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = cs.primary,
                )
            }
        } else {
            ScnuPrimaryButton(
                text = if (running) "结束" else "开始",
                onClick = { if (running) vm.stop(device) else vm.requestStart(device) },
                variant = ScnuButtonVariant.Text,
            )
        }
        ScnuTopBarAction(
            icon = Icons.Filled.MoreVert,
            contentDescription = "更多",
            onClick = onMore,
        )
    }
}

@Composable
private fun LoginContent(vm: ShowerViewModel, modifier: Modifier = Modifier) {
    var phone by remember { mutableStateOf(vm.phone) }
    var code by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var usePassword by remember { mutableStateOf(false) }

    Column(
        modifier
            .fillMaxSize()
            .couiVerticalScroll(rememberScrollState())
            .padding(horizontal = ScnuGeometry.PageMargin)
            // 顶栏是浮层：栏高并进滚动内容上内边距，首项仍露出、滚动时从栏下穿过。
            .padding(top = scnuTopInset() + ScnuSpace.xs, bottom = ScnuSpace.xl),
    ) {
        if (vm.error != null) {
            ScnuNotice(
                text = vm.error,
                tone = ScnuNoticeTone.Error,
                action = {
                    ScnuPrimaryButton(
                        text = "知道了",
                        onClick = { vm.clearError() },
                        variant = ScnuButtonVariant.Text,
                    )
                },
            )
            Spacer(Modifier.height(ScnuSpace.m))
        }
        Text(
            "手机号验证码登录，首次使用自动注册。",
            style = ScnuType.RowSummary,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(ScnuSpace.m))
        ScnuTextField(
            value = phone,
            onValueChange = { phone = it.filter(Char::isDigit).take(11) },
            label = "手机号",
            placeholder = "11 位手机号",
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
        )
        Spacer(Modifier.height(ScnuSpace.m))
        if (!usePassword) {
            Row(verticalAlignment = Alignment.Bottom) {
                ScnuTextField(
                    value = code,
                    onValueChange = { code = it.filter(Char::isDigit).take(6) },
                    label = "验证码",
                    modifier = Modifier.weight(1f),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
                Spacer(Modifier.width(ScnuSpace.xs))
                ScnuPrimaryButton(
                    text = if (vm.codeSent) "重发" else "发送",
                    onClick = { vm.sendCode(phone) },
                    enabled = !vm.authBusy,
                    variant = ScnuButtonVariant.Secondary,
                )
            }
            Spacer(Modifier.height(ScnuSpace.m))
            ScnuPrimaryButton(
                text = if (vm.authBusy) "登录中" else "登录",
                onClick = { vm.loginSms(phone, code) },
                enabled = !vm.authBusy,
                modifier = Modifier.fillMaxWidth(),
            )
        } else {
            ScnuTextField(
                value = password,
                onValueChange = { password = it },
                label = "密码",
                visualTransformation = PasswordVisualTransformation(),
            )
            Spacer(Modifier.height(ScnuSpace.m))
            ScnuPrimaryButton(
                text = if (vm.authBusy) "登录中" else "登录",
                onClick = { vm.loginPassword(phone, password) },
                enabled = !vm.authBusy,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Spacer(Modifier.height(ScnuSpace.xs))
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            ScnuPrimaryButton(
                text = if (usePassword) "换验证码" else "换密码",
                onClick = { usePassword = !usePassword },
                variant = ScnuButtonVariant.Text,
            )
        }
        Spacer(Modifier.height(ScnuSpace.xl))
        Text(
            "仅适配凯路水控。",
            style = ScnuType.Description,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ScanDialog(
    vm: ShowerViewModel,
    onRescan: () -> Unit,
    onBind: (NearbyDevice) -> Unit,
    onDismiss: () -> Unit,
) {
    ScnuDialog(
        visible = true,
        onDismissRequest = onDismiss,
        title = "扫描附近水控",
        message = null,
        confirmText = "重新扫描",
        onConfirm = onRescan,
        dismissText = "关闭",
        onDismiss = onDismiss,
        content = {
            Column(Modifier.heightIn(max = 360.dp)) {
                if (vm.scanning) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Spacer(Modifier.width(ScnuSpace.xs))
                        Text(
                            "正在扫描附近水控…",
                            style = ScnuType.RowSummary,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else if (vm.nearby.isEmpty()) {
                    Text(
                        "没有发现设备，靠近水控器再扫描。",
                        style = ScnuType.RowSummary,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    LazyColumn(Modifier.heightIn(max = 320.dp)) {
                        items(vm.nearby, key = { it.mac }) { found ->
                            NearbyRow(found = found, onBind = { onBind(found) })
                        }
                    }
                }
            }
        },
    )
}

@Composable
private fun NearbyRow(found: NearbyDevice, onBind: () -> Unit) {
    val known = found.deviceInfo != null
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                found.deviceInfo?.displayName ?: found.displayName,
                style = ScnuType.RowTitle,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                if (known) "${found.mac} · ${found.rssi} dBm"
                else "${found.mac} · 未在趣智校园找到",
                style = ScnuType.Caption,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(ScnuSpace.xs))
        if (known) {
            ScnuPrimaryButton(
                text = "绑定",
                onClick = onBind,
                variant = ScnuButtonVariant.Text,
            )
        } else {
            ScnuBadge(text = "不可绑定", tone = ScnuBadgeTone.Muted)
        }
    }
}

private fun formatDuration(seconds: Int): String =
    "%d:%02d".format(seconds / 60, seconds % 60)

/** 账单时间：解析失败就原样显示，不猜。 */
private fun formatBillTime(raw: String): String {
    val dt = BillDateParser.parseLocalDateTime(raw) ?: return raw
    return "%02d-%02d %02d:%02d".format(dt.monthValue, dt.dayOfMonth, dt.hour, dt.minute)
}
