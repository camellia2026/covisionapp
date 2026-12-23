package cn.edu.sicnu.scnujw.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.itos.coui.effect.LocalCouiContourGlowEnabled
import com.itos.coui.theme.LocalCouiDarkTheme

/**
 * 「砚光」深色方案（`ColorStyle.INK`）。surface 阶梯必须单调：Lowest < Paper < Low < Card < High < Highest。
 * M3 槽位全部接 [ScnuInk.Night]；COUI 的 `CouiMaterial3Style` 在消费处读取这些槽位。
 */
/** 旧页面仍在用的 M3 Shapes；新页面用 [ScnuGeometry] 的命名形状。 */
val ScnuShapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

/** 旧徽章形状：新设计统一胶囊。 */
val BadgeShape: Shape = RoundedCornerShape(percent = 50)

/**
 * 语义色通道：M3 没有「成功」槽位；只允许登录/会话状态使用。
 * 页面读 [MaterialTheme.scnuOk]，不要另开颜色。
 */
private val LocalScnuOk = staticCompositionLocalOf { ScnuInk.Night.Ok }

/** 语义「可用」绿：只用于登录 / 会话状态（圆点、状态文字、健康条）。 */
val MaterialTheme.scnuOk: Color
    @Composable @ReadOnlyComposable
    get() = LocalScnuOk.current

@Composable
fun ScnuJwTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    // 配色偏好的首次读取（幂等）放在主题入口：MainActivity 只初始化了深浅与效果开关。
    remember(context) { ColorStyleState.init(context) }
    // key 上 motion（它是 mutableState）：否则「动效」开关要重建 Activity 才生效。
    val motionEnabled = remember(EffectPrefsState.motion) { EffectPrefsState.motionEnabled() }
    // 四套方案只决定色板来源；COUI 与 M3 读的是同一张表，不会各拿一套颜色。
    val style = ColorStyleState.style
    val scheme = when (style) {
        ColorStyle.CAMELLIA -> if (darkTheme) CamelliaScheme.Dark else CamelliaScheme.Light
        ColorStyle.OFFICIAL -> if (darkTheme) OfficialDarkScheme else OfficialLightScheme
        ColorStyle.GINKGO -> if (darkTheme) GinkgoScheme.Dark else GinkgoScheme.Light
        // OEM 可能没有动态取色（或取到空色板）：失败回落品牌默认（山茶花），不能白屏/崩。
        ColorStyle.DYNAMIC -> runCatching {
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }.getOrElse { if (darkTheme) CamelliaScheme.Dark else CamelliaScheme.Light }
    }
    // 自定义主题色只覆盖强调色系（primary / secondary / 容器 / surfaceTint），
    // 纸、墨、成功绿、错误红仍来自上面的预设色板 —— 换主题色不该把「成功」也换掉。
    // 校准放在 CustomAccent.apply 里做，保证任何选色都还压得住白字/深字。
    val colorScheme = if (AccentPrefsState.enabled) {
        CustomAccent.apply(scheme, AccentPrefsState.color, darkTheme)
    } else {
        scheme
    }
    // 字体倍率：**读一次就够**。`ScnuType` 的每个样式在取值时乘当前倍率，下面传给
    // MaterialTheme 的 `ScnuTypography` 因此是随倍率变化的新对象 —— 只要在组合期间
    // 订阅这个状态（本行），倍率一变就会重组并把新排版发下去，不需要重建子树。
    FontScaleState.scale

    // 「可用绿」跟随配色：山茶花用叶绿，其余沿用银杏口径。
    val okColor = when (style) {
        ColorStyle.CAMELLIA -> if (darkTheme) CamelliaBrand.OkDark else CamelliaBrand.OkLight
        else -> if (darkTheme) GinkgoBrand.OkDark else GinkgoBrand.OkLight
    }
    CompositionLocalProvider(
        LocalScnuOk provides okColor,
        // COUI 只跟随宿主主题模式，不自己猜色板深浅。
        LocalCouiDarkTheme provides darkTheme,
        // 凝光总开关：平台不支持或用户关闭时，COUI 组件自动退回无轮廓/无内晕。
        LocalCouiContourGlowEnabled provides (ScnuCaps.contour && EffectPrefsState.contour),
        LocalScnuMotion provides motionEnabled,
    ) {
        // 不再 `key(fontScale) { … }`（2.2.2）：那个 key 会把 content 整棵子树重建，
        // 而 content 里挂着 AppScaffold 与它的 rememberNavController —— 用户一改字号，
        // 返回栈就被丢掉、回到首页。字号刷新本来就不需要重建树：ScnuType 的每个样式
        // 在读取时都乘当前倍率，`ScnuTypography` 因此是一个新对象，MaterialTheme 自己
        // 就会把新排版发给整棵树。
        MaterialTheme(
            colorScheme = colorScheme,
            typography = ScnuTypography,
            shapes = ScnuShapes,
            content = content,
        )
    }
    SyncSystemBars(darkTheme = darkTheme)
}
