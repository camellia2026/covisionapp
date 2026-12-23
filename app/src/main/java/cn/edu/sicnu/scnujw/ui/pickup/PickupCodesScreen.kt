package cn.edu.sicnu.scnujw.ui.pickup

import android.content.Context
import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import cn.edu.sicnu.scnujw.core.pickup.LocalCodes
import cn.edu.sicnu.scnujw.core.pickup.ParcelItem
import cn.edu.sicnu.scnujw.core.pickup.PickupCodes
import cn.edu.sicnu.scnujw.core.pickup.PickupNotifyListener
import cn.edu.sicnu.scnujw.core.pickup.PickupNotifySettings
import cn.edu.sicnu.scnujw.core.pickup.PickupParcelCache
import cn.edu.sicnu.scnujw.core.yishoufa.YishoufaRepository
import cn.edu.sicnu.scnujw.ui.common.AdminGate
import cn.edu.sicnu.scnujw.ui.common.ScnuButtonVariant
import cn.edu.sicnu.scnujw.ui.common.ScnuDialog
import cn.edu.sicnu.scnujw.ui.common.ScnuOption
import cn.edu.sicnu.scnujw.ui.common.ScnuOptionDialog
import cn.edu.sicnu.scnujw.ui.common.ScnuPage
import cn.edu.sicnu.scnujw.ui.common.ScnuPrimaryButton
import cn.edu.sicnu.scnujw.ui.common.ScnuRow
import cn.edu.sicnu.scnujw.ui.common.ScnuSectionTitle
import cn.edu.sicnu.scnujw.ui.common.ScnuTextField
import cn.edu.sicnu.scnujw.ui.common.ScnuTopBarAction
import cn.edu.sicnu.scnujw.ui.common.scnuTopInset
import cn.edu.sicnu.scnujw.ui.theme.ScnuGeometry
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpace
import cn.edu.sicnu.scnujw.ui.theme.ScnuType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext


/**
 * 「取件码」汇总页（route `pickup_codes`，2.2.5）。
 *
 * 只做一件事：把 App 已经读到的取件码集中成一列气泡，站在驿站门口不用逐家点进去。
 *
 * 三条刻意的边界：
 *  1. 进页不联网。第一次打开大概率是空的 —— 那是事实，页脚会如实写「京东 2 件尚未读取取件码」，
 *     不拿旧码充数、也不去猜。想拉新的就点右上角刷新。
 *  2. 刷新能做的有限：顺丰走已有 MIMP 只读接口（便宜）；京东 / 淘宝的码埋在官方页 DOM 里，
 *     汇总页自己没有渲染宿主，只能提示「先去平台页读一次」。这条限制写在界面上，不假装刷新过。
 *  3. 拼多多 / 抖音商城 / 得物永远读不到码（官方只给 App 深链），所以提供手动录入兜底。
 */
