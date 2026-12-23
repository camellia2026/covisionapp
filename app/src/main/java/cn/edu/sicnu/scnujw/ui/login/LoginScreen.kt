package cn.edu.sicnu.scnujw.ui.login

import androidx.compose.foundation.clickable
import cn.edu.sicnu.scnujw.ui.common.ScnuDivider
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.navigation.NavController
import cn.edu.sicnu.scnujw.BuildConfig
import cn.edu.sicnu.scnujw.core.auth.LocalAdminMode
import cn.edu.sicnu.scnujw.ui.ai.CamelliaWilt
import cn.edu.sicnu.scnujw.ui.common.ScnuButtonVariant
import cn.edu.sicnu.scnujw.ui.common.ScnuPrimaryButton
import cn.edu.sicnu.scnujw.ui.theme.CamelliaBrand
import cn.edu.sicnu.scnujw.ui.theme.ColorStyle
import cn.edu.sicnu.scnujw.ui.theme.ColorStyleState
import cn.edu.sicnu.scnujw.ui.theme.LocalScnuMotion
import cn.edu.sicnu.scnujw.ui.theme.PetalWash
import cn.edu.sicnu.scnujw.ui.common.rememberTwoPane
import cn.edu.sicnu.scnujw.ui.theme.ScnuGeometry
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpace
import cn.edu.sicnu.scnujw.ui.theme.ScnuType
import cn.edu.sicnu.scnujw.ui.theme.SyncSystemBars
import cn.edu.sicnu.scnujw.ui.theme.ThemeModeState
import cn.edu.sicnu.scnujw.ui.theme.camelliaPetalWash
import com.itos.coui.scroll.couiVerticalScroll

/**
 * 登录唯一通道：应用内官方页（CAS + MFA 全程在 WebView 内完成）。
 * 登录成功后由 AuthWebViewScreen 统一回灌 CAS 票据与各域 Cookie，
 * 之后 zhxg / jwcxk 可静默换票，无需二次 WebView。
 *
 * 版式（2.2.0 山茶花）：**浅色花瓣纸底** → 大标题 → 登录卡 → 页脚。
 *
 * 为什么从「深色墨面」改成浅色：旧版整页深绿是为了让登录卡浮起来，
 * 但在山茶花口径下，页底本身就是视觉主角（花瓣白 + 两团极淡粉晕），
 * 深色块会把整个首屏压死、也与白瓣的轻盈气质相反。
 * 只有在用户选了非山茶花配色时，才回落到与配色同源的墨面，保持对比度不变。
 */
