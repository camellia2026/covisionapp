package cn.edu.sicnu.scnujw.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import cn.edu.sicnu.scnujw.ui.common.ScnuChip
import cn.edu.sicnu.scnujw.ui.common.ScnuSectionTitle
import cn.edu.sicnu.scnujw.ui.theme.ScnuGeometry
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpace
import cn.edu.sicnu.scnujw.ui.theme.ScnuType

/**
 * 「推荐」栏的二级分类（2.2.8）。
 *
 * **骨架的全部可扩展点就是这个枚举**：以后加一类内容，加一行常量即可，布局不用动。
 * 顺序即 chip 顺序；[DEFAULT] 必须是第一项 —— 进「推荐」先看到的是汇总，不是某个分类。
 */
internal enum class RecommendTab(val label: String, val hint: String) {
    ALL("全部", "所有内容按分类排在这里"),
    AI_DAILY("AI 日报", "每天一份 AI 圈的要点"),
    ;

    companion object {
        val DEFAULT = ALL
    }
}

/**
 * 「推荐」一栏：顶部分类 chip 行 + 内容区（2.2.8）。
 *
 * 为什么二级用 `ScnuChip` 而不是再画一条下划线 Tab：顶栏那一条是**导航**（换整个栏目），
 * 这一条是**筛选**（同一批内容换个切片）。两种语义在视觉上必须能分开，否则用户会以为
 * 点第二行还会换页。全项目零 `TabRow` / `ScrollableTabRow` 用法，`ScnuSegmented` 又只适合
 * 2–3 项的分段控件（胶囊轨道 + 选中位移），都不合适。
 *
 * 内容区**只有空态**：这一轮只搭骨架，不写任何虚构条目 —— 假内容比空白更糟糕，
 * 以后接真内容时也没人分得清哪些是占位。
 */
@Composable
internal fun PlazaRecommendPane(contentPadding: PaddingValues) {
    var tab by rememberSaveable { mutableStateOf(RecommendTab.DEFAULT) }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = ScnuGeometry.PageMargin),
            horizontalArrangement = Arrangement.spacedBy(ScnuSpace.xs),
        ) {
            RecommendTab.entries.forEach { entry ->
                ScnuChip(
                    selected = entry == tab,
                    onClick = { tab = entry },
                    label = entry.label,
                )
            }
        }
        Spacer(Modifier.height(ScnuSpace.xxs))
        // 「全部」按分类分段（每段一个分类名 + 一张空态卡）；单个分类页只画自己那一段。
        // 两处都用同一个分类名，切 chip 时不会觉得标题跳了一下。
        val sections = if (tab == RecommendTab.ALL) {
            RecommendTab.entries.filter { it != RecommendTab.ALL }
        } else {
            listOf(tab)
        }
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = contentPadding,
            verticalArrangement = Arrangement.spacedBy(ScnuSpace.s),
        ) {
            sections.forEach { section ->
                item(key = "title-${section.name}") {
                    ScnuSectionTitle(title = section.label)
                }
                item(key = "empty-${section.name}") { RecommendEmptyCard(section) }
            }
        }
    }
}

/**
 * 一张空态卡：一句「还没上线」+ 该分类的说明，不画任何假卡片。
 *
 * 分类名由上面的 [ScnuSectionTitle] 给，这里不重复 —— 同一段文字在一屏里出现两次
 * 只会让空态看起来像「加载失败后剩下的残页」。
 */
@Composable
private fun RecommendEmptyCard(tab: RecommendTab) {
    val cs = MaterialTheme.colorScheme
    Column(
        Modifier
            .fillMaxWidth()
            .clip(ScnuGeometry.CardShape)
            .background(cs.surfaceContainer)
            .padding(ScnuSpace.m),
        verticalArrangement = Arrangement.spacedBy(ScnuSpace.xxs),
    ) {
        Text(
            "内容还没上线",
            style = ScnuType.RowSummary,
            color = cs.onSurface,
        )
        Text(
            tab.hint,
            style = ScnuType.Caption,
            color = cs.onSurfaceVariant,
        )
    }
}
