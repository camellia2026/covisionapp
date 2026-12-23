package cn.edu.sicnu.scnujw.ui.update

import cn.edu.sicnu.scnujw.core.update.UpdateIgnoreStore
import cn.edu.sicnu.scnujw.core.update.UpdatePrompts
import androidx.compose.ui.Alignment
import androidx.compose.foundation.clickable
import android.app.Activity
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import cn.edu.sicnu.scnujw.core.jw.ScoreCache
import cn.edu.sicnu.scnujw.core.stats.StatsReporter
import cn.edu.sicnu.scnujw.core.telemetry.ConnectivityFlush
import cn.edu.sicnu.scnujw.core.update.AppNotice
import cn.edu.sicnu.scnujw.core.update.ManualFallback
import cn.edu.sicnu.scnujw.core.update.UpdateDownloader
import cn.edu.sicnu.scnujw.core.update.NoticeManager
import cn.edu.sicnu.scnujw.core.update.ReleaseNotes
import cn.edu.sicnu.scnujw.core.update.UpdateInfo
import cn.edu.sicnu.scnujw.core.update.UpdateManager
import cn.edu.sicnu.scnujw.core.update.UpdateTelemetry
import cn.edu.sicnu.scnujw.core.update.updateHint
import cn.edu.sicnu.scnujw.ui.common.FeedbackGroupPrompt
import cn.edu.sicnu.scnujw.ui.common.QqGroup
import cn.edu.sicnu.scnujw.ui.common.ScnuButtonVariant
import cn.edu.sicnu.scnujw.ui.common.ScnuDialog
import cn.edu.sicnu.scnujw.ui.common.ScnuPrimaryButton
import cn.edu.sicnu.scnujw.ui.theme.ScnuGeometry
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpace
import cn.edu.sicnu.scnujw.ui.theme.ScnuType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

/**
 * coui-ui 分支：升级日志读完后不自动拉起 QQ 群，避免测试分支打扰用户。
 * 手动入口仍保留在「我的 → 反馈群」。
 */
private const val AutoJoinFeedbackGroupAfterUpdate = false

/**
 * 更新网关：包在 `AppScaffold` 外面，弹窗因此能盖住任何页面（包括登录页）。
 *
 * 每次进程启动等 1.5s 后自动检查一次（LaunchedEffect(Unit) 只跑一次），
 * 升级后的首次启动先展示更新日志，确认/关闭后再补这次检查；
 * 不做跨启动的 24h 节流——当天第二次打开也能看到新版本；
 * **只对已登录设备检查**（`profile.json` 有学号即视为通过统一认证登录过；软门槛，
 * 服务器无法验证），未登录时直接跳过；登录成功后再补一次（见 AuthWebViewScreen）；
 * 检查失败静默（只有「我的 → 检查更新」手动触发时才提示原因）。
 *
 * 版本升级后先弹更新日志，必须滑到最下方才能关闭；
 * 本分支关闭后**不**自动打开反馈群（见 [AutoJoinFeedbackGroupAfterUpdate]）。
 */
