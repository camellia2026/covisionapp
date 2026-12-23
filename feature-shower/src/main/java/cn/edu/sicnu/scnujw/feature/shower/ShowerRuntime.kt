package cn.edu.sicnu.scnujw.feature.shower

import android.content.Context
import cn.edu.sicnu.scnujw.feature.shower.api.NetworkModule
import cn.edu.sicnu.scnujw.feature.shower.api.getBillListSafe
import cn.edu.sicnu.scnujw.feature.shower.api.getProjectInfoSafe
import cn.edu.sicnu.scnujw.feature.shower.api.getWalletSafe
import cn.edu.sicnu.scnujw.feature.shower.ble.BleController
import cn.edu.sicnu.scnujw.feature.shower.data.AuthRepository
import cn.edu.sicnu.scnujw.feature.shower.data.BleShowerController
import cn.edu.sicnu.scnujw.feature.shower.data.CloseOutcome
import cn.edu.sicnu.scnujw.feature.shower.data.DeviceInfoCache
import cn.edu.sicnu.scnujw.feature.shower.data.OpenOutcome
import cn.edu.sicnu.scnujw.feature.shower.data.SettlementEngine
import cn.edu.sicnu.scnujw.feature.shower.data.ShowerController
import cn.edu.sicnu.scnujw.feature.shower.model.BillItem
import cn.edu.sicnu.scnujw.feature.shower.model.BoundDevice
import cn.edu.sicnu.scnujw.feature.shower.model.DeviceInfo
import cn.edu.sicnu.scnujw.feature.shower.model.LoginData
import cn.edu.sicnu.scnujw.feature.shower.model.ShowerTransport
import cn.edu.sicnu.scnujw.feature.shower.model.ShowerVendor
import cn.edu.sicnu.scnujw.feature.shower.model.WalletData
import cn.edu.sicnu.scnujw.feature.shower.service.ShowerWatchService
import cn.edu.sicnu.scnujw.feature.shower.utils.AppLogger
import cn.edu.sicnu.scnujw.feature.shower.utils.MoneyFormat
import cn.edu.sicnu.scnujw.feature.shower.utils.PrefsHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 趣智校园（凯路水控）功能的唯一入口。
 *
 * 宿主只通过这里登录、绑定设备、一键启停；不要把 Retrofit/BLE 细节漏到 UI 层。
 * 初始化顺序固定为 PrefsHelper → AppLogger → NetworkModule.restoreFromPrefs，
 * 与 linyu 的服务冷启动保持一致。
 */
object ShowerRuntime {

    sealed interface StartResult {
        data class Started(val resumed: Boolean, val autoDisconSec: Int) : StartResult
        data class InUseByOthers(val message: String) : StartResult
        data class NeedsBle(val message: String) : StartResult
        data class Unconfirmed(val message: String) : StartResult
        data class Failed(val message: String) : StartResult
    }

    sealed interface StopResult {
        data class Settled(val money: Double?) : StopResult
        data class Unconfirmed(val message: String) : StopResult
        data class Failed(val message: String) : StopResult
    }

    @Volatile
    private var initialized = false

    private lateinit var appContext: Context

    private var bleController: BleController? = null
    private var bleSession: BleShowerController.Session? = null
    private var bleSnCode: String? = null

    @Synchronized
    fun init(context: Context) {
        if (initialized) return
        appContext = context.applicationContext
        PrefsHelper.init(appContext)
        AppLogger.init(appContext)
        NetworkModule.restoreFromPrefs()
        initialized = true
    }

    fun isLoggedIn(): Boolean = initialized && PrefsHelper.isLoggedIn

    fun phone(): String = if (initialized) PrefsHelper.telephone else ""

    fun userName(): String = if (initialized) PrefsHelper.userName else ""

    suspend fun sendSmsCode(phone: String): Result<Unit> {
        checkInit()
        return AuthRepository.sendSmsCode(phone)
    }

    suspend fun smsLogin(phone: String, code: String): Result<LoginData> {
        checkInit()
        return AuthRepository.smsLogin(phone, code)
    }

    suspend fun passwordLogin(phone: String, password: String): Result<LoginData> {
        checkInit()
        return AuthRepository.login(phone, password)
    }

    fun logout() {
        if (!initialized) return
        // 选中设备跟着账号走：清账号前先把这个 key 抹掉，避免换号后残留。
        PrefsHelper.setSelectedDeviceSn(accountKey(), "")
        PrefsHelper.clear()
        PrefsHelper.saveBoundDevices(emptyList())
        NetworkModule.updateAuth("", "", "", "", "")
        clearBleSession()
        DeviceInfoCache.clear()
    }

