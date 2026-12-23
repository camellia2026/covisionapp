package cn.edu.sicnu.scnujw.ui.profile

import cn.edu.sicnu.scnujw.core.auth.AuthStatusSnapshot
import cn.edu.sicnu.scnujw.ui.common.CountBadge
import cn.edu.sicnu.scnujw.core.cloud.CloudSessionStore
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Functions
import androidx.compose.material.icons.filled.Animation
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Assessment
import androidx.compose.material.icons.filled.BlurOn
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.EventAvailable
import androidx.compose.material.icons.filled.EventNote
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.SettingsBrightness
import androidx.compose.material.icons.filled.Shower
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import cn.edu.sicnu.scnujw.BuildConfig
import cn.edu.sicnu.scnujw.core.auth.AuthStatusRepository
import cn.edu.sicnu.scnujw.core.auth.AuthSystem
import cn.edu.sicnu.scnujw.core.auth.LocalAdminMode
import cn.edu.sicnu.scnujw.core.auth.SessionProbe
import cn.edu.sicnu.scnujw.core.auth.SessionRegistry
import cn.edu.sicnu.scnujw.core.auth.SessionState
import cn.edu.sicnu.scnujw.core.jw.JwClient
import cn.edu.sicnu.scnujw.core.jw.ScoreCache
import cn.edu.sicnu.scnujw.core.jw.StudentInfo
import cn.edu.sicnu.scnujw.core.jw.StudentInfoParser
import cn.edu.sicnu.scnujw.core.net.networkHint
import cn.edu.sicnu.scnujw.core.update.UpdateCheck
import cn.edu.sicnu.scnujw.core.update.updateHint
import cn.edu.sicnu.scnujw.core.wsl.libic.LibicClient
import cn.edu.sicnu.scnujw.core.wsl.libic.LibicSession
import cn.edu.sicnu.scnujw.ui.authstatus.AuthStatusSummaryCard
import cn.edu.sicnu.scnujw.ui.authstatus.AuthStatusUi
import cn.edu.sicnu.scnujw.core.remind.ReminderKind
import cn.edu.sicnu.scnujw.ui.common.AdminGate
import cn.edu.sicnu.scnujw.ui.common.AiIcons
import cn.edu.sicnu.scnujw.ui.common.LocalScnuNavBarInset
import cn.edu.sicnu.scnujw.ui.common.LocalScnuTopBarInset
import cn.edu.sicnu.scnujw.ui.common.QqGroup
import cn.edu.sicnu.scnujw.ui.common.ScnuCouiSwitch
import cn.edu.sicnu.scnujw.ui.common.ScnuDataCard
import cn.edu.sicnu.scnujw.ui.common.ScnuDivider
import cn.edu.sicnu.scnujw.ui.common.ScnuGroup
import cn.edu.sicnu.scnujw.ui.common.ScnuInkPanel
import cn.edu.sicnu.scnujw.ui.common.ScnuNotice
import cn.edu.sicnu.scnujw.ui.common.ScnuNoticeTone
import cn.edu.sicnu.scnujw.ui.common.ScnuOption
import cn.edu.sicnu.scnujw.ui.common.ScnuOptionDialog
import cn.edu.sicnu.scnujw.ui.common.ScnuPage
import cn.edu.sicnu.scnujw.ui.common.ScnuResizableSplit
import cn.edu.sicnu.scnujw.ui.common.ScnuRow
import cn.edu.sicnu.scnujw.ui.common.ScnuSectionTitle
import cn.edu.sicnu.scnujw.ui.common.ScnuTopBarAction
import cn.edu.sicnu.scnujw.ui.common.ServiceCatalog
import cn.edu.sicnu.scnujw.ui.common.ServiceEntry
import cn.edu.sicnu.scnujw.ui.common.TabPrefs
import cn.edu.sicnu.scnujw.ui.common.rememberTwoPane
import cn.edu.sicnu.scnujw.ui.common.withoutBottom
import cn.edu.sicnu.scnujw.ui.openFeatureRoute
import cn.edu.sicnu.scnujw.ui.remind.ReminderEngine
import cn.edu.sicnu.scnujw.ui.theme.ColorStyle
import cn.edu.sicnu.scnujw.ui.theme.ColorStyleState
import cn.edu.sicnu.scnujw.ui.theme.EffectPrefsState
import cn.edu.sicnu.scnujw.ui.theme.ScnuGeometry
import cn.edu.sicnu.scnujw.ui.theme.ScnuInk
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpace
import cn.edu.sicnu.scnujw.ui.theme.ScnuType
import cn.edu.sicnu.scnujw.ui.theme.ThemeMode
import cn.edu.sicnu.scnujw.ui.theme.ThemeModeState
import cn.edu.sicnu.scnujw.ui.theme.scnuOk
import cn.edu.sicnu.scnujw.ui.update.UpdateCenter
import com.itos.coui.effect.couiButtonFeedback
import com.itos.coui.scroll.couiVerticalScroll
import com.itos.coui.theme.CouiTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch


