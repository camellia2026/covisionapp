package cn.edu.sicnu.scnujw.ui.features

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.navigation.NavController
import cn.edu.sicnu.scnujw.ui.common.FeatureCatalog
import cn.edu.sicnu.scnujw.ui.common.FeatureOrder
import cn.edu.sicnu.scnujw.ui.common.FeatureOrderState
import cn.edu.sicnu.scnujw.ui.common.FeatureTile
import cn.edu.sicnu.scnujw.ui.common.LocalScnuNavBarInset
import cn.edu.sicnu.scnujw.ui.common.ScnuButtonVariant
import cn.edu.sicnu.scnujw.ui.common.ScnuDivider
import cn.edu.sicnu.scnujw.ui.common.ScnuEditList
import cn.edu.sicnu.scnujw.ui.common.ScnuGroup
import cn.edu.sicnu.scnujw.ui.common.rememberTwoPane
import cn.edu.sicnu.scnujw.ui.common.ScnuPrimaryButton
import cn.edu.sicnu.scnujw.ui.common.ScnuStaggeredEnter
import cn.edu.sicnu.scnujw.ui.common.ScnuStateView
import cn.edu.sicnu.scnujw.ui.common.TabPrefs
import cn.edu.sicnu.scnujw.ui.openFeatureRoute
import cn.edu.sicnu.scnujw.ui.theme.ScnuGeometry
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpace
import cn.edu.sicnu.scnujw.ui.theme.ScnuType
import com.itos.coui.effect.couiButtonFeedback
import com.itos.coui.layout.Scaffold as CouiScaffold
import com.itos.coui.scroll.couiVerticalScroll
import com.itos.coui.search.SearchBar
import com.itos.coui.search.rememberCouiSearchBarState
import com.itos.coui.theme.CouiTheme
import com.itos.coui.topappbar.CollapsingTopAppBar
import com.itos.coui.topappbar.CouiCollapsingAppBarDefaults
import com.itos.coui.topappbar.rememberCouiCollapsingAppBarState
import kotlinx.coroutines.delay

/** 有图标行的分隔线缩进：页内 16 + 图标 24 + 图标后 16 = 56dp。 */
private val IconRowIndent = 56.dp

/**
 * 顶栏「编辑」动作的纵向锚点。COUI 折叠顶栏只有标题与搜索槽、没有 actions 槽，动作只能叠在
 * 标题行右上并跟随标题移动：展开态 116（标题区）- 18（底部留白）- 40（标题字身）+ 字体下沿 ≈ 66dp；
 * 无搜索槽时标题在 titleOnlyTop（54dp），折叠后回到 52dp 标题条内的 12dp。
 */
private val HeaderActionExpandedTop = 66.dp
private val HeaderActionCollapsedTop = 12.dp

/** 顶栏底色遮罩：与 [cn.edu.sicnu.scnujw.ui.common.ScnuPage] 同一口径，只做标题可读性垫底。 */
private const val TopBarMaskAlphaLight = 0.30f
private const val TopBarMaskAlphaDark = 0.42f

/**
 * 全部功能 `features`。
 *
 * 结构：COUI 折叠顶栏（大标题 + 常驻搜索）→「最近使用」最多 3 项 → 单列全部功能（56dp 行）。
 *
 * 数据：标题 / 图标 / 路由只从 [FeatureCatalog] 取；顺序与隐藏只从 [FeatureOrder] 取；
 * 最近使用只写本机（[RecentFeatures]，不上传）。本页不复制任何一份功能清单。
 *
 * 交互：
 *  - 点行打开并记一次「最近使用」；
 *  - 长按行或点顶栏「编辑」进入编辑态：拖拽排序、点眼睛隐藏、底部「恢复默认」；
 *  - 排序 / 显隐在松手、切换显隐、点「完成」时落盘（拖拽中间态不写）；
 *  - 编辑态按返回先退出编辑（不丢改动），不直接离开页面；
 *  - 搜索展开 / 取消 / 结果淡入完全交给 COUI `CouiSearchBarState`，页面不自己插值动画。
 *
 * 顶栏装配：`CouiScaffold` 会给 topBar 槽提供自己的 `CouiBackdrop`（正文就是采样源），
 * 所以这里不另建 backdrop；`CollapsingTopAppBar` / `SearchBar` 的 backdrop 参数走默认值。
 */