    /**
     * 学校名（`GET /project/info/triple` 的 `projectName`）。
     *
     * 2.2.2 起登录成功后拉一次：一来能在信息卡上把学校填对（以前这个字段根本没人读），
     * 二来 `projectId` 为空 / 学校名为空是「这个账号在趣智校园里没绑学校」的直接证据，
     * 比让用户对着「登录成功但没有设备」猜要清楚得多。失败返回 null，不抛。
     */
    suspend fun schoolName(): String? = withContext(Dispatchers.IO) {
        if (!initialized) return@withContext null
        runCatching {
            NetworkModule.apiService.getProjectInfoSafe()
                .takeIf { it.success }
                ?.data
                ?.projectName
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
        }.getOrNull()
    }

    /** 当前账号在服务端有没有项目（学校）。没有就等于「未绑定学校」。 */
    fun hasProject(): Boolean = initialized && PrefsHelper.projectId.isNotBlank() && PrefsHelper.projectId != "0"

    suspend fun wallet(): WalletData? = withContext(Dispatchers.IO) {
        checkInit()
        runCatching { NetworkModule.apiService.getWalletSafe() }
            .getOrNull()
            ?.takeIf { it.success }
            ?.data
    }

    /**
     * 账单缓存 / 查询的账号键。
     *
     * 优先用服务端的 `userId`，其次手机号；两者都没有（未登录）返回空串，调用方**不得**
     * 落缓存——跨账号复用账单是明确禁止的（见 `PAGE_LAYOUTS.md §5.5`）。
     */
    fun accountKey(): String {
        if (!initialized) return ""
        return PrefsHelper.userId.ifBlank { PrefsHelper.telephone }
    }

    /**
     * 缓存键 = 账号 + 月份。
     *
     * [PrefsHelper.getCachedBills] 只认一个字符串键、存的是「一份列表快照」，本身不带月份；
     * 如果只按账号存，切到上个月时会先把本月的快照当成上个月的结果显示出来。
     * 所以月份拼进 accountKey，既能按账号隔离，也不会跨月串数据。
     */
    private fun billCacheKey(month: String): String {
        val account = accountKey()
        return if (account.isBlank() || month.isBlank()) "" else "$account@$month"
    }

    /** 某个月份最近一次成功拉到的账单快照（没有就是空列表；不跨账号、不跨月）。 */
    fun cachedBills(month: String): List<BillItem> {
        val key = billCacheKey(month)
        return if (key.isBlank()) emptyList() else PrefsHelper.getCachedBills(key)
    }

    /**
     * 拉某个月份的账单（`getBillList`，`month` 形如 `2026-11`）。
     *
     * 成功即写缓存，供下次进入页面先上屏；失败保留旧缓存，由调用方决定是否继续展示。
     * 不吞 `success=false`：服务端业务失败必须让页面显示原因，不能当成「这个月没消费」。
     */
    suspend fun bills(month: String): Result<List<BillItem>> = withContext(Dispatchers.IO) {
        checkInit()
        runCatching {
            val resp = NetworkModule.apiService.getBillListSafe(month = month)
            if (!resp.success) {
                throw IllegalStateException(resp.displayMessage ?: "账单读取失败")
            }
            resp.data.orEmpty()
        }.onSuccess { list ->
            val key = billCacheKey(month)
            if (key.isNotBlank()) runCatching { PrefsHelper.saveCachedBills(key, list) }
        }
    }

    fun boundDevices(): List<BoundDevice> =
        if (!initialized) emptyList()
        else PrefsHelper.getBoundDevices().sortedByDescending { it.lastUsedAt }

    fun bindDevice(info: DeviceInfo, mac: String, vendor: ShowerVendor = ShowerVendor.KLCX): BoundDevice {
        checkInit()
        val device = BoundDevice(
            snCode = info.snCode,
            mac = mac,
            name = info.displayName,
            typeLabel = info.typeLabel,
            rawName = info.deviceName,
            vendor = vendor
        )
        PrefsHelper.upsertBoundDevice(device)
        return device
    }

    /** 写入/清除用户备注名（空白串 = 清除）。UI 在绑定成功后调用。 */
    fun setAlias(snCode: String, alias: String) {
        if (!initialized || snCode.isBlank()) return
        PrefsHelper.setBoundDeviceAlias(snCode, alias)
    }

