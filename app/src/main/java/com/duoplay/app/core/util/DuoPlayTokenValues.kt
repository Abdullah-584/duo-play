package com.duoplay.app.core.util

import com.duoplay.app.domain.engine.ThemeShop

/**
 * DuoPlay design tokens, pure Kotlin (Phase 6, Workstream A).
 *
 * This file holds the approved Phase 6 palette as plain ARGB hex longs
 * plus the WCAG contrast math and the shop-theme -> token mapping, with
 * no Android or Compose imports — so the standalone unit-test suite
 * (docs/TESTING.md) can assert the documented contrast ratios and the
 * theme mapping without Gradle or an emulator. The Compose side
 * (`core/theme/DuoPlayTokens.kt`) converts these longs to [Color]s.
 *
 * Source of truth: docs/phase6-previews/DESIGN_NOTE.md. Every ratio
 * quoted there is re-checked by DuoPlayTokensTest.
 *
 * Contrast notes (all ratios WCAG 2.x, relative luminance):
 * - Light mode uses DEEPENED player colours for small/bold text
 *   (#BE3A22 coral, #0B7C6F teal): the pure colours are only 3.20:1
 *   and 2.82:1 on the light background — fine for large headings and
 *   filled shapes, not for body-size text.
 * - Dark mode uses the PURE player colours for text (coral 5.02:1,
 *   teal 5.71:1 on #1C1433). That asymmetry is deliberate: same
 *   identity, different text shades per mode. One exception: pure
 *   coral is only 4.30:1 on the paper card (#2A2144), so the dark
 *   P1 text shade is coral lightened one step (#F1604E, 4.66:1 on
 *   paper, 5.45:1 on background); teal passes on paper as-is.
 * - Player text is shaded against background, tint AND paper
 *   ([playerTextFor]): a shade that passes on the screen background
 *   can still fail on its own tint (TurnPill) or on the paper card
 *   (PlayerChip names) in some shop themes and dark mode.
 * - Marigold #FFC23D is a FILL only, always with plum text (10.08:1
 *   light, 10.89:1 dark as a fill on the dark background). It is never
 *   text on light (1.48:1).
 * - The old inactive nav-label grey #8A84A0 is 3.27:1 — it FAILS AA at
 *   12 sp. Inactive nav labels use #6E6884 (4.84:1) instead.
 */
object DuoPlayPalette {

    // ---- Brand light mode ----
    const val BACKGROUND_LIGHT: Long = 0xFFF6F4FB
    const val PAPER_LIGHT: Long = 0xFFFFFDF8
    const val INK: Long = 0xFF241B3A
    const val PLAYER_ONE: Long = 0xFFF0533F
    const val PLAYER_ONE_TEXT_LIGHT: Long = 0xFFBE3A22
    const val PLAYER_TWO: Long = 0xFF12A594
    const val PLAYER_TWO_TEXT_LIGHT: Long = 0xFF0B7C6F
    const val REWARD: Long = 0xFFFFC23D
    const val LINE_LIGHT: Long = 0xFFE7E1F0
    const val BODY_TEXT_LIGHT: Long = 0xFF5B5470
    const val SECTION_LABEL_LIGHT: Long = 0xFF6E6884

    /** Inactive bottom-nav label. Was #8A84A0 in the preview (3.27:1, fails AA). */
    const val NAV_INACTIVE_LABEL_LIGHT: Long = 0xFF6E6884

    /** The old, failing inactive nav-label grey — kept only so the regression test can name it. */
    const val NAV_INACTIVE_LABEL_OLD_FAILING: Long = 0xFF8A84A0

    const val BUTTON_FILL_LIGHT: Long = 0xFFBE3A22
    const val BUTTON_FILL_TEXT: Long = 0xFFFFFFFF

