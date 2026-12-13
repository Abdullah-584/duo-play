package com.duoplay.app.util

import com.duoplay.app.core.util.DuoPlayPalette
import com.duoplay.app.core.util.contrastRatio
import com.duoplay.app.core.util.darkBrandColors
import com.duoplay.app.core.util.lightBrandColors
import com.duoplay.app.core.util.textShadeFor
import com.duoplay.app.core.util.themeColorsFor
import com.duoplay.app.domain.engine.ThemeShop
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Phase 6 token tests (Workstream A). The token values live in pure
 * Kotlin (core/util/DuoPlayTokenValues.kt), so these run in the
 * standalone suite without Gradle or an emulator. Every ratio below
 * is the number quoted in docs/phase6-previews/DESIGN_NOTE.md.
 */
class DuoPlayTokensTest {

    private val tolerance = 0.05

    // ---- Documented light-mode ratios ----

    @Test
    fun inkOnBackgroundIs1489() {
        assertEquals(
            14.89,
            contrastRatio(DuoPlayPalette.INK, DuoPlayPalette.BACKGROUND_LIGHT),
            tolerance,
        )
    }

    @Test
    fun deepenedPlayerTextPassesLightMode() {
        assertEquals(
            5.04,
            contrastRatio(DuoPlayPalette.PLAYER_ONE_TEXT_LIGHT, DuoPlayPalette.BACKGROUND_LIGHT),
            tolerance,
        )
        assertEquals(
            4.67,
            contrastRatio(DuoPlayPalette.PLAYER_TWO_TEXT_LIGHT, DuoPlayPalette.BACKGROUND_LIGHT),
            tolerance,
        )
    }

    @Test
    fun purePlayerColoursFailAsSmallTextOnLight() {
        // Pure coral/teal are fills and large graphics only — not body text.
        assertTrue(
            contrastRatio(DuoPlayPalette.PLAYER_ONE, DuoPlayPalette.BACKGROUND_LIGHT) < 4.5,
        )
        assertEquals(
            3.20,
            contrastRatio(DuoPlayPalette.PLAYER_ONE, DuoPlayPalette.BACKGROUND_LIGHT),
            tolerance,
        )
        assertTrue(
            contrastRatio(DuoPlayPalette.PLAYER_TWO, DuoPlayPalette.BACKGROUND_LIGHT) < 4.5,
        )
        assertEquals(
            2.82,
            contrastRatio(DuoPlayPalette.PLAYER_TWO, DuoPlayPalette.BACKGROUND_LIGHT),
            tolerance,
        )
    }

    @Test
    fun rewardMarigoldWithPlumText() {
        assertEquals(
            10.08,
            contrastRatio(DuoPlayPalette.REWARD, DuoPlayPalette.INK),
            tolerance,
        )
        // Marigold is a fill only: as text on light it is 1.48:1.
        assertTrue(contrastRatio(DuoPlayPalette.REWARD, DuoPlayPalette.BACKGROUND_LIGHT) < 4.5)
    }

    @Test
    fun bodyAndSectionLabelPassLightMode() {
        assertEquals(
            6.53,
            contrastRatio(DuoPlayPalette.BODY_TEXT_LIGHT, DuoPlayPalette.BACKGROUND_LIGHT),
            tolerance,
        )
        assertEquals(
            4.84,
            contrastRatio(DuoPlayPalette.SECTION_LABEL_LIGHT, DuoPlayPalette.BACKGROUND_LIGHT),
            tolerance,
        )
    }

    @Test
    fun filledButtonWhiteTextPasses() {
        assertEquals(
            5.50,
            contrastRatio(DuoPlayPalette.BUTTON_FILL_TEXT, DuoPlayPalette.BUTTON_FILL_LIGHT),
            tolerance,
        )
    }

    // ---- Inactive nav label: #6E6884, NOT #8A84A0 ----