/** 学生信息加载：在线（学生首页→卡片页回退）失败则解析随包样本 */
class ProfileViewModel : ViewModel() {
    var info by mutableStateOf<StudentInfo?>(null)
        private set
    var source by mutableStateOf("")
        private set
    var loaded by mutableStateOf(false)     // 已完成一次加载（切回本页不重复拉取）
        private set
    var error by mutableStateOf<String?>(null)
        private set

    fun load(ctx: Context, force: Boolean = false) {
        viewModelScope.launch(Dispatchers.IO) {
            // 1) 缓存：page_student_info 是固定文件名（不按学号分文件），必须按归属校验后才能上屏
            val cached = ScoreCache.readPage(ctx, ScoreCache.Keys.STUDENT_INFO)
            var cachedShown = false
            if (cached != null) {
                val info = StudentInfoParser.parse(cached.html)
                val owner = ScoreCache.profileCode(ctx)
                // profile.json 记录当前账号；缓存里的学号与它不一致 = 上一账号的数据，忽略并走在线。
                // （owner 为空 = 还没有账号归属信息，此时缓存无法自证，也不能用来写回归属）
                if (info != null && (owner.isNullOrBlank() || owner == info.sno)) {
                    ScoreCache.onAccountKnown(ctx, info.sno, info.name)
                    apply(info, ScoreCache.dailyLabel(cached.fetchedAt))
                    cachedShown = true
                } else if (info != null) {
                    android.util.Log.w(
                        "Profile",
                        "学生信息缓存归属不符（缓存学号=${info.sno} 当前学号=$owner），忽略缓存",
                    )
                }
                // 2026-10-29 用户决定：学生信息卡一次加载后长期使用缓存，不再按天联网。
                // 换号登录会 clearAll，所以归属校验通过就足够安全；只有无缓存时才走在线。
                if (cachedShown && !force) return@launch
            }

            // 2) 在线：学生首页无信息卡时由 fetchStudentIndex 内部回退到卡片页
            var onlineFailure: Exception? = null
            val onlineDoc = try {
                JwClient.fetchStudentIndex()
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                onlineFailure = e
                null
            }
            val online = onlineDoc?.let { StudentInfoParser.parse(it) }
            if (online != null) {
                ScoreCache.writePage(ctx, ScoreCache.Keys.STUDENT_INFO, onlineDoc.html())
                ScoreCache.onAccountKnown(ctx, online.sno, online.name)
                apply(online, "实时")
                return@launch
            }
            // 3) 在线失败：只有「已确认属于当前账号的缓存」才保留上屏值；
            //    缓存被归属校验挡掉时明确错误态——绝不把上一账号的姓名/学号/学院留在屏幕上
            if (cachedShown) return@launch

            error = "未能获取学生信息。" +
                networkHint(onlineFailure ?: IllegalStateException("学生信息请求失败"))
            loaded = true
        }
    }

    private fun apply(i: StudentInfo, src: String) { info = i; source = src; loaded = true }
}

/**
 * 「我的」页：身份 → 个性化 → 学校服务 → 调试 → 登录状态 → 页脚，由高频到低频排布。
 *
 * 版式见设计文档 §5.2 / §7.6：
 *  - 全页一个 Ink Panel（学生证），姓名是唯一焦点，不放头像；
 *  - 偏好入口与学校服务都是「12sp 组标题 + 一张 Group」，行内不再写第二套字号；
 *  - 登录状态卡只放摘要与健康条，系统明细统一进 `auth_status`，本页不内联；
 *  - 页脚仍是单行三段（版本 · 检查更新 · 反馈群）。
 */
@Composable
fun ProfileScreen(nav: NavController) {
    val ctx = LocalContext.current
    val vm: ProfileViewModel = viewModel()
    LaunchedEffect(Unit) { if (!vm.loaded) vm.load(ctx) }
    var themeDialogOpen by remember { mutableStateOf(false) }

    ScnuPage(
        // 2.2.1：底栏已有「我的」，整条顶栏不画 —— 外观入口在「个性化 → 外观与字体」里
        // 已经有了，再在页头放一个图标是同一件事摆两处。内容直接从状态栏下开始。
        title = null,
        largeTitle = false,
    ) { padding ->
        if (rememberTwoPane()) {
            ScnuResizableSplit(
                id = "profile",
                defaultFraction = 0.5f,
                minFraction = 0.34f,
                maxFraction = 0.66f,
                modifier = Modifier.padding(padding),
                left = {
                ProfilePane(Modifier.fillMaxSize()) {
                    Spacer(Modifier.height(LocalScnuTopBarInset.current))
                    StudentCard(vm)
                    // 左栏 = 本页自身模块与状态，右栏 = 服务入口清单。
                    // 2.2.13 打磨：AI 服务与「账号与服务管理」提升为独立组 ——
                    // 它们都不是「个性化」（那个词只该管外观），原来挤在同一张卡里是收纳错误。
                    AccountServicesGroup(nav)
                    PersonalizeGroup(nav)
                    DebugGroup(nav)
                    ProfileFooter()
                }
                },
                right = {
                ProfilePane(Modifier.fillMaxSize()) {
                    Spacer(Modifier.height(LocalScnuTopBarInset.current))
                    WslGroup(nav)
                    LifeServicesGroup(nav)
                    ServiceGroup(nav)
                }
                },
            )
        } else {
            Column(
                Modifier
                    .fillMaxSize()
                    .padding(padding.withoutBottom(LocalLayoutDirection.current))
                    .couiVerticalScroll(rememberScrollState())
                    .padding(horizontal = ScnuGeometry.PageMargin)
                    .padding(top = ScnuSpace.m, bottom = ScnuSpace.xl),
                verticalArrangement = Arrangement.spacedBy(ScnuSpace.m),
            ) {
                Spacer(Modifier.height(LocalScnuTopBarInset.current))
                StudentCard(vm)
                // 2.2.4：手机端「个性化」下移到「学校服务」之后 —— 先给「去哪儿」，
                // 再给「怎么配」。平板两栏不变（那一栏本就是配置列，见左侧注释）。
                WslGroup(nav)
                LifeServicesGroup(nav)
                ServiceGroup(nav)
                // 2.2.13 打磨：AI 服务与账号是「本页的模块」，排在服务入口之后、个性化之前。
                AccountServicesGroup(nav)
                PersonalizeGroup(nav)
                DebugGroup(nav)
                ProfileFooter()
                // 底栏是浮层：末尾补一段栏高，滚动到底时最后一行不被栏压住。
                Spacer(Modifier.height(LocalScnuNavBarInset.current))
            }
        }
    }

    if (themeDialogOpen) {
        AppearanceDialog(onDismiss = { themeDialogOpen = false })
    }
}

