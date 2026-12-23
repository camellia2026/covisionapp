package cn.edu.sicnu.scnujw.ui.competition

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import cn.edu.sicnu.scnujw.core.competition.NavCompetition
import cn.edu.sicnu.scnujw.core.competition.NavStage
import cn.edu.sicnu.scnujw.core.competition.dateStatusLabel
import cn.edu.sicnu.scnujw.core.competition.stageLabel
import cn.edu.sicnu.scnujw.ui.common.LocalScnuNavBarInset
import cn.edu.sicnu.scnujw.ui.common.ScnuBadge
import cn.edu.sicnu.scnujw.ui.common.ScnuBadgeTone
import cn.edu.sicnu.scnujw.ui.common.ScnuDivider
import cn.edu.sicnu.scnujw.ui.common.ScnuGroup
import cn.edu.sicnu.scnujw.ui.common.ScnuNotice
import cn.edu.sicnu.scnujw.ui.common.ScnuNoticeTone
import cn.edu.sicnu.scnujw.ui.common.ScnuPage
import cn.edu.sicnu.scnujw.ui.common.ScnuRow
import cn.edu.sicnu.scnujw.ui.common.ScnuSectionTitle
import cn.edu.sicnu.scnujw.ui.common.ScnuStateView
import cn.edu.sicnu.scnujw.ui.common.rememberWideLayout
import cn.edu.sicnu.scnujw.ui.common.scnuTopInset
import cn.edu.sicnu.scnujw.ui.theme.ScnuGeometry
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpace
import cn.edu.sicnu.scnujw.ui.theme.ScnuType

/**
 * 竞赛详情（route `competition/{id}`）。
 *
 * **2.1.2 起用原生渲染，不再注入网页**。上一版靠 WebView 打开源页再模拟点击定位条目，
 * 三个固有缺陷：源页一改版就失联、定位失败要出兜底按钮、整页样式不受主题控制。
 * 新目录的数据字段已经足够完整（简介 / 要求 / 评审 / 报名窗口 / 各阶段起止与可信度 / 官网链接），
 * 原生渲染更稳，也能与山茶花主题一致。
 *
 * **2.1.3 起宽屏分两栏**：左边结论（报名窗口、赛程阶段、面向年级/赛制），右边细节（简介、要求、
 * 评审、链接）。手机上仍是单列 —— 长文在 400dp 宽里读起来比分栏舒服。
 *
 * `id` 是字符串（`sicnu-2025-011` 这种），不再是旧的 Int 行号。
 */
@Composable
fun CompetitionDetailScreen(
    nav: NavController,
    id: String,
    vm: NavigatorViewModel = viewModel(),
) {
    val ctx = LocalContext.current
    LaunchedEffect(Unit) { vm.load(ctx) }
    val entry = vm.catalog?.competition(id)
    val wide = rememberWideLayout()

    ScnuPage(
        title = entry?.displayName ?: "竞赛详情",
        subtitle = entry?.level?.let { "目录等级 $it" },
        onBack = { nav.navigateUp() },
        largeTitle = false,
    ) { padding ->
        when {
            vm.loading -> Box(
                Modifier.fillMaxSize().padding(padding),
                contentAlignment = Alignment.Center,
            ) { ScnuStateView(title = "正在读取赛事", loading = true) }

            entry == null -> Box(
                Modifier.fillMaxSize().padding(padding),
                contentAlignment = Alignment.Center,
            ) {
                ScnuStateView(
                    title = "找不到这项赛事",
                    body = "目录数据可能已更新，请返回列表重新进入。",
                    actionLabel = "返回",
                    onAction = { nav.navigateUp() },
                )
            }

            else -> {
                val openUrl: (String) -> Unit = { url ->
                    runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                }
                if (wide) DetailBodyWide(entry, padding, openUrl) else DetailBody(entry, padding, openUrl)
            }
        }
    }
}

/* ─────────────────────────── 单列（手机） ─────────────────────────── */

@Composable
private fun DetailBody(
    c: NavCompetition,
    padding: PaddingValues,
    openUrl: (String) -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(padding),
        contentPadding = PaddingValues(
            start = ScnuSpace.m,
            end = ScnuSpace.m,
            top = scnuTopInset() + ScnuSpace.s,
            bottom = ScnuSpace.xl + LocalScnuNavBarInset.current,
        ),
        verticalArrangement = Arrangement.spacedBy(ScnuSpace.m),
    ) {
        headItem(c)
        registrationItems(c)
        stageItems(c)
        bodyTextItems(c)
        metaItem(c)
        linkItems(c, openUrl)
        verifiedItem(c)
    }
}

/* ─────────────────────────── 两栏（平板） ─────────────────────────── */