    // ---- Brand dark mode (designed separately, not inverted) ----
    const val BACKGROUND_DARK: Long = 0xFF1C1433
    const val SURFACE_DARK: Long = 0xFF241B3A
    const val SURFACE_DARK_ELEVATED: Long = 0xFF2A2144
    /** Hairline card border in dark mode (v1.18 redesign, spec §1): only where the reference shows a hairline. */
    const val HAIRLINE_DARK: Long = 0xFF3A3157
    const val TEXT_DARK: Long = 0xFFF6F4FB
    const val BODY_TEXT_DARK: Long = 0xFFC9C3DB
    const val SECTION_LABEL_DARK: Long = 0xFFB3ABC9
    const val NAV_INACTIVE_LABEL_DARK: Long = 0xFFB3ABC9

    // ---- Icon tints (DESIGN_NOTE.md: 16 game icons) ----
    // The documented brand tints. The *resolved* tints a theme
    // actually renders (DuoPlayThemeColors.coralTint / tealTint /
    // goldTint) are derived per theme and mode with [tintFor], so
    // player text stays readable on them — see [playerTextFor].
    // These constants stay as the documented brand values.
    const val CORAL_TINT: Long = 0xFFFDE9E5
    const val TEAL_TINT: Long = 0xFFE2F4F1
    const val GOLD_TINT: Long = 0xFFFDF3D7

    /** Minimum contrast for normal text (WCAG AA). */
    const val MIN_TEXT_CONTRAST: Double = 4.5

    /** Minimum contrast for large text and graphics (WCAG AA). */
    const val MIN_LARGE_CONTRAST: Double = 3.0
}

/** WCAG relative luminance of an ARGB hex long (alpha ignored). */
fun relativeLuminance(argb: Long): Double {
    fun channel(bits: Int): Double {
        val c = ((argb shr bits) and 0xFF) / 255.0
        return if (c <= 0.04045) c / 12.92 else Math.pow((c + 0.055) / 1.055, 2.4)
    }
    return 0.2126 * channel(16) + 0.7152 * channel(8) + 0.0722 * channel(0)
}

/** WCAG contrast ratio between two ARGB hex longs, 1.0 (same) to 21.0. */
fun contrastRatio(foreground: Long, background: Long): Double {
    val light = maxOf(relativeLuminance(foreground), relativeLuminance(background))
    val dark = minOf(relativeLuminance(foreground), relativeLuminance(background))
    return (light + 0.05) / (dark + 0.05)
}

/** Linear blend of two ARGB hex longs: 0.0 returns [a], 1.0 returns [b]. */
fun mixArgb(a: Long, b: Long, t: Double): Long {
    fun ch(bits: Int): Int {
        val ca = ((a shr bits) and 0xFF).toInt()
        val cb = ((b shr bits) and 0xFF).toInt()
        return (ca + (cb - ca) * t).toInt().coerceIn(0, 255)
    }
    return (0xFF000000L) or (ch(16).toLong() shl 16) or (ch(8).toLong() shl 8) or ch(0).toLong()
}

/** Darkens [argb] by mixing it toward black by [factor] (0.0 = unchanged, 1.0 = black). */
fun darkenArgb(argb: Long, factor: Double): Long = mixArgb(argb, 0xFF000000L, factor)

/** Lightens [argb] by mixing it toward white by [factor]. */
fun lightenArgb(argb: Long, factor: Double): Long = mixArgb(argb, 0xFFFFFFFFL, factor)

/**
 * Returns a text shade of [color] that reaches at least [minRatio]
 * contrast on [background], by mixing toward black on light
 * backgrounds and toward white on dark backgrounds, in small steps.
 * When [color] already passes it is returned unchanged (so the brand
 * deepened shades and the dark-mode pure player colours survive
 * untouched). The loop always terminates: black on a light background
 * and white on a dark background exceed 4.5:1.
 *
 * This is what lets every shop theme supply its own accent pair: the
 * theme accents themselves (e.g. sunset gold, 1.99:1 on its own
 * background) are fills and large graphics, while small text uses the
 * shade this returns.
 */
fun textShadeFor(color: Long, background: Long, minRatio: Double = DuoPlayPalette.MIN_TEXT_CONTRAST): Long {
    if (contrastRatio(color, background) >= minRatio) return color
    val towardBlack = relativeLuminance(background) > 0.5
    var shade = color
    repeat(20) {
        shade = if (towardBlack) mixArgb(shade, 0xFF000000L, 0.08) else mixArgb(shade, 0xFFFFFFFFL, 0.08)
        if (contrastRatio(shade, background) >= minRatio) return shade
    }
    return shade
}

