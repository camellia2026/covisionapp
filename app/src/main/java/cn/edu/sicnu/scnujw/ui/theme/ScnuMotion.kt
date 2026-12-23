package cn.edu.sicnu.scnujw.ui.theme

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.spring
import androidx.compose.runtime.compositionLocalOf
import kotlin.math.PI

/**
 * 「凝光」动效令牌。数值与编排理由见
 * `docs/superpowers/specs/2026-11-10-coui-ningguang-motion-design.md` §4.5。
 *
 * 弹簧统一用 COUI 的 `response / bounce` 口径（`coui/motion/CouiSpring.kt:41`）：
 * `stiffness = (2π / response)²`，`dampingRatio = 1 − bounce`。
 * 不要混用 Compose 的 `Spring.StiffnessMedium`，否则按压手感和 COUI 组件对不上。
 */
object ScnuMotion {

    /** 按压形变：与 COUI 内部按压（response 0.15 / bounce 0.15）一致。 */
    val press: SpringSpec<Float> = couiSpring(response = 0.15f, bounce = 0.15f)

    /** 松手回弹：比按压稍慢，避免"弹回去比按下去还快"。 */
    val release: SpringSpec<Float> = couiSpring(response = 0.28f, bounce = 0.20f)

    /** 选中胶囊滑移、开关滑块。 */
    val settle: SpringSpec<Float> = couiSpring(response = 0.30f, bounce = 0.12f)

    /** 共享元素、弹窗入。 */
    val emphasize: SpringSpec<Float> = couiSpring(response = 0.42f, bounce = 0.22f)

    /** 页面进入 / 分组进入。 */
    const val enterMillis: Int = 260

    /** 页面退出。 */
    const val exitMillis: Int = 140

    /** tab 切换交叉淡出：出 / 入。 */
    const val tabOutMillis: Int = 120
    const val tabInMillis: Int = 180

    /** 数字滚动。 */
    const val tickerMillis: Int = 900

    /** 时间轴"现在"点脉冲周期。 */
    const val pulseMillis: Int = 2400

    /** 列表编排间隔；超过 [staggerMax] 项后不再累加。 */
    const val staggerMillis: Int = 32
    const val staggerMax: Int = 6

    val enterEasing: Easing = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)
    val exitEasing: Easing = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)
    val tickerEasing: Easing = FastOutSlowInEasing
    val pulseEasing: Easing = LinearEasing

    /** 第 [index] 项的入场延迟（毫秒），封顶 [staggerMax]。 */
    fun stagger(index: Int): Int = staggerMillis * index.coerceIn(0, staggerMax)

    private fun couiSpring(response: Float, bounce: Float): SpringSpec<Float> {
        val omega = 2f * PI.toFloat() / response
        return spring(dampingRatio = 1f - bounce, stiffness = omega * omega)
    }
}

/**
 * 动效总开关：系统「移除动画」（`ANIMATOR_DURATION_SCALE = 0`）或设置页关闭时为 false。
 *
 * Compose 的 `animate*AsState` / `AnimatedContent` 自己遵守 `MotionDurationScale`；
 * COUI 的 `SpringAnimation` **不会**，所以凡是走 `rememberCouiTouchMotion` /
 * `rememberCouiPressMotion` / 自建 `Animatable` 的地方都要先读这个 Local。
 */
val LocalScnuMotion = compositionLocalOf { true }
