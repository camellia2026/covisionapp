package cn.edu.sicnu.scnujw.ui.ai

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.edu.sicnu.scnujw.core.markdown.GlyphMetrics
import cn.edu.sicnu.scnujw.core.markdown.InlineMathMode
import cn.edu.sicnu.scnujw.core.markdown.Latex
import cn.edu.sicnu.scnujw.core.markdown.LatexLayout
import cn.edu.sicnu.scnujw.core.markdown.LxBox
import cn.edu.sicnu.scnujw.core.markdown.LxColor
import cn.edu.sicnu.scnujw.core.markdown.LxItem
import cn.edu.sicnu.scnujw.core.markdown.LxKind
import cn.edu.sicnu.scnujw.core.markdown.LxMetrics
import cn.edu.sicnu.scnujw.core.markdown.LxNode
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpace
import cn.edu.sicnu.scnujw.ui.theme.ScnuType

/**
 * 数学公式的 Compose 接线（2.2.21）。
 *
 * 三件事：
 *  1. 用 [TextMeasurer] 实现 `LxMetrics`，让纯 Kotlin 的排版引擎能量到一个原子有多宽；
 *  2. 把 `LxBox` 画到 `Canvas` 上（递归 translate + 画字 / 线 / 折线）；
 *  3. 行内公式塞进 `AnnotatedString` 的 `Placeholder`，块级公式包成一张卡片。
 *
 * ## 尺寸换算的规矩
 *
 * `Density.toSp()` 会**除以** fontScale，`toDp()` 不会。所以行内（TextUnit）用前者、
 * 块级（Dp）用后者；两条路都从同一组像素值出发，不各算一遍。
 *
 * ## 缓存
 *
 * 排版结果按「源码 + 量化后的字号 + 是否展示体 + 字重环境」进进程级 LRU。
 * 流式时同一个公式会被重排几十次，命中率接近 100%；未命中一次的代价是十几个原子的测量。
 */
private object LxCache {
    private const val MAX = 96

    /** 缓存键。字号量化到 0.25px，只防浮点抖动把缓存打穿，不损失精度。 */
    private data class Key(val tex: String, val sizeQ: Int, val display: Boolean, val fontKey: String)

    private val lru = object : LinkedHashMap<Key, LxBox>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Key, LxBox>): Boolean = size > MAX
    }

    /** 取缓存，没有就 [build] 一个并记下来。 */
    @Synchronized
    fun fetch(tex: String, sizePx: Float, display: Boolean, density: Density, build: () -> LxBox): LxBox {
        val k = Key(
            tex = tex,
            sizeQ = Math.round(sizePx * 4f),
            display = display,
            fontKey = "${density.density}:${density.fontScale}",
        )
        lru[k]?.let { return it }
        val box = build()
        lru[k] = box
        return box
    }
}

/** 用 `TextMeasurer` 量原子。字形的斜体/正体在这里定，排版层只传类别。 */
private class ComposeMetrics(
    private val measurer: TextMeasurer,
    private val density: Density,
) : LxMetrics {

    override fun measure(text: String, sizePx: Float, kind: LxKind): GlyphMetrics {
        val style = TextStyle(
            fontFamily = if (kind == LxKind.Mono) FontFamily.Monospace else FontFamily.Default,
            fontSize = with(density) { sizePx.toSp() },
            fontStyle = if (kind == LxKind.Var || kind == LxKind.Greek) FontStyle.Italic else FontStyle.Normal,
            fontFeatureSettings = if (kind == LxKind.Num) "tnum" else null,
        )
        val r = measurer.measure(
            text = AnnotatedString(text),
            style = style,
            overflow = TextOverflow.Visible,
            softWrap = false,
            maxLines = 1,
            constraints = Constraints(),
        )
        val baseline = r.getLineBaseline(0)
        return GlyphMetrics(
            advance = r.size.width.toFloat(),
            ascent = baseline,
            descent = (r.size.height - baseline).coerceAtLeast(0f),
        )
    }

    fun style(text: String, sizePx: Float, kind: LxKind): TextStyle = TextStyle(
        fontFamily = if (kind == LxKind.Mono) FontFamily.Monospace else FontFamily.Default,
        fontSize = with(density) { sizePx.toSp() },
        fontStyle = if (kind == LxKind.Var || kind == LxKind.Greek) FontStyle.Italic else FontStyle.Normal,
        fontFeatureSettings = if (kind == LxKind.Num) "tnum" else null,
    )
}

/**
 * 排版一段公式源码。[display] 决定大运算符的上下限摆哪、分式留白多大。
 *
 * 任何异常都退化成「这段源码按普通文字量」—— 布局照样有一个盒子，界面不会跳。
 */
