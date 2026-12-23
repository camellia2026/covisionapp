package cn.edu.sicnu.scnujw.ui.ai

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.edu.sicnu.scnujw.core.markdown.Markdown
import cn.edu.sicnu.scnujw.core.markdown.MarkdownMemo
import cn.edu.sicnu.scnujw.core.markdown.MdBlock
import cn.edu.sicnu.scnujw.core.markdown.MdSpan
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpace
import cn.edu.sicnu.scnujw.ui.theme.ScnuType

/**
 * 把 [MdBlock] 渲染成 Compose。
 *
 * 取舍：
 *  - **不用 WebView**：长列表里高度算不准，主题也跟不上；
 *  - **不用 Markwon**：要额外依赖，而且输出是 TextView，拼不进气泡的内边距；
 *  - 表格按等宽列画，列数多时整表横向滚动（手机上五列表格不可能塞进 400dp）。
 *
 * 流式期间每几个 token 会重建一次，所以这里不做任何缓存层 —— 设备侧重组成本远低于
 * 手写 diff 的出错概率。**2.2.21 例外**：整段重解析的成本随消息长度线性涨，
 * 于是解析交给 [MarkdownMemo]（只在安全边界处增量），公式排版交给 `LxCache`（按源码缓存）。
 *
 * ## 数学公式（2.2.21）
 *
 * 行内公式靠 `InlineTextContent` 塞进文字流，块级公式是一张与代码块同几何的卡片。
 * 具体实现在 `LatexRender.kt`；这里只负责把解析结果与渲染结果对上 ——
 * **id 与 `inlineContent` 必须同一次遍历产出**，对不上时 Compose 会直接抛异常把气泡带崩。
 */
@Composable
fun MarkdownText(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.onSurface,
) {
    val memo = remember { MarkdownMemo() }
    val blocks = remember(text) { memo.parse(text) }
    // 2.2.6：**不再 `fillMaxWidth`**。
    //
    // 之前这一行把每个助手气泡都撑到上限宽：一句「好」也占满 95%，
    // 平板上尤其明显（一行字横跨一屏，右侧空一大截）。气泡外层已经是
    // `widthIn(max)` + 自然宽，这里跟着按内容量宽，气泡才会真正贴合文字。
    //
    // 代价：带表格的回答不再自动吃满宽度 —— 表格自带 `fillMaxWidth` + 横向滚动，
    // 会把所在行撑开，行为与之前一致。
    //
    // 2.2.21：包一层 `BoxWithConstraints` 只为拿到**可用宽度**（行内公式过宽时要按比例缩），
    // 不加任何尺寸修饰 —— 量宽行为与之前完全一致。
    BoxWithConstraints(modifier) {
        val maxWidthPx = if (constraints.hasBoundedWidth) constraints.maxWidth.toFloat() else 0f
        Column(verticalArrangement = Arrangement.spacedBy(ScnuSpace.xs)) {
            blocks.forEach { block -> MdBlockView(block, color, maxWidthPx) }
        }
    }
}