    /** 当前账号记住的默认设备 snCode；没有/未登录返回空串。 */
    fun selectedSn(): String =
        if (!initialized) "" else PrefsHelper.getSelectedDeviceSn(accountKey())

    /** 记住默认设备；传空串 = 清除。 */
    fun selectDevice(snCode: String) {
        if (!initialized) return
        PrefsHelper.setSelectedDeviceSn(accountKey(), snCode.trim())
    }

    /**
     * 首页/热水页应优先显示哪台：
     * 正在用水 → 用户选定的默认设备 → 最近使用（列表已按 lastUsedAt 倒序）。
     */
    fun preferredDevice(): BoundDevice? {
        val list = boundDevices()
        if (list.isEmpty()) return null
        return list.firstOrNull { ShowerController.isRunning(it.snCode) }
            ?: list.firstOrNull { it.snCode == selectedSn() }
            ?: list.first()
    }

    fun unbindDevice(snCode: String) {
        checkInit()
        PrefsHelper.removeBoundDevice(snCode)
        if (selectedSn() == snCode) selectDevice("")
        if (bleSnCode == snCode) clearBleSession()
    }

    /** 用户在“云端 306”后确认这是蓝牙表：记住通道，后续直接走 BLE。 */
    fun updateTransport(device: BoundDevice, transport: ShowerTransport) {
        checkInit()
        PrefsHelper.upsertBoundDevice(device.copy(transport = transport))
        if (transport == ShowerTransport.BLE) {
            PrefsHelper.markBleDevice(device.snCode)
        } else {
            PrefsHelper.unmarkBleDevice(device.snCode)
        }
    }

    fun activeOrderFor(snCode: String) = ShowerController.activeOrderFor(snCode)

    fun isRunning(snCode: String): Boolean = initialized && ShowerController.isRunning(snCode)

    fun startedAt(snCode: String): Long = if (initialized) PrefsHelper.getStartedAt(snCode) else 0L

    fun autoDisconRemain(snCode: String): Int =
        if (initialized) PrefsHelper.getAutoDisconRemain(snCode) else 0

    fun hasBleSession(): Boolean = bleSession != null && bleController != null

    suspend fun start(device: BoundDevice): StartResult {
        checkInit()
        if (device.vendor != ShowerVendor.KLCX) {
            return StartResult.Failed("卡德水控暂未适配，首版仅支持趣智校园（凯路）设备")
        }

        val info = deviceInfoFor(device)
        if (device.transport == cn.edu.sicnu.scnujw.feature.shower.model.ShowerTransport.BLE ||
            PrefsHelper.isBleDevice(device.snCode) ||
            info.needsBluetoothControl
        ) {
            return startBle(device, info)
        }

        return when (val outcome = ShowerController.openValve(device.snCode, info)) {
            is OpenOutcome.Opened -> {
                afterStarted(device, outcome.autoDiscon)
                StartResult.Started(resumed = false, autoDisconSec = outcome.autoDiscon)
            }
            is OpenOutcome.Resumed -> {
                afterStarted(device, 0)
                StartResult.Started(resumed = true, autoDisconSec = 0)
            }
            is OpenOutcome.InUseByOthers -> StartResult.InUseByOthers(outcome.message)
            is OpenOutcome.Failed ->
                if (outcome.errorCode == 306) {
                    StartResult.NeedsBle("云端提示设备不在线，可能需要蓝牙直连")
                } else {
                    StartResult.Failed(outcome.message)
                }
            OpenOutcome.Unknown ->
                StartResult.Unconfirmed("开启结果未确认，请检查是否出水，勿重复开启")
        }
    }

    suspend fun stop(device: BoundDevice): StopResult {
        checkInit()
        if (bleSnCode == device.snCode && hasBleSession()) {
            return stopBle(device)
        }
        if (device.transport == cn.edu.sicnu.scnujw.feature.shower.model.ShowerTransport.BLE ||
            PrefsHelper.isBleDevice(device.snCode)
        ) {
            return StopResult.Failed("蓝牙连接已断开，请重新连接该设备后再结束用水")
        }
        return stopTcp(device)
    }