@Composable
fun PickupCodesScreen(nav: NavController) {
    val ctx = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()

    // 管理员判定算一次就够（它会读设备号，debug 包里可能触发 Keystore）
    val toolsAdmin = remember(ctx) { AdminGate.visible(ctx) }
    var cached by remember { mutableStateOf(loadCached(ctx)) }
    var manual by remember { mutableStateOf(LocalCodes.loadAll(ctx)) }
    val result = remember(cached, manual) { PickupCodes.build(cached, manual) }

    var refreshing by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf("") }
    var errors by remember { mutableStateOf<Map<String, String>>(emptyMap()) }

    var copyToast by remember { mutableStateOf<String?>(null) }
    var notifyGranted by remember { mutableStateOf(PickupNotifyListener.isEnabled(ctx)) }
    var notifyCfg by remember { mutableStateOf(PickupNotifySettings.load(ctx)) }
    var addOpen by remember { mutableStateOf(false) }
    var addPlatform by remember { mutableStateOf("jd") }
    var addCode by remember { mutableStateOf("") }
    var addPlace by remember { mutableStateOf("") }
    var platformPick by remember { mutableStateOf(false) }
    var clearConfirm by remember { mutableStateOf(false) }

    LaunchedEffect(copyToast) {
        copyToast?.let {
            clipboard.setText(AnnotatedString(it))
            copyToast = null
        }
    }

    fun refreshAll() {
        if (refreshing) return
        refreshing = true
        errors = emptyMap()
        // 京东 / 淘宝：码在官方页 DOM 里，汇总页无法自己解析（需要一套渲染宿主）。
        // 这两家只能靠用户进平台页读过一次 —— 这里如实说明，不假装刷新过。
        if (PickupParcelCache.load(ctx, "jd") == null) {
            errors = errors + ("jd" to "还没有在京东页读过运单")
        }
        if (PickupParcelCache.load(ctx, "cainiao") == null) {
            errors = errors + ("cainiao" to "还没有在淘宝页读过待取列表")
        }
        scope.launch {
            progress = "正在读取顺丰…"
            runCatching {
                val repo = YishoufaRepository(ctx)
                val session = repo.session()
                if (session == null) {
                    errors = errors + ("sf" to "未登录顺丰")
                    return@runCatching
                }
                val parcels = withContext(Dispatchers.IO) { repo.refreshParcels(session) }
                if (parcels.isEmpty()) {
                    errors = errors + ("sf" to "当前没有待取件")
                } else {
                    val pending = parcels.map {
                        ParcelItem(
                            company = "顺丰速运",
                            code = it.pickUpCode.orEmpty(),
                            station = it.displayStore,
                            shelf = "",
                            raw = "",
                            arrival = it.waitingPickType.orEmpty(),
                        )
                    }
                    val old = PickupParcelCache.load(ctx, "sf")
                    PickupParcelCache.save(ctx, "sf", pending, old?.picked.orEmpty())
                    cached = loadCached(ctx)
                }
            }.onFailure { errors = errors + ("sf" to shortError(it)) }
            progress = ""
            refreshing = false
        }
    }

    ScnuPage(
        title = "取件码",
        largeTitle = false,
        onBack = { nav.navigateUp() },
        actions = {
            ScnuTopBarAction(
                icon = Icons.Filled.Refresh,
                contentDescription = "刷新",
                onClick = { if (!refreshing) refreshAll() },
            )
        },
    ) { padding ->
        LazyColumn(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(top = scnuTopInset()),
            contentPadding = PaddingValues(
                start = ScnuGeometry.PageMargin,
                end = ScnuGeometry.PageMargin,
                top = ScnuSpace.s,
                bottom = ScnuSpace.xl,
            ),
            verticalArrangement = Arrangement.spacedBy(ScnuSpace.s),
        ) {
            // 通知使用权：没授权时给一张说明卡。系统级开关只能在设置里打开，App 只能跳过去。
            if (!notifyGranted) {
                item("notify-permission") {
                    NotifyPermissionCard(
                        onOpenSettings = {
                            runCatching {
                                ctx.startActivity(
                                    android.content.Intent(
                                        android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS,
                                    ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
                                )
                            }
                        },
                        onRecheck = { notifyGranted = PickupNotifyListener.isEnabled(ctx) },
                    )
                }
            }

            if (refreshing || progress.isNotBlank()) {
                item("progress") {
                    Text(
                        progress.ifBlank { "正在刷新…" },
                        style = ScnuType.Description,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // 2.2.21：「消息集成」面板在这一页也放一份 —— 排查取件码的人要
            // 「一边看码、一边看通知到没到」，跳页会丢掉列表位置。
            // 第一版把它埋在码列表**下面**，用户实测「根本看不到」；现在提到码列表**上面**，
            // 且是独立卡片容器（`ScnuDataCard`），不再套在分组里。
            if (toolsAdmin) {
                item("notify-feed-panel") {
                    NotifyFeedPanel(nav = nav)
                }
            }

            if (result.lines.isEmpty()) {
                item("empty") { EmptyCodes() }
            } else {
                item("title") {
                    ScnuSectionTitle(
                        title = "待取 ${result.lines.size} 件",
                        count = if (result.freshestAt > 0) {
                            "缓存 ${clockOf(result.freshestAt)}"
                        } else {
                            null
                        },
                    )
                }
                items(result.lines, key = { it.key }) { line ->
                    CodeBubble(
                        line = line,
                        onCopy = { copyToast = line.code },
                        onDelete = if (line.local) {
                            {
                                // 按来源删：通知解析出来的与手动录入的分开存，不能互删
                                manual = LocalCodes.remove(
                                    ctx,
                                    LocalCodes.Entry(
                                        platform = line.platform,
                                        code = line.code,
                                        place = line.station,
                                        addedAt = 0L,
                                        source = line.source,
                                    ),
                                )
                            }
                        } else {
                            null
                        },
                    )
                }
            }

            // 缺码 / 缺数据：如实说明差在哪
            val notes = buildList {
                result.missing.forEach { add("${it.platformLabel} ${it.count} 件尚未读取取件码") }
                errors.forEach { (p, msg) -> add("${PickupCodes.platformLabelOf(p)}：$msg") }
            }
            if (notes.isNotEmpty()) {
                item("notes") {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        notes.forEach {
                            Text(
                                it,
                                style = ScnuType.Caption,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            item("manual") {
                Column(verticalArrangement = Arrangement.spacedBy(ScnuSpace.xs)) {
                    ScnuPrimaryButton(
                        text = "手动录入取件码",
                        onClick = {
                            addCode = ""
                            addPlace = ""
                            addOpen = true
                        },
                        variant = ScnuButtonVariant.Secondary,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (manual.isNotEmpty()) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "本地记录 ${manual.size} 条（通知 ${manual.count { it.source == LocalCodes.Source.NOTIFY }} · 手动 ${manual.count { it.source == LocalCodes.Source.MANUAL }}）",
                                style = ScnuType.Caption,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f),
                            )
                            IconButton(onClick = { clearConfirm = true }) {
                                Icon(
                                    Icons.Filled.DeleteOutline,
                                    contentDescription = "清空手动录入",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                    Text(
                        "拼多多、抖音商城、得物没有可读取的取件码，只能靠通知解析或手动记一条。",
                        style = ScnuType.Caption,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    if (notifyGranted) {
                        NotifySwitchRow(
                            title = "从通知读取取件码",
                            summary = "只解析京东、淘宝、顺丰、拼多多、抖音、得物的到件通知，原文不保存",
                            checked = notifyCfg.enabled,
                            onChange = {
                                PickupNotifySettings.setEnabled(ctx, it)
                                notifyCfg = PickupNotifySettings.load(ctx)
                            },
                        )
                        // 2.2.12：开关搬到「我的 → AI 服务」。这里只留一句说明把用户送过去 ——
                        // 同一个开关在两个页面各写一份，迟早会出现「这里关了那里还开着」。
                        ScnuRow(
                            title = "AI 解析取件码",
                            summary = "在「我的 → AI 服务」里设置（当前：" +
                                (if (notifyCfg.aiParse) "开" else "关") + "）",
                            icon = null,
                            trailing = {
                                androidx.compose.material3.Icon(
                                    androidx.compose.material.icons.Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                    contentDescription = null,
                                )
                            },
                            onClick = { nav.navigate("ai_service") },
                        )
                    }
                }
            }
        }
    }

    // 录入弹层：ScnuDialog 的 content 槽放三个字段。
    // 不用 ScnuInputDialog 是因为它一次只收一个值，而取件码必须同时有「码 + 地点」才有用。
    ScnuDialog(
        visible = addOpen,
        onDismissRequest = { addOpen = false },
        title = "录入取件码",
        message = null,
        confirmText = "保存",
        confirmEnabled = addCode.isNotBlank(),
        dismissText = "取消",
        onConfirm = {
            manual = LocalCodes.add(
                ctx,
                LocalCodes.Entry(
                    platform = addPlatform,
                    code = addCode,
                    place = addPlace,
                    addedAt = 0L,
                    source = LocalCodes.Source.MANUAL,
                ),
            )
            manual = LocalCodes.loadAll(ctx)
            addOpen = false
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(ScnuSpace.s)) {
            ScnuPrimaryButton(
                text = PickupCodes.platformLabelOf(addPlatform),
                onClick = { platformPick = true },
                variant = ScnuButtonVariant.Secondary,
                modifier = Modifier.fillMaxWidth(),
            )
            ScnuTextField(
                value = addCode,
                onValueChange = { addCode = it },
                label = "取件码",
                placeholder = "如 8-4-3021",
            )
            ScnuTextField(
                value = addPlace,
                onValueChange = { addPlace = it },
                label = "取件地点",
                placeholder = "如 成龙校区菜鸟驿站",
            )
        }
    }

    ScnuOptionDialog(
        visible = platformPick,
        title = "选择平台",
        options = MANUAL_PLATFORMS,
        selected = addPlatform,
        onSelect = {
            addPlatform = it
            platformPick = false
        },
        onDismissRequest = { platformPick = false },
        searchable = false,
    )

    ScnuDialog(
        visible = clearConfirm,
        onDismissRequest = { clearConfirm = false },
        title = "清空手动录入？",
        message = "只清手动记的那几条，从官方页读到的不受影响。",
        confirmText = "清空",
        destructive = true,
        onConfirm = {
            manual = LocalCodes.clear(ctx, LocalCodes.Source.MANUAL)
            clearConfirm = false
        },
    )
}

/** 手动录入可挂的平台：六家全覆盖。 */
private val MANUAL_PLATFORMS = listOf(
    ScnuOption("jd", "京东"),
    ScnuOption("cainiao", "淘宝"),
    ScnuOption("sf", "顺丰"),
    ScnuOption("pdd", "拼多多"),
    ScnuOption("douyin", "抖音商城"),
    ScnuOption("dewu", "得物"),
)

internal fun loadCached(ctx: Context): Map<String, PickupParcelCache.Snapshot> =
    listOf("jd", "cainiao", "sf").mapNotNull { p ->
        PickupParcelCache.load(ctx, p)?.let { p to it }
    }.toMap()

private fun shortError(t: Throwable): String =
    (t.message ?: t.javaClass.simpleName).take(40)

private fun clockOf(at: Long): String = DateFormat.format("HH:mm", at).toString()

@Composable
private fun EmptyCodes() {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(top = ScnuSpace.xl),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("还没有读到取件码", style = ScnuType.RowTitle)
        Spacer(Modifier.height(ScnuSpace.xxs))
        Text(
            "进一次京东 / 淘宝的取件页就会自动记下来；其他平台可以手动录入。",
            style = ScnuType.Description,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * 一条取件码气泡：左边是码本身（等宽大字号），右边是驿站 / 货架 / 到站。
 * 点一下复制；手动录入的那几条带删除按钮。
 */
@Composable
private fun CodeBubble(
    line: PickupCodes.Line,
    onCopy: () -> Unit,
    onDelete: (() -> Unit)?,
) {
    val cs = MaterialTheme.colorScheme
    Box(
        Modifier
            .fillMaxWidth()
            .clip(ScnuGeometry.CardShape)
            .background(cs.surfaceContainerHigh)
            .clickable(onClickLabel = "复制取件码", onClick = onCopy)
            .padding(horizontal = ScnuSpace.m, vertical = ScnuSpace.s),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        line.code,
                        style = ScnuType.DataMetric,
                        color = cs.onSurface,
                        maxLines = 1,
                    )
                    if (line.local) {
                        Spacer(Modifier.width(ScnuSpace.xs))
                        Text(
                            if (line.source == LocalCodes.Source.NOTIFY) "通知" else "手动",
                            style = ScnuType.Caption,
                            color = cs.onSurfaceVariant,
                        )
                    }
                }
                Spacer(Modifier.height(ScnuSpace.xxs))
                Text(
                    listOf(line.station, line.shelf, line.arrival)
                        .filter { it.isNotBlank() }
                        .joinToString(" · ")
                        .ifBlank { line.platformLabel },
                    style = ScnuType.Description,
                    color = cs.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(ScnuSpace.s))
            if (onDelete != null) {
                IconButton(onClick = onDelete) {
                    Icon(
                        Icons.Filled.DeleteOutline,
                        contentDescription = "删除这条",
                        tint = cs.onSurfaceVariant,
                        modifier = Modifier.size(ScnuGeometry.IconSize),
                    )
                }
            } else {
                Text(
                    line.platformLabel,
                    style = ScnuType.Caption,
                    color = cs.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
    }
}

/**
 * 通知使用权说明卡：系统级开关，App 打不开，只能把用户导到设置页。
 * 所以这张卡的作用是「解释为什么需要 + 给一个按钮 + 回来后重新检测」。
 */
@Composable
private fun NotifyPermissionCard(
    onOpenSettings: () -> Unit,
    onRecheck: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Box(
        Modifier
            .fillMaxWidth()
            .clip(ScnuGeometry.CardShape)
            .background(cs.surfaceContainerHigh)
            .padding(ScnuSpace.m),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(ScnuSpace.xs)) {
            Text("开启通知使用权可自动记录取件码", style = ScnuType.RowTitle, color = cs.onSurface)
            Text(
                "拼多多、抖音商城、得物在 App 内读不到取件码，到件通知是唯一来源。" +
                    "只解析这六家的通知，正文不保存、不上报。",
                style = ScnuType.Description,
                color = cs.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(ScnuSpace.xs)) {
                ScnuPrimaryButton(
                    text = "去开启",
                    onClick = onOpenSettings,
                    modifier = Modifier.weight(1f),
                )
                ScnuPrimaryButton(
                    text = "已开启，重新检测",
                    onClick = onRecheck,
                    variant = ScnuButtonVariant.Secondary,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun NotifySwitchRow(
    title: String,
    summary: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    enabled: Boolean = true,
) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = ScnuSpace.xxs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = ScnuType.RowTitle, color = cs.onSurface)
            Text(summary, style = ScnuType.Caption, color = cs.onSurfaceVariant)
        }
        androidx.compose.material3.Switch(
            checked = checked,
            onCheckedChange = onChange,
            enabled = enabled,
        )
    }
}