@Composable
private fun DetailBodyWide(
    c: NavCompetition,
    padding: PaddingValues,
    openUrl: (String) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxSize()
            .padding(padding)
            .padding(top = scnuTopInset()),
    ) {
        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxHeight(),
            contentPadding = PaddingValues(
                start = ScnuSpace.m,
                end = ScnuSpace.s,
                top = ScnuSpace.s,
                bottom = ScnuSpace.xl + LocalScnuNavBarInset.current,
            ),
            verticalArrangement = Arrangement.spacedBy(ScnuSpace.m),
        ) {
            headItem(c)
            registrationItems(c)
            stageItems(c)
            metaItem(c)
        }
        Box(Modifier.fillMaxHeight().width(0.5.dp).background(cs.outline))
        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxHeight(),
            contentPadding = PaddingValues(
                start = ScnuSpace.s,
                end = ScnuSpace.m,
                top = ScnuSpace.s,
                bottom = ScnuSpace.xl + LocalScnuNavBarInset.current,
            ),
            verticalArrangement = Arrangement.spacedBy(ScnuSpace.m),
        ) {
            bodyTextItems(c)
            linkItems(c, openUrl)
            verifiedItem(c)
        }
    }
}

/* ─────────────────────────── 分段（两套版式共用） ─────────────────────────── */

