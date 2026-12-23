package cn.edu.sicnu.scnujw.ui.yishoufa

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import cn.edu.sicnu.scnujw.core.pickup.PickupStatusRepository
import cn.edu.sicnu.scnujw.core.yishoufa.SfParcel
import cn.edu.sicnu.scnujw.core.yishoufa.YishoufaException
import cn.edu.sicnu.scnujw.core.yishoufa.YishoufaProtocol
import cn.edu.sicnu.scnujw.core.yishoufa.YishoufaRepository
import cn.edu.sicnu.scnujw.core.yishoufa.YishoufaSession
import cn.edu.sicnu.scnujw.ui.common.ScnuNotice
import cn.edu.sicnu.scnujw.ui.common.ScnuNoticeTone
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.oned.Code128Writer
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 顺丰取件页签：MIMP 短信登录 → 本地身份码 + 校园待取件。
 *
 * 身份码不是「每 3 分钟请求一次」：登录时拿到 10 位静态段后，条码每秒按
 * `(Unix 秒 - 1640010000) + ACS + 静态段` 本地生成，**零网络调用**。
 * 只有待取件列表需要 Cookie；100111 时自动清会话回登录页。
 */
@Composable
fun YishoufaPanel(
    reloadTick: Int,
    onSessionChange: (YishoufaSession?) -> Unit,
    modifier: Modifier = Modifier,
    /**
     * 2.2.2：平台子页拆成「身份码 / 取件码」两个页签（2.2.6 起身份码在前且为默认），
     * 取件码那一页只要下面的待取列表。
     * 为 true 时不画身份码大卡（码本身仍在取件页的详情里逐票给出）。
     */
    listOnly: Boolean = false,
) {
    val ctx = LocalContext.current
    val repo = remember { YishoufaRepository(ctx) }
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current

    var session by remember { mutableStateOf(repo.session()) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var parcels by remember { mutableStateOf<List<SfParcel>>(emptyList()) }
    var loadingParcels by remember { mutableStateOf(false) }

    fun fail(message: String) {
        error = message
    }

    // 登录成功 / 刷新：拉一次待取件
    LaunchedEffect(reloadTick, session) {
        val current = session ?: return@LaunchedEffect
        loadingParcels = true
        runCatching { repo.refreshParcels(current) }
            .onSuccess {
                parcels = it
                PickupStatusRepository.recordSf(true, it.size)
                error = null
            }
            .onFailure { e ->
                parcels = emptyList()
                if (e is YishoufaException && e.needLogin) {
                    if (current.staticSeg.length == 10) {
                        // 身份码静态段永久有效，待取件会话失效不该把出码一起废掉。
                        fail("待取件登录已失效，身份码仍可用；点「重新登录」可更新")
                    } else {
                        repo.logout()
                        session = null
                        onSessionChange(null)
                        PickupStatusRepository.clearSf()
                        fail("登录已失效，请重新登录")
                    }
                } else {
                    fail(e.message ?: "待取件加载失败")
                }
            }
        loadingParcels = false
    }

    fun loginWithCookie(cookie: String) {
        busy = true
        error = null
        scope.launch {
            runCatching { repo.loginWithCookie(cookie) }
                .onSuccess { logged ->
                    session = logged
                    onSessionChange(logged)
                    if (logged.staticSeg.length != 10) {
                        fail("登录成功，但身份码获取失败，请点「重新获取身份码」")
                    } else {
                        Toast.makeText(ctx, "登录成功", Toast.LENGTH_SHORT).show()
                    }
                }
                .onFailure { fail(it.message ?: "登录失败") }
            busy = false
        }
    }

    fun retryIdentity() {
        val current = session ?: return
        busy = true
        error = null
        scope.launch {
            runCatching { repo.refreshIdentity(current) }
                .onSuccess {
                    session = it
                    onSessionChange(it)
                }
                .onFailure { fail(it.message ?: "身份码获取失败") }
            busy = false
        }
    }

    val loginLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val cookie = result.data?.getStringExtra(SfLoginActivity.EXTRA_COOKIE)
            if (!cookie.isNullOrBlank()) loginWithCookie(cookie)
        }
    }

    val currentSession = session

    Column(
        modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        error?.let { ScnuNotice(text = it, tone = ScnuNoticeTone.Error) }

        if (currentSession == null) {
            LoginCard(
                busy = busy,
                onOpenLogin = {
                    loginLauncher.launch(Intent(ctx, SfLoginActivity::class.java))
                },
            )
        } else {
            if (!listOnly) {
                IdentityCard(
                    session = currentSession,
                    busy = busy,
                    onRetry = ::retryIdentity,
                )
            }
            ParcelsCard(
                parcels = parcels,
                loading = loadingParcels,
                onCopy = { code ->
                    clipboard.setText(AnnotatedString(code))
                    Toast.makeText(ctx, "已复制取件码", Toast.LENGTH_SHORT).show()
                },
            )
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Spacer(Modifier.weight(1f))
                TextButton(onClick = {
                    loginLauncher.launch(Intent(ctx, SfLoginActivity::class.java))
                }) { Text("重新登录") }
                TextButton(onClick = {
                    repo.logout()
                    session = null
                    onSessionChange(null)
                    parcels = emptyList()
                    PickupStatusRepository.clearSf()
                    error = null
                }) { Text("退出登录") }
            }
        }
    }
}

