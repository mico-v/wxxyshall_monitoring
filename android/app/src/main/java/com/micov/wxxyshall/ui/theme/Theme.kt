package com.micov.wxxyshall.ui.theme

import android.app.Activity
import android.content.Context
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.ColorUtils
import androidx.core.view.WindowCompat
import com.micov.wxxyshall.domain.DEFAULT_CUSTOM_THEME_HEX
import com.micov.wxxyshall.domain.ThemeAppearance
import com.micov.wxxyshall.domain.ThemeMode
import com.micov.wxxyshall.domain.ThemePalette
import com.micov.wxxyshall.domain.normalizeHexColor

private val LightColors = lightColorScheme(
    primary = Color(0xFF0B6B4F),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFCEF2E2),
    onPrimaryContainer = Color(0xFF002118),
    secondary = Color(0xFF315E8A),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFD5E6F8),
    onSecondaryContainer = Color(0xFF001D33),
    tertiary = Color(0xFF8A5700),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFFDDB0),
    onTertiaryContainer = Color(0xFF2C1600),
    background = Color(0xFFF6F9F7),
    onBackground = Color(0xFF171D1A),
    surface = Color(0xFFFCFDFB),
    onSurface = Color(0xFF171D1A),
    surfaceDim = Color(0xFFD6DCD8),
    surfaceBright = Color(0xFFFCFDFB),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF1F5F2),
    surfaceContainer = Color(0xFFECF2EE),
    surfaceContainerHigh = Color(0xFFE6ECE8),
    surfaceContainerHighest = Color(0xFFE1E8E3),
    surfaceVariant = Color(0xFFE1E8E3),
    onSurfaceVariant = Color(0xFF404944),
    outline = Color(0xFF707973),
    outlineVariant = Color(0xFFC0C9C2),
    inverseSurface = Color(0xFF2D3330),
    inverseOnSurface = Color(0xFFF1F5F2),
    inversePrimary = Color(0xFF8ED7B9),
    scrim = Color.Black,
    error = Color(0xFFBA1A1A),
    onError = Color.White,
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF8ED7B9),
    onPrimary = Color(0xFF003828),
    primaryContainer = Color(0xFF00513C),
    onPrimaryContainer = Color(0xFFCEF2E2),
    secondary = Color(0xFF9FCBF8),
    onSecondary = Color(0xFF003353),
    secondaryContainer = Color(0xFF174A71),
    onSecondaryContainer = Color(0xFFD5E6F8),
    tertiary = Color(0xFFFFB95C),
    onTertiary = Color(0xFF4A2800),
    tertiaryContainer = Color(0xFF683D00),
    onTertiaryContainer = Color(0xFFFFDDB0),
    background = Color(0xFF101412),
    onBackground = Color(0xFFE0E4E0),
    surface = Color(0xFF161B18),
    onSurface = Color(0xFFE0E4E0),
    surfaceDim = Color(0xFF101412),
    surfaceBright = Color(0xFF353B37),
    surfaceContainerLowest = Color(0xFF0B0F0D),
    surfaceContainerLow = Color(0xFF191F1C),
    surfaceContainer = Color(0xFF1D2420),
    surfaceContainerHigh = Color(0xFF28302B),
    surfaceContainerHighest = Color(0xFF2A332E),
    surfaceVariant = Color(0xFF3E4842),
    onSurfaceVariant = Color(0xFFC0C9C2),
    outline = Color(0xFF8A938D),
    outlineVariant = Color(0xFF404943),
    inverseSurface = Color(0xFFE0E4E0),
    inverseOnSurface = Color(0xFF171D1A),
    inversePrimary = Color(0xFF0B6B4F),
    scrim = Color.Black,
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
)

