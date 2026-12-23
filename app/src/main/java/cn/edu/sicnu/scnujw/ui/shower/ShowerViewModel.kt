package cn.edu.sicnu.scnujw.ui.shower

import android.content.Context
import android.bluetooth.BluetoothManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cn.edu.sicnu.scnujw.feature.shower.ShowerRuntime
import cn.edu.sicnu.scnujw.feature.shower.data.BillDateParser
import cn.edu.sicnu.scnujw.feature.shower.data.DeviceInfoCache
import cn.edu.sicnu.scnujw.feature.shower.data.ShowerEvents
import cn.edu.sicnu.scnujw.feature.shower.model.BillItem
import cn.edu.sicnu.scnujw.feature.shower.model.BoundDevice
import cn.edu.sicnu.scnujw.feature.shower.model.NearbyDevice
import cn.edu.sicnu.scnujw.feature.shower.model.ShowerTransport
import cn.edu.sicnu.scnujw.feature.shower.utils.BluetoothScanner
import cn.edu.sicnu.scnujw.feature.shower.utils.MoneyFormat
import cn.edu.sicnu.scnujw.feature.shower.utils.UserFeedback
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.YearMonth

class ShowerViewModel : ViewModel() {

    var loading by mutableStateOf(true)
        private set
    var loggedIn by mutableStateOf(false)
        private set
    var phone by mutableStateOf("")
        private set
    var userName by mutableStateOf("")

    /** 学校名（服务端 `projectName`）；为空时说明这个账号还没在趣智校园绑定学校。 */
    var schoolName by mutableStateOf("")
        private set

    /** 账号已在服务端绑定学校（`projectId` 非空）。 */
    var schoolBound by mutableStateOf(true)
        private set
    var wallet by mutableStateOf<Double?>(null)
        private set
    var walletError by mutableStateOf<String?>(null)
        private set
    var devices by mutableStateOf<List<BoundDevice>>(emptyList())
        private set

    /** 用户选定的默认设备 snCode；null = 跟随“运行中/最近使用”。 */
    var selectedSn by mutableStateOf<String?>(null)
        private set

    /** 非空时界面弹备注/重命名弹窗。绑定成功后自动挂起，也可从设备行「重命名」进入。 */
    var aliasTarget by mutableStateOf<BoundDevice?>(null)
        private set

    /** 本月账单（倒序）。首屏只展示前 3 条，全部账单在 `shower/bills`。 */
    var bills by mutableStateOf<List<BillItem>>(emptyList())
        private set
    var billsLoading by mutableStateOf(false)
        private set
    var billsError by mutableStateOf<String?>(null)
        private set

    var scanning by mutableStateOf(false)
        private set
    var nearby by mutableStateOf<List<NearbyDevice>>(emptyList())
        private set
    var busySn by mutableStateOf<String?>(null)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var message by mutableStateOf<String?>(null)
        private set
    var needsBleConfirm by mutableStateOf<BoundDevice?>(null)
        private set

    /** 开阀前的半屏确认目标；非空时界面弹确认面板，**确认前不会调用 runtime**。 */
    var startConfirmDevice by mutableStateOf<BoundDevice?>(null)
        private set
    var codeSent by mutableStateOf(false)
        private set
    var authBusy by mutableStateOf(false)
        private set
    var binding by mutableStateOf(false)
        private set

    private var scanner: BluetoothScanner? = null

    /** 运行时只认 `YYYY-MM`（与 `SettlementEngine` 一致） */
    private val currentMonth: String get() = YearMonth.now().toString()

    /** 默认设备：正在用 → 用户选定 → 最近使用（`boundDevices()` 已按 lastUsedAt 倒序）。 */
    val defaultDevice: BoundDevice?
        get() = runningDevice
            ?: devices.firstOrNull { it.snCode == selectedSn }
            ?: devices.firstOrNull()

    /** 开始用水卡实际操作的设备：用户在选择器里选的那台优先于默认设备。 */
    val selectedDevice: BoundDevice?
        get() = devices.firstOrNull { it.snCode == selectedSn } ?: defaultDevice

    val runningDevice: BoundDevice?
        get() = devices.firstOrNull { ShowerRuntime.isRunning(it.snCode) }

    val recentBills: List<BillItem> get() = bills.take(3)