private fun layoutMath(
    tex: String,
    sizePx: Float,
    display: Boolean,
    measurer: TextMeasurer,
    density: Density,
): LxBox = LxCache.fetch(tex, sizePx, display, density) {
    runCatching {
        val metrics = ComposeMetrics(measurer, density)
        LatexLayout(metrics).layout(Latex.parse(tex), sizePx, display)
    }.getOrElse { LxBox(0f, sizePx * 0.75f, sizePx * 0.25f, emptyList()) }
}

/* ───────────────────────── 绘制 ───────────────────────── */

/** 把 [LxColor] 落到具体颜色上。命名色取一档中间调，深浅主题都读得出来。 */
private fun LxColor?.resolve(onSurface: Color): Color = when (this) {
    null -> onSurface
    is LxColor.Argb -> Color(value)
    is LxColor.Named -> when (name) {
        // 纯黑/纯白在相反主题下等于隐形，那不是用户想要的效果 —— 落到正文色
        "black", "white" -> onSurface
        "red" -> Color(0xFFE05561)
        "orange" -> Color(0xFFE08C3A)
        "yellow" -> Color(0xFFD9B33A)
        "green" -> Color(0xFF4CA76A)
        "blue" -> Color(0xFF4A80D0)
        "purple", "violet" -> Color(0xFF8E6BC8)
        "gray", "grey" -> Color(0xFF8A8A8A)
        else -> onSurface
    }
}

/**
 * 把一个排版结果画在 [topLeft]。
 *
 * [topLeft] 指向**盒子的左上角**，基线在 `topLeft.y + box.ascent`。
 */
private fun drawLxBox(
    scope: DrawScope,
    box: LxBox,
    topLeft: Offset,
    color: Color,
    metrics: ComposeMetrics,
    measurer: TextMeasurer,
) {
    for (item in box.items) {
        when (item) {
            is LxItem.Glyph -> {
                val style = metrics.style(item.text, item.sizePx, item.kind)
                val result = measurer.measure(
                    AnnotatedString(item.text),
                    style = style,
                    overflow = TextOverflow.Visible,
                    softWrap = false,
                    maxLines = 1,
                    constraints = Constraints(),
                )
                val lineBaseline = result.getLineBaseline(0)
                scope.drawText(
                    textLayoutResult = result,
                    color = item.color.resolve(color),
                    topLeft = Offset(
                        topLeft.x + item.x,
                        topLeft.y + box.ascent + item.baseline - lineBaseline,
                    ),
                )
            }

            is LxItem.Stretched -> {
                val style = metrics.style(item.text, item.sizePx, item.kind)
                val result = measurer.measure(
                    AnnotatedString(item.text),
                    style = style,
                    overflow = TextOverflow.Visible,
                    softWrap = false,
                    maxLines = 1,
                    constraints = Constraints(),
                )
                val lineBaseline = result.getLineBaseline(0)
                val x = topLeft.x + item.x
                val baseY = topLeft.y + box.ascent + item.baseline
                scope.withTransform({
                    // 以字形自己的基线为轴竖向拉伸：ascent/descent 同时按 scaleY 放大
                    scale(1f, item.scaleY, pivot = Offset(x, baseY))
                }) {
                    drawText(
                        textLayoutResult = result,
                        color = item.color.resolve(color),
                        topLeft = Offset(x, baseY - lineBaseline),
                    )
                }
            }

            is LxItem.Rule -> {
                val c = item.color.resolve(color)
                if (item.vertical) {
                    scope.drawRect(
                        color = c,
                        topLeft = Offset(topLeft.x + item.x - item.t / 2f, topLeft.y + box.ascent + item.y),
                        size = androidx.compose.ui.geometry.Size(item.t, item.w),
                    )
                } else {
                    scope.drawRect(
                        color = c,
                        topLeft = Offset(topLeft.x + item.x, topLeft.y + box.ascent + item.y - item.t / 2f),
                        size = androidx.compose.ui.geometry.Size(item.w, item.t),
                    )
                }
            }

            is LxItem.Line -> {
                if (item.points.size >= 2) {
                    val path = Path()
                    val baseY = topLeft.y + box.ascent
                    path.moveTo(topLeft.x + item.points[0].x, baseY + item.points[0].y)
                    for (k in 1 until item.points.size) {
                        path.lineTo(topLeft.x + item.points[k].x, baseY + item.points[k].y)
                    }
                    scope.drawPath(
                        path = path,
                        color = item.color.resolve(color),
                        style = Stroke(width = item.t, cap = StrokeCap.Round, join = StrokeJoin.Round),
                    )
                }
            }

            is LxItem.Child -> {
                drawLxBox(
                    scope = scope,
                    box = item.box,
                    topLeft = Offset(topLeft.x + item.x, topLeft.y + box.ascent + item.baseline - item.box.ascent),
                    color = color,
                    metrics = metrics,
                    measurer = measurer,
                )
            }
        }
    }
}

/* ───────────────────────── 行内公式 ───────────────────────── */

