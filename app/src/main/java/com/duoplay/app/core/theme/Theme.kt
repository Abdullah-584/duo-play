package com.duoplay.app.core.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import com.duoplay.app.core.util.themeColorsFor
import com.duoplay.app.domain.engine.ThemeShop

/**
 * DuoPlay theme (Phase 6): [DuoPlayTheme] resolves the active shop
 * theme into the token set ([DuoPlayColors], via
 * [LocalDuoPlayColors]) and derives the Material 3 colour scheme from
 * the same tokens, in both light and dark modes — so screens,
 * components and boards all see one consistent palette.
 *
 * - Brand light (midnight_navy): background #F6F4FB, paper #FFFDF8,
 *   ink #241B3A; filled buttons use deepened coral #BE3A22 with
 *   white text (5.50:1); small player text uses the deepened shades.
 * - Brand dark: background deepened plum #1C1433 (not black),
 *   surfaces #241B3A / #2A2144, text #F6F4FB; the player colours
 *   pass for text here, so dark text shades are the pure teal and
 *   coral lightened one step (#F1604E — pure coral is only 4.30:1
 *   on the paper card, see DuoPlayTokenValues).
 * - Other shop themes map through [themeColorsFor]: their own paper,
 *   line, P1/P2 accent pair and reward colour, with text shades
 *   derived to pass AA on their own backgrounds.
 *
 * themes.xml stays only as the window theme (framework parent, no
 * MDC) — the app UI is pure Compose.
 */

/**
 * Resolves a shop theme id to its [ThemeShop.ThemeDef], falling back to midnight_navy
 * when the id is unknown so the app never renders without a theme.
 */
private fun themeDefFor(themeId: String): ThemeShop.ThemeDef =
    ThemeShop.themeById(themeId)
        ?: ThemeShop.themeById("midnight_navy")
        ?: ThemeShop.THEMES.first { it.id == "midnight_navy" }

/** Material 3 light scheme derived from a resolved token set. */
private fun lightSchemeFor(colors: DuoPlayColors): ColorScheme = lightColorScheme(
    primary = colors.buttonFill,
    onPrimary = colors.buttonFillText,
    primaryContainer = colors.coralTint,
    onPrimaryContainer = colors.playerOneText,
    secondary = colors.playerTwoText,
    onSecondary = Color.White,
    secondaryContainer = colors.tealTint,
    onSecondaryContainer = colors.playerTwoText,
    tertiary = colors.playerOne,
    onTertiary = colors.ink,
    tertiaryContainer = colors.coralTint,
    onTertiaryContainer = colors.playerOneText,
    background = colors.background,
    onBackground = colors.ink,
    surface = colors.paper,
    onSurface = colors.ink,
    surfaceVariant = colors.background,
    onSurfaceVariant = colors.bodyText,
    surfaceContainerHigh = colors.surfaceElevated,
    outline = colors.line,
    error = colors.buttonFill,
    onError = colors.buttonFillText,
)

/** Material 3 dark scheme derived from a resolved token set. */
private fun darkSchemeFor(colors: DuoPlayColors): ColorScheme = darkColorScheme(
    // Filled controls in dark mode use the pure player colours as the
    // fill; the label on top is plum, not near-white: plum on coral is
    // 4.65:1 and on teal 5.29:1, while white on coral is only 3.49:1.
    primary = colors.playerOne,
    onPrimary = DuoInk,
    primaryContainer = colors.surfaceElevated,
    onPrimaryContainer = colors.ink,
    secondary = colors.playerTwo,
    onSecondary = DuoInk,
    secondaryContainer = colors.surfaceElevated,
    onSecondaryContainer = colors.ink,
    tertiary = colors.playerOne,
    onTertiary = DuoInk,
    tertiaryContainer = colors.surfaceElevated,
    onTertiaryContainer = colors.ink,
    background = colors.background,
    onBackground = colors.ink,
    surface = colors.surface,
    onSurface = colors.ink,
    surfaceVariant = colors.surfaceElevated,
    onSurfaceVariant = colors.bodyText,
    surfaceContainerHigh = colors.surfaceElevated,
    outline = colors.line,
    error = colors.playerOne,
    onError = DuoInk,
)

@Composable
fun DuoPlayTheme(
    themeId: String = "midnight_navy",
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val def = themeDefFor(themeId)
    val duoColors = themeColorsFor(def, darkTheme).toDuoPlayColors(darkTheme)
    val colorScheme = if (darkTheme) darkSchemeFor(duoColors) else lightSchemeFor(duoColors)
    CompositionLocalProvider(LocalDuoPlayColors provides duoColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = DuoPlayTypography,
            content = content,
        )
    }
}