@Composable
private fun MdBlockView(block: MdBlock, color: Color, maxWidthPx: Float) {
    val cs = MaterialTheme.colorScheme
    when (block) {
        is MdBlock.Paragraph -> {
            val (s, c) = inline(block.text, color, maxWidthPx)
            Text(
                text = s,
                style = ScnuType.Body,
                color = color,
                // 行内公式的基线以下部分可以画到行盒外（exact-baseline 模式依赖这一条）
                overflow = TextOverflow.Visible,
                inlineContent = c,
            )
        }

        is MdBlock.Heading -> {
            val (s, c) = inline(block.text, color, maxWidthPx)
            Text(
                text = s,
                style = when (block.level) {
                    1 -> ScnuType.SectionTitle
                    2 -> ScnuType.RowTitle
                    else -> ScnuType.Body.copy(fontWeight = FontWeight.SemiBold)
                },
                color = color,
                overflow = TextOverflow.Visible,
                inlineContent = c,
            )
        }

        is MdBlock.CodeBlock -> Box(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(cs.surfaceVariant)
                .horizontalScroll(rememberScrollState())
                .padding(ScnuSpace.s),
        ) {
            Text(
                text = block.code,
                style = ScnuType.Body.copy(
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.5.sp,
                    lineHeight = 18.sp,
                ),
                color = color,
            )
        }

        is MdBlock.MathBlock -> MarkdownLatexBlock(block.tex, color)

        is MdBlock.BulletList -> Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            block.items.forEach { item ->
                Row {
                    Text("•", style = ScnuType.Body, color = color, modifier = Modifier.width(16.dp))
                    val (s, c) = inline(item, color, maxWidthPx)
                    Text(s, style = ScnuType.Body, color = color, overflow = TextOverflow.Visible, inlineContent = c)
                }
            }
        }

        is MdBlock.OrderedList -> Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            block.items.forEachIndexed { index, item ->
                Row {
                    Text(
                        "${block.start + index}.",
                        style = ScnuType.Body,
                        color = color,
                        modifier = Modifier.width(24.dp),
                    )
                    val (s, c) = inline(item, color, maxWidthPx)
                    Text(s, style = ScnuType.Body, color = color, overflow = TextOverflow.Visible, inlineContent = c)
                }
            }
        }

        is MdBlock.Quote -> {
            val (s, c) = inline(block.text, color.copy(alpha = 0.85f), maxWidthPx)
            Row {
                Box(
                    Modifier
                        .width(3.dp)
                        .height(20.dp)
                        .background(cs.outline.copy(alpha = 0.6f)),
                )
                Spacer(Modifier.width(ScnuSpace.s))
                Text(
                    text = s,
                    style = ScnuType.Body,
                    color = color.copy(alpha = 0.85f),
                    overflow = TextOverflow.Visible,
                    inlineContent = c,
                )
            }
        }

        MdBlock.Divider -> Box(
            Modifier
                .fillMaxWidth()
                .height(0.5.dp)
                .background(cs.outline.copy(alpha = 0.5f)),
        )

        is MdBlock.Table -> MarkdownTable(block, color, maxWidthPx)
    }
}

/**
 * 表格：等宽列 + 横向滚动。
 *
 * 列宽按「该列最长文字」估一个近似值而不是用 weight 平分 —— 平分会让「状态」这种
 * 两字列和「主办单位」四字列一样宽，读起来很散。
 */