/** 平板上的单栏滚动容器。 */
@Composable
private fun ProfilePane(
    modifier: Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier
            .fillMaxHeight()
            .couiVerticalScroll(rememberScrollState())
            .padding(horizontal = ScnuGeometry.PageMargin)
            .padding(top = ScnuSpace.m, bottom = ScnuSpace.xl),
        verticalArrangement = Arrangement.spacedBy(ScnuSpace.m),
        content = content,
    )
}

/* ─────────────────────────── 外观（深浅 + 配色） ─────────────────────────── */

/** 外观弹窗的三步：先选改哪个维度，再在该维度的选项里打勾。 */
private enum class AppearancePane { ROOT, MODE, STYLE }

private const val MODE_ROW = "mode"
private const val STYLE_ROW = "style"

/**
 * 外观：一个弹窗两段，不叠第二个窗口。
 *
 * 根级两行只回答「改哪一项」，副标题直接给当前值；进入子弹窗后按该维度的当前值打勾。
 * `ScnuOptionDialog` 选中后必定回调 `onDismissRequest`，所以根级用 pending 把这次关闭
 * 改写成「前进」，子弹窗的取消则退回根级。
 */
@Composable
private fun AppearanceDialog(onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    var pane by remember { mutableStateOf(AppearancePane.ROOT) }
    var pending by remember { mutableStateOf<AppearancePane?>(null) }
    var applied by remember { mutableStateOf(false) }

    val mode = ThemeModeState.mode
    val style = ColorStyleState.style
    val options = when (pane) {
        AppearancePane.ROOT -> listOf(
            ScnuOption(id = MODE_ROW, label = "深浅", subtitle = mode.label),
            ScnuOption(id = STYLE_ROW, label = "配色方案", subtitle = style.label),
        )
        AppearancePane.MODE -> ThemeMode.entries.map { ScnuOption(id = it.name, label = it.label) }
        AppearancePane.STYLE -> ColorStyle.entries.map {
            ScnuOption(
                id = it.name,
                label = it.label,
                // 副标题直接说清这套配色是什么色调：换配色前先知道会变成什么样，
                // 不需要点进去看一次再退出。
                subtitle = when (it) {
                    ColorStyle.CAMELLIA -> "花瓣白 · 叶墨 · 茶花玫瑰"
                    ColorStyle.OFFICIAL -> "中性灰 · 官方蓝"
                    ColorStyle.GINKGO -> "暖白 · 瓶绿 · 银杏金"
                    ColorStyle.DYNAMIC -> "从系统壁纸取色"
                },
            )
        }
    }

    ScnuOptionDialog(
        visible = true,
        title = when (pane) {
            AppearancePane.ROOT -> "外观"
            AppearancePane.MODE -> "深浅"
            AppearancePane.STYLE -> "配色方案"
        },
        options = options,
        // 根级没有选中项：当前值由副标题承担，避免只给一个维度打勾。
        selected = when (pane) {
            AppearancePane.ROOT -> null
            AppearancePane.MODE -> mode.name
            AppearancePane.STYLE -> style.name
        },
        onSelect = { id ->
            when (pane) {
                AppearancePane.ROOT -> {
                    pending = if (id == MODE_ROW) AppearancePane.MODE else AppearancePane.STYLE
                }
                AppearancePane.MODE -> {
                    runCatching { ThemeMode.valueOf(id) }.getOrNull()
                        ?.let { ThemeModeState.set(it, ctx) }
                    applied = true
                }
                AppearancePane.STYLE -> {
                    runCatching { ColorStyle.valueOf(id) }.getOrNull()
                        ?.let { ColorStyleState.set(it, ctx) }
                    applied = true
                }
            }
        },
        onDismissRequest = {
            val next = pending
            pending = null
            when {
                next != null -> pane = next      // 根 → 子弹窗
                applied -> onDismiss()           // 选中即完成
                pane != AppearancePane.ROOT -> pane = AppearancePane.ROOT // 子弹窗取消 → 回根级
                else -> onDismiss()
            }
        },
        searchable = false,
    )
}

