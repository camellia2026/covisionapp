package cn.edu.sicnu.scnujw.ui.theme

import android.os.Build
import androidx.compose.ui.graphics.Color
import com.itos.coui.dialog.CouiDialogMaterial
import com.itos.coui.effect.CouiContour
import com.itos.coui.effect.CouiContourStyle
import com.itos.coui.effect.CouiMaterialBlendMode
import com.itos.coui.effect.SpotlightPreset

/**
 * 平台能力闸门。**页面不得自己判版本**，一律从这里读。
 *
 * 依据 COUI `docs/guide/compatibility.md` 的「效果门槛」表：
 *  - 轮廓 / 跟手光 / 渐进模糊：API 33（RuntimeShader）
 *  - 浮动表面 / 网孔阴影 / 顶栏圆钮：API 34
 */
object ScnuCaps {
    val contour: Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
    val spotlight: Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

    /**
     * Android Emulator 的 gfxstream / libGLESv2_emulation 走 GLES translator，
     * COUI alpha9 的浮动材质（AGSL 后景采样 + caustic）在模拟器上会落成不透明白面
     * （renderer 构造成功，但材质不生效）。模拟器统一退回 PaperTray，真机仍走浮动材质。
     */
    private val isAndroidEmulator: Boolean =
        Build.HARDWARE.equals("ranchu", ignoreCase = true) ||
            Build.HARDWARE.equals("goldfish", ignoreCase = true)

    val floating: Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
        !isAndroidEmulator
    val meshShadow: Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE
}

/**
 * 「凝光」光效令牌。数值与理由见
 * `docs/superpowers/specs/2026-11-10-coui-ningguang-motion-design.md` §4。
 *
 * 只允许「栏 / 手 / 焦点」三类表面取用；卡片、列表行、表格一律保持哑光。
 */
object ScnuEffect {

    /* ───────────────────────── 材质 ───────────────────────── */

    /**
     * 弹窗纸材质。字段与底栏材质**不同类型**，不能互相套用。
     *
     * 注意：`blurRadius` 是 **Kawase 引擎等级**（只允许 0 或 ≥10），不是像素；
     * 且 `Dialog(material = …)` 要求 API 33 + 宿主窗口源，缺一个库内会 `check` 抛异常，
     * 所以调用处必须先用 [dialogMaterialOrNull] 判门槛。
     */
    fun dialogMaterial(dark: Boolean): CouiDialogMaterial = CouiDialogMaterial(
        // 弹窗纸色跟品牌走：浅色取花瓣白（不是旧砚光的暖米），深色取叶背深绿的上沿。
        mix = if (dark) Color(0xFF22302A).copy(alpha = 0.55f)
        else CamelliaBrand.Petal.copy(alpha = 0.86f),
        blend = if (dark) Color.Black.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.06f),
        blurRadius = 200,
        blendMode = if (dark) CouiMaterialBlendMode.Overlay else CouiMaterialBlendMode.ColorDodge,
    )

    /** 门槛不满足时返回 null，交给调用处走纯色弹窗。 */
    fun dialogMaterialOrNull(dark: Boolean, hasWindowBackdrop: Boolean, enabled: Boolean = true): CouiDialogMaterial? =
        if (enabled && hasWindowBackdrop && ScnuCaps.contour) dialogMaterial(dark) else null

    /* ───────────────────────── 阴影 ───────────────────────── */

    /* ───────────────────────── 轮廓 ───────────────────────── */

    /**
     * 独立轮廓。**只在 API 33+ 构造**（构造即建 RuntimeShader）。
     *
     * 画法固定为「透明叠加」：`surfaceColor = Color.Transparent`，光效盖在已有底色上；
     * 传实际底色时 shader 输出已含底色，再叠一次会发灰。见设计文档 §4.3。
     */
    fun contour(
        floating: Boolean = false,
        style: CouiContourStyle = CouiContourStyle.Menu,
        enabled: Boolean = true,
    ): CouiContour? = if (enabled && ScnuCaps.contour) CouiContour(floating = floating, style = style) else null

    /** 墨面（Ink Panel / 绩点）轮廓：顶缘一圈亮边。 */
    fun panelEdgeInnerGlow(): Float = 0.30f

    fun panelEdgeLineAlpha(): Float = 0.45f

    /* ───────────────────────── 跟手光 ───────────────────────── */

    /** 主按钮、功能格、底栏拖拽：小面积强响应。 */
    val spotlightSmall: SpotlightPreset = SpotlightPreset.OpaqueSmall1

    /** 今日焦点卡、墨面：大面积柔光斑。 */
    val spotlightMedium: SpotlightPreset = SpotlightPreset.OpaqueMedium1

    /** 深色纸上压一点强度，避免过曝（验收矩阵 #14 的处置）。 */
    fun spotlightIntensity(dark: Boolean): Float? = if (dark) 0.8f else null
}