@Composable
fun FeaturesScreen(nav: NavController) {
    val ctx = LocalContext.current
    val focus = LocalFocusManager.current
    val density = LocalDensity.current

    // 默认序已按研究生闸门过滤（FeatureCatalog.defaultRoutes），本页不再单独判型。
    val defaults = remember(ctx) { FeatureCatalog.defaultRoutes(ctx) }
    val tilesByRoute = remember { FeatureCatalog.tiles.associateBy { it.route } }

    var saved by remember(ctx) { mutableStateOf(FeatureOrder.loadState(ctx, defaults)) }
    var editing by remember { mutableStateOf(false) }
    // 编辑态草稿：只在落盘点写回 saved / 偏好，拖拽中间态不落盘。
    var draftOrder by remember(ctx) { mutableStateOf(saved.order) }
    var draftHidden by remember(ctx) { mutableStateOf(saved.hidden) }

    var recentRoutes by remember(ctx) {
        mutableStateOf(RecentFeatures.load(ctx, saved.visible.toSet()))
    }

    // input 是输入框里的原始文本；query 只收「停顿后」的值。
    // 中文输入法组词期间文本会逐字变化，立即过滤会闪空态；停顿 200ms 再提交与旧版
    // 的 composition 门控同效，且英文输入几乎无感。
    var input by remember { mutableStateOf("") }
    var query by remember { mutableStateOf("") }
    LaunchedEffect(input) {
        if (input.isBlank()) {
            query = ""
            return@LaunchedEffect
        }
        delay(200)
        query = input
    }

    // 搜索展开态：页面只持目标值，宽度 / 取消 / 停靠 / 结果的弹簧都在 COUI state 里。
    var searchExpanded by remember { mutableStateOf(false) }
    val search = rememberCouiSearchBarState(searchExpanded)
    val bodyScroll = rememberScrollState()
    val resultsScroll = rememberScrollState()
    // 折叠顶栏的 nestedScroll 必须挂在滚动容器的祖先（这里的 Scaffold）上。
    val header = rememberCouiCollapsingAppBarState(canScroll = { bodyScroll.maxValue > 0 })

    // 结果换了就从顶部看起，不沿用上一次的滚动位置。
    LaunchedEffect(query) { resultsScroll.scrollTo(0) }

    val visibleRoutes = saved.visible
    val visibleTiles = remember(visibleRoutes, tilesByRoute) {
        visibleRoutes.mapNotNull { tilesByRoute[it] }
    }
    val visibleSet = remember(visibleRoutes) { visibleRoutes.toSet() }
    val recentTiles = remember(recentRoutes, visibleSet, tilesByRoute) {
        recentRoutes
            .filter { it in visibleSet }
            .take(RecentFeatures.LIMIT)
            .mapNotNull { tilesByRoute[it] }
    }
    val searchResults = remember(visibleTiles, query) { filterTiles(visibleTiles, query) }

    /** 把草稿落盘；顺序与隐藏都没有变化时不写（避免无意义 IO）。 */
    fun persistDraft() {
        val next = FeatureOrderState(order = draftOrder, hidden = draftHidden)
        if (next == saved) return
        FeatureOrder.saveState(ctx, next)
        saved = next
        recentRoutes = RecentFeatures.load(ctx, next.visible.toSet())
    }

    /** 取消搜索：折叠顶栏、清空查询并交还输入焦点（键盘随 SearchBar 的展开态一起收）。 */
    fun closeSearch() {
        searchExpanded = false
        input = ""
        query = ""
        focus.clearFocus()
    }

    fun beginEdit() {
        focus.clearFocus()
        // 编辑的是完整列表：先退出搜索，避免在过滤后的子集里拖拽。
        if (searchExpanded) closeSearch()
        draftOrder = saved.order
        draftHidden = saved.hidden
        editing = true
    }

    fun finishEdit() {
        persistDraft()
        editing = false
    }

    /** 恢复默认：顺序 + 显隐一起回默认，立即落盘（页面同步回到默认列表）。 */
    fun restoreDefaults() {
        FeatureOrder.reset(ctx)
        val next = FeatureOrderState(order = defaults, hidden = emptySet())
        saved = next
        draftOrder = defaults
        draftHidden = emptySet()
        recentRoutes = RecentFeatures.load(ctx, next.visible.toSet())
    }

    fun toggleHidden(route: String) {
        draftHidden = if (route in draftHidden) draftHidden - route else draftHidden + route
        persistDraft()
    }

    fun openFeature(route: String) {
        // 从搜索结果点开时先把输入焦点交出去，避免键盘跟着切到下一个页面。
        focus.clearFocus()
        recentRoutes = RecentFeatures.record(ctx, route, visibleSet)
        nav.openFeatureRoute(route, TabPrefs.load(ctx))
    }

    // 搜索态先吃返回：收起搜索而不是离开页面。编辑态在 beginEdit 里已收起搜索，两者不会同时生效。
    BackHandler(enabled = searchExpanded) { closeSearch() }
    BackHandler(enabled = editing) { finishEdit() }

    // 根壳已经应用过系统栏 inset；CollapsingTopAppBar 内部还会 statusBarsPadding，
    // 不先消费就会多出一条状态栏高度的空白。
    Box(
        Modifier
            .fillMaxSize()
            .consumeWindowInsets(WindowInsets.systemBars),
    ) {
        CouiScaffold(
            modifier = Modifier
                .fillMaxSize()
                .nestedScroll(header.nestedScrollConnection),
            containerColor = MaterialTheme.colorScheme.background,
            // 与 ScnuPage 一致：inset 由外层根壳负责。
            windowInsets = WindowInsets(0, 0, 0, 0),
            topBar = {
                Box(Modifier.fillMaxWidth()) {
                    // 编辑态不显示搜索槽：传 null 让顶栏回到纯标题模式（传空 lambda 会留出搜索行高度）。
                    val searchSlot: (@Composable () -> Unit)? = if (editing) {
                        null
                    } else {
                        {
                            SearchBar(
                                state = search,
                                query = input,
                                onQueryChange = { input = it },
                                onExpandedChange = { expanded ->
                                    if (expanded) {
                                        searchExpanded = true
                                    } else {
                                        closeSearch()
                                    }
                                },
                                placeholder = "搜索功能",
                                cancelText = "取消",
                                clearDescription = "清除",
                                shadowProgress = header.collapsedFraction,
                            )
                        }
                    }
                    CollapsingTopAppBar(
                        state = header,
                        searchState = search,
                        title = "全部功能",
                        color = MaterialTheme.colorScheme.onSurface,
                        backgroundColor = MaterialTheme.colorScheme.background.copy(
                            alpha = if (CouiTheme.isDark) TopBarMaskAlphaDark else TopBarMaskAlphaLight,
                        ),
                        searchBar = searchSlot,
                    )
                    // 顶栏没有 actions 槽：动作叠在标题行右上，随标题一起收起。
                    if (!search.active) {
                        TopTextAction(
                            text = if (editing) "完成" else "编辑",
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(end = ScnuSpace.xxs)
                                .offset {
                                    val fraction = header.collapsedFraction
                                    val top = if (editing) {
                                        lerp(
                                            CouiCollapsingAppBarDefaults.titleOnlyTop,
                                            HeaderActionCollapsedTop,
                                            fraction,
                                        )
                                    } else {
                                        // 有搜索槽时标题区 116dp 会被完全收起，动作跟着标题滚出屏幕。
                                        HeaderActionExpandedTop -
                                            CouiCollapsingAppBarDefaults.titleHeight * fraction
                                    }
                                    IntOffset(0, top.roundToPx())
                                },
                            onClick = { if (editing) finishEdit() else beginEdit() },
                        )
                    }
                }
            },
            bottomBar = {
                // 破坏性动作固定在页面底部、与列表物理分开（编辑态才出现）。
                if (editing) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .padding(
                                start = ScnuGeometry.PageMargin,
                                end = ScnuGeometry.PageMargin,
                                top = ScnuSpace.s,
                                // 底栏是浮层：这里的动作条必须整体让位，否则按钮被压在栏下
                                bottom = ScnuSpace.s + LocalScnuNavBarInset.current,
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        ScnuPrimaryButton(
                            text = "恢复默认",
                            onClick = { restoreDefaults() },
                            variant = ScnuButtonVariant.Text,
                        )
                    }
                }
            },
        ) { padding ->
            val contentPadding = remember(header, padding, density) {
                header.contentPadding(padding, density)
            }
            Box(Modifier.fillMaxSize()) {
                // 正文层：搜索激活时整体淡出，且不再暴露给读屏、不再接点击。
                Column(
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer { alpha = if (editing) 1f else search.contentAlpha }
                        .then(
                            if (!editing && search.active) Modifier.clearAndSetSemantics {} else Modifier,
                        )
                        .couiVerticalScroll(state = bodyScroll, enabled = !search.active)
                        .padding(contentPadding)
                        .padding(horizontal = ScnuGeometry.PageMargin)
                        .padding(bottom = ScnuSpace.xl + LocalScnuNavBarInset.current),
                ) {
                    when {
                        editing -> EditContent(
                            order = draftOrder,
                            hidden = draftHidden,
                            tilesByRoute = tilesByRoute,
                            onToggleHidden = { route -> toggleHidden(route) },
                            onMove = { next -> draftOrder = next },
                            onDragEnd = {
                                // 松手才落盘（拖拽中间态不写）。
                                persistDraft()
                            },
                        )

                        else -> BrowseContent(
                            recents = recentTiles,
                            all = visibleTiles,
                            onOpen = { route -> if (!search.active) openFeature(route) },
                            onLongPress = { if (!search.active) beginEdit() },
                        )
                    }
                }

                // 结果层：独立一层，靠 resultsAlpha 淡入，不抢正文的滚动状态。
                if (!editing && search.active) {
                    Column(
                        Modifier
                            .fillMaxSize()
                            .graphicsLayer { alpha = search.resultsAlpha }
                            .couiVerticalScroll(state = resultsScroll)
                            .padding(contentPadding)
                            .padding(horizontal = ScnuGeometry.PageMargin)
                            .padding(bottom = ScnuSpace.xl + LocalScnuNavBarInset.current),
                    ) {
                        SearchContent(
                            results = searchResults,
                            query = query,
                            onOpen = { route -> openFeature(route) },
                            onLongPress = { beginEdit() },
                        )
                    }
                }
            }
        }
    }
}