@Composable
fun LoginScreen(nav: NavController) {
    val ctx = LocalContext.current
    val camellia = ColorStyleState.style == ColorStyle.CAMELLIA
    // 山茶花用浅色页底（状态栏深色图标）；其余配色沿用墨面（浅色图标）。
    SyncSystemBars(darkTheme = ThemeModeState.isDark, forceLightStatusIcons = !camellia)
    val cs = MaterialTheme.colorScheme
    val login: () -> Unit = {
        nav.navigate("auth?system=zf&mode=full&ret=home")
    }
    // 管理员本地测试：不联网、不建会话，只把 AppScaffold 的登录门禁打开。
    // 2.1.x 是管理员本地测试版，两个按钮都常驻（正式分发前必须移除，见 主线.md 里程碑）。
    val adminLogin: () -> Unit = {
        LocalAdminMode.enable(ctx)
        nav.navigate("home") { popUpTo(nav.graph.id) { inclusive = false } }
    }
    // 2.2.13：Dreamcamellia 账号入口。它**不是**进 App 的另一条路 ——
    // 教务登录仍是唯一门禁（AppScaffold 的 loggedIn 只看教务会话）。
    // 这一行只是把「有账号的人可以先去登录」这件事说出来，
    // 原来占这个位置的是「管理员登录（本地测试）」按钮。
    val openAccount: () -> Unit = { nav.navigate("account") }

    // 两种页底：山茶花是花瓣白（带两团粉/叶晕），其余仍用墨面 + 右上柔光。
    val pageModifier = if (camellia) {
        Modifier.fillMaxSize().camelliaPetalWash(PetalWash.Strength.Hero)
    } else {
        Modifier
            .fillMaxSize()
            .background(CamelliaBrand.LeafBackdropDeep)
    }
    val titleColor = if (camellia) cs.onBackground else CamelliaBrand.PanelText
    val mutedColor = if (camellia) cs.onSurfaceVariant else CamelliaBrand.PanelSecondary

    Column(pageModifier.imePadding()) {
        if (rememberTwoPane()) {
            // 平板：左品牌、右登录卡。手机仍是单列居中。
            Row(
                Modifier
                    .fillMaxWidth()
                    .weight(1f),
            ) {
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .padding(start = 72.dp, end = ScnuSpace.l),
                    verticalArrangement = Arrangement.Center,
                ) {
                    // 平板（2.2.18）：版式不动 —— 仍然是「左品牌 / 右登录卡」的左右分栏，
                    // 花留在左栏原来的位置（标题上方、左对齐），只是换成同一朵 `CamelliaWilt`
                    // 并放大到 160dp（真机反馈 120dp 还不够大）。**不要**把它改成居中或挪到标题旁边：
                    // 左边这一栏就是品牌区，花是它的一部分。
                    CamelliaBlossom(size = 160.dp)
                    Spacer(Modifier.height(ScnuSpace.m))
                    Text(
                        text = "玩转川狮",
                        style = ScnuType.PageTitleHome,
                        color = titleColor,
                    )
                    Spacer(Modifier.height(ScnuSpace.xxs))
                    Text(
                        text = "CoVision · 川师校园生活",
                        style = ScnuType.RowSummary,
                        color = mutedColor,
                    )
                    Spacer(Modifier.height(ScnuSpace.l))
                    Text(
                        text = "登录后自动同步课表、成绩、考试与图书馆借阅",
                        style = ScnuType.Description,
                        color = mutedColor,
                        modifier = Modifier.widthIn(max = 340.dp),
                    )
                }
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .couiVerticalScroll(rememberScrollState())
                        .padding(horizontal = 72.dp),
                    verticalArrangement = Arrangement.Center,
                ) {
                    LoginCard(
                        modifier = Modifier.widthIn(max = 420.dp).fillMaxWidth(),
                        onLogin = login,
                        onAdminLogin = adminLogin,
                        onOpenAccount = openAccount,
                    )
                }
            }
        } else {
            Column(
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .couiVerticalScroll(rememberScrollState())
                    .padding(horizontal = ScnuSpace.l)
                    // 首屏从栏下留出呼吸：登录页没有顶栏，这里给的是视觉留白而非安全区。
                    .padding(top = 84.dp),
                // 内容整体限宽并居中：平板上一行文字不该横跨 1000+dp。
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                // 花形母题（2.2.18）：换成与 AI 额度页同一朵 `CamelliaWilt`，循环绽放。
                // 手机：72dp 盒子，与标题同一块、左对齐（视觉花径约 66dp）。
                Column(Modifier.widthIn(max = 420.dp).fillMaxWidth()) {
                    CamelliaBlossom(size = 72.dp)
                    Spacer(Modifier.height(ScnuSpace.m))
                    Text(
                        text = "玩转川狮",
                        style = ScnuType.PageTitleHome,
                        color = titleColor,
                    )
                    Spacer(Modifier.height(ScnuSpace.xxs))
                    Text(
                        text = "CoVision · 川师校园生活",
                        style = ScnuType.RowSummary,
                        color = mutedColor,
                    )

                    Spacer(Modifier.height(ScnuSpace.xl))

                    // 登录卡：花瓣白卡面（浅色）/ 哑光纸面（深色），24dp 圆角、无描边。
                    // 宽屏（平板 / 横屏）限宽 420dp 并居中：不设上限时卡片会被拉成整屏宽的长条，
                    // 按钮也跟着变成一条横贯屏幕的粉色带，既难看也难按（实拍确认过）。
                    LoginCard(
                        modifier = Modifier.widthIn(max = 420.dp).fillMaxWidth(),
                        onLogin = login,
                        onAdminLogin = adminLogin,
                        onOpenAccount = openAccount,
                    )
                }
            }
        }

        // 页脚：非官方声明与版本；数据来源已在卡内说明，不重复。
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = ScnuSpace.l)
                .padding(bottom = ScnuSpace.xl),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = "非官方客户端  仅用于本校学生",
                style = ScnuType.Description,
                color = mutedColor,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(ScnuSpace.xxs))
            Text(
                text = "版本 ${BuildConfig.VERSION_NAME}（${BuildConfig.VERSION_CODE}）",
                style = ScnuType.Caption,
                color = mutedColor,
                textAlign = TextAlign.Center,
            )
        }
    }
}