    init {
        viewModelScope.launch {
            ShowerEvents.finished.collect { event ->
                reloadDevices()
                val money = event.money
                message = if (money != null) {
                    "${event.deviceName} 已结束，本次消费 ¥${MoneyFormat.format(money)}"
                } else {
                    "${event.deviceName} 已结束"
                }
                // 结算完成后账单里会多一条，静默补一次本月列表
                loadBills(force = true)
            }
        }
        viewModelScope.launch {
            ShowerEvents.ordersRestored.collect {
                reloadDevices()
            }
        }
        viewModelScope.launch {
            ShowerEvents.stopBleRequest.collect { snCode ->
                devices.firstOrNull { it.snCode == snCode }?.let { stop(it) }
            }
        }
    }

    fun load(ctx: Context) {
        ShowerRuntime.init(ctx)
        // 先上缓存（按账号 + 本月隔离），再联网；失败也还能看到上次的快照。
        bills = sortBills(ShowerRuntime.cachedBills(currentMonth))
        refresh()
        loading = false
    }

    fun refresh() {
        loggedIn = ShowerRuntime.isLoggedIn()
        phone = ShowerRuntime.phone()
        userName = ShowerRuntime.userName()
        schoolBound = !loggedIn || ShowerRuntime.hasProject()
        reloadDevices()
        if (loggedIn) {
            loadSchool()
            loadWallet()
            loadBills(force = true)
        } else {
            wallet = null
            walletError = null
            bills = emptyList()
            billsError = null
        }
    }

    /**
     * 重新读绑定列表，并校正选中设备：
     * 记住的 snCode 已不在列表里（被移除/换号）时清空，回到“运行中 → 最近使用”的默认逻辑。
     */

    private fun reloadDevices() {
        devices = ShowerRuntime.boundDevices()
        val saved = ShowerRuntime.selectedSn()
        val valid = saved.takeIf { sn -> sn.isNotBlank() && devices.any { it.snCode == sn } }
        if (selectedSn == null || devices.none { it.snCode == selectedSn }) {
            selectedSn = valid
        }
    }

    /** 用户在选择器里选设备：立即生效并落盘，下次进首页/淋浴页仍是这台。 */
    fun selectDevice(snCode: String) {
        val id = snCode.trim()
        if (devices.none { it.snCode == id }) return
        selectedSn = id
        ShowerRuntime.selectDevice(id)
    }

    /** 打开备注/重命名弹窗。 */
    fun requestAlias(device: BoundDevice) {
        aliasTarget = device
    }

    fun dismissAlias() {
        aliasTarget = null
    }

    fun saveAlias(device: BoundDevice, alias: String) {
        ShowerRuntime.setAlias(device.snCode, alias)
        reloadDevices()
        val clean = alias.trim()
        message = if (clean.isBlank()) "已清除备注" else "设备已命名为「$clean」"
        aliasTarget = null
    }

    /**
     * 学校名：登录后拉一次。拿不到就留空，[schoolBound] 仍然以 `projectId` 为准 ——
     * 学校名拉不到只影响显示，不代表账号没绑学校。
     */
    private fun loadSchool() {
        viewModelScope.launch {
            val name = runCatching { ShowerRuntime.schoolName() }.getOrNull()
            if (!name.isNullOrBlank()) schoolName = name
        }
    }

    private fun loadWallet() {
        viewModelScope.launch {
            val data = ShowerRuntime.wallet()
            if (data == null) {
                // 失败保留上次余额，只给行内提示，不把卡片清成「—」
                walletError = "余额读取失败，请重试"
            } else {
                wallet = data.money.toDoubleOrNull()
                walletError = null
            }
        }
    }

    /** 拉本月账单；失败保留旧列表 + 行内提示（不整页退化成错误）。 */
    fun loadBills(force: Boolean = false) {
        if (!loggedIn) return
        if (billsLoading) return
        if (!force && bills.isNotEmpty()) return
        val month = currentMonth
        billsLoading = true
        billsError = null
        viewModelScope.launch {
            val result = runCatching { ShowerRuntime.bills(month) }
                .getOrElse { Result.failure(it) }
            result
                .onSuccess { list ->
                    if (month == currentMonth) bills = sortBills(list)
                }
                .onFailure {
                    billsError = UserFeedback.message(it.message, "账单读取失败，请重试")
                }
            billsLoading = false
        }
    }