    @Test
    fun inactiveNavLabelIs6E6884Not8A84A0() {
        assertEquals(0xFF6E6884L, DuoPlayPalette.NAV_INACTIVE_LABEL_LIGHT)
        assertNotEquals(DuoPlayPalette.NAV_INACTIVE_LABEL_OLD_FAILING, DuoPlayPalette.NAV_INACTIVE_LABEL_LIGHT)
        assertEquals(0xFF8A84A0L, DuoPlayPalette.NAV_INACTIVE_LABEL_OLD_FAILING)
    }

    @Test
    fun oldNavLabelGreyFailsAaAndNewOnePasses() {
        assertEquals(
            3.27,
            contrastRatio(DuoPlayPalette.NAV_INACTIVE_LABEL_OLD_FAILING, DuoPlayPalette.BACKGROUND_LIGHT),
            tolerance,
        )
        assertTrue(
            contrastRatio(DuoPlayPalette.NAV_INACTIVE_LABEL_OLD_FAILING, DuoPlayPalette.BACKGROUND_LIGHT) < 4.5,
        )
        assertTrue(
            contrastRatio(DuoPlayPalette.NAV_INACTIVE_LABEL_LIGHT, DuoPlayPalette.BACKGROUND_LIGHT) >= 4.5,
        )
    }

    // ---- Documented dark-mode ratios ----

    @Test
    fun darkHairlineBorderIs3A3157() {
        // v1.18 redesign (spec §1): the dark hairline border is #3A3157.
        assertEquals(0xFF3A3157L, DuoPlayPalette.HAIRLINE_DARK)
        assertEquals(DuoPlayPalette.HAIRLINE_DARK, darkBrandColors().hairline)
        assertEquals(DuoPlayPalette.LINE_LIGHT, lightBrandColors().hairline)
    }

    @Test
    fun darkModeDocumentedRatios() {
        assertEquals(
            16.08,
            contrastRatio(DuoPlayPalette.TEXT_DARK, DuoPlayPalette.BACKGROUND_DARK),
            tolerance,
        )
        assertEquals(
            5.02,
            contrastRatio(DuoPlayPalette.PLAYER_ONE, DuoPlayPalette.BACKGROUND_DARK),
            tolerance,
        )
        assertEquals(
            5.71,
            contrastRatio(DuoPlayPalette.PLAYER_TWO, DuoPlayPalette.BACKGROUND_DARK),
            tolerance,
        )
        assertEquals(
            10.89,
            contrastRatio(DuoPlayPalette.REWARD, DuoPlayPalette.BACKGROUND_DARK),
            tolerance,
        )
    }

    @Test
    fun darkModeUsesPurePlayerColoursForText() {
        val dark = darkBrandColors()
        // Pure teal passes on background and paper; pure coral is
        // 5.02:1 on the background but only 4.30:1 on the paper card,
        // so it is lightened one step (#F1604E) — still near-pure.
        assertEquals(DuoPlayPalette.PLAYER_TWO, dark.playerTwoText)
        assertEquals(0xFFF1604EL, dark.playerOneText)
        assertTrue(contrastRatio(dark.playerOneText, dark.background) >= 4.5)
        assertTrue(contrastRatio(dark.playerOneText, dark.paper) >= 4.5)
        assertTrue(contrastRatio(dark.playerTwoText, dark.background) >= 4.5)
        assertTrue(contrastRatio(dark.playerTwoText, dark.paper) >= 4.5)
    }

    @Test
    fun darkModeSecondaryTextPasses() {
        assertTrue(contrastRatio(DuoPlayPalette.BODY_TEXT_DARK, DuoPlayPalette.BACKGROUND_DARK) >= 4.5)
        assertTrue(contrastRatio(DuoPlayPalette.SECTION_LABEL_DARK, DuoPlayPalette.BACKGROUND_DARK) >= 4.5)
    }

    // ---- textShadeFor ----

    @Test
    fun textShadeForLeavesPassingColourUnchanged() {
        assertEquals(
            DuoPlayPalette.PLAYER_ONE_TEXT_LIGHT,
            textShadeFor(DuoPlayPalette.PLAYER_ONE_TEXT_LIGHT, DuoPlayPalette.BACKGROUND_LIGHT),
        )
    }