/**
 * 登录页的花形母题（2.2.18）：与 AI 额度用完时同一朵 `CamelliaWilt`，循环绽放。
 *
 * 之前这里是 Canvas 手画的五个描边圆圈（静态、44dp），与产品里那朵精细的山茶花
 * 不是同一个东西。现在统一成同一个 `View`。
 *
 * ## 两个必须注意的点
 *
 * 1. **花径只有盒子的约 57%**：`CamelliaWilt.onDraw` 里 `len = min(w*.32, h*.27)`。
 *    所以这里的 `size` 是**盒子**尺寸，不是花的直径。用 `petalFillRatio = 1.6f`
 *    把花铺到盒子约 91%，否则视觉上会明显偏小。
 * 2. **背景**：`CamelliaWilt` 内部不画任何背景，它会透出宿主底色。原型（`ai人设/`）
 *    把它放进了白色 Dialog，所以「源码里背景色和界面不一样」说的是那个 Dialog，
 *    不是花本身。这里显式设透明 + 零 elevation，让它干干净净地贴在花瓣纸底上。
 *
 * 动效开关（`LocalScnuMotion`）：关掉动效时停在完全绽开那一帧，不循环。
 *
 * **节奏不在调用点传**：一个绽放周期由 `CamelliaWilt` 内部统一给（2.2.18 起 8 秒）。
 * 这里只决定「盒子多大」，不要在调用点再写周期 —— 上一版就是两处各自成环，
 * 登录页那朵 1.6 秒一轮，被真机反馈成「动画加速了、很诡异」。
 */
@Composable
private fun CamelliaBlossom(size: Dp) {
    val motion = LocalScnuMotion.current
    androidx.compose.ui.viewinterop.AndroidView(
        modifier = Modifier.size(size),
        factory = { ctx ->
            CamelliaWilt(ctx).apply {
                setBackgroundColor(android.graphics.Color.TRANSPARENT)
                elevation = 0f
                petalFillRatio = 1.6f
                loopBloom = true
                stillOpen = !motion
            }
        },
    )
}

/** 登录卡（手机单列与平板右栏共用）。 */
@Composable
private fun LoginCard(
    onLogin: () -> Unit,
    onAdminLogin: () -> Unit,
    onOpenAccount: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    Column(
        modifier
            .clip(ScnuGeometry.CardShape)
            .background(cs.surface)
            .padding(20.dp),
    ) {
        Text(text = "登录后自动同步", style = ScnuType.RowTitle, color = cs.onSurface)
        Spacer(Modifier.height(ScnuSpace.xxs))
        Text(
            text = "课表、成绩、考试、图书馆",
            style = ScnuType.RowSummary,
            color = cs.onSurfaceVariant,
        )
        Spacer(Modifier.height(ScnuSpace.m))
        ScnuPrimaryButton(text = "登录", onClick = onLogin, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(ScnuSpace.xs))
        Text(
            text = "跳转学校统一身份认证，登录后自动返回",
            style = ScnuType.Description,
            color = cs.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        // 2.2.13：这一行原来放的是「管理员登录（本地测试）」按钮。
        // 管理员以后靠账号 role 识别，不再需要一个人在首屏点一个按钮。
        // 注意它不构成第二条进门路径 —— 点了也是去登录 Dreamcamellia 账号，
        // 教务系统仍然是进 App 的唯一门禁。
        Spacer(Modifier.height(ScnuSpace.s))
        ScnuDivider()
        Spacer(Modifier.height(ScnuSpace.s))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "已有 Dreamcamellia 账号？",
                style = ScnuType.Description,
                color = cs.onSurfaceVariant,
            )
            Spacer(Modifier.width(ScnuSpace.xxs))
            Text(
                text = "登录 / 注册",
                style = ScnuType.Description,
                color = cs.primary,
                modifier = Modifier
                    .clip(ScnuGeometry.CardShape)
                    .clickable(onClick = onOpenAccount)
                    .padding(horizontal = 6.dp, vertical = 4.dp),
            )
        }
        // 2.2.13 打磨：条件从 `BuildConfig.DEBUG` 换成独立的构建开关（默认关）。
        // 原来用 DEBUG，而日常打包与自测都是 debug 包，于是这个按钮永远在首屏。
        if (BuildConfig.SHOW_LOCAL_ADMIN_ENTRY) {
            // 只在 debug 包里保留本地测试入口：模拟器/离线时仍要能进首页。
            // release 构建里这段代码不存在，正式用户看不到任何「本地测试」字样。
            Spacer(Modifier.height(ScnuSpace.s))
            ScnuPrimaryButton(
                text = "管理员登录（本地测试）",
                onClick = onAdminLogin,
                variant = ScnuButtonVariant.Secondary,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(ScnuSpace.xxs))
            Text(
                text = "本地测试模式，不连接教务系统，数据不会同步",
                style = ScnuType.Description,
                color = cs.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