@Composable
private fun MarkdownTable(table: MdBlock.Table, color: Color, maxWidthPx: Float) {
    val cs = MaterialTheme.colorScheme
    val columnCount = maxOf(table.header.size, table.rows.maxOfOrNull { it.size } ?: 0)
    val widths = remember(table) {
        (0 until columnCount).map { col ->
            val headerLen = table.header.getOrNull(col)?.length ?: 0
            val bodyLen = table.rows.maxOfOrNull { it.getOrNull(col)?.length ?: 0 } ?: 0
            // 8 个汉字 ≈ 112dp；夹在 72dp..200dp，避免一列吃掉整屏
            (maxOf(headerLen, bodyLen) * 14).coerceIn(72, 200).dp
        }
    }
    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(cs.surfaceVariant.copy(alpha = 0.5f))
            .horizontalScroll(rememberScrollState()),
    ) {
        Column(Modifier.padding(ScnuSpace.xs)) {
            Row {
                table.header.forEachIndexed { index, cell ->
                    TableCell(
                        text = cell,
                        width = widths.getOrElse(index) { 96.dp },
                        color = color,
                        weight = FontWeight.SemiBold,
                        maxWidthPx = maxWidthPx,
                    )
                }
            }
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(vertical = 2.dp)
                    .height(0.5.dp)
                    .background(cs.outline.copy(alpha = 0.5f)),
            )
            table.rows.forEach { row ->
                Row {
                    row.forEachIndexed { index, cell ->
                        TableCell(
                            text = cell,
                            width = widths.getOrElse(index) { 96.dp },
                            color = color,
                            maxWidthPx = maxWidthPx,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TableCell(
    text: String,
    width: androidx.compose.ui.unit.Dp,
    color: Color,
    weight: FontWeight? = null,
    maxWidthPx: Float,
) {
    val (s, c) = inline(text, color, maxWidthPx)
    Text(
        text = s,
        style = if (weight != null) ScnuType.Caption.copy(fontWeight = weight) else ScnuType.Caption,
        color = color,
        maxLines = 3,
        overflow = TextOverflow.Ellipsis,
        inlineContent = c,
        modifier = Modifier.width(width).padding(horizontal = 4.dp, vertical = 3.dp),
    )
}

/** 一次行内解析的结果：字符串与它引用的内联内容，必须成对使用。 */
private data class InlineResult(val text: AnnotatedString, val content: Map<String, InlineTextContent>)

/**
 * 行内片段 → AnnotatedString + 内联公式。
 *
 * 链接点击交系统浏览器：应用内没有 WebView 容器，硬塞一个等于多一条要维护的页面。
 *
 * 公式的 id 与 `inlineContent` 都由**同一次**递归产出（[collectMath] 与 [buildInline] 用
 * 同一个遍历顺序），所以不可能出现「字符串里有 id、map 里没有」那种让整页崩的错配。
 */
@Composable
private fun inline(src: String, color: Color, maxWidthPx: Float): InlineResult {
    val spans = remember(src) { Markdown.parseInline(src) }
    val maths = remember(spans) { collectMath(spans) }
    // 一个 measurer 服务这一整段：它自带 32 条布局缓存，多个公式共用才划算
    val measurer = rememberTextMeasurer(cacheSize = 32)
    val content = LinkedHashMap<String, InlineTextContent>(maths.size)
    for ((index, m) in maths.withIndex()) {
        val (_, c) = rememberInlineMath(m.tex, m.display, color, maxWidthPx, measurer)
        content["lx$index"] = c
    }
    val primary = MaterialTheme.colorScheme.primary
    val codeBg = MaterialTheme.colorScheme.surfaceVariant
    val linkStyle = SpanStyle(color = primary, textDecoration = TextDecoration.Underline)
    // 缓存键用 `spans`（字符串与 id 顺序都由它决定），不用 `content` —— 后者每次重组都是新 map
    val annotated = remember(spans, color) {
        buildAnnotatedString {
            var mathIndex = 0
            fun append(span: MdSpan, style: SpanStyle = SpanStyle()) {
                when (span) {
                    is MdSpan.Text -> withStyle(style) { append(span.text) }
                    is MdSpan.Code -> withStyle(
                        style.merge(SpanStyle(fontFamily = FontFamily.Monospace, background = codeBg)),
                    ) { append(span.text) }
                    is MdSpan.Math -> {
                        val id = "lx${mathIndex++}"
                        // alternateText 给读屏用：念源码比念一个空白好
                        appendInlineContent(id, alternateText = span.tex.ifEmpty { " " })
                    }
                    is MdSpan.Bold -> span.children.forEach { append(it, style.merge(SpanStyle(fontWeight = FontWeight.SemiBold))) }
                    is MdSpan.Italic -> span.children.forEach { append(it, style.merge(SpanStyle(fontStyle = FontStyle.Italic))) }
                    is MdSpan.Strike -> span.children.forEach {
                        append(it, style.merge(SpanStyle(textDecoration = TextDecoration.LineThrough)))
                    }
                    is MdSpan.Link -> withLink(
                        LinkAnnotation.Url(span.url, TextLinkStyles(style = linkStyle)),
                    ) {
                        append(span.text)
                    }
                }
            }
            spans.forEach { append(it) }
        }
    }
    return InlineResult(annotated, content)
}

/**
 * 按**文档顺序**取出所有行内公式（含加粗/斜体/删除线里的）。
 *
 * 顺序必须是确定的：`inline()` 用它建 content，`buildAnnotatedString` 用同一个顺序编号，
 * 两边差一位就会把 A 公式画在 B 的位置上（而且看起来还挺像真的，排查起来很贵）。
 */
private fun collectMath(spans: List<MdSpan>): List<MdSpan.Math> {
    val out = ArrayList<MdSpan.Math>()
    fun walk(list: List<MdSpan>) {
        for (s in list) {
            when (s) {
                is MdSpan.Math -> out += s
                is MdSpan.Bold -> walk(s.children)
                is MdSpan.Italic -> walk(s.children)
                is MdSpan.Strike -> walk(s.children)
                else -> Unit
            }
        }
    }
    walk(spans)
    return out
}

/** 未使用的占位：保留 `Intent` 的 import 语义（链接走系统浏览器，见上）。 */
@Suppress("unused")
private val openLink: (android.content.Context, String) -> Unit = { ctx, url ->
    runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url))) }
}
