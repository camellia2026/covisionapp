package cn.edu.sicnu.scnujw.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import com.itos.coui.theme.CouiTheme

/**
 * 山茶花瓣底：页面底一层极淡的「两瓣」径向渐变。
 *
 * 这是整套「山茶花」视觉里**唯一的花纹**，其余一律留白、靠色阶分层。
 * 为什么值得存在：纯平色页底在 OLED 上像未加载的白板，而卡片一旦靠阴影立起来，
 * 就会落回 Material 默认观感。两团几乎看不见的粉光让「纸」有了方向感，
 * 又不会在滚动时被误认为内容 —— 它只在页底，卡片始终是不透明的白。
 *
 * **实现注意**：Compose 的 `Brush.radialGradient` 的 `center` / `radius` 是**像素**，
 * 不是百分比（与 CSS 的 `radial-gradient` 不同）。这里在 `drawBehind` 里按实际 `size`
 * 算像素值，才能在不同屏幕上保持同一比例；写成 `Offset(0.9f, -0.1f)` 只会得到
 * 左上角一个亚像素点，页面上什么也看不见。
 *
 * 三档强度（[PetalWash.Strength]）：
 *  - [PetalWash.Strength.Quiet] 二级功能页 / 长列表，几乎只剩一点色温；
 *  - [PetalWash.Strength.Page] 常规页面（首页 / 底栏 tab 根页）；
 *  - [PetalWash.Strength.Hero] 登录页与空态，允许看得出来是「花瓣」。
 *
 * 其他配色（官方 / 银杏 / 动态）不受影响：本组件读 [MaterialTheme.colorScheme]，
 * 粉光取 `primaryContainer`，所以换配色时它自然跟着变，不会在蓝纸上留一朵粉花。
 */
object PetalWash {
    enum class Strength(val alpha: Float) {
        Quiet(0.34f),
        Page(0.60f),
        Hero(1f),
    }
}

/**
 * 给任意容器加花瓣底。**放在最外层**（页底），不要套在卡片或滚动内容上：
 * 它只负责底色，不影响子节点的测量。
 */
@Composable
fun Modifier.camelliaPetalWash(
    strength: PetalWash.Strength = PetalWash.Strength.Page,
): Modifier {
    val cs = MaterialTheme.colorScheme
    val dark = CouiTheme.isDark
    // 取 primaryContainer（16% 玫瑰底）而不是 primary：直接铺 primary 会在页面上
    // 压出一块看得见的粉色，失去「淡雅」的全部意义。
    val petalTint = if (dark) cs.primaryContainer.copy(alpha = 0.55f) else cs.primaryContainer.copy(alpha = 0.50f)
    val leafTint = cs.secondaryContainer.copy(alpha = if (dark) 0.22f else 0.38f)
    val scale = strength.alpha
    return this
        .background(cs.background)
        .drawBehind {
            val w = size.width
            val h = size.height
            // 第一瓣：右上角，粉色；半径取长边一半稍微收一点，让晕开不到屏幕中部。
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(
                        petalTint.copy(alpha = (if (dark) 0.30f else 0.55f) * scale),
                        Color.Transparent,
                    ),
                    center = Offset(w * 0.92f, -h * 0.06f),
                    radius = maxOf(w, h) * 0.62f,
                ),
                size = size,
            )
            // 第二瓣：左侧偏下，叶色的极淡晕，避免整页只有一种粉。
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(
                        leafTint.copy(alpha = (if (dark) 0.60f else 1f) * scale),
                        Color.Transparent,
                    ),
                    center = Offset(-w * 0.12f, h * 0.42f),
                    radius = maxOf(w, h) * 0.55f,
                ),
                size = size,
            )
        }
}

/** 全屏版：状态页 / 登录页这类「整页只有一件事」的场景。 */
@Composable
fun CamelliaPetalBackdrop(
    strength: PetalWash.Strength = PetalWash.Strength.Hero,
    content: @Composable () -> Unit,
) {
    Box(Modifier.fillMaxSize().camelliaPetalWash(strength)) { content() }
}
