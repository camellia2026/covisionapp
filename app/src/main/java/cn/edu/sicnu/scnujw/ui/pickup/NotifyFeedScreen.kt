package cn.edu.sicnu.scnujw.ui.pickup

import android.content.Intent
import android.provider.Settings
import android.text.format.DateFormat
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import cn.edu.sicnu.scnujw.ui.common.ScnuResumeRefresh
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import cn.edu.sicnu.scnujw.core.pickup.FeedEntry
import cn.edu.sicnu.scnujw.core.pickup.FeedFilter
import cn.edu.sicnu.scnujw.core.pickup.NotifyFeed
import cn.edu.sicnu.scnujw.core.pickup.PickupNotifyListener
import cn.edu.sicnu.scnujw.core.pickup.Verdict
import cn.edu.sicnu.scnujw.ui.common.ScnuBadge
import cn.edu.sicnu.scnujw.ui.common.ScnuBadgeTone
import cn.edu.sicnu.scnujw.ui.common.ScnuButtonVariant
import cn.edu.sicnu.scnujw.ui.common.ScnuDialog
import cn.edu.sicnu.scnujw.ui.common.ScnuDivider
import cn.edu.sicnu.scnujw.ui.common.ScnuGroup
import cn.edu.sicnu.scnujw.ui.common.ScnuNotice
import cn.edu.sicnu.scnujw.ui.common.ScnuNoticeTone
import cn.edu.sicnu.scnujw.ui.common.ScnuPage
import cn.edu.sicnu.scnujw.ui.common.ScnuPrimaryButton
import cn.edu.sicnu.scnujw.ui.common.ScnuRow
import cn.edu.sicnu.scnujw.ui.common.ScnuSectionTitle
import cn.edu.sicnu.scnujw.ui.common.scnuTopInset
import cn.edu.sicnu.scnujw.ui.theme.ScnuGeometry
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpace
import cn.edu.sicnu.scnujw.ui.theme.ScnuType

/**
 * 「消息集成」（2.2.19，管理员专属）。
 *
 * ## 它回答什么问题
 *
 * 「取件码到底有没有生效」。链路有六个断点（没收到通知 / 不在白名单 / 开关关了 /
 * 正则没命中 / AI 也没命中 / 入库失败），在界面之外它们长得一模一样。
 * 这一页把每一次通知到达时的判定摊开给人看。
 *
 * ## 为什么默认是关的
 *
 * 这一页要看的是**通知原文**，而项目原来的口径是「一个字不落盘」。
 * 用户 2.2.19 确认可以破例，但限定为：仅本机、仅管理员、限条数、关掉即清。
 * 默认关是这条边界的一部分 —— 不是「先开着再看看」。
 *
 * ## 「只读取件码」
 *
 * 排查时通常只关心命中的那几条，全量的噪音太大。开关是纯过滤（不改存储），
 * 关掉立刻能看到全部 —— 那个「原始样子」正是这一页存在的理由。
 */
