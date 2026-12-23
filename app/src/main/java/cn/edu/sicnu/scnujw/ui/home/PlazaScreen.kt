package cn.edu.sicnu.scnujw.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import cn.edu.sicnu.scnujw.ui.common.AdminGate
import cn.edu.sicnu.scnujw.ui.common.ServiceCatalog
import cn.edu.sicnu.scnujw.ui.common.ServiceEntry
import cn.edu.sicnu.scnujw.ui.common.TabPrefs
import cn.edu.sicnu.scnujw.ui.common.rememberTwoPane
import cn.edu.sicnu.scnujw.ui.common.ScnuPage
import cn.edu.sicnu.scnujw.ui.common.ScnuResizableSplit
import cn.edu.sicnu.scnujw.ui.common.scnuTopInset
import cn.edu.sicnu.scnujw.ui.openFeatureRoute
import cn.edu.sicnu.scnujw.ui.theme.ScnuGeometry
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpace
import cn.edu.sicnu.scnujw.ui.theme.ScnuType

/**
 * 生活广场（route `plaza`，2.2.5 重做）。
 *
 * **作用域**：仍只是**一个模块内部**的顶栏 Tab，不动底栏、不动 `AppScaffold` 的导航结构。
 *
 * 结构：
 * ```
 * 四项 Tab（等宽，窄屏可横滑；默认「校园生活」）
 *   校园生活     ServiceCatalog.campusPlaza（快递取件打头，2.2.8 重排）
 *   AFP          单列大卡（本轮只放框架）
 *   推荐         二级分类 + 瀑布流骨架（2.2.8 由「发现」改名）
 *   川师微生活   ServiceCatalog.wslPlaza（五个子块 + 图书馆/一卡通/学习进度/假期登记）
 * ```
 *
 * 平板 7:3：**左 7 分与手机完全一致**（同一个 `PlazaContent`，不写第二套）；
 * 右 3 分是「个人状态栏」= 今日课程 + 今日待办，两段都复用首页现有组件。
 */
@Composable
fun PlazaScreen(
    nav: NavController,
    todayCard: @Composable () -> Unit,
    todoCard: @Composable () -> Unit,
) {
    val ctx = LocalContext.current
    val twoPane = rememberTwoPane()

    ScnuPage(title = null, largeTitle = false) { padding ->
        val root = Modifier
            .fillMaxSize()
            .padding(padding)
            .padding(top = scnuTopInset())

        if (twoPane) {
            ScnuResizableSplit(
                id = "plaza",
                // 2.2.5：从 0.58 收到 0.70 —— 用户要求 7:3，且左栏现在是卡流不是看板、需要更宽。
                defaultFraction = 0.70f,
                minFraction = 0.55f,
                maxFraction = 0.82f,
                modifier = root,
                left = {
                    PlazaContent(nav = nav, fillHeight = true)
                },
                right = {
                    // 个人状态栏：今日课程 + 今日待办，复用首页组件（不新写卡片）
                    LazyColumn(
                        Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(
                            start = ScnuSpace.s,
                            end = ScnuGeometry.PageMargin,
                            top = ScnuSpace.xs,
                            bottom = ScnuSpace.xl,
                        ),
                        verticalArrangement = Arrangement.spacedBy(ScnuSpace.s),
                    ) {
                        item("plaza-status-title") {
                            Text(
                                "个人状态",
                                style = ScnuType.SectionTitle,
                                color = MaterialTheme.colorScheme.onBackground,
                            )
                        }
                        item("plaza-today") { todayCard() }
                        item("plaza-todo") { todoCard() }
                    }
                },
            )
        } else {
            PlazaContent(nav = nav, fillHeight = true, modifier = root)
        }
    }
}

/**
 * 手机与平板左栏共用的那一块：Tab 栏 + 当前栏内容。
 *
 * 抽出来是为了让「左 7 分与手机端一致」这句话在代码里也成立 ——
 * 只有一套渲染路径，平板不可能自己漂。
 */
@Composable
internal fun PlazaContent(
    nav: NavController,
    fillHeight: Boolean,
    modifier: Modifier = Modifier,
) {
    val ctx = LocalContext.current
    var tab by rememberSaveable { mutableStateOf(PlazaTab.DEFAULT) }

    Column(if (fillHeight) modifier.fillMaxSize() else modifier) {
        PlazaTabBar(
            selected = tab,
            onSelect = { tab = it },
            modifier = Modifier.padding(horizontal = ScnuGeometry.PageMargin),
        )
        Spacer(Modifier.height(ScnuSpace.xs))
        val padding = PaddingValues(
            start = ScnuGeometry.PageMargin,
            end = ScnuGeometry.PageMargin,
            top = ScnuSpace.xxs,
            bottom = ScnuSpace.xl,
        )
        val open: (ServiceEntry) -> Unit = { entry ->
            if (entry.route != null) {
                nav.openFeatureRoute(entry.route, TabPrefs.load(ctx))
            } else {
                runCatching {
                    ctx.startActivity(
                        android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(entry.url))
                            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                }
            }
        }
        // 2.2.18：淋浴 / 一卡通 / 住理饮水对非管理员隐藏（与「我的」页同一份判据）。
        // 这次调用会读 Keystore 缓存里的云端 role，`remember` 一次就够，不要放进 `when` 里每帧算。
        val admin = remember(ctx) { AdminGate.visible(ctx) }
        when (tab) {
            // 2.2.8：两份清单都是广场专用的（「我的」页仍读 life / school / wsl）。
            PlazaTab.CAMPUS -> PlazaServiceGrid(
                ServiceCatalog.visible(ServiceCatalog.campusPlaza, admin), nav, open, padding,
            )
            PlazaTab.WSL -> PlazaServiceGrid(
                ServiceCatalog.visible(ServiceCatalog.wslPlaza, admin), nav, open, padding,
            )
            PlazaTab.RECOMMEND -> PlazaRecommendPane(contentPadding = padding)
            PlazaTab.AFP -> PlazaFeedStub(contentPadding = padding, caption = AFP_CAPTION)
        }
    }
}
