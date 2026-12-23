package cn.edu.sicnu.scnujw.core.markdown

/**
 * 公式排版：把 [LxNode] 算成 [LxBox]（宽 / 基线上高 / 基线下深 / 每笔的坐标），单位是**像素**。
 *
 * ## 为什么是纯函数
 *
 * 这里一个 Android 类型都不引用，只依赖 [LxMetrics] 这个「量一个原子有多宽」的接口。
 * 好处是整台排版机器可以在 JVM 单测里跑：给一个确定性的假度量，就能断言
 * 「分式宽度取分子分母较大者 + 两侧留白」「下标顶边低于上标底边」这类规则。
 * 如果把 `TextMeasurer` / `Density` 混进来，这些断言就只能靠真机截图。
 *
 * ## 坐标系
 *
 * 每个 box 的**基线在 y = 0**，向上为负、向下为正：内容占据 `[-ascent, +descent]`。
 * 子 box 用 `baseline`（相对本 box 的基线）定位，绘制层 `translate(x, baseline)` 后递归即可。
 *
 * ## 字号
 *
 * 所有尺寸都由传入的 `em`（当前字号的像素值）乘出来，没有任何写死的 sp。
 * 调用方传 `ScnuType.Body.fontSize.toPx()`，于是用户的字体倍率与系统字号自动跟随。
 */
class LatexLayout(private val metrics: LxMetrics) {

    /** 排版入口。[em] 是基准字号的像素值，[display] 是「展示体」（`$$`）还是行内体（`$`）。 */
    fun layout(node: LxNode, em: Float, display: Boolean): LxBox =
        lay(node, Env(em.coerceAtLeast(MIN_EM), display, null, null))

    /**
     * 行内公式的垂直模式。
     *
     * `Placeholder` 只能把「占位框底边」贴到基线上，没有「让框内内容的基线贴基线」这个选项。
     * 于是：
     *  - 公式的**基线以下**部分（`descent`）不超过正文行盒的余量时，框只放 ascent —— 基线严丝合缝，
     *    超出的那几像素靠 `TextOverflow.Visible` 画出去；
     *  - 超过时（`\frac`、`\sqrt` 这类行内高公式）框放全高 —— 零越界，代价是整个公式抬高 `descent`。
     */
    fun pickInlineMode(box: LxBox, emPx: Float): InlineMathMode =
        if (box.descent <= SELF_CONTAINED_DESCENT * emPx) InlineMathMode.ExactBaseline
        else InlineMathMode.SelfContained

    /* ───────────────────────── 内部 ───────────────────────── */

    private data class Env(
        val em: Float,
        val display: Boolean,
        val color: LxColor?,
        /** 非 null 时强制正体 / 斜体（`\mathrm` / `\mathit` / `\mathbb`）。 */
        val upright: Boolean?,
    )

    /** 空盒子。缺参数的 `\frac{` 之类都退到这里，不抛异常。 */
    private val zero = LxBox(0f, 0f, 0f, emptyList())

    private fun lay(node: LxNode, env: Env): LxBox = when (node) {
        is LxNode.Sym -> glyph(node.text, kindOf(node.kind, env), env)
        is LxNode.Space -> LxBox(env.em * node.em, 0f, 0f, emptyList())
        is LxNode.Styled -> row(
            node.body.map { it },
            env.copy(
                color = node.color ?: env.color,
                upright = node.upright ?: env.upright,
            ),
        )
        is LxNode.Frac -> frac(node, env)
        is LxNode.Sqrt -> sqrt(node, env)
        is LxNode.Scripts -> scripts(node, env)
        is LxNode.Delim -> delim(node, env)
        is LxNode.BigOp -> bigOp(node, env)
        is LxNode.Accent -> accent(node, env)
        is LxNode.Matrix -> matrix(node, env)
        is LxNode.Row -> row(node.items, env, flatten = true)
        is LxNode.Fallback -> glyph(node.tex, LxKind.Mono, env)
    }

    private fun kindOf(kind: LxKind, env: Env): LxKind = when (env.upright) {
        true -> if (kind == LxKind.Mono) kind else LxKind.Upright
        false -> if (kind == LxKind.Upright && kind != LxKind.Func) LxKind.Var else kind
        null -> kind
    }

