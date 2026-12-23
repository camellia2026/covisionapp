package cn.edu.sicnu.scnujw.ui.diag

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import com.itos.coui.scroll.couiVerticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.navigation.NavController
import androidx.compose.ui.unit.dp
import cn.edu.sicnu.scnujw.core.diag.Diag
import cn.edu.sicnu.scnujw.core.diag.DiagReport
import cn.edu.sicnu.scnujw.core.diag.InteractionLog
import cn.edu.sicnu.scnujw.core.stats.StatsEndpoints
import cn.edu.sicnu.scnujw.core.telemetry.EndpointHealth
import cn.edu.sicnu.scnujw.core.telemetry.PendingQueue
import cn.edu.sicnu.scnujw.ui.common.CANCEL
import cn.edu.sicnu.scnujw.ui.common.ScnuButtonVariant
import cn.edu.sicnu.scnujw.ui.common.ScnuCouiSwitch
import cn.edu.sicnu.scnujw.ui.common.ScnuDialog
import cn.edu.sicnu.scnujw.ui.common.ScnuDivider
import cn.edu.sicnu.scnujw.ui.common.ScnuGroup
import cn.edu.sicnu.scnujw.ui.common.ScnuPage
import cn.edu.sicnu.scnujw.ui.common.ScnuPrimaryButton
import cn.edu.sicnu.scnujw.ui.common.ScnuRow
import cn.edu.sicnu.scnujw.ui.common.ScnuTextField
import cn.edu.sicnu.scnujw.ui.common.scnuTopInset
import cn.edu.sicnu.scnujw.ui.theme.ScnuGeometry
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpace
import cn.edu.sicnu.scnujw.ui.theme.ScnuType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 诊断日志页：抓取开关、已捕获体积、导出。
 *
 * 版式（设计文档 §7.11）：两个 Group——「记录」开关、「日志」统计与动作；
 * 页面只展示条数与体积，不展示日志正文——sid/ticket 等凭据由 `Diag.sanitize`
 * 在写入与导出时替换，界面侧不提供任何原文入口。
 *
 * 开关与统计的默认值：
 *  - 页面响应抓取 **默认关**（开启后只写本机私有目录、写入/导出双重脱敏、不联网，用户可随时关）；
 *  - 使用统计不占界面：每设备每天最多自动上报一次（只传学号前 4 位 + 匿名设备号 + 当前版本），见 [StatsReporter]。
 *    本页只在「日志」分组下展示一行**只读**的上报队列状态（长度 / 最近成功或失败 / 当前端点），
 *    不提供统计开关或设置入口——关闭方式仍然只有构建期不配置 `STATS_ENDPOINT`。
 */