/** Picks the more readable of [onDark] / [onLight] text on [fill] (used for reward pills). */
fun bestTextOn(fill: Long, onDark: Long, onLight: Long): Long =
    if (contrastRatio(onDark, fill) >= contrastRatio(onLight, fill)) onDark else onLight

/**
 * A tint of [accent] on [base] (paper in light mode, background in
 * dark mode): the pale wash behind a TurnPill, a claimed box or a
 * selected answer. [t] is how far toward [base] the tint goes — 0.90
 * leaves a visible wash of the accent, 0.95 is barely coloured.
 *
 * A tint must stay readable with the player text on top of it, and a
 * tint mixed toward the *surface* in dark mode is lighter than the
 * background, which costs contrast — so dark-mode tints mix toward
 * the *background* instead (see [playerTextFor]).
 */
fun tintFor(accent: Long, base: Long, t: Double = 0.90): Long = mixArgb(accent, base, t)

/**
 * A small-text shade of [accent] that passes AA on [background],
 * [tint] AND [paper]. The shade is derived against the background
 * first, then deepened (light mode) or lightened (dark mode) again
 * against the tint and the paper, so a TurnPill's words stay readable
 * on its tinted pill, a PlayerChip name stays readable on the paper
 * score card, and the same shade stays readable on the screen
 * background — in every shop theme and both modes. When the accent
 * already passes on all three — the brand dark mode's pure teal —
 * it is returned unchanged.
 */
fun playerTextFor(accent: Long, background: Long, tint: Long, paper: Long): Long =
    textShadeFor(textShadeFor(textShadeFor(accent, background), tint), paper)

/**
 * The full resolved token set for one theme in one mode: every colour
 * a screen or board component may use, as ARGB hex longs. Components
 * read these through `core/theme/DuoPlayTokens.kt` (Compose Colors)
 * and never hardcode coral/teal — a shop theme restyles boards and
 * pieces by supplying a different [DuoPlayThemeColors].
 */
data class DuoPlayThemeColors(
    val background: Long,
    val surface: Long,
    val surfaceElevated: Long,
    val paper: Long,
    val line: Long,
    val ink: Long,
    val bodyText: Long,
    val sectionLabel: Long,
    val navigationInactiveLabel: Long,
    val playerOne: Long,
    val playerOneText: Long,
    val playerTwo: Long,
    val playerTwoText: Long,
    val reward: Long,
    val rewardText: Long,
    val buttonFill: Long,
    val buttonFillText: Long,
    val coralTint: Long,
    val tealTint: Long,
    val goldTint: Long,
    /** Hairline border: #3A3157 in brand dark mode, the line colour in light mode. */
    val hairline: Long,
)

/** The brand light token set (midnight_navy in light mode). */
fun lightBrandColors(): DuoPlayThemeColors = DuoPlayThemeColors(
    background = DuoPlayPalette.BACKGROUND_LIGHT,
    surface = DuoPlayPalette.PAPER_LIGHT,
    surfaceElevated = DuoPlayPalette.PAPER_LIGHT,
    paper = DuoPlayPalette.PAPER_LIGHT,
    line = DuoPlayPalette.LINE_LIGHT,
    ink = DuoPlayPalette.INK,
    bodyText = DuoPlayPalette.BODY_TEXT_LIGHT,
    sectionLabel = DuoPlayPalette.SECTION_LABEL_LIGHT,
    navigationInactiveLabel = DuoPlayPalette.NAV_INACTIVE_LABEL_LIGHT,
    playerOne = DuoPlayPalette.PLAYER_ONE,
    playerOneText = DuoPlayPalette.PLAYER_ONE_TEXT_LIGHT,
    playerTwo = DuoPlayPalette.PLAYER_TWO,
    playerTwoText = DuoPlayPalette.PLAYER_TWO_TEXT_LIGHT,
    reward = DuoPlayPalette.REWARD,
    rewardText = DuoPlayPalette.INK,
    buttonFill = DuoPlayPalette.BUTTON_FILL_LIGHT,
    buttonFillText = DuoPlayPalette.BUTTON_FILL_TEXT,
    // Tints are 0.95 toward paper: the documented player text shades
    // (#BE3A22 / #0B7C6F) still pass AA on them (5.01:1 / 4.66:1).
    coralTint = tintFor(DuoPlayPalette.PLAYER_ONE, DuoPlayPalette.PAPER_LIGHT, 0.95),
    tealTint = tintFor(DuoPlayPalette.PLAYER_TWO, DuoPlayPalette.PAPER_LIGHT, 0.95),
    goldTint = tintFor(DuoPlayPalette.REWARD, DuoPlayPalette.PAPER_LIGHT, 0.95),
    hairline = DuoPlayPalette.LINE_LIGHT,
)