@Composable
fun UpdateHost(content: @Composable () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    // 升级后的确认页：先展示更新日志；本分支关闭后不跳反馈群。
    var pendingNotes by remember { mutableStateOf<UpdateTelemetry.AppliedUpgrade?>(null) }
    // 服务端通知：更新检查结束后拉一次；有更新弹窗/升级日志时先让路。
    var notices by remember { mutableStateOf<List<AppNotice>>(emptyList()) }

    LaunchedEffect(Unit) {
        // 上次进程没发出去的更新埋点（断网/被杀）先补发，不阻塞更新检查
        UpdateTelemetry.flush(ctx)
        // 用本机缓存的学号前缀补报一次：换了新版本但当天没重新登录也能被统计到。
        // profileCode 要读 profile.json，放到 IO 线程，避免启动时主线程文件 IO。
        val prefix = withContext(Dispatchers.IO) {
            runCatching { ScoreCache.profileCode(ctx)?.take(4) }.getOrNull()
        }
        StatsReporter.onAppStart(ctx, prefix)
        // 版本升级后的首次启动：补报一次 applied（带旧/新版本），先展示更新日志。
        // 只在 versionCode 变大的那一轮触发；首次安装 / 同版本不展示。
        val upgrade = UpdateTelemetry.reportAppliedIfNeeded(ctx)
        // 首次安装保持「待登录后引导进群」；升级/老用户直接标记为已处理，永不自动打开。
        FeedbackGroupPrompt.markLaunch(ctx, upgraded = upgrade != null)
        if (upgrade != null) {
            delay(800)
            pendingNotes = upgrade
        } else {
            delay(1500)
            checkUpdateIfLoggedIn(ctx)
        }
        // 通知与更新互不阻塞：更新弹窗存在时只入队，等它关闭后再显示。
        notices = try {
            NoticeManager.loadUnread(ctx)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }
    }

    // 回到前台 / 网络恢复各补一次：ON_START 覆盖「息屏回来」，网络回调覆盖「断网恢复」。
    // 首次 ON_START 与上面的 LaunchedEffect(Unit) 重复，跳过；之后的 ON_START 才触发。
    // 两处都只派发队列 flush 与每日统计检查，重复触发由各自闸门去重。
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val connection = ConnectivityFlush.start(ctx)
        var firstStart = true
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_START) {
                if (firstStart) {
                    firstStart = false
                } else {
                    UpdateTelemetry.flush(ctx)
                    scope.launch(Dispatchers.IO) {
                        val prefix = runCatching { ScoreCache.profileCode(ctx)?.take(4) }.getOrNull()
                        StatsReporter.onAppStart(ctx, prefix)
                    }
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            connection.close()
        }
    }

    fun closeNotes() {
        if (pendingNotes == null) return
        pendingNotes = null
        scope.launch {
            // 先让确认页消失，再视分支策略决定是否打开 QQ / 检查更新，避免两个弹窗叠在一起。
            delay(300)
            if (AutoJoinFeedbackGroupAfterUpdate) {
                QqGroup.open(ctx, afterUpdate = true)
                delay(400)
            }
            checkUpdateIfLoggedIn(ctx)
        }
    }

    content()
    pendingNotes?.let { upgrade ->
        UpdateNotesDialog(
            upgrade = upgrade,
            onClose = { closeNotes() },
        )
    }

    // 更新弹窗 / 升级日志优先；它们关闭后，队列里的通知再逐条显示。
    val notice = notices.firstOrNull()
    if (notice != null && pendingNotes == null && UpdateCenter.state == null) {
        NoticeDialog(
            notice = notice,
            onClose = {
                NoticeManager.markSeen(ctx, notice.id)
                notices = notices.drop(1)
            },
            onAction = { url ->
                NoticeManager.markSeen(ctx, notice.id)
                notices = notices.drop(1)
                runCatching {
                    ctx.startActivity(
                        Intent(Intent.ACTION_VIEW, Uri.parse(url))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                }
            },
        )
    }
    UpdateCenter.state?.let { UpdateDialog(it) }
}

/**
 * 更新后的「更新日志」页：
 *  - 必须滑到最下方，关闭按钮才可用；返回键、点外部都不关闭，避免没读完就跳过；
 *  - 关闭后是否打开反馈群由 [AutoJoinFeedbackGroupAfterUpdate] 决定（本分支为 false）；
 *  - 正文来自内置 [ReleaseNotes]，不依赖更新服务器。
 */
