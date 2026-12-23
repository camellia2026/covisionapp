package cn.edu.sicnu.scnujw.ui.wsl

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import com.itos.coui.scroll.couiVerticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.navigation.NavController
import cn.edu.sicnu.scnujw.core.wsl.WslSession
import cn.edu.sicnu.scnujw.core.wsl.WslSessionStore
import cn.edu.sicnu.scnujw.core.wsl.auth.WslBindBus
import cn.edu.sicnu.scnujw.core.wsl.auth.WslBindService
import cn.edu.sicnu.scnujw.core.wsl.auth.WslLocalNetworkAccess
import cn.edu.sicnu.scnujw.core.wsl.auth.WslOAuth
import cn.edu.sicnu.scnujw.ui.common.ScnuButtonVariant
import cn.edu.sicnu.scnujw.ui.common.ScnuDataCard
import cn.edu.sicnu.scnujw.ui.common.ScnuNotice
import cn.edu.sicnu.scnujw.ui.common.ScnuNoticeTone
import cn.edu.sicnu.scnujw.ui.common.ScnuPage
import cn.edu.sicnu.scnujw.ui.common.scnuTopInset
import cn.edu.sicnu.scnujw.ui.common.ScnuPrimaryButton
import cn.edu.sicnu.scnujw.ui.common.ScnuSectionTitle
import cn.edu.sicnu.scnujw.ui.common.ScnuStateView
import cn.edu.sicnu.scnujw.ui.common.ScnuTextField
import cn.edu.sicnu.scnujw.ui.theme.ScnuGeometry
import cn.edu.sicnu.scnujw.ui.theme.ScnuInk
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpace
import cn.edu.sicnu.scnujw.ui.theme.ScnuType
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 川师微生活 · 微信授权绑定页。
 *
 * 真正的收码/换码/落盘在 [WslBindService]（前台服务）里；页面只负责展示二维码、
 * 分享链接和手动兜底。用户去微信授权时页面可能已经不在，服务仍能收到 code 并完成绑定。
 *
 * 流程不缩短：二维码 / 分享到微信 / 复制链接 / 重新生成 / 手动粘贴授权码都保留；
 * 视觉按表单原型：授权说明 → 二维码卡 → 兜底动作 → 手动粘贴。
 */