@Composable
fun DiagScreen(nav: NavController) {
    val ctx = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    var capture by remember { mutableStateOf(Diag.isEnabled(ctx)) }
    // stats() 要读文件数行数：不能在组合期算（主线程 IO），进页面时在 IO 线程取一次
    var stats by remember { mutableStateOf(Diag.Stats(0, 0, Diag.isEnabled(ctx), 0)) }
    // 上报队列同样只读；不随组合期变化，进页面时取一次
    var telemetry by remember { mutableStateOf(TelemetryStatus()) }
    // 2.2.4：交互日志（导航与关键操作，Markdown 文档形式）单独一份，开关也独立。
    var interaction by remember { mutableStateOf(InteractionLog.isEnabled(ctx)) }
    var interactionStats by remember { mutableStateOf(InteractionLog.Stats(0, 0, false, 0)) }
    LaunchedEffect(Unit) {
        interactionStats = withContext(Dispatchers.IO) { InteractionLog.stats(ctx) }
        val loaded = withContext(Dispatchers.IO) {
            val queue = PendingQueue.stats(ctx)
            // 只展示当前构建仍然配置着的端点：配置换过之后，prefs 里可能还留着旧 base
            val bases = StatsEndpoints.bases()
            val preferred = EndpointHealth.preferred(ctx)?.takeIf { it in bases }
            Diag.stats(ctx) to TelemetryStatus(
                size = queue.size,
                lastSuccessAt = queue.lastSuccessAt,
                lastErrorAt = queue.lastErrorAt,
                endpoint = preferred ?: bases.firstOrNull(),
            )
        }
        stats = loaded.first
        telemetry = loaded.second
    }
    var confirmCapture by remember { mutableStateOf(false) }
    var working by remember { mutableStateOf(false) }
    var reportOpen by remember { mutableStateOf(false) }
    var reportText by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain"),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        working = true
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    ctx.contentResolver.openOutputStream(uri)?.use { Diag.export(ctx, it) }
                }.isSuccess
            }
            working = false
            Toast.makeText(
                ctx,
                if (ok) "已导出" else "导出失败，请换个位置再试",
                Toast.LENGTH_SHORT,
            ).show()
        }
    }

    val exportInteractionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/markdown"),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        working = true
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    InteractionLog.drain()
                    ctx.contentResolver.openOutputStream(uri)?.use { InteractionLog.export(ctx, it) }
                }.isSuccess
            }
            working = false
            Toast.makeText(
                ctx,
                if (ok) "已导出" else "导出失败，请换个位置再试",
                Toast.LENGTH_SHORT,
            ).show()
        }
    }

    ScnuPage(
        title = "诊断日志",
        wideMaxWidth = 900.dp,
        onBack = { nav.popBackStack() },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .couiVerticalScroll(rememberScrollState())
                .padding(horizontal = ScnuGeometry.PageMargin)
                // 顶栏是浮层：栏高并进滚动内容上内边距，滚动时内容从栏下穿过。
                .padding(top = scnuTopInset() + ScnuSpace.xs, bottom = ScnuSpace.xl),
            verticalArrangement = Arrangement.spacedBy(ScnuSpace.l),
        ) {
            // 分组 1：抓取开关。默认关；从关切回开时二次确认。
            ScnuGroup(title = "记录") {
                ScnuRow(
                    title = "记录页面响应",
                    summary = "只存本机，导出时脱敏",
                    trailing = {
                        ScnuCouiSwitch(
                            checked = capture,
                            onCheckedChange = { on ->
                                // 默认就是开的，所以「首次进入」不需要确认；只有从关切回开时再问一次
                                if (on && !capture) {
                                    confirmCapture = true
                                } else {
                                    capture = on
                                    Diag.setEnabled(ctx, on)
                                }
                            },
                        )
                    },
                )
            }

            // 分组 2（2.2.4）：交互日志。与上面的抓取是两件事 ——
            // 抓包管「页面长什么样」，交互管「用户点了什么」；文件、开关、导出都各自独立。
            ScnuGroup(title = "交互日志") {
                ScnuRow(
                    title = "记录操作与节点",
                    summary = "只记页面与操作标识，不记输入内容",
                    trailing = {
                        ScnuCouiSwitch(
                            checked = interaction,
                            onCheckedChange = { on ->
                                interaction = on
                                InteractionLog.setEnabled(ctx, on)
                                if (on) InteractionLog.note("interaction log enabled")
                                scope.launch {
                                    interactionStats = withContext(Dispatchers.IO) {
                                        InteractionLog.stats(ctx)
                                    }
                                }
                            },
                        )
                    },
                )
                Column(
                    Modifier.padding(
                        start = ScnuGeometry.CardInset,
                        end = ScnuGeometry.CardInset,
                        top = ScnuSpace.s,
                        bottom = ScnuSpace.s,
                    ),
                    verticalArrangement = Arrangement.spacedBy(ScnuSpace.xxs),
                ) {
                    Text(
                        "内置文档 · interaction.md",
                        style = ScnuType.Caption,
                        color = cs.onSurfaceVariant,
                    )
                    Text(
                        "${interactionStats.entries} 条 · " +
                            InteractionLog.sizeLabel(interactionStats.bytes),
                        style = ScnuType.DataInline,
                        color = cs.onSurface,
                    )
                    if (interactionStats.lastAt > 0) {
                        Text(
                            "最近一条 " + SimpleDateFormat("MM-dd HH:mm", Locale.US)
                                .format(Date(interactionStats.lastAt)),
                            style = ScnuType.Description,
                            color = cs.onSurfaceVariant,
                        )
                    }
                }
                ScnuDivider()
                FlowRow(
                    modifier = Modifier.padding(
                        start = ScnuGeometry.CardInset,
                        end = ScnuGeometry.CardInset,
                        top = ScnuSpace.s,
                        bottom = ScnuSpace.m,
                    ),
                    horizontalArrangement = Arrangement.spacedBy(ScnuSpace.xs),
                    verticalArrangement = Arrangement.spacedBy(ScnuSpace.xs),
                ) {
                    ScnuPrimaryButton(
                        text = if (working) "导出中…" else "导出为文档",
                        onClick = {
                            val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date())
                            exportInteractionLauncher.launch("afp-interaction-$stamp.md")
                        },
                        enabled = !working && interactionStats.entries > 0,
                        variant = ScnuButtonVariant.Secondary,
                    )
                    ScnuPrimaryButton(
                        text = "清空",
                        onClick = {
                            scope.launch {
                                withContext(Dispatchers.IO) { InteractionLog.clear(ctx) }
                                interactionStats = withContext(Dispatchers.IO) {
                                    InteractionLog.stats(ctx)
                                }
                            }
                        },
                        enabled = interactionStats.entries > 0,
                        variant = ScnuButtonVariant.Text,
                    )
                }
            }

            // 分组 3：体积与动作。发送诊断只在配置了服务端时出现。
            ScnuGroup(title = "日志") {
                Column(
                    Modifier.padding(
                        start = ScnuGeometry.CardInset,
                        end = ScnuGeometry.CardInset,
                        top = ScnuSpace.m,
                    ),
                    verticalArrangement = Arrangement.spacedBy(ScnuSpace.xxs),
                ) {
                    Text(
                        "已记录",
                        style = ScnuType.Caption,
                        color = cs.onSurfaceVariant,
                    )
                    Text(
                        "${stats.entries} 条 · ${stats.bytes / 1024} KB",
                        style = ScnuType.DataInline,
                        color = cs.onSurface,
                    )
                    if (stats.lastAt > 0) {
                        Text(
                            "最近一条 " + SimpleDateFormat("MM-dd HH:mm", Locale.US)
                                .format(Date(stats.lastAt)),
                            style = ScnuType.Description,
                            color = cs.onSurfaceVariant,
                        )
                    }
                }
                ScnuDivider()
                FlowRow(
                    modifier = Modifier.padding(
                        start = ScnuGeometry.CardInset,
                        end = ScnuGeometry.CardInset,
                        top = ScnuSpace.s,
                        bottom = ScnuSpace.m,
                    ),
                    horizontalArrangement = Arrangement.spacedBy(ScnuSpace.xs),
                    verticalArrangement = Arrangement.spacedBy(ScnuSpace.xs),
                ) {
                    if (DiagReport.isConfigured()) {
                        ScnuPrimaryButton(
                            text = if (sending) "发送中…" else "发送诊断",
                            onClick = { reportOpen = true },
                            enabled = !sending && stats.entries > 0,
                        )
                    }
                    ScnuPrimaryButton(
                        text = if (working) "导出中…" else "导出日志",
                        onClick = {
                            val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date())
                            exportLauncher.launch("covision-diag-$stamp.txt")
                        },
                        enabled = !working && stats.entries > 0,
                        variant = ScnuButtonVariant.Secondary,
                    )
                    ScnuPrimaryButton(
                        text = "清空",
                        onClick = {
                            scope.launch {
                                withContext(Dispatchers.IO) { Diag.clear(ctx) }
                                stats = withContext(Dispatchers.IO) { Diag.stats(ctx) }
                            }
                        },
                        enabled = stats.entries > 0,
                        variant = ScnuButtonVariant.Text,
                    )
                }
                // 只读状态：队列长度 / 最近成功或失败 / 当前端点。没有开关，也不提供统计设置入口。
                ScnuDivider()
                Column(
                    Modifier.padding(
                        start = ScnuGeometry.CardInset,
                        end = ScnuGeometry.CardInset,
                        top = ScnuSpace.m,
                        bottom = ScnuSpace.m,
                    ),
                    verticalArrangement = Arrangement.spacedBy(ScnuSpace.xxs),
                ) {
                    Text(
                        "上报队列",
                        style = ScnuType.Caption,
                        color = cs.onSurfaceVariant,
                    )
                    Text(
                        if (telemetry.size == 0) "无待发记录" else "${telemetry.size} 条待发送",
                        style = ScnuType.RowTitle,
                        color = cs.onSurface,
                    )
                    Text(
                        telemetryLine(telemetry),
                        style = ScnuType.Description,
                        color = cs.onSurfaceVariant,
                    )
                    Text(
                        "端点 " + endpointLabel(telemetry.endpoint),
                        style = ScnuType.Description,
                        color = cs.onSurfaceVariant,
                    )
                }
            }

            // 隐私边界 ≤2 行。脱敏细则以 PRIVACY.md 与 Diag 的实现为准，不在此铺清单。
            Text(
                "只写本机，不联网；导出时自动脱敏。分享前请确认内容。",
                style = ScnuType.Description,
                color = cs.onSurfaceVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = ScnuSpace.xxs),
            )
        }
    }

    // 只在从「关」切回「开」时出现
    ScnuDialog(
        visible = confirmCapture,
        onDismissRequest = { confirmCapture = false },
        title = "重新开始记录？",
        message = "只存本机，导出时脱敏。",
        confirmText = "开启",
        onConfirm = {
            confirmCapture = false
            capture = true
            Diag.setEnabled(ctx, true)
        },
        dismissText = CANCEL,
    )

    ScnuDialog(
        visible = reportOpen,
        onDismissRequest = { if (!sending) reportOpen = false },
        title = "发送诊断",
        message = null,
        confirmText = if (sending) "发送中…" else "发送",
        onConfirm = {
            if (!sending) {
                sending = true
                scope.launch {
                    val err = withContext(Dispatchers.IO) { DiagReport.send(ctx, reportText) }
                    sending = false
                    if (err == null) {
                        reportOpen = false
                        reportText = ""
                    }
                    Toast.makeText(ctx, err ?: "已发送，感谢反馈", Toast.LENGTH_SHORT).show()
                }
            }
        },
        confirmEnabled = !sending,
        dismissText = CANCEL,
        dismissEnabled = !sending,
        content = {
            Text(
                "上传最近记录和问题说明。",
                style = ScnuType.Description,
                color = cs.onSurfaceVariant,
            )
            Spacer(Modifier.height(ScnuSpace.s))
            ScnuTextField(
                value = reportText,
                onValueChange = { reportText = it.take(2000) },
                label = "问题描述（可选）",
                modifier = Modifier.fillMaxWidth(),
                placeholder = "例如：点开成绩页提示读取失败",
                enabled = !sending,
                singleLine = false,
                minLines = 4,
            )
        },
    )
}

/** 诊断页只读展示的上报队列快照；页面上不提供任何开关。 */
private data class TelemetryStatus(
    val size: Int = 0,
    val lastSuccessAt: Long = 0L,
    val lastErrorAt: Long = 0L,
    val endpoint: String? = null,
)

/** 最近成功/失败只显示时间，失败原因（端点、HTTP 状态）留在 Diag 日志里，不铺到界面。 */
private fun telemetryLine(status: TelemetryStatus): String {
    val fmt = SimpleDateFormat("MM-dd HH:mm", Locale.US)
    return when {
        status.lastErrorAt > status.lastSuccessAt ->
            "最近失败 " + fmt.format(Date(status.lastErrorAt))
        status.lastSuccessAt > 0L ->
            "最近成功 " + fmt.format(Date(status.lastSuccessAt))
        else -> "尚无发送记录"
    }
}

/** 端点只显示 host，避免把长 URL / query 塞进一行；未配置时明确写「未配置」。 */
private fun endpointLabel(base: String?): String {
    if (base.isNullOrBlank()) return "未配置"
    val host = runCatching { java.net.URI(base).host.orEmpty() }.getOrNull().orEmpty()
    return (host.ifBlank { base }).take(24)
}