@Composable
private fun UpdateNotesDialog(
    upgrade: UpdateTelemetry.AppliedUpgrade,
    onClose: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val notes = ReleaseNotes.current()
    val from = upgrade.fromVersionName.ifBlank { "上一版本" }
    val scroll = rememberScrollState()
    val threshold = with(LocalDensity.current) { 8.dp.roundToPx() }
    val readToBottom by remember {
        derivedStateOf {
            scroll.maxValue == 0 || scroll.value >= scroll.maxValue - threshold
        }
    }

    ScnuDialog(
        visible = true,
        // 没读完不允许关闭：返回键、点外部都走空回调
        onDismissRequest = { },
        title = "更新日志",
        message = "已从 $from 更新到 ${upgrade.toVersionName}（${upgrade.toVersionCode}）",
        confirmText = "关闭",
        onConfirm = onClose,
        confirmEnabled = readToBottom,
        content = {
            Text(
                if (AutoJoinFeedbackGroupAfterUpdate) {
                    "请阅读至最下方；关闭后将打开反馈群。"
                } else {
                    "请阅读至最下方。"
                },
                style = ScnuType.Description,
                color = cs.onSurfaceVariant,
            )
            Spacer(Modifier.height(ScnuSpace.xs))
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp)
                    .verticalScroll(scroll),
                verticalArrangement = Arrangement.spacedBy(ScnuSpace.s),
            ) {
                if (notes.intro.isNotBlank()) {
                    Text(
                        notes.intro,
                        style = ScnuType.Body,
                        color = cs.onSurface,
                    )
                }

                notes.sections.forEach { section ->
                    Column(verticalArrangement = Arrangement.spacedBy(ScnuSpace.xxs)) {
                        Text(
                            section.title,
                            style = ScnuType.RowTitle,
                            color = cs.primary,
                        )
                        section.items.forEach { line ->
                            Row {
                                Text(
                                    "·",
                                    style = ScnuType.Description,
                                    color = cs.onSurfaceVariant,
                                )
                                Spacer(Modifier.width(ScnuSpace.xs))
                                Text(
                                    line,
                                    style = ScnuType.Body,
                                    color = cs.onSurface,
                                )
                            }
                        }
                    }
                }

                // 邀请放在正文末尾：用户滑到这里时，下方就是唯一的关闭按钮
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(ScnuGeometry.InnerShape)
                        .background(cs.primaryContainer)
                        .padding(ScnuSpace.s),
                    verticalArrangement = Arrangement.spacedBy(ScnuSpace.xxs),
                ) {
                    Text(
                        "邀请你加入测试反馈群",
                        style = ScnuType.RowTitle,
                        color = cs.primary,
                    )
                    Text(
                        notes.invitation,
                        style = ScnuType.RowSummary,
                        color = cs.onSurface,
                    )
                }
            }
        },
    )
}

/**
 * 服务端通知弹窗：标题 + 正文 + 「知道了」；可选一个 https 动作链接。
 * 不响应返回键/点外部，必须点按钮才算读过（已读 ID 存本机）。
 */
@Composable
private fun NoticeDialog(
    notice: AppNotice,
    onClose: () -> Unit,
    onAction: (String) -> Unit,
) {
    val actionUrl = notice.actionUrl
    ScnuDialog(
        visible = true,
        onDismissRequest = { /* 必须点「知道了」 */ },
        title = notice.title,
        message = notice.body,
        confirmText = "知道了",
        onConfirm = onClose,
        dismissText = if (actionUrl != null) notice.actionLabel ?: "打开链接" else null,
        onDismiss = if (actionUrl != null) ({ onAction(actionUrl) }) else null,
    )
}

/** 只对已登录设备检查更新；升级确认页关闭后再补这一次检查，避免两个弹窗叠加。 */
private suspend fun checkUpdateIfLoggedIn(ctx: android.content.Context) {
    // 方案 2（2026-10-29）：profile.json 在登录成功时写入，登出不清（设备仍算"登录过"）；
    // 未登录启动不请求清单，登录成功后再补一次（见 AuthWebViewScreen）。
    // 2.2.4：管理员本地测试模式也允许自动检查更新。
    //
    // 以前这里直接 return，于是管理员测试版（校内常见状态：没登录教务，用本地模式跑界面）
    // 永远拉不到新包，只能靠手动装。更新清单请求不带身份，跳过它没有任何安全收益。
    // 「未配置清单地址」的构建由 UpdateManager.check 自己返回 Disabled，不会发请求。
    // 2.2.13：**不再要求先登录教务**。
    //
    // 原来这里看 `ScoreCache.profileCode`（教务登录），未登录直接 return。
    // 但强制更新的拦截必须发生在能登录之前 —— 否则用户卡在一个服务端已经不兼容的
    // 旧版本里，连登录都做不了，更没法更新。
    //
    // 更新请求本来就不带任何教务凭据（独立无 CookieJar 的客户端，见 UPDATE.md §4），
    // 跳过它没有任何安全收益。
    UpdateCenter.checkNow(ctx)
}