    @Test
    fun textShadeForDeepensLightAccentUntilItPasses() {
        // Sunset gold is only 1.99:1 on its own background as a fill.
        val sunset = ThemeShop.themeById("sunset_gold")!!
        assertTrue(contrastRatio(sunset.accentHex, sunset.backgroundHex) < 4.5)
        val shade = textShadeFor(sunset.accentHex, sunset.backgroundHex)
        assertTrue(contrastRatio(shade, sunset.backgroundHex) >= 4.5)
    }

    // ---- Theme mapping: all 8 themes, both modes ----

    @Test
    fun midnightNavyMapsToBrandTokens() {
        val def = ThemeShop.themeById("midnight_navy")!!
        val light = themeColorsFor(def, dark = false)
        assertEquals(lightBrandColors(), light)
        val dark = themeColorsFor(def, dark = true)
        assertEquals(darkBrandColors(), dark)
    }

    @Test
    fun everyThemeHasDistinctPlayerPairAndPassingTextInLightMode() {
        for (def in ThemeShop.THEMES) {
            val colors = themeColorsFor(def, dark = false)
            assertNotEquals("P1 must differ from P2 for ${def.id}", colors.playerOne, colors.playerTwo)
            assertTrue(
                "${def.id} P1 text must pass AA",
                contrastRatio(colors.playerOneText, colors.background) >= 4.5,
            )
            assertTrue(
                "${def.id} P2 text must pass AA",
                contrastRatio(colors.playerTwoText, colors.background) >= 4.5,
            )
            assertTrue(
                "${def.id} button text must pass AA",
                contrastRatio(colors.buttonFillText, colors.buttonFill) >= 4.5,
            )
            assertTrue(
                "${def.id} reward text must pass AA",
                contrastRatio(colors.rewardText, colors.reward) >= 4.5,
            )
            assertTrue(
                "${def.id} body text must pass AA",
                contrastRatio(colors.bodyText, colors.background) >= 4.5,
            )
        }
    }

    @Test
    fun everyThemeHasDistinctPlayerPairAndPassingTextInDarkMode() {
        for (def in ThemeShop.THEMES) {
            val colors = themeColorsFor(def, dark = true)
            assertNotEquals("P1 must differ from P2 for ${def.id}", colors.playerOne, colors.playerTwo)
            assertTrue(
                "${def.id} P1 text must pass AA in dark",
                contrastRatio(colors.playerOneText, colors.background) >= 4.5,
            )
            assertTrue(
                "${def.id} P2 text must pass AA in dark",
                contrastRatio(colors.playerTwoText, colors.background) >= 4.5,
            )
            assertTrue(
                "${def.id} button text must pass AA in dark",
                contrastRatio(colors.buttonFillText, colors.buttonFill) >= 4.5,
            )
            assertTrue(
                "${def.id} reward text must pass AA in dark",
                contrastRatio(colors.rewardText, colors.reward) >= 4.5,
            )
        }
    }

    @Test
    fun shopThemesSupplyTheirOwnPaperAndPlayerPair() {
        // Rose Blush paper is its surface, not the brand paper.
        val rose = themeColorsFor(ThemeShop.themeById("rose_blush")!!, dark = false)
        assertEquals(0xFFFFF1F2L, rose.paper)
        assertEquals(0xFFE76F8AL, rose.playerOne)
        assertEquals(0xFF2A9D8FL, rose.playerTwo)
        // Ocean Teal's P1 is teal, so its P2 must be the coral partner, not teal.
        val ocean = themeColorsFor(ThemeShop.themeById("ocean_teal")!!, dark = false)
        assertEquals(0xFF2A9D8FL, ocean.playerOne)
        assertEquals(0xFFF0533FL, ocean.playerTwo)
    }

    // ---- Workstream D: boards must stay readable in every theme x mode ----