/** The brand dark token set (midnight_navy in dark mode). Pure player colours pass for text here. */
fun darkBrandColors(): DuoPlayThemeColors = DuoPlayThemeColors(
    background = DuoPlayPalette.BACKGROUND_DARK,
    surface = DuoPlayPalette.SURFACE_DARK,
    surfaceElevated = DuoPlayPalette.SURFACE_DARK_ELEVATED,
    paper = DuoPlayPalette.SURFACE_DARK_ELEVATED,
    line = mixArgb(DuoPlayPalette.SURFACE_DARK_ELEVATED, DuoPlayPalette.TEXT_DARK, 0.32),
    ink = DuoPlayPalette.TEXT_DARK,
    bodyText = DuoPlayPalette.BODY_TEXT_DARK,
    sectionLabel = DuoPlayPalette.SECTION_LABEL_DARK,
    navigationInactiveLabel = DuoPlayPalette.NAV_INACTIVE_LABEL_DARK,
    playerOne = DuoPlayPalette.PLAYER_ONE,
    // Pure coral is 5.02:1 on the dark background but only 4.30:1 on
    // the paper card (PlayerChip names sit on paper), so it is
    // lightened one step (#F1604E: 5.45:1 on background, 4.66:1 on
    // paper). Pure teal already passes on paper (4.88:1) and stays.
    playerOneText = textShadeFor(DuoPlayPalette.PLAYER_ONE, DuoPlayPalette.SURFACE_DARK_ELEVATED),
    playerTwo = DuoPlayPalette.PLAYER_TWO,
    playerTwoText = DuoPlayPalette.PLAYER_TWO,
    reward = DuoPlayPalette.REWARD,
    rewardText = DuoPlayPalette.INK,
    buttonFill = DuoPlayPalette.BUTTON_FILL_LIGHT,
    buttonFillText = DuoPlayPalette.BUTTON_FILL_TEXT,
    // Dark-mode tints mix toward the BACKGROUND, not the surface: a
    // tint toward the lighter surface would cost the pure player text
    // its contrast (coral drops to 3.64:1 on a surface tint). Mixed
    // toward the background the player text still passes (4.53:1).
    coralTint = tintFor(DuoPlayPalette.PLAYER_ONE, DuoPlayPalette.BACKGROUND_DARK, 0.90),
    tealTint = tintFor(DuoPlayPalette.PLAYER_TWO, DuoPlayPalette.BACKGROUND_DARK, 0.90),
    goldTint = tintFor(DuoPlayPalette.REWARD, DuoPlayPalette.BACKGROUND_DARK, 0.90),
    hairline = DuoPlayPalette.HAIRLINE_DARK,
)

/**
 * Maps a shop [ThemeShop.ThemeDef] to its resolved token set.
 *
 * - `midnight_navy` is the brand theme: it ignores the ThemeDef hexes
 *   (its warm-white backgroundHex predates Phase 6) and returns the
 *   brand light/dark sets above.
 * - Every other theme supplies its own paper (surfaceHex), line
 *   (derived from its surface), P1/P2 accent pair (accentHex +
 *   playerTwoHex) and reward colour (rewardHex). Player *text* shades
 *   are derived with [textShadeFor], so any accent — however light —
 *   gets a small-text shade that passes AA on that theme's background.
 * - Dark mode for shop themes keeps the pre-Phase 6 structure: the
 *   theme primary becomes the surface, a darkened primary the
 *   background, the accent stays the player colour.
 */