/* ─────────────────────────── 学生证 Ink Panel ─────────────────────────── */

/**
 * 学生证：始终深色的墨面，右上柔光由 [ScnuInkPanel] 统一绘制。
 * 姓名 28sp + 「在读」徽章 → 学号 → 分层线 → 学院/专业/年级三列 → 班级整行。
 * 无头像、无姓氏徽标；加载与失败都在同一块面板里，不切到第二套版式。
 */
@Composable
private fun StudentCard(vm: ProfileViewModel) {
    val info = vm.info
    ScnuInkPanel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                info?.name ?: "未获取",
                style = ScnuType.PageTitleExpanded.copy(fontSize = 28.sp, lineHeight = 34.sp),
                color = ScnuInk.Panel.Text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (info != null) {
                Spacer(Modifier.width(ScnuSpace.xs))
                PanelBadge("在读")
            }
        }
        Spacer(Modifier.height(ScnuSpace.xxs))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("学号", style = ScnuType.Caption, color = ScnuInk.Panel.Secondary, maxLines = 1)
            Spacer(Modifier.width(ScnuSpace.xs))
            Text(
                info?.sno ?: "--",
                style = ScnuType.RowValue,
                color = ScnuInk.Panel.Secondary,
                maxLines = 1,
            )
        }
        Spacer(Modifier.height(ScnuSpace.m))
        PanelHairline()
        Spacer(Modifier.height(ScnuSpace.m))

        if (info != null) {
            StudentFacts(info)
        } else {
            // error 是委托属性无法智能转换，先落局部变量；错误兜底统一由 ViewModel 产出
            val err = vm.error
            if (err != null) {
                Text(
                    "学生信息未载入",
                    style = ScnuType.RowTitle,
                    color = ScnuInk.Panel.Text,
                    maxLines = 1,
                )
                Spacer(Modifier.height(ScnuSpace.xxs))
                Text(
                    err,
                    style = ScnuType.RowSummary,
                    color = MaterialTheme.colorScheme.error,
                )
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = ScnuInk.Panel.Secondary,
                    )
                    Spacer(Modifier.width(ScnuSpace.xs))
                    Text(
                        "正在读取学生信息…",
                        style = ScnuType.RowSummary,
                        color = ScnuInk.Panel.Secondary,
                    )
                }
            }
        }
    }
}

