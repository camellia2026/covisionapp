package cn.edu.sicnu.scnujw.ui.features

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.navigation.NavController
import cn.edu.sicnu.scnujw.core.widget.WidgetDay
import cn.edu.sicnu.scnujw.core.widget.WidgetDayState
import cn.edu.sicnu.scnujw.core.widget.WidgetLesson
import cn.edu.sicnu.scnujw.ui.common.ScnuDialog
import cn.edu.sicnu.scnujw.ui.common.ScnuPage
import cn.edu.sicnu.scnujw.ui.common.ScnuPrimaryButton
import cn.edu.sicnu.scnujw.ui.common.scnuTopInset
import cn.edu.sicnu.scnujw.ui.theme.ScnuGeometry
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpace
import cn.edu.sicnu.scnujw.ui.theme.ScnuType
import cn.edu.sicnu.scnujw.ui.widget.StudyWidget2x2Receiver
import cn.edu.sicnu.scnujw.ui.widget.StudyWidgetReceiver
import cn.edu.sicnu.scnujw.ui.widget.WidgetPin
import kotlinx.coroutines.launch

/**
 * 桌面小部件示例页。
 *
 * 展示当前两种课程卡（4×2 / 2×2）的排版，并提供「添加到桌面」；
 * 右上角「如何添加小部件？」按机型给出长按桌面的手动路径。
 *
 * 示例数据固定为两门虚构课程，**不读取真实课表**。
 */
@Composable
fun WidgetGalleryScreen(nav: NavController) {
    val ctx = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val pinLauncher = remember(ctx) { WidgetPin.launcherKind(ctx) }
    var showHelp by remember { mutableStateOf(false) }
    var showPinFail by remember { mutableStateOf(false) }

    // 小米不弹确认框（权限开就静默添加，没开只写 launcher 日志），调用后要轮询实例数；
    // vivo 默认桌面对标准 AppWidget 的 pin 请求无效果，直接给手动路径；
    // 其他启动器（华为/荣耀/OPPO/三星）保持系统确认框。
    // 2.2.4：所有机型都轮询实例数，不再只给 MIUI 轮询。
    //
    // 之前的坑：AOSP / 华为 / OPPO 走的是「请求成功 = 系统确认框已弹出」这条路，
    // 一旦用户没注意到弹窗、或启动器干脆静默失败，界面就什么反应都没有 ——
    // 用户看到的就是「点了没反应，加不到桌面」。现在统一等一次实例数，
    // 等不到就明确给手动路径，至少让人知道下一步该做什么。
    val requestPin: (Class<*>) -> Unit = { receiver ->
        when (pinLauncher) {
            // vivo / iQOO 默认桌面不认标准 AppWidget 的 pin 请求，调用也不会有任何效果，
            // 直接给手动路径（接原子组件 SDK 是另一件事，不在这版范围）。
            WidgetPin.PinLauncher.VIVO -> showPinFail = true
            else -> {
                val before = WidgetPin.count(ctx, receiver)
                if (!WidgetPin.request(ctx, receiver)) {
                    Toast.makeText(ctx, "当前桌面不支持直接添加，请按说明手动添加", Toast.LENGTH_LONG).show()
                    showPinFail = true
                } else {
                    scope.launch {
                        val added = WidgetPin.awaitAdded(ctx, receiver, before)
                        when {
                            added -> Toast.makeText(ctx, "已添加到桌面", Toast.LENGTH_SHORT).show()
                            // 系统界面可能正盖在我们上面（用户还在确认），这时不要再弹自己的引导
                            lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) -> showPinFail = true
                        }
                    }
                }
            }
        }
    }

    ScnuPage(
        title = "桌面小部件",
        wideMaxWidth = 1100.dp,
        onBack = { nav.navigateUp() },
        actions = {
            TextButton(
                onClick = { showHelp = true },
                contentPadding = PaddingValues(horizontal = 8.dp),
            ) {
                Text(
                    text = "如何添加小部件？",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = ScnuGeometry.PageMargin)
                .padding(top = scnuTopInset() + ScnuSpace.s, bottom = ScnuSpace.xl),
        ) {
            Spacer(Modifier.height(ScnuSpace.m))

            WidgetExampleCard(
                title = "今日课程 · 4×2",
                subtitle = "今日全部课程，按时间排列；当前/下一节自动高亮。",
                onAdd = { requestPin(StudyWidgetReceiver::class.java) },
            ) {
                Preview4x2(ExampleDay)
            }

            Spacer(Modifier.height(ScnuSpace.l))

            WidgetExampleCard(
                title = "今日课程 · 2×2",
                subtitle = "今日课程可视两节，课内上下滑动查看其余课程。",
                onAdd = { requestPin(StudyWidget2x2Receiver::class.java) },
            ) {
                Preview2x2(ExampleDay)
            }

            Spacer(Modifier.height(ScnuSpace.l))
            // MIUI 静默添加/失败都不回调，vivo 默认桌面无效果，手动路径必须常驻。
            Text(
                text = "「添加到桌面」在多数机型会弹系统确认框；小米 / 澎湃不弹框，vivo / iQOO 默认桌面不支持应用内添加，没成功时请按右上角「如何添加小部件？」处理。",
                style = ScnuType.RowSummary,
                color = cs.onSurfaceVariant,
            )

            // 2.2.4：只读自检。用户报「加不到桌面」时这几项是唯一能拿到的现场事实，
            // 不联网、不上报，只在本页显示。
            Spacer(Modifier.height(ScnuSpace.l))
            WidgetSelfCheck(pinLauncher)
        }
    }

    if (showHelp) {
        ScnuDialog(
            visible = true,
            onDismissRequest = { showHelp = false },
            title = "添加小部件",
            message = WIDGET_HELP_TEXT,
            confirmText = "知道了",
            onConfirm = { showHelp = false },
        )
    }

    if (showPinFail) {
        val vivo = pinLauncher == WidgetPin.PinLauncher.VIVO
        ScnuDialog(
            visible = true,
            onDismissRequest = { showPinFail = false },
            title = if (vivo) "请手动添加" else "无法直接添加",
            message = when (pinLauncher) {
                WidgetPin.PinLauncher.MIUI -> MIUI_PIN_FAIL_TEXT
                WidgetPin.PinLauncher.VIVO -> VIVO_PIN_FAIL_TEXT
                WidgetPin.PinLauncher.STANDARD -> PIN_FAIL_TEXT
            },
            confirmText = if (vivo) "知道了" else "打开应用设置",
            onConfirm = {
                showPinFail = false
                if (!vivo) openPermissionSettings(ctx)
            },
            dismissText = if (vivo) null else "取消",
            onDismiss = { showPinFail = false },
        )
    }
}