    private fun glyph(text: String, kind: LxKind, env: Env): LxBox {
        if (text.isEmpty()) return zero
        val m = metrics.measure(text, env.em, kind)
        val item = LxItem.Glyph(
            text = text,
            x = 0f,
            baseline = 0f,
            sizePx = env.em,
            kind = kind,
            color = env.color,
        )
        return LxBox(m.advance, m.ascent, m.descent, listOf(item))
    }

    /**
     * 水平排列。负间距（`\!`）会让游标回退，最终宽度夹到 0。
     *
     * [flatten] = true 时先把「单项 Row」拆开 —— `\frac{a}{b}` 的分子是 `[Row([a])]`，
     * 不拆的话每层都要多一个盒子，绘制递归与括号配对都会多绕一层。
     */
    private fun row(nodes: List<LxNode>, env: Env, flatten: Boolean = false): LxBox {
        if (nodes.isEmpty()) return zero
        val flat = if (!flatten) nodes else nodes.flatMap { if (it is LxNode.Row) it.items else listOf(it) }
        // 单项 Row 不多包一层：`\frac{a}{b}` 的分子/分母、顶层只有一个节点的公式都走这里。
        // 少一层盒子 = 少一次绘制递归，括号配对也不必往更深处找。
        if (flat.size == 1) return lay(flat[0], env)
        val boxes = flat.map { lay(it, env) }.toMutableList()
        stretchParens(boxes, env)
        var x = 0f
        var ascent = 0f
        var descent = 0f
        val items = ArrayList<LxItem>(boxes.size)
        for (b in boxes) {
            items += LxItem.Child(b, x, 0f)
            if (-b.ascent < ascent) ascent = -b.ascent
            if (b.descent > descent) descent = b.descent
            x += b.width
        }
        return LxBox(x.coerceAtLeast(0f), -ascent, descent, items)
    }

    /**
     * 普通括号（`(`、`[`、`{`）在内容过高时自动拉伸。
     *
     * 放在排版期而不是解析期：解析器因此完全不需要懂括号语义，流式半截（括号配不上）时天然安全，
     * 代价只是多扫一遍这一行的盒子。
     */
    private fun stretchParens(boxes: MutableList<LxBox>, env: Env) {
        val stack = ArrayList<Int>()
        for (idx in boxes.indices) {
            val text = parenText(boxes[idx]) ?: continue
            if (text[0] in OPENERS) {
                stack += idx
            } else {
                val openIdx = stack.removeLastOrNull() ?: continue
                val openText = parenText(boxes[openIdx]) ?: continue
                if (CLOSERS[text[0]] != openText[0]) continue
                stretchPair(boxes, openIdx, idx, env)
            }
        }
    }

    /** 这个盒子是不是「一个裸括号字形」；是就返回它的文本。 */
    private fun parenText(box: LxBox): String? {
        if (box.items.size != 1) return null
        val g = box.items[0] as? LxItem.Glyph ?: return null
        if (g.text.length != 1) return null
        return if (g.text[0] in OPENERS || g.text[0] in CLOSERS) g.text else null
    }

    private fun stretchPair(boxes: MutableList<LxBox>, open: Int, close: Int, env: Env) {
        if (close - open < 2) return
        var innerAscent = 0f
        var innerDescent = 0f
        for (k in open + 1 until close) {
            val b = boxes[k]
            if (b.ascent > innerAscent) innerAscent = b.ascent
            if (b.descent > innerDescent) innerDescent = b.descent
        }
        val need = innerAscent + innerDescent + 0.16f * env.em
        val lo = stretched(boxes[open], need, innerAscent, innerDescent, env) ?: return
        val ro = stretched(boxes[close], need, innerAscent, innerDescent, env) ?: return
        boxes[open] = lo
        boxes[close] = ro
    }