/* ─────────────────────────── 浏览态 ─────────────────────────── */

@Composable
private fun BrowseContent(
    recents: List<FeatureTile>,
    all: List<FeatureTile>,
    onOpen: (String) -> Unit,
    onLongPress: () -> Unit,
) {
    Spacer(Modifier.height(ScnuSpace.xs))
    if (recents.isNotEmpty()) {
        // 首屏第 1 组：最近使用。
        ScnuStaggeredEnter(index = 0) {
            ScnuGroup(title = "最近使用") {
                FeatureGroupRows(tiles = recents, onOpen = onOpen, onLongPress = onLongPress)
            }
        }
        Spacer(Modifier.height(ScnuSpace.m))
    }
    if (all.isEmpty()) {
        // 允许用户把全部功能都隐藏（偏好不损坏就不会发生）；给一条能走回去的提示，
        // 不显示一张空白卡片。
        ScnuStateView(
            title = "全部功能都已隐藏",
            body = "点「编辑」再点眼睛恢复显示",
        )
    } else {
        // 第 2 组：全部功能。搜索结果与编辑态不编排，只有本页首次进入演一遍。
        ScnuStaggeredEnter(index = 1) {
            ScnuGroup(
                title = "全部功能",
                headerAction = { GroupCount("${all.size} 项") },
            ) {
                FeatureGroupRows(tiles = all, onOpen = onOpen, onLongPress = onLongPress)
            }
        }
    }
    Spacer(Modifier.height(ScnuSpace.xl))
}