private val AppTypography =
    Typography(
        displaySmall =
            TextStyle(
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 36.sp,
                lineHeight = 42.sp,
                letterSpacing = 0.sp,
            ),
        headlineMedium =
            TextStyle(
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.Bold,
                fontSize = 28.sp,
                lineHeight = 34.sp,
                letterSpacing = 0.sp,
            ),
        headlineSmall =
            TextStyle(
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.Bold,
                fontSize = 24.sp,
                lineHeight = 30.sp,
                letterSpacing = 0.sp,
            ),
        titleLarge =
            TextStyle(
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.Bold,
                fontSize = 20.sp,
                lineHeight = 26.sp,
                letterSpacing = 0.sp,
            ),
        titleMedium =
            TextStyle(
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.SemiBold,
                fontSize = 16.sp,
                lineHeight = 22.sp,
                letterSpacing = 0.sp,
            ),
        titleSmall =
            TextStyle(
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.SemiBold,
                fontSize = 14.sp,
                lineHeight = 20.sp,
                letterSpacing = 0.sp,
            ),
        bodyLarge =
            TextStyle(
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.Normal,
                fontSize = 16.sp,
                lineHeight = 24.sp,
                letterSpacing = 0.sp,
            ),
        bodyMedium =
            TextStyle(
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.Normal,
                fontSize = 14.sp,
                lineHeight = 20.sp,
                letterSpacing = 0.sp,
            ),
        bodySmall =
            TextStyle(
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.Normal,
                fontSize = 12.sp,
                lineHeight = 18.sp,
                letterSpacing = 0.sp,
            ),
        labelLarge =
            TextStyle(
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.SemiBold,
                fontSize = 14.sp,
                lineHeight = 20.sp,
                letterSpacing = 0.sp,
            ),
        labelMedium =
            TextStyle(
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.Medium,
                fontSize = 12.sp,
                lineHeight = 16.sp,
                letterSpacing = 0.sp,
            ),
        labelSmall =
            TextStyle(
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.Medium,
                fontSize = 11.sp,
                lineHeight = 15.sp,
                letterSpacing = 0.sp,
            ),
    )

private val AppShapes =
    Shapes(
        extraSmall = RoundedCornerShape(4.dp),
        small = RoundedCornerShape(8.dp),
        medium = RoundedCornerShape(12.dp),
        large = RoundedCornerShape(16.dp),
        extraLarge = RoundedCornerShape(20.dp),
    )

/** Lightweight HSL tonal generator for user-selected seed colors (zero extra dependencies). */
internal fun tonalColorScheme(seedArgb: Int, dark: Boolean): ColorScheme {
    val hsl = FloatArray(3)
    ColorUtils.colorToHSL(seedArgb, hsl)
    fun tone(
        lightness: Float,
        saturation: Float = hsl[1].coerceIn(0.18f, 0.48f),
        hueShift: Float = 0f,
    ): Color =
        Color(
            ColorUtils.HSLToColor(
                floatArrayOf((hsl[0] + hueShift + 360f) % 360f, saturation, lightness)
            )
        )
    return if (dark) {
        darkColorScheme(
            primary = tone(0.79f),
            onPrimary = tone(0.17f),
            primaryContainer = tone(0.27f),
            onPrimaryContainer = tone(0.91f),
            secondary = tone(0.78f, 0.14f),
            onSecondary = tone(0.16f, 0.14f),
            secondaryContainer = tone(0.25f, 0.16f),
            onSecondaryContainer = tone(0.90f, 0.15f),
            tertiary = tone(0.80f, 0.22f, 55f),
            onTertiary = tone(0.18f, 0.20f, 55f),
            tertiaryContainer = tone(0.25f, 0.20f, 55f),
            onTertiaryContainer = tone(0.91f, 0.20f, 55f),
            background = tone(0.075f, 0.11f),
            onBackground = tone(0.91f, 0.06f),
            surface = tone(0.09f, 0.11f),
            onSurface = tone(0.91f, 0.06f),
            surfaceVariant = tone(0.23f, 0.10f),
            onSurfaceVariant = tone(0.76f, 0.07f),
            outline = tone(0.57f, 0.08f),
            outlineVariant = tone(0.29f, 0.09f),
            surfaceContainerLowest = tone(0.055f, 0.10f),
            surfaceContainerLow = tone(0.12f, 0.12f),
            surfaceContainer = tone(0.15f, 0.12f),
            surfaceContainerHigh = tone(0.19f, 0.12f),
            surfaceContainerHighest = tone(0.23f, 0.12f),
            error = Color(0xFFFFB4AB),
            onError = Color(0xFF690005),
            errorContainer = Color(0xFF93000A),
            onErrorContainer = Color(0xFFFFDAD6),
        )
    } else {
        lightColorScheme(
            primary = tone(0.35f),
            onPrimary = Color.White,
            primaryContainer = tone(0.90f, 0.28f),
            onPrimaryContainer = tone(0.18f),
            secondary = tone(0.38f, 0.14f),
            onSecondary = Color.White,
            secondaryContainer = tone(0.91f, 0.19f),
            onSecondaryContainer = tone(0.21f, 0.18f),
            tertiary = tone(0.40f, 0.24f, 55f),
            onTertiary = Color.White,
            tertiaryContainer = tone(0.92f, 0.28f, 55f),
            onTertiaryContainer = tone(0.23f, 0.23f, 55f),
            background = tone(0.978f, 0.24f),
            onBackground = tone(0.14f, 0.12f),
            surface = tone(0.985f, 0.22f),
            onSurface = tone(0.14f, 0.12f),
            surfaceVariant = tone(0.91f, 0.14f),
            onSurfaceVariant = tone(0.36f, 0.09f),
            outline = tone(0.52f, 0.07f),
            outlineVariant = tone(0.82f, 0.11f),
            surfaceContainerLowest = Color.White,
            surfaceContainerLow = tone(0.95f, 0.22f),
            surfaceContainer = tone(0.925f, 0.20f),
            surfaceContainerHigh = tone(0.90f, 0.20f),
            surfaceContainerHighest = tone(0.875f, 0.18f),
            error = Color(0xFFBA1A1A),
            onError = Color.White,
            errorContainer = Color(0xFFFFDAD6),
            onErrorContainer = Color(0xFF410002),
        )
    }
}

