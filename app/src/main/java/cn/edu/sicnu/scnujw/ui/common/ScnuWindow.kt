package cn.edu.sicnu.scnujw.ui.common

import android.content.Context
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import cn.edu.sicnu.scnujw.core.layout.LayoutMode
import cn.edu.sicnu.scnujw.core.layout.TWO_PANE_MIN_WIDTH_DP
import cn.edu.sicnu.scnujw.core.layout.isWideLayout

/**
 * 当前是否走平板（宽屏）版式。
 *
 * 判定规则在 [isWideLayout]（`core/layout/WindowClass.kt`）：**按物理英寸**，不按 dp ——
 * 厂商把系统「显示大小」调大后 dp 会缩水，用 dp 判会把真平板判成手机（2.1.6 的实机翻车点）。
 * 用户在「个性化 → 屏幕版式」手动选过时以选择为准。
 */
@Composable
fun rememberWideLayout(): Boolean {
    val cfg = LocalConfiguration.current
    val ctx = LocalContext.current
    val mode = LayoutPrefsState.mode
    return remember(cfg, ctx, mode) { mode.resolve(autoWide(ctx)) }
}

/**
 * 是否够宽开双栏/三栏（与「是不是平板」分开）。
 *
 * 800×1280 竖屏平板仍走左轨，但内容退回单列；1280×800 横屏才开双栏。
 * 双栏看的是当前可用宽度，所以用 dp 而不是物理英寸 —— 显示大小调得很大时
 * 两栏确实会挤，退回单列是对的。
 */
@Composable
fun rememberTwoPane(): Boolean {
    val cfg = LocalConfiguration.current
    val wide = rememberWideLayout()
    return wide && cfg.screenWidthDp >= TWO_PANE_MIN_WIDTH_DP
}

/**
 * 自动识别：读屏幕真实像素与物理 dpi，换算成物理长边。
 *
 * 三点刻意这么写：
 *  - 尺寸取 [WindowManager.getMaximumWindowMetrics]，不是 `resources.displayMetrics`：
 *    后者在分屏 / 自由窗口下只有当前窗口那么大，会把平板判成手机；
 *  - dpi 取 `xdpi/ydpi`（面板物理参数），不是 `densityDpi`（会被「显示大小」覆盖）；
 *  - 两者都读不到时 [isWideLayout] 会回落到 dp 阈值，不会抛异常。
 */
internal fun autoWide(ctx: Context): Boolean {
    val cfg = ctx.resources.configuration
    val dm = ctx.resources.displayMetrics
    val wm = ctx.getSystemService(WindowManager::class.java)
    // 像素取**面板**分辨率（`Display.Mode.physicalWidth/Height`），不是窗口分辨率：
    //  - 窗口分辨率会被开发者选项里的 `wm size`、以及分屏/自由窗口改小，
    //    但面板的物理尺寸没有变，用它才能反映「这是一块多大的屏」；
    //  - 两个来源都读不到时才退回窗口边界。
    val mode = runCatching { wm?.defaultDisplay?.mode }.getOrNull()
    val panelW = mode?.physicalWidth ?: 0
    val panelH = mode?.physicalHeight ?: 0
    val bounds = runCatching { wm?.maximumWindowMetrics?.bounds }.getOrNull()
    return isWideLayout(
        widthDp = cfg.screenWidthDp,
        heightDp = cfg.screenHeightDp,
        widthPx = panelW.takeIf { it > 0 } ?: bounds?.width() ?: dm.widthPixels,
        heightPx = panelH.takeIf { it > 0 } ?: bounds?.height() ?: dm.heightPixels,
        xdpi = dm.xdpi,
        ydpi = dm.ydpi,
    )
}

/**
 * 屏幕版式偏好的持久化（自动 / 手机 / 平板）。
 *
 * 与 [cn.edu.sicnu.scnujw.ui.theme.ThemeModeState] 同一个 prefs 文件；读一次即生效，
 * 改完立刻重组（值是 `mutableStateOf`）。
 */
object LayoutPrefsState {
    private const val PREFS = "scnu_prefs"
    private const val KEY = "layout_mode"

    var mode by mutableStateOf(LayoutMode.AUTO)
        private set

    fun init(context: Context) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        mode = runCatching {
            LayoutMode.valueOf(prefs.getString(KEY, LayoutMode.AUTO.name)!!)
        }.getOrDefault(LayoutMode.AUTO)
        prefs.edit().putString(KEY, mode.name).apply() // 回写规范化值
    }

    fun set(value: LayoutMode, context: Context) {
        mode = value
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY, value.name).apply()
    }
}