@Composable
private fun LoginCard(
    busy: Boolean,
    onOpenLogin: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = MaterialTheme.shapes.large,
    ) {
        Column(Modifier.padding(18.dp)) {
            Text("顺丰驿收发 · 登录", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(6.dp))
            Text(
                "使用顺丰官方手机号登录页完成滑块与短信验证；登录后身份码在本机生成，不依赖微信。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(18.dp))
            Button(
                onClick = onOpenLogin,
                modifier = Modifier.fillMaxWidth().height(52.dp),
                enabled = !busy,
            ) {
                Text(if (busy) "处理中…" else "打开顺丰登录页")
            }
        }
    }
}

@Composable
private fun IdentityCard(
    session: YishoufaSession,
    busy: Boolean,
    onRetry: () -> Unit,
) {
    var nowSec by remember { mutableLongStateOf(System.currentTimeMillis() / 1000) }
    LaunchedEffect(Unit) {
        while (true) {
            nowSec = System.currentTimeMillis() / 1000
            delay(1_000)
        }
    }
    val code = if (session.staticSeg.length == 10) {
        YishoufaProtocol.buildIdentityCode(nowSec, session.staticSeg)
    } else {
        null
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = MaterialTheme.shapes.large,
    ) {
        Column(Modifier.padding(18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("顺丰身份码", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                Text(
                    session.mobile.takeIf { it.isNotBlank() }
                        ?.let(YishoufaProtocol::maskMobile)
                        ?: "顺丰账号",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(14.dp))
            if (code == null) {
                Text(
                    "尚未取得身份码静态段",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
                Spacer(Modifier.height(8.dp))
                TextButton(onClick = onRetry, enabled = !busy) { Text("重新获取身份码") }
            } else {
                val barcode = remember(code) { code128Bitmap(code) }
                if (barcode != null) {
                    Image(
                        bitmap = barcode.asImageBitmap(),
                        contentDescription = "顺丰身份码条码",
                        modifier = Modifier.fillMaxWidth().height(112.dp),
                        contentScale = ContentScale.Fit,
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    code,
                    style = MaterialTheme.typography.titleMedium.copy(fontFamily = FontFamily.Monospace),
                )
            }
        }
    }
}

@Composable
private fun ParcelsCard(
    parcels: List<SfParcel>,
    loading: Boolean,
    onCopy: (String) -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = MaterialTheme.shapes.large,
    ) {
        Column(Modifier.padding(18.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("待取包裹", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                Text(
                    if (loading) "刷新中…" else if (parcels.isEmpty()) "暂无" else "${parcels.size} 件",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(10.dp))
            if (parcels.isEmpty()) {
                Text(
                    if (loading) "正在查询…" else "暂无待取包裹",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                parcels.forEachIndexed { index, parcel ->
                    if (index > 0) HorizontalDivider(Modifier.padding(vertical = 10.dp))
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .then(
                                if (parcel.pickUpCode.isNullOrBlank()) Modifier
                                else Modifier.clickable { onCopy(parcel.pickUpCode) },
                            ),
                    ) {
                        Text(parcel.displayStore, style = MaterialTheme.typography.bodyMedium)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            parcel.pickUpCode?.takeIf { it.isNotBlank() } ?: "取件码待更新",
                            style = MaterialTheme.typography.headlineSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        val contacts = listOfNotNull(
                            parcel.originateContacts?.let { "寄 ${YishoufaProtocol.maskContacts(it)}" },
                            parcel.destinationContacts?.let { "收 ${YishoufaProtocol.maskContacts(it)}" },
                        ).joinToString(" · ")
                        if (contacts.isNotBlank()) {
                            Spacer(Modifier.height(2.dp))
                            Text(
                                contacts,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun code128Bitmap(code: String): Bitmap? = runCatching {
    val hints = mapOf(EncodeHintType.MARGIN to 10)
    val matrix = Code128Writer().encode(code, BarcodeFormat.CODE_128, 900, 260, hints)
    val width = matrix.width
    val height = matrix.height
    val pixels = IntArray(width * height)
    for (y in 0 until height) {
        val offset = y * width
        for (x in 0 until width) {
            pixels[offset + x] = if (matrix[x, y]) Color.BLACK else Color.WHITE
        }
    }
    Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
        setPixels(pixels, 0, width, 0, 0, width, height)
    }
}.getOrNull()


