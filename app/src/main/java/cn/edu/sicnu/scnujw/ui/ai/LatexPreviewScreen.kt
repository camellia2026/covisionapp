package cn.edu.sicnu.scnujw.ui.ai

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import cn.edu.sicnu.scnujw.ui.common.ScnuPage
import cn.edu.sicnu.scnujw.ui.common.scnuTopInset
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpace
import cn.edu.sicnu.scnujw.ui.theme.ScnuType

/**
 * 公式渲染验收页（2.2.21，管理员）。
 *
 * 这一页存在的理由：公式的毛病几乎全是**视觉**的（基线差一像素、括号没拉、斜钩太细、
 * 某个符号在系统字体里缺字形）。在聊天里碰运气找一条带公式的回答来验，既慢又不可复现。
 * 这里把每一种构造都摆一行，真机上一眼扫完。
 *
 * 页面本身也**故意**用同一套 `MarkdownText` 渲染（而不是直接调排版引擎）：
 * 要验的正是「聊天气泡里长什么样」。
 */
private val SAMPLES: List<Pair<String, String>> = listOf(
    "行内单字母" to "速度 \$v\$ 恒定。",
    "上下标" to "\$x_i^2 + y^{n+1} + a_1\$",
    "分式" to "\$\\frac{a}{b}\$ 与嵌套 \$\\frac{-b\\pm\\sqrt{b^2-4ac}}{2a}\$",
    "根式" to "\$\\sqrt{x^2+y^2}\$、三次根 \$\\sqrt[3]{x}\$、\$\\sqrt{\\frac{a}{b}}\$",
    "希腊字母" to "\$\\alpha\\beta\\gamma\\Gamma\\Delta\\Omega\\varepsilon\\varphi\$",
    "关系符" to "\$a\\leq b\\geq c\\neq d\\approx e\\equiv f\\propto g\$",
    "常用算子" to "\$\\infty\\partial\\nabla\\forall\\exists\\in\\notin\\subseteq\\cup\\cap\$",
    "三角与对数" to "\$\\sin x + \\cos y = \\log z\$",
    "箭头" to "\$A \\to B \\Rightarrow C \\Leftrightarrow D \\mapsto E\$",
    "求和" to "\$\\sum_{i=1}^{n} i^2 = \\frac{n(n+1)(2n+1)}{6}\$",
    "积分" to "\$\\int_0^1 x^2\\,dx = \\frac{1}{3}\$",
    "括号自动拉伸" to "\$(\\frac{a}{b})\$ 与 \$\\left[\\frac{a}{b}\\right]\$",
    "花括号集合" to "\$\\left\\{\\frac{a}{b}\\right\\}\$",
    "向量与上划线" to "\$\\vec{v} + \\overline{AB} + \\hat{n} + \\bar{x}\$",
    "正体文本" to "\$\\text{当且仅当 } x \\ne 0\$",
    "黑板体" to "\$x \\in \\mathbb{R},\\ y \\in \\mathbb{N}\$",
    "颜色" to "\$\\color{red}{a} + \\textcolor{blue}{b}\$",
    "矩阵" to "\$\\begin{pmatrix} a & b \\\\ c & d \\end{pmatrix}\$",
    "行列式" to "\$\\begin{vmatrix} a & b \\\\ c & d \\end{vmatrix}\$",
    "分段函数" to "\$\\begin{cases} 1 & x>0 \\\\ 0 & x\\leq 0 \\end{cases}\$",
    "对齐" to "\$\\begin{aligned} a &= b + c \\\\ &= d \\end{aligned}\$",
    "未知命令降级" to "\$\\overbrace{a+b}\$ 与 \$\\colorbox{yellow}{x}\$（应显示源码）",
    "非公式的美元号" to "学费 \$5 和 \$10 不是公式；转义 \\\$ 也不是。",
    "代码里的美元号" to "`\$a\$` 是代码，不渲染。",
    "块级公式" to "\$\$\\sum_{i=1}^{n} i^2 = \\frac{n(n+1)(2n+1)}{6}\$\$",
    "长公式（横向滚动）" to "\$\$f(x) = a_0 + a_1 x + a_2 x^2 + a_3 x^3 + a_4 x^4 + a_5 x^5 + a_6 x^6 + a_7 x^7 + a_8 x^8 + a_9 x^9\$\$",
)

@Composable
fun LatexPreviewScreen(nav: NavController) {
    val cs = MaterialTheme.colorScheme
    ScnuPage(
        title = "公式预览",
        largeTitle = false,
        wideMaxWidth = 720.dp,
        onBack = { nav.navigateUp() },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding).padding(top = scnuTopInset()),
            contentPadding = PaddingValues(
                start = ScnuSpace.m,
                end = ScnuSpace.m,
                top = ScnuSpace.s,
                bottom = ScnuSpace.xl,
            ),
            verticalArrangement = Arrangement.spacedBy(ScnuSpace.m),
        ) {
            item("hint") {
                Text(
                    "字体倍率会影响这里所有公式 —— 换「个性化 → 字体大小」再回来看。「应显示源码」那一条是" +
                        "降级路径：等宽 + 底色，内容仍然可读。",
                    style = ScnuType.Description,
                    color = cs.onSurfaceVariant,
                )
            }
            itemsIndexed(SAMPLES) { _, (title, md) ->
                Column(verticalArrangement = Arrangement.spacedBy(ScnuSpace.xxs)) {
                    Text(title, style = ScnuType.Caption, color = cs.onSurfaceVariant)
                    MarkdownText(text = md, color = cs.onSurface, modifier = Modifier.fillMaxWidth())
                }
            }
            item("matrix-vs-inline") {
                Text(
                    "下面这一条刻意把同一个公式放在表格与列表里，检查它们在窄容器里是否还排得下：",
                    style = ScnuType.Description,
                    color = cs.onSurfaceVariant,
                )
            }
            item("table") {
                MarkdownText(
                    text = "| 公式 | 说明 |\n| --- | --- |\n| \$\\frac{a}{b}\$ | 分式 |\n" +
                        "| \$\\sqrt{x}\$ | 根号 |\n",
                    color = cs.onSurface,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            item("list") {
                MarkdownText(
                    text = "- 第一项 \$x^2\$\n- 第二项 \$\\sum_{i=1}^{n} i\$\n",
                    color = cs.onSurface,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}
