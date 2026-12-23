package cn.edu.sicnu.scnujw.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import cn.edu.sicnu.scnujw.ui.common.ScnuSectionTitle
import cn.edu.sicnu.scnujw.ui.common.ServiceEntry
import cn.edu.sicnu.scnujw.ui.theme.ScnuGeometry
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpace
import cn.edu.sicnu.scnujw.ui.theme.ScnuType

/**
 * 广场里「生活服务」「学校服务」「川师微生活」三栏共用的双列卡片流（2.2.5）。
 *
 * 内容来自 [cn.edu.sicnu.scnujw.ui.common.ServiceCatalog] —— 与「我的」页是同一份清单，
 * 这里只换外观（行 → 卡片砖），不另立一套入口。
 */
@Composable
internal fun PlazaServiceGrid(
    entries: List<ServiceEntry>,
    nav: NavController,
    onOpen: (ServiceEntry) -> Unit,
    contentPadding: PaddingValues,
    title: String? = null,
    footer: (@Composable () -> Unit)? = null,
) {
    // 2.2.6：固定列数，不用 Adaptive。
    //
    // Adaptive(160.dp) 在 360dp 手机上算出 2 列、每列 158dp，但列数不一定除得尽 ——
    // 剩下的那一点像素会留在右侧，看起来就是「没铺满」。固定列数 + `fillMaxSize`
    // 把宽度全部分给卡片，手机 2 列、小平板 3 列、宽屏 4 列。
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val columns = when {
            maxWidth < 600.dp -> 2
            maxWidth < 900.dp -> 3
            else -> 4
        }
        LazyVerticalGrid(
            columns = GridCells.Fixed(columns),
            modifier = Modifier.fillMaxSize(),
            contentPadding = contentPadding,
            horizontalArrangement = Arrangement.spacedBy(ScnuSpace.s),
            verticalArrangement = Arrangement.spacedBy(ScnuSpace.s),
        ) {
            if (title != null) {
                item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                    ScnuSectionTitle(title = title, count = "${entries.size} 项")
                }
            }
            gridItems(entries, key = { it.label }) { entry ->
                ServiceTile(entry) { onOpen(entry) }
            }
            if (footer != null) {
                item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                    footer()
                }
            }
        }
    }
}

/** 一张服务卡：图标砖 + 名称 + 一句说明。外链项右上角带「外链」标记。 */
@Composable
private fun ServiceTile(entry: ServiceEntry, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Box(
        Modifier
            .fillMaxWidth()
            .clip(ScnuGeometry.CardShape)
            .background(cs.surfaceContainer)
            .clickable(onClickLabel = "打开${entry.label}", onClick = onClick)
            .padding(ScnuSpace.m),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(ScnuSpace.xs)) {
            Box(
                Modifier
                    .size(ScnuGeometry.IconTile)
                    .clip(ScnuGeometry.InnerShape)
                    .background(cs.primary.copy(alpha = 0.12f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    entry.icon,
                    contentDescription = null,
                    tint = cs.primary,
                    modifier = Modifier.size(ScnuGeometry.IconSize),
                )
            }
            Text(
                entry.label,
                style = ScnuType.RowTitle,
                color = cs.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (entry.hint.isNotBlank()) {
                // 2.2.6：副标题收成单行。这些 hint 都是六七个字的短句，
                // 允许换行只会让同一行的卡片高低不一，反而更乱。
                Text(
                    entry.hint,
                    style = ScnuType.Caption,
                    color = cs.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * 「AFP」的框架页（2.2.5；2.2.8 起只剩它在用）。
 *
 * 只放**骨架块 + 一句「内容建设中」**，不写任何虚构的帖子：假内容比空白更糟糕，
 * 而且以后真接内容时没人分得清哪些是占位。
 *
 * 2.2.8：「发现」改名「推荐」并另写了 [PlazaRecommendPane]（有二级分类），
 * 这个方法因此只剩 AFP 一个调用点、只剩**单列**一种形态，`twoColumn` 参数随之删掉 ——
 * 留一个永远传 false 的开关只会在下次阅读时误导人。
 */
@Composable
internal fun PlazaFeedStub(
    contentPadding: PaddingValues,
    caption: String,
) {
    val cs = MaterialTheme.colorScheme
    LazyVerticalGrid(
        columns = GridCells.Fixed(1),
        modifier = Modifier.fillMaxSize(),
        contentPadding = contentPadding,
        horizontalArrangement = Arrangement.spacedBy(ScnuSpace.s),
        verticalArrangement = Arrangement.spacedBy(ScnuSpace.s),
    ) {
        // 等高三块；仍然是纯占位（单列大卡的形态）
        val heights = listOf(120, 120, 120)
        items(
            count = heights.size,
            key = { i -> "stub-$i" },
        ) { i ->
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(heights[i].dp)
                    .clip(ScnuGeometry.CardShape)
                    .background(cs.surfaceContainer),
            )
        }
        item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(vertical = ScnuSpace.l),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("内容建设中", style = ScnuType.RowTitle, color = cs.onSurface)
                Spacer(Modifier.height(ScnuSpace.xxs))
                Text(
                    caption,
                    style = ScnuType.Description,
                    color = cs.onSurfaceVariant,
                )
            }
        }
    }
}

/** 「AFP」这张卡片的副标题（2.2.8 起「发现」已改成「推荐」，这一份只剩它用）。 */
internal const val AFP_CAPTION = "以后这里放 AFP 自己的内容"
