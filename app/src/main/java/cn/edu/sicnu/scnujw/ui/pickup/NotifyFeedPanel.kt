package cn.edu.sicnu.scnujw.ui.pickup

import android.content.Intent
import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import cn.edu.sicnu.scnujw.core.pickup.FeedFilter
import cn.edu.sicnu.scnujw.core.pickup.NotifyFeed
import cn.edu.sicnu.scnujw.core.pickup.PickupNotifyListener
import cn.edu.sicnu.scnujw.ui.common.ScnuBadge
import cn.edu.sicnu.scnujw.ui.common.ScnuBadgeTone
import cn.edu.sicnu.scnujw.ui.common.ScnuButtonVariant
import cn.edu.sicnu.scnujw.ui.common.ScnuDataCard
import cn.edu.sicnu.scnujw.ui.common.ScnuDialog
import cn.edu.sicnu.scnujw.ui.common.ScnuDivider
import cn.edu.sicnu.scnujw.ui.common.ScnuPrimaryButton
import cn.edu.sicnu.scnujw.ui.common.ScnuResumeRefresh
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpace
import cn.edu.sicnu.scnujw.ui.theme.ScnuType

/**
 * 「消息集成」面板（2.2.21）—— 一张**独立的卡片容器**。
 *
 * ## 为什么是独立卡，而不是某个分组里的一行
 *
 * 2.2.21 第一版把它塞进取件码页的 `ScnuGroup`（折叠一行 + 展开）。两个毛病叠在一起，
 * 结果就是用户实测的那句「根本看不到」：入口埋在「已读到的码」列表**下面**，
 * 而且展开区在外层分组里被压扁；整页还只有管理员可见，包又是 `adminTools=false` 出的，
 * 于是功能写了、路由注册了，屏幕上什么都没有。
 *
 * 这一版：`ScnuDataCard` 自带容器 —— 自己画卡、自己画标题行、自己画展开区，
 * 放在**快递取件首页**（一进来就能看到）与**取件码页**（一边看码、一边看通知）两处，
 * 两处是同一个组件，判定口径也只有一处（`AdminGate.visible`）。
 *
 * 折叠时一行：图标 + 标题 + 条数徽标 + 展开箭头。
 * 展开后：两个开关 + 权限提示 + 固定屏高 40% 的卡内滚动列表 + 清空 / 整页两个动作。
 *
 * ## 为什么卡内用 `verticalScroll` 不用 `LazyColumn`
 *
 * 取件码页那处的外层已经是 `LazyColumn`，高度无限的嵌套 lazy 列表会直接抛
 * `IllegalStateException`。这里高度是固定的（`heightIn(max = 屏高 × 0.4)`），所以安全。
 *
 * ## 实时性
 *
 * 监听 [NotifyFeed.version]：通知到达（`record` 成功）时它自增，面板立刻重读。
 * 没有这条线，用户必须切一次开关或退出重进才看得到新记录 —— 对「到底有没有生效」
 * 这一用途来说，那等于没生效。
 */