@Composable
fun WslBindScreen(nav: NavController) {
    val ctx = LocalContext.current
    val clipboard = ctx.getSystemService(ClipboardManager::class.java)
    val busState by WslBindBus.state.collectAsState()

    var manual by remember { mutableStateOf("") }
    var manualError by remember { mutableStateOf<String?>(null) }

    /*
     * 只有 App targetSdk >= 37 且系统 Android 17+ 才需要 ACCESS_LOCAL_NETWORK：
     * target < 37 在 Android 17 有 INTERNET 隐式授权，Android 16 本地网络默认开放。
     * 旧实现对 SDK_INT >= 36 无条件申请，Android 16 上该权限不可授予，会被判成拒绝，
     * 回调地址因此错误地退回 127.0.0.1（微信打不开）。口径统一由 WslLocalNetworkAccess 判定。
     * 通知权限只影响结果通知是否显示，不阻塞服务。
     */
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        // 允许或拒绝都要启动服务：拒绝本地网络时服务退回 127.0.0.1，手动粘贴仍可完成绑定。
        WslBindService.start(ctx)
    }
    LaunchedEffect(Unit) {
        val needed = buildList {
            if (WslLocalNetworkAccess.shouldRequest(ctx)) {
                add(Manifest.permission.ACCESS_LOCAL_NETWORK)
            }
            if (Build.VERSION.SDK_INT >= 33 &&
                ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        if (needed.isEmpty()) {
            WslBindService.start(ctx)
        } else {
            permissionLauncher.launch(needed.toTypedArray())
        }
    }

    val exit: () -> Unit = {
        WslBindService.stop(ctx)
        WslBindBus.reset()
        nav.navigateUp()
    }
    BackHandler { exit() }

    val qr by produceState<Bitmap?>(initialValue = null, busState.authUrl) {
        value = busState.authUrl?.let { withContext(Dispatchers.Default) { qrBitmap(it, 720) } }
    }

    ScnuPage(
        title = "绑定微生活",
        subtitle = "微信授权",
        onBack = exit,
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(top = scnuTopInset())) {
            when (busState.phase) {
                WslBindBus.Phase.Idle,
                WslBindBus.Phase.Preparing -> CenteredState {
                    ScnuStateView(
                        title = "正在准备授权",
                        body = "正在启动本机回调。",
                        loading = true,
                    )
                }

                WslBindBus.Phase.Exchanging -> CenteredState {
                    ScnuStateView(
                        title = "正在校验授权",
                        body = "正在换取微生活身份。",
                        loading = true,
                    )
                }

                WslBindBus.Phase.Success -> CenteredState {
                    BindSuccess(
                        nav = nav,
                        session = busState.session ?: WslSessionStore.load(ctx),
                        onRebind = { WslBindService.start(ctx, forceNew = true) },
                    )
                }

                WslBindBus.Phase.Waiting -> WaitingContent(
                    authUrl = busState.authUrl,
                    qr = qr,
                    notice = busState.notice,
                    error = manualError ?: busState.error,
                    manual = manual,
                    onManualChange = {
                        manual = it
                        manualError = null
                    },
                    onCopy = {
                        busState.authUrl?.let { url ->
                            clipboard?.setPrimaryClip(ClipData.newPlainText("川师微生活授权链接", url))
                            manualError = "链接已复制，去微信里发给自己再点开。"
                        }
                    },
                    onShare = {
                        busState.authUrl?.let { url ->
                            val send = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, url)
                            }
                            runCatching {
                                ctx.startActivity(Intent.createChooser(send, "发送授权链接到微信"))
                            }.onFailure { manualError = "没有找到可分享的应用" }
                        }
                    },
                    onManualSubmit = {
                        manualError = null
                        val code = WslOAuth.extractCode(manual)
                        if (code == null) {
                            manualError = "没有识别到授权码，请粘贴完整链接。"
                        } else {
                            // 服务线程立即换码；和后台回调走同一条路径，不依赖页面协程。
                            WslBindService.submitCode(ctx, code)
                        }
                    },
                    onRestart = {
                        manualError = null
                        WslBindService.start(ctx, forceNew = true)
                    },
                )

                WslBindBus.Phase.Failed -> CenteredState {
                    ScnuStateView(
                        title = "绑定未完成",
                        body = busState.error ?: "重新获取二维码后再试。",
                        isError = true,
                        actionLabel = "重新生成",
                        onAction = {
                            manualError = null
                            WslBindService.start(ctx, forceNew = true)
                        },
                        secondaryLabel = "返回",
                        onSecondaryAction = { nav.navigateUp() },
                    )
                }
            }
        }
    }
}

@Composable
private fun CenteredState(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { content() }
}