    /**
     * 把一个括号字形纵向拉长到 [need] 高，并让它的**竖直中心**与内容中心对齐。
     *
     * 返回 null 表示不需要拉伸（内容本来就不高），调用方保持原字形。
     */
    private fun stretched(
        box: LxBox,
        need: Float,
        innerAscent: Float,
        innerDescent: Float,
        env: Env,
    ): LxBox? {
        val g = box.items.firstOrNull() as? LxItem.Glyph ?: return null
        val natural = box.ascent + box.descent
        if (natural <= 0f) return null
        val k = need / natural
        if (k <= PAREN_STRETCH_MIN) return null
        val kk = k.coerceAtMost(PAREN_STRETCH_MAX)
        val a = box.ascent * kk
        val d = box.descent * kk
        // 内容中心（相对本行基线）→ 反推括线的基线位置
        val contentCenter = (innerDescent - innerAscent) / 2f
        val base = contentCenter - (d - a) / 2f
        val item = LxItem.Stretched(
            text = g.text,
            x = 0f,
            baseline = base,
            sizePx = env.em,
            kind = g.kind,
            color = g.color,
            scaleY = kk,
        )
        return LxBox(
            width = box.width,
            ascent = (-base + a).coerceAtLeast(0f),
            descent = (base + d).coerceAtLeast(0f),
            items = listOf(item),
        )
    }

    /* ── 分式 ── */

    private fun frac(node: LxNode.Frac, env: Env): LxBox {
        val e = env.em
        val child = env.copy(em = e * FRAC_SCALE, display = false)
        val num = if (node.num.isEmpty()) zero else row(node.num, child)
        val den = if (node.den.isEmpty()) zero else row(node.den, child)
        val axis = AXIS * e                     // 数学轴线（分数线中心），基线以上
        val t = maxOf(1f, LINE_T * e)
        val gap = (if (env.display) 0.20f else 0.13f) * e
        val pad = 0.08f * e

        val numBaseline = -axis - t / 2 - gap - num.descent
        val denBaseline = -axis + t / 2 + gap + den.ascent
        val w = maxOf(num.width, den.width) + 2 * pad
        val ascent = -numBaseline + num.ascent
        val descent = denBaseline + den.descent
        return LxBox(
            width = w,
            ascent = ascent,
            descent = descent,
            items = listOf(
                LxItem.Rule(x = 0f, y = -axis, w = w, t = t, color = env.color),
                LxItem.Child(num, (w - num.width) / 2f, numBaseline),
                LxItem.Child(den, (w - den.width) / 2f, denBaseline),
            ),
        )
    }

    /* ── 根号 ── */

    private fun sqrt(node: LxNode.Sqrt, env: Env): LxBox {
        val e = env.em
        val body = if (node.body.isEmpty()) zero else row(node.body, env)
        val index = node.index?.let { row(it, env.copy(em = e * FRAC_SCALE, display = false)) }
        val g = 0.10f * e
        val t = maxOf(1f, LINE_T * e)
        val h = body.ascent + g                       // 横线高度（相对基线）
        val hook = (0.60f * h).coerceIn(0.40f * e, 1.10f * e)
        val leftW = maxOf(0f, (index?.width ?: 0f) - hook * 0.42f)
        val x0 = leftW
        val pts = listOf(
            LxPoint(x0, -0.30f * h),
            LxPoint(x0 + 0.22f * hook, 0.06f * h),
            LxPoint(x0 + 0.55f * hook, -h),
            LxPoint(x0 + hook, -h),
            LxPoint(x0 + hook + body.width, -h),
        )
        val items = ArrayList<LxItem>(3)
        items += LxItem.Line(pts, t, env.color)
        items += LxItem.Child(body, x0 + hook, 0f)
        var ascent = h + t / 2
        if (index != null) {
            val idxBase = -(h + t) - 0.12f * e - index.descent
            items += LxItem.Child(index, x0 + hook * 0.30f, idxBase)
            ascent = maxOf(ascent, -idxBase + index.ascent)
        }
        return LxBox(
            width = leftW + hook + body.width + 0.06f * e,
            ascent = ascent,
            descent = maxOf(body.descent, 0.10f * h),
            items = items,
        )
    }

    /* ── 上下标 ── */

