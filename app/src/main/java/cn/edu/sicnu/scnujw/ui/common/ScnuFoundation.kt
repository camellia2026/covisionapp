package cn.edu.sicnu.scnujw.ui.common

import android.graphics.Paint
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cn.edu.sicnu.scnujw.ui.theme.LocalScnuMotion
import cn.edu.sicnu.scnujw.ui.theme.PetalWash
import cn.edu.sicnu.scnujw.ui.theme.ColorStyle
import cn.edu.sicnu.scnujw.ui.theme.ColorStyleState
import cn.edu.sicnu.scnujw.ui.theme.camelliaPetalWash
import cn.edu.sicnu.scnujw.ui.theme.ScnuCaps
import cn.edu.sicnu.scnujw.ui.theme.ScnuEffect
import cn.edu.sicnu.scnujw.ui.theme.ScnuGeometry
import cn.edu.sicnu.scnujw.ui.theme.ScnuInk
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpace
import cn.edu.sicnu.scnujw.ui.theme.ScnuType
import com.itos.coui.effect.CouiContourStyle
import com.itos.coui.effect.LocalCouiContourGlowEnabled
import com.itos.coui.effect.couiButtonFeedback
import com.itos.coui.effect.rememberCouiSpotlight
import com.itos.coui.layout.Divider as CouiDivider
import com.itos.coui.layout.Item as CouiItem
import com.itos.coui.layout.Scaffold as CouiScaffold
import com.itos.coui.motion.couiPressMotion
import com.itos.coui.motion.couiTouchMotion
import com.itos.coui.motion.rememberCouiPressMotion
import com.itos.coui.motion.rememberCouiTouchMotion
import com.itos.coui.theme.CouiTheme
import com.itos.coui.topappbar.CouiTopAppBarDefaults
import com.itos.coui.topappbar.LargeTopAppBar as CouiLargeTopAppBar
import com.itos.coui.topappbar.TopAppBar as CouiTopAppBar
import com.itos.coui.topappbar.TopAppBarSurface as CouiTopBarSurface
import com.itos.coui.topappbar.TopAppBarButton as CouiTopAppBarButton

/**
 * 顶栏效果作用域标记：这个位置**真的落在 `TopAppBarSurface` 里面**时才为 true。
 *
 * `TopAppBarButton` 读库内私有的 `LocalCouiToolbarBackdrop`，而那个 Local 的默认值是
 * `null`，只有 `TopAppBarSurface` 会把它填上；拿不到时它直接
 * `throw IllegalStateException("顶栏按钮必须位于顶栏效果作用域内")` —— 组合期抛，
 * 进程立刻退出。所以这里不能靠版本号或位置猜，也不能只因为它「画在顶栏里」就置 true。
 *
 * 三处来源，判据各不相同：
 *  - `ScnuPage` 的默认顶栏（走 `TopAppBarSurface`）→ true；
 *  - `ScnuPage(solidBar = true)` → **false**：那条路自绘实心 Column，绕开了
 *    `TopAppBarSurface`，圆钮材质对它本来也不成立（2.2.17 的崩因就是这个）；
 *  - 内容区工具栏（首页、洗浴、列表行）→ false，必须自绘。
 */
internal val LocalScnuInTopBar = staticCompositionLocalOf { false }

/**
 * 顶栏让位高度。顶栏也是浮层：内容必须从栏下穿过（否则采样层只有纯背景色，
 * 渐进模糊无内容可糊，看起来"完全没有模糊"），所以栏高通过这个 Local 传给页面，
 * 由页面并进**滚动内容**的上内边距，而不是裁掉视口。
 */
val LocalScnuTopBarInset = compositionLocalOf { 0.dp }

/**
 * 首屏顶部让位：顶栏是浮层，栏高由页面自己并进**滚动内容**的顶部
 * （LazyColumn 的 `contentPadding.top`、首项 Spacer，或固定头部页的布局内边距）。
 *
 * 不并的话首屏组件会停在 y=0，被顶栏的 24dp 渐进模糊和 112dp 渐隐压住 ——
 * 表现就是「标题下面那块内容糊掉 / 被挡住」。滚动时内容照样从栏下穿过，
 * 所以给的是内容内边距，不能去裁视口。
 */
@Composable
fun scnuTopInset(): Dp = LocalScnuTopBarInset.current