/* ─────────────────────────── 搜索结果 ─────────────────────────── */

@Composable
private fun SearchContent(
    results: List<FeatureTile>,
    query: String,
    onOpen: (String) -> Unit,
    onLongPress: () -> Unit,
) {
    Spacer(Modifier.height(ScnuSpace.xs))
    when {
        results.isNotEmpty() -> ScnuGroup(
            title = "全部功能",
            headerAction = { GroupCount("${results.size} 项") },
        ) {
            FeatureGroupRows(tiles = results, onOpen = onOpen, onLongPress = onLongPress)
        }

        // 空查询还空列表 = 全部功能都被隐藏了，不是「没搜到」。
        query.isBlank() -> ScnuStateView(title = "全部功能都已隐藏", body = "点「编辑」再点眼睛恢复显示")

        // 事实 + 下一步，一屏只说一句。
        else -> ScnuStateView(title = "没有找到", body = "试试功能名或分类")
    }
    Spacer(Modifier.height(ScnuSpace.xl))
}

/* ─────────────────────────── 编辑态 ─────────────────────────── */

@Composable
private fun EditContent(
    order: List<String>,
    hidden: Set<String>,
    tilesByRoute: Map<String, FeatureTile>,
    onToggleHidden: (String) -> Unit,
    onMove: (List<String>) -> Unit,
    onDragEnd: () -> Unit,
) {
    Spacer(Modifier.height(ScnuSpace.xs))
    Text(
        "长按拖动排序，点眼睛隐藏",
        style = ScnuType.Description,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(Modifier.height(ScnuSpace.xs))
    // order 只含目录内 route；filter 只做防御（目录里被移除的 route 不会画出空行）。
    val rows = order.filter { it in tilesByRoute }
    ScnuGroup {
        ScnuEditList(
            items = rows,
            onMove = onMove,
            // 与浏览态同一行高（56dp）；分隔线缩进到图标列之后（16 + 24 + 16 = 56dp）。
            headerMinHeight = FeatureRowHeight,
            itemShape = ScnuGeometry.InnerShape,
            isHidden = { route -> route in hidden },
            onToggleHidden = onToggleHidden,
            itemLabel = { route -> tilesByRoute[route]?.label ?: route },
            liveReorder = true,
            onDragEnd = onDragEnd,
            divider = { ScnuDivider(startIndent = IconRowIndent) },
            leading = { state ->
                val tile = tilesByRoute[state.id]
                if (tile != null) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = tile.icon,
                            contentDescription = null,
                            tint = if (state.hidden) inkTertiary() else MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(ScnuGeometry.IconSize),
                        )
                        Spacer(Modifier.width(ScnuSpace.m))
                        Text(
                            tile.label,
                            style = ScnuType.RowTitle,
                            color = if (state.hidden) inkTertiary() else MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            },
        )
    }
    Spacer(Modifier.height(ScnuSpace.xl))
}

/* ─────────────────────────── 行容器 ─────────────────────────── */

/**
 * 功能行：手机一列，平板（宽 ≥900dp）折成左右两列。
 *
 * 不换成 LazyVerticalGrid：外层已经是可滚动的 Column（COUI 折叠顶栏依赖它），
 * 再套一个懒加载网格会把高度测量和滚动都变成两层。直接对半分，行数少时仍然是单列。
 */
@Composable
private fun FeatureGroupRows(
    tiles: List<FeatureTile>,
    onOpen: (String) -> Unit,
    onLongPress: () -> Unit,
) {
    // 4 项起才折列：3 项对半成 2+1 时右列只剩一行，分隔线拉满两行高度看起来像错位。
    // 阈值按「一列放得下就不拆」定，而不是按页高，避免同一组在不同平板上折法不同。
    if (tiles.size > 3 && rememberTwoPane()) {
        val half = (tiles.size + 1) / 2
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
            FeatureRowColumn(tiles.take(half), onOpen, onLongPress, Modifier.weight(1f))
            Box(
                Modifier
                    .fillMaxHeight()
                    .width(0.5.dp)
                    .background(MaterialTheme.colorScheme.outlineVariant),
            )
            FeatureRowColumn(tiles.drop(half), onOpen, onLongPress, Modifier.weight(1f))
        }
    } else {
        FeatureRowColumn(tiles, onOpen, onLongPress, Modifier.fillMaxWidth())
    }
}

