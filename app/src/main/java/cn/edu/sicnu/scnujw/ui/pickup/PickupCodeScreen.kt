package cn.edu.sicnu.scnujw.ui.pickup

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.util.Log
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.navigation.NavController
import cn.edu.sicnu.scnujw.BuildConfig
import cn.edu.sicnu.scnujw.core.pickup.ExtractedCode
import cn.edu.sicnu.scnujw.core.pickup.JdCookies
import cn.edu.sicnu.scnujw.core.pickup.JdParcel
import cn.edu.sicnu.scnujw.core.pickup.LocalCodes
import cn.edu.sicnu.scnujw.core.pickup.ParcelItem
import cn.edu.sicnu.scnujw.core.pickup.PickupCodeExtractor
import cn.edu.sicnu.scnujw.core.pickup.PickupCodes
import cn.edu.sicnu.scnujw.core.pickup.PickupNotifyListener
import cn.edu.sicnu.scnujw.core.pickup.PickupCredentialStore
import cn.edu.sicnu.scnujw.core.pickup.PickupParcelCache
import cn.edu.sicnu.scnujw.core.pickup.PickupSites
import cn.edu.sicnu.scnujw.core.pickup.PickupStatusRepository
import cn.edu.sicnu.scnujw.core.pickup.openExternalUrl
import cn.edu.sicnu.scnujw.core.yishoufa.YishoufaSession
import cn.edu.sicnu.scnujw.core.yishoufa.YishoufaSessionStore
import cn.edu.sicnu.scnujw.ui.common.AdminGate
import cn.edu.sicnu.scnujw.ui.common.ScnuAnchorMenu
import cn.edu.sicnu.scnujw.ui.common.ScnuButtonVariant
import cn.edu.sicnu.scnujw.ui.common.ScnuDataCard
import cn.edu.sicnu.scnujw.ui.common.ScnuMenuEntry
import cn.edu.sicnu.scnujw.ui.common.ScnuNotice
import cn.edu.sicnu.scnujw.ui.common.ScnuNoticeTone
import cn.edu.sicnu.scnujw.ui.common.ScnuPage
import cn.edu.sicnu.scnujw.ui.common.ScnuPrimaryButton
import cn.edu.sicnu.scnujw.ui.common.ScnuResumeRefresh
import cn.edu.sicnu.scnujw.ui.common.ScnuScreenHeader
import cn.edu.sicnu.scnujw.ui.common.ScnuTextField
import cn.edu.sicnu.scnujw.ui.common.rememberScnuMenuAnchor
import cn.edu.sicnu.scnujw.ui.common.scnuMenuAnchor
import cn.edu.sicnu.scnujw.ui.common.scnuTopInset
import cn.edu.sicnu.scnujw.ui.theme.ScnuGeometry
import com.itos.coui.effect.couiButtonFeedback
import com.itos.coui.theme.CouiTheme
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpace
import cn.edu.sicnu.scnujw.ui.theme.ScnuType
import cn.edu.sicnu.scnujw.ui.theme.scnuSegmentedButtonColors
import cn.edu.sicnu.scnujw.ui.yishoufa.YishoufaPanel
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.delay



private const val TAG = "PickupCodeScreen"

/**
 * 淘宝 App 的 UA 前缀。小程序 webview 页面（`pages-fast.m.taobao.com/wow/z/uniapp/…`）
 * 按 UA 里有没有 `AliApp(TB/…)` 决定走小程序容器还是只给一个 SSR 加载壳；
 * 版本号取一个近期真实值，太旧也会被服务端降级。
 */
private const val TAOBAO_APP_UA =
    "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) " +
        "Chrome/120.0.0.0 Mobile Safari/537.36 AliApp(TB/10.30.0) WindVane/8.5.0"

/**
 * 六家快递渠道（2.2.2 起由四家扩到六家）。
 *
 * [kind] 说明这一家在 App 里能做到什么：
 *  - [PickupKind.PAGE]：官方 H5 能在应用内渲染（京东、淘宝），取件码与身份码都能看；
 *  - [PickupKind.JUMP]：没有可用网页入口，只能拉 App（拼多多、抖音商城、得物）；
 *  - [PickupKind.LOCAL]：码在本地算/由自有接口出（顺丰），不加载官方页面。
 *
 * 之前这些能力散在 `PickupSites` + 本文件的 `when(tab)` + `PickupCodeExtractor` 三处，
 * 加一家要改三个地方还容易漏；现在把它们收进一张表，加平台只加一条。
 */
internal enum class PickupKind { PAGE, JUMP, LOCAL }

internal enum class PickupTab(
    val label: String,
    val routeValue: String,
    val kind: PickupKind,
    /** 有没有「取件码」这一半；JUMP 类没有，只能跳 App。 */
    val hasCode: Boolean,
) {
    JD("京东", "jd", PickupKind.PAGE, hasCode = true),
    TAOBAO("淘宝", "cainiao", PickupKind.PAGE, hasCode = true),
    SF("顺丰", "sf", PickupKind.LOCAL, hasCode = true),
    PDD("拼多多", "pdd", PickupKind.JUMP, hasCode = false),
    DOUYIN("抖音商城", "douyin", PickupKind.JUMP, hasCode = false),
    DEWU("得物", "dewu", PickupKind.JUMP, hasCode = false),
}

/**
 * 路由参数 → 平台：大小写不敏感；未知 / 缺省返回 null（调用方据此决定去网格而不是猜）。
 *
 * 旧的兼容值 `cainiao` 仍指向淘宝（2.2.1 及之前的路由与磁贴都用它）。
 */
internal fun pickupTabOf(raw: String?): PickupTab? {
    val value = raw?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: return null
    return PickupTab.entries.firstOrNull { it.routeValue == value || it.name.lowercase() == value }
}

/**
 * 平台子页里的两个页签。JUMP 类只有身份码。
 *
 * 2.2.6：顺序与默认值都改成**身份码在前、且默认停身份码**（用户指定）。
 * 显示顺序直接来自 `entries`，所以改声明顺序就是改界面；
 * `routeValue` 一字未动，`pickup/jd?tab=code` 这类旧链接仍然有效。
 */
internal enum class PickupPane(val routeValue: String, val label: String) {
    IDENTITY("identity", "身份码"),
    CODE("code", "取件码"),
    ;

    companion object {
        /** 进平台页默认停在哪个页签。 */
        val DEFAULT = IDENTITY
    }
}

internal fun pickupPaneOf(raw: String?): PickupPane? =
    PickupPane.entries.firstOrNull { it.routeValue == (raw?.trim()?.lowercase() ?: "") }

/**
 * 身份码：各端都以「打开官方页面 / 官方深链」为唯一实现，不自算码、不调私有接口。
 *
 * 京东：`convenient-h5.jd.com/identityCode` 是普通 H5，只认 `pt_key`/`pt_pin` 两个 Cookie，
 * 码 20 分钟有效（1200 秒，2026-11-10 抓包实测，见工作区 `jd_identity_api.md`）。
 * 页面自带完整卡片（手机号/提示/放大按钮）且窄屏会被裁，所以加载后只抽 20 位码与条码图，
 * 用原生卡片显示；抽不到时再回落到整页。
 * 淘宝：淘宝小程序 webview 身份码页；能渲染就显示官方页，不能渲染时用淘宝 App 的
 * `com.taobao.taobao/com.taobao.browser.BrowserActivity` + ACTION_VIEW 拉起，不伪造码。
 * 拼多多：没有可用网页入口，只能深链跳 App 的「取快递-扫码亮灯」页。
 *
 * 页面内的「跳转 App」都放在右上角；首页品牌磁贴另由 `HomeScreen` 直接拉起。
 * 页面底部不放按钮栏，内容区吃满整屏。
 *
 * 2.2.2 改版：路由 `pickup` 不再是「一进来就是京东」的页签页，而是**平台网格**；
 * 点某一家才进平台子页（`pickup/{platform}`），子页顶部两个页签「身份码 / 取件码」（2.2.6 起默认身份码）。
 * 为什么这么拆：原先取件码埋在京东列表每一票的详情里，得逐单打开官方页才看得到，
 * 而身份码在上半屏 —— 用户说的「取件码和身份码不在一起」指的就是这件事。
 */
