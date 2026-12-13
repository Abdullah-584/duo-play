package com.duoplay.app.core.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.duoplay.app.core.util.DuoPlayThemeColors
import com.duoplay.app.core.util.darkBrandColors
import com.duoplay.app.core.util.lightBrandColors
import com.duoplay.app.core.util.themeColorsFor
import com.duoplay.app.domain.engine.ThemeShop

/**
 * DuoPlay design tokens, Compose side (Phase 6, Workstream A).
 *
 * The values live in pure Kotlin in `core/util/DuoPlayTokenValues.kt`
 * (hex longs + contrast math, standalone-testable); this file converts
 * them to Compose [Color]s and exposes them through
 * [LocalDuoPlayColors], plus the type-independent spacing and shape
 * scales from the approved design note.
 *
 * Screens and board components read colours from here — never a
 * hardcoded coral/teal — so a shop theme restyles boards and pieces
 * by supplying a different [DuoPlayThemeColors] (see [themeColorsFor]).
 */

/** Every colour a screen or board component may use, resolved for one theme + mode. */
data class DuoPlayColors(
    val background: Color,
    val surface: Color,
    val surfaceElevated: Color,
    val paper: Color,
    val line: Color,
    val ink: Color,
    val bodyText: Color,
    val sectionLabel: Color,
    /** Inactive bottom-nav label: #6E6884 light (NOT the old #8A84A0, which fails AA). */
    val navigationInactiveLabel: Color,
    val playerOne: Color,
    val playerOneText: Color,
    val playerTwo: Color,
    val playerTwoText: Color,
    /** Marigold fill — always paired with [rewardText] (plum), never used as text. */
    val reward: Color,
    val rewardText: Color,
    /** Filled-button fill (deepened P1 in light mode) with [buttonFillText] on top. */
    val buttonFill: Color,
    val buttonFillText: Color,
    val coralTint: Color,
    val tealTint: Color,
    val goldTint: Color,
    val isDark: Boolean,
    /** Hairline border (#3A3157 in brand dark mode). */
    val hairline: Color,
)

fun DuoPlayThemeColors.toDuoPlayColors(isDark: Boolean): DuoPlayColors = DuoPlayColors(
    background = Color(background),
    surface = Color(surface),
    surfaceElevated = Color(surfaceElevated),
    paper = Color(paper),
    line = Color(line),
    ink = Color(ink),
    bodyText = Color(bodyText),
    sectionLabel = Color(sectionLabel),
    navigationInactiveLabel = Color(navigationInactiveLabel),
    playerOne = Color(playerOne),
    playerOneText = Color(playerOneText),
    playerTwo = Color(playerTwo),
    playerTwoText = Color(playerTwoText),
    reward = Color(reward),
    rewardText = Color(rewardText),
    buttonFill = Color(buttonFill),
    buttonFillText = Color(buttonFillText),
    coralTint = Color(coralTint),
    tealTint = Color(tealTint),
    goldTint = Color(goldTint),
    isDark = isDark,
    hairline = Color(hairline),
)

/** Resolves the token set for a shop theme id in a mode (falls back to the brand theme). */
fun duoPlayColorsFor(themeId: String, dark: Boolean): DuoPlayColors {
    val def = ThemeShop.themeById(themeId)
        ?: ThemeShop.themeById("midnight_navy")
        ?: ThemeShop.THEMES.first { it.id == "midnight_navy" }
    return themeColorsFor(def, dark).toDuoPlayColors(dark)
}

val LocalDuoPlayColors = staticCompositionLocalOf { lightBrandColors().toDuoPlayColors(false) }

/** The current token set. Read this in screens/components instead of hardcoding colours. */
object DuoPlayThemeTokens {
    val colors: DuoPlayColors
        @Composable
        @ReadOnlyComposable
        get() = LocalDuoPlayColors.current
}

/** Spacing scale from the design note: 4 / 8 / 12 / 16 / 20 / 24 / 32 dp. */
object DuoPlaySpacing {
    val xxs: Dp = 4.dp
    val xs: Dp = 8.dp
    val sm: Dp = 12.dp
    val md: Dp = 16.dp
    val lg: Dp = 20.dp
    val xl: Dp = 24.dp
    val xxl: Dp = 32.dp
}

/** Shape scale from the design note. */
object DuoPlayShapes {
    /** Bottom sheets. */
    val sheet: RoundedCornerShape = RoundedCornerShape(28.dp)

    /** Cards (boards, score cards). */
    val card: RoundedCornerShape = RoundedCornerShape(24.dp)

    /** Hero cards (gold hero, featured cards). */
    val hero: RoundedCornerShape = RoundedCornerShape(28.dp)

    /** Buttons (v1.18 redesign, spec §1): 16dp radius, not fully rounded. */
    val button: RoundedCornerShape = RoundedCornerShape(16.dp)

    /** Chips and pills. */
    val chip: RoundedCornerShape = RoundedCornerShape(50)

    /** Player One avatar: rounded square. */
    val avatarSquare: RoundedCornerShape = RoundedCornerShape(16.dp)

    /** Player Two avatar: circle. */
    val avatarCircle: RoundedCornerShape = RoundedCornerShape(50)
}

/** The brand light token set, for previews and defaults. */
fun lightDuoPlayColors(): DuoPlayColors = lightBrandColors().toDuoPlayColors(false)

/** The brand dark token set, for previews and defaults. */
fun darkDuoPlayColors(): DuoPlayColors = darkBrandColors().toDuoPlayColors(true)
