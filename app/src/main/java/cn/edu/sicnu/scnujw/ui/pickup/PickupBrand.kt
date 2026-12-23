package cn.edu.sicnu.scnujw.ui.pickup

import androidx.annotation.DrawableRes
import androidx.compose.ui.graphics.Color
import cn.edu.sicnu.scnujw.R

/**
 * 取件平台的图标与品牌色（2.2.5）。
 *
 * 为什么要有这个文件：2.2.2 把「身份码」改名「快递取件」之后，平台网格的卡面只画两行文字、
 * 一枚图标都没有；而首页长卡的品牌色又只写在 `HomeQuickCards` 的私有常量里。
 * 两处各存一份映射，加一家平台就要改两个文件、还必然漂。
 *
 * 图标口径：六枚都是**自绘线稿**（48 viewport / 2px 描边 / round 端点），只保留能指认品牌的轮廓，
 * 不描商标笔画 —— 与 `ic_brand_sf.xml` 原本的注释一致，2.2.5 起其余五枚也按这套几何重绘。
 */
internal object PickupBrand {

    /** 抖音的官方主色是近黑，放在深色主题里当图标色会消失，所以取它的品牌青红对里的青（更可辨）。 */
    private val DouyinTeal = Color(0xFF25F4EE)

    /** 得物的标志色是青绿；比官方值提亮一档以适配深色底。 */
    private val DewuTeal = Color(0xFF2ED3C6)

    /** 平台 → 图标资源。六家全部覆盖（枚举穷举，漏一个 `PickupBrandTest` 会红）。 */
    @DrawableRes
    fun iconOf(tab: PickupTab): Int = when (tab) {
        PickupTab.JD -> R.drawable.ic_brand_jd
        PickupTab.TAOBAO -> R.drawable.ic_brand_cainiao
        PickupTab.SF -> R.drawable.ic_brand_sf
        PickupTab.PDD -> R.drawable.ic_brand_pinduoduo
        PickupTab.DOUYIN -> R.drawable.ic_brand_douyin
        PickupTab.DEWU -> R.drawable.ic_brand_dewu
    }

    /** 平台 → 品牌色。只用于图标与 12% 浅底，不参与文字颜色。 */
    fun colorOf(tab: PickupTab): Color = when (tab) {
        PickupTab.JD -> Color(0xFFE1251B)
        PickupTab.TAOBAO -> Color(0xFFFF5000)
        PickupTab.SF -> Color(0xFFDA291C)
        PickupTab.PDD -> Color(0xFFE02E24)
        PickupTab.DOUYIN -> DouyinTeal
        PickupTab.DEWU -> DewuTeal
    }
}