@Composable
internal fun PickupCodeScreen(
    nav: NavController,
    platform: PickupTab? = null,
    initialPane: PickupPane = PickupPane.DEFAULT,
) {
    if (platform == null) {
        PickupGridScreen(nav)
        return
    }
    PickupPlatformScreen(nav, platform, initialPane)
}

/**
 * 平台网格（route `pickup`）：六张卡，卡上带「待取 N 件」角标。
 *
 * 件数来自 [PickupParcelCache]（上一次在平台子页读到并落盘的快照），不在这里联网：
 * 首页要的是「一眼看有没有件」，逐家联网会让这个入口变成第二个加载页。
 */
@Composable
internal fun PickupGridScreen(nav: NavController) {
    val ctx = LocalContext.current
    // 2.2.6：「取件码」卡**常驻显示**、且移到六宫格**下方**。
    //
    // 2.2.5 把它放在网格上面、且「没有码就整卡不画」，结果是：新装的安装包
    // 既没开通知使用权、也没进过平台子页，卡永远不出现 —— 用户以为这个功能没做。
    // 现在没码也画，给的是「还没有收到取件通知」与开启通知使用权的入口。
    //
    // 键里带 [codesRevision]：之前是无 key 的 `remember`，从平台子页读到新码回来后
    // 这两块仍显示旧值（子页只是下一层目的地，网格页一直在栈里）。
    //
    // 2.2.7：这一份键**同时管六宫格的角标**。2.2.6 只给摘要卡加了键，六张卡上的
    // 「待取 N 件」还是无键 `remember` —— 从子页读完运单返回，卡更新了、角标没更新，
    // 同一屏里两处对不上。
    var codesRevision by remember { mutableStateOf(0) }
    ScnuResumeRefresh { codesRevision++ }
    val pendingCounts = remember(codesRevision) {
        PickupTab.entries.associateWith { tab ->
            PickupParcelCache.load(ctx, tab.routeValue)?.pending?.size
        }
    }
    val codesSummary = remember(codesRevision) {
        PickupCodes.build(loadCached(ctx), LocalCodes.loadAll(ctx))
    }
    val notifyGranted = remember(codesRevision) { PickupNotifyListener.isEnabled(ctx) }
    // 管理员判定算一次（可能读设备号 / Keystore，不该跟着每次重组重算）
    val toolsAdmin = remember(ctx) { AdminGate.visible(ctx) }
    ScnuPage(title = "快递取件", largeTitle = false, onBack = { nav.navigateUp() }) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(
                    start = ScnuGeometry.PageMargin,
                    end = ScnuGeometry.PageMargin,
                    top = scnuTopInset() + ScnuSpace.s,
                    bottom = ScnuSpace.xl,
                ),
            verticalArrangement = Arrangement.spacedBy(ScnuSpace.m),
        ) {
            PickupPlatformGrid(
                pendingCounts = pendingCounts,
                onOpen = { tab -> nav.navigate("pickup/${tab.routeValue}") },
            )
            // 2.2.21：「消息集成」面板。放在这一页（不是埋进取件码列表里）——
            // 排查通知的人是从「快递取件」进来的，一进页就该看到它在不在、收到了什么。
            // 判定与路由、与取件码页那处同一个（`AdminGate.visible`）。
            if (toolsAdmin) {
                NotifyFeedPanel(nav = nav)
            }
            PickupCodesCard(
                summary = codesSummary,
                notifyGranted = notifyGranted,
                onOpen = { nav.navigate("pickup_codes") },
            )
            Text(
                text = "取件码与身份码都在平台页内；抖音商城与得物只提供 App 跳转，" +
                    "官方没有可用的网页取件码。",
                style = ScnuType.Description,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * 「取件码」汇总卡（2.2.5）：一行摘要 + 前几条码的预览，点击进汇总页。
 *
 * 只做预览不走列表：这里放的是「有没有件、码是多少」的一眼确认，
 * 逐条复制与删除都在 `pickup_codes` 页里。
 */
@Composable
private fun PickupCodesCard(
    summary: PickupCodes.Result,
    notifyGranted: Boolean,
    onOpen: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val ctx = LocalContext.current
    // 2.2.7：没有码时整卡不可点。
    //
    // 2.2.6「常驻显示」之后，空态也带着整卡的 `clickable(onOpen)` —— 点一下会进到
    // 一张什么也没有的汇总页，而卡上明明写着「还没有收到取件通知」。空态里唯一该能点的
    // 是下面那个「去开启通知使用权」按钮，它不该被一层可点父容器包着。
    val hasCodes = summary.lines.isNotEmpty()
    ScnuDataCard {
        Column(
            Modifier
                .fillMaxWidth()
                .clickable(enabled = hasCodes, onClickLabel = "查看取件码", onClick = onOpen)
                .padding(ScnuSpace.m),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("取件码", style = ScnuType.RowTitle, color = cs.onSurface, modifier = Modifier.weight(1f))
                // 空态不写「待取 0 件」：数字 0 会让人以为「确实没有件」，而实际是「还没读到」。
                if (hasCodes) {
                    Text(
                        "待取 ${summary.lines.size} 件",
                        style = ScnuType.Description,
                        color = cs.primary,
                    )
                    Spacer(Modifier.width(ScnuSpace.xxs))
                }
                // 空态没有下一层可去，箭头也一并收掉（留着就是一个指向空页的暗示）。
                if (hasCodes) {
                    Icon(
                        Icons.Filled.ChevronRight,
                        contentDescription = null,
                        tint = cs.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            Spacer(Modifier.height(ScnuSpace.xxs))
            if (!hasCodes) {
                // 2.2.6：没码也要说清楚为什么，不能只留一句「尚未读取到」。
                //
                // 2.2.7：分两种情况 —— 「一件都没有」与「有件但码没读到」不是同一件事，
                // 底下那行「某家 N 件待补码」说的是后者，上面要是写「还没有收到取件通知」就自相矛盾。
                Text(
                    if (summary.missing.isEmpty()) {
                        "还没有收到取件通知"
                    } else {
                        "有件到站，但还没读到取件码"
                    },
                    style = ScnuType.RowSummary,
                    color = cs.onSurfaceVariant,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    "开启通知使用权后，京东、淘宝、顺丰、拼多多、抖音商城、得物的到件通知" +
                        "会自动汇总到这里。",
                    style = ScnuType.Caption,
                    color = cs.onSurfaceVariant,
                )
                if (!notifyGranted) {
                    Spacer(Modifier.height(ScnuSpace.xs))
                    ScnuPrimaryButton(
                        text = "去开启通知使用权",
                        onClick = {
                            runCatching {
                                ctx.startActivity(
                                    Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                )
                            }
                        },
                        variant = ScnuButtonVariant.Secondary,
                    )
                }
            } else {
                Text(
                    summary.lines.take(3).joinToString("  ") { it.code },
                    style = ScnuType.RowSummary,
                    color = cs.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (summary.missing.isNotEmpty()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    summary.missing.joinToString(" · ") { "${it.platformLabel} ${it.count} 件待补码" },
                    style = ScnuType.Caption,
                    color = cs.onSurfaceVariant,
                )
            }
        }
    }
}

/**
 * 六宫格：窄屏两列、宽屏三列。
 *
 * 2.2.6：每一行套 `height(IntrinsicSize.Max)`，卡片 `fillMaxHeight()` ——
 * 之前卡片高度各按内容，标签一旦换行，同一行的两张卡下沿就不齐。
 */
@Composable
private fun PickupPlatformGrid(
    pendingCounts: Map<PickupTab, Int?>,
    onOpen: (PickupTab) -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = if (maxWidth < 520.dp) 2 else 3
        Column(verticalArrangement = Arrangement.spacedBy(ScnuSpace.s)) {
            PickupTab.entries.chunked(columns).forEach { row ->
                Row(
                    Modifier.fillMaxWidth().height(androidx.compose.foundation.layout.IntrinsicSize.Max),
                    horizontalArrangement = Arrangement.spacedBy(ScnuSpace.s),
                ) {
                    row.forEach { tab ->
                        PickupPlatformTile(
                            tab = tab,
                            pending = pendingCounts[tab],
                            onClick = { onOpen(tab) },
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                        )
                    }
                    // 末行不满时补空位，避免单个卡片被拉成整行宽
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun PickupPlatformTile(
    tab: PickupTab,
    pending: Int?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    // 2.2.5：卡面补图标。之前只有两行文字，「六家」看起来像六个按钮而不是六个平台。
    val brand = PickupBrand.colorOf(tab)
    //
    // 2.2.6：不再用 `ScnuDataCard`。它自带 `padding(horizontal = CardInset).padding(bottom = CardInset)`
    // （见 `ui/common/ScnuData.kt`），行内又加了一层 `ScnuSpace.m`，于是实际左右 32dp、
    // 上下不对称；文本区只剩 ~42dp，「抖音商城」「拼多多」被迫换行、行高不齐。
    // 自带几何后四边都是 16dp，一个层就够。
    //
    // 2.2.7：把点击反馈补回来。2.2.6 脱钩 `ScnuDataCard` 时顺手把它自带的
    // `couiButtonFeedback` + `indication = null` 一起丢了，于是全 App 的卡都是 COUI 按压、
    // 只有这六张是 Material 水波纹。写法照 `ui/common/ScnuData.kt` 的卡片。
    val source = remember { MutableInteractionSource() }
    val dark = CouiTheme.isDark
    Box(
        modifier
            .fillMaxWidth()
            .clip(ScnuGeometry.CardShape)
            .background(cs.surface)
            .couiButtonFeedback(dark, source, true)
            .clickable(
                interactionSource = source,
                indication = null,
                role = Role.Button,
                onClickLabel = "打开${tab.label}",
                onClick = onClick,
            ),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(ScnuSpace.m),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(ScnuGeometry.IconTile)
                    .clip(ScnuGeometry.InnerShape)
                    .background(brand.copy(alpha = 0.12f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(PickupBrand.iconOf(tab)),
                    contentDescription = null,
                    tint = brand,
                    modifier = Modifier.size(ScnuGeometry.IconSize),
                )
            }
            Spacer(Modifier.width(ScnuSpace.s))
            Column(Modifier.weight(1f)) {
                // 2.2.6：去掉双层内边距后四个字放得下，回到单行；
                // 万一以后加一家名字更长的平台，省略号比换行更容易看出是被截了。
                Text(
                    tab.label,
                    style = ScnuType.RowTitle,
                    color = cs.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(ScnuSpace.xxs))
                Text(
                    text = when {
                        pending == null -> "—"
                        pending == 0 -> "暂无待取"
                        else -> "待取 $pending 件"
                    },
                    style = ScnuType.Description,
                    color = if ((pending ?: 0) > 0) cs.primary else cs.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun PickupPlatformScreen(
    nav: NavController,
    platform: PickupTab,
    initialPane: PickupPane,
) {
    val ctx = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val tab = platform
    var pane by remember(platform, initialPane) { mutableStateOf(initialPane) }
    var creds by remember { mutableStateOf(PickupCredentialStore.load(ctx)) }
    var failure by remember { mutableStateOf<String?>(null) }
    var webView by remember { mutableStateOf<WebView?>(null) }
    var menuOpen by remember { mutableStateOf(false) }

    // 京东页状态
    var jdReload by remember { mutableStateOf(0) }
    var jdCompact by remember { mutableStateOf(true) }
    var jdExtracted by remember { mutableStateOf<ExtractedCode?>(null) }
    var jdPaste by remember { mutableStateOf(false) }
    // 淘宝页：官方身份码页 + 待取件
    var cainiaoReload by remember { mutableStateOf(0) }
    // 身份码页可见后顶栏「横屏出示」才可用
    var cainiaoPageReady by remember { mutableStateOf(false) }
    // 放大（仅京东）：身份码区占满，列表让位；菜鸟改为独立横屏 Activity。
    var expanded by remember { mutableStateOf(false) }
    // 顺丰页：MIMP 短信登录 → 本地身份码 + 校园待取件（不再走官网 WebView）
    var sfReload by remember { mutableStateOf(0) }
    var sfSession by remember { mutableStateOf<YishoufaSession?>(YishoufaSessionStore.load(ctx)) }

    /** 京东抽到码就算登录完成；淘宝以 1011717 页条码可见为准。 */
    val jdReady = jdExtracted != null

    // 顺丰未登录时把首页卡头切到「去登录」；已登录的件数由面板拉取后写回。
    LaunchedEffect(tab, sfSession) {
        if (tab == PickupTab.SF && sfSession == null) {
            PickupStatusRepository.recordSf(false, null)
        }
    }

    BackHandler {
        val wv = webView
        if (wv != null && wv.canGoBack()) wv.goBack() else nav.navigateUp()
    }

    Column(Modifier.fillMaxSize()) {
        ScnuScreenHeader(
            title = tab.label,
            onBack = { nav.navigateUp() },
            actions = {
                // 页签是「取件码」时，刷新/跳 App 这些动作属于身份码那一半，不显示。
                when (if (pane == PickupPane.IDENTITY) tab else null) {
                    null -> Unit
                    PickupTab.JD -> {
                        IconButton(
                            onClick = { expanded = !expanded },
                            enabled = jdReady,
                        ) {
                            Icon(
                                if (expanded) Icons.Filled.FullscreenExit else Icons.Filled.Fullscreen,
                                contentDescription = if (expanded) "退出放大" else "放大查看",
                            )
                        }
                        IconButton(onClick = {
                            expanded = false
                            jdExtracted = null
                            jdReload++
                        }) { Icon(Icons.Filled.Refresh, contentDescription = "刷新") }
                        IconButton(onClick = {
                            if (!openExternalUrl(ctx, PickupSites.jdAppLink())) {
                                failure = "未找到京东 App"
                            }
                        }) { Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = "京东 App 打开") }
                        Box {
                            IconButton(onClick = { menuOpen = true }) {
                                Icon(Icons.Filled.MoreVert, contentDescription = "更多")
                            }
                            DropdownMenu(
                                expanded = menuOpen,
                                onDismissRequest = { menuOpen = false },
                            ) {
                                DropdownMenuItem(
                                    text = {
                                        Text(if (jdCompact && jdExtracted != null) "完整页面" else "只看码")
                                    },
                                    onClick = {
                                        menuOpen = false
                                        jdCompact = !jdCompact
                                    },
                                )
                                val code = jdExtracted?.code
                                if (!code.isNullOrBlank()) {
                                    DropdownMenuItem(
                                        text = { Text("复制码") },
                                        onClick = {
                                            menuOpen = false
                                            clipboard.setText(AnnotatedString(code))
                                        },
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text("粘贴 Cookie") },
                                    onClick = {
                                        menuOpen = false
                                        jdPaste = true
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text("退出登录") },
                                    onClick = {
                                        menuOpen = false
                                        expanded = false
                                        PickupCredentialStore.clear(ctx)
                                        PickupStatusRepository.clearJd()
                                        PickupParcelCache.clear(ctx, "jd")
                                        clearJdCookies()
                                        creds = null
                                        jdExtracted = null
                                        jdReload++
                                    },
                                )
                            }
                        }
                    }

                    PickupTab.TAOBAO -> {
                        IconButton(
                            onClick = {
                                // 横屏脱离上半屏页面组件：独立 Activity 全屏横屏，页面自带官方「放大/返回」在 Activity 内触发。
                                ctx.startActivity(
                                    Intent(ctx, CainiaoCodeLandscapeActivity::class.java),
                                )
                            },
                            enabled = cainiaoPageReady,
                        ) {
                            Icon(
                                Icons.Filled.ScreenRotation,
                                contentDescription = "横屏出示",
                            )
                        }
                        IconButton(onClick = {
                            cainiaoReload++
                        }) {
                            Icon(Icons.Filled.Refresh, contentDescription = "刷新")
                        }
                        IconButton(onClick = {
                            if (!PickupSites.openTaobaoIdentity(ctx)) {
                                failure = "未找到淘宝 App"
                            }
                        }) { Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = "淘宝 App 打开") }
                    }

                    PickupTab.SF -> {
                        IconButton(onClick = { sfReload++ }) {
                            Icon(Icons.Filled.Refresh, contentDescription = "刷新")
                        }
                    }

                    PickupTab.PDD, PickupTab.DOUYIN, PickupTab.DEWU -> Unit
                }
            },
        )

        // JUMP 类（拼多多 / 抖音商城 / 得物）没有「取件码」这一半，页签只有身份码 ——
        // 一个只有单项的分段控件是噪音，整行不画。
        if (tab.hasCode) {
            val panes = PickupPane.entries
            SingleChoiceSegmentedButtonRow(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            ) {
                panes.forEachIndexed { index, item ->
                    SegmentedButton(
                        selected = pane == item,
                        onClick = {
                            pane = item
                            failure = null
                            expanded = false
                            webView = null
                        },
                        shape = SegmentedButtonDefaults.itemShape(
                            index = index,
                            count = panes.size,
                        ),
                        colors = scnuSegmentedButtonColors(),
                        label = { Text(item.label) },
                    )
                }
            }
        }

        failure?.let {
            ScnuNotice(text = it, tone = ScnuNoticeTone.Error)
        }

        Box(Modifier.weight(1f).fillMaxWidth()) {
            // 页签只在「有取件码这一半」时才起作用；JUMP 类两家只有身份码那一段。
            val identity = !tab.hasCode || pane == PickupPane.IDENTITY
            when (tab) {
                PickupTab.JD -> if (identity) {
                    JdContent(
                        creds = creds,
                        reloadTick = jdReload,
                        compact = jdCompact,
                        extracted = jdExtracted,
                        expanded = expanded,
                        paste = jdPaste,
                        onPasteChange = { jdPaste = it },
                        onExtracted = { jdExtracted = it },
                        onReload = {
                            jdExtracted = null
                            jdReload++
                        },
                        onLoggedIn = {
                            creds = it
                            jdPaste = false
                            jdReload++
                        },
                        onFailure = { failure = it },
                        onWebView = { webView = it },
                    )
                } else {
                    // 取件码：只保留运单列表（含每票的取件码），不需要身份码那一半占屏
                    JdParcelSection(creds = creds, reloadTick = jdReload)
                }

                PickupTab.TAOBAO -> TaobaoContent(
                    reloadTick = cainiaoReload,
                    identityPane = identity,
                    onReadyChange = { cainiaoPageReady = it },
                    onWebView = { webView = it },
                )

                PickupTab.SF -> if (identity) {
                    YishoufaPanel(
                        reloadTick = sfReload,
                        onSessionChange = { sfSession = it },
                    )
                } else {
                    // 顺丰的取件码就是它自己的待取件列表；面板里两块都有，
                    // 取件码页签下让面板自己只画列表（面板内部按 launchPane 决定）。
                    YishoufaPanel(
                        reloadTick = sfReload,
                        onSessionChange = { sfSession = it },
                        listOnly = true,
                    )
                }

                PickupTab.PDD -> PinduoduoContent(
                    onJump = {
                        if (!openExternalUrl(ctx, PickupSites.pinduoduoAppLink())) {
                            failure = "未找到拼多多 App"
                        }
                    },
                    title = "打开拼多多身份码",
                    body = "拼多多只提供 App 内身份码。官方网页登录会顶掉 App 登录态" +
                        "（同一账号两端互踢），因此这里只做一键跳转。",
                )

                PickupTab.DOUYIN -> PinduoduoContent(
                    onJump = {
                        if (!openExternalUrl(ctx, PickupSites.douyinAppLink()) &&
                            !openExternalUrl(ctx, PickupSites.DOUYIN_HOME_URL)
                        ) {
                            failure = "未找到抖音"
                        }
                    },
                    title = "打开抖音商城",
                    body = "抖音商城没有网页版取件码：驿站的码只在 App 内出。" +
                        "这里直接跳 App，若未安装则打开官网。",
                )

                PickupTab.DEWU -> PinduoduoContent(
                    onJump = {
                        if (!openExternalUrl(ctx, PickupSites.dewuAppLink()) &&
                            !openExternalUrl(ctx, PickupSites.DEWU_HOME_URL)
                        ) {
                            failure = "未找到得物"
                        }
                    },
                    title = "打开得物",
                    body = "得物没有网页版取件码：驿站的码只在 App 内出。" +
                        "这里直接跳 App，若未安装则打开官网。",
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------
// 京东
// ---------------------------------------------------------------------------

@Composable
private fun JdContent(
    creds: JdCookies?,
    reloadTick: Int,
    compact: Boolean,
    extracted: ExtractedCode?,
    expanded: Boolean,
    paste: Boolean,
    onPasteChange: (Boolean) -> Unit,
    onExtracted: (ExtractedCode?) -> Unit,
    onReload: () -> Unit,
    onLoggedIn: (JdCookies) -> Unit,
    onFailure: (String) -> Unit,
    onWebView: (WebView?) -> Unit,
) {
    if (paste) {
        JdPastePane(
            onSaved = onLoggedIn,
            onBack = { onPasteChange(false) },
        )
        return
    }

    // 抽到码之前（登录/扫码/实人认证）身份码区吃满整屏：确认弹窗不能被半屏卡片挡住；
    // 放大态同理，列表整块不组合。
    val showList = extracted != null && !expanded
    // 放大/还原要作用在官方页自己身上：点它自带的「点击放大/缩小」，不重载页面（否则码会换）
    val pageView = remember { arrayOfNulls<WebView>(1) }
    LaunchedEffect(expanded) {
        pageView[0]?.evaluateJavascript(if (expanded) JD_ZOOM_IN_JS else JD_FIT_JS, null)
    }
    // 抽取重试（最晚 6 秒）跑完仍没有码：按未登录记一笔，首页卡头从旧件数切到「去登录」。
    // 先等过重试窗口再写，避免刚进页就把「已登录」的旧快照踩掉；期间抽到码则本效果被取消。
    LaunchedEffect(extracted) {
        if (extracted != null) return@LaunchedEffect
        delay(7_000)
        PickupStatusRepository.recordJd(false, null)
    }

    Column(Modifier.fillMaxSize()) {
        // 身份码区：渲染逻辑保持原样（提示行 + 官方页 + 缩小卡片）
        Box(if (showList) Modifier.weight(1f).fillMaxWidth() else Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    key(creds, reloadTick) {
                        PickupWebView(
                            url = PickupSites.JD_CODE_URL,
                            modifier = Modifier.fillMaxSize(),
                            cookies = creds?.asCookiePairs().orEmpty(),
                            cookieDomainHost = "convenient-h5.jd.com",
                            onWebView = {
                                pageView[0] = it
                                onWebView(it)
                            },
                            onPageFinished = { view, _ ->
                                // 页面是 SPA，onPageFinished 时 DOM 可能还没渲染完：分几档重试。
                                // 2.2.2 从五档（300/1000/2200/4000/6000）收到两档：
                                // JD_FIT_JS 自己幂等，多跑几次除了让页面反复重排没有收益，
                                // 而重排正是「进页先横后竖」的观感来源。抽码仍然两档都试。
                                longArrayOf(600, 2000).forEach { delay ->
                                    view.postDelayed({
                                        view.evaluateJavascript(JD_FIT_JS, null)
                                        view.evaluateJavascript(PickupCodeExtractor.JS) { raw ->
                                            PickupCodeExtractor.parse(raw)?.let(onExtracted)
                                        }
                                    }, delay)
                                }
                            },
                        )
                    }
                    if (compact && extracted != null) {
                        Surface(
                            Modifier.fillMaxSize(),
                            color = MaterialTheme.colorScheme.background,
                        ) {
                            CompactCodePanel(extracted, big = expanded)
                        }
                    }
                }
            }
        }
        if (showList) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            // 取件列表区：独立一块，和身份码区互不影响
            Box(Modifier.weight(1f).fillMaxWidth()) {
                JdParcelSection(creds = creds, reloadTick = reloadTick)
            }
        }
    }
}

/**
 * 京东待取件列表：官方 H5 `kd.jd.com/express/scannedCopies` 的「我收」页签。
 *
 * 列表页默认落在「我寄」，所以先用 JS 切「我收」再抽卡片（运单号/状态/文案）；
 * 然后逐票打开官方详情页 `orderDetail` 补「取件码 + 驿站」，待取件与已取件共用同一套显示。
 * 全程只渲染官方页面并从 DOM 取字，不调私有接口、不自己算码。
 */
@Composable
private fun JdParcelSection(
    creds: JdCookies?,
    reloadTick: Int,
) {
    val ctx = LocalContext.current
    val cached = remember(reloadTick) { PickupParcelCache.load(ctx, "jd") }
    var cards by remember(reloadTick) { mutableStateOf<List<JdParcel>>(emptyList()) }
    var codes by remember(reloadTick) { mutableStateOf<Map<String, String>>(emptyMap()) }
    var stations by remember(reloadTick) { mutableStateOf<Map<String, String>>(emptyMap()) }
    var arrivals by remember(reloadTick) { mutableStateOf<Map<String, String>>(emptyMap()) }
    var detailOf by remember(reloadTick) { mutableStateOf<String?>(null) }
    var queue by remember(reloadTick) { mutableStateOf<List<String>>(emptyList()) }
    var listReady by remember(reloadTick) { mutableStateOf(false) }
    var detailDone by remember(reloadTick) { mutableStateOf(false) }
    var cachedAt by remember(reloadTick) { mutableStateOf(cached?.savedAt) }

    fun toItem(parcel: JdParcel) = ParcelItem(
        company = "京东快递",
        code = codes[parcel.waybill].orEmpty().ifBlank { parcel.code },
        station = stations[parcel.waybill].orEmpty().ifBlank { parcel.station },
        shelf = "",
        raw = parcel.desc,
        waybill = parcel.waybill,
        arrival = arrivals[parcel.waybill].orEmpty(),
    )

    // 列表和每票的取件码是分步到的：任何一步更新都把最新结果写进缓存，下次先显示。
    LaunchedEffect(cards, codes, stations, arrivals, listReady) {
        if (!listReady) return@LaunchedEffect
        val pendingItems = cards.filter { it.pending }.map(::toItem)
        val pickedItems = cards.filter { it.picked }.map(::toItem)
        if (pendingItems.isEmpty() && pickedItems.isEmpty()) {
            PickupParcelCache.clear(ctx, "jd")
        } else {
            PickupParcelCache.save(ctx, "jd", pendingItems, pickedItems)
        }
    }

    if (!listReady) {
        if (cached != null) {
            // 官方列表页慢/超时时先显示上次读到的运单与取件码。
            ParcelSection(
                pending = cached.pending,
                picked = cached.picked,
                loading = true,
                loaded = true,
                cachedAt = cachedAt,
            )
        } else {
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
                Text(
                    "正在读取京东运单…",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                )
            }
        }
    } else {
        ParcelSection(
            pending = cards.filter { it.pending }.map(::toItem),
            picked = cards.filter { it.picked }.map(::toItem),
            all = cards.map { toItem(it) to it.status },
            cachedAt = cachedAt,
        )
    }

    // 只用来抽数据，不参与显示
    key("jd-parcels", reloadTick) {
        PickupWebView(
            url = PickupSites.JD_LIST_URL,
            modifier = Modifier.size(1.dp),
            cookies = creds?.asCookiePairs().orEmpty(),
            cookieDomainHost = "kd.jd.com",
            onPageFinished = { view, _ ->
                val current = detailOf
                if (current == null) {
                    view.postDelayed({
                        view.evaluateJavascript(PickupCodeExtractor.JD_TAB_RECEIVED_JS, null)
                    }, 900)
                    // 列表是接口渲染的：分几档重试，最后再判定为空
                    longArrayOf(2600, 4200, 6500).forEach { delay ->
                        view.postDelayed({
                            view.evaluateJavascript(PickupCodeExtractor.JD_PARCELS_JS) { raw ->
                                if (delay == 6500L) listReady = true
                                if (cards.isNotEmpty()) return@evaluateJavascript
                                val parsed = PickupCodeExtractor.parseJdParcels(raw)
                                if (parsed.isEmpty()) {
                                    // 到最后一档仍为空：已登录但没有待取件；空列表也要写回，
                                    // 否则首页会一直挂着上一次的旧件数。
                                    if (delay == 6500L) {
                                        PickupStatusRepository.recordJd(true, 0)
                                    }
                                    return@evaluateJavascript
                                }
                                cards = parsed
                                listReady = true
                                cachedAt = null
                                // 待取件数按运单状态汇总后写穿给首页（京东与菜鸟分开计）
                                PickupStatusRepository.recordJd(
                                    true,
                                    parsed.count { it.pending },
                                )
                                // 每票都去详情页补「取件码 + 驿站」：待取件、已取件都按同一套显示
                                val todo = parsed.map { it.waybill }
                                if (todo.isNotEmpty()) {
                                    detailOf = todo.first()
                                    queue = todo.drop(1)
                                    view.loadUrl(PickupSites.jdDetailUrl(todo.first()))
                                }
                            }
                        }, delay)
                    }
                } else {
                    // 详情页：抽「取件码 + 驿站」；页面没渲染完再试一次，最后强制进入下一票
                    detailDone = false
                    fun nextWaybill() {
                        val next = queue.firstOrNull()
                        if (next == null) {
                            detailOf = null
                        } else {
                            queue = queue.drop(1)
                            detailOf = next
                            view.loadUrl(PickupSites.jdDetailUrl(next))
                        }
                    }
                    longArrayOf(1400, 2600).forEach { delay ->
                        view.postDelayed({
                            if (detailDone) return@postDelayed
                            view.evaluateJavascript(PickupCodeExtractor.JD_DETAIL_JS) { raw ->
                                if (detailDone) return@evaluateJavascript
                                val info = PickupCodeExtractor.parseJdDetail(raw)
                                    ?: return@evaluateJavascript
                                detailDone = true
                                codes = codes + (current to info.code)
                                if (info.station.isNotBlank()) {
                                    stations = stations + (current to info.station)
                                }
                                if (info.arrival.isNotBlank()) {
                                    arrivals = arrivals + (current to info.arrival)
                                }
                                nextWaybill()
                            }
                        }, delay)
                    }
                    view.postDelayed({
                        if (!detailDone) {
                            detailDone = true
                            nextWaybill()
                        }
                    }, 4000)
                }
            },
        )
    }
}

/** 兜底：直接粘贴 `pt_key` / `pt_pin`（从浏览器或其他工具拿到时用）。 */
@Composable
private fun JdPastePane(
    onSaved: (JdCookies) -> Unit,
    onBack: () -> Unit,
) {
    val ctx = LocalContext.current
    var ptKey by remember { mutableStateOf("") }
    var ptPin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
    ) {
        Text(
            "京东登录态只需要两条 Cookie：pt_key 与 pt_pin。两者都等同于账号控制权，别外传。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(12.dp))
        ScnuTextField(
            value = ptKey,
            onValueChange = { ptKey = it.trim() },
            label = "pt_key",
            visualTransformation = PasswordVisualTransformation(),
        )
        Spacer(Modifier.height(8.dp))
        ScnuTextField(
            value = ptPin,
            onValueChange = { ptPin = it.trim() },
            label = "pt_pin",
        )
        error?.let {
            Spacer(Modifier.height(8.dp))
            ScnuNotice(text = it, tone = ScnuNoticeTone.Error)
        }
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ScnuPrimaryButton(
                text = "保存",
                onClick = {
                    val cookies = JdCookies(ptKey.trim(), ptPin.trim())
                    if (cookies.ptKey.isBlank() || cookies.ptPin.isBlank()) {
                        error = "两条都要填"
                    } else if (!PickupCredentialStore.save(ctx, cookies)) {
                        error = "本地加密存储不可用，未能保存"
                    } else {
                        onSaved(cookies)
                    }
                },
            )
            ScnuPrimaryButton(
                text = "返回",
                onClick = onBack,
                variant = ScnuButtonVariant.Text,
            )
        }
    }
}

/** 码值单行显示：按可用宽度自动缩字号，避免宽字符（M/W）把码挤出卡片。 */
@Composable
private fun AutoFitCode(text: String, base: Float) {
    val fontScale = LocalDensity.current.fontScale
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        // 0.75 是保守字宽：等宽字体缺失时会回落到比例字体，M/W 更宽，留余量防裁切
        val fitted = (maxWidth.value / (text.length.coerceAtLeast(1) * 0.75f * fontScale))
            .coerceAtMost(base)
            .coerceAtLeast(10f)
        Text(
            text = text,
            color = Color.Black,
            fontFamily = FontFamily.Monospace,
            fontSize = fitted.sp,
            letterSpacing = 0.sp,
            maxLines = 1,
            softWrap = false,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** 只显示身份码本身：条码图（优先页面原图）+ 20 位码。 */
@Composable
private fun CompactCodePanel(extracted: ExtractedCode, big: Boolean = false) {
    Column(
        Modifier.fillMaxSize().padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = Color.White,
            shape = MaterialTheme.shapes.large,
        ) {
            Column(
                Modifier.padding(horizontal = 20.dp, vertical = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    "身份码",
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.Black,
                )
                Spacer(Modifier.height(16.dp))
                extracted.barcode?.let { bitmap ->
                    Image(
                        bitmap = bitmap.asImageBitmap(),
                        contentDescription = "身份码条码",
                        modifier = if (big) {
                            Modifier
                                .fillMaxWidth()
                                .aspectRatio(bitmap.width.toFloat() / bitmap.height.toFloat())
                        } else {
                            Modifier.fillMaxWidth().heightIn(max = 280.dp)
                        },
                        contentScale = if (big) ContentScale.FillWidth else ContentScale.Fit,
                    )
                    Spacer(Modifier.height(16.dp))
                }
                if (extracted.code.isNotEmpty()) {
                    AutoFitCode(extracted.code, base = if (big) 24f else 20f)
                    Spacer(Modifier.height(8.dp))
                }
                Text(
                    "20 分钟内有效，请勿分享",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFF888888),
                )
            }
        }
    }
}

/** 只清京东的两条登录 Cookie：`removeAllCookies` 会顺手把淘宝/菜鸟的登录态一起清掉。 */
private fun clearJdCookies() {
    val manager = CookieManager.getInstance()
    listOf("pt_key", "pt_pin").forEach { name ->
        manager.setCookie("https://www.jd.com", "$name=; domain=.jd.com; path=/; max-age=0")
    }
    manager.flush()
}

// ---------------------------------------------------------------------------
// 淘宝
// ---------------------------------------------------------------------------

@Composable
private fun TaobaoContent(
    reloadTick: Int,
    onReadyChange: (Boolean) -> Unit,
    onWebView: (WebView?) -> Unit,
    /** 2.2.2：取件码页签下只画下半屏的待取列表，不加载身份码 WebView。 */
    identityPane: Boolean = true,
) {
    val ctx = LocalContext.current
    // 官方页慢/超时时先显示上一次成功读到的列表；刷新成功后覆盖。
    val cached = remember { PickupParcelCache.load(ctx, "cainiao") }
    var pageView by remember { mutableStateOf<WebView?>(null) }
    var pageReady by remember { mutableStateOf(false) }
    var loginVisible by remember { mutableStateOf(false) }
    var taobaoFallback by remember { mutableStateOf(false) }
    var triedLegacy by remember(reloadTick) { mutableStateOf(false) }
    var pending by remember(reloadTick) { mutableStateOf(cached?.pending.orEmpty()) }
    var picked by remember(reloadTick) { mutableStateOf(cached?.picked.orEmpty()) }
    // 待取列表至少解析过一轮；「还没加载」不能记成 0 件
    var pendingLoaded by remember(reloadTick) { mutableStateOf(cached != null) }
    var parcelsLoading by remember(reloadTick) { mutableStateOf(cached != null) }
    var parcelsError by remember(reloadTick) { mutableStateOf<String?>(null) }
    var parcelsView by remember { mutableStateOf<WebView?>(null) }
    var cachedAt by remember(reloadTick) { mutableStateOf(cached?.savedAt) }
    // 身份码页可见，或已确认只能拉起淘宝 App：下半屏列表都可以显示。
    val showList = pageReady || taobaoFallback
    val readyChanged = rememberUpdatedState(onReadyChange)

    // 写穿给首页：未登录记未登录；登录后列表读到之前 pending 记 null，不把旧件数踩成 0。
    LaunchedEffect(showList, pendingLoaded, pending.size) {
        if (showList) {
            PickupStatusRepository.recordCainiao(true, if (pendingLoaded) pending.size else null)
        } else {
            PickupStatusRepository.recordCainiao(false, null)
        }
    }
    LaunchedEffect(pageReady) { readyChanged.value(pageReady) }
    // 从整屏切成上下两栏后视口高度变了，再滚一次把条码放回上半屏中间。
    LaunchedEffect(pageReady) {
        if (pageReady) {
            delay(300)
            pageView?.evaluateJavascript(PickupCodeExtractor.TAOBAO_FOCUS_JS, null)
        }
    }

    // 淘宝身份码页：1011717 是 CSR 小程序页，可能只出加载壳/登录页。
    // 码出现即分栏；12 秒仍空白/加载/报错，或 25 秒仍在登录页，给淘宝 App 兜底。
    LaunchedEffect(pageView, reloadTick) {
        val view = pageView ?: return@LaunchedEffect
        var lastCode = false
        var noCodeTicks = 0
        while (true) {
            runCatching {
                view.evaluateJavascript(PickupCodeExtractor.TAOBAO_STATE_JS) { raw ->
                    val state = PickupCodeExtractor.parseTaobaoState(raw) ?: return@evaluateJavascript
                    pageReady = state.ready
                    loginVisible = state.loginVisible
                    if (state.codeVisible) {
                        noCodeTicks = 0
                        taobaoFallback = false
                        if (!lastCode) {
                            view.evaluateJavascript(PickupCodeExtractor.TAOBAO_FOCUS_JS, null)
                        }
                    } else {
                        noCodeTicks++
                        val blank = state.error || state.loading || state.bodyLen < 50
                        if (!state.loginVisible && blank && noCodeTicks >= 12) {
                            if (!triedLegacy) {
                                // 1011717 出不了页面时先换旧入口 1100410 再试一次。
                                triedLegacy = true
                                noCodeTicks = 0
                                view.loadUrl(PickupSites.TAOBAO_IDENTITY_LEGACY_URL)
                            } else {
                                taobaoFallback = true
                            }
                        }
                        if (state.loginVisible && noCodeTicks >= 25) {
                            taobaoFallback = true
                        }
                    }
                    lastCode = state.codeVisible
                }
            }
            delay(1_000)
        }
    }

    // 顶部「横屏出示」不再操作上半屏页内按钮：独立 Activity 全屏横屏后，
    // 由官方页自己的「放大/返回」进入官方 rotate 布局。

    // 待取列表：官方页异步渲染，不能「抽一次就结束」。
    // 30 秒内每 2 秒轮询、之后每 5 秒，晚到的件也能出现；8 秒仍为空先给空态，但不停止轮询。
    LaunchedEffect(parcelsView, pageReady, reloadTick) {
        val view = parcelsView ?: return@LaunchedEffect
        if (!pageReady) return@LaunchedEffect
        if (!pendingLoaded) parcelsLoading = true
        var elapsed = 0
        var tabClicked = false
        var pickedLoaded = false
        var busyPicked = false
        fun loadPicked() {
            if (pickedLoaded) return
            pickedLoaded = true
            busyPicked = true
            view.evaluateJavascript(PickupCodeExtractor.CAINIAO_TAB_PICKED_JS) { tab ->
                if (BuildConfig.DEBUG) Log.d(TAG, "cainiao picked tab: ${tab?.take(80)}")
            }
            view.postDelayed({
                view.evaluateJavascript(PickupCodeExtractor.CAINIAO_PARCELS_JS) { raw ->
                    val freshPicked = PickupCodeExtractor.parseParcels(raw)
                    picked = freshPicked
                    cachedAt = null
                    if (pending.isEmpty() && freshPicked.isEmpty()) {
                        PickupParcelCache.clear(ctx, "cainiao")
                    } else {
                        PickupParcelCache.save(ctx, "cainiao", pending, freshPicked)
                    }
                    view.postDelayed({
                        view.evaluateJavascript(PickupCodeExtractor.CAINIAO_TAB_PENDING_JS, null)
                        busyPicked = false
                    }, 600)
                }
            }, 1_500)
        }
        var lastReload = -100
        while (true) {
            if (view.url?.contains("login", ignoreCase = true) == true) {
                parcelsLoading = false
                pendingLoaded = true
                parcelsError = "登录已失效，请在身份码页重新登录"
                return@LaunchedEffect
            }
            view.evaluateJavascript(PickupCodeExtractor.CAINIAO_PARCELS_STATE_JS) { stateRaw ->
                val state = PickupCodeExtractor.parseCainiaoParcelsState(stateRaw)
                val ready = state != null && state.hasTab && !state.error
                if (ready) {
                    if (!tabClicked) {
                        view.evaluateJavascript(PickupCodeExtractor.CAINIAO_TAB_PENDING_JS) { tab ->
                            if (BuildConfig.DEBUG) Log.d(TAG, "cainiao pending tab: ${tab?.take(80)}")
                        }
                        tabClicked = true
                    }
                    if (!busyPicked) {
                        view.evaluateJavascript(PickupCodeExtractor.CAINIAO_PARCELS_JS) { raw ->
                            val parsed = PickupCodeExtractor.parseParcels(raw)
                            if (BuildConfig.DEBUG) Log.d(TAG, "cainiao pending parcels: ${parsed.size} (t=$elapsed)")
                            if (parsed.isNotEmpty()) {
                                pending = parsed
                                pendingLoaded = true
                                parcelsLoading = false
                                parcelsError = null
                                cachedAt = null
                                PickupParcelCache.save(ctx, "cainiao", parsed, picked)
                                loadPicked()
                            } else if (!pendingLoaded && elapsed >= 8) {
                                // 官方页已正常渲染但确实没有待取件：先给空态，循环继续。
                                pendingLoaded = true
                                parcelsLoading = false
                                loadPicked()
                            }
                        }
                    }
                } else if (elapsed - lastReload >= 15 &&
                    (((state?.error == true) || state == null) && elapsed >= 6 ||
                        (state != null && !state.hasTab && state.bodyLen < 50 && elapsed >= 12) ||
                        (state != null && !state.hasTab && elapsed >= 20))
                ) {
                    // 官方页偶发「接口超时」/白页：列表为空但确实有件，重载页面再抽。
                    // 页面首次加载可能要 10 秒以上，不能 6 秒就 reload，否则会一直打断首屏。
                    lastReload = elapsed
                    tabClicked = false
                    busyPicked = false
                    parcelsLoading = true
                    parcelsError = null
                    if (BuildConfig.DEBUG) {
                        Log.d(
                            TAG,
                            "cainiao page retry: error=${state?.error} hasTab=${state?.hasTab} len=${state?.bodyLen}",
                        )
                    }
                    view.reload()
                }
                if (elapsed >= 30 && !pendingLoaded) {
                    pendingLoaded = true
                    parcelsLoading = false
                    if (parcelsError == null) parcelsError = "页面加载超时，点右上角刷新重试"
                }
            }
            delay(if (elapsed < 30) 2_000 else 5_000)
            elapsed += 2
        }
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            // 上半屏：淘宝官方身份码页原样显示，码的刷新交给页面自己；不再盖原生卡。
            // 取件码页签下不加载这一半 —— 它是整页最重的 WebView，没必要为看列表跑起来。
            if (identityPane) Box(Modifier.weight(1f).fillMaxWidth()) {
                key("identity", reloadTick) {
                    PickupWebView(
                        url = PickupSites.TAOBAO_IDENTITY_URL,
                        modifier = Modifier.fillMaxSize(),
                        taobaoApp = true,
                        onWebView = {
                            pageView = it
                            onWebView(it)
                        },
                    )
                }
                if (taobaoFallback && !pageReady) {
                    Surface(
                        Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .padding(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = MaterialTheme.shapes.medium,
                        tonalElevation = 3.dp,
                    ) {
                        Column(Modifier.padding(14.dp)) {
                            Text(
                                "淘宝身份码在 App 内未渲染",
                                style = MaterialTheme.typography.titleSmall,
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "可在淘宝 App 内打开；待取列表仍可正常使用。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.height(8.dp))
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                ScnuPrimaryButton(
                                    text = "在淘宝 App 打开",
                                    onClick = { PickupSites.openTaobaoIdentity(ctx) },
                                    modifier = Modifier.weight(1f),
                                )
                                ScnuPrimaryButton(
                                    text = "重试",
                                    onClick = {
                                        taobaoFallback = false
                                        pageView?.reload()
                                    },
                                    modifier = Modifier.weight(1f),
                                    variant = ScnuButtonVariant.Text,
                                )
                            }
                        }
                    }
                }
            }
            if (identityPane && loginVisible && !pageReady) {
                Text(
                    "请在官方页完成登录；如页面无法加载，可在淘宝 App 打开身份码",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                )
            }
            if (showList || !identityPane) {
                if (identityPane) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
                // 下半屏：待取/已取列表，独立一块，不跟身份码挤同一布局
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    ParcelSection(
                        pending = pending,
                        picked = picked,
                        loading = parcelsLoading,
                        loaded = pendingLoaded,
                        error = parcelsError,
                        cachedAt = cachedAt,
                    )
                }
            }
        }
        // 待取包裹页只用来抽数据，不参与显示；身份码页可见后（或直接看取件码时）才加载。
        if (showList || !identityPane) {
            key("parcels", reloadTick, showList) {
                PickupWebView(
                    url = PickupSites.TAOBAO_PARCELS_URL,
                    modifier = Modifier.size(1.dp),
                    taobaoApp = true,
                    onWebView = { parcelsView = it },
                    onPageFinished = { _, url ->
                        if (url.contains("login", ignoreCase = true)) {
                            parcelsLoading = false
                            pendingLoaded = true
                            parcelsError = "登录已失效，请在身份码页重新登录"
                        }
                    },
                )
            }
        }
    }
}

private fun cacheTime(at: Long): String =
    android.text.format.DateFormat.format("HH:mm", at).toString()

@Composable
private fun ParcelSection(
    pending: List<ParcelItem>,
    picked: List<ParcelItem>,
    loading: Boolean = false,
    loaded: Boolean = true,
    error: String? = null,
    /** 非空表示当前列表来自本地缓存，显示「缓存 HH:mm」，刷新成功后由调用方清空。 */
    cachedAt: Long? = null,
    /** 「全部」视图的行与状态文案；菜鸟默认是待取 + 已取，京东用官方状态。 */
    all: List<Pair<ParcelItem, String?>> = pending.map { it to "待取" } + picked.map { it to "已取" },
) {
    var filter by remember { mutableStateOf(ParcelFilter.PENDING) }
    var menuOpen by remember { mutableStateOf(false) }
    val menuAnchor = rememberScnuMenuAnchor()
    val rows = when (filter) {
        ParcelFilter.PENDING -> pending.map { it to null }
        ParcelFilter.PICKED -> picked.map { it to null }
        ParcelFilter.ALL -> all
    }.distinctBy { it.first.displayKey }

    // 列表区是内容容器：铺 surface（白），与页面 background（灰）分层
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box {
                    Row(
                        Modifier
                            .scnuMenuAnchor(menuAnchor)
                            .clickable { menuOpen = true },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(filter.label, style = MaterialTheme.typography.titleMedium)
                        Icon(
                            Icons.Filled.ArrowDropDown,
                            contentDescription = "切换包裹状态",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
                Text(
                    when {
                        error != null -> "读取失败"
                        cachedAt != null -> "${rows.size} 件 · 缓存 ${cacheTime(cachedAt)}"
                        loading || !loaded -> "读取中"
                        else -> "${rows.size} 件"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            ScnuAnchorMenu(
                expanded = menuOpen,
                onDismissRequest = { menuOpen = false },
                anchor = menuAnchor,
                headerText = "包裹状态",
                items = ParcelFilter.entries.map { item ->
                    // 当前值由触发标题表达，菜单项不画选中框
                    ScnuMenuEntry(id = item.id, label = item.label)
                },
                onSelect = { id ->
                    filter = ParcelFilter.entries.firstOrNull { it.id == id } ?: ParcelFilter.PENDING
                },
            )
            Spacer(Modifier.height(6.dp))
            LazyColumn(
                Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (rows.isEmpty()) {
                    item {
                        when {
                            error != null -> EmptyHint("读取失败：$error")
                            loading || !loaded -> EmptyHint("正在读取…")
                            else -> EmptyHint("暂无${filter.label}")
                        }
                    }
                } else {
                    items(rows) { (parcel, status) -> ParcelCard(parcel, status) }
                }
            }
        }
    }
}

private enum class ParcelFilter(val id: String, val label: String) {
    PENDING("pending", "待取件"),
    ALL("all", "全部"),
    PICKED("picked", "已取件"),
}

@Composable
private fun EmptyHint(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun ParcelCard(parcel: ParcelItem, status: String? = null) {
    Surface(
        Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = MaterialTheme.shapes.medium,
    ) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    parcel.company.ifBlank { "快递" },
                    style = MaterialTheme.typography.titleSmall,
                )
                if (status != null) {
                    Spacer(Modifier.width(6.dp))
                    Text(
                        status,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.weight(1f))
                if (parcel.code.isNotBlank()) {
                    Text(
                        parcel.code,
                        style = MaterialTheme.typography.titleSmall,
                        fontFamily = FontFamily.Monospace,
                    )
                }
            }
            if (parcel.waybill.isNotBlank()) {
                Text(
                    "运单：${parcel.waybill}",
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (parcel.station.isNotBlank()) {
                Text(
                    "驿站：${parcel.station}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (parcel.arrival.isNotBlank()) {
                Text(
                    parcel.arrival,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (parcel.shelf.isNotBlank()) {
                Text(
                    "货架：${parcel.shelf}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (parcel.code.isBlank() && parcel.station.isBlank() && parcel.shelf.isBlank()) {
                Text(
                    parcel.raw,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3,
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------
// 拼多多
// ---------------------------------------------------------------------------

@Composable
private fun PinduoduoContent(
    onJump: () -> Unit,
    title: String = "打开拼多多身份码",
    body: String = "拼多多只提供 App 内身份码。官方网页登录会顶掉 App 登录态" +
        "（同一账号两端互踢），因此这里只做一键跳转。",
) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
    ) {
        PickupJumpCard(title = title, body = body, onClick = onJump)
    }
}

/** 跳转 App 的通用卡片：三端传各自的深链与文案即可复用。 */
@Composable
private fun PickupJumpCard(
    title: String,
    body: String,
    onClick: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        color = MaterialTheme.colorScheme.primaryContainer,
        shape = MaterialTheme.shapes.large,
    ) {
        Row(
            Modifier.padding(horizontal = 20.dp, vertical = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                Icons.AutoMirrored.Filled.OpenInNew,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    body,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------
// 通用
// ---------------------------------------------------------------------------

/** 官方 H5 承载：开 JS / DOM Storage / 第三方 Cookie，页面外协议一律吞掉，不跳出本页。 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun PickupWebView(
    url: String,
    modifier: Modifier = Modifier.fillMaxSize(),
    cookies: List<Pair<String, String>> = emptyList(),
    cookieDomainHost: String? = null,
    /** 官网按 UA 分流：顺丰等移动版页面要用手机 UA + device-width，桌面 UA 会拿到 1280 版心。 */
    mobile: Boolean = false,
    /**
     * 淘宝小程序页（1011717）按 UA 分流：普通 WebView UA 只会拿到加载壳。
     * 传 true 时用淘宝 App 的 UA 前缀，页面才走它自己的小程序容器分支。
     */
    taobaoApp: Boolean = false,
    onWebView: (WebView?) -> Unit = {},
    onPageFinished: (WebView, String) -> Unit = { _, _ -> },
) {
    val latestFinished by rememberUpdatedState(onPageFinished)
    val disposed = remember { AtomicBoolean(false) }
    val holder = remember { arrayOfNulls<WebView>(1) }

    DisposableEffect(Unit) {
        onDispose {
            disposed.set(true)
            holder[0]?.apply {
                stopLoading()
                destroy()
            }
            holder[0] = null
            onWebView(null)
        }
    }

    AndroidView(
        modifier = modifier,
        factory = { viewCtx ->
            WebView(viewCtx).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                )
                setBackgroundColor(android.graphics.Color.WHITE)
                settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = true
                    databaseEnabled = true
                    mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                    setSupportMultipleWindows(false)
                    if (taobaoApp) {
                        // 淘宝小程序页靠 UA 里的 `AliApp(TB/…)` 判断容器；给普通 UA
                        // 就只有 SSR 壳、没有码（2.2.2 用户反馈的「淘宝身份码不出来」）。
                        userAgentString = TAOBAO_APP_UA
                        useWideViewPort = true
                        loadWithOverviewMode = true
                    } else if (mobile) {
                        userAgentString =
                            "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 " +
                                "(KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"
                        useWideViewPort = false
                        loadWithOverviewMode = false
                    } else {
                        // 京东身份码页按固定版心排版，不缩放窄屏右侧会被裁
                        useWideViewPort = true
                        loadWithOverviewMode = true
                    }
                    // 京东页是固定宽卡片：交给 JD_FIT_JS 一次性缩到视口，关掉用户缩放
                    // （双指缩放会让卡片又变成横向宽幅，条码更难对）。
                    setSupportZoom(mobile)
                    builtInZoomControls = true
                    displayZoomControls = false
                }
                CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                if (cookies.isNotEmpty()) {
                    val manager = CookieManager.getInstance()
                    val host = cookieDomainHost ?: Uri.parse(url).host.orEmpty()
                    cookies.forEach { (name, value) ->
                        manager.setCookie("https://www.jd.com", "$name=$value; domain=.jd.com; path=/")
                        if (host.isNotBlank()) {
                            manager.setCookie("https://$host", "$name=$value; path=/")
                        }
                    }
                    manager.flush()
                }
                webViewClient = object : WebViewClient() {
                    override fun onPageFinished(view: WebView, finishedUrl: String) {
                        super.onPageFinished(view, finishedUrl)
                        if (!disposed.get() && view.isAttachedToWindow) {
                            latestFinished(view, finishedUrl)
                        }
                    }

                    override fun shouldOverrideUrlLoading(
                        view: WebView,
                        request: WebResourceRequest,
                    ): Boolean {
                        val scheme = request.url.scheme?.lowercase()
                        if (scheme == "http" || scheme == "https") return false
                        // 页面自己会尝试唤起原生 App（openapp.jdmobile://、tbopen:// 等）：
                        // 在承载页里必须吞掉，否则一点就跳出本页；跳 App 走右上角按钮。
                        return true
                    }
                }
                loadUrl(url)
                holder[0] = this
                onWebView(this)
            }
        },
    )
}

/** 官方页自带的「点击放大」：整屏时把条码换成页面原生的大尺寸（width 2）。 */
private const val JD_ZOOM_IN_JS = """
(function(){
  try{
    var all = document.querySelectorAll('*');
    for (var i = 0; i < all.length; i++) {
      var el = all[i];
      if (el.children.length === 0 && (el.innerText || '').indexOf('点击放大') >= 0) {
        el.click(); return 'ok';
      }
    }
  }catch(e){}
  return 'no';
})();
"""

/**
 * 官方身份码页按固定版心排版（窄于 390dp 的屏会右侧被裁）：
 * 先替用户点「点击缩小」，再按实际内容宽度把整页缩到屏宽。
 */
private const val JD_FIT_JS = """
(function(){
  try{
    // 2.2.2：只做一次（window.__jdFitted）。以前每次调用都会再点一次「点击缩小」、
    // 每 200~300ms 重排一次视口 —— 宽幅首屏被反复缩放，看起来就是「横屏闪成竖屏」。
    if (window.__jdFitted) return 'done';
    var clicked=false;
    var all=document.querySelectorAll('*');
    for(var i=0;i<all.length;i++){
      var el=all[i];
      if(el.children.length===0 && (el.innerText||'').indexOf('点击缩小')>=0){
        el.click(); clicked=true; break;
      }
    }
    var d=document.documentElement;
    var vw=window.innerWidth||d.clientWidth||0;
    var w=Math.max(d.scrollWidth||0, document.body.scrollWidth||0);
    if(vw>0 && w>vw+1){ d.style.zoom=String(vw/w); }
    window.__jdFitted=true;
    return clicked?'ok':'no';
  }catch(e){ return 'err'; }
})();
"""