/**
 * 一段行内公式渲染成一个 `InlineTextContent`。
 *
 * 与 [MarkdownText] 的 `inline()` 同一次遍历产出 id 与内容，避免 id 对不上时
 * Compose 直接抛 `InlineContent … not found`（那会整页崩，不是显示不好看）。
 */
@Composable
internal fun rememberInlineMath(
    tex: String,
    display: Boolean,
    color: Color,
    maxWidthPx: Float,
    /** 由调用方（`inline()`）持有：一段文字里的多个公式共用同一个 measurer 与它的缓存。 */
    measurer: TextMeasurer,
): Pair<Placeholder, InlineTextContent> {
    val density = LocalDensity.current
    val metrics = remember(measurer, density) { ComposeMetrics(measurer, density) }
    val basePx = with(density) { ScnuType.Body.fontSize.toPx() }
    // 行内公式比正文略大一点（数学符号在同样字号下显得小），但不超过 1.1 倍
    var sizePx = basePx * 1.05f
    var box = layoutMath(tex, sizePx, display, measurer, density)
    // 放不下就按比例缩一次（行内公式不能换行、也不该横向滚动）
    if (maxWidthPx > 0f && box.width > maxWidthPx) {
        sizePx = (sizePx * (maxWidthPx / box.width) * 0.98f).coerceAtLeast(6f)
        box = layoutMath(tex, sizePx, display, measurer, density)
    }
    // 深度小的公式贴基线画（多出的几像素交给 overflow=Visible），深度大的自己占满行高
    val mode = LatexLayout(metrics).pickInlineMode(box, sizePx)

    val boxHeight = if (mode == InlineMathMode.ExactBaseline) box.ascent else box.height
    val placeholder = with(density) {
        Placeholder(
            // +0.5px 吸收 toSp 往返的取整，宁可给大一点（大一点只是多留白，小一点会截笔画）
            width = (box.width + 0.5f).toSp(),
            height = (boxHeight + 0.5f).toSp(),
            placeholderVerticalAlign = PlaceholderVerticalAlign.AboveBaseline,
        )
    }
    val wDp = with(density) { box.width.toDp() }
    val hDp = with(density) { boxHeight.toDp() }
    val content = InlineTextContent(placeholder) {
        Canvas(Modifier.size(wDp, hDp)) {
            drawLxBox(this, box, Offset.Zero, color, metrics, measurer)
        }
    }
    return placeholder to content
}

/**
 * 渲染失败时的降级：公式源码按等宽文字显示（与行内代码同视觉）。
 *
 * 用户看到的是 `\overbrace{…}` 这样的源码，而不是空白 —— 空白会让人以为丢了内容。
 */
@Composable
internal fun mathFallbackText(tex: String): String =
    if (tex.length <= 160) tex else tex.take(158) + "…"

/* ───────────────────────── 块级公式 ───────────────────────── */

/**
 * 块级公式：`$$…$$`。
 *
 * 几何照抄代码块（10dp 圆角、`surfaceVariant` 底、横向滚动），内容居中。
 * **必须自己 `fillMaxWidth`**：`MarkdownText` 的外层在 2.2.6 起不再 `fillMaxWidth`，
 * 一条长公式会把整个气泡撑破。
 */
@Composable
internal fun MarkdownLatexBlock(tex: String, color: Color) {
    val cs = MaterialTheme.colorScheme
    if (tex.isBlank()) return
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer(cacheSize = 32)
    val metrics = remember(measurer, density) { ComposeMetrics(measurer, density) }
    val sizePx = with(density) { ScnuType.Body.fontSize.toPx() * 1.10f }
    val box = remember(tex, sizePx, density.density, density.fontScale) {
        layoutMath(tex, sizePx, display = true, measurer = measurer, density = density)
    }
    val wDp = with(density) { box.width.toDp() }
    val hDp = with(density) { box.height.toDp() }

    // 顺序很重要：`BoxWithConstraints` 必须在 `horizontalScroll` **外面**。
    // 横向滚动的子节点拿到的是无界宽度约束，在里面量 `maxWidth` 会得到 Infinity，
    // 下一句 `widthIn(min = maxWidth - …)` 就直接崩了。
    BoxWithConstraints(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(cs.surfaceVariant),
    ) {
        val viewport = (maxWidth - ScnuSpace.s * 2).coerceAtLeast(0.dp)
        Box(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = ScnuSpace.s, vertical = ScnuSpace.xs),
        ) {
            // 内容比视口窄时居中；比视口宽时 `widthIn(min)` 让滚动原点落在最左边
            Box(Modifier.widthIn(min = viewport), contentAlignment = Alignment.Center) {
                Canvas(Modifier.size(wDp, hDp)) {
                    drawLxBox(this, box, Offset.Zero, color, metrics, measurer)
                }
            }
        }
    }
}
