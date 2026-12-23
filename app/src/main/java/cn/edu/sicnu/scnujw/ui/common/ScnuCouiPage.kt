package cn.edu.sicnu.scnujw.ui.common

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import com.itos.coui.layout.Scaffold as CouiScaffold
import com.itos.coui.topappbar.CouiTopAppBarDefaults
import com.itos.coui.topappbar.TopAppBar as CouiTopAppBar

/**
 * COUI 版页面容器：参数与 [ScnuScreenHeader] 对齐，壳换成 COUI 的 `Scaffold + TopAppBar`。
 *
 * 安全区是这里唯一的硬约束：外层 [cn.edu.sicnu.scnujw.ui.AppScaffold] 的 M3 Scaffold
 * 已经把系统栏 inset 通过 `Box(Modifier.padding(padding))` 应用到了整个导航区，
 * 内层任何自带的 inset 都会让顶部多出一份状态栏高度。因此：
 *  - 内层 COUI Scaffold 传 `windowInsets = WindowInsets(0, 0, 0, 0)`；
 *  - COUI TopAppBar 的默认 `windowInsets` 是 `systemBars ∪ displayCutout` 的顶部 + 左右，
 *    它会在自己的高度外再 `windowInsetsPadding` 一次，同样必须清零。
 *
 * 颜色与深浅跟随宿主：`containerColor` 取 [MaterialTheme] 的 `background`，
 * 不复制 COUI 色板，也不传 `dark`（由 LocalCouiDarkTheme 提供）。
 * 内容收到的 [PaddingValues] 已包含顶栏高度，页面自己 `Modifier.padding(padding)`。
 */
@Composable
fun ScnuCouiPage(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable (PaddingValues) -> Unit,
) {
    CouiScaffold(
        modifier = modifier,
        // 透明容器让 AppScaffold 的渐变页底透上来；卡片自己保持不透明。
        containerColor = Color.Transparent,
        windowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            CouiTopAppBar(
                title = {
                    Column {
                        Text(
                            title,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (!subtitle.isNullOrBlank()) {
                            Text(
                                subtitle,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                },
                navigationIcon = {
                    if (onBack != null) {
                        IconButton(onClick = onBack) {
                            Icon(
                                Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "返回",
                            )
                        }
                    }
                },
                actions = actions,
                // COUI 默认渐变底是纯黑/纯白，会把瓶绿/暖白色板冲掉；这里显式接回宿主 background。
                colors = CouiTopAppBarDefaults.colors(
                    // 低透明度让顶栏真正透出 COUI 的渐进模糊；文字仍是 onSurface。
                    backgroundColor = MaterialTheme.colorScheme.background.copy(alpha = 0.42f),
                    titleColor = MaterialTheme.colorScheme.onSurface,
                    navigationIconColor = MaterialTheme.colorScheme.onSurface,
                    actionIconColor = MaterialTheme.colorScheme.onSurface,
                ),
                windowInsets = WindowInsets(0, 0, 0, 0),
            )
        },
        content = content,
    )
}
