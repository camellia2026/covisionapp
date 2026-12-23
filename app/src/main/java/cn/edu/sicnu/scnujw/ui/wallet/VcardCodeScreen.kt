package cn.edu.sicnu.scnujw.ui.wallet

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.view.WindowManager
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.navigation.NavController
import cn.edu.sicnu.scnujw.core.wsl.WslSessionStore
import cn.edu.sicnu.scnujw.core.wsl.vcard.EpayApi
import cn.edu.sicnu.scnujw.core.wsl.vcard.EpayCode
import cn.edu.sicnu.scnujw.ui.common.RETRY
import cn.edu.sicnu.scnujw.ui.common.ScnuPage
import cn.edu.sicnu.scnujw.ui.common.ScnuStateView
import cn.edu.sicnu.scnujw.ui.common.ScnuTopBarAction
import cn.edu.sicnu.scnujw.ui.common.scnuTopInset
import cn.edu.sicnu.scnujw.ui.theme.ScnuGeometry
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpace
import cn.edu.sicnu.scnujw.ui.theme.ScnuType
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.Locale

/** 与官方页一致：码每 10 秒换一张。 */
private const val REFRESH_INTERVAL_MS = 10_000L

/** 生成图按 800px 画，显示时再缩；足够扫码，也不至于占太多内存。 */
private const val QR_SIZE = 800

/**
 * 付款码（route `wallet/code`）。
 *
 * 进入即走 epay 全链路换取二维码，10 秒刷新一次；退后台、离开页面立刻清空内存里的码与图，
 * 并给 Activity 窗口加 `FLAG_SECURE`（防截屏 / 最近任务缩略图）。
 * 失败时只显示错误与重试，绝不回退到上一张码。
 */
@Composable
fun VcardCodeScreen(nav: NavController) {
    val ctx = LocalContext.current
    val activity = remember(ctx) { ctx.findActivity() }
    val lifecycleOwner = LocalLifecycleOwner.current

    var active by remember {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }
    var code by remember { mutableStateOf<EpayCode?>(null) }
    var qr by remember { mutableStateOf<Bitmap?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }
    var needsBind by remember { mutableStateOf(false) }
    var reloadKey by remember { mutableIntStateOf(0) }

    fun clearCode() {
        code = null
        qr = null
    }

    // 支付凭据页面：禁止截屏，也不进最近任务缩略图；离开页面立即撤掉
    DisposableEffect(activity) {
        activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose {
            clearCode()
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }

    // 退到后台立即清屏；回前台重新拉一张，不复用后台前的那张
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> active = true
                Lifecycle.Event.ON_PAUSE -> {
                    active = false
                    clearCode()
                }
                Lifecycle.Event.ON_STOP -> clearCode()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(active, reloadKey) {
        if (!active) return@LaunchedEffect
        while (true) {
            if (code == null && qr == null) loading = true
            error = null
            var ok = false
            try {
                val session = withContext(Dispatchers.IO) { WslSessionStore.load(ctx) }
                if (session == null) {
                    needsBind = true
                    clearCode()
                    error = null
                    loading = false
                    return@LaunchedEffect
                }
                needsBind = false
                val fresh = EpayApi.fetchEpayCode(session)
                val bitmap = fresh?.let {
                    withContext(Dispatchers.Default) { qrBitmap(it.qrcode, QR_SIZE) }
                }
                if (fresh != null && bitmap != null) {
                    code = fresh
                    qr = bitmap
                    ok = true
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // 失败走统一的错误态，不保留旧码
            }
            if (!ok) {
                clearCode()
                error = "网络不可用，连上后再试"
            }
            loading = false
            delay(REFRESH_INTERVAL_MS)
        }
    }

    ScnuPage(
        title = "付款码",
        wideMaxWidth = 520.dp,
        onBack = { nav.navigateUp() },
        actions = {
            if (!needsBind) {
                ScnuTopBarAction(
                    icon = Icons.Filled.Refresh,
                    contentDescription = "刷新",
                    onClick = { reloadKey++ },
                    enabled = !loading,
                )
            }
        },
    ) { padding ->
        Box(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = ScnuGeometry.PageMargin)
                .padding(top = scnuTopInset()),
            contentAlignment = Alignment.Center,
        ) {
            val shownCode = code
            val shownQr = qr
            when {
                needsBind -> ScnuStateView(
                    title = "未绑定微生活",
                    body = "绑定后出示付款码",
                    actionLabel = "去绑定",
                    onAction = { nav.navigate("wsl/bind") },
                )

                error != null -> ScnuStateView(
                    title = "付款码读取失败",
                    body = error,
                    isError = true,
                    actionLabel = RETRY,
                    onAction = { reloadKey++ },
                )

                shownCode == null || shownQr == null -> ScnuStateView(
                    title = "正在读取付款码",
                    loading = true,
                )

                else -> CodeContent(code = shownCode, qr = shownQr)
            }
        }
    }
}

@Composable
private fun CodeContent(code: EpayCode, qr: Bitmap) {
    Column(
        Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // 二维码必须压在白底上才扫得出来：深色主题下卡片也保持纯白
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = Color.White,
            shape = ScnuGeometry.CardShape,
        ) {
            Column(
                Modifier.padding(ScnuSpace.l),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Image(
                    bitmap = qr.asImageBitmap(),
                    contentDescription = "付款二维码",
                    modifier = Modifier.fillMaxWidth(0.78f).aspectRatio(1f),
                    contentScale = ContentScale.Fit,
                )
                Spacer(Modifier.height(ScnuSpace.m))
                Text(
                    text = String.format(Locale.US, "¥%.2f", code.amountFen / 100.0),
                    style = ScnuType.DataValue,
                    color = Color.Black,
                )
            }
        }
        Spacer(Modifier.height(ScnuSpace.m))
        Text(
            text = "每 10 秒自动刷新",
            style = ScnuType.Description,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private fun qrBitmap(text: String, size: Int): Bitmap? = runCatching {
    val hints = mapOf(
        EncodeHintType.CHARACTER_SET to "UTF-8",
        EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
        EncodeHintType.MARGIN to 1,
    )
    val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, hints)
    val pixels = IntArray(size * size)
    for (y in 0 until size) {
        val row = y * size
        for (x in 0 until size) {
            pixels[row + x] = if (matrix[x, y]) AndroidColor.BLACK else AndroidColor.WHITE
        }
    }
    Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
}.getOrNull()

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