    private fun scripts(node: LxNode.Scripts, env: Env): LxBox {
        val e = env.em
        val base = lay(node.base, env)
        val scriptEnv = env.copy(em = (e * SCRIPT_SCALE).coerceAtLeast(MIN_EM), display = false)
        val sup = node.sup?.takeIf { it.isNotEmpty() }?.let { row(it, scriptEnv) }
        val sub = node.sub?.takeIf { it.isNotEmpty() }?.let { row(it, scriptEnv) }

        var supY = -0.45f * e
        if (sup != null) {
            // 基座本身很高（如分式）时上标要再抬一档，否则会骑在分子上
            supY = minOf(supY, -base.ascent - 0.06f * e - sup.descent)
        }
        var subY = 0.22f * e
        if (sub != null) {
            subY = maxOf(subY, base.descent * 0.25f)
            if (sup != null) {
                // 上下标同现：下标顶边至少低于上标底边 0.18em，避免叠字
                subY = maxOf(subY, supY + sup.descent + 0.18f * e + sub.ascent)
            }
        }
        val scriptW = maxOf(sup?.width ?: 0f, sub?.width ?: 0f)
        var ascent = base.ascent
        var descent = base.descent
        val items = ArrayList<LxItem>(3)
        items += LxItem.Child(base, 0f, 0f)
        if (sup != null) {
            items += LxItem.Child(sup, base.width, supY)
            ascent = maxOf(ascent, -supY + sup.ascent)
        }
        if (sub != null) {
            items += LxItem.Child(sub, base.width, subY)
            descent = maxOf(descent, subY + sub.descent)
        }
        return LxBox(base.width + scriptW, ascent, descent, items)
    }

    /* ── 大运算符 ── */

    private fun bigOp(node: LxNode.BigOp, env: Env): LxBox {
        val e = env.em
        val symSize = if (env.display) e * BIGOP_SCALE else e * 1.10f
        val sym = metrics.measure(node.sym, symSize, LxKind.Op)
        val isIntegral = node.sym == "∫" || node.sym == "∬" || node.sym == "∭" || node.sym == "∮"
        val scriptEnv = env.copy(em = (e * SCRIPT_SCALE).coerceAtLeast(MIN_EM), display = false)
        val sup = node.sup?.takeIf { it.isNotEmpty() }?.let { row(it, scriptEnv) }
        val sub = node.sub?.takeIf { it.isNotEmpty() }?.let { row(it, scriptEnv) }
        val color = env.color

        // 行内体：上下限靠右，跟普通上下标一样；展示体：上下限置于符号正上/正下。
        if (!env.display) {
            return scripts(
                LxNode.Scripts(
                    LxNode.Sym(node.sym, LxKind.Op),
                    node.sup,
                    node.sub,
                ),
                env,
            )
        }

        val symBox = LxBox(
            sym.advance, sym.ascent, sym.descent,
            listOf(LxItem.Glyph(node.sym, 0f, 0f, symSize, LxKind.Op, color)),
        )
        val w = maxOf(symBox.width, maxOf(sup?.width ?: 0f, sub?.width ?: 0f))
        val items = ArrayList<LxItem>(3)
        items += LxItem.Child(symBox, (w - symBox.width) / 2f, 0f)
        var ascent = symBox.ascent
        var descent = symBox.descent
        var supY = -symBox.ascent
        var subY = symBox.descent
        if (sup != null) {
            // 积分号的上下限本来就靠边，再往外挪会顶到上一行
            supY = if (isIntegral) -symBox.ascent - 0.05f * e else -symBox.ascent - 0.10f * e - sup.descent
            items += LxItem.Child(sup, (w - sup.width) / 2f, supY)
            ascent = maxOf(ascent, -supY + sup.ascent)
        }
        if (sub != null) {
            subY = if (isIntegral) symBox.descent + 0.05f * e else symBox.descent + 0.10f * e + sub.ascent
            items += LxItem.Child(sub, (w - sub.width) / 2f, subY)
            descent = maxOf(descent, subY + sub.descent)
        }
        return LxBox(w, ascent, descent, items)
    }

    /* ── 定界符 ── */