    private suspend fun startBle(device: BoundDevice, infoOverride: DeviceInfo? = null): StartResult {
        val info = infoOverride ?: deviceInfoFor(device)
        val ble = BleController(appContext)
        val outcome = BleShowerController.openValve(
            ble = ble,
            device = info,
            loginCode = PrefsHelper.loginCode,
            telephone = PrefsHelper.telephone
        )
        return when (outcome) {
            is BleShowerController.OpenOutcome.Opened -> {
                rememberBle(ble, outcome.session, device.snCode)
                afterStarted(device, 0)
                StartResult.Started(resumed = false, autoDisconSec = 0)
            }
            is BleShowerController.OpenOutcome.Resumed -> {
                rememberBle(ble, outcome.session, device.snCode)
                afterStarted(device, 0)
                StartResult.Started(resumed = true, autoDisconSec = 0)
            }
            is BleShowerController.OpenOutcome.Recovered -> {
                ble.disconnect()
                StartResult.Failed("${outcome.message}，请重新点击开阀")
            }
            is BleShowerController.OpenOutcome.Unconfirmed -> {
                ble.disconnect()
                StartResult.Unconfirmed(outcome.message)
            }
            is BleShowerController.OpenOutcome.NotBleDevice -> {
                ble.disconnect()
                PrefsHelper.unmarkBleDevice(device.snCode)
                StartResult.Failed("${outcome.message}，已切回云端通道")
            }
            is BleShowerController.OpenOutcome.Failed -> {
                ble.disconnect()
                StartResult.Failed(outcome.message)
            }
        }
    }

    private suspend fun stopBle(device: BoundDevice): StopResult {
        val ble = bleController ?: return StopResult.Failed("蓝牙连接已断开，请重新连接该设备后再结束用水")
        val session = bleSession ?: return StopResult.Failed("蓝牙会话已失效，请重新连接该设备后再结束用水")
        return when (val outcome = BleShowerController.closeAndSettle(
            ble = ble,
            session = session,
            loginCode = PrefsHelper.loginCode,
            telephone = PrefsHelper.telephone
        )) {
            is BleShowerController.SettleOutcome.Uploaded -> {
                ShowerController.markFinished(device.snCode)
                val money = MoneyFormat.milliToYuan(outcome.rawUpMoney)
                clearBleSession()
                StopResult.Settled(money)
            }
            is BleShowerController.SettleOutcome.PartialSettlement -> {
                ShowerController.markFinished(device.snCode)
                clearBleSession()
                StopResult.Unconfirmed(outcome.message)
            }
            is BleShowerController.SettleOutcome.CloseFailed -> StopResult.Failed(outcome.message)
        }
    }

    private suspend fun stopTcp(device: BoundDevice): StopResult {
        val orderNo = ShowerController.resolveOrderNo(device.snCode)
        val startedAt = PrefsHelper.getStartedAt(device.snCode)
        return when (val close = ShowerController.closeValve(device.snCode, orderNo)) {
            is CloseOutcome.Closed -> {
                val money = runCatching {
                    SettlementEngine.settleAmount(
                        orderNo = orderNo,
                        startTimeMs = startedAt,
                        snCode = device.snCode,
                        deviceName = device.name
                    )
                }.getOrNull()
                StopResult.Settled(money)
            }
            is CloseOutcome.Unconfirmed -> {
                ShowerController.restoreActiveOrder(device.snCode, orderNo, startedAt)
                StopResult.Unconfirmed(close.message ?: "关闭结果未确认，请稍后检查设备")
            }
            is CloseOutcome.Failed -> {
                ShowerController.restoreActiveOrder(device.snCode, orderNo, startedAt)
                StopResult.Failed(close.message)
            }
        }
    }

    private fun afterStarted(device: BoundDevice, autoDiscon: Int) {
        PrefsHelper.markBoundDeviceUsed(device.snCode)
        // 开阀已经成功；服务启动失败不能反过来报“开启失败”，否则用户会重复开阀。
        runCatching { ShowerWatchService.start(appContext, device.snCode) }
            .onFailure { AppLogger.w("用水监控服务启动失败：${it.message}") }
    }

    private suspend fun deviceInfoFor(device: BoundDevice): DeviceInfo {
        val cached = runCatching { DeviceInfoCache.load(device.mac).data }.getOrNull()
        return cached ?: DeviceInfo(
            deviceId = 0,
            deviceName = device.name,
            snCode = device.snCode,
            macAddress = device.mac,
            withholdMoney = 0.0,
            onlineStatusId = 1
        )
    }

    private fun rememberBle(ble: BleController, session: BleShowerController.Session, snCode: String) {
        bleController = ble
        bleSession = session
        bleSnCode = snCode
        PrefsHelper.markBleDevice(snCode)
    }

    private fun clearBleSession() {
        runCatching { bleController?.disconnect() }
        bleController = null
        bleSession = null
        bleSnCode = null
    }

    private fun checkInit() {
        check(initialized) { "ShowerRuntime.init(context) 必须先调用" }
    }
}
