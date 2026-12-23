package cn.edu.sicnu.scnujw.ui.common

import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import cn.edu.sicnu.scnujw.ui.theme.LocalScnuMotion
import cn.edu.sicnu.scnujw.ui.theme.ScnuMotion

/** 入场抬升高度：§5.7 的 translateY(12dp)。 */
private val StaggerRise = 12.dp

/**
 * 首屏内容组的入场编排：淡入 + 上移 12dp，第 [index] 组延迟
 * `ScnuMotion.stagger(index)`（32ms × i，封顶 6 项）。
 *
 * **只给首屏用**（首页、「全部功能」这类首屏有 ≥3 个独立内容组的页面，§5.7）。
 * 滚动加载出来的新项不能再编排：每进屏一次就重播一次，列表会持续闪。
 *
 * 状态用 `remember` 而不是 `rememberSaveable`。
 * 早期版本用的是 `rememberSaveable`，理由是「`LazyColumn` 回收屏外 item，
 * 用 `remember` 会让卡片每次滚回来都重演入场」。那个顾虑是真的，但代价更大：
 * 保存下来的 `visible=false` 会在导航返回时被恢复，而此时 `LaunchedEffect`
 * 已经不会重跑 —— 卡片直接不显示（2.2.13 修的首页白屏就是这么来的）。
 * 两害相权，宁可偶发重播一次入场动画，也不能有内容不显示。
 *
 * 现在的做法是 [androidx.compose.animation.core.MutableTransitionState]：
 * 首帧即目标态，既没有「先不可见」的窗口，也不需要 any effect 去翻状态。
 *
 * 只做入场、不做退场（[ExitTransition.None]）：退场交给根 `NavHost` 的页面
 * 转场；这里若带退场，刷新数据触发重组时内容会整屏闪一下。
 *
 * `LocalScnuMotion` 关闭时直接输出 [content]，不包动画、不留任何占位。
 */
@Composable
fun ScnuStaggeredEnter(
    index: Int,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    if (!LocalScnuMotion.current) {
        content()
        return
    }

    // 用 `MutableTransitionState` 一开始就进入目标态：首帧内容的 alpha = 1，
    // 不会出现「先不可见、下一帧才淡入」的中间帧。
    //
    // **2.2.13 修的白屏**：这里原来是
    //     var visible by rememberSaveable { mutableStateOf(false) }
    //     LaunchedEffect(Unit) { visible = true }
    // 两个问题叠在一起：
    //  1. `rememberSaveable` 把「尚未可见」这件事存进了导航状态。登录跳首页、从子页返回
    //     这类路径会把它恢复成 `false`；
    //  2. `LaunchedEffect(Unit)` 的 key 没变，恢复时**不会重跑**。
    // 于是 `AnimatedVisibility(visible = false)` 永久成立 —— 内容一个像素都不画，
    // 用户看到的就是首页白屏，而且只有切走再回来（重新组合、effect 重跑）才恢复。
    //
    // 入场动画本来就不该跨导航恢复：它是「这一次进入页面」的装饰，不是页面状态。
    // 因此 state 用 `remember`（不落保存），并让首帧即为目标态。
    val state = remember {
        MutableTransitionState(false).apply { targetState = true }
    }

    val rise = with(LocalDensity.current) { StaggerRise.roundToPx() }
    val delay = ScnuMotion.stagger(index)
    AnimatedVisibility(
        visibleState = state,
        modifier = modifier,
        enter = fadeIn(
            animationSpec = staggerTween(delay),
        ) + slideInVertically(
            animationSpec = staggerTween(delay),
            initialOffsetY = { rise },
        ),
        exit = ExitTransition.None,
    ) {
        content()
    }
}

/** 淡入与位移共用同一条时长/延迟/缓动，两者才不会各走各的节奏。 */
private fun <T> staggerTween(delayMillis: Int) = tween<T>(
    durationMillis = ScnuMotion.enterMillis,
    delayMillis = delayMillis,
    easing = ScnuMotion.enterEasing,
)