    fun sendCode(phoneInput: String) {
        val value = phoneInput.trim()
        if (value.length != 11) {
            error = "请输入 11 位手机号"
            return
        }
        authBusy = true
        error = null
        viewModelScope.launch {
            ShowerRuntime.sendSmsCode(value)
                .onSuccess {
                    codeSent = true
                    message = "验证码已发送"
                }
                .onFailure { error = UserFeedback.message(it.message, "验证码发送失败") }
            authBusy = false
        }
    }

    fun loginSms(phoneInput: String, code: String) {
        val value = phoneInput.trim()
        if (value.length != 11) {
            error = "请输入 11 位手机号"
            return
        }
        if (code.isBlank()) {
            error = "请输入验证码"
            return
        }
        authBusy = true
        error = null
        viewModelScope.launch {
            ShowerRuntime.smsLogin(value, code.trim())
                .onSuccess {
                    message = "登录成功"
                    refresh()
                }
                .onFailure { error = UserFeedback.message(it.message, "登录失败") }
            authBusy = false
        }
    }

    fun loginPassword(phoneInput: String, password: String) {
        val value = phoneInput.trim()
        if (value.length != 11 || password.isBlank()) {
            error = "请输入手机号和密码"
            return
        }
        authBusy = true
        error = null
        viewModelScope.launch {
            ShowerRuntime.passwordLogin(value, password)
                .onSuccess {
                    message = "登录成功"
                    refresh()
                }
                .onFailure { error = UserFeedback.message(it.message, "登录失败") }
            authBusy = false
        }
    }

    fun logout() {
        if (devices.any { ShowerRuntime.isRunning(it.snCode) }) {
            error = "还有设备正在用水，请先结束用水再退出"
            return
        }
        ShowerRuntime.logout()
        devices = emptyList()
        wallet = null
        walletError = null
        bills = emptyList()
        billsError = null
        loggedIn = false
        message = "已退出趣智校园账号"
    }

