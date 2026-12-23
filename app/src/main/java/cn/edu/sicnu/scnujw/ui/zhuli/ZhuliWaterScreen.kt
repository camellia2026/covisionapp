package cn.edu.sicnu.scnujw.ui.zhuli

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.util.Base64
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import cn.edu.sicnu.scnujw.core.wsl.ServiceSnapshots
import cn.edu.sicnu.scnujw.core.zhuli.ZhuliActive
import cn.edu.sicnu.scnujw.core.zhuli.ZhuliApi
import cn.edu.sicnu.scnujw.core.zhuli.ZhuliBill
import cn.edu.sicnu.scnujw.core.zhuli.ZhuliBillItem
import cn.edu.sicnu.scnujw.core.zhuli.ZhuliBillStore
import cn.edu.sicnu.scnujw.core.zhuli.ZhuliDeviceStore
import cn.edu.sicnu.scnujw.core.zhuli.ZhuliException
import cn.edu.sicnu.scnujw.core.zhuli.ZhuliLastBill
import cn.edu.sicnu.scnujw.core.zhuli.ZhuliOrderStore
import cn.edu.sicnu.scnujw.core.zhuli.ZhuliPrepared
import cn.edu.sicnu.scnujw.core.zhuli.ZhuliSavedDevice
import cn.edu.sicnu.scnujw.core.zhuli.ZhuliSession
import cn.edu.sicnu.scnujw.core.zhuli.ZhuliSessionStore
import cn.edu.sicnu.scnujw.core.zhuli.ZhuliWaterRepository
import cn.edu.sicnu.scnujw.core.zhuli.formatZhuliStamp
import cn.edu.sicnu.scnujw.core.zhuli.zhuliBillRange
import cn.edu.sicnu.scnujw.ui.common.ScnuButtonVariant
import cn.edu.sicnu.scnujw.ui.common.ScnuGroup
import cn.edu.sicnu.scnujw.ui.common.ScnuNotice
import cn.edu.sicnu.scnujw.ui.common.ScnuNoticeTone
import cn.edu.sicnu.scnujw.ui.common.ScnuPrimaryButton
import cn.edu.sicnu.scnujw.ui.common.ScnuScreenHeader
import cn.edu.sicnu.scnujw.ui.common.ScnuTextField
import cn.edu.sicnu.scnujw.ui.shower.QrScanActivity
import com.caverock.androidsvg.SVG
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch


/**
 * 住理饮水：登录 → 查设备 → 确认出水 → 运行中 → 结束。
 *
 * 只接联网水控；BLE / 离线设备在查询阶段直接提示回官方 App。
 * 密码只存在于本页输入框，不落盘；会话由 [ZhuliSessionStore] 用 Keystore 加密保存。
 */
@Composable
internal fun ZhuliWaterScreen(nav: NavController) {
    val ctx = LocalContext.current
    var session by remember { mutableStateOf(ZhuliSessionStore.load(ctx)) }

    if (session == null) {
        ZhuliLoginPane(
            onBack = { nav.navigateUp() },
            onLoggedIn = {
                session = it
            },
        )
    } else {
        // 按 userId 重建：退出/换号后不能把上一个账号的设备确认、运行态带过来。
        key(session!!.userId) {
            ZhuliWaterPane(
                session = session!!,
                onBack = { nav.navigateUp() },
                onOpenBills = { nav.navigate("water/bills") },
                onLogout = {
                    ZhuliOrderStore.clear(ctx)
                    ZhuliDeviceStore.clear(ctx)
                    ZhuliBillStore.clear(ctx)
                    ZhuliSessionStore.clear(ctx)
                    ZhuliApi.clearCookies()
                    session = null
                },
            )
        }
    }
}

/* ─────────────────────────── 登录 ─────────────────────────── */