@Composable
private fun UpdateDialog(st: UpdateUiState) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val cs = MaterialTheme.colorScheme

    // 从「允许安装未知应用」设置页返回：授权成功就接着装，失败就保持当前阶段
    val settingsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) {
        val file = UpdateCenter.state?.pendingFile
        if (file != null && UpdateManager.canInstallPackages(ctx)) {
            install(ctx, file, st.force, st.info.versionName)
        }
    }

    fun startDownload() {
        val info = st.info
        UpdateCenter.update {
            it.copy(phase = UpdatePhase.Downloading, progress = 0f, message = null)
        }
        // 2.2.15：下载挂在**进程级**的 UpdateDownloader 上，不绑这个弹窗的协程作用域。
        //
        // 原来用的是 `scope`（= UpdateDialog 的 rememberCoroutineScope），弹窗一关
        // 协程就被取消 —— 用户点「下载」后切到别的页面 / 后台，进度条看着还在，
        // 实际连接已经断了。现在关闭弹窗、切页面、退到后台都继续下，回来接着看。
        UpdateDownloader.start(
            ctx = ctx,
            info = info,
            onProgress = { p -> UpdateCenter.update { it.copy(progress = p) } },
            onDone = { file ->
                UpdateCenter.update { it.copy(pendingFile = file) }
                UpdateDownloader.notifyReady(ctx, info.versionName)
                // 回到主线程再碰 UI / 调系统安装器
                Handler(Looper.getMainLooper()).post {
                    if (UpdateManager.canInstallPackages(ctx)) {
                        install(ctx, file, st.force, info.versionName)
                    } else {
                        UpdateCenter.update { it.copy(phase = UpdatePhase.NeedPermission) }
                    }
                }
            },
            onError = { msg ->
                Handler(Looper.getMainLooper()).post {
                    UpdateCenter.update {
                        it.copy(phase = UpdatePhase.Failed, message = msg)
                    }
                }
            },
        )
    }

    // 强制更新：没有「稍后」；返回键 / 点外部 / 次按钮都退出应用（§7.11）
    val dismissible = !st.force
    val primaryText = when (st.phase) {
        UpdatePhase.Offer -> "下载并安装"
        UpdatePhase.Downloading -> "下载中"
        UpdatePhase.NeedPermission -> "去允许"
        UpdatePhase.Installing -> "重新安装"
        UpdatePhase.Failed -> if (st.pendingFile != null) "重新安装" else "重试下载"
    }
    val primaryEnabled = when (st.phase) {
        UpdatePhase.Downloading -> false
        UpdatePhase.Installing -> st.pendingFile != null
        else -> true
    }

    ScnuDialog(
        visible = true,
        onDismissRequest = { if (dismissible) UpdateCenter.dismiss() else exitApplication(ctx) },
        title = "应用更新",
        message = null,
        confirmText = primaryText,
        onConfirm = {
            when (st.phase) {
                UpdatePhase.Offer -> startDownload()
                // 已有通过校验的安装包时直接再次调起安装，不再重复下载
                UpdatePhase.Failed -> {
                    val file = st.pendingFile
                    if (file != null) install(ctx, file, st.force, st.info.versionName)
                    else startDownload()
                }
                UpdatePhase.NeedPermission -> runCatching {
                    settingsLauncher.launch(
                        Intent(
                            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                            Uri.parse("package:${ctx.packageName}"),
                        ),
                    )
                }.onFailure { UpdateManager.openInstallPermissionSettings(ctx) }
                UpdatePhase.Installing -> st.pendingFile?.let { f ->
                    install(ctx, f, st.force, st.info.versionName)
                }
                UpdatePhase.Downloading -> Unit
            }
        },
        confirmEnabled = primaryEnabled,
        dismissText = if (dismissible) "稍后" else "退出应用",
        onDismiss = { if (dismissible) UpdateCenter.dismiss() else exitApplication(ctx) },
        content = {
            // 2.2.13：Offer 阶段用商业应用常见的「版本对照卡」，
            // 下载中/安装中/失败三个阶段仍用一行元信息（那时用户只关心进度）。
            if (st.phase == UpdatePhase.Offer) {
                VersionCompare(st)
            } else {
                Text(
                    versionLine(st),
                    style = ScnuType.Description,
                    color = cs.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(ScnuSpace.s))

            when (st.phase) {
                UpdatePhase.Offer -> {
                    // 提示语：强制与普通两套口径（见 UpdatePrompts）
                    Text(
                        if (st.force) UpdatePrompts.requiredLine() else UpdatePrompts.lineFor(st.info.versionCode),
                        style = ScnuType.Body,
                        color = cs.onSurface,
                    )
                    Spacer(Modifier.height(ScnuSpace.xs))
                    val notes = st.info.notes.take(12)
                    if (notes.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(ScnuSpace.xxs)) {
                            notes.forEach { line ->
                                Row {
                                    Text(
                                        "·",
                                        style = ScnuType.Description,
                                        color = cs.onSurfaceVariant,
                                    )
                                    Spacer(Modifier.width(ScnuSpace.xs))
                                    Text(
                                        line,
                                        style = ScnuType.RowSummary,
                                        color = cs.onSurface,
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(ScnuSpace.s))
                    }
                    ManualDownloadLinks(
                        info = st.info,
                        label = "服务器更新不可用时，也可以手动下载：",
                    )
                    Text(
                        "下载完成后需手动确认安装。",
                        style = ScnuType.Description,
                        color = cs.onSurfaceVariant,
                    )
                    // 「忽略该版本」只给非强制更新 —— 强制时用户根本没得选，
                    // 画一个点了没用的东西是最差的体验
                    if (!st.force) {
                        Spacer(Modifier.height(ScnuSpace.s))
                        Text(
                            "忽略该版本，并且近期不再提示",
                            style = ScnuType.Caption,
                            color = cs.onSurfaceVariant,
                            modifier = Modifier
                                .clip(ScnuGeometry.CapsuleShape)
                                .clickable {
                                    UpdateIgnoreStore.ignore(ctx, st.info.versionCode)
                                    UpdateCenter.dismiss()
                                }
                                .padding(vertical = ScnuSpace.xxs),
                        )
                    }
                }

                UpdatePhase.Downloading -> {
                    Text(
                        "${(st.progress * 100).toInt()}%",
                        style = ScnuType.DataMetric,
                        color = cs.onSurface,
                    )
                    Spacer(Modifier.height(ScnuSpace.xs))
                    CapsuleProgress(st.progress)
                    Spacer(Modifier.height(ScnuSpace.xs))
                    if (!st.force) {
                        Text(
                            "下载在后台继续，可以先去忙别的。",
                            style = ScnuType.Description,
                            color = cs.onSurfaceVariant,
                        )
                    }
                }

                UpdatePhase.NeedPermission -> Text(
                    "打开「允许安装应用」后返回，会自动继续。",
                    style = ScnuType.Body,
                    color = cs.onSurfaceVariant,
                )

                UpdatePhase.Installing -> Text(
                    "没有看到安装提示时，点「重新安装」再试一次。",
                    style = ScnuType.Body,
                    color = cs.onSurfaceVariant,
                )

                UpdatePhase.Failed -> {
                    Text(
                        st.message ?: "请稍后重试。",
                        style = ScnuType.Body,
                        color = cs.error,
                    )
                    if (st.pendingFile != null) {
                        Text(
                            "安装包已就绪，点「重新安装」直接安装。",
                            style = ScnuType.Description,
                            color = cs.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.height(ScnuSpace.s))
                    ManualDownloadLinks(
                        info = st.info,
                        label = "自动更新打不开时，可在浏览器手动下载：",
                    )
                }
            }
        },
    )
}

/** 下载进度：胶囊条 + 无数字；百分比由同屏的 `DataMetric` 承担。 */
@Composable
private fun CapsuleProgress(progress: Float) {
    val cs = MaterialTheme.colorScheme
    val fraction = progress.coerceIn(0f, 1f)
    Box(
        Modifier
            .fillMaxWidth()
            .height(8.dp)
            .clip(ScnuGeometry.CapsuleShape)
            .background(cs.surfaceVariant),
    ) {
        Box(
            Modifier
                .fillMaxWidth(fraction)
                .height(8.dp)
                .clip(ScnuGeometry.CapsuleShape)
                .background(cs.primary),
        )
    }
}

/** 版本行：当前 → 新版 · 体积；`A · B · C` 只在更新弹窗元信息行允许（§5 标点例外）。 */
/**
 * 版本对照卡（2.2.13）。
 *
 * 商业应用的更新弹窗几乎都长这样：左标签右版本、中间一个向下的箭头。
 * 比一行「当前 2.2.13 → 2.2.14」好在两点：
 *  1. 用户能一眼看出**跨度**（2.2.13 → 2.3.0 与 → 2.2.14 感觉完全不同）；
 *  2. 版本号对齐成一列，不用在长句里找数字。
 */
@Composable
private fun VersionCompare(st: UpdateUiState) {
    val cs = MaterialTheme.colorScheme
    val size = sizeText(st.info.sizeBytes)
    Column(verticalArrangement = Arrangement.spacedBy(ScnuSpace.xxs)) {
        CompareRow(label = "当前版本", value = "v${UpdateManager.localVersionName()}")
        Row(
            Modifier.fillMaxWidth().padding(start = 60.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "↓",
                style = ScnuType.Body,
                color = cs.primary,
            )
        }
        CompareRow(
            label = "最新版本",
            value = buildString {
                append("v${st.info.versionName}")
                if (size != null) append(" · $size")
            },
            emphasize = true,
        )
    }
}

@Composable
private fun CompareRow(label: String, value: String, emphasize: Boolean = false) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            style = ScnuType.Description,
            color = cs.onSurfaceVariant,
            modifier = Modifier.width(60.dp),
        )
        Text(
            value,
            style = if (emphasize) ScnuType.RowTitle else ScnuType.RowSummary,
            color = if (emphasize) cs.primary else cs.onSurface,
        )
    }
}

