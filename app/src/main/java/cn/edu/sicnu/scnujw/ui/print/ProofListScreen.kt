package cn.edu.sicnu.scnujw.ui.print

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import com.itos.coui.scroll.couiVerticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import cn.edu.sicnu.scnujw.core.jw.SchoolProof
import cn.edu.sicnu.scnujw.ui.common.ScnuDivider
import cn.edu.sicnu.scnujw.ui.common.ScnuGroup
import cn.edu.sicnu.scnujw.ui.common.ScnuPage
import cn.edu.sicnu.scnujw.ui.common.ScnuRow
import cn.edu.sicnu.scnujw.ui.common.ScnuSearchField
import cn.edu.sicnu.scnujw.ui.common.ScnuStateView
import cn.edu.sicnu.scnujw.ui.common.rememberTwoPane
import cn.edu.sicnu.scnujw.ui.common.scnuTopInset
import cn.edu.sicnu.scnujw.ui.theme.ScnuGeometry
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpace

/**
 * 证明清单：固定 13 项，准考证由 [SchoolProof.menuOrder] 置顶，一张分组卡内竖向排列。
 * 顺序不在 UI 侧重排，避免与服务端/参考实现的入口顺序漂移；搜索只做过滤，不改变顺序。
 */
@Composable
fun ProofListScreen(nav: NavController? = null) {
    val proofs = SchoolProof.menuOrder
    var query by rememberSaveable { mutableStateOf("") }
    val keyword = query.trim()
    val filtered = remember(keyword) {
        if (keyword.isEmpty()) proofs
        else proofs.filter { it.title.contains(keyword, ignoreCase = true) }
    }
    ScnuPage(
        title = "打印证明",
        wideMaxWidth = 1100.dp,
        onBack = nav?.let { n -> { n.navigateUp() } },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .couiVerticalScroll(rememberScrollState())
                .padding(top = scnuTopInset(), bottom = ScnuSpace.l),
        ) {
            // 搜索常驻：13 项在单屏内能滚完，但「英文版」「毕业版」这类近名条目靠键入更快
            ScnuSearchField(
                value = query,
                onValueChange = { query = it },
                placeholder = "搜索证明",
                modifier = Modifier.padding(
                    start = ScnuGeometry.PageMargin,
                    end = ScnuGeometry.PageMargin,
                    top = ScnuSpace.xs,
                    bottom = ScnuSpace.s,
                ),
            )
            if (filtered.isEmpty()) {
                ScnuStateView(
                    title = "没有匹配的证明",
                    body = "换个关键词，或清除搜索。",
                )
            } else if (rememberTwoPane() && filtered.size > 3) {
                // 平板：对半折成左右两列（阈值与「全部功能」一致：一列放得下就不拆）。
                // 不按页高判断，也就不用给不同尺寸各写一套。
                val half = (filtered.size + 1) / 2
                // 两列共用一张分组卡：卡面与分栏都在，视觉才和手机同一套。
                ScnuGroup {
                    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                        ProofColumn(filtered.take(half), nav, Modifier.weight(1f))
                        Box(
                            Modifier
                                .fillMaxHeight()
                                .width(0.5.dp)
                                .background(MaterialTheme.colorScheme.outlineVariant),
                        )
                        ProofColumn(filtered.drop(half), nav, Modifier.weight(1f))
                    }
                }
            } else {
                ScnuGroup {
                    filtered.forEachIndexed { index, proof ->
                        // 无图标列：分隔线缩进到内容内距，与标题左缘对齐
                        if (index > 0) ScnuDivider(startIndent = ScnuGeometry.CardInset)
                        ScnuRow(
                            title = proof.title,
                            onClick = { nav?.navigate("proof/${proof.name}") },
                            trailing = {
                                Icon(
                                    Icons.Filled.ChevronRight,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp),
                                )
                            },
                        )
                    }
                }
            }
        }
    }
}

/** 平板两列里的单列证明清单。 */
@Composable
private fun ProofColumn(
    proofs: List<SchoolProof>,
    nav: NavController?,
    modifier: Modifier = Modifier,
) {
    Column(modifier) {
        proofs.forEachIndexed { index, proof ->
            // 只在本列第二行起画分隔线：右列第一行若也画，会在卡面顶缘多出一条
            // 只跨半张卡横线，看起来像内容被裁断。
            if (index > 0) ScnuDivider(startIndent = ScnuGeometry.CardInset)
            ScnuRow(
                title = proof.title,
                onClick = { nav?.navigate("proof/${proof.name}") },
                trailing = {
                    Icon(
                        Icons.Filled.ChevronRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                },
            )
        }
    }
}