/**
 * 「砚光」页面壳：COUI Scaffold + 大标题折叠顶栏 + 可选底部主操作。
 *
 * 迁移期约定：根 `AppScaffold` 仍用 M3 Scaffold 应用系统栏 inset，因此这里
 * `windowInsets = 0`、顶栏也不重复加状态栏 padding。等全部页面迁完，再把根壳
 * 换成设计文档 §4.1 的 edge-to-edge Box。
 */

/**
 * 去掉底部内边距。
 *
 * 底栏是浮层：底部让开的高度必须落在**滚动内容末尾**，而不是裁掉视口 ——
 * 裁掉的话内容永远到不了栏下面，截图里就是「底栏没浮起来」。
 */
fun PaddingValues.withoutBottom(layoutDirection: LayoutDirection): PaddingValues = PaddingValues(
    start = calculateStartPadding(layoutDirection),
    top = calculateTopPadding(),
    end = calculateEndPadding(layoutDirection),
    bottom = 0.dp,
)

@Composable
fun ScnuPage(
    /**
     * 顶栏标题。**2.2.1 起 tab 根页传 null**：底栏已经写着「首页」「竞赛指南」，
     * 顶栏再写一遍是同一句话摆两处。
     *
     * 三种形态：
     *  - `title != null` —— 常规页，二级页的标题只能靠它（成绩 / 考试 / 打印证明…）；
     *  - `title == null` 且 `onBack` / [actions] 有内容 —— 顶栏只留按钮，高度降到 52dp；
     *  - `title == null` 且没有返回也没有动作 —— **整条顶栏不画**，内容直接顶到状态栏下，
     *    并由根 Scaffold 的 systemBars inset 让位。
     */
    title: String?,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    onBack: (() -> Unit)? = null,
    /** 右侧动作。传 null = 本页没有动作（用来区分「没传」与「传了个空 lambda」）。 */
    actions: (@Composable RowScope.() -> Unit)? = null,
    largeTitle: Boolean = true,
    bottomAction: (@Composable () -> Unit)? = null,
    /**
     * 正文是否还有可滚动范围。传 null 保持旧行为（恒 true）：
     * 短内容页面收起标题后不会自己弹回展开。LazyColumn 可传
     * `{ canScrollForward || canScrollBackward }`，普通 Column 传 `{ scroll.maxValue > 0 }`。
     */
    canScroll: (() -> Boolean)? = null,
    /**
     * 顶栏遮罩不透明度（日/夜共用）。默认 1f（不透明，靠库的竖向渐变收尾）；
     * 需要「标题压住滚过内容」的页面（如微生活）调到 0.86 以上。
     */
    topBarMaskAlpha: Float? = null,
    /**
     * 平板上的内容最大宽度。null = 铺满（课表 / 大表格 / 条码页）。
     * 列表、表单、阅读类页面传 900–1200dp，避免在 1280dp 平板上把一行拉得过宽。
     */
    wideMaxWidth: androidx.compose.ui.unit.Dp? = null,
    /**
     * **实心封顶**（2.2.17）：栏底不再向下渐隐，内容从栏**下**开始，而不是从栏下穿过。
     *
     * 默认 false = 浮层顶栏（2.2.1 起的口径，绝大多数页面用这个：内容从 24dp 模糊
     * 底下穿过去，滚动时看起来是一层薄薄的玻璃）。聊天类页面要的是另一种：消息列表
     * 有明确的上边界，不该有字从标题底下钻出来 —— 那是 `solidBar = true`。
     *
     * 打开之后页面**必须**自己让位（`Modifier.padding(top = scnuTopInset())`），
     * 因为不再有半透明区域兜住内容。AI 助手页就是这么做的。
     */
    solidBar: Boolean = false,
    /**
     * 标题是否居中（2.2.17）。
     *
     * 居中靠 `weight(1f)` + 居中对齐实现，两侧动作数相同时正好对称；
     * 相差一个时会有半个按钮宽的偏移（约 20dp），**不为此引入等宽占位** ——
     * 那种做法会让两侧各留一块空盒子，反而把标题挤窄。
     */
    centerTitle: Boolean = false,
    /**
     * 标题左侧的导航位（2.2.17）。传了它就压过 [onBack]。
     *
     * 存在的理由：聊天页的「≡」不是返回，放进 [actions]（右侧）又与「新对话」抢位置；
     * 顶栏左侧本来就是这个位置该待的地方。
     */
    navigation: (@Composable () -> Unit)? = null,
    content: @Composable (PaddingValues) -> Unit,
) {
    // 没有标题、没有返回、没有动作 = 这条顶栏什么都不画（tab 根页）。
    val showBar = title != null || onBack != null || actions != null
    // 只有「什么都没写」的顶栏才收成 52dp；有标题仍按 largeTitle 决定。
    val barHeight = if (title != null && largeTitle) {
        ScnuGeometry.TopBarExpandedHeight
    } else {
        ScnuGeometry.TopBarCompactHeight
    }
    val density = LocalDensity.current
    val behavior = if (largeTitle && title != null) {
        CouiTopAppBarDefaults.exitUntilCollapsedScrollBehavior(canScroll = canScroll ?: { true })
    } else {
        null
    }
    val cs = MaterialTheme.colorScheme
    // 遮罩只做标题可读性的垫底，淡化交给 TopAppBarSurface 的竖向渐变。
    // 不按 collapsedFraction 插值：gradientColor 是普通参数，逐帧变会每帧重组整条顶栏。
    val topColors = CouiTopAppBarDefaults.colors(
        // 与 demo 一致：遮罩用不透明的页面底色，由 TopAppBarSurface 自己向下渐隐 96dp，
        // 模糊留在渐变下面 —— 半透明遮罩会把模糊一起冲淡，看起来"几乎没有"。
        backgroundColor = cs.background.copy(alpha = topBarMaskAlpha ?: 1f),
        titleColor = cs.onSurface,
        navigationIconColor = cs.onSurface,
        actionIconColor = cs.onSurface,
    )
    // 顶栏效果作用域标记 = 「这个位置真的落在 TopAppBarSurface 里面」。
    //
    // 2.2.17 修：它原来恒为 true，但 `solidBar` 那条路径**根本不经过 TopAppBarSurface**。
    // 而 `CouiTopAppBarButton` 会读库内私有的 `LocalCouiToolbarBackdrop`，拿不到就
    // `throw IllegalStateException("顶栏按钮必须位于顶栏效果作用域内")` —— 组合期直接抛，
    // 进程立刻退出，不是降级也不是空白。打开 `solidBar` 的页面只要顶栏里有一个
    // `ScnuTopBarAction` 就必崩（AI 助手页正是如此：2.2.17 真机一点就退）。
    //
    // 所以标记必须跟着 `solidBar` 走：实心栏不是浮起来的栏，圆钮材质对它本来也没有意义，
    // 按钮退回自绘 IconButton 才是正确形态。
    val inTopBarSurface = !solidBar
    val topBarActions: @Composable RowScope.() -> Unit = {
        CompositionLocalProvider(LocalScnuInTopBar provides inTopBarSurface) {
            actions?.invoke(this)
        }
    }
    CouiScaffold(
        // 花瓣底画在页壳最外层：顶层 `containerColor` 必须透明，让下面这层渐变透出来。
        // 强度按页面类型收：长列表（大标题页）用 Quiet，普通 tab 页用 Page。
        modifier = modifier
            .fillMaxSize()
            .camelliaPetalWash(
                if (largeTitle && title != null) PetalWash.Strength.Quiet else PetalWash.Strength.Page,
            )
            .then(
                if (behavior != null) {
                    Modifier.nestedScroll(behavior.nestedScrollConnection)
                } else {
                    Modifier
                },
            ),
        containerColor = Color.Transparent,
        windowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            if (!showBar) return@CouiScaffold
            // 顶栏自己搭 TopAppBarSurface：库的 LargeTopAppBar 把模糊半径写死在内部（10.8dp），
            // 遮罩一旦做实就看不到模糊。这里统一改成「24dp 渐进模糊 + 62% 底色渐变」，
            // 同时不再用折叠标题 —— 大标题的收起动画会把首屏顶下去一截，且 84dp 下按钮会压标题。
            //
            // 2.2.17 的 `solidBar` 是另一条路：不渐隐、不模糊、栏底画一道发丝线。
            // 这条路径不走 TopAppBarSurface —— 它的整块存在意义就是那条渐隐，
            // 把 fadeHeight 调到 0 等于用它的壳做一件它不打算做的事（还留着采样与
            // 底色的过渡），不如直接画一个实心 Box，参数都看得见。
            val barContent: @Composable () -> Unit = {
                CompositionLocalProvider(LocalScnuInTopBar provides inTopBarSurface) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .height(barHeight)
                            .padding(horizontal = ScnuGeometry.PageMargin),
                        verticalAlignment = Alignment.Bottom,
                    ) {
                        // 二级页的返回入口。原先只留了 ScnuBackButton 的定义而没有调用点，
                        // 二级页只能靠系统返回手势 —— 竞赛详情这类「点进来一个条目」的页面
                        // 需要一个看得见的出口。
                        //
                        // 2.2.17：`navigation` 压过 `onBack` —— 左侧只有一个位置，
                        // 聊天页那个「≡」就是它的另一个用途。
                        if (navigation != null) {
                            Box(Modifier.padding(bottom = ScnuSpace.xs)) { navigation() }
                        } else if (onBack != null) {
                            Box(Modifier.padding(bottom = ScnuSpace.xs)) { ScnuBackButton(onBack) }
                        }
                        Box(
                            Modifier.weight(1f).padding(bottom = ScnuSpace.xs),
                            contentAlignment = if (centerTitle) {
                                Alignment.Center
                            } else {
                                Alignment.CenterStart
                            },
                        ) {
                            // 2.2.18 修：这里**必须是 Column**。
                            //
                            // 2.2.17 加 `centerTitle` 时把它从 Column 换成了 Box，于是标题与副标题
                            // 成了同一个 Box 的两个子节点 —— Compose 的 Box 会把子节点叠在同一位置、
                            // 同一 z 层，结果就是两行字直接画在对方身上。带 subtitle 的页面全部中招
                            // （精确统计 23 个调用点），川师微生活子页几乎全覆盖，表现为「顶栏文字重叠」。
                            //
                            // Box 只该负责「在可用宽度里居中还是靠左」，把两行字竖向排开是 Column 的事。
                            // 别为了少一层把这个 Column 去掉 —— 高度够（52dp 栏高 vs 23+17+8dp 内容）。
                            Column(
                                horizontalAlignment = if (centerTitle) {
                                    Alignment.CenterHorizontally
                                } else {
                                    Alignment.Start
                                },
                            ) {
                                if (title != null) {
                                    Text(
                                        title,
                                        style = if (largeTitle) ScnuType.PageTitleExpanded else ScnuType.SectionTitle,
                                        color = cs.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = if (centerTitle) Modifier.fillMaxWidth() else Modifier,
                                        textAlign = if (centerTitle) {
                                            androidx.compose.ui.text.style.TextAlign.Center
                                        } else {
                                            androidx.compose.ui.text.style.TextAlign.Start
                                        },
                                    )
                                    if (!subtitle.isNullOrBlank()) {
                                        Text(
                                            subtitle,
                                            style = ScnuType.Description,
                                            color = cs.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = if (centerTitle) Modifier.fillMaxWidth() else Modifier,
                                            textAlign = if (centerTitle) {
                                                androidx.compose.ui.text.style.TextAlign.Center
                                            } else {
                                                androidx.compose.ui.text.style.TextAlign.Start
                                            },
                                        )
                                    }
                                }
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) { topBarActions() }
                    }
                }
            }
            if (solidBar) {
                // 实心封顶：整块不透明，栏底一道 0.75dp 发丝线。
                // 不用阴影 —— 项目的哑光约定（`ENGINEERING.md`），浮层阴影只留给真正浮起来的层。
                Column(Modifier.fillMaxWidth().background(cs.background)) {
                    barContent()
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(0.75.dp)
                            .background(cs.outlineVariant),
                    )
                }
            } else {
                CouiTopBarSurface(
                    modifier = Modifier.fillMaxWidth(),
                    fadeHeight = ScnuGeometry.TopBarFadeHeight,
                    referenceBlurRadius = ScnuGeometry.TopBarBlurRadius,
                    bottomExtension = 12.dp,
                    backgroundAlpha = 1f,
                    gradientColor = cs.background.copy(alpha = topBarMaskAlpha ?: 0.74f),
                    dark = CouiTheme.isDark,
                    content = barContent,
                )
            }
        },
    ) { padding ->
        val layoutDirection = LocalLayoutDirection.current
        // 顶栏与底栏都是浮层：上下让位不裁视口，只留左右内边距；
        // 上下高度通过 Local 交给页面，并进滚动内容的 contentPadding / 首尾 Spacer。
        val contentPadding = PaddingValues(
            start = padding.calculateStartPadding(layoutDirection),
            top = 0.dp,
            end = padding.calculateEndPadding(layoutDirection),
            bottom = 0.dp,
        )
        // A missing root-tab bar must not leave the Scaffold's measured top-bar inset behind.
        // Otherwise `title = null` hides the text but pages still start 52dp lower.
        val topInset = if (showBar) padding.calculateTopPadding() else 0.dp
        val navInset = LocalScnuNavBarInset.current
        CompositionLocalProvider(
            LocalScnuTopBarInset provides topInset,
            LocalScnuNavBarInset provides navInset,
        ) {
        val wide = rememberWideLayout()
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            Box(
                Modifier.then(
                    if (wide && wideMaxWidth != null) {
                        Modifier.widthIn(max = wideMaxWidth).fillMaxHeight()
                    } else {
                        Modifier.fillMaxSize()
                    },
                ),
            ) {
                content(contentPadding)
                if (bottomAction != null) {
                    Box(
                        Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .padding(
                                start = ScnuGeometry.PageMargin,
                                end = ScnuGeometry.PageMargin,
                                bottom = ScnuGeometry.PageMargin,
                            ),
                        contentAlignment = Alignment.Center,
                    ) { bottomAction() }
                }
            }
        }
        }
    }
}