internal fun isDarkAppearance(mode: ThemeMode, systemDark: Boolean): Boolean =
    when (mode) {
        ThemeMode.SYSTEM -> systemDark
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }

/** Shared resolver used by both Compose screens and home screen AppWidget tinting. */
internal fun resolveColorScheme(
    context: Context,
    appearance: ThemeAppearance,
    systemDark: Boolean,
): ColorScheme {
    val dark = isDarkAppearance(appearance.mode, systemDark)
    val base =
        when (appearance.palette) {
            ThemePalette.EMERALD -> if (dark) DarkColors else LightColors
            ThemePalette.WALLPAPER ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
                } else {
                    if (dark) DarkColors else LightColors
                }
            ThemePalette.CUSTOM -> {
                val hex = normalizeHexColor(appearance.customHex) ?: DEFAULT_CUSTOM_THEME_HEX
                val argb = (0xFF000000L or hex.toLong(16)).toInt()
                tonalColorScheme(argb, dark)
            }
            else -> tonalColorScheme(appearance.palette.seedRgb.toInt(), dark)
        }
    return if (dark && appearance.pureBlackDark) {
        base.copy(
            background = Color.Black,
            surface = Color.Black,
            surfaceDim = Color.Black,
            surfaceContainerLowest = Color.Black,
            surfaceContainerLow = Color(0xFF101312),
            surfaceContainer = Color(0xFF161A18),
        )
    } else {
        base
    }
}

private data class ThemeContextState(
    val darkTheme: Boolean = false,
    val pureBlackDark: Boolean = false,
)

private val LocalThemeContext =
    androidx.compose.runtime.compositionLocalOf { ThemeContextState() }

@Composable
fun WxxyshallTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    content: @Composable () -> Unit,
) {
    WxxyshallTheme(appearance = ThemeAppearance(mode = themeMode), content = content)
}

@Composable
fun WxxyshallTheme(
    appearance: ThemeAppearance,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val systemDark = isSystemInDarkTheme()
    val darkTheme = isDarkAppearance(appearance.mode, systemDark)
    val colorScheme =
        remember(context, appearance, systemDark) {
            resolveColorScheme(context, appearance, systemDark)
        }
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !darkTheme
                isAppearanceLightNavigationBars = !darkTheme
            }
        }
    }
    androidx.compose.runtime.CompositionLocalProvider(
        LocalThemeContext provides
            ThemeContextState(
                darkTheme = darkTheme,
                pureBlackDark = appearance.pureBlackDark,
            )
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = AppTypography,
            shapes = AppShapes,
            content = content,
        )
    }
}

/**
 * Overrides [MaterialTheme.colorScheme] with a dorm-specific tonal palette when [colorHex] is a
 * valid 6-digit hex color, while preserving current light/dark mode and pure-black OLED surfaces.
 */
@Composable
fun DormThemeOverride(
    colorHex: String?,
    content: @Composable () -> Unit,
) {
    val validHex = normalizeHexColor(colorHex)
    if (validHex == null) {
        content()
        return
    }
    val context = LocalContext.current
    val themeCtx = LocalThemeContext.current
    val dormScheme =
        remember(context, validHex, themeCtx) {
            resolveColorScheme(
                context = context,
                appearance =
                    ThemeAppearance(
                        mode = if (themeCtx.darkTheme) ThemeMode.DARK else ThemeMode.LIGHT,
                        palette = ThemePalette.CUSTOM,
                        customHex = validHex,
                        pureBlackDark = themeCtx.pureBlackDark,
                    ),
                systemDark = themeCtx.darkTheme,
            )
        }
    MaterialTheme(
        colorScheme = dormScheme,
        typography = MaterialTheme.typography,
        shapes = MaterialTheme.shapes,
        content = content,
    )
}