fun themeColorsFor(def: ThemeShop.ThemeDef, dark: Boolean): DuoPlayThemeColors {
    if (def.id == "midnight_navy") return if (dark) darkBrandColors() else lightBrandColors()
    return if (dark) {
        val background = darkenArgb(def.primaryHex, 0.45)
        val surface = def.primaryHex
        val elevated = darkenArgb(def.primaryHex, 0.30)
        // Tints mix toward the background (see darkBrandColors): a
        // tint toward the lighter surface would cost the player text
        // its contrast. Player text is shaded against both the
        // background and its own tint, so TurnPill words stay readable.
        val coralTint = tintFor(def.accentHex, background, 0.90)
        val tealTint = tintFor(def.playerTwoHex, background, 0.90)
        val goldTint = tintFor(def.rewardHex, background, 0.90)
        val playerOneText = playerTextFor(def.accentHex, background, coralTint, elevated)
        val playerTwoText = playerTextFor(def.playerTwoHex, background, tealTint, elevated)
        DuoPlayThemeColors(
            background = background,
            surface = surface,
            surfaceElevated = elevated,
            paper = elevated,
            line = mixArgb(elevated, DuoPlayPalette.TEXT_DARK, 0.32),
            ink = DuoPlayPalette.TEXT_DARK,
            bodyText = DuoPlayPalette.BODY_TEXT_DARK,
            sectionLabel = DuoPlayPalette.SECTION_LABEL_DARK,
            navigationInactiveLabel = DuoPlayPalette.NAV_INACTIVE_LABEL_DARK,
            playerOne = def.accentHex,
            playerOneText = playerOneText,
            playerTwo = def.playerTwoHex,
            playerTwoText = playerTwoText,
            reward = def.rewardHex,
            rewardText = bestTextOn(def.rewardHex, DuoPlayPalette.INK, DuoPlayPalette.TEXT_DARK),
            buttonFill = playerOneText,
            buttonFillText = bestTextOn(
                playerOneText,
                DuoPlayPalette.TEXT_DARK,
                DuoPlayPalette.INK,
            ),
            coralTint = coralTint,
            tealTint = tealTint,
            goldTint = goldTint,
            hairline = mixArgb(elevated, DuoPlayPalette.TEXT_DARK, 0.12),
        )
    } else {
        val background = def.backgroundHex
        val paper = def.surfaceHex
        val coralTint = tintFor(def.accentHex, paper, 0.90)
        val tealTint = tintFor(def.playerTwoHex, paper, 0.90)
        val goldTint = tintFor(def.rewardHex, paper, 0.90)
        val playerOneText = playerTextFor(def.accentHex, background, coralTint, paper)
        val playerTwoText = playerTextFor(def.playerTwoHex, background, tealTint, paper)
        DuoPlayThemeColors(
            background = background,
            surface = paper,
            surfaceElevated = paper,
            paper = paper,
            line = mixArgb(paper, DuoPlayPalette.INK, 0.14),
            ink = DuoPlayPalette.INK,
            bodyText = DuoPlayPalette.BODY_TEXT_LIGHT,
            sectionLabel = DuoPlayPalette.SECTION_LABEL_LIGHT,
            navigationInactiveLabel = DuoPlayPalette.NAV_INACTIVE_LABEL_LIGHT,
            playerOne = def.accentHex,
            playerOneText = playerOneText,
            playerTwo = def.playerTwoHex,
            playerTwoText = playerTwoText,
            reward = def.rewardHex,
            rewardText = bestTextOn(def.rewardHex, DuoPlayPalette.INK, DuoPlayPalette.TEXT_DARK),
            buttonFill = playerOneText,
            buttonFillText = bestTextOn(playerOneText, DuoPlayPalette.TEXT_DARK, DuoPlayPalette.INK),
            coralTint = coralTint,
            tealTint = tealTint,
            goldTint = goldTint,
            hairline = mixArgb(paper, DuoPlayPalette.INK, 0.14),
        )
    }
}