@Composable
private fun ZhuliLoginPane(
    onBack: () -> Unit,
    onLoggedIn: (ZhuliSession) -> Unit,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    // 官方 H5 用 IMEI；现代 Android 拿不到，用 Android ID/机型做稳定的设备标识。
    val deviceToken = remember {
        runCatching {
            android.provider.Settings.Secure.getString(
                ctx.contentResolver,
                android.provider.Settings.Secure.ANDROID_ID,
            )
        }.getOrNull().orEmpty().ifBlank { android.os.Build.MODEL }
    }
    var phone by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var captcha by remember { mutableStateOf("") }
    var captchaImage by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    fun refreshCaptcha(clearError: Boolean = true) {
        val p = phone.trim()
        if (!p.matches(Regex("1[0-9]{10}"))) {
            error = "请输入正确的手机号"
            return
        }
        scope.launch {
            // 登录失败后刷新验证码时保留失败原因，否则用户看不到为什么失败。
            if (clearError) error = null
            try {
                captchaImage = ZhuliApi.captcha(p)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message ?: "验证码获取失败"
            }
        }
    }

    fun submit() {
        val p = phone.trim()
        when {
            !p.matches(Regex("1[0-9]{10}")) -> { error = "请输入正确的手机号"; return }
            password.isEmpty() -> { error = "请输入住理生活密码"; return }
            captcha.isBlank() -> { error = "请输入图形验证码"; return }
        }
        scope.launch {
            busy = true
            error = null
            try {
                val s = ZhuliApi.login(p, password, captcha.trim(), deviceToken)
                ZhuliSessionStore.save(ctx, s)
                password = ""
                onLoggedIn(s)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = "登录失败：${e.message ?: "未知错误"}"
                captcha = ""
                refreshCaptcha(clearError = false)
            } finally {
                busy = false
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        ScnuScreenHeader(title = "饮水", onBack = onBack)
        // 固定头 + 滚动体：滚动体必须 weight(1f) 吃掉剩余空间，
        // 用 fillMaxSize 会占满父高再叠加头高，内容直接溢出屏幕底部。
        // 宽屏限宽：饮水是表单页，一行输入框不该横跨 1200dp。
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier
                .fillMaxHeight()
                .widthIn(max = 720.dp)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
        ) {
            ScnuGroup {
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    Text("住理生活 · 饮水", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "账号需先在住理生活完成学校绑定并设置密码",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(16.dp))
                    ScnuTextField(
                        value = phone,
                        onValueChange = { phone = it.filter(Char::isDigit).take(11) },
                        label = "手机号",
                        enabled = !busy,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    )
                    Spacer(Modifier.height(12.dp))
                    ScnuTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = "密码",
                        enabled = !busy,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        ScnuTextField(
                            value = captcha,
                            onValueChange = { captcha = it.take(8) },
                            label = "图形验证码",
                            modifier = Modifier.weight(1f),
                            enabled = !busy,
                        )
                        Spacer(Modifier.width(10.dp))
                        val image = captchaImage
                        if (image != null) {
                            CaptchaImage(
                                raw = image,
                                modifier = Modifier
                                    .size(width = 116.dp, height = 44.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant),
                            )
                        } else {
                            Box(
                                Modifier
                                    .size(width = 116.dp, height = 44.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text("点下方获取", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { refreshCaptcha() }, enabled = !busy) {
                            Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(if (captchaImage == null) "获取验证码" else "刷新验证码")
                        }
                    }
                    error?.let {
                        Spacer(Modifier.height(8.dp))
                        ScnuNotice(text = it, tone = ScnuNoticeTone.Error)
                    }
                    Spacer(Modifier.height(14.dp))
                    ScnuPrimaryButton(
                        text = if (busy) "登录中…" else "登录",
                        onClick = { submit() },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !busy,
                    )
                }
            }
        }
        }
    }
}

/**
 * 验证码是裸 SVG（少数情况下是 PNG/data URL）。
 *
 * 不用 WebView：Android WebView 对 `data:image/svg+xml` 和超长内联 SVG 的渲染不稳定，
 * 直接用 AndroidSVG 转 Bitmap，尺寸按 SVG 的 viewport 来，再由 Compose 缩放。
 */
@Composable
private fun CaptchaImage(raw: String, modifier: Modifier = Modifier) {
    val bitmap = remember(raw) { renderCaptcha(raw) }
    if (bitmap != null) {
        Image(
            bitmap = bitmap.asImageBitmap(),
            contentDescription = "图形验证码",
            modifier = modifier,
            contentScale = ContentScale.Fit,
        )
    } else {
        Box(modifier, contentAlignment = Alignment.Center) {
            Text("验证码加载失败", style = MaterialTheme.typography.labelSmall)
        }
    }
}

private fun renderCaptcha(raw: String): Bitmap? = runCatching {
    val trimmed = raw.trim()
    if (trimmed.startsWith("<svg")) {
        val svg = SVG.getFromString(trimmed)
        val picture = svg.renderToPicture()
        val width = picture.width.takeIf { it > 0 } ?: 150
        val height = picture.height.takeIf { it > 0 } ?: 50
        Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also {
            Canvas(it).drawPicture(picture)
        }
    } else {
        val base64 = if (trimmed.startsWith("data:")) {
            trimmed.substringAfter("base64,", "")
        } else {
            trimmed
        }
        if (base64.isEmpty()) {
            null
        } else {
            val bytes = Base64.decode(base64, Base64.DEFAULT)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        }
    }
}.getOrNull()

/* ─────────────────────────── 出水 ─────────────────────────── */

@Composable
private fun ZhuliWaterPane(
    session: ZhuliSession,
    onBack: () -> Unit,
    onLogout: () -> Unit,
    onOpenBills: () -> Unit,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    // 2.2.5：先上盘快照，再联网。会话里带的 balance 可能是上次登录时的，盘快照通常更新。
    var balance by remember(session) {
        mutableStateOf(
            session.balance?.takeIf { it.isNotBlank() }
                ?: ServiceSnapshots.loadWater(ctx, session.userId)?.value,
        )
    }
    var balanceCachedAt by remember(session) {
        mutableStateOf(
            if (session.balance.isNullOrBlank()) {
                ServiceSnapshots.loadWater(ctx, session.userId)?.savedAt
            } else {
                null
            },
        )
    }
    var input by rememberSaveable { mutableStateOf("") }
    var prepared by remember { mutableStateOf<ZhuliPrepared?>(null) }
    var active by remember { mutableStateOf<ZhuliActive?>(null) }
    var bill by remember { mutableStateOf<ZhuliBill?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var confirm by remember { mutableStateOf(false) }
    var elapsed by remember { mutableLongStateOf(0L) }
    var bills by remember { mutableStateOf<List<ZhuliBillItem>>(emptyList()) }
    var billsLoading by remember { mutableStateOf(false) }
    var billsError by remember { mutableStateOf<String?>(null) }
    var savedDevices by remember { mutableStateOf<List<ZhuliSavedDevice>>(emptyList()) }
    var lastBill by remember { mutableStateOf<ZhuliLastBill?>(null) }
    var autoQueryScan by remember { mutableStateOf(false) }
    var showAddSheet by remember { mutableStateOf(false) }

    fun loadBalance() {
        scope.launch {
            val b = ZhuliWaterRepository.refreshBalance(session)
            if (b != null) {
                balance = b
                balanceCachedAt = null
                ZhuliSessionStore.updateBalance(ctx, b)
                // 盘快照只负责首屏：这里成功一次就刷新一次，不参与「要不要请求」的判断
                ServiceSnapshots.saveWater(ctx, session.userId, b)
            }
        }
    }

    fun reloadSaved() {
        savedDevices = ZhuliDeviceStore.load(ctx, session.userId)
        lastBill = ZhuliBillStore.load(ctx, session.userId)
    }

    fun reloadBills() {
        scope.launch {
            billsLoading = true
            billsError = null
            try {
                val (start, end) = zhuliBillRange(session.createdAt)
                bills = ZhuliApi.bills(session, start, end)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                billsError = e.message ?: "账单读取失败"
            } finally {
                billsLoading = false
            }
        }
    }

    fun rememberBill(bill: ZhuliBill, deviceName: String) {
        if (!bill.finished) return
        val last = ZhuliLastBill(
            orderId = bill.orderId,
            deviceName = deviceName.ifBlank { "设备" },
            amount = bill.amount ?: "—",
            status = bill.status,
            finishedAt = System.currentTimeMillis(),
            userId = session.userId,
        )
        ZhuliBillStore.save(ctx, last)
        lastBill = last
        reloadBills()
    }

    fun syncOnce() {
        scope.launch {
            try {
                when (val result = ZhuliWaterRepository.sync(ctx, session)) {
                    is ZhuliWaterRepository.Sync.Active -> active = result.order
                    is ZhuliWaterRepository.Sync.Finished -> {
                        bill = result.bill
                        rememberBill(result.bill, "")
                        active = null
                        loadBalance()
                    }
                    is ZhuliWaterRepository.Sync.Unknown -> error = result.message
                    ZhuliWaterRepository.Sync.None -> Unit
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: ZhuliException) {
                error = e.message
            } catch (e: Exception) {
                error = e.message ?: "刷新失败"
            }
        }
    }

    LaunchedEffect(session) {
        loadBalance()
        reloadSaved()
        reloadBills()
        try {
            when (val result = ZhuliWaterRepository.sync(ctx, session)) {
                is ZhuliWaterRepository.Sync.Active -> active = result.order
                is ZhuliWaterRepository.Sync.Finished -> {
                    bill = result.bill
                    rememberBill(result.bill, "")
                }
                is ZhuliWaterRepository.Sync.Unknown -> error = result.message
                ZhuliWaterRepository.Sync.None -> Unit
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: ZhuliException) {
            error = e.message
        } catch (e: Exception) {
            error = e.message ?: "读取订单失败"
        }
    }

    // 运行中每 3 秒对一次账单；结束后台轮询自然退出。
    LaunchedEffect(active?.orderId) {
        val orderId = active?.orderId ?: return@LaunchedEffect
        val deviceName = active?.deviceName.orEmpty()
        var running = true
        while (running) {
            delay(3_000)
            val result = try {
                ZhuliWaterRepository.sync(ctx, session)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ZhuliWaterRepository.Sync.Unknown(e.message ?: "刷新失败")
            }
            when (result) {
                is ZhuliWaterRepository.Sync.Active -> active = result.order
                is ZhuliWaterRepository.Sync.Finished -> {
                    bill = result.bill
                    rememberBill(result.bill, deviceName)
                    Toast.makeText(
                        ctx,
                        "本次消费 ¥${result.bill.amount ?: "—"}",
                        Toast.LENGTH_LONG,
                    ).show()
                    active = null
                    running = false
                    loadBalance()
                }
                is ZhuliWaterRepository.Sync.Unknown -> error = result.message
                ZhuliWaterRepository.Sync.None -> {
                    active = null
                    running = false
                }
            }
        }
    }

    LaunchedEffect(active?.startedAt) {
        val start = active?.startedAt ?: return@LaunchedEffect
        while (true) {
            elapsed = ((System.currentTimeMillis() - start) / 1000).coerceAtLeast(0)
            delay(1_000)
        }
    }

    fun queryDevice(target: String = input) {
        scope.launch {
            busy = true
            error = null
            prepared = null
            bill = null
            try {
                val p = ZhuliWaterRepository.prepare(session, target)
                prepared = p
                ZhuliDeviceStore.remember(ctx, session.userId, p.device)
                reloadSaved()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message ?: "设备查询失败"
            } finally {
                busy = false
            }
        }
    }

    fun startWater() {
        val p = prepared ?: return
        scope.launch {
            busy = true
            error = null
            confirm = false
            try {
                active = ZhuliWaterRepository.start(ctx, session, p)
                prepared = null
                elapsed = 0L
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message ?: "开始失败"
            } finally {
                busy = false
            }
        }
    }

    fun stopWater() {
        val a = active ?: return
        scope.launch {
            busy = true
            error = null
            try {
                val b = ZhuliWaterRepository.stop(ctx, session, a)
                if (b.finished) {
                    bill = b
                    rememberBill(b, a.deviceName)
                    Toast.makeText(ctx, "本次消费 ¥${b.amount ?: "—"}", Toast.LENGTH_LONG).show()
                    active = null
                    loadBalance()
                } else {
                    bill = null
                    active = a.copy(phase = "stopping")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message ?: "结束失败"
            } finally {
                busy = false
            }
        }
    }

    fun logout() {
        if (active != null) {
            error = "请先结束当前订单再退出"
            return
        }
        onLogout()
    }

    val scan = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val raw = result.data?.getStringExtra(QrScanActivity.EXTRA_SN_CODE)
            if (!raw.isNullOrBlank()) {
                input = raw
                if (autoQueryScan) queryDevice(raw)
            }
        }
        autoQueryScan = false
    }

    fun launchScan(autoQuery: Boolean) {
        autoQueryScan = autoQuery
        val intent = Intent(ctx, QrScanActivity::class.java)
            .putExtra(QrScanActivity.EXTRA_GENERIC, true)
        runCatching { scan.launch(intent) }
            .onFailure {
                autoQueryScan = false
                error = "无法打开扫码页"
            }
    }

    Column(Modifier.fillMaxSize()) {
        ScnuScreenHeader(
            title = "饮水",
            onBack = onBack,
            actions = {
                TextButton(onClick = { logout() }, enabled = !busy) { Text("退出") }
            },
        )
        // 同上：固定头下的滚动体用 weight(1f)，不能用 fillMaxSize。
        Column(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
        ) {
            ScnuGroup {
                Row(
                    Modifier.fillMaxWidth().padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("住理生活", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "已登录 ${session.mobile}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            "¥${balance ?: "—"}",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        balanceCachedAt?.let {
                            Text(
                                "缓存 " + android.text.format.DateFormat.format("HH:mm", it),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
            SavedDevicesCard(
                devices = savedDevices,
                busy = busy,
                onPick = { device ->
                    input = device.id
                    queryDevice(device.id)
                },
                onAdd = { showAddSheet = true },
            )

            lastBill?.let {
                Spacer(Modifier.height(12.dp))
                LastBillCard(it)
            }

            Spacer(Modifier.height(12.dp))
            BillsCard(
                bills = bills,
                loading = billsLoading,
                error = billsError,
                onRetry = { reloadBills() },
                onOpenAll = onOpenBills,
            )

            Spacer(Modifier.height(12.dp))
            when {
                active != null -> ActiveCard(
                    active = active!!,
                    elapsed = elapsed,
                    busy = busy,
                    onStop = { stopWater() },
                )

                bill?.takeIf { it.finished } != null -> BillCard(
                    bill = bill!!,
                    busy = busy,
                    onDone = { bill = null; input = "" },
                )

                prepared != null -> PreparedCard(
                    prepared = prepared!!,
                    busy = busy,
                    balance = balance,
                    onStart = { confirm = true },
                    onReset = {
                        prepared = null
                        showAddSheet = true
                    },
                )

                else -> StartHintCard()
            }

            error?.let {
                Spacer(Modifier.height(12.dp))
                ScnuNotice(text = it, tone = ScnuNoticeTone.Error)
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    if (showAddSheet) {
        AddDeviceSheet(
            input = input,
            onInput = { input = it },
            busy = busy,
            onDismiss = { showAddSheet = false },
            onQuery = { id ->
                showAddSheet = false
                queryDevice(id)
            },
            onScan = {
                showAddSheet = false
                launchScan(true)
            },
        )
    }

    if (confirm && prepared != null) {
        val p = prepared!!
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("确认开始出水？") },
            text = {
                Text(
                    "设备：${p.device.name.ifBlank { p.device.id }}\n" +
                        "余额：¥${balance ?: "—"}\n\n" +
                        "将按设备原费率计费，结束后以账单为准。",
                )
            },
            confirmButton = {
                TextButton(onClick = { startWater() }, enabled = !busy) { Text("确认开始") }
            },
            dismissButton = {
                TextButton(onClick = { confirm = false }) { Text("取消") }
            },
        )
    }
}

@Composable
private fun SavedDevicesCard(
    devices: List<ZhuliSavedDevice>,
    busy: Boolean,
    onPick: (ZhuliSavedDevice) -> Unit,
    onAdd: () -> Unit,
) {
    ScnuGroup {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "常用设备",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onAdd, enabled = !busy) {
                    Icon(Icons.Filled.Add, contentDescription = "添加设备")
                }
            }
            if (devices.isEmpty()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    "暂无设备",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                devices.forEachIndexed { index, device ->
                    if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable(enabled = !busy) { onPick(device) }
                            .padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                device.name.ifBlank { device.id },
                                style = MaterialTheme.typography.bodyLarge,
                            )
                            if (device.location.isNotBlank()) {
                                Text(
                                    device.location,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        Text(
                            "查询",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LastBillCard(bill: ZhuliLastBill) {
    ScnuGroup {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "本次消费",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    "¥${bill.amount}",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                "${bill.deviceName.ifBlank { "设备" }} · ${formatZhuliStamp(bill.finishedAt)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun BillsCard(
    bills: List<ZhuliBillItem>,
    loading: Boolean,
    error: String?,
    onRetry: () -> Unit,
    onOpenAll: () -> Unit,
) {
    ScnuGroup(modifier = Modifier.clickable { onOpenAll() }) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "消费账单",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                when {
                    loading -> Text(
                        "读取中…",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    error != null -> TextButton(onClick = onRetry) { Text("重试") }
                    else -> Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "全部账单",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Icon(
                            Icons.Filled.ChevronRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
            when {
                error != null -> {
                    Spacer(Modifier.height(6.dp))
                    ScnuNotice(text = error, tone = ScnuNoticeTone.Error)
                }
                bills.isEmpty() && !loading -> {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "近 30 天暂无饮水消费",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                else -> bills.take(3).forEachIndexed { index, item ->
                    if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                item.deviceName.ifBlank { item.typeLabel },
                                style = MaterialTheme.typography.bodyLarge,
                            )
                            Text(
                                item.createAt.ifBlank { item.typeLabel },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Text(
                            "-¥${item.amount}",
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StartHintCard() {
    ScnuGroup {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Text("开始饮水", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(6.dp))
            Text(
                "点「常用设备」右上角的 +，输入设备号或扫码添加。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddDeviceSheet(
    input: String,
    onInput: (String) -> Unit,
    busy: Boolean,
    onDismiss: () -> Unit,
    onQuery: (String) -> Unit,
    onScan: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = { if (!busy) onDismiss() },
        sheetState = sheetState,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .imePadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
        ) {
            Text("添加饮水设备", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(6.dp))
            Text(
                "输入设备号，或扫描设备上的二维码；只支持联网水控。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(14.dp))
            ScnuTextField(
                value = input,
                onValueChange = onInput,
                label = "设备号",
                enabled = !busy,
            )
            Spacer(Modifier.height(12.dp))
            ScnuPrimaryButton(
                text = if (busy) "查询中…" else "查询并添加",
                onClick = { onQuery(input) },
                modifier = Modifier.fillMaxWidth(),
                enabled = !busy && input.isNotBlank(),
            )
            Spacer(Modifier.height(8.dp))
            ScnuPrimaryButton(
                text = "扫描二维码",
                onClick = onScan,
                modifier = Modifier.fillMaxWidth(),
                enabled = !busy,
                variant = ScnuButtonVariant.Secondary,
            )
        }
    }
}

@Composable
private fun PreparedCard(
    prepared: ZhuliPrepared,
    busy: Boolean,
    balance: String?,
    onStart: () -> Unit,
    onReset: () -> Unit,
) {
    ScnuGroup {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Text(
                prepared.device.name.ifBlank { "设备" },
                style = MaterialTheme.typography.titleMedium,
            )
            if (prepared.device.location.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    prepared.device.location,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                "设备号 ${prepared.device.id} · 联网方式 ${prepared.netType}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(14.dp))
            ScnuPrimaryButton(
                text = if (busy) "处理中…" else "开始出水",
                onClick = onStart,
                modifier = Modifier.fillMaxWidth(),
                enabled = !busy,
            )
            TextButton(onClick = onReset, enabled = !busy) { Text("重新查询") }
            Text(
                "余额 ¥${balance ?: "—"}；确认后会按设备费率计费。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ActiveCard(
    active: ZhuliActive,
    elapsed: Long,
    busy: Boolean,
    onStop: () -> Unit,
) {
    ScnuGroup {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Text(
                if (active.phase == "stopping") "正在结束…" else "正在出水",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                active.deviceName.ifBlank { "设备" },
                style = MaterialTheme.typography.bodyLarge,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                "已用 ${formatElapsed(elapsed)}" +
                    (active.amount?.let { " · 约 ¥$it" } ?: ""),
                style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(Modifier.height(14.dp))
            ScnuPrimaryButton(
                text = "结束出水",
                onClick = onStop,
                modifier = Modifier.fillMaxWidth(),
                enabled = !busy,
                variant = ScnuButtonVariant.Destructive,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                "结束后以平台账单为准；结果未知时请刷新，不要重复开始。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun BillCard(bill: ZhuliBill, busy: Boolean, onDone: () -> Unit) {
    ScnuGroup {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Text("本次饮水", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(6.dp))
            Text(
                "¥${bill.amount ?: "—"}",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                "订单已结束（${bill.status}）",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(14.dp))
            ScnuPrimaryButton(
                text = "完成",
                onClick = onDone,
                modifier = Modifier.fillMaxWidth(),
                enabled = !busy,
            )
        }
    }
}

private fun formatElapsed(seconds: Long): String {
    val m = seconds / 60
    val s = seconds % 60
    return String.format(Locale.ROOT, "%02d:%02d", m, s)
}