@Composable
private fun WidgetExampleCard(
    title: String,
    subtitle: String,
    onAdd: () -> Unit,
    content: @Composable () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth()) {
        Text(title, style = ScnuType.RowTitle, color = cs.onSurface)
        Spacer(Modifier.height(2.dp))
        Text(subtitle, style = ScnuType.RowSummary, color = cs.onSurfaceVariant)
        Spacer(Modifier.height(ScnuSpace.s))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(ScnuGeometry.InnerShape)
                .background(cs.surfaceVariant)
                .padding(12.dp),
            contentAlignment = Alignment.Center,
        ) {
            content()
        }
        Spacer(Modifier.height(ScnuSpace.s))
        ScnuPrimaryButton(
            text = "添加到桌面",
            onClick = onAdd,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/* ─────────────────────────── 4×2 示例 ─────────────────────────── */

@Composable
private fun Preview4x2(day: WidgetDay) {
    val cs = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(250f / 122f)
            .clip(ScnuGeometry.InnerShape)
            .background(cs.surface)
            .border(ScnuGeometry.Hairline, cs.outlineVariant, ScnuGeometry.InnerShape)
            .padding(horizontal = 10.dp, vertical = 8.dp),
    ) {
        PreviewHeader(day, titleSize = 12.sp)
        Spacer(Modifier.height(4.dp))
        // 4×2 卡片本身可滚动；示例按最小高度展示两行，避免第三行被裁掉。
        day.lessons.take(2).forEach { lesson -> PreviewLessonRow(lesson) }
    }
}

/* ─────────────────────────── 2×2 示例 ─────────────────────────── */