    fun scan(ctx: Context) {
        if (!ShowerRuntime.isLoggedIn()) {
            error = "请先登录趣智校园账号"
            return
        }
        val adapter = runCatching {
            (ctx.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter
        }.getOrNull()
        if (adapter == null || !adapter.isEnabled) {
            error = "请先打开手机蓝牙"
            return
        }
        scanner?.stopScan()
        nearby = emptyList()
        scanning = true
        error = null
        scanner = BluetoothScanner(
            context = ctx,
            onDeviceFound = { found ->
                viewModelScope.launch {
                    val info = withContext(Dispatchers.IO) {
                        runCatching { DeviceInfoCache.load(found.mac).data }.getOrNull()
                    }
                    nearby = (nearby.filterNot { it.mac == found.mac } + found.copy(deviceInfo = info))
                        .sortedByDescending { it.rssi }
                }
            },
            onScanTimeout = { scanning = false },
        )
        runCatching { scanner?.startScan() }
            .onFailure {
                scanning = false
                error = "蓝牙扫描失败，请检查蓝牙权限和蓝牙开关"
            }
    }

    fun stopScan() {
        scanner?.stopScan()
        scanning = false
    }

    fun bind(found: NearbyDevice) {
        val info = found.deviceInfo
        if (info == null) {
            error = "未在趣智校园找到这台设备，请确认已登录且设备在线"
            return
        }
        val existed = devices.any { it.snCode == info.snCode }
        ShowerRuntime.bindDevice(info, found.mac)
        reloadDevices()
        selectDevice(info.snCode)
        message = "已绑定 ${info.displayName}"
        stopScan()
        nearby = emptyList()
        if (!existed) {
            aliasTarget = devices.firstOrNull { it.snCode == info.snCode }
        }
    }

    /** 扫设备二维码拿到的 snCode；服务端按 macAddress 参数也能查。 */
    fun bindBySn(snCode: String) {
        if (snCode.isBlank()) return
        if (binding) return
        binding = true
        error = null
        viewModelScope.launch {
            val resp = withContext(Dispatchers.IO) {
                runCatching { DeviceInfoCache.load(snCode) }.getOrNull()
            }
            val info = resp?.data
            if (info == null) {
                error = resp?.displayMessage ?: "未找到该设备，请确认二维码属于本校趣智校园水控"
            } else {
                val mac = info.realMac?.takeIf { it.isNotBlank() } ?: info.macAddress
                val existed = devices.any { it.snCode == info.snCode }
                ShowerRuntime.bindDevice(info, mac)
                reloadDevices()
                selectDevice(info.snCode)
                message = "已绑定 ${info.displayName}"
                // 只有新绑定才弹备注；重复扫同一台保留原备注，不打扰用户。
                if (!existed) {
                    aliasTarget = devices.firstOrNull { it.snCode == info.snCode }
                }
            }
            binding = false
        }
    }

    fun unbind(device: BoundDevice) {
        ShowerRuntime.unbindDevice(device.snCode)
        reloadDevices()
        message = "已移除 ${device.displayLabel()}"
    }

    /**
     * 请求开阀：只打开确认面板，不动任何运行态。
     *
     * 开阀必须二次确认（`PAGE_LAYOUTS.md §5.4`）——真正调用 runtime 的是 [confirmStart]。
     * 设备不在线时仍由 [start] 返回 [ShowerRuntime.StartResult.NeedsBle] 走蓝牙确认。
     */
    fun requestStart(device: BoundDevice) {
        if (busySn != null) return
        startConfirmDevice = device
    }

    fun dismissStartConfirm() {
        startConfirmDevice = null
    }

    fun confirmStart() {
        val device = startConfirmDevice ?: return
        startConfirmDevice = null
        start(device)
    }

    fun start(device: BoundDevice) {
        if (busySn != null) return
        busySn = device.snCode
        error = null
        viewModelScope.launch {
            val result = runCatching { ShowerRuntime.start(device) }
                .getOrElse {
                    error = UserFeedback.message(it.message, "开启失败，请重试")
                    busySn = null
                    return@launch
                }
            when (result) {
                is ShowerRuntime.StartResult.Started -> {
                    message = if (result.resumed) "已恢复用水" else "已开启淋浴"
                }
                is ShowerRuntime.StartResult.InUseByOthers -> error = result.message
                is ShowerRuntime.StartResult.NeedsBle -> needsBleConfirm = device
                is ShowerRuntime.StartResult.Unconfirmed -> message = result.message
                is ShowerRuntime.StartResult.Failed -> error = result.message
            }
            // 运行态只认 runtime：失败时这里不会出现「使用中」
            reloadDevices()
            busySn = null
        }
    }

    fun confirmBle(device: BoundDevice) {
        needsBleConfirm = null
        ShowerRuntime.updateTransport(device, ShowerTransport.BLE)
        reloadDevices()
        start(device.copy(transport = ShowerTransport.BLE))
    }

    fun dismissBleConfirm() {
        needsBleConfirm = null
    }

    /**
     * 一键关阀，不再二次确认。
     *
     * 失败 / 未确认都**保持运行态**（runtime 里订单还在），由界面继续显示「使用中」并提供重试；
     * 绝不能在这里乐观地把设备标成空闲。
     */
    fun stop(device: BoundDevice) {
        if (busySn != null) return
        busySn = device.snCode
        error = null
        viewModelScope.launch {
            val result = runCatching { ShowerRuntime.stop(device) }
                .getOrElse {
                    error = UserFeedback.message(it.message, "结束失败，请重试")
                    busySn = null
                    reloadDevices()
                    return@launch
                }
            when (result) {
                is ShowerRuntime.StopResult.Settled -> {
                    message = result.money?.let {
                        "已结束用水，本次消费 ¥${MoneyFormat.format(it)}"
                    } ?: "已结束用水"
                }
                is ShowerRuntime.StopResult.Unconfirmed -> error = result.message
                is ShowerRuntime.StopResult.Failed -> error = result.message
            }
            reloadDevices()
            busySn = null
            if (result is ShowerRuntime.StopResult.Settled) loadBills(force = true)
        }
    }

    fun clearError() {
        error = null
    }

    fun clearMessage() {
        message = null
    }

    fun isRunning(device: BoundDevice): Boolean = ShowerRuntime.isRunning(device.snCode)

    fun elapsedSec(device: BoundDevice): Int {
        val started = ShowerRuntime.startedAt(device.snCode)
        if (started <= 0L) return 0
        return ((System.currentTimeMillis() - started) / 1000L).toInt().coerceAtLeast(0)
    }

    fun autoDisconRemain(device: BoundDevice): Int =
        ShowerRuntime.autoDisconRemain(device.snCode)

    private fun sortBills(list: List<BillItem>): List<BillItem> =
        list.sortedByDescending {
            BillDateParser.toEpochMillis(it.consumeBillDTO.consumeDate)
        }

    override fun onCleared() {
        scanner?.stopScan()
        super.onCleared()
    }
}