/** 学院/专业/年级三列 + 班级整行；所有值单行省略，列宽由 weight 固定。 */
@Composable
private fun StudentFacts(info: StudentInfo) {
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(ScnuSpace.m),
        ) {
            // 学院名最长，给更大列宽；年级只有 4 位数字，收窄。
            PanelFact("学院", info.college, Modifier.weight(1.35f))
            PanelFact("专业", info.major, Modifier.weight(1.15f))
            PanelFact("年级", info.grade, Modifier.weight(0.8f))
        }
        Spacer(Modifier.height(ScnuSpace.s))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "班级",
                style = ScnuType.Caption,
                color = ScnuInk.Panel.Secondary,
                maxLines = 1,
            )
            Spacer(Modifier.width(ScnuSpace.xs))
            Text(
                info.clazz.ifBlank { "--" },
                style = ScnuType.RowValue,
                color = ScnuInk.Panel.Text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun PanelFact(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(label, style = ScnuType.Caption, color = ScnuInk.Panel.Secondary, maxLines = 1)
        Spacer(Modifier.height(ScnuSpace.xxs))
        Text(
            value.ifBlank { "--" },
            style = ScnuType.RowValue,
            color = ScnuInk.Panel.Text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 墨面徽章：只用面板内的白色 12% 底，不借用页面强调色。 */
@Composable
private fun PanelBadge(text: String) {
    Box(
        Modifier
            .height(20.dp)
            .clip(ScnuGeometry.CapsuleShape)
            .background(ScnuInk.Panel.Hairline)
            .padding(horizontal = ScnuSpace.xs),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = ScnuType.Caption, color = ScnuInk.Panel.Secondary, maxLines = 1)
    }
}

@Composable
private fun PanelHairline() {
    Box(
        Modifier
            .fillMaxWidth()
            .height(ScnuGeometry.Hairline)
            .background(ScnuInk.Panel.Hairline),
    )
}

/* ─────────────────────────── 个性化 ─────────────────────────── */

/**
 * 个性化：编辑底栏 / 全部功能 / AI 配置 + 凝光与动效开关。
 * 功能排序与隐藏只在 features 页做，本页不重复维护第二份清单。
 * 2.1.0：首页不再有编辑态（生活服务搬到本页），这里删掉「编辑首页」。
 */
/**
 * 账号与服务管理（2.2.13 新增）。
 *
 * 把三样「和我是谁有关」的东西收到一处：账号本身、数据同步、各系统的登录状态。
 * 它们原来散在「个性化」与「我的」底部两处，用户要找一个登录入口得先猜。
 */
@Composable
private fun AccountServicesGroup(nav: NavController) {
    val ctx = LocalContext.current
    // 账号状态的只读投影：只决定摘要写什么、「同步」那行画不画。
    // 从账号页返回时会重建组合，届时自然刷新。
    val cloud = remember { CloudSessionStore.load(ctx) }
    val cloudUser = cloud.session?.user
    val cloudLoggedIn = cloudUser != null
    val cloudLabel = cloudUser?.label.orEmpty()

    // 教务四处系统的连接失败数（2.2.13）。与「教务管理」页同一数据源，
    // 订阅 flow 而不是读一次快照：探活是后台异步回写的，读快照会永远显示旧值。
    val states by SessionRegistry.statesFlow.collectAsState()
    val snapshot by AuthStatusRepository.snapshot.collectAsState()
    val failCount = remember(states, snapshot) { authFailCount(states, snapshot) }

    ScnuGroup(title = "账号与服务管理") {
        // 第 1 行：教务管理。放在最上面是因为它是「能不能用这个 App」的前提，
        // 其余四行都是锦上添花。
        ScnuRow(
            title = "教务管理",
            summary = "教务、课表、学工、图书馆各自的连接状态",
            icon = Icons.AutoMirrored.Filled.MenuBook,
            iconTint = MaterialTheme.colorScheme.primary,
            trailing = {
                CountBadge(failCount)
                Spacer(Modifier.width(ScnuSpace.xs))
                RowChevron()
            },
            onClick = { nav.navigate("auth_status") },
        )
        ScnuDivider(startIndent = IconRowIndent)
        ScnuRow(
            title = "账号管理",
            summary = if (cloudLoggedIn) {
                "${cloudLabel} · 已登录"
            } else {
                "登录 / 注册 · 解锁官方 AI 与多设备同步"
            },
            icon = Icons.Filled.Person,
            iconTint = MaterialTheme.colorScheme.primary,
            trailing = { RowChevron() },
            onClick = { nav.navigate("account") },
        )
        if (cloudLoggedIn) {
            ScnuDivider(startIndent = IconRowIndent)
            ScnuRow(
                title = "云同步",
                summary = "多设备同步课表与待办",
                icon = Icons.Filled.CloudSync,
                iconTint = MaterialTheme.colorScheme.primary,
                trailing = { RowChevron() },
                onClick = { nav.navigate("cloud") },
            )
        }
        ScnuDivider(startIndent = IconRowIndent)
        ScnuRow(
            title = "AI 服务",
            summary = "官方服务、自己配置的模型、用量统计",
            icon = AiIcons.Sparkles,
            iconTint = MaterialTheme.colorScheme.primary,
            trailing = { RowChevron() },
            onClick = { nav.navigate("ai_service") },
        )
        ScnuDivider(startIndent = IconRowIndent)
        ScnuRow(
            title = "信息通知",
            summary = "课程、考试与图书馆提醒",
            icon = Icons.Filled.Notifications,
            iconTint = MaterialTheme.colorScheme.primary,
            trailing = { RowChevron() },
            onClick = { nav.navigate("notifications") },
        )
    }
}

/**
 * 教务四处系统里「确定连不上」的个数（2.2.13）。
 *
 * 只数**确定失败**的三种状态：密码/票据失效（DEAD）、要二次验证（NEED_MFA）、
 * 要重新输密码（NEED_PASSWORD）。
 *
 * `UNKNOWN` 与 `INTERACTIVE` **不计数**：刚装好或刚冷启动时四个系统都还没探活，
 * 那时若把「未知」也算进失败，首页会先弹个「4」再消失 —— 吓人且误导。
 *
 * 返回 >= 2 才值得在界面上提醒（见 [CountBadge] 的调用点）：
 * 单个系统失效是常态（正方过期、学工要二次验证），每次都亮红点会变成狼来了。
 */
private fun authFailCount(
    states: Map<AuthSystem, SessionState>,
    snapshot: AuthStatusSnapshot,
): Int {
    val systems = AuthSystem.entries.map { states[it] ?: SessionState.UNKNOWN }
    val libic = AuthStatusUi.libicState(LibicSession.isLoggedIn, snapshot.libic.lastOutcome)
    return (systems + libic).count { it.isDefiniteFailure() }
}

/** 三种「明确需要用户去重新验证」的状态。 */
private fun SessionState.isDefiniteFailure(): Boolean = when (this) {
    SessionState.DEAD,
    SessionState.NEED_MFA,
    SessionState.NEED_PASSWORD,
    -> true
    SessionState.UNKNOWN,
    SessionState.ALIVE,
    SessionState.INTERACTIVE,
    -> false
}

@Composable
private fun PersonalizeGroup(nav: NavController) {
    // 只剩两个纯视觉开关需要 Context（写偏好），账号那几行已经移到 AccountServicesGroup。
    val ctx = LocalContext.current
    ScnuGroup(title = "个性化") {
        ScnuRow(
            title = "外观与字体",
            summary = "主题色、字号、屏幕版式",
            icon = Icons.Filled.Palette,
            iconTint = MaterialTheme.colorScheme.primary,
            trailing = { RowChevron() },
            onClick = { nav.navigate("personalize") },
        )
        ScnuDivider(startIndent = IconRowIndent)
        ScnuRow(
            title = "编辑底栏",
            icon = Icons.Filled.Tune,
            iconTint = MaterialTheme.colorScheme.primary,
            trailing = { RowChevron() },
            onClick = { nav.navigate("edit_tabs") },
        )
        ScnuDivider(startIndent = IconRowIndent)
        ScnuRow(
            title = "全部功能",
            icon = Icons.Filled.Apps,
            iconTint = MaterialTheme.colorScheme.primary,
            trailing = { RowChevron() },
            onClick = { nav.openFeatureRoute("features", TabPrefs.load(ctx)) },
        )
        ScnuDivider(startIndent = IconRowIndent)
        // 凝光与动效是纯视觉开关：放在个性化末尾，与「编辑…」共用同一张卡。
        ScnuRow(
            title = "凝光轮廓",
            summary = "关闭后不再显示光效",
            icon = Icons.Filled.BlurOn,
            iconTint = MaterialTheme.colorScheme.primary,
            trailing = {
                ScnuCouiSwitch(
                    checked = EffectPrefsState.contour,
                    onCheckedChange = { EffectPrefsState.setContour(it, ctx) },
                )
            },
        )
        ScnuDivider(startIndent = IconRowIndent)
        ScnuRow(
            title = "动效",
            summary = "关闭后减少动画",
            icon = Icons.Filled.Animation,
            iconTint = MaterialTheme.colorScheme.primary,
            trailing = {
                ScnuCouiSwitch(
                    checked = EffectPrefsState.motion,
                    onCheckedChange = { EffectPrefsState.setMotion(it, ctx) },
                )
            },
        )
    }
}

/* ─────────────────────────── 生活服务 / 学校服务 / 川师微生活 ─────────────────────────── */

/**
 * 三份入口清单都搬到 [ServiceCatalog]（2.2.5）：生活广场要读同一份，两处各写一份必然漂移。
 * 本页只负责渲染，不再持有清单。
 *
 * 「川师微生活」2.2.5 起单独成一个板块（[WslGroup]），放在生活服务**之前** ——
 * 用户要求「和学校服务同级，放在学校服务上」。
 */

@Composable
private fun LifeServicesGroup(nav: NavController) {
    val ctx = LocalContext.current
    // 2.2.18：淋浴 / 一卡通 / 住理饮水暂时只给管理员看（`ServiceCatalog.visible`）。
    // 清单本身不动，过滤只在这一层 —— 两套清单必然漂移。
    val admin = remember(ctx) { AdminGate.visible(ctx) }
    ScnuGroup(title = "生活服务") {
        ServiceEntryRows(entries = ServiceCatalog.visible(ServiceCatalog.life, admin), nav = nav, ctx = ctx)
    }
}

@Composable
private fun ServiceGroup(nav: NavController) {
    val ctx = LocalContext.current
    val admin = remember(ctx) { AdminGate.visible(ctx) }
    ScnuGroup(title = "学校服务") {
        ServiceEntryRows(entries = ServiceCatalog.visible(ServiceCatalog.school, admin), nav = nav, ctx = ctx)
    }
}

/**
 * 川师微生活板块（2.2.5）：总入口 + 四个已原生化的子块。
 *
 * 子块直接进各自的原生页，不再先落 `wsl` 的 WebView 大厅 —— 那一步只是为了多一次点击。
 * 未绑定时不隐藏任何一行：点进去由各页自己给绑定引导，避免这里出现「入口按状态消失」的怪象。
 */
@Composable
private fun WslGroup(nav: NavController) {
    val ctx = LocalContext.current
    // 2.2.18：这一组里的四个原生子块（服务大厅 / 智能用电 / 座位预约 / 报修 / 服务监督）
    // 全部保留 —— 收掉的只是服务大厅目录里的「智慧生活」分类，不是这一块。
    ScnuGroup(title = "川师微生活") {
        ServiceEntryRows(entries = ServiceCatalog.wsl, nav = nav, ctx = ctx)
    }
}

/** 一组 [ServiceEntry] 的 56dp 行渲染：站内走 route，外链用「在外部打开」。 */
@Composable
private fun ServiceEntryRows(
    entries: List<ServiceEntry>,
    nav: NavController,
    ctx: android.content.Context,
) {
    entries.forEachIndexed { index, entry ->
        if (index > 0) ScnuDivider(startIndent = IconRowIndent)
        ScnuRow(
            title = entry.label,
            icon = entry.icon,
            iconTint = MaterialTheme.colorScheme.primary,
            trailing = {
                if (entry.route != null) {
                    RowChevron()
                } else {
                    Icon(
                        Icons.AutoMirrored.Filled.OpenInNew,
                        contentDescription = "在外部打开",
                        tint = inkTertiary(),
                        modifier = Modifier.size(20.dp),
                    )
                }
            },
            onClick = {
                if (entry.route != null) {
                    // 站内页一律按「功能入口」语义打开：命中底栏 tab 时复用已有根页
                    nav.openFeatureRoute(entry.route, TabPrefs.load(ctx))
                } else {
                    openInBrowser(ctx, entry.url.orEmpty())
                }
            },
        )
    }
}

private fun openInBrowser(ctx: Context, url: String) {
    try {
        ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    } catch (_: Exception) {
        Toast.makeText(ctx, "没有可打开网页的应用", Toast.LENGTH_SHORT).show()
    }
}

/* ─────────────────────────── 设置 ─────────────────────────── */

/**
 * 调试：只放两个低频入口（诊断日志 / 项目仓库）。
 * 图标取 InkTertiary 降权，与个性化的 Accent 图标分层；外观不在这里，它挂在页头。
 *
 * 2.2.8：标题从「设置」改成「调试」。这一组里没有任何普通用户会用的东西 ——
 * 叫「设置」会让人以为这里是全应用的设置入口（真正的设置在「个性化」），
 * 而它实际只服务排障。可见性判定不变。
 */
@Composable
private fun DebugGroup(nav: NavController) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    // 2.2.4：整组只在管理员测试版出现（判据统一在 `AdminGate.visible`，
    // 见 AdminGate.kt 的说明 —— 2.2.21 起构建期 `ADMIN_TOOLS` 单独就够，
    // 不再叠一层默认关着的 `LocalAdminMode`）。
    // 非管理员版整组不画 —— 留一个空标题比不留更奇怪。
    if (!AdminGate.visible(ctx)) return
    ScnuGroup(title = "调试") {
        ScnuRow(
            title = "诊断日志",
            icon = Icons.Filled.BugReport,
            iconTint = inkTertiary(),
            trailing = { RowChevron() },
            onClick = { nav.navigate("diag") },
        )
        // 2.2.21：公式渲染验收页。放在「调试」里而不是 AI 服务：它是一次性验收工具，
        // 不是用户会用到的功能。
        ScnuDivider(startIndent = IconRowIndent)
        ScnuRow(
            title = "公式预览",
            summary = "看一眼数学公式在聊天里长什么样",
            icon = Icons.Filled.Functions,
            iconTint = inkTertiary(),
            trailing = { RowChevron() },
            onClick = { nav.navigate("ai_latex_preview") },
        )
        ScnuDivider(startIndent = IconRowIndent)
        ScnuRow(
            title = "项目仓库",
            icon = Icons.Filled.Code,
            iconTint = inkTertiary(),
            trailing = {
                Icon(
                    Icons.AutoMirrored.Filled.OpenInNew,
                    contentDescription = "在外部打开",
                    tint = inkTertiary(),
                    modifier = Modifier.size(20.dp),
                )
            },
            onClick = { openRepo(ctx) },
        )
        // 2.2.9：模拟器上等 15 分钟没法验收提醒，这里给三个「试发」。
        // 只在管理员版出现（整组已由 AdminGate 守卫），发的是两分钟后开始的假候选。
        ReminderKind.entries.forEach { kind ->
            ScnuDivider(startIndent = IconRowIndent)
            ScnuRow(
                title = "试发${when (kind) {
                    ReminderKind.COURSE -> "课程提醒"
                    ReminderKind.EXAM -> "考试提醒"
                    ReminderKind.LIBRARY -> "图书馆提醒"
                }}",
                icon = Icons.Filled.Notifications,
                iconTint = inkTertiary(),
                trailing = { RowChevron() },
                onClick = {
                    scope.launch {
                        val ok = ReminderEngine.postTest(ctx, kind)
                        Toast.makeText(
                            ctx,
                            if (ok) "已发送测试提醒" else "发不出去：请检查通知权限",
                            Toast.LENGTH_SHORT,
                        ).show()
                    }
                },
            )
        }
    }
}