@Composable
private fun Preview2x2(day: WidgetDay) {
    val cs = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .size(150.dp)
            .clip(ScnuGeometry.InnerShape)
            .background(cs.surface)
            .border(ScnuGeometry.Hairline, cs.outlineVariant, ScnuGeometry.InnerShape)
            .padding(8.dp),
    ) {
        PreviewHeader(day, titleSize = 11.sp)
        Spacer(Modifier.height(4.dp))
        day.lessons.take(2).forEach { lesson -> PreviewSmallLessonRow(lesson, Modifier.weight(1f)) }
    }
}

/* ─────────────────────────── 公共预览积木 ─────────────────────────── */

@Composable
private fun PreviewHeader(day: WidgetDay, titleSize: TextUnit) {
    val cs = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = day.headerLabel,
            modifier = Modifier.weight(1f),
            fontSize = titleSize,
            fontWeight = FontWeight.Medium,
            color = cs.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (day.countLabel.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .clip(ScnuGeometry.CapsuleShape)
                    .background(cs.primaryContainer)
                    .padding(horizontal = 6.dp, vertical = 1.dp),
            ) {
                Text(
                    text = day.countLabel,
                    fontSize = 8.sp,
                    fontWeight = FontWeight.Medium,
                    color = cs.primary,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun PreviewLessonRow(lesson: WidgetLesson) {
    val cs = MaterialTheme.colorScheme
    val accent = if (lesson.active) cs.primary else cs.onSurface
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 2.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (lesson.active) cs.primaryContainer else Color.Transparent)
            .padding(horizontal = 6.dp, vertical = 2.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.width(38.dp)) {
                Text(
                    text = lesson.startLabel,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Medium,
                    color = accent,
                    maxLines = 1,
                )
                lesson.endLabel?.let {
                    Text(
                        text = it,
                        fontSize = 8.sp,
                        color = cs.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
            Spacer(Modifier.width(4.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = lesson.name,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Medium,
                    color = accent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = listOf(lesson.room, lesson.periodLabel)
                        .filter { it.isNotBlank() }
                        .joinToString("  "),
                    fontSize = 8.sp,
                    color = cs.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun PreviewSmallLessonRow(lesson: WidgetLesson, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    val accent = if (lesson.active) cs.primary else cs.onSurface
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(bottom = 2.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (lesson.active) cs.primaryContainer else Color.Transparent)
            .padding(horizontal = 5.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = lesson.name,
            fontSize = 10.sp,
            fontWeight = FontWeight.Medium,
            color = accent,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = listOf(lesson.startLabel, lesson.room, lesson.periodLabel)
                .filter { it.isNotBlank() }
                .joinToString("  "),
            fontSize = 8.sp,
            color = cs.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * 打开「桌面快捷方式」所在的权限页。
 *
 * MIUI / HyperOS 的开关在安全中心的权限编辑器里；标准应用详情页还要再点两层，
 * 所以先试 MIUI 的权限编辑页，解析不到再退回应用详情页。
 */
private fun openPermissionSettings(ctx: Context) {
    val miui = Intent("miui.intent.action.APP_PERM_EDITOR").apply {
        setClassName(
            "com.miui.securitycenter",
            "com.miui.permcenter.permissions.PermissionsEditorActivity",
        )
        putExtra("extra_pkgname", ctx.packageName)
        putExtra("extra_type", 1)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    if (runCatching { ctx.startActivity(miui) }.isSuccess) return
    runCatching {
        ctx.startActivity(
            Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:${ctx.packageName}"),
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}

/**
 * 小部件自检（2.2.4）：只读，不写任何东西。
 *
 * 为什么要有这一块：小组件「加不到桌面」几乎都发生在别人的机器上，报告里只有一句
 * 「加不上」。默认桌面包名、是否支持 pin、两个 provider 各自的实例数、系统小部件圆角
 * 半径 —— 这四项基本能直接定位是「启动器不认」「权限没开」还是「压根没装进去」。
 * 全部是本地只读查询，不联网、不上报。
 */
@Composable
private fun WidgetSelfCheck(launcher: WidgetPin.PinLauncher) {
    val ctx = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val info = remember(ctx, launcher) {
        val manager = AppWidgetManager.getInstance(ctx)
        val radiusPx = runCatching {
            ctx.resources.getDimension(android.R.dimen.system_app_widget_background_radius)
        }.getOrDefault(0f)
        val radiusDp = (radiusPx / ctx.resources.displayMetrics.density).toInt()
        listOf(
            "桌面" to runCatching {
                ctx.packageManager.resolveActivity(
                    Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
                    android.content.pm.PackageManager.MATCH_DEFAULT_ONLY,
                )?.activityInfo?.packageName
            }.getOrNull().orEmpty().ifBlank { "未知" },
            "直接添加" to if (manager.isRequestPinAppWidgetSupported) "支持" else "不支持",
            "4×2 已添加" to "${WidgetPin.count(ctx, StudyWidgetReceiver::class.java)} 个",
            "2×2 已添加" to "${WidgetPin.count(ctx, StudyWidget2x2Receiver::class.java)} 个",
            "系统圆角" to "$radiusDp dp",
        )
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text("适配信息", style = ScnuType.Caption, color = cs.onSurfaceVariant)
        info.forEach { (label, value) ->
            Text(
                "$label：$value",
                style = ScnuType.Description,
                color = cs.onSurfaceVariant,
            )
        }
    }
}

/** MIUI / HyperOS 没有可弹的授权框，只能在添加失败后提示去开「桌面快捷方式」。 */
private const val MIUI_PIN_FAIL_TEXT =
    "MIUI / HyperOS 不会弹确认框：如果桌面上没有出现卡片，说明「桌面快捷方式」权限没有打开。" +
        "请点「打开应用设置」，在 权限管理 里允许「桌面快捷方式」，再回来点「添加到桌面」——" +
        "之后会直接添加到桌面，不会再弹任何确认框。"

private const val PIN_FAIL_TEXT =
    "如果桌面没有弹出添加确认，请到 设置 → 应用管理 → 玩转川狮 → 权限管理 " +
        "打开「添加桌面快捷方式」（华为 / 荣耀为「创建桌面快捷方式」），再回来点「添加到桌面」。"

/** vivo / iQOO 默认桌面不认标准 AppWidget 的 pin 请求（要接原子组件 SDK 并上架），只能手动添加。 */
private const val VIVO_PIN_FAIL_TEXT =
    "vivo / iQOO 的默认桌面不支持应用内直接添加。请长按桌面或双指收拢 → 底部「添加」→「更多组件」→ " +
        "找到「玩转川狮」，把「今日课程」拖到桌面。"

/** 示例课程：两门虚构课程 + 虚构教室，绝不使用真实课表。 */
private val ExampleDay = WidgetDay(
    state = WidgetDayState.READY,
    dayLabel = "周二",
    weekLabel = "第8周",
    week = 8,
    lessons = listOf(
        WidgetLesson(
            name = "沟通与写作",
            room = "A-101",
            startLabel = "08:10",
            endLabel = "09:45",
            periodLabel = "第1-2节",
            active = true,
        ),
        WidgetLesson(
            name = "中国近代史",
            room = "B-202",
            startLabel = "10:10",
            endLabel = "11:45",
            periodLabel = "第3-4节",
            active = false,
        ),
    ),
)

private val WIDGET_HELP_TEXT = """
不同机型添加方式不同，以下是常见机型的参考：

OPPO / 一加 / realme
长按桌面或双指收拢 → 底部「卡片」→「全部卡片」→ 底部「插件」→ 长按「今日课程」拖到桌面

小米 / 红米
长按桌面或双指收拢 → 底部「添加小部件」→ 右上角搜索「玩转川狮」→ 长按拖到桌面
如果点「添加到桌面」没有反应，请到 设置 → 应用设置 → 应用管理 → 玩转川狮 → 权限管理 打开「桌面快捷方式」。

华为 / 荣耀
桌面双指收拢 → 底部「服务卡片」→ 底部「窗口小工具」→ 长按「玩转川狮」拖到桌面
如果点「添加到桌面」没有反应，请到 设置 → 应用和服务 → 应用管理 → 玩转川狮 → 权限 允许「创建桌面快捷方式」。

vivo / iQOO
长按桌面或双指收拢 → 底部「添加」→ 底部「更多组件」→ 找到「玩转川狮」→ 长按拖到桌面
""".trimIndent()
