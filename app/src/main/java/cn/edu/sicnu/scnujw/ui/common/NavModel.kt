package cn.edu.sicnu.scnujw.ui.common

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp

/**
 * 底栏 / 左轨需要让出的高度。
 *
 * 2.1.4 起主导航改成真正的 `Scaffold.bottomBar` / 左侧栏，内容由根壳统一避开，
 * 页面不再需要自己留出栏高。这里保留 `0.dp` 的 Local，避免一次性改 32 处引用；
 * 后续清理时连同页面里的 `+ LocalScnuNavBarInset.current` 一起删。
 */
val LocalScnuNavBarInset = compositionLocalOf { 0.dp }

/** 主导航的一项（手机底栏与平板左轨共用）。 */
data class ScnuNavItem(
    val route: String,
    val label: String,
    val icon: ImageVector,
    val selectedIcon: ImageVector = icon,
)