    private fun delim(node: LxNode.Delim, env: Env): LxBox {
        val e = env.em
        val body = if (node.body.isEmpty()) zero else row(node.body, env)
        val left = node.left?.let { delimiterBox(it, body, env) }
        val right = node.right?.let { delimiterBox(it, body, env) }
        var x = 0f
        var ascent = body.ascent
        var descent = body.descent
        val items = ArrayList<LxItem>(3)
        if (left != null) {
            items += LxItem.Child(left, 0f, 0f)
            ascent = maxOf(ascent, left.ascent)
            descent = maxOf(descent, left.descent)
            x += left.width
        }
        items += LxItem.Child(body, x, 0f)
        x += body.width
        if (right != null) {
            items += LxItem.Child(right, x, 0f)
            ascent = maxOf(ascent, right.ascent)
            descent = maxOf(descent, right.descent)
            x += right.width
        }
        return LxBox(x, ascent, descent, items)
    }

    /** 一侧的定界符：能拉就拉伸到内容高度，拉不动就原样。`|` 直接画成一条线。 */
    private fun delimiterBox(text: String, body: LxBox, env: Env): LxBox {
        val e = env.em
        val r = 0.12f * e
        if (text == "|" || text == "‖") {
            val top = -body.ascent - r
            val bottom = body.descent + r
            val t = maxOf(1f, 0.045f * e)
            val items = ArrayList<LxItem>(if (text == "‖") 2 else 1)
            items += LxItem.Rule(x = t / 2, y = top, w = t, t = bottom - top, color = env.color, vertical = true)
            var w = t * 2f
            if (text == "‖") {
                items += LxItem.Rule(x = t * 2.5f, y = top, w = t, t = bottom - top, color = env.color, vertical = true)
                w = t * 4f
            }
            val center = (body.descent - body.ascent) / 2f
            return LxBox(
                width = w,
                ascent = -(top - center),
                descent = bottom + center,
                items = items.map { shiftVertically(it, center) },
            )
        }
        val base = glyph(text, LxKind.Upright, env)
        val k = (body.ascent + body.descent + 0.16f * e) / (base.ascent + base.descent).coerceAtLeast(1f)
        // 显式 `\left(…\right)` 的门槛比自动配对高一档：单字母内容按 1.15 算会拉到 1.16 倍，
        // 视觉上就是「括号莫名其妙比字高一点」。TeX 在同样情形下也不拉。
        if (k <= DELIM_STRETCH_MIN) return base
        val kk = k.coerceAtMost(PAREN_STRETCH_MAX)
        val a = base.ascent * kk
        val d = base.descent * kk
        val contentCenter = (body.descent - body.ascent) / 2f
        val bl = contentCenter - (d - a) / 2f
        val item = LxItem.Stretched(text, 0f, bl, env.em, LxKind.Upright, env.color, kk)
        return LxBox(
            width = base.width,
            ascent = (-bl + a).coerceAtLeast(0f),
            descent = (bl + d).coerceAtLeast(0f),
            items = listOf(item),
        )
    }

    /** 把一条竖直线的 y 从「相对自身 0」挪到 [dy]（定界符的线以内容中心为基准）。 */
    private fun shiftVertically(item: LxItem, dy: Float): LxItem = when (item) {
        is LxItem.Rule -> item.copy(y = item.y + dy)
        else -> item
    }

    /* ── 重音 ── */