/** 一列 56dp 行；分隔线缩进到图标列之后（16 + 24 + 16 = 56dp）。 */
@Composable
private fun FeatureRowColumn(
    tiles: List<FeatureTile>,
    onOpen: (String) -> Unit,
    onLongPress: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier) {
        tiles.forEachIndexed { index, tile ->
            // 右列第一行不画分隔线：卡面顶缘会多出一条只跨半张卡的横线。
            if (index > 0) ScnuDivider(startIndent = IconRowIndent)
            key(tile.route) {
                FeatureBrowseRow(
                    tile = tile,
                    onClick = { onOpen(tile.route) },
                    onLongClick = onLongPress,
                )
            }
        }
    }
}

/** 组标题右侧计数：12sp 次要色。 */
@Composable
private fun GroupCount(text: String) {
    Text(
        text,
        style = ScnuType.Caption,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
    )
}

/* ─────────────────────────── 顶栏文字动作 ─────────────────────────── */

/** 顶栏文字动作：40dp 高胶囊、14sp Accent，不参与图标动作的 40dp 圆钮。 */
@Composable
private fun TopTextAction(
    text: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val dark = CouiTheme.isDark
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
            .padding(horizontal = ScnuSpace.s),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            style = ScnuType.RowValue,
            color = if (enabled) cs.primary else cs.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

/** InkTertiary 只用于图标降权，不承载正文。 */
@Composable
private fun inkTertiary(): Color =
    MaterialTheme.colorScheme.onSurfaceVariant