@Composable
internal fun NotifyFeedPanel(nav: NavController, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val config = LocalConfiguration.current
    var expanded by remember { mutableStateOf(false) }
    var enabled by remember { mutableStateOf(NotifyFeed.isEnabled(ctx)) }
    var onlyCodes by remember { mutableStateOf(FeedFilter.isOn(ctx)) }
    var entries by remember { mutableStateOf(NotifyFeed.load(ctx)) }
    var granted by remember { mutableStateOf(PickupNotifyListener.isEnabled(ctx)) }
    var clearConfirm by remember { mutableStateOf(false) }

    // 通知到达即刷新；展开 / 切开关时也重读一次
    val version by NotifyFeed.version.collectAsState()
    LaunchedEffect(version, enabled, onlyCodes, expanded) {
        entries = NotifyFeed.load(ctx)
        granted = PickupNotifyListener.isEnabled(ctx)
    }
    // 从系统设置回来时重新检测授权（不用再切一次开关）
    ScnuResumeRefresh {
        granted = PickupNotifyListener.isEnabled(ctx)
        entries = NotifyFeed.load(ctx)
    }

    val shown = if (onlyCodes) entries.filter { it.hasCode } else entries

    ScnuDataCard(modifier) {
        Column(Modifier.fillMaxWidth()) {
            // ── 标题行：整行可点 = 展开/收起 ──
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded }
                    .padding(horizontal = ScnuSpace.m, vertical = ScnuSpace.s),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    Icons.Filled.NotificationsActive,
                    contentDescription = null,
                    tint = cs.primary,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(ScnuSpace.xs))
                Column(Modifier.weight(1f)) {
                    Text("消息集成", style = ScnuType.RowTitle, color = cs.onSurface)
                    Text(
                        text = when {
                            !enabled -> "未开启 · 点开看看收到了什么"
                            entries.isEmpty() -> "已开启 · 还没有记录"
                            else -> "已开启 · 最近 ${entries.size} 条"
                        },
                        style = ScnuType.RowSummary,
                        color = cs.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (entries.isNotEmpty()) {
                    ScnuBadge(
                        text = "${entries.size}",
                        tone = if (shown.isEmpty()) ScnuBadgeTone.Neutral else ScnuBadgeTone.Accent,
                    )
                    Spacer(Modifier.width(ScnuSpace.xs))
                }
                Icon(
                    if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                    contentDescription = if (expanded) "收起" else "展开",
                    tint = cs.onSurfaceVariant,
                )
            }

            AnimatedVisibility(visible = expanded) {
                Column(Modifier.fillMaxWidth().padding(horizontal = ScnuSpace.m)) {
                    ScnuDivider()

                    SwitchRow("记录通知", "关着的时候一条都不存", enabled) {
                        enabled = it
                        NotifyFeed.setEnabled(ctx, it)
                        entries = NotifyFeed.load(ctx)
                    }
                    SwitchRow("只读取件码", "只列命中的那几条", onlyCodes) {
                        onlyCodes = it
                        FeedFilter.set(ctx, it)
                    }

                    if (!granted) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable { openNotifySettings(ctx) }
                                .padding(vertical = ScnuSpace.xs),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text("还没给通知使用权", style = ScnuType.Body, color = cs.onSurface)
                                Text(
                                    "系统级开关，只能去设置里打开；没打开这里一条都不会有",
                                    style = ScnuType.Caption,
                                    color = cs.onSurfaceVariant,
                                )
                            }
                            ScnuPrimaryButton(
                                text = "去开启",
                                variant = ScnuButtonVariant.Text,
                                onClick = { openNotifySettings(ctx) },
                            )
                        }
                    }

                    if (shown.isEmpty()) {
                        Column(
                            Modifier.fillMaxWidth().padding(vertical = ScnuSpace.s),
                            verticalArrangement = Arrangement.spacedBy(ScnuSpace.xs),
                        ) {
                            Text(
                                if (!enabled) "打开「记录通知」，来一条快递通知就会出现在这里"
                                else "还没有记录。来一条快递通知试试。",
                                style = ScnuType.Description,
                                color = cs.onSurfaceVariant,
                            )
                            if (!enabled) {
                                ScnuPrimaryButton(
                                    text = "打开记录",
                                    variant = ScnuButtonVariant.Secondary,
                                    onClick = {
                                        NotifyFeed.setEnabled(ctx, true)
                                        enabled = true
                                        entries = NotifyFeed.load(ctx)
                                    },
                                )
                            }
                        }
                    } else {
                        // 固定高度 + 卡内滚动：外层可能已是 LazyColumn，嵌套 lazy 会崩
                        val boxHeight = (config.screenHeightDp * 0.40f).dp
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .heightIn(max = boxHeight)
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(ScnuSpace.xs),
                        ) {
                            shown.forEach { e -> FeedRow(e, compact = true) }
                        }
                    }

                    Row(
                        Modifier.fillMaxWidth().padding(vertical = ScnuSpace.xs),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ScnuPrimaryButton(
                            text = "清空",
                            variant = ScnuButtonVariant.Text,
                            enabled = entries.isNotEmpty(),
                            onClick = { clearConfirm = true },
                        )
                        Box(Modifier.weight(1f))
                        ScnuPrimaryButton(
                            text = "在完整页面打开",
                            variant = ScnuButtonVariant.Text,
                            onClick = { nav.navigate("pickup_feed") },
                        )
                    }
                }
            }
        }
    }

    ScnuDialog(
        visible = clearConfirm,
        onDismissRequest = { clearConfirm = false },
        title = "清空记录？",
        message = "只清「消息集成」里的记录，已读到的取件码不受影响。",
        confirmText = "清空",
        destructive = true,
        onConfirm = {
            NotifyFeed.clear(ctx)
            entries = emptyList()
            clearConfirm = false
        },
    )
}

/** 面板内的一行开关：左标题右开关，整行可点（小屏上比只点开关好按）。 */
@Composable
private fun SwitchRow(
    title: String,
    hint: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .clickable { onChange(!checked) }
            .padding(vertical = ScnuSpace.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = ScnuType.Body, color = cs.onSurface)
            Text(hint, style = ScnuType.Caption, color = cs.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

/** 跳系统的「通知使用权」设置页。整行可点，不额外画按钮。 */
internal fun openNotifySettings(ctx: android.content.Context) {
    runCatching {
        ctx.startActivity(
            Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}