@Composable
private fun ScnuBackButton(onBack: (() -> Unit)?) {
    if (onBack == null) return
    // 与 `ScnuTopBarAction` 同一个判据：`ScnuCaps.floating` 只说「这台设备支持圆钮」，
    // 还得确认「这个位置真的在 TopAppBarSurface 里」。少了后半句，`solidBar` 页面的返回键
    // 会以同样的方式在组合期抛 `顶栏按钮必须位于顶栏效果作用域内`。
    if (ScnuCaps.floating && LocalScnuInTopBar.current) {
        CouiTopAppBarButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
        }
    } else {
        IconButton(onClick = onBack, modifier = Modifier.size(40.dp)) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
        }
    }
}

/** 顶栏文字动作（如「保存 PDF」「编辑」）：40dp 胶囊，Accent 文字。 */
@Composable
fun ScnuTopTextAction(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val cs = MaterialTheme.colorScheme
    val dark = CouiTheme.isDark
    if (ScnuCaps.floating && LocalScnuInTopBar.current) {
        // 顶栏内升级为圆钮材质 + 轮廓光；文字样式与颜色仍由宿主决定。
        CouiTopAppBarButton(
            modifier = modifier,
            onClick = onClick,
            enabled = enabled,
            text = true,
        ) {
            Text(
                text,
                style = ScnuType.Label,
                color = if (enabled) cs.primary else cs.onSurfaceVariant,
                maxLines = 1,
            )
        }
        return
    }
    val source = remember { MutableInteractionSource() }
    Box(
        modifier
            .heightIn(min = 40.dp)
            .clip(ScnuGeometry.CapsuleShape)
            .couiButtonFeedback(dark, source, enabled)
            .clickable(
                interactionSource = source,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            style = ScnuType.Label,
            color = if (enabled) cs.primary else cs.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

/** 顶栏图标动作：顶栏内且 API 34+ 用 COUI 圆钮，其余场景用同尺寸自绘按钮。 */
@Composable
fun ScnuTopBarAction(
    icon: ImageVector,
    contentDescription: String?,
    onClick: () -> Unit,
    enabled: Boolean = true,
) {
    if (ScnuCaps.floating && LocalScnuInTopBar.current) {
        CouiTopAppBarButton(onClick = onClick, enabled = enabled) {
            Icon(icon, contentDescription = contentDescription)
        }
    } else {
        // 内容区工具栏（列表行、自定义栏）没有顶栏 backdrop 作用域，调用圆钮会崩。
        IconButton(
            onClick = onClick,
            enabled = enabled,
            modifier = Modifier.size(40.dp),
        ) { Icon(icon, contentDescription = contentDescription) }
    }
}

/**
 * 分组卡：24dp 平滑圆角、Card 底、无描边/阴影；组标题 12sp。
 *
 * 不自带横向外边距：页面若已在内容层加 16dp，直接调用；
 * 页面若没有全局 16dp（如校历/成绩列表），传 `pageMargin = true`。
 */
@Composable
fun ScnuGroup(
    modifier: Modifier = Modifier,
    title: String? = null,
    footer: String? = null,
    headerAction: (@Composable () -> Unit)? = null,
    pageMargin: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Column(
        modifier
            .fillMaxWidth()
            .then(if (pageMargin) Modifier.padding(horizontal = ScnuGeometry.PageMargin) else Modifier),
    ) {
        if (!title.isNullOrBlank()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(top = ScnuSpace.s, bottom = ScnuSpace.xs),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    title,
                    style = ScnuType.GroupTitle,
                    color = cs.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                headerAction?.invoke()
            }
        }
        // 山茶花：卡面是纯白（surface），页底是花瓣白（background）——
        // 两者明度差只有 4%，单靠底色分不开卡片，所以补一道 0.75dp 的叶色细边。
        // 其余配色下页底与卡面本身就有明显落差，细边按原样不画（保持旧的「无描边」口径）。
        Column(
            Modifier
                .fillMaxWidth()
                .clip(ScnuGeometry.CardShape)
                .then(
                    if (camelliaCardEdge()) {
                        Modifier.background(cs.surface).border(
                            width = 0.75.dp,
                            color = cs.outline,
                            shape = ScnuGeometry.CardShape,
                        )
                    } else {
                        Modifier.background(cs.surface)
                    },
                ),
            content = content,
        )
        if (!footer.isNullOrBlank()) {
            Text(
                footer,
                style = ScnuType.Description,
                color = cs.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth().padding(top = ScnuSpace.xs),
            )
        }
    }
}

/**
 * 山茶花配色下，卡面与页底只差 4% 明度，需要一道极细叶色边才能看出卡片边界。
 * 其余配色沿用「无描边」的旧口径。
 */
@Composable
private fun camelliaCardEdge(): Boolean = ColorStyleState.style == ColorStyle.CAMELLIA

/** 组内行：COUI Item + 56dp 行高 + 24dp 图标。 */
@Composable
fun ScnuRow(
    title: String,
    modifier: Modifier = Modifier,
    summary: String? = null,
    icon: ImageVector? = null,
    iconTint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    titleColor: Color? = null,
    trailing: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    enabled: Boolean = true,
) {
    // 行只补形变，不加光（§2.1 禁令 1）：列表一多，跟手光会在滚动时闪。
    val press = rememberCouiPressMotion()
    val motionEnabled = LocalScnuMotion.current
    CouiItem(
        modifier = modifier
            .heightIn(min = ScnuGeometry.RowMinHeight)
            .graphicsLayer {
                // COUI 按压按面积算会到 0.95 左右，整行缩这么多像塌陷；封顶 1%，只做轻提示。
                val shrink = (1f - press.scale.value).coerceIn(0f, ROW_PRESS_SHRINK)
                scaleX = 1f - shrink
                scaleY = 1f - shrink
            }
            .couiPressMotion(
                press = press,
                enabled = motionEnabled && enabled && onClick != null,
                cancelOnConsumedMove = true,
            ),
        icon = icon?.let {
            {
                Icon(
                    it,
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(ScnuGeometry.IconSize),
                )
            }
        },
        iconSize = ScnuGeometry.IconSize,
        onClick = onClick,
        enabled = enabled,
        contentPadding = PaddingValues(
            horizontal = ScnuGeometry.CardInset,
            vertical = ScnuGeometry.RowVertical,
        ),
        title = {
            Text(
                title,
                style = ScnuType.RowTitle,
                color = titleColor ?: if (enabled) MaterialTheme.colorScheme.onSurface
                else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        summary = summary?.takeIf { it.isNotBlank() }?.let {
            {
                Text(
                    it,
                    style = ScnuType.RowSummary,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        },
        trailing = { trailing?.invoke() },
    )
}

/** 组内分隔线：0.33dp；有图标列时缩进 56dp。 */
@Composable
fun ScnuDivider(startIndent: Dp = ScnuGeometry.CardInset) {
    CouiDivider(
        startIndent = startIndent,
        endIndent = ScnuGeometry.CardInset,
        color = MaterialTheme.colorScheme.outlineVariant,
    )
}

/** 页内小节标题。 */
@Composable
fun ScnuSectionTitle(
    title: String,
    modifier: Modifier = Modifier,
    count: String? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null,
) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            title,
            style = ScnuType.SectionTitle,
            color = MaterialTheme.colorScheme.onBackground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (!count.isNullOrBlank()) {
            Spacer(Modifier.width(ScnuSpace.xs))
            Text(
                count,
                style = ScnuType.Caption,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
        if (trailing != null) {
            Spacer(Modifier.weight(1f))
            Row(verticalAlignment = Alignment.CenterVertically, content = trailing)
        }
    }
}

enum class ScnuButtonVariant { Primary, Secondary, Destructive, Text }

/** 主/次/破坏性/文字胶囊按钮。 */
@Composable
fun ScnuPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    variant: ScnuButtonVariant = ScnuButtonVariant.Primary,
) {
    val cs = MaterialTheme.colorScheme
    val dark = CouiTheme.isDark
    val bg = when (variant) {
        ScnuButtonVariant.Primary -> cs.primary
        ScnuButtonVariant.Secondary -> cs.surfaceVariant
        ScnuButtonVariant.Destructive -> cs.error
        ScnuButtonVariant.Text -> Color.Transparent
    }
    val fg = when (variant) {
        ScnuButtonVariant.Primary -> cs.onPrimary
        ScnuButtonVariant.Secondary -> cs.onSurface
        ScnuButtonVariant.Destructive -> cs.onError
        ScnuButtonVariant.Text -> cs.primary
    }
    // 「凝光」只给实底主操作：它们是这一屏的焦点；次要/文字按钮保持哑光。
    val glow = variant == ScnuButtonVariant.Primary || variant == ScnuButtonVariant.Destructive
    val motionEnabled = LocalScnuMotion.current && enabled
    val density = LocalDensity.current.density
    val motion = rememberCouiTouchMotion(expanded = glow && motionEnabled)
    val press = rememberCouiPressMotion()
    val spotlight: Pair<Modifier, (DrawScope.() -> Unit)?> = if (glow) {
        // API 33 以下工厂内部返回空 Modifier；这里只挡交互状态与总开关。
        rememberCouiSpotlight(
            interactive = motionEnabled && ScnuCaps.spotlight,
            preset = ScnuEffect.spotlightSmall,
            dark = dark,
            intensity = ScnuEffect.spotlightIntensity(dark),
        )
    } else {
        Modifier to null
    }
    val (lightInput, drawLight) = spotlight
    val contourGlow = LocalCouiContourGlowEnabled.current
    val contour = remember(glow, contourGlow) {
        if (glow) ScnuEffect.contour(style = CouiContourStyle.Button, enabled = contourGlow) else null
    }
    val edgePaint = remember { Paint(Paint.ANTI_ALIAS_FLAG) }
    val source = remember { MutableInteractionSource() }
    Box(
        modifier
            .heightIn(min = 48.dp)
            .graphicsLayer {
                // 跟手形变与按压缩放相乘的口径：touchScale + pressScale - 1（§4.5 / Fab.kt）。
                scaleX = motion.scaleX.value + press.scale.value - 1f
                scaleY = motion.scaleY.value + press.scale.value - 1f
                translationX = motion.translationX.value
                translationY = motion.translationY.value
            }
            .couiTouchMotion(motion, glow && motionEnabled)
            .couiPressMotion(press, glow && motionEnabled)
            .then(lightInput)
            .clip(ScnuGeometry.CapsuleShape)
            .then(
                if (variant == ScnuButtonVariant.Text) Modifier
                else Modifier.background(bg),
            )
            // 轮廓与跟手光都画在底色之后、文字之前：shader 只输出光，不能盖住内容。
            .drawBehind {
                val edge = contour
                if (edge != null && size.width > 0f && size.height > 0f) {
                    edgePaint.shader = edge.shader(
                        size = size,
                        density = density,
                        // 胶囊轮廓半径就是短边一半，与 clip 的 CouiCapsuleShape 同值，光晕才对得上边。
                        radiusPx = size.minDimension / 2f,
                        cornerWeight = 1f,
                        surfaceColor = Color.Transparent,
                        innerGlowAlpha = BUTTON_EDGE_INNER_GLOW,
                        lineAlpha = BUTTON_EDGE_LINE_ALPHA,
                        effectAlpha = BUTTON_EDGE_EFFECT_ALPHA,
                    )
                    drawIntoCanvas {
                        it.nativeCanvas.drawRect(0f, 0f, size.width, size.height, edgePaint)
                    }
                }
                drawLight?.invoke(this)
            }
            .couiButtonFeedback(dark, source, enabled)
            .clickable(
                interactionSource = source,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(horizontal = if (variant == ScnuButtonVariant.Text) ScnuSpace.xs else 20.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            style = ScnuType.Button,
            color = if (enabled) fg else fg.copy(alpha = 0.45f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 筛选 chip：视觉 36dp、触控 48dp；选中实底 Accent，未选 CardMuted。 */
@Composable
fun ScnuChip(
    selected: Boolean,
    onClick: () -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    /**
     * 选中态用**浅色底 + 主色字 + 淡描边**，而不是主色实底（2.2.17）。
     *
     * 两种语义要能分开：实底是「筛掉了别的东西」（列表筛选项，注意力在结果上），
     * 浅色是「这一项是开关，现在打开了」（AI 输入栏的深度思考 / 智能搜索，
     * 注意力不该被一个色块抢走）。默认 false，既有调用点全部保持实底。
     */
    tinted: Boolean = false,
    /** 前置图标（tinted 场景通常配一个）。 */
    leading: ImageVector? = null,
    /**
     * 紧凑形态（2.2.18）：触控 36dp、胶囊视觉 27dp、图标 12dp、左右内边距 9/10.5dp。
     *
     * 全部按 **75%** 收，不做第二套令牌 —— 用户对 AI 输入栏的要求就是「高度收缩为原来的 75%，
     * 组件体积相应缩小」，原行高 48dp（触控值），所以目标 36dp。
     *
     * **这是全项目唯一一处刻意低于 48dp 触控标准的位置**，理由：那一行会直接挤占聊天正文的
     * 高度，而两个胶囊是低频开关（不是主操作）。胶囊仍保留 [Role.Checkbox] 与
     * `couiButtonFeedback`，视觉反馈不因此丢失。文字字号**不缩**（`ScnuType.Label` 再小就认不出）。
     */
    compact: Boolean = false,
) {
    val cs = MaterialTheme.colorScheme
    val dark = CouiTheme.isDark
    val source = remember { MutableInteractionSource() }
    val soft = tinted && selected
    val touchHeight = if (compact) 36.dp else 48.dp
    val capsuleHeight = if (compact) 27.dp else 36.dp
    val iconSize = if (compact) 12.dp else 16.dp
    val hPad = when {
        compact && leading != null -> 9.dp
        compact -> 10.5.dp
        leading != null -> 12.dp
        else -> 14.dp
    }
    val bg by animateColorAsState(
        when {
            !selected -> cs.surfaceVariant
            tinted -> cs.primaryContainer
            else -> cs.primary
        },
        label = "chipBg",
    )
    val fg by animateColorAsState(
        when {
            !selected -> cs.onSurfaceVariant
            tinted -> cs.primary
            else -> cs.onPrimary
        },
        label = "chipFg",
    )
    Box(
        modifier
            .heightIn(min = touchHeight)
            .couiButtonFeedback(dark, source, enabled)
            .clickable(
                interactionSource = source,
                indication = null,
                enabled = enabled,
                role = Role.Checkbox,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .height(capsuleHeight)
                .clip(ScnuGeometry.CapsuleShape)
                .background(bg)
                .then(
                    if (soft) {
                        Modifier.border(1.dp, cs.primary.copy(alpha = 0.35f), ScnuGeometry.CapsuleShape)
                    } else {
                        Modifier
                    },
                )
                .padding(horizontal = hPad),
            contentAlignment = Alignment.Center,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (leading != null) {
                    Icon(leading, contentDescription = null, tint = fg, modifier = Modifier.size(iconSize))
                    Spacer(Modifier.width(if (compact) 4.5.dp else 6.dp))
                }
                Text(label, style = ScnuType.Label, color = fg, maxLines = 1)
            }
        }
    }
}

/** 2–3 项分段控件：CardSunken 轨道 + 选中 Card 胶囊。 */
@Composable
fun <T> ScnuSegmented(
    options: List<T>,
    selected: T,
    onSelect: (T) -> Unit,
    label: (T) -> String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    if (options.isEmpty()) return
    val cs = MaterialTheme.colorScheme
    Row(
        modifier
            .fillMaxWidth()
            .height(40.dp)
            .clip(ScnuGeometry.CapsuleShape)
            .background(cs.surfaceContainerHighest)
            .padding(4.dp),
    ) {
        options.forEach { option ->
            val active = option == selected
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxSize()
                    .clip(ScnuGeometry.CapsuleShape)
                    .then(
                        if (active) {
                            Modifier
                                .shadow(4.dp, ScnuGeometry.CapsuleShape)
                                .background(cs.surface)
                        } else {
                            Modifier
                        },
                    )
                    .selectable(
                        selected = active,
                        enabled = enabled,
                        role = Role.Tab,
                        onClick = { onSelect(option) },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label(option),
                    style = ScnuType.Label,
                    color = if (active) cs.onSurface else cs.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
    }
}

/** 主按钮轮廓参数：设计文档 §4.3 的 Button 预设（内晕 0.20 / 描边 0.50 / 光效 0.90）。 */
private const val BUTTON_EDGE_INNER_GLOW = 0.20f
private const val BUTTON_EDGE_LINE_ALPHA = 0.50f
private const val BUTTON_EDGE_EFFECT_ALPHA = 0.90f

/** 行按压的最大收缩量：设计文档 §4.5 的「行 0.99」。 */
private const val ROW_PRESS_SHRINK = 0.01f