private fun LazyListScope.headItem(c: NavCompetition) {
    item("head") {
        ScnuGroup {
            Column(Modifier.padding(ScnuGeometry.CardInset)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ScnuBadge(text = c.level, tone = ScnuBadgeTone.Accent)
                    if (c.isClause) {
                        Spacer(Modifier.width(ScnuSpace.xs))
                        ScnuBadge(text = "获奖认定条款", tone = ScnuBadgeTone.Neutral)
                    }
                    Spacer(Modifier.weight(1f))
                    if (c.season.isNotBlank()) {
                        Text(
                            c.season,
                            style = ScnuType.Caption,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Spacer(Modifier.height(ScnuSpace.xs))
                Text(c.name, style = ScnuType.SectionTitle, color = MaterialTheme.colorScheme.onSurface)
                if (c.tagline.isNotBlank()) {
                    Spacer(Modifier.height(ScnuSpace.xxs))
                    Text(
                        c.tagline,
                        style = ScnuType.RowSummary,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (c.subjects.isNotEmpty()) {
                    Spacer(Modifier.height(ScnuSpace.s))
                    Row(horizontalArrangement = Arrangement.spacedBy(ScnuSpace.xs)) {
                        c.subjects.forEach { ScnuBadge(text = it, tone = ScnuBadgeTone.Neutral) }
                    }
                }
            }
            if (c.organizer.isNotBlank()) {
                ScnuDivider()
                Column(Modifier.padding(ScnuGeometry.CardInset)) {
                    Text(
                        "主办单位",
                        style = ScnuType.Caption,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(ScnuSpace.xxs))
                    Text(c.organizer, style = ScnuType.RowSummary, color = MaterialTheme.colorScheme.onSurface)
                }
            }
        }
    }
}

private fun LazyListScope.registrationItems(c: NavCompetition) {
    val reg = c.registration ?: return
    if (reg.start.isBlank() && reg.end.isBlank() && reg.note.isBlank()) return
    item("reg-title") { ScnuSectionTitle("报名") }
    item("reg") {
        ScnuGroup {
            ScnuRow(
                title = buildString {
                    append(reg.start.ifBlank { "待定" })
                    append(" → ")
                    append(reg.end.ifBlank { "待定" })
                },
                summary = dateStatusLabel(reg.status).ifBlank { null },
            )
            if (reg.note.isNotBlank()) {
                ScnuDivider()
                Text(
                    reg.note,
                    style = ScnuType.Description,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(
                        horizontal = ScnuGeometry.CardInset,
                        vertical = ScnuSpace.s,
                    ),
                )
            }
        }
    }
}

private fun LazyListScope.stageItems(c: NavCompetition) {
    if (c.stages.isEmpty()) return
    item("stages-title") { ScnuSectionTitle("赛程阶段", count = "${c.stages.size} 段") }
    item("stages") {
        ScnuGroup {
            c.stages.forEachIndexed { i, s ->
                if (i > 0) ScnuDivider(startIndent = ScnuGeometry.CardInset)
                StageRow(s)
            }
        }
    }
}

private fun LazyListScope.bodyTextItems(c: NavCompetition) {
    sectionOf("赛事简介", c.summary)?.let { (k, body) -> item(k) { TextCard("赛事简介", body) } }
    sectionOf("参赛要求", c.requirements)?.let { (k, body) -> item(k) { TextCard("参赛要求", body) } }
    sectionOf("评审方式", c.assessment)?.let { (k, body) -> item(k) { TextCard("评审方式", body) } }
}

private fun LazyListScope.metaItem(c: NavCompetition) {
    if (c.grades.isBlank() && c.format.isBlank()) return
    item("meta") {
        ScnuGroup {
            if (c.grades.isNotBlank()) ScnuRow(title = "面向年级", summary = c.grades)
            if (c.grades.isNotBlank() && c.format.isNotBlank()) ScnuDivider()
            if (c.format.isNotBlank()) ScnuRow(title = "赛制", summary = c.format)
        }
    }
}

private fun LazyListScope.linkItems(c: NavCompetition, openUrl: (String) -> Unit) {
    if (c.links.isEmpty()) return
    item("links-title") { ScnuSectionTitle("官方链接", count = "${c.links.size} 个") }
    item("links") {
        ScnuGroup {
            c.links.forEachIndexed { i, link ->
                if (i > 0) ScnuDivider()
                ScnuRow(
                    title = link.label.ifBlank { link.url },
                    summary = buildString {
                        append(
                            when (link.type) {
                                "school" -> "校内"
                                "province" -> "省级"
                                "national" -> "全国"
                                else -> "其他"
                            },
                        )
                        // 2.2.19：`pending` 是「2026 目录里没核实过」的链接（多数是省/国家级
                        // 通知页，地址仍是 2025 那一条）。如实标出来，别让它看起来像刚核对过。
                        when (link.status) {
                            "verified" -> append(" · 已核验")
                            "pending" -> append(" · 未核实，可能已过期")
                        }
                    },
                    trailing = {
                        Text(
                            "↗",
                            style = ScnuType.RowTitle,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    },
                    // 只有带 http 的才可点；坏链接保持为普通行，不假装能打开。
                    onClick = { openUrl(link.url) }.takeIf { link.url.startsWith("http") },
                )
            }
        }
    }
}

private fun LazyListScope.verifiedItem(c: NavCompetition) {
    // 2.2.19：目录年份与「未收录」都要说清楚 —— 2026 目录换了之后，
    // 只有 2025 收录过的条目仍然挂着 2025 的内容，读者需要知道这条是从哪来的。
    val catalogLine = when {
        c.catalogYear >= 2026 -> "收录于四川师范大学 ${c.catalogYear} 年学科竞赛目录。"
        c.catalogYear > 0 -> "本条不在 ${c.catalogYear + 1} 年目录中，按 ${c.catalogYear} 年目录保留。"
        else -> ""
    }
    if (c.catalogNote.isNotBlank()) {
        item("catalog-note") {
            ScnuNotice(text = c.catalogNote, tone = ScnuNoticeTone.Info)
        }
    }
    if (c.verifiedAt.isBlank() && catalogLine.isBlank()) return
    item("verified") {
        ScnuNotice(
            text = listOfNotNull(
                catalogLine.takeIf { it.isNotBlank() },
                "本条目信息核验于 ${c.verifiedAt}。".takeIf { c.verifiedAt.isNotBlank() },
                "时间与要求以主办单位最新通知为准。",
            ).joinToString(""),
            tone = ScnuNoticeTone.Info,
        )
    }
}

/* ─────────────────────────── 组件 ─────────────────────────── */

@Composable
private fun StageRow(s: NavStage) {
    val cs = MaterialTheme.colorScheme
    Column(Modifier.padding(horizontal = ScnuGeometry.CardInset, vertical = ScnuSpace.s)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stageLabel(s.type), style = ScnuType.RowTitle, color = cs.onSurface)
            Spacer(Modifier.weight(1f))
            Text(
                buildString {
                    append(s.start.ifBlank { "待定" })
                    if (s.end.isNotBlank()) append(" → ${s.end}")
                },
                style = ScnuType.RowValue,
                color = cs.onSurfaceVariant,
            )
        }
        val status = dateStatusLabel(s.status)
        if (status.isNotBlank() || s.note.isNotBlank()) {
            Spacer(Modifier.height(2.dp))
            Text(
                buildString {
                    if (status.isNotBlank()) append("$status · ")
                    append(s.note)
                },
                style = ScnuType.Description,
                color = cs.onSurfaceVariant,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun TextCard(title: String, body: String) {
    ScnuGroup {
        Column(Modifier.padding(ScnuGeometry.CardInset)) {
            Text(title, style = ScnuType.Caption, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(ScnuSpace.xs))
            Text(body, style = ScnuType.Body, color = MaterialTheme.colorScheme.onSurface)
        }
    }
}

/** 只有正文非空时才产出「key to body」，避免出现空卡片。 */
private fun sectionOf(title: String, body: String): Pair<String, String>? =
    if (body.isBlank()) null else "sec-$title" to body
