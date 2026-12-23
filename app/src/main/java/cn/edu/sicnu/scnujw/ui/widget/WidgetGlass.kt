package cn.edu.sicnu.scnujw.ui.widget

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.dp
import androidx.glance.GlanceModifier
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.appwidget.cornerRadius
import androidx.glance.background
import androidx.glance.layout.Box
import androidx.glance.layout.ContentScale
import androidx.glance.layout.fillMaxSize
import androidx.glance.unit.ColorProvider
import cn.edu.sicnu.scnujw.R
import cn.edu.sicnu.scnujw.core.widget.WidgetPalette

/**
 * 浅色卡面底的不透明度。
 *
 * 0.92 时部分 ROM（HyperOS / OriginOS）会把桌面壁纸的颜色透上来，卡面发灰发脏，
 * 与选择器里的预览图对不上 —— 用户报「样式不搭」多半就是这一层。0.96 仍然透一点底
 * （保留玻璃感），但不再吃壁纸色。
 */
private const val LIGHT_SURFACE_ALPHA = 0.96f

/**
 * 课程卡的卡面底：光色四层玻璃，深色单层实色。
 *
 * 深色下透明底会透出壁纸，与白卡、App 内卡片都不是一套观感；
 * 直接用 palette.surface 铺满，颜色与 App 深色卡面一致。
 */
@Composable
internal fun CourseGlassBackground(palette: WidgetPalette) {
    // 卡面四层都必须按系统小部件圆角裁切；只给描边层圆角会让四角残留 surface 色块
    // （HyperOS 等不自带圆角遮罩的启动器会直接看到方角填充）。
    val context = LocalContext.current
    val radius = remember(context) {
        val px = context.resources.getDimension(android.R.dimen.system_app_widget_background_radius)
        val dp = (px / context.resources.displayMetrics.density).dp
        // 少数 ROM 把这个框架 dimen 配成 0；给 16dp 保底，卡面才不会变方角。
        dp.coerceAtLeast(16.dp)
    }
    if (palette.dark) {
        Box(
            modifier = GlanceModifier
                .fillMaxSize()
                .background(ColorProvider(palette.surface))
                .cornerRadius(radius),
        ) {}
        return
    }
    Box(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(ColorProvider(palette.surface.copy(alpha = LIGHT_SURFACE_ALPHA)))
            .cornerRadius(radius),
    ) {}
    Box(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(ImageProvider(R.drawable.widget_glass_sheen), contentScale = ContentScale.FillBounds)
            .cornerRadius(radius),
    ) {}
    Box(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(ImageProvider(R.drawable.widget_glass_glow), contentScale = ContentScale.FillBounds)
            .cornerRadius(radius),
    ) {}
    Box(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(ImageProvider(R.drawable.widget_glass_rim), contentScale = ContentScale.FillBounds)
            .cornerRadius(radius),
    ) {}
}