private fun versionLine(st: UpdateUiState): String {
    val size = sizeText(st.info.sizeBytes)
    return buildString {
        append("当前 ${UpdateManager.localVersionName()}（${UpdateManager.localVersionCode()}）")
        append(" → ${st.info.versionName}（${st.info.versionCode}）")
        if (size != null) append(" · $size")
    }
}

/**
 * 人工下载入口。
 *
 * **只画清单 `manual` 真的下发了的那几个**：
 *  - 一个都没配置 → 整段不渲染（return early），界面上不会出现一行点不动的按钮；
 *  - 配了哪个画哪个，文字用我们自己写的名字（不读清单里的自定义文案）；
 *  - 只在浏览器打开，不自动下载。
 *
 * 2.2.22：网盘（蓝奏云/夸克）与 Gitee 三个入口删除，换成 **GitHub Release**。
 * 旧版一直在弹窗里画「蓝奏云提取码：…」，而那两个网盘从上游搬过来时就已经失效。
 * 现在只剩两个真正能点开的地方：通用下载页与 GitHub。
 * 服务端换下载地址时只改清单，不用发新版客户端。
 */
@Composable
private fun ManualDownloadLinks(info: UpdateInfo, label: String) {
    val ctx = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val manual = info.manual

    // 只认清单下发的 https 地址；客户端已无任何内置兜底地址（见 ManualFallback）。
    val entries = buildList {
        manual?.page?.let { add("下载页" to it) }
        manual?.github?.let { add("GitHub 下载" to it) }
    }
    if (entries.isEmpty()) return

    Text(
        label,
        style = ScnuType.Description,
        color = cs.onSurfaceVariant,
    )
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(ScnuSpace.xs),
        verticalArrangement = Arrangement.spacedBy(ScnuSpace.xs),
    ) {
        entries.forEach { (title, url) ->
            ScnuPrimaryButton(
                text = title,
                onClick = { ManualFallback.open(ctx, url) },
                variant = ScnuButtonVariant.Text,
            )
        }
    }
}

