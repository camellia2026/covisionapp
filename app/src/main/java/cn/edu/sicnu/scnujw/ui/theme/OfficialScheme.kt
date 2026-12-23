package cn.edu.sicnu.scnujw.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import com.itos.coui.theme.CouiColor

/**
 * COUI 官方配色：浅色白面 + 官方蓝，深色 `#1E1E1E` 面 + 官方夜蓝。
 *
 * 为什么还要铺一张 M3 色板：COUI 的 `CouiColorScheme` 只有 13 个槽位，
 * 而页面里仍有 M3 组件（chip / 进度 / 弹层）读 `MaterialTheme.colorScheme`；
 * `CouiMaterial3Style` 也从这张表反推 COUI 槽位（accent = primary、container = surfaceBright）。
 * 两张表必须同源，否则同一页会出现两种强调色。
 *
 * 彩色一律引用 [CouiColor]；官方色板没有中性面档位，灰阶只能在这里给常量。
 * `*Fixed` 扩展槽当前没有消费方，沿用 M3 默认值。
 */

/* ── 中性灰阶：浅色由亮到暗 ── */
private val LightBackground = Color(0xFFF0F1F2)
private val LightSurface = Color(0xFFFFFFFF)
private val LightSurfaceLow = Color(0xFFF8F9FA)       // 比 surface 略沉的过渡档
private val LightSurfaceContainer = Color(0xFFF5F6F7)
private val LightSurfaceHigh = Color(0xFFECEEF0)
private val LightSurfaceHighest = Color(0xFFE3E6E9)
private val LightInk = Color(0xFF1A1A1A)
private val LightInkMuted = Color(0xFF6B6F73)
private val LightHairline = Color(0xFFD8DCDF)
private val LightError = Color(0xFFC62828)

/* ── 中性灰阶：深色由暗到亮 ── */
private val DarkSurface = Color(0xFF1E1E1E)
private val DarkSurfaceLowest = Color(0xFF141414)
private val DarkSurfaceLow = Color(0xFF1A1A1A)
private val DarkSurfaceContainer = Color(0xFF333333)
private val DarkSurfaceHigh = Color(0xFF3A3A3A)
private val DarkSurfaceHighest = Color(0xFF424242)
private val DarkInk = Color(0xFFF2F2F2)
private val DarkInkMuted = Color(0xFFB0B4B8)
private val DarkHairline = Color(0xFF3A3A3A)
private val DarkOutline = Color(0xFF454A4F)            // 信息性边线要看得见，比分层线深一档
private val DarkError = Color(0xFFFFB4AB)

/**
 * 选中 / 提示底：官方色板没有容器档，用主色 12% 压面得到。
 * 深浅两侧都用 12%，保证「被选中的那一格」在两种模式下都能一眼分出来。
 */
private val LightAccentWash = CouiColor.Day.BLUE.copy(alpha = 0.12f).compositeOver(LightSurface)
private val DarkAccentWash = CouiColor.Night.BLUE.copy(alpha = 0.12f).compositeOver(DarkSurface)

internal val OfficialLightScheme = lightColorScheme(
    primary = CouiColor.Day.BLUE,
    onPrimary = Color.White,
    primaryContainer = LightAccentWash,
    onPrimaryContainer = LightInk,
    inversePrimary = CouiColor.Night.BLUE,
    secondary = LightInkMuted,
    onSecondary = Color.White,
    secondaryContainer = LightSurfaceHigh,
    onSecondaryContainer = LightInk,
    tertiary = CouiColor.Day.BLUE,
    onTertiary = Color.White,
    tertiaryContainer = LightAccentWash,
    onTertiaryContainer = LightInk,
    background = LightBackground,
    onBackground = LightInk,
    surface = LightSurface,
    onSurface = LightInk,
    surfaceVariant = LightSurfaceHigh,
    onSurfaceVariant = LightInkMuted,
    surfaceTint = CouiColor.Day.BLUE,
    inverseSurface = LightInk,
    inverseOnSurface = Color.White,
    error = LightError,
    onError = Color.White,
    errorContainer = LightError.copy(alpha = 0.12f).compositeOver(LightSurface),
    onErrorContainer = LightError,
    outline = LightHairline,
    outlineVariant = LightHairline,
    scrim = Color.Black.copy(alpha = 0.32f),
    surfaceBright = LightSurface,
    surfaceDim = LightSurfaceHighest,
    surfaceContainerLowest = LightSurface,
    surfaceContainerLow = LightSurfaceLow,
    surfaceContainer = LightSurfaceContainer,
    surfaceContainerHigh = LightSurfaceHigh,
    surfaceContainerHighest = LightSurfaceHighest,
)

internal val OfficialDarkScheme = darkColorScheme(
    primary = CouiColor.Night.BLUE,
    onPrimary = Color.White,
    primaryContainer = DarkAccentWash,
    onPrimaryContainer = DarkInk,
    inversePrimary = CouiColor.Day.BLUE,
    secondary = DarkInkMuted,
    onSecondary = LightInk,
    secondaryContainer = DarkSurfaceContainer,
    onSecondaryContainer = DarkInk,
    tertiary = CouiColor.Night.BLUE,
    onTertiary = Color.White,
    tertiaryContainer = DarkAccentWash,
    onTertiaryContainer = DarkInk,
    background = Color.Black,
    onBackground = DarkInk,
    surface = DarkSurface,
    onSurface = DarkInk,
    surfaceVariant = DarkSurfaceContainer,
    onSurfaceVariant = DarkInkMuted,
    surfaceTint = CouiColor.Night.BLUE,
    inverseSurface = DarkInk,
    inverseOnSurface = LightInk,
    error = DarkError,
    onError = LightInk,
    errorContainer = DarkError.copy(alpha = 0.14f).compositeOver(DarkSurface),
    onErrorContainer = DarkError,
    outline = DarkOutline,
    outlineVariant = DarkHairline,
    scrim = Color.Black.copy(alpha = 0.64f),
    // COUI 组件的 container 槽位取 surfaceBright：对齐官方预设的 #333333，弹层/菜单才不会偏色。
    surfaceBright = DarkSurfaceContainer,
    surfaceDim = DarkSurfaceLowest,
    surfaceContainerLowest = DarkSurfaceLowest,
    surfaceContainerLow = DarkSurfaceLow,
    surfaceContainer = DarkSurfaceContainer,
    surfaceContainerHigh = DarkSurfaceHigh,
    surfaceContainerHighest = DarkSurfaceHighest,
)
