package com.duoplay.app.core.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.duoplay.app.domain.engine.ThemeShop

private val LightColors = lightColorScheme(
    primary = Navy,
    onPrimary = WarmWhite,
    primaryContainer = NavyLight,
    onPrimaryContainer = WarmWhite,
    secondary = Gold,
    onSecondary = Navy,
    secondaryContainer = GoldDark,
    onSecondaryContainer = WarmWhite,
    tertiary = Coral,
    onTertiary = WarmWhite,
    tertiaryContainer = CoralDark,
    onTertiaryContainer = WarmWhite,
    background = WarmWhite,
    onBackground = Ink,
    surface = WarmWhite,
    onSurface = Ink,
    surfaceVariant = WarmWhiteDim,
    onSurfaceVariant = InkSoft,
    outline = LineLight,
    error = CoralDark,
    onError = WarmWhite,
)

private val DarkColors = darkColorScheme(
    primary = Gold,
    onPrimary = Navy,
    primaryContainer = GoldDark,
    onPrimaryContainer = WarmWhite,
    secondary = Gold,
    onSecondary = Navy,
    secondaryContainer = NavyLight,
    onSecondaryContainer = WarmWhite,
    tertiary = Coral,
    onTertiary = WarmWhite,
    tertiaryContainer = CoralDark,
    onTertiaryContainer = WarmWhite,
    background = NavyDark,
    onBackground = WarmWhite,
    surface = Navy,
    onSurface = WarmWhite,
    surfaceVariant = CardDark,
    onSurfaceVariant = WarmWhiteDim,
    surfaceContainerHigh = CardDarkElevated,
    outline = LineDark,
    error = Coral,
    onError = Navy,
)

/**
 * Resolves a shop theme id to its [ThemeShop.ThemeDef], falling back to midnight_navy
 * when the id is unknown so the app never renders without a theme.
 */
private fun themeDefFor(themeId: String): ThemeShop.ThemeDef =
    ThemeShop.themeById(themeId)
        ?: ThemeShop.themeById("midnight_navy")
        ?: ThemeShop.THEMES.first { it.id == "midnight_navy" }

private fun darken(color: Color, factor: Float): Color =
    Color(color.red * factor, color.green * factor, color.blue * factor, color.alpha)

/** Light scheme built from a shop theme: primary, background, surface and accent come from the theme. */
private fun lightSchemeFor(def: ThemeShop.ThemeDef) = lightColorScheme(
    primary = Color(def.primaryHex),
    onPrimary = if (Color(def.primaryHex).luminance() > 0.5f) Ink else WarmWhite,
    primaryContainer = Color(def.surfaceHex),
    onPrimaryContainer = Ink,
    secondary = Color(def.accentHex),
    onSecondary = Navy,
    secondaryContainer = Color(def.surfaceHex),
    onSecondaryContainer = Ink,
    tertiary = Color(def.accentHex),
    onTertiary = WarmWhite,
    tertiaryContainer = Color(def.surfaceHex),
    onTertiaryContainer = Ink,
    background = Color(def.backgroundHex),
    onBackground = Ink,
    surface = Color(def.surfaceHex),
    onSurface = Ink,
    surfaceVariant = Color(def.backgroundHex),
    onSurfaceVariant = InkSoft,
    outline = LineLight,
    error = CoralDark,
    onError = WarmWhite,
)

/**
 * Dark scheme built from a shop theme: the theme primary becomes the dark
 * surface, a darkened primary is the background, the accent stays the
 * primary colour, and text stays warm white for contrast.
 */
private fun darkSchemeFor(def: ThemeShop.ThemeDef) = darkColorScheme(
    primary = Color(def.accentHex),
    onPrimary = Navy,
    primaryContainer = Color(def.primaryHex),
    onPrimaryContainer = WarmWhite,
    secondary = Color(def.accentHex),
    onSecondary = Navy,
    secondaryContainer = Color(def.primaryHex),
    onSecondaryContainer = WarmWhite,
    tertiary = Color(def.accentHex),
    onTertiary = Navy,
    tertiaryContainer = Color(def.primaryHex),
    onTertiaryContainer = WarmWhite,
    background = darken(Color(def.primaryHex), 0.55f),
    onBackground = WarmWhite,
    surface = Color(def.primaryHex),
    onSurface = WarmWhite,
    surfaceVariant = darken(Color(def.primaryHex), 0.8f),
    onSurfaceVariant = WarmWhiteDim,
    surfaceContainerHigh = darken(Color(def.primaryHex), 0.7f),
    outline = LineDark,
    error = Coral,
    onError = Navy,
)

@Composable
fun DuoPlayTheme(
    themeId: String = "midnight_navy",
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val def = themeDefFor(themeId)
    val colorScheme = when {
        def.id == "midnight_navy" && darkTheme -> DarkColors
        def.id == "midnight_navy" -> LightColors
        darkTheme -> darkSchemeFor(def)
        else -> lightSchemeFor(def)
    }
    MaterialTheme(
        colorScheme = colorScheme,
        typography = DuoPlayTypography,
        content = content,
    )
}
