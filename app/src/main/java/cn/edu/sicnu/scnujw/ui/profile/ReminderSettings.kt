package cn.edu.sicnu.scnujw.ui.profile

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.EventNote
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import cn.edu.sicnu.scnujw.core.remind.ReminderKind
import cn.edu.sicnu.scnujw.ui.common.ScnuCouiSwitch
import cn.edu.sicnu.scnujw.ui.common.ScnuDivider
import cn.edu.sicnu.scnujw.ui.common.ScnuGroup
import cn.edu.sicnu.scnujw.ui.common.ScnuResumeRefresh
import cn.edu.sicnu.scnujw.ui.common.ScnuRow
import cn.edu.sicnu.scnujw.ui.remind.LiveRouteDetector
import cn.edu.sicnu.scnujw.ui.remind.ReminderEngine
import cn.edu.sicnu.scnujw.ui.remind.ReminderPrefs
import cn.edu.sicnu.scnujw.ui.remind.ReminderScheduler
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpace

/**
 * 「提醒」组（2.2.9）。
 *
 * 三行开关 + 一条分组说明（本机探测结果）。不塞进「个性化」的理由：那张卡已经七行，
 * 而这里需要一条**分组级**说明 —— 塞进去会被读成「个性化整组」的注脚。
 *
 * 两行「权限未开」是**按需出现**的：没开通知就说「发不出来」，没给精确闹钟就说「可能晚到」。
 * 两句都如实写清楚代价，不吓唬人也不掩盖。
 */
@Composable
fun ReminderGroup(
    /**
     * 组标题。独立成页（route `notifications`）时传 `null` —— 页面顶栏已经写着「信息通知」，
     * 正文再画一个同名分组标题是重复。留在「我的」页里时保持默认「信息通知」。
     */
    title: String? = "信息通知",
) {
    val ctx = LocalContext.current
    // 权限与路由探测的重算代号：从系统设置回来时要重新读一次
    val tick = remember { mutableIntStateOf(0) }
    ScnuResumeRefresh { tick.intValue++ }

    val support = remember(tick.intValue) { runCatching { LiveRouteDetector.detect(ctx) }.getOrNull() }
    val notifOk = remember(tick.intValue) { LiveRouteDetector.notificationsAllowed(ctx) }
    val exactOk = remember(tick.intValue) { ReminderScheduler.canScheduleExact(ctx) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        tick.intValue++
        if (granted) ReminderEngine.rearm(ctx)
    }

    val statusText = remember(tick.intValue) {
        runCatching { ReminderEngine.statusLine(ctx) }.getOrDefault("")
    }

    ScnuGroup(title = title, footer = statusText.ifBlank { null }) {
        ReminderSwitchRow(
            title = "课程提醒",
            summary = ReminderEngine.rowSummary(ReminderKind.COURSE),
            icon = Icons.Filled.MenuBook,
            checked = ReminderPrefs.course,
            onCheckedChange = { on ->
                ReminderPrefs.setKind(ReminderKind.COURSE, on, ctx)
                if (on && !notifOk && Build.VERSION.SDK_INT >= 33) {
                    permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
                ReminderEngine.rearm(ctx)
                tick.intValue++
            },
        )
        ScnuDivider(startIndent = RowIndent)
        ReminderSwitchRow(
            title = "考试提醒",
            summary = ReminderEngine.rowSummary(ReminderKind.EXAM),
            icon = Icons.Filled.EventNote,
            checked = ReminderPrefs.exam,
            onCheckedChange = { on ->
                ReminderPrefs.setKind(ReminderKind.EXAM, on, ctx)
                if (on && !notifOk && Build.VERSION.SDK_INT >= 33) {
                    permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
                ReminderEngine.rearm(ctx)
                tick.intValue++
            },
        )
        ScnuDivider(startIndent = RowIndent)
        ReminderSwitchRow(
            title = "图书馆提醒",
            summary = ReminderEngine.rowSummary(ReminderKind.LIBRARY),
            icon = Icons.Filled.Alarm,
            checked = ReminderPrefs.library,
            onCheckedChange = { on ->
                ReminderPrefs.setKind(ReminderKind.LIBRARY, on, ctx)
                if (on && !notifOk && Build.VERSION.SDK_INT >= 33) {
                    permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
                ReminderEngine.rearm(ctx)
                tick.intValue++
            },
        )

        if (!notifOk) {
            ScnuDivider(startIndent = RowIndent)
            ScnuRow(
                title = "通知权限未开启",
                summary = "三条提醒都发不出来",
                icon = Icons.Filled.NotificationsOff,
                iconTint = MaterialTheme.colorScheme.error,
                trailing = { ChevronArrow() },
                onClick = { openNotificationSettings(ctx) },
            )
        }
        if (notifOk && !exactOk) {
            ScnuDivider(startIndent = RowIndent)
            ScnuRow(
                title = "精确提醒未授权",
                summary = "提醒可能晚到，最长约 15 分钟",
                icon = Icons.Filled.Alarm,
                trailing = { ChevronArrow() },
                onClick = { openExactAlarmSettings(ctx) },
            )
        }
    }
}

/** 与「我的」页其它组一致的图标缩进。 */
private val RowIndent = 44.dp

@Composable
private fun ReminderSwitchRow(
    title: String,
    summary: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    ScnuRow(
        title = title,
        summary = summary,
        icon = icon,
        iconTint = MaterialTheme.colorScheme.primary,
        trailing = { ScnuCouiSwitch(checked = checked, onCheckedChange = onCheckedChange) },
        onClick = { onCheckedChange(!checked) },
    )
}

@Composable
private fun ChevronArrow() {
    Icon(
        Icons.Filled.ChevronRight,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.size(20.dp),
    )
}

private fun openNotificationSettings(ctx: Context) {
    val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
        .putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { ctx.startActivity(intent) }.onFailure {
        runCatching {
            ctx.startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }
}

private fun openExactAlarmSettings(ctx: Context) {
    runCatching { ctx.startActivity(ReminderScheduler.requestExactIntent(ctx)) }.onFailure {
        runCatching {
            ctx.startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }
}