    @Test
    fun everyThemePlayerTextPassesOnItsOwnTintInBothModes() {
        // TurnPill words sit on the player tint; claimed boxes and
        // selected answers do too. Before Workstream D the dark-mode
        // tints were the near-white light tints, and coral text on
        // them was only ~3.2:1.
        for (def in ThemeShop.THEMES) {
            for (dark in listOf(false, true)) {
                val colors = themeColorsFor(def, dark = dark)
                assertTrue(
                    "${def.id} dark=$dark P1 text must pass AA on its tint",
                    contrastRatio(colors.playerOneText, colors.coralTint) >= 4.5,
                )
                assertTrue(
                    "${def.id} dark=$dark P2 text must pass AA on its tint",
                    contrastRatio(colors.playerTwoText, colors.tealTint) >= 4.5,
                )
            }
        }
    }

    @Test
    fun everyThemeBoardSurfacesAreReadableInBothModes() {
        for (def in ThemeShop.THEMES) {
            for (dark in listOf(false, true)) {
                val colors = themeColorsFor(def, dark = dark)
                // Ink on the paper board, in both modes.
                assertTrue(
                    "${def.id} dark=$dark ink must pass AA on paper",
                    contrastRatio(colors.ink, colors.paper) >= 4.5,
                )
                // Player text (TurnPill words, PlayerChip names) must
                // pass AA on the paper board too, not just the screen
                // background — the paper is lighter than the background
                // in dark mode, which cost contrast before Workstream D.
                assertTrue(
                    "${def.id} dark=$dark P1 text must pass AA on paper",
                    contrastRatio(colors.playerOneText, colors.paper) >= 4.5,
                )
                assertTrue(
                    "${def.id} dark=$dark P2 text must pass AA on paper",
                    contrastRatio(colors.playerTwoText, colors.paper) >= 4.5,
                )
                // The two player fills must be different colours; the
                // players are told apart by shape + mark + label as
                // well as colour (DESIGN_NOTE.md), so no contrast
                // floor is asserted between the fills themselves.
                assertNotEquals("${def.id} dark=$dark P1 and P2 fills must differ", colors.playerOne, colors.playerTwo)
                // Tints are washes of the accent on the board surface,
                // not the surface itself.
                assertNotEquals("${def.id} dark=$dark coral tint must differ from paper", colors.paper, colors.coralTint)
                assertNotEquals("${def.id} dark=$dark teal tint must differ from paper", colors.paper, colors.tealTint)
                // Reward pill text on the reward fill.
                assertTrue(
                    "${def.id} dark=$dark reward text must pass AA on reward",
                    contrastRatio(colors.rewardText, colors.reward) >= 4.5,
                )
            }
        }
    }

    @Test
    fun brandTintsKeepDocumentedTextShades() {
        // Brand light keeps the documented deepened shades, and they
        // still pass on the (now 0.95-toward-paper) tints.
        val light = lightBrandColors()
        assertEquals(DuoPlayPalette.PLAYER_ONE_TEXT_LIGHT, light.playerOneText)
        assertEquals(DuoPlayPalette.PLAYER_TWO_TEXT_LIGHT, light.playerTwoText)
        assertTrue(contrastRatio(light.playerOneText, light.coralTint) >= 4.5)
        assertTrue(contrastRatio(light.playerTwoText, light.tealTint) >= 4.5)
        // Brand dark keeps the pure teal for text; coral is lightened
        // one step (#F1604E) so it passes on the paper card too.
        val dark = darkBrandColors()
        assertEquals(0xFFF1604EL, dark.playerOneText)
        assertEquals(DuoPlayPalette.PLAYER_TWO, dark.playerTwoText)
        assertTrue(contrastRatio(dark.playerOneText, dark.background) >= 4.5)
        assertTrue(contrastRatio(dark.playerOneText, dark.paper) >= 4.5)
        assertTrue(contrastRatio(dark.playerOneText, dark.coralTint) >= 4.5)
        assertTrue(contrastRatio(dark.playerTwoText, dark.tealTint) >= 4.5)
    }
}