    private fun accent(node: LxNode.Accent, env: Env): LxBox {
        val e = env.em
        val body = if (node.body.isEmpty()) zero else row(node.body, env)
        val t = maxOf(1f, LINE_T * e)
        val items = ArrayList<LxItem>(2)
        items += LxItem.Child(body, 0f, 0f)
        var extra: Float
        when (node.mark) {
            AccentMark.Bar, AccentMark.Overline -> {
                val y = -(body.ascent + 0.12f * e)
                items += LxItem.Rule(x = 0f, y = y, w = body.width, t = t, color = env.color)
                extra = -y + t
            }

            AccentMark.Vec -> {
                val y = -(body.ascent + 0.14f * e)
                items += LxItem.Rule(x = 0f, y = y, w = body.width, t = t, color = env.color)
                // 右端的箭头：两段短线
                val tip = body.width
                val h = 0.10f * e
                items += LxItem.Line(
                    listOf(LxPoint(tip - h, y - h), LxPoint(tip, y), LxPoint(tip - h, y + h)),
                    t, env.color,
                )
                extra = -y + t + h
            }

            AccentMark.Hat -> {
                val y = -(body.ascent + 0.14f * e)
                val mid = body.width / 2f
                val h = 0.12f * e
                items += LxItem.Line(
                    listOf(LxPoint(mid - 0.22f * e, y), LxPoint(mid, y - h), LxPoint(mid + 0.22f * e, y)),
                    t, env.color,
                )
                extra = -y + t + h
            }

            AccentMark.Dot -> {
                val y = -(body.ascent + 0.14f * e)
                val d = 0.10f * e
                val mid = body.width / 2f
                items += LxItem.Rule(x = mid - d / 2f, y = y - d, w = d, t = d, color = env.color)
                extra = -y + d
            }
        }
        return LxBox(body.width, maxOf(body.ascent, extra), body.descent, items)
    }

    /* ── 矩阵 / cases / aligned ── */

    private fun matrix(node: LxNode.Matrix, env: Env): LxBox {
        val e = env.em
        val rows = node.rows.filter { row -> row.any { it.isNotEmpty() } }
        if (rows.isEmpty()) return zero
        val cellEm = if (node.env == MatrixEnv.Aligned) e * 0.92f else e
        val cellEnv = env.copy(em = cellEm, display = false)
        val laid = rows.map { row -> row.map { cell -> if (cell.isEmpty()) zero else row(cell, cellEnv) } }
        val cols = laid.maxOf { it.size }
        val widths = FloatArray(cols)
        for (row in laid) for (c in row.indices) widths[c] = maxOf(widths[c], row[c].width)

        val colGap = 1.0f * cellEm
        val rowGap = 0.55f * cellEm
        val totalW = widths.sum() + colGap * (cols - 1).coerceAtLeast(0)

        val items = ArrayList<LxItem>(rows.size * cols)
        var y = 0f
        var ascent = 0f
        var descent = 0f
        for (row in laid) {
            val rowAscent = row.maxOf { it.ascent }
            val rowDescent = row.maxOf { it.descent }
            val h = rowAscent + rowDescent
            // 每一行以自身中心对齐到该行的竖直中心
            val center = y + rowAscent
            for (c in row.indices) {
                val cell = row[c]
                val left = widths.take(c).sum() + colGap * c
                val aligned = when (node.env) {
                    // aligned：`&` 左边右对齐、右边左对齐
                    MatrixEnv.Aligned -> if (c == 0) left + (widths[0] - cell.width) else left
                    else -> left + (widths[c] - cell.width) / 2f
                }
                items += LxItem.Child(cell, aligned, center)
            }
            ascent = maxOf(ascent, -y)
            descent = maxOf(descent, y + h)
            y += h + rowGap
        }
        // 最后一行的行距不算进去
        descent = (descent - rowGap).coerceAtLeast(0f)
        val inner = LxBox(totalW, ascent, descent, items)

        return when (node.env) {
            MatrixEnv.Plain, MatrixEnv.Aligned -> inner
            MatrixEnv.Paren -> wrapDelims(inner, "(", ")", env)
            MatrixEnv.Bracket -> wrapDelims(inner, "[", "]", env)
            MatrixEnv.VBar -> wrapDelims(inner, "|", "|", env)
            MatrixEnv.Cases -> wrapDelims(inner, "{", null, env)
        }
    }

    private fun wrapDelims(inner: LxBox, left: String?, right: String?, env: Env): LxBox {
        val l = left?.let { delimiterBox(it, inner, env) }
        val r = right?.let { delimiterBox(it, inner, env) }
        var x = 0f
        var ascent = inner.ascent
        var descent = inner.descent
        val items = ArrayList<LxItem>(3)
        if (l != null) {
            items += LxItem.Child(l, 0f, 0f)
            ascent = maxOf(ascent, l.ascent); descent = maxOf(descent, l.descent)
            x += l.width
        }
        items += LxItem.Child(inner, x, 0f)
        x += inner.width
        if (r != null) {
            items += LxItem.Child(r, x, 0f)
            ascent = maxOf(ascent, r.ascent); descent = maxOf(descent, r.descent)
            x += r.width
        }
        return LxBox(x, ascent, descent, items)
    }