/**
 * 强制更新下用户选择不更新：结束当前任务，退出应用。
 *
 * 用 `finishAffinity()` 而不是杀进程：任务栈整体关闭，系统按正常退后台处理，
 * 不会留下一个「看起来崩溃」的残留进程。
 */
private fun exitApplication(ctx: Context) {
    ctx.findActivity()?.finishAffinity()
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

private fun install(
    ctx: android.content.Context,
    file: File,
    force: Boolean,
    targetVersion: String,
) {
    UpdateTelemetry.report(ctx, "install_launch", targetVersion)
    runCatching { UpdateManager.install(ctx, file) }
        .onSuccess {
            if (force) {
                // 强制更新：保留弹窗，用户取消系统安装后还能再点「重新安装」
                UpdateCenter.update { it.copy(phase = UpdatePhase.Installing) }
            } else {
                UpdateCenter.dismiss()
            }
        }
        .onFailure {
            UpdateCenter.update {
                it.copy(phase = UpdatePhase.Failed, message = "无法打开系统安装界面")
            }
        }
}

private fun sizeText(bytes: Long): String? = when {
    bytes <= 0L -> null
    bytes >= 1024L * 1024L -> String.format(Locale.US, "%.1f MB", bytes / 1024f / 1024f)
    else -> "${(bytes / 1024L).coerceAtLeast(1L)} KB"
}