/**
 * 项目仓库：本产品的**公开**仓库（Dreamcamellia）。
 *
 * 2.2.22：从私有仓库 `camellia2026/AFP` 改指公开的 `covisionapp` —— 原来那个未登录打开就是 404。
 * 公开仓库只放源码与 README、LICENSE，部署脚本与内部文档不跟过去。
 */
private const val REPO_URL = "https://github.com/camellia2026/covisionapp"

private fun openRepo(ctx: Context) {
    runCatching {
        ctx.startActivity(
            Intent(Intent.ACTION_VIEW, Uri.parse(REPO_URL)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }.onFailure { Toast.makeText(ctx, "没有可用的浏览器", Toast.LENGTH_SHORT).show() }
}

/* ─────────────────────────── 登录状态摘要 ─────────────────────────── */

/**
 * 登录状态卡只回答「整体是否健康」：
 *  ① 主句：一句话说清三个业务系统的整体状态；
 *  ② 健康条：一段一个系统，颜色即状态，只做分布指示；
 *  ③ 底部「查看详情」：系统行、验证与刷新统一进 `auth_status`，本页不内联明细。
 * 整张卡可点，主句与「查看详情」是同一个入口。
 */
/* ─────────────────────────── 行内小件 ─────────────────────────── */

/** 有图标行的分隔线缩进：页内 16 + 图标 24 + 图标后 16 = 56dp。 */
private val IconRowIndent = 56.dp

/** 站内跳转尾随：ChevronRight 20dp，InkTertiary（Hairline 太浅看不见）。 */
@Composable
private fun RowChevron() {
    Icon(
        Icons.Filled.ChevronRight,
        contentDescription = null,
        tint = inkTertiary(),
        modifier = Modifier.size(20.dp),
    )
}

/** InkTertiary 只用于图标降权，不承载正文。 */
@Composable
private fun inkTertiary(): Color =
    MaterialTheme.colorScheme.onSurfaceVariant

/** 卡内文字动作：14sp Accent、48dp 触控区、无容器。 */
@Composable
private fun CardTextAction(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val dark = CouiTheme.isDark
    val source = remember { MutableInteractionSource() }
    Box(
        modifier
            .heightIn(min = ScnuGeometry.TouchTarget)
            .clip(ScnuGeometry.CapsuleShape)
            .couiButtonFeedback(dark, source, true)
            .clickable(
                interactionSource = source,
                indication = null,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(horizontal = ScnuSpace.s),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = ScnuType.RowValue, color = cs.primary, maxLines = 1)
    }
}

/* ─────────────────────────── 页脚 ─────────────────────────── */

/** 页脚触控区高度（组件几何常量）：整块页脚仍收在一行 40dp 内（§9 登记例外）。 */
private val FooterTouchHeight = 40.dp

/**
 * 页脚：一行次级信息。三段 = 版本（不可点）· 检查更新 · 反馈群。
 * 视觉上只有 12sp/InkSecondary 的纯文字：不加按钮、下划线、卡片或分区标题；
 * 段间用「·」分隔，点击反馈只靠水波纹。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProfileFooter() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var checking by remember { mutableStateOf(false) }
    val cs = MaterialTheme.colorScheme

    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Center,
        verticalArrangement = Arrangement.spacedBy(ScnuSpace.xs),
    ) {
        // 三段与分隔都是同一个 40dp 高的盒子，整行高度因此恒等于触控区高度
        Box(
            Modifier.heightIn(min = FooterTouchHeight).padding(horizontal = ScnuSpace.xs),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                "版本 ${BuildConfig.VERSION_NAME}（${BuildConfig.VERSION_CODE}）",
                style = ScnuType.Description,
                color = cs.onSurfaceVariant,
                maxLines = 1,
            )
        }
        FooterDot()
        FooterAction(
            text = "检查更新",
            onClickLabel = "手动检查更新",
            // 检查中：只换这一段文案，三段位置不动，整行不会跳动
            busyText = if (checking) "正在检查更新…" else null,
            enabled = !checking,
        ) {
            scope.launch {
                // 2.2.4：手动检查不再要求先登录 —— 更新清单请求本身不带任何身份
                // （`UpdateManager` 用的是无 Cookie 的客户端），管理员测试版更需要
                // 在没登录教务的情况下也能拉到新包自测。
                checking = true
                val result = UpdateCenter.checkNow(ctx, manual = true)
                checking = false
                val message = when (result) {
                    is UpdateCheck.Available -> null    // 弹窗由 UpdateHost 接管
                    UpdateCheck.UpToDate -> "已是最新版本"
                    // 「未配置」与「检查失败」分开说：前者是构建时没填清单地址，
                    // 后者才是网络或服务端问题。混成一句会让人误以为服务器挂了。
                    UpdateCheck.Disabled -> "当前版本未接入更新服务器"
                    is UpdateCheck.Failed -> "检查失败：" + updateHint(result.cause)
                }
                message?.let { Toast.makeText(ctx, it, Toast.LENGTH_SHORT).show() }
            }
        }
        FooterDot()
        FooterAction(
            text = "反馈群",
            onClickLabel = "复制群号并打开 QQ",
            // 群号不再占屏幕：把它放在无障碍标签里，视力用户点一次即可复制
            contentDescription = "反馈群 ${QqGroup.NUMBER}",
            enabled = true,
        ) { QqGroup.open(ctx) }
    }
}

/** 段分隔：纯装饰的「·」，不进无障碍树。 */
@Composable
private fun FooterDot() {
    Box(
        Modifier.heightIn(min = FooterTouchHeight).padding(horizontal = ScnuSpace.xs),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            "·",
            style = ScnuType.Description,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            modifier = Modifier.clearAndSetSemantics {},
        )
    }
}

/**
 * 页脚可点段：视觉是纯文字，触控区撑到 [FooterTouchHeight]。
 * [busyText] 非空时显示进行中文案（同一动作全流程同名）。
 */
@Composable
private fun FooterAction(
    text: String,
    onClickLabel: String,
    contentDescription: String? = null,
    busyText: String? = null,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val dark = CouiTheme.isDark
    val source = remember { MutableInteractionSource() }
    val descModifier = if (contentDescription == null) {
        Modifier
    } else {
        Modifier.semantics { this.contentDescription = contentDescription }
    }
    Box(
        modifier = Modifier
            .heightIn(min = FooterTouchHeight)
            .clip(ScnuGeometry.CapsuleShape)
            .couiButtonFeedback(dark, source, enabled)
            .clickable(
                interactionSource = source,
                indication = null,
                enabled = enabled,
                onClickLabel = onClickLabel,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(horizontal = ScnuSpace.xs)
            .then(descModifier),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            busyText ?: text,
            style = ScnuType.Description,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}