    companion object {
        /** 索引下标的最小字号（像素）。再小就糊成一团了。 */
        const val MIN_EM = 5f

        /** 上下标 / 分子分母 / 根指数的缩小比例。 */
        const val SCRIPT_SCALE = 0.72f

        const val FRAC_SCALE = 0.72f

        /** 展示体的大运算符放大比例。 */
        const val BIGOP_SCALE = 1.35f

        /** 数学轴线：分数线在基线以上的高度（单位 em）。 */
        const val AXIS = 0.26f

        /** 线宽（em）。 */
        const val LINE_T = 0.055f

        /** 行内公式「自己占满一整行高度」的深度阈值（单位 em）。超过就抬高整条公式换取零越界。 */
        const val SELF_CONTAINED_DESCENT = 0.38f

        /** 括号拉伸的最小倍率与上限。低于下限不拉，高于上限就不拉了（再拉变形）。 */
        const val PAREN_STRETCH_MIN = 1.15f

        /** 显式 `\left(…
ight)` 的拉伸门槛。高一档，避免单字母内容被拉出一点点。 */
        const val DELIM_STRETCH_MIN = 1.30f
        const val PAREN_STRETCH_MAX = 3.5f

        private val OPENERS = setOf('(', '[', '{')
        private val CLOSERS = mapOf(')' to '(', ']' to '[', '}' to '{')
    }
}

/** 行内公式的垂直模式。见 [LatexLayout.pickInlineMode]。 */
enum class InlineMathMode {
    /** 框只放 ascent，公式基线与正文基线重合；基线以下的部分靠 `overflow = Visible` 画出去。 */
    ExactBaseline,

    /** 框放全高，零越界；代价是整个公式抬高它在基线以下的深度。 */
    SelfContained,
}

/** 排版结果：宽、基线上高、基线下深，以及这一盒里要画的每一笔。坐标以本盒基线为 0。 */
data class LxBox(
    val width: Float,
    val ascent: Float,
    val descent: Float,
    val items: List<LxItem>,
) {
    val height: Float get() = ascent + descent
}

/** 一笔记号。 */
sealed interface LxItem {
    /**
     * 一段文字。[baseline] 是它的基线 y（相对本盒基线）；绘制层用同一个 `TextMeasurer`
     * 再量一次（命中它的内层缓存）后画在 `(x, baseline - 该文字自己的基线偏移)`。
     */
    data class Glyph(
        val text: String,
        val x: Float,
        val baseline: Float,
        val sizePx: Float,
        val kind: LxKind,
        val color: LxColor?,
    ) : LxItem

    /** 纵向拉伸过的字形（括号）。`scaleY` 以自身竖直中心为轴缩放。 */
    data class Stretched(
        val text: String,
        val x: Float,
        val baseline: Float,
        val sizePx: Float,
        val kind: LxKind,
        val color: LxColor?,
        val scaleY: Float,
    ) : LxItem

    /**
     * 矩形。[vertical] = true 时 `t` 是宽度、`w` 是长度（竖线）；
     * 否则 `w` 是长度、`t` 是粗细（分数线、上划线）。
     */
    data class Rule(
        val x: Float,
        val y: Float,
        val w: Float,
        val t: Float,
        val color: LxColor?,
        val vertical: Boolean = false,
    ) : LxItem

    /** 折线（根号斜钩、箭头、hat）。 */
    data class Line(val points: List<LxPoint>, val t: Float, val color: LxColor?) : LxItem

    /** 子盒。 */
    data class Child(val box: LxBox, val x: Float, val baseline: Float) : LxItem
}

data class LxPoint(val x: Float, val y: Float)

/** 量一个原子有多宽、基线以上多高、基线以下多深。 */
interface LxMetrics {
    fun measure(text: String, sizePx: Float, kind: LxKind): GlyphMetrics
}

data class GlyphMetrics(val advance: Float, val ascent: Float, val descent: Float)