@Composable
private fun WaitingContent(
    authUrl: String?,
    qr: Bitmap?,
    notice: String?,
    error: String?,
    manual: String,
    onManualChange: (String) -> Unit,
    onCopy: () -> Unit,
    onShare: () -> Unit,
    onManualSubmit: () -> Unit,
    onRestart: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Column(
        Modifier
            .fillMaxSize()
            .couiVerticalScroll(rememberScrollState())
            .padding(horizontal = ScnuGeometry.PageMargin)
            .padding(top = ScnuSpace.xs, bottom = ScnuSpace.xl),
    ) {
        ScnuNotice(text = notice, tone = ScnuNoticeTone.Info)
        if (!notice.isNullOrBlank()) Spacer(Modifier.height(ScnuSpace.xs))
        val noticeTone = if (error?.contains("已复制") == true) {
            ScnuNoticeTone.Info
        } else {
            ScnuNoticeTone.Error
        }
        ScnuNotice(text = error, tone = noticeTone)
        if (!error.isNullOrBlank()) Spacer(Modifier.height(ScnuSpace.s))

        Text(
            "用微信授权一次，身份保存在本机。",
            style = ScnuType.RowSummary,
            color = cs.onSurfaceVariant,
        )
        Spacer(Modifier.height(ScnuSpace.xxs))
        Text(
            "同一部手机：分享微信后点开链接授权。\n有第二台设备：用微信扫码。",
            style = ScnuType.Body,
            color = cs.onSurface,
        )

        Spacer(Modifier.height(ScnuSpace.l))
        ScnuSectionTitle("微信授权")
        Spacer(Modifier.height(ScnuSpace.xs))
        ScnuDataCard {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                when {
                    qr != null -> Image(
                        bitmap = qr.asImageBitmap(),
                        contentDescription = "微信授权二维码",
                        modifier = Modifier
                            .size(240.dp)
                            .background(MaterialTheme.colorScheme.surface)
                            .padding(10.dp),
                    )

                    authUrl == null -> CircularProgressIndicator(
                        modifier = Modifier.size(28.dp),
                        strokeWidth = 2.dp,
                        color = cs.primary,
                    )

                    else -> Text(
                        "二维码生成失败，改用下方分享或复制。",
                        style = ScnuType.RowSummary,
                        color = cs.error,
                    )
                }
            }
        }
        Spacer(Modifier.height(ScnuSpace.s))
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(ScnuSpace.xs),
        ) {
            ScnuPrimaryButton(
                text = "分享微信",
                onClick = onShare,
                variant = ScnuButtonVariant.Secondary,
                modifier = Modifier.weight(1f),
            )
            ScnuPrimaryButton(
                text = "复制链接",
                onClick = onCopy,
                variant = ScnuButtonVariant.Secondary,
                modifier = Modifier.weight(1f),
            )
        }
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            ScnuPrimaryButton(
                text = "重新生成",
                onClick = onRestart,
                variant = ScnuButtonVariant.Text,
            )
        }

        Spacer(Modifier.height(ScnuSpace.l))
        ScnuSectionTitle("手动粘贴")
        Spacer(Modifier.height(ScnuSpace.xs))
        Text(
            "授权后没跳回，把回跳链接粘到这里。",
            style = ScnuType.RowSummary,
            color = cs.onSurfaceVariant,
        )
        Spacer(Modifier.height(ScnuSpace.s))
        ScnuTextField(
            value = manual,
            onValueChange = onManualChange,
            label = "回跳链接或 code",
            singleLine = false,
            minLines = 2,
        )
        Spacer(Modifier.height(ScnuSpace.m))
        ScnuPrimaryButton(
            text = "完成绑定",
            onClick = onManualSubmit,
            enabled = manual.isNotBlank(),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun BindSuccess(nav: NavController, session: WslSession?, onRebind: () -> Unit) {
    val name = session?.realName()?.trim().orEmpty()
    val status = session?.status() ?: 0
    val body = buildString {
        if (name.isNotEmpty()) append("已绑定：").append(name).append("\n")
        else append("微信身份已保存到本机。\n")
        append(statusHint(status))
    }
    ScnuStateView(
        title = "绑定成功",
        body = body,
        actionLabel = "回大厅",
        onAction = {
            // 未绑定时大厅可能已被 popUpTo 换掉（栈里只剩 wsl/bind）。
            // 能回到同栈的大厅就回；回不去则新建一条大厅入口。
            if (!nav.popBackStack("wsl", inclusive = false)) {
                nav.navigate("wsl") {
                    popUpTo("wsl/bind") { inclusive = true }
                    launchSingleTop = true
                }
            }
        },
        secondaryLabel = "重新绑定",
        onSecondaryAction = onRebind,
    )
}

private fun statusHint(status: Int): String = when (status) {
    3 -> "微信身份已可用。"
    1 -> "学校实名认证未完成。"
    2 -> "学校认证待审核。"
    4 -> "学校认证未通过。"
    else -> "认证状态未知。"
}

private fun qrBitmap(text: String, size: Int): Bitmap? = runCatching {
    val hints = mapOf(
        EncodeHintType.CHARACTER_SET to "UTF-8",
        EncodeHintType.MARGIN to 1,
    )
    val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, hints)
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    for (y in 0 until size) {
        for (x in 0 until size) {
            bitmap.setPixel(
                x,
                y,
                if (matrix[x, y]) AndroidColor.BLACK else AndroidColor.WHITE,
            )
        }
    }
    bitmap
}.getOrNull()