@Composable
fun NotifyFeedScreen(nav: NavController) {
    val ctx = LocalContext.current
    var enabled by remember { mutableStateOf(NotifyFeed.isEnabled(ctx)) }
    var onlyCodes by remember { mutableStateOf(FeedFilter.isOn(ctx)) }
    var entries by remember { mutableStateOf(NotifyFeed.load(ctx)) }
    var clearConfirm by remember { mutableStateOf(false) }
    var notifyGranted by remember { mutableStateOf(PickupNotifyListener.isEnabled(ctx)) }

    // 打开页面、切开关时重读一次；通知到达（`NotifyFeed.version` 自增）时也重读 ——
    // 2.2.21 之前只有前者，页面开着的时候来一条通知列表纹丝不动，对一个「观测窗口」来说
    // 那正是最影响可用性的缺口。
    val version by NotifyFeed.version.collectAsState()
    LaunchedEffect(enabled, onlyCodes, version) {
        entries = NotifyFeed.load(ctx)
        notifyGranted = PickupNotifyListener.isEnabled(ctx)
    }
    // 从系统设置回来时重新检测授权（不再需要切一次开关）
    ScnuResumeRefresh {
        notifyGranted = PickupNotifyListener.isEnabled(ctx)
        entries = NotifyFeed.load(ctx)
    }

    val shown = if (onlyCodes) entries.filter { it.hasCode } else entries

    ScnuPage(
        title = "消息集成",
        largeTitle = false,
        solidBar = true,
        // 2.2.21：平板限宽。`ui/pickup/` 这三个页面之前都没传 `wideMaxWidth`，
        // 1280dp 上一条记录会横跨整屏；`PAGE_LAYOUTS.md` 早就把这一族列进「定宽居中」。
        wideMaxWidth = 720.dp,
        onBack = { nav.navigateUp() },
        actions = {
            ScnuPrimaryButton(
                text = "清空",
                onClick = { clearConfirm = true },
                enabled = entries.isNotEmpty(),
                variant = ScnuButtonVariant.Text,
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
            item("intro") {
                ScnuNotice(
                    text = "这里显示本机收到的通知原文（已脱敏：手机号与运单号会被替换）。" +
                        "只存本机、不上传、不进日志；关掉下面的开关会立刻清空。",
                    tone = ScnuNoticeTone.Info,
                )
            }

            item("switch") {
                ScnuGroup {
                    ScnuRow(
                        title = "记录通知",
                        summary = if (enabled) {
                            "最近 ${entries.size} 条 · 上限 ${NotifyFeed.MAX} 条"
                        } else {
                            "关着的时候一条都不保存 —— 打开才能看到「到底有没有收到」"
                        },
                        trailing = {
                            Switch(
                                checked = enabled,
                                onCheckedChange = {
                                    enabled = it
                                    NotifyFeed.setEnabled(ctx, it)
                                    entries = NotifyFeed.load(ctx)
                                },
                            )
                        },
                    )
                    ScnuDivider(startIndent = 16.dp)
                    ScnuRow(
                        title = "只读取件码",
                        summary = "只列命中的那几条；关掉看得到未过滤的全部",
                        trailing = {
                            Switch(
                                checked = onlyCodes,
                                onCheckedChange = {
                                    onlyCodes = it
                                    FeedFilter.set(ctx, it)
                                },
                            )
                        },
                    )
                }
            }

            if (!notifyGranted) {
                item("perm") {
                    ScnuGroup {
                        ScnuRow(
                            title = "还没给通知使用权",
                            summary = "系统级开关，只能去设置里打开；没打开这里一条都不会有",
                            onClick = { openNotifySettings(ctx) },
                            trailing = {
                                ScnuPrimaryButton(
                                    text = "重新检测",
                                    variant = ScnuButtonVariant.Text,
                                    onClick = { notifyGranted = PickupNotifyListener.isEnabled(ctx) },
                                )
                            },
                        )
                    }
                }
            }

            if (shown.isEmpty()) {
                item("empty") {
                    Box(
                        Modifier.fillMaxWidth().padding(top = ScnuSpace.l),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(ScnuSpace.s),
                        ) {
                            Text(
                                if (!enabled) "打开上面的开关，再来一条通知就会出现在这里"
                                else "还没有记录。来一条快递通知试试。",
                                style = ScnuType.Description,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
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
                            } else if (!notifyGranted) {
                                ScnuPrimaryButton(
                                    text = "去开启通知使用权",
                                    variant = ScnuButtonVariant.Secondary,
                                    onClick = { openNotifySettings(ctx) },
                                )
                            }
                        }
                    }
                }
            } else {
                item("count") {
                    ScnuSectionTitle("记录", count = "${shown.size} 条")
                }
                // key 用 `seq`（2.2.20）：之前的 `at + verdict + pkg` 在同一毫秒、同包名、
                // 同判定的两条上会撞，LazyColumn 抛异常把整页带掉。
                items(shown, key = { it.seq }) { e ->
                    FeedRow(e)
                }
            }
        }
    }

    ScnuDialog(
        visible = clearConfirm,
        onDismissRequest = { clearConfirm = false },
        title = "清空记录？",
        message = "只清这一页的记录，已读到的取件码不受影响。",
        confirmText = "清空",
        destructive = true,
        onConfirm = {
            NotifyFeed.clear(ctx)
            entries = emptyList()
            clearConfirm = false
        },
    )
}
